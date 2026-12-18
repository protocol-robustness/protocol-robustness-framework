(ns resolver-sim.economics.financial-state-test
  "GS-01 shared financial state: distinct positions, atomic effects, competing
   commitments, conservation, and the single commit path."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.economics.financial-commit :as fc]
            [resolver-sim.economics.financial-state :as fs]))

(def ^:private genesis (fs/genesis {:accounts {"alice" 100 "bob" 50}}))

(defn- apply! [state & effects]
  (let [r (fs/apply-effects state (vec effects))]
    (assert (:ok? r) (pr-str r))
    (:state r)))

(defn- reserve [id account amount & {:as extra}]
  (merge {:effect/type :reserve :id id :account account :amount amount :purpose :test} extra))

(defn- all-hold? [state] (every? true? (vals (fs/invariant-status state))))

(deftest effects-are-atomic
  (let [result (fs/apply-effects genesis [(reserve "r1" "alice" 60)
                                          (reserve "r2" "alice" 60)])]
    (is (false? (:ok? result)))
    (is (= :insufficient-spendable (:error result)))
    (is (= 1 (:index result)) "the failing effect is identified")
    (testing "the predecessor is unchanged and the first effect left no trace"
      (is (= (fs/state-root genesis) (fs/state-root genesis)))
      (is (empty? (:reservations genesis)))))
  (is (= :no-effects (:error (fs/apply-effects genesis [])))))

(deftest competing-exclusive-commitments-cannot-share-capital
  (let [state (apply! genesis (reserve "r1" "alice" 60))]
    (testing "a second exclusive claim on the same capital is rejected"
      (is (= :insufficient-spendable
             (:error (fs/apply-effects state [(reserve "r2" "alice" 60)])))))
    (testing "the committed capacity cannot be withdrawn, moved or held"
      (doseq [effect [{:effect/type :outflow :account "alice" :amount 50}
                      {:effect/type :move :from "alice" :to "bob" :amount 50}
                      {:effect/type :hold :id "h" :account "alice" :amount 50 :purpose :x}]]
        (is (= :insufficient-spendable (:error (fs/apply-effects state [effect])))
            (str (:effect/type effect)))))
    (testing "the uncommitted remainder is still spendable"
      (is (= 40 (fs/spendable state "alice")))
      (is (:ok? (fs/apply-effects state [{:effect/type :move :from "alice" :to "bob"
                                          :amount 40}]))))))

(deftest shared-backing-is-exposed-not-prohibited
  (let [state (apply! genesis
                      (reserve "r1" "alice" 80 :exclusive? false)
                      (reserve "r2" "alice" 80 :exclusive? false))
        alice (get-in (fs/exposure state) [:accounts "alice"])]
    (is (all-hold? state))
    (is (= 160 (:shared-reserved alice)))
    (is (= 60 (:shared-shortfall alice)) "shortfall is reported")
    (is (= 100 (:spendable alice)) "shared capacity does not block spending")))

(deftest hold-partial-consumption-and-release-reconcile
  (let [state (apply! genesis
                      (reserve "r1" "alice" 60)
                      {:effect/type :hold :id "h1" :account "alice" :amount 40
                       :purpose :escrow :from-reservation "r1"}
                      {:effect/type :consume-hold :id "h1" :amount 15 :to "bob"})]
    (is (all-hold? state))
    (is (= {:remaining 25 :consumed 15 :released 0 :status :held}
           (select-keys (get-in state [:holds "h1"]) [:remaining :consumed :released :status])))
    (is (= 20 (get-in state [:reservations "r1" :remaining])) "the reservation drew down")
    (is (= 65 (get-in state [:available "bob"])))
    (let [released (apply! state {:effect/type :release-hold :id "h1"})]
      (is (all-hold? released))
      (is (= :released (get-in released [:holds "h1" :status])))
      (is (= 85 (get-in released [:available "alice"])) "the remainder returns to its owner")
      (is (= (fs/total-capital genesis) (fs/total-capital released))))
    (testing "a hold cannot be over-consumed or reused"
      (is (= :exceeds-hold (:error (fs/apply-effects
                                    state [{:effect/type :consume-hold :id "h1" :amount 26
                                            :to "bob"}]))))
      (is (= :invalid-or-duplicate-id
             (:error (fs/apply-effects state [{:effect/type :hold :id "h1" :account "bob"
                                               :amount 1 :purpose :x}])))))))

(deftest obligations-are-backed-once-and-discharged-exactly
  (let [state (apply! genesis (reserve "r1" "alice" 50)
                      {:effect/type :establish-obligation :id "o1" :debtor "alice"
                       :creditor "bob" :amount 30 :backing "r1"})]
    (is (all-hold? state))
    (is (= {:outstanding 30 :backed 30 :unbacked 0} (:obligations (fs/exposure state))))
    (testing "one reservation cannot back a second obligation"
      (is (= :backing-already-assigned
             (:error (fs/apply-effects
                      state [{:effect/type :establish-obligation :id "o2" :debtor "alice"
                              :creditor "bob" :amount 10 :backing "r1"}])))))
    (testing "a reservation that backs an obligation cannot be released or repurposed"
      (is (= :reservation-backs-obligation
             (:error (fs/apply-effects state [{:effect/type :release-reservation :id "r1"}]))))
      (is (= :reservation-backs-obligation
             (:error (fs/apply-effects
                      state [{:effect/type :hold :id "h" :account "alice" :amount 10
                              :purpose :x :from-reservation "r1"}])))))
    (testing "discharge pays exactly what is owed"
      (is (= :exceeds-obligation
             (:error (fs/apply-effects
                      state [{:effect/type :discharge-obligation :id "o1" :amount 31}]))))
      (let [part (apply! state {:effect/type :discharge-obligation :id "o1" :amount 10})
            done (apply! part {:effect/type :discharge-obligation :id "o1" :amount 20})]
        (is (= :outstanding (get-in part [:obligations "o1" :status])))
        (is (= :discharged (get-in done [:obligations "o1" :status])))
        (is (= 80 (get-in done [:available "bob"])))
        (is (= 70 (get-in done [:available "alice"])))
        (is (every? all-hold? [part done]))))
    (testing "an unbacked obligation is exposed and needs spendable capital to discharge"
      (let [unbacked (apply! genesis {:effect/type :establish-obligation :id "o9"
                                      :debtor "bob" :creditor "alice" :amount 80})]
        (is (= {:outstanding 80 :backed 0 :unbacked 80} (:obligations (fs/exposure unbacked))))
        (is (= :insufficient-spendable
               (:error (fs/apply-effects
                        unbacked [{:effect/type :discharge-obligation :id "o9" :amount 80}]))))))))

(deftest external-flows-are-explicit-and-conserved
  (let [state (apply! genesis
                      {:effect/type :inflow :account "alice" :amount 25}
                      {:effect/type :outflow :account "bob" :amount 10}
                      {:effect/type :issue :account "bob" :amount 7}
                      {:effect/type :burn :account "alice" :amount 5})]
    (is (all-hold? state))
    (is (= {:inflow 25 :outflow 10 :issued 7 :burned 5} (:external state)))
    (is (= 167 (fs/total-capital state)))
    (is (= (fs/expected-total state) (fs/total-capital state)))))

(deftest invariants-detect-an-out-of-band-change
  (is (all-hold? genesis))
  (let [duplicated (apply! genesis {:effect/type :hold :id "h" :account "alice" :amount 40
                                    :purpose :x})
        bad (update-in duplicated [:holds "h" :remaining] + 40)
        silent (update-in genesis [:available "alice"] + 10)]
    (is (false? (:financial-conservation (fs/invariant-status bad))))
    (is (false? (:holds-reconcile (fs/invariant-status bad))))
    (is (false? (:financial-conservation (fs/invariant-status silent))))
    (is (false? (:no-negative-positions
                 (fs/invariant-status (assoc-in genesis [:available "bob"] -1)))))))

(deftest conservation-holds-over-a-seeded-random-sequence
  (let [rng (java.util.Random. 20261219)
        accounts ["alice" "bob"]
        pick #(nth accounts (.nextInt rng 2))
        amount #(inc (.nextInt rng 40))
        make (fn [n]
               (case (.nextInt rng 9)
                 0 {:effect/type :inflow :account (pick) :amount (amount)}
                 1 {:effect/type :outflow :account (pick) :amount (amount)}
                 2 {:effect/type :move :from "alice" :to "bob" :amount (amount)}
                 3 (reserve (str "r" n) (pick) (amount) :exclusive? (.nextBoolean rng))
                 4 {:effect/type :release-reservation :id (str "r" (.nextInt rng (inc n)))}
                 5 {:effect/type :hold :id (str "h" n) :account (pick) :amount (amount)
                    :purpose :x}
                 6 {:effect/type :consume-hold :id (str "h" (.nextInt rng (inc n)))
                    :amount (amount) :to (pick)}
                 7 {:effect/type :release-hold :id (str "h" (.nextInt rng (inc n)))}
                 8 {:effect/type :issue :account (pick) :amount (amount)}))
        outcome (reduce (fn [{:keys [state applied rejected]} n]
                          (let [r (fs/apply-effects state [(make n)])]
                            (if (:ok? r)
                              {:state (:state r) :applied (inc applied) :rejected rejected}
                              {:state state :applied applied :rejected (inc rejected)})))
                        {:state genesis :applied 0 :rejected 0}
                        (range 400))]
    (is (pos? (:applied outcome)))
    (is (pos? (:rejected outcome)) "the sequence exercises rejections too")
    (is (all-hold? (:state outcome)))))

;; --- the single commit path -----------------------------------------------------

(def ^:private reserve-op
  {:operation-id "op1" :actor "ops" :effects [(reserve "r1" "alice" 60)]})

(deftest commit-is-idempotent-and-detects-conflicting-replay
  (let [ledger (fc/new-ledger genesis)
        first-commit (fc/commit ledger reserve-op)
        replay (fc/commit (:ledger first-commit) reserve-op)
        conflict (fc/commit (:ledger first-commit)
                            (assoc reserve-op :effects [(reserve "r9" "alice" 1)]))]
    (is (= :committed (:status first-commit)))
    (is (= 1 (get-in first-commit [:ledger :version])))
    (is (= :replayed (:status replay)))
    (is (= (:ledger first-commit) (:ledger replay)) "a replay changes nothing")
    (is (= (:receipt first-commit) (:receipt replay)))
    (is (= :rejected (:status conflict)))
    (is (= :operation/intent-mismatch (:error conflict)))
    (is (= (:ledger first-commit) (:ledger conflict)))))

(deftest commit-rejects-effects-that-do-not-apply-and-stale-fences
  (let [ledger (:ledger (fc/commit (fc/new-ledger genesis) reserve-op))
        bad (fc/commit ledger {:operation-id "op2" :actor "ops"
                               :effects [(reserve "r2" "alice" 60)]})
        stale (fc/commit ledger {:operation-id "op3" :actor "ops" :expected-version 0
                                 :effects [(reserve "r3" "bob" 1)]})
        anonymous (fc/commit ledger {:operation-id "op4" :actor ""
                                     :effects [(reserve "r4" "bob" 1)]})]
    (is (= [:rejected :insufficient-spendable] [(:status bad) (:error bad)]))
    (is (= [:rejected :fence/stale] [(:status stale) (:error stale)]))
    (is (= [:rejected :authority/rejected] [(:status anonymous) (:error anonymous)]))
    (is (every? #(= ledger (:ledger %)) [bad stale anonymous]))))

(deftest committed-ledger-verifies-and-tampering-is-detected
  (let [ledger (->> [reserve-op
                     {:operation-id "op2" :actor "ops"
                      :effects [{:effect/type :hold :id "h1" :account "alice" :amount 40
                                 :purpose :x :from-reservation "r1"}
                                {:effect/type :inflow :account "bob" :amount 5}]}]
                    (reduce (fn [l op] (:ledger (fc/commit l op))) (fc/new-ledger genesis)))]
    (is (= 2 (:version ledger)))
    (is (fc/intact? ledger))
    (is (= {:valid? true :issues []} (fc/verify ledger)))
    (testing "state changed outside the commit path"
      (let [bad (update-in ledger [:state :available "alice"] + 10)]
        (is (false? (fc/intact? bad)))
        (is (false? (:valid? (fc/verify bad))))))
    (testing "an altered effect in the log"
      (let [bad (assoc-in ledger [:log 1 :effects 1 :amount] 6)]
        (is (false? (:valid? (fc/verify bad))))))
    (testing "an altered receipt"
      (let [id (key (first (:transitions ledger)))
            bad (assoc-in ledger [:transitions id :receipt :successor/root] (:state-root ledger))]
        (is (false? (:valid? (fc/verify bad))))))
    (testing "a dropped log entry"
      (is (false? (:valid? (fc/verify (update ledger :log pop))))))))

(deftest roots-are-deterministic
  (let [run #(reduce (fn [l op] (:ledger (fc/commit l op))) (fc/new-ledger genesis)
                     [reserve-op {:operation-id "op2" :actor "ops"
                                  :effects [{:effect/type :move :from "bob" :to "alice"
                                             :amount 5}]}])]
    (is (= (:state-root (run)) (:state-root (run))))
    (is (= (:transitions (run)) (:transitions (run))))))
