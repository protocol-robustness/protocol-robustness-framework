(ns resolver-sim.benchmark.distributed.postgres-coordination-test
  "PostgreSQL integration coverage for immutable chunks and benchmark recovery."
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is use-fixtures]]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [next.jdbc :as jdbc]
            [resolver-sim.benchmark.distributed.coordination :as coord]
            [resolver-sim.benchmark.distributed.execution-checkpoint :as checkpoint]
            [resolver-sim.benchmark.distributed.result-store :as result-store]
            [resolver-sim.benchmark.verify :as benchmark-verify]
            [resolver-sim.db.migrate :as migrate]
            [resolver-sim.db.pool :as pool]))

(def ^:dynamic *ds* nil)
(def ^:private url "jdbc:postgresql://localhost:5433/postgres?user=postgres&password=postgres")
(defn- db-url [] (or (System/getenv "DATABASE_URL") url))
(defn- root [ch]
  (let [digit (format "%x" (mod (int (first ch)) 16))]
    (str "sha256:" (apply str (repeat 64 digit)))))
(defn- run [] {:run-id "distributed-test-run"
               :run-plan-root (root "a") :execution-plan-root (root "b")
               :chunks [{:chunk-id "chunk-0001" :expected-input-root (root "c")
                         :expected-work-root (root "d")}
                        {:chunk-id "chunk-0002" :expected-input-root (root "e")
                         :expected-work-root (root "f")}]})
(defn- completion
  ([lease result] (completion lease result :sensitivity/public))
  ([lease result sensitivity-level]
   {:run-id (:run-id lease) :execution-plan-root (:execution-plan-root lease)
    :chunk-id (:chunk-id lease) :expected-input-root (:expected-input-root lease)
    :expected-work-root (:expected-work-root lease)
    :worker-id (:worker-id lease) :fence (:fence lease)
    :result-root (root result) :result-manifest-root (root "m")
    :result-ref (str result "/detached-result.edn")
    :sensitivity-root (root "s") :sensitivity-level sensitivity-level}))

(defn- skip-if-no-db [f]
  (try
    (let [ds (pool/pool (db-url) {})]
      (jdbc/execute-one! ds ["SELECT 1"])
      (.close ds)
      (f))
    (catch Exception e
      (println "PostgreSQL distributed coordination tests skipped (" (.getMessage e) ")"))))

(defn- fixture [f]
  (let [ds (pool/pool (db-url) {})]
    (migrate/migrate! ds)
    (binding [*ds* ds]
      (try (f)
           (finally
             (jdbc/execute! ds ["DELETE FROM benchmark_execution_run WHERE run_id LIKE ?" "distributed-test-run%"])
             (.close ds))))))

(use-fixtures :once skip-if-no-db)
(use-fixtures :each fixture)

(deftest fixed-registration-is-an-exact-immutable-chunk-set
  (let [registered (coord/register-run! *ds* (run))
        reordered (update (run) :chunks #(vec (reverse %)))]
    (is (= 2 (:chunk-count registered)))
    (is (= registered (coord/register-run! *ds* reordered)))
    (is (thrown? clojure.lang.ExceptionInfo
                 (coord/register-run! *ds*
                                      (update-in (run) [:chunks] conj
                                                 {:chunk-id "chunk-0003"
                                                  :expected-input-root (root "1")
                                                  :expected-work-root (root "2")}))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (coord/register-run! *ds* (assoc (run) :chunks [(first (:chunks (run)))]))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (coord/register-run! *ds*
                                      (assoc (run) :chunks [(first (:chunks (run)))
                                                            (first (:chunks (run)))]))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (coord/register-run! *ds*
                                      (assoc-in (run) [:chunks 1 :expected-work-root] (root "9")))))))

(deftest invalid-roots-are-rejected-at-registration
  (is (thrown? clojure.lang.ExceptionInfo
               (coord/register-run! *ds* (assoc (run) :execution-plan-root "not-a-root"))))
  (is (thrown? clojure.lang.ExceptionInfo
               (coord/register-run! *ds*
                                    (assoc-in (run) [:chunks 0 :expected-input-root] "not-a-root")))))

(deftest fixed-claims-are-fenced-and-completion-is-strictly-bound
  (coord/register-run! *ds* (run))
  (let [first (coord/claim-chunk! *ds* {:run-id "distributed-test-run" :worker-id "worker-a" :lease-ms 60000})
        complete (coord/complete-chunk! *ds* (completion first "r"))
        retry (coord/complete-chunk! *ds* (completion first "r"))
        conflict (coord/complete-chunk! *ds* (completion first "x"))
        input-conflict (coord/complete-chunk! *ds* (assoc (completion first "r")
                                                          :expected-input-root (root "9")))]
    (is (= :leased (:outcome first)))
    (is (= 1 (:fence first)))
    (is (= (root "c") (:expected-input-root first)))
    (is (= :completed (:outcome complete)))
    (is (= :idempotent-completion (:outcome retry)))
    (is (= :completed-result-conflict (:reason conflict)))
    (is (= :expected-input-root-mismatch (:reason input-conflict)))
    (let [resolved (coord/resolve-chunk-completion! *ds* "distributed-test-run" (:chunk-id first))]
      (is (= (:result-root complete) (:result-root resolved)))
      (is (= (root "c") (:expected-input-root resolved))))))

(deftest sensitivity-level-is-required-valid-and-part-of-completion-identity
  (coord/register-run! *ds* (run))
  (let [lease (coord/claim-chunk! *ds* {:run-id "distributed-test-run" :worker-id "worker-a" :lease-ms 60000})]
    (is (thrown? clojure.lang.ExceptionInfo
                 (coord/complete-chunk! *ds* (assoc (completion lease "r") :sensitivity-level nil))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (coord/complete-chunk! *ds* (completion lease "r" :sensitivity/unknown))))
    (is (= :completed (:outcome (coord/complete-chunk! *ds* (completion lease "r")))))
    (is (= :completed-result-conflict
           (:reason (coord/complete-chunk! *ds* (completion lease "r" :sensitivity/internal)))))))

(deftest db-expiry-reclaims-with-a-new-fence-and-rejects-the-stale-worker
  (coord/register-run! *ds* (run))
  (let [first (coord/claim-chunk! *ds* {:run-id "distributed-test-run" :worker-id "worker-a" :lease-ms 1})]
    (jdbc/execute! *ds* ["UPDATE benchmark_execution_chunk
                          SET lease_expires_at = clock_timestamp()
                          WHERE run_id = ? AND chunk_id = ?"
                         "distributed-test-run" (:chunk-id first)])
    (let [replacement (coord/claim-chunk! *ds* {:run-id "distributed-test-run" :worker-id "worker-b" :lease-ms 60000})
          accepted (coord/complete-chunk! *ds* (completion replacement "r"))
          stale (coord/complete-chunk! *ds* (completion first "r"))]
      (is (= (:chunk-id first) (:chunk-id replacement)))
      (is (= 2 (:fence replacement)))
      (is (= :completed (:outcome accepted)))
      (is (= :stale-fence (:reason stale))))))

(deftest terminal-lifecycle-blocks-new-work-and-requires-all-completions
  (coord/register-run! *ds* (run))
  (let [first (coord/claim-chunk! *ds* {:run-id "distributed-test-run" :worker-id "worker-a" :lease-ms 60000})]
    (is (= :incomplete-run (:reason (coord/mark-run-execution-complete! *ds* "distributed-test-run"))))
    (is (= :failed (:outcome (coord/fail-run! *ds* "distributed-test-run"))))
    (is (nil? (coord/claim-chunk! *ds* {:run-id "distributed-test-run" :worker-id "worker-b" :lease-ms 60000})))
    (is (= :run-failed (:reason (coord/complete-chunk! *ds* (completion first "r"))))))
  (coord/register-run! *ds* (assoc (run) :run-id "distributed-test-run-2"))
  (let [a (coord/claim-chunk! *ds* {:run-id "distributed-test-run-2" :worker-id "worker-a" :lease-ms 60000})
        b (coord/claim-chunk! *ds* {:run-id "distributed-test-run-2" :worker-id "worker-b" :lease-ms 60000})]
    (coord/complete-chunk! *ds* (completion a "r"))
    (coord/complete-chunk! *ds* (completion b "t"))
    (is (= :execution-complete (:outcome (coord/mark-run-execution-complete! *ds* "distributed-test-run-2"))))
    (is (nil? (coord/claim-chunk! *ds* {:run-id "distributed-test-run-2" :worker-id "worker-c" :lease-ms 60000})))
    (is (= :idempotent-completion (:outcome (coord/complete-chunk! *ds* (completion a "r")))))))

(deftest result-existence-does-not-constitute-database-completion
  (coord/register-run! *ds* (run))
  (let [lease (coord/claim-chunk! *ds* {:run-id "distributed-test-run" :worker-id "worker-a" :lease-ms 60000})]
    (is (nil? (coord/resolve-chunk-completion! *ds* "distributed-test-run" (:chunk-id lease))))
    (is (= :completed
           (:outcome (coord/complete-chunk! *ds* (completion lease "r")))))))

(deftest coordinator-checkpoint-captures-persists-and-reconstructs-work
  (let [run-id (str "distributed-test-run-checkpoint-" (java.util.UUID/randomUUID))
        directory (.toFile (java.nio.file.Files/createTempDirectory
                            "benchmark-checkpoint-"
                            (make-array java.nio.file.attribute.FileAttribute 0)))
        run-data (assoc (run) :run-id run-id)]
    (try
      (coord/register-run! *ds* run-data)
      (let [first-lease (coord/claim-chunk! *ds* {:run-id run-id :worker-id "worker-a"
                                                  :lease-ms 60000})
            first-completion (coord/complete-chunk! *ds* (completion first-lease "r"))
            captured (checkpoint/capture *ds* run-id)
            persisted (checkpoint/persist-checkpoint! directory captured)
            restored (checkpoint/load-checkpoint directory
                                                 (:benchmark/execution-checkpoint-root persisted))
            reconstructed (checkpoint/recovery-receipt restored)]
        (is (= :completed (:outcome first-completion)))
        (is (:valid? (checkpoint/validate-checkpoint restored)))
        (is (= 1 (count (:recovery/completed-results reconstructed))))
        (is (= 1 (count (:recovery/outstanding-work-roots reconstructed))))
        (let [second-lease (coord/claim-chunk! *ds* {:run-id run-id :worker-id "worker-b"
                                                     :lease-ms 60000})
              second-completion (coord/complete-chunk! *ds* (completion second-lease "t"))
              successor (checkpoint/capture-successor *ds* run-id restored)
              persisted-successor (checkpoint/persist-successor! directory successor)
              lineage (checkpoint/load-lineage
                       directory
                       (get-in persisted-successor
                               [:checkpoint :benchmark/execution-checkpoint-root]))]
          (is (= :completed (:outcome second-completion)))
          (is (= 2 (count lineage)))
          (is (= 2 (count (:recovery/completed-results
                           (checkpoint/recovery-receipt (peek lineage))))))
          (is (empty? (:recovery/outstanding-work-roots
                       (checkpoint/recovery-receipt (peek lineage)))))))
      (finally
        (doseq [file (reverse (file-seq directory))]
          (when (.exists file) (.delete file)))))))

(deftest coordinator-checkpoint-keeps-an-active-lease-outstanding
  (let [run-id (str "distributed-test-run-active-" (java.util.UUID/randomUUID))]
    (coord/register-run! *ds* (assoc (run) :run-id run-id))
    (let [lease (coord/claim-chunk! *ds* {:run-id run-id :worker-id "worker-active"
                                         :lease-ms 60000})
          captured (checkpoint/capture *ds* run-id)
          active-chunk (first (filter #(= (:chunk-id lease) (:chunk/id %))
                                      (:benchmark/chunks captured)))
          receipt (checkpoint/recovery-receipt captured)]
      (is (= :leased (:chunk/status active-chunk)))
      (is (nil? (:chunk/result-root active-chunk)))
      (is (empty? (:recovery/completed-results receipt)))
      (is (= 2 (count (:recovery/outstanding-work-roots receipt))))
      (is (= :dispatching (:benchmark/run-status captured))))))

(deftest postgres-coordinator-rejects-a-live-stale-worker-process
  (let [directory (java.nio.file.Files/createTempDirectory
                   "postgres-stale-worker-process"
                   (make-array java.nio.file.attribute.FileAttribute 0))
        configuration-file (.toFile (.resolve directory "worker-config.edn"))
        summary-file (.toFile (.resolve directory "worker-summary.edn"))
        ready-file (.toFile (.resolve directory "worker-ready"))
        release-file (.toFile (.resolve directory "worker-release"))
        log-file (java.nio.file.Files/createTempFile
                  directory "worker-process-" ".log"
                  (make-array java.nio.file.attribute.FileAttribute 0))
        classpath (str/join java.io.File/pathSeparator
                            (map #(.getAbsolutePath (io/file %))
                                 (str/split (System/getProperty "java.class.path")
                                            (re-pattern java.io.File/pathSeparator))))
        run-id (str "distributed-test-run-cross-process-" (java.util.UUID/randomUUID))
        process* (atom nil)]
    (try
      (coord/register-run! *ds* (assoc (run) :run-id run-id))
      (let [stale-lease (coord/claim-chunk!
                         *ds* {:run-id run-id :worker-id "worker-old-process"
                               :lease-ms 60000})
            command [(str (System/getProperty "java.home") "/bin/java")
                     "-cp" classpath "clojure.main" "-m"
                     "resolver-sim.benchmark.distributed.postgres-stale-worker-process"
                     (.getAbsolutePath configuration-file)
                     (.getAbsolutePath summary-file)
                     (.getAbsolutePath ready-file)
                     (.getAbsolutePath release-file)]]
        (spit configuration-file
              (pr-str {:database-url (db-url)
                       :completion (completion stale-lease "stale-result")}))
        (reset! process*
                (.start (doto (ProcessBuilder. ^java.util.List command)
                          (.directory (io/file (System/getProperty "user.dir")))
                          (.redirectErrorStream true)
                          (.redirectOutput (.toFile log-file)))))
        (let [process @process*
              deadline (+ (System/currentTimeMillis) 90000)]
          (loop []
            (cond
              (.exists ready-file) nil
              (not (.isAlive process))
              (throw (ex-info "Stale worker process exited before submitting"
                              {:exit (.exitValue process)
                               :log (slurp (str log-file))}))
              (> (System/currentTimeMillis) deadline)
              (throw (ex-info "Stale worker process did not become ready"
                              {:log (slurp (str log-file))}))
              :else (do (Thread/sleep 10) (recur))))
          (jdbc/execute! *ds* ["UPDATE benchmark_execution_chunk
                               SET lease_expires_at = clock_timestamp()
                               WHERE run_id = ? AND chunk_id = ?"
                              run-id (:chunk-id stale-lease)])
          (let [replacement (coord/claim-chunk!
                             *ds* {:run-id run-id :worker-id "worker-replacement"
                                   :lease-ms 60000})
                accepted (coord/complete-chunk!
                          *ds* (completion replacement "accepted-result"))]
            (spit release-file "submit")
            (is (.waitFor process 90 java.util.concurrent.TimeUnit/SECONDS)
                (slurp (str log-file)))
            (when-not (.isAlive process)
              (is (= 0 (.exitValue process)) (slurp (str log-file))))
            (let [stale-report (edn/read-string (slurp summary-file))]
              (is (= :completed (:outcome accepted)))
              (is (= 2 (:fence replacement)))
              (is (= :stale-fence (:reason stale-report)))
              (is (= "accepted-result/detached-result.edn"
                     (get-in (coord/resolve-chunk-completion!
                              *ds* run-id (:chunk-id replacement))
                             [:result-ref])))))))
      (finally
        (when-let [process @process*]
          (when (.isAlive process)
            (.destroyForcibly process)
            (.waitFor process 10 java.util.concurrent.TimeUnit/SECONDS)))
        (doseq [file (reverse (file-seq (.toFile directory)))]
          (.delete file))))))

(defn- run-runner-child! [directory configuration]
  (let [configuration-file (java.nio.file.Files/createTempFile
                            directory "benchmark-recovery-configuration-" ".edn"
                            (make-array java.nio.file.attribute.FileAttribute 0))
        summary-file (java.nio.file.Files/createTempFile
                      directory "benchmark-recovery-summary-" ".edn"
                      (make-array java.nio.file.attribute.FileAttribute 0))
        log-file (java.nio.file.Files/createTempFile
                  directory "benchmark-recovery-process-" ".log"
                  (make-array java.nio.file.attribute.FileAttribute 0))
        classpath (str/join
                   java.io.File/pathSeparator
                   (map #(.getAbsolutePath (io/file %))
                        (str/split (System/getProperty "java.class.path")
                                   (re-pattern java.io.File/pathSeparator))))
        command [(str (System/getProperty "java.home") "/bin/java")
                 "-cp" classpath "clojure.main" "-m"
                 "resolver-sim.benchmark.distributed.postgres-runner-recovery-process"
                 (.toString configuration-file) (.toString summary-file)]
        _ (spit (.toFile configuration-file) (pr-str configuration))
        process (.start (doto (ProcessBuilder. ^java.util.List command)
                          (.directory (io/file (System/getProperty "user.dir")))
                          (.redirectErrorStream true)
                          (.redirectOutput (.toFile log-file))))]
    (try
      (let [deadline (+ (System/currentTimeMillis) 180000)
            read-summary (fn []
                           (try
                             (when (pos? (.length (.toFile summary-file)))
                               (edn/read-string (slurp (.toFile summary-file))))
                             (catch Exception _ nil)))
            summary
            (loop []
              (let [summary (read-summary)]
                (cond
                  summary
                  (do
                    ;; The driver writes its closed summary after all run work
                    ;; is complete. Stop only a JVM that remains alive after
                    ;; publishing that result (for example, idle agent pools).
                    (when (.isAlive process)
                      (.destroyForcibly process)
                      (.waitFor process 10 java.util.concurrent.TimeUnit/SECONDS))
                    summary)

                  (not (.isAlive process)) nil

                  (> (System/currentTimeMillis) deadline)
                  (throw (ex-info "PostgreSQL benchmark recovery child JVM timed out"
                                  {:log (slurp (.toFile log-file))}))

                  :else
                  (do (Thread/sleep 50) (recur)))))
            process-exit (when-not (.isAlive process) (.exitValue process))]
        {:exit (if summary
                 (if (:error/message summary) 1 0)
                 process-exit)
         :summary summary
         :log (slurp (.toFile log-file))})
      (finally
        (when (.isAlive process)
          (.destroyForcibly process)
          (.waitFor process 10 java.util.concurrent.TimeUnit/SECONDS))
        (java.nio.file.Files/deleteIfExists configuration-file)
        (java.nio.file.Files/deleteIfExists summary-file)
        (java.nio.file.Files/deleteIfExists log-file)))))

(defn- delete-tree! [file]
  (when (.exists file)
    (doseq [entry (reverse (file-seq file))]
      (.delete entry))))

(defn- published-files [directory]
  (into (sorted-map)
        (for [file (file-seq directory)
              :when (and (.isFile file)
                         (not= "benchmark-index.edn" (.getName file)))]
          [(str (.relativize (.toPath directory) (.toPath file)))
           (vec (java.nio.file.Files/readAllBytes (.toPath file)))])))

(deftest ordinary-benchmark-runner-recovers-after-a-fresh-process-interruption
  (let [root (.toFile (java.nio.file.Files/createTempDirectory
                       "postgres-benchmark-runner-recovery-"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        scenarios-directory (doto (io/file root "scenarios") .mkdirs)
        scenario (fn [id]
                   {:scenario-id id
                    :schema-version "1.0"
                    :initial-block-time 1000
                    :protocol "dummy"
                    :agents [{:id "agent" :address "0xA"}]
                    :events [{:seq 0 :time 1000 :agent "agent"
                              :action "noop" :params {}}]})
        _ (doseq [id ["recovery-alpha" "recovery-bravo"]]
            (spit (io/file scenarios-directory (str id ".edn"))
                  (pr-str (scenario id))))
        manifest-file (io/file root "benchmark.edn")
        _ (spit manifest-file
                (pr-str {:benchmark/id :benchmark/postgres-checkpoint-runner-recovery
                         :benchmark/evidence-class :protocol-kernel-evidence
                         :scenario-suites [(.getAbsolutePath scenarios-directory)]
                         :benchmark/claims []}))
        run-id (str "distributed-test-run-runner-" (java.util.UUID/randomUUID))
        sensitivity-root
        (result-store/sensitivity-root
         {:sensitivity/level :sensitivity/public
          :sensitivity/source :benchmark-checkpoint-test-worker})
        configuration
        (fn [label id mode]
          (let [directory (io/file root label)]
            {:mode mode
             :manifest-path (.getAbsolutePath manifest-file)
             :scenario-output-dir (.getAbsolutePath (io/file directory "output"))
             :execution-plan-path (.getAbsolutePath (io/file directory "execution-plan.edn"))
             :run-id id
             :result-directory (.getAbsolutePath (io/file directory "results"))
             :checkpoint-directory (.getAbsolutePath (io/file directory "checkpoints"))}))
        interrupted-config (configuration "resumed" run-id :interrupt-after-first-completion)
        resumed-config (configuration "resumed" run-id :complete)
        baseline-config (configuration "baseline" (str run-id "-baseline") :complete)]
    (try
      (let [producer (run-runner-child! (.toPath root) interrupted-config)
            statuses (get-in producer [:summary :chunk-statuses])
            staging (io/file root "resumed" ".staging" "benchmark-executions")]
        (is (= 0 (:exit producer)) (:log producer))
        (is (:interrupted? (:summary producer)) (pr-str (:summary producer)))
        (is (= 1 (count (filter #{:completed} statuses))))
        (is (= 1 (count (filter #{:leased} statuses))))
        ;; A dead process loses its local staging tree; the retained result
        ;; bundle must reconstruct it before ordinary runner reduction.
        (delete-tree! staging)
        (jdbc/execute! *ds* ["UPDATE benchmark_execution_chunk
                             SET lease_expires_at = clock_timestamp() - interval '1 second'
                             WHERE run_id = ? AND status = 'leased'"
                             run-id])
        (let [recovered (run-runner-child! (.toPath root) resumed-config)
              baseline (run-runner-child! (.toPath root) baseline-config)
              resumed-output (io/file root "resumed" "output")
              baseline-output (io/file root "baseline" "output")
              checkpoint-directory (:checkpoint-directory resumed-config)
              head-file (first (filter #(and (.isFile %)
                                             (str/ends-with? (.getName %) ".checkpoint-head.edn"))
                                       (file-seq (io/file checkpoint-directory))))
              head (when head-file (edn/read-string (slurp head-file)))
              lineage (when head (checkpoint/load-lineage checkpoint-directory
                                                          (:checkpoint/root head)))
              final-checkpoint (peek lineage)]
          (is (= 0 (:exit recovered)) (str (pr-str (:summary recovered)) "\n" (:log recovered)))
          (is (= 0 (:exit baseline)) (str (pr-str (:summary baseline)) "\n" (:log baseline)))
          (is (= (:summary baseline) (:summary recovered)))
          (is (= (published-files resumed-output) (published-files baseline-output)))
          (is (<= 2 (count lineage)))
          (is (= :execution-complete (:benchmark/run-status final-checkpoint)))
          (is (= 2 (count (filter #(= :completed (:chunk/status %))
                                  (:benchmark/chunks final-checkpoint)))))))
      (finally
        (delete-tree! root)))))

(deftest canonical-run-root-command-resumes-after-a-fresh-process-interruption
  (let [root (.toFile (java.nio.file.Files/createTempDirectory
                       "postgres-canonical-command-recovery-"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        scenarios-directory (doto (io/file root "scenarios") .mkdirs)
        scenario (fn [id]
                   {:scenario-id id
                    :schema-version "1.0"
                    :initial-block-time 1000
                    :protocol "dummy"
                    :agents [{:id "agent" :address "0xA"}]
                    :events [{:seq 0 :time 1000 :agent "agent"
                              :action "noop" :params {}}]})
        scenario-files
        (mapv (fn [id]
                (let [file (io/file scenarios-directory (str id ".edn"))]
                  (spit file (pr-str (scenario id)))
                  (.getAbsolutePath file)))
              ["command-recovery-alpha" "command-recovery-bravo"])
        manifest-file (io/file root "benchmark.edn")
        _ (spit manifest-file
                (pr-str {:benchmark/id :benchmark/postgres-canonical-command-recovery
                         :benchmark/evidence-class :protocol-kernel-evidence
                         :benchmark/scenario-suite :suite/checkpoint-command-test
                         :benchmark/claims []}))
        run-id (str "distributed-test-run-command-" (java.util.UUID/randomUUID))
        configuration
        (fn [label id mode]
          (let [directory (io/file root label)]
            {:entry-point :canonical-command
             :mode mode
             :manifest-path (.getAbsolutePath manifest-file)
             :scenario-paths scenario-files
             :benchmark-id "checkpoint-command-test"
             :run-root (.getAbsolutePath (io/file directory "run-root"))
             :run-id id
             :result-directory (.getAbsolutePath (io/file directory "results"))
             :checkpoint-directory (.getAbsolutePath (io/file directory "checkpoints"))}))
        interrupted-config (configuration "resumed" run-id :interrupt-after-first-completion)
        resumed-config (configuration "resumed" run-id :resume)
        baseline-config (configuration "baseline" (str run-id "-baseline") :complete)]
    (try
      (let [producer (run-runner-child! (.toPath root) interrupted-config)
            statuses (get-in producer [:summary :chunk-statuses])
            staging (io/file (:run-root interrupted-config) ".staging" "benchmark-executions")]
        (is (= 0 (:exit producer)) (:log producer))
        (is (:interrupted? (:summary producer)) (pr-str (:summary producer)))
        (is (= 1 (count (filter #{:completed} statuses))))
        (is (= 1 (count (filter #{:leased} statuses))))
        (delete-tree! staging)
        (jdbc/execute! *ds* ["UPDATE benchmark_execution_chunk
                             SET lease_expires_at = clock_timestamp() - interval '1 second'
                             WHERE run_id = ? AND status = 'leased'"
                             run-id])
        (let [recovered (run-runner-child! (.toPath root) resumed-config)
              baseline (run-runner-child! (.toPath root) baseline-config)
              resumed-root (io/file (:run-root resumed-config))
              baseline-root (io/file (:run-root baseline-config))
              checkpoint-dir (:checkpoint-directory resumed-config)
              checkpoint-head (first (filter #(and (.isFile %)
                                                   (str/ends-with? (.getName %)
                                                                    ".checkpoint-head.edn"))
                                             (file-seq (io/file checkpoint-dir))))
              head (when checkpoint-head (edn/read-string (slurp checkpoint-head)))
              lineage (when head (checkpoint/load-lineage checkpoint-dir
                                                           (:checkpoint/root head)))]
          (is (= 0 (:exit recovered)) (str (pr-str (:summary recovered)) "\n" (:log recovered)))
          (is (= 0 (:exit baseline)) (str (pr-str (:summary baseline)) "\n" (:log baseline)))
          (is (= (get-in baseline [:summary :completion])
                 (get-in recovered [:summary :completion])))
          (is (= "passed" (get (benchmark-verify/verify! (.getPath resumed-root)) "status")))
          (is (= "passed" (get (benchmark-verify/verify! (.getPath baseline-root)) "status")))
          (is (.isFile (io/file resumed-root "completion.json")))
          (is (= :execution-complete (:benchmark/run-status (peek lineage))))
          (is (<= 2 (count lineage)))))
      (finally
        (delete-tree! root)))))
