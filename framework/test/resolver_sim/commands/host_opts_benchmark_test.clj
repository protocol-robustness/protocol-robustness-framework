(ns resolver-sim.commands.host-opts-benchmark-test
  "The CLI carries explicit host wiring (:suite-registry, :evaluators,
   :evidence-adapters) from `cli.dispatch/run` host-opts to the benchmark
   validate and run commands. No global state is involved."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.benchmark.cli :as benchmark-cli]
            [resolver-sim.benchmark.coverage :as coverage]
            [resolver-sim.cli.dispatch :as dispatch]
            [resolver-sim.commands.benchmark :as bench-command]
            [resolver-sim.commands.run-benchmark :as run-command]))

(def ^:private host
  {:suite-registry {:suite/host-example {:paths [] :protocol-id "x" :kind :file-path-suite}}
   :evaluators {:claim/host-claim {:scope :scenario :check (fn [_] {:claim/outcome :pass})}}
   :evidence-adapters {"host-protocol" ::adapter}})

(deftest dispatch-hands-host-opts-to-benchmark-validate
  (let [seen (atom nil)
        declared (assoc host :capabilities #{"sew-v1"})]
    (with-redefs-fn {#'bench-command/validate (fn [opts] (reset! seen opts) {:exit-code 0})}
      #(is (= 0 (dispatch/run ["benchmark" "validate"] declared))))
    (is (= declared (:host/opts @seen)))))

(deftest benchmark-validate-uses-host-suite-registry-and-evaluators
  (let [evaluators-seen (atom [])]
    (with-redefs-fn {#'coverage/active-benchmark-errors
                     (fn [_ _ opts] (swap! evaluators-seen conj (:evaluators opts)) [])
                     #'coverage/pack-capability-errors
                     (fn [_ _ _ opts] (swap! evaluators-seen conj (:evaluators opts)) [])}
      #(bench-command/validate {:host/opts host}))
    (is (seq @evaluators-seen))
    (testing "every coverage call received the host evaluators"
      (is (every? #(= (:evaluators host) %) @evaluators-seen)))
    (testing "negative control: no host opts means no application evaluators"
      (let [seen (atom [])]
        (with-redefs-fn {#'coverage/active-benchmark-errors
                         (fn [_ _ opts] (swap! seen conj (:evaluators opts)) [])
                         #'coverage/pack-capability-errors
                         (fn [_ _ _ opts] (swap! seen conj (:evaluators opts)) [])}
          #(bench-command/validate {}))
        (is (every? nil? @seen))))))

(deftest run-benchmark-carries-host-wiring-into-the-canonical-run
  (let [delegated (atom nil)
        ns* 'resolver-sim.commands.run-benchmark]
    (with-redefs-fn {(ns-resolve ns* 'run-with-root!)
                     (fn [_ _ _ _ overrides] (reset! delegated overrides) {:exit-code 0})
                     (ns-resolve ns* 'resolved-scenario-count) (fn [_] 1)
                     (ns-resolve ns* 'legacy-scenario-suite-manifest?) (fn [_] false)
                     (ns-resolve ns* 'empty-scenario-manifest?) (fn [_ _] false)}
      #(run-command/run {:cmd/args ["benchmark/test"]
                         :run-root "/tmp/prf-host-opts-test-run"
                         :host/opts host}))
    (is (= (:suite-registry host) (:suite/registry @delegated)))
    (is (= (:evaluators host) (:benchmark/claim-evaluators @delegated)))
    (is (= (:evidence-adapters host) (:evidence-adapters @delegated)))))

(deftest dispatch-prints-nonzero-handler-message-to-stderr
  (let [err (java.io.StringWriter.)]
    (with-redefs-fn {#'bench-command/validate
                     (fn [_] {:exit-code 2 :message "Filesystem benchmark manifests are not supported"})}
      #(binding [*err* err]
         (is (= 2 (dispatch/run ["benchmark" "validate"] {:capabilities #{"sew-v1"}})))))
    (is (re-find #"Filesystem benchmark manifests are not supported" (str err))))
  (testing "successful handler results print nothing to stderr"
    (let [err (java.io.StringWriter.)]
      (with-redefs-fn {#'bench-command/validate (fn [_] {:exit-code 0 :message "ok"})}
        #(binding [*err* err]
           (is (= 0 (dispatch/run ["benchmark" "validate"] {:capabilities #{"sew-v1"}})))))
      (is (= "" (str err))))))

(defn- temp-dir []
  (.toFile (java.nio.file.Files/createTempDirectory
            "host-suite-guard-"
            (make-array java.nio.file.attribute.FileAttribute 0))))

(defn- delete-tree! [path]
  (when (.exists (io/file path))
    (doseq [file (reverse (file-seq (io/file path)))]
      (io/delete-file file true))))

(deftest zero-scenario-guard-honours-host-suite-registry
  (let [root (temp-dir)
        manifest (io/file root "host-benchmark.edn")
        bundle (io/file root "bundle")
        registry {:suite/host-synthetic {:paths [(str (io/file root "synthetic-scenario.edn"))]
                                         :protocol-id "host-protocol"
                                         :kind :file-path-suite}}
        run-ns 'resolver-sim.commands.run-benchmark
        delegated (atom 0)]
    (try
      (spit manifest "{:benchmark/id :host-synthetic :benchmark/scenario-suite :suite/host-synthetic}")
      (with-redefs-fn {#'benchmark-cli/resolve-benchmark-manifest (fn [_] (str manifest))
                       (ns-resolve run-ns 'run-with-root!)
                       (fn [& _] (swap! delegated inc) {:exit-code 0})}
        (fn []
          (testing "with the host registry the zero-scenario guard lets the run proceed"
            (let [result (run-command/run {:cmd/args ["host-synthetic"]
                                           :run-root (str bundle)
                                           :host/opts {:suite-registry registry}})]
              (is (= 0 (:exit-code result)))
              (is (= 1 @delegated))))
          (testing "without the host registry the guard still fails closed"
            (let [result (run-command/run {:cmd/args ["host-synthetic"]
                                           :run-root (str bundle)})]
              (is (= 1 (:exit-code result)))
              (is (re-find #"resolved zero scenarios" (:message result)))
              (is (= 1 @delegated))
              (is (not (.exists bundle)))))))
      (finally (delete-tree! root)))))
