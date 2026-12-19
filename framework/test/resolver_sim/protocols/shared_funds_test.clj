(ns resolver-sim.protocols.shared-funds-test
  "GS-01 acceptance: a deterministic non-Sew application runs shared financial
   operations through the generic simulate wrapper, preserves the financial
   invariants and detects an injected cross-mechanism accounting defect."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.protocols.shared-funds :as shared-funds]
            [resolver-sim.scenario.simulate :as simulate]))

(defn- event [seq-no action params]
  {:seq seq-no :time (+ 1000 seq-no) :agent "ops" :action action :params params})

(defn- scenario [id events & {:as extra}]
  (merge {:scenario-id id :schema-version "1.0" :initial-block-time 1000
          :agents [{:id "ops" :address "0xOPS"}]
          :protocol-params {:accounts {"alice" 100 "bob" 50}}
          :events (vec events)}
         extra))

(defn- run [id events & extra]
  (simulate/simulate shared-funds/protocol (apply scenario id events extra)))

(def ^:private all-checks
  {:financial-conservation :passed :no-negative-positions :passed
   :exclusive-capital-not-overcommitted :passed :holds-reconcile :passed
   :obligations-reconcile :passed :commit-path-intact :passed
   :staking-reconciles :passed :bond-reconciles :passed :capital-lifecycle-reconciles :passed :ledger-replay-verifies :passed})

(def ^:private mixed-mechanisms
  [(event 0 "reserve" {:id "r1" :account "alice" :amount 60 :purpose :escrow})
   (event 1 "hold" {:id "h1" :account "alice" :amount 40 :from-reservation "r1"})
   (event 2 "consume-hold" {:id "h1" :amount 15 :to "bob"})
   (event 3 "release-hold" {:id "h1"})
   (event 4 "establish-obligation" {:id "o1" :debtor "bob" :creditor "alice" :amount 30})
   (event 5 "discharge-obligation" {:id "o1" :amount 30})
   (event 6 "deposit" {:account "bob" :amount 10})
   (event 7 "withdraw" {:account "alice" :amount 20})])

(deftest several-mechanisms-share-one-financial-state
  (let [result (run "mixed" mixed-mechanisms)]
    (is (= :completed (get-in result [:execution :status])))
    (is (= :pass (get-in result [:execution :outcome])))
    (is (= :qualified (get-in result [:qualification :status])))
    (is (= all-checks (get-in result [:qualification :checks])))
    (is (= 8 (get-in result [:final-state :version])) "every action took the one commit path")
    (is (= {:inflow 10 :outflow 20 :issued 0 :burned 0}
           (get-in result [:final-state :external])))
    (is (= {"alice" 95 "bob" 45} (get-in result [:final-state :available])))))

(deftest competing-commitments-are-rejected-for-the-intended-reason
  (let [events [(event 0 "reserve" {:id "r1" :account "alice" :amount 60})
                (event 1 "reserve" {:id "r2" :account "alice" :amount 60})
                (event 2 "withdraw" {:account "alice" :amount 50})]
        unexpected (run "competing-unexpected" events)
        expected (run "competing-expected" events
                      :expected-errors [{:seq 1 :action "reserve" :error :insufficient-spendable}
                                        {:seq 2 :action "withdraw" :error :insufficient-spendable}])]
    (testing "an unexpected rejection does not qualify"
      (is (= :not-qualified (get-in unexpected [:qualification :status]))))
    (testing "the intended rejections qualify, and nothing was assigned twice"
      (is (= :qualified (get-in expected [:qualification :status])))
      (is (= 1 (get-in expected [:final-state :version])))
      (is (= {"alice" 100 "bob" 50} (get-in expected [:final-state :available])))
      (is (= 60 (get-in expected [:final-state :exposure :accounts "alice"
                                  :exclusively-reserved]))))))

(deftest shared-backing-is-exposed-through-the-public-state
  (let [result (run "shared" [(event 0 "reserve" {:id "r1" :account "alice" :amount 80
                                                  :exclusive? false})
                              (event 1 "reserve" {:id "r2" :account "alice" :amount 80
                                                  :exclusive? false})])]
    (is (= :qualified (get-in result [:qualification :status])))
    (is (= 60 (get-in result [:final-state :exposure :accounts "alice" :shared-shortfall])))))

(deftest dependent-effects-apply-atomically
  (let [steps [{:action "reserve" :params {:id "r1" :account "alice" :amount 60}}
               {:action "hold" :params {:id "h1" :account "alice" :amount 40
                                        :from-reservation "r1"}}]
        ok (run "atomic-ok" [(event 0 "atomic" {:steps steps})])
        failing (run "atomic-fails"
                     [(event 0 "deposit" {:account "bob" :amount 1})
                      (event 1 "atomic" {:steps (conj steps
                                                      {:action "reserve"
                                                       :params {:id "r2" :account "alice"
                                                                :amount 500}})})]
                     :expected-errors [{:seq 1 :action "atomic" :error :insufficient-spendable}])]
    (is (= 1 (get-in ok [:final-state :version])) "two dependent effects, one transition")
    (is (= 40 (get-in ok [:final-state :holds "h1" :remaining])))
    (testing "one failing step rejects them all"
      (is (= :qualified (get-in failing [:qualification :status])))
      (is (= 1 (get-in failing [:final-state :version])) "only the deposit committed")
      (is (= {} (get-in failing [:final-state :reservations])))
      (is (= {} (get-in failing [:final-state :holds]))))))

(deftest repeated-operations-are-idempotent
  (let [deposit {:operation-id "dep-1" :account "bob" :amount 10}
        twice (run "idempotent" [(event 0 "deposit" deposit) (event 1 "deposit" deposit)])
        once (run "once" [(event 0 "deposit" deposit)])
        conflicting (run "conflicting"
                         [(event 0 "deposit" deposit)
                          (event 1 "deposit" (assoc deposit :amount 99))]
                         :expected-errors [{:seq 1 :action "deposit"
                                            :error :operation/intent-mismatch}])]
    (is (= :qualified (get-in twice [:qualification :status])))
    (is (= 1 (get-in twice [:final-state :version])) "the replay committed nothing new")
    (is (= (get-in once [:final-state :state-root]) (get-in twice [:final-state :state-root])))
    (is (= 60 (get-in twice [:final-state :available "bob"])) "the deposit applied once")
    (testing "the same operation id with different effects is rejected"
      (is (= :qualified (get-in conflicting [:qualification :status])))
      (is (= 60 (get-in conflicting [:final-state :available "bob"]))))))

(deftest injected-cross-mechanism-defects-are-detected
  (let [hold (event 0 "hold" {:id "h1" :account "alice" :amount 40 :purpose :escrow})
        duplicate (run "defect-duplicate" [hold (event 1 "defect-duplicate-backing"
                                                       {:hold "h1" :amount 40})])
        silent (run "defect-silent" [hold (event 1 "defect-silent-credit"
                                                 {:account "bob" :amount 25})])]
    (doseq [[label result] {:duplicate-backing duplicate :silent-credit silent}]
      (testing label
        (is (= :halted (get-in result [:execution :status])))
        (is (= :not-qualified (get-in result [:qualification :status])))
        (is (= :failed (get-in result [:qualification :checks :financial-conservation])))
        (is (= :failed (get-in result [:qualification :checks :commit-path-intact])))
        (is (not (contains? result :final-state)) "a halted run reports no final state")
        (is (= 1 (get-in result [:last-valid-state :version])))))
    (is (= :failed (get-in duplicate [:qualification :checks :holds-reconcile])))))

(deftest runs-are-reproducible
  (let [a (run "repeat" mixed-mechanisms)
        b (run "repeat" mixed-mechanisms)]
    (is (= (get-in a [:final-state :state-root]) (get-in b [:final-state :state-root])))
    (is (= (:final-state a) (:final-state b)))))
