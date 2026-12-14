(ns resolver-sim.benchmark.distributed.execution-checkpoint
  "Execution Foundation projection over the durable benchmark chunk coordinator.

   Chunk leases remain owned by the coordinator. This adapter only records a
   consistent view and translates its per-chunk fencing into generic checkpoint
   authority; it does not dispatch, reclaim, or publish benchmark work."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [resolver-sim.benchmark.distributed.artifact-manifest :as artifact-manifest]
            [resolver-sim.benchmark.distributed.chunk-result :as chunk-result]
            [resolver-sim.benchmark.distributed.coordination :as coordination]
            [resolver-sim.benchmark.distributed.fixed-chunks :as fixed-chunks]
            [resolver-sim.benchmark.distributed.result-store :as result-store]
            [resolver-sim.execution.checkpoint :as execution-checkpoint]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.io.atomic-file :as atomic-file]
            [resolver-sim.sensitivity.sentinel :as sentinel])
  (:import [java.nio.file FileAlreadyExistsException]))

(def ^:private schema "benchmark-execution-checkpoint.v1")

(defn- rooted [domain value]
  (hash-ref/sha256-ref (hc/domain-hash domain value)))

(defn- checkpoint-root [checkpoint]
  (rooted :benchmark-execution-checkpoint-v1
          (dissoc checkpoint :benchmark/execution-checkpoint-root)))

(defn- sorted-chunks? [chunks]
  (and (vector? chunks)
       (= chunks (vec (sort-by :chunk/id chunks)))
       (= (count chunks) (count (distinct (map :chunk/id chunks))))))

(declare validate-checkpoint recovery-compatible? link-successor result-inventory-root)

(defn capture
  "Capture a content-rooted checkpoint from an existing durable coordinator.
   The manifest root binds the frozen plan and exact chunk set; generic
   generation is the sum of the independently monotonic chunk fences, while
   the fence root commits each chunk ID to its own fence. Use
   capture-successor when extending an existing lineage."
  [ds run-id]
  (let [view (coordination/checkpoint-view ds run-id)]
    (when-not (and view (:run/registration-complete? view)
                   (= (:chunk-set/expected-count view) (count (:chunks view))))
      (throw (ex-info "Cannot checkpoint an unknown or incompletely registered benchmark run"
                      {:run-id run-id :reason :incomplete-run-registration})))
    (let [manifest-root (rooted :benchmark-execution-manifest-v1
                                (select-keys view [:run/plan-root :execution/plan-root
                                                   :chunk-set/root]))
          fence-vector (mapv (juxt :chunk/id :chunk/fence) (:chunks view))
          fence-root (rooted :benchmark-execution-fences-v1 fence-vector)
          binding (execution-checkpoint/build-binding
                   {:manifest-root manifest-root
                    :starting-basis-root (:run/plan-root view)
                    :state-root (:chunk-set/root view)
                    :generation (reduce + 0 (map :chunk/fence (:chunks view)))
                    :fence-root fence-root
                    :dependencies {}})
          body {:artifact/schema schema
                :benchmark/run-id run-id
                :benchmark/run-status (:run/status view)
                :benchmark/run-plan-root (:run/plan-root view)
                :benchmark/execution-plan-root (:execution/plan-root view)
                :benchmark/chunk-set-root (:chunk-set/root view)
                :benchmark/chunks (:chunks view)
                :execution/checkpoint-binding binding}
          checkpoint (assoc body :benchmark/execution-checkpoint-root (checkpoint-root body))
          validation (validate-checkpoint checkpoint)]
      (when-not (:valid? validation)
        (throw (ex-info "Constructed benchmark checkpoint is invalid" validation)))
      checkpoint)))

(defn validate-checkpoint [checkpoint]
  (let [chunks (:benchmark/chunks checkpoint)
        binding (:execution/checkpoint-binding checkpoint)
        manifest-root (rooted :benchmark-execution-manifest-v1
                              {:run/plan-root (:benchmark/run-plan-root checkpoint)
                               :execution/plan-root (:benchmark/execution-plan-root checkpoint)
                               :chunk-set/root (:benchmark/chunk-set-root checkpoint)})
        fence-root (rooted :benchmark-execution-fences-v1
                           (mapv (juxt :chunk/id :chunk/fence) chunks))
        errors (cond-> []
                 (not= schema (:artifact/schema checkpoint))
                 (conj :benchmark-execution-checkpoint/unsupported-schema)
                 (not (and (string? (:benchmark/run-id checkpoint))
                           (seq (:benchmark/run-id checkpoint))))
                 (conj :benchmark-execution-checkpoint/invalid-run-id)
                 (not (sorted-chunks? chunks))
                 (conj :benchmark-execution-checkpoint/invalid-chunk-order)
                 (not (seq chunks))
                 (conj :benchmark-execution-checkpoint/empty-chunk-set)
                 (not= (count chunks) (count (distinct (map :chunk/id chunks))))
                 (conj :benchmark-execution-checkpoint/duplicate-chunk-id)
                 (not (and (#{:dispatching :execution-complete :failed}
                            (:benchmark/run-status checkpoint))
                           (hash-ref/valid-sha256-ref? (:benchmark/run-plan-root checkpoint))
                           (hash-ref/valid-sha256-ref? (:benchmark/execution-plan-root checkpoint))
                           (hash-ref/valid-sha256-ref? (:benchmark/chunk-set-root checkpoint))))
                 (conj :benchmark-execution-checkpoint/invalid-run-binding)
                 (not= (:benchmark/chunk-set-root checkpoint)
                       (try (coordination/chunk-set-root
                             (mapv (fn [chunk]
                                     (cond-> {:chunk-id (:chunk/id chunk)
                                              :expected-input-root (:chunk/expected-input-root chunk)
                                              :expected-work-root (:chunk/expected-work-root chunk)}
                                       (:chunk/expected-sensitivity-root chunk)
                                       (assoc :expected-sensitivity-root
                                              (:chunk/expected-sensitivity-root chunk)
                                              :expected-executable-distribution-root
                                              (:chunk/expected-executable-distribution-root chunk)
                                              :execution-ids (:chunk/execution-ids chunk))))
                                   chunks))
                            (catch Exception _ nil)))
                 (conj :benchmark-execution-checkpoint/chunk-set-root-mismatch)
                 (not (every? (fn [chunk]
                                (and (#{:pending :leased :completed :failed} (:chunk/status chunk))
                                     (integer? (:chunk/fence chunk))
                                     (not (neg? (:chunk/fence chunk)))
                                     (integer? (:chunk/attempt chunk))
                                     (not (neg? (:chunk/attempt chunk)))
                                     (hash-ref/valid-sha256-ref? (:chunk/expected-work-root chunk))
                                     (hash-ref/valid-sha256-ref? (:chunk/expected-input-root chunk))
                                     (if (= :completed (:chunk/status chunk))
                                       (and (every? hash-ref/valid-sha256-ref?
                                                    (map chunk [:chunk/result-root
                                                                :chunk/result-manifest-root
                                                                :chunk/sensitivity-root]))
                                            (string? (:chunk/result-ref chunk))
                                            (seq (:chunk/result-ref chunk))
                                            (contains? sentinel/level-set
                                                       (:chunk/sensitivity-level chunk)))
                                       true))) chunks))
                 (conj :benchmark-execution-checkpoint/invalid-chunk)
                 (not= (count chunks)
                       (count (distinct (map :chunk/expected-work-root chunks))))
                 (conj :benchmark-execution-checkpoint/duplicate-work-root)
                 (and (= :execution-complete (:benchmark/run-status checkpoint))
                      (not-every? #(= :completed (:chunk/status %)) chunks))
                 (conj :benchmark-execution-checkpoint/incomplete-terminal-run)
                 (not (:valid? (execution-checkpoint/valid-binding? binding)))
                 (conj :benchmark-execution-checkpoint/invalid-generic-binding)
                 (not= (:benchmark/checkpoint-predecessor-root checkpoint)
                       (:checkpoint/predecessor-root binding))
                 (conj :benchmark-execution-checkpoint/predecessor-binding-mismatch)
                 (and (:benchmark/checkpoint-predecessor-root checkpoint)
                      (not (hash-ref/valid-sha256-ref?
                            (:benchmark/checkpoint-predecessor-root checkpoint))))
                 (conj :benchmark-execution-checkpoint/invalid-predecessor-root)
                 (and (:benchmark/recovery-receipt-root checkpoint)
                      (not (hash-ref/valid-sha256-ref?
                            (:benchmark/recovery-receipt-root checkpoint))))
                 (conj :benchmark-execution-checkpoint/invalid-recovery-receipt-root)
                 (and (:benchmark/recovery-receipt-root checkpoint)
                      (nil? (:benchmark/checkpoint-predecessor-root checkpoint)))
                 (conj :benchmark-execution-checkpoint/orphan-recovery-receipt)
                 (not= [manifest-root (:benchmark/run-plan-root checkpoint)
                        (:benchmark/chunk-set-root checkpoint)
                        (reduce + 0 (map :chunk/fence chunks)) fence-root {}]
                       [(:execution/manifest-root binding)
                        (:checkpoint/starting-basis-root binding)
                        (:checkpoint/state-root binding)
                        (:checkpoint/generation binding)
                        (:checkpoint/fence-root binding)
                        (:checkpoint/dependencies binding)])
                 (conj :benchmark-execution-checkpoint/generic-binding-mismatch)
                 (not= (:benchmark/execution-checkpoint-root checkpoint)
                       (try (checkpoint-root checkpoint) (catch Exception _ nil)))
                 (conj :benchmark-execution-checkpoint/root-mismatch))]
    {:valid? (empty? errors) :errors errors}))

(defn recovery-compatible?
  "Check that a later coordinator snapshot retains this run's frozen basis and
   only advances the independent chunk fencing authorities."
  [checkpoint current]
  (and (:valid? (validate-checkpoint checkpoint))
       (:valid? (validate-checkpoint current))
       (= (:benchmark/run-id checkpoint) (:benchmark/run-id current))
       (= (:benchmark/run-plan-root checkpoint) (:benchmark/run-plan-root current))
       (= (:benchmark/execution-plan-root checkpoint)
          (:benchmark/execution-plan-root current))
       (= (:benchmark/chunk-set-root checkpoint) (:benchmark/chunk-set-root current))
       (or (not (#{:execution-complete :failed} (:benchmark/run-status checkpoint)))
           (= (:benchmark/run-status checkpoint) (:benchmark/run-status current)))
       (let [before-fences (into {} (map (juxt :chunk/id :chunk/fence)
                                         (:benchmark/chunks checkpoint)))
             after-fences (into {} (map (juxt :chunk/id :chunk/fence)
                                        (:benchmark/chunks current)))
             before-by-id (into {} (map (juxt :chunk/id identity)
                                        (:benchmark/chunks checkpoint)))
             after-by-id (into {} (map (juxt :chunk/id identity)
                                       (:benchmark/chunks current)))
             completed-results
             (into {}
                   (keep (fn [[chunk-id chunk]]
                           (when (= :completed (:chunk/status chunk))
                             [chunk-id (select-keys chunk [:chunk/result-root
                                                           :chunk/result-manifest-root
                                                           :chunk/result-ref])]))
                         before-by-id))
             failed-chunks
             (into #{} (keep (fn [[chunk-id chunk]]
                               (when (= :failed (:chunk/status chunk)) chunk-id))
                             before-by-id))
             before (:execution/checkpoint-binding checkpoint)
             after (:execution/checkpoint-binding current)]
         (and (= (set (keys before-fences)) (set (keys after-fences)))
              (every? (fn [[chunk-id accepted]]
                        (let [candidate (get after-by-id chunk-id)]
                          (and (= :completed (:chunk/status candidate))
                               (= accepted
                                  (select-keys candidate [:chunk/result-root
                                                          :chunk/result-manifest-root
                                                          :chunk/result-ref])))))
                      completed-results)
              (every? #(= :failed (:chunk/status (get after-by-id %))) failed-chunks)
              (every? (fn [[chunk-id fence]]
                        (>= (get after-fences chunk-id -1) fence))
                      before-fences)
              (execution-checkpoint/recovery-compatible?
               before {:manifest-root (:execution/manifest-root after)
                       :starting-basis-root (:checkpoint/starting-basis-root after)
                       :state-root (:checkpoint/state-root after)
                       :generation (:checkpoint/generation after)
                       :fence-root (:checkpoint/fence-root after)
                       :dependencies (:checkpoint/dependencies after)})))))

(defn link-successor
  "Link an already captured snapshot to its predecessor without re-reading
   coordinator state. Authority advances require a receipt bound to the prior
   checkpoint and exact current chunk inventory."
  [predecessor current recovery-receipt]
  (let [predecessor-validation (validate-checkpoint predecessor)
        current-validation (validate-checkpoint current)
        before (:execution/checkpoint-binding predecessor)
        current-binding (:execution/checkpoint-binding current)
        recovery-validation (when recovery-receipt
                              (execution-checkpoint/valid-recovery-receipt?
                               recovery-receipt))]
    (when-not (:valid? predecessor-validation)
      (throw (ex-info "Predecessor benchmark checkpoint is invalid"
                      predecessor-validation)))
    (when-not (:valid? current-validation)
      (throw (ex-info "Current benchmark checkpoint is invalid" current-validation)))
    (when-not (recovery-compatible? predecessor current)
      (throw (ex-info "Current benchmark checkpoint regresses or changes frozen work"
                      {:reason :incompatible-checkpoint-lineage})))
    (when-not (:valid? recovery-validation)
      (throw (ex-info "Benchmark successor requires a valid recovery receipt"
                      {:reason :missing-or-invalid-recovery-receipt
                       :validation recovery-validation})))
    (when (and recovery-receipt
               (not (and (:valid? recovery-validation)
                         (= (:benchmark/execution-checkpoint-root predecessor)
                            (:execution/checkpoint-root recovery-receipt))
                         (= (:execution/checkpoint-binding-root before)
                            (:execution/checkpoint-binding-root recovery-receipt))
                         (= (:execution/manifest-root before)
                            (:execution/manifest-root recovery-receipt))
                         (= (:checkpoint/dependencies before)
                            (:recovery/semantic-dependencies recovery-receipt))
                         (= (:checkpoint/generation current-binding)
                            (:recovery/generation recovery-receipt))
                         (= (:checkpoint/fence-root current-binding)
                            (:recovery/fence-root recovery-receipt))
                         (= (result-inventory-root current)
                            (:recovery/result-inventory-root recovery-receipt)))))
      (throw (ex-info "Recovery receipt does not bind the predecessor and current chunk inventory"
                      {:reason :invalid-recovery-receipt-link})))
    (let [binding-body (assoc current-binding :checkpoint/predecessor-root
                              (:benchmark/execution-checkpoint-root predecessor))
          binding (assoc binding-body :execution/checkpoint-binding-root
                         (execution-checkpoint/binding-root binding-body))
          body (cond-> (-> current
                           (dissoc :benchmark/execution-checkpoint-root)
                           (assoc :benchmark/checkpoint-predecessor-root
                                  (:benchmark/execution-checkpoint-root predecessor)
                                  :execution/checkpoint-binding binding))
                 recovery-receipt
                 (assoc :benchmark/recovery-receipt-root
                        (:execution/recovery-receipt-root recovery-receipt)))
          successor (assoc body :benchmark/execution-checkpoint-root
                           (checkpoint-root body))
          validation (validate-checkpoint successor)]
      (when-not (:valid? validation)
        (throw (ex-info "Constructed benchmark successor is invalid" validation)))
      successor)))

(declare load-lineage)

(defn- generic-work-projection [checkpoint]
  (->> (:benchmark/chunks checkpoint)
       (map (fn [chunk]
              {:execution/work-root (:chunk/expected-work-root chunk)
               :execution/work-status (case (:chunk/status chunk)
                                        :completed :complete
                                        :conflicting :conflicting
                                        :outstanding)
               :execution/input-root (:chunk/expected-input-root chunk)
               :execution/result-root (:chunk/result-root chunk)
               :execution/result-manifest-root (:chunk/result-manifest-root chunk)}))
       (sort-by :execution/work-root)
       vec))

(defn- compare-validated-checkpoints [baseline candidate baseline-lineage candidate-lineage]
  (let [baseline-validation (validate-checkpoint baseline)
        candidate-validation (validate-checkpoint candidate)]
    (when-not (:valid? baseline-validation)
      (throw (ex-info "Baseline benchmark checkpoint is invalid" baseline-validation)))
    (when-not (:valid? candidate-validation)
      (throw (ex-info "Candidate benchmark checkpoint is invalid" candidate-validation)))
    (let [generic-input (fn [checkpoint lineage]
                          (cond-> {:execution/checkpoint-root
                                   (:benchmark/execution-checkpoint-root checkpoint)
                                   :execution/checkpoint-binding
                                   (:execution/checkpoint-binding checkpoint)
                                   :execution/work-projection
                                   (generic-work-projection checkpoint)}
                            (seq lineage)
                            (assoc :execution/lineage-verified? true
                                   :execution/lineage-roots
                                   (mapv :benchmark/execution-checkpoint-root lineage))))
          generic-report (execution-checkpoint/compare-executions
                          (generic-input baseline baseline-lineage)
                          (generic-input candidate candidate-lineage))
          _ (when (= :invalid (:comparison/outcome generic-report))
              (throw (ex-info "Generic execution comparison rejected benchmark inputs"
                              {:reason :invalid-execution-comparison
                               :comparison/errors (:comparison/errors generic-report)})))
          baseline-work (into {} (map (juxt :chunk/expected-work-root identity)
                                      (:benchmark/chunks baseline)))
          candidate-work (into {} (map (juxt :chunk/expected-work-root identity)
                                       (:benchmark/chunks candidate)))
          changes (mapv (fn [{:keys [execution/work-root baseline candidate]}]
                          (let [before (get baseline-work work-root)
                                after (get candidate-work work-root)]
                            {:chunk/id (:chunk/id before)
                             :baseline/state (select-keys before
                                                          [:chunk/status :chunk/result-root
                                                           :chunk/result-manifest-root])
                             :candidate/state (select-keys after
                                                           [:chunk/status :chunk/result-root
                                                            :chunk/result-manifest-root])}))
                        (:comparison/work-changes generic-report))
          body (merge
                (select-keys generic-report
                             [:comparison/status :comparison/outcome
                              :comparison/evidence-complete? :comparison/incompatibilities
                              :comparison/incomplete-work? :comparison/lineage-relation
                              :comparison/baseline-lineage-roots
                              :comparison/candidate-lineage-roots
                              :comparison/shared-checkpoint-roots
                              :comparison/conflicting-work
                              :comparison/authority-changed?])
                {:artifact/schema "benchmark-execution-checkpoint-comparison.v1"
                 :comparison/baseline-root (:benchmark/execution-checkpoint-root baseline)
                 :comparison/candidate-root (:benchmark/execution-checkpoint-root candidate)
                 :comparison/chunk-changes changes
                 :comparison/run-status-changed?
                 (not= (:benchmark/run-status baseline) (:benchmark/run-status candidate))})
          report-root (rooted :benchmark-execution-checkpoint-comparison-v1 body)]
      (assoc body :benchmark/execution-checkpoint-comparison-root report-root))))

(defn compare-checkpoints
  "Compare benchmark execution projections through the shared generic
   comparator. The directory arity validates both persisted lineages first.
   Comparison does not establish benchmark acceptance or publication."
  ([baseline candidate]
   (compare-validated-checkpoints baseline candidate nil nil))
  ([directory baseline-root candidate-root]
   (let [baseline-lineage (load-lineage directory baseline-root)
         candidate-lineage (load-lineage directory candidate-root)]
     (compare-validated-checkpoints (peek baseline-lineage) (peek candidate-lineage)
                                    baseline-lineage candidate-lineage))))

(defn- result-inventory-root [checkpoint]
  (rooted :benchmark-execution-result-inventory-v1
          (:benchmark/chunks checkpoint)))

(declare load-checkpoint load-recovery-receipt recovery-receipt)

(defn- verify-lineage! [directory checkpoint]
  (let [predecessor-root (:benchmark/checkpoint-predecessor-root checkpoint)
        recovery-root (:benchmark/recovery-receipt-root checkpoint)]
    (when predecessor-root
      (when (= predecessor-root (:benchmark/execution-checkpoint-root checkpoint))
        (throw (ex-info "Benchmark checkpoint cannot be its own predecessor"
                        {:checkpoint/root predecessor-root})))
      (let [predecessor (load-checkpoint directory predecessor-root)
            before (:execution/checkpoint-binding predecessor)
            after (:execution/checkpoint-binding checkpoint)
            recovery (when recovery-root (load-recovery-receipt directory recovery-root))
            reproduced-recovery (when recovery
                                  (recovery-receipt predecessor checkpoint))]
        (when-not (recovery-compatible? predecessor checkpoint)
          (throw (ex-info "Benchmark checkpoint changes its frozen basis or regresses authority"
                          {:checkpoint/root (:benchmark/execution-checkpoint-root checkpoint)
                           :predecessor/root predecessor-root})))
        (when-not recovery
          (throw (ex-info "Benchmark successor has no retained recovery receipt"
                          {:checkpoint/root (:benchmark/execution-checkpoint-root checkpoint)
                           :predecessor/root predecessor-root})))
        (when (and recovery
                   (not (and (= predecessor-root (:execution/checkpoint-root recovery))
                             (= (:execution/checkpoint-binding-root before)
                                (:execution/checkpoint-binding-root recovery))
                             (= (:execution/manifest-root before)
                                (:execution/manifest-root recovery))
                             (= (:checkpoint/dependencies before)
                                (:recovery/semantic-dependencies recovery))
                             (= (:checkpoint/generation after)
                                (:recovery/generation recovery))
                             (= (:checkpoint/fence-root after)
                                (:recovery/fence-root recovery))
                             (= (result-inventory-root checkpoint)
                                (:recovery/result-inventory-root recovery))
                             (= reproduced-recovery recovery))))
          (throw (ex-info "Benchmark recovery receipt does not bind its checkpoint lineage"
                          {:checkpoint/root (:benchmark/execution-checkpoint-root checkpoint)
                           :recovery-receipt/root recovery-root}))))))
  checkpoint)

(defn persist-checkpoint!
  "Persist a validated benchmark checkpoint immutably under its content root.
   The shared atomic-file writer provides create-if-absent publication; an
   exact retry is accepted and a root collision with different content fails."
  [directory checkpoint]
  (let [validation (validate-checkpoint checkpoint)]
    (when-not (:valid? validation)
      (throw (ex-info "Cannot persist an invalid benchmark checkpoint" validation)))
    (verify-lineage! directory checkpoint)
    (let [root (:benchmark/execution-checkpoint-root checkpoint)
          hex (subs root (count "sha256:"))
          dir (io/file directory hex)
          target (io/file dir "checkpoint.edn")
          payload (str (pr-str checkpoint) "\n")]
      (.mkdirs dir)
      (try
        (atomic-file/write-text! target payload {:replace? false})
        (catch FileAlreadyExistsException _
          (when-not (= payload (slurp target))
            (throw (ex-info "Benchmark checkpoint root is bound to different content"
                            {:checkpoint/root root})))))
      {:checkpoint/ref (str hex "/checkpoint.edn")
       :benchmark/execution-checkpoint-root root})))

(defn- read-checkpoint
  "Load and validate one retained checkpoint without traversing its lineage."
  [directory checkpoint-root-ref]
  (when-not (hash-ref/valid-sha256-ref? checkpoint-root-ref)
    (throw (ex-info "Invalid benchmark checkpoint root reference"
                    {:checkpoint/root checkpoint-root-ref})))
  (let [hex (subs checkpoint-root-ref (count "sha256:"))
        file (io/file directory hex "checkpoint.edn")]
    (when-not (.isFile file)
      (throw (ex-info "Benchmark checkpoint artifact is unavailable"
                      {:checkpoint/root checkpoint-root-ref})))
    (let [checkpoint (edn/read-string (slurp file))
          validation (validate-checkpoint checkpoint)]
      (when-not (and (:valid? validation)
                     (= checkpoint-root-ref (:benchmark/execution-checkpoint-root checkpoint)))
        (throw (ex-info "Retained benchmark checkpoint failed root validation"
                        {:checkpoint/root checkpoint-root-ref
                         :validation validation})))
      checkpoint)))

(defn load-checkpoint
  "Load and revalidate a retained content-rooted benchmark checkpoint."
  [directory checkpoint-root-ref]
  (verify-lineage! directory (read-checkpoint directory checkpoint-root-ref)))

(defn load-lineage
  "Load a benchmark checkpoint and its immutable predecessors, rejecting
   cycles before recursive predecessor and recovery-receipt validation."
  [directory checkpoint-root-ref]
  (let [lineage
        (loop [root-ref checkpoint-root-ref seen #{} checkpoints []]
          (when (contains? seen root-ref)
            (throw (ex-info "Benchmark checkpoint lineage contains a cycle"
                            {:checkpoint/root root-ref})))
          (let [checkpoint (read-checkpoint directory root-ref)
                predecessor-root (:benchmark/checkpoint-predecessor-root checkpoint)
                checkpoints' (conj checkpoints checkpoint)]
            (if predecessor-root
              (recur predecessor-root (conj seen root-ref) checkpoints')
              (vec (reverse checkpoints')))))]
    (doseq [checkpoint lineage]
      (verify-lineage! directory checkpoint))
    lineage))

(defn recovery-receipt
  "Reconstruct accepted and outstanding fixed-chunk work and emit the shared
   recovery receipt. When current differs from the checkpoint, require a
   compatible frozen basis and monotonic per-chunk fencing; the rooted current
   chunk inventory becomes the retained result-inventory commitment."
  ([checkpoint] (recovery-receipt checkpoint checkpoint))
  ([checkpoint current]
   (let [checkpoint-validation (validate-checkpoint checkpoint)
         current-validation (validate-checkpoint current)
         chunks (:benchmark/chunks current)
         work-roots (map :chunk/expected-work-root chunks)
         previously-completed-work-roots
         (into #{} (map :chunk/expected-work-root)
               (filter #(= :completed (:chunk/status %))
                       (:benchmark/chunks checkpoint)))
         reexecuted-work-roots
         (->> chunks
              (filter #(and (= :completed (:chunk/status %))
                            (not (contains? previously-completed-work-roots
                                            (:chunk/expected-work-root %)))))
              (map :chunk/expected-work-root)
              sort
              vec)
         previous-binding (:execution/checkpoint-binding checkpoint)
         current-binding (:execution/checkpoint-binding current)]
     (when-not (:valid? checkpoint-validation)
       (throw (ex-info "Cannot reconstruct work from an invalid benchmark checkpoint"
                       checkpoint-validation)))
     (when-not (:valid? current-validation)
       (throw (ex-info "Cannot reconstruct work from an invalid current benchmark checkpoint"
                       current-validation)))
     (when-not (recovery-compatible? checkpoint current)
       (throw (ex-info "Current benchmark state is not a monotonic successor"
                       {:reason :incompatible-recovery-authority})))
     (when-not (= (count work-roots) (count (distinct work-roots)))
       (throw (ex-info "Benchmark checkpoint repeats an execution work root"
                       {:reason :duplicate-benchmark-work-root})))
     (execution-checkpoint/build-recovery-receipt
      (:benchmark/execution-checkpoint-root checkpoint)
      previous-binding
      {:completed-results (map (fn [chunk]
                                 {:execution/work-root (:chunk/expected-work-root chunk)
                                  :execution/result-root (:chunk/result-root chunk)})
                               (filter #(= :completed (:chunk/status %)) chunks))
       :outstanding-work-roots (map :chunk/expected-work-root
                                    (remove #(= :completed (:chunk/status %)) chunks))
       :recovery-generation (:checkpoint/generation current-binding)
       :recovery-fence-root (:checkpoint/fence-root current-binding)
       :result-inventory-root (result-inventory-root current)
       :reexecuted-work-roots reexecuted-work-roots}))))

(defn capture-successor
  "Capture one current coordinator snapshot, derive its recovery receipt from
   that exact snapshot, and link both artifacts to the persisted predecessor."
  [ds run-id predecessor]
  (let [current (capture ds run-id)
        receipt (recovery-receipt predecessor current)
        successor (link-successor predecessor current receipt)]
    {:checkpoint successor :recovery-receipt receipt}))

(defn- chunk-result-matches-checkpoint? [checkpoint chunk expected-chunk manifest]
  (and (chunk-result/verify-manifest manifest)
       (= (:chunk/id chunk) (:chunk/id manifest))
       (= (:chunk/id expected-chunk) (:chunk/id manifest))
       (= (:benchmark/run-plan-root checkpoint) (:run-plan/root manifest))
       (= (:benchmark/execution-plan-root checkpoint) (:execution-plan/root manifest))
       (= (:chunk/expected-input-root chunk) (:chunk/input-root manifest))
       (= (:chunk/expected-work-root chunk) (:chunk/work-root manifest))
       (= (:chunk/expected-sensitivity-root expected-chunk) (:sensitivity/root manifest))
       (= (:chunk/expected-executable-distribution-root expected-chunk)
          (:executable-distribution/root manifest))
       (= (:chunk/execution-ids expected-chunk) (:chunk/execution-ids manifest))
       (= (:chunk/result-root chunk) (:chunk/result-root manifest))
       (= (:chunk/result-manifest-root chunk)
          (:detached-chunk-result/root manifest))))

(defn persist-detached-chunk-result!
  "Store a self-rooted detached chunk manifest through the existing immutable
   result store, preserving its sensitivity provenance alongside the manifest."
  ([store manifest sensitivity-provenance]
   (persist-detached-chunk-result! store manifest sensitivity-provenance nil))
  ([store manifest sensitivity-provenance execution-results]
   (let [validation (chunk-result/validate-manifest manifest)
         execution-results (some-> execution-results vec)]
     (when-not (:valid? validation)
       (throw (ex-info "Cannot retain an invalid detached benchmark chunk result"
                       {:reason :invalid-detached-chunk-result
                        :validation validation})))
     (result-store/put-detached-result!
      store {:result/root (:chunk/result-root manifest)
             :result/manifest-root (:detached-chunk-result/root manifest)
             :sensitivity/provenance sensitivity-provenance
             :result/data (cond-> {:benchmark/detached-chunk-result manifest}
                            execution-results
                            (assoc :benchmark/execution-results execution-results))}))))

(defn complete-verified-chunk!
  "Durably retain and verify a detached chunk result before asking the
   PostgreSQL coordinator to accept it under the claim's current lease/fence.
   `expected-chunk` is the descriptor derived from the frozen fixed-chunk set."
  ([ds store claim expected-chunk manifest sensitivity-provenance sensitivity-level]
   (complete-verified-chunk! ds store claim expected-chunk manifest
                             sensitivity-provenance sensitivity-level nil))
  ([ds store claim expected-chunk manifest sensitivity-provenance sensitivity-level
    execution-results]
   (let [expected-match? (and (= (:run-plan-root claim) (:run-plan/root expected-chunk))
                              (= (:execution-plan-root claim)
                                 (:execution-plan/root expected-chunk))
                              (= (:chunk-id claim) (:chunk/id expected-chunk))
                              (= (:expected-input-root claim)
                                 (:chunk/expected-input-root expected-chunk))
                              (= (:expected-work-root claim)
                                 (:chunk/expected-work-root expected-chunk)))
         manifest-match? (and expected-match?
                              (chunk-result/verify-manifest manifest)
                              (if (= chunk-result/schema-v2 (:artifact/schema manifest))
                                (and (vector? execution-results)
                                     (= (:chunk/execution-ids manifest)
                                        (mapv :execution/id execution-results))
                                     (= (:chunk/execution-result-roots manifest)
                                        (mapv chunk-result/execution-result-root execution-results)))
                                (nil? execution-results))
                              (= (:chunk/id expected-chunk) (:chunk/id manifest))
                              (= (:chunk/expected-input-root expected-chunk)
                                 (:chunk/input-root manifest))
                              (= (:chunk/expected-work-root expected-chunk)
                                 (:chunk/work-root manifest))
                              (= (:chunk/expected-sensitivity-root expected-chunk)
                                 (:sensitivity/root manifest))
                              (= (:chunk/expected-executable-distribution-root expected-chunk)
                                 (:executable-distribution/root manifest))
                              (= (:chunk/execution-ids expected-chunk)
                                 (:chunk/execution-ids manifest))
                              (= (:run-plan/root expected-chunk) (:run-plan/root manifest))
                              (= (:execution-plan/root expected-chunk)
                                 (:execution-plan/root manifest)))]
     (when-not expected-match?
       (throw (ex-info "Claim does not match the frozen fixed-chunk descriptor"
                       {:reason :claim-fixed-chunk-mismatch})))
     (when-not manifest-match?
       (throw (ex-info "Detached result does not match the frozen fixed chunk"
                       {:reason :detached-result-fixed-chunk-mismatch
                        :validation (chunk-result/validate-manifest manifest)})))
     (when-not (= sensitivity-level (:sensitivity/level sensitivity-provenance))
       (throw (ex-info "Sensitivity classification differs from retained provenance"
                       {:reason :sensitivity-level-mismatch
                        :supplied sensitivity-level
                        :provenance-level (:sensitivity/level sensitivity-provenance)})))
     (let [stored (persist-detached-chunk-result! store manifest sensitivity-provenance
                                                  execution-results)]
       (coordination/complete-chunk!
        ds (merge claim
                  {:result-root (:result/root stored)
                   :result-manifest-root (:result/manifest-root stored)
                   :result-ref (:result/ref stored)
                   :sensitivity-root (:sensitivity/root stored)
                   :sensitivity-level sensitivity-level}))))))

(defn verify-retained-results!
  "Independently reload every completed chunk result and validate its immutable
   store identity plus canonical manifest against the checkpoint and its frozen
   fixed-chunk set."
  [checkpoint store fixed-chunk-set]
  (let [validation (validate-checkpoint checkpoint)]
    (when-not (:valid? validation)
      (throw (ex-info "Cannot verify results for an invalid benchmark checkpoint"
                      validation)))
    (let [expected-chunks (:chunks fixed-chunk-set)
          expected-by-id (into {} (map (juxt :chunk/id identity) expected-chunks))
          actual-by-id (into {} (map (juxt :chunk/id identity)
                                     (:benchmark/chunks checkpoint)))
          fixed-set-valid? (and (map? fixed-chunk-set)
                                (= (:chunk-set/root fixed-chunk-set)
                                   (fixed-chunks/chunk-set-root fixed-chunk-set))
                                (= (:run-plan/root fixed-chunk-set)
                                   (:benchmark/run-plan-root checkpoint))
                                (= (:execution-plan/root fixed-chunk-set)
                                   (:benchmark/execution-plan-root checkpoint))
                                (= (:benchmark/chunk-set-root checkpoint)
                                   (coordination/chunk-set-root
                                    (mapv (fn [chunk]
                                            (cond-> {:chunk-id (:chunk/id chunk)
                                                     :expected-input-root
                                                     (:chunk/expected-input-root chunk)
                                                     :expected-work-root
                                                     (:chunk/expected-work-root chunk)}
                                              (:chunk/expected-sensitivity-root chunk)
                                              (assoc :expected-sensitivity-root
                                                     (:chunk/expected-sensitivity-root chunk)
                                                     :expected-executable-distribution-root
                                                     (:chunk/expected-executable-distribution-root chunk)
                                                     :execution-ids (:chunk/execution-ids chunk))))
                                          expected-chunks)))
                                (= (mapv :chunk/id expected-chunks)
                                   (mapv :chunk/id (:benchmark/chunks checkpoint)))
                                (= (count expected-chunks)
                                   (count expected-by-id))
                                (= (set (keys expected-by-id))
                                   (set (keys actual-by-id)))
                                (every? (fn [[chunk-id expected]]
                                          (let [actual (get actual-by-id chunk-id)]
                                            (and (= (:chunk/expected-input-root expected)
                                                    (:chunk/expected-input-root actual))
                                                 (= (:chunk/expected-work-root expected)
                                                    (:chunk/expected-work-root actual)))))
                                        expected-by-id))
          _ (when-not fixed-set-valid?
              (throw (ex-info "Frozen fixed-chunk set does not match the checkpoint"
                              {:reason :fixed-chunk-set-mismatch
                               :fixed-set/chunk-set-root (:chunk-set/root fixed-chunk-set)
                               :fixed-set/recomputed-chunk-set-root
                               (when (map? fixed-chunk-set)
                                 (fixed-chunks/chunk-set-root fixed-chunk-set))
                               :checkpoint/chunk-set-root (:benchmark/chunk-set-root checkpoint)
                               :fixed-set/run-plan-root (:run-plan/root fixed-chunk-set)
                               :checkpoint/run-plan-root (:benchmark/run-plan-root checkpoint)
                               :fixed-set/execution-plan-root (:execution-plan/root fixed-chunk-set)
                               :checkpoint/execution-plan-root
                               (:benchmark/execution-plan-root checkpoint)
                               :expected/chunk-ids (mapv :chunk/id expected-chunks)
                               :actual/chunk-ids
                               (mapv :chunk/id (:benchmark/chunks checkpoint))})))
          verified
          (mapv (fn [chunk]
                  (let [actual (result-store/verify-detached-result!
                                store (:chunk/result-ref chunk)
                                {:result/root (:chunk/result-root chunk)
                                 :result/manifest-root (:chunk/result-manifest-root chunk)
                                 :sensitivity/root (:chunk/sensitivity-root chunk)})
                        manifest (get-in actual [:result/data
                                                 :benchmark/detached-chunk-result])
                        execution-results (get-in actual [:result/data
                                                          :benchmark/execution-results])
                        expected-chunk (get expected-by-id (:chunk/id chunk))
                        result-ids (mapv :execution/id execution-results)
                        staged-roots (mapv #(get-in % [:scenario/artifact-manifest
                                                       :artifact-manifest/root])
                                           execution-results)
                        artifact-bundles-valid?
                        (every? (fn [row]
                                  (if (contains? row :scenario/artifact-bundle)
                                    (and (artifact-manifest/verify-rooted-manifest
                                          (:scenario/artifact-manifest row))
                                         (artifact-manifest/valid-staged-bundle?
                                          (:scenario/artifact-bundle row)
                                          (:scenario/artifact-manifest row)))
                                    true))
                                execution-results)]
                    (when-not (and (chunk-result-matches-checkpoint?
                                    checkpoint chunk expected-chunk manifest)
                                   (= (:chunk/execution-ids expected-chunk) result-ids)
                                   (= (:chunk/staged-artifact-manifest-roots manifest)
                                      staged-roots)
                                   (= chunk-result/schema-v2 (:artifact/schema manifest))
                                   (= (:chunk/execution-result-roots manifest)
                                      (mapv chunk-result/execution-result-root execution-results))
                                   artifact-bundles-valid?
                                   (= (:chunk/sensitivity-level chunk)
                                      (get-in actual [:sensitivity/provenance
                                                      :sensitivity/level])))
                      (throw (ex-info "Retained result manifest does not match its checkpoint chunk"
                                      {:reason :retained-result-manifest-mismatch
                                       :chunk/id (:chunk/id chunk)})))
                    {:chunk/id (:chunk/id chunk)
                     :chunk/result-root (:chunk/result-root chunk)
                     :chunk/result-manifest-root (:chunk/result-manifest-root chunk)
                     :execution-results execution-results}))
                (filter #(= :completed (:chunk/status %)) (:benchmark/chunks checkpoint)))]
      {:verification/status :verified
       :benchmark/execution-checkpoint-root
       (:benchmark/execution-checkpoint-root checkpoint)
       :verified/chunks verified})))

(defn persist-recovery-receipt!
  "Persist a valid generic recovery receipt immutably by its content root."
  [directory receipt]
  (let [validation (execution-checkpoint/valid-recovery-receipt? receipt)]
    (when-not (:valid? validation)
      (throw (ex-info "Cannot persist an invalid execution recovery receipt"
                      validation)))
    (let [root (:execution/recovery-receipt-root receipt)
          hex (subs root (count "sha256:"))
          dir (io/file directory "recovery-receipts" hex)
          target (io/file dir "receipt.edn")
          payload (str (pr-str receipt) "\n")]
      (.mkdirs dir)
      (try
        (atomic-file/write-text! target payload {:replace? false})
        (catch FileAlreadyExistsException _
          (when-not (= payload (slurp target))
            (throw (ex-info "Recovery receipt root is bound to different content"
                            {:recovery-receipt/root root})))))
      {:recovery-receipt/ref (str "recovery-receipts/" hex "/receipt.edn")
       :execution/recovery-receipt-root root})))

(defn persist-successor!
  "Persist a captured successor's recovery evidence before its checkpoint so
   loading the checkpoint can independently examine the complete lineage."
  [directory {:keys [checkpoint recovery-receipt]}]
  (let [receipt-ref (persist-recovery-receipt! directory recovery-receipt)
        checkpoint-ref (persist-checkpoint! directory checkpoint)]
    {:checkpoint checkpoint-ref
     :recovery-receipt receipt-ref}))

(defn load-recovery-receipt
  "Load a retained generic recovery receipt and verify its content root."
  [directory recovery-receipt-root-ref]
  (when-not (hash-ref/valid-sha256-ref? recovery-receipt-root-ref)
    (throw (ex-info "Invalid execution recovery receipt root reference"
                    {:recovery-receipt/root recovery-receipt-root-ref})))
  (let [hex (subs recovery-receipt-root-ref (count "sha256:"))
        file (io/file directory "recovery-receipts" hex "receipt.edn")]
    (when-not (.isFile file)
      (throw (ex-info "Execution recovery receipt is unavailable"
                      {:recovery-receipt/root recovery-receipt-root-ref})))
    (let [receipt (edn/read-string (slurp file))
          validation (execution-checkpoint/valid-recovery-receipt? receipt)]
      (when-not (and (:valid? validation)
                     (= recovery-receipt-root-ref
                        (:execution/recovery-receipt-root receipt)))
        (throw (ex-info "Retained recovery receipt failed root validation"
                        {:recovery-receipt/root recovery-receipt-root-ref
                         :validation validation})))
      receipt)))
