(ns resolver-sim.research.challenge-reference
  "Deterministic, signed researcher challenge lifecycle reference.

   This composes the existing contribution, challenge, independence,
   ratification, and appeal-bond interfaces. It uses local fixture signing
   keys and synthetic balances; it does not assert external identity or
   operational authority."
  (:require [resolver-sim.benchmark.researcher-force-authorisation :as decisions]
            [resolver-sim.economics.appeal-bond :as bond-kernel]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.research.appeal-bond :as bond]
            [resolver-sim.research.interactions :as interactions]
            [resolver-sim.research.ratification :as ratification]
            [resolver-sim.research.strategies :as strategies]))

(def ^:private private-key "framework/test/fixtures/signing-keys/test-researcher-signing-key")

;; Fixed fixture time: build-signed-decision-v2 otherwise defaults signed-at to
;; Instant/now, which is hashed into decision and workflow roots.
(def ^:private default-principal-organisations
  {"principal/a" :organisation/a "principal/b" :organisation/b
   "principal/c" :organisation/a "principal/d" :organisation/b})

(def ^:private default-organisation-quotas #:organisation{:a 1 :b 1})

(def ^:private fixture-signed-at "2026-12-01T00:00:00Z")
(def ^:private public-key "framework/test/fixtures/signing-keys/test-researcher-signing-key.pub")
(def ^:private principals
  {"researcher-a" "principal/a" "researcher-b" "principal/b"
   "researcher-c" "principal/c" "researcher-d" "principal/d"})

(defn- root [domain value]
  (ref/sha256-ref (canonical/domain-hash :research-ratification-v1
                                         {:reference/domain domain
                                          :reference/value value})))

(defn- principal [principal-ref]
  {:principal/kind :opaque-id :principal/ref principal-ref})

(defn- key-bindings []
  (into {} (map (fn [[researcher principal-ref]]
                  [researcher {:researcher/id researcher :principal/id principal-ref
                               :public-key-path public-key}]) principals)))

(defn- contribution [target researcher principal-ref outcome kind evidence-root]
  (let [subject (ratification/contribution-subject-root
                 {:target-root (:target/root target) :principal-id principal-ref
                  :kind kind :evidence-root evidence-root})
        signed (decisions/build-signed-decision-v2
                researcher (:target/root target) (:target/root target)
                (:target/round-root target) subject outcome private-key
                :signing-key-id "eas-reference-fixture-key" :signed-at fixture-signed-at
                :dissent-reason (when (= outcome :dissent) "challenge is under adjudication"))]
    (ratification/build-contribution
     {:target target :principal-id principal-ref :decision signed :kind kind
      :evidence-root evidence-root})))

(defn- independence-check [target left right evidence-root]
  {:eligibility/researcher (principal left)
   :eligibility/reviewer (principal right)
   :eligibility/relationships []
   :eligibility/assessment
   {:assessment/activity-root (:target/root target)
    :assessment/principal-refs (vec (sort [left right]))
    :assessment/root evidence-root
    :assessment/admission-status :admitted
    :assessment/result :independent}})

(declare execute-full)

(defn- stage-view
  "Project a complete reference run onto the artifacts available at one
   decision boundary. Later artifacts (adjudication, successor, settlement)
   are not visible at earlier stages, so an admission record cannot carry
   adjudication data."
  [result stage]
  (let [bond-ok? (or (not (:bond/required? result))
                     (true? (get-in result [:bond/post :accepted?])))
        admitted {:workflow/stage (if bond-ok? :admitted :bond-rejected)
                  :target (:target result)
                  :challenge (:challenge result)
                  :strategy/proposal (:strategy/proposal result)
                  :bond/post (:bond/post result)
                  :bond/required? (:bond/required? result)}]
    (case stage
      :prior-ratified
      {:workflow/stage :prior-ratified
       :prior-ratification (:prior-ratification result)
       :invariants {:prior-ratification-valid?
                    (get-in result [:invariants :prior-ratification-valid?])}}
      :admitted admitted
      :adjudicated
      (merge admitted
             {:workflow/stage :adjudicated
              :prior-ratification (:prior-ratification result)
              :successor-target (:successor-target result)
              :successor-ratification (:successor-ratification result)
              :challenge/disposition (:challenge/disposition result)
              :adjudication/valid? (:adjudication/valid? result)})
      (:settled nil) result)))

(defn execute-reference
  "Run the reference workflow and return the view for `:stop-after`
   (:prior-ratified, :admitted, :adjudicated) or the complete workflow when
   `:stop-after` is nil or :settled."
  [input]
  (stage-view (execute-full input) (:stop-after input)))

(defn- execute-full
  "Run the complete success path: sign an exact-target challenge, post its
   synthetic bond, reconstruct the challenged round, independently supersede
   the finding onto a successor, ratify that successor, and refund the bond.
   Returns every rooted intermediate artifact and the final bond state."
  [{:keys [subject-root evidence-root successor-evidence-root strategy
           challenge-valid? payoff-costs bond-amount require-independent?
           pending-challenge-policy challenge-after-ratification?
           organisation-quotas principal-organisations]}]
  (let [subject-root (or subject-root (root :research-subject-v1 :withdrawal))
        evidence-root (or evidence-root (root :research-evidence-v1 :allocation))
        bond-amount (or bond-amount bond/reference-bond)
        require-independent? (or require-independent? false)
        pending-challenge-policy (or pending-challenge-policy :block-ratification)
        challenges-block? (= :block-ratification pending-challenge-policy)
        _ (when-not (and (boolean? require-independent?)
                         (contains? #{:block-ratification :allow-pending-ratification}
                                    pending-challenge-policy))
            (throw (ex-info "Challenge reference received an unsupported ratification policy"
                            {:require-independent? require-independent?
                             :pending-challenge-policy pending-challenge-policy})))
        _ (when-not (and (integer? bond-amount) (not (neg? bond-amount)))
            (throw (ex-info "Challenge reference requires a nonnegative policy bond amount"
                            {:bond-amount bond-amount})))
        bond-required? (pos? bond-amount)
        strategy (or strategy :honest-challenger)
        strategy-view
        (strategies/participant-view
         {:participant/id :researcher/challenger :role :challenger :budget 500}
         {:published-findings [{:finding/root subject-root}]
          :available-evidence (if (= strategy :honest-challenger)
                                [{:evidence/root evidence-root
                                  :evidence/finding-root subject-root
                                  :evidence/status :admitted}]
                                [])
          :policy {:bond bond-amount}
          :prior-outcomes [] :observable-challenge-history []
          :oracle {:challenge-valid? challenge-valid?}
          :hidden-relationships []})
        proposal (strategies/propose strategy strategy-view)
        challenge-valid? (if (some? challenge-valid?) challenge-valid? true)
        _ (when-not (and (#{:honest-challenger :spam-challenger} strategy)
                         (= :challenge (:action proposal))
                         (seq (:evidence-roots proposal))
                         (boolean? challenge-valid?))
            (throw (ex-info "Challenge reference requires a bounded challenge strategy and adjudication result"
                            {:strategy strategy :proposal proposal
                             :challenge-valid? challenge-valid?})))
        successor-evidence-root (or successor-evidence-root
                                    (root :research-evidence-v1 :corrected-allocation))
        round-root (root :research-round-v1 :round-1)
        authority-root (root :research-authority-v1 :challenge-policy)
        quotas (or organisation-quotas default-organisation-quotas)
        mapping (or principal-organisations default-principal-organisations)
        policy (ratification/build-policy
                (cond-> {:id :research/eas-challenge
                         :authority-root authority-root
                         :eligible-principals (set (vals principals))
                         :threshold 2 :allow-dissent? true
                         :challenges-block? challenges-block?
                         :organisation-quotas quotas
                         :principal-organisations mapping}
                  require-independent? (assoc :require-independent? true)))
        target (ratification/build-target
                {:domain :prf/research :subject-root subject-root
                 :evidence-root evidence-root :round-root round-root
                 :policy-root (:policy/root policy) :schema "withdrawal-accounting.v1"})
        challenge (ratification/build-finding-challenge
                   {:target target :author-principal (principal (principals "researcher-a"))
                    :challenger-principal (principal (principals "researcher-c"))
                    :assertion (name (:asserted-correctness proposal))
                    :evidence-roots (:evidence-roots proposal)})
        interaction-records
        [(interactions/build-interaction
          {:activity-root (:target/root target) :actor (principal (principals "researcher-a"))
           :role :researcher :action :publish-finding :subject-root subject-root
           :evidence-roots [evidence-root]})
         (interactions/build-interaction
          {:activity-root (:target/root target) :actor (principal (principals "researcher-c"))
           :role :challenger :action :challenge-finding :subject-root subject-root
           :evidence-roots (:evidence-roots proposal)})]
        app-root (root :research-application-v1
                       {:use-case :research/accountable-withdrawal
                        :target-root (:target/root target)})
        challenger (principal (principals "researcher-c"))
        bond-policy-result (when bond-required?
                             (bond-kernel/build-policy
                              {:application-root app-root :id :research/finding-challenge
                               :asset :synthetic-unit :amount bond-amount :fee 0
                               :refund-beneficiary challenger
                               :forfeiture-destination bond/research-reserve
                               :authority-root authority-root}))
        bond-policy (:policy bond-policy-result)
        admission-root (root :research-challenge-admission-v1
                             {:challenge/root (:challenge/root challenge)
                              :application/root app-root})
        admission {:admission/status :admitted :application/root app-root
                   :challenge/root (:challenge/root challenge)
                   :subject/root subject-root :admission/root admission-root}
        bond-initial (bond/initial-state
                      {"principal/c" {:synthetic-unit 500}})
        bond-post (when bond-required?
                    (bond/post-challenge
                     (:state bond-initial)
                     {:bond-id "eas-research-challenge-1" :application-root app-root
                      :challenge-root (:challenge/root challenge) :subject-root subject-root
                      :challenger challenger :payer challenger :funder challenger
                      :asset :synthetic-unit :policy bond-policy :operation-id "eas-post-1"
                      :admission admission
                      :custody {:custody/basis :modeled :application/root app-root
                                :challenge/root (:challenge/root challenge)
                                :subject/root subject-root :policy/root (:policy/root bond-policy)
                                :custody/asset :synthetic-unit :custody/amount bond-amount
                                :custody/proof-root (root :research-custody-v1
                                                          (:challenge/root challenge))}}))
        challenge-after? (boolean challenge-after-ratification?)
        prior-contributions (cond-> [(contribution target "researcher-a" "principal/a" :approve :approve nil)
                                     (contribution target "researcher-b" "principal/b" :approve :approve nil)]
                             (not challenge-after?)
                             (conj (contribution target "researcher-c" "principal/c" :dissent :challenge
                                                 (:challenge/root challenge))))
        rejected-disposition-base
        {:schema/version "prf/research-finding-challenge-disposition.v1"
         :challenge/root (:challenge/root challenge)
         :challenge/target-root (:target/root target)
         :challenge/policy-root (:policy/root policy)
         :challenge/round-root (:target/round-root target)
         :challenge/status :rejected
         :challenge/adjudicator (principal (principals "researcher-d"))
         :challenge/evidence-root evidence-root
         :challenge/successor-target-root nil}
        rejected-disposition-root
        (ratification/challenge-disposition-root rejected-disposition-base)
        rejected-adjudication
        (decisions/build-signed-decision-v2
         "researcher-d" (:target/root target) (:target/root target)
         (:target/round-root target) rejected-disposition-root :approve private-key
         :signing-key-id "eas-reference-fixture-key" :signed-at fixture-signed-at)
        rejected-disposition
        (ratification/build-challenge-disposition
         {:challenge challenge :status :rejected
          :adjudicator (principal (principals "researcher-d"))
          :evidence-root evidence-root :decision rejected-adjudication})
        prior-input {:target target :policy policy :contributions prior-contributions
                     :key-bindings (key-bindings)
                     :challenge-records (if challenge-after? [] [challenge])
                     :challenge-dispositions (if (or challenge-after? challenge-valid?)
                                               [] [rejected-disposition])
                     :interaction-records interaction-records
                     :independence-checks
                     (cond-> []
                       require-independent?
                       (conj (independence-check target "principal/a" "principal/b"
                                                 evidence-root))
                       (not challenge-valid?)
                       (into [(independence-check target "principal/d" "principal/a"
                                                  evidence-root)
                              (independence-check target "principal/d" "principal/c"
                                                  evidence-root)]))}
        prior-ratification (ratification/reconstruct-ratification prior-input)
        successor (ratification/build-target
                   {:domain (:target/domain target)
                    :subject-root (root :research-subject-v1 {:predecessor subject-root
                                                              :evidence successor-evidence-root})
                    :evidence-root successor-evidence-root
                    :round-root (root :research-round-v1 :round-2)
                    :policy-root (:policy/root policy) :schema (:target/schema target)
                    :predecessor-root (:target/root target)})
        disposition-base {:schema/version "prf/research-finding-challenge-disposition.v1"
                          :challenge/root (:challenge/root challenge)
                          :challenge/target-root (:target/root target)
                          :challenge/policy-root (:policy/root policy)
                          :challenge/round-root (:target/round-root target)
                          :challenge/status :superseded
                          :challenge/adjudicator (principal (principals "researcher-d"))
                          :challenge/evidence-root successor-evidence-root
                          :challenge/successor-target-root (:target/root successor)}
        disposition-root (ratification/challenge-disposition-root disposition-base)
        adjudication (decisions/build-signed-decision-v2
                      "researcher-d" (:target/root target) (:target/root target)
                      (:target/round-root target) disposition-root :approve private-key
                      :signing-key-id "eas-reference-fixture-key" :signed-at fixture-signed-at)
        superseded-disposition
        (ratification/build-challenge-disposition
         {:challenge challenge :status :superseded
          :adjudicator (principal (principals "researcher-d"))
          :evidence-root successor-evidence-root
          :successor-target-root (:target/root successor)
          :decision adjudication})
        disposition (if challenge-valid? superseded-disposition rejected-disposition)
        successor-contributions
        [(contribution successor "researcher-a" "principal/a" :approve :approve nil)
         (contribution successor "researcher-b" "principal/b" :approve :approve nil)
         (contribution successor "researcher-c" "principal/c" :dissent :challenge
                       (:challenge/root challenge))]
        independence-checks (cond-> [(independence-check successor "principal/d" "principal/a"
                                                         successor-evidence-root)
                                     (independence-check successor "principal/d" "principal/c"
                                                         successor-evidence-root)]
                              require-independent?
                              (conj (independence-check successor "principal/a" "principal/b"
                                                       successor-evidence-root)))
        successor-interaction-records
        [(interactions/build-interaction
          {:activity-root (:target/root successor) :actor (principal "principal/d")
           :role :reviewer :action :adjudicate-challenge
           :subject-root (:target/subject-root successor)
           :evidence-roots [successor-evidence-root]
           :outcome :superseded :disposition :accepted})
         (interactions/build-interaction
          {:activity-root (:target/root successor) :actor (principal "principal/a")
           :role :ratifier :action :approve-successor
           :subject-root (:target/subject-root successor)
           :evidence-roots [successor-evidence-root]
           :outcome :accepted :disposition :accepted})]
        successor-input {:target successor :policy policy
                         :contributions successor-contributions
                         :key-bindings (key-bindings)
                         :challenge-records [challenge]
                         :challenge-dispositions [disposition]
                         :interaction-records successor-interaction-records
                         :prior-ratification prior-ratification
                         :independence-checks independence-checks}
        successor-ratification (when challenge-valid?
                                 (ratification/reconstruct-ratification successor-input))
        prior-valid? (:valid? (ratification/validate-ratification prior-ratification
                                                                  prior-input))
        successor-valid? (and challenge-valid?
                              (= :ratified-with-dissent
                                 (:ratification/status successor-ratification))
                              (:valid? (ratification/validate-ratification
                                        successor-ratification successor-input)))
        expected-prior-status (cond
                                challenge-after? :ratified
                                (or challenges-block? require-independent?) :contested-unresolved
                                :else :ratified-with-dissent)
        expected-invalid-prior-status (if challenge-after? :ratified :ratified-with-dissent)
        adjudication-valid?
        (:valid? (ratification/validate-challenge-disposition
                  (if challenge-valid? successor target) policy challenge disposition
                  (key-bindings)
                  (if challenge-valid? independence-checks (:independence-checks prior-input))))
        valid? (and (or (not bond-required?) (:accepted? bond-post))
                    (if challenge-valid?
                      (and (= expected-prior-status
                              (:ratification/status prior-ratification))
                           successor-valid?)
                      (and prior-valid?
                           (= expected-invalid-prior-status
                              (:ratification/status prior-ratification)))))
        outcome-root (root :research-challenge-outcome-v1
                           {:challenge/root (:challenge/root challenge)
                            :disposition/root (:challenge/disposition-root disposition)
                            :ratification/root (if challenge-valid?
                                                 (:ratification/root successor-ratification)
                                                 (:ratification/root prior-ratification))})
        outcome {:application/root app-root :challenge/root (:challenge/root challenge)
                 :subject/root subject-root :policy/root (:policy/root bond-policy)
                 :outcome/kind (if challenge-valid? :successful :unsuccessful)
                 :outcome/root outcome-root
                 :outcome/admission-status :admitted :outcome/authority-root authority-root
                 :outcome/admission-root (root :research-challenge-outcome-admission-v1
                                               {:outcome/root outcome-root
                                                :authority/root authority-root})}
        bond-settlement (when (and valid? bond-required?)
                          (bond/settle-challenge
                           (:state bond-post) {:bond-id "eas-research-challenge-1"
                                               :outcome outcome :operation-id "eas-settle-1"}))
        final-bond-state (if bond-required? (:state bond-settlement) (:state bond-initial))
        expected-disposition (if-not bond-required? :not-required
                                     (if challenge-valid? :refund :forfeit))
        expected-balance (if challenge-valid? 500 (- 500 bond-amount))
        actual-balance (get-in final-bond-state [:accounts "principal/c" :synthetic-unit])
        actual-reserve (get-in final-bond-state [:reserve :synthetic-unit] 0)
        lifecycle-valid? (and valid?
                              (if bond-required?
                                (and (:accepted? bond-settlement)
                                     (= expected-disposition (:disposition bond-settlement))
                                     (= expected-balance actual-balance)
                                     (= (if challenge-valid? 0 bond-amount) actual-reserve))
                                (and (nil? bond-post) (nil? bond-settlement)
                                     (= 500 actual-balance) (zero? actual-reserve))))
        costs (merge (if challenge-valid?
                       {:investigation-cost 15 :operating-cost 2}
                       {:investigation-cost 2 :operating-cost 2})
                     payoff-costs)
        strategy-payoff (strategies/payoff
                         {:reward-realised 0
                          :penalties (if (and bond-required? (not challenge-valid?)) bond-amount 0)
                          :investigation-cost (:investigation-cost costs)
                          :operating-cost (:operating-cost costs)
                          :external-benefit (or (:external-benefit costs) 0)
                          :held-capital 0})]
    (when-not lifecycle-valid?
      (throw (ex-info "Research challenge reference did not close"
                      {:bond-required? bond-required?
                       :bond-post (:accepted? bond-post)
                       :prior-status (:ratification/status prior-ratification)
                       :successor-status (:ratification/status successor-ratification)
                       :bond-settlement bond-settlement})))
    {:workflow/schema "prf/research-challenge-reference.v1"
     :workflow/status :complete
     :workflow/stage :settled
     :adjudication/valid? adjudication-valid?
     :strategy/id strategy :strategy/participant-view strategy-view
     :strategy/proposal proposal :strategy/payoff strategy-payoff
     :oracle/challenge-valid? challenge-valid?
     :target target :challenge challenge
     :interaction-records {:initial interaction-records
                           :successor successor-interaction-records}
     :bond/initial (:state bond-initial) :bond/post bond-post
     :prior-ratification prior-ratification
     :successor-target (when challenge-valid? successor)
     :challenge/disposition disposition
     :successor-ratification successor-ratification
     :bond/settlement bond-settlement
     :bond/final final-bond-state
     :bond/required? bond-required?
     :bond/policy-status (if bond-required? :settled :not-required)
     :bond/amount bond-amount
     :ratification/policy
     {:require-independent? require-independent?
      :pending-challenge-policy pending-challenge-policy
      :policy/root (:policy/root policy)}
     :accounting {:challenger {:opening 500
                               :after-post (if bond-required?
                                             (get-in bond-post [:state :accounts "principal/c" :synthetic-unit])
                                             500)
                               :closing actual-balance}
                  :reserve {:closing actual-reserve}}
     :invariants (cond-> {:prior-ratification-valid? prior-valid?
                          :pending-challenge-policy-applied?
                          (if challenge-valid?
                            (= expected-prior-status
                               (:ratification/status prior-ratification))
                            true)
                          :successor-ratified? (if challenge-valid?
                                                 (= :ratified-with-dissent
                                                    (:ratification/status successor-ratification))
                                                 true)
                          :adversarial-challenge-rejected? (if challenge-valid?
                                                             true
                                                             (= :rejected
                                                                (:challenge/status disposition)))
                          :accounting-reconciles? (= 500
                                                     (+ actual-balance actual-reserve))}
                   bond-required? (assoc :bond-posted? (:accepted? bond-post)
                                         :bond-settled? (:accepted? bond-settlement)
                                         :bond-disposition-correct?
                                         (= expected-disposition (:disposition bond-settlement)))
                   (not bond-required?) (assoc :bond-not-required? true))
     :root (root :research-challenge-workflow-v1
                 {:target (:target/root target)
                  :challenge (:challenge/root challenge)
                  :disposition (:challenge/disposition-root disposition)
                  :prior (:ratification/root prior-ratification)
                  :successor (some-> successor-ratification :ratification/root)
                  :strategy (root :research-strategy-proposal-v1 proposal)
                  :ratification-policy (:policy/root policy)
                  :bond/required? bond-required?
                  :bond/amount bond-amount
                  :bond (when bond-required?
                          (get-in bond-settlement [:state :state/root]))})}))
