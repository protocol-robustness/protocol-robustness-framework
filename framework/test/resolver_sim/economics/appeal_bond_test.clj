(ns resolver-sim.economics.appeal-bond-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.economics.appeal-bond :as bond]))

(def root-a (str "sha256:" (apply str (repeat 64 "a"))))
(def root-b (str "sha256:" (apply str (repeat 64 "b"))))
(def root-c (str "sha256:" (apply str (repeat 64 "c"))))
(def opaque-challenger {:principal/kind :pseudonym :principal/ref "anon:challenge-17"})
(def beneficiary {:principal/kind :commitment :principal/ref "refund-credential:8f"})

(defn posted []
  (let [{:keys [policy]} (bond/build-policy
                          {:application-root root-a :id :finding-review-v1
                           :asset :SYNTH :amount 500 :fee 0
                           :refund-beneficiary beneficiary
                           :forfeiture-destination :reserve/research
                           :authority-root root-c})]
    (bond/post {:bond/id "bond-17" :application/root root-a
                :challenge/root root-b :subject/root root-c
                :challenger opaque-challenger :payer opaque-challenger
                :funder opaque-challenger :asset :SYNTH :gross-amount 500
                :policy policy :operation/id "post-17"
                :custody {:custody/basis :modeled :application/root root-a
                          :challenge/root root-b :subject/root root-c
                          :policy/root (:policy/root policy) :custody/asset :SYNTH
                          :custody/amount 500 :custody/proof-root root-a
                          :custody/position-ref "custody:bond-17"}})))

(defn outcome [bond kind]
  (let [b (:bond bond)]
    {:application/root (:application/root b)
     :challenge/root (:challenge/root b)
     :subject/root (:subject/root b)
     :policy/root (:policy/root b)
     :outcome/kind kind :outcome/root root-b
     :outcome/admission-status :admitted
     :outcome/authority-root (get-in b [:policy :policy/authority-root])
     :outcome/admission-root root-c}))

(deftest policy-and-posting-freeze-application-and-custody
  (testing "opaque anonymous challenger can post through an explicit custody result"
    (let [result (posted)]
      (is (:accepted? result))
      (is (= 500 (:remaining-custody (:bond result))))
      (is (= :held (:bond/status (:bond result))))
      (is (empty? (bond/conservation-errors (:bond result))))))
  (testing "a caller cannot omit the custody proof"
    (let [result (bond/post {:bond/id "bond-x" :application/root root-a
                             :challenge/root root-b :subject/root root-c
                             :challenger opaque-challenger :payer opaque-challenger
                             :funder opaque-challenger :asset :SYNTH :gross-amount 500
                             :policy (:policy (bond/build-policy
                                               {:application-root root-a :id :p
                                                :asset :SYNTH :amount 500 :fee 0
                                                :refund-beneficiary beneficiary
                                                :forfeiture-destination :reserve/research
                                                :authority-root root-c}))
                             :operation/id "post-x"})]
      (is (false? (:accepted? result)))
      (is (some #{:invalid-custody-basis} (:errors result))))))

(deftest admitted-outcomes-dispose-once-and-conserve
  (doseq [[kind expected-status] [[:successful :refunded]
                                  [:unsuccessful :forfeited]]]
    (let [posted (posted)
          result (bond/disposition (:bond posted)
                                   {:outcome (outcome posted kind)
                                    :operation/id (str "settle-" (name kind))})]
      (is (:accepted? result))
      (is (= expected-status (:bond/status (:bond result))))
      (is (zero? (:remaining-custody (:bond result))))
      (is (empty? (bond/conservation-errors (:bond result))))
      (is (= :bond-not-held
             (first (:errors (bond/disposition (:bond result)
                                               {:outcome (outcome posted kind)
                                                :operation/id "duplicate"}))))))))

(deftest malformed-or-misbound-admission-leaves-state-unchanged
  (let [posted (posted)
        before (:bond posted)
        invalid (assoc (outcome posted :successful) :challenge/root root-c)
        result (bond/disposition before {:outcome invalid :operation/id "bad"})]
    (is (false? (:accepted? result)))
    (is (= before (:bond result)))
    (is (some #{:outcome-binding-mismatch} (:errors result))))
  (let [result (bond/build-policy {:application-root root-a :id :bad
                                   :asset :SYNTH :amount 0 :fee 0
                                   :refund-beneficiary beneficiary
                                   :forfeiture-destination :reserve/research
                                   :authority-root root-c})]
    (is (false? (:accepted? result)))
    (is (some #{:invalid-amount} (:errors result)))))

(deftest corrupted-policy-or-bond-state-cannot-authorize-disposition
  (let [posted (posted)
        bond (:bond posted)
        tampered-policy (assoc-in bond [:policy :policy/amount] 1)
        policy-result (bond/disposition tampered-policy
                                        {:outcome (outcome posted :successful)
                                         :operation/id "settle-tampered-policy"})
        tampered-state (assoc bond :remaining-custody 1000)
        state-result (bond/disposition tampered-state
                                       {:outcome (outcome posted :successful)
                                        :operation/id "settle-tampered-state"})]
    (is (false? (:accepted? policy-result)))
    (is (some #{:invalid-or-misrooted-policy} (:errors policy-result)))
    (is (false? (:accepted? state-result)))
    (is (some #{:bond-root-mismatch} (:errors state-result)))
    (is (= tampered-state (:bond state-result)))))
