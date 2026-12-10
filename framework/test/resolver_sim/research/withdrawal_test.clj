(ns resolver-sim.research.withdrawal-test
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.edn :as edn]
            [resolver-sim.use-cases.registry :as use-cases]
            [resolver-sim.research.withdrawal :as withdrawal]))

(deftest six-orders-conserve-capital-and-expose-fcfs-order-dependence
  (let [comparisons (withdrawal/all-orders withdrawal/reference-case)
        protected (map :protected comparisons)
        baseline (map :baseline comparisons)]
    (is (= 6 (count comparisons)))
    (is (= #{[35 21 14]}
           (set (map (fn [r] (mapv #(get-in r [:rows % :funded-entitlement])
                                    [:alice :bob :carol])) protected))))
    (is (= #{70} (set (map :liability protected))))
    (is (= #{10} (set (map :restricted-cash protected))))
    (is (= #{30} (set (map :unmet-request protected))))
    (is (= 6 (count (set (map :order comparisons)))))
    (is (every? #(= 70 (:liability %)) baseline))
    (is (every? #(= 10 (:restricted-cash %)) baseline))
    (is (every? #(true? (get-in % [:accounting :baseline :valid?])) comparisons))
    (is (every? #(true? (get-in % [:accounting :protected :valid?])) comparisons))
    (is (every? #(zero? (reduce + (vals (:exact-owner-payment-delta %)))) comparisons))
    (is (every? #(zero? (:liability-delta %)) comparisons))))

(deftest fcfs-and-protected-models-bind-the-same-state
  (let [{:keys [baseline protected]} (first (withdrawal/all-orders withdrawal/reference-case))
        alice-first (:baseline (first (withdrawal/all-orders withdrawal/reference-case)))
        protected (withdrawal/protected-allocation withdrawal/reference-case)]
    (is (= (:liability alice-first) (:liability protected)))
    (is (= (:restricted-cash alice-first) (:restricted-cash protected)))
    (is (= :first-come-first-served (:policy alice-first)))
    (is (= :protected-pro-rata (:policy protected)))
    (is (not= (:rows baseline) (:rows protected)))))

(deftest largest-remainder-owner-split-gain-is-reproduced
  (let [{:keys [baseline-owner aggregate] :as split}
        (withdrawal/split-owner 2 2 [1 1] [1])]
    (is (= 1 baseline-owner))
    (is (= 2 aggregate))
    (is (= 1 (- aggregate baseline-owner)))
    (is (= [1 1] (:subclaims split)))))

(deftest recovery-is-explicit-and-credits-cannot-be-reapplied
  (let [starting {:rows {:alice {:requested 50 :funded-entitlement 35}
                         :bob {:requested 30 :funded-entitlement 21}
                         :carol {:requested 20 :funded-entitlement 14}}
                 :credited {:alice 0 :bob 0 :carol 0}}
        fixed (withdrawal/account-recovery (assoc starting :policy :fixed-entitlement)
                                           :recovery/one 10)
        rolling (withdrawal/account-recovery (assoc starting :policy :rolling-residual)
                                             :recovery/one 10)
        rolling-again (withdrawal/account-recovery rolling :recovery/one 10)]
    (is (= 0 (:recovery-paid fixed)))
    (is (= 10 (:recovery-unapplied fixed)))
    (is (= 10 (:recovery-paid rolling)))
    (is (= 0 (:recovery-unapplied rolling)))
    (is (true? (:recovery-replayed? rolling-again)))
    (is (= (:credited rolling) (:credited rolling-again)))
    (is (thrown? Exception (withdrawal/account-recovery rolling :recovery/one 11)))))

(deftest invalid-orders-and-non-conserving-cases-fail-closed
  (is (thrown? Exception
               (withdrawal/fcfs-allocation withdrawal/reference-case
                                           [:alice :alice :carol])))
  (is (thrown? Exception
               (withdrawal/protected-allocation
                (assoc withdrawal/reference-case :gross 79)))))

(deftest zero-liquidity-produces-zero-funded-entitlements
  (let [result (withdrawal/protected-allocation
                (assoc withdrawal/reference-case :gross 10 :available 0 :restricted 10))]
    (is (= 0 (:liability result)))
    (is (= 100 (:unmet-request result)))
    (is (every? zero? (map :funded-entitlement (vals (:rows result)))))
    (is (= 10 (:restricted-cash result)))))

(deftest registered-use-case-and-wd-coverage-are-explicit
  (let [registry (use-cases/load-use-case-registry
                  "examples/researcher-accountability-registry.edn")
        casebook (edn/read-string
                  (slurp "examples/researcher-incentive/eas-08/cases.edn"))
        coverage (:scenario-coverage casebook)
        withdrawal (some #(when (= :research/withdrawal (:concept/id %)) %)
                         (:use-cases registry))]
    (is (= 3 (:use-case-registry/count registry)))
    (is (= #{:research/withdrawal :research/accountable-withdrawal
             :user/pro-rata-allocation}
           (set (map :concept/id (:use-cases registry)))))
    (is (= #{:prf/pro-rata-allocation}
           (set (map :capability/id
                     (:use-case/allowed-capabilities withdrawal)))))
    (is (= (set (map #(keyword (format "WD-%02d" %)) (range 1 16)))
           (set (map :id coverage))))
    (is (= :unsupported (:status (nth coverage 12))))
    (is (= :composition-pending-eas-06 (:status (nth coverage 14))))))

(defn- settlement-fixture []
  (withdrawal/settlement-state
   {:cash 70 :restricted 10 :operation-root :root/current
    :rows {:alice {:funded-entitlement 35}
           :bob {:funded-entitlement 21}
           :carol {:funded-entitlement 14}}}))

(defn- request
  [overrides]
  (merge {:id :payment/alice-1 :owner :alice :recipient :alice :amount 20
          :basis-root :root/current :authorized? true :transfer-result :success}
         overrides))

(deftest failed-transfer-keeps-funded-claim-for-a-valid-retry
  (let [state (settlement-fixture)
        failed (withdrawal/settle state (request {:transfer-result :failed}))
        retry (withdrawal/settle (:state failed) (request {}))]
    (is (= :transfer-failed (:status failed)))
    (is (= state (:state failed)))
    (is (= :paid (:status retry)))
    (is (= 50 (get-in retry [:state :cash])))
    (is (= 20 (get-in retry [:state :paid :alice])))
    (is (= 10 (get-in retry [:state :restricted])))))

(deftest stale-unauthorised-wrong-owner-overclaim-and-reserve-spend-reject
  (let [state (settlement-fixture)
        attempts [(request {:id :payment/stale :basis-root :root/stale})
                  (request {:id :payment/unauthorized :authorized? false})
                  (request {:id :payment/wrong-owner :recipient :bob})
                  (request {:id :payment/overclaim :amount 36})]]
    (is (= [:stale-basis :unauthorized :wrong-recipient :overclaim]
           (mapv (fn [attempt]
                   (:reason (withdrawal/settle state attempt))) attempts)))
    (is (every? #(= state (:state (withdrawal/settle state %))) attempts))
    (is (= 10 (:restricted state)))))

(deftest duplicate-payment-is-idempotent-and-conflicts-fail-closed
  (let [state (settlement-fixture)
        paid (withdrawal/settle state (request {}))
        replay (withdrawal/settle (:state paid) (request {}))
        conflict (withdrawal/settle (:state paid) (request {:amount 21}))]
    (is (= :paid (:status paid)))
    (is (= :replayed (:status replay)))
    (is (= (:state paid) (:state replay)))
    (is (= :conflicting-replay (:reason conflict)))
    (is (= 20 (get-in paid [:state :paid :alice])))))

(deftest conservation-does-not-hide-restricted-capital-spend
  (let [valid (withdrawal/accounting-check
               {:opening-available 70 :opening-restricted 10 :credits 0
                :payments 70 :closing-available 0 :closing-restricted 10})
        restricted-spend (withdrawal/accounting-check
                          {:opening-available 70 :opening-restricted 10 :credits 0
                           :payments 75 :closing-available 5 :closing-restricted 10})]
    (is (:valid? valid))
    (is (= 0 (:available-delta valid)))
    (is (= 0 (:restricted-delta valid)))
    ;; Gross conservation passes for the mutant (80 = 75 + 5), but the
    ;; independently checked available pool is exceeded by five.
    (is (= [:available-cash-not-conserved :unfunded-payment]
           (:errors restricted-spend)))
    (is (false? (:valid? restricted-spend)))))
