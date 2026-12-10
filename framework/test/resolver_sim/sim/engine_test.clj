(ns resolver-sim.sim.engine-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.sim.engine :as engine]))

(deftest benchmark-evidence-classification-is-required
  (testing "neither omission nor an unrecognized class can claim protocol evidence"
    (is (thrown? clojure.lang.ExceptionInfo
                 (engine/make-result {:benchmark-id "EAS" :passed? true})))
    (is (thrown? clojure.lang.ExceptionInfo
                 (engine/make-result {:benchmark-id "EAS" :passed? true :class :protocol}))))
  (is (= :analytic (:class (engine/make-result
                            {:benchmark-id "EAS" :passed? true :class :analytic}))))
  (is (= :protocol-kernel-evidence
         (:class (engine/make-result {:benchmark-id "EAS" :passed? true
                                      :class :protocol-kernel-evidence})))))
