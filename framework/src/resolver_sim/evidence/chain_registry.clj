(ns resolver-sim.evidence.chain-registry
  "In-memory evidence registry, scenario evidence accumulator and chain cursor.

   Holds deterministic registration state only.  Signing, timestamping and vcs
   stay in resolver-sim.evidence.chain, which delegates to this namespace.
   Requires only the evidence config, canonical hashing and logging namespaces."
  (:require [clojure.java.io :as io]
            [resolver-sim.evidence.config :as evcfg]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.logging :as log]))

(declare cursor-snapshot)

;; ── Registry Atom ─────────────────────────────────────────────────────────

(def ^:dynamic evidence-registry-atom
  "Thread-local evidence chain registry atom.  Bound via with-fresh-registry
   to give each thread its own isolated registry.  All access goes through
   swap!/reset! — atomically safe within a single thread binding.  Dynamic
   binding does NOT auto-propagate to spawned futures/threads; callers must
   wrap async boundaries in (binding [evidence-registry-atom ...] ...).

   TODO(evidence-registry-isolation): the DEFAULT value of this dynamic var is a
   shared atom that accumulates evidence across test namespaces running in the
   same JVM. A failing prior test that leaks/does not restore this binding can
   contaminate later namespaces (observed as order-dependent governance-sandwich
   failures when an earlier suite's tests were failing). This is a pre-existing
   test-isolation issue, independent of the governance-identity work: give the
   registry per-test lifecycle control or explicit context injection so prior
   test failures cannot contaminate later namespaces."
  (atom {:artifacts []
         :evidence-hashes []
         :run-id nil
         :run-label nil}))

(def ^:private evidence-registry-locks
  "Registry of locks keyed by atom identity.
   Each evidence-registry-atom gets its own lock, allowing parallel tests
   with separate atoms to proceed concurrently without blocking each other."
  (atom {}))

(defn- registry-lock
  "Get or create a lock for the given registry atom.
   Locks are stored in evidence-registry-locks map keyed by atom identity.
   Atomic swap! with the creation fn prevents a TOCTOU race where two threads
   both see nil, create separate locks, and defeat locking-based synchronization."
  [reg-atom]
  (let [id (System/identityHashCode reg-atom)]
    (get (swap! evidence-registry-locks
                (fn [m]
                  (if (contains? m id)
                    m
                    (assoc m id (Object.)))))
         id)))

(defn reset-registry!
  "Clear the registry atom for a new run.
   Optional: run-id and run-label for identification."
  [& {:keys [run-id run-label]}]
  (reset! evidence-registry-atom
          {:artifacts []
           :evidence-hashes []
           :run-id run-id
           :run-label run-label})
  nil)

(defmacro with-fresh-registry
  "Execute body with a fresh evidence chain registry.
   The outer registry is restored when body exits.
   Useful for isolating runs and preventing cross-run contamination.
   Each fresh registry gets its own lock for thread-safe parallel execution."
  [& body]
  `(let [fresh# (atom {:artifacts []
                       :evidence-hashes []
                       :run-id nil
                       :run-label nil})]
     (binding [evidence-registry-atom fresh#]
       ~@body)))

(defn with-fresh-registry*
  "Thunk-based version of with-fresh-registry for use in higher-order
   contexts (parallel test runner, use-fixtures) where a macro won't
   work.  Calls (f) inside a fresh binding of evidence-registry-atom."
  [f]
  (let [fresh (atom {:artifacts [] :evidence-hashes []
                     :run-id nil :run-label nil})]
    (binding [evidence-registry-atom fresh]
      (f))))

(defn registry-snapshot
  "Return a snapshot of the current bound evidence registry atom.
   Useful for capturing scenario-local registry state inside
   with-fresh-registry blocks before the binding exits."
  []
  @evidence-registry-atom)

;; ── Run-Level Scenario Evidence Accumulator ──────────────────────────────
;; Collects scenario-local registry/cursor snapshots from with-fresh-registry
;; blocks so they can be aggregated into the top-level run registry.

(def ^:dynamic scenario-evidence-atom
  "Thread-local accumulator for scenario-local evidence snapshots.
   Each entry is {:registry <snapshot> :cursor <snapshot>} from a scenario run.
   Bound together with evidence-registry-atom and chain-cursor under
   with-fresh-evidence-context*.  with-fresh-registry alone does NOT bind this.
   Thread-safe via swap! within a single binding; does NOT auto-propagate
   to spawned futures/threads — wrap async boundaries explicitly."
  (atom []))

(defn reset-scenario-evidence!
  "Clear the scenario evidence accumulator for a new run."
  []
  (reset! scenario-evidence-atom [])
  nil)

(defn register-scenario-snapshot!
  "Register a scenario-local registry and cursor snapshot.
   Call inside with-fresh-registry / with-fresh-chain-cursor bindings
   to capture the per-scenario evidence state before bindings exit."
  ([]
   (register-scenario-snapshot! (registry-snapshot) (cursor-snapshot)))
  ([registry-snapshot cursor-snapshot]
   (when (and registry-snapshot (seq (:artifacts registry-snapshot)))
     (swap! scenario-evidence-atom conj
            {:registry registry-snapshot
             :cursor cursor-snapshot}))
   nil))

(defn scenario-evidence-snapshots
  "Return the accumulated scenario evidence snapshots."
  []
  @scenario-evidence-atom)

(defn accumulate-scenario-evidence!
  "Merge all scenario-local registry snapshots into the top-level
   evidence registry atom. Skips duplicate and nil evidence hashes.
   Returns the total transition-evidence count after aggregation."
  []
  (doseq [snap @scenario-evidence-atom]
    (let [reg (:registry snap)]
      (doseq [artifact (:artifacts reg)
              :when (:evidence-hash artifact)]
        (swap! evidence-registry-atom
               (fn [r]
                 (let [existing (some #(when-let [eh (:evidence-hash %)]
                                         (hc/intent-hash= eh (:evidence-hash artifact)))
                                      (:artifacts r))]
                   (if existing
                     r
                     (-> r
                         (update :artifacts conj artifact)
                         (update :evidence-hashes conj (:evidence-hash artifact))))))))))
  (count (filter :evidence-hash (:artifacts @evidence-registry-atom))))

;; ── Chain Cursor ──────────────────────────────────────────────────────────

(def ^:dynamic chain-cursor
  "Thread-local evidence chain cursor for targeted event evidence.
   Tracks sequence number and previous hash for chain linking.
   Bound via with-fresh-chain-cursor to isolate per-thread cursor state.
   Thread-safe via swap!/reset! within a single binding; does NOT
   auto-propagate to spawned futures/threads."
  (atom {:seq 0 :last-hash nil}))

(defn reset-chain-cursor!
  "Reset the evidence chain cursor for a new run.
   Idempotent — safe to call multiple times."
  []
  (reset! chain-cursor {:seq 0 :last-hash nil}))

(defmacro with-fresh-chain-cursor
  "Execute body with a fresh evidence chain cursor.
   The outer cursor is restored when body exits.
   Use at the start of a replay run alongside with-fresh-registry."
  [& body]
  `(let [fresh# (atom {:seq 0 :last-hash nil})]
     (binding [chain-cursor fresh#]
       ~@body)))

(defn with-fresh-evidence-context*
  "Run f with a fresh evidence registry, scenario evidence accumulator,
   and chain cursor.  Intended for test namespaces, scenario runs, and
   async/parallel execution boundaries where each thread needs its own
   isolated evidence context.

   This supersedes with-fresh-registry* for parallel contexts because
   it binds all three dynamic vars (evidence-registry-atom,
   scenario-evidence-atom, chain-cursor) instead of only the registry."
  [f]
  (let [fresh-registry (atom {:artifacts []
                              :evidence-hashes []
                              :run-id nil
                              :run-label nil})
        fresh-scenarios (atom [])
        fresh-cursor (atom {:seq 0 :last-hash nil})]
    (binding [evidence-registry-atom fresh-registry
              scenario-evidence-atom fresh-scenarios
              chain-cursor fresh-cursor]
      (f))))

(def chain-hash-scheme "link-v1")

(defn chain-link-hash
  "Return the versioned hash for one targeted-evidence chain link.

   The link hash commits to the immutable evidence-content hash and to the
   chain position and predecessor. A terminal link therefore commits to the
   ordered prefix only when every prior link is verified."
  [evidence-hash chain-seq previous-link-hash]
  (hc/hash-with-intent
   {:hash/intent :evidence-chain-link-v1}
   {:chain/hash-scheme chain-hash-scheme
    :evidence/hash evidence-hash
    :evidence/chain-seq chain-seq
    :evidence/chain-prev-hash previous-link-hash}))

(defn research-provenance
  "Project non-escalating research provenance for one evidence member.

  The projection records only the member's own verification and authentication
  facts. Unknown states and contradictory principal roots fail closed."
  [evidence]
  (let [source (or (:research-provenance evidence) {})
        status-keyword (fn [value] (if (string? value) (keyword value) value))
        research-status (status-keyword (or (:research-verification/status source)
                                            (:research-verification/status evidence)
                                            :unknown))
        authentication-status (status-keyword (or (:researcher/authentication-status source)
                                                  (:researcher/authentication-status evidence)
                                                  :anonymous))
        proof-status (status-keyword (or (:proof-of-possession/status source)
                                         (:proof-of-possession/status evidence)
                                         (case authentication-status
                                           :anonymous :not-established
                                           (:pseudonymous :authenticated-principal) :verified
                                           :unknown)))
        principal-root (or (:principal/root source) (:principal/root evidence))]
    (when-not (contains? #{:anonymous :pseudonymous :authenticated-principal} authentication-status)
      (throw (ex-info "Unknown research authentication status"
                      {:reason :unknown-authentication-status
                       :status authentication-status})))
    (when (and (contains? #{:anonymous :pseudonymous} authentication-status)
               (some? principal-root))
      (throw (ex-info "Principal root is forbidden for non-attributed provenance"
                      {:reason :principal-root-forbidden
                       :status authentication-status})))
    (cond-> {:research-verification/status (name research-status)
             :researcher/authentication-status (name authentication-status)
             :proof-of-possession/status (name proof-status)}
      (= :authenticated-principal authentication-status)
      (assoc :principal/root principal-root))))

(defn- evidence->artifact-entry
  "Convert an evidence record (from emit-evidence!) into a registry artifact entry.
  The entry includes the evidence-hash as both identifier and integrity proof.
  All values must be JSON-safe primitives so entries survive JSON serialization.
  Keywords and strings use different canonical encoding type tags, so a registry
  must store strings for values that are hashed and later read from JSON."
  [evidence]
  (let [eh (:evidence-hash evidence)]
    {:id (str "evidence-" (subs eh 0 (min 12 (count eh))))
     :kind "transition-evidence"
     :schema-version (evcfg/schema :evidence-record)
     :evidence-hash eh
     :context-hash (:context-hash evidence)
     :before-hash (or (:before-hash evidence)
                      (:world/before-hash evidence))
     :after-hash (or (:after-hash evidence)
                     (:world/after-hash evidence))
     :action-hash (:action-hash evidence)
     :result-hash (:result-hash evidence)
     :research-provenance (research-provenance evidence)
     :artifact-kind (let [ak (:artifact-kind evidence)]
                      (cond
                        (string? ak) ak
                        (keyword? ak) (name ak)
                        :else (str ak)))}))

(defn register-evidence!
  "Register an evidence record (map from emit-evidence!) into the chain registry.
   Returns the evidence-hash. The registry tracks every evidence record produced
   during a run, enabling the full content-addressed chain to be built later.
   Idempotent: duplicate evidence-hashes are skipped.
   Logs a warning when a duplicate evidence hash is detected.
   Logs a warning when evidence has no hash — the record will not be registered.

   Uses a per-atom lock, allowing parallel tests with separate atoms to proceed
   concurrently without blocking each other."
  [evidence]
  (let [lock (registry-lock evidence-registry-atom)]
    (locking lock
      (let [eh (:evidence-hash evidence)]
        (if (and eh (string? eh))
          (let [reg @evidence-registry-atom]
            (if (some #(hc/intent-hash= eh (:evidence-hash %)) (:artifacts reg))
              (log/debug! :evidence-register-duplicate-hash
                          {:evidence-hash eh
                           :evidence-type (:evidence/type evidence)
                           :artifact-kind (:artifact-kind evidence)})
              (swap! evidence-registry-atom
                     (fn [r]
                       (-> r
                           (update :artifacts conj (evidence->artifact-entry evidence))
                           (update :evidence-hashes conj eh))))))
          (log/warn! :evidence-register-missing-hash
                     {:evidence-type (:evidence/type evidence)
                      :artifact-kind (:artifact-kind evidence)}))
        eh))))

(defn cursor-snapshot
  "Read-only snapshot of the chain cursor's final state.
   Returns {:cursor/seq N :cursor/last-hash ...} or nil if never used."
  []
  (let [c @chain-cursor]
    (when (pos? (:seq c))
      {:cursor/scope :targeted-evidence
       :cursor/final-seq (:seq c)
       :cursor/final-self-hash (:last-hash c)
       :cursor/total-captured (:seq c)})))

;; ── Artifact Registry Integration ─────────────────────────────────────────

(defn compute-file-sha256
  "Compute the SHA-256 hex digest of a file's contents."
  [path]
  (let [digest (java.security.MessageDigest/getInstance "SHA-256")]
    (.update digest (java.nio.file.Files/readAllBytes (.toPath (io/file path))))
    (apply str (map #(format "%02x" (bit-and % 0xff)) (.digest digest)))))

(defn register-additional-artifact!
  "Register an additional artifact entry in the evidence registry.
   Useful for index files produced after the main registry is built.
   The entry is appended to the artifacts vector.
   Returns nil.

   Recovery contract (auxiliary artifacts):
     (1) Failure to register does not invalidate any authoritative state.
         Authortative state (attestation registry, run results) is
         established independently and does not depend on chain artifacts.
     (2) Verification does not assume every registered record has a
         chain artifact.  Verification checks the authoritative registry,
         not the chain artifact index.
     (3) The artifact entry is deterministically derivable from the
         source record — it can be rebuilt without loss.
     (4) Failure is silently ignored (returns nil).  Callers that require
         confirmation should verify artifact presence via registry-snapshot.
     (5) Retrying appends a duplicate entry.  The chain is append-only;
         deduplication is the caller's responsibility."
  [entry]
  (when entry
    (swap! evidence-registry-atom update :artifacts conj entry))
  nil)

;; ── Targeted Evidence Chain Fields ────────────────────────────────────────

(defn inject-chain-fields
  "Add versioned chain-link fields to targeted evidence using the cursor.

   `:evidence/chain-self-hash` is a chain-link hash, not merely the evidence
   content hash: it commits to the content hash, sequence, and predecessor.
   Uses one atomic swap to allocate a sequence and link against the current
   chain head."
  [evidence]
  (let [evidence-hash (:evidence/hash evidence)
        {:keys [seq last-hash prev-hash]}
        (swap! chain-cursor
               (fn [cursor]
                 (let [new-seq (inc (:seq cursor))
                       previous-link-hash (:last-hash cursor)
                       link-hash (chain-link-hash evidence-hash new-seq previous-link-hash)]
                   {:seq new-seq
                    :last-hash link-hash
                    :prev-hash previous-link-hash})))]
    (assoc evidence
           :evidence/chain-hash-scheme chain-hash-scheme
           :evidence/chain-seq seq
           :evidence/chain-prev-hash prev-hash
           :evidence/chain-self-hash last-hash)))

(defn index-artifact-entry
  "Produce a test-artifacts.json compatible artifact entry for an index file.
   Returns nil if the file doesn't exist.
   Use for index files like evidence-mechanisms.json, evidence-coverage-report.json."
  [artifact-id filename schema-version importance]
  (let [path (str (evcfg/artifact-dir) "/" filename)
        f (io/file path)]
    (when (.exists f)
      {:id (name artifact-id)
       :kind "evidence-index"
       :path path
       :schema-version schema-version
       :producer "targeted-evidence.v1"
       :importance importance
       :sha256 (compute-file-sha256 path)
       :bytes (.length f)
       :mtime-utc (str (java.time.Instant/ofEpochMilli (.lastModified f)))})))
