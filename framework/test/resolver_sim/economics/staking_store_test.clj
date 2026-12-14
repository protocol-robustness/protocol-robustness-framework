(ns resolver-sim.economics.staking-store-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.economics.staking :as staking]
            [resolver-sim.economics.staking-store :as store]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.transaction.ordering :as ordering]))

(def root-a (str "sha256:" (apply str (repeat 64 "a"))))
(def root-b (str "sha256:" (apply str (repeat 64 "b"))))
(def root-c (str "sha256:" (apply str (repeat 64 "c"))))
(def operator {:principal/kind :pseudonym :principal/ref "operator:7"})
(def beneficiary {:principal/kind :commitment :principal/ref "withdrawal:7"})

(defn policy []
  (:policy (staking/build-policy
            {:application-root root-a :id :store-test-v1 :asset :SYNTH
             :authority-root root-c :withdrawal-beneficiary beneficiary
             :slash-destination :reserve/slashed
             :outcome-dispositions {:breached :slash :fulfilled :release}})))

(defn position []
  (:position
   (staking/post
    {:position/id "store-position-1" :application/root root-a
     :principal operator :funder operator :asset :SYNTH :amount 1000
     :policy (policy) :operation/id "post-store-1"
     :custody {:custody/basis :modeled :application/root root-a
               :position/id "store-position-1"
               :policy/root (:policy/root (policy))
               :custody/asset :SYNTH :custody/amount 1000
               :custody/proof-root root-b
               :custody/position-ref "custody:store-position-1"}})))

(defn- withdraw-command [position operation-id amount & [expected-version]]
  (let [predecessor-root (:position/root position)
        input-root (staking/operation-root
                    {:position/root predecessor-root :amount amount
                     :operation/id operation-id :operation/kind :withdraw})]
    {:operation/id operation-id
     :operation/input-root input-root
     :position/predecessor-root predecessor-root
     :expected-store-version expected-version
     :transition-fn #(staking/withdraw % {:amount amount
                                          :operation/id operation-id})}))

(defn- admitted-restriction [position]
  {:responsibility/admission-status :admitted
   :responsibility/admission-root root-c
   :application/root root-a
   :position/id (:position/id position)
   :policy/root (:policy/root position)
   :responsibility/root root-b
   :restriction/amount 600
   :principal/ref (:principal/ref (:principal position))
   :authority/root root-c})

(defn- restrict-command [position operation-id]
  (let [restriction-id "service-duty-1"
        admission (admitted-restriction position)
        input-root (staking/operation-root
                    {:position/root (:position/root position)
                     :restriction/id restriction-id
                     :responsibility/root root-b
                     :amount 600
                     :admission/root root-c
                     :operation/id operation-id
                     :operation/kind :restrict})]
    {:operation/id operation-id
     :operation/input-root input-root
     :position/predecessor-root (:position/root position)
     :transition-fn #(staking/restrict
                      % {:restriction/id restriction-id
                         :responsibility {:responsibility/root root-b}
                         :amount 600 :admission admission
                         :operation/id operation-id})}))

(defn- slash-command [position operation-id]
  (let [restriction-id "service-duty-1"
        outcome {:application/root root-a
                 :position/id (:position/id position)
                 :policy/root (:policy/root position)
                 :restriction/id restriction-id
                 :responsibility/root root-b
                 :outcome/kind :breached
                 :outcome/root root-a
                 :outcome/admission-status :admitted
                 :outcome/authority-root root-c
                 :outcome/admission-root root-c
                 :outcome/slash-amount 250}
        input-root (staking/operation-root
                    {:position/root (:position/root position)
                     :restriction/id restriction-id
                     :outcome/root root-a
                     :admission/root root-c
                     :slash-amount 250
                     :operation/id operation-id
                     :operation/kind :slash})]
    {:operation/id operation-id
     :operation/input-root input-root
     :position/predecessor-root (:position/root position)
     :transition-fn #(staking/settle-restriction
                      % {:restriction/id restriction-id :outcome outcome
                         :operation/id operation-id})}))

(deftest fenced-commit-publishes-position-effects-and-receipt-together
  (let [initial (position)
        state (store/new-store initial)
        command (withdraw-command initial "withdraw-1" 100)
        committed (store/execute! state command)
        receipt (:receipt committed)]
    (is (= :committed (:status committed)))
    (is (= 900 (:stake/amount (store/current-position state))))
    (is (= 1 (count (store/committed-effects state))))
    (is (= (:position/root (:position committed))
           (:position/successor-root receipt)))
    (is (:valid? (ordering/verify-ordering
                  (:receipt/transaction-ordering receipt))))
    (is (store/valid-receipt? receipt))
    (let [tampered (assoc-in receipt
                             [:receipt/store-state-after :staking/effects 0 :effect/amount]
                             999)
          tampered (assoc tampered :receipt/root (store/receipt-root tampered))]
      (is (false? (store/valid-receipt? tampered))))
    (is (= 1 (store/store-version state)))

    (testing "an identical retry returns the committed result without reapplying effects"
      (let [replay (store/execute! state command)]
        (is (= :idempotent-replay (:status replay)))
        (is (= receipt (:receipt replay)))
        (is (= 1 (count (store/committed-effects state))))
        (is (= 1 (store/store-version state)))))

    (testing "reusing an operation ID with different input is rejected"
      (let [conflict (store/execute! state
                                     (withdraw-command
                                      initial "withdraw-1" 200))]
        (is (= :rejected (:status conflict)))
        (is (= :operation-id-conflict (:reason conflict)))
        (is (= 1 (count (store/committed-effects state))))))

    (testing "a stale predecessor and stale version cannot commit"
      (let [stale-root (store/execute! state
                                       (withdraw-command initial "withdraw-stale" 50))
            stale-version (store/execute! state
                                          (withdraw-command
                                           (:position committed) "withdraw-v0" 50 0))]
        (is (= :rejected (:status stale-root)))
        (is (= :stale-predecessor (:reason stale-root)))
        (is (= :contention (:status stale-version)))
        (is (= 1 (count (store/committed-effects state))))))))

(deftest concurrent-commands-for-one-predecessor-have-one-winner
  (let [initial (position)
        state (store/new-store initial)
        command-a (withdraw-command initial "withdraw-a" 100)
        command-b (withdraw-command initial "withdraw-b" 100)
        results (mapv deref [(future (store/execute! state command-a))
                             (future (store/execute! state command-b))])
        statuses (frequencies (map :status results))]
    (is (= 1 (get statuses :committed 0)))
    (is (= 1 (get statuses :rejected 0)))
    (is (= :stale-predecessor
           (:reason (first (filter #(= :rejected (:status %)) results)))))
    (is (= 900 (:stake/amount (store/current-position state))))
    (is (= 1 (count (store/committed-effects state))))
    (is (= 1 (store/store-version state)))
    (is (ref/valid-sha256-ref? (store/last-transaction-hash state)))))

(deftest concurrent-identical-retry-returns-one-committed-receipt
  (let [initial (position)
        state (store/new-store initial)
        command (withdraw-command initial "withdraw-identical" 100 0)
        results (mapv deref [(future (store/execute! state command))
                             (future (store/execute! state command))])]
    (is (= #{:committed :idempotent-replay} (set (map :status results))))
    (is (= 1 (count (store/committed-effects state))))
    (is (= 1 (store/store-version state)))
    (is (= 900 (:stake/amount (store/current-position state))))
    (is (= (:receipt (first results)) (:receipt (second results))))
    (is (store/valid-receipt? (:receipt (first results))))))

(deftest admitted-slash-commits-effect-and-terminal-outcome-in-one-receipt
  (let [state (store/new-store (position))
        restricted (store/execute! state
                                   (restrict-command (store/current-position state)
                                                     "restrict-duty"))
        settled (store/execute! state
                                (slash-command (store/current-position state)
                                               "slash-duty"))
        receipt (:receipt settled)]
    (is (= :committed (:status restricted)))
    (is (= :committed (:status settled)))
    (is (= 750 (:stake/amount (store/current-position state))))
    (is (= 250 (:stake/slashed-total (store/current-position state))))
    (is (= :slash (:receipt/disposition receipt)))
    (is (= root-a (:receipt/terminal-outcome-root receipt)))
    (is (= :active (:receipt/position-status receipt)))
    (is (= 1 (count (store/committed-effects state))))
    (is (store/valid-receipt? receipt))))
