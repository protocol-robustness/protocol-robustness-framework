(ns resolver-sim.scenario.suite-composition-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.scenario.suites :as suites]))

(def ^:private host-suite
  {:host-test-suite {:paths ["fixtures/host.trace.json"]
                     :protocol-id "host-v1"
                     :title "Host suite"
                     :description "Host-supplied"
                     :kind :file-path-suite
                     :ci-tier :reference}})

(deftest compose-adds-host-suites-without-touching-generic-registry
  (testing "composition returns generic and host suites and leaves the generic map unchanged"
    (let [before   (set (keys suites/suites))
          composed (suites/compose-suite-registry host-suite)]
      (is (contains? composed :host-test-suite))
      (is (every? #(contains? composed %) before))
      (is (= before (set (keys suites/suites)))
          "the generic registry is not mutated"))))

(deftest compose-rejects-duplicate-identities
  (testing "a host suite that reuses a generic key is rejected, not merged over it"
    (let [existing (first (sort (keys suites/suites)))
          clash    {existing (get suites/suites existing)}
          e        (try (suites/compose-suite-registry clash) nil
                        (catch clojure.lang.ExceptionInfo ex ex))]
      (is (some? e))
      (is (= [existing] (:duplicates (ex-data e)))))))

(deftest compose-is-pure
  (testing "repeated composition yields equal results"
    (is (= (suites/compose-suite-registry host-suite)
           (suites/compose-suite-registry host-suite)))))
