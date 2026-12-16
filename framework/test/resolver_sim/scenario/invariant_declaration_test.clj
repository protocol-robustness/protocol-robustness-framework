(ns resolver-sim.scenario.invariant-declaration-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.scenario.expectations :as expectations]))

(defn- result [declared-ids invariant-results]
  {:metrics {:invariant-results invariant-results}
   :trace [{:seq 0 :world {:balance 1}}]
   :invariant-status {:checked-ids #{}
                      :declared-ids declared-ids}})

(deftest declared-invariant-without-evidence-is-not-evaluated
  (let [r (expectations/evaluate-invariants
           (result #{:conservation} {})
           [:conservation])]
    (is (false? (:ok? r)))
    (is (= :not-evaluated (get-in r [:statuses :conservation])))))

(deftest undeclared-invariant-is-unknown-and-does-not-qualify
  (let [r (expectations/evaluate-invariants
           (result #{:conservation} {})
           [:typo-conservation])]
    (is (false? (:ok? r)))
    (is (= :unknown (get-in r [:statuses :typo-conservation])))))

(deftest declared-invariant-with-passing-evidence-qualifies
  (let [r (expectations/evaluate-invariants
           (result #{:conservation} {:conservation :pass})
           [:conservation])]
    (is (true? (:ok? r)))
    (is (= :passed (get-in r [:statuses :conservation])))))

(deftest declared-invariant-with-failing-evidence-does-not-qualify
  (let [r (expectations/evaluate-invariants
           (result #{:conservation} {:conservation :fail})
           [:conservation])]
    (is (false? (:ok? r)))
    (is (= :failed (get-in r [:statuses :conservation])))))

(deftest no_declaration_keeps_fail_closed_behaviour
  (testing "with no declared and no checked ids, an unsupported name is not satisfied"
    (let [r (expectations/evaluate-invariants
             {:metrics {:invariant-results {}} :trace []
              :invariant-status {:checked-ids #{} :declared-ids nil}}
             [:conservation])]
      (is (false? (:ok? r))))))
