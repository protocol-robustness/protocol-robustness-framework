(ns resolver-sim.protocols.protected-capital-test
  "Protected-capital compatibility fixture (spec section 29, candidate): the
   unchanged prf-capital-lifecycle kernel composed with the shared financial
   state, run through scenario.simulate."
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [prf.capital-lifecycle.transition :as lifecycle]
            [resolver-sim.economics.financial-commit :as fc]
            [resolver-sim.economics.protected-capital :as capital]
            [resolver-sim.protocols.shared-funds :as shared-funds]
            [resolver-sim.scenario.simulate :as simulate]))

(def scenario-file "examples/shared-capital/protected-capital-fixture.edn")
(defn- reference [] (edn/read-string (slurp scenario-file)))
(defn- run [scenario] (simulate/simulate shared-funds/protocol scenario))
(defn- status [r] (get-in r [:qualification :status]))
(defn- ledger [r] (get-in r [:replay-result :world :ledger]))
(defn- available [r account] (get-in r [:final-state :available account]))

(defn- ev [n action params]
  {:seq n :time (+ 1000 n) :agent "ops" :action action :params params})

(defn- scenario [id events & {:as extra}]
  (merge {:scenario-id id :schema-version "1.0" :initial-block-time 1000
          :agents [{:id "ops" :address "0x0P5"}]
          :protocol-params {:asset :SYNTH :accounts {"alice" 100 "bob" 60 "carol" 0}}
          :events (vec events)}
         extra))

(def reserve (ev 0 "capital-reserve" {:id "op-a" :account "alice" :amount 60
                                      :expires-at 5000 :now 1000}))
(def fund (ev 1 "capital-fund" {:id "op-a" :amount 60 :now 1001}))
(def activate (ev 2 "capital-activate" {:id "op-a" :members 2}))

(deftest reference-fixture-qualifies-and-reconciles
  (let [r (run (reference))]
    (is (= :completed (get-in r [:execution :status])))
    (is (= :qualified (status r)))
    (is (= {"alice" 0 "bob" 100 "carol" 35 "dave" 25} (get-in r [:final-state :available])))
    (is (= 160 (reduce + (vals (get-in r [:final-state :available])))) "capital is conserved")
    (is (= :passed (get-in r [:qualification :checks :capital-lifecycle-reconciles])))
    (testing "each rejection names the kernel's own reason"
      (is (= [{:seq 3 :action "transfer" :error :insufficient-spendable}
              {:seq 8 :action "capital-cancel" :error :lifecycle/operation-not-cancellable}
              {:seq 9 :action "capital-activate" :error :lifecycle/operation-not-funded}]
             (get-in r [:execution :rejected]))))
    (testing "terminal lifecycle states"
      (is (= "closed" (:status (:lifecycle (capital/lifecycle-value (ledger r) "op-a")))))
      (is (= "cancelled-refunded"
             (:status (:lifecycle (capital/lifecycle-value (ledger r) "op-b"))))))))

(deftest the-lifecycle-is-the-unchanged-kernel
  (testing "the committed lifecycle state equals a direct replay of the kernel"
    (let [r (run (scenario "direct" [reserve fund activate]))
          direct (reduce (fn [s c] (:state (lifecycle/transition s c)))
                         {:status "none"}
                         [{:type "reserve" :operation-id "op-a" :amount 60 :expires-at 5000
                           :now 1000 :authorized? true :asset-ref capital/asset-ref}
                          {:type "fund" :operation-id "op-a" :amount 60 :now 1001
                           :custody-received 60}
                          {:type "activate" :operation-id "op-a" :admitted? true
                           :basis {:basis-ref {:fixture-ref "basis:op-a"} :operation-ref "op-a"
                                   :asset-ref capital/asset-ref :total 60 :member-count 2}}])
          committed (:lifecycle (capital/lifecycle-value (ledger r) "op-a"))]
      (is (= :qualified (status r)))
      (is (= (select-keys direct (keys direct)) (select-keys committed (keys direct)))))))

(deftest partial-commitment-leaves-uncommitted-capital-movable
  (let [r (run (scenario "movable"
                         [reserve
                          (ev 1 "transfer" {:from "alice" :to "bob" :amount 40})
                          (ev 2 "transfer" {:from "alice" :to "bob" :amount 1})]
                         :expected-errors [{:seq 2 :action "transfer" :error :insufficient-spendable}]))]
    (is (= :qualified (status r)))
    (is (= 60 (available r "alice")) "40 moved; the 60 left is the reserved commitment")
    (is (= 0 (get-in r [:final-state :exposure :accounts "alice" :spendable])))
    (is (= 60 (get-in r [:final-state :reservations "capital-reservation:op-a" :remaining])))))

(deftest a-second-exclusive-commitment-cannot-reuse-the-same-capital
  (let [r (run (scenario "competing"
                         [reserve (ev 1 "capital-reserve" {:id "op-x" :account "alice" :amount 60
                                                           :expires-at 5000 :now 1001})]
                         :expected-errors [{:seq 1 :action "capital-reserve"
                                            :error :insufficient-spendable}]))]
    (is (= :qualified (status r)))
    (is (nil? (capital/lifecycle-value (ledger r) "op-x")) "the lifecycle left no state")))

(deftest kernel-refusals-commit-nothing
  (let [cases
        [["custody delta" [reserve (ev 1 "capital-fund" {:id "op-a" :amount 60 :now 1001
                                                         :custody-received 59})]
          :lifecycle/custody-delta-mismatch]
         ["unadmitted basis" [reserve fund (ev 2 "capital-activate" {:id "op-a" :members 2
                                                                     :admitted? false})]
          :lifecycle/basis-not-admitted]
         ["wrong funding amount" [reserve (ev 1 "capital-fund" {:id "op-a" :amount 50 :now 1001
                                                                :custody-received 50})]
          :lifecycle/funding-amount-mismatch]
         ["withdrawal beyond liability" [reserve fund activate
                                         (ev 3 "capital-withdraw" {:id "op-a" :entitlement-id "e1"
                                                                   :amount 61 :to "carol"})]
          :lifecycle/liability-exceeded]
         ["close with liability outstanding" [reserve fund activate (ev 3 "capital-close" {:id "op-a"})]
          :lifecycle/liability-outstanding]
         ["unknown operation" [reserve (ev 1 "capital-fund" {:id "op-zz" :amount 1 :now 1})]
          :unknown-lifecycle-operation]]]
    (doseq [[label events error] cases]
      (testing label
        (let [last-seq (:seq (last events))
              base (run (scenario "base" (butlast events)))
              r (run (scenario label events
                               :expected-errors [{:seq last-seq :action (:action (last events))
                                                  :error error}]))]
          (is (= :qualified (status r)) label)
          (is (= (get-in base [:final-state :state-root]) (get-in r [:final-state :state-root]))
              "the refused step changed nothing"))))))

(deftest an-entitlement-cannot-be-claimed-twice
  (let [w (fn [n id] (ev n "capital-withdraw" {:id "op-a" :entitlement-id id :amount 10 :to "carol"}))
        r (run (scenario "dup" [reserve fund activate (w 3 "e1") (w 4 "e1")]
                         :expected-errors [{:seq 4 :action "capital-withdraw"
                                            :error :lifecycle/entitlement-already-claimed}]))]
    (is (= :qualified (status r)))
    (is (= 10 (available r "carol")))))

(deftest expiry-and-release-restore-spendable-capital
  (doseq [[label close-event] [["release" (ev 1 "capital-release" {:id "op-a"})]
                               ["expire" (ev 1 "capital-expire" {:id "op-a" :now 6000})]]]
    (let [r (run (scenario label [reserve close-event
                                  (ev 2 "transfer" {:from "alice" :to "bob" :amount 100})]))]
      (is (= :qualified (status r)) label)
      (is (= 0 (available r "alice")) label))))

(deftest deterministic-and-replay-verifiable
  (let [a (run (reference)) b (run (reference))]
    (is (= (:final-state a) (:final-state b)))
    (is (:valid? (fc/verify (ledger a))))
    (is (not (:valid? (fc/verify (update-in (ledger a) [:log 3 :effects 0 :amount] inc)))))))

(deftest tampering-with-either-side-is-detected
  (let [l (ledger (run (scenario "t" [reserve fund activate])))]
    (is (true? (:capital-lifecycle-reconciles (capital/invariant-status (:state l)))))
    (testing "hold drained behind the lifecycle"
      (is (false? (:capital-lifecycle-reconciles
                   (capital/invariant-status
                    (assoc-in (:state l) [:holds "capital-hold:op-a" :remaining] 1))))))
    (testing "lifecycle rewritten behind the hold"
      (is (false? (:capital-lifecycle-reconciles
                   (capital/invariant-status
                    (assoc-in (:state l) [:mechanisms "capital-lifecycle:op-a" :value :lifecycle
                                          :liability-remaining] 1))))))))
