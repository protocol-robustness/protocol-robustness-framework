(ns resolver-sim.commands.host-opts-benchmark-test
  "The CLI carries explicit host wiring (:suite-registry, :evaluators,
   :evidence-adapters) from `cli.dispatch/run` host-opts to the benchmark
   validate and run commands. No global state is involved."
  (:require [clojure.test :refer [deftest is testing]]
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
                     (ns-resolve ns* 'empty-scenario-manifest?) (fn [_] false)}
      #(run-command/run {:cmd/args ["benchmark/test"]
                         :run-root "/tmp/prf-host-opts-test-run"
                         :host/opts host}))
    (is (= (:suite-registry host) (:suite/registry @delegated)))
    (is (= (:evaluators host) (:benchmark/claim-evaluators @delegated)))
    (is (= (:evidence-adapters host) (:evidence-adapters @delegated)))))
