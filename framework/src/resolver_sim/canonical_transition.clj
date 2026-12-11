(ns resolver-sim.canonical-transition
  "Canonical, profile-driven boundary for fenced state transitions.

   This namespace owns transition identity, deterministic derivation, fencing,
   idempotent replay, and receipt verification. Domain profiles own authority
   validation and state/effect semantics. In-memory and filesystem stores are
   reference implementations; production stores must provide the same atomic
   contract."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref])
  (:import [java.nio.charset StandardCharsets]
           [java.nio.channels FileChannel]
           [java.nio.file Files StandardCopyOption StandardOpenOption]))

(def transition-schema "canonical-state-transition.v1")
(def receipt-schema "canonical-transition-receipt.v1")
(def ^:private transition-domain :canonical-state-transition-v1)
(def ^:private receipt-domain :canonical-transition-receipt-v1)
(def ^:private contention-domain :canonical-transition-contention-key-v1)
(def ^:private world-store-domain :canonical-transition-world-store-key-v1)

(defn- root [domain value]
  (hash-ref/sha256-ref (hc/domain-hash domain value)))

(defn contention-key
  "Stable serialization identity for one deployed resource. Lifecycle profile
   and profile version are deliberately excluded, so competing profiles lock
   the same resource. Deployment identity is mandatory to prevent cross-chain
   replay or accidental contention between deployments."
  [{:keys [deployment-root target-kind target-id]}]
  (when-not (and (hash-ref/valid-sha256-ref? deployment-root)
                 (some? target-kind) (some? target-id))
    (throw (ex-info "incomplete canonical transition resource identity"
                    {:deployment-root deployment-root
                     :target-kind target-kind :target-id target-id})))
  ;; Target kind and lifecycle profile are contextual metadata, never separate
  ;; locks. Equal target ids in one deployment must contend across profiles.
  (root contention-domain {:deployment/root deployment-root
                           :target/id target-id}))

(defn transition-identity
  "Content-address an operation independently of authority profile. The
   caller supplies an immutable event/replay id and the complete intent root."
  [{:keys [deployment-root resource-key operation-id intent-root]}]
  (when-not (and (hash-ref/valid-sha256-ref? deployment-root)
                 (hash-ref/valid-sha256-ref? resource-key)
                 (hash-ref/valid-sha256-ref? intent-root)
                 (some? operation-id))
    (throw (ex-info "incomplete canonical transition identity"
                    {:deployment-root deployment-root :resource-key resource-key
                     :operation-id operation-id :intent-root intent-root})))
  (root transition-domain {:transition/schema transition-schema
                           :deployment/root deployment-root
                           :resource/key resource-key
                           :operation/id operation-id
                           :intent/root intent-root}))

(defn transition-root [transition]
  (root transition-domain (dissoc transition :transition/root)))

(defn receipt-root [receipt]
  (root receipt-domain (dissoc receipt :receipt/root)))

(defn receipt-valid?
  "Verify the receipt's own hash and all direct bindings. This does not trust
   the executor's :valid? or :committed? fields."
  [receipt]
  (and (map? receipt)
       (= receipt-schema (:receipt/schema receipt))
       (every? hash-ref/valid-sha256-ref?
               [(:transition/root receipt) (:predecessor/root receipt)
                (:successor/root receipt) (:effects/root receipt)
                (:resource/key receipt)])
       (some? (:operation/id receipt))
       (= (:receipt/root receipt) (receipt-root receipt))))

(defn transition-valid?
  "Verify a committed transition record's canonical root and required refs."
  [transition]
  (and (map? transition)
       (= transition-schema (:transition/schema transition))
       (every? hash-ref/valid-sha256-ref?
               [(:transition/id transition) (:resource/key transition)
                (:predecessor/root transition) (:successor/root transition)
                (:effects/root transition) (:profile/root transition)
                (:authority/root transition)])
       (integer? (:fence/version transition))
       (some? (:operation/id transition))
       (= (:transition/root transition) (transition-root transition))))

(defn verify-commit
  "Independently reconstruct the transition result from an authoritative
   predecessor and profile. The supplied verifier checks authority evidence;
   `derive` must implement the same deterministic profile function used at
   commit. No executor-supplied success boolean is accepted."
  [{:keys [transition receipt predecessor-state predecessor-root
           deployment-root resource-key operation-id intent-root
           verify-authority derive]}]
  (let [authority-result (when (fn? verify-authority)
                           (verify-authority (:authority/evidence transition)))
        expected-id (when (and (hash-ref/valid-sha256-ref? deployment-root)
                               (hash-ref/valid-sha256-ref? resource-key)
                               (some? operation-id)
                               (hash-ref/valid-sha256-ref? intent-root))
                      (transition-identity {:deployment-root deployment-root
                                            :resource-key resource-key
                                            :operation-id operation-id
                                            :intent-root intent-root}))
        derived (when (and (fn? derive) (map? authority-result)
                           (true? (:valid? authority-result)))
                  (derive predecessor-state))
        issues (cond-> []
                 (not (transition-valid? transition))
                 (conj :transition/invalid)
                 (not (receipt-valid? receipt))
                 (conj :receipt/invalid)
                 (not= (:transition/root transition) (:transition/root receipt))
                 (conj :receipt/transition-mismatch)
                 (not= (:resource/key transition) (:resource/key receipt))
                 (conj :receipt/resource-mismatch)
                 (not= (:operation/id transition) (:operation/id receipt))
                 (conj :receipt/operation-mismatch)
                 (not= predecessor-root (:predecessor/root transition))
                 (conj :transition/predecessor-mismatch)
                 (not= expected-id (:transition/id transition))
                 (conj :transition/identity-mismatch)
                 (not= resource-key (:resource/key transition))
                 (conj :transition/resource-mismatch)
                 (not= operation-id (:operation/id transition))
                 (conj :transition/operation-mismatch)
                 (not= intent-root (:intent/root transition))
                 (conj :transition/intent-mismatch)
                 (not= (:authority/root transition) (:authority/root authority-result))
                 (conj :transition/authority-mismatch)
                 (not= (:predecessor/root transition) (:predecessor/root receipt))
                 (conj :receipt/predecessor-mismatch)
                 (not= (:successor/root transition) (:successor/root receipt))
                 (conj :receipt/successor-mismatch)
                 (not= (:effects/root transition) (:effects/root receipt))
                 (conj :receipt/effects-mismatch)
                 (nil? derived)
                 (conj :transition/reconstruction-unavailable)
                 (and derived (not= (:successor/root transition) (:state/root derived)))
                 (conj :transition/successor-reconstruction-mismatch)
                 (and derived (not= (:effects/root transition) (:effects/root derived)))
                 (conj :transition/effects-reconstruction-mismatch))]
    {:valid? (empty? issues) :issues issues
     :transition/root (:transition/root transition)
     :receipt/root (:receipt/root receipt)}))

(defn new-store
  "Create an in-memory reference authority. Each resource slot contains its
   current version/state and transition records."
  []
  (atom {:resources {}}))

(deftype DurableTransitionStore [path lock-path cache])

(defonce ^:private durable-locks (atom {}))

(defn- local-file-lock [path]
  (or (get @durable-locks path)
      (get (swap! durable-locks #(if (contains? % path) %
                                     (assoc % path (Object.)))) path)))

(defn- with-store-file-lock [store f]
  (let [path (.getAbsolutePath (io/file (.path store)))
        lock-path (io/file (.lock-path store))
        parent (.getParentFile lock-path)]
    (io/make-parents lock-path)
    (locking (local-file-lock path)
      (with-open [channel (FileChannel/open (.toPath lock-path)
                                            (into-array StandardOpenOption
                                                        [StandardOpenOption/CREATE
                                                         StandardOpenOption/WRITE]))
                  lock (.lock channel)]
        (f)))))

(declare valid-slot?)

(defn- read-durable-db [store]
  (let [file (io/file (.path store))]
    (if-not (.exists file)
      {:resources {}}
      (let [db (edn/read-string
                {:readers {'prf/instant #(java.time.Instant/parse %)}}
                (slurp file))]
        (when-not (and (map? db) (map? (:resources db))
                       (every? (fn [[_ slot]] (valid-slot? slot))
                               (:resources db)))
          (throw (ex-info "canonical transition store is malformed"
                          {:reason :transition/store-corrupt})))
        db))))

(defn- valid-slot? [slot]
  (let [version (:version slot)
        transitions (vals (:transitions slot))
        ordered (sort-by #(get-in % [:transition :fence/version]) transitions)]
    (and (map? slot)
         (integer? version) (not (neg? version))
         (hash-ref/valid-sha256-ref? (:genesis/root slot))
         (hash-ref/valid-sha256-ref? (:state-root slot))
         (map? (:transitions slot))
         (= version (count transitions))
         (every? (fn [[id entry]]
                   (and (= id (get-in entry [:transition :transition/id]))
                        (transition-valid? (:transition entry))
                        (receipt-valid? (:receipt entry))))
                 (:transitions slot))
         (loop [remaining ordered
                expected-version 0
                predecessor-root (:genesis/root slot)]
           (if-let [entry (first remaining)]
             (let [transition (:transition entry)
                   receipt (:receipt entry)]
               (and (= expected-version (:fence/version transition))
                    (= predecessor-root (:predecessor/root transition))
                    (= (inc expected-version) (:fence/version receipt))
                    (= (:transition/root transition) (:transition/root receipt))
                    (recur (next remaining) (inc expected-version)
                           (:successor/root transition))))
             (and (= expected-version version)
                  (= predecessor-root (:state-root slot))))))))

(defn- force-directory! [directory]
  (try
    (with-open [channel (FileChannel/open (.toPath directory)
                                          (into-array StandardOpenOption
                                                      [StandardOpenOption/READ]))]
      (.force channel true))
    true
    (catch Throwable error
      (throw (ex-info "transition store cannot confirm directory durability"
                      {:reason :transition/store-not-durable
                       :directory (str directory)} error)))))

(defn- persistence-value [value]
  (cond
    (instance? java.time.Instant value)
    (clojure.lang.TaggedLiteral/create 'prf/instant (str value))
    (map? value) (into (empty value)
                       (map (fn [[key item]] [(persistence-value key)
                                              (persistence-value item)])) value)
    (vector? value) (mapv persistence-value value)
    (set? value) (into (empty value) (map persistence-value) value)
    (list? value) (apply list (map persistence-value value))
    :else value))

(defn- write-durable-db! [store db]
  (let [target (io/file (.path store))
        parent (.getParentFile target)
        temp (io/file parent (str (.getName target) ".tmp-" (java.util.UUID/randomUUID)))
        bytes (.getBytes (str (pr-str (persistence-value db)) "\n")
                         StandardCharsets/UTF_8)]
    (io/make-parents target)
    (try
      (Files/write (.toPath temp) bytes
                   (into-array StandardOpenOption
                               [StandardOpenOption/CREATE_NEW StandardOpenOption/WRITE]))
      (with-open [channel (FileChannel/open (.toPath temp)
                                            (into-array StandardOpenOption
                                                        [StandardOpenOption/WRITE]))]
        (.force channel true))
      (Files/move (.toPath temp) (.toPath target)
                  (into-array StandardCopyOption
                              [StandardCopyOption/ATOMIC_MOVE
                               StandardCopyOption/REPLACE_EXISTING]))
      (force-directory! parent)
      (reset! (.cache store) db)
      db
      (finally (Files/deleteIfExists (.toPath temp))))))

(defn new-durable-store
  "Open a filesystem-backed transition store. A lock file serializes writers
   across processes; each accepted update is atomically replaced and fsynced.
   Directory-fsync failure is reported rather than claimed durable."
  [path]
  (let [path (.getAbsolutePath (io/file path))]
    (->DurableTransitionStore path (str path ".lock") (atom {:resources {}}))))

(defn- durable-db [store]
  (with-store-file-lock store
    #(let [db (read-durable-db store)]
       (reset! (.cache store) db)
       db)))

(defn- durable-update! [store f]
  (with-store-file-lock store
    #(let [before (read-durable-db store)
           [after result] (f before)]
       (when-not (= before after)
         (write-durable-db! store after))
       [after result])))

(defn world-store-key
  "Derive the shared serialization slot for one deployed canonical world."
  [deployment-root]
  (when-not (hash-ref/valid-sha256-ref? deployment-root)
    (throw (ex-info "invalid deployment root" {:deployment/root deployment-root})))
  (root world-store-domain {:deployment/root deployment-root}))

(declare install-genesis!)

(defn new-world-store
  "Create a shared full-world slot. Multiple operation profiles for the same
   deployment use this key and therefore serialize through one state version."
  [deployment-root state state-root]
  (let [store (new-store)
        store-key (world-store-key deployment-root)]
    (install-genesis! store store-key state state-root)
    {:store store :store/key store-key :state/root state-root}))

(defn durable-world-store-path [directory deployment-root]
  (when-not (hash-ref/valid-sha256-ref? deployment-root)
    (throw (ex-info "invalid deployment root" {:deployment/root deployment-root})))
  (str (io/file directory
                (str "canonical-world-" (hash-ref/parse-sha256-ref deployment-root)
                     ".transition.edn"))))

(defn open-durable-world-store
  "Open or initialize the durable full-world slot for a deployment. The path
   is derived from deployment identity so profiles cannot accidentally use
   separate files for the same deployment. Existing state is recovered from
   disk; supplied genesis is used only if the slot is absent."
  [directory deployment-root genesis-state genesis-root]
  (when-not (and (hash-ref/valid-sha256-ref? deployment-root)
                 (hash-ref/valid-sha256-ref? genesis-root))
    (throw (ex-info "invalid durable world genesis"
                    {:reason :transition/store-genesis-invalid})))
  (let [path (durable-world-store-path directory deployment-root)
        store (new-durable-store path)
        store-key (world-store-key deployment-root)
        [_ result]
        (durable-update!
         store
         (fn [db]
           (if (get-in db [:resources store-key])
             [db (get-in db [:resources store-key])]
             (let [slot {:version 0 :state genesis-state :state-root genesis-root
                         :genesis/root genesis-root
                         :transitions {}}]
               [(assoc-in db [:resources store-key] slot) slot]))))]
    (when-not (and result (hash-ref/valid-sha256-ref? (:state-root result)))
      (throw (ex-info "durable world store did not initialize"
                      {:reason :transition/store-genesis-invalid})))
    {:store store :store/key store-key :state/root (:state-root result)
     :fence/version (:version result)}))

(defn- latest-db [store]
  (if (instance? DurableTransitionStore store) (durable-db store) @store))

(defn install-genesis!
  "Install an initial state once for a resource. `state-root` is computed by
   the domain profile and version starts at zero."
  [store resource-key state state-root]
  (when-not (and (hash-ref/valid-sha256-ref? resource-key)
                 (hash-ref/valid-sha256-ref? state-root))
    (throw (ex-info "invalid genesis references" {:resource-key resource-key
                                                  :state-root state-root})))
  (if (instance? DurableTransitionStore store)
    (let [[_ result]
          (durable-update!
           store
           (fn [db]
             (when (get-in db [:resources resource-key])
               (throw (ex-info "resource genesis already installed"
                               {:resource-key resource-key})))
             [(assoc-in db [:resources resource-key]
                        {:version 0 :state state :state-root state-root
                         :genesis/root state-root
                         :transitions {}})
              {:resource/key resource-key :version 0 :state/root state-root}]))]
      result)
    (locking store
      (let [db @store]
        (when (get-in db [:resources resource-key])
          (throw (ex-info "resource genesis already installed"
                          {:resource-key resource-key})))
        (reset! store (assoc-in db [:resources resource-key]
                                {:version 0 :state state :state-root state-root
                                 :genesis/root state-root
                                 :transitions {}}))
        {:resource/key resource-key :version 0 :state/root state-root}))))

(defn current
  "Return the current committed view for a resource, excluding internal state."
  ([store resource-key] (current store resource-key resource-key))
  ([store store-key resource-key]
   (when-let [{:keys [version state-root]} (get-in (latest-db store) [:resources store-key])]
     {:resource/key resource-key :store/key store-key
      :fence/version version :state/root state-root})))

(defn current-state
  "Return the stored authoritative state for an initialized slot. Callers that
   publish the state externally must do so from the same store transaction."
  [store store-key]
  (get-in (latest-db store) [:resources store-key :state]))

(defn replay
  "Return the already committed result for an exact transition identity, if
   present. Exact replays are recognized before rechecking stale fences."
  [store store-key deployment-root resource-key operation-id intent-root]
  (let [id (transition-identity {:deployment-root deployment-root
                                 :resource-key resource-key
                                 :operation-id operation-id
                                 :intent-root intent-root})]
    (when-let [committed (get-in (latest-db store) [:resources store-key :transitions id])]
      {:status :replayed
       :transition (:transition committed)
       :receipt (:receipt committed)})))

(defn- commit-memory!
  "Authorize, derive, and atomically commit one transition.

   Required inputs:
   * resource key, deployment/profile/authority/intent roots, operation id
   * expected predecessor root and version
   * `:authorize` callback returning {:valid? true :authority/root sha256:…}
   * `:derive` callback from current state to {:state .. :state/root ..
     :effects .. :effects/root .. :terminal? bool}

   The callbacks are profile-owned. They execute while the resource lock is
   held, and must be deterministic and side-effect free. External effects must
   be represented in the committed state or enforced by the backing store.
   An exact operation/intent replay returns the original receipt; reuse of an
   operation id with a different intent is rejected."
  [{:keys [store store-key deployment-root resource-key operation-id intent-root
           profile-root expected-version predecessor-root authority
           authorize derive]}]
  (let [store-key (or store-key resource-key)
        transition-id (transition-identity {:deployment-root deployment-root
                                            :resource-key resource-key
                                            :operation-id operation-id
                                            :intent-root intent-root})]
    (when-not (and (hash-ref/valid-sha256-ref? profile-root)
                   (integer? expected-version)
                   (hash-ref/valid-sha256-ref? predecessor-root)
                   (fn? authorize) (fn? derive))
      (throw (ex-info "invalid transition request" {:operation-id operation-id})))
    (locking store
      (let [db @store
            slot (get-in db [:resources store-key])
            prior (get-in slot [:transitions transition-id])]
        (when-not slot
          (throw (ex-info "resource is not initialized" {:resource-key resource-key})))
        (if prior
          {:status :replayed :transition (:transition prior)
           :receipt (:receipt prior)}
          (do
            (when (some #(= operation-id (get-in % [:transition :operation/id]))
                        (vals (:transitions slot)))
              (throw (ex-info "operation id reused with different intent"
                              {:operation-id operation-id :reason :operation/intent-mismatch})))
            (when-not (= expected-version (:version slot))
              (throw (ex-info "stale transition fence"
                              {:reason :fence/stale :expected expected-version
                               :current (:version slot)})))
            (when-not (= predecessor-root (:state-root slot))
              (throw (ex-info "transition predecessor mismatch"
                              {:reason :transition/predecessor-mismatch})))
            (let [auth (authorize authority)
                  _ (when-not (and (map? auth) (true? (:valid? auth))
                                   (hash-ref/valid-sha256-ref? (:authority/root auth)))
                      (throw (ex-info "operation authority rejected"
                                      {:reason :authority/rejected
                                       :authority-result auth})))
                  derived (derive (:state slot))
                  _ (when-not (and (map? derived)
                                   (hash-ref/valid-sha256-ref? (:state/root derived))
                                   (hash-ref/valid-sha256-ref? (:effects/root derived)))
                      (throw (ex-info "invalid deterministic transition output"
                                      {:reason :transition/invalid-output})))
                  next-version (inc (:version slot))
                  transition0 {:transition/schema transition-schema
                               :transition/id transition-id
                               :resource/key resource-key
                               :operation/id operation-id
                               :intent/root intent-root
                               :profile/root profile-root
                               :authority/root (:authority/root auth)
                               :authority/evidence authority
                               :fence/version expected-version
                               :predecessor/root predecessor-root
                               :effects/root (:effects/root derived)
                               :successor/root (:state/root derived)
                               :terminal? (boolean (:terminal? derived))
                               :outcome (or (:outcome derived) :applied)}
                  transition (assoc transition0 :transition/root (transition-root transition0))
                  receipt0 {:receipt/schema receipt-schema
                            :transition/root (:transition/root transition)
                            :resource/key resource-key :operation/id operation-id
                            :predecessor/root predecessor-root
                            :successor/root (:state/root derived)
                            :effects/root (:effects/root derived)
                            :fence/version next-version
                            :outcome (:outcome transition)}
                  receipt (assoc receipt0 :receipt/root (receipt-root receipt0))
                  new-slot (-> slot
                               (assoc :version next-version :state (:state derived)
                                      :state-root (:state/root derived))
                               (assoc-in [:transitions transition-id]
                                         {:transition transition :receipt receipt}))]
              (reset! store (assoc-in db [:resources store-key] new-slot))
              {:status :committed :transition transition :receipt receipt})))))))

(defn commit!
  "Commit against either the in-memory reference store or the durable
   filesystem store. Durable execution reloads under an OS file lock, applies
   the same canonical transition function, then atomically publishes the full
   state and receipt journal before returning."
  [request]
  (let [store (:store request)]
    (if (instance? DurableTransitionStore store)
      (let [[_ result]
            (durable-update!
             store
             (fn [db]
               (let [working (atom db)
                     result (commit-memory! (assoc request :store working))]
                 [@working result])))]
        (assoc result :store/durable? true
               :store/durability-contract :filesystem-atomic-replace-v1))
      (commit-memory! request))))
