(ns resolver-sim.commands.run-lifecycle
  "Shared root ownership and terminal lifecycle primitives for run bundles."
  (:require [clojure.data.json :as json]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string]
            [resolver-sim.io.atomic-file :as atomic-file]
            [resolver-sim.io.input-source :as input-source]
            [resolver-sim.io.paths :as paths]
            [resolver-sim.io.edn :as ppedn])
  (:import [java.math BigInteger]
           [java.nio.charset StandardCharsets]
           [java.nio.channels FileLock OverlappingFileLockException]
           [java.nio.file Files LinkOption Path Paths StandardOpenOption]
           [java.security MessageDigest]))

(defn root-state [root]
  (cond
    (not (Files/exists root (make-array LinkOption 0))) :absent
    (not (Files/isDirectory root (make-array LinkOption 0))) :not-a-directory
    (Files/exists (.resolve root paths/completion) (make-array LinkOption 0)) :completed
    (or (Files/exists (.resolve root "manifest") (make-array LinkOption 0))
        (Files/exists (.resolve root paths/run-state) (make-array LinkOption 0))) :incomplete
    :else (with-open [entries (Files/list root)]
            (if (.hasNext (.iterator entries)) :unrelated :empty))))

(defn require-fresh-root! [^Path root run-kind]
  (let [state (root-state root)]
    (when-not (#{:absent :empty} state)
      (throw (ex-info (if (= run-kind :scenario)
                        "Run root must be absent or empty"
                        (str (clojure.string/capitalize (name run-kind)) " run root must be absent or empty"))
                      {:run/root (str root) :run/root-state state :run/type run-kind})))
    state))

(defn- resumable-run-state! [^Path root run-id run-type sensitivity-profile]
  (let [state (root-state root)
        state-file (.resolve root paths/run-state)
        persisted (when (Files/isRegularFile state-file (make-array LinkOption 0))
                    (edn/read-string (slurp (.toFile state-file))))]
    (when-not (and (= :incomplete state)
                   (map? persisted)
                   (= run-type (:run/type persisted))
                   (string? (:run/id persisted))
                   (seq (:run/id persisted))
                   (= :running (:lifecycle/status persisted))
                   (= sensitivity-profile (get-in persisted [:run/metadata :sensitivity/profile]))
                   (or (nil? run-id) (= run-id (:run/id persisted))))
      (throw (ex-info "Run root is not a resumable interrupted run"
                      {:run/root (str root) :run/root-state state
                       :run/type run-type :requested/run-id run-id
                       :persisted/run-state persisted})))
    persisted))

(defn sha256-file [file]
  (let [digest (MessageDigest/getInstance "SHA-256")]
    (with-open [stream (io/input-stream (io/file (str file)))]
      (let [buffer (byte-array 8192)]
        (loop [read (.read stream buffer)]
          (when (pos? read)
            (.update digest buffer 0 read)
            (recur (.read stream buffer))))))
    (format "%064x" (BigInteger. 1 (.digest digest)))))

(defn atomic-json! [file value]
  (atomic-file/write-text! file (json/write-str value :indent true))
  value)

(defn build-run-envelope
  "Resolve and validate the common top-level context for a canonical run."
  [{:keys [run-id run-type run-root project-root sensitivity-profile resume?]}]
  (let [project (.toAbsolutePath (.normalize (Paths/get (str (or project-root ".")) (make-array String 0))))
        raw (Paths/get (str run-root) (make-array String 0))
        root (.normalize (if (.isAbsolute raw) raw (.resolve project raw)))
        profile (or sensitivity-profile :public)
        prior (when resume? (resumable-run-state! root run-id run-type profile))
        state (if resume? :incomplete (require-fresh-root! root run-type))]
    {:project/root project
     :run/id (or (:run/id prior) run-id)
     :run/type run-type
     :run/root root
     :run/root-state state
     :run/resuming? (boolean resume?)
     :sensitivity/profile profile
     :manifest/dir (.resolve root "manifest")
     :lifecycle/state-file (.resolve root paths/run-state)
     :lifecycle/completion-file (.resolve root paths/completion)
     :lifecycle/lock-file (.resolve root paths/run-lock)}))

(defn snapshot-input!
  "Snapshot an InputSource below `run-root`, returning immutable provenance
   with a root-relative snapshot path."
  [run-root source destination]
  (let [root (.toAbsolutePath (.normalize (.toPath (io/file (str run-root)))))
        target (.toAbsolutePath (.normalize (.toPath (io/file (str destination)))))]
    (when-not (.startsWith target root)
      (throw (ex-info "Input snapshot destination escapes run root"
                      {:run/root (str root) :destination (str target)})))
    (let [provenance (input-source/snapshot! source target)]
      (assoc provenance :input/snapshot-relative (str (.relativize root target))))))

(defn- sha256-bytes [bytes]
  (let [digest (MessageDigest/getInstance "SHA-256")]
    (.update digest ^bytes bytes)
    (format "%064x" (BigInteger. 1 (.digest digest)))))

(defonce ^:private active-run-locks (atom {}))

(defn retain-run-lock!
  "Keep a run lock strongly reachable when worker quiescence is unknown. The
   operating-system lock then remains held until the process exits."
  [lock]
  (when (instance? java.io.File lock)
    (swap! active-run-locks update (.getCanonicalPath ^java.io.File lock)
           assoc :run/retained? true))
  lock)

(defn acquire-run-lock!
  "Acquire the exclusive root lock before any lifecycle or artifact write.
   Re-reads/revalidates root state while ownership is held to prevent
   TOCTOU races between freshness check and lock acquisition."
  [run-root run-id run-type]
  (let [root (.getCanonicalFile (io/file (str run-root)))
        root-path (.toPath root)
        marker (io/file root paths/run-lock)
        root-key (sha256-bytes (.getBytes (.getPath root) StandardCharsets/UTF_8))
        lock-dir (io/file (System/getProperty "java.io.tmpdir") "prf-run-locks")
        process-lock (io/file lock-dir (str root-key ".lock"))]
    (.mkdirs root)
    (.mkdirs lock-dir)
    (let [channel (java.nio.channels.FileChannel/open
                   (.toPath process-lock)
                   (into-array java.nio.file.OpenOption
                               [StandardOpenOption/CREATE StandardOpenOption/WRITE]))
          file-lock (try
                      (.tryLock channel)
                      (catch OverlappingFileLockException _ nil))]
      (when-not file-lock
        (.close channel)
        (throw (ex-info "Run root is already in use"
                        {:run/root (.getPath root) :run/id run-id :run/type run-type})))
      (try
        (let [state (root-state root-path)]
          (when (= :completed state)
            (throw (ex-info "Run root is already completed"
                            {:run/root (.getPath root) :run/root-state state :run/type run-type})))
          (when (.isFile marker)
            (let [previous (edn/read-string (slurp marker))]
              (when-not (= :os-file-lock-v1 (:lock/protocol previous))
                (throw (ex-info "Run root has a legacy lock marker whose owner cannot be checked safely"
                                {:run/root (.getPath root) :run/type run-type
                                 :reason :legacy-run-lock-unverifiable})))))
          (let [metadata (ppedn/ppr-str {:run/id run-id :run/type run-type :owner run-id
                                         :lock/protocol :os-file-lock-v1})
                bytes (.getBytes metadata StandardCharsets/UTF_8)]
            (Files/write (.toPath marker) bytes
                         (into-array java.nio.file.OpenOption
                                     [StandardOpenOption/CREATE StandardOpenOption/TRUNCATE_EXISTING
                                      StandardOpenOption/WRITE]))
            (let [held {:run/marker marker :run/owner run-id :run/file-lock file-lock
                        :run/lock-channel channel :run/process-lock-file process-lock}]
              (swap! active-run-locks assoc (.getCanonicalPath marker) held)
              marker)))
        (catch Throwable error
          (.release ^FileLock file-lock)
          (.close channel)
          (throw error))))))

(defn release-run-lock!
  "Release the run lock.
  If owner-token is provided, only release if the lock's owner matches.
  If owner-token is not provided, delete the lock unconditionally (backward compat)."
  ([] nil)
  ([lock]
   (if (map? lock)
     (release-run-lock! lock (:run/owner lock))
     (let [key (when (instance? java.io.File lock)
                 (.getCanonicalPath ^java.io.File lock))
           held (get @active-run-locks key)]
       (if held
         (release-run-lock! lock (:run/owner held))
         (when (and lock (.exists lock)) (.delete lock))))))
  ([lock owner-token]
   (let [marker (if (map? lock) (:run/marker lock) lock)
         key (when (instance? java.io.File marker) (.getCanonicalPath ^java.io.File marker))
         held (or (when (map? lock) lock) (get @active-run-locks key))]
     (if held
       (let [owner (:run/owner held)
             owned? (and (or (nil? owner-token) (= owner owner-token))
                         (or (not (.exists marker))
                             (= owner (:owner (edn/read-string (slurp marker))))))]
         (when (and owned? marker (.exists marker)) (.delete marker))
         (when owned?
           (when-let [^FileLock file-lock (:run/file-lock held)]
             (when (.isValid file-lock) (.release file-lock)))
           (when-let [channel (:run/lock-channel held)]
             (.close ^java.nio.channels.FileChannel channel))
           (swap! active-run-locks dissoc key)))
       (when (and marker (.exists marker))
         (let [lock-content (edn/read-string (slurp marker))]
           (when (or (nil? owner-token) (= (:owner lock-content) owner-token))
             (.delete marker))))))))

(defn mark-running!
  ([run-root run-id run-type]
   (mark-running! run-root run-id run-type {}))
  ([run-root run-id run-type metadata]
   (let [root (io/file (str run-root))
         target (io/file root paths/run-state)]
     (.mkdirs root)
     (spit target (ppedn/ppr-str {:run/id run-id :run/type run-type
                                  :lifecycle/status :running
                                  :run/metadata metadata}))
     target)))

(defn record-coordinator-binding!
  "Bind the durable execution coordinator identity to the in-progress run
   state. An exact retry is idempotent; a changed coordinator work set fails
   before it can be registered or executed under the same canonical root."
  [run-root run-id coordinator-run-id execution-plan-root chunk-set-root]
  (let [target (io/file (str run-root) paths/run-state)
        state (edn/read-string (slurp target))
        identity {:benchmark/coordinator-run-id coordinator-run-id
                  :benchmark/execution-plan-root execution-plan-root
                  :benchmark/chunk-set-root chunk-set-root}
        metadata (:run/metadata state)
        old (select-keys metadata (keys identity))]
    (when-not (and (string? coordinator-run-id) (seq coordinator-run-id)
                   (every? #(and (string? %) (re-matches #"sha256:[0-9a-f]{64}" %))
                           [execution-plan-root chunk-set-root]))
      (throw (ex-info "Coordinator run binding requires a stable ID and rooted frozen work"
                      {:reason :invalid-run-root-coordinator-binding
                       :identity identity})))
    (when-not (and (= :benchmark (:run/type state))
                   (= run-id (:run/id state))
                   (= :running (:lifecycle/status state)))
      (throw (ex-info "Cannot bind coordinator to a different or terminal run root"
                      {:reason :run-root-coordinator-identity-mismatch
                       :run/id run-id :run/state state})))
    (when (and (seq old) (not= identity old))
      (throw (ex-info "Coordinator run ID or frozen work set differs from this run root"
                      {:reason :run-root-coordinator-identity-mismatch
                       :expected old :actual identity})))
    (let [updated (assoc state :run/metadata (merge metadata identity))]
      (atomic-file/write-text! target (str (ppedn/ppr-str updated) "\n"))
      updated)))

(defn complete! [run-root completion]
  (let [root (io/file (str run-root))]
    (atomic-json! (io/file root paths/completion) completion)
    (.delete (io/file root paths/run-state))
    completion))

(defn mark-quiescence-unknown!
  "Mark the run root as :incomplete with :quiescence-unknown status.
   Called when worker threads do not terminate within the quiescence
   timeout, so the root must NOT be released for immediate reuse —
   the lock is retained to prevent a competing invocation from
   racing detached workers that may still be writing."
  [run-root run-id run-type context]
  (let [root (io/file (str run-root))
        target (io/file root paths/run-state)]
    (.mkdirs root)
    (spit target (ppedn/ppr-str {:run/id run-id
                                 :run/type run-type
                                 :lifecycle/status :quiescence-unknown
                                 :quiescence/context context}))
    target))
