(ns resolver-sim.contract-model.replay.execution
  (:require [clojure.set :as set]
            [clojure.stacktrace :as st]
            [resolver-sim.contract-model.replay.metrics :as metrics]
            [resolver-sim.contract-model.replay.analysis :as analysis]
            [resolver-sim.contract-model.replay.temporal :as temporal]
            [resolver-sim.contract-model.replay.flags :as replay-flags]
            [resolver-sim.contract-model.replay.checkpoints :as replay-checkpoints]
            [resolver-sim.protocols.protocol :as proto]
            [resolver-sim.protocols.registry :as protocol-registry]
            [resolver-sim.scenario.expectations :as expectations]
            [resolver-sim.evidence.chain-registry :as chain-registry]
            [resolver-sim.evidence.capture :as evcapture]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.util.evidence :as ev]
            [resolver-sim.util.attribution :as attr]
            [resolver-sim.time.context :as time-ctx]
            [resolver-sim.logging :as log]
            [resolver-sim.contract-model.replay.run-scope :as run-scope]))

(defn- persistence-fn
  "Resolve a persistence-layer function on demand.  No fallback: a load failure throws."
  [sym]
  (requiring-resolve sym))

(defn- memory-evidence-persistence? [flags]
  (= :memory (:evidence-persistence flags :persisted)))

(defn- emit-protocol-execution-node! [flags node]
  (when-not (memory-evidence-persistence? flags)
    (let [emit! (persistence-fn 'resolver-sim.evidence.node/emit-execution-node!)]
      (try
        (emit! node)
        (catch Exception e
          (log/error! :protocol-execution-node-failed
                      {:execution/id (:execution-id node)
                       :error (.getMessage e)})
          nil)))))

;; ---------------------------------------------------------------------------
;; Action Dispatch with Evidence
;; ---------------------------------------------------------------------------

(defn- evidence-mode-allows?
  "Check whether `evidence-type` is allowed under the given replay flags'
   `:evidence-mode`.  `:all` permits everything; `:essential` permits only
   `:transition` and `:invariant-failure`; `:none` permits nothing."
  [flags evidence-type]
  (case (:evidence-mode flags :all)
    :all true
    :essential (#{:transition :invariant-failure} evidence-type)
    :none false))

(defn- checkpoint-evidence-log [flags checkpoint-log event]
  (if-not (evidence-mode-allows? flags :checkpoint)
    checkpoint-log
    (if-let [evidence-root
             (replay-checkpoints/emit-checkpoint-evidence-at-strategic-point!
              checkpoint-log event
              {:required? (:require-checkpoint-evidence? flags)
               :decision-actions (:world-checkpoint-actions flags)})]
      (if-let [index (last (keep-indexed
                            (fn [index entry]
                              (when (and (= (:seq event) (:event/seq entry))
                                         (= :world-checkpoints (:checkpoint/target entry))
                                         (not= :conflicting (:checkpoint/status entry)))
                                index))
                            checkpoint-log))]
        (-> checkpoint-log
            (assoc-in [index :checkpoint/evidence-root] evidence-root)
            (assoc-in [index :checkpoint/evidence-status] :registered))
        checkpoint-log)
      checkpoint-log)))

(defn- capture-world-checkpoint? [flags event]
  (case (:world-checkpoint-policy flags)
    :retain-all true
    :decision-nodes-only
    (replay-checkpoints/decision-action?
     (:action event) (:world-checkpoint-actions flags))
    :omit false
    false))

(defn- experimental-fault-result [context world event]
  (let [fault (get-in context [:scenario :fault-injection])]
    (when (and (= :distribution-dependency-failure (:kind fault))
               (= :experimental-only (:scope fault))
               (= (:seq event) (:event-seq fault))
               (= "execute_resolution" (:action event)))
      {:ok false
       :world world
       :error :distribution-dependency-failure
       :detail {:fault/scope :experimental-only
                :fault/kind :distribution-dependency-failure
                :fault/event-seq (:seq event)}})))

(defn- protocol-transition-evidence
  [protocol event result operation-id pre-world post-world]
  (when-let [adapter (protocol-registry/get-capability
                      (proto/protocol-id protocol) :replay/transition-evidence)]
    (adapter event result operation-id
             (analysis/action->transition-id (:action event))
             pre-world post-world)))

(defn apply-action-with-evidence
  "Dispatch an action through the protocol layer and emit a content-hashed
   evidence record for the transition.

   Call shape mirrors proto/dispatch-action:
     (apply-action-with-evidence protocol context world event)
     => {:ok bool? :world world' :error kw? :extra map? :evidence map?}

   The :evidence key in the result contains the evidence record (or nil if
   attribution context was insufficient for evidence emission). The dispatch
   itself always proceeds — evidence is best-effort at this layer.

   Evidence emission is conditional on the `:evidence-mode` replay flag."
  [protocol context world event]
  (let [action (:action event)
        pre-world world
        result (or (experimental-fault-result context world event)
                   (proto/dispatch-action protocol context world event))
        ;; A rejected action has no :world in its result. Persist it as a
        ;; state-preserving transition so the attempted inputs and rejection
        ;; reason remain independently auditable in the ordinary replay path.
        post-world (or (:world result) pre-world)
        flags (or (:replay-flags context) replay-flags/default-replay-flags)
        evidence (when (and (map? post-world)
                            (evidence-mode-allows? flags :transition))
                   (try
                     (attr/with-attribution
                       {:ctx/step (:seq event)
                        :ctx/event-id (str (:seq event))
                        :ctx/event-index (:seq event)}
                       (ev/emit-evidence!
                        {:artifact-kind (if (:error result) :transition-error :transition)
                         :block-time (:block-time pre-world)
                         :step (:seq event)
                         :before pre-world
                         :after post-world
                         :action action
                         :result (select-keys result [:ok :ok? :error :result :extra])}))
                     (catch Exception e
                       (log/error! :evidence-emission-failed
                                   {:action action :step (:seq event) :error (.getMessage e)})
                       nil)))
        event-evidence (when (and (map? post-world)
                                  (evidence-mode-allows? flags :transition))
                         (try
                           (evcapture/capture-event-evidence!
                            :replay/transition
                            (hc/project-committable-content
                             (proto/world-snapshot protocol pre-world))
                            (hc/project-committable-content
                             (proto/world-snapshot protocol post-world))
                            (hc/project-committable-content
                             {:event/seq (:seq event)
                              :event/time (:time event)
                              :event/agent (:agent event)
                              :event/action action
                              :event/params (:params event)})
                            (hc/project-committable-content
                             (select-keys result [:ok :ok? :error :result :extra]))
                            {:attribution-context
                             {:ctx/scenario-id (get-in context [:scenario :scenario-id])
                              :ctx/run-id (:run-id context)
                              :ctx/step (:seq event)
                              :ctx/event-index (:seq event)
                              :ctx/event-id (str (:seq event))}})
                           (catch Exception e
                             (log/error! :event-evidence-emission-failed
                                         {:action action :step (:seq event)
                                          :error (.getMessage e)
                                          :data (ex-data e)})
                             nil)))
        _ (when evidence (chain-registry/register-evidence! evidence))]
    (assoc result :evidence evidence :event-evidence event-evidence)))

;; ──────────────────────────────────────────────────────────────────────────────
;; Invariant Attestation Evidence (Evidence Layer 2)
;; ──────────────────────────────────────────────────────────────────────────────

(defn build-invariant-attestation
  "Build an invariant attestation map from check-all results.
   Returns nil if no invariants were checked."
  [step inv-single inv-trans check-inv?]
  (when check-inv?
    (let [extract-results (fn [result-map]
                            (when-let [results (:results result-map)]
                              (mapv (fn [[id r]]
                                      {:id (if (keyword? id) id (keyword (str id)))
                                       :result (if (:holds? r) :pass :fail)})
                                    (sort-by key results))))
          single-results (when (map? inv-single) (extract-results inv-single))
          trans-results (when (map? inv-trans) (extract-results inv-trans))
          all-results (remove nil? (concat single-results trans-results))
          passed (count (filter #(= :pass (:result %)) all-results))
          failed (count (filter #(= :fail (:result %)) all-results))]
      {:step step
       :invariants all-results
       :passed passed
       :failed failed})))

(defn emit-invariant-attestation!
  "Build and chain an invariant attestation evidence record.
   Best-effort — failures are logged but do not halt execution.
   The replay-ctx provides :ctx/event-index and :ctx/evidence-hash."
  [replay-ctx inv-single inv-trans check-inv?]
  (let [step (:ctx/event-index replay-ctx)
        evidence-hash (:ctx/evidence-hash replay-ctx)]
    (when-let [attestation (build-invariant-attestation step inv-single inv-trans check-inv?)]
      (try
        (let [safe-map {:step step
                        :passed (:passed attestation)
                        :failed (:failed attestation)
                        :invariants (mapv (fn [i] [(name (:id i)) (name (:result i))])
                                          (:invariants attestation))}
              h (hc/hash-with-intent {:hash/intent :invariant-attestation} safe-map)
              evidence {:artifact-kind :invariant-attestation
                        :evidence-hash h
                        :attestation/step step
                        :attestation/passed (:passed attestation)
                        :attestation/failed (:failed attestation)}
              evidence (if evidence-hash
                         (assoc evidence :attestation/evidence-hash evidence-hash)
                         evidence)]
          (chain-registry/register-evidence! evidence))
        (catch Exception e
          (log/error! :invariant-attestation-failed
                      {:step step :error (.getMessage e)}))))))

;; ──────────────────────────────────────────────────────────────────────────────
;; Projection Evidence (Evidence Layer 8)
;; ──────────────────────────────────────────────────────────────────────────────

(defn emit-projection-evidence!
  "Build and chain a projection evidence record.
   Best-effort — failures are logged but do not halt execution.
   The replay-ctx must contain :ctx/event-index, :ctx/world-hash,
   and :ctx/projection-hash."
  [replay-ctx]
  (let [step (:ctx/event-index replay-ctx)
        world-hash (:ctx/world-hash replay-ctx)
        projection-hash (:ctx/projection-hash replay-ctx)]
    (when projection-hash
      (try
        (let [data {:step step
                    :world-hash world-hash
                    :projection-hash projection-hash
                    :projection-version 1}
              h (hc/hash-with-intent {:hash/intent :projection-evidence} data)
              evidence {:artifact-kind :projection-evidence
                        :evidence-hash h
                        :projection/step step
                        :projection/world-hash world-hash
                        :projection/projection-hash projection-hash}]
          (chain-registry/register-evidence! evidence))
        (catch Exception e
          (log/error! :projection-evidence-failed
                      {:step step :error (.getMessage e)}))))))

;; ---------------------------------------------------------------------------
;; Invariant Failure Evidence (Evidence Layer 6)
;; ---------------------------------------------------------------------------

(defn emit-invariant-failure-evidence!
  "Build and chain an invariant failure evidence record when a scenario halts.
   Best-effort — failures are logged but do not halt execution."
  [step scenario-id violations]
  (when (seq violations)
    (try
      (let [inv-ids (vec (map (fn [[k _]] (if (keyword? k) (name k) (str k))) violations))
            safe-details (into {} (map (fn [[k v]] [(name k) (str v)]) (take 5 violations)))
            data {:step step
                  :scenario-id scenario-id
                  :invariant-ids inv-ids
                  :details safe-details
                  :halt-reason :invariant-violation}
            h (hc/hash-with-intent {:hash/intent :invariant-failure} data)
            evidence {:artifact-kind :invariant-failure
                      :evidence-hash h
                      :failure/step step
                      :failure/invariant-ids inv-ids
                      :failure/scenario-id scenario-id}]
        (chain-registry/register-evidence! evidence))
      (catch Exception e
        (log/error! :invariant-failure-evidence-failed
                    {:step step :error (.getMessage e)})))))

;; ---------------------------------------------------------------------------
;; Execution Mode & Batch Helpers
;; ---------------------------------------------------------------------------

(defn- execution-mode
  [scenario]
  (keyword (or (:execution-mode scenario) :sequential)))

(def ^:private batch-commit-policy :deterministic-first-wins)

(defn- event-conflict-domains*
  [protocol world event agent-index]
  (let [domains (when (satisfies? proto/BatchConflictModel protocol)
                  (proto/event-conflict-domains protocol world event agent-index))]
    (if (seq domains)
      (set domains)
      #{[:global :unknown]})))

(defn- group-same-time-bucket
  [events]
  (let [t (:time (first events))]
    (split-with #(= t (:time %)) events)))

(defn- update-batch-checkpoints [acc protocol event pre-world post-world replay-flags]
  (let [checkpoint-state {:world-checkpoints (:world-checkpoints acc)
                          :checkpoint-log (:checkpoint-log acc)
                          :diagnostics (:diagnostics acc)}
        world-result
        (if (capture-world-checkpoint? replay-flags event)
          (replay-checkpoints/secure-checkpoint-update-strict
           checkpoint-state :world-checkpoints event pre-world)
          checkpoint-state)
        state-result
        (replay-checkpoints/secure-checkpoint-update
         world-result :states event (proto/world-snapshot protocol post-world))
        checkpoint-log (checkpoint-evidence-log replay-flags
                                                (:checkpoint-log state-result) event)]
    (assoc acc
           :world-checkpoints (:world-checkpoints state-result)
           :states (:states state-result)
           :checkpoint-log checkpoint-log
           :diagnostics (:diagnostics state-result))))

(defn- conflict-rejection-entry
  [protocol world-before event preflight-status conflict-domain conflict-with-seq flags]
  (let [[proj ph] (if (and (satisfies? proto/AnalysisModule protocol)
                           (or (= (:projection-mode flags) :full)
                               (= (:op/type event) :scenario/end)))
                    (proto/compute-projection protocol world-before)
                    [nil nil])
        tags (if (satisfies? proto/EconomicModel protocol)
               (proto/classify-event protocol event :rejected :batch-conflict)
               #{})]
    {:seq (:seq event)
     :time (:time event)
     :time-before {:block-ts (:block-time world-before)}
     :time-after {:block-ts (:time event)}
     :agent (:agent event)
     :action (:action event)
     :params (:params event)
     :transition/id (analysis/action->transition-id (:action event))
     :result :rejected
     :error :batch-conflict
     :reject-phase :batch-commit
     :reject-class :batch-conflict
     :commit-policy batch-commit-policy
     :preflight-status preflight-status
     :commit-status :rejected
     :conflict-domain conflict-domain
     :conflict-with-seq conflict-with-seq
     :event-tags tags
     :invariants-ok? nil
     :invariant-status :not-evaluated
     :violations nil
     :world (proto/world-snapshot protocol world-before)
     :projection proj
     :projection-hash ph}))

;; ---------------------------------------------------------------------------
;; Step Processing (Kernel)
;; ---------------------------------------------------------------------------

;; ---------------------------------------------------------------------------
;; Temporal rejection step (shared by rule rejection and clock-guard rejection)
;; ---------------------------------------------------------------------------

(defn- temporal-rejection-step
  "Build a :rejected trace step for a temporal failure.

   Used by both the temporal-rule path and the advance-world-time clock guard so
   that a regressive or malformed event time produces the same trace shape whether
   temporal enforcement is enabled or disabled — a clean :rejected entry, never an
   uncaught exception that crashes the whole replay."
  [protocol world event event-time now time-before error rule-id guard-context]
  (let [[proj ph] (if (satisfies? proto/AnalysisModule protocol)
                    (proto/compute-projection protocol world)
                    [nil nil])
        tags (if (satisfies? proto/EconomicModel protocol)
               (proto/classify-event protocol event :rejected error)
               #{})]
    {:ok? true
     :world world
     :trace-entry {:seq (:seq event)
                   :time event-time
                   :time-before time-before
                   :time-after {:block-ts now}
                   :agent (:agent event)
                   :action (:action event)
                   :params (:params event)
                   :save-id-as (:save-id-as event)
                   :transition/id (analysis/action->transition-id (:action event))
                   :result :rejected
                   :error error
                   :temporal-rule-id rule-id
                   :extra nil
                   :guard-context guard-context
                   :event-tags tags
                   :invariant-phase :temporal-rule
                   :invariants-ok? nil
                   :invariant-status :not-evaluated
                   :violations nil
                   :world (proto/world-snapshot protocol world)
                   :projection proj
                   :projection-hash ph}
     :halted? false}))

(defn- transition-assurance-required?
  [context]
  (contains? (set (:replay/requirements context)) :transition-assurance/v1))

(defn- check-transition-assurance
  [protocol context world-before world-after event]
  (let [required? (transition-assurance-required? context)]
    (if-not (satisfies? proto/TransitionAssurance protocol)
      {:ok? (not required?)
       :result {:schema :prf/transition-assurance-result.v1
                :capability :transition-assurance/v1
                :status :unsupported}
       :violations (when required?
                     {:transition-assurance {:reason :unsupported-required-capability}})}
      (let [basis (proto/transition-basis protocol world-before world-after event)
            check (proto/check-transition-assurance protocol world-before world-after event basis)
            passed? (:ok? check)]
        {:ok? passed?
         :result {:schema :prf/transition-assurance-result.v1
                  :capability :transition-assurance/v1
                  :status (if passed? :passed :failed)
                  :state-before/root (:state-before/root basis)
                  :state-after/root (:state-after/root basis)
                  :event/root (:event/root basis)
                  :transition/root (:transition/root basis)
                  :basis/root (:root basis)}
         :violations (when-not passed? {:transition-assurance (:violations check)})}))))

(defn process-step
  "Apply one scenario event using tiered Protocol implementations.
   Wraps dispatch in with-attribution so downstream yield accrual, invariant
   checks, and logging automatically carry event-level context."
  [protocol context world event]
  (let [flags (or (:replay-flags context) replay-flags/default-replay-flags)
        temporal-on? (let [v (:temporal-enabled? flags)] (if (nil? v) true (boolean v)))
        check-inv? (:check-invariants? flags true)
        event-time (:time event)
        now (time-ctx/block-ts world)
        time-before {:block-ts now}
        run-id (:run-id context)
        rules (temporal/effective-temporal-rules context)
        temporal-failure (when temporal-on?
                           (temporal/evaluate-temporal-rules rules
                                                             {:event-time event-time
                                                              :now now
                                                              :world world
                                                              :event event
                                                              :context context
                                                              :protocol protocol}))
        advance (if temporal-failure
                  ;; Temporal rules already rejected (missing/invalid time, regression,
                  ;; deadline). Skip the clock entirely.
                  {:rejected? true
                   :error (:error temporal-failure)
                   :rule-id (:rule-id temporal-failure)
                   :guard-context (:guard-context temporal-failure)}
                  ;; Clock-guard rejection: advance-world-time rejects regressive or
                  ;; malformed event times with structured ex-info. Convert those into
                  ;; the same trace-level rejection as the rules above so behaviour is
                  ;; uniform when temporal enforcement is disabled (e.g. simple-replay)
                  ;; or an internal kernel skips validation. Other exceptions propagate.
                  (try (temporal/advance-world-time world event-time)
                       (catch clojure.lang.ExceptionInfo e
                         (case (:type (ex-data e))
                           :time-regression
                           {:rejected? true :error :time-regression
                            :rule-id :non-regressive-time}
                           :invalid-event-time
                           {:rejected? true :error :invalid-event-time
                            :rule-id :missing-event-time}
                           (throw e)))))]
    (if (:rejected? advance)
      (temporal-rejection-step protocol world event event-time now time-before
                               (:error advance) (:rule-id advance) (:guard-context advance))

      (let [{world-t :world} advance
            time-after {:block-ts (time-ctx/block-ts world-t)}
            result (attr/with-attribution
                     {:ctx/scenario-id (get-in world [:params :scenario-id])
                      :ctx/run-id run-id
                      :ctx/event-index (:seq event)
                      :ctx/event-type (:action event)}
                     (try
                       (apply-action-with-evidence protocol context world-t event)
                       (catch Exception e
                         (attr/log-with-attr :error "dispatch exception"
                                             {:error (.getMessage e)
                                              :scenario-step (:seq event)
                                              :action (:action event)})
                         (.printStackTrace e)
                         {:ok false :error :dispatch-exception :evidence nil
                          :detail {:message (.getMessage e)
                                   :stack (with-out-str (st/print-stack-trace e))}})))
            ok? (:ok result)
            world-next (if (and ok? (:world result)) (:world result) world-t)

            inv-single (when (and ok? check-inv?)
                         (proto/check-invariants-single protocol world-next))
            inv-trans (when (and ok? check-inv?)
                        (proto/check-invariants-transition protocol world-t world-next))
            legacy-violated? (and ok? check-inv?
                                  (not (and (:ok? inv-single) (:ok? inv-trans))))
            assurance (when (and ok? (not legacy-violated?))
                        (check-transition-assurance protocol context world-t world-next event))
            assurance-violated? (boolean (and assurance (not (:ok? assurance))))
            violated? (or legacy-violated? assurance-violated?)
            ;; Invariant status of THIS step. A rejected step or a step whose
            ;; examination is disabled evaluated nothing: that is :not-evaluated,
            ;; never "ok".
            inv-status (cond
                         (not ok?) :not-evaluated
                         (not check-inv?) :not-evaluated
                         violated? :failed
                         :else :passed)
            ;; Optional :checked key of adapter invariant results: the invariant
            ;; ids the adapter actually evaluated on this step.
            inv-checked (when (and ok? check-inv?)
                          (into #{} (mapcat #(seq (:checked %))) [inv-single inv-trans]))
            all-violations (when violated?
                             (merge (when-not (:ok? inv-single) (:violations inv-single))
                                    (when-not (:ok? inv-trans) (:violations inv-trans))
                                    (:violations assurance)))]
        (when violated?
          (log/error! :transition-invariant-divergence
                      {:scenario-id (get-in context [:scenario :scenario-id])
                       :seq (:seq event)
                       :action (:action event)
                       :violations (keys all-violations)
                       :before (select-keys world-t [:previous-decisions :escrow-transfers
                                                     :pending-settlements :held-adjustments
                                                     :held-ledger/index :resolver-stakes
                                                     :resolver-slash-total :dispute-levels])
                       :after (select-keys world-next [:previous-decisions :escrow-transfers
                                                       :pending-settlements :held-adjustments
                                                       :held-ledger/index :resolver-stakes
                                                       :resolver-slash-total :dispute-levels])}))

        ;; Assemble base runtime context from values available before projection.
        ;; Invariant attestation uses this; projection fields are enriched below.
        (let [replay-ctx {:ctx/event-index (:seq event)
                          :ctx/evidence-hash (:evidence-hash (:evidence result))}]
          ;; Emit invariant attestation evidence (best-effort, :all evidence-mode only)
          ;; Links back to the transition evidence from apply-action-with-evidence
          ;; Preserved at original position — before final-world / ph computation.
          (when (evidence-mode-allows? flags :invariant-attestation)
            (emit-invariant-attestation! replay-ctx inv-single inv-trans
                                         (and ok? check-inv?)))

          (let [result-kw (cond violated? :invariant-violated ok? :ok :else :rejected)
                error-kw (cond
                           assurance-violated? :transition-assurance-failed
                           (not ok?) (:error result))
                event-tags (if (satisfies? proto/EconomicModel protocol)
                             (proto/classify-event protocol event result-kw error-kw)
                             #{})
                final-world (if violated? world-t world-next)
                [proj ph] (if (satisfies? proto/AnalysisModule protocol)
                            (proto/compute-projection protocol final-world)
                            [nil nil])
                metadata (if (satisfies? proto/AnalysisModule protocol)
                           (proto/classify-transition protocol (:action event) result-kw)
                           nil)
                protocol-evidence (protocol-transition-evidence
                                   protocol event result (:ctx/evidence-hash replay-ctx)
                                   world-t final-world)
                execution-node-builder
                (protocol-registry/get-capability
                 (proto/protocol-id protocol) :replay/execution-node)
                protocol-execution
                (when (and ok? execution-node-builder)
                  (execution-node-builder event world-t final-world))
                execution-node
                (when (and (:execution/node protocol-execution)
                           (evidence-mode-allows? flags :execution-node))
                  (emit-protocol-execution-node! flags (:execution/node protocol-execution)))
                protocol-trace-extensions
                (cond-> (:execution/trace-extensions protocol-execution)
                  (keyword? (:execution/node-hash-trace-key protocol-execution))
                  (assoc (:execution/node-hash-trace-key protocol-execution)
                         (:node-hash execution-node)))]
            ;; Enrich context with projection fields once available
            (let [projection-ctx (assoc replay-ctx
                                        :ctx/projection-hash ph
                                        :ctx/world-hash
                                        (hc/hash-with-intent
                                         {:hash/intent :world-structure}
                                         final-world))]
              ;; Emit projection evidence (best-effort, :all evidence-mode only)
              (when (and ph (evidence-mode-allows? flags :projection))
                (emit-projection-evidence! projection-ctx))
              {:ok? (and ok? (not violated?))
               :world final-world
               :trace-entry
               (merge
                {:seq (:seq event)
                 :time event-time
                 :time-before time-before
                 :time-after time-after
                 :agent (:agent event)
                 :action (:action event)
                 :params (:params event)
                 :save-id-as (:save-id-as event)
                 :transition/id (analysis/action->transition-id (:action event))
                 :transition/hash (:ctx/evidence-hash replay-ctx)
                 :result result-kw
                 :error error-kw
                 :extra (:extra result)
                 :detail (:detail result)
                 :event-tags event-tags
                 :invariant-phase :post-event
                 :invariants-ok? (case inv-status :passed true :failed false nil)
                 :invariant-status inv-status
                 :violations all-violations
                 :transition-assurance (:result assurance)
                 :trace-metadata metadata
                 :execution/node-hash (:node-hash execution-node)
                 :world (proto/world-snapshot protocol final-world)
                 :projection proj
                 :projection-hash (:ctx/projection-hash projection-ctx)}
                protocol-evidence
                protocol-trace-extensions
                (when (seq inv-checked) {:invariants-checked inv-checked}))
               :halted? violated?})))))))

;; ---------------------------------------------------------------------------
;; Trace utilities
;; ---------------------------------------------------------------------------

(defn trace-entry->replay-event
  "Strip trace metadata; return the minimal replay event shape.
   Used by counterfactual fork replay so continuation steps do not carry
   stale :world / :result fields from the main-line trace."
  [entry]
  (select-keys entry [:seq :time :agent :action :params :save-id-as]))

;; ---------------------------------------------------------------------------
;; Simulation Loop
;; ---------------------------------------------------------------------------

(defn- persist-event-result! [options event trace-entry progress]
  (when-let [persist! (:execution/event-result-persist! options)]
    (persist! event trace-entry progress)))

;; ---------------------------------------------------------------------------
;; Qualification (GS-00A, fail-closed)
;;
;; Four separate result fields, never collapsed into one another:
;;   :outcome                 execution completion
;;   :expected-error-analysis expected-rejection comparison
;;   :invariant-status /      invariant results (what was actually evaluated)
;;   [:metrics :invariant-results]
;;   :qualification           whether the run may be used as qualification
;;                            evidence; true only on positive evidence.
;; ---------------------------------------------------------------------------

(defn- with-derived-invariant-results
  "Metrics accumulation records only :fail. Add :pass for every invariant id an
   adapter reported as checked (optional :checked key of its invariant results)
   that never failed during the run."
  [metrics trace]
  (let [checked (into #{} (mapcat :invariants-checked) trace)]
    (cond-> metrics
      (seq checked)
      (update :invariant-results
              (fn [results]
                (reduce (fn [acc id] (if (contains? acc id) acc (assoc acc id :pass)))
                        (or results {})
                        checked))))))

(defn- run-invariant-status
  "Aggregate per-step invariant statuses. :passed requires checks enabled, at
   least one step that actually evaluated them, and no failed step; an empty or
   disabled examination is :not-evaluated, never satisfied. `declared-ids` is the
   adapter's InvariantCatalog declaration, or nil when it declares none."
  [trace check-inv? declared-ids]
  (let [by-status (frequencies (map #(:invariant-status % :not-evaluated) trace))
        passed    (get by-status :passed 0)
        failed    (get by-status :failed 0)]
    {:status          (cond
                        (not check-inv?) :not-evaluated
                        (pos? failed)    :failed
                        (pos? passed)    :passed
                        :else            :not-evaluated)
     :checks-enabled? (boolean check-inv?)
     :steps           {:passed        passed
                       :failed        failed
                       :not-evaluated (get by-status :not-evaluated 0)}
     :checked-ids     (into #{} (mapcat :invariants-checked) trace)
     :declared-ids    declared-ids}))

(defn- required-invariant-names [scenario]
  (mapv (fn [req]
          (let [n (if (map? req) (or (:invariant req) (:id req)) req)]
            (if (keyword? n) n (keyword (str n)))))
        (get-in scenario [:expectations :invariants])))

(defn- qualify-run
  "Decide whether a completed run may be used as qualification evidence.
   Returns {:qualifies? :exploratory? :invariant-satisfaction-claim? :reasons}
   plus the required-invariant statuses under :required (for the status map).

   Exploratory modes stay available but are explicit: relaxed expected-error
   enforcement, disabled invariant checking, or disabled expectation evaluation
   where expectations are declared. They never qualify and never claim that
   invariants were satisfied."
  [{:keys [scenario outcome strict-errors? check-inv? evaluate-expectations?
           expected-error-analysis invariant-status metrics trace]}]
  (let [declared      (required-invariant-names scenario)
        expectations? (boolean (or (seq (:expectations scenario))
                                   (seq (:expected-outcomes scenario))))
        required      (cond
                        (empty? declared) {:ok? true :statuses {}}
                        evaluate-expectations?
                        (expectations/evaluate-invariants
                         {:metrics metrics
                          :trace trace
                          :invariant-status invariant-status}
                         (get-in scenario [:expectations :invariants]))
                        :else {:ok? false
                               :statuses (zipmap declared (repeat :not-evaluated))})
        exploratory   (cond-> []
                        (not strict-errors?)
                        (conj :expected-errors-not-enforced)
                        (not check-inv?)
                        (conj :invariant-checking-disabled)
                        (and expectations? (not evaluate-expectations?))
                        (conj :expectations-evaluation-disabled))
        blocking      (cond-> []
                        (not= :pass outcome)
                        (conj :execution-did-not-complete)
                        (and strict-errors? (not (:ok? expected-error-analysis)))
                        (conj :expected-error-mismatch)
                        (not= :passed (:status invariant-status))
                        (conj :invariants-not-satisfied)
                        (not (:ok? required))
                        (conj :required-invariants-not-satisfied))
        reasons       (into exploratory blocking)]
    {:qualifies? (empty? reasons)
     :exploratory? (boolean (seq exploratory))
     :invariant-satisfaction-claim? (and (= :passed (:status invariant-status))
                                         (boolean (:ok? required)))
     :reasons reasons
     :required (:statuses required)}))

(declare run-simulation-loop*)

(defn run-simulation-loop
  "INTERNAL KERNEL — execute the core simulation loop from a given world state
   and event sequence.

   This is an internal function. Prefer `replay-events` or `replay-with-protocol`
   in `resolver-sim.contract-model.replay` for the public API.  `resume-from-snapshot`
   and this kernel form the low-level entry points for counterfactual and forked replays."
  [protocol context scenario-id events world trace metrics options]
  (let [flags (or (:replay-flags options) replay-flags/default-replay-flags)]
    (if (memory-evidence-persistence? flags)
      (binding [evcapture/*capture-event-evidence!* evcapture/commit-event-evidence!]
        (run-simulation-loop* protocol context scenario-id events world trace metrics options))
      (let [persisting-capture (persistence-fn 'resolver-sim.io.event-evidence/capture-event-evidence!)]
        (binding [evcapture/*capture-event-evidence!* @persisting-capture]
          (run-simulation-loop* protocol context scenario-id events world trace metrics options))))))

(defn- run-simulation-loop*
  "Kernel body for run-simulation-loop; evidence persistence is bound by the wrapper."
  [protocol context scenario-id events world trace metrics options]
  (let [{:keys [expected-errors-set strict-expected-errors?
                allow-open-entities? allow-open-disputes?
                agents temporal-cfg temporal-enabled? agent-index
                scenario replay-flags run-id]} options
        context (assoc context :run-id run-id :scenario scenario)
        check-inv? (:check-invariants? (or replay-flags replay-flags/default-replay-flags) true)
        metrics-profile (:metrics-profile replay-flags :protocol)
        supports-alias? (satisfies? proto/SimulationAdapter protocol)]
    (loop [world world
           events events
           trace trace
           metrics metrics
           states {(:seq (first events) 0) (proto/world-snapshot protocol world)}
           world-checkpoints {}
           checkpoint-log []
           diagnostics {}
           id-alias-map {}]
      (if (empty? events)
        (let [open (when-not (or allow-open-entities? allow-open-disputes?)
                     (seq (proto/open-entities protocol world)))]
          (if open
            {:outcome :fail :scenario-id scenario-id :events-processed (count trace) :halt-reason :open-entities-at-end :detail {:open-entities (vec open)} :trace trace :metrics metrics :states states :world-checkpoints world-checkpoints :checkpoint-log checkpoint-log :diagnostics diagnostics :agents agents :protocol protocol :last-valid-world world}
            (let [expected-error-analysis (analysis/analyze-expected-errors scenario trace)
                  ;; Strict by default: only an explicit `false` selects the
                  ;; exploratory (non-strict) mode, which never qualifies.
                  strict-errors? (not (false? strict-expected-errors?))
                  expected-errors-mismatch? (and strict-errors?
                                                 (not (:ok? expected-error-analysis)))
                  outcome (if expected-errors-mismatch? :fail :pass)
                  halt-reason (when expected-errors-mismatch? :expected-error-mismatch)
                  metrics' (with-derived-invariant-results metrics trace)
                  run-inv-status (run-invariant-status
                                  trace check-inv?
                                  (when (satisfies? proto/InvariantCatalog protocol)
                                    (set (proto/invariant-ids protocol))))
                  qualification (qualify-run
                                 {:scenario scenario
                                  :outcome outcome
                                  :strict-errors? strict-errors?
                                  :check-inv? check-inv?
                                  :evaluate-expectations? (:evaluate-expectations?
                                                           (or replay-flags replay-flags/default-replay-flags)
                                                           true)
                                  :expected-error-analysis expected-error-analysis
                                  :invariant-status run-inv-status
                                  :metrics metrics'
                                  :trace trace})]
              ;; Temporal recording must follow expected-error analysis so the
              ;; persisted outcome equals the returned final replay outcome.
              (temporal/maybe-record-temporal! temporal-cfg temporal-enabled? scenario-id outcome world metrics trace)
              (attr/with-attribution
                {:ctx/scenario-id scenario-id
                 :ctx/run-id run-id}
                (attr/log-with-attr :info "scenario/end" {:id scenario-id :outcome outcome}))
              {:context/version "1.0"
               :context/source {:scenario-id scenario-id :run-id run-id}
               :execution {:mode (execution-mode scenario)
                           :batch-policy (when (= :deterministic-batch (execution-mode scenario))
                                           batch-commit-policy)}
               :outcome outcome
               :events-processed (count trace)
               :halt-reason halt-reason
               :expected-error-analysis expected-error-analysis
               :invariant-status (assoc run-inv-status :required (:required qualification))
               :qualification (dissoc qualification :required)
               :trace trace
               :metrics metrics'
               :states states
               :agents agents
               :protocol protocol
               :world world
               :world-checkpoints world-checkpoints
               :checkpoint-log checkpoint-log
               :diagnostics diagnostics
               :id-alias-map id-alias-map})))
        (if (= :deterministic-batch (execution-mode scenario))
          (let [[bucket rest-events] (group-same-time-bucket events)
                base-world world
                resolved-bucket (mapv (fn [raw]
                                        (if (and supports-alias? (seq id-alias-map))
                                          (let [res (proto/resolve-id-alias protocol raw id-alias-map)]
                                            (if (:ok res) (:event res) raw))
                                          raw))
                                      bucket)
                batch-time (:time (first resolved-bucket))
                metrics' (-> metrics
                             (update :batch-buckets inc)
                             (update :batch-events + (count resolved-bucket)))
                preflight (into {}
                                (map (fn [ev]
                                       (let [s (process-step protocol context base-world ev)]
                                         [(:seq ev)
                                          (if (= :ok (get-in s [:trace-entry :result])) :eligible :ineligible)])))
                                bucket)
                batch-result (reduce
                              (fn [acc raw-event]
                                (if (:halted? acc)
                                  acc
                                  (let [event (if (and supports-alias? (seq (:id-alias-map acc)))
                                                (let [res (proto/resolve-id-alias protocol raw-event (:id-alias-map acc))]
                                                  (if (:ok res) (:event res) raw-event))
                                                raw-event)
                                        working-world (:world acc)
                                        domains (event-conflict-domains* protocol working-world event agent-index)
                                        conflict-domain (some #(when (contains? (:claimed-domains acc) %) %) domains)
                                        winner-seq (get (:claimed-domains acc) conflict-domain)
                                        pre-status (get preflight (:seq event) :ineligible)]
                                    (if conflict-domain
                                      (let [entry (-> (conflict-rejection-entry protocol working-world event pre-status conflict-domain winner-seq replay-flags)
                                                      (assoc :expected-failure?
                                                             (contains? expected-errors-set
                                                                        [(:seq event) (:action event) :batch-conflict])))
                                            next-acc (-> (update-batch-checkpoints acc protocol event
                                                                                   working-world working-world replay-flags)
                                                         (update :trace conj entry)
                                                         (assoc :metrics (metrics/accum-metrics protocol (:metrics acc) event entry agent-index working-world metrics-profile)))]
                                        (persist-event-result! options event entry
                                                               (select-keys next-acc [:world :trace :metrics]))
                                        next-acc)

                                      (if (= :ineligible pre-status)
                                        (let [step (process-step protocol context working-world event)
                                              entry0 (:trace-entry step)
                                              entry (assoc entry0 :commit-status :rejected)
                                              checkpointed (update-batch-checkpoints
                                                            acc protocol event working-world working-world replay-flags)]
                                          (let [next-acc (-> checkpointed
                                                             (update :trace conj entry)
                                                             (assoc :metrics (metrics/accum-metrics protocol (:metrics acc) event entry agent-index working-world metrics-profile)))]
                                            (persist-event-result! options event entry
                                                                   (select-keys next-acc [:world :trace :metrics]))
                                            next-acc))

                                        (let [step (process-step protocol context working-world event)
                                              entry0 (:trace-entry step)
                                              expected-failure? (and (= :rejected (:result entry0))
                                                                     (contains? expected-errors-set
                                                                                [(:seq entry0) (:action entry0) (:error entry0)]))
                                              reject-phase (when (= :rejected (:result entry0))
                                                             (if (:temporal-rule-id entry0) :temporal-rule :batch-commit))
                                              entry (cond-> (assoc entry0
                                                                   :preflight-status pre-status
                                                                   :commit-policy batch-commit-policy
                                                                   :commit-status (if (= :ok (:result entry0)) :accepted :rejected))
                                                      (= :ok (:result entry0)) (assoc :invariant-phase :post-event)
                                                      (= :rejected (:result entry0))
                                                      (assoc :reject-class (:error entry0)
                                                             :reject-phase reject-phase
                                                             :expected-failure? expected-failure?))
                                              new-world (if (= :ok (:result entry)) (:world step) working-world)
                                              alias-key (:save-id-as event)
                                              agent-alias-key (:save-agent-as event)
                                              new-id (when (and alias-key supports-alias? (= :ok (:result entry)))
                                                       (proto/created-id protocol (:action event) (:extra entry)))
                                              new-agent-id (when (and agent-alias-key (= :ok (:result entry)))
                                                             (:agent event))
                                              claimed' (if (= :ok (:result entry))
                                                         (reduce (fn [m d] (assoc m d (:seq event))) (:claimed-domains acc) domains)
                                                         (:claimed-domains acc))
                                              checkpointed (update-batch-checkpoints
                                                            acc protocol event working-world new-world replay-flags)
                                              next-acc (-> checkpointed
                                                           (assoc :world new-world
                                                                  :claimed-domains claimed'
                                                                  :halted? (:halted? step)
                                                                  :id-alias-map (let [m (:id-alias-map acc)]
                                                                                  (cond-> m
                                                                                    (and alias-key new-id) (assoc alias-key new-id)
                                                                                    (and agent-alias-key new-agent-id) (assoc agent-alias-key new-agent-id))))
                                                           (update :trace conj entry)
                                                           (assoc :metrics (metrics/accum-metrics protocol (:metrics acc) event entry agent-index working-world metrics-profile)))]
                                          (persist-event-result! options event entry
                                                                 (select-keys next-acc [:world :trace :metrics]))
                                          next-acc))))))
                              {:world base-world
                               :trace trace
                               :metrics metrics'
                               :states states
                               :world-checkpoints world-checkpoints
                               :checkpoint-log checkpoint-log
                               :diagnostics diagnostics
                               :claimed-domains {}
                               :halted? false
                               :id-alias-map id-alias-map}
                              bucket)]
            (if (:halted? batch-result)
              (do
                (temporal/maybe-record-temporal! temporal-cfg temporal-enabled? scenario-id :fail (:world batch-result) (:metrics batch-result) (:trace batch-result))
                (let [failed-entry (some (fn [e] (when (seq (:violations e)) e))
                                         (reverse (:trace batch-result)))]
                  (when (evidence-mode-allows? replay-flags :invariant-failure)
                    (emit-invariant-failure-evidence!
                     (or (:seq failed-entry) 0) scenario-id
                     (:violations failed-entry))))
                {:outcome :fail :scenario-id scenario-id :events-processed (count (:trace batch-result)) :halt-reason :invariant-violation :trace (:trace batch-result) :metrics (:metrics batch-result) :execution {:mode :deterministic-batch :batch-policy batch-commit-policy} :protocol protocol :states (:states batch-result) :world-checkpoints (:world-checkpoints batch-result) :checkpoint-log (:checkpoint-log batch-result) :diagnostics (:diagnostics batch-result) :last-valid-world (:world batch-result)})
              (let [post-single (when check-inv?
                                  (proto/check-invariants-single protocol (:world batch-result)))
                    post-trans (when check-inv?
                                 (proto/check-invariants-transition protocol base-world (:world batch-result)))
                    post-ok? (if check-inv?
                               (and (:ok? post-single) (:ok? post-trans))
                               true)
                    post-entry {:seq (str "batch-" batch-time)
                                :time batch-time
                                :result (if post-ok? :ok :invariant-violated)
                                :invariant-phase :post-batch
                                :invariants-ok? (when check-inv? post-ok?)
                                :invariant-status (cond (not check-inv?) :not-evaluated
                                                        post-ok? :passed
                                                        :else :failed)
                                :violations (when-not post-ok?
                                              (merge (when-not (:ok? post-single) (:violations post-single))
                                                     (when-not (:ok? post-trans) (:violations post-trans))))
                                :world (proto/world-snapshot protocol (:world batch-result))}
                    trace' (conj (:trace batch-result) post-entry)
                    metrics'' (if post-ok?
                                (:metrics batch-result)
                                (update (:metrics batch-result) :invariant-violations inc))]
                (if post-ok?
                  (recur (:world batch-result)
                         rest-events
                         trace'
                         metrics''
                         (:states batch-result)
                         (:world-checkpoints batch-result)
                         (:checkpoint-log batch-result)
                         (:diagnostics batch-result)
                         (:id-alias-map batch-result))
                  (do
                    (temporal/maybe-record-temporal! temporal-cfg temporal-enabled? scenario-id :fail (:world batch-result) metrics'' trace')
                    {:outcome :fail
                     :scenario-id scenario-id
                     :events-processed (count trace')
                     :halt-reason :invariant-violation
                     :trace trace'
                     :metrics metrics''
                     :execution {:mode :deterministic-batch :batch-policy batch-commit-policy}
                     :protocol protocol
                     :states (:states batch-result)
                     :world-checkpoints (:world-checkpoints batch-result)
                     :checkpoint-log (:checkpoint-log batch-result)
                     :diagnostics (:diagnostics batch-result)
                     :last-valid-world (:world batch-result)})))))
          (let [raw-event (first events)
                event (if (and supports-alias? (seq id-alias-map))
                        (let [res (proto/resolve-id-alias protocol raw-event id-alias-map)]
                          (if (:ok res) (:event res) raw-event))
                        raw-event)
                checkpoint-state {:world-checkpoints world-checkpoints
                                  :checkpoint-log checkpoint-log
                                  :diagnostics diagnostics}
                cp-result (if (capture-world-checkpoint? replay-flags event)
                            (replay-checkpoints/secure-checkpoint-update-strict
                             checkpoint-state :world-checkpoints event world)
                            checkpoint-state)
                checkpoints' (:world-checkpoints cp-result)
                log-after-wc (:checkpoint-log cp-result)
                diag-after-wc (:diagnostics cp-result)
                step (process-step protocol context world event)
                entry0 (:trace-entry step)
                alias-key (:save-id-as raw-event)
                new-id (when (and alias-key supports-alias? (= :ok (:result entry0)))
                         (proto/created-id protocol (:action raw-event) (:extra entry0)))
                new-alias-map (if (and alias-key new-id)
                                (assoc id-alias-map alias-key new-id)
                                id-alias-map)
                expected-failure? (and (= :rejected (:result entry0))
                                       (contains? expected-errors-set
                                                  [(:seq entry0) (:action entry0) (:error entry0)]))
                reject-phase (when (= :rejected (:result entry0))
                               (if (:temporal-rule-id entry0) :temporal-rule :dispatch))
                entry (cond-> entry0
                        (= :rejected (:result entry0))
                        (assoc :reject-class (:error entry0)
                               :reject-phase reject-phase
                               :expected-failure? expected-failure?
                               :event-tags (conj (:event-tags entry0)
                                                 (if expected-failure?
                                                   :expected-revert
                                                   :unexpected-revert))))
                new-trace (conj trace entry)
                new-metrics (metrics/accum-metrics protocol metrics event entry agent-index world metrics-profile)
                new-world (:world step)
                states-result (replay-checkpoints/secure-checkpoint-update
                               {:states states :checkpoint-log log-after-wc :diagnostics diag-after-wc}
                               :states event (proto/world-snapshot protocol new-world))
                new-states (:states states-result)
                checkpoint-log' (:checkpoint-log states-result)
                diagnostics' (:diagnostics states-result)
                checkpoint-log'' (checkpoint-evidence-log replay-flags
                                                          checkpoint-log' event)]
            (persist-event-result! options event entry
                                   {:world new-world :trace new-trace :metrics new-metrics})
            ;; Checkpoint evidence remains best-effort by default. Required mode
            ;; aborts the replay if a declared boundary cannot be evidenced.
            (let [forbidden (set (:fail-on-short-circuits replay-flags))
                  matched (->> (run-scope/risk-events)
                               (mapcat :short-circuits)
                               set
                               (set/intersection forbidden)
                               sort
                               vec)]
              (cond
                (seq matched)
                (do
                  (temporal/maybe-record-temporal! temporal-cfg temporal-enabled? scenario-id :fail new-world new-metrics new-trace)
                  {:outcome :fail
                   :scenario-id scenario-id
                   :events-processed (count new-trace)
                   :halted-at-seq (:seq event)
                   :halt-reason :short-circuit-policy
                   :short-circuit-violations matched
                   :trace new-trace
                   :metrics new-metrics
                   :execution {:mode :sequential}
                   :protocol protocol
                   :last-valid-world new-world
                   :states new-states
                   :world-checkpoints checkpoints'
                   :checkpoint-log checkpoint-log''
                   :diagnostics diagnostics'})

                (:halted? step)
                (do
                  (temporal/maybe-record-temporal! temporal-cfg temporal-enabled? scenario-id :fail (:world step) new-metrics new-trace)
                  (attr/with-attribution
                    {:ctx/scenario-id scenario-id
                     :ctx/run-id run-id}
                    (attr/log-with-attr :error "scenario/halt" {:id scenario-id :seq (:seq event) :reason :invariant-violation}))
                  (when (evidence-mode-allows? replay-flags :invariant-failure)
                    (emit-invariant-failure-evidence!
                     (:seq event) scenario-id
                     (get-in step [:trace-entry :violations])))
                  {:outcome :fail
                   :scenario-id scenario-id
                   :events-processed (count new-trace)
                   :halted-at-seq (:seq event)
                   :halt-reason :invariant-violation
                   :trace new-trace
                   :metrics new-metrics
                   :execution {:mode :sequential}
                   :protocol protocol
                   :last-valid-world world
                   :states new-states
                   :world-checkpoints checkpoints'
                   :checkpoint-log checkpoint-log''
                   :diagnostics diagnostics'})
                :else
                (recur new-world (rest events) new-trace new-metrics new-states checkpoints' checkpoint-log'' diagnostics' new-alias-map)))))))))
