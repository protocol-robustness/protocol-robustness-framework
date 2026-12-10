(ns resolver-sim.run.comparison-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.run.comparison :as comparison]))

(defn- submission [outcome policy]
  {:valid? true
   :submission {:verdict {:semantic-outcome outcome :policy-hash policy}
                :evaluator {:identifier "fixture"}
                :distribution {:root "sha256:fixture"}}})

(deftest explicit-modes-separate-compatibility-regression-and-research
  (let [failure (submission "fail" "policy")
        same-failure (comparison/compare failure failure)
        regression (comparison/compare failure failure :regression)
        observation (comparison/compare (submission "pass" "policy")
                                        failure :research)]
    (is (= :pass (:result same-failure)))
    (is (= :semantic-failure-agreement (:classification same-failure)))
    (is (= :fail (:result regression)))
    (is (= :rejected (:hypothesis/verdict regression)))
    (is (= :pass (:result observation)))
    (is (= false (:observed/equal? observation)))
    (is (= :not-provided (:hypothesis/verdict observation)))
    (is (thrown? clojure.lang.ExceptionInfo
                 (comparison/compare failure failure :unknown)))))
