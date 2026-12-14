(ns resolver-sim.research.execution-checkpoint-process
  "Child JVM entrypoint for checkpoint recovery integration scenarios."
  (:require [clojure.edn :as edn]
            [resolver-sim.research.execution-checkpoint :as checkpoint]
            [resolver-sim.research.parallel-executor :as executor]
            [resolver-sim.research.result-store :as result-store]
            [resolver-sim.io.content-addressed-store :as cas]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.pro-rata.application :as pro-rata-application]
            [resolver-sim.network.researcher-challenges :as challenges]))

(defn -main [configuration-path summary-path]
  (let [configuration (edn/read-string (slurp configuration-path))
        {:keys [operation result-directory checkpoint-directory checkpoint-root
                execution-manifest scope dependencies first-cell-root fence-root
                pro-rata/receipt pro-rata/compilation pro-rata/canonical-transition
                pro-rata/cas-directory]} configuration
        challenge-cas-directory (:researcher-challenge/cas-directory configuration)
        challenge-history-root (:researcher-challenge/history-root configuration)
        challenge-history-checkpoint (:researcher-challenge/history-checkpoint configuration)
        resolve-body #(cas/resolve-artifact (cas/create-store cas-directory)
                                            (hash-ref/sha256-ref %))
        pro-rata-binding (when receipt
                           (pro-rata-application/verify-checkpoint-manifest-binding
                            execution-manifest receipt compilation
                            canonical-transition resolve-body))
        challenge-store (when challenge-cas-directory
                          (cas/create-store challenge-cas-directory))
        challenge-evidence-valid?
        (fn [artifact]
          (try
            (and (= challenge-history-checkpoint (:checkpoint artifact))
                 (= challenge-history-root (:history/root (:checkpoint artifact)))
                 (= challenge-history-checkpoint
                    (challenges/history-checkpoint (:configuration artifact)
                                                   (:history artifact)))
                 (:valid? (challenges/verify-execution-checkpoint-binding
                           execution-manifest (:configuration artifact) (:history artifact)
                           (get-in execution-manifest
                                   [:checkpoint/evidence-roots
                                    :researcher-challenge/obligation]))))
            (catch Exception _ false)))
        challenge-evidence (when challenge-store
                             (cas/resolve-durable-artifact challenge-store
                                                           challenge-history-root
                                                           challenge-evidence-valid?))
        challenge-binding (when challenge-evidence
                            (challenges/verify-execution-checkpoint-binding
                             execution-manifest (:configuration challenge-evidence)
                             (:history challenge-evidence)
                             (get-in execution-manifest
                                     [:checkpoint/evidence-roots
                                      :researcher-challenge/obligation])))
        _ (when-not (or (:valid? pro-rata-binding) (:valid? challenge-binding))
            (throw (ex-info "Application evidence does not bind this research manifest"
                            {:pro-rata/errors (:errors pro-rata-binding)
                             :researcher-challenge/errors (:errors challenge-binding)})))
        application-summary (cond-> {}
                              pro-rata-binding
                              (assoc :pro-rata/v2-binding-verified? (:valid? pro-rata-binding))
                              challenge-binding
                              (assoc :researcher-challenge/binding-verified?
                                     (:valid? challenge-binding)))
        summary
        (case operation
          :capture-initial
          (let [store (result-store/filesystem-store result-directory)
                _ (result-store/claim-authority! store
                                                 {:generation 0 :fence-root fence-root})
                cell (some #(when (= first-cell-root
                                     (:research-execution-cell/root %)) %)
                           (:dispatch/cells execution-manifest))
                _ (when-not cell
                    (throw (ex-info "Initial checkpoint work is outside the manifest"
                                    {:cell/root first-cell-root})))
                report (executor/execute-cells execution-manifest [cell] scope :sequential {})
                entry (first (:execution/entries report))
                _ (when-not (= :complete (:execution/status entry))
                    (throw (ex-info "Initial checkpoint work did not complete"
                                    {:execution/entry entry})))
                _ (result-store/put-result! store (:result entry))
                duplicate-write (result-store/put-result! store (:result entry))
                initial (checkpoint/capture
                         execution-manifest store
                         {:generation 0 :fence-root fence-root
                          :dependencies dependencies})
                persisted (checkpoint/persist! checkpoint-directory initial)]
            (merge {:checkpoint/root (:research-execution-checkpoint/root initial)
                    :checkpoint/ref (:checkpoint/ref persisted)
                    :store/duplicate-status (:store/status duplicate-write)
                    :execution/work-root first-cell-root
                    :execution/result-root
                    (:research-execution-cell-result/root entry)}
                   application-summary))

          :resume
          (let [resumed (checkpoint/resume-persisted!
                         result-directory checkpoint-directory checkpoint-root
                         execution-manifest scope
                         {:state-root nil :dependencies dependencies}
                         {:profile :closing})
                receipt (:execution/recovery-receipt resumed)]
            (merge {:execution/outcome (:execution/outcome resumed)
                    :execution/incomplete-work-roots
                    (:execution/incomplete-work-roots resumed)
                    :recovery/reexecuted-work-roots
                    (:recovery/reexecuted-work-roots receipt)
                    :checkpoint/successor-root
                    (get-in resumed [:checkpoint/successor
                                     :research-execution-checkpoint/root])
                    :execution/recovery-receipt-root
                    (:execution/recovery-receipt-root receipt)}
                   application-summary))

          (throw (ex-info "Unsupported checkpoint child operation"
                          {:operation operation})))]
    (spit summary-path (pr-str summary))))
