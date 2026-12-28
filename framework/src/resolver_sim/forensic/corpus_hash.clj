(ns resolver-sim.forensic.corpus-hash
  "Scenario corpus hashing.
   Given a suite keyword, resolves all scenario file paths and produces
   a corpus root hash.  Used by bb hash:corpus and pre-run commitment."
  (:import [java.security MessageDigest]))

(defn- sha256-file
  "Compute SHA-256 hex of a file's content."
  [path]
  (let [f (java.io.File. path)]
    (when (.isFile f)
      (let [digest (MessageDigest/getInstance "SHA-256")]
        (.update digest (java.nio.file.Files/readAllBytes (.toPath f)))
        (apply str (map #(format "%02x" (bit-and % 0xff)) (.digest digest)))))))

(defn- resolve-suite-paths
  "Resolve scenario file paths for a suite keyword against an explicit registry
   map (nil selects the generic registry)."
  [registry suite-key]
  (try
    (let [suite-paths (requiring-resolve 'resolver-sim.scenario.suites/suite-paths)
          compose (requiring-resolve 'resolver-sim.scenario.suites/compose-suite-registry)
          paths (suite-paths (or registry (compose {})) suite-key)]
      (when (seq paths) (mapv str paths)))
    (catch Exception _ nil)))

(defn corpus-hash
  "Compute the scenario corpus hash for a suite keyword or file path list.
   The optional registry is an explicit suite registry map supplied by the
   application; the one-argument form reads the generic registry.
   Returns {:corpus/suite-key, :corpus/scenario-count, :corpus/scenarios, :corpus/root-hash}."
  ([suite-key-or-paths] (corpus-hash nil suite-key-or-paths))
  ([registry suite-key-or-paths]
   (let [paths (if (keyword? suite-key-or-paths)
                 (resolve-suite-paths registry suite-key-or-paths)
                 suite-key-or-paths)
         _ (when-not (seq paths)
             (throw (ex-info "No scenarios resolved" {:input suite-key-or-paths})))
         scenarios (mapv (fn [p]
                           (let [f (java.io.File. p)]
                             {:path (.getPath f)
                              :name (.getName f)
                              :size (.length f)
                              :sha256 (sha256-file (.getPath f))}))
                         (take 2000 paths))
         root-str (pr-str (sort-by :name scenarios))
         root-hash (let [digest (MessageDigest/getInstance "SHA-256")]
                     (.update digest (.getBytes root-str "UTF-8"))
                     (apply str (map #(format "%02x" (bit-and % 0xff)) (.digest digest))))]
     {:corpus/suite-key suite-key-or-paths
      :corpus/scenario-count (count scenarios)
      :corpus/scenarios scenarios
      :corpus/root-hash root-hash})))

(defn- hash-corpus*
  [registry suite-key-str]
  (try
    (let [suite-key (keyword suite-key-str)
          result (corpus-hash registry suite-key)]
      (println (pr-str (dissoc result :corpus/scenarios)))  ; omit detailed list
      0)
    (catch Exception e
      (println "ERROR:" (.getMessage e))
      1)))

(defn hash-corpus
  "CLI entry point: print corpus hash for a suite keyword.  Returns exit code.
   The optional registry is an explicit suite registry map supplied by the
   application; the one-argument form reads the generic registry."
  ([suite-key-str] (hash-corpus nil suite-key-str))
  ([registry suite-key-str]
   (hash-corpus* registry suite-key-str)))
