;; Probe only, not production code. e3fa0c55 challenge_reference.clj, namespace renamed to e3.challenge-reference,
;; with decision 9 applied (explicit :require-validation? false :validation-policy-root nil).
(ns e3.challenge-reference
  "Deterministic, signed researcher challenge lifecycle reference.

   This composes the existing contribution, challenge, independence,
   ratification, and appeal-bond interfaces. It uses local fixture signing
   keys and synthetic balances; it does not assert external identity or
   operational authority."
  (:require [resolver-sim.benchmark.researcher-force-authorisation :as decisions]
            [resolver-sim.assurance.subject-decisions :as subject-decisions]
            [resolver-sim.economics.appeal-bond :as bond-kernel]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.research.appeal-bond :as bond]
            [resolver-sim.research.interactions :as interactions]
            [resolver-sim.research.ratification :as ratification]
            [resolver-sim.research.strategies :as strategies]))

(def ^:private private-key "framework/test/fixtures/signing-keys/test-researcher-signing-key")
(def ^:private public-key "framework/test/fixtures/signing-keys/test-researcher-signing-key.pub")
(def ^:private principals
  {"researcher-a" "principal/a" "researcher-b" "principal/b"
   "researcher-c" "principal/c" "researcher-d" "principal/d"})
(def ^:private default-successor-vote-plan
  [{:researcher "researcher-a" :principal-id "principal/a"
    :outcome :approve :kind :approve}
   {:researcher "researcher-b" :principal-id "principal/b"
    :outcome :approve :kind :approve}
   {:researcher "researcher-c" :principal-id "principal/c"
    :outcome :dissent :kind :challenge}])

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

(defn- contribution [target researcher principal-ref outcome kind evidence-root signed-at]
  (let [subject (ratification/contribution-subject-root
                 {:target-root (:target/root target) :principal-id principal-ref
                  :kind kind :evidence-root evidence-root})
        signed (decisions/build-signed-decision-v2
                researcher (:target/root target) (:target/root target)
                (:target/round-root target) subject outcome private-key
                :signing-key-id "eas-reference-fixture-key"
                :signed-at signed-at
                :dissent-reason (when (= outcome :dissent) "challenge is under adjudication"))]
    (ratification/build-contribution
     {:target target :principal-id principal-ref :decision signed :kind kind
      :evidence-root evidence-root})))

(defn- relationship-records [target specifications]
  (when-not (vector? specifications)
    (throw (ex-info "Independence relationship specifications must be a vector"
                    {:error :invalid-independence-relationship-specifications})))
  (reduce (fn [records [index specification]]
            (let [{:keys [type subjects provenance evidence-roots status valid-from
                          valid-until determination-root supersedes-index]} specification
                  subjects (mapv (fn [subject]
                                   (principal (get principals subject subject))) subjects)
                  evidence-roots (or evidence-roots
                                     [(root :research-relationship-evidence-v1
                                            {:target-root (:target/root target)
                                             :index index
                                             :specification specification})])
                  supersedes-root (when (some? supersedes-index)
                                    (if (and (integer? supersedes-index)
                                             (<= 0 supersedes-index)
                                             (< supersedes-index (count records)))
                                      (:relationship/root (nth records supersedes-index))
                                      (throw (ex-info "Relationship supersession index is invalid"
                                                      {:error :invalid-relationship-supersession
                                                       :index index
                                                       :supersedes-index supersedes-index}))))
                  determination-root (or determination-root
                                         (when (= status :verified)
                                           (root :research-relationship-determination-v1
                                                 {:target-root (:target/root target)
                                                  :index index
                                                  :specification specification})))]
              (conj records
                    (interactions/build-relationship
                     {:type type :subjects subjects
                      :activity-root (:target/root target)
                      :provenance (or provenance :scenario-declared)
                      :evidence-roots evidence-roots :status status
                      :valid-from valid-from :valid-until valid-until
                      :determination-root determination-root
                      :supersedes-root supersedes-root}))))
          [] (map-indexed vector specifications)))

(defn- independence-check [target left right evidence-root relationships assessment as-of]
  {:eligibility/researcher (principal left)
   :eligibility/reviewer (principal right)
   :eligibility/as-of as-of
   :eligibility/relationships relationships
   :eligibility/assessment
   (when assessment
     {:assessment/activity-root (:target/root target)
      :assessment/principal-refs (vec (sort [left right]))
      :assessment/root (root :research-independence-assessment-v1
                             {:target-root (:target/root target)
                              :evidence-root evidence-root
                              :pair (vec (sort [left right]))
                              :assessment assessment})
      :assessment/admission-status (:admission-status assessment)
      :assessment/result (:result assessment)})})

(def responsibility-validation-root
  (subject-decisions/root "eas-research-responsibility-verifier.v1"
                          {:version 1
                           :checks [:exact-activity :exact-policy :exact-role
                                    :exact-principal :validity-window]}))

(def responsibility-policy-root
  "sha256:1f77c012fd0c42d48b89bcfd16e4d41b03010942d090641420e3c50eb7bfa22a")

(defn- verify-responsibility-consent [target consent]
  (when-not (map? consent)
    (throw (ex-info "Challenge adjudicator responsibility consent is required"
                    {:error :responsibility-consent-required})))
  (let [{:keys [policy responsibility history checkpoint as-of]} consent
        subject (when responsibility (interactions/responsibility-subject responsibility))
        subject-root (:artifact/root subject)
        principal-ref (get-in responsibility [:responsibility/principal :principal/ref])
        verifier (when (and policy responsibility)
                   (with-meta
                     (fn [resolved]
                       (let [body (:responsibility/body resolved)
                             rebuilt (try
                                       (interactions/build-responsibility
                                        {:activity-root (:responsibility/activity-root body)
                                         :policy-root (:responsibility/policy-root body)
                                         :principal (:responsibility/principal body)
                                         :role (:responsibility/role body)
                                         :scope (:responsibility/scope body)
                                         :obligations (:responsibility/obligations body)
                                         :valid-from (:responsibility/valid-from body)
                                         :valid-until (:responsibility/valid-until body)
                                         :predecessor-root (:responsibility/predecessor-root body)})
                                       (catch Exception _ nil))
                             valid? (and (= body (dissoc rebuilt :responsibility/root))
                                         (= (:responsibility/root responsibility)
                                            (:responsibility/root resolved))
                                         (= (:target/root target)
                                            (:responsibility/activity-root body))
                                         (= (:artifact/root policy)
                                            (:responsibility/policy-root body))
                                         (= :reviewer (:responsibility/role body))
                                         (= "principal/d" principal-ref)
                                         (integer? as-of)
                                         (or (nil? (:responsibility/valid-from body))
                                             (<= (:responsibility/valid-from body) as-of))
                                         (or (nil? (:responsibility/valid-until body))
                                             (< as-of (:responsibility/valid-until body))))]
                         {:verified? valid? :eligible? valid?
                          :scope (:responsibility/scope body)
                          :evidence/root subject-root}))
                     {:validation/root (:validation-root policy)}))
        subjects (when subject {subject-root subject})
        state (when (and policy verifier subjects (vector? history) checkpoint)
                (subject-decisions/reconstruct-at policy verifier subjects history checkpoint))]
    (when-not (and (= responsibility-policy-root (:artifact/root policy))
                   (= responsibility-validation-root (:validation-root policy))
                   (= :prf/research (:domain policy))
                   (= :prf/accountability (:purpose policy))
                   (= "researcher-responsibility.v1" (:subject-schema policy))
                   (= "research/challenge-adjudication" (:scope policy))
                   (= (:artifact/root policy)
                      (:responsibility/policy-root responsibility))
                   (= "principal/d" (get-in policy [:reviewer :id]))
                   (interactions/accepted-responsibility? state responsibility))
      (throw (ex-info "Challenge adjudicator responsibility consent did not verify"
                      {:error :responsibility-consent-invalid})))
    {:policy/root (:artifact/root policy)
     :responsibility/root (:responsibility/root responsibility)
     :subject/root subject-root
     :decision/root (get-in state [:decisions subject-root :artifact/root])
     :history/root (:history/root state) :history/sequence (:sequence state)
     :checkpoint checkpoint :as-of as-of :status :accepted}))

(defn- stop-at-stage! [requested stage result]
  (when (= requested stage)
    (throw (ex-info "Challenge reference stage reached"
                    {::staged-result (assoc result :workflow/stage stage)}))))

(defn execute-reference
  "Execute a bounded exact-target challenge lifecycle from signed interactions
   and a synthetic bond through one of three adjudication states: successful
   challenge with successor ratification/refund, rejected challenge with
   forfeiture, or inconclusive challenge with unresolved ratification/held
   custody. `prior-ratified?` models a challenge against an already accepted
   predecessor; otherwise a pending challenge blocks that predecessor round.
   An optional successor vote plan supplies scenario-declared signed
   contributions through the same ratification reconstruction and is committed
   in the workflow input root.
   A policy-pinned, signed adjudicator responsibility history and its head/count
   checkpoint are mandatory inputs. Returns the rooted intermediate artifacts
   and final bond state."
  [{:keys [subject-root evidence-root successor-evidence-root accounting-review-root strategy
           challenge-valid? adjudication payoff-costs signed-at
           initial-interaction-activity-root independence-relationship-specs
           independence-assessment independence-as-of responsibility-consent
           organisation-quotas principal-organisations prior-ratified?
           successor-vote-plan
           stop-after]
    :as input}]
  (try
    (let [subject-root (or subject-root (root :research-subject-v1 :withdrawal))
          evidence-root (or evidence-root (root :research-evidence-v1 :allocation))
          signed-at (or signed-at "2000-01-01T00:00:00Z")
          strategy (or strategy :honest-challenger)
          adjudication (or adjudication (if (false? challenge-valid?) :unsuccessful :successful))
          successor-evidence-root (or successor-evidence-root
                                      (root :research-evidence-v1 :corrected-allocation))
          challenge-valid? (case adjudication
                             :successful true
                             :unsuccessful false
                             :inconclusive nil)
          independence-relationship-specs (or independence-relationship-specs [])
          successor-vote-plan (or successor-vote-plan default-successor-vote-plan)
          _ (when-not (and (vector? successor-vote-plan)
                           (every? (fn [vote]
                                     (let [{:keys [researcher principal-id outcome kind]} vote]
                                       (and (map? vote)
                                            (string? researcher) (string? principal-id)
                                            (#{:approve :dissent} outcome)
                                            (#{:approve :challenge} kind)
                                            (= (= :dissent outcome) (= :challenge kind)))))
                                   successor-vote-plan))
              (throw (ex-info "Successor vote plan must contain signed approvals or challenge dissents"
                              {:error :invalid-successor-vote-plan
                               :successor-vote-plan successor-vote-plan})))
          workflow-input-root
          (root :research-challenge-stage-input-v1
                {:subject-root subject-root :evidence-root evidence-root
                 :successor-evidence-root successor-evidence-root
                 :accounting-review-root accounting-review-root
                 :strategy strategy :challenge-valid? challenge-valid?
                 :adjudication adjudication :payoff-costs payoff-costs
                 :signed-at signed-at
                 :initial-interaction-activity-root initial-interaction-activity-root
                 :independence-relationship-specs independence-relationship-specs
                 :independence-assessment independence-assessment
                 :independence-as-of independence-as-of
                 :responsibility-consent responsibility-consent
                 :organisation-quotas organisation-quotas
                 :principal-organisations principal-organisations
                 :successor-vote-plan successor-vote-plan
                 :prior-ratified? prior-ratified?
                 :prior-ratification/root
                 (some-> (:prior-ratification input) :ratification/root)})
          strategy-view
          (strategies/participant-view
           {:participant/id :researcher/challenger :role :challenger :budget 500}
           {:published-findings [{:finding/root subject-root}]
            :available-evidence (if (= strategy :honest-challenger)
                                  [{:evidence/root evidence-root
                                    :evidence/finding-root subject-root
                                    :evidence/status :admitted}]
                                  [])
            :policy {:bond bond/reference-bond}
            :prior-outcomes [] :observable-challenge-history []
            :oracle {:challenge-valid? challenge-valid?}
            :hidden-relationships []})
          proposal (strategies/propose strategy strategy-view)
          _ (when-not (and (#{:honest-challenger :spam-challenger} strategy)
                           (= :challenge (:action proposal))
                           (seq (:evidence-roots proposal))
                           (#{:successful :unsuccessful :inconclusive} adjudication))
              (throw (ex-info "Challenge reference requires a bounded challenge strategy and adjudication result"
                              {:strategy strategy :proposal proposal
                               :adjudication adjudication})))
          round-root (root :research-round-v1 :round-1)
          authority-root (root :research-authority-v1 :challenge-policy)
          policy (ratification/build-policy
                  {:id :research/eas-challenge
                   :authority-root authority-root
                   :eligible-principals (set (vals principals))
                   :threshold 2 :allow-dissent? true :challenges-block? true
                   :require-independent? false :require-validation? false :validation-policy-root nil
                   :organisation-quotas organisation-quotas
                   :principal-organisations principal-organisations})
          target (ratification/build-target
                  {:domain :prf/research :subject-root subject-root
                   :evidence-root evidence-root :round-root round-root
                   :policy-root (:policy/root policy) :schema "withdrawal-accounting.v1"})
          responsibility-consent-result
          (verify-responsibility-consent target responsibility-consent)
          initial-relationship-records
          (relationship-records target independence-relationship-specs)
          challenge (ratification/build-finding-challenge
                     {:target target :author-principal (principal (principals "researcher-a"))
                      :challenger-principal (principal (principals "researcher-c"))
                      :assertion (name (:asserted-correctness proposal))
                      :evidence-roots (:evidence-roots proposal)})
          interaction-records
          [(interactions/build-interaction
            {:activity-root (or initial-interaction-activity-root (:target/root target))
             :actor (principal (principals "researcher-a"))
             :role :researcher :action :publish-finding :subject-root subject-root
             :evidence-roots [evidence-root]})
           (interactions/build-interaction
            {:activity-root (or initial-interaction-activity-root (:target/root target))
             :actor (principal (principals "researcher-c"))
             :role :challenger :action :challenge-finding :subject-root subject-root
             :evidence-roots (:evidence-roots proposal)})]
          app-root (root :research-application-v1
                         {:use-case :research/accountable-withdrawal
                          :target-root (:target/root target)})
          challenger (principal (principals "researcher-c"))
          bond-policy-result (bond-kernel/build-policy
                              {:application-root app-root :id :research/finding-challenge
                               :asset :synthetic-unit :amount bond/reference-bond :fee 0
                               :refund-beneficiary challenger
                               :forfeiture-destination bond/research-reserve
                               :authority-root authority-root})
          bond-policy (:policy bond-policy-result)
          admission-root (root :research-challenge-admission-v1
                               {:challenge/root (:challenge/root challenge)
                                :application/root app-root})
          admission {:admission/status :admitted :application/root app-root
                     :challenge/root (:challenge/root challenge)
                     :subject/root subject-root :admission/root admission-root}
          bond-initial (bond/initial-state
                        {"principal/c" {:synthetic-unit 500}})
          bond-post (bond/post-challenge
                     (:state bond-initial)
                     {:bond-id "eas-research-challenge-1" :application-root app-root
                      :challenge-root (:challenge/root challenge) :subject-root subject-root
                      :challenger challenger :payer challenger :funder challenger
                      :asset :synthetic-unit :policy bond-policy :operation-id "eas-post-1"
                      :admission admission
                      :custody {:custody/basis :modeled :application/root app-root
                                :challenge/root (:challenge/root challenge)
                                :subject/root subject-root :policy/root (:policy/root bond-policy)
                                :custody/asset :synthetic-unit :custody/amount bond/reference-bond
                                :custody/proof-root (root :research-custody-v1
                                                          (:challenge/root challenge))}})
          prior-contributions (cond-> [(contribution target "researcher-a" "principal/a" :approve :approve nil signed-at)
                                       (contribution target "researcher-b" "principal/b" :approve :approve nil signed-at)]
                                (not prior-ratified?)
                                (conj (contribution target "researcher-c" "principal/c" :dissent :challenge
                                                    (:challenge/root challenge) signed-at)))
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
           :signing-key-id "eas-reference-fixture-key" :signed-at signed-at)
          rejected-disposition
          (ratification/build-challenge-disposition
           {:challenge challenge :status :rejected
            :adjudicator (principal (principals "researcher-d"))
            :evidence-root evidence-root :decision rejected-adjudication})
          prior-input {:target target :policy policy :contributions prior-contributions
                       :key-bindings (key-bindings)
                       :challenge-records (if prior-ratified? [] [challenge])
                       :challenge-dispositions (if (= :unsuccessful adjudication)
                                                 [rejected-disposition] [])
                       :interaction-records (if prior-ratified? [] interaction-records)
                       :independence-checks
                       (when-not challenge-valid?
                         [(independence-check target "principal/d" "principal/a"
                                              evidence-root initial-relationship-records
                                              independence-assessment independence-as-of)
                          (independence-check target "principal/d" "principal/c"
                                              evidence-root initial-relationship-records
                                              independence-assessment independence-as-of)])}
          reconstructed-prior-ratification (ratification/reconstruct-ratification prior-input)
          precomputed-prior-ratification (:prior-ratification input)
          prior-ratification (or precomputed-prior-ratification
                                 reconstructed-prior-ratification)
          prior-valid? (and (= prior-ratification reconstructed-prior-ratification)
                            (:valid? (ratification/validate-ratification
                                      prior-ratification prior-input)))
          _prior-ratification-stop
          (stop-at-stage! stop-after :prior-ratified
                          {:workflow/input-root workflow-input-root
                           :target target
                           :prior-ratification prior-ratification
                           :prior-ratification-valid? prior-valid?
                           :workflow/stage :prior-ratified})
          _challenge-admission-stop
          (stop-at-stage! stop-after :admitted
                          {:workflow/input-root workflow-input-root
                           :accounting-review/root accounting-review-root
                           :target target :challenge challenge
                           :strategy/id strategy :strategy/proposal proposal
                           :interaction-records {:initial interaction-records}
                           :relationship-records {:initial initial-relationship-records}
                           :responsibility/consent responsibility-consent-result
                           :bond/initial (:state bond-initial) :bond/post bond-post
                           :prior-ratification (when prior-ratified? prior-ratification)
                           :admission admission})
          successor (ratification/build-target
                     {:domain (:target/domain target)
                      :subject-root (root :research-subject-v1 {:predecessor subject-root
                                                                :evidence successor-evidence-root})
                      :evidence-root successor-evidence-root
                      :round-root (root :research-round-v1 :round-2)
                      :policy-root (:policy/root policy) :schema (:target/schema target)
                      :predecessor-root (:target/root target)})
          successor-relationship-records
          (relationship-records successor independence-relationship-specs)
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
          disposition-decision (decisions/build-signed-decision-v2
                                "researcher-d" (:target/root target) (:target/root target)
                                (:target/round-root target) disposition-root :approve private-key
                                :signing-key-id "eas-reference-fixture-key" :signed-at signed-at)
          superseded-disposition
          (ratification/build-challenge-disposition
           {:challenge challenge :status :superseded
            :adjudicator (principal (principals "researcher-d"))
            :evidence-root successor-evidence-root
            :successor-target-root (:target/root successor)
            :decision disposition-decision})
          disposition (case adjudication
                        :successful superseded-disposition
                        :unsuccessful rejected-disposition
                        nil)
          successor-contributions
          (mapv (fn [{:keys [researcher principal-id outcome kind]}]
                  (contribution successor researcher principal-id outcome kind
                                (when (= :challenge kind) (:challenge/root challenge))
                                signed-at))
                successor-vote-plan)
          independence-checks [(independence-check successor "principal/d" "principal/a"
                                                   successor-evidence-root
                                                   successor-relationship-records
                                                   independence-assessment independence-as-of)
                               (independence-check successor "principal/d" "principal/c"
                                                   successor-evidence-root
                                                   successor-relationship-records
                                                   independence-assessment independence-as-of)]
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
          successor-valid? (and challenge-valid?
                                (= :ratified-with-dissent
                                   (:ratification/status successor-ratification))
                                (:valid? (ratification/validate-ratification
                                          successor-ratification successor-input)))
          _challenge-adjudication-stop
          (stop-at-stage! stop-after :adjudicated
                          {:workflow/input-root workflow-input-root
                           :accounting-review/root accounting-review-root
                           :target target :challenge challenge
                           :strategy/id strategy :strategy/proposal proposal
                           :interaction-records {:initial interaction-records
                                                 :successor (when challenge-valid?
                                                              successor-interaction-records)}
                           :relationship-records {:initial initial-relationship-records
                                                  :successor (when challenge-valid?
                                                               successor-relationship-records)}
                           :responsibility/consent responsibility-consent-result
                           :bond/initial (:state bond-initial) :bond/post bond-post
                           :prior-ratification prior-ratification
                           :successor-target (when challenge-valid? successor)
                           :challenge/disposition disposition
                           :successor-ratification successor-ratification
                           :adjudication/valid? (and prior-valid?
                                                     (case adjudication
                                                       :successful successor-valid?
                                                       :unsuccessful (= :ratified-with-dissent
                                                                        (:ratification/status prior-ratification))
                                                       :inconclusive (= :contested-unresolved
                                                                        (:ratification/status prior-ratification))))})
          valid? (and (:accepted? bond-post)
                      (case adjudication
                        :successful (and (= (if prior-ratified? :ratified :contested-unresolved)
                                            (:ratification/status prior-ratification))
                                         successor-valid?)
                        :unsuccessful (and prior-valid?
                                           (= :ratified-with-dissent
                                              (:ratification/status prior-ratification)))
                        :inconclusive (and prior-valid?
                                           (= :contested-unresolved
                                              (:ratification/status prior-ratification)))))
          outcome-root (root :research-challenge-outcome-v1
                             {:challenge/root (:challenge/root challenge)
                              :disposition/root (:challenge/disposition-root disposition)
                              :ratification/root (if challenge-valid?
                                                   (:ratification/root successor-ratification)
                                                   (:ratification/root prior-ratification))})
          outcome {:application/root app-root :challenge/root (:challenge/root challenge)
                   :subject/root subject-root :policy/root (:policy/root bond-policy)
                   :outcome/kind adjudication
                   :outcome/root outcome-root
                   :outcome/admission-status :admitted :outcome/authority-root authority-root
                   :outcome/admission-root (root :research-challenge-outcome-admission-v1
                                                 {:outcome/root outcome-root
                                                  :authority/root authority-root})}
          bond-settlement (when valid?
                            (bond/settle-challenge
                             (:state bond-post) {:bond-id "eas-research-challenge-1"
                                                 :outcome outcome :operation-id "eas-settle-1"}))
          expected-disposition (case adjudication
                                 :successful :refund
                                 :unsuccessful :forfeit
                                 :inconclusive :held)
          expected-balance (if challenge-valid? 500 400)
          lifecycle-valid? (and valid? (:accepted? bond-settlement)
                                (= expected-disposition (:disposition bond-settlement))
                                (= expected-balance (get-in bond-settlement
                                                            [:state :accounts "principal/c" :synthetic-unit]))
                                (= (if (= :unsuccessful adjudication) 100 0)
                                   (get-in bond-settlement [:state :reserve :synthetic-unit] 0)))
          costs (merge (if challenge-valid?
                         {:investigation-cost 15 :operating-cost 2}
                         {:investigation-cost 2 :operating-cost 2})
                       payoff-costs)
          strategy-payoff (strategies/payoff
                           {:reward-realised 0
                            :penalties (if challenge-valid? 0 bond/reference-bond)
                            :investigation-cost (:investigation-cost costs)
                            :operating-cost (:operating-cost costs)
                            :external-benefit (or (:external-benefit costs) 0)
                            :held-capital 0})]
      (when-not lifecycle-valid?
        (throw (ex-info "Research challenge reference did not close"
                        {:bond-post (:accepted? bond-post)
                         :prior-status (:ratification/status prior-ratification)
                         :successor-status (:ratification/status successor-ratification)
                         :bond-settlement bond-settlement})))
      {:workflow/schema "prf/research-challenge-reference.v1"
       :workflow/status (if (= :inconclusive adjudication) :held :complete)
       :workflow/input-root workflow-input-root
       :accounting-review/root accounting-review-root
       :strategy/id strategy :strategy/participant-view strategy-view
       :strategy/proposal proposal :strategy/payoff strategy-payoff
       :oracle/challenge-valid? challenge-valid?
       :challenge/adjudication adjudication
       :target target :challenge challenge
       :interaction-records {:initial interaction-records
                             :successor (when challenge-valid?
                                          successor-interaction-records)}
       :relationship-records {:initial initial-relationship-records
                              :successor (when challenge-valid?
                                           successor-relationship-records)}
       :responsibility/consent responsibility-consent-result
       :bond/initial (:state bond-initial) :bond/post bond-post
       :prior-ratification prior-ratification
       :successor-target (when challenge-valid? successor)
       :challenge/disposition disposition
       :successor-ratification successor-ratification
       :bond/settlement bond-settlement
       :bond/final (:state bond-settlement)
       :accounting {:challenger/opening 500
                    :challenger/after-post (get-in bond-post [:state :accounts "principal/c" :synthetic-unit])
                    :challenger/closing (get-in bond-settlement [:state :accounts "principal/c" :synthetic-unit])
                    :reserve/closing (get-in bond-settlement [:state :reserve :synthetic-unit] 0)
                    :bond/held (if (= :held (get-in bond-settlement
                                                    [:state :bonds "eas-research-challenge-1"
                                                     :bond/status]))
                                 bond/reference-bond 0)}
       :invariants {:bond-posted? (:accepted? bond-post)
                    :bond-settled? (:accepted? bond-settlement)
                    :prior-ratification-valid? prior-valid?
                    :challenge-target-matches-prior?
                    (= (:ratification/target-root prior-ratification)
                       (:challenge/target-root challenge))
                    :successor-target-extends-prior?
                    (if challenge-valid?
                      (= (:ratification/target-root prior-ratification)
                         (:target/predecessor-root successor))
                      (nil? successor-ratification))
                    :challenged-round-status-correct?
                    (case adjudication
                      :successful (= (if prior-ratified? :ratified :contested-unresolved)
                                     (:ratification/status prior-ratification))
                      :unsuccessful (= :ratified-with-dissent
                                       (:ratification/status prior-ratification))
                      :inconclusive (= :contested-unresolved
                                       (:ratification/status prior-ratification)))
                    :successor-round-status-correct?
                    (case adjudication
                      :successful (= :ratified-with-dissent
                                     (:ratification/status successor-ratification))
                      (:unsuccessful :inconclusive) (nil? successor-ratification))
                    :held-while-unresolved? (if (= :inconclusive adjudication)
                                              (and (= :held (:disposition bond-settlement))
                                                   (= :contested-unresolved
                                                      (:ratification/status prior-ratification)))
                                              true)
                    :challenge-disposition-correct?
                    (case adjudication
                      :successful (= :superseded (:challenge/status disposition))
                      :unsuccessful (= :rejected (:challenge/status disposition))
                      :inconclusive (nil? disposition))
                    :bond-disposition-correct? (= expected-disposition
                                                  (:disposition bond-settlement))
                    :accounting-reconciles? (= 500
                                               (+ (get-in bond-settlement
                                                          [:state :accounts "principal/c" :synthetic-unit])
                                                  (get-in bond-settlement
                                                          [:state :reserve :synthetic-unit] 0)
                                                  (get-in bond-settlement
                                                          [:state :bonds "eas-research-challenge-1"
                                                           :remaining-custody] 0)))}
       :workflow/stage :settled
       :root (root :research-challenge-workflow-v1
                   {:target (:target/root target)
                    :challenge (:challenge/root challenge)
                    :disposition (:challenge/disposition-root disposition)
                    :prior (:ratification/root prior-ratification)
                    :successor (some-> successor-ratification :ratification/root)
                    :strategy (root :research-strategy-proposal-v1 proposal)
                    :bond (get-in bond-settlement [:state :state/root])})})
    (catch clojure.lang.ExceptionInfo e
      (if-let [staged (::staged-result (ex-data e))]
        staged
        (throw e)))))
