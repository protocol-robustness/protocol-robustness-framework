(ns resolver-sim.commands.scenario-compare-semantics-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.commands.scenario-compare :as compare]
            [resolver-sim.cli.registry :as registry]))

(deftest cli-exposes-explicit-comparison-mode
  (let [command (registry/get-command :scenario-compare)]
    (is (some #(and (= "--mode" (:name %))
                    (= "regression" (:default %)))
              (:command/options command)))))

(deftest intentional-completed-difference-is-observation-in-research-mode
  (let [result (compare/comparison-result :research :completed :completed
                                          :pass :semantic-failure
                                          [{:step 0}] [{:step 0}] {:divergence-at 0})]
    (is (= :completed-difference (:status result)))
    (is (= :completed (:execution/status result)))
    (is (= :comparable (:comparability result)))
    (is (= :not-provided (:hypothesis/verdict result)))
    (is (= 0 (:exit-code result)))))

(deftest regression-and-incomplete-execution-keep-distinct-verdicts
  (let [drift (compare/comparison-result :regression :completed :completed
                                          :pass :pass [{:step 0}] [{:step 0}]
                                          {:divergence-at 0})
        incomplete (compare/comparison-result :research :completed :completed
                                              :pass :pass [] [] nil)
        failed (compare/comparison-result :research :failed :completed
                                          :unknown :pass [] [] nil)
        no-replay (compare/comparison-result :research :completed :completed
                                             :pass :pass nil nil nil)]
    (is (= :regression-detected (:status drift)))
    (is (= :rejected (:hypothesis/verdict drift)))
    (is (= 1 (:exit-code drift)))
    (is (= :incomplete-trace (:status incomplete)))
    (is (= :not-comparable (:comparability incomplete)))
    (is (nil? (:observed/equal? incomplete)))
    (is (= :not-evaluated (:hypothesis/verdict incomplete)))
    (is (= incomplete no-replay))
    (is (= :execution-failed (:status failed)))
    (is (= :failed (:execution/status failed)))))
