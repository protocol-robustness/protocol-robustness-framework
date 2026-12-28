(ns resolver-sim.commands.benchmark-smoke
  "All-manifest benchmark smoke matrix: plan/load every benchmark and execute
   a bounded representative matrix (one scenario per active benchmark) to
   control runtime while exercising the full plan-load-execute pipeline."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [resolver-sim.commands.scenario-run :as scenario-run]
            [resolver-sim.commands.scenario-orchestration :as orchestration]
            [resolver-sim.io.scenarios :as io-sc]
            [resolver-sim.scenario.suites :as suites]
            [resolver-sim.config.paths :as paths]))

(defn- read-edn [path]
  (try (edn/read-string (slurp path)) (catch Exception _ nil)))

(defrecord BenchmarkPlan [id status pack suite-key scenario-ids scenario-count])

(defn- enumerate-plans
  [suite-registry]
  (let [registry (read-edn (paths/benchmarks-registry))]
    (when registry
      (mapcat
       (fn [pack]
         (let [pack-path (str (paths/benchmarks-dir) "/" (:pack/registry pack))
               pack-data (read-edn pack-path)]
           (when pack-data
             (let [pack-dir (.getParent (io/file pack-path))]
               (map
                (fn [ref]
                  (let [manifest-path (str pack-dir "/" (:benchmark/file ref))
                        manifest (read-edn manifest-path)
                        suite-key (:benchmark/scenario-suite manifest)
                        scenario-ids (when suite-key
                                       (->> (suites/suite-paths suite-registry suite-key)
                                            (keep io-sc/scenario-file->id)
                                            vec))]
                    (->BenchmarkPlan
                     (:benchmark/id ref)
                     (:benchmark/status ref)
                     (:pack/id pack-data)
                     suite-key
                     scenario-ids
                     (count scenario-ids))))
                (:benchmarks pack-data))))))
       (:packs registry)))))

(defn- allocate-smoke-output-root []
  (let [configured-root (paths/benchmark-smoke-dir)]
    ;; An explicitly configured root is caller-owned. The default is unique so
    ;; independent smoke invocations never contend for canonical child roots.
    (if (System/getenv "PRF_BENCHMARK_SMOKE_DIR")
      configured-root
      (str configured-root "/run-" (java.util.UUID/randomUUID)))))

(defn- run-single-scenario
  [scenario-ref run-root]
  (try
    ;; Scenario refs are file paths, not catalog ids: resolve the id to its
    ;; canonical EDN source so the input snapshot is EDN-parseable by the
    ;; completion gate's value-at-risk validator.
    (let [scenario-file (io-sc/scenario-path scenario-ref)
          parsed (scenario-run/parse-request [scenario-file "--run-root" run-root])]
      (if-not (:ok? parsed)
        {:status :parse-error :errors (:errors parsed)}
        (let [context (scenario-run/build-run-context (:request parsed) {:project-root "."})
              result (orchestration/run-scenario! context)]
          {:status (:command/status result)
           :outcome (:scenario/outcome result)
           :run-root (:run/root result)
           :exit-code (:exit-code result)})))
    (catch Exception e
      {:status :exception :error (.getMessage e)})))

(defn- pick-scenario [plan rng]
  (let [ids (:scenario-ids plan)]
    (when (seq ids)
      (nth ids (.nextInt rng (count ids))))))

(defn smoke
  "Run the benchmark smoke matrix. Suite references resolve against the explicit
   `:suite-registry` map; absent, the generic registry is used."
  [{all? :all? all :all :keys [seed suite-registry]}]
  (let [suite-registry (or suite-registry (suites/compose-suite-registry {}))
        all? (or all? all)
        rng (java.util.Random. (or seed (System/currentTimeMillis)))
        output-root (allocate-smoke-output-root)
        plans (enumerate-plans suite-registry)
        filtered (filter #(or (= :active (:status %))
                              (and all? (= :experimental (:status %))))
                         plans)]
    (println "Benchmark smoke matrix")
    (println (str "Total plans: " (count plans)
                  ", active/experimental: " (count filtered)))
    (println (str "Output root: " output-root))
    (println)
    (io/make-parents (str output-root "/.keep"))
    (let [results (doall
                   (map
                    (fn [plan]
                      (printf "  %-45s " (:id plan))
                      (flush)
                      (if-let [sid (pick-scenario plan rng)]
                        (let [root (str output-root "/" (name (:id plan)))
                              result (run-single-scenario sid root)]
                          (println (str (:status result) "/" (:outcome result)))
                          (assoc plan :smoke-status (:status result)
                                 :smoke-outcome (:outcome result)
                                 :smoke-run-root (:run-root result)
                                 :smoke-scenario sid))
                        (do (println "SKIP")
                            (assoc plan :smoke-status :skipped))))
                    filtered))]
      (println)
      (let [passed (count (filter #(= :completed (:smoke-status %)) results))
            failed (count (filter #(#{:exception :parse-error :rejected}
                                    (:smoke-status %))
                                  results))
            skipped (count (filter #(= :skipped (:smoke-status %)) results))]
        (printf "Passed: %d  Failed: %d  Skipped: %d\n" passed failed skipped)
        (when (pos? failed)
          (println "\nFailed benchmarks:")
          (doseq [r (filter #(#{:exception :parse-error :rejected}
                              (:smoke-status %))
                            results)]
            (printf "  - %s (%s)\n" (:id r) (:smoke-status r))))
        (println)
        {:exit-code (if (zero? failed) 0 1)
         :output-root output-root
         :message (str "Smoke matrix: " (count results) " benchmarks, "
                       passed " passed, " failed " failed, " skipped " skipped")}))))

(defn -main [& args]
  (let [opts (loop [xs args m {:all? false :seed nil}]
               (if-let [a (first xs)]
                 (case a
                   "--all" (recur (rest xs) (assoc m :all? true))
                   "--seed" (recur (drop 2 xs)
                                   (assoc m :seed (Long/parseLong (second xs))))
                   (recur (rest xs) m))
                 m))]
    (System/exit (:exit-code (smoke opts)))))
