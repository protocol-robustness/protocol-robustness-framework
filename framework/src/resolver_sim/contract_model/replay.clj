(ns resolver-sim.contract-model.replay
  "Open-world scenario replay proto. (Protocol Simulation Kernel)

  Provides the deterministic harness for executing scenarios. This engine
  is designed as a protocol-agnostic template. Implementation details
  (actions, invariants, snapshots) are protocol-specific and provided by
  implementations of the DisputeProtocol interface.

  Replay invariants (after every successful transition):
    1. protocol/check-invariants-single
    2. protocol/check-invariants-transition"
  (:require [clojure.set :as set]
            [clojure.data.json :as json]
            [clojure.java.io :as io]
            [resolver-sim.evidence.config :as evcfg]
            [resolver-sim.evidence.capture :as evcapture]
            [resolver-sim.contract-model.replay.metrics :as metrics]
            [resolver-sim.contract-model.replay.validation :as validation]
            [resolver-sim.contract-model.replay.analysis :as analysis]
            [resolver-sim.contract-model.replay.temporal :as temporal]
            [resolver-sim.contract-model.replay.flags :as replay-flags]
            [resolver-sim.contract-model.replay.checkpoints :as replay-checkpoints]
            [resolver-sim.contract-model.replay.execution :as execution]
            [resolver-sim.contract-model.replay.frames :as frames]
            [resolver-sim.contract-model.replay.profile-adapter :as profile-adapter]
            [resolver-sim.execution.api :as execution-checkpoint]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.protocols.protocol :as proto]
            [resolver-sim.protocols.registry :as preg]
            [resolver-sim.util.attribution :as attr]
            [resolver-sim.contract-model.replay.run-scope :as run-scope]
            [resolver-sim.evidence.chain-registry :as chain-registry]
            [resolver-sim.logging :as log]))

;; ---------------------------------------------------------------------------
;; JSON serialisation helpers (Generic)
;; ---------------------------------------------------------------------------

;; ---------------------------------------------------------------------------
;; Agent Validation (Generic)
;; ---------------------------------------------------------------------------

(defn validate-agents [agents] (validation/validate-agents agents))

;; ---------------------------------------------------------------------------
;; Bridge functions (Legacy Sew support)
;; ---------------------------------------------------------------------------

(defn- sew-protocol
  "The registered `sew-v1` adapter. PRF does not contain it; the host
   application registers it. Throws ex-info naming the missing capability
   rather than failing later on a nil adapter."
  []
  (or (preg/get-protocol "sew-v1")
      (throw (ex-info "Protocol capability \"sew-v1\" is unavailable: no application on the classpath registered it. These bridges take no adapter argument: add the application that provides the adapter to the classpath so it registers itself (protocols.registry/register-extension!), or call replay-with-protocol with the adapter directly."
                      {:missing-capability "sew-v1"
                       :known-protocols (vec (sort (preg/known-protocol-ids)))}))))

(defn build-context
  "Build an execution context for a protocol.

   Protocols must implement DisputeProtocol (build-execution-context).

   One-arg and two-arg arities default to Sew for backward compatibility.
   Prefer the three-arg arity: (build-context protocol agents params)."
  ([agents params]
   (build-context (sew-protocol) agents params))
  ([protocol agents params]
   (proto/build-execution-context protocol agents params)))

(defn sew-dispatch-action
  "Deprecated: call proto/dispatch-action with a protocol instance directly.
   Bridge to proto/dispatch-action using SewProtocol."
  [context world event]
  (proto/dispatch-action (sew-protocol) context world event))

(defn sew-check-invariants-single
  "Deprecated: call proto/check-invariants-single with a protocol instance directly.
   Bridge to proto/check-invariants-single using SewProtocol."
  [world]
  (proto/check-invariants-single (sew-protocol) world))

(defn sew-check-invariants-transition
  "Deprecated: call proto/check-invariants-transition with a protocol instance directly.
   Bridge to proto/check-invariants-transition using SewProtocol."
  [world-before world-after]
  (proto/check-invariants-transition (sew-protocol) world-before world-after))

;; ---------------------------------------------------------------------------
;; Analysis & Result Interpretation
;; ---------------------------------------------------------------------------

(defn- expected-error-key [x] (analysis/expected-error-key x))

(defn finalize-scenario-result
  ([scenario result] (analysis/finalize-scenario-result scenario result {}))
  ([scenario result flags] (analysis/finalize-scenario-result scenario result flags)))

;; ---------------------------------------------------------------------------
;; Temporal Instrumentation
;; ---------------------------------------------------------------------------

(defn- advance-world-time [world event-time] (temporal/advance-world-time world event-time))

;; ---------------------------------------------------------------------------
;; Metrics — registry (must precede validate-scenario which references it)
;; ---------------------------------------------------------------------------

(def population-metrics metrics/population-metrics)
(def base-metrics metrics/base-metrics)
(def accum-metrics metrics/accum-metrics)

(def world-state-root
  "Root an adapter-owned serializable world projection for checkpoint binding."
  replay-checkpoints/world-state-root)

(def simulation-resume-inputs-root
  "Root normalized replay continuation inputs for a frozen execution manifest."
  replay-checkpoints/simulation-resume-inputs-root)

(def simulation-protocol-root
  "Root the adapter identity committed by a simulation checkpoint."
  replay-checkpoints/simulation-protocol-root)

(def simulation-execution-dependencies-root
  "Root sorted semantic dependencies for a manifest-bound simulation run."
  replay-checkpoints/simulation-execution-dependencies-root)

(def build-execution-world-checkpoint
  "Bind a replay world snapshot to the shared execution checkpoint contract."
  replay-checkpoints/build-execution-world-checkpoint)

(def validate-execution-world-checkpoint
  "Validate a bound replay world checkpoint, optionally against a live world."
  replay-checkpoints/validate-execution-world-checkpoint)

(def persist-execution-world-checkpoint!
  "Persist a bound operational replay world in an existing content-addressed store."
  replay-checkpoints/persist-execution-world-checkpoint!)

(def load-execution-world-checkpoint
  "Load and validate a durably installed replay world checkpoint."
  replay-checkpoints/load-execution-world-checkpoint)

(def load-execution-world-checkpoint-lineage
  "Load a durable simulation checkpoint with its validated predecessor chain."
  replay-checkpoints/load-execution-world-checkpoint-lineage)

(def validate-execution-world-checkpoint-successor
  "Validate state, execution scope, authority, and replay continuity for a successor."
  replay-checkpoints/validate-execution-world-checkpoint-successor)

(def load-simulation-recovery-receipt
  "Load and verify a durably retained simulation recovery receipt."
  replay-checkpoints/load-simulation-recovery-receipt)

(def load-simulation-recovery-head
  "Load the latest validated durable simulation recovery receipt for a checkpoint."
  replay-checkpoints/load-simulation-recovery-head)

(def load-simulation-event-result
  "Load and verify a durably retained simulation event-result projection."
  replay-checkpoints/load-simulation-event-result)

(def persist-simulation-event-result!
  "Persist one completed event-result projection in the existing durable CAS."
  replay-checkpoints/persist-simulation-event-result!)

(def simulation-event-work-root
  "Root one simulation event as an execution work identity."
  replay-checkpoints/simulation-event-work-root)

(declare resume-from-snapshot reproduce-execution-world-checkpoint
         reproduce-simulation-recovery-receipt)

(defn resume-from-execution-world-checkpoint
  "Resume replay from a persisted checkpoint after binding and live-state checks.

   The caller supplies the frozen execution identity and any authority issued
   by its existing coordinator. This function does not issue recovery authority
   or derive the continuation: replay context and remaining events are part of
   the persisted checkpoint, and the caller supplies its trusted root. A
   filesystem CAS store is required so event results and recovery receipts are
   durably retained before a successful recovery report is returned."
  [{:keys [protocol checkpoint checkpoint-lineage execution-checkpoint-root execution-manifest-root
           expected-resume-inputs-root starting-basis-root dependencies
           recovery-authority recovery-store recovery-authority-guard]}]
  (let [recovery-store-valid? (string? (:root recovery-store))
        persisted-lineage (when recovery-store-valid?
                            (try
                              (replay-checkpoints/load-execution-world-checkpoint-lineage
                               recovery-store protocol execution-checkpoint-root)
                              (catch Exception _ nil)))
        validation (replay-checkpoints/validate-execution-world-checkpoint
                    protocol nil checkpoint)
        binding (:execution/checkpoint-binding checkpoint)
        replay-inputs (:simulation/resume-inputs checkpoint)
        lineage-valid? (and (:valid? persisted-lineage)
                            (:valid? checkpoint-lineage)
                            (= execution-checkpoint-root
                               (:checkpoint/root persisted-lineage))
                            (= checkpoint
                               (last (:checkpoint/artifacts persisted-lineage)))
                            (= (:checkpoint/artifacts persisted-lineage)
                               (:checkpoint/artifacts checkpoint-lineage))
                            (= (:checkpoint/lineage-roots persisted-lineage)
                               (:checkpoint/lineage-roots checkpoint-lineage))
                            (= execution-checkpoint-root
                               (last (:checkpoint/lineage-roots persisted-lineage))))
        binding-valid? (and (:valid? validation)
                            lineage-valid?
                            (= execution-checkpoint-root
                               (:simulation/execution-world-checkpoint-root checkpoint))
                            (= expected-resume-inputs-root
                               (:simulation/initial-resume-inputs-root checkpoint))
                            (= execution-manifest-root (:execution/manifest-root binding))
                            (= starting-basis-root (:checkpoint/starting-basis-root binding))
                            (= dependencies (:checkpoint/dependencies binding))
                            (if recovery-authority
                              (execution-checkpoint/recovery-compatible?
                               binding
                               (assoc recovery-authority
                                      :manifest-root execution-manifest-root
                                      :starting-basis-root starting-basis-root
                                      :state-root (:simulation/world-root checkpoint)
                                      :dependencies dependencies))
                              false))
        reproduction (when binding-valid?
                       (reproduce-execution-world-checkpoint
                        protocol persisted-lineage checkpoint))
        recovery-head (when (and binding-valid? recovery-store-valid?)
                        (replay-checkpoints/load-simulation-recovery-head
                         recovery-store execution-checkpoint-root))
        recovery-head-reproduction
        (when (= :available (:recovery/head-status recovery-head))
          (reproduce-simulation-recovery-receipt
           protocol recovery-store persisted-lineage checkpoint
           (get-in recovery-head
                   [:recovery/head :execution/recovery-receipt-root])))
        recovery-head-valid?
        (and (not= :unavailable (:recovery/head-status recovery-head))
             (or (= :absent (:recovery/head-status recovery-head))
                 (:valid? recovery-head-reproduction)))]
    (if (and binding-valid?
             (:valid? reproduction)
             recovery-head-valid?
             (string? (:root recovery-store)))
      (let [runtime-state
            (let [initial-progress {:trace (:trace replay-inputs)
                                    :metrics (:metrics replay-inputs)}
                  persist-progress!
                  (fn [progress]
                    (let [persist! #(replay-checkpoints/persist-simulation-recovery-receipt!
                                     recovery-store protocol persisted-lineage checkpoint progress
                                     recovery-authority)]
                      (if recovery-authority-guard
                        (recovery-authority-guard persist!)
                        (persist!))))
                  initial-evidence
                  (persist-progress! initial-progress)
                  latest-evidence (atom initial-evidence)]
              [(assoc (:options replay-inputs)
                      :execution/event-result-persist!
                      (fn [_event _trace-entry progress]
                        (reset! latest-evidence (persist-progress! progress))))
               latest-evidence])
            runtime-options (first runtime-state)
            latest-evidence (second runtime-state)
            resumed (resume-from-snapshot protocol
                                          (:agents replay-inputs)
                                          (:protocol-params replay-inputs)
                                          (:scenario-id replay-inputs)
                                          (:simulation/world-state checkpoint)
                                          (:events replay-inputs)
                                          (:trace replay-inputs)
                                          (:metrics replay-inputs)
                                          runtime-options)
            recovery-evidence @latest-evidence]
        (if (:recovery/receipt-durable? recovery-evidence)
          (merge resumed
                 {:execution/checkpoint-root
                  (:simulation/execution-world-checkpoint-root checkpoint)
                  :recovery/status :resumed-from-reproduced-world
                  :recovery/reproduction reproduction}
                 recovery-evidence)
          {:outcome :invalid
           :halt-reason :simulation-recovery-evidence-not-durable
           :execution/checkpoint-root
           (:simulation/execution-world-checkpoint-root checkpoint)
           :recovery/reproduction reproduction
           :recovery/partial-result resumed
           :recovery/evidence recovery-evidence}))
      {:outcome :invalid
       :halt-reason (cond (not recovery-store-valid?)
                          :simulation-recovery-store-required
                          (not binding-valid?)
                          :simulation-checkpoint-binding-invalid
                          (not recovery-head-valid?)
                          :simulation-recovery-prior-evidence-invalid
                          (not (:valid? reproduction))
                          :simulation-checkpoint-reproduction-failed
                          :else :simulation-checkpoint-binding-invalid)
       :checkpoint/validation validation
       :checkpoint/reproduction reproduction
       :recovery/prior-head-status (:recovery/head-status recovery-head)
       :recovery/prior-reproduction recovery-head-reproduction
       :checkpoint/binding-valid? binding-valid?})))

;; ---------------------------------------------------------------------------
;; Input validation (Generic scenario structure)
;; ---------------------------------------------------------------------------

(defn validate-scenario
  ([scenario] (validation/validate-scenario scenario metrics/base-metrics {}))
  ([scenario effective-metrics] (validation/validate-scenario scenario effective-metrics {}))
  ([scenario effective-metrics opts]
   (validation/validate-scenario scenario effective-metrics opts)))

;; ---------------------------------------------------------------------------
;; Metrics — accumulation
;; ---------------------------------------------------------------------------

(defn- zero-metrics [protocol] (metrics/zero-metrics protocol))

(def process-step
  "Forwarding reference — moved to replay.execution."
  execution/process-step)

;; ---------------------------------------------------------------------------
;; Public API (Generic)
;; ---------------------------------------------------------------------------

(defn- expectation-metric-keys [scenario] (metrics/expectation-metric-keys scenario))

(defn trace-entry->replay-event
  "Strip trace metadata; return the minimal replay event shape.
   Delegates to execution/trace-entry->replay-event."
  [entry]
  (execution/trace-entry->replay-event entry))

(defn- resolve-strict-expected-errors
  "Expected-error enforcement is strict unless the scenario explicitly sets
   `:strict-expected-errors? false` (exploratory mode, never qualifying)."
  [scenario]
  (let [v (:strict-expected-errors? scenario)]
    (if (nil? v) true (boolean v))))

(defn replay-events
  "Replay a scenario and return trace + metrics.

   Returns trace + metrics without evidence chain I/O or signing.
   Under default flags (:evidence-mode :all), protocol-level evidence
   capture still runs in memory; set :evidence-mode :none to suppress
   all evidence capture including protocol-level calls.

   Accepts optional opts map — passed through to `resolve-replay-flags`:
   - :flags   — replay flag overrides (see `replay.flags`)
   - :minimal — use minimal replay flags
   - :run-id  — identifier for the replay run

   Callers (e.g. `replay-with-protocol`) add evidence chain I/O, signing,
   and risk monitoring layers externally."
  [protocol scenario & [opts]]
  (let [flags (replay-flags/resolve-replay-flags
               scenario (assoc (or opts {}) :protocol-id (proto/protocol-id protocol)))
        checkpoint-policy-error
        (try
          (when (= ::replay-flags/invalid-required-checkpoint-boundaries
                   (:required-world-checkpoint-boundaries flags))
            (throw (ex-info "Required checkpoint boundaries must be unique event sequence/action pairs"
                            {:reason :invalid-required-checkpoint-boundaries})))
          (replay-checkpoints/apply-checkpoint-policy-strict
           (:world-checkpoint-policy flags) [] {} (:world-checkpoint-actions flags))
          (when (and (:require-checkpoint-evidence? flags)
                     (or (not= :all (:evidence-mode flags))
                         (= :omit (:world-checkpoint-policy flags))
                         (and (some? (:world-checkpoint-actions flags))
                              (empty? (:world-checkpoint-actions flags)))))
            {:reason :required-checkpoint-evidence-disabled-by-policy})
          (catch Exception error
            (merge {:reason :invalid-checkpoint-policy}
                   (ex-data error))))
        vocab (if (satisfies? proto/EconomicModel protocol)
                (proto/metric-vocabulary protocol)
                #{})
        effective-metrics (into (into metrics/base-metrics vocab)
                                (or (metrics/expectation-metric-keys scenario) #{}))
        validation (validate-scenario scenario effective-metrics
                                      {:strict-validation? (:strict-validation? flags)})
        temporal-cfg (:temporal-evidence scenario)
        temporal-enabled? (:temporal-enabled? flags)
        validation (if (and (:ok validation) (:yield-dt-validation? flags))
                     (let [yield-val (requiring-resolve 'resolver-sim.contract-model.replay.yield/validate-dt-time-alignment)
                           dt-check (yield-val (:events scenario []))]
                       (if (:ok dt-check) validation dt-check))
                     validation)]
    (cond
      checkpoint-policy-error
      {:outcome :invalid :scenario-id (:scenario-id scenario) :events-processed 0
       :trace [] :metrics (metrics/zero-metrics protocol (:metrics-profile flags))
       :halt-reason (:reason checkpoint-policy-error) :protocol protocol
       :checkpoint-policy/error checkpoint-policy-error}

      (not (:ok validation))
      {:outcome :invalid :scenario-id (:scenario-id scenario) :events-processed 0 :trace [] :metrics (metrics/zero-metrics protocol (:metrics-profile flags)) :halt-reason (:error validation) :protocol protocol}

      :else
      (binding [evcapture/*capture-event-evidence!* (if (= :none (:evidence-mode flags))
                                                      evcapture/noop-capture
                                                      evcapture/*capture-event-evidence!*)]
        (let [agents (:agents scenario)
              p-params (get scenario :protocol-params {})
              context (cond-> (-> (proto/build-execution-context protocol agents p-params)
                                  (assoc :replay-flags flags
                                         :replay/requirements (set (or (:replay/requirements scenario)
                                                                       (:replay/requirements p-params)))))
                        ;; This value is supplied by the trusted replay caller,
                        ;; never read from scenario or protocol parameters.
                        (:cancellation/execution opts)
                        (assoc :cancellation/execution (:cancellation/execution opts)))
              agent-index (:agent-index context)
              scenario-id (:scenario-id scenario)
              run-id (or (:run-id opts) (:run-id scenario) (str scenario-id "-run"))
            ;; The execution loop derives per-event evidence attribution from
            ;; world parameters. Preserve the explicit input identity there
            ;; for every protocol before processing its first transition.
            ;; Run/execution identity is ALSO assoc'd into the world itself
            ;; because shared-withdrawal application-order commitments require
            ;; it (liquid_lending/current-application-order). Without it every
            ;; yield_withdraw_shared event is silently rejected
            ;; (:incomplete-application-order), leaving shared-withdrawal
            ;; scenarios vacuously passing without exercising the mechanism
            ;; (matches the legacy contract-model.replay.yield fix).
              world0 (-> (proto/init-world protocol scenario)
                         (assoc-in [:params :scenario-id] scenario-id)
                         (cond-> (= "yield-v1" (proto/protocol-id protocol))
                            ;; Run/execution identity is assoc'd into the world
                            ;; because shared-withdrawal application-order
                            ;; commitments require it
                            ;; (liquid_lending/current-application-order).
                            ;; Without it every yield_withdraw_shared event is
                            ;; silently rejected (:incomplete-application-order),
                            ;; leaving shared-withdrawal scenarios vacuously
                            ;; passing without exercising the mechanism (matches
                            ;; the legacy contract-model.replay.yield fix).
                           (assoc :run/id run-id
                                  :execution/id (str run-id "-execution"))))
              runtime-context (if-let [initialize-store
                                       (get-in context [:cancellation/execution
                                                        :store/initialize])]
                                (do
                                  (when-not (fn? initialize-store)
                                    (throw (ex-info "cancellation store initializer must be callable"
                                                    {:reason :cancellation/store-initializer-invalid})))
                                  (assoc context :cancellation/execution
                                         (initialize-store world0)))
                                context)
              replay-world (or (get-in runtime-context
                                       [:cancellation/execution :world/current])
                               world0)
              events (sort-by :seq (:events scenario))
              expected-errors-set (set (map expected-error-key (:expected-errors scenario [])))
              strict-expected-errors? (resolve-strict-expected-errors scenario)
              options {:expected-errors-set expected-errors-set
                       :strict-expected-errors? strict-expected-errors?
                       :allow-open-entities? (:allow-open-entities? scenario)
                       :allow-open-disputes? (:allow-open-disputes? scenario)
                       :agents agents
                       :temporal-cfg temporal-cfg
                       :temporal-enabled? temporal-enabled?
                       :agent-index agent-index
                       :scenario scenario
                       :run-id run-id
                       :replay-flags flags}
              run-loop #(execution/run-simulation-loop protocol runtime-context scenario-id events replay-world [] (metrics/zero-metrics protocol (:metrics-profile flags)) options)
              ;; Risk-event isolation: always run under a fresh risk context so
              ;; that :fail-on-short-circuits and the per-step loop check read only
              ;; events from this run, never stale events left in the shared atom
              ;; by an earlier direct replay-events call. The captured events are
              ;; attached to the result for the post-hoc policy check below.
              raw-result (run-scope/with-run-scope (set (:fail-on-short-circuits flags))
                           (let [result (run-loop)]
                             (assoc result :yield/risk-events (run-scope/risk-events))))
              trimmed-result (replay-checkpoints/apply-checkpoint-policy-to-result-strict
                              (:world-checkpoint-policy flags)
                              raw-result
                              (:world-checkpoint-actions flags))
              triggered (set (mapcat :short-circuits (:yield/risk-events trimmed-result)))
              forbidden (set (:fail-on-short-circuits flags))
              policy-result (if-let [matched (seq (set/intersection triggered forbidden))]
                              (assoc trimmed-result :outcome :fail
                                     :halt-reason :short-circuit-policy
                                     :short-circuit-violations (vec (sort matched)))
                              trimmed-result)
              finalized-result (if (:evaluate-expectations? flags true)
                                 (finalize-scenario-result scenario policy-result flags)
                                 policy-result)]
        ;; The simulation kernel may not retain this source-level identity in
        ;; its accumulator. Every replay result nevertheless has the explicit
        ;; scenario input available at this boundary, so preserve it before
        ;; protocol-neutral consumers construct entries or finalizations.
          (let [required-boundaries (:required-world-checkpoint-boundaries flags)
                trace (:trace finalized-result)
                checkpoint-log (:checkpoint-log finalized-result)
                evidenced-seqs (into #{}
                                     (keep (fn [entry]
                                             (when (and (= :world-checkpoints (:checkpoint/target entry))
                                                        (= :registered (:checkpoint/evidence-status entry)))
                                               (:event/seq entry))))
                                     checkpoint-log)
                coverage (when (seq required-boundaries)
                           (let [available (into #{}
                                                 (keep (fn [entry]
                                                         (let [boundary {:event/seq (:seq entry)
                                                                         :event/action (:action entry)}]
                                                           (when (and (contains? evidenced-seqs (:seq entry))
                                                                      (some #{boundary} required-boundaries))
                                                             boundary))))
                                                 trace)]
                             {:required-boundaries required-boundaries
                              :evidenced-boundaries (vec (filter available required-boundaries))
                              :missing-boundaries (vec (remove available required-boundaries))
                              :complete? (= (set required-boundaries) available)}))
                result (cond-> finalized-result
                         (nil? (:scenario-id finalized-result))
                         (assoc :scenario-id (:scenario-id scenario))
                         coverage
                         (assoc :checkpoint/coverage coverage))]
            (assoc result :accepted-frames (frames/accepted-frames result))))))))

(defn- attest-var
  "Resolve an attestation-path var on demand.  requiring-resolve throws when the
   namespace cannot load; no fallback is provided."
  [sym]
  (requiring-resolve sym))

(defn replay-with-protocol
  "Full replay plus evidence-chain, persistence, signing, timestamping and
   risk-monitor integration.

   Layers evidence chain, I/O, and risk monitoring on top of `replay-events`.
   Optional third argument `replay-opts` may include `:flags` (see `replay.flags`).
   Scenario `:options {:minimal true}` or `:options {:flags {...}}` merge the same way."
  ([protocol scenario] (replay-with-protocol protocol scenario {}))
  ([protocol scenario replay-opts]
   (chain-registry/with-fresh-registry
     (chain-registry/with-fresh-chain-cursor
       (run-scope/with-run-scope nil
         (let [scenario-id (:scenario-id scenario)
               run-id (or (:run-id replay-opts) (:run-id scenario) (str scenario-id "-run"))
               ;; Event evidence is emitted inside replay-events. Bind the
               ;; explicit input identity before entering that kernel so every
               ;; persisted record is attributable to its scenario and run.
               result (attr/with-attribution
                        {:ctx/scenario-id scenario-id
                         :ctx/run-id run-id}
                        (replay-events protocol scenario (assoc replay-opts :run-id run-id)))]
           (if (= :invalid (:outcome result))
             result
             (let [run-id (get-in result [:context/source :run-id])
                   scenario-id (or (:scenario-id result)
                                   (get-in result [:context/source :scenario-id]))]
               (attr/with-attribution
                 {:ctx/scenario-id scenario-id
                  :ctx/run-id run-id}
                 (attr/log-with-attr :info "scenario/start" {:id scenario-id}))
               (when-let [theory (:diagnostics result)]
                 (try
                   (let [f (io/file (evcfg/artifact-path :theory-eval))]
                     (.mkdirs (.getParentFile f))
                     (spit f (json/write-str theory {:indent true})))
                   (catch Exception e
                     (log/warn! :theory-diagnostics-write-failed
                                {:path (evcfg/artifact-path :theory-eval)
                                 :error (.getMessage e)}))))
               (when-not (:skip-finalize replay-opts)
                 (let [signing-key (or (:signing-key replay-opts)
                                       @(attest-var 'resolver-sim.evidence.chain/*signing-key*)
                                       (System/getenv "PRF_SIGNING_KEY"))
                       signing-pw (or (:signing-password replay-opts)
                                      @(attest-var 'resolver-sim.evidence.chain/*signing-password*)
                                      (System/getenv "PRF_SIGNING_PASSWORD"))
                       tsa-url (or (:tsa-url replay-opts)
                                   @(attest-var 'resolver-sim.evidence.timestamping/*tsa-url*)
                                   (System/getenv "PRF_TSA_URL"))
                       ;; Inner replay is permitted to preserve diagnostic evidence from
                       ;; a dirty checkout. Canonicality is decided separately from the
                       ;; resolved source provenance at the package boundary.
                       allow-dirty? (if (contains? replay-opts :allow-dirty?)
                                      (:allow-dirty? replay-opts)
                                      (let [allow-dirty-binding @(attest-var 'resolver-sim.evidence.chain/*allow-dirty*)]
                                        (if (nil? allow-dirty-binding)
                                          true
                                          allow-dirty-binding)))]
                   ((attest-var 'resolver-sim.evidence.chain/finalize-and-attest!)
                    :run-id run-id
                    :private-key-path signing-key
                    :password signing-pw
                    :tsa-url tsa-url
                    :allow-dirty? allow-dirty?)))
               (chain-registry/register-scenario-snapshot!)
               ;; replay-events now captures risk events under its own fresh
               ;; context, so source :risk-events from the result rather than the
               ;; (now outer) live atom, which is empty again after the inner run.
               (assoc result :risk-events (:yield/risk-events result))))))))))

(defn replay-yield-scenario
  "INTERNAL COMPATIBILITY ADAPTER — delegates to replay.yield/replay-yield-scenario.

   This is a thin bridge for existing callers that imported
   `resolver-sim.contract-model.replay/replay-yield-scenario`.
   Prefer `simple-replay` for new code.

   Removal condition: all callers migrated to simple-replay."
  ([scenario] ((requiring-resolve 'resolver-sim.contract-model.replay.yield/replay-yield-scenario) scenario))
  ([protocol scenario] ((requiring-resolve 'resolver-sim.contract-model.replay.yield/replay-yield-scenario) protocol scenario)))

(defn prepare-simple-scenario
  "Prepare a scenario for simple replay by applying defaults.

   Currently defaults missing :schema-version to \"1.0\".
   Returns {:scenario <prepared-map> :normalizations [<map>...]}.

   Normalization entries have the shape:
     {:field :schema-version :value \"1.0\" :reason :simple-replay-default}

   This is a pure, deterministic function. The input is not mutated."
  [scenario]
  (when-not (map? scenario)
    (throw (ex-info "Simple replay scenario must be a map"
                    {:type :invalid-simple-replay-scenario
                     :replay-profile :simple
                     :expected :map
                     :actual-type (str (class scenario))})))
  (let [has-version? (contains? scenario :schema-version)]
    (if has-version?
      {:scenario scenario
       :normalizations []}
      {:scenario (assoc scenario :schema-version "1.0")
       :normalizations [{:field :schema-version
                         :value "1.0"
                         :reason :simple-replay-default}]})))

(defn normalize-simple-result
  "Add common simple-replay result metadata to a raw result.

   Applies to all outcomes (pass, fail, invalid):
   - :replay-profile :simple
   - :protocol-id (string)
   - :execution descriptor (profile + engine)
   - :context/version and :context/source (if not present)
   - :scenario-normalizations vector

   Does not overwrite existing :outcome, :trace, :metrics or :halt-reason."
  [result protocol scenario-normalizations execution-descriptor & [run-id]]
  (let [protocol-id (proto/protocol-id protocol)
        scenario-id (:scenario-id result)
        effective-run-id (or run-id
                             (get-in result [:context/source :run-id])
                             (str scenario-id "-simple-run"))
        base {:replay-profile :simple
              :protocol-id protocol-id
              :execution execution-descriptor}
        base (if (seq scenario-normalizations)
               (assoc base :scenario-normalizations scenario-normalizations)
               base)
        base (if (or (not (:context/version result))
                     (not (:context/source result)))
               (assoc base :context/version "1.0"
                      :context/source {:scenario-id scenario-id
                                       :run-id effective-run-id})
               base)]
    (merge result base)))

(defn simple-replay
  "Replay a scenario under the lightweight (:simple) replay profile.

   Two explicit arities:
     (simple-replay protocol scenario)
     (simple-replay protocol scenario replay-opts)

   The simple profile:
   - Disables temporal enforcement and theory DSL evaluation by default
   - Uses relaxed structural validation by default
   - Keeps invariant checks and expected-error / scenario-expectation processing
     enabled unless a safe caller flag changes them
   - Skips evidence, persistence, signing, timestamping, and checkpoints
   - Suppresses protocol-level capture-event-evidence! calls via the no-op
     capture binding
   - Skips risk-monitor side effects

   Dispatches protocol-specific execution through a single execution plan that
   supplies both the runner and its published execution descriptor. The default
   plan uses replay-events; protocol-specific plans (such as yield-v1) may
   enforce additional safe execution flags.

   Replay-opts currently supports:
   - :run-id — identifier for the replay run
   - :flags  — replay flag overrides (merged with minimal defaults)

   Prohibited opts (throws ex-info): :evidence-mode, :signing-key,
   :signing-password, :tsa-url, :skip-finalize, :allow-dirty?"
  ([protocol scenario]
   (simple-replay protocol scenario nil))
  ([protocol scenario replay-opts]
   (let [prep (prepare-simple-scenario scenario)
         prepared (:scenario prep)
         normalizations (:normalizations prep)
         simple-opts (profile-adapter/extract-simple-opts replay-opts :simple-replay)
         execution-plan (profile-adapter/simple-execution-plan :simple protocol)
         raw-result ((:run execution-plan) protocol prepared simple-opts)
         validated-result (profile-adapter/validate-simple-adapter-result!
                           raw-result
                           (get-in execution-plan [:execution :adapter/id] :canonical))
         execution-descriptor (:execution execution-plan)]
     (normalize-simple-result validated-result protocol normalizations execution-descriptor (:run-id simple-opts)))))
(defn resume-from-snapshot
  "Resume a simulation from a world snapshot and a sequence of events.
   Useful for exploring counterfactual subgames."
  [protocol agents p-params scenario-id world events trace metrics options]
  (let [resolved-replay-flags (or (:replay-flags options)
                                  (replay-flags/resolve-replay-flags
                                   (:scenario options)
                                   (assoc (or (:replay-opts options) {})
                                          :protocol-id (proto/protocol-id protocol))))
        context (assoc (proto/build-execution-context protocol agents p-params)
                       :replay/requirements
                       (set (or (get-in options [:scenario :replay/requirements])
                                (:replay/requirements p-params)))
                       :replay-flags resolved-replay-flags)
        agent-index (:agent-index context)
        metrics' (if (seq metrics)
                   metrics
                   (metrics/zero-metrics protocol
                                         (:metrics-profile resolved-replay-flags :protocol)))
        expected-errors-set (set (map expected-error-key (:expected-errors (:scenario options) [])))
        strict-expected-errors? (resolve-strict-expected-errors (:scenario options))
        temporal-cfg (:temporal-evidence (:scenario options))
        temporal-enabled? (boolean (:enabled? temporal-cfg))
        run-id (or (:run-id options) (str scenario-id "-resume"))]
    (let [result (execution/run-simulation-loop protocol context scenario-id events world trace metrics'
                                                (merge {:expected-errors-set expected-errors-set
                                                        :strict-expected-errors? strict-expected-errors?
                                                        :allow-open-entities? true
                                                        :allow-open-disputes? true
                                                        :agents agents
                                                        :temporal-cfg temporal-cfg
                                                        :temporal-enabled? temporal-enabled?
                                                        :agent-index agent-index
                                                        :run-id run-id}
                                                       options))]
      (assoc result :accepted-frames (frames/accepted-frames result)))))

(defn reproduce-execution-world-checkpoint
  "Independently replay retained checkpoint history from its lineage root.

   This verifies that the committed operational world, trace and metrics can
   be reproduced by the selected protocol adapter before continuation is
   allowed. Event evidence is regenerated in memory so retained trace identities
   can be compared; examination does not publish or authorize domain state."
  [protocol checkpoint-lineage checkpoint]
  (try
    (let [artifacts (:checkpoint/artifacts checkpoint-lineage)
          initial (first artifacts)
          initial-inputs (:simulation/resume-inputs initial)
          current-inputs (:simulation/resume-inputs checkpoint)
          initial-events (:events initial-inputs)
          remaining-events (:events current-inputs)
          consumed-count (when (and (vector? initial-events)
                                    (vector? remaining-events))
                           (- (count initial-events) (count remaining-events)))
          event-suffix? (and (some? consumed-count)
                             (not (neg? consumed-count))
                             (<= consumed-count (count initial-events))
                             (= remaining-events
                                (subvec initial-events consumed-count)))
          errors (cond-> []
                   (not (:valid? checkpoint-lineage))
                   (conj :simulation-checkpoint/lineage-invalid)
                   (not (and (map? initial) (map? initial-inputs)))
                   (conj :simulation-checkpoint/lineage-root-unavailable)
                   (not (vector? initial-events))
                   (conj :simulation-checkpoint/initial-events-invalid)
                   (not event-suffix?)
                   (conj :simulation-checkpoint/event-continuation-mismatch))]
      (if (seq errors)
        {:valid? false :errors errors}
        (let [consumed-events (subvec initial-events 0 consumed-count)
              initial-world (:simulation/world-state initial)
              options (:options initial-inputs)
              resolved-flags (or (:replay-flags options)
                                 (replay-flags/resolve-replay-flags
                                  (:scenario options)
                                  (assoc (or (:replay-opts options) {})
                                         :protocol-id (proto/protocol-id protocol))))
              run-id (or (:run-id options)
                         (get-in initial-world [:run/id])
                         (str (:scenario-id initial-inputs) "-run"))
              examination-options (assoc options
                                         :run-id run-id
                                         :allow-open-entities? true
                                         :allow-open-disputes? true
                                         :strict-expected-errors? false
                                         :scenario (-> (:scenario options)
                                                       (assoc :allow-open-entities? true
                                                              :allow-open-disputes? true
                                                              :strict-expected-errors? false)
                                                       (assoc :temporal-evidence nil))
                                         :replay-flags (assoc resolved-flags
                                                              :evidence-mode :all))
              reproduced (run-scope/with-run-scope nil
                           (resume-from-snapshot
                            protocol
                            (:agents initial-inputs)
                            (:protocol-params initial-inputs)
                            (:scenario-id initial-inputs)
                            initial-world
                            consumed-events
                            (:trace initial-inputs)
                            (:metrics initial-inputs)
                            examination-options))
              reproduced-world-root (when (map? (:world reproduced))
                                      (replay-checkpoints/world-state-root
                                       protocol (:world reproduced)))
              matches? (and (= :pass (:outcome reproduced))
                            (= (:simulation/world-root checkpoint)
                               reproduced-world-root)
                            (= (:trace current-inputs) (:trace reproduced))
                            (= (:metrics current-inputs) (:metrics reproduced)))]
          {:valid? matches?
           :errors (cond-> []
                     (not= :pass (:outcome reproduced))
                     (conj :simulation-checkpoint/reproduction-did-not-complete)
                     (not= (:simulation/world-root checkpoint) reproduced-world-root)
                     (conj :simulation-checkpoint/reproduced-world-mismatch)
                     (not= (:trace current-inputs) (:trace reproduced))
                     (conj :simulation-checkpoint/reproduced-trace-mismatch)
                     (not= (:metrics current-inputs) (:metrics reproduced))
                     (conj :simulation-checkpoint/reproduced-metrics-mismatch))
           :execution/reproduced-event-count (count consumed-events)
           :simulation/reproduced-world-root reproduced-world-root})))
    (catch Exception error
      {:valid? false
       :errors [:simulation-checkpoint/reproduction-error]
       :error/type (str (class error))})))

(defn compare-simulation-checkpoints
  "Compare persisted simulation checkpoints through the generic execution
   comparator after validating both lineages and reproducing both states."
  [protocol store baseline-root candidate-root]
  (let [baseline-lineage (replay-checkpoints/load-execution-world-checkpoint-lineage
                          store protocol baseline-root)
        candidate-lineage (replay-checkpoints/load-execution-world-checkpoint-lineage
                           store protocol candidate-root)
        baseline (peek (:checkpoint/artifacts baseline-lineage))
        candidate (peek (:checkpoint/artifacts candidate-lineage))
        baseline-reproduction (when (:valid? baseline-lineage)
                                (reproduce-execution-world-checkpoint
                                 protocol baseline-lineage baseline))
        candidate-reproduction (when (:valid? candidate-lineage)
                                 (reproduce-execution-world-checkpoint
                                  protocol candidate-lineage candidate))]
    (if-not (and (:valid? baseline-lineage)
                 (:valid? candidate-lineage)
                 (:valid? baseline-reproduction)
                 (:valid? candidate-reproduction))
      {:comparison/status :invalid
       :comparison/outcome :invalid
       :comparison/errors
       (cond-> []
         (not (:valid? baseline-lineage))
         (conj {:side :baseline :lineage baseline-lineage})
         (not (:valid? candidate-lineage))
         (conj {:side :candidate :lineage candidate-lineage})
         (and baseline-lineage (not (:valid? baseline-reproduction)))
         (conj {:side :baseline :reproduction baseline-reproduction})
         (and candidate-lineage (not (:valid? candidate-reproduction)))
         (conj {:side :candidate :reproduction candidate-reproduction}))}
      (let [protocol-id (proto/protocol-id protocol)
            generic-input
            (fn [root lineage checkpoint]
              {:execution/checkpoint-root root
               :execution/checkpoint-binding (:execution/checkpoint-binding checkpoint)
               :execution/work-projection
               (replay-checkpoints/simulation-checkpoint-work-projection
                protocol-id lineage checkpoint)
               :execution/lineage-verified? true
               :execution/lineage-roots (:checkpoint/lineage-roots lineage)})
            generic-report
            (execution-checkpoint/compare-executions
             (generic-input baseline-root baseline-lineage baseline)
             (generic-input candidate-root candidate-lineage candidate))
            body (merge
                  (select-keys generic-report
                               [:comparison/status :comparison/outcome
                                :comparison/evidence-complete?
                                :comparison/incompatibilities
                                :comparison/work-changes
                                :comparison/conflicting-work
                                :comparison/incomplete-work?
                                :comparison/lineage-relation
                                :comparison/baseline-lineage-roots
                                :comparison/candidate-lineage-roots
                                :comparison/shared-checkpoint-roots
                                :comparison/authority-changed?
                                :comparison/consumer-state-changed?])
                  {:artifact/schema "simulation-execution-checkpoint-comparison.v1"
                   :comparison/baseline-root baseline-root
                   :comparison/candidate-root candidate-root
                   :comparison/baseline-reproduction baseline-reproduction
                   :comparison/candidate-reproduction candidate-reproduction})
            comparison-root
            (hash-ref/sha256-ref
             (hc/domain-hash :simulation-execution-checkpoint-comparison-v1 body))]
        (assoc body :simulation/execution-checkpoint-comparison-root
               comparison-root)))))

(defn reproduce-simulation-recovery-receipt
  "Independently replay the exact event results retained by a recovery receipt."
  [protocol store checkpoint-lineage checkpoint receipt-root]
  (try
    (let [persisted-lineage (try
                              (replay-checkpoints/load-execution-world-checkpoint-lineage
                               store protocol
                               (:simulation/execution-world-checkpoint-root checkpoint))
                              (catch Exception _ nil))
          loaded (replay-checkpoints/load-simulation-recovery-receipt
                  store (:simulation/execution-world-checkpoint-root checkpoint)
                  receipt-root)
          receipt (:recovery/receipt loaded)
          initial (first (:checkpoint/artifacts persisted-lineage))
          initial-inputs (:simulation/resume-inputs initial)
          initial-events (:events initial-inputs)
          initial-trace (:trace initial-inputs)
          result-artifacts (:recovery/event-results loaded)
          completed-results (:recovery/completed-results receipt)
          completed-count (count completed-results)
          artifact-by-work (into {} (map (juxt :simulation/event-root identity)
                                         result-artifacts))
          completed-events (when (and (vector? initial-events)
                                      (<= completed-count (count initial-events)))
                             (subvec initial-events 0 completed-count))
          completed-work-roots (when (vector? completed-events)
                                 (mapv #(simulation-event-work-root
                                         (:simulation/protocol-id checkpoint) %)
                                       completed-events))
          outstanding-work-roots (when (and (vector? initial-events)
                                            (<= completed-count (count initial-events)))
                                   (->> (subvec initial-events completed-count)
                                        (map #(simulation-event-work-root
                                               (:simulation/protocol-id checkpoint) %))
                                        distinct sort vec))
          lineage-valid? (and (:valid? persisted-lineage)
                              (:valid? checkpoint-lineage)
                              (= (:checkpoint/artifacts persisted-lineage)
                                 (:checkpoint/artifacts checkpoint-lineage))
                              (= (:checkpoint/lineage-roots persisted-lineage)
                                 (:checkpoint/lineage-roots checkpoint-lineage))
                              (= checkpoint
                                 (last (:checkpoint/artifacts persisted-lineage))))
          inventory-valid? (and (= completed-count (count result-artifacts))
                                (= completed-count (count completed-work-roots))
                                (every? (fn [[event work-root]]
                                          (let [artifact (get artifact-by-work work-root)]
                                            (= event (:simulation/event artifact))))
                                        (map vector completed-events completed-work-roots))
                                (= (vec (sort completed-work-roots))
                                   (mapv :execution/work-root completed-results))
                                (= outstanding-work-roots
                                   (:recovery/outstanding-work-roots receipt))
                                (= (when (seq completed-work-roots)
                                     (vec (sort completed-work-roots)))
                                   (:recovery/reexecuted-work-roots receipt)))
          errors (cond-> []
                   (not= :available (:recovery/receipt-status loaded))
                   (conj :simulation-recovery/receipt-unavailable)
                   (not lineage-valid?)
                   (conj :simulation-recovery/checkpoint-lineage-invalid)
                   (not (and (vector? initial-events) (vector? initial-trace)))
                   (conj :simulation-recovery/initial-context-invalid)
                   (not inventory-valid?)
                   (conj :simulation-recovery/work-inventory-mismatch))]
      (if (seq errors)
        {:valid? false :errors errors
         :recovery/receipt-root receipt-root
         :recovery/receipt-status (:recovery/receipt-status loaded)}
        (let [initial-world (:simulation/world-state initial)
              options (:options initial-inputs)
              resolved-flags (or (:replay-flags options)
                                 (replay-flags/resolve-replay-flags
                                  (:scenario options)
                                  (assoc (or (:replay-opts options) {})
                                         :protocol-id (proto/protocol-id protocol))))
              run-id (or (:run-id options)
                         (get-in initial-world [:run/id])
                         (str (:scenario-id initial-inputs) "-run"))
              examination-options (assoc options
                                         :run-id run-id
                                         :allow-open-entities? true
                                         :allow-open-disputes? true
                                         :strict-expected-errors? false
                                         :scenario (-> (:scenario options)
                                                       (assoc :allow-open-entities? true
                                                              :allow-open-disputes? true
                                                              :strict-expected-errors? false
                                                              :temporal-evidence nil))
                                         :replay-flags (assoc resolved-flags
                                                              :evidence-mode :all))
              reproduced (run-scope/with-run-scope nil
                           (resume-from-snapshot
                            protocol
                            (:agents initial-inputs)
                            (:protocol-params initial-inputs)
                            (:scenario-id initial-inputs)
                            initial-world
                            (subvec initial-events 0 completed-count)
                            initial-trace
                            (:metrics initial-inputs)
                            examination-options))
              reproduced-event-trace (when (and (vector? (:trace reproduced))
                                                (<= (count initial-trace)
                                                    (count (:trace reproduced))))
                                       (subvec (:trace reproduced)
                                               (count initial-trace)))
              retained-event-trace (mapv :simulation/trace-entry
                                         (mapv artifact-by-work
                                               completed-work-roots))
              reproduced? (and reproduced-event-trace
                               (= retained-event-trace reproduced-event-trace))]
          {:valid? reproduced?
           :errors (cond-> []
                     (not reproduced?)
                     (conj :simulation-recovery/reproduced-results-mismatch))
           :recovery/receipt-root receipt-root
           :recovery/reproduced-event-count completed-count
           :recovery/reproduced-outcome (:outcome reproduced)})))
    (catch Exception error
      {:valid? false
       :errors [:simulation-recovery/reproduction-error]
       :recovery/receipt-root receipt-root
       :error/type (str (class error))})))

(defn result->json-str
  "Serialize a replay result to a JSON string."
  [result]
  ((requiring-resolve 'resolver-sim.io.serialization/serialize-artifact) (dissoc result :protocol)))

;; ---------------------------------------------------------------------------
;; Verification & Determinism
;; ---------------------------------------------------------------------------

(defn replay-idempotent-same-trace?
  "Run the same scenario twice and check deterministic equivalence of key outputs.
   Returns:
     {:idempotent? bool
      :first result
      :second result}

   Equivalence checks:
   - :outcome
   - :halt-reason
   - :events-processed
   - trace result/error sequence
   - final world snapshot in trace tail"
  [protocol scenario]
  (let [r1 (replay-with-protocol protocol scenario)
        r2 (replay-with-protocol protocol scenario)
        trace-shape (fn [r] (mapv (juxt :seq :result :error) (:trace r)))
        last-world (fn [r] (:world (last (:trace r))))
        eq? (and (= (:outcome r1) (:outcome r2))
                 (= (:halt-reason r1) (:halt-reason r2))
                 (= (:events-processed r1) (:events-processed r2))
                 (= (trace-shape r1) (trace-shape r2))
                 (= (last-world r1) (last-world r2)))]
    {:idempotent? eq?
     :first r1
     :second r2}))
