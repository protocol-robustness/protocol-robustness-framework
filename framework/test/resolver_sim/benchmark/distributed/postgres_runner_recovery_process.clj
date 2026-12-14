(ns resolver-sim.benchmark.distributed.postgres-runner-recovery-process
  "Child-JVM driver for the ordinary benchmark runner recovery integration test."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [resolver-sim.benchmark.distributed.coordination :as coordination]
            [resolver-sim.benchmark.distributed.local-coordinator :as local-coordinator]
            [resolver-sim.benchmark.distributed.postgres-coordinator :as postgres-coordinator]
            [resolver-sim.benchmark.distributed.result-store :as result-store]
            [resolver-sim.benchmark.runner :as runner]
            [resolver-sim.benchmark.repo :as repo]
            [resolver-sim.benchmark.cli :as benchmark-cli]
            [resolver-sim.commands.run-benchmark :as benchmark-command]
            [resolver-sim.commands.run-lifecycle :as run-lifecycle]
            [resolver-sim.scenario.suites :as scenario-suites]
            [resolver-sim.db.migrate :as migrate]
            [resolver-sim.db.pool :as pool]
            [resolver-sim.evidence.chain :as chain]
            [resolver-sim.protocols.dummy]
            [resolver-sim.vcs :as vcs]))

(def ^:private database-url
  "jdbc:postgresql://localhost:5433/postgres?user=postgres&password=postgres")

(def ^:private executable-artifact-root
  "sha256:2222222222222222222222222222222222222222222222222222222222222222")

(def ^:private uninstrumented-run-benchmark runner/run-benchmark)

(def ^:private clean-source-provenance
  {:git-commit-sha "sha256:checkpoint-runner-test-commit"
   :source/hash "sha256:checkpoint-runner-test-source"
   :source/hash-algorithm "source-tree-hash-v1"
   :source/hash-roots []
   :code-hash "sha256:checkpoint-runner-test-code"
   :deps-hash "sha256:checkpoint-runner-test-deps"
   :input-hash "sha256:checkpoint-runner-test-input"
   :dirty? false})

(defn- execution-projection [evidence]
  {:results (mapv #(select-keys % [:execution/id :execution/ordinal :scenario/id
                                   :outcome :pass? :events-processed
                                   :scenario/evidence-root])
                  (:results evidence))
   :metrics (:metrics evidence)
   :benchmark-outcome (:benchmark-outcome evidence)})

(defn- interrupting-coordinator [coordinator]
  (let [interrupted? (atom false)]
    (reify local-coordinator/FixedChunkCoordinator
      (register-run! [_ run-id fixed-set]
        (local-coordinator/register-run! coordinator run-id fixed-set))
      (claim-chunk! [_ run-id claim]
        (local-coordinator/claim-chunk! coordinator run-id claim))
      (complete-chunk! [_ run-id completion]
        (let [result (local-coordinator/complete-chunk! coordinator run-id completion)]
          (when (and (not @interrupted?)
                     (#{:completed :idempotent-completion} (:outcome result)))
            (reset! interrupted? true)
            (throw (ex-info "Injected process interruption after durable chunk completion"
                            {:reason :test-process-interruption})))
          result))
      (mark-run-execution-complete! [_ run-id]
        (local-coordinator/mark-run-execution-complete! coordinator run-id))
      (resolve-chunk-completion! [_ run-id chunk-id]
        (local-coordinator/resolve-chunk-completion! coordinator run-id chunk-id)))))

(defn- run-interrupted! [ds configuration coordinator run-options]
  (try
    (runner/run-benchmark (:manifest-path configuration)
                          runner/default-adapter
                          (assoc run-options :benchmark/coordinator
                                 (interrupting-coordinator coordinator)))
    {:unexpected-completion? true}
    (catch clojure.lang.ExceptionInfo error
      (if (= :test-process-interruption (:reason (ex-data error)))
        (let [view (coordination/checkpoint-view ds (:run-id configuration))]
          {:interrupted? true :chunk-statuses (mapv :chunk/status (:chunks view))})
        (throw error)))))

(defn- execute-canonical-command! [ds configuration coordinator provenance]
  (let [manifest-path (:manifest-path configuration)
        scenario-paths (:scenario-paths configuration)
        interrupt? (= :interrupt-after-first-completion (:mode configuration))
        record-coordinator-binding! run-lifecycle/record-coordinator-binding!
        result
        (with-redefs [benchmark-cli/resolve-benchmark-manifest (constantly manifest-path)
                      scenario-suites/suite-paths (constantly scenario-paths)
                      scenario-suites/suite-definition (constantly {:protocol-id "dummy"})
                      scenario-suites/suite-protocol-id (constantly "dummy")
                      repo/metadata (fn [] {:repo {:commit "checkpoint-command-test"
                                                   :dirty? false}})
                      run-lifecycle/record-coordinator-binding!
                      (fn [& arguments]
                        (try
                          (apply record-coordinator-binding! arguments)
                          (catch clojure.lang.ExceptionInfo error
                            (println :coordinator-binding-error (pr-str (ex-data error)))
                            (throw error))))
                      runner/run-benchmark
                      (fn [& arguments]
                        (try
                          (apply uninstrumented-run-benchmark arguments)
                          (catch Throwable error
                            (println :benchmark-runner-exception (.getMessage error))
                            (.printStackTrace error)
                            (throw error))))
                      vcs/source-provenance (fn [& _] clean-source-provenance)]
          (try
            (benchmark-command/run
             (cond-> {:cmd/args [(:benchmark-id configuration)]
                      :run-root (:run-root configuration)
                      :parallelism 1
                      :chunk-size 1
                      :benchmark/coordinator (if interrupt?
                                               (interrupting-coordinator coordinator)
                                               coordinator)
                      :benchmark/coordinator-config
                      {:coordinator/type :postgresql
                       :database-url (or (System/getenv "DATABASE_URL") database-url)
                       :result-directory (:result-directory configuration)
                       :checkpoint-directory (:checkpoint-directory configuration)}
                      :benchmark-run-id (:run-id configuration)
                      :benchmark/sensitivity-root
                      (result-store/sensitivity-root provenance)}
               (= :resume (:mode configuration))
               (assoc :resume-run-root (:run-root configuration))))
            (catch clojure.lang.ExceptionInfo error
              (let [view (when interrupt?
                           (coordination/checkpoint-view ds (:run-id configuration)))
                    statuses (mapv :chunk/status (:chunks view))
                    interruption-observed?
                    (and interrupt?
                         (= "Benchmark execution produced no evidence; finalization aborted"
                            (.getMessage error))
                         (= 1 (count (filter #{:completed} statuses)))
                         (= 1 (count (filter #{:leased} statuses))))]
                (if (or (= :test-process-interruption (:reason (ex-data error)))
                        interruption-observed?)
                  ::injected-interruption
                  (throw error))))))]
    (if interrupt?
      (let [view (coordination/checkpoint-view ds (:run-id configuration))]
        {:interrupted? (= ::injected-interruption result)
         :chunk-statuses (mapv :chunk/status (:chunks view))})
      (if (and (map? result) (zero? (:exit-code result)))
        {:command-result result
         :completion (execution-projection
                      (edn/read-string
                       (slurp (io/file (:run-root configuration)
                                       "benchmark/evidence/evidence.edn"))))}
        {:command-result result}))))

(defn- execute-configuration! [configuration]
  (let [ds (pool/pool (or (System/getenv "DATABASE_URL") database-url) {})
        provenance {:sensitivity/level :sensitivity/public
                    :sensitivity/source :benchmark-checkpoint-test-worker}
        results (result-store/filesystem-store (:result-directory configuration))
        coordinator (postgres-coordinator/postgres-coordinator
                     ds results "checkpoint-runner-worker" 600000 provenance
                     (:checkpoint-directory configuration))
        run-options {:scenario-output-dir (:scenario-output-dir configuration)
                     :execution-plan-path (:execution-plan-path configuration)
                     :parallelism 1
                     :chunk-size 1
                     :benchmark/coordinator coordinator
                     :benchmark/run-id (:run-id configuration)
                     :benchmark/sensitivity-root (result-store/sensitivity-root provenance)
                     :benchmark/executable-artifact-root executable-artifact-root}]
    (try
      (migrate/migrate! ds)
      (binding [chain/*allow-dirty* true]
        (with-redefs [repo/metadata (fn [] {:repo {:commit "checkpoint-runner-test"
                                                   :dirty? false}})
                      vcs/source-provenance (fn [& _] clean-source-provenance)]
          (if (= :canonical-command (:entry-point configuration))
            (execute-canonical-command! ds configuration coordinator provenance)
            (if (= :interrupt-after-first-completion (:mode configuration))
              (run-interrupted! ds configuration coordinator run-options)
              (execution-projection
               (runner/run-benchmark (:manifest-path configuration)
                                     runner/default-adapter run-options))))))
      (finally
        (.close ds)))))

(defn -main [& [configuration-path summary-path]]
  (let [configuration (edn/read-string (slurp configuration-path))]
    (try
      (spit summary-path (pr-str (execute-configuration! configuration)))
      (catch Throwable error
        (spit summary-path
              (pr-str {:error/message (.getMessage error)
                       :error/data (ex-data error)
                       :error/stacktrace
                       (with-out-str (.printStackTrace error))}))
        (throw error)))))
