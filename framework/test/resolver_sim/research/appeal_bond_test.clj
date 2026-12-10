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
