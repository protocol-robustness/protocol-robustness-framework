(ns resolver-sim.benchmark.runner-suite-registry-test
  "The benchmark runner resolves suites from an application-supplied registry.
   The default registry is generic and never includes protocol-specific suites."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.benchmark.adapter :as adapter]
            [resolver-sim.benchmark.runner :as runner]
            [resolver-sim.scenario.suites :as suites]))

(def ^:private y06 "evaluation/scenarios/edn/Y06_multi-party-pro-rata-shortfall.edn")

(def ^:private host-suite
  {:suite/host-yield-example
   {:paths [y06]
    :protocol-id "yield-v1"
    :title "Host-supplied example"
    :kind :file-path-suite}})

(def ^:private benchmark {:benchmark/scenario-suite :suite/host-yield-example})

(deftest runner-resolves-suites-from-the-supplied-registry
  (let [registry (suites/compose-suite-registry host-suite)
        sources (adapter/load-scenarios (runner/map->SewAdapter {:suite-registry registry}) benchmark)]
    (is (= 1 (count sources)))
    (is (= y06 (:input/ref (first sources))))))

(deftest unknown-to-the-default-registry-resolves-to-nothing
  (testing "a host suite is not visible unless the host supplies its registry"
    (is (empty? (adapter/load-scenarios runner/default-adapter benchmark)))))

(deftest execution-plan-takes-the-suite-protocol-from-the-supplied-registry
  (let [registry (suites/compose-suite-registry host-suite)
        sources (adapter/load-scenarios (runner/map->SewAdapter {:suite-registry registry}) benchmark)]
    (is (= 1 (count (runner/build-execution-plan benchmark sources registry))))
    (testing "a suite missing from the default registry cannot declare a protocol"
      (is (thrown? clojure.lang.ExceptionInfo (runner/build-execution-plan benchmark sources))))))

(deftest default-registry-is-generic-only
  (let [registry (suites/compose-suite-registry {})]
    (is (seq registry))
    (is (not-any? #(= "sew-v1" (:protocol-id %)) (vals registry)))))

(deftest option-registry-wins-over-the-adapter-registry-everywhere
  (let [option-registry (suites/compose-suite-registry host-suite)
        adapter-registry (suites/compose-suite-registry {})
        own (runner/map->SewAdapter {:suite-registry adapter-registry})]
    (testing "negative control: the adapter's own registry cannot see the host suite"
      (is (empty? (adapter/load-scenarios own benchmark))))
    (testing "without scenario-output-dir the option replaces the adapter registry"
      (let [resolved (runner/resolve-run-adapter own option-registry nil 1 1)]
        (is (= option-registry (:suite-registry resolved)))
        (is (= 1 (count (adapter/load-scenarios resolved benchmark))))))
    (testing "with scenario-output-dir the option also wins"
      (is (= option-registry
             (:suite-registry (runner/resolve-run-adapter own option-registry "out/x" 2 3)))))
    (testing "no option: the adapter's registry is kept"
      (is (= adapter-registry (:suite-registry (runner/resolve-run-adapter own nil nil 1 1)))))))
