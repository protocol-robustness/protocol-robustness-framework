(ns resolver-sim.scenario.strict-qualification-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.scenario.runner :as runner]
            [resolver-sim.scenario.outcome-semantics :as semantics]))

(deftest checks-without-an-explicit-positive-verdict-fail
  (doseq [check [{:status :pass} {:ok? nil} {:ok? false}]]
    (is (false? (runner/scenario-pass?
                 {:outcome :pass :checks {:thresholds check}} {}))))
  (is (true? (runner/scenario-pass?
              {:outcome :pass :checks {:thresholds {:ok? true}}} {}))))

(deftest strict-qualification-requires-intended-negative-control
  (is (false? (runner/scenario-pass?
               {:outcome :fail :expected-fail? true :checks {}} {})))
  (is (true? (runner/scenario-pass?
              {:outcome :fail :expected-fail? true :checks {}}
              {:strict-qualification? false})))
  (is (false? (runner/scenario-pass?
               {:outcome :fail :expected-fail? true :checks {}}
               {:strict-qualification? true})))
  (is (false? (runner/scenario-pass?
               {:outcome :fail :expected-fail? true
                :expected-halt-reason :invariant-violation
                :halt-reason :other}
               {:strict-qualification? true})))
  (is (true? (runner/scenario-pass?
              {:outcome :fail :expected-fail? true
               :expected-halt-reason :invariant-violation
               :halt-reason :invariant-violation}
              {:strict-qualification? true}))))

(deftest replay-qualification-gates-strict-pass
  (let [entry {:outcome :pass :checks {}
               :replay-result {:qualification {:qualifies? false
                                               :reasons [:invariant-checking-disabled]}}}]
    (testing "a completed but non-qualifying replay does not pass strict qualification"
      (is (false? (runner/scenario-pass? entry {})))
      (is (false? (runner/scenario-pass? entry {:strict-qualification? true}))))
    (testing "explicit exploratory mode still lets the run complete"
      (is (true? (runner/scenario-pass? entry {:strict-qualification? false}))))
    (testing "a qualifying replay passes"
      (is (true? (runner/scenario-pass?
                  (assoc-in entry [:replay-result :qualification :qualifies?] true) {}))))
    (testing "an intended negative control is not judged by replay qualification"
      (is (true? (runner/scenario-pass?
                  {:outcome :fail :expected-fail? true
                   :expected-halt-reason :invariant-violation
                   :halt-reason :invariant-violation
                   :replay-result {:qualification {:qualifies? false}}}
                  {:strict-qualification? true}))))))

(deftest collection-qualification-is-strict-unless-explicitly-disabled
  (let [scenario {:scenario-id "expected-failure" :expected-fail? true}
        collection {:entries [{:name "expected-failure" :scenario scenario}]
                    :replay-fn (constantly {:scenario-id "expected-failure"
                                            :outcome :fail
                                            :halt-reason nil})}
        default-result (runner/run-collection collection {})
        exploratory-result (runner/run-collection
                            collection {:strict-qualification? false})]
    (is (false? (:ok? default-result)))
    (is (false? (:pass? (first (:results default-result)))))
    (is (true? (:ok? exploratory-result)))
    (is (true? (:pass? (first (:results exploratory-result)))))))

(deftest strict-theory-rejects-not-evaluated-and-unknown-domain-state
  (is (false? (semantics/theory-result-ok? {:status :not-evaluated} :ordinary
                                           {:require-conclusive? true})))
  (is (false? (semantics/domain-results-ok? :ordinary :not-checked []
                                            {:require-conclusive? true})))
  (is (true? (semantics/domain-results-ok? :ordinary :pass []
                                           {:require-conclusive? true}))))

(deftest generic-entry-does-not-project-sew-world-internals
  (let [entry (runner/build-entry-result
               {:name "generic"
                :scenario {:scenario-id "generic" :protocol "sample-v1"
                           :purpose "research"}
                :replay-result {:scenario-id "generic" :protocol/id "sample-v1"
                                :outcome :pass
                                :world {:escrow-transfers {0 {:resolution {:is-release true
                                                                           :resolved-by "sew"}}}
                                        :dispute-levels {0 4}
                                        :params {:resolution-module "0xabc"}}}}
               {})]
    (is (= {:scenario/purpose "research" :protocol/id "sample-v1"}
           (:attributes entry)))
    (is (not (contains? (:attributes entry) :resolution/type)))))
