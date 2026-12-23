;; Adapted from PRF Notebooks' host-load-check at
;; https://github.com/protocol-robustness/prf-notebooks/blob/66e319399437f2443939e71835a66e7199ed1b67/src/prf/notebooks/host_load_check.clj
;; The pinned notebook ref no longer carries that namespace. This framework
;; adapter uses data/notebooks.edn as the declared runnable set; its separate
;; load-set manifest is stale relative to that registry.
(ns resolver-sim.notebook-support.host-load-check
  "Verify every notebook namespace loads.

   Each notebook is loaded in its OWN isolated JVM, with a per-notebook timeout.
   Each notebook loads in a fresh JVM, with a bounded pool of four subprocesses.
   Isolation avoids accumulated namespace state; per-notebook deadlines and an
   incrementally persisted report make slow or interrupted runs diagnosable.

   Exit code is 0 when every notebook loads, 1 otherwise."
  (:require [clojure.java.io :as io]
            [clojure.data.json :as json]
            [clojure.edn :as edn]
            [clojure.java.shell :as shell]
            [clojure.set :as set]
            [clojure.string :as str])
  (:import [java.nio.file Paths]
           [java.util.concurrent Callable Executors LinkedBlockingQueue TimeUnit]))

(def ^:private notebook-resource (io/resource "notebooks/index.clj"))
(def ^:private package-root
  (when notebook-resource
    (.getParent (.getParent (Paths/get (.toURI notebook-resource))))))
(def notebooks-dir
  (when package-root (.toFile (.resolve package-root "notebooks"))))
(def expected-files-path
  (when package-root
    (.toFile (.resolve ^java.nio.file.Path package-root "data/notebooks.edn"))))
(def ^:private validation-report-name
  (str (System/currentTimeMillis) "-" (.pid (java.lang.ProcessHandle/current)) ".json"))
(def ^:private max-parallel-notebooks 4)
(def ^:private active-processes (atom #{}))
(def ^:const max-child-output-chars 1048576)

(def ^:const per-notebook-timeout-seconds
  "Maximum seconds to wait for a single notebook's subprocess.
   Keep this bounded so the repository-wide gate cannot spend tens of minutes
   waiting on a hung notebook load. Some simulation notebooks perform several
   deterministic batches during namespace evaluation, so allow them to finish
   under the four-process validation pool."
  600)

(def ^:const classpath-alias
  "Alias used to launch notebooks with PRF adapters and concepts, without Sew runtime dependencies."
  "-M:notebooks:with-concepts:prf-notebook-runtime")

(defn read-ns-form [^java.io.File f]
  (with-open [rdr (io/reader f)]
    (some (fn [line]
            (when-let [m (re-find #"\(ns\s+(\S+)" line)]
              (symbol (last m))))
          (line-seq rdr))))

(defn- namespace-form [^java.io.File file]
  (with-open [reader (java.io.PushbackReader. (io/reader file))]
    (binding [*read-eval* false]
      (loop []
        (let [form (read {:eof ::eof} reader)]
          (cond
            (= ::eof form) nil
            (and (seq? form) (= 'ns (first form))) form
            :else (recur)))))))

(defn- library-available?
  "True when `library` is already loaded or its source is on the classpath."
  [library]
  (let [path (-> (str library) (str/replace "-" "_") (str/replace "." "/"))]
    (boolean (or (find-ns library)
                 (io/resource (str path ".clj"))
                 (io/resource (str path ".cljc"))))))

(defn- unavailable-required-libraries
  "Libraries the notebook requires that the current classpath cannot supply."
  [^java.io.File file]
  (let [ns-form (namespace-form file)]
    (vec (for [clause (drop 2 ns-form)
               :when (and (seq? clause) (= :require (first clause)))
               libspec (rest clause)
               :let [library (if (vector? libspec) (first libspec) libspec)]
               :when (and (symbol? library) (not (library-available? library)))]
           library))))

(defn notebook-files []
  (let [registry (edn/read-string (slurp expected-files-path))
        entries (:notebooks registry)
        paths (mapv :path entries)]
    (when-not (= "notebooks.v1" (:schema-version registry))
      (throw (ex-info "unsupported notebook registry schema"
                      {:schema-version (:schema-version registry)})))
    (when-not (and (vector? entries)
                   (every? #(and (map? %) (string? (:path %))) entries)
                   (= (count paths) (count (distinct paths)))
                   (every? #(and (str/starts-with? % "notebooks/")
                                 (str/ends-with? % ".clj")
                                 (not (str/includes? % "/../")))
                           paths))
      (throw (ex-info "invalid notebook source registry" {})))
    (->> paths
         (map #(.toFile (.resolve ^java.nio.file.Path package-root ^String %)))
         (filter #(.isFile %))
         sort)))

(defn- expected-notebook-files []
  (set (map :path (:notebooks (edn/read-string (slurp expected-files-path))))))

(defn notebook-inventory-differences [files]
  (let [expected (expected-notebook-files)
        actual (set (map #(str (.relativize package-root (.toPath ^java.io.File %)))
                         files))]
    {:missing (vec (sort (set/difference expected actual)))
     :unexpected (vec (sort (set/difference actual expected)))}))

(defn report-file []
  (let [dir (io/file "target/notebook-validation")]
    (.mkdirs dir)
    (io/file dir validation-report-name)))

(defn result-status [result]
  (cond
    (:running? result) "running"
    (:skipped? result) "skipped"
    (nil? result) "pending"
    (:ok? result) "passed"
    (= :timeout (:exit result)) "timed-out"
    :else "failed"))

(defn- source-revision []
  (try
    (let [{:keys [exit out]} (shell/sh "jj" "log" "-r" "@" "--no-graph" "-T" "commit_id")]
      (when (zero? exit) (str/trim out)))
    (catch Throwable _ nil)))

(defn- persist-progress! [entries results started-at inventory]
  (let [rows (mapv (fn [entry result]
                     {:file (:path entry)
                      :namespace (some-> (:namespace entry) str)
                      :status (result-status result)
                      :skip-reason (:skip-reason entry)
                      :exit (some-> result :exit str)
                      :output (some-> result :output)})
                   entries results)
        failures (count (filter #(contains? #{"failed" "timed-out"} (:status %)) rows))
        report {:schema "prf.notebook-validation-report.v1"
                :status (if (and (zero? failures)
                                 (empty? (:missing inventory))
                                 (empty? (:unexpected inventory)))
                          "running" "failed")
                :startedAt started-at
                :updatedAt (str (java.time.Instant/now))
                :sourceRevision (source-revision)
                :expectedCount (count (expected-notebook-files))
                :discoveredCount (count entries)
                :perNotebookTimeoutSeconds per-notebook-timeout-seconds
                :missing (:missing inventory)
                :unexpected (:unexpected inventory)
                :passed (count (filter #(= "passed" (:status %)) rows))
                :skipped (count (filter #(= "skipped" (:status %)) rows))
                :failed failures
                :namespaces rows}]
    (spit (report-file) (str (json/write-str report) "\n"))
    report))

(defn- read-all
  "Read a stream to a string in a background thread (so a noisy subprocess
   cannot block on a full pipe buffer). Returns a string."
  [^java.io.InputStream is]
  (let [sb (StringBuilder.)
        truncated? (atom false)
        t (Thread. (fn []
                     (with-open [r (io/reader is)]
                       (loop []
                         (when-let [line (.readLine r)]
                           (let [available (- max-child-output-chars (.length sb))
                                 addition (str line "\n")]
                             (when (pos? available)
                               (.append sb (subs addition 0 (min available (count addition)))))
                             (when (> (count addition) available)
                               (reset! truncated? true)))
                           (recur))))))]
    (.start t)
    {:string-builder sb :thread t :truncated? truncated?}))

(defn- destroy-process-tree! [^Process proc]
  (let [descendants (.descendants (.toHandle proc))
        children (with-open [stream descendants]
                   (doall (iterator-seq (.iterator stream))))]
    (doseq [^java.lang.ProcessHandle child (reverse children)]
      (.destroyForcibly child)))
  (.destroyForcibly proc)
  (.waitFor proc 5 java.util.concurrent.TimeUnit/SECONDS)
  nil)

(defn load-notebook-isolated
  "Require a notebook namespace in a fresh JVM, with a timeout.

   Returns {:ok? bool :exit int-or-:timeout :output string}."
  [ns-sym]
  (let [cmd ["clojure" classpath-alias "-e" (str "(require '" ns-sym ")")]
        pb (doto (ProcessBuilder. ^java.util.List cmd)
             (.redirectErrorStream true))
        proc (.start pb)
        _tracked (swap! active-processes conj proc)
        {:keys [string-builder thread truncated?]} (read-all (.getInputStream proc))
        exited? (.waitFor proc (long per-notebook-timeout-seconds)
                          java.util.concurrent.TimeUnit/SECONDS)
        output (fn [] (str string-builder
                           (when @truncated? "\n[output truncated at 1 MiB]\n")))]
    (try
      (if exited?
        (let [exit (.exitValue proc)]
          (.join thread 5000)
          {:ok? (zero? exit) :exit exit :output (output)})
        (do (destroy-process-tree! proc)
            (.join thread 5000)
            {:ok? false :exit :timeout :output (output)}))
      (finally (swap! active-processes disj proc)))))

(defn load-notebook [ns-sym]
  (let [{:keys [ok? exit output] :as result} (load-notebook-isolated ns-sym)]
    (if ok?
      (do (println "  ✓" ns-sym) result)
      (do (println "  ✗" ns-sym)
          (println "    exit:" (pr-str exit))
          (let [last-lines (->> output str/split-lines
                                (take-last 6)
                                (map #(str "      " %)))]
            (doseq [l last-lines] (println l)))
          result))))

(defn- run-notebook-loads! [entries results started-at inventory]
  (let [executor (Executors/newFixedThreadPool (int max-parallel-notebooks))
        events (LinkedBlockingQueue.)]
    (doseq [[index entry] (map-indexed vector entries)]
      (.submit executor
               ^Callable
               (reify Callable
                 (call [_]
                   (.put events {:event :started :index index})
                   (let [result (cond
                                  (:skip-reason entry)
                                  {:ok? true :skipped? true :exit 0
                                   :output (:skip-reason entry)}

                                  (:namespace entry)
                                  (try (load-notebook-isolated (:namespace entry))
                                       (catch Throwable error
                                         {:ok? false :exit :runner-error
                                          :output (str "runner error: " (.getMessage error))}))

                                  :else
                                  {:ok? false :exit :missing-ns
                                   :output "No ns form found"})]
                     (.put events {:event :completed :index index :result result})
                     result)))))
    (try
      (loop [completed 0]
        (when (< completed (count entries))
          (let [{:keys [event index result]} (.take events)]
            (if (= event :started)
              (do (swap! results assoc index {:running? true})
                  (persist-progress! entries @results started-at inventory)
                  (recur completed))
              (let [entry (nth entries index)
                    ns-sym (:namespace entry)
                    status (result-status result)]
                (println (format "  [%d/%d] %s %s" (inc completed) (count entries)
                                 (str/upper-case status) ns-sym))
                (when (and (not (:ok? result)) (not (:skipped? result)))
                  (println "    exit:" (pr-str (:exit result)))
                  (doseq [line (take-last 6 (str/split-lines (:output result)))]
                    (println "    " line)))
                (when (:skipped? result)
                  (println "    " (:output result)))
                (swap! results assoc index result)
                (persist-progress! entries @results started-at inventory)
                (recur (inc completed)))))))
      (finally
        (.shutdownNow executor)
        (.awaitTermination executor 5 TimeUnit/SECONDS)))))

(defn -main [& _args]
  (let [files (notebook-files)
        inventory (notebook-inventory-differences files)
        entries (mapv (fn [file]
                        (let [missing (unavailable-required-libraries file)
                              skip-reason (when (seq missing)
                                            (str "Requires namespaces not on this classpath ("
                                                 (str/join ", " missing)
                                                 "); omitted from host-independent notebook loading"))]
                          {:path (str (.relativize package-root (.toPath file)))
                           :file file
                           :namespace (read-ns-form file)
                           :skip-reason skip-reason}))
                      files)
        start (str (java.time.Instant/now))
        results (atom (vec (repeat (count entries) nil)))
        finished? (atom false)
        shutdown-hook (Thread.
                       (fn []
                         (when-not @finished?
                           (doseq [^Process process @active-processes]
                             (destroy-process-tree! process))
                           (let [report (persist-progress! entries @results start inventory)
                                 unfinished (->> (:namespaces report)
                                                 (filter #(contains? #{"pending" "running"} (:status %)))
                                                 (mapv #(select-keys % [:file :namespace :status])))]
                             (spit (report-file)
                                   (str (json/write-str (assoc report :status "interrupted"
                                                               :unfinishedNamespaces unfinished
                                                               :interruptedAt (str (java.time.Instant/now))))
                                        "\n"))))))
        hook-registered (.addShutdownHook (Runtime/getRuntime) shutdown-hook)
        progress-init (persist-progress! entries @results start inventory)
        inventory-warning (when (or (seq (:missing inventory)) (seq (:unexpected inventory)))
                            (println "Notebook inventory mismatch:" (pr-str inventory)))
        _ (when-not inventory-warning
            (println "PRF-only notebook load; Sew-dependent notebook namespaces will be skipped."))
        _ (run-notebook-loads! entries results start inventory)
        rows @results
        skipped (count (filter :skipped? rows))
        failed (+ (count (filter #(not (:ok? %)) rows))
                  (count (:missing inventory))
                  (count (:unexpected inventory)))
        total (+ (count entries) (count (:missing inventory)) (count (:unexpected inventory)))
        passed (- total failed skipped)
        report (persist-progress! entries rows start inventory)]
    (spit (report-file)
          (str (json/write-str (assoc report :status (if (zero? failed) "passed" "failed")
                                      :finishedAt (str (java.time.Instant/now))
                                      :failed failed :passed passed :skipped skipped
                                      :attempted (- total skipped)))
               "\n"))
    (println)
    (println "─── Notebook Load Summary ───")
    (println (str "  Passed: " passed "/" total))
    (println (str "  Skipped (Sew-dependent): " skipped))
    (when (pos? failed)
      (println (str "  Failed/timeouts or inventory errors: " failed)))
    (println (str "  Report: " (.getPath (report-file))))
    (println)
    (reset! finished? true)
    (System/exit (if (pos? failed) 1 0))))
