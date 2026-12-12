(ns resolver-sim.protocols.registry
  "Central protocol registry for framework entrypoints.

   NOTE: This namespace is a transition point while decoupling framework code
   from concrete protocols.

   Protocol scenario coverage:
     yield-v1 — file-backed suite (evaluation/scenarios/edn/Y*.edn via :yield-provider-scenarios)
     optional protocols register adapters through package-owned bootstraps."
  (:require [clojure.string :as str]))

(def ^:private core-protocol-symbol-registry
  {"yield-v1" 'resolver-sim.protocols.yield/protocol
   "dummy"    'resolver-sim.protocols.dummy/protocol})

(def ^:private core-protocol-revision-registry
  {"yield-v1" "yield-protocol.v1"
   "dummy" "dummy-protocol.v1"})

(defonce ^:private extension-protocol-symbol-registry
  (atom {}))

(defonce ^:private extension-protocol-revision-registry
  (atom {}))

(defonce ^:private extension-capability-registry
  (atom {}))

(defonce ^:private capability-provider-registry
  (atom {}))

(defn register-extension!
  "Register an optional protocol adapter without loading its implementation.
   Extension namespaces call this during their explicit protocol bootstrap.
   The optional revision is package-owned identity metadata included in
   benchmark execution descriptors."
  ([protocol-id adapter-symbol]
   (register-extension! protocol-id adapter-symbol nil))
  ([protocol-id adapter-symbol revision]
   (when-not (and (string? protocol-id) (symbol? adapter-symbol)
                  (or (nil? revision) (and (string? revision) (not-empty revision))))
     (throw (ex-info "Protocol extension registration requires an ID, adapter symbol, and optional non-empty revision"
                     {:protocol-id protocol-id :adapter-symbol adapter-symbol
                      :revision revision})))
   (swap! extension-protocol-symbol-registry assoc protocol-id adapter-symbol)
   (if revision
     (swap! extension-protocol-revision-registry assoc protocol-id revision)
     (swap! extension-protocol-revision-registry dissoc protocol-id))
   protocol-id))

(defn unregister-extension!
  "Remove an optional adapter registration. Intended for isolated tests."
  [protocol-id]
  (swap! extension-protocol-symbol-registry dissoc protocol-id)
  (swap! extension-protocol-revision-registry dissoc protocol-id)
  (swap! extension-capability-registry dissoc protocol-id)
  protocol-id)

(defn register-capability-provider!
  "Register a reloadable capability group bootstrap for an already-loaded extension."
  [protocol-id group bootstrap-fn]
  (when-not (and (string? protocol-id) (keyword? group) (ifn? bootstrap-fn))
    (throw (ex-info "Capability provider requires protocol ID, group keyword, and function"
                    {:protocol-id protocol-id :group group})))
  (swap! capability-provider-registry assoc-in [protocol-id group] bootstrap-fn)
  group)

(defn- protocol-symbol-registry []
  (merge core-protocol-symbol-registry @extension-protocol-symbol-registry))

(defn- resolve-var-value
  [sym]
  (when sym
    (try
      (require (symbol (namespace sym)))
      (when-let [v (resolve sym)]
        @v)
      (catch java.io.FileNotFoundException _ nil))))

(def default-protocol-id
  "Compatibility symbol for optional extensions. Nil means callers must supply an adapter ID."
  nil)

(defn known-protocol-ids []
  (keys (protocol-symbol-registry)))

(declare bootstrap-extension!)

(defn protocol-revision
  "Return the implementation revision declared by the selected adapter
   registration. Nil means the adapter is resolvable but has no revision
   contract; callers must not substitute a scenario-provided value."
  [protocol-id]
  (bootstrap-extension! protocol-id nil)
  (or (get @extension-protocol-revision-registry protocol-id)
      (get core-protocol-revision-registry protocol-id)))

(defn known-protocol-namespaces
  "Return the list of protocol implementation namespace symbols (without the -protocol var suffix).
   Used to pre-load protocol namespaces before parallel execution."
  []
  (->> (vals (protocol-symbol-registry))
       (map (comp symbol namespace))
       (distinct)
       (sort)))

(defn- restore-capability-group! [protocol-id group requested-capability]
  (let [registered? (and requested-capability
                         (some? (get-in @extension-capability-registry
                                        [protocol-id requested-capability])))]
    (when (or (nil? requested-capability) (not registered?))
      (when-let [bootstrap (get-in @capability-provider-registry [protocol-id group])]
        (bootstrap)))))

(defn- bootstrap-extension! [protocol-id requested-capability]
  (let [extension-name (first (str/split protocol-id #"-"))
        extension-ns (symbol (str "resolver-sim.protocols." extension-name ".extension"))]
    (try
      (require extension-ns)
      (catch java.io.FileNotFoundException _ nil))
    (when (or (nil? requested-capability)
              (= "reference-validation" (namespace requested-capability)))
      (restore-capability-group! protocol-id :core requested-capability))))

(defn- bootstrap-runner-extension! [protocol-id requested-capability]
  (let [extension-name (first (str/split protocol-id #"-"))
        extension-ns (symbol (str "resolver-sim.protocols." extension-name ".runner-extension"))]
    (try
      (require extension-ns)
      (catch java.io.FileNotFoundException _ nil))
    (restore-capability-group! protocol-id :runner requested-capability)))

(defn- bootstrap-replay-extension! [protocol-id requested-capability]
  (let [extension-name (first (str/split protocol-id #"-"))
        extension-ns (symbol (str "resolver-sim.protocols." extension-name
                                  ".replay-extension"))]
    (try
      (require extension-ns)
      (catch java.io.FileNotFoundException _ nil))
    (restore-capability-group! protocol-id :replay requested-capability)))

(defn- bootstrap-force-authorisation-extension! [protocol-id requested-capability]
  (let [extension-name (first (str/split protocol-id #"-"))
        extension-ns (symbol (str "resolver-sim.protocols." extension-name
                                  ".force-authorisation-extension"))]
    (try
      (require extension-ns)
      (catch java.io.FileNotFoundException _ nil))
    (restore-capability-group! protocol-id :force-authorisation requested-capability)))

(defn- bootstrap-analysis-extension! [protocol-id requested-capability]
  (let [extension-name (first (str/split protocol-id #"-"))
        extension-ns (symbol (str "resolver-sim.protocols." extension-name
                                  ".analysis-extension"))]
    (try
      (require extension-ns)
      (catch java.io.FileNotFoundException _ nil))
    (restore-capability-group! protocol-id :analysis requested-capability)))

(defn- bootstrap-yield-extension! [protocol-id requested-capability]
  (let [extension-name (first (str/split protocol-id #"-"))
        extension-ns (symbol (str "resolver-sim.protocols." extension-name
                                  ".yield-extension"))]
    (try
      (require extension-ns)
      (catch java.io.FileNotFoundException _ nil))
    (restore-capability-group! protocol-id :yield requested-capability)))

(defn register-capability!
  "Register an optional protocol-owned capability without adding a core import.
   Capability IDs are keywords; values are protocol-defined data or functions."
  [protocol-id capability-id value]
  (when-not (and (string? protocol-id) (keyword? capability-id))
    (throw (ex-info "Protocol capability registration requires a string ID and keyword capability"
                    {:protocol-id protocol-id :capability-id capability-id})))
  (when (nil? value)
    (throw (ex-info "Protocol capability value cannot be nil"
                    {:protocol-id protocol-id :capability-id capability-id})))
  (swap! extension-capability-registry assoc-in [protocol-id capability-id] value)
  capability-id)

(defn get-capability
  "Resolve an optional protocol capability, loading its conventional extension
   bootstrap and the selected runner or replay bootstrap first. Returns nil
   when the protocol or capability is unavailable. Runner and replay groups
   load only when requested, so model-only profiles do not acquire them."
  [protocol-id capability-id]
  (bootstrap-extension! protocol-id capability-id)
  (when (= "runner" (namespace capability-id))
    (bootstrap-runner-extension! protocol-id capability-id))
  (when (= "replay" (namespace capability-id))
    (bootstrap-replay-extension! protocol-id capability-id))
  (when (= "force-authorisation" (namespace capability-id))
    (bootstrap-force-authorisation-extension! protocol-id capability-id))
  (when (= "analysis" (namespace capability-id))
    (bootstrap-analysis-extension! protocol-id capability-id))
  (when (= "yield" (namespace capability-id))
    (bootstrap-yield-extension! protocol-id capability-id))
  (when-let [group (some-> capability-id namespace keyword)]
    (restore-capability-group! protocol-id group capability-id))
  (get-in @extension-capability-registry [protocol-id capability-id]))

(defn get-protocol
  "Resolve an adapter by ID. An explicitly registered extension takes
   precedence; otherwise load the conventional optional bootstrap namespace
   `resolver-sim.protocols.<extension>.extension` before resolving the core
   adapter. Missing optional bootstraps fall back to the core registry."
  [protocol-id]
  (if-let [extension (get @extension-protocol-symbol-registry protocol-id)]
    (resolve-var-value extension)
    (do
      (bootstrap-extension! protocol-id nil)
      (resolve-var-value (get (protocol-symbol-registry) protocol-id)))))
