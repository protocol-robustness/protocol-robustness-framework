(ns resolver-sim.benchmark.runner
  (:require [resolver-sim.benchmark.packs.partial-fill.evidence :as pf-evidence]
            [resolver-sim.allocation.proof-admission :as proof-admission]
            [resolver-sim.benchmark.repo :as repo]
            [resolver-sim.benchmark.integrity :as integrity]
            [resolver-sim.benchmark.manifest :as benchmark-manifest]
            [resolver-sim.benchmark.outcome-policy :as outcome-policy]
            [resolver-sim.benchmark.adapter :as adapter]
            [resolver-sim.benchmark.claims :as benchmark-claims]
            [resolver-sim.benchmark.coverage :as benchmark-coverage]
            [resolver-sim.benchmark.execution-identity :as execution-identity]
            [resolver-sim.benchmark.distributed.artifact-manifest :as artifact-manifest]
            [resolver-sim.benchmark.distributed.fixed-chunks :as fixed-chunks]
            [resolver-sim.benchmark.distributed.execution-binding :as execution-binding]
            [resolver-sim.benchmark.distributed.executable-distribution :as executable-distribution]
            [resolver-sim.benchmark.distributed.chunk-execution :as chunk-execution]
            [resolver-sim.benchmark.distributed.local-coordinator :as local-coordinator]
            [resolver-sim.benchmark.distributed.sensitivity :as distributed-sensitivity]
            [resolver-sim.benchmark.case-set :as case-set]
            [resolver-sim.benchmark.hardening :as hardening]
            [resolver-sim.benchmark.research-execution-projection :as research-projection]
            [resolver-sim.benchmark.research-definition :as research-definition]
            [resolver-sim.benchmark.research-observation-projection :as observation-projection]
            [resolver-sim.concepts.benchmark :as benchmark-concepts]
            [resolver-sim.evidence.chain :as chain]
            [resolver-sim.evidence.config :as evidence-config]
            [resolver-sim.evidence.node :as evidence-node]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.io.resource-path :as rp]
            [resolver-sim.io.input-source :as input-source]
            [resolver-sim.io.scenarios :as io-sc]
            [resolver-sim.logging :as log]
            [resolver-sim.execution.budget :as budget]
            [resolver-sim.execution.context :as execution-context]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.protocols.registry :as protocols]
            [resolver-sim.protocols.protocol :as protocol-api]
            [resolver-sim.scenario.runner :as scenario-runner]
            [resolver-sim.scenario.suites :as suites]
            [resolver-sim.util.thread-quiescence :as quiesce]
            [resolver-sim.yield.module :as yield-module]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.set :as set]
            [clojure.string :as str]
            [resolver-sim.config.paths :as paths]
            [resolver-sim.io.edn :as ppedn])
  (:import [java.math BigInteger]
           [java.nio.file Files LinkOption StandardCopyOption]
           [java.util UUID Base64]
           [java.util.concurrent Callable ExecutorCompletionService Executors]
           [java.security MessageDigest]))

;; ── Helpers ──────────────────────────────────────────────────────────────────

(def ^:dynamic *scenario-worker-hook*
  "Test/runtime-only hook at detached scenario worker entry. It is never
   persisted or included in any canonical benchmark/package projection."
  nil)

(defn- report-operational-phase!
  "Emit noncanonical coordinator progress. These events deliberately omit worker
   assignment, completion order, timing, and staging paths: those are operational
   details and must not influence benchmark/package semantics."
  [phase details]
  (println (str "benchmark/" (name phase)) (pr-str details)))

(declare normalize-runtime-values)

(def ^:dynamic ^:private *frozen-protocol-adapters*
  "Coordinator-resolved protocol adapters for bounded benchmark workers."
  nil)

(def ^:dynamic ^:private *canonical-worker?*
  "True only for coordinator-dispatched canonical worker tasks. Such tasks must
   never fall through to the mutable protocol registry."
  false)

(defn- find-scenarios-in-suites [suites]
  (mapcat (fn [suite-path]
            (let [dir (io/file suite-path)
                  scenario-dir (io/file dir "scenarios")
                  search-dir (if (.exists scenario-dir) scenario-dir dir)]
              (if (.isDirectory search-dir)
                (filter #(let [name (.getName %)]
                           (and (or (.endsWith name ".json")
                                    (.endsWith name ".edn"))
                                (not (str/includes? (.getPath %) "expected"))
                                (not (str/includes? (.getPath %) "results"))))
                        (file-seq search-dir))
                [])))
          suites))

(defn- resolve-suite-scenarios
  "Resolve a :suite/ keyword to stream-capable input sources. `registry` is the
   application-supplied suite registry map; nil selects the generic default."
  [registry suite-kw]
  (mapv input-source/source
        (if registry (suites/suite-paths registry suite-kw) (suites/suite-paths suite-kw))))

(defn- load-scenario [source]
  (io-sc/load-scenario-file (input-source/loadable-ref source)))

(defn- reference-validation-id-by-path
  [scenario-path]
  (try
    (let [manifest (edn/read-string (slurp (io/resource (str (paths/reference-validation-suite-dir) "/manifest.edn"))))
          scenarios (:scenarios manifest)]
      (some (fn [scenario]
              (when (= scenario-path (:simulator/scenario-path scenario))
                (:id scenario)))
            scenarios))
    (catch Exception _ nil)))

(defn- benchmark-public-scenario-id
  [suite-kw scenario-path]
  (when (= suite-kw :suite/reference-validation-v1)
    (reference-validation-id-by-path scenario-path)))

(def ^:private prf-replay-claim-ids
  #{:claim/replay-identical-results
    :claim/hash-consistency-across-runs
    :claim/no-nondeterminism})

(defn- deterministic-replay-benchmark?
  [benchmark]
  (or (= :suite/prf-replay-v1 (:benchmark/scenario-suite benchmark))
      (some (comp prf-replay-claim-ids :claim/id)
            (benchmark-claims/normalize-claim-refs (:benchmark/claims benchmark)))))

(defn- benchmark-run-count
  [benchmark]
  (if (deterministic-replay-benchmark? benchmark) 2 1))

(defn- scenario-for-benchmark
  ([benchmark scenario-source] (scenario-for-benchmark benchmark scenario-source nil))
  ([benchmark scenario-source registry]
   (let [scenario (load-scenario scenario-source)
         suite-protocol (when-let [suite-key (:benchmark/scenario-suite benchmark)]
                          (if registry
                            (suites/suite-protocol-id registry suite-key)
                            (suites/suite-protocol-id suite-key)))
         execution-protocol (:benchmark/execution-protocol benchmark)
         declared-protocol (or execution-protocol suite-protocol)
         scenario-protocol (:protocol scenario)
         declared-class (:benchmark/evidence-class benchmark)
         scenario-class (:benchmark/evidence-class scenario)]
     (when (and execution-protocol suite-protocol
                (not= execution-protocol suite-protocol))
       (throw (ex-info "Benchmark execution protocol conflicts with its registered scenario suite"
                       {:reason :benchmark/protocol-conflict
                        :scenario-suite (:benchmark/scenario-suite benchmark)
                        :suite-protocol suite-protocol
                        :benchmark-protocol execution-protocol})))
     (when (and declared-protocol scenario-protocol
                (not= declared-protocol scenario-protocol))
       (throw (ex-info "Scenario protocol conflicts with benchmark execution protocol"
                       {:reason :benchmark/protocol-conflict
                        :scenario-id (or (:scenario/id scenario) (:scenario-id scenario))
                        :scenario-protocol scenario-protocol
                        :benchmark-protocol declared-protocol})))
     (when (and declared-class scenario-class (not= declared-class scenario-class))
       (throw (ex-info "Scenario evidence class conflicts with benchmark manifest"
                       {:reason :benchmark/evidence-class-conflict
                        :scenario-id (or (:scenario/id scenario) (:scenario-id scenario))
                        :scenario-evidence-class scenario-class
                        :benchmark-evidence-class declared-class})))
     (cond-> scenario
       (and declared-protocol (nil? scenario-protocol))
       (assoc :protocol declared-protocol)))))

(defn- unique-scenario-count
  [results]
  (->> results
       (map (fn [result]
              (or (:scenario/id result)
                  (:simulator/scenario-path result)
                  (:file result))))
       set
       count))

(defn- safe-path-component
  [value]
  (-> (str value)
      (str/replace #"[^A-Za-z0-9._-]+" "-")
      (str/replace #"^-|-$" "")))

(defn build-execution-plan
  "Plan benchmark executions before replay. The plan is the authoritative
   descriptor set; duplicate identities and directory-prefix collisions fail
   before any execution output is created. `registry` is the application-supplied
   suite registry map; the two-argument form uses the generic default."
  ([benchmark scenarios] (build-execution-plan benchmark scenarios nil))
  ([benchmark scenarios registry]
   (let [run-count (benchmark-run-count benchmark)
         planned (mapv (fn [ordinal [repetition-index scenario-source]]
                         (let [scenario (cond-> (scenario-for-benchmark benchmark scenario-source registry)
                                          (:benchmark/evidence-class benchmark)
                                          (assoc :benchmark/evidence-class
                                                 (:benchmark/evidence-class benchmark)))
                               descriptor (execution-identity/descriptor scenario-source scenario repetition-index)
                               execution-id (execution-identity/execution-id descriptor)]
                           {:execution/ordinal (inc ordinal)
                            :execution/id execution-id
                            :execution/directory (execution-identity/directory-name (inc ordinal) descriptor)
                            :execution/descriptor descriptor
                            :scenario/source-ref (:input/ref scenario-source)}))
                       (range)
                       (for [repetition-index (range run-count)
                             scenario-source scenarios]
                         [repetition-index scenario-source]))
         ids (map :execution/id planned)
         prefixes (map #(subs (:execution/id %) (- (count (:execution/id %)) 16)) planned)]
     (when-not (= (count ids) (count (set ids)))
       (throw (ex-info "Benchmark execution plan contains duplicate execution IDs" {:ids ids})))
     (when-not (= (count prefixes) (count (set prefixes)))
       (throw (ex-info "Benchmark execution plan contains directory hash-prefix collisions" {:prefixes prefixes})))
     planned)))

(defn- expanded-plan-sources
  [benchmark plan scenarios]
  (mapv vector plan
        (for [_repetition-index (range (benchmark-run-count benchmark))
              scenario scenarios]
          scenario)))

(defn- freeze-plan-inputs!
  "Coordinator-owned immutable input snapshotting for canonical execution.
   Worker sources retain the original logical reference, but their readable file
   path is a private frozen copy created before executor dispatch."
  [plan benchmark scenarios staging-root]
  (if-not staging-root
    {:plan plan
     :source-by-id (into {} (map (fn [[entry source]] [(:execution/id entry) source])
                                 (expanded-plan-sources benchmark plan scenarios)))}
    (let [frozen-root (io/file staging-root "frozen-inputs")
          pairs (expanded-plan-sources benchmark plan scenarios)
          frozen (mapv (fn [[entry source]]
                         (let [safe-name (safe-path-component (:input/display-name source))
                               name (if (seq safe-name) safe-name "scenario-input")
                               target (io/file frozen-root (:execution/directory entry) name)
                               provenance (input-source/snapshot! source target)
                               frozen-source (assoc (input-source/source (.getPath target))
                                                    :input/ref (:input/ref source)
                                                    :input/display-name (:input/display-name source)
                                                    :input/origin-ref (:input/ref source))
                               input-root (hash-ref/sha256-ref (:input/sha256 provenance))]
                           [(assoc entry :scenario/input-root input-root)
                            frozen-source]))
                       pairs)
          frozen-plan (mapv first frozen)]
      {:plan frozen-plan
       :source-by-id (into {} (map (fn [[entry source]] [(:execution/id entry) source]) frozen))})))

(defn- validate-and-freeze-global-prerequisites!
  "Coordinator-only preflight. Resolve all protocol implementations required by
   frozen inputs before workers exist, and re-run the canonical intent registry
   invariant at the same boundary. Workers therefore never win a namespace-load
   or extension-registration race while determining canonical results."
  [source-by-id plan]
  ;; Namespace loading may register protocol extensions, hash intents, or other
  ;; canonical prerequisites. Complete that bootstrap first, then validate and
  ;; freeze the registry state that workers will rely on.
  (doseq [protocol-ns (protocols/known-protocol-namespaces)]
    (require protocol-ns))
  (hc/validate-registry!)
  (let [missing-sources (->> plan (map :execution/id)
                             (remove (set (keys source-by-id))) sort vec)
        _ (when (seq missing-sources)
            (throw (ex-info "Frozen execution plan has unresolved scenario sources"
                            {:reason :execution/missing-frozen-source
                             :execution/ids missing-sources})))
        protocol-ids (->> plan
                          (map (comp :protocol/id :execution/descriptor))
                          distinct
                          sort
                          vec)]
    (doseq [protocol-id protocol-ids]
      (when-not (protocols/get-protocol protocol-id)
        (throw (ex-info "Frozen benchmark plan requires an unavailable protocol"
                        {:reason :unavailable-frozen-protocol
                         :protocol protocol-id
                         :known-protocols (vec (protocols/known-protocol-ids))}))))
    ;; Worker safety is owned by the adapter registration. Unknown extensions
    ;; remain exclusive until they declare a safe execution contract.
    (let [adapter-safety
          (into {}
                (map (fn [id]
                       (let [declared (protocols/get-capability id :runner/worker-safety)]
                         (when (and (some? declared)
                                    (not (#{:stateless-shared :exclusive} declared)))
                           (throw (ex-info "Protocol adapter declared an unsupported worker-safety mode"
                                           {:reason :protocol/invalid-worker-safety
                                            :protocol id :worker-safety declared})))
                         [id (or declared :exclusive-unknown-adapter)]))
                     protocol-ids))]
      {:preflight/protocol-ids protocol-ids
       :preflight/protocol-adapters (into {} (map (fn [id] [id (protocols/get-protocol id)]) protocol-ids))
       :preflight/adapter-safety adapter-safety
       :preflight/exclusive-protocols (->> adapter-safety
                                           (keep (fn [[id safety]]
                                                   (when (= safety :exclusive-unknown-adapter) id)))
                                           vec)
       :preflight/intent-registry :validated})))

(defn- delete-tree!
  [path]
  (when-let [root (and path (io/file path))]
    (when (.exists root)
      (doseq [entry (reverse (file-seq root))]
        (when-not (.delete entry)
          (throw (ex-info "Could not remove private benchmark staging" {:path (.getPath entry)})))))))

(defn- write-execution-plan! [path benchmark plan]
  (when path
    (let [file (io/file path)
          parent (.getParentFile file)
          content (ppedn/ppr-str
                   (cond-> {:schema_version "benchmark-execution-plan.v1"
                            :benchmark/id (:benchmark/id benchmark)
                            :executions plan}
                     (:benchmark/trust-sequence-definition-root benchmark)
                     (assoc :trust-sequence-definition-root
                            (:benchmark/trust-sequence-definition-root benchmark)
                            :expected-correlation-id
                            (:benchmark/expected-correlation-id benchmark))))
          temp (io/file parent (str "." (.getName file) ".tmp-" (UUID/randomUUID)))]
      (.mkdirs parent)
      (spit temp content)
      (try
        ;; A plan is a frozen execution authority, not a mutable report. Publish
        ;; it once; a concurrent different plan must fail rather than win by
        ;; timing. Identical publication is an idempotent replay.
        (Files/createLink (.toPath file) (.toPath temp))
        (catch java.nio.file.FileAlreadyExistsException _
          (when-not (= content (slurp file))
            (throw (ex-info "Execution plan path is already owned by a different plan"
                            {:reason :execution-plan-path-conflict
                             :path (str file)}))))
        (finally
          (Files/deleteIfExists (.toPath temp)))))))

(defn- execution-output-dir
  [executions-dir ordinal descriptor]
  (when executions-dir
    (let [directory (execution-identity/directory-name ordinal descriptor)]
      (str (io/file executions-dir directory)))))

(defn execution-chunks
  "Deterministically decompose an already frozen execution plan for local
   bounded execution. Chunk boundaries are operational only: canonical reduction
   always reconciles the underlying execution IDs and restores plan order."
  [plan chunk-size]
  (let [chunk-size (long (or chunk-size 1))]
    (when-not (pos? chunk-size)
      (throw (ex-info "Benchmark chunk size must be positive" {:chunk-size chunk-size})))
    (mapv (fn [index entries]
            {:chunk/id (format "chunk-%04d" (inc index))
             :chunk/work-item-ids (mapv :execution/id entries)
             :chunk/work-item-ordinals (mapv :execution/ordinal entries)
             :chunk/work-items (vec entries)})
          (range)
          (partition-all chunk-size plan))))

(defn- staging-execution-dir
  [staging-root plan-entry]
  (when staging-root
    (str (io/file staging-root (:execution/directory plan-entry)))))

(defn- require-plan-match!
  [plan-entry scenario-source scenario]
  (let [descriptor (execution-identity/descriptor scenario-source scenario
                                                  (get-in plan-entry [:execution/descriptor :repetition-index]))
        execution-id (execution-identity/execution-id descriptor)]
    (when-not (and (= descriptor (:execution/descriptor plan-entry))
                   (= execution-id (:execution/id plan-entry)))
      (throw (ex-info "Frozen benchmark execution input no longer matches its plan"
                      {:reason :execution-plan-input-mismatch
                       :expected-execution-id (:execution/id plan-entry)
                       :actual-execution-id execution-id})))
    descriptor))

(defn- sha256-file
  [path]
  (when (.exists (io/file path))
    (let [digest (MessageDigest/getInstance "SHA-256")]
      (with-open [stream (io/input-stream path)]
        (let [buffer (byte-array 8192)]
          (loop [read (.read stream buffer)]
            (when (pos? read)
              (.update digest buffer 0 read)
              (recur (.read stream buffer))))))
      (format "%064x" (BigInteger. 1 (.digest digest))))))

(defn- evidence-node-manifest-entry
  "Build a manifest entry for a persisted evidence-node file using its
   deterministic canonical projection rather than the raw on-disk bytes.

   Evidence nodes embed a wall-clock :timestamp and derived :record-hash for
   audit purposes. Those are volatile envelope fields and must not influence
   canonical package identity. The committed SHA-256 / byte-count are therefore
   computed over canonical-node-projection (which excludes :timestamp and
   :record-hash), and the deterministic :node-hash is recomputed and verified
   against the stored value so integrity is not weakened by trusting the field.
   Returns nil for files that are not under the evidence-nodes directory."
  [rel f]
  (when (str/starts-with? rel "evidence-nodes/")
    (let [raw (slurp f)
          node (edn/read-string raw)
          stored (:node-hash node)
          recomputed (evidence-node/compute-node-hash node)]
      (when-not (= stored recomputed)
        (throw (ex-info "Evidence node hash mismatch in canonical artifact projection"
                        {:path rel :stored stored :recomputed recomputed})))
      (let [bytes (evidence-node/canonical-node-projection node)
            digest (MessageDigest/getInstance "SHA-256")]
        (.update digest bytes)
        {:artifact/relative-path rel
         :artifact/sha256 (format "%064x" (BigInteger. 1 (.digest digest)))
         :artifact/byte-count (alength bytes)
         :artifact/semantic-root nil
         :artifact/canonical-node-hash recomputed
         :artifact/volatile-envelope? false}))))

(defn- artifact-manifest-for-dir
  "Produce a detached artifact manifest for a single execution directory.
   Each entry carries the logical relative path, SHA-256, byte count, and - for
   the canonical replay commitment - the execution's evidence-content semantic
   root. Evidence-node files are committed via their deterministic canonical
   projection (canonical-node-projection), never their raw wall-clock envelope
   bytes. Returns nil when the directory does not exist (legacy/direct exec)."
  [dir semantic-root]
  (when dir
    (let [file (io/file dir)
          root (.toPath file)
          entries (file-seq file)]
      (when (.isDirectory file)
        (doseq [entry entries]
          (let [path (.normalize (.toPath entry))]
            (when (or (Files/isSymbolicLink path)
                      (not (.startsWith path root)))
              (throw (ex-info "Staged artifact path is unsafe"
                              {:reason :unsafe-staged-artifact-path
                               :root (str root) :path (str path)})))))
        (let [artifacts (->> entries
                             (filter #(Files/isRegularFile (.toPath %) (make-array LinkOption 0)))
                             (mapv (fn [f]
                                     (let [rel (str (.relativize root (.toPath f)))]
                                       (or (evidence-node-manifest-entry rel f)
                                           {:artifact/relative-path rel
                                            :artifact/sha256 (sha256-file f)
                                            :artifact/byte-count (.length f)
                                            :artifact/semantic-root
                                            (when (= rel "raw/replay-output.edn") semantic-root)}))))
                             (sort-by :artifact/relative-path)
                             vec)]
          (artifact-manifest/rooted-manifest
           {:artifact/manifest-version artifact-manifest/schema
            :artifacts artifacts}))))))

(defn- safe-artifact-path [root relative-path]
  (let [root-path (.normalize (.toAbsolutePath (.toPath (io/file root))))
        rel-path (java.nio.file.Paths/get (str relative-path) (make-array String 0))
        target (.normalize (.resolve root-path rel-path))]
    (when (or (not (string? relative-path))
              (str/blank? relative-path)
              (.isAbsolute rel-path)
              (= 0 (.getNameCount rel-path))
              (not (.startsWith target root-path)))
      (throw (ex-info "Detached artifact path escapes its execution directory"
                      {:reason :unsafe-detached-artifact-path
                       :relative-path relative-path})))
    target))

(defn- assert-no-symlink-components! [root target]
  (let [root-path (.normalize (.toAbsolutePath (.toPath (io/file root))))
        target-path (.normalize (.toAbsolutePath target))]
    (when-not (.startsWith target-path root-path)
      (throw (ex-info "Artifact restoration path is outside its staging root"
                      {:reason :unsafe-artifact-restoration-path
                       :root (str root-path) :target (str target-path)})))
    (loop [current root-path
           parts (seq (.relativize root-path target-path))]
      (when-let [part (first parts)]
        (let [next-path (.resolve current part)]
          (when (Files/isSymbolicLink next-path)
            (throw (ex-info "Artifact restoration path crosses a symbolic link"
                            {:reason :unsafe-artifact-restoration-symlink
                             :path (str next-path)})))
          (recur next-path (next parts)))))))

(defn- capture-staged-artifact-bundle
  "Retain the raw bytes behind a rooted staged-artifact manifest for restart
   recovery. The manifest remains the semantic commitment; this bundle is only
   an immutable transport copy used to reconstruct missing staging files."
  [row]
  (let [manifest (:scenario/artifact-manifest row)
        directory (get-in row [:scenario/artifacts :scenario/artifact-dir])]
    (when (and manifest directory)
      (let [_ (when-not (artifact-manifest/verify-rooted-manifest manifest)
                (throw (ex-info "Cannot retain files for an invalid artifact manifest"
                                {:reason :invalid-staged-artifact-manifest
                                 :execution/id (:execution/id row)})))
            observed (artifact-manifest-for-dir directory
                                                (:scenario/evidence-root row))]
        (when-not (and observed
                       (= (:artifact-manifest/root manifest)
                          (:artifact-manifest/root observed)))
          (throw (ex-info "Cannot retain staged artifact bytes that differ from their manifest"
                          {:reason :staged-artifact-bundle-source-mismatch
                           :execution/id (:execution/id row)
                           :expected/root (:artifact-manifest/root manifest)
                           :actual/root (:artifact-manifest/root observed)})))
        (let [files (mapv (fn [{:artifact/keys [relative-path]}]
                            (let [path (safe-artifact-path directory relative-path)
                                  file (.toFile path)]
                              (when (or (Files/isSymbolicLink path)
                                        (not (Files/isRegularFile path
                                                                  (make-array LinkOption 0))))
                                (throw (ex-info "Staged artifact bundle contains an unsafe file"
                                                {:reason :unsafe-staged-artifact-bundle-file
                                                 :execution/id (:execution/id row)
                                                 :path relative-path})))
                              {:artifact/relative-path relative-path
                               :artifact/base64
                               (.encodeToString (Base64/getEncoder)
                                                (Files/readAllBytes path))}))
                          (:artifacts manifest))]
          (let [rechecked (artifact-manifest-for-dir directory
                                                     (:scenario/evidence-root row))]
            (when-not (= (:artifact-manifest/root manifest)
                         (:artifact-manifest/root rechecked))
              (throw (ex-info "Staged artifact directory changed while retaining its bytes"
                              {:reason :staged-artifact-bundle-source-changed
                               :execution/id (:execution/id row)}))))
          (assoc row :scenario/artifact-bundle
                 (artifact-manifest/build-staged-bundle manifest files)))))))

(defn- materialize-staged-artifact-bundle!
  "Restore a missing staged directory from its retained bundle, then validate
   the reconstructed bytes against the same rooted artifact manifest."
  [staging-root plan-entry row]
  (let [manifest (:scenario/artifact-manifest row)
        bundle (:scenario/artifact-bundle row)
        target (staging-execution-dir staging-root plan-entry)]
    (when-not (or (.exists (io/file target))
                  (and manifest
                       (artifact-manifest/verify-rooted-manifest manifest)
                       (artifact-manifest/valid-staged-bundle? bundle manifest)))
      (throw (ex-info "Retained benchmark result has no artifact bundle bound to its manifest"
                      {:reason :retained-artifact-bundle-unavailable
                       :execution/id (:execution/id row)})))
    (when-not (.exists (io/file target))
      (let [target-file (io/file target)
            parent (.getParentFile target-file)
            root-path (.normalize (.toAbsolutePath (.toPath (io/file staging-root))))
            target-path (.normalize (.toAbsolutePath (.toPath target-file)))
            expected-files (mapv :artifact/relative-path (:artifacts manifest))
            bundled-files (mapv :artifact/relative-path
                                (:artifact-bundle/files bundle))]
        (when-not (and parent (.startsWith target-path root-path)
                       (= expected-files bundled-files)
                       (= bundled-files (vec (sort (distinct bundled-files)))))
          (throw (ex-info "Retained artifact bundle has invalid execution scope or file ordering"
                          {:reason :invalid-retained-artifact-bundle
                           :execution/id (:execution/id row)})))
        (assert-no-symlink-components! staging-root target-path)
        (Files/createDirectories (.toPath parent) (make-array java.nio.file.attribute.FileAttribute 0))
        (assert-no-symlink-components! staging-root target-path)
        (let [temporary (Files/createTempDirectory
                         (.toPath parent) ".prf-artifact-restore-"
                         (make-array java.nio.file.attribute.FileAttribute 0))]
          (try
            (doseq [file-entry (:artifact-bundle/files bundle)]
              (let [relative-path (:artifact/relative-path file-entry)
                    base64 (:artifact/base64 file-entry)
                    path (safe-artifact-path (.toFile temporary) relative-path)
                    bytes (try (when-not (string? base64)
                                 (throw (IllegalArgumentException. "artifact payload must be a string")))
                               (.decode (Base64/getDecoder) ^String base64)
                               (catch IllegalArgumentException error
                                 (throw (ex-info "Retained artifact bytes are not valid base64"
                                                 {:reason :invalid-retained-artifact-bytes
                                                  :execution/id (:execution/id row)
                                                  :path relative-path}
                                                 error))))]
                (Files/createDirectories (.getParent path)
                                         (make-array java.nio.file.attribute.FileAttribute 0))
                (Files/write path bytes (make-array java.nio.file.OpenOption 0))))
            (let [observed (artifact-manifest-for-dir (.toFile temporary)
                                                      (:scenario/evidence-root row))]
              (when-not (= (:artifact-manifest/root manifest)
                           (:artifact-manifest/root observed))
                (throw (ex-info "Retained artifact bundle bytes do not match their manifest"
                                {:reason :retained-artifact-bundle-root-mismatch
                                 :execution/id (:execution/id row)
                                 :expected/root (:artifact-manifest/root manifest)
                                 :actual/root (:artifact-manifest/root observed)}))))
            (Files/move temporary (.toPath target-file)
                        (into-array StandardCopyOption [StandardCopyOption/ATOMIC_MOVE]))
            (catch java.nio.file.FileAlreadyExistsException _
              ;; A concurrent recovery may have materialized this same immutable
              ;; directory. The caller's subsequent root check decides whether
              ;; it is the same content.
              (delete-tree! (.toFile temporary)))
            (catch Exception error
              (delete-tree! (.toFile temporary))
              (throw error))))))
    row))

(defn- reconcile-artifact-manifests!
  "Pure artifact-manifest reconciliation enforced by the coordinator before any
   canonical publication. Given worker manifests (each carrying :execution/id,
   :execution/directory, and :artifacts with :artifact/relative-path,
   :artifact/sha256, :artifact/byte-count):

     - identical logical identity + identical bytes → deterministic idempotent
       dedupe (one entry survives);
     - same logical identity + differing bytes/roots → fail closed.

   Returns the deduplicated manifests unchanged when no collision exists."
  [manifests]
  (let [manifests (vec manifests)
        logical-id (fn [m a] [(:execution/id m) (:artifact/relative-path a)])
        identity-index (reduce (fn [acc manifest]
                                 (reduce (fn [a' artifact]
                                           (update a' (logical-id manifest artifact)
                                                   (fnil conj []) artifact))
                                         acc
                                         (:artifacts manifest)))
                               {}
                               manifests)
        collisions (->> identity-index
                        (keep (fn [[identity artifacts]]
                                (when (> (count (into #{} (map (juxt :artifact/sha256
                                                                     :artifact/byte-count
                                                                     :artifact/semantic-root)
                                                               artifacts))) 1)
                                  {:logical-identity identity
                                   :variants (vec (sort-by pr-str
                                                           (map #(select-keys % [:artifact/sha256
                                                                                 :artifact/byte-count
                                                                                 :artifact/semantic-root])
                                                                artifacts)))})))
                        vec)]
    (when (seq collisions)
      (throw (ex-info "Benchmark artifact collision: same logical identity, differing bytes"
                      {:collisions collisions :reason :artifact-collision})))
    (let [seen (atom #{})]
      (mapv (fn [manifest]
              (assoc manifest :artifacts
                     (->> (:artifacts manifest)
                          (filter (fn [artifact]
                                    (let [id (logical-id manifest artifact)]
                                      (when-not (contains? @seen id)
                                        (swap! seen conj id)
                                        true))))
                          vec)))
            manifests))))

(defn- verify-staged-matches-worker!
  "Fail closed when the (still staged) bytes for one execution diverge from what
   that worker reported in its manifest, or when staged/worker file sets differ."
  [worker-manifest staged-manifest execution-id]
  (let [worker (into {} (map (juxt :artifact/relative-path identity)) (:artifacts worker-manifest))
        staged (into {} (map (juxt :artifact/relative-path identity)) (:artifacts staged-manifest))
        missing (->> worker keys (remove staged) sort vec)
        extra (->> staged keys (remove worker) sort vec)
        changed (->> worker
                     (keep (fn [[path entry]]
                             (when (let [s (get staged path)]
                                     (and s (or (not= (:artifact/sha256 s) (:artifact/sha256 entry))
                                                (not= (:artifact/byte-count s) (:artifact/byte-count entry)))))
                               {:path path
                                :worker-sha256 (:artifact/sha256 entry)
                                :staged-sha256 (get-in staged [path :artifact/sha256])
                                :worker-byte-count (:artifact/byte-count entry)
                                :staged-byte-count (get-in staged [path :artifact/byte-count])})))
                     (sort-by :path)
                     vec)]
    (when (or (seq missing) (seq extra) (seq changed))
      (throw (ex-info "Staged artifact content diverged from worker manifest"
                      {:execution/id execution-id
                       :missing missing :extra extra :changed changed
                       :reason :staged-artifact-divergence})))))

(defn- rehash-canonical-manifest
  "After the coordinator moves a staged directory into its canonical execution
   location, re-read the canonical files and attach their observed SHA-256s so
   post-move byte integrity is re-established on the manifest."
  [canonical-dir worker-manifest]
  (let [observed (artifact-manifest-for-dir canonical-dir nil)
        expected-by-path (into {} (map (juxt :artifact/relative-path identity))
                               (:artifacts worker-manifest))
        observed-by-path (into {} (map (juxt :artifact/relative-path identity))
                               (:artifacts observed))
        missing (->> expected-by-path keys (remove observed-by-path) sort vec)
        extra (->> observed-by-path keys (remove expected-by-path) sort vec)
        changed (->> expected-by-path
                     (keep (fn [[path expected]]
                             (let [actual (get observed-by-path path)]
                               (when (and actual
                                          (or (not= (:artifact/sha256 expected) (:artifact/sha256 actual))
                                              (not= (:artifact/byte-count expected) (:artifact/byte-count actual))))
                                 {:path path
                                  :expected (select-keys expected [:artifact/sha256 :artifact/byte-count])
                                  :actual (select-keys actual [:artifact/sha256 :artifact/byte-count])}))))
                     (sort-by :path)
                     vec)]
    (when (or (seq missing) (seq extra) (seq changed))
      (throw (ex-info "Canonical artifact content diverged after publication"
                      {:reason :canonical-artifact-divergence
                       :missing missing :extra extra :changed changed})))
    (assoc worker-manifest
           :artifacts (mapv (fn [artifact]
                              (assoc artifact :artifact/semantic-root
                                     (:artifact/semantic-root
                                      (get expected-by-path (:artifact/relative-path artifact)))))
                            (:artifacts observed))
           :artifact/canonical-verified true)))

(defn- move-staged-to-canonical!
  "Detached coordinator-only move of one staged execution directory into its
   canonical execution location. Extracted as a seam so publication-failure
   tests can inject a move failure."
  [staged target]
  (Files/move (.toPath staged) (.toPath target)
              (into-array StandardCopyOption [StandardCopyOption/ATOMIC_MOVE])))

(defn- write-execution-package!
  [output-dir scenario-source scenario result]
  (when output-dir
    (let [dir (io/file output-dir)
          input-file (io/file dir "input" (:input/display-name scenario-source))
          replay-file (io/file dir "raw" "replay-output.edn")
          summary-file (io/file dir "execution-summary.edn")]
      (.mkdirs (.getParentFile input-file))
      (.mkdirs (.getParentFile replay-file))
      (with-open [in (input-source/open-stream scenario-source)]
        (io/copy in input-file))
      (spit replay-file (ppedn/ppr-str result))
      (spit summary-file (ppedn/ppr-str {:scenario/source-path (:input/ref scenario-source)
                                         :scenario/protocol (:protocol scenario)
                                         :benchmark/evidence-class (:benchmark/evidence-class scenario)
                                         :outcome (:outcome result)
                                         :halt-reason (:halt-reason result)
                                         :events-processed (:events-processed result)}))
      {:scenario/artifact-dir output-dir
       :scenario/input-path (.getPath input-file)
       :scenario/replay-output (.getPath replay-file)
       :scenario/summary (.getPath summary-file)
       :scenario/evidence-registry (let [path (str (io/file dir "evidence-registry.json"))]
                                     (when (.exists (io/file path)) path))
       :scenario/chain-cursor (let [path (str (io/file dir "chain-cursor-final.json"))]
                                (when (.exists (io/file path)) path))})))

(defn- post-invariants
  "Return protocol-native post-replay invariant results without making the
   benchmark core depend on a concrete protocol namespace."
  [protocol world]
  (if-let [check (protocols/get-capability protocol :runner/post-invariants)]
    (check world)
    (if (protocols/get-capability protocol :runner/replay)
      (throw (ex-info "Protocol runner replay requires its registered post-invariant capability"
                      {:reason :protocol/missing-post-invariants
                       :protocol protocol
                       :capability :runner/post-invariants}))
      {:ids [] :results {}})))

(defn- resolve-worker-adapter!
  "Resolve an adapter at the worker boundary. Canonical executor tasks receive
   a coordinator-frozen adapter map and must fail closed if it lacks the
   planned protocol; only legacy/direct calls may consult the mutable registry."
  [protocol-id]
  (let [adapter (if *canonical-worker?*
                  (get *frozen-protocol-adapters* protocol-id)
                  (protocols/get-protocol protocol-id))]
    (when-not adapter
      (throw (ex-info "Benchmark scenario protocol extension is unavailable"
                      {:reason (if *canonical-worker?*
                                 :missing-frozen-protocol-adapter
                                 :unavailable-protocol)
                       :protocol protocol-id
                       :known-protocols (vec (protocols/known-protocol-ids))})))
    adapter))

(defn- execute-scenario
  "Determine one frozen execution in a worker-owned staging directory. This
   function deliberately does not publish into the canonical executions root."
  [suite-kw scenario-source plan-entry run-count staging-root]
  (let [path (:input/ref scenario-source)
        scenario (cond-> (scenario-for-benchmark
                          {:benchmark/execution-protocol
                           (get-in plan-entry [:execution/descriptor :protocol/id])}
                          scenario-source)
                   (get-in plan-entry [:execution/descriptor :benchmark/evidence-class])
                   (assoc :benchmark/evidence-class
                          (get-in plan-entry [:execution/descriptor :benchmark/evidence-class])))
        ordinal (:execution/ordinal plan-entry)
        repetition-index (get-in plan-entry [:execution/descriptor :repetition-index])
        descriptor (require-plan-match! plan-entry scenario-source scenario)
        execution-id (:execution/id plan-entry)
        protocol (:protocol scenario)
        adapter (resolve-worker-adapter! protocol)
        output-dir (staging-execution-dir staging-root plan-entry)
        run-replay (fn []
                     (let [replay-opts {:allow-dirty? (or chain/*allow-dirty* false)}]
                       (if-let [replay-adapter (protocols/get-capability protocol :runner/replay)]
                         (replay-adapter scenario replay-opts)
                         (replay/replay-events adapter scenario replay-opts))))
        raw-replay-result (if output-dir
                            (binding [evidence-config/*artifact-dir* output-dir]
                              (run-replay))
                            (run-replay))
        ;; Replay kernels carry the concrete JVM adapter for in-process control
        ;; flow. It must never cross into detached or rooted benchmark evidence.
        replay-result (-> raw-replay-result
                          ;; The replay kernel may carry its JVM adapter for
                          ;; in-process dispatch. Detached evidence commits a
                          ;; stable protocol identity, never that object.
                          (dissoc :protocol)
                          (assoc :protocol/id protocol
                                 :protocol/projection {:protocol/id protocol
                                                       :protocol/version 1}))
        entry (scenario-runner/run-scenario scenario
                                            {:replay-fn (fn [_] replay-result)
                                             :source :benchmark
                                             :evaluate-theory? (:evaluate-theory?
                                                                (scenario-runner/runner-opts-for-scenario scenario))})
        ;; Stage the same portable representation that will enter canonical
        ;; evidence. Artifact bytes and their detached manifest roots must not
        ;; depend on an adapter object's JVM identity.
        execution-package (write-execution-package! output-dir scenario-source scenario
                                                    (normalize-runtime-values replay-result))
        public-id (benchmark-public-scenario-id suite-kw path)
        final-world (:world replay-result)
        realized-statements (pf-evidence/realized-allocation-statements final-world)
        ;; The generic evidence-content root remains the scenario's broad replay
        ;; commitment. The separate binding below is the canonical reusable
        ;; scenario-evidence ↔ realized-statement relation used by proof-backed
        ;; admission; it is deliberately not an incidental member of this map.
        scenario-evidence (hc/hash-with-intent
                           {:hash/intent :evidence-content}
                           (cond-> (select-keys replay-result
                                                [:events-processed :outcome :halt-reason])
                             realized-statements
                             (assoc :realized-allocation-statements-root
                                    (:statements-root realized-statements))))
        statement-binding (when realized-statements
                            (let [binding {:scenario-id public-id
                                           :evidence-content-root scenario-evidence
                                           :statements-root (:statements-root realized-statements)}]
                              (assoc binding :binding-root
                                     (proof-admission/scenario-statement-binding-root binding))))
        step-failures (get-in replay-result [:metrics :invariant-results] {})
        ;; A run halted by an invariant violation has no :world, only the last
        ;; valid one. The invariants must still be enumerated against it so the
        ;; step failures (below) are reported rather than an empty result set.
        invariant-world (or final-world (:last-valid-world replay-result))
        post-invariant-result (when invariant-world
                                (if output-dir
                                  (binding [evidence-config/*artifact-dir* output-dir]
                                    (post-invariants protocol invariant-world))
                                  (post-invariants protocol invariant-world)))
        all-inv-ids (:ids post-invariant-result)
        post-check (:results post-invariant-result)
        inv-results (mapv (fn [id]
                            (let [post-result (get post-check id)
                                  holds? (if (map? post-result)
                                           (:holds? post-result)
                                           post-result)]
                              {:id id
                               :result (cond
                                         (contains? step-failures id) :fail
                                         (true? holds?) :pass
                                         (false? holds?) :fail
                                         :else :inconclusive)}))
                          all-inv-ids)
        _ (when-let [summary-path (get-in execution-package [:scenario/summary])]
            (spit summary-path (ppedn/ppr-str {:scenario/source-path (:input/ref scenario-source)
                                               :scenario/protocol protocol
                                               :outcome (:outcome replay-result)
                                               :halt-reason (:halt-reason replay-result)
                                               :events-processed (:events-processed replay-result)
                                               :invariant-results inv-results})))]
    ;; The row is hashed per execution (chunk results) before evidence-level
    ;; normalisation, so it must already carry portable values, not world fns.
    (merge (normalize-runtime-values entry)
           {:file path
            :scenario/id (or public-id (:scenario-id entry) (:scenario-id scenario))
            ;; This is the portable protocol representation exposed to
            ;; benchmark/package evidence. The concrete adapter remains worker
            ;; runtime state only.
            :scenario/protocol {:protocol/id protocol :protocol/version 1}
            :simulator/scenario-path path
            :execution/id execution-id
            :execution/ordinal ordinal
            :execution/descriptor descriptor
            :semantic-composition-root (:semantic-composition-root plan-entry)
            :research-definition/root (:research-definition/root plan-entry)
            :research-case-axis/root (:research-case-axis/root plan-entry)
            :research-case/key (:research-case/key plan-entry)
            :research-execution-projection/root (:research-execution-projection/root plan-entry)
            :case/key (case-set/case-key-for-execution ordinal)
            :benchmark/run-index repetition-index
            :benchmark/run-count run-count
            :partial-fill-decisions (->> (get-in final-world [:yield/partial-fill-decisions] {})
                                         vals
                                         (sort-by :decision/id)
                                         vec)
            :invariant-results inv-results
            :scenario/evidence-root scenario-evidence
            :scenario/realized-allocation-statements
            (when realized-statements
              (mapv :statement/root (:statements realized-statements)))
            ;; Retain canonical statement projections for independent claim-side
            ;; recomputation. Roots alone never establish statement validity.
            :scenario/realized-allocation-statements-data
            (when realized-statements (:statements realized-statements))
            :scenario/realized-allocation-statements-root
            (when realized-statements
              (:statements-root realized-statements))
            :scenario/realized-statement-binding statement-binding
            ;; Inputs retained for claim-side independent recomputation; they
            ;; are covered by the persisted evidence bundle, not trusted as
            ;; caller-supplied report fields.
            :scenario/allocation-context (get-in final-world [:allocation/context])
            :scenario/round-lifecycle (get-in final-world [:allocation/round-lifecycle])
            :scenario/artifacts execution-package
            :scenario/artifact-manifest (artifact-manifest-for-dir output-dir scenario-evidence)})))

(defn- run-with-worker-context
  [artifact-dir allow-dirty? frozen-protocol-adapters runtime-execution-context work]
  ;; Dynamic bindings are intentionally established inside every executor task;
  ;; they are not inherited implicitly across async boundaries.
  (evidence-node/with-fresh-registry
    (chain/with-fresh-evidence-context*
      #(binding [evidence-config/*artifact-dir* artifact-dir
                 chain/*allow-dirty* allow-dirty?
                 *frozen-protocol-adapters* frozen-protocol-adapters
                 *canonical-worker?* (some? frozen-protocol-adapters)
                 execution-context/*context* runtime-execution-context
                 budget/*execution-budget* (when runtime-execution-context
                                             (:execution/shared-budget runtime-execution-context))]
         (work)))))

(def ^:dynamic *outer-scenario-worker-hook*
  "Runtime-only test instrumentation invoked inside an outer scenario worker
   immediately before a scenario replay begins. It is never included in a
   scenario, execution plan, evidence, or package projection."
  nil)

(defn- execute-execution
  [suite-kw source-by-id run-count staging-root allow-dirty? frozen-protocol-adapters runtime-execution-context plan-entry]
  (let [source (get source-by-id (:execution/id plan-entry))
        artifact-dir (staging-execution-dir staging-root plan-entry)]
    (when-not source
      (throw (ex-info "Frozen execution plan has no source"
                      {:execution/id (:execution/id plan-entry)})))
    (run-with-worker-context artifact-dir allow-dirty? frozen-protocol-adapters runtime-execution-context
                             #(do
                                (when *outer-scenario-worker-hook*
                                  (*outer-scenario-worker-hook*
                                   {:execution/id (:execution/id plan-entry)
                                    :execution/ordinal (:execution/ordinal plan-entry)}))
                                ;; Outer benchmark work consumes one permit from the
                                ;; shared JVM execution budget for the scenario's
                                ;; physical duration. Inner claimant work then borrows
                                ;; whatever spare capacity remains.
                                (let [b (budget/acquire-permit!)]
                                  (try
                                    (execute-scenario suite-kw source plan-entry run-count staging-root)
                                    (finally
                                      (budget/release-permit! b))))))))

(defn- reduce-in-original-order
  "Reassemble per-execution results into frozen plan order. Completion timing is
   operational only and is never surfaced as canonical result order."
  [plan results-by-id]
  (mapv (fn [entry]
          (let [result (get results-by-id (:execution/id entry))]
            (when-not result
              (throw (ex-info "Execution completed but result was not recorded"
                              {:execution/id (:execution/id entry)})))
            result))
        plan))

(defn- derive-protocol-by-id
  "Map each execution id to its protocol id, loading each distinct source once.
   Used only for lane scheduling (operational), never for canonical identity."
  [plan source-by-id]
  (let [proto-cache (atom {})
        proto-of (fn [source]
                   (let [ref (:input/ref source)]
                     (or (get @proto-cache ref)
                         (let [p (:protocol (load-scenario source))]
                           (swap! proto-cache assoc ref p)
                           p))))]
    (into {} (map (fn [entry]
                    [(:execution/id entry)
                     (proto-of (get source-by-id (:execution/id entry)))])
                  plan))))

(defn- execute-entry-tasks-bounded!
  "Run pre-authorized entry tasks through the shared bounded scheduler.
   Task descriptors retain the plan entry and may carry claim context; the
   scheduler treats that context as opaque and returns results in plan order."
  [parallelism runtime-execution-context exclusive-protocol-ids protocol-by-id task-descriptors task-fn]
  (let [parallelism (long (or parallelism 1))
        _ (when-not (pos? parallelism)
            (throw (ex-info "Benchmark parallelism must be positive" {:parallelism parallelism})))
        executor (Executors/newFixedThreadPool (int parallelism))
        completion (ExecutorCompletionService. executor)
        exclusive-gate (java.util.concurrent.Semaphore. 1)
        timeout-seconds (or (:execution/quiescence-timeout-seconds runtime-execution-context)
                            (hardening/quiescence-timeout-seconds))
        failure (atom nil)
        plan (mapv :entry task-descriptors)]
    (try
      (report-operational-phase! :parallel-determine-started
                                 {:execution-count (count plan)
                                  :parallelism parallelism
                                  :lane-safe-count (count (remove (fn [e] (contains? exclusive-protocol-ids
                                                                                     (get protocol-by-id (:execution/id e))))
                                                                  plan))
                                  :exclusive-protocol-ids (vec (sort exclusive-protocol-ids))})
      (let [submit-task (fn [descriptor]
                          {:entry (:entry descriptor)
                           :future (.submit completion
                                            ^Callable
                                            (reify Callable
                                              (call [_]
                                                (let [exclusive? (contains? exclusive-protocol-ids
                                                                            (get protocol-by-id
                                                                                 (:execution/id (:entry descriptor))))]
                                                  (if exclusive?
                                                    (try
                                                      (.acquire exclusive-gate)
                                                      (task-fn descriptor)
                                                      (finally (.release exclusive-gate)))
                                                    (task-fn descriptor))))))})
            submitted (mapv submit-task task-descriptors)
            results (atom {})]
        (doseq [_ (range (count submitted)) :while (nil? @failure)]
          (let [future (.take completion)
                result (try (.get future)
                            (catch InterruptedException _
                              (throw (ex-info "Parallel execution interrupted"
                                              {:reason :execution-interrupted})))
                            (catch java.util.concurrent.CancellationException _
                              (reset! failure {:reason :execution-cancelled}) nil)
                            (catch java.util.concurrent.ExecutionException e
                              (reset! failure {:reason :benchmark-execution-failed
                                               :cause (.getCause e)}) nil))]
            (when (and result (nil? @failure))
              (swap! results assoc (:execution/id result) result))))
        (if-let [{:keys [cause]} @failure]
          (do
            (doseq [task submitted]
              (.cancel ^java.util.concurrent.Future (:future task) true))
            (throw cause))
          (do
            (report-operational-phase! :parallel-determine-complete
                                       {:execution-count (count plan)})
            (reduce-in-original-order plan @results))))
      (finally
        (let [quiescence (quiesce/quiesce-executor! executor timeout-seconds)]
          (when-not (= :terminated (:status quiescence))
            (throw (quiesce/quiescence-failed-exception
                    "Benchmark executor could not be cleanly quiesced"
                    {:quiescence quiescence
                     :execution/quiescence-timeout-seconds timeout-seconds
                     :parallelism parallelism
                     :worker-failure @failure}))))))))

(defn- execute-entries-bounded!
  "Compatibility wrapper for the existing benchmark execution scheduler."
  [suite-kw source-by-id run-count staging-root parallelism allow-dirty?
   frozen-protocol-adapters runtime-execution-context exclusive-protocol-ids
   protocol-by-id plan]
  (execute-entry-tasks-bounded!
   parallelism runtime-execution-context exclusive-protocol-ids protocol-by-id
   (mapv (fn [entry] {:entry entry}) plan)
   (fn [{:keys [entry]}]
     (execute-execution suite-kw source-by-id run-count staging-root allow-dirty?
                        frozen-protocol-adapters runtime-execution-context entry))))

(defn- execute-plan-coordinated!
  [suite-kw plan source-by-id run-count staging-root parallelism chunk-size
   frozen-protocol-adapters runtime-execution-context exclusive-protocol-ids]
  (let [allow-dirty? chain/*allow-dirty*
        coordinator (:benchmark/coordinator runtime-execution-context)
        sensitivity-root (or (:benchmark/sensitivity-root runtime-execution-context)
                             (distributed-sensitivity/default-root))
        execution-plan-root (fixed-chunks/execution-plan-root plan)
        expected-distribution (or (:benchmark/executable-distribution runtime-execution-context)
                                  (when-let [artifact-root (:benchmark/executable-artifact-root runtime-execution-context)]
                                    (executable-distribution/build-distribution
                                     {:executable-artifact/root artifact-root
                                      :semantic-claimant-options
                                      (:benchmark/semantic-claimant-options runtime-execution-context)})))
        binding (when expected-distribution
                  (execution-binding/build-binding
                   {:execution-plan/root execution-plan-root
                    :executable-distribution/root
                    (:executable-distribution/root expected-distribution)}))
        _ (when-not binding
            (throw (ex-info "Execution distribution binding is unavailable"
                            {:reason :execution/distribution-preflight-unresolved
                             :execution-plan/root execution-plan-root})))
        observed-distribution (let [resolve-observed
                                    (:benchmark/resolve-executable-distribution runtime-execution-context)]
                                (cond
                                  (fn? resolve-observed)
                                  (resolve-observed runtime-execution-context)

                                  ;; The local artifact root is an immutable,
                                  ;; deterministic source of observed material;
                                  ;; it is not copied from the expected binding.
                                  (:benchmark/executable-artifact-root runtime-execution-context)
                                  (executable-distribution/build-distribution
                                   {:executable-artifact/root
                                    (:benchmark/executable-artifact-root runtime-execution-context)
                                    :semantic-claimant-options
                                    (:benchmark/semantic-claimant-options runtime-execution-context)})

                                  :else nil))
        preflight (executable-distribution/distribution-preflight
                   {:expected (executable-distribution/expected-shape expected-distribution)
                    :observed observed-distribution})
        _ (when-not (= :verified (:distribution-preflight/status preflight))
            (throw (ex-info "Execution distribution preflight rejected the worker environment"
                            preflight)))
        verified-observed-distribution (:observed preflight)
        fixed-set (fixed-chunks/derive-fixed-chunk-set
                   plan {:chunk-size (long (or chunk-size 1))
                         :sensitivity-root sensitivity-root
                         :executable-distribution-root
                         (:executable-distribution/root binding)})
        run-id (or (:benchmark/run-id runtime-execution-context)
                   (str "benchmark-"
                        (subs (hash-ref/sha256-ref
                               (hc/domain-hash
                                "PRF_BENCHMARK_RUN_ID_V1"
                                {:benchmark/id (:benchmark/id runtime-execution-context)
                                 :run-plan/root (:run-plan/root fixed-set)
                                 :chunk-set/root (:chunk-set/root fixed-set)}))
                              (count "sha256:"))))]
    (when-let [record-run-id! (:benchmark/run-id-recorder runtime-execution-context)]
      (record-run-id! run-id fixed-set))
    (local-coordinator/register-run! coordinator run-id fixed-set)
    ;; Resolve durable completions before claiming work. A restarted process
    ;; reuses only rows whose complete execution payload has been independently
    ;; reloaded and checked by its coordinator adapter.
    (let [entries-by-id (into {} (map (juxt :execution/id identity) plan))
          resolved (mapv (fn [chunk]
                           {:chunk chunk
                            :completion
                            (local-coordinator/resolve-chunk-completion!
                             coordinator run-id (:chunk/id chunk))})
                         (:chunks fixed-set))
          recovered (mapcat (fn [{:keys [chunk completion]}]
                              (when completion
                                (let [rows (:execution-results completion)]
                                  (when-not (and (vector? rows)
                                                 (= (:chunk/execution-ids chunk)
                                                    (mapv :execution/id rows)))
                                    (throw (ex-info
                                            "Coordinator completion lacks the verified execution rows needed for resume"
                                            {:reason :coordinator-completion-payload-unavailable
                                             :run-id run-id :chunk-id (:chunk/id chunk)})))
                                  rows)))
                            resolved)
          _ (doseq [row recovered]
              (let [execution-id (:execution/id row)
                    entry (get entries-by-id execution-id)
                    _ (when-not entry
                        (throw (ex-info "Retained benchmark result is outside the frozen execution plan"
                                        {:reason :retained-execution-outside-frozen-plan
                                         :run-id run-id :execution/id execution-id})))
                    _ (materialize-staged-artifact-bundle! staging-root entry row)
                    expected (:scenario/artifact-manifest row)
                    staged (artifact-manifest-for-dir
                            (staging-execution-dir staging-root entry)
                            (:scenario/evidence-root row))]
                (when-not (and expected
                               (= (:artifact-manifest/root expected)
                                  (:artifact-manifest/root staged)))
                  (throw (ex-info "Retained benchmark result has no matching staged artifact directory"
                                  {:reason :retained-staged-artifact-unavailable
                                   :run-id run-id :execution/id execution-id
                                   :expected/root (:artifact-manifest/root expected)
                                   :actual/root (:artifact-manifest/root staged)})))
                (verify-staged-matches-worker! expected staged execution-id)))
          outstanding (filterv (fn [{:keys [completion]}] (nil? completion)) resolved)
          ;; Claim every outstanding chunk before submitting any worker task.
          ;; This is the admission boundary: no unclaimed work enters the scheduler.
          claims (mapv (fn [{:keys [chunk]}]
                         (or (local-coordinator/claim-chunk!
                              coordinator run-id {:chunk-id (:chunk/id chunk)
                                                  :lease-ms 600000})
                             (throw (ex-info "Coordinator could not claim fixed chunk"
                                             {:run-id run-id
                                              :chunk-id (:chunk/id chunk)}))))
                       outstanding)
          _ (when-not (= (mapv :chunk/id (map :chunk outstanding))
                         (mapv :chunk/id claims))
              (throw (ex-info "Coordinator claims do not match the outstanding fixed chunks"
                              {:reason :coordinator-claim-order-mismatch
                               :expected (mapv :chunk/id (map :chunk outstanding))
                               :actual (mapv :chunk/id claims)})))
          ;; Authorization is the admission boundary. Build closed handles before
          ;; submitting any task; workers receive only their authorized handle.
          handles (mapv (fn [claim]
                          (chunk-execution/authorize-chunk!
                           {:claimed-chunk claim
                            :resolved-executions (mapv entries-by-id (:chunk/execution-ids claim))
                            :sensitivity-root sensitivity-root
                            :expected-executable-distribution
                            (executable-distribution/expected-shape expected-distribution)
                            :observed-executable-distribution verified-observed-distribution}))
                        claims)
          descriptors (vec (mapcat (fn [handle]
                                     (map (fn [execution-id]
                                            {:entry (get entries-by-id execution-id)
                                             :authorized-chunk-handle handle})
                                          (:chunk/execution-ids (:claimed-chunk handle))))
                                   handles))
          results (execute-entry-tasks-bounded!
                   parallelism runtime-execution-context exclusive-protocol-ids
                   (derive-protocol-by-id plan source-by-id) descriptors
                   (fn [{:keys [entry authorized-chunk-handle]}]
                     (when-not (some #{(:execution/id entry)}
                                     (:chunk/execution-ids (:claimed-chunk authorized-chunk-handle)))
                       (throw (ex-info "Scheduler task is outside its authorized chunk"
                                       {:execution/id (:execution/id entry)
                                        :chunk/id (:chunk/id (:claimed-chunk authorized-chunk-handle))})))
                     (let [result (execute-execution suite-kw source-by-id run-count
                                                     staging-root allow-dirty?
                                                     frozen-protocol-adapters
                                                     runtime-execution-context entry)]
                       result)))
          retained-results (mapv capture-staged-artifact-bundle results)]
      (doseq [handle handles]
        (let [claim (:claimed-chunk handle)
              ids (set (:chunk/execution-ids claim))
              rows (filter #(contains? ids (:execution/id %)) retained-results)
              manifest (chunk-execution/finalize-chunk! handle rows)
              completion (local-coordinator/complete-chunk!
                          coordinator run-id
                          {:chunk-id (:chunk/id claim)
                           :lease-token (:lease/token claim)
                           :fence (:fence claim)
                           :detached-chunk-result manifest
                           :execution-results (vec rows)})]
          (when-not (#{:completed :idempotent-completion} (:outcome completion))
            (throw (ex-info "Coordinator rejected chunk completion"
                            {:run-id run-id :chunk-id (:chunk/id claim)
                             :completion completion})))))
      (let [terminal (local-coordinator/mark-run-execution-complete! coordinator run-id)]
        (when-not (#{:execution-complete :idempotent-execution-complete}
                   (:outcome terminal))
          (throw (ex-info "Coordinator could not terminalize benchmark run"
                          {:run-id run-id :terminal terminal}))))
      (reduce-in-original-order plan
                                (into (into {} (map (fn [row]
                                                      [(:execution/id row)
                                                       (dissoc row :scenario/artifact-bundle)])
                                                    recovered))
                                      (map (juxt :execution/id identity) results))))))

(defn- execute-plan-bounded!
  ([suite-kw plan source-by-id run-count staging-root parallelism chunk-size]
   (execute-plan-bounded! suite-kw plan source-by-id run-count staging-root parallelism chunk-size nil))
  ([suite-kw plan source-by-id run-count staging-root parallelism chunk-size frozen-protocol-adapters]
   (execute-plan-bounded! suite-kw plan source-by-id run-count staging-root parallelism chunk-size frozen-protocol-adapters nil))
  ([suite-kw plan source-by-id run-count staging-root parallelism chunk-size frozen-protocol-adapters runtime-execution-context]
   (execute-plan-bounded! suite-kw plan source-by-id run-count staging-root parallelism chunk-size frozen-protocol-adapters runtime-execution-context nil))
  ([suite-kw plan source-by-id run-count staging-root parallelism chunk-size frozen-protocol-adapters runtime-execution-context exclusive-protocol-ids]
   (let [allow-dirty? chain/*allow-dirty*
         exclusive-ids (set (or exclusive-protocol-ids []))
         protocol-by-id (derive-protocol-by-id plan source-by-id)]
     ;; chunk-size is retained as decomposition/distributed-execution metadata
     ;; but no longer limits local worker utilization; scheduling is per execution
     ;; and lanes isolate exclusive protocols without blocking safe parallel work.
     (report-operational-phase! :chunks-derived
                                {:execution-count (count plan)
                                 :chunk-count (count (execution-chunks plan (or chunk-size 1)))
                                 :chunk-size (long (or chunk-size 1))
                                 :parallelism (long (or parallelism 1))
                                 :exclusive-protocol-ids (vec (sort exclusive-ids))})
     (if (:benchmark/coordinator runtime-execution-context)
       (execute-plan-coordinated! suite-kw plan source-by-id run-count staging-root
                                  parallelism chunk-size frozen-protocol-adapters
                                  runtime-execution-context exclusive-ids)
       (execute-entries-bounded! suite-kw source-by-id run-count staging-root
                                 parallelism allow-dirty? frozen-protocol-adapters
                                 runtime-execution-context exclusive-ids protocol-by-id plan)))))

(defn- publish-staged-executions!
  "Coordinator-only canonical publication of detached worker staging.
   Before any move:
     - each worker-reported artifact manifest is reconciled against a fresh read
       of its (still staged) directory and must agree, else fail closed;
     - artifact manifests are reconciled across executions for collision/dedupe.
   After moving a staged directory, the canonical destination files are re-hashed
   onto the manifest so post-move byte integrity is authoritative."
  [canonical-root staging-root plan results]
  (when canonical-root
    (let [canonical-root-file (io/file canonical-root)
          staging-root-file (io/file staging-root)
          plan-by-id (into {} (map (juxt :execution/id identity) plan))
          manifests (mapv (fn [result]
                            (let [entry (get plan-by-id (:execution/id result))
                                  worker-manifest (:scenario/artifact-manifest result)
                                  staged-manifest (artifact-manifest-for-dir
                                                   (staging-execution-dir staging-root entry) nil)]
                              (verify-staged-matches-worker! worker-manifest staged-manifest (:execution/id result))
                              (assoc worker-manifest
                                     :execution/id (:execution/id result)
                                     :execution/directory (:execution/directory entry))))
                          results)
          _ (reconcile-artifact-manifests! manifests)]
      (.mkdirs canonical-root-file)
      (mapv (fn [result]
              (let [entry (get plan-by-id (:execution/id result))
                    staged (io/file staging-root-file (:execution/directory entry))
                    target (io/file canonical-root-file (:execution/directory entry))
                    worker-manifest (:scenario/artifact-manifest result)
                    rewrite-path (fn [path]
                                   (when path
                                     (str (io/file target
                                                   (str (.relativize (.toPath staged)
                                                                     (.toPath (io/file path))))))))]
                (when-not (.isDirectory staged)
                  (throw (ex-info "Detached execution staging directory is missing"
                                  {:execution/id (:execution/id result)
                                   :staging-path (.getPath staged)})))
                (when (.exists target)
                  (throw (ex-info "Canonical execution destination already exists"
                                  {:execution/id (:execution/id result)
                                   :destination (.getPath target)})))
                (move-staged-to-canonical! staged target)
                (-> result
                    (update :scenario/artifacts
                            (fn [artifacts]
                              (-> artifacts
                                  (assoc :scenario/artifact-dir (.getPath target))
                                  (update :scenario/input-path rewrite-path)
                                  (update :scenario/replay-output rewrite-path)
                                  (update :scenario/summary rewrite-path)
                                  (update :scenario/evidence-registry rewrite-path)
                                  (update :scenario/chain-cursor rewrite-path))))
                    (assoc :scenario/artifact-manifest
                           (rehash-canonical-manifest target worker-manifest)))))
            results))))

(defrecord SewAdapter [scenario-output-dir parallelism chunk-size suite-registry]
  adapter/RepositoryAdapter
  (load-scenarios [_ benchmark]
    (if-let [suite-kw (:benchmark/scenario-suite benchmark)]
      (resolve-suite-scenarios suite-registry suite-kw)
      (mapv #(input-source/source (.getPath %))
            (find-scenarios-in-suites (:scenario-suites benchmark)))))

  (execute-benchmark [_ benchmark scenarios]
    ;; Compatibility protocol entry point. Canonical callers use the frozen-plan
    ;; path in run-benchmark below. This adapter can use bounded execution, but
    ;; direct calls do not by themselves establish canonical package authority.
    (let [plan (build-execution-plan benchmark scenarios suite-registry)
          source-by-id (into {}
                             (map (fn [entry source] [(:execution/id entry) source])
                                  plan
                                  (for [_repetition-index (range (benchmark-run-count benchmark))
                                        scenario scenarios]
                                    scenario)))
          staging-root (when scenario-output-dir
                         (str (io/file (.getParentFile (io/file scenario-output-dir))
                                       ".staging-direct-adapter")))]
      (execute-plan-bounded! (:benchmark/scenario-suite benchmark) plan source-by-id
                             (benchmark-run-count benchmark) staging-root
                             (or parallelism 1) (or chunk-size 1))))

  (collect-metrics [_ results]
    {:total (count results)
     :passed (count (filter :pass? results))
     :execution-count (count results)
     :passed-execution-count (count (filter :pass? results))
     :unique-scenario-count (unique-scenario-count results)
     :declared-run-count (apply max 1 (keep :benchmark/run-count results))}))

(def default-adapter (->SewAdapter nil 1 1 nil))

;; ── Benchmark artifact index ──────────────────────────────────────────────────

(defn- reconcile-execution-plan! [plan results]
  (let [planned-by-id (into {} (map (juxt :execution/id identity) plan))
        result-by-id (group-by :execution/id results)
        planned-ids (set (keys planned-by-id))
        result-ids (set (keys result-by-id))
        missing (sort (clojure.set/difference planned-ids result-ids))
        extra (sort (clojure.set/difference result-ids planned-ids))
        duplicates (->> result-by-id (filter (fn [[_ rs]] (not= 1 (count rs)))) (map first) sort vec)
        malformed (->> results
                       (keep (fn [result]
                               (let [planned (get planned-by-id (:execution/id result))]
                                 (when (and planned
                                            (or (and (contains? result :execution/ordinal)
                                                     (not= (:execution/ordinal planned) (:execution/ordinal result)))
                                                (and (contains? result :execution/descriptor)
                                                     (not= (:execution/descriptor planned) (:execution/descriptor result)))))
                                   {:execution/id (:execution/id result)
                                    :expected-ordinal (:execution/ordinal planned)
                                    :actual-ordinal (:execution/ordinal result)}))))
                       vec)
        misplaced (->> results
                       (keep (fn [result]
                               (let [planned (get planned-by-id (:execution/id result))
                                     actual (some-> result :scenario/artifacts :scenario/artifact-dir io/file .getName)]
                                 ;; An output directory is optional for legacy/direct
                                 ;; benchmark execution. Reconcile placement only when
                                 ;; the coordinator requested isolated artifacts.
                                 (when (and planned actual (not= (:execution/directory planned) actual))
                                   {:execution/id (:execution/id result)
                                    :expected (:execution/directory planned)
                                    :actual actual}))))
                       vec)]
    (when (or (seq missing) (seq extra) (seq duplicates) (seq malformed) (seq misplaced))
      (throw (ex-info "Benchmark execution plan reconciliation failed"
                      {:missing missing :extra extra :duplicates duplicates
                       :malformed malformed :misplaced misplaced})))
    true))

(defn- order-reconciled-results
  "Restore the frozen plan order after successful exact-set reconciliation."
  [plan results]
  (let [result-by-id (into {} (map (juxt :execution/id identity) results))]
    (mapv #(get result-by-id (:execution/id %)) plan)))

(defn- write-artifact-index!
  [scenario-output-dir benchmark-index-path benchmark-id results]
  (when scenario-output-dir
    (let [index-path (or benchmark-index-path
                         (str (io/file scenario-output-dir "benchmark-index.edn")))
          executions (mapv (fn [result]
                             (let [artifacts (:scenario/artifacts result)]
                               {:execution/id (:execution/id result)
                                :execution/descriptor (:execution/descriptor result)
                                :case/key (:case/key result)
                                :scenario/id (:scenario/id result)
                                :scenario/source-path (:simulator/scenario-path result)
                                :benchmark/run-index (:benchmark/run-index result)
                                :benchmark/run-count (:benchmark/run-count result)
                                :execution/status "completed"
                                :outcome (:outcome result)
                                :halt-reason (:halt-reason result)
                                :scenario/evidence-root (:scenario/evidence-root result)
                                :scenario/artifacts artifacts
                                :scenario/replay-output-sha256
                                (some-> artifacts :scenario/replay-output sha256-file)}))
                           results)
          index {:artifact-index/version "benchmark-artifact-index.v1"
                 :benchmark/id benchmark-id
                 :execution-count (count executions)
                 :executions executions}]
      (.mkdirs (.getParentFile (io/file index-path)))
      (spit index-path (ppedn/ppr-str index))
      {:path index-path
       :sha256 (sha256-file index-path)})))

;; ── Run manifest ────────────────────────────────────────────────────────────────

(defn build-run-manifest
  "Assemble a run manifest describing the current execution context.
   Written alongside the evidence bundle for reproducibility."
  [manifest-path manifest adapter results metrics]
  (let [scenario-hashes (mapv (fn [r]
                                {:scenario/id (:scenario/id r)
                                 :file (:file r)
                                 :benchmark/run-index (:benchmark/run-index r)
                                 :benchmark/run-count (:benchmark/run-count r)
                                 :execution/id (:execution/id r)
                                 :execution/descriptor (:execution/descriptor r)
                                 :outcome (:outcome r)
                                 :scenario/evidence-root (:scenario/evidence-root r)
                                 :scenario/artifact-manifest-root
                                 (get-in r [:scenario/artifact-manifest :artifact-manifest/root])
                                 :scenario/replay-output-sha256
                                 (some-> r :scenario/artifacts :scenario/replay-output sha256-file)})
                              results)]
    {:manifest/version "run-manifest.v1"
     :manifest/at (str (java.time.Instant/now))
     :benchmark/id (:benchmark/id manifest)
     :benchmark/evidence-class (:benchmark/evidence-class manifest)
     :benchmark/manifest-source manifest-path
     :adapter (str (type adapter))
     :scenario-count (count results)
     :execution-count (:execution-count metrics (count results))
     :unique-scenario-count (:unique-scenario-count metrics)
     :declared-run-count (:declared-run-count metrics)
     :scenario-hashes scenario-hashes
     :execution-identity/version 4
     :execution/ids (mapv :execution/id scenario-hashes)
     :metrics metrics}))

(defn load-manifest
  "Load a legacy manifest map or verify and unwrap benchmark-manifest.v1."
  [path]
  (if-let [_ (rp/resolve-path path)]
    (let [manifest (rp/edn-read path)]
      (if (benchmark-manifest/rooted-manifest? manifest)
        (benchmark-manifest/body manifest)
        manifest))
    (throw (ex-info "Benchmark manifest not found" {:path path}))))

(defn- derive-additional-canonical-work
  "The current frozen benchmark graph is closed: scenario replay, invariants,
   and claims inspect the reconciled work set but cannot enqueue new canonical
   scenario work. Keep this explicit so a future work-generating semantic must
   replace this one-round invariant with coordinator-owned rounds."
  [_manifest _results]
  [])

(defn- evaluate-claims-coordinator-owned
  "Coordinator-owned claim evaluation. Returns a vector of claim-result maps.
   On an unexpected evaluation failure the coordinator records a structured
   fail-closed entry rather than silently returning an empty vector, so a
   downstream conclusion can never mistake 'no evaluation ran' for 'all claims
   passed'. Failures are surfaced (not propagated) in keeping with benchmark
   evidence policy: the run still produces an evidence bundle."
  ([manifest results]
   (evaluate-claims-coordinator-owned manifest results nil))
  ([manifest results evaluators]
   (try
     (if evaluators
       (benchmark-claims/evaluate-manifest-claims manifest results {:evaluators evaluators})
       (benchmark-claims/evaluate-manifest-claims manifest results))
     (catch Exception e
       (log/warn! "benchmark/claim-evaluation-failed" {:error (.getMessage e)})
       [{:claim/evaluation-status :failed
         :claim/evaluation-error (.getMessage e)
         :claim/outcome :error}]))))

;; ── Certification claim binding (P0.0) ────────────────────────────────────────
;; The certification must independently identify the benchmark's declared claims
;; (its semantic assertions), not just invariants. These helpers bind the required
;; claim-set and the evaluated claim-outcomes into the certification so that any
;; change to a required claim or its evaluated outcome changes the certification
;; hash. The commitments reuse the related-claims-member hash domain rather than
;; inventing a parallel scheme.

(defn required-claim-ids
  "Sorted ids of the claims a manifest requires to be evaluated, derived from its
   :benchmark/claims declarations. An empty or absent claim list yields []."
  [manifest]
  (->> (benchmark-claims/normalize-claim-refs (:benchmark/claims manifest))
       (map benchmark-claims/claim-ref->id)
       sort
       vec))

(defn pro-rata-validation-coverage
  "Report whether a benchmark claim explicitly requires the pro-rata evidence
   profile. This runner does not itself admit allocation/application profiles,
   so a declared requirement is :not-run and must not produce a passing run."
  [manifest]
  (let [claim-required? (some #(true? (:claim/requires-pro-rata-evidence? %))
                              (benchmark-claims/normalize-claim-refs
                               (:benchmark/claims manifest)))
        required? (or (true? (:outcomes/pro-rata-evidence-required manifest))
                      claim-required?)]
    {:required? (boolean required?)
     :verification-level (if required? :semantic :not-applicable)
     :status (if required? :not-run :not-applicable)
     :semantic-status :not-run
     :omitted? (boolean required?)
     :reason (when required? :required-profile-not-admitted-by-benchmark-runner)}))

(defn claim-outcome-projection
  "Deterministic, sorting-stable projection of evaluated claim outcomes into a
   portable vector. Any change to an evaluated claim (id, scope, scenario, or
   outcome) alters the projection and therefore the claim-outcome commitment."
  [claim-results]
  (->> claim-results
       (map (fn [r]
              {:claim/id (:claim/id r)
               :claim/outcome (:claim/outcome r)
               :claim/scope (:claim/scope r)
               :scenario/id (:scenario/id r)}))
       (sort-by (juxt :claim/id :claim/scope :scenario/id))
       vec))

(defn required-claims-covered?
  "True when the set of evaluated claim ids exactly equals the set of required
   claim ids. A missing required claim, an unexpected evaluated claim, or an
   absent claim set fails closed rather than being treated as covered."
  [required-ids claim-results]
  (= (set required-ids) (set (map :claim/id claim-results))))

(defn claim-set-root
  "Domain-separated commitment to the required claim set a certification
   authorizes. Uses the related-claims-member hash domain."
  [claim-ids]
  (hc/domain-hash :related-claims-member
                  {:claim/set claim-ids
                   :claim/set-schema "benchmark-claim-set.v1"}))

(defn claim-outcome-root
  "Domain-separated commitment to the evaluated claim outcomes. Uses the
   related-claims-member hash domain, kept distinct from the invariant
   commitment via its schema marker."
  [claim-outcomes]
  (hc/domain-hash :related-claims-member
                  {:claim/outcomes claim-outcomes
                   :claim/outcome-schema "benchmark-claim-outcome.v1"}))

(defn build-certification
  "Construct the certification object for a completed benchmark execution.

   Binds the evaluated claims (P0.0) in addition to the pre-existing invariant
   and count fields: the required claim-set root, the evaluated claim-outcome
   root, and a fail-closed required-claims-covered? flag are committed into the
   certification hash. A change to any required claim or to any evaluated claim
   outcome therefore changes the certification hash — claims can no longer be
   altered without altering the certification."
  [manifest {:keys [scenario-count all-invariants-pass invariant-summary]} claim-results]
  (let [required-ids (required-claim-ids manifest)
        claim-outcomes (claim-outcome-projection claim-results)
        certification {:certification/schema "benchmark-certification.v2"
                       :certification/creation {:provenance :in-band
                                                :producer :benchmark-runner}
                       :benchmark-id (or (:id manifest) "unknown")
                       :scenario-count scenario-count
                       :all-invariants-pass all-invariants-pass
                       :final-state-hash nil
                       :evidence-chain-root nil
                       :invariant-summary invariant-summary
                       :required-claims-covered? (required-claims-covered? required-ids claim-results)
                       :claim-set/root (claim-set-root required-ids)
                       :claim-outcome/root (claim-outcome-root claim-outcomes)}]
    (assoc certification
           :certification-hash
           (hc/hash-with-intent {:hash/intent :benchmark-certification}
                                certification))))

(defn- materialize-research-pack-sources!
  "Create detached scenario sources whose contents commit the frozen research
   pack's resolved composition before execution planning. The generated files
   become ordinary runner inputs, so their hashes enter the existing input-set
   and package closure without a second publication path."
  [scenarios staging-root research-pack]
  (if-not research-pack
    scenarios
    (let [composition (:research-pack/composition research-pack)
          composition-root (:research-pack/composition-root research-pack)]
      (when-not (and (map? composition) (string? composition-root))
        (throw (ex-info "Frozen research pack lacks resolved composition"
                        {:reason :research-pack-missing-composition})))
      (let [target-root (io/file staging-root "research-pack-inputs")]
        (.mkdirs target-root)
        (mapv (fn [ordinal source]
                (let [scenario (edn/read-string (slurp (input-source/open-stream source)))
                      target (io/file target-root (str ordinal ".edn"))
                      materialized (assoc scenario
                                          :execution-mode :authoritative
                                          :semantic-composition (into {} composition))]
                  (spit target (pr-str materialized))
                  (assoc (input-source/source (.getPath target))
                         :input/ref (:input/ref source)
                         :input/display-name (:input/display-name source))))
              (range) scenarios)))))

(defn evaluate-selected-research-requirements
  "Mechanically evaluate manifest-selected requirements against raw observations.
   Composition remains manifest-owned and is intentionally not inferred here."
  [manifest frozen-research raw-observations]
  (mapv (fn [measure]
          (let [mapped (research-definition/map-observation (:measure/observation measure)
                                                            raw-observations)]
            (assoc (research-definition/evaluate-requirement measure (:value mapped))
                   :observation mapped)))
        (benchmark-manifest/selected-research-measures
         (:benchmark/research-binding manifest)
         frozen-research)))

(defn- scenario-decisions [results]
  (mapv (fn [result]
          {:decision/source {:kind :scenario :id (:execution/id result)}
           :decision/value (:pass? result)})
        results))

(defn- claim-decisions [results]
  (mapv (fn [result]
          {:decision/source {:kind :claim :id (:claim/id result)}
           :decision/value (= :passed (:claim/evaluation-status result))})
        results))

(defn evaluate-manifest-outcome
  "Apply a declared policy to normalized scenario, claim, and research decisions.
   Legacy manifests retain their historical scenario-only outcome outside this path."
  [manifest scenario-results claim-results research-results]
  (outcome-policy/evaluate
   (:benchmark/outcome-policy manifest)
   (into [] cat [(scenario-decisions scenario-results)
                 (claim-decisions claim-results)
                 (outcome-policy/research-decisions research-results)])))

(defn resolve-run-adapter
  "Single suite-registry resolution rule for `run-benchmark`: an explicit
   `:suite/registry` option (`registry`) wins over the adapter's own registry,
   for scenario loading and for the execution plan alike."
  [adapter registry scenario-output-dir parallelism chunk-size]
  (cond
    scenario-output-dir
    (->SewAdapter scenario-output-dir (or parallelism 1) (or chunk-size 1)
                  (or registry (:suite-registry adapter)))
    (and registry (record? adapter) (contains? adapter :suite-registry))
    (assoc adapter :suite-registry registry)
    :else adapter))

(defn run-benchmark
  ([manifest-path] (run-benchmark manifest-path default-adapter {}))
  ([manifest-path adapter] (run-benchmark manifest-path adapter {}))
  ([manifest-path adapter {:keys [scenario-output-dir benchmark-index-path execution-plan-path
                                  parallelism chunk-size suite/registry execution/claimant-parallelism
                                  execution/claimant-parallel-threshold execution/budget
                                  execution/quiescence-timeout-seconds creation/provenance
                                  research-pack research-context benchmark/coordinator
                                  benchmark/run-id benchmark/sensitivity-root
                                  benchmark/claim-evaluators
                                  benchmark/run-id-recorder
                                  benchmark/executable-artifact-root
                                  benchmark/executable-distribution
                                  benchmark/resolve-executable-distribution benchmark/raw-observation-projection]}]
   (let [adapter (resolve-run-adapter adapter registry scenario-output-dir parallelism chunk-size)
         suite-registry (or registry (:suite-registry adapter))
         manifest (load-manifest manifest-path)
         _ (when-not (:benchmark/id manifest)
             (throw (ex-info "Benchmark manifest missing :benchmark/id"
                             {:manifest manifest-path})))
         _ (when-not (benchmark-manifest/valid-evidence-class?
                      (:benchmark/evidence-class manifest))
             (throw (ex-info "Benchmark manifest requires an explicit supported evidence class"
                             {:reason :benchmark-manifest/missing-or-invalid-evidence-class
                              :benchmark/id (:benchmark/id manifest)
                              :benchmark/evidence-class (:benchmark/evidence-class manifest)})))
         repo-meta (repo/metadata)
         staging-root (when scenario-output-dir
                        (str (io/file (.getParentFile (io/file scenario-output-dir))
                                      ".staging" "benchmark-executions")))
         scenarios (materialize-research-pack-sources!
                    (adapter/load-scenarios adapter manifest) staging-root research-pack)
         _ (when (empty? scenarios)
             (throw (ex-info "Benchmark manifest resolved zero scenarios"
                             {:manifest manifest-path
                              :scenario-suite (:benchmark/scenario-suite manifest)
                              :scenario-suites (:scenario-suites manifest)})))
         initial-plan (let [plan (build-execution-plan manifest scenarios suite-registry)
                            plan (if research-pack
                                   (mapv #(assoc % :semantic-composition-root
                                                 (:research-pack/composition-root research-pack))
                                         plan)
                                   plan)
                            plan (if research-context
                                   ;; Optional research lineage: build + verify the
                                   ;; semantic→execution projection P, annotate plan
                                   ;; entries with D/C/research-case-key/P, and commit a
                                   ;; lineage-sensitive plan root. The runner never
                                   ;; interprets D itself — it consumes the annotated plan.
                                   (:plan (research-projection/prepare-research-plan
                                           research-context plan))
                                   plan)]
                        plan)
         frozen-inputs (freeze-plan-inputs! initial-plan manifest scenarios staging-root)
         plan (:plan frozen-inputs)
         source-by-id (:source-by-id frozen-inputs)
         _ (when (some? budget)
             (when-not (and (integer? budget) (pos? budget))
               (throw (ex-info "Execution budget must be a positive integer"
                               {:execution/budget budget}))))
         resolved-quiescence-seconds (hardening/quiescence-timeout-seconds
                                      quiescence-timeout-seconds)
         _ (when-not (and (integer? resolved-quiescence-seconds)
                          (pos? resolved-quiescence-seconds))
             (throw (ex-info "Quiescence timeout must be a positive integer"
                             {:execution/quiescence-timeout-seconds resolved-quiescence-seconds})))
         validated-ctx (execution-context/validate-context
                        {:execution/claimant-parallelism claimant-parallelism
                         :execution/claimant-parallel-threshold claimant-parallel-threshold})
         coordinator (or coordinator
                         (when (instance? SewAdapter adapter)
                           (local-coordinator/local-coordinator)))
         runtime-execution-context (cond-> validated-ctx
                                     budget (assoc :execution/shared-budget
                                                   (java.util.concurrent.Semaphore.
                                                    (int budget)))
                                     :always (assoc :execution/quiescence-timeout-seconds
                                                    resolved-quiescence-seconds)
                                     :always (assoc :benchmark/id (:benchmark/id manifest))
                                     coordinator (assoc :benchmark/coordinator coordinator)
                                     run-id (assoc :benchmark/run-id run-id)
                                     run-id-recorder
                                     (assoc :benchmark/run-id-recorder run-id-recorder)
                                     sensitivity-root (assoc :benchmark/sensitivity-root sensitivity-root)
                                     executable-artifact-root
                                     (assoc :benchmark/executable-artifact-root
                                            executable-artifact-root)
                                     executable-distribution
                                     (assoc :benchmark/executable-distribution
                                            executable-distribution)
                                     resolve-executable-distribution
                                     (assoc :benchmark/resolve-executable-distribution
                                            resolve-executable-distribution))
         _ (report-operational-phase! :plan-frozen
                                      {:benchmark-id (:benchmark/id manifest)
                                       :scenario-count (count scenarios)
                                       :execution-count (count plan)})
         preflight (validate-and-freeze-global-prerequisites! source-by-id plan)
         exclusive-protocol-ids (or (:preflight/exclusive-protocols preflight) [])
         _ (report-operational-phase! :global-preflight-complete
                                      {:exclusive-protocols (vec (sort (map str exclusive-protocol-ids)))
                                       :effective-parallelism (long (or parallelism 1))})
         _ (write-execution-plan! execution-plan-path manifest plan)
         _ (report-operational-phase! :execution-plan-written
                                      {:execution-count (count plan)
                                       :canonical-plan? (boolean execution-plan-path)})
         _ (do
             (println "Executing" (count scenarios) "scenarios...")
             (log/info! "benchmark/execute" {:scenario-count (count scenarios)
                                             :manifest manifest-path}))
         raw-results (if (instance? SewAdapter adapter)
                       (execute-plan-bounded! (:benchmark/scenario-suite manifest)
                                              plan source-by-id (benchmark-run-count manifest)
                                              staging-root
                                              (or parallelism 1)
                                              (or chunk-size 1)
                                              (:preflight/protocol-adapters preflight)
                                              runtime-execution-context
                                              exclusive-protocol-ids)
                       (adapter/execute-benchmark adapter manifest scenarios))
         _ (reconcile-execution-plan! plan raw-results)
         _ (report-operational-phase! :exact-set-reconciled
                                      {:expected-execution-count (count plan)
                                       :actual-execution-count (count raw-results)})
         reconciled-results (order-reconciled-results plan raw-results)

         ;; Deterministic reduction happens against detached/staged results.
         ;; Nothing under benchmark/executions becomes canonical until all
         ;; semantic checks below have succeeded.
         metrics (adapter/collect-metrics adapter reconciled-results)
         legacy-passed? (= (:total metrics) (:passed metrics))

          ;; Aggregate invariant summary across all scenarios
         all-inv-results (mapcat :invariant-results reconciled-results)
         seen-ids (into #{} (map :id) all-inv-results)
         id->passes (fn [id] (filter #(and (= id (:id %)) (= :pass (:result %))) all-inv-results))
         id->total (fn [id] (count (filter #(= id (:id %)) all-inv-results)))
         inv-summary (into {}
                           (map (fn [id]
                                  [id {:passed (count (id->passes id))
                                       :total (id->total id)}]))
                           seen-ids)
         total-inv-checks (count all-inv-results)
         passed-inv-checks (count (filter #(= :pass (:result %)) all-inv-results))
         all-invariants-pass? (= total-inv-checks passed-inv-checks)

;; ── Claim evaluation ────────────────────────────────────────────
         claim-results (evaluate-claims-coordinator-owned manifest reconciled-results
                                                          claim-evaluators)
         _ (when (some #(= :failed (:claim/evaluation-status %)) claim-results)
             (throw (ex-info "Benchmark claim evaluation failed; canonical publication aborted"
                             {:reason :claim-evaluation-failed
                              :claim-results claim-results})))
         research-results (if (:benchmark/research-binding manifest)
                            (if (and research-context raw-observation-projection)
                              (evaluate-selected-research-requirements
                               manifest research-context
                               (observation-projection/observation-values raw-observation-projection))
                              [])
                            [])
         pro-rata-coverage (pro-rata-validation-coverage manifest)
         evaluated-outcome (if (:benchmark/outcome-policy manifest)
                             (evaluate-manifest-outcome manifest reconciled-results claim-results research-results)
                             {:benchmark-outcome/status (if legacy-passed? :passed :failed)})
         ;; A claim that explicitly requires allocation/application profiles
         ;; cannot be certified by this execution path: it does not admit those
         ;; source-bound profiles. Surface the omission as a failed outcome.
         outcome (if (:required? pro-rata-coverage)
                   (assoc evaluated-outcome
                          :benchmark-outcome/status :failed
                          :benchmark-outcome/reason
                          :required-pro-rata-validation-not-run)
                   evaluated-outcome)
         passed? (and (= :passed (:benchmark-outcome/status outcome))
                      (not (:omitted? pro-rata-coverage)))
         additional-work (derive-additional-canonical-work manifest reconciled-results)
         _ (when (seq additional-work)
             (throw (ex-info "Frozen benchmark execution graph is not closed after reduction"
                             {:reason :unexpected-derived-work
                              :additional-work additional-work})))
         _ (report-operational-phase! :deterministic-reduction-complete
                                      {:execution-count (count reconciled-results)
                                       :claim-count (count claim-results)})
         _ (report-operational-phase! :one-round-closure-confirmed
                                      {:derived-work-count (count additional-work)})

         ;; The sole canonical scenario-artifact publication boundary.
         _ (report-operational-phase! :canonical-artifact-publication-started
                                      {:execution-count (count reconciled-results)})
         results (or (publish-staged-executions! scenario-output-dir staging-root plan reconciled-results)
                     reconciled-results)
         _ (report-operational-phase! :canonical-artifact-publication-complete
                                      {:execution-count (count results)})
         _ (when staging-root
             (delete-tree! (io/file staging-root "frozen-inputs")))
         artifact-index (write-artifact-index! scenario-output-dir benchmark-index-path (:benchmark/id manifest) results)

            ;; ── Concept enrichment ──────────────────────────────────────────
         concept-ids (:benchmark/concepts manifest)
         concept-section (when (seq concept-ids)
                           (try
                             (let [resolved (benchmark-concepts/resolve-benchmark-concepts concept-ids)]
                               (when (seq (:unknown-concept-ids resolved))
                                 (log/warn! "benchmark/unknown-concepts"
                                            {:stale (:unknown-concept-ids resolved)}))
                               (benchmark-concepts/resolved-concept-section resolved))
                             (catch Exception e
                               (log/warn! "benchmark/concept-enrichment-failed"
                                          {:error (.getMessage e)})
                               nil)))
         concept-coverage (when (seq concept-ids)
                            (try
                              (let [resolved (benchmark-concepts/resolve-benchmark-concepts concept-ids)]
                                (benchmark-coverage/catalogue-coverage (:resolved-concepts resolved)))
                              (catch Exception e
                                (log/warn! "benchmark/concept-coverage-failed"
                                           {:error (.getMessage e)})
                                nil)))

         run-manifest (build-run-manifest manifest-path manifest adapter results metrics)
         certification (build-certification manifest
                                            {:scenario-count (:total metrics)
                                             :all-invariants-pass all-invariants-pass?
                                             :invariant-summary inv-summary}
                                            claim-results)
         evidence {:benchmark manifest
                   :repo repo-meta
                   :environment {:os-name (System/getProperty "os.name")
                                 :os-version (System/getProperty "os.version")
                                 :java-version (System/getProperty "java.version")}
                   :results results
                   :metrics metrics
                   :claim-results claim-results
                   :research-observation-projection raw-observation-projection
                   :research-requirement-results research-results
                   :benchmark-outcome outcome
                   :verification/coverage {:pro-rata-allocation-application
                                           pro-rata-coverage}
                   :reproduce (when manifest-path
                                {:command (str "bb benchmark:reproduce " manifest-path)})
                   :invariant-summary {:per-invariant inv-summary
                                       :total-checks total-inv-checks
                                       :passed-checks passed-inv-checks
                                       :all-pass? all-invariants-pass?}
                   :concept/section concept-section
                   :concept/coverage concept-coverage
                   :run/manifest run-manifest
                   :benchmark/artifact-index artifact-index
                   :benchmark/execution-closure {:closure/version 1
                                                 :round-count 1
                                                 :derived-work-count (count additional-work)
                                                 :closed? true}
                   :benchmark-certification certification
                   :creation/provenance (or provenance :in-band)
                   :source/creation {:provenance (or provenance :in-band)}}

         ;; The committed hash covers the normalized (persisted) representation,
         ;; not the raw in-memory map: write-evidence serializes the same
         ;; normalized form, so verify-bundle-hash can recompute it from the
         ;; artifact on disk. Hashing the raw map here would silently diverge
         ;; once normalization rewrites runtime values (e.g. Instants).
         ;;
         ;; The projection+hash composition is integrity/canonical-projection
         ;; → integrity/bundle-root-hash (extracted from this inline form so
         ;; writer and verifiers share one definition).
         normalized-evidence (normalize-runtime-values evidence)
         bundle-root-hash (integrity/bundle-root-hash normalized-evidence)
         final-evidence (assoc normalized-evidence :evidence/hash bundle-root-hash)]

     (when-not passed?
       (log/warn! "benchmark/failed" {:passed (:passed metrics) :total (:total metrics)})
       (println "Benchmark FAILED:" (:passed metrics) "/" (:total metrics) "passed."))

     final-evidence)))

;; ── Evidence writer ─────────────────────────────────────────────────────────────

(defn- sort-maps
  "Recursively sort map keys for deterministic serialization.
   Vectors and lists are preserved as-is; nested maps are sorted.
   Non-Comparable keys (e.g. byte arrays) are converted to strings."
  [x]
  (cond
    (map? x) (into (sorted-map-by (fn [a b]
                                    (try
                                      (compare a b)
                                      (catch ClassCastException _
                                        (compare (str a) (str b))))))
                   (map (fn [[k v]] [k (sort-maps v)]) x))
    (coll? x) (into (empty x) (map sort-maps x))
    :else x))

(defn- yield-module-map?
  "True when x is a declarative yield module map: it carries a :module/id and an
   :ops map whose values are runtime functions (the module implementations)."
  [x]
  (and (map? x)
       (some #{:module/id} (keys x))
       (some? (:module/id x))
       (map? (:ops x))
       (some fn? (vals (:ops x)))))

(declare normalize-runtime-values)

(defn- normalize-map-values
  "Normalize map keys and values. Maps with non-string/non-keyword keys use a
   tagged ordered entry-vector representation so their key types are retained."
  [value]
  (let [entries (mapv (fn [[key item]]
                        [(normalize-runtime-values key)
                         (normalize-runtime-values item)])
                      value)
        unsupported-keys (remove #(or (keyword? %) (string? %)) (keys value))]
    (if (empty? unsupported-keys)
      (into {} entries)
      (do
        (doseq [[key _] entries]
          (hc/validate-canonical-value! key))
        (when-not (= (count entries) (count (set (map first entries))))
          (throw (ex-info "Evidence map keys collide after normalization" {})))
        {:prf/map-encoding "entries.v1"
         :prf/map-entries (->> entries
                               (sort-by (comp pr-str first))
                               vec)}))))

(defn normalize-runtime-values
  "WRITER-BOUNDARY normalization: convert runtime Clojure objects into stable,
   portable descriptors so the persisted evidence structure contains no
   functions or opaque runtime values.

   - Declarative yield module maps (:ops carrying fns) → describe-module
     descriptor ({:module/id ... :module/type ... :ops [...]}).
   - Any remaining fn (defensive) → stable {:type :fn :class ...} marker.

   This is the durable fix for the legacy #object[...] compatibility reader:
   evidence is written without runtime values, so a reader never needs to
   reconstruct (or accidentally execute) a function. The committed
   :evidence/hash (:bundle-root) is unaffected because it excludes
   :individual-results/:detailed-evidence and normalizes fns via
   project-world-to-structure-view."
  [x]
  (cond
    (yield-module-map? x) (yield-module/describe-module x)
    ;; Protocol instances are runtime dispatch adapters, not portable benchmark
    ;; evidence. Preserve only their declared deterministic identity wherever a
    ;; replay world/detail still references one.
    (satisfies? protocol-api/SimulationAdapter x)
    {:protocol/id (protocol-api/protocol-id x) :protocol/version 1}
    (fn? x) {:type :fn :class (str (class x))}
    ;; Class values (e.g. a resolved adapter class) are runtime objects, not
    ;; portable data: they print via Object/toString ("class foo.Bar") and do
    ;; not survive an EDN round-trip as the same value, so commit the declared
    ;; class identity as a stable descriptor to keep the persisted evidence
    ;; identical to the form that the :bundle-root commitment was computed over.
    (instance? java.lang.Class x) {:type :class :name (.getName x)}
    ;; Filesystem paths and UUIDs can occur in replay provenance, but their
    ;; runtime classes are not part of the evidence contract.
    (instance? java.nio.file.Path x) (str x)
    (instance? java.util.UUID x) (str x)
    ;; Instant → ISO-8601 string, matching project-world-to-structure-view's
    ;; :instant→iso8601-string contract. Persisting the canonical form (instead
    ;; of a #object[java.time.Instant ...] tag) keeps evidence fully portable
    ;; and lets the committed :bundle-root hash recompute from the file.
    (instance? java.time.Instant x) (.toString x)
    ;; Integer-valued clojure.lang.Ratio values (e.g. 100/1) are written as
    ;; "100/1" but edn reduces them to Long 100 on read, so an in-memory hash
    ;; over the Ratio diverges from recomputation over the persisted file.
    ;; Fractional ratios (e.g. 100/3) already round-trip as Ratio, so only
    ;; integer-valued ratios need canonicalizing — to the exact Long the
    ;; persisted form reads back as.
    (instance? clojure.lang.Ratio x)
    (let [n (.numerator x) d (.denominator x)]
      (if (zero? (mod n d))
        (long (/ n d))
        x))
    (map? x) (normalize-map-values x)
    (coll? x) (into (empty x) (map normalize-runtime-values x))
    :else x))

(defn write-evidence
  ([evidence output-path]
   (write-evidence evidence output-path nil))
  ([evidence output-path run-manifest]
   (io/make-parents output-path)
   (let [stable (-> evidence
                    (cond-> run-manifest (assoc :run/manifest run-manifest))
                    normalize-runtime-values
                    sort-maps)]
     (spit output-path (ppedn/ppr-str stable))
     (log/info! "benchmark/evidence-written" {:output-path output-path
                                              :sorted-keys? true
                                              :runtime-values-normalized? true})
     (println "Evidence bundle written to:" output-path))))
