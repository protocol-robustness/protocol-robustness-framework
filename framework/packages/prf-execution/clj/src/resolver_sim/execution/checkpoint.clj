(ns resolver-sim.execution.checkpoint
  "Shared execution checkpoint bindings.

   This namespace defines only the generic execution basis and authority
   reference. Consumers retain ownership of state projections and semantics."
  (:require [clojure.set :as set]
            [prf.canonical.hash :as canonical-hash]
            [prf.canonical.reference :as hash-ref]))

(def ^:const schema "execution-checkpoint-binding.v1")
(def ^:const recovery-receipt-schema "execution-recovery-receipt.v1")
(def ^:private required-roots
  [:execution/manifest-root :checkpoint/starting-basis-root :checkpoint/fence-root])

(defn binding-root [binding]
  (hash-ref/sha256-ref
   (canonical-hash/domain-hash "PRF_EXECUTION_CHECKPOINT_BINDING_V1"
                               (dissoc binding :execution/checkpoint-binding-root))))

(defn valid-binding? [binding]
  (let [errors (cond-> []
                 (not= schema (:artifact/schema binding))
                 (conj :execution-checkpoint/unsupported-binding-schema)
                 (not (every? #(hash-ref/valid-sha256-ref? (get binding %)) required-roots))
                 (conj :execution-checkpoint/invalid-root-binding)
                 (and (:checkpoint/state-root binding)
                      (not (hash-ref/valid-sha256-ref? (:checkpoint/state-root binding))))
                 (conj :execution-checkpoint/invalid-consumer-state-root)
                 (not (and (integer? (:checkpoint/generation binding))
                           (not (neg? (:checkpoint/generation binding)))))
                 (conj :execution-checkpoint/invalid-generation)
                 (not (and (map? (:checkpoint/dependencies binding))
                           (every? hash-ref/valid-sha256-ref?
                                   (vals (:checkpoint/dependencies binding)))))
                 (conj :execution-checkpoint/invalid-dependencies)
                 (and (:checkpoint/predecessor-root binding)
                      (not (hash-ref/valid-sha256-ref? (:checkpoint/predecessor-root binding))))
                 (conj :execution-checkpoint/invalid-predecessor)
                 (not= (:execution/checkpoint-binding-root binding)
                       (try (binding-root binding) (catch Exception _ nil)))
                 (conj :execution-checkpoint/binding-root-mismatch))]
    {:valid? (empty? errors) :errors errors}))

(defn build-binding
  "Commit the generic execution basis, lineage and current fencing identity."
  [{:keys [manifest-root starting-basis-root state-root generation fence-root dependencies predecessor-root]}]
  (let [binding (cond-> {:artifact/schema schema
                         :execution/manifest-root manifest-root
                         :checkpoint/starting-basis-root starting-basis-root
                         :checkpoint/generation generation
                         :checkpoint/fence-root fence-root
                         :checkpoint/dependencies (into (sorted-map) dependencies)
                         :checkpoint/predecessor-root predecessor-root}
                  state-root (assoc :checkpoint/state-root state-root))
        rooted (assoc binding :execution/checkpoint-binding-root (binding-root binding))
        validation (valid-binding? rooted)]
    (when-not (:valid? validation)
      (throw (ex-info "Invalid execution checkpoint binding" validation)))
    rooted))

(defn recovery-compatible?
  "Check the persisted basis and permit only a monotonic authority advance."
  [binding {:keys [manifest-root starting-basis-root state-root generation fence-root dependencies]}]
  (and (:valid? (valid-binding? binding))
       (= manifest-root (:execution/manifest-root binding))
       (= starting-basis-root (:checkpoint/starting-basis-root binding))
       (= state-root (:checkpoint/state-root binding))
       (integer? generation)
       (>= generation (:checkpoint/generation binding))
       (hash-ref/valid-sha256-ref? fence-root)
       (or (> generation (:checkpoint/generation binding))
           (= fence-root (:checkpoint/fence-root binding)))
       (= dependencies (:checkpoint/dependencies binding))))

(defn recovery-receipt-root [receipt]
  (hash-ref/sha256-ref
   (canonical-hash/domain-hash "PRF_EXECUTION_RECOVERY_RECEIPT_V1"
                               (dissoc receipt :execution/recovery-receipt-root))))

(defn valid-recovery-receipt? [receipt]
  (let [completed (:recovery/completed-results receipt)
        rejected (or (:recovery/rejected-results receipt) [])
        completed-work-roots (mapv :execution/work-root completed)
        outstanding (:recovery/outstanding-work-roots receipt)
        conflicting (:recovery/conflicting-work-roots receipt)
        reexecuted (:recovery/reexecuted-work-roots receipt)
        snapshot-root (:recovery/result-inventory-root receipt)
        all-work-roots (concat completed-work-roots outstanding conflicting)
        valid-root-list? (fn [roots]
                           (and (vector? roots)
                                (= roots (vec (sort (distinct roots))))
                                (every? hash-ref/valid-sha256-ref? roots)))
        errors (cond-> []
                 (not= recovery-receipt-schema (:artifact/schema receipt))
                 (conj :execution-recovery-receipt/unsupported-schema)
                 (not (every? #(hash-ref/valid-sha256-ref? (get receipt %))
                              [:execution/checkpoint-root :execution/manifest-root
                               :execution/checkpoint-binding-root :recovery/fence-root]))
                 (conj :execution-recovery-receipt/invalid-roots)
                 (not (and (integer? (:recovery/generation receipt))
                           (not (neg? (:recovery/generation receipt)))))
                 (conj :execution-recovery-receipt/invalid-generation)
                 (not (and (map? (:recovery/semantic-dependencies receipt))
                           (every? hash-ref/valid-sha256-ref?
                                   (vals (:recovery/semantic-dependencies receipt)))))
                 (conj :execution-recovery-receipt/invalid-dependencies)
                 (and snapshot-root
                      (not (hash-ref/valid-sha256-ref? snapshot-root)))
                 (conj :execution-recovery-receipt/invalid-result-inventory-root)
                 (not (and (vector? completed)
                           (= completed (vec (sort-by :execution/work-root completed)))
                           (= completed-work-roots (vec (distinct completed-work-roots)))
                           (every? (fn [binding]
                                     (and (hash-ref/valid-sha256-ref? (:execution/work-root binding))
                                          (hash-ref/valid-sha256-ref? (:execution/result-root binding))))
                                   completed)))
                 (conj :execution-recovery-receipt/invalid-completed-results)
                 (not (and (vector? rejected)
                           (= rejected (vec (sort-by (juxt :execution/work-root
                                                           :execution/result-root
                                                           :recovery/rejection-reason)
                                                     rejected)))
                           (= (count rejected)
                              (count (distinct (map (juxt :execution/work-root
                                                          :execution/result-root)
                                                    rejected))))
                           (every? (fn [binding]
                                     (and (hash-ref/valid-sha256-ref? (:execution/work-root binding))
                                          (hash-ref/valid-sha256-ref? (:execution/result-root binding))
                                          (#{:result-conflict :result-does-not-match-cell
                                             :result-unavailable
                                             :result-differs-from-checkpoint}
                                           (:recovery/rejection-reason binding))))
                                   rejected)))
                 (conj :execution-recovery-receipt/invalid-rejected-results)
                 (not (every? (fn [{:keys [execution/work-root recovery/rejection-reason]}]
                                (case rejection-reason
                                  :result-conflict (contains? (set conflicting) work-root)
                                  :result-does-not-match-cell
                                  (contains? (set all-work-roots) work-root)
                                  :result-unavailable
                                  (contains? (set all-work-roots) work-root)
                                  :result-differs-from-checkpoint
                                  (contains? (set conflicting) work-root)
                                  false))
                              rejected))
                 (conj :execution-recovery-receipt/rejected-result-status-mismatch)
                 (not (valid-root-list? outstanding))
                 (conj :execution-recovery-receipt/invalid-outstanding-work)
                 (not (valid-root-list? conflicting))
                 (conj :execution-recovery-receipt/invalid-conflicting-work)
                 (not= (count all-work-roots) (count (distinct all-work-roots)))
                 (conj :execution-recovery-receipt/work-status-overlap)
                 (and (contains? receipt :recovery/reexecuted-work-roots)
                      (not (and (valid-root-list? reexecuted)
                                (every? (set all-work-roots) reexecuted))))
                 (conj :execution-recovery-receipt/invalid-reexecuted-work)
                 (not= (:recovery/outcome receipt)
                       (cond (seq conflicting) :contested
                             (seq outstanding) :resumable
                             :else :complete))
                 (conj :execution-recovery-receipt/invalid-outcome)
                 (not= (:execution/recovery-receipt-root receipt)
                       (try (recovery-receipt-root receipt) (catch Exception _ nil)))
                 (conj :execution-recovery-receipt/root-mismatch))]
    {:valid? (empty? errors) :errors errors}))

(defn build-recovery-receipt
  "Root successful reconstruction from a validated checkpoint and current
   retained-work projection. Consumer work identities remain opaque roots."
  [checkpoint-root-ref binding {:keys [completed-results rejected-results
                                       outstanding-work-roots conflicting-work-roots
                                       reexecuted-work-roots
                                       recovery-generation recovery-fence-root
                                       result-inventory-root]}]
  (when-not (and (hash-ref/valid-sha256-ref? checkpoint-root-ref)
                 (:valid? (valid-binding? binding)))
    (throw (ex-info "Cannot build recovery evidence from invalid checkpoint authority"
                    {:checkpoint/root checkpoint-root-ref})))
  (let [recovery-generation (or recovery-generation (:checkpoint/generation binding))
        recovery-fence-root (or recovery-fence-root (:checkpoint/fence-root binding))
        _ (when-not (and (integer? recovery-generation)
                         (>= recovery-generation (:checkpoint/generation binding))
                         (hash-ref/valid-sha256-ref? recovery-fence-root)
                         (or (> recovery-generation (:checkpoint/generation binding))
                             (= recovery-fence-root (:checkpoint/fence-root binding))))
            (throw (ex-info "Recovery receipt authority does not advance the checkpoint fence"
                            {:checkpoint/generation (:checkpoint/generation binding)
                             :recovery/generation recovery-generation})))
        completed-results (->> completed-results
                               (map #(select-keys % [:execution/work-root :execution/result-root]))
                               (sort-by :execution/work-root)
                               vec)
        rejected-results (->> rejected-results
                              (map #(select-keys % [:execution/work-root
                                                    :execution/result-root
                                                    :recovery/rejection-reason]))
                              (sort-by (juxt :execution/work-root :execution/result-root
                                             :recovery/rejection-reason))
                              vec)
        outstanding-work-roots (vec (sort (distinct outstanding-work-roots)))
        conflicting-work-roots (vec (sort (distinct conflicting-work-roots)))
        reexecuted-work-roots (vec (sort (distinct reexecuted-work-roots)))
        body (cond-> {:artifact/schema recovery-receipt-schema
                      :execution/checkpoint-root checkpoint-root-ref
                      :execution/manifest-root (:execution/manifest-root binding)
                      :execution/checkpoint-binding-root (:execution/checkpoint-binding-root binding)
                      :recovery/generation recovery-generation
                      :recovery/fence-root recovery-fence-root
                      :recovery/semantic-dependencies (:checkpoint/dependencies binding)
                      :recovery/completed-results completed-results
                      :recovery/rejected-results rejected-results
                      :recovery/outstanding-work-roots outstanding-work-roots
                      :recovery/conflicting-work-roots conflicting-work-roots
                      :recovery/outcome (cond (seq conflicting-work-roots) :contested
                                              (seq outstanding-work-roots) :resumable
                                              :else :complete)}
               result-inventory-root
               (assoc :recovery/result-inventory-root result-inventory-root)
               (seq reexecuted-work-roots)
               (assoc :recovery/reexecuted-work-roots reexecuted-work-roots))
        rooted (assoc body :execution/recovery-receipt-root (recovery-receipt-root body))
        validation (valid-recovery-receipt? rooted)]
    (when-not (:valid? validation)
      (throw (ex-info "Constructed recovery evidence is invalid" validation)))
    rooted))

(defn- valid-comparison-work? [work]
  (and (vector? work)
       (every? (fn [{:keys [execution/work-root execution/work-status
                            execution/result-root]}]
                 (and (hash-ref/valid-sha256-ref? work-root)
                      (#{:complete :outstanding :conflicting} work-status)
                      (case work-status
                        :complete (hash-ref/valid-sha256-ref? result-root)
                        (:outstanding :conflicting) (nil? result-root))))
               work)
       (= (count work) (count (distinct (map :execution/work-root work))))
       (= work (vec (sort-by :execution/work-root work)))))

(defn- valid-verified-lineage? [checkpoint-root binding lineage]
  (let [predecessor-root (:checkpoint/predecessor-root binding)]
    (and (vector? lineage)
         (seq lineage)
         (every? hash-ref/valid-sha256-ref? lineage)
         (= (count lineage) (count (distinct lineage)))
         (= checkpoint-root (peek lineage))
         (if predecessor-root
           (and (> (count lineage) 1)
                (= predecessor-root (nth lineage (- (count lineage) 2))))
           (= 1 (count lineage))))))

(defn compare-executions
  "Compare generic execution projections without interpreting consumer state.

   Each input contains a rooted checkpoint, its generic binding, a normalized
   work projection, and optionally an ordered lineage root vector. Consumers
   must set `:execution/lineage-verified?` only after independently validating
   every persisted predecessor and recovery receipt in that lineage."
  [baseline candidate]
  (let [validate-input
        (fn [input side]
          (let [binding (:execution/checkpoint-binding input)
                lineage (:execution/lineage-roots input)
                errors (cond-> []
                         (not (hash-ref/valid-sha256-ref?
                               (:execution/checkpoint-root input)))
                         (conj :invalid-checkpoint-root)
                         (not (:valid? (valid-binding? binding)))
                         (conj :invalid-checkpoint-binding)
                         (not (valid-comparison-work? (:execution/work-projection input)))
                         (conj :invalid-work-projection)
                         (and (some? (:execution/lineage-verified? input))
                              (not (true? (:execution/lineage-verified? input))))
                         (conj :invalid-lineage-verification-flag)
                         (and (true? (:execution/lineage-verified? input))
                              (not (valid-verified-lineage?
                                    (:execution/checkpoint-root input) binding lineage)))
                         (conj :invalid-verified-lineage))]
            {:side side :errors errors}))
        baseline-validation (validate-input baseline :baseline)
        candidate-validation (validate-input candidate :candidate)
        same-root? (= (:execution/checkpoint-root baseline)
                      (:execution/checkpoint-root candidate))
        same-projection? (and (= (:execution/checkpoint-binding baseline)
                                 (:execution/checkpoint-binding candidate))
                              (= (:execution/work-projection baseline)
                                 (:execution/work-projection candidate)))
        errors (cond-> (vec (concat (:errors baseline-validation)
                                    (:errors candidate-validation)))
                 (and same-root? (not same-projection?))
                 (conj {:side :comparison :error :checkpoint-root-content-mismatch}))]
    (if (seq errors)
      {:comparison/status :invalid
       :comparison/outcome :invalid
       :comparison/errors errors}
      (let [left-binding (:execution/checkpoint-binding baseline)
            right-binding (:execution/checkpoint-binding candidate)
            left-work (:execution/work-projection baseline)
            right-work (:execution/work-projection candidate)
            left-work-by-root (into {} (map (juxt :execution/work-root identity) left-work))
            right-work-by-root (into {} (map (juxt :execution/work-root identity) right-work))
            differences (cond-> []
                          (not= (:execution/manifest-root left-binding)
                                (:execution/manifest-root right-binding))
                          (conj :manifest)
                          (not= (:checkpoint/starting-basis-root left-binding)
                                (:checkpoint/starting-basis-root right-binding))
                          (conj :starting-basis)
                          (not= (:checkpoint/dependencies left-binding)
                                (:checkpoint/dependencies right-binding))
                          (conj :semantic-dependencies)
                          (not= (set (keys left-work-by-root)) (set (keys right-work-by-root)))
                          (conj :required-work-set))
            compatible? (empty? differences)
            work-roots (sort (set/union (set (keys left-work-by-root))
                                        (set (keys right-work-by-root))))
            work-changes (if compatible?
                           (->> work-roots
                                (keep (fn [work-root]
                                        (let [left (get left-work-by-root work-root)
                                              right (get right-work-by-root work-root)]
                                          (when (not= left right)
                                            {:execution/work-root work-root
                                             :baseline left :candidate right}))))
                                vec)
                           [])
            conflicting-work
            (filterv (fn [{:keys [baseline candidate]}]
                       (or (= :conflicting (:execution/work-status baseline))
                           (= :conflicting (:execution/work-status candidate))
                           (and (= :complete (:execution/work-status baseline))
                                (= :complete (:execution/work-status candidate))
                                (not= (:execution/result-root baseline)
                                      (:execution/result-root candidate)))))
                     work-changes)
            left-lineage (when (true? (:execution/lineage-verified? baseline))
                           (:execution/lineage-roots baseline))
            right-lineage (when (true? (:execution/lineage-verified? candidate))
                            (:execution/lineage-roots candidate))
            left-lineage-roots (set left-lineage)
            right-lineage-roots (set right-lineage)
            shared-roots (vec (sort (set/intersection left-lineage-roots
                                                      right-lineage-roots)))
            left-root (:execution/checkpoint-root baseline)
            right-root (:execution/checkpoint-root candidate)
            left-precedes? (contains? right-lineage-roots left-root)
            right-precedes? (contains? left-lineage-roots right-root)
            lineage-complete? (and (seq left-lineage) (seq right-lineage))
            outcome (cond
                      (= left-root right-root) :identical
                      (not compatible?) :incompatible-scope
                      (seq conflicting-work) :conflicting
                      (not lineage-complete?) :incomplete-evidence
                      (or left-precedes? right-precedes?) :valid-successor
                      (or (seq shared-roots)
                          (= (:checkpoint/starting-basis-root left-binding)
                             (:checkpoint/starting-basis-root right-binding)))
                      :compatible-branch
                      :else :incompatible-scope)
            lineage-relation (cond
                               (= left-root right-root) :identical
                               left-precedes? :baseline-precedes-candidate
                               right-precedes? :candidate-precedes-baseline
                               (seq shared-roots) :diverged-from-common-checkpoint
                               lineage-complete? :independent-checkpoint-lines
                               :else :unavailable)]
        {:comparison/status (if compatible? :comparable :incompatible)
         :comparison/outcome outcome
         :comparison/evidence-complete? (not= :incomplete-evidence outcome)
         :comparison/incompatibilities differences
         :comparison/work-changes work-changes
         :comparison/conflicting-work conflicting-work
         :comparison/incomplete-work?
         (boolean (some #(= :outstanding (:execution/work-status %))
                        (concat left-work right-work)))
         :comparison/lineage-relation lineage-relation
         :comparison/baseline-lineage-roots left-lineage
         :comparison/candidate-lineage-roots right-lineage
         :comparison/shared-checkpoint-roots shared-roots
         :comparison/authority-changed?
         (not= (select-keys left-binding [:checkpoint/generation :checkpoint/fence-root])
               (select-keys right-binding [:checkpoint/generation :checkpoint/fence-root]))
         :comparison/consumer-state-changed?
         (not= (:checkpoint/state-root left-binding)
               (:checkpoint/state-root right-binding))}))))
