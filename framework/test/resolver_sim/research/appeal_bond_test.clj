(ns resolver-sim.research.appeal-bond-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.economics.appeal-bond :as kernel]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.research.appeal-bond :as research-bond]))

(defn root [n]
  (ref/sha256-ref (apply str (repeat 64 (str n)))))

(def researcher {:principal/kind :pseudonym :principal/ref "researcher:anon-1"})
(def beneficiary researcher)
(def asset :synthetic-unit)

(defn setup []
  (let [application (root "a")
        challenge (root "b")
        subject (root "c")
        {:keys [policy]} (kernel/build-policy
                          {:application-root application :id :research-finding-challenge
                           :asset asset :amount 100 :fee 0
                           :refund-beneficiary beneficiary
                           :forfeiture-destination :reserve/research-challenges
                           :authority-root (root "d")})
        state (:state (research-bond/initial-state
                       {"researcher:anon-1" {asset 500}}))
        admission {:admission/status :admitted :application/root application
                   :challenge/root challenge :subject/root subject
                   :admission/root (root "e")}
        custody {:custody/basis :modeled :application/root application
                 :challenge/root challenge :subject/root subject
                 :policy/root (:policy/root policy) :custody/asset asset
                 :custody/amount 100 :custody/proof-root (root "f")}
        posted (research-bond/post-challenge
                state {:bond-id "bond-1" :application-root application
                       :challenge-root challenge :subject-root subject
                       :challenger researcher :payer researcher :funder researcher
                       :asset asset :policy policy :operation-id "post-1"
                       :admission admission :custody custody})]
    {:application application :challenge challenge :subject subject
     :policy policy :admission admission :state state :posted posted}))

(defn outcome [fixture kind]
  (let [{:keys [application challenge subject policy admission]} fixture]
    {:application/root application :challenge/root challenge :subject/root subject
     :policy/root (:policy/root policy) :outcome/kind kind :outcome/root (root "1")
     :outcome/admission-status :admitted
     :outcome/authority-root (:policy/authority-root policy)
     :outcome/admission-root (:admission/root admission)}))

(deftest reference-post-and-disposition-balances
  (doseq [[kind expected-available expected-held expected-reserve disposition]
          [[:successful 500 0 0 :refund]
           [:unsuccessful 400 0 100 :forfeit]
           [:inconclusive 400 100 0 nil]]]
    (let [{:keys [posted] :as fixture} (setup)
          posted-state (:state posted)
          settled (research-bond/settle-challenge
                   posted-state {:bond-id "bond-1" :outcome (outcome fixture kind)
                                 :operation-id "settle-1"})]
      (is (:accepted? posted))
      (is (= 400 (get-in posted-state [:accounts "researcher:anon-1" asset])))
      (is (= expected-available
             (get-in settled [:state :accounts "researcher:anon-1" asset])))
      (is (= expected-held (get-in settled [:state :bonds "bond-1" :remaining-custody])))
      (is (= expected-reserve (get-in settled [:state :reserve asset] 0)))
      (is (:accepted? settled))
      (when disposition
        (is (= disposition (:disposition settled)))))))

(deftest admission-failure-and-replayed-operations-are-safe
  (let [{:keys [posted] :as fixture} (setup)
        ;; An exact retry is based on the original request and returns no effects.
        retry-input (let [{:keys [application challenge subject policy admission]} fixture]
                      {:bond-id "bond-1" :application-root application
                       :challenge-root challenge :subject-root subject
                       :challenger researcher :payer researcher :funder researcher
                       :asset asset :policy policy :operation-id "post-1"
                       :admission admission
                       :custody {:custody/basis :modeled :application/root application
                                 :challenge/root challenge :subject/root subject
                                 :policy/root (:policy/root policy) :custody/asset asset
                                 :custody/amount 100 :custody/proof-root (root "f")}})
        retry (research-bond/post-challenge (:state posted) retry-input)
        conflict (research-bond/post-challenge
                  (:state posted) (assoc retry-input :challenge-root (root "0")))]
    (is (:accepted? posted))
    (is (:accepted? retry))
    (is (:idempotent? retry))
    (is (empty? (:effects retry)))
    (is (false? (:accepted? conflict)))
    (is (some #{:operation-id-conflict} (:errors conflict)))
    (is (= (:state posted) (:state retry)))))

;; ── GS-00B helpers ────────────────────────────────────────────────────────

(defn setup-with-fee
  "Return a fixture identical to setup but with the given nonzero fee.
   The custody/amount is set to (amount - fee) = net so the kernel would
   accept; we expect the adapter to reject before the kernel is used."
  [fee]
  (let [application (root "a")
        challenge   (root "b")
        subject     (root "c")
        net         (- 100 fee)
        {:keys [policy]} (kernel/build-policy
                          {:application-root      application
                           :id                    :research-finding-challenge
                           :asset                 asset :amount 100 :fee fee
                           :refund-beneficiary    beneficiary
                           :forfeiture-destination :reserve/research-challenges
                           :authority-root        (root "d")})
        state       (:state (research-bond/initial-state
                             {"researcher:anon-1" {asset 500}}))
        admission   {:admission/status    :admitted
                     :application/root    application
                     :challenge/root      challenge
                     :subject/root        subject
                     :admission/root      (root "e")}
        custody     {:custody/basis       :modeled
                     :application/root    application
                     :challenge/root      challenge
                     :subject/root        subject
                     :policy/root         (:policy/root policy)
                     :custody/asset       asset
                     :custody/amount      net
                     :custody/proof-root  (root "f")}]
    {:application application :challenge challenge :subject subject
     :policy policy :admission admission :state state :custody custody}))

;; ── GS-00B: nonzero-fee rejection tests ─────────────────────────────────────

(deftest nonzero-fee-posting-rejected
  (testing "post with nonzero fee returns :fee-disposition-undefined; state unchanged"
    (let [{:keys [state policy admission application challenge subject custody]}
          (setup-with-fee 5)
          state-before state
          result (research-bond/post-challenge
                  state
                  {:bond-id          "bond-fee"
                   :application-root application
                   :challenge-root   challenge
                   :subject-root     subject
                   :challenger       researcher
                   :payer            researcher
                   :funder           researcher
                   :asset            asset
                   :policy           policy
                   :operation-id     "post-fee"
                   :admission        admission
                   :custody          custody})]
      (is (false? (:accepted? result)))
      (is (some #{:fee-disposition-undefined} (:errors result)))
      (is (= state-before (:state result)))
      (is (empty? (:effects result))))))

(deftest nonzero-fee-rejection-does-not-mutate-state
  (testing "rejected nonzero-fee post leaves :accounts :bonds :operations :state/root unchanged"
    (let [{:keys [state policy admission application challenge subject custody]}
          (setup-with-fee 10)
          result (research-bond/post-challenge
                  state
                  {:bond-id          "bond-mut"
                   :application-root application
                   :challenge-root   challenge
                   :subject-root     subject
                   :challenger       researcher
                   :payer            researcher
                   :funder           researcher
                   :asset            asset
                   :policy           policy
                   :operation-id     "post-mut"
                   :admission        admission
                   :custody          custody})]
      (is (= (:accounts state)   (get-in result [:state :accounts])))
      (is (= (:bonds state)      (get-in result [:state :bonds])))
      (is (= (:operations state) (get-in result [:state :operations])))
      (is (= (:state/root state) (get-in result [:state :state/root]))))))

(deftest conservation-fee-zero-and-rejection
  ;; Fee=0 accepted post: payer-debit = bond-custody + fee (zero) — conserved.
  ;; Fee>0: rejection leaves state unchanged, so conservation is trivially
  ;; preserved (no capital is ever moved or lost).
  (testing "fee=0 accepted: payer-debit equals custodied-amount plus fee"
    (let [{:keys [posted]} (setup)
          s           (:state posted)
          payer-debit (- 500 (get-in s [:accounts "researcher:anon-1" asset]))
          bond-net    (get-in s [:bonds "bond-1" :custodied-amount])
          bond-fee    (get-in s [:bonds "bond-1" :fee])]
      (is (:accepted? posted))
      (is (= payer-debit (+ bond-net bond-fee))
          "payer debit must equal custodied-amount plus fee")))
  (testing "fee>0 rejected: state is bit-identical before and after; no capital lost"
    (let [{:keys [state] :as fx} (setup-with-fee 5)
          result (research-bond/post-challenge
                  state
                  {:bond-id          "bond-con"
                   :application-root (:application fx)
                   :challenge-root   (:challenge fx)
                   :subject-root     (:subject fx)
                   :challenger       researcher
                   :payer            researcher
                   :funder           researcher
                   :asset            asset
                   :policy           (:policy fx)
                   :operation-id     "post-con"
                   :admission        (:admission fx)
                   :custody          (:custody fx)})]
      (is (false? (:accepted? result)))
      (is (= state (:state result))
          "rejected post: state is bit-identical to pre-call state"))))

(deftest fee-zero-refund-and-forfeit-regression
  (testing "fee=0: refund credited back to refund-beneficiary"
    (let [{:keys [posted] :as fixture} (setup)
          settled (research-bond/settle-challenge
                   (:state posted)
                   {:bond-id      "bond-1"
                    :outcome      (outcome fixture :successful)
                    :operation-id "settle-r2"})]
      (is (:accepted? settled))
      (is (= :refund (:disposition settled)))
      (is (= 500 (get-in settled [:state :accounts "researcher:anon-1" asset])))
      (is (= 0   (get-in settled [:state :reserve asset] 0)))))
  (testing "fee=0: forfeit credits reserve"
    (let [{:keys [posted] :as fixture} (setup)
          settled (research-bond/settle-challenge
                   (:state posted)
                   {:bond-id      "bond-1"
                    :outcome      (outcome fixture :unsuccessful)
                    :operation-id "settle-f2"})]
      (is (:accepted? settled))
      (is (= :forfeit (:disposition settled)))
      (is (= 400 (get-in settled [:state :accounts "researcher:anon-1" asset])))
      (is (= 100 (get-in settled [:state :reserve asset] 0))))))

(deftest duplicate-operation-nonzero-fee-does-not-double-debit
  (testing "two calls with same operation-id and nonzero fee: both rejected; no debit on either"
    (let [{:keys [state policy admission application challenge subject custody]}
          (setup-with-fee 5)
          params {:bond-id          "bond-dup"
                  :application-root application
                  :challenge-root   challenge
                  :subject-root     subject
                  :challenger       researcher
                  :payer            researcher
                  :funder           researcher
                  :asset            asset
                  :policy           policy
                  :operation-id     "dup-op-fee"
                  :admission        admission
                  :custody          custody}
          r1 (research-bond/post-challenge state params)
          r2 (research-bond/post-challenge (:state r1) params)]
      (is (false? (:accepted? r1)) "first call rejected")
      (is (false? (:accepted? r2)) "second call also rejected; state never mutated")
      (is (= state (:state r1)))
      (is (= state (:state r2))))))

(deftest distinct-principals-with-fee-zero
  (testing "distinct payer, funder, challenger, beneficiary; fee=0; post and refund-settle"
    (let [application    (root "a")
          challenge      (root "b")
          subject        (root "c")
          challenger-p   {:principal/kind :pseudonym :principal/ref "challenger:c1"}
          payer-p        {:principal/kind :pseudonym :principal/ref "payer:p1"}
          funder-p       {:principal/kind :pseudonym :principal/ref "funder:f1"}
          beneficiary-p  {:principal/kind :pseudonym :principal/ref "beneficiary:b1"}
          {:keys [policy]} (kernel/build-policy
                            {:application-root       application
                             :id                     :research-finding-challenge
                             :asset                  asset :amount 100 :fee 0
                             :refund-beneficiary     beneficiary-p
                             :forfeiture-destination :reserve/research-challenges
                             :authority-root         (root "d")})
          state          (:state (research-bond/initial-state
                                  {"payer:p1" {asset 500}}))
          admission      {:admission/status :admitted
                          :application/root application
                          :challenge/root   challenge
                          :subject/root     subject
                          :admission/root   (root "e")}
          custody        {:custody/basis      :modeled
                          :application/root   application
                          :challenge/root     challenge
                          :subject/root       subject
                          :policy/root        (:policy/root policy)
                          :custody/asset      asset
                          :custody/amount     100
                          :custody/proof-root (root "f")}
          posted         (research-bond/post-challenge
                          state
                          {:bond-id          "bond-dist"
                           :application-root application
                           :challenge-root   challenge
                           :subject-root     subject
                           :challenger       challenger-p
                           :payer            payer-p
                           :funder           funder-p
                           :asset            asset
                           :policy           policy
                           :operation-id     "post-dist"
                           :admission        admission
                           :custody          custody})]
      (is (:accepted? posted) "post with distinct principals accepted")
      (is (= 400 (get-in posted [:state :accounts "payer:p1" asset]))
          "payer debited by gross amount")
      (let [out     {:application/root         application
                     :challenge/root           challenge
                     :subject/root             subject
                     :policy/root              (:policy/root policy)
                     :outcome/kind             :successful
                     :outcome/root             (root "1")
                     :outcome/admission-status :admitted
                     :outcome/authority-root   (:policy/authority-root policy)
                     :outcome/admission-root   (:admission/root admission)}
            settled (research-bond/settle-challenge
                     (:state posted)
                     {:bond-id      "bond-dist"
                      :outcome      out
                      :operation-id "settle-dist"})]
        (is (:accepted? settled))
        (is (= :refund (:disposition settled)))
        (is (= 100 (get-in settled [:state :accounts "beneficiary:b1" asset]))
            "refund credited to beneficiary-p, not payer")
        (is (= 400 (get-in settled [:state :accounts "payer:p1" asset]))
            "payer account unchanged by refund")))))

;; ── original test (reproduced below the GS-00B block for context) ────────────

(deftest insufficient-funding-does-not-partially-post
  (let [{:keys [posted] :as fixture} (setup)
        low-state (assoc-in (:state fixture) [:accounts "researcher:anon-1" asset] 99)
        rejected (research-bond/post-challenge
                  low-state {:bond-id "bond-low" :application-root (:application fixture)
                             :challenge-root (:challenge fixture) :subject-root (:subject fixture)
                             :challenger researcher :payer researcher :funder researcher
                             :asset asset :policy (:policy fixture) :operation-id "post-low"
                             :admission (:admission fixture)
                             :custody {:custody/basis :modeled
                                       :application/root (:application fixture)
                                       :challenge/root (:challenge fixture)
                                       :subject/root (:subject fixture)
                                       :policy/root (:policy/root (:policy fixture))
                                       :custody/asset asset :custody/amount 100
                                       :custody/proof-root (root "f")}})]
    (is (:accepted? posted))
    (is (false? (:accepted? rejected)))
    (is (= low-state (:state rejected)))
    (is (some #{:insufficient-balance} (:errors rejected)))))
