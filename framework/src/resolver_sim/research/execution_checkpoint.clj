(ns resolver-sim.research.execution-checkpoint
  "Rooted recovery projection over frozen research work and retained results.

   This is a research consumer of the execution checkpoint contract. It does
   not own application state, leases, settlement, or domain progression."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [resolver-sim.execution.checkpoint :as execution-checkpoint]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.research.execution-cell-runner :as runner]
            [resolver-sim.research.execution-manifest :as manifest]
            [resolver-sim.research.parallel-executor :as executor]
            [resolver-sim.research.distributed-failure :as distributed-failure]
            [resolver-sim.research.result-store :as result-store])
  (:import [java.nio.file Files]
           [java.util UUID]))

(def ^:const schema "research-execution-checkpoint.v1")

(defn checkpoint-root [checkpoint]
  (hash-ref/sha256-ref
   (hc/domain-hash :research-execution-checkpoint-v1
                   (dissoc checkpoint :research-execution-checkpoint/root))))

(defn- root? [x] (hash-ref/valid-sha256-ref? x))

(defn- valid-work-projection? [checkpoint]
  (let [work (:checkpoint/work checkpoint)
        roots (mapv :research-execution-cell/root work)
        roots-for (fn [status]
                    (->> work
                         (filter #(= status (:checkpoint/work-status %)))
                         (mapv :research-execution-cell/root)))]
    (and (vector? work)
         (= roots (vec (sort (distinct roots))))
         (every? (fn [entry]
                   (let [cell-root (:research-execution-cell/root entry)
                         status (:checkpoint/work-status entry)
                         result-root (:research-execution-cell-result/root entry)
                         rejected-present? (contains? entry :checkpoint/rejected-results)
                         rejected (or (:checkpoint/rejected-results entry) [])]
                     (and (root? cell-root)
                          (#{:complete :outstanding :conflicting} status)
                          (vector? rejected)
                          (= rejected (vec (sort-by (juxt :research-execution-cell-result/root
                                                          :checkpoint/rejection-reason)
                                                    rejected)))
                          (= (count rejected)
                             (count (distinct
                                     (map (juxt :research-execution-cell-result/root
                                                :checkpoint/rejection-reason)
                                          rejected))))
                          (every? (fn [evidence]
                                    (and (root? (:research-execution-cell-result/root evidence))
                                         (#{:result-conflict :result-does-not-match-cell
                                            :result-unavailable
                                            :result-differs-from-checkpoint}
                                          (:checkpoint/rejection-reason evidence))))
                                  rejected)
                          (case status
                            :complete (and (root? result-root)
                                           (every? #(#{:result-does-not-match-cell
                                                       :result-unavailable}
                                                     (:checkpoint/rejection-reason %)) rejected))
                            :outstanding (and (nil? result-root)
                                              (every? #(#{:result-does-not-match-cell
                                                          :result-unavailable}
                                                        (:checkpoint/rejection-reason %)) rejected))
                            :conflicting (and (nil? result-root)
                                              (or (not rejected-present?)
                                                  (and (or (>= (count (filter #(= :result-conflict
                                                                                   (:checkpoint/rejection-reason %))
                                                                               rejected))
                                                              2)
                                                           (some #(= :result-differs-from-checkpoint
                                                                     (:checkpoint/rejection-reason %))
                                                                 rejected))
                                                       (every? #(#{:result-conflict
                                                                   :result-does-not-match-cell
                                                                   :result-unavailable
                                                                   :result-differs-from-checkpoint}
                                                                 (:checkpoint/rejection-reason %))
                                                               rejected))))))))
                 work)
         (= (:checkpoint/completed-cell-roots checkpoint) (roots-for :complete))
         (= (:checkpoint/outstanding-cell-roots checkpoint) (roots-for :outstanding))
         (= (:checkpoint/conflicting-cell-roots checkpoint) (roots-for :conflicting)))))

(defn validate-checkpoint [checkpoint]
  (let [errors (cond-> []
                 (not= schema (:artifact/schema checkpoint))
                 (conj :research-execution-checkpoint/unsupported-schema)
                 (not (root? (:research-execution-manifest/root checkpoint)))
                 (conj :research-execution-checkpoint/invalid-manifest-root)
                 (not (:valid? (execution-checkpoint/valid-binding?
                                (:execution/checkpoint-binding checkpoint))))
                 (conj :research-execution-checkpoint/invalid-generic-binding)
                 (not= (:research-execution-manifest/root checkpoint)
                       (get-in checkpoint [:execution/checkpoint-binding :execution/manifest-root]))
                 (conj :research-execution-checkpoint/manifest-binding-mismatch)
                 (not (and (vector? (:checkpoint/failure-receipts checkpoint))
                           (every? distributed-failure/valid-receipt?
                                   (:checkpoint/failure-receipts checkpoint))
                           (every? #(= (:research-execution-manifest/root checkpoint)
                                       (:research-execution-manifest/root %))
                                   (:checkpoint/failure-receipts checkpoint))
                           (= (:checkpoint/failure-receipt-roots checkpoint)
                              (mapv :distributed-execution-failure-receipt/root
                                    (:checkpoint/failure-receipts checkpoint)))
                           (= (:checkpoint/failure-receipt-roots checkpoint)
                              (vec (sort (distinct (:checkpoint/failure-receipt-roots checkpoint)))))))
                 (conj :research-execution-checkpoint/invalid-failure-evidence)
                 (not (#{:progress :closing} (:checkpoint/profile checkpoint)))
                 (conj :research-execution-checkpoint/invalid-profile)
                 (and (:checkpoint/recovery-receipt-root checkpoint)
                      (not (root? (:checkpoint/recovery-receipt-root checkpoint))))
                 (conj :research-execution-checkpoint/invalid-recovery-receipt-root)
                 (not (valid-work-projection? checkpoint))
                 (conj :research-execution-checkpoint/invalid-work-projection)
                 (not= (:research-execution-checkpoint/root checkpoint)
                       (try (checkpoint-root checkpoint) (catch Exception _ nil)))
                 (conj :research-execution-checkpoint/root-mismatch))]
    {:valid? (empty? errors) :errors errors}))

(defn- work-changes [baseline candidate]
  (let [before (into {} (map (juxt :research-execution-cell/root identity)
                             (:checkpoint/work baseline)))
        after (into {} (map (juxt :research-execution-cell/root identity)
                            (:checkpoint/work candidate)))]
    (->> (keys before)
         (sort)
         (keep (fn [cell-root]
                 (let [left (get before cell-root)
                       right (get after cell-root)]
                   (when (not= (select-keys left [:checkpoint/work-status
                                                  :research-execution-cell-result/root
                                                  :checkpoint/rejected-results])
                               (select-keys right [:checkpoint/work-status
                                                   :research-execution-cell-result/root
                                                   :checkpoint/rejected-results]))
                     {:research-execution-cell/root cell-root
                      :baseline/status (:checkpoint/work-status left)
                      :candidate/status (:checkpoint/work-status right)
                      :baseline/result-root (:research-execution-cell-result/root left)
                      :candidate/result-root (:research-execution-cell-result/root right)
                      :baseline/rejected-results (:checkpoint/rejected-results left)
                      :candidate/rejected-results (:checkpoint/rejected-results right)}))))
         vec)))

(declare load-lineage)

(defn- conflicting-work-changes [baseline candidate changes]
  (let [before (into {} (map (juxt :research-execution-cell/root identity)
                             (:checkpoint/work baseline)))
        after (into {} (map (juxt :research-execution-cell/root identity)
                            (:checkpoint/work candidate)))]
    (->> changes
         (filter (fn [{cell-root :research-execution-cell/root}]
                   (let [left (get before cell-root)
                         right (get after cell-root)]
                     (or (= :conflicting (:checkpoint/work-status left))
                         (= :conflicting (:checkpoint/work-status right))
                         (and (= :complete (:checkpoint/work-status left))
                              (= :complete (:checkpoint/work-status right))
                              (not= (:research-execution-cell-result/root left)
                                    (:research-execution-cell-result/root right)))))))
         vec)))

(defn- generic-work-projection [checkpoint]
  (mapv (fn [entry]
          (cond-> {:execution/work-root (:research-execution-cell/root entry)
                   :execution/work-status (:checkpoint/work-status entry)}
            (:research-execution-cell-result/root entry)
            (assoc :execution/result-root
                   (:research-execution-cell-result/root entry))))
        (:checkpoint/work checkpoint)))

(defn- compare-validated-checkpoints [baseline candidate baseline-lineage candidate-lineage]
  (let [baseline-validation (validate-checkpoint baseline)
        candidate-validation (validate-checkpoint candidate)]
    (when-not (:valid? baseline-validation)
      (throw (ex-info "Baseline checkpoint is invalid" baseline-validation)))
    (when-not (:valid? candidate-validation)
      (throw (ex-info "Candidate checkpoint is invalid" candidate-validation)))
    (let [generic-input (fn [checkpoint lineage]
                          (cond-> {:execution/checkpoint-root
                                   (:research-execution-checkpoint/root checkpoint)
                                   :execution/checkpoint-binding
                                   (:execution/checkpoint-binding checkpoint)
                                   :execution/work-projection
                                   (generic-work-projection checkpoint)}
                            (seq lineage)
                            (assoc :execution/lineage-verified? true
                                   :execution/lineage-roots
                                   (mapv :research-execution-checkpoint/root lineage))))
          generic-report (execution-checkpoint/compare-executions
                          (generic-input baseline baseline-lineage)
                          (generic-input candidate candidate-lineage))
          _ (when (= :invalid (:comparison/outcome generic-report))
              (throw (ex-info "Generic execution comparison rejected its inputs"
                              {:reason :invalid-execution-comparison
                               :comparison/errors (:comparison/errors generic-report)})))
          compatible? (= :comparable (:comparison/status generic-report))
          changes (if compatible? (work-changes baseline candidate) [])
          conflicting-changes (if compatible?
                                (conflicting-work-changes baseline candidate changes)
                                [])
          body (merge
                (select-keys generic-report
                             [:comparison/status :comparison/outcome
                              :comparison/evidence-complete? :comparison/incompatibilities
                              :comparison/incomplete-work? :comparison/lineage-relation
                              :comparison/baseline-lineage-roots
                              :comparison/candidate-lineage-roots
                              :comparison/shared-checkpoint-roots
                              :comparison/authority-changed?
                              :comparison/consumer-state-changed?])
                {:artifact/schema "research-execution-checkpoint-comparison.v1"
                 :comparison/baseline-root (:research-execution-checkpoint/root baseline)
                 :comparison/candidate-root (:research-execution-checkpoint/root candidate)
                 :comparison/work-changes changes
                 :comparison/conflicting-work conflicting-changes
                 :comparison/closure-changed?
                 (not= (:checkpoint/profile baseline) (:checkpoint/profile candidate))})
          rooted (assoc body :research-execution-checkpoint-comparison/root
                        (hash-ref/sha256-ref
                         (hc/domain-hash :research-execution-checkpoint-comparison-v1 body)))]
      rooted)))

(defn compare-checkpoints
  "Compare research execution state, authority and validated lineage.

   The two-argument form compares rooted checkpoint projections but reports
   :incomplete-evidence for lineage-dependent outcomes. The directory form
   loads and validates both persisted predecessor chains before classifying
   identity, succession or branching."
  ([baseline candidate]
   (compare-validated-checkpoints baseline candidate nil nil))
  ([directory baseline-root candidate-root]
   (let [baseline-lineage (load-lineage directory baseline-root)
         candidate-lineage (load-lineage directory candidate-root)]
     (compare-validated-checkpoints (peek baseline-lineage) (peek candidate-lineage)
                                   baseline-lineage candidate-lineage))))

(defn- projection [execution-manifest result-store]
  (let [result-store (result-store/frozen-view result-store)
        cells (:dispatch/cells execution-manifest)
        conflicts (result-store/conflicts result-store)
        entries (mapv (fn [cell]
                        (let [cell-root (:research-execution-cell/root cell)
                              stored (result-store/result-by-cell result-store cell-root)
                              retained-roots (cond-> (set (get conflicts cell-root))
                                               stored (conj (:research-execution-cell-result/root stored)))
                              retained-results (keep #(result-store/result-by-root result-store %)
                                                     retained-roots)
                              matching-results (->> retained-results
                                                    (filter #(runner/result-matches-cell? cell %))
                                                    (sort-by :research-execution-cell-result/root)
                                                    vec)
                              conflicting? (> (count matching-results) 1)
                              accepted-result (when (= 1 (count matching-results))
                                                (first matching-results))
                              rejected-results (->> retained-results
                                                    (keep (fn [result]
                                                            (let [result-root
                                                                  (:research-execution-cell-result/root result)]
                                                              (cond
                                                                (not (runner/result-matches-cell? cell result))
                                                                {:research-execution-cell-result/root result-root
                                                                 :checkpoint/rejection-reason
                                                                 :result-does-not-match-cell}

                                                                conflicting?
                                                                {:research-execution-cell-result/root result-root
                                                                 :checkpoint/rejection-reason :result-conflict}))))
                                                    (sort-by (juxt :research-execution-cell-result/root
                                                                   :checkpoint/rejection-reason))
                                                    vec)]
                          {:research-execution-cell/root cell-root
                           :checkpoint/work-status (cond conflicting? :conflicting
                                                         accepted-result :complete
                                                         :else :outstanding)
                           :research-execution-cell-result/root
                           (:research-execution-cell-result/root accepted-result)
                           :checkpoint/rejected-results rejected-results}))
                      (sort-by :research-execution-cell/root cells))]
    {:checkpoint/work entries
     :checkpoint/completed-cell-roots (->> entries (filter #(= :complete (:checkpoint/work-status %)))
                                           (mapv :research-execution-cell/root))
     :checkpoint/outstanding-cell-roots (->> entries (filter #(= :outstanding (:checkpoint/work-status %)))
                                             (mapv :research-execution-cell/root))
     :checkpoint/conflicting-cell-roots (->> entries (filter #(= :conflicting (:checkpoint/work-status %)))
                                             (mapv :research-execution-cell/root))}))

(defn- failure-evidence-matches-manifest? [execution-manifest receipts]
  (let [cells (into {} (map (juxt :research-execution-cell/root identity)
                            (:dispatch/cells execution-manifest)))
        manifest-root (:research-execution-manifest/root execution-manifest)]
    (every? (fn [receipt]
              (let [cell (get cells (:research-execution-cell/root receipt))]
                (and (distributed-failure/valid-receipt? receipt)
                     (= manifest-root (:research-execution-manifest/root receipt))
                     cell
                     (= (:workload/root cell) (:workload/root receipt))
                     (= (:policy-subject/root cell) (:policy-subject/root receipt))
                     (= (:distributed-experiment-profile/root cell)
                        (:distributed-experiment-profile/root receipt)))))
            receipts)))

(defn- recovery-projection-compatible? [checkpoint current result-store]
  (let [previous (into {} (map (juxt :research-execution-cell/root identity)
                               (:checkpoint/work checkpoint)))
        actual (into {} (map (juxt :research-execution-cell/root identity)
                             (:checkpoint/work current)))
        conflicts (result-store/conflicts result-store)
        unavailable (atom [])]
    (doseq [[cell-root prior] previous
            :let [now (get actual cell-root)
                  prior-status (:checkpoint/work-status prior)
                  current-status (:checkpoint/work-status now)
                  prior-result (:research-execution-cell-result/root prior)
                  current-rejected (set (:checkpoint/rejected-results now))]]
      (when-not now
        (throw (ex-info "Checkpoint work is absent from the frozen manifest"
                        {:reason :required-work-missing :cell/root cell-root})))
      (when-not (every? current-rejected (:checkpoint/rejected-results prior))
        (throw (ex-info "Previously rejected result evidence is no longer retained"
                        {:reason :rejected-result-evidence-unavailable
                         :cell/root cell-root
                         :rejected-results (:checkpoint/rejected-results prior)})))
      (case prior-status
        :complete
        (cond
          (and (= :complete current-status)
               (= prior-result (:research-execution-cell-result/root now))) nil

          (and (= :conflicting current-status)
               (contains? (get conflicts cell-root #{}) prior-result)) nil

          (= :outstanding current-status)
          (if (some #(= prior-result (:research-execution-cell-result/root %))
                    (:checkpoint/rejected-results now))
            (throw (ex-info "Previously completed result is retained but no longer valid for its cell"
                            {:reason :retained-result-invalid
                             :cell/root cell-root :result/root prior-result}))
            (swap! unavailable conj {:research-execution-cell/root cell-root
                                     :research-execution-cell-result/root prior-result
                                     :checkpoint/rejection-reason :result-unavailable}))

          (and (= :complete current-status)
               (not= prior-result (:research-execution-cell-result/root now)))
          (swap! unavailable into
                 [{:research-execution-cell/root cell-root
                   :research-execution-cell-result/root prior-result
                   :checkpoint/rejection-reason :result-unavailable}
                  {:research-execution-cell/root cell-root
                   :research-execution-cell-result/root
                   (:research-execution-cell-result/root now)
                   :checkpoint/rejection-reason :result-differs-from-checkpoint}])

          :else
          (throw (ex-info "Previously completed result was silently replaced"
                          {:reason :retained-result-replaced
                           :cell/root cell-root :result/root prior-result
                           :current-status current-status})))

        :conflicting
        (when-not (and (= :conflicting current-status)
                       (every? current-rejected (:checkpoint/rejected-results prior)))
          (throw (ex-info "Previously conflicting evidence is no longer retained"
                          {:reason :conflicting-evidence-unavailable :cell/root cell-root})))

        :outstanding nil
        (throw (ex-info "Checkpoint contains an unsupported work status"
                        {:reason :invalid-checkpoint-work-status
                         :cell/root cell-root :status prior-status}))))
    (if (seq @unavailable)
      (update current :checkpoint/work
              (fn [work]
                (mapv (fn [entry]
                        (let [new-rejections (->> @unavailable
                                                  (filter #(= (:research-execution-cell/root %)
                                                              (:research-execution-cell/root entry)))
                                                  (map #(select-keys % [:research-execution-cell-result/root
                                                                        :checkpoint/rejection-reason])))]
                          (if (seq new-rejections)
                            (cond-> (update entry :checkpoint/rejected-results
                                            (fn [existing]
                                              (->> (concat existing new-rejections)
                                                   (sort-by (juxt :research-execution-cell-result/root
                                                                  :checkpoint/rejection-reason))
                                                   vec)))
                              (some #(= :result-differs-from-checkpoint
                                        (:checkpoint/rejection-reason %)) new-rejections)
                              (assoc :checkpoint/work-status :conflicting
                                     :research-execution-cell-result/root nil))
                            entry)))
                      work)))
      current)))

(defn- unresolved-work-roots [execution-report projection]
  (->> (concat
        (->> (:execution/entries execution-report)
             (filter #(= :failed (:execution/status %)))
             (map :research-execution-cell/root))
        (:checkpoint/outstanding-cell-roots projection)
        (:checkpoint/conflicting-cell-roots projection))
       distinct
       sort
       vec))

(defn capture
  "Create a progress/closing checkpoint from validated stored results. Caller
   supplies the established start basis and the current fencing identity."
  [execution-manifest result-store {:keys [starting-basis-root state-root generation fence-root
                                           dependencies predecessor-root profile
                                           failure-receipts recovery-receipt-root]}]
  (let [validation (manifest/validate-manifest execution-manifest)
        declared-start (:checkpoint/starting-basis-root execution-manifest)
        declared-evidence-roots (:checkpoint/evidence-roots execution-manifest)
        starting-basis-root (or starting-basis-root declared-start)]
    (when-not (:valid? validation)
      (throw (ex-info "Cannot checkpoint an invalid execution manifest" validation)))
    (when (and declared-start (not= declared-start starting-basis-root))
      (throw (ex-info "Checkpoint starting basis differs from the frozen manifest"
                      {:declared declared-start :supplied starting-basis-root})))
    (when-not (and (root? starting-basis-root) (integer? generation) (not (neg? generation))
                   (root? fence-root) (map? dependencies)
                   (every? root? (vals dependencies))
                   (every? (fn [[dependency-id dependency-root]]
                             (= dependency-root (get dependencies dependency-id)))
                           declared-evidence-roots)
                   (or (nil? state-root) (root? state-root))
                   (or (nil? recovery-receipt-root) (root? recovery-receipt-root))
                   (or (nil? predecessor-root) (root? predecessor-root)))
      (throw (ex-info "Checkpoint basis, generation, fence, dependencies, or lineage is invalid" {})))
    (when (and predecessor-root (not (root? recovery-receipt-root)))
      (throw (ex-info "A successor checkpoint requires a recovery receipt"
                      {:predecessor/root predecessor-root})))
    (let [binding (execution-checkpoint/build-binding
                   {:manifest-root (:research-execution-manifest/root execution-manifest)
                    :starting-basis-root starting-basis-root
                    :state-root state-root
                    :generation generation
                    :fence-root fence-root
                    :dependencies dependencies
                    :predecessor-root predecessor-root})
          failure-receipts (->> failure-receipts
                                (sort-by :distributed-execution-failure-receipt/root)
                                vec)
          _ (when-not (failure-evidence-matches-manifest? execution-manifest failure-receipts)
              (throw (ex-info "Failure evidence is invalid or outside the frozen manifest" {})))
          checkpoint (cond-> (merge {:artifact/schema schema
                                     :checkpoint/profile (or profile :progress)
                                     :research-execution-manifest/root
                                     (:research-execution-manifest/root execution-manifest)
                                     :execution/checkpoint-binding binding
                                     :checkpoint/failure-receipts failure-receipts
                                     :checkpoint/failure-receipt-roots
                                     (mapv :distributed-execution-failure-receipt/root failure-receipts)}
                                    (projection execution-manifest result-store))
                      recovery-receipt-root
                      (assoc :checkpoint/recovery-receipt-root recovery-receipt-root))
          rooted (assoc checkpoint :research-execution-checkpoint/root (checkpoint-root checkpoint))]
      (when (and (= :closing profile)
                 (or (seq (:checkpoint/outstanding-cell-roots rooted))
                     (seq (:checkpoint/conflicting-cell-roots rooted))))
        (throw (ex-info "Cannot close execution with outstanding or conflicting work"
                        {:outstanding (:checkpoint/outstanding-cell-roots rooted)
                         :conflicting (:checkpoint/conflicting-cell-roots rooted)})))
      (when-not (:valid? (validate-checkpoint rooted))
        (throw (ex-info "Constructed checkpoint failed validation" (validate-checkpoint rooted))))
      rooted)))

(declare load-recovery-receipt load-checkpoint load-lineage)

(defn- recovery-projection-matches? [checkpoint recovery]
  (let [work (:checkpoint/work checkpoint)
        completed (into {} (map (juxt :execution/work-root :execution/result-root)
                                (:recovery/completed-results recovery)))
        outstanding (set (:recovery/outstanding-work-roots recovery))
        conflicting (set (:recovery/conflicting-work-roots recovery))
        rejected-by-work (group-by :execution/work-root
                                   (:recovery/rejected-results recovery))
        known-work (into #{} (concat (keys completed) outstanding conflicting))]
    (and (= (:research-execution-manifest/root checkpoint)
            (:execution/manifest-root recovery))
         (= known-work (into #{} (map :research-execution-cell/root work)))
         (every? (fn [entry]
                   (let [work-root (:research-execution-cell/root entry)
                         result-root (:research-execution-cell-result/root entry)
                         expected-status (cond
                                           (contains? completed work-root) :complete
                                           (contains? outstanding work-root) :outstanding
                                           (contains? conflicting work-root) :conflicting)
                         expected-rejections
                         (->> (get rejected-by-work work-root [])
                              (map (fn [rejection]
                                     {:research-execution-cell-result/root
                                      (:execution/result-root rejection)
                                      :checkpoint/rejection-reason
                                      (:recovery/rejection-reason rejection)}))
                              (sort-by (juxt :research-execution-cell-result/root
                                             :checkpoint/rejection-reason))
                              vec)]
                     (and (= expected-status (:checkpoint/work-status entry))
                          (= (get completed work-root) result-root)
                          (= expected-rejections (:checkpoint/rejected-results entry)))))
                 work))))

(defn- recovery-receipt-matches-checkpoint? [checkpoint recovery]
  (let [binding (:execution/checkpoint-binding checkpoint)]
    (and (= (:checkpoint/predecessor-root binding)
            (:execution/checkpoint-root recovery))
         (= (:research-execution-manifest/root checkpoint)
            (:execution/manifest-root recovery))
         (= (:execution/manifest-root binding)
            (:execution/manifest-root recovery))
         (= (:checkpoint/dependencies binding)
            (:recovery/semantic-dependencies recovery))
         (= (:checkpoint/generation binding)
            (:recovery/generation recovery))
         (= (:checkpoint/fence-root binding)
            (:recovery/fence-root recovery))
         (recovery-projection-matches? checkpoint recovery))))

(defn- checkpoint-progression-compatible? [previous successor]
  (let [before (into {} (map (juxt :research-execution-cell/root identity)
                             (:checkpoint/work previous)))
        after (into {} (map (juxt :research-execution-cell/root identity)
                            (:checkpoint/work successor)))
        rejection-keys (fn [entry]
                         (set (map (juxt :research-execution-cell-result/root
                                         :checkpoint/rejection-reason)
                                   (:checkpoint/rejected-results entry))))]
    (and (= (set (keys before)) (set (keys after)))
         (every? (set (:checkpoint/failure-receipt-roots successor))
                 (:checkpoint/failure-receipt-roots previous))
         (every? (fn [[cell-root prior]]
                   (let [current (get after cell-root)
                         prior-status (:checkpoint/work-status prior)
                         current-status (:checkpoint/work-status current)
                         prior-result (:research-execution-cell-result/root prior)
                         current-result (:research-execution-cell-result/root current)
                         current-rejections (rejection-keys current)]
                     (and (every? current-rejections (rejection-keys prior))
                          (case prior-status
                            :complete
                            (case current-status
                              :complete (= prior-result current-result)
                              :outstanding
                              (contains? current-rejections
                                         [prior-result :result-unavailable])
                              :conflicting
                              (or (contains? current-rejections
                                             [prior-result :result-conflict])
                                  (contains? current-rejections
                                             [prior-result :result-differs-from-checkpoint]))
                              false)
                            :conflicting
                            (and (= :conflicting current-status)
                                 (every? current-rejections
                                         (rejection-keys prior)))
                            :outstanding true
                            false))))
                 before))))

(defn persist!
  "Persist a checkpoint immutably under its content root."
  [directory checkpoint]
  (let [validation (validate-checkpoint checkpoint)]
    (when-not (:valid? validation)
      (throw (ex-info "Cannot persist invalid checkpoint" validation)))
    (when-let [recovery-root (:checkpoint/recovery-receipt-root checkpoint)]
      (let [receipt (load-recovery-receipt directory recovery-root)]
        (when-not (recovery-receipt-matches-checkpoint? checkpoint receipt)
          (throw (ex-info "Checkpoint recovery receipt does not bind its predecessor"
                          {:checkpoint/root (:research-execution-checkpoint/root checkpoint)
                           :recovery-receipt/root recovery-root})))))
    (when-let [predecessor-root (get-in checkpoint
                                        [:execution/checkpoint-binding
                                         :checkpoint/predecessor-root])]
      (let [previous (peek (load-lineage directory predecessor-root))
            previous-binding (:execution/checkpoint-binding previous)
            binding (:execution/checkpoint-binding checkpoint)
            recovery-root (:checkpoint/recovery-receipt-root checkpoint)
            recovery (when recovery-root (load-recovery-receipt directory recovery-root))
            authority-bound-by-recovery? (and recovery
                                       (>= (:checkpoint/generation binding)
                                           (:checkpoint/generation previous-binding))
                                       (or (> (:checkpoint/generation binding)
                                              (:checkpoint/generation previous-binding))
                                           (= (:checkpoint/fence-root binding)
                                              (:checkpoint/fence-root previous-binding)))
                                       (= predecessor-root (:execution/checkpoint-root recovery))
                                       (= (:execution/checkpoint-binding-root previous-binding)
                                          (:execution/checkpoint-binding-root recovery))
                                       (= (:execution/manifest-root previous-binding)
                                          (:execution/manifest-root recovery))
                                       (= (:checkpoint/dependencies previous-binding)
                                          (:recovery/semantic-dependencies recovery))
                       (recovery-projection-matches? checkpoint recovery)
                                       (= (:checkpoint/generation binding)
                                          (:recovery/generation recovery))
                                       (= (:checkpoint/fence-root binding)
                                          (:recovery/fence-root recovery)))]
        (when-not (and (= (:research-execution-manifest/root checkpoint)
                          (:research-execution-manifest/root previous))
                       (= (:checkpoint/starting-basis-root binding)
                          (:checkpoint/starting-basis-root previous-binding))
                       (= (:checkpoint/dependencies binding)
                          (:checkpoint/dependencies previous-binding))
                       (checkpoint-progression-compatible? previous checkpoint)
                       (not= :closing (:checkpoint/profile previous))
                       authority-bound-by-recovery?)
          (throw (ex-info "Checkpoint successor changes its basis or authority without valid lineage"
                          {:checkpoint/root (:research-execution-checkpoint/root checkpoint)
                           :predecessor/root predecessor-root
                           :recovery-receipt/root recovery-root})))))
    (let [hex (subs (:research-execution-checkpoint/root checkpoint) (count "sha256:"))
          dir (io/file directory hex)
          target (io/file dir "checkpoint.edn")
          temp (io/file dir (str ".checkpoint.tmp-" (UUID/randomUUID)))
          payload (pr-str checkpoint)]
      (.mkdirs dir)
      (spit temp payload)
      (try
        (Files/createLink (.toPath target) (.toPath temp))
        (catch java.nio.file.FileAlreadyExistsException _
          (when-not (= payload (slurp target))
            (throw (ex-info "Checkpoint root is bound to different content"
                            {:checkpoint/root (:research-execution-checkpoint/root checkpoint)}))))
        (finally (Files/deleteIfExists (.toPath temp))))
      {:checkpoint/ref (str hex "/checkpoint.edn")
       :research-execution-checkpoint/root (:research-execution-checkpoint/root checkpoint)})))

(defn load-checkpoint [directory checkpoint-root-ref]
  (let [hex (when (root? checkpoint-root-ref)
              (subs checkpoint-root-ref (count "sha256:")))
        file (when hex (io/file directory hex "checkpoint.edn"))]
    (when-not (and file (.isFile file))
      (throw (ex-info "Checkpoint artifact is unavailable" {:checkpoint/root checkpoint-root-ref})))
    (let [checkpoint (edn/read-string (slurp file))]
      (when-not (and (:valid? (validate-checkpoint checkpoint))
                     (= checkpoint-root-ref (:research-execution-checkpoint/root checkpoint)))
        (throw (ex-info "Retained checkpoint failed root validation"
                        {:checkpoint/root checkpoint-root-ref
                         :validation (validate-checkpoint checkpoint)})))
      (when-let [recovery-root (:checkpoint/recovery-receipt-root checkpoint)]
        (let [receipt (load-recovery-receipt directory recovery-root)]
          (when-not (recovery-receipt-matches-checkpoint? checkpoint receipt)
            (throw (ex-info "Checkpoint recovery receipt does not bind its predecessor"
                            {:checkpoint/root checkpoint-root-ref
                             :recovery-receipt/root recovery-root})))))
      checkpoint)))

(defn persist-failure-receipt!
  "Persist a validated distributed failure receipt immutably by its content root."
  [directory receipt]
  (when-not (distributed-failure/valid-receipt? receipt)
    (throw (ex-info "Cannot persist invalid distributed failure evidence" {})))
  (let [hex (subs (:distributed-execution-failure-receipt/root receipt)
                  (count "sha256:"))
        dir (io/file directory "failure-receipts" hex)
        target (io/file dir "receipt.edn")
        temp (io/file dir (str ".receipt.tmp-" (UUID/randomUUID)))
        payload (pr-str receipt)]
    (.mkdirs dir)
    (spit temp payload)
    (try
      (Files/createLink (.toPath target) (.toPath temp))
      (catch java.nio.file.FileAlreadyExistsException _
        (when-not (= payload (slurp target))
          (throw (ex-info "Failure receipt root is bound to different content"
                          {:failure-receipt/root
                           (:distributed-execution-failure-receipt/root receipt)}))))
      (finally (Files/deleteIfExists (.toPath temp))))
    {:failure-receipt/ref (str "failure-receipts/" hex "/receipt.edn")
     :distributed-execution-failure-receipt/root
     (:distributed-execution-failure-receipt/root receipt)}))

(defn load-failure-receipts
  "Load and validate every incrementally retained distributed failure receipt."
  [directory]
  (->> (file-seq (io/file directory "failure-receipts"))
       (filter #(and (.isFile %) (= "receipt.edn" (.getName %))))
       (mapv (fn [file]
               (let [receipt (edn/read-string (slurp file))
                     expected (io/file directory "failure-receipts"
                                       (subs (:distributed-execution-failure-receipt/root receipt)
                                             (count "sha256:")) "receipt.edn")]
                 (when-not (and (distributed-failure/valid-receipt? receipt)
                                (= (.getCanonicalFile file) (.getCanonicalFile expected)))
                   (throw (ex-info "Retained failure receipt failed validation"
                                   {:file (.getPath file)})))
                 receipt)))
       (sort-by :distributed-execution-failure-receipt/root)
       vec))

(defn load-lineage
  "Load a checkpoint and every immutable predecessor, validating each root and
   ensuring the chain remains within one manifest and starting basis. Authority
   may advance only through a recovery receipt bound to the predecessor."
  [directory checkpoint-root-ref]
  (loop [root-ref checkpoint-root-ref seen #{} lineage []]
    (when (contains? seen root-ref)
      (throw (ex-info "Checkpoint lineage contains a cycle" {:checkpoint/root root-ref})))
    (let [checkpoint (load-checkpoint directory root-ref)
          binding (:execution/checkpoint-binding checkpoint)
          previous-root (:checkpoint/predecessor-root binding)
          next-lineage (conj lineage checkpoint)]
      (if-not previous-root
        (vec (reverse next-lineage))
        (let [previous (load-checkpoint directory previous-root)
              previous-binding (:execution/checkpoint-binding previous)
              recovery-root (:checkpoint/recovery-receipt-root checkpoint)
              recovery (when recovery-root (load-recovery-receipt directory recovery-root))]
          (when-not (and recovery
                         (= (:research-execution-manifest/root checkpoint)
                            (:research-execution-manifest/root previous))
                         (= previous-root (:execution/checkpoint-root recovery))
                         (= (:execution/checkpoint-binding-root previous-binding)
                            (:execution/checkpoint-binding-root recovery))
                         (= (:execution/manifest-root previous-binding)
                            (:execution/manifest-root recovery))
                         (= (:checkpoint/dependencies previous-binding)
                            (:recovery/semantic-dependencies recovery))
                         (recovery-projection-matches? checkpoint recovery)
                         (= (:checkpoint/starting-basis-root binding)
                            (:checkpoint/starting-basis-root previous-binding))
                         (= (:checkpoint/dependencies binding)
                            (:checkpoint/dependencies previous-binding))
                         (checkpoint-progression-compatible? previous checkpoint)
                         (and (>= (:checkpoint/generation binding)
                                  (:checkpoint/generation previous-binding))
                              (or (> (:checkpoint/generation binding)
                                     (:checkpoint/generation previous-binding))
                                  (= (:checkpoint/fence-root binding)
                                     (:checkpoint/fence-root previous-binding)))
                              (= (:checkpoint/generation binding)
                                 (:recovery/generation recovery))
                              (= (:checkpoint/fence-root binding)
                                 (:recovery/fence-root recovery)))
                         (not= :closing (:checkpoint/profile previous)))
            (throw (ex-info "Checkpoint lineage changes execution basis or reopens closure"
                            {:checkpoint/root root-ref
                             :predecessor/root previous-root})))
          (recur previous-root (conj seen root-ref) next-lineage))))))

(defn persist-recovery-receipt!
  "Persist validated generic recovery evidence immutably by its content root."
  [directory receipt]
  (let [validation (execution-checkpoint/valid-recovery-receipt? receipt)]
    (when-not (:valid? validation)
      (throw (ex-info "Cannot persist invalid recovery evidence" validation)))
    (let [hex (subs (:execution/recovery-receipt-root receipt) (count "sha256:"))
          dir (io/file directory hex)
          target (io/file dir "recovery-receipt.edn")
          temp (io/file dir (str ".recovery-receipt.tmp-" (UUID/randomUUID)))
          payload (pr-str receipt)]
      (.mkdirs dir)
      (spit temp payload)
      (try
        (Files/createLink (.toPath target) (.toPath temp))
        (catch java.nio.file.FileAlreadyExistsException _
          (when-not (= payload (slurp target))
            (throw (ex-info "Recovery receipt root is bound to different content"
                            {:recovery-receipt/root
                             (:execution/recovery-receipt-root receipt)}))))
        (finally (Files/deleteIfExists (.toPath temp))))
      {:recovery-receipt/ref (str hex "/recovery-receipt.edn")
       :execution/recovery-receipt-root (:execution/recovery-receipt-root receipt)})))

(defn load-recovery-receipt [directory receipt-root]
  (let [hex (when (root? receipt-root) (subs receipt-root (count "sha256:")))
        file (when hex (io/file directory hex "recovery-receipt.edn"))]
    (when-not (and file (.isFile file))
      (throw (ex-info "Recovery evidence is unavailable" {:recovery-receipt/root receipt-root})))
    (let [receipt (edn/read-string (slurp file))
          validation (execution-checkpoint/valid-recovery-receipt? receipt)]
      (when-not (and (:valid? validation)
                     (= receipt-root (:execution/recovery-receipt-root receipt)))
        (throw (ex-info "Retained recovery evidence failed root validation"
                        {:recovery-receipt/root receipt-root :validation validation})))
      receipt)))

(defn- validate-recovery-basis! [checkpoint execution-manifest state-root dependencies]
  (let [cp-validation (validate-checkpoint checkpoint)
        manifest-validation (manifest/validate-manifest execution-manifest)]
    (when-not (:valid? cp-validation)
      (throw (ex-info "Recovery checkpoint is invalid" cp-validation)))
    (when-not (:valid? manifest-validation)
      (throw (ex-info "Recovery manifest is invalid" manifest-validation)))
    (when-not (failure-evidence-matches-manifest?
               execution-manifest (:checkpoint/failure-receipts checkpoint))
      (throw (ex-info "Checkpoint failure evidence is not bound to the recovery manifest"
                      {:reason :failure-evidence-mismatch})))
    (when-not (= (:research-execution-manifest/root checkpoint)
                 (:research-execution-manifest/root execution-manifest))
      (throw (ex-info "Recovery manifest differs from checkpoint"
                      {:reason :manifest-mismatch})))
    (when (and (:checkpoint/starting-basis-root execution-manifest)
               (not= (:checkpoint/starting-basis-root execution-manifest)
                     (get-in checkpoint [:execution/checkpoint-binding
                                         :checkpoint/starting-basis-root])))
      (throw (ex-info "Recovery starting basis differs from the frozen manifest"
                      {:reason :starting-basis-mismatch})))
    (let [binding (:execution/checkpoint-binding checkpoint)]
      (when-not (execution-checkpoint/recovery-compatible?
                 binding
                 {:manifest-root (:research-execution-manifest/root execution-manifest)
                  :starting-basis-root (or (:checkpoint/starting-basis-root execution-manifest)
                                           (:checkpoint/starting-basis-root binding))
                  :state-root state-root
                  :generation (:checkpoint/generation binding)
                  :fence-root (:checkpoint/fence-root binding)
                  :dependencies dependencies})
        (throw (ex-info "Recovery basis or semantic dependencies differ from checkpoint"
                        {:reason :recovery-authority-mismatch})))))
  checkpoint)

(defn recover
  "Revalidate the manifest, authority tuple, and every retained result before
   deriving work status. Explicit generation/fence/dependencies come from the
   current coordinator or caller. A filesystem store may issue its next local
   fence when both generation and fence are omitted."
  [checkpoint execution-manifest result-store
   {:keys [state-root generation fence-root dependencies
           result-inventory-root reexecuted-work-roots claim-authority?]
    :or {claim-authority? true}}]
  (validate-recovery-basis! checkpoint execution-manifest state-root dependencies)
  (let [authority (let [binding (:execution/checkpoint-binding checkpoint)
                          local-claim? (and claim-authority? (:directory result-store)
                                            (nil? generation) (nil? fence-root))
                          _ (when local-claim?
                              (when-not (execution-checkpoint/recovery-compatible?
                                         binding
                                         {:manifest-root (:research-execution-manifest/root execution-manifest)
                                          :starting-basis-root (or (:checkpoint/starting-basis-root execution-manifest)
                                                                   (:checkpoint/starting-basis-root binding))
                                          :state-root state-root
                                          :generation (inc (:checkpoint/generation binding))
                                          :fence-root (:checkpoint/fence-root binding)
                                          :dependencies dependencies})
                                (throw (ex-info "Recovery basis or semantic dependencies differ from checkpoint"
                                                {:reason :recovery-authority-mismatch}))))
                          issued-authority (when local-claim?
                                             (:authority
                                              (result-store/claim-next-authority!
                                               result-store
                                               (inc (:checkpoint/generation binding)))))
                          generation (or generation (:checkpoint/generation issued-authority))
                          fence-root (or fence-root (:checkpoint/fence-root issued-authority))
                          authority {:manifest-root (:research-execution-manifest/root execution-manifest)
                                     :starting-basis-root (or (:checkpoint/starting-basis-root execution-manifest)
                                                              (:checkpoint/starting-basis-root binding))
                                     :state-root state-root
                                     :generation generation
                                     :fence-root fence-root
                                     :dependencies dependencies}]
                      (when-not (execution-checkpoint/recovery-compatible? binding authority)
                        (throw (ex-info "Recovery authority or semantic dependencies differ from checkpoint"
                                        {:reason :recovery-authority-mismatch})))
                      (when (and claim-authority? (:directory result-store))
                        (result-store/claim-authority! result-store
                                                       {:generation generation :fence-root fence-root}))
                      authority)
          generation (:generation authority)
          fence-root (:fence-root authority)
          source-view (result-store/frozen-view result-store)
          snapshot-root (or result-inventory-root
                            (when (:directory result-store)
                              (let [snapshot (result-store/build-snapshot source-view)]
                                (result-store/persist-snapshot! result-store snapshot)
                                (:result-store/snapshot-root snapshot))))
          projection-store (if result-inventory-root
                            (result-store/store-from-snapshot
                             (:directory result-store) result-inventory-root)
                            source-view)
          current (recovery-projection-compatible?
                   checkpoint (projection execution-manifest projection-store) projection-store)]
      (when (and claim-authority? (:directory result-store))
        (result-store/claim-authority! result-store
                                       {:generation generation :fence-root fence-root}))
      (let [binding (:execution/checkpoint-binding checkpoint)
            receipt (execution-checkpoint/build-recovery-receipt
                     (:research-execution-checkpoint/root checkpoint)
                     binding
                     {:recovery-generation generation
                      :recovery-fence-root fence-root
                      :result-inventory-root snapshot-root
                      :completed-results
                      (mapv (fn [entry]
                              {:execution/work-root (:research-execution-cell/root entry)
                               :execution/result-root (:research-execution-cell-result/root entry)})
                            (filter #(= :complete (:checkpoint/work-status %))
                                    (:checkpoint/work current)))
                      :rejected-results
                      (mapcat (fn [entry]
                                (map (fn [rejected]
                                       {:execution/work-root
                                        (:research-execution-cell/root entry)
                                        :execution/result-root
                                        (:research-execution-cell-result/root rejected)
                                        :recovery/rejection-reason
                                        (:checkpoint/rejection-reason rejected)})
                                     (:checkpoint/rejected-results entry)))
                              (:checkpoint/work current))
                      :outstanding-work-roots (:checkpoint/outstanding-cell-roots current)
                      :conflicting-work-roots (:checkpoint/conflicting-cell-roots current)
                      :reexecuted-work-roots reexecuted-work-roots})]
        (assoc current
               :checkpoint/closed? (= :closing (:checkpoint/profile checkpoint))
               :checkpoint/recovery-root (:research-execution-checkpoint/root checkpoint)
               :execution/recovery-receipt receipt
               :result-store projection-store))))

(defn resume
  "Execute only outstanding cells through the normal research executor and
   retain every successful result before returning an updated projection."
  ([checkpoint execution-manifest scope result-store authority]
   (resume checkpoint execution-manifest scope result-store authority :sequential {}))
  ([checkpoint execution-manifest scope result-store authority executor-kind options]
   (when (= :closing (:checkpoint/profile checkpoint))
     (throw (ex-info "A closing checkpoint cannot be reopened" {:reason :checkpoint-closed})))
   (let [recovered (recover checkpoint execution-manifest result-store authority)]
     (when (seq (:checkpoint/conflicting-cell-roots recovered))
       (throw (ex-info "Execution recovery found contested completed work"
                       {:reason :recovery-result-conflict
                        :cell-roots (:checkpoint/conflicting-cell-roots recovered)
                        :recovery-receipt-root
                        (:execution/recovery-receipt-root
                         (:execution/recovery-receipt recovered))})))
     (let [outstanding (set (:checkpoint/outstanding-cell-roots recovered))
           cells (filterv #(contains? outstanding (:research-execution-cell/root %))
                          (:dispatch/cells execution-manifest))
           caller-on-entry (:on-entry options)
           options (assoc options :on-entry
                          (fn [entry]
                            (when (= :complete (:execution/status entry))
                              (result-store/put-result! result-store (:result entry)))
                            (when caller-on-entry (caller-on-entry entry))))
           report (executor/execute-cells execution-manifest cells scope
                                          executor-kind options)
           reexecuted-work-roots (->> (:execution/entries report)
                                      (map :research-execution-cell/root)
                                      distinct
                                      sort
                                      vec)
           post-resume-recovery (recover checkpoint execution-manifest result-store
                                         (assoc authority
                                                :reexecuted-work-roots reexecuted-work-roots))
           projection (select-keys post-resume-recovery
                                   [:checkpoint/work :checkpoint/completed-cell-roots
                                    :checkpoint/outstanding-cell-roots
                                    :checkpoint/conflicting-cell-roots])
           incomplete (unresolved-work-roots report projection)]
       {:execution/report report
        :execution/outcome (if (seq incomplete) :incomplete :complete)
        :execution/incomplete-work-roots incomplete
        :execution/reexecuted-work-roots reexecuted-work-roots
        :checkpoint/projection projection
        :execution/recovery-receipt (:execution/recovery-receipt post-resume-recovery)
        :checkpoint/failure-receipts
        (->> (:execution/entries report)
             (mapcat :distributed-execution-failure-receipts)
             (filter distributed-failure/valid-receipt?)
             (reduce (fn [by-root receipt]
                       (assoc by-root (:distributed-execution-failure-receipt/root receipt) receipt))
                     (sorted-map))
             vals
             vec)}))))

(defn resume-persisted!
  "Reopen retained local artifacts, resume outstanding cells, and persist the
   successor checkpoint. Repeated invocation is safe: exact stored results are
   idempotent and the predecessor checkpoint remains immutable."
  [result-directory checkpoint-directory checkpoint-root-ref execution-manifest
   scope authority {:keys [executor-kind executor-options profile]
                   :or {executor-kind :sequential executor-options {} profile :progress}}]
  (let [store (result-store/filesystem-store result-directory)
        checkpoint (peek (load-lineage checkpoint-directory checkpoint-root-ref))
        _ (when (= :closing (:checkpoint/profile checkpoint))
            (throw (ex-info "A closing checkpoint cannot be reopened"
                            {:reason :checkpoint-closed})))
        _ (validate-recovery-basis! checkpoint execution-manifest
                                    (:state-root authority) (:dependencies authority))
        authority (if (and (nil? (:generation authority))
                           (nil? (:fence-root authority)))
                    (let [issued (:authority
                                  (result-store/claim-next-authority!
                                   store
                                   (inc (get-in checkpoint
                                                [:execution/checkpoint-binding
                                                 :checkpoint/generation]))))]
                      {:generation (:checkpoint/generation issued)
                       :fence-root (:checkpoint/fence-root issued)
                       :state-root (:state-root authority)
                       :dependencies (:dependencies authority)})
                    authority)
        authority-validation (when-not (and (:generation authority) (:fence-root authority))
                               (throw (ex-info "Resume authority requires both generation and fence root"
                                               {:reason :incomplete-execution-authority})))
        authority-claim (result-store/claim-authority! store
                                                       {:generation (:generation authority)
                                                        :fence-root (:fence-root authority)})
        initial-recovery (recover checkpoint execution-manifest store authority)
        initial-recovery-persisted (persist-recovery-receipt!
                                    checkpoint-directory
                                    (:execution/recovery-receipt initial-recovery))
        _ (when (seq (:checkpoint/conflicting-cell-roots initial-recovery))
            (throw (ex-info "Persisted recovery evidence reports contested completed work"
                            {:reason :recovery-result-conflict
                             :cell-roots (:checkpoint/conflicting-cell-roots initial-recovery)
                             :recovery-receipt-root
                             (get-in initial-recovery
                                     [:execution/recovery-receipt
                                      :execution/recovery-receipt-root])
                             :recovery-evidence initial-recovery-persisted})))
        caller-on-entry (:on-entry executor-options)
        executor-options (assoc executor-options :on-entry
                                (fn [entry]
                                  (doseq [receipt (:distributed-execution-failure-receipts entry)]
                                    (when (distributed-failure/valid-receipt? receipt)
                                      (persist-failure-receipt! checkpoint-directory receipt)))
                                  (when caller-on-entry (caller-on-entry entry))))
        resumed (resume checkpoint execution-manifest scope store authority
                        executor-kind executor-options)
        execution-report (:execution/report resumed)
        execution-projection (:checkpoint/projection resumed)
        incomplete-work-roots (unresolved-work-roots execution-report execution-projection)
        post-resume-recovery (recover checkpoint execution-manifest store
                                      (assoc authority :reexecuted-work-roots
                                             (:execution/reexecuted-work-roots resumed)))
        recovery-receipt (:execution/recovery-receipt post-resume-recovery)
        recovery-persisted (persist-recovery-receipt! checkpoint-directory recovery-receipt)
        _ (when (seq (:checkpoint/conflicting-cell-roots post-resume-recovery))
            (throw (ex-info "Post-resume evidence reports contested completed work"
                            {:reason :recomputed-result-mismatch
                             :cell-roots (:checkpoint/conflicting-cell-roots post-resume-recovery)
                             :recovery-receipt-root
                             (:execution/recovery-receipt-root recovery-receipt)
                             :recovery-evidence recovery-persisted})))
        binding (:execution/checkpoint-binding checkpoint)
        failure-receipts (->> (concat (:checkpoint/failure-receipts checkpoint)
                                      (load-failure-receipts checkpoint-directory)
                                      (:checkpoint/failure-receipts resumed))
                              (filter #(= (:research-execution-manifest/root execution-manifest)
                                          (:research-execution-manifest/root %)))
                              (reduce (fn [by-root receipt]
                                        (assoc by-root
                                               (:distributed-execution-failure-receipt/root receipt)
                                               receipt))
                                      (sorted-map))
                              vals
                              vec)
        _ (when (and (= :closing profile)
                     (or (seq incomplete-work-roots)
                         (seq (:checkpoint/outstanding-cell-roots post-resume-recovery))))
            (throw (ex-info "Closing checkpoint cannot be published while execution is incomplete"
                            {:reason :checkpoint-execution-incomplete
                             :incomplete-work-roots incomplete-work-roots
                             :cell-roots (:checkpoint/outstanding-cell-roots post-resume-recovery)
                             :recovery-receipt-root
                             (:execution/recovery-receipt-root recovery-receipt)
                             :recovery-evidence recovery-persisted})))
        successor (capture execution-manifest store
                           {:starting-basis-root (:checkpoint/starting-basis-root binding)
                            :state-root (:checkpoint/state-root binding)
                            :generation (:recovery/generation recovery-receipt)
                            :fence-root (:recovery/fence-root recovery-receipt)
                            :dependencies (:checkpoint/dependencies binding)
                            :predecessor-root (:research-execution-checkpoint/root checkpoint)
                            :recovery-receipt-root (:execution/recovery-receipt-root recovery-receipt)
                            :failure-receipts failure-receipts
                            :profile profile})
        persisted (persist! checkpoint-directory successor)]
    {:execution/report execution-report
     :execution/outcome (if (seq incomplete-work-roots) :incomplete :complete)
     :execution/incomplete-work-roots incomplete-work-roots
     :checkpoint/projection execution-projection
     :execution/recovery-receipt recovery-receipt
     :recovery-evidence/persisted recovery-persisted
     :recovery-evidence/initially-persisted initial-recovery-persisted
     :checkpoint/successor successor
     :checkpoint/persisted persisted
     :result-store store}))
