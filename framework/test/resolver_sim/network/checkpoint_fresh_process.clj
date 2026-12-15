(ns resolver-sim.network.checkpoint-fresh-process
  (:require [clojure.edn :as edn]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as reference]
            [resolver-sim.network.checkpoint :as checkpoint]
            [resolver-sim.io.content-addressed-store :as content-store]
            [resolver-sim.research.execution-checkpoint :as execution-checkpoint]))

(defn- hash-ref [domain value]
  (reference/sha256-ref (canonical/domain-hash domain value)))

(defn -main [package-path]
  (let [package (edn/read-string (slurp package-path))
        {:keys [checkpoint certificate predecessor policy membership events
                expected-event-roots cas-directory evidence-root
                result-directory checkpoint-directory execution-manifest
                scope dependencies recovery-checkpoint-root]}
        package
        cas-store (when cas-directory (content-store/create-store cas-directory))
        retained-evidence (when cas-store
                            (content-store/resolve-durable-artifact
                             cas-store evidence-root
                             #(and (= checkpoint (:checkpoint %))
                                   (= certificate (:certificate %)))))
        checkpoint (if cas-store (:checkpoint retained-evidence) checkpoint)
        certificate (if cas-store (:certificate retained-evidence) certificate)
        context {:network/genesis-root (:network/genesis-root checkpoint)
                 :predecessor predecessor
                 :policy policy
                 :membership membership
                 :events events
                 :verify-event (fn [event]
                                 {:valid? (= (:event/root event)
                                             (hash-ref (:event/schema event)
                                                       (dissoc event :event/root)))})
                 :verify-completeness (fn [_prior roots _policy]
                                        {:valid? (= (set roots)
                                                    (set (or expected-event-roots
                                                             (:state/accepted-event-roots predecessor))))})
                 :replay (fn [_prior ordered _policy _membership]
                           (let [roots (mapv :event/root ordered)
                                 state-root (hash-ref "checkpoint-test-state.v1"
                                                      {:accepted-event-roots roots})]
                             {:valid? true
                              :dag-state-root state-root
                              :frontier-roots roots
                              :resulting-policy-root (:checkpoint/resulting-policy-root checkpoint)
                              :resulting-membership-root
                              (:checkpoint/resulting-membership-root checkpoint)
                              :resulting-epoch (:checkpoint/resulting-epoch checkpoint)
                              :state {:state/accepted-event-roots (set roots)}}))}
        result (checkpoint/verify-checkpoint checkpoint certificate context)
        execution-binding-check (when execution-manifest
                                  (checkpoint/verify-execution-checkpoint-binding
                                   execution-manifest
                                   checkpoint certificate context))
        recovered (when (and (:valid? execution-binding-check) result-directory
                             checkpoint-directory recovery-checkpoint-root)
                    (execution-checkpoint/resume-persisted!
                     result-directory checkpoint-directory recovery-checkpoint-root
                     execution-manifest scope
                     {:state-root nil :dependencies dependencies}
                     {:profile :closing}))]
    (println (pr-str (cond-> (select-keys result [:status :valid? :errors :checkpoint/root])
                       execution-binding-check
                       (assoc :execution-binding/valid? (:valid? execution-binding-check)
                              :execution-binding/errors (:errors execution-binding-check))
                       retained-evidence
                       (assoc :network-evidence/retained? true)
                       recovered
                       (assoc :execution/outcome (:execution/outcome recovered)
                              :execution/successor-root
                              (get-in recovered [:checkpoint/successor
                                                 :research-execution-checkpoint/root])))))))
