(ns resolver-sim.suite.explicit-registry-threading-test
  "Suite lookups outside the benchmark runner take an explicit registry map.
   The one-argument forms read the generic registry, which never contains
   application suites; resolution is never discovered from the environment."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.commands.benchmark :as benchmark]
            [resolver-sim.forensic.corpus-hash :as corpus-hash]
            [resolver-sim.scenario.suites :as suites]
            [resolver-sim.suite.execution-plan :as plan]))

(def ^:private y06 "evaluation/scenarios/edn/Y06_multi-party-pro-rata-shortfall.edn")

(def ^:private host-suite
  {:suite/host-yield-example
   {:paths [y06]
    :protocol-id "yield-v1"
    :title "Host-supplied example"
    :kind :file-path-suite}})

(deftest execution-plan-resolves-from-the-supplied-registry
  (let [registry (suites/compose-suite-registry host-suite)
        resolved (plan/resolve-plan registry :suite/host-yield-example)]
    (is (= :suite/host-yield-example (:suite/id resolved)))
    (is (= 1 (count (:executions resolved))))
    (testing "the default registry does not know the host suite"
      (is (thrown? clojure.lang.ExceptionInfo
                   (plan/resolve-plan :suite/host-yield-example))))))

(deftest corpus-hash-resolves-from-the-supplied-registry
  (let [registry (suites/compose-suite-registry host-suite)
        hashed (corpus-hash/corpus-hash registry :suite/host-yield-example)]
    (is (= 1 (:corpus/scenario-count hashed)))
    (testing "the default registry does not know the host suite"
      (is (thrown? clojure.lang.ExceptionInfo
                   (corpus-hash/corpus-hash :suite/host-yield-example))))))

(defn- validation-errors [opts]
  (binding [*out* (java.io.StringWriter.)]
    (:errors (benchmark/validate opts))))

(deftest benchmark-validation-resolves-suites-from-the-supplied-registry
  (let [unknown-suites (fn [errors]
                         (filter #(re-find #"Unknown suite :suite/yield-partial-fill-v1" %) errors))
        supplied {:suite/yield-partial-fill-v1 {:paths [y06] :protocol-id "yield-v1"
                                                :title "Application suite" :kind :file-path-suite}}]
    (testing "the generic registry resolves the generic pack suite"
      (is (empty? (unknown-suites (validation-errors {})))))
    (testing "a supplied registry that lacks the suite reports it as unknown"
      (is (seq (unknown-suites (validation-errors {:suite-registry {}})))))
    (testing "a supplied registry that defines the suite resolves it"
      (is (empty? (unknown-suites
                   (validation-errors {:suite-registry supplied})))))))
