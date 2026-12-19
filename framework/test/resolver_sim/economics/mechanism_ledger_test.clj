(ns resolver-sim.economics.mechanism-ledger-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.economics.appeal-bond :as bond]
            [resolver-sim.economics.financial-commit :as commit]
            [resolver-sim.economics.financial-state :as fs]
            [resolver-sim.economics.mechanism-ledger :as ml]
            [resolver-sim.economics.staking :as staking]
            [resolver-sim.economics.staking-test :as st]))

(def root-a st/root-a)
(def root-b st/root-b)
(def root-c st/root-c)
(def challenger {:principal/kind :pseudonym :principal/ref "anon:challenge-17"})
(def refund-to {:principal/kind :commitment :principal/ref "refund-credential:8f"})

(defn ledger
  ([] (ledger {}))
  ([extra]
   (commit/new-ledger
    (fs/genesis {:asset :SYNTH
                 :accounts (merge {"operator:7" 2000 "withdrawal:7" 100
                                   "anon:challenge-17" 600 "refund-credential:8f" 0
                                   :reserve/accountability 0 :reserve/research 0
                                   :fees 0}
                                  extra)}))))

(defn opts [id] {:operation-id id :actor "app:test"})

(defn stake-args []
  {:position/id "position-7" :application/root root-a
   :principal st/operator :funder st/operator :asset :SYNTH :amount 1000
   :policy (st/policy) :operation/id "post-7"
   :custody {:custody/basis :modeled :application/root root-a
             :position/id "position-7" :policy/root (:policy/root (st/policy))
             :custody/asset :SYNTH :custody/amount 1000
             :custody/proof-root root-b :custody/position-ref "custody:position-7"}})

(defn top-up-args [amount]
  {:amount amount :funder st/beneficiary :operation/id "top-up-1"
   :custody {:custody/basis :modeled :application/root root-a
             :position/id "position-7" :policy/root (:policy/root (st/policy))
             :custody/position-ref "custody:position-7"
             :custody/asset :SYNTH :custody/amount amount :custody/proof-root root-c}})

(defn restrict-args []
  {:restriction/id "availability-epoch-1" :responsibility (st/accepted-responsibility)
   :amount 600 :admission (st/admission) :operation/id "restrict-1"})

(defn posted []
  (:ledger (ml/stake-post (ledger) (stake-args) (opts "op-1"))))

(defn invariants-hold? [l]
  (and (every? true? (vals (fs/invariant-status (:state l))))
       (every? true? (vals (ml/invariant-status (:state l))))
       (commit/intact? l)
       (:valid? (commit/verify l))))

(deftest staking-post-moves-capital-and-position-in-one-transition
  (let [r (ml/stake-post (ledger) (stake-args) (opts "op-1"))
        l (:ledger r)]
    (is (= :committed (:status r)))
    (is (= 1 (:version l)))
    (is (= 1000 (get-in l [:state :available "operator:7"])))
    (is (= 1000 (get-in l [:state :holds "staking-hold:position-7" :remaining])))
    (is (= 1000 (:stake/amount (ml/mechanism-value l :staking "position-7"))))
    (is (invariants-hold? l))
    (testing "an exact replay is idempotent"
      (let [again (ml/stake-post l (stake-args) (opts "op-1"))]
        (is (= :replayed (:status again)))
        (is (= l (:ledger again)))))
    (testing "reusing the position id is rejected without moving capital"
      (let [dup (ml/stake-post l (stake-args) (opts "op-2"))]
        (is (= :rejected (:status dup)))
        (is (= l (:ledger dup)))))))

(deftest insufficient-capital-rejects-position-and-capital-together
  (let [l (ledger {"operator:7" 500})
        r (ml/stake-post l (stake-args) (opts "op-1"))]
    (is (= :rejected (:status r)))
    (is (= l (:ledger r)))
    (is (nil? (ml/mechanism-value (:ledger r) :staking "position-7")))))

(deftest kernel-rejection-leaves-ledger-unchanged
  (let [l (posted)
        r (ml/stake-withdraw l "position-7" {:amount 5000 :operation/id "w-big"} (opts "op-2"))]
    (is (= :kernel-rejected (:error r)))
    (is (some #{:insufficient-available-stake} (:errors r)))
    (is (= l (:ledger r)))))

(deftest top-up-draws-from-the-funder-and-grows-the-same-hold
  (let [l (:ledger (ml/stake-fund (posted) "position-7" (top-up-args 60) (opts "op-2")))]
    (is (= 1060 (:stake/amount (ml/mechanism-value l :staking "position-7"))))
    (is (= 1060 (get-in l [:state :holds "staking-hold:position-7" :remaining])))
    (is (= 40 (get-in l [:state :available "withdrawal:7"])))
    (is (invariants-hold? l)))
  (testing "a funder without capital cannot top up"
    (let [l (posted)
          r (ml/stake-fund l "position-7" (top-up-args 200) (opts "op-2"))]
      (is (= :rejected (:status r)))
      (is (= l (:ledger r))))))

(deftest restriction-changes-state-without-moving-capital
  (let [before (posted)
        r (ml/stake-restrict before "position-7" (restrict-args) (opts "op-2"))
        l (:ledger r)]
    (is (= :committed (:status r)))
    (is (= (:available (:state before)) (:available (:state l))))
    (is (= (:holds (:state before)) (:holds (:state l))))
    (is (= 400 (:stake/available (ml/mechanism-value l :staking "position-7"))))
    (is (invariants-hold? l))))

(deftest slash-consumes-the-hold-into-the-policy-destination
  (let [l (:ledger (ml/stake-restrict (posted) "position-7" (restrict-args) (opts "op-2")))
        r (ml/stake-settle l "position-7"
                           {:restriction/id "availability-epoch-1"
                            :outcome (st/admitted-outcome :breached 250)
                            :operation/id "slash-1"}
                           (opts "op-3"))
        l (:ledger r)]
    (is (= :committed (:status r)))
    (is (= 250 (get-in l [:state :available :reserve/accountability])))
    (is (= 750 (get-in l [:state :holds "staking-hold:position-7" :remaining])))
    (is (= 750 (:stake/amount (ml/mechanism-value l :staking "position-7"))))
    (is (invariants-hold? l))
    (testing "slashed capital is not available to the staker as well"
      (is (= 1000 (get-in l [:state :available "operator:7"]))))))

(deftest fulfilment-releases-without-capital-movement
  (let [l (:ledger (ml/stake-restrict (posted) "position-7" (restrict-args) (opts "op-2")))
        r (ml/stake-settle l "position-7"
                           {:restriction/id "availability-epoch-1"
                            :outcome (st/admitted-outcome :fulfilled nil)
                            :operation/id "fulfil-1"}
                           (opts "op-3"))]
    (is (= :committed (:status r)))
    (is (= (:holds (:state l)) (:holds (:state (:ledger r)))))
    (is (invariants-hold? (:ledger r)))))

(deftest withdrawal-pays-the-policy-beneficiary-and-closes-the-position
  (let [r (ml/stake-withdraw (posted) "position-7"
                             {:amount 1000 :operation/id "w-1"} (opts "op-2"))
        l (:ledger r)]
    (is (= :committed (:status r)))
    (is (= 1100 (get-in l [:state :available "withdrawal:7"])))
    (is (= :consumed (get-in l [:state :holds "staking-hold:position-7" :status])))
    (is (= :closed (:position/status (ml/mechanism-value l :staking "position-7"))))
    (is (invariants-hold? l))))

;; --- appeal bond ---------------------------------------------------------

(defn bond-policy [fee]
  (:policy (bond/build-policy
            {:application-root root-a :id :finding-review-v1 :asset :SYNTH
             :amount 500 :fee fee :refund-beneficiary refund-to
             :forfeiture-destination :reserve/research :authority-root root-c})))

(defn bond-args [fee]
  (let [p (bond-policy fee)]
    {:bond/id "bond-17" :application/root root-a :challenge/root root-b
     :subject/root root-c :challenger challenger :payer challenger :funder challenger
     :asset :SYNTH :gross-amount 500 :policy p :operation/id "post-17"
     :custody {:custody/basis :modeled :application/root root-a :challenge/root root-b
               :subject/root root-c :policy/root (:policy/root p) :custody/asset :SYNTH
               :custody/amount (- 500 fee) :custody/proof-root root-a
               :custody/position-ref "custody:bond-17"}}))

(defn bond-outcome [l kind]
  (let [b (ml/mechanism-value l :bond "bond-17")]
    {:outcome {:application/root (:application/root b) :challenge/root (:challenge/root b)
               :subject/root (:subject/root b) :policy/root (:policy/root b)
               :outcome/kind kind :outcome/root root-b :outcome/admission-status :admitted
               :outcome/authority-root (get-in b [:policy :policy/authority-root])
               :outcome/admission-root root-c}
     :operation/id (str "dispose-" (name kind))}))

(deftest bond-posts-and-disposes-over-shared-capital
  (let [l (:ledger (ml/bond-post (ledger) (bond-args 0) (opts "b-1")))]
    (is (= 100 (get-in l [:state :available "anon:challenge-17"])))
    (is (= 500 (get-in l [:state :holds "bond-hold:bond-17" :remaining])))
    (is (invariants-hold? l))
    (testing "success refunds the beneficiary"
      (let [r (ml/bond-dispose l "bond-17" (bond-outcome l :successful) (opts "b-2"))]
        (is (= :committed (:status r)))
        (is (= 500 (get-in r [:ledger :state :available "refund-credential:8f"])))
        (is (invariants-hold? (:ledger r)))))
    (testing "failure forfeits to the policy destination"
      (let [r (ml/bond-dispose l "bond-17" (bond-outcome l :unsuccessful) (opts "b-2"))]
        (is (= 500 (get-in r [:ledger :state :available :reserve/research])))
        (is (invariants-hold? (:ledger r)))))
    (testing "a second disposition is refused"
      (let [done (:ledger (ml/bond-dispose l "bond-17" (bond-outcome l :successful) (opts "b-2")))
            r (ml/bond-dispose done "bond-17" (bond-outcome l :unsuccessful) (opts "b-3"))]
        (is (= :rejected (:status r)))
        (is (= done (:ledger r)))))))

(deftest bond-fee-needs-an-explicit-destination
  (let [l (ledger)
        no-fee-account (ml/bond-post l (bond-args 50) (opts "b-1"))
        with (ml/bond-post l (bond-args 50) (assoc (opts "b-1") :fee-account :fees))]
    (is (= :fee-account-required (:error no-fee-account)))
    (is (= l (:ledger no-fee-account)))
    (is (= 50 (get-in with [:ledger :state :available :fees])))
    (is (= 450 (get-in with [:ledger :state :holds "bond-hold:bond-17" :remaining])))
    (is (invariants-hold? (:ledger with)))))

;; --- competing commitments and tampering ---------------------------------

(deftest stake-and-bond-compete-for-the-same-capital
  (let [l (ledger {"operator:7" 1000 "anon:challenge-17" 0})
        l (:ledger (ml/stake-post l (stake-args) (opts "s-1")))
        r (ml/bond-post l (assoc (bond-args 0) :funder st/operator :payer st/operator)
                        (opts "b-1"))]
    (is (= 0 (get-in l [:state :available "operator:7"])))
    (is (= :rejected (:status r)))
    (is (= l (:ledger r)))))

(deftest out-of-band-edits-are-detected
  (let [l (posted)]
    (testing "position inflated without capital"
      (let [bad (assoc-in l [:state :mechanisms "staking:position-7" :value :stake/amount] 9999)]
        (is (not (commit/intact? bad)))
        (is (not (:valid? (commit/verify bad))))))
    (testing "position and its root rewritten consistently still disagrees with the hold"
      (let [pos (assoc (ml/mechanism-value l :staking "position-7") :stake/amount 9999)
            pos (assoc pos :position/root (staking/position-root pos))
            bad (-> l (assoc-in [:state :mechanisms "staking:position-7"]
                                {:root (:position/root pos) :value pos}))]
        (is (false? (:staking-reconciles (ml/invariant-status (:state bad)))))
        (is (not (commit/intact? bad)))))
    (testing "hold drained without the position"
      (let [bad (assoc-in l [:state :holds "staking-hold:position-7" :remaining] 1)]
        (is (false? (:staking-reconciles (ml/invariant-status (:state bad)))))))))

(deftest stale-predecessors-are-fenced
  (let [l (posted)
        a (ml/stake-withdraw l "position-7" {:amount 100 :operation/id "w-a"} (opts "op-a"))
        stale-version (ml/stake-withdraw (:ledger a) "position-7"
                                         {:amount 100 :operation/id "w-b"}
                                         (assoc (opts "op-b") :expected-version 1))
        stale-root (commit/commit
                    (:ledger a)
                    {:operation-id "op-c" :actor "app:test"
                     :effects [{:effect/type :mechanism-state :mechanism :staking
                                :id "position-7"
                                :expected-root (:position/root
                                                (ml/mechanism-value l :staking "position-7"))
                                :root root-a :value {:x 1}}]})]
    (is (= :committed (:status a)))
    (is (= :rejected (:status stale-version)))
    (is (= :rejected (:status stale-root)))
    (is (= :mechanism-root-mismatch (:error stale-root)))
    (is (= (:ledger a) (:ledger stale-root)))))
