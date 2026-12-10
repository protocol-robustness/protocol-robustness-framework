(ns resolver-sim.generators.equilibrium-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.generators.equilibrium :as geq]
            [resolver-sim.protocols.sew :as sew]))

(def ^:private sew-agents
  [{:id "buyer" :strategy "honest" :address "0xBuyer"}
   {:id "seller" :strategy "honest" :address "0xSeller"}
   {:id "resolver" :role "resolver" :address "0xResolver"}])
(def ^:private sew-protocol-params
  {:resolver-fee-bps 50 :appeal-window-duration 60 :max-dispute-duration 3600
   :appeal-bond-protocol-fee-bps 0})

(deftest evaluate-generated-scenario-shape
  (let [r (geq/evaluate-generated-scenario {:seed 77 :max-steps 6 :profile :phase1-lifecycle :protocol sew/protocol
                                            :agents sew-agents :protocol-params sew-protocol-params})]
    (is (= 77 (:seed r)))
    (is (contains? r :mechanism-status))
    (is (contains? r :equilibrium-status))
    (is (map? (:metrics r)))
    (is (map? (:payoff r)))
    (is (= :unavailable (get-in r [:payoff :basis])))
    (is (nil? (get-in r [:payoff :honest])))
    (is (nil? (get-in r [:payoff :malicious])))
    (is (= :protocol-payoff-projection-unavailable (get-in r [:payoff :reason])))
    (is (keyword? (:convergence r)))))

(deftest evaluate-generated-batch-summary
  (let [b (geq/evaluate-generated-batch {:start-seed 1 :n 5 :max-steps 6 :profile :timeout-boundary :protocol sew/protocol
                                         :agents sew-agents :protocol-params sew-protocol-params})
        s (:summary b)]
    (is (= [1 5] (:seed-range b)))
    (is (= 5 (count (:runs b))))
    (is (map? (:outcome-counts s)))
    (is (map? (:liveness s)))
    (is (map? (:payoffs s)))
    (is (false? (get-in s [:payoffs :complete?])))
    (is (nil? (get-in s [:payoffs :delta-total])))
    (is (= 5 (get-in s [:payoffs :missing-count])))
    (is (map? (:payoff-basis-counts s)))
    (is (map? (:convergence-counts s)))
    (is (map? (:mechanism-status-counts s)))
    (is (map? (:equilibrium-status-counts s)))))
