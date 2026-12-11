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
                                        failure :research)
        invalid (comparison/compare {:valid? false} failure :research)]
    (is (= :pass (:result same-failure)))
    (is (= :semantic-failure-agreement (:classification same-failure)))
    (is (= :fail (:result regression)))
    (is (= :rejected (:hypothesis/verdict regression)))
    (is (= :pass (:result observation)))
    (is (= :completed (:execution/status observation)))
    (is (= :comparable (:comparability observation)))
    (is (= false (:observed/equal? observation)))
    (is (= :not-provided (:hypothesis/verdict observation)))
    (is (= :unavailable (:execution/status invalid)))
    (is (= :not-comparable (:comparability invalid)))
    (is (= :not-evaluated (:hypothesis/verdict invalid)))
    (is (thrown? clojure.lang.ExceptionInfo
                 (comparison/compare failure failure :unknown)))))

(deftest research-package-comparison-requires-matched-evaluation-scope
  (let [left (submission "pass" "policy-a")
        policy-mismatch (comparison/compare
                         left (submission "fail" "policy-b") :research)
        evaluator-mismatch (comparison/compare
                            left (assoc-in (submission "fail" "policy-a")
                                           [:submission :evaluator :identifier]
                                           "different-evaluator")
                            :research)
        distribution-mismatch (comparison/compare
                               left (assoc-in (submission "fail" "policy-a")
                                              [:submission :distribution :root]
                                              "sha256:other")
                               :research)]
    (doseq [result [policy-mismatch evaluator-mismatch distribution-mismatch]]
      (is (= :completed (:execution/status result)))
      (is (= :incomparable-scope (:classification result)))
      (is (= :not-comparable (:comparability result)))
      (is (nil? (:observed/equal? result)))
      (is (= :not-evaluated (:hypothesis/verdict result)))
      (is (= :fail (:result result))))))
