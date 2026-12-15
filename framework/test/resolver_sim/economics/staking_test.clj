(ns resolver-sim.economics.staking-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.economics.effects :as effects]
            [resolver-sim.economics.staking :as staking]
            [resolver-sim.economics.staking-reference-apps :as staking-apps]
            [resolver-sim.research.interactions :as interactions]
            [resolver-sim.research.staking :as research-staking]))

(def root-a (str "sha256:" (apply str (repeat 64 "a"))))
(def root-b (str "sha256:" (apply str (repeat 64 "b"))))
(def root-c (str "sha256:" (apply str (repeat 64 "c"))))
(def operator {:principal/kind :pseudonym :principal/ref "operator:7"})
(def beneficiary {:principal/kind :commitment :principal/ref "withdrawal:7"})

(defn policy
  ([] (policy nil))
  ([slash-source]
   (:policy (staking/build-policy
             {:application-root root-a :id :availability-v1 :asset :SYNTH
              :authority-root root-c :withdrawal-beneficiary beneficiary
              :slash-destination :reserve/accountability
              :slash-source slash-source
              :outcome-dispositions {:fulfilled :release :breached :slash}}))))

(defn posted
  ([] (posted (policy)))
  ([policy]
   (staking/post
    {:position/id "position-7" :application/root root-a
     :principal operator :funder operator :asset :SYNTH :amount 1000
     :policy policy :operation/id "post-7"
     :custody {:custody/basis :modeled :application/root root-a
               :position/id "position-7" :policy/root (:policy/root policy)
               :custody/asset :SYNTH :custody/amount 1000
               :custody/proof-root root-b :custody/position-ref "custody:position-7"}})))

(defn accepted-responsibility []
  {:responsibility/root root-b})

(defn admission []
  {:responsibility/admission-status :admitted :responsibility/admission-root root-c
   :application/root root-a :position/id "position-7"
   :policy/root (:policy/root (policy)) :responsibility/root root-b
   :restriction/amount 600 :principal/ref "operator:7"
   :authority/root root-c})

(defn restricted []
  (staking/restrict (:position (posted))
                    {:restriction/id "availability-epoch-1"
                     :responsibility (accepted-responsibility)
                     :amount 600 :admission (admission) :operation/id "restrict-1"}))

(defn admitted-outcome [kind slash-amount]
  (cond-> {:application/root root-a :position/id "position-7"
           :policy/root (:policy/root (policy))
           :restriction/id "availability-epoch-1"
           :responsibility/root root-b :outcome/kind kind
           :outcome/root root-a :outcome/admission-status :admitted
           :outcome/authority-root root-c :outcome/admission-root root-c}
    (some? slash-amount) (assoc :outcome/slash-amount slash-amount)))

(deftest policy-and-posting-require-explicit-custody
  (let [result (posted)]
    (is (:accepted? result))
    (is (= 1000 (:stake/available (:position result))))
    (is (= 1000 (:stake/funded-total (:position result))))
    (is (empty? (staking/conservation-errors (:position result))))
    (is (= "add-held" (:effect/action (first (:effects result)))))
    (is (= (:position/root (:position result))
           (:effect/successor-root (first (:effects result)))))
    (is (:valid? (effects/validate-effect (first (:effects result))))))
  (let [bad (staking/post {:position/id "p" :application/root root-a
                           :principal operator :funder operator :asset :SYNTH :amount 10
                           :policy (policy) :operation/id "post-bad"})]
    (is (false? (:accepted? bad)))
    (is (some #{:invalid-custody-basis} (:errors bad)))))

(deftest top-up-preserves-frozen-policy-and-allocation
  (let [position (:position (posted))
        unbound (staking/fund position
                              {:amount 200 :funder beneficiary
                               :operation/id "top-up-wrong-position"
                               :custody {:custody/basis :modeled
                                         :application/root root-a
                                         :position/id "position-7"
                                         :policy/root (:policy/root (policy))
                                         :custody/position-ref "custody:elsewhere"
                                         :custody/asset :SYNTH :custody/amount 200
                                         :custody/proof-root root-c}})
        result (staking/fund position
                             {:amount 200 :funder beneficiary :operation/id "top-up-1"
                              :custody {:custody/basis :modeled
                                        :application/root root-a
                                        :position/id "position-7"
                                        :policy/root (:policy/root (policy))
                                        :custody/position-ref "custody:position-7"
                                        :custody/asset :SYNTH :custody/amount 200
                                        :custody/proof-root root-c}})]
    (is (false? (:accepted? unbound)))
    (is (some #{:custody-position-mismatch} (:errors unbound)))
    (is (:accepted? result))
    (is (= (:policy/root position) (:policy/root (:position result))))
    (is (= 1200 (:stake/amount (:position result))))
    (is (= 1200 (:stake/available (:position result))))
    (is (= 1200 (:stake/funded-total (:position result))))
    (is (:valid? (effects/validate-effect (first (:effects result)))))
    (is (empty? (staking/conservation-errors (:position result))))))

(deftest admitted-responsibility-restricts-and-fulfillment-unlocks
  (let [locked (restricted)
        outcome (admitted-outcome :fulfilled nil)
        result (staking/settle-restriction
                (:position locked)
                {:restriction/id "availability-epoch-1" :outcome outcome
                 :operation/id "fulfill-1"})
        position (:position result)]
    (is (:accepted? locked))
    (is (= 400 (:stake/available (:position locked))))
    (is (:accepted? result))
    (is (= 1000 (:stake/amount position)))
    (is (= 1000 (:stake/available position)))
    (is (= :settled (get-in position [:position/restrictions
                                      "availability-epoch-1" :restriction/status])))
    (is (empty? (staking/conservation-errors position)))))

(deftest admitted-breach-slashes-only-authorised-restricted-amount
  (let [locked (restricted)
        result (staking/settle-restriction
                (:position locked)
                {:restriction/id "availability-epoch-1"
                 :outcome (admitted-outcome :breached 250)
                 :operation/id "slash-1"})
        position (:position result)]
    (is (:accepted? result))
    (is (= 250 (:slashed-amount result)))
    (is (= 350 (:unlocked-amount result)))
    (is (= 750 (:stake/amount position)))
    (is (= 750 (:stake/available position)))
    (is (= 250 (:stake/slashed-total position)))
    (is (= :reserve/accountability (:owner/address (first (:effects result)))))
    (is (= root-c (:effect/evidence-root (first (:effects result)))))
    (is (:valid? (effects/validate-effect (first (:effects result)))))
    (is (empty? (staking/conservation-errors position)))))

(deftest spillover-slashing-is-explicit-and-preserves-other-restrictions
  (let [default-locked (:position (restricted))
        default-spill-rejected (staking/settle-restriction
                                default-locked
                                {:restriction/id "availability-epoch-1"
                                 :outcome (admitted-outcome :breached 700)
                                 :operation/id "default-spill-rejected"})
        spillover-policy (policy :restricted-then-available)
        posted-position (:position (posted spillover-policy))
        spillover-admission (assoc (admission)
                                   :policy/root (:policy/root spillover-policy))
        first-restricted (staking/restrict
                          posted-position
                          {:restriction/id "responsibility-a"
                           :responsibility (accepted-responsibility) :amount 300
                           :admission (assoc spillover-admission :restriction/amount 300)
                           :operation/id "restrict-a"})
        second-restricted (staking/restrict
                           (:position first-restricted)
                           {:restriction/id "responsibility-b"
                            :responsibility {:responsibility/root root-c}
                            :amount 300
                            :admission (assoc spillover-admission
                                              :responsibility/root root-c
                                              :restriction/amount 300)
                            :operation/id "restrict-b"})
        rejected (staking/settle-restriction
                  (:position second-restricted)
                  {:restriction/id "responsibility-a"
                   :outcome (assoc (admitted-outcome :breached 701)
                                   :restriction/id "responsibility-a"
                                   :policy/root (:policy/root spillover-policy))
                   :operation/id "slash-too-much"})
        result (staking/settle-restriction
                (:position second-restricted)
                {:restriction/id "responsibility-a"
                 :outcome (assoc (admitted-outcome :breached 450)
                                 :restriction/id "responsibility-a"
                                 :policy/root (:policy/root spillover-policy))
                 :operation/id "slash-with-spillover"})
        position (:position result)]
    (is (:accepted? first-restricted))
    (is (:accepted? second-restricted))
    (is (false? (:accepted? default-spill-rejected)))
    (is (false? (:accepted? rejected)))
    (is (:accepted? result))
    (is (= 300 (:restricted-slashed-amount result)))
    (is (= 150 (:available-slashed-amount result)))
    (is (= 250 (:stake/available position)))
    (is (= 550 (:stake/amount position)))
    (is (= 300 (get-in position [:position/restrictions "responsibility-b"
                                 :restriction/remaining])))
    (is (empty? (staking/conservation-errors position)))))

(deftest withdrawal-is-limited-to-unrestricted-stake-and-conserves
  (let [locked (restricted)
        rejected (staking/withdraw (:position locked)
                                   {:amount 401 :operation/id "withdraw-too-much"})
        result (staking/withdraw (:position locked)
                                 {:amount 400 :operation/id "withdraw-free"})
        position (:position result)]
    (is (false? (:accepted? rejected)))
    (is (some #{:insufficient-available-stake} (:errors rejected)))
    (is (:accepted? result))
    (is (= 600 (:stake/amount position)))
    (is (= 0 (:stake/available position)))
    (is (= 400 (:stake/withdrawn-total position)))
    (is (:valid? (effects/validate-effect (first (:effects result)))))
    (is (empty? (staking/conservation-errors position)))))

(deftest stale-evidence-replay-and-tampering-are-rejected
  (let [locked (restricted)
        position (:position locked)
        unknown-restriction (staking/settle-restriction
                             position {:restriction/id "missing"
                                       :outcome (assoc (admitted-outcome :breached 100)
                                                       :restriction/id "missing")
                                       :operation/id "unknown-restriction"})
        stale (staking/settle-restriction
               position {:restriction/id "availability-epoch-1"
                         :outcome (assoc (admitted-outcome :breached 100)
                                         :position/id "other-position")
                         :operation/id "bad-outcome"})
        replay (staking/settle-restriction
                (:position (staking/settle-restriction
                            position {:restriction/id "availability-epoch-1"
                                      :outcome (admitted-outcome :breached 100)
                                      :operation/id "slash-once"}))
                {:restriction/id "availability-epoch-1"
                 :outcome (admitted-outcome :breached 100)
                 :operation/id "slash-once"})
        tampered (assoc position :stake/available 999)]
    (is (false? (:accepted? stale)))
    (is (false? (:accepted? unknown-restriction)))
    (is (some #{:unknown-restriction} (:errors unknown-restriction)))
    (is (some #{:outcome-binding-mismatch} (:errors stale)))
    (is (false? (:accepted? replay)))
    (is (some #{:operation-id-reused} (:errors replay)))
    (is (some #{:position-root-or-policy-invalid} (staking/conservation-errors tampered)))
    (let [history-tampered (assoc-in position [:position/history 0 :amount] 999)
          history-tampered (assoc history-tampered :position/root
                                  (staking/position-root history-tampered))
          operation-tampered (assoc-in position
                                       [:position/operations 0 :operation/inputs :amount]
                                       999)
          first-operation (first (:position/operations operation-tampered))
          operation-tampered (assoc-in operation-tampered
                                       [:position/operations 0 :operation/input-root]
                                       (staking/operation-root
                                        (assoc (:operation/inputs first-operation)
                                               :operation/id (:operation/id first-operation)
                                               :operation/kind (:operation/kind first-operation))))
          operation-tampered (assoc operation-tampered :position/root
                                    (staking/position-root operation-tampered))
          identity-tampered (assoc-in position [:position/history 0 :operation/id]
                                      "substituted-operation")
          identity-tampered (assoc identity-tampered :position/root
                                   (staking/position-root identity-tampered))]
      (is (some #{:funding-history-not-conserved}
                (staking/conservation-errors history-tampered)))
      (is (some #{:operation-history-input-mismatch}
                (staking/conservation-errors operation-tampered)))
      (is (some #{:operation-history-input-mismatch}
                (staking/conservation-errors identity-tampered))))))

(deftest full-restriction-slash-and-final-withdrawal-close-position
  (let [bad-admission (assoc (admission) :responsibility/root root-c)
        rejected (staking/restrict (:position (posted))
                                   {:restriction/id "availability-epoch-1"
                                    :responsibility (accepted-responsibility)
                                    :amount 600 :admission bad-admission
                                    :operation/id "bad-admission"})
        result (staking/settle-restriction
                (:position (restricted))
                {:restriction/id "availability-epoch-1"
                 :outcome (admitted-outcome :breached 600)
                 :operation/id "slash-all"})
        closed (staking/withdraw (:position result)
                                 {:amount 400 :operation/id "withdraw-remainder"})]
    (is (false? (:accepted? rejected)))
    (is (some #{:responsibility-not-admitted-for-position} (:errors rejected)))
    (is (:accepted? result))
    (is (= :active (:position/status (:position result))))
    (is (:accepted? closed))
    (is (= :closed (:position/status (:position closed))))
    (is (empty? (staking/conservation-errors (:position result))))
    (is (empty? (staking/conservation-errors (:position closed))))))

(deftest research-adapter-restricts-only-an-explicitly-accepted-responsibility
  (let [activity root-a
        researcher (assoc operator :principal/ref "operator:7")
        responsibility (interactions/build-responsibility
                        {:activity-root activity :policy-root root-b
                         :principal researcher :role :researcher :scope "service/v1"
                         :obligations [:availability :incident-response]
                         :valid-from 1 :valid-until 10})
        subject (interactions/responsibility-subject responsibility)
        acceptance {:subject/root (:artifact/root subject) :decision :accept
                    :policy/root root-b :authority/id "operator:7"
                    :verification/root root-c}
        decision-state {:decisions {(:artifact/root subject) acceptance}}
        accepted (research-staking/restrict-for-responsibility
                  (:position (posted))
                  {:responsibility responsibility :decision-state decision-state
                   :restriction-id "service-period-1" :amount 300
                   :operation-id "research-lock"})
        rejected (research-staking/restrict-for-responsibility
                  (:position (posted))
                  {:responsibility responsibility
                   :decision-state (assoc-in decision-state
                                             [:decisions (:artifact/root subject) :decision]
                                             :ratify)
                   :restriction-id "service-period-1" :amount 300
                   :operation-id "research-lock-rejected"})]
    (is (:accepted? accepted))
    (is (= 700 (:stake/available (:position accepted))))
    (is (false? (:accepted? rejected)))
    (is (some #{:responsibility-not-accepted} (:errors rejected)))
    (is (empty? (staking/conservation-errors (:position accepted))))))

(deftest code-stability-profile-simple-1000-unit-stake
  (let [policy-result
        (staking-apps/build-policy
         :code-stability {:application-root root-a :asset :SYNTH
                          :authority-root root-c
                          :withdrawal-beneficiary beneficiary
                          :slash-destination :reserve/application-stakes})
        policy (:policy policy-result)
        position-result
        (staking/post
         {:position/id "code-stability-operator-1"
          :application/root root-a :principal operator :funder operator
          :asset :SYNTH :amount 1000 :policy policy
          :operation/id "code-stability-post-1"
          :custody {:custody/basis :modeled :application/root root-a
                    :position/id "code-stability-operator-1"
                    :policy/root (:policy/root policy)
                    :custody/asset :SYNTH :custody/amount 1000
                    :custody/proof-root root-b}})
        responsibility-result
        (staking-apps/build-responsibility
         :code-stability {:application-root root-a
                          :policy-root (:policy/root policy)
                          :principal operator :subject-root root-b
                          :obligations [:reproducible-build :critical-fix-response]
                          :scope "service/epoch-1" :validity-root root-c})
        responsibility (:responsibility responsibility-result)
        restricted
        (staking-apps/restrict
         (:position position-result)
         {:responsibility responsibility
          :admission-request {:restriction-id "service-epoch-1"
                              :amount 200 :verification-root root-b
                              :authority-root root-c}
          :operation-id "code-stability-restrict-1"})
        released
        (staking-apps/settle
         :code-stability (:position restricted) "service-epoch-1"
         responsibility
         {:operation-id "code-stability-release-1"
          :outcome-request {:outcome-kind :stable
                            :evidence-roots {:reviewed-source-root root-a
                                             :build-reproduction-root root-b}
                            :verification-root root-c
                            :authority-root root-c}})
        final-position (:position released)]
    (is (:accepted? policy-result))
    (is (:accepted? position-result))
    (is (= 1000 (:stake/amount (:position position-result))))
    (is (= 1000 (:stake/available (:position position-result))))
    (is (:accepted? responsibility-result))
    (is (:accepted? restricted))
    (is (= 800 (:stake/available (:position restricted))))
    (is (:accepted? released))
    (is (= 0 (:slashed-amount released)))
    (is (= 1000 (:stake/amount final-position)))
    (is (= 1000 (:stake/available final-position)))
    (is (= :settled (get-in final-position
                            [:position/restrictions "service-epoch-1"
                             :restriction/status])))
    (is (empty? (staking/conservation-errors final-position)))))

(deftest code-stability-and-dag-availability-compose-with-the-same-kernel
  (doseq [[profile-id duties outcome-kind evidence-types]
          [[:code-stability [:reproducible-build :critical-fix-response]
            :material-breach #{:change-review-root :impact-assessment-root}]
           [:dag-availability [:content-retrievable :proof-available]
            :unavailable #{:availability-challenge-root :failed-retrieval-root}]]]
    (let [profile (staking-apps/profile profile-id)
          policy-result (staking-apps/build-policy
                         profile-id {:application-root root-a :asset :SYNTH
                                     :authority-root root-c
                                     :withdrawal-beneficiary beneficiary
                                     :slash-destination :reserve/application-stakes})
          policy (:policy policy-result)
          position-result (staking/post
                           {:position/id (str (name profile-id) "-operator-1")
                            :application/root root-a :principal operator :funder operator
                            :asset :SYNTH :amount 500 :policy policy
                            :operation/id (str "post-" (name profile-id))
                            :custody {:custody/basis :modeled :application/root root-a
                                      :position/id (str (name profile-id) "-operator-1")
                                      :policy/root (:policy/root policy)
                                      :custody/asset :SYNTH :custody/amount 500
                                      :custody/proof-root root-b}})
          position (:position position-result)
          responsibility-result (staking-apps/build-responsibility
                                 profile-id {:application-root root-a
                                             :policy-root (:policy/root policy)
                                             :principal operator :subject-root root-b
                                             :obligations duties :scope "service/epoch-1"
                                             :validity-root root-c})
          responsibility (:responsibility responsibility-result)
          restricted (staking-apps/restrict
                      position {:responsibility responsibility
                                :admission-request {:restriction-id "epoch-1"
                                                    :amount 200
                                                    :verification-root root-b
                                                    :authority-root root-c}
                                :operation-id (str "restrict-" (name profile-id))})
          evidence-roots (zipmap evidence-types (repeat root-a))
          settled (staking-apps/settle
                   profile-id (:position restricted) "epoch-1" responsibility
                   {:operation-id (str "settle-" (name profile-id))
                    :outcome-request {:outcome-kind outcome-kind
                                      :evidence-roots evidence-roots
                                      :verification-root root-b
                                      :authority-root root-c
                                      :slash-amount 75}})
          incomplete (staking-apps/outcome-evidence
                      profile-id (:position restricted) "epoch-1" responsibility
                      {:outcome-kind outcome-kind
                       :evidence-roots (dissoc evidence-roots (first evidence-types))
                       :verification-root root-b :authority-root root-c
                       :slash-amount 75})
          wrong-profile (staking-apps/outcome-evidence
                         (if (= profile-id :code-stability)
                           :dag-availability :code-stability)
                         (:position restricted) "epoch-1" responsibility
                         {:outcome-kind (if (= profile-id :code-stability)
                                          :unavailable :material-breach)
                          :evidence-roots evidence-roots :verification-root root-b
                          :authority-root root-c :slash-amount 75})
          wrong-authority (staking-apps/outcome-evidence
                           profile-id (:position restricted) "epoch-1" responsibility
                           {:outcome-kind outcome-kind :evidence-roots evidence-roots
                            :verification-root root-b :authority-root root-a
                            :slash-amount 75})]
      (is (:accepted? policy-result))
      (is (:accepted? position-result))
      (is (:accepted? responsibility-result))
      (is (:accepted? restricted))
      (is (:accepted? settled))
      (is (false? (:accepted? incomplete)))
      (is (false? (:accepted? wrong-profile)))
      (is (false? (:accepted? wrong-authority)))
      (is (= 75 (:slashed-amount settled)))
      (is (empty? (staking/conservation-errors (:position settled))))
      (is (= (:application/kind profile)
             (:responsibility/application-kind responsibility))))))
