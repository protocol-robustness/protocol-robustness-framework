(ns resolver-sim.research.result-store
  "Atomic content-addressed storage for completed research cells.

   This is deliberately a research-local store abstraction. It preserves every
   valid result by its content root and never overwrites a cell binding. The
   default store is in-memory; filesystem-store retains immutable local results."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.research.execution-cell-runner :as runner])
  (:import [java.io RandomAccessFile]
           [java.nio.file Files StandardCopyOption]
           [java.util UUID]
           [java.util.concurrent ConcurrentHashMap]))

(def ^:const store-format "research-result-store.v1")
(def ^:const snapshot-format "research-result-store-snapshot.v1")

(defrecord ResultStore [state directory authority])

(def ^:private process-locks (ConcurrentHashMap.))

(defn new-store []
  (->ResultStore (atom {:result-store/format store-format
                        :by-result-root {}
                        :by-cell-root {}
                        :conflicts {}}) nil (atom nil)))

(defn- process-lock [directory]
  (let [key (.getCanonicalPath (io/file directory))]
    (.computeIfAbsent process-locks key
                      (reify java.util.function.Function
                        (apply [_ _] (Object.))))))

(defn- with-directory-lock [directory f]
  (.mkdirs (io/file directory))
  (locking (process-lock directory)
    (with-open [file (RandomAccessFile. (io/file directory ".result-store-authority.lock") "rw")
                channel (.getChannel file)
                lock (.lock channel)]
      (f))))

(defn- authority-file [directory]
  (io/file directory ".result-store-authority.edn"))

(defn- read-authority [directory]
  (let [file (authority-file directory)]
    (when (.isFile file)
      (edn/read-string (slurp file)))))

(defn- write-authority! [directory authority]
  (let [target (authority-file directory)
        temp (io/file directory (str ".authority.tmp-" (UUID/randomUUID)))]
    (spit temp (pr-str authority))
    (try
      (Files/move (.toPath temp) (.toPath target)
                  (into-array java.nio.file.CopyOption
                              [StandardCopyOption/ATOMIC_MOVE StandardCopyOption/REPLACE_EXISTING]))
      (catch java.nio.file.AtomicMoveNotSupportedException _
        (Files/move (.toPath temp) (.toPath target)
                    (into-array java.nio.file.CopyOption [StandardCopyOption/REPLACE_EXISTING])))
      (finally (Files/deleteIfExists (.toPath temp))))))

(defn claim-authority!
  "Claim or confirm the persisted result-store authority.

   A strictly newer generation advances the fence. A stale generation, or a
   different fence at the same generation, is rejected. All accepted result
   writes recheck this binding under the same cross-process file lock."
  [store {:keys [generation fence-root]}]
  (when-not (and (:directory store)
                 (integer? generation) (not (neg? generation))
                 (hash-ref/valid-sha256-ref? fence-root))
    (throw (ex-info "A filesystem result store requires a valid generation and fence root"
                    {:reason :invalid-result-store-authority})))
  (let [next-authority {:checkpoint/generation generation
                        :checkpoint/fence-root fence-root}]
    (with-directory-lock
      (:directory store)
      (fn []
        (let [current (read-authority (:directory store))]
          (when (and current
                     (not (and (map? current)
                               (integer? (:checkpoint/generation current))
                               (not (neg? (:checkpoint/generation current)))
                               (hash-ref/valid-sha256-ref?
                                (:checkpoint/fence-root current)))))
            (throw (ex-info "Persisted result-store authority is invalid"
                            {:reason :invalid-persisted-execution-authority})))
          (when (and current
                     (or (< generation (:checkpoint/generation current))
                         (and (= generation (:checkpoint/generation current))
                              (not= fence-root (:checkpoint/fence-root current)))))
            (throw (ex-info "Result-store authority is stale or conflicts with the current fence"
                            {:reason (if (< generation (:checkpoint/generation current))
                                       :stale-execution-generation
                                       :fence-root-conflict)
                             :current current
                             :requested next-authority})))
          (when (or (nil? current)
                    (> generation (:checkpoint/generation current)))
            (write-authority! (:directory store) next-authority))
          (reset! (:authority store) next-authority)
          {:authority/status (if (= current next-authority) :confirmed :advanced)
           :authority next-authority})))))

(defn with-claimed-authority
  "Run `f` while holding the existing authority lock and only if this exact
   local generation and fence remain current."
  [store {:keys [generation fence-root]} f]
  (when-not (and (:directory store) (fn? f))
    (throw (ex-info "A filesystem result store and guarded operation are required"
                    {:reason :filesystem-result-store-required})))
  (with-directory-lock
    (:directory store)
    (fn []
      (let [current (read-authority (:directory store))]
        (when-not (= current {:checkpoint/generation generation
                              :checkpoint/fence-root fence-root})
          (throw (ex-info "Execution authority changed before guarded persistence"
                          {:reason :stale-execution-generation
                           :current current
                           :requested {:checkpoint/generation generation
                                       :checkpoint/fence-root fence-root}})))
        (f)))))

(defn claim-next-authority!
  "Issue the next local recovery fence under the filesystem store lock.

   This provides a durable local authority sequence for research recovery. It
   is not a distributed coordinator lease and must not be used to represent one.
   `minimum-generation` lets a checkpoint consumer require an authority strictly
   newer than an imported or restored checkpoint even if the local fence record
   is absent."
  ([store] (claim-next-authority! store 0))
  ([store minimum-generation]
   (when-not (:directory store)
     (throw (ex-info "Only a filesystem result store can issue durable authority"
                     {:reason :filesystem-result-store-required})))
   (when-not (and (integer? minimum-generation) (not (neg? minimum-generation)))
     (throw (ex-info "Minimum execution generation must be nonnegative"
                     {:reason :invalid-minimum-execution-generation
                      :generation minimum-generation})))
   (with-directory-lock
     (:directory store)
     (fn []
       (let [current (read-authority (:directory store))
             _ (when (and current
                          (not (and (map? current)
                                    (integer? (:checkpoint/generation current))
                                    (not (neg? (:checkpoint/generation current)))
                                    (hash-ref/valid-sha256-ref?
                                     (:checkpoint/fence-root current)))))
                 (throw (ex-info "Persisted result-store authority is invalid"
                                 {:reason :invalid-persisted-execution-authority})))
             generation (max minimum-generation
                             (inc (or (:checkpoint/generation current) -1)))
             fence-root (hash-ref/sha256-ref
                         (hc/domain-hash :research-result-store-local-fence-v1
                                         {:checkpoint/generation generation
                                          :fence/nonce (str (UUID/randomUUID))}))
             authority {:checkpoint/generation generation
                        :checkpoint/fence-root fence-root}]
         (write-authority! (:directory store) authority)
         (reset! (:authority store) authority)
         {:authority/status :advanced :authority authority})))))

(defn- result-file [directory result-root]
  (let [hex (when (hash-ref/valid-sha256-ref? result-root)
              (subs result-root (count "sha256:")))]
    (when hex (io/file directory hex "result.edn"))))

(defn filesystem-store
  "Open a local immutable result store. Existing artifacts are revalidated on
   every normal open; invalid files are rejected rather than used as recovery
   state. Snapshot verification can skip the directory scan and load only the
   content roots named by its retained inventory."
  ([directory] (filesystem-store directory {:load-results? true}))
  ([directory {:keys [load-results?] :or {load-results? true}}]
   (let [directory (io/file directory)
         store (->ResultStore (atom {:result-store/format store-format
                                     :by-result-root {}
                                     :by-cell-root {}
                                     :conflicts {}}) directory (atom nil))]
     (.mkdirs directory)
     (when load-results?
       (doseq [file (file-seq directory)
               :when (and (.isFile file) (= "result.edn" (.getName file)))]
         (let [result (edn/read-string (slurp file))]
           (when-not (:valid? (runner/validate-result result))
             (throw (ex-info "Retained research result failed validation"
                             {:file (.getPath file)
                              :validation (runner/validate-result result)})))
           (let [expected (result-file directory (:research-execution-cell-result/root result))]
             (when-not (= (.getCanonicalFile file) (.getCanonicalFile expected))
               (throw (ex-info "Research result is stored under the wrong content root"
                               {:file (.getPath file)}))))
           (swap! (:state store)
                  (fn [state]
                    (let [cell-root (:research-execution-cell/root result)
                          result-root (:research-execution-cell-result/root result)
                          old (get-in state [:by-cell-root cell-root])]
                      (cond-> (assoc-in state [:by-result-root result-root] result)
                        (nil? old) (assoc-in [:by-cell-root cell-root] result)
                        (and old (not= (:research-execution-cell-result/root old) result-root))
                        (update-in [:conflicts cell-root] (fnil conj #{})
                                   (:research-execution-cell-result/root old) result-root))))))))
     store)))

(defn- persist-result! [store result]
  (when-let [directory (:directory store)]
    (let [persist (fn []
                    (let [target (result-file directory (:research-execution-cell-result/root result))
                          parent (.getParentFile target)
                          temp (io/file parent (str ".result.tmp-" (UUID/randomUUID)))
                          payload (pr-str result)]
                      (.mkdirs parent)
                      (spit temp payload)
                      (try
                        (Files/createLink (.toPath target) (.toPath temp))
                        (catch java.nio.file.FileAlreadyExistsException _
                          (when-not (= payload (slurp target))
                            (throw (ex-info "Research result root is bound to different content"
                                            {:result-root (:research-execution-cell-result/root result)}))))
                        (finally (Files/deleteIfExists (.toPath temp))))))]
      ;; Bootstrap writes are allowed only until the first durable fence exists.
      ;; Once authority is established, every writer must claim its exact tuple.
      (with-directory-lock
        directory
        (fn []
          (let [expected @(:authority store)
                current (read-authority directory)]
            (cond
              (and expected (not= expected current))
              (throw (ex-info "Result write rejected by the current execution fence"
                              {:reason :stale-execution-authority
                               :expected expected
                               :current current}))

              (and (nil? expected) current)
              (throw (ex-info "Result write requires a claim of the current execution fence"
                              {:reason :unclaimed-execution-authority
                               :current current}))

              :else (persist))))))))

(defn snapshot [store]
  @(:state store))

(defn frozen-view
  "Return an in-memory view over one atomic result-store state snapshot.

   Reads from this view do not observe later writes to the source store."
  [store]
  (->ResultStore (atom (snapshot store)) nil (atom nil)))

(defn result-by-root [store result-root]
  (get-in (snapshot store) [:by-result-root result-root]))

(defn result-by-cell [store cell-root]
  (get-in (snapshot store) [:by-cell-root cell-root]))

(defn cell-status [store cell-root]
  (let [state (snapshot store)]
    (cond (contains? (:conflicts state) cell-root) :conflicting
          (contains? (:by-cell-root state) cell-root) :complete
          :else :missing)))

(defn put-result!
  "Atomically add a valid completed result.

   `:stored` means the cell had no prior binding, `:duplicate` means the same
   content root was already present, and `:conflict` preserves a second valid
   result root while marking that cell non-reproducible. No branch overwrites
   an existing cell binding."
  [store result]
  (let [validation (runner/validate-result result)]
    (when-not (:valid? validation)
      (throw (ex-info "Cannot store an invalid execution cell result" validation)))
    (let [cell-root (:research-execution-cell/root result)
          result-root (:research-execution-cell-result/root result)]
      (persist-result! store result)
      (loop []
        (let [before @(:state store)
              existing (get-in before [:by-cell-root cell-root])
              existing-root (:research-execution-cell-result/root existing)
              status (cond (nil? existing) :stored
                           (= existing-root result-root) :duplicate
                           :else :conflict)
              after (case status
                      :stored (-> before
                                  (assoc-in [:by-result-root result-root] result)
                                  (assoc-in [:by-cell-root cell-root] result))
                      :duplicate before
                      :conflict (-> before
                                    (assoc-in [:by-result-root result-root] result)
                                    (update-in [:conflicts cell-root] (fnil conj #{}) existing-root)
                                    (update-in [:conflicts cell-root] conj result-root)))]
          (if (compare-and-set! (:state store) before after)
            {:store/status status
             :research-execution-cell/root cell-root
             :research-execution-cell-result/root result-root}
            (recur)))))))

(defn missing-cells
  "Return manifest cells that lack a non-conflicting completed result."
  [store execution-manifest]
  (->> (:dispatch/cells execution-manifest)
       (filter #(not= :complete (cell-status store (:research-execution-cell/root %))))
       (sort-by :research-execution-cell/root)
       vec))

(defn conflicts [store]
  (into (sorted-map) (:conflicts (snapshot store))))

(defn snapshot-root [snapshot]
  (hash-ref/sha256-ref
   (hc/domain-hash :research-result-store-snapshot-v1
                   (dissoc snapshot :result-store/snapshot-root))))

(defn valid-snapshot? [snapshot]
  (let [bindings (:result-store/result-bindings snapshot)
        order-key (juxt :research-execution-cell/root
                        :research-execution-cell-result/root)]
    (and (map? snapshot)
         (= #{:artifact/schema :result-store/result-bindings :result-store/snapshot-root}
            (set (keys snapshot)))
         (= snapshot-format (:artifact/schema snapshot))
         (vector? bindings)
         (= bindings (vec (sort-by order-key bindings)))
         (every? #(and (map? %)
                       (= #{:research-execution-cell/root
                            :research-execution-cell-result/root}
                          (set (keys %)))
                       (hash-ref/valid-sha256-ref? (:research-execution-cell/root %))
                       (hash-ref/valid-sha256-ref?
                        (:research-execution-cell-result/root %)))
                 bindings)
         (= (count bindings)
            (count (distinct (map order-key bindings))))
         (= (:result-store/snapshot-root snapshot)
            (try (snapshot-root snapshot) (catch Exception _ nil))))))

(defn build-snapshot [store]
  (let [body {:artifact/schema snapshot-format
              :result-store/result-bindings
              (->> (:by-result-root (snapshot store))
                   vals
                   (map (fn [result]
                          {:research-execution-cell/root
                           (:research-execution-cell/root result)
                           :research-execution-cell-result/root
                           (:research-execution-cell-result/root result)}))
                   (sort-by (juxt :research-execution-cell/root
                                  :research-execution-cell-result/root))
                   vec)}]
    (assoc body :result-store/snapshot-root (snapshot-root body))))

(defn persist-snapshot!
  "Persist an immutable inventory of the result roots present at one boundary."
  [store snapshot]
  (when-not (and (:directory store) (valid-snapshot? snapshot))
    (throw (ex-info "Cannot persist an invalid result-store snapshot"
                    {:reason :invalid-result-store-snapshot})))
  (let [hex (subs (:result-store/snapshot-root snapshot) (count "sha256:"))
        dir (io/file (:directory store) "snapshots" hex)
        target (io/file dir "inventory.edn")
        temp (io/file dir (str ".inventory.tmp-" (UUID/randomUUID)))
        payload (pr-str snapshot)]
    (.mkdirs dir)
    (spit temp payload)
    (try
      (Files/createLink (.toPath target) (.toPath temp))
      (catch java.nio.file.FileAlreadyExistsException _
        (when-not (= payload (slurp target))
          (throw (ex-info "Result-store snapshot root is bound to different content"
                          {:snapshot/root (:result-store/snapshot-root snapshot)}))))
      (finally (Files/deleteIfExists (.toPath temp))))
    {:result-store/snapshot-ref (str "snapshots/" hex "/inventory.edn")
     :result-store/snapshot-root (:result-store/snapshot-root snapshot)}))

(defn load-snapshot [directory snapshot-root-ref]
  (let [hex (when (hash-ref/valid-sha256-ref? snapshot-root-ref)
              (subs snapshot-root-ref (count "sha256:")))
        file (when hex (io/file directory "snapshots" hex "inventory.edn"))]
    (when-not (and file (.isFile file))
      (throw (ex-info "Result-store snapshot is unavailable"
                      {:snapshot/root snapshot-root-ref})))
    (let [snapshot (edn/read-string (slurp file))]
      (when-not (and (valid-snapshot? snapshot)
                     (= snapshot-root-ref (:result-store/snapshot-root snapshot)))
        (throw (ex-info "Retained result-store snapshot failed validation"
                        {:snapshot/root snapshot-root-ref})))
      (let [expected (io/file directory "snapshots"
                              (subs (:result-store/snapshot-root snapshot) (count "sha256:"))
                              "inventory.edn")]
        (when-not (= (.getCanonicalFile file) (.getCanonicalFile expected))
          (throw (ex-info "Retained result-store snapshot is stored under the wrong root"
                          {:snapshot/root snapshot-root-ref}))))
      snapshot)))

(defn store-from-snapshot
  "Rebuild an in-memory result view from one immutable inventory snapshot.

   Every referenced result artifact is reloaded and independently validated;
   later result-store additions are excluded from this view."
  [directory snapshot-root-ref]
  (let [snapshot (load-snapshot directory snapshot-root-ref)
        store (new-store)]
    (doseq [binding (:result-store/result-bindings snapshot)]
      (let [cell-root (:research-execution-cell/root binding)
            result-root (:research-execution-cell-result/root binding)
            file (result-file directory result-root)
            result (when (and file (.isFile file)) (edn/read-string (slurp file)))]
        (when-not (and result
                       (:valid? (runner/validate-result result))
                       (= result-root (:research-execution-cell-result/root result))
                       (= cell-root (:research-execution-cell/root result)))
          (throw (ex-info "Snapshot result artifact is unavailable or invalid"
                          {:snapshot/root snapshot-root-ref
                           :cell/root cell-root
                           :result/root result-root})))
        (put-result! store result)))
    store))
