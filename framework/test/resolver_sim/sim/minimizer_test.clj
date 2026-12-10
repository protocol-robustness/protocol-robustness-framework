(ns resolver-sim.sim.minimizer-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.sim.minimizer :as minimizer]))

(deftest generic-minimizer-requires-declared-or-explicit-protocol
  (testing "missing protocol is rejected before replay"
    (doseq [f [#(minimizer/fails? {:scenario-id "missing"})
               #(minimizer/minimize {:scenario-id "missing"} nil)]]
      (let [error (try (f) nil (catch clojure.lang.ExceptionInfo e e))]
        (is (= :minimizer/missing-protocol (:reason (ex-data error)))))))
  (testing "an explicit protocol declaration is resolved by the shared registry"
    (let [scenario {:scenario-id "declared" :protocol "no-such-protocol"}
          error (try (minimizer/fails? scenario) nil
                     (catch clojure.lang.ExceptionInfo e e))]
      (is (= :minimizer/unavailable-protocol (:reason (ex-data error)))))))
