(ns resolver-sim.contract-model.replay.checkpoints
  "Checkpoint creation and retention for replay results.

   World checkpoints are captured according to the replay retention policy.
   SPE fork replay only needs pre-decision worlds at configured decision seqs."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.set :as set]
            [clojure.string :as str]
            [resolver-sim.evidence.chain-registry :as chain-registry]
            [resolver-sim.execution.api :as execution-checkpoint]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.logging :as log]
            [resolver-sim.protocols.protocol :as proto])
  (:import [java.io RandomAccessFile]
           [java.time Instant]
           [java.util.concurrent ConcurrentHashMap]
           [java.util.function Function]))

(def ^:const execution-world-checkpoint-schema
  "simulation-execution-world-checkpoint.v1")
(def ^:const simulation-event-result-schema
  "simulation-execution-event-result.v1")
(def ^:const simulation-recovery-head-schema
  "simulation-recovery-head.v1")

(def ^:private simulation-recovery-head-locks (ConcurrentHashMap.))

(defn- simulation-recovery-head-path [store checkpoint-root]
  (let [digest (subs checkpoint-root (count "sha256:"))]
    (io/file (:root store) (str ".simulation-" digest ".recovery-head.edn"))))

(declare load-simulation-recovery-receipt)

(defn- simulation-hash-data
  "Project runtime-only values into deterministic data before domain hashing.
   Instants retain their typed ISO-8601 value. Registered module operations
   use the existing module ID and operation key as symbolic identities;
   anonymous functions elsewhere fail closed because their captured
   environment has no declared identity. These symbolic identities do not
   establish source or dependency closure."
  [value]
  (cond
    (instance? Instant value)
    {:simulation/temporal-type :instant
     :simulation/temporal-value (.toString ^Instant value)}
    (instance? Double value)
    {:simulation/numeric-type :binary64
     :simulation/numeric-bits (Long/toHexString
                               (Double/doubleToLongBits ^Double value))}
    (instance? Float value)
    {:simulation/numeric-type :binary32
     :simulation/numeric-bits (Integer/toHexString
                               (Float/floatToIntBits ^Float value))}
    (fn? value)
    (let [function-symbol (.getName (class value))]
      (when (re-find #"\$(?:fn|anon|lambda)__\d+" function-symbol)
        (throw (ex-info "Anonymous runtime function has no stable checkpoint identity"
                        {:reason :simulation-checkpoint/unrooted-runtime-function
                         :function-class function-symbol})))
      {:simulation/function-symbol function-symbol})
    (map? value)
    (let [lookup-value (if (instance? clojure.lang.Sorted value)
                         (into {} value)
                         value)
          module-id (:module/id lookup-value)
          operations (:ops lookup-value)
          lookup-value (if (and (keyword? module-id)
                                (map? operations)
                                (every? fn? (vals operations)))
                         (assoc lookup-value
                                :ops (into (sorted-map)
                                           (map (fn [[operation _]]
                                                  [operation {:simulation/module-id module-id
                                                              :simulation/operation operation}])
                                                operations)))
                         lookup-value)]
      (into {} (map (fn [[key item]]
                      [(simulation-hash-data key)
                       (simulation-hash-data item)])) lookup-value))
    (vector? value) (mapv simulation-hash-data value)
    (set? value) (->> value
                      (map simulation-hash-data)
                      (sort-by pr-str)
                      vec)
    (sequential? value) (mapv simulation-hash-data value)
    :else value))

(defn- simulation-domain-hash [domain value]
  (hc/domain-hash domain (simulation-hash-data value)))

(defn- snapshot-root [protocol-id snapshot]
  (hash-ref/sha256-ref
   (simulation-domain-hash :simulation-world-checkpoint-v1
                           {:protocol/id protocol-id :world/snapshot snapshot})))

(defn- operational-world-root [protocol-id world]
  (hash-ref/sha256-ref
   (simulation-domain-hash :simulation-operational-world-v1
                           {:protocol/id protocol-id :world/state world})))

(defn simulation-protocol-root
  "Root the protocol adapter identity committed by a simulation checkpoint."
  [protocol-id]
  (when-not (and (string? protocol-id) (not (str/blank? protocol-id)))
    (throw (ex-info "Simulation protocol identity must be a nonblank string"
                    {:reason :simulation-checkpoint/invalid-protocol-id})))
  (hash-ref/sha256-ref
   (simulation-domain-hash :simulation-protocol-identity-v1
                           {:protocol/id protocol-id})))

(defn simulation-execution-dependencies-root
  "Root the complete sorted simulation dependency map for manifest binding."
  [dependencies]
  (when-not (and (map? dependencies)
                 (every? hash-ref/valid-sha256-ref? (vals dependencies)))
    (throw (ex-info "Simulation execution dependencies must map identifiers to roots"
                    {:reason :simulation-checkpoint/invalid-dependencies})))
  (hash-ref/sha256-ref
   (simulation-domain-hash :simulation-execution-dependencies-v1
                           (into (sorted-map) dependencies))))

(defn- attempt-root [root-fn]
  (try (root-fn) (catch Exception _ nil)))

(defn simulation-resume-inputs-root
  "Root a normalized replay continuation map for inclusion in a frozen manifest.

   Inputs must use vectors for agents, remaining events, and prior trace, plus
   maps for protocol parameters, prior metrics, and replay options."
  [resume-inputs]
  (when-not (and (map? resume-inputs)
                 (vector? (:agents resume-inputs))
                 (map? (:protocol-params resume-inputs))
                 (some? (:scenario-id resume-inputs))
                 (vector? (:events resume-inputs))
                 (vector? (:trace resume-inputs))
                 (map? (:metrics resume-inputs))
                 (map? (:options resume-inputs)))
    (throw (ex-info "Replay continuation inputs are malformed"
                    {:reason :simulation-checkpoint/invalid-resume-inputs})))
  (hash-ref/sha256-ref
   (simulation-domain-hash :simulation-resume-inputs-v1 resume-inputs)))

(defn world-state-root
  "Root the complete operational simulation world with its adapter identity.

   The adapter's lean public snapshot is committed separately."
  [protocol world]
  (let [protocol-id (proto/protocol-id protocol)]
    (when-not (and (string? protocol-id) (map? world))
      (throw (ex-info "World checkpoint requires a protocol ID and world map"
                      {:protocol/id protocol-id :world/type (some-> world class str)})))
    (operational-world-root protocol-id world)))

(defn build-execution-world-checkpoint
  "Bind an adapter-owned world snapshot to the generic execution checkpoint.

   The returned artifact composes existing contracts only. Protocol identity
   is a symbolic dependency root; implementation closure and restoration remain
   the adapter's responsibility."
  [{:keys [protocol world manifest-root starting-basis-root generation fence-root
           dependencies predecessor-root initial-resume-inputs-root agents
           protocol-params scenario-id events trace metrics options]}]
  (let [protocol-id (proto/protocol-id protocol)
        snapshot (proto/world-snapshot protocol world)
        resume-inputs {:agents (vec agents)
                       :protocol-params (or protocol-params {})
                       :scenario-id scenario-id
                       :events (vec events)
                       :trace (vec trace)
                       :metrics (or metrics {})
                       :options (or options {})}
        _ (when-not (and (string? protocol-id) (map? snapshot)
                         (or (nil? dependencies) (map? dependencies))
                         (sequential? agents) (map? (:protocol-params resume-inputs))
                         (some? scenario-id) (sequential? events) (sequential? trace)
                         (map? (:metrics resume-inputs)) (map? (:options resume-inputs)))
            (throw (ex-info "Simulation checkpoint requires a protocol ID, complete replay continuation, and dependency map"
                            {:protocol/id protocol-id
                             :snapshot/type (some-> snapshot class str)
                             :scenario/id scenario-id})))
        state-root (operational-world-root protocol-id world)
        projection-root (snapshot-root protocol-id snapshot)
        protocol-root (simulation-protocol-root protocol-id)
        inputs-root (simulation-resume-inputs-root resume-inputs)
        initial-inputs-root (or initial-resume-inputs-root inputs-root)
        dependencies (or dependencies {})
        _ (when (and (contains? dependencies :simulation/protocol-root)
                     (not= protocol-root (:simulation/protocol-root dependencies)))
            (throw (ex-info "Simulation protocol dependency conflicts with adapter identity"
                            {:protocol/id protocol-id})))
        _ (when (and (contains? dependencies :simulation/initial-resume-inputs-root)
                     (not= initial-inputs-root
                           (:simulation/initial-resume-inputs-root dependencies)))
            (throw (ex-info "Initial replay continuation dependency conflicts with manifest binding"
                            {:scenario/id scenario-id})))
        _ (when (and (nil? predecessor-root)
                     (not= inputs-root initial-inputs-root))
            (throw (ex-info "Initial simulation checkpoint must bind its complete replay inputs"
                            {:scenario/id scenario-id
                             :expected inputs-root
                             :actual initial-inputs-root})))
        binding (execution-checkpoint/build-checkpoint-binding
                 {:manifest-root manifest-root
                  :starting-basis-root starting-basis-root
                  :state-root state-root
                  :generation generation
                  :fence-root fence-root
                  :dependencies (assoc dependencies
                                       :simulation/protocol-root protocol-root
                                       :simulation/initial-resume-inputs-root
                                       initial-inputs-root)
                  :predecessor-root predecessor-root})
        body {:artifact/schema execution-world-checkpoint-schema
              :simulation/protocol-id protocol-id
              :simulation/world-snapshot snapshot
              :simulation/world-projection-root projection-root
              :simulation/world-state world
              :simulation/world-root state-root
              :simulation/resume-inputs resume-inputs
              :simulation/resume-inputs-root inputs-root
              :simulation/initial-resume-inputs-root initial-inputs-root
              :execution/checkpoint-binding binding}
        rooted (assoc body :simulation/execution-world-checkpoint-root
                      (hash-ref/sha256-ref
                       (simulation-domain-hash :simulation-execution-world-checkpoint-v1 body)))]
    rooted))

(defn validate-execution-world-checkpoint
  "Validate the rooted simulation projection, generic execution binding, and
   optionally the supplied current world against the checkpoint state root. A
   protocol is required to establish that the operational state projects to
   the committed snapshot."
  [protocol world artifact]
  (let [protocol-id (:simulation/protocol-id artifact)
        snapshot (:simulation/world-snapshot artifact)
        persisted-world (:simulation/world-state artifact)
        resume-inputs (:simulation/resume-inputs artifact)
        binding (:execution/checkpoint-binding artifact)
        state-root (when (map? persisted-world)
                     (attempt-root #(operational-world-root protocol-id persisted-world)))
        projection-root (attempt-root #(snapshot-root protocol-id snapshot))
        inputs-root (try (simulation-resume-inputs-root resume-inputs)
                         (catch Exception _ nil))
        expected-root (when (map? artifact)
                        (attempt-root
                         #(hash-ref/sha256-ref
                           (simulation-domain-hash :simulation-execution-world-checkpoint-v1
                                                   (dissoc artifact
                                                           :simulation/execution-world-checkpoint-root)))))
        supplied-protocol-id (when protocol
                               (attempt-root #(proto/protocol-id protocol)))
        persisted-world-projection-root (when (and protocol (map? persisted-world))
                                          (attempt-root
                                           #(snapshot-root
                                             protocol-id
                                             (proto/world-snapshot protocol persisted-world))))
        supplied-world-root (when (and protocol world)
                              (attempt-root #(world-state-root protocol world)))
        errors (cond-> []
                 (not= execution-world-checkpoint-schema (:artifact/schema artifact))
                 (conj :simulation-checkpoint/unsupported-schema)
                 (not (and (string? protocol-id) (map? snapshot)))
                 (conj :simulation-checkpoint/invalid-projection)
                 (not (map? persisted-world))
                 (conj :simulation-checkpoint/invalid-operational-state)
                 (not (and (map? resume-inputs)
                           (sequential? (:agents resume-inputs))
                           (map? (:protocol-params resume-inputs))
                           (some? (:scenario-id resume-inputs))
                           (vector? (:events resume-inputs))
                           (vector? (:trace resume-inputs))
                           (map? (:metrics resume-inputs))
                           (map? (:options resume-inputs))))
                 (conj :simulation-checkpoint/invalid-resume-inputs)
                 (not= inputs-root (:simulation/resume-inputs-root artifact))
                 (conj :simulation-checkpoint/resume-inputs-root-mismatch)
                 (not (hash-ref/valid-sha256-ref?
                       (:simulation/initial-resume-inputs-root artifact)))
                 (conj :simulation-checkpoint/invalid-initial-resume-inputs-root)
                 (and (nil? (:checkpoint/predecessor-root binding))
                      (not= inputs-root (:simulation/initial-resume-inputs-root artifact)))
                 (conj :simulation-checkpoint/initial-continuation-root-mismatch)
                 (not= state-root (:simulation/world-root artifact))
                 (conj :simulation-checkpoint/state-root-mismatch)
                 (not= projection-root (:simulation/world-projection-root artifact))
                 (conj :simulation-checkpoint/projection-root-mismatch)
                 (not (:valid? (execution-checkpoint/validate-checkpoint-binding binding)))
                 (conj :simulation-checkpoint/invalid-execution-binding)
                 (not= state-root (:checkpoint/state-root binding))
                 (conj :simulation-checkpoint/execution-state-mismatch)
                 (not= (get-in binding [:checkpoint/dependencies :simulation/protocol-root])
                       (hash-ref/sha256-ref
                        (hc/domain-hash :simulation-protocol-identity-v1
                                        {:protocol/id protocol-id})))
                 (conj :simulation-checkpoint/protocol-binding-mismatch)
                 (not= (:simulation/initial-resume-inputs-root artifact)
                       (get-in binding [:checkpoint/dependencies
                                        :simulation/initial-resume-inputs-root]))
                 (conj :simulation-checkpoint/initial-continuation-binding-mismatch)
                 (not= expected-root (:simulation/execution-world-checkpoint-root artifact))
                 (conj :simulation-checkpoint/root-mismatch)
                 (nil? protocol)
                 (conj :simulation-checkpoint/protocol-required-for-state-verification)
                 (and protocol (not= protocol-id supplied-protocol-id))
                 (conj :simulation-checkpoint/supplied-protocol-mismatch)
                 (and protocol (not= projection-root persisted-world-projection-root))
                 (conj :simulation-checkpoint/persisted-state-projection-mismatch)
                 (and protocol world (not= state-root supplied-world-root))
                 (conj :simulation-checkpoint/supplied-world-mismatch))]
    {:valid? (empty? errors) :errors errors}))

(declare load-execution-world-checkpoint-lineage
         validate-execution-world-checkpoint-successor)

(defn- io-fn
  "Resolve a durable-store function on demand so that the io namespaces are only
   loaded by callers that persist.  No fallback: a load failure throws."
  [sym]
  (requiring-resolve sym))

(defn persist-execution-world-checkpoint!
  "Build and durably retain an operational replay world in the existing CAS.

   The content-addressed store accepts only canonical reversible EDN and only
   reports durable success when the filesystem durability seal is established."
  [store checkpoint-input]
  (let [protocol (:protocol checkpoint-input)
        predecessor-root (:predecessor-root checkpoint-input)
        lineage (when predecessor-root
                  (load-execution-world-checkpoint-lineage store protocol predecessor-root))
        predecessor (last (:checkpoint/artifacts lineage))
        inherited-initial-root (:simulation/initial-resume-inputs-root predecessor)
        supplied-initial-root (:initial-resume-inputs-root checkpoint-input)
        _ (when (and predecessor-root (not (:valid? lineage)))
            (throw (ex-info "Simulation checkpoint predecessor lineage is unavailable or invalid"
                            {:reason :simulation-checkpoint/invalid-predecessor-lineage
                             :predecessor-root predecessor-root
                             :lineage lineage})))
        _ (when (and predecessor-root supplied-initial-root
                     (not= supplied-initial-root inherited-initial-root))
            (throw (ex-info "Successor checkpoint changed its initial replay input root"
                            {:reason :simulation-checkpoint/initial-continuation-lineage-mismatch
                             :predecessor-root predecessor-root})))
        artifact (build-execution-world-checkpoint
                  (assoc checkpoint-input
                         :initial-resume-inputs-root
                         (or supplied-initial-root inherited-initial-root)))
        validation (when predecessor-root
                     (validate-execution-world-checkpoint-successor
                      protocol predecessor artifact))
        _ (when (and predecessor-root (not (:valid? validation)))
            (throw (ex-info "Simulation checkpoint successor does not extend its durable predecessor"
                            {:reason :simulation-checkpoint/invalid-successor
                             :predecessor-root predecessor-root
                             :validation validation})))
        verify (fn [candidate]
                 (:valid? (validate-execution-world-checkpoint protocol nil candidate)))
        result ((io-fn 'resolver-sim.io.content-addressed-store/put-if-absent!)
                store
                {:hash-reference (:simulation/execution-world-checkpoint-root artifact)
                 :artifact artifact
                 :verify verify})]
    (assoc result :checkpoint/artifact artifact)))

(defn load-execution-world-checkpoint
  "Load a durably installed world checkpoint and verify its protocol projection.

   An absent, non-durable, malformed, or semantically invalid object is
   returned as unavailable; callers must not resume from it."
  [store protocol checkpoint-root]
  (let [verify (fn [artifact]
                 (:valid? (validate-execution-world-checkpoint protocol nil artifact)))
        artifact ((io-fn 'resolver-sim.io.content-addressed-store/resolve-durable-artifact) store checkpoint-root verify)]
    (if artifact
      {:checkpoint/status :available
       :checkpoint/root checkpoint-root
       :checkpoint/artifact artifact
       :simulation/world (:simulation/world-state artifact)
       :simulation/resume-inputs (:simulation/resume-inputs artifact)}
      {:checkpoint/status :unavailable
       :checkpoint/root checkpoint-root
       :checkpoint/reason :missing-not-durable-or-invalid})))

(defn validate-execution-world-checkpoint-successor
  "Check rooted simulation checkpoint lineage and monotonic replay progress.

   This validates artifact continuity and accepted trace shape; it does not
   reexecute transitions or establish that the producing process was trusted."
  [protocol predecessor successor]
  (let [predecessor-root (:simulation/execution-world-checkpoint-root predecessor)
        predecessor-binding (:execution/checkpoint-binding predecessor)
        successor-binding (:execution/checkpoint-binding successor)
        previous-inputs (:simulation/resume-inputs predecessor)
        next-inputs (:simulation/resume-inputs successor)
        previous-events (:events previous-inputs)
        next-events (:events next-inputs)
        previous-trace (:trace previous-inputs)
        next-trace (:trace next-inputs)
        vectors-valid? (and (vector? previous-events) (vector? next-events)
                            (vector? previous-trace) (vector? next-trace))
        completed-count (if (and (vector? previous-events) (vector? next-events))
                          (- (count previous-events) (count next-events))
                          -1)
        trace-prefix? (and (vector? previous-trace) (vector? next-trace)
                           (<= (count previous-trace) (count next-trace))
                           (= previous-trace (subvec next-trace 0 (count previous-trace))))
        event-suffix? (and (vector? previous-events) (vector? next-events)
                           (not (neg? completed-count))
                           (= next-events (subvec previous-events completed-count)))
        executed-events (when (and (vector? previous-events)
                                   (not (neg? completed-count))
                                   (<= completed-count (count previous-events)))
                          (subvec previous-events 0 completed-count))
        appended-trace (when (and (vector? previous-trace) (vector? next-trace)
                                  (<= (count previous-trace) (count next-trace))
                                  (= completed-count
                                     (- (count next-trace) (count previous-trace))))
                         (subvec next-trace (count previous-trace)))
        event-trace-match?
        (and executed-events appended-trace
             (= (mapv #(select-keys % [:seq :agent :action :params]) executed-events)
                (mapv #(select-keys % [:seq :agent :action :params]) appended-trace)))
        context-stable? (= (select-keys previous-inputs
                                        [:agents :protocol-params :scenario-id :options])
                           (select-keys next-inputs
                                        [:agents :protocol-params :scenario-id :options]))
        progress-valid? (and vectors-valid? trace-prefix? event-suffix? event-trace-match?
                             (= completed-count (- (count next-trace) (count previous-trace)))
                             context-stable?
                             (if (zero? completed-count)
                               (and (= (:simulation/world-root predecessor)
                                       (:simulation/world-root successor))
                                    (= (:metrics previous-inputs) (:metrics next-inputs)))
                               (= (:simulation/world-snapshot successor)
                                  (:world (peek next-trace)))))
        authority-valid? (and (>= (:checkpoint/generation successor-binding -1)
                                  (:checkpoint/generation predecessor-binding 0))
                              (or (> (:checkpoint/generation successor-binding -1)
                                     (:checkpoint/generation predecessor-binding 0))
                                  (= (:checkpoint/fence-root successor-binding)
                                     (:checkpoint/fence-root predecessor-binding))))
        errors (cond-> []
                 (not (:valid? (validate-execution-world-checkpoint
                                protocol nil predecessor)))
                 (conj :simulation-checkpoint/invalid-predecessor)
                 (not (:valid? (validate-execution-world-checkpoint
                                protocol nil successor)))
                 (conj :simulation-checkpoint/invalid-successor)
                 (not= predecessor-root (:checkpoint/predecessor-root successor-binding))
                 (conj :simulation-checkpoint/predecessor-root-mismatch)
                 (not= (:execution/manifest-root predecessor-binding)
                       (:execution/manifest-root successor-binding))
                 (conj :simulation-checkpoint/manifest-lineage-mismatch)
                 (not= (:checkpoint/starting-basis-root predecessor-binding)
                       (:checkpoint/starting-basis-root successor-binding))
                 (conj :simulation-checkpoint/starting-basis-lineage-mismatch)
                 (not= (:checkpoint/dependencies predecessor-binding)
                       (:checkpoint/dependencies successor-binding))
                 (conj :simulation-checkpoint/dependency-lineage-mismatch)
                 (not= (:simulation/initial-resume-inputs-root predecessor)
                       (:simulation/initial-resume-inputs-root successor))
                 (conj :simulation-checkpoint/initial-continuation-lineage-mismatch)
                 (not authority-valid?)
                 (conj :simulation-checkpoint/authority-lineage-invalid)
                 (not progress-valid?)
                 (conj :simulation-checkpoint/replay-progress-invalid))]
    {:valid? (empty? errors) :errors errors
     :completed-event-count (max 0 completed-count)}))

(defn simulation-event-work-root [protocol-id event]
  (hash-ref/sha256-ref
   (simulation-domain-hash :simulation-execution-event-v1
                           {:protocol/id protocol-id :event event})))

(defn- build-simulation-event-result [protocol-id event trace-entry]
  (let [body {:artifact/schema simulation-event-result-schema
              :simulation/protocol-id protocol-id
              :simulation/event event
              :simulation/event-root (simulation-event-work-root protocol-id event)
              :simulation/trace-entry trace-entry}
        root (hash-ref/sha256-ref
              (simulation-domain-hash :simulation-execution-event-result-v1 body))]
    (assoc body :simulation/event-result-root root)))

(defn- valid-simulation-event-result? [artifact]
  (let [protocol-id (:simulation/protocol-id artifact)
        event (:simulation/event artifact)
        trace-entry (:simulation/trace-entry artifact)
        body (dissoc artifact :simulation/event-result-root)]
    (and (= simulation-event-result-schema (:artifact/schema artifact))
         (string? protocol-id)
         (map? event)
         (map? trace-entry)
         (= (:seq event) (:seq trace-entry))
         (= (:simulation/event-root artifact)
            (simulation-event-work-root protocol-id event))
         (= (:simulation/event-result-root artifact)
            (hash-ref/sha256-ref
             (simulation-domain-hash :simulation-execution-event-result-v1 body))))))

(defn simulation-checkpoint-work-projection
  "Project a validated simulation continuation into generic work/result roots."
  [protocol-id checkpoint-lineage checkpoint]
  (let [artifacts (:checkpoint/artifacts checkpoint-lineage)
        initial (first artifacts)
        initial-inputs (:simulation/resume-inputs initial)
        initial-events (:events initial-inputs)
        initial-trace (:trace initial-inputs)
        current-inputs (:simulation/resume-inputs checkpoint)
        remaining-events (:events current-inputs)
        trace (:trace current-inputs)
        consumed-count (when (and (vector? initial-events)
                                  (vector? remaining-events))
                         (- (count initial-events) (count remaining-events)))
        continuation-valid? (and (some? consumed-count)
                                 (not (neg? consumed-count))
                                 (<= consumed-count (count initial-events))
                                 (= remaining-events
                                    (subvec initial-events consumed-count))
                                 (vector? initial-trace)
                                 (vector? trace)
                                 (<= (+ (count initial-trace) consumed-count)
                                     (count trace)))
        completed-events (when continuation-valid?
                           (subvec initial-events 0 consumed-count))
        completed-trace (when continuation-valid?
                          (subvec trace (count initial-trace)
                                  (+ (count initial-trace) consumed-count)))
        sequence-aligned? (and continuation-valid?
                               (= (mapv :seq completed-events)
                                  (mapv :seq completed-trace)))]
    (when-not (and (:valid? checkpoint-lineage)
                   (= checkpoint (peek artifacts))
                   (string? protocol-id)
                   sequence-aligned?)
      (throw (ex-info "Simulation checkpoint cannot be projected into comparable work"
                      {:reason :simulation-checkpoint/comparison-projection-invalid
                       :lineage/valid? (:valid? checkpoint-lineage)
                       :continuation/valid? continuation-valid?
                       :sequence-aligned? sequence-aligned?})))
    (->> (concat
          (map (fn [event trace-entry]
                 {:execution/work-root (simulation-event-work-root protocol-id event)
                  :execution/work-status :complete
                  :execution/result-root
                  (:simulation/event-result-root
                   (build-simulation-event-result protocol-id event trace-entry))})
               completed-events completed-trace)
          (map (fn [event]
                 {:execution/work-root (simulation-event-work-root protocol-id event)
                  :execution/work-status :outstanding})
               remaining-events))
         (sort-by :execution/work-root)
         vec)))

(defn load-simulation-event-result
  "Load one durable, rooted simulation event result projection."
  [store result-root]
  ((io-fn 'resolver-sim.io.content-addressed-store/resolve-durable-artifact) store result-root
                                                                             valid-simulation-event-result?))

(defn persist-simulation-event-result!
  "Persist one completed simulation event projection in the existing durable CAS."
  [store protocol event trace-entry]
  (let [artifact (build-simulation-event-result (proto/protocol-id protocol)
                                                event trace-entry)
        result-root (:simulation/event-result-root artifact)
        stored ((io-fn 'resolver-sim.io.content-addressed-store/put-if-absent!)
                store {:hash-reference result-root
                       :artifact artifact
                       :verify valid-simulation-event-result?})]
    (when-not (:crash-durable? stored)
      (throw (ex-info "Simulation event result was not durably installed"
                      {:reason :simulation-recovery/result-not-durable
                       :result/root result-root})))
    {:simulation/event-root (:simulation/event-root artifact)
     :simulation/event-result-root result-root
     :status (:status stored)
     :crash-durable? true}))

(defn- simulation-recovery-process-lock [path]
  (.computeIfAbsent simulation-recovery-head-locks path
                    (reify Function (apply [_ _] (Object.)))))

(defn load-simulation-recovery-head
  "Resolve the checkpoint-scoped locator and validate its immutable receipt."
  [store checkpoint-root]
  (let [head-file (simulation-recovery-head-path store checkpoint-root)]
    (if-not (.isFile head-file)
      {:recovery/head-status :absent}
      (try
        (let [head (edn/read-string (slurp head-file))
              expected-keys #{:artifact/schema :execution/checkpoint-root
                              :execution/recovery-receipt-root
                              :recovery/generation :recovery/fence-root}
              receipt-root (:execution/recovery-receipt-root head)
              loaded (load-simulation-recovery-receipt store checkpoint-root receipt-root)
              receipt (:recovery/receipt loaded)
              valid? (and (map? head)
                          (= expected-keys (set (keys head)))
                          (= simulation-recovery-head-schema (:artifact/schema head))
                          (= checkpoint-root (:execution/checkpoint-root head))
                          (hash-ref/valid-sha256-ref? receipt-root)
                          (integer? (:recovery/generation head))
                          (hash-ref/valid-sha256-ref? (:recovery/fence-root head))
                          (= :available (:recovery/receipt-status loaded))
                          (= receipt-root (:execution/recovery-receipt-root receipt))
                          (= (:recovery/generation head) (:recovery/generation receipt))
                          (= (:recovery/fence-root head) (:recovery/fence-root receipt)))]
          (if valid?
            {:recovery/head-status :available
             :recovery/head head
             :recovery/receipt receipt
             :recovery/event-results (:recovery/event-results loaded)}
            {:recovery/head-status :unavailable
             :recovery/head-reason :malformed-or-unresolvable-head}))
        (catch Exception error
          {:recovery/head-status :unavailable
           :recovery/head-reason :malformed-or-unresolvable-head
           :recovery/head-error-type (str (class error))})))))

(defn- persist-simulation-recovery-head!
  [store checkpoint-root receipt]
  (let [head-file (simulation-recovery-head-path store checkpoint-root)
        lock-file (io/file (str (.getPath head-file) ".lock"))
        lock-key (.getCanonicalPath lock-file)]
    (.mkdirs (io/file (:root store)))
    (locking (simulation-recovery-process-lock lock-key)
      (with-open [file (RandomAccessFile. lock-file "rw")
                  channel (.getChannel file)
                  _file-lock (.lock channel)]
        (let [prior-loaded (load-simulation-recovery-head store checkpoint-root)
              prior (:recovery/receipt prior-loaded)
              prior-completed (into {} (map (juxt :execution/work-root
                                                  :execution/result-root)
                                            (:recovery/completed-results prior)))
              next-completed (into {} (map (juxt :execution/work-root
                                                 :execution/result-root)
                                           (:recovery/completed-results receipt)))
              same-fence? (= (:recovery/fence-root prior)
                             (:recovery/fence-root receipt))
              monotonic? (and (every? (fn [[work-root result-root]]
                                        (= result-root (get next-completed work-root)))
                                      prior-completed)
                              (set/subset? (set (:recovery/outstanding-work-roots receipt))
                                           (set (:recovery/outstanding-work-roots prior))))]
          (when (= :unavailable (:recovery/head-status prior-loaded))
            (throw (ex-info "Simulation recovery head is present but invalid"
                            {:reason :simulation-recovery/head-invalid
                             :checkpoint/root checkpoint-root})))
          (when (and prior
                     (or (< (:recovery/generation receipt) (:recovery/generation prior))
                         (and (= (:recovery/generation receipt) (:recovery/generation prior))
                              (not same-fence?))
                         (not monotonic?)))
            (throw (ex-info "Simulation recovery head cannot move backwards or replace retained work"
                            {:reason :simulation-recovery/head-regression
                             :checkpoint/root checkpoint-root
                             :prior-receipt-root
                             (:execution/recovery-receipt-root prior)
                             :next-receipt-root
                             (:execution/recovery-receipt-root receipt)})))
          (let [head {:artifact/schema simulation-recovery-head-schema
                      :execution/checkpoint-root checkpoint-root
                      :execution/recovery-receipt-root
                      (:execution/recovery-receipt-root receipt)
                      :recovery/generation (:recovery/generation receipt)
                      :recovery/fence-root (:recovery/fence-root receipt)}]
            ((io-fn 'resolver-sim.io.atomic-file/write-text!) head-file (str (pr-str head) "\n"))
            {:recovery/head head
             :recovery/head-path (.getPath head-file)}))))))

(defn persist-simulation-recovery-receipt!
  "Persist generic recovery evidence for a reproduced and resumed simulation.

   Event inputs are work identities and their trace entries are result
   projections. Both remain owned by the simulation adapter; the generic
   recovery receipt stores only their roots and the existing CAS provides the
   durability boundary."
  [store protocol checkpoint-lineage checkpoint replay-result recovery-authority]
  (let [checkpoint-root (:simulation/execution-world-checkpoint-root checkpoint)
        persisted-lineage (try
                            (load-execution-world-checkpoint-lineage
                             store protocol checkpoint-root)
                            (catch Exception _ nil))
        artifacts (:checkpoint/artifacts persisted-lineage)
        initial (first artifacts)
        binding (:execution/checkpoint-binding checkpoint)
        initial-inputs (:simulation/resume-inputs initial)
        checkpoint-inputs (:simulation/resume-inputs checkpoint)
        initial-events (:events initial-inputs)
        remaining-at-checkpoint (:events checkpoint-inputs)
        initial-trace (:trace initial-inputs)
        checkpoint-trace (:trace checkpoint-inputs)
        final-trace (:trace replay-result)
        final-metrics (:metrics replay-result)
        protocol-id (:simulation/protocol-id checkpoint)
        processed-count (when (and (vector? initial-events)
                                   (vector? initial-trace)
                                   (vector? final-trace))
                          (- (count final-trace) (count initial-trace)))
        checkpoint-completed-count (when (and (vector? initial-events)
                                              (vector? remaining-at-checkpoint))
                                     (- (count initial-events)
                                        (count remaining-at-checkpoint)))
        prior-head (load-simulation-recovery-head store checkpoint-root)
        _ (when (= :unavailable (:recovery/head-status prior-head))
            (throw (ex-info "Simulation recovery head is present but invalid"
                            {:reason :simulation-recovery/head-invalid
                             :checkpoint/root checkpoint-root})))
        prior-receipt (:recovery/receipt prior-head)
        prior-results (:recovery/completed-results prior-receipt)
        prior-count (count prior-results)
        prior-event-results (:recovery/event-results prior-head)
        prior-results-by-work (into {} (map (juxt :simulation/event-root identity)
                                            prior-event-results))
        replayed-prior-count (min prior-count (max 0 (or processed-count 0)))
        appended-trace (when (and (some? processed-count)
                                  (not (neg? processed-count))
                                  (<= (count initial-trace) (count final-trace)))
                         (subvec final-trace (count initial-trace)))
        processed-events (when (and (some? processed-count)
                                    (not (neg? processed-count))
                                    (<= processed-count (count initial-events)))
                           (subvec initial-events 0 processed-count))
        alignment? (and (= processed-count (count appended-trace))
                        (= (mapv :seq processed-events)
                           (mapv :seq appended-trace)))
        prior-prefix-valid?
        (and (vector? final-trace)
             (= prior-count (count prior-event-results))
             (every? true?
                     (map-indexed
                      (fn [index event]
                        (let [work-root (simulation-event-work-root protocol-id event)
                              result (get prior-results-by-work work-root)]
                          (and result
                               (= event (:simulation/event result))
                               (= (:simulation/trace-entry result)
                                  (nth final-trace (+ (count initial-trace) index))))))
                      (take replayed-prior-count initial-events))))
        trace-prefix? (and (vector? checkpoint-trace)
                           (<= (count checkpoint-trace) (count final-trace))
                           (= checkpoint-trace
                              (subvec final-trace 0 (count checkpoint-trace))))
        checkpoint-continuation-valid?
        (and (some? checkpoint-completed-count)
             (some? processed-count)
             (not (neg? checkpoint-completed-count))
             (<= checkpoint-completed-count (count initial-events))
             (= remaining-at-checkpoint
                (subvec initial-events checkpoint-completed-count))
             trace-prefix?
             (>= processed-count checkpoint-completed-count))]
    (when-not (and (:valid? persisted-lineage)
                   (:valid? checkpoint-lineage)
                   (= (:checkpoint/artifacts persisted-lineage)
                      (:checkpoint/artifacts checkpoint-lineage))
                   (= (:checkpoint/lineage-roots persisted-lineage)
                      (:checkpoint/lineage-roots checkpoint-lineage))
                   (= checkpoint-root (:checkpoint/root persisted-lineage))
                   (= checkpoint (last artifacts))
                   (= checkpoint-root (last (:checkpoint/lineage-roots checkpoint-lineage)))
                   (map? store)
                   (:valid? (execution-checkpoint/validate-checkpoint-binding binding))
                   (hash-ref/valid-sha256-ref? checkpoint-root)
                   (vector? initial-events)
                   (vector? initial-trace)
                   (vector? processed-events)
                   (vector? appended-trace)
                   (vector? final-trace)
                   (map? final-metrics)
                   alignment?
                   prior-prefix-valid?
                   checkpoint-continuation-valid?
                   (integer? (:generation recovery-authority))
                   (hash-ref/valid-sha256-ref? (:fence-root recovery-authority)))
      (throw (ex-info "Simulation recovery cannot produce a complete event inventory"
                      {:reason :simulation-recovery/invalid-inventory
                       :checkpoint/root checkpoint-root
                       :lineage/valid? (:valid? checkpoint-lineage)
                       :trace/aligned? alignment?
                       :checkpoint/continuation-valid? checkpoint-continuation-valid?})))
    (if (< processed-count prior-count)
      {:recovery/receipt-root (:execution/recovery-receipt-root prior-receipt)
       :recovery/receipt-artifact prior-receipt
       :recovery/receipt-durable? true
       :recovery/head (:recovery/head prior-head)
       :recovery/completed-event-count prior-count
       :recovery/outstanding-event-count
       (count (:recovery/outstanding-work-roots prior-receipt))
       :recovery/result-inventory-root
       (:recovery/result-inventory-root prior-receipt)}
      (let [newly-completed-results
            (->> (map (fn [event trace-entry]
                        (let [persisted (persist-simulation-event-result!
                                         store protocol event trace-entry)]
                          {:execution/work-root (:simulation/event-root persisted)
                           :execution/result-root (:simulation/event-result-root persisted)}))
                      (subvec processed-events prior-count)
                      (subvec appended-trace prior-count))
                 vec)
            completed-results
            (->> (concat prior-results newly-completed-results)
                 (sort-by :execution/work-root)
                 vec)
            outstanding-events (subvec initial-events processed-count)
            outstanding-roots (->> outstanding-events
                                   (map #(simulation-event-work-root protocol-id %))
                                   distinct sort vec)
            completed-roots (mapv :execution/work-root completed-results)
            inventory-root (hash-ref/sha256-ref
                            (simulation-domain-hash :simulation-recovery-inventory-v1
                                                    {:completed completed-results
                                                     :outstanding outstanding-roots}))
            receipt (execution-checkpoint/build-recovery-receipt
                     checkpoint-root binding
                     {:completed-results completed-results
                      :outstanding-work-roots outstanding-roots
                      :reexecuted-work-roots completed-roots
                      :recovery-generation (:generation recovery-authority)
                      :recovery-fence-root (:fence-root recovery-authority)
                      :result-inventory-root inventory-root})
            root (:execution/recovery-receipt-root receipt)
            stored ((io-fn 'resolver-sim.io.content-addressed-store/put-if-absent!)
                    store {:hash-reference root
                           :artifact receipt
                           :verify #(-> (execution-checkpoint/validate-recovery-receipt %)
                                        :valid?)})
            head (when (:crash-durable? stored)
                   (persist-simulation-recovery-head! store checkpoint-root receipt))]
        (when-not (:crash-durable? stored)
          (throw (ex-info "Simulation recovery receipt was not durably installed"
                          {:reason :simulation-recovery/receipt-not-durable
                           :receipt/root root})))
        {:recovery/receipt-root root
         :recovery/receipt-artifact receipt
         :recovery/receipt-durable? true
         :recovery/head (:recovery/head head)
         :recovery/completed-event-count (count completed-results)
         :recovery/outstanding-event-count (count outstanding-events)
         :recovery/result-inventory-root inventory-root}))))

(defn load-simulation-recovery-receipt
  "Load a durable simulation receipt and revalidate its retained event results."
  [store checkpoint-root receipt-root]
  (let [receipt ((io-fn 'resolver-sim.io.content-addressed-store/resolve-durable-artifact)
                 store receipt-root
                 #(-> (execution-checkpoint/validate-recovery-receipt %)
                      :valid?))
        valid-link? (and receipt
                         (= checkpoint-root (:execution/checkpoint-root receipt))
                         (= receipt-root (:execution/recovery-receipt-root receipt)))
        result-artifacts (when valid-link?
                           (mapv (fn [{:keys [execution/work-root execution/result-root]}]
                                   (let [artifact (load-simulation-event-result store result-root)]
                                     (when (and artifact
                                                (= work-root (:simulation/event-root artifact)))
                                       artifact)))
                                 (:recovery/completed-results receipt)))
        inventory-root (when valid-link?
                         (hash-ref/sha256-ref
                          (simulation-domain-hash :simulation-recovery-inventory-v1
                                                  {:completed (:recovery/completed-results receipt)
                                                   :outstanding
                                                   (:recovery/outstanding-work-roots receipt)})))
        results-valid? (and valid-link?
                            (every? some? result-artifacts)
                            (= inventory-root
                               (:recovery/result-inventory-root receipt)))]
    (if results-valid?
      {:recovery/receipt-status :available
       :recovery/receipt-root receipt-root
       :recovery/receipt receipt
       :recovery/event-results result-artifacts}
      {:recovery/receipt-status :unavailable
       :recovery/receipt-root receipt-root
       :recovery/receipt-reason :missing-not-durable-invalid-unlinked-or-incomplete-inventory})))

(defn load-execution-world-checkpoint-lineage
  "Load a durable checkpoint and every predecessor, validating each link and
   rejecting cycles, missing objects, invalid projections, and scope changes."
  [store protocol checkpoint-root]
  (loop [root checkpoint-root seen #{} successors []]
    (cond
      (contains? seen root)
      {:valid? false :reason :simulation-checkpoint/lineage-cycle
       :checkpoint/root root}

      :else
      (let [loaded (load-execution-world-checkpoint store protocol root)]
        (if-not (= :available (:checkpoint/status loaded))
          {:valid? false :reason (:checkpoint/reason loaded)
           :checkpoint/root root}
          (let [checkpoint (:checkpoint/artifact loaded)
                predecessor-root (get-in checkpoint
                                         [:execution/checkpoint-binding
                                          :checkpoint/predecessor-root])]
            (if-not predecessor-root
              (let [ordered (into [checkpoint] (reverse successors))]
                {:valid? true
                 :checkpoint/root checkpoint-root
                 :checkpoint/lineage-roots
                 (mapv :simulation/execution-world-checkpoint-root ordered)
                 :checkpoint/artifacts ordered})
              (let [predecessor (load-execution-world-checkpoint store protocol
                                                                 predecessor-root)
                    prior (when (= :available (:checkpoint/status predecessor))
                            (:checkpoint/artifact predecessor))
                    validation (when prior
                                 (validate-execution-world-checkpoint-successor
                                  protocol prior checkpoint))]
                (if-not (:valid? validation)
                  {:valid? false
                   :reason :simulation-checkpoint/invalid-lineage-link
                   :checkpoint/root root
                   :checkpoint/predecessor-root predecessor-root
                   :validation (or validation predecessor)}
                  (recur predecessor-root (conj seen root) (conj successors checkpoint)))))))))))

(defn secure-checkpoint-update
  "Update the mutable state projection and retain its legacy collision log.
   Immutable pre-event world checkpoints use secure-checkpoint-update-strict."
  [acc key-field event checkpoint-data]
  (let [m (get acc key-field)
        seq-val (:seq event)
        already-exists? (contains? m seq-val)]
    (-> acc
        (update key-field assoc seq-val checkpoint-data)
        (update :checkpoint-log (fnil conj [])
                {:checkpoint/index (count (get acc :checkpoint-log []))
                 :event/seq        seq-val
                 :event/id         (:event/id event)
                 :checkpoint/target key-field
                 :world/hash       (hc/hash-with-intent {:hash/intent :world-structure} checkpoint-data)
                 ;; Captured immediately before process-step dispatch.
                 :checkpoint/type  :pre-event})
        (cond-> already-exists?
          (update-in [:diagnostics :checkpoint-collisions] (fnil conj [])
                     {:seq seq-val :target key-field})))))

(defn secure-checkpoint-update-strict
  "Capture checkpoints without replacing an occupied sequence.

   Exact repeated captures are idempotent. Conflicting captures either throw
   under `:reject` or preserve the original map value and append the complete
   candidate plus both content roots as explicitly conflicting evidence."
  ([acc key-field event checkpoint-data]
   (secure-checkpoint-update-strict acc key-field event checkpoint-data
                                    :retain-conflict))
  ([acc key-field event checkpoint-data collision-policy]
   (when-not (contains? #{:retain-conflict :reject} collision-policy)
     (throw (ex-info "Unsupported checkpoint collision policy"
                     {:reason :unknown-checkpoint-collision-policy
                      :policy collision-policy})))
   (let [checkpoints (or (get acc key-field) {})
         seq-val (:seq event)
         prior (get checkpoints seq-val)
         occupied? (contains? checkpoints seq-val)]
     (cond
       (not occupied?)
       (-> acc
           (assoc key-field (assoc checkpoints seq-val checkpoint-data))
           (update :checkpoint-log (fnil conj [])
                   {:checkpoint/index (count (:checkpoint-log acc []))
                    :event/seq seq-val
                    :event/id (:event/id event)
                    :checkpoint/target key-field
                    :world/hash (hc/hash-with-intent
                                 {:hash/intent :world-structure} checkpoint-data)
                    :checkpoint/type :pre-event}))

       (= prior checkpoint-data)
       acc

       (= collision-policy :reject)
       (throw (ex-info "Conflicting checkpoint already occupies this sequence"
                       {:reason :checkpoint/sequence-conflict
                        :seq seq-val :target key-field
                        :existing/root (hc/hash-with-intent
                                        {:hash/intent :world-structure} prior)
                        :candidate/root (hc/hash-with-intent
                                         {:hash/intent :world-structure} checkpoint-data)}))

       :else
       (let [existing-root (hc/hash-with-intent {:hash/intent :world-structure} prior)
             candidate-root (hc/hash-with-intent {:hash/intent :world-structure}
                                                 checkpoint-data)
             conflict {:checkpoint/seq seq-val
                       :checkpoint/target key-field
                       :checkpoint/event-id (:event/id event)
                       :checkpoint/existing-root existing-root
                       :checkpoint/candidate-root candidate-root
                       :checkpoint/existing-data prior
                       :checkpoint/candidate-data checkpoint-data}
             log-entry {:checkpoint/index (count (:checkpoint-log acc []))
                        :event/seq seq-val
                        :event/id (:event/id event)
                        :checkpoint/target key-field
                        :world/hash candidate-root
                        :checkpoint/type :pre-event
                        :checkpoint/status :conflicting
                        :checkpoint/previous-world-hash existing-root}]
         (-> acc
             (assoc key-field checkpoints)
             (update :checkpoint-log (fnil conj []) log-entry)
             (update-in [:diagnostics :checkpoint-collisions] (fnil conj [])
                        conflict)))))))

(def strategic-checkpoint-actions
  "Legacy default decision boundaries for existing SEW replay consumers."
  #{"raise_dispute" "escalate_dispute" "execute_resolution"})

(def checkpoint-policies #{:retain-all :decision-nodes-only :omit})

(defn- normalize-decision-actions [actions]
  (when-not (or (nil? actions)
                (and (or (set? actions) (vector? actions))
                     (every? #(and (string? %) (not (str/blank? %))) actions)
                     (= (count actions) (count (set actions)))))
    (throw (ex-info "Decision checkpoint actions must be unique nonblank action names"
                    {:reason :invalid-decision-checkpoint-actions
                     :actions actions})))
  (or (some-> actions set) strategic-checkpoint-actions))

(defn strategic-action?
  "Returns true if the action name is a strategic decision checkpoint."
  [action-name]
  (contains? strategic-checkpoint-actions action-name))

(defn decision-action?
  "Return true when an action is in the declared decision-boundary set."
  [action-name decision-actions]
  (contains? (normalize-decision-actions decision-actions) action-name))

(defn decision-node-seqs
  "Return the trace `:seq` values at configured decision boundaries.

   The one-argument form preserves legacy default action names. Consumers may
   supply an explicit set/vector of action names, including an empty collection
   to retain no decision-node checkpoints."
  ([trace] (decision-node-seqs trace nil))
  ([trace decision-actions]
   (let [actions (normalize-decision-actions decision-actions)]
     (into #{}
           (keep (fn [entry]
                   (when (contains? actions (:action entry))
                     (:seq entry)))
                 trace)))))

(defn apply-checkpoint-policy
  "Trim `:world-checkpoints` on a replay result according to `policy`.

   Policies:
   - `:retain-all` — keep every captured checkpoint (debug / fork tooling)
   - `:decision-nodes-only` — keep only pre-decision worlds at configured decision seqs
   - `:omit` — drop all checkpoints (library-style / memory-sensitive replay)"
  ([policy trace checkpoints]
   (apply-checkpoint-policy policy trace checkpoints nil))
  ([policy trace checkpoints decision-actions]
   (let [cps (or checkpoints {})]
     (case policy
       :retain-all           cps
       :omit                 {}
       :decision-nodes-only  (select-keys cps (decision-node-seqs trace decision-actions))
       cps))))

(defn apply-checkpoint-policy-strict
  "Apply a declared checkpoint policy and reject unsupported policy values.
   This is the contract-facing interface; the legacy three-argument function
   above retains its historical fallback for unknown values."
  [policy trace checkpoints decision-actions]
  (when-not (contains? checkpoint-policies policy)
    (throw (ex-info "Unknown world checkpoint policy"
                    {:reason :unknown-world-checkpoint-policy :policy policy})))
  (let [actions (normalize-decision-actions decision-actions)
        explicit-actions? (some? decision-actions)]
    (apply-checkpoint-policy policy trace checkpoints
                             (when explicit-actions? actions))))

(defn apply-checkpoint-policy-to-result
  "Update `result` with checkpoint retention applied."
  [policy result]
  (update result :world-checkpoints
          #(apply-checkpoint-policy policy (:trace result) %)))

(defn apply-checkpoint-policy-to-result-strict
  "Strict replay-entry variant that validates policy and optional decision
   boundaries before trimming the returned replay result."
  [policy result decision-actions]
  (update result :world-checkpoints
          #(apply-checkpoint-policy-strict policy (:trace result) % decision-actions)))

;; ──────────────────────────────────────────────────────────────────────────────
;; Checkpoint Evidence (Evidence Layer 9)
;; ──────────────────────────────────────────────────────────────────────────────

(defn build-checkpoint-evidence
  "Build a checkpoint evidence map from a checkpoint log entry."
  [checkpoint-log-entry]
  (when checkpoint-log-entry
    (let [data {:checkpoint-id (str "cp-" (:event/seq checkpoint-log-entry))
                :event-seq (:event/seq checkpoint-log-entry)
                :world-hash (:world/hash checkpoint-log-entry)
                :chain-head (:checkpoint/index checkpoint-log-entry)}
          h (hc/hash-with-intent {:hash/intent :checkpoint-evidence} data)]
      {:artifact-kind :checkpoint-evidence
       :evidence-hash h
       :checkpoint/id (:checkpoint/id data)
       :checkpoint/world-hash (:world-hash data)
       :checkpoint/chain-head (:chain-head data)})))

(defn emit-checkpoint-evidence!
  "Emit a checkpoint evidence record to the chain.
   The one-argument form remains best-effort. Required mode fails closed if the
   evidence cannot be built or registered."
  ([checkpoint-log-entry]
   (emit-checkpoint-evidence! checkpoint-log-entry {}))
  ([checkpoint-log-entry {:keys [required?]}]
   (let [evidence (build-checkpoint-evidence checkpoint-log-entry)]
     (try
       (when-not evidence
         (throw (ex-info "Checkpoint evidence could not be built"
                         {:reason :checkpoint/evidence-build-failed})))
       (let [registered-hash (chain-registry/register-evidence! evidence)]
         (when-not (and (string? registered-hash)
                        (= registered-hash (:evidence-hash evidence)))
           (throw (ex-info "Checkpoint evidence was not registered"
                           {:reason :checkpoint/evidence-registration-failed
                            :expected (:evidence-hash evidence)
                            :actual registered-hash})))
         registered-hash)
       (catch Exception error
         (log/error! :checkpoint-evidence-failed
                     {:seq (:event/seq checkpoint-log-entry)
                      :error (.getMessage error)})
         (when required?
           (throw (ex-info "Required checkpoint evidence was not produced"
                           {:reason :required-checkpoint-evidence-failed
                            :seq (:event/seq checkpoint-log-entry)}
                           error))))))))

(defn emit-checkpoint-evidence-at-strategic-point!
  "Emit checkpoint evidence only at strategic decision actions.
   Boundaries default to legacy action names. Required mode fails when a
   declared boundary has no usable checkpoint or its evidence cannot register."
  ([checkpoint-log event]
   (emit-checkpoint-evidence-at-strategic-point! checkpoint-log event {}))
  ([checkpoint-log event {:keys [required? decision-actions]}]
   (let [actions (normalize-decision-actions decision-actions)
         boundary? (contains? actions (:action event))
         checkpoint (last (filter #(and (= (:seq event) (:event/seq %))
                                        (= :world-checkpoints (:checkpoint/target %)))
                                  checkpoint-log))]
     (when (and boundary? (nil? checkpoint) required?)
       (throw (ex-info "Required checkpoint boundary has no captured checkpoint"
                       {:reason :required-checkpoint-unavailable
                        :seq (:seq event) :action (:action event)})))
     (when (and boundary? checkpoint
                (= :conflicting (:checkpoint/status checkpoint)))
       (when required?
         (throw (ex-info "Required checkpoint boundary is conflicting"
                         {:reason :required-checkpoint-conflicted
                          :seq (:seq event) :action (:action event)}))))
     (when (and boundary? checkpoint
                (not= :conflicting (:checkpoint/status checkpoint)))
       (emit-checkpoint-evidence! checkpoint {:required? required?})))))
