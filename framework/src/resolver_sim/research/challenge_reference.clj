(ns resolver-sim.research.challenge-reference
  "Deterministic, signed researcher challenge lifecycle reference.

   This composes the existing contribution, challenge, independence,
   ratification, and appeal-bond interfaces. It uses local fixture signing
   keys and synthetic balances; it does not assert external identity or
   operational authority.

   Execution is staged and each stage returns before any later stage runs:
   :prior-ratified, :admitted, :adjudicated, :settled. A defect that belongs to
   a later stage therefore cannot reject an earlier one.

   Admission gates (fail closed, by throwing ex-info with an :error or :reason):
   - the adjudicator's responsibility consent is present, signed by the pinned
     reviewer, bound to this exact target, policy and validity window, and its
     history matches the retained head/count checkpoint;
   - independence relationship specifications are well formed.
   Adjudication is valid only if the adjudicator is independent of the author
   and challenger (admitted relationship records and assessment) and the
   challenged and successor rounds ratify as the adjudication requires."
  (:require [resolver-sim.assurance.subject-decisions :as subject-decisions]
            [resolver-sim.benchmark.researcher-force-authorisation :as decisions]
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
(def ^:private fixture-signed-at "2026-12-01T00:00:00Z")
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

(def ^:private stages #{:prior-ratified :admitted :adjudicated :settled})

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

;; ---------------------------------------------------------------------------
;; Independence
;; ---------------------------------------------------------------------------

(defn- relationship-records
  "Typed relationship records from scenario specifications, scoped to `target`.
   A specification may supersede an earlier one by index."
  [target specifications]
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

(defn independence-check
  "Eligibility input for one reviewer/researcher pair. Independence is decided
   from the supplied relationship records and the scenario's admitted
   assessment (`:admission-status`, `:result`) as of `as-of`. With no
   assessment, an unconflicted pair is :independence-unknown, which does not
   qualify."
  [target left right evidence-root relationships assessment as-of]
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

;; ---------------------------------------------------------------------------
;; Adjudicator responsibility consent
;; ---------------------------------------------------------------------------

(def responsibility-validation-root
  (subject-decisions/root "eas-research-responsibility-verifier.v1"
                          {:version 1
                           :checks [:exact-activity :exact-policy :exact-role
                                    :exact-principal :validity-window]}))

(def responsibility-policy-root
  "sha256:1f77c012fd0c42d48b89bcfd16e4d41b03010942d090641420e3c50eb7bfa22a")

(defn responsibility-verifier
  "The subject-decision verifier for an adjudicator responsibility. It binds the
   responsibility to the exact `target`, `policy`, role, principal and the
   validity window at `as-of`. Public so a fixture generator uses the same
   verifier the reference enforces."
  [target policy responsibility as-of]
  (let [principal-ref (get-in responsibility [:responsibility/principal :principal/ref])]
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
           :evidence/root (:artifact/root (interactions/responsibility-subject responsibility))}))
      {:validation/root (:validation-root policy)})))

(defn- verify-responsibility-consent
  "Verify the adjudicator's consent against `target` or throw. Returns the
   verified consent record (:status :accepted) carried in later artifacts."
  [target consent]
  (when-not (map? consent)
    (throw (ex-info "Challenge adjudicator responsibility consent is required"
                    {:error :responsibility-consent-required})))
  (let [{:keys [policy responsibility history checkpoint as-of]} consent
        subject (when responsibility (interactions/responsibility-subject responsibility))
        subject-root (:artifact/root subject)
        verifier (when (and policy responsibility)
                   (responsibility-verifier target policy responsibility as-of))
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

;; ---------------------------------------------------------------------------
;; Accounting projection
;; ---------------------------------------------------------------------------

(defn flat-accounting
  "Project the workflow's nested :accounting onto the flat, namespaced shape an
   EAS-08 world record pins. :bond/held is capital still held in custody."
  [workflow]
  (let [{:keys [challenger reserve]} (:accounting workflow)]
    {:challenger/opening (:opening challenger)
     :challenger/after-post (:after-post challenger)
     :challenger/closing (:closing challenger)
     :reserve/closing (:closing reserve)
     :bond/held (:bond/held-amount workflow 0)}))

;; ---------------------------------------------------------------------------
;; Preparation: everything that does not depend on an admission gate
;; ---------------------------------------------------------------------------

(defn- prepare
  [{:keys [subject-root evidence-root successor-evidence-root accounting-review-root
           strategy challenge-valid? adjudication payoff-costs bond-amount
           require-independent? pending-challenge-policy challenge-after-ratification?
           organisation-quotas principal-organisations
           initial-interaction-activity-root independence-relationship-specs
           independence-assessment independence-as-of responsibility-consent
           successor-vote-plan]
    :as input}]
  (let [subject-root (or subject-root (root :research-subject-v1 :withdrawal))
        evidence-root (or evidence-root (root :research-evidence-v1 :allocation))
        successor-evidence-root (or successor-evidence-root
                                    (root :research-evidence-v1 :corrected-allocation))
        bond-amount (or bond-amount bond/reference-bond)
        require-independent? (or require-independent? false)
        pending-challenge-policy (or pending-challenge-policy :block-ratification)
        challenges-block? (= :block-ratification pending-challenge-policy)
        challenge-after? (boolean challenge-after-ratification?)
        strategy (or strategy :honest-challenger)
        adjudication (or adjudication (if (false? challenge-valid?) :unsuccessful :successful))
        challenge-valid? (case adjudication
                           :successful true
                           :unsuccessful false
                           :inconclusive nil
                           (throw (ex-info "Challenge reference requires a supported adjudication"
                                           {:error :unsupported-adjudication
                                            :adjudication adjudication})))
        independence-relationship-specs (or independence-relationship-specs [])
        successor-vote-plan (or successor-vote-plan default-successor-vote-plan)
        _ (when-not (and (boolean? require-independent?)
                         (contains? #{:block-ratification :allow-pending-ratification}
                                    pending-challenge-policy))
            (throw (ex-info "Challenge reference received an unsupported ratification policy"
                            {:require-independent? require-independent?
                             :pending-challenge-policy pending-challenge-policy})))
        _ (when-not (and (integer? bond-amount) (not (neg? bond-amount)))
            (throw (ex-info "Challenge reference requires a nonnegative policy bond amount"
                            {:bond-amount bond-amount})))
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
        bond-required? (pos? bond-amount)
        _ (when (and (= :inconclusive adjudication) (or (not bond-required?) challenge-after?))
            ;; A held bond needs a bond, and a held challenge leaves the challenged
            ;; round unresolved, which is a pre-ratification state.
            (throw (ex-info "An inconclusive challenge requires a bond and a pre-ratification challenge"
                            {:error :unsupported-challenge-combination
                             :bond-amount bond-amount
                             :challenge-after-ratification? challenge-after?})))
        workflow-input-root
        (root :research-challenge-stage-input-v1
              {:subject-root subject-root :evidence-root evidence-root
               :successor-evidence-root successor-evidence-root
               :accounting-review-root accounting-review-root
               :strategy strategy :adjudication adjudication
               :payoff-costs payoff-costs :bond-amount bond-amount
               :require-independent? require-independent?
               :pending-challenge-policy pending-challenge-policy
               :challenge-after-ratification? challenge-after?
               :initial-interaction-activity-root initial-interaction-activity-root
               :independence-relationship-specs independence-relationship-specs
               :independence-assessment independence-assessment
               :independence-as-of independence-as-of
               :responsibility-consent responsibility-consent
               :organisation-quotas organisation-quotas
               :principal-organisations principal-organisations
               :successor-vote-plan successor-vote-plan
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
          :policy {:bond bond-amount}
          :prior-outcomes [] :observable-challenge-history []
          :oracle {:challenge-valid? challenge-valid?}
          :hidden-relationships []})
        proposal (strategies/propose strategy strategy-view)
        _ (when-not (and (#{:honest-challenger :spam-challenger} strategy)
                         (= :challenge (:action proposal))
                         (seq (:evidence-roots proposal)))
            (throw (ex-info "Challenge reference requires a bounded challenge strategy and adjudication result"
                            {:strategy strategy :proposal proposal
                             :adjudication adjudication})))
        round-root (root :research-round-v1 :round-1)
        authority-root (root :research-authority-v1 :challenge-policy)
        ;; Quotas and the principal mapping are scenario-declared. A consent is
        ;; bound to the target root, which commits the policy, so a default
        ;; here would silently change the policy of every scenario that omits
        ;; them and invalidate its consent.
        policy (ratification/build-policy
                {:id :research/eas-challenge
                 :authority-root authority-root
                 :eligible-principals (set (vals principals))
                 :threshold 2 :allow-dissent? true
                 :challenges-block? challenges-block?
                 :require-independent? require-independent?
                 :require-validation? false
                 :validation-policy-root nil
                 :organisation-quotas organisation-quotas
                 :principal-organisations principal-organisations})
        target (ratification/build-target
                {:domain :prf/research :subject-root subject-root
                 :evidence-root evidence-root :round-root round-root
                 :policy-root (:policy/root policy) :schema "withdrawal-accounting.v1"})
        challenge (ratification/build-finding-challenge
                   {:target target :author-principal (principal (principals "researcher-a"))
                    :challenger-principal (principal (principals "researcher-c"))
                    :assertion (name (:asserted-correctness proposal))
                    :evidence-roots (:evidence-roots proposal)})
        activity-root (or initial-interaction-activity-root (:target/root target))
        interaction-records
        [(interactions/build-interaction
          {:activity-root activity-root
           :actor (principal (principals "researcher-a"))
           :role :researcher :action :publish-finding :subject-root subject-root
           :evidence-roots [evidence-root]})
         (interactions/build-interaction
          {:activity-root activity-root
           :actor (principal (principals "researcher-c"))
           :role :challenger :action :challenge-finding :subject-root subject-root
           :evidence-roots (:evidence-roots proposal)})]
        app-root (root :research-application-v1
                       {:use-case :research/accountable-withdrawal
                        :target-root (:target/root target)})
        challenger (principal (principals "researcher-c"))
        bond-policy (when bond-required?
                      (:policy (bond-kernel/build-policy
                                {:application-root app-root :id :research/finding-challenge
                                 :asset :synthetic-unit :amount bond-amount :fee 0
                                 :refund-beneficiary challenger
                                 :forfeiture-destination bond/research-reserve
                                 :authority-root authority-root})))]
    {:input input
     :subject-root subject-root :evidence-root evidence-root
     :successor-evidence-root successor-evidence-root
     :accounting-review-root accounting-review-root
     :strategy strategy :strategy-view strategy-view :proposal proposal
     :adjudication adjudication :challenge-valid? challenge-valid?
     :payoff-costs payoff-costs
     :bond-amount bond-amount :bond-required? bond-required?
     :require-independent? require-independent?
     :pending-challenge-policy pending-challenge-policy
     :challenges-block? challenges-block? :challenge-after? challenge-after?
     :relationship-specs independence-relationship-specs
     :assessment independence-assessment :as-of independence-as-of
     :consent responsibility-consent :vote-plan successor-vote-plan
     :workflow-input-root workflow-input-root
     :authority-root authority-root :policy policy :target target
     :challenge challenge :interaction-records interaction-records
     :app-root app-root :challenger challenger :bond-policy bond-policy
     ;; Built lazily: a malformed specification is an admission failure, not a
     ;; failure of a stage that never reads relationships.
     :initial-relationships (delay (relationship-records target independence-relationship-specs))}))

;; ---------------------------------------------------------------------------
;; Stage :prior-ratified
;; ---------------------------------------------------------------------------

(defn- prior-round
  "Reconstruct the challenged (prior) round. A precomputed prior ratification
   supplied by the caller is accepted only if it equals the reconstruction."
  [{:keys [target policy challenge challenge-after? challenge-valid? adjudication
           interaction-records evidence-root require-independent? assessment as-of
           initial-relationships input]}]
  (let [rejected-disposition-base
        {:schema/version "prf/research-finding-challenge-disposition.v1"
         :challenge/root (:challenge/root challenge)
         :challenge/target-root (:target/root target)
         :challenge/policy-root (:policy/root policy)
         :challenge/round-root (:target/round-root target)
         :challenge/status :rejected
         :challenge/adjudicator (principal (principals "researcher-d"))
         :challenge/evidence-root evidence-root
         :challenge/successor-target-root nil}
        rejected-adjudication
        (decisions/build-signed-decision-v2
         "researcher-d" (:target/root target) (:target/root target)
         (:target/round-root target)
         (ratification/challenge-disposition-root rejected-disposition-base)
         :approve private-key
         :signing-key-id "eas-reference-fixture-key" :signed-at fixture-signed-at)
        rejected-disposition
        (ratification/build-challenge-disposition
         {:challenge challenge :status :rejected
          :adjudicator (principal (principals "researcher-d"))
          :evidence-root evidence-root :decision rejected-adjudication})
        contributions (cond-> [(contribution target "researcher-a" "principal/a" :approve :approve nil)
                               (contribution target "researcher-b" "principal/b" :approve :approve nil)]
                        (not challenge-after?)
                        (conj (contribution target "researcher-c" "principal/c" :dissent :challenge
                                            (:challenge/root challenge))))
        independence-checks
        (cond-> []
          require-independent?
          (conj (independence-check target "principal/a" "principal/b" evidence-root
                                    @initial-relationships assessment as-of))
          (not challenge-valid?)
          (into [(independence-check target "principal/d" "principal/a" evidence-root
                                     @initial-relationships assessment as-of)
                 (independence-check target "principal/d" "principal/c" evidence-root
                                     @initial-relationships assessment as-of)]))
        prior-input {:target target :policy policy :contributions contributions
                     :key-bindings (key-bindings)
                     :challenge-records (if challenge-after? [] [challenge])
                     :challenge-dispositions (if (= :unsuccessful adjudication)
                                               (if challenge-after? [] [rejected-disposition])
                                               [])
                     :interaction-records (if challenge-after? [] interaction-records)
                     :independence-checks independence-checks}
        reconstructed (ratification/reconstruct-ratification prior-input)
        supplied (:prior-ratification input)
        prior-ratification (or supplied reconstructed)]
    {:prior-input prior-input
     :prior-ratification prior-ratification
     :rejected-disposition rejected-disposition
     :prior-valid? (and (= prior-ratification reconstructed)
                        (:valid? (ratification/validate-ratification
                                  prior-ratification prior-input)))}))

(defn- prior-ratified-view [ctx]
  (let [{:keys [prior-ratification prior-valid?]} (prior-round ctx)]
    {:workflow/stage :prior-ratified
     :workflow/input-root (:workflow-input-root ctx)
     :target (:target ctx)
     :prior-ratification prior-ratification
     :invariants {:prior-ratification-valid? prior-valid?}}))

;; ---------------------------------------------------------------------------
;; Stage :admitted
;; ---------------------------------------------------------------------------

(defn- admit
  "Apply the admission gates and post the bond. Reads no adjudication data."
  [{:keys [target challenge strategy proposal strategy-view subject-root app-root
           bond-required? bond-policy bond-amount challenger interaction-records
           consent initial-relationships accounting-review-root workflow-input-root
           challenge-after? input]}]
  (let [consent-result (verify-responsibility-consent target consent)
        relationships @initial-relationships
        admission-root (root :research-challenge-admission-v1
                             {:challenge/root (:challenge/root challenge)
                              :application/root app-root})
        admission {:admission/status :admitted :application/root app-root
                   :challenge/root (:challenge/root challenge)
                   :subject/root subject-root :admission/root admission-root}
        bond-initial (bond/initial-state {"principal/c" {:synthetic-unit 500}})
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
        bond-ok? (or (not bond-required?) (true? (:accepted? bond-post)))]
    {:workflow/stage (if bond-ok? :admitted :bond-rejected)
     :workflow/input-root workflow-input-root
     :accounting-review/root accounting-review-root
     :target target :challenge challenge
     :strategy/id strategy :strategy/proposal proposal
     :strategy/participant-view strategy-view
     :interaction-records {:initial interaction-records}
     :relationship-records {:initial relationships}
     :responsibility/consent consent-result
     :bond/initial (:state bond-initial) :bond/post bond-post
     :bond/required? bond-required?
     :prior-ratification (when challenge-after? (:prior-ratification input))
     :admission admission}))

;; ---------------------------------------------------------------------------
;; Stage :adjudicated
;; ---------------------------------------------------------------------------

(defn- adjudicate
  "Reconstruct the challenged round, adjudicate, and ratify any successor. An
   invalid adjudication is returned as :adjudication/valid? false with its
   diagnostics; it is not thrown."
  [{:keys [target policy challenge challenge-valid? adjudication challenge-after?
           successor-evidence-root subject-root vote-plan require-independent?
           assessment as-of relationship-specs challenges-block?] :as ctx}
   admitted]
  (let [{:keys [prior-input prior-ratification prior-valid? rejected-disposition]}
        (prior-round ctx)
        successor (ratification/build-target
                   {:domain (:target/domain target)
                    :subject-root (root :research-subject-v1 {:predecessor subject-root
                                                              :evidence successor-evidence-root})
                    :evidence-root successor-evidence-root
                    :round-root (root :research-round-v1 :round-2)
                    :policy-root (:policy/root policy) :schema (:target/schema target)
                    :predecessor-root (:target/root target)})
        successor-relationships (relationship-records successor relationship-specs)
        disposition-base {:schema/version "prf/research-finding-challenge-disposition.v1"
                          :challenge/root (:challenge/root challenge)
                          :challenge/target-root (:target/root target)
                          :challenge/policy-root (:policy/root policy)
                          :challenge/round-root (:target/round-root target)
                          :challenge/status :superseded
                          :challenge/adjudicator (principal (principals "researcher-d"))
                          :challenge/evidence-root successor-evidence-root
                          :challenge/successor-target-root (:target/root successor)}
        disposition-decision (decisions/build-signed-decision-v2
                              "researcher-d" (:target/root target) (:target/root target)
                              (:target/round-root target)
                              (ratification/challenge-disposition-root disposition-base)
                              :approve private-key
                              :signing-key-id "eas-reference-fixture-key"
                              :signed-at fixture-signed-at)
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
                              (when (= :challenge kind) (:challenge/root challenge))))
              vote-plan)
        successor-checks (cond-> [(independence-check successor "principal/d" "principal/a"
                                                      successor-evidence-root
                                                      successor-relationships assessment as-of)
                                  (independence-check successor "principal/d" "principal/c"
                                                      successor-evidence-root
                                                      successor-relationships assessment as-of)]
                           require-independent?
                           (conj (independence-check successor "principal/a" "principal/b"
                                                     successor-evidence-root
                                                     successor-relationships assessment as-of)))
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
                         :independence-checks successor-checks}
        successor-ratification (when challenge-valid?
                                 (ratification/reconstruct-ratification successor-input))
        successor-valid? (and challenge-valid?
                              (= :ratified-with-dissent
                                 (:ratification/status successor-ratification))
                              (:valid? (ratification/validate-ratification
                                        successor-ratification successor-input)))
        prior-status (:ratification/status prior-ratification)
        expected-prior-status (cond
                                challenge-after? :ratified
                                (or challenges-block? require-independent?) :contested-unresolved
                                :else :ratified-with-dissent)
        expected-invalid-prior-status (if challenge-after? :ratified :ratified-with-dissent)
        disposition-valid?
        (or (nil? disposition)
            (:valid? (ratification/validate-challenge-disposition
                      (if challenge-valid? successor target) policy challenge disposition
                      (key-bindings)
                      (if challenge-valid? successor-checks (:independence-checks prior-input)))))
        adjudication-valid?
        (boolean
         (and prior-valid? disposition-valid?
              (case adjudication
                :successful (and (= expected-prior-status prior-status) successor-valid?)
                :unsuccessful (= expected-invalid-prior-status prior-status)
                :inconclusive (= :contested-unresolved prior-status))))]
    (merge admitted
           {:workflow/stage :adjudicated
            :interaction-records {:initial (get-in admitted [:interaction-records :initial])
                                  :successor (when challenge-valid?
                                               successor-interaction-records)}
            :relationship-records {:initial (get-in admitted [:relationship-records :initial])
                                   :successor (when challenge-valid? successor-relationships)}
            :prior-ratification prior-ratification
            :successor-target (when challenge-valid? successor)
            :challenge/disposition disposition
            :successor-ratification successor-ratification
            :adjudication/valid? adjudication-valid?
            ;; Retained for settlement; see `settle`.
            ::prior-valid? prior-valid?
            ::successor-valid? successor-valid?
            ::expected-prior-status expected-prior-status})))

;; ---------------------------------------------------------------------------
;; Stage :settled
;; ---------------------------------------------------------------------------

(defn- settle
  "Settle the bond and close the lifecycle. An adjudication that is not valid,
   or a bond that does not settle as the adjudication requires, does not close:
   that is thrown."
  [{:keys [policy challenge challenge-valid? adjudication bond-required? bond-amount
           app-root authority-root subject-root bond-policy strategy strategy-view
           proposal payoff-costs require-independent? pending-challenge-policy
           workflow-input-root accounting-review-root target]}
   adjudicated]
  (let [bond-post (:bond/post adjudicated)
        bond-initial-state (:bond/initial adjudicated)
        prior-ratification (:prior-ratification adjudicated)
        successor-ratification (:successor-ratification adjudicated)
        disposition (:challenge/disposition adjudicated)
        prior-valid? (::prior-valid? adjudicated)
        expected-prior-status (::expected-prior-status adjudicated)
        prior-status (:ratification/status prior-ratification)
        successful? (= :successful adjudication)
        unsuccessful? (= :unsuccessful adjudication)
        inconclusive? (= :inconclusive adjudication)
        valid? (and (or (not bond-required?) (true? (:accepted? bond-post)))
                    (true? (:adjudication/valid? adjudicated)))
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
        bond-settlement (when (and valid? bond-required?)
                          (bond/settle-challenge
                           (:state bond-post) {:bond-id "eas-research-challenge-1"
                                               :outcome outcome :operation-id "eas-settle-1"}))
        final-bond-state (if bond-required? (:state bond-settlement) bond-initial-state)
        expected-disposition (if-not bond-required?
                               :not-required
                               (case adjudication
                                 :successful :refund
                                 :unsuccessful :forfeit
                                 :inconclusive :held))
        expected-balance (if successful? 500 (- 500 bond-amount))
        actual-balance (get-in final-bond-state [:accounts "principal/c" :synthetic-unit])
        actual-reserve (get-in final-bond-state [:reserve :synthetic-unit] 0)
        held-amount (if inconclusive?
                      (get-in final-bond-state
                              [:bonds "eas-research-challenge-1" :remaining-custody] 0)
                      0)
        lifecycle-valid? (and valid?
                              (if bond-required?
                                (and (:accepted? bond-settlement)
                                     (= expected-disposition (:disposition bond-settlement))
                                     (= expected-balance actual-balance)
                                     (= (if unsuccessful? bond-amount 0) actual-reserve)
                                     (= (if inconclusive? bond-amount 0) held-amount))
                                (and (nil? bond-post) (nil? bond-settlement)
                                     (= 500 actual-balance) (zero? actual-reserve))))
        costs (merge (if successful?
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
                      {:error :challenge-lifecycle-not-closed
                       :bond-required? bond-required?
                       :bond-post (:accepted? bond-post)
                       :adjudication-valid? (:adjudication/valid? adjudicated)
                       :prior-status prior-status
                       :successor-status (:ratification/status successor-ratification)
                       :bond-settlement bond-settlement})))
    {:workflow/schema "prf/research-challenge-reference.v1"
     :workflow/status (if inconclusive? :held :complete)
     :workflow/stage :settled
     :workflow/input-root workflow-input-root
     :accounting-review/root accounting-review-root
     :adjudication/valid? (:adjudication/valid? adjudicated)
     :challenge/adjudication adjudication
     :strategy/id strategy :strategy/participant-view strategy-view
     :strategy/proposal proposal :strategy/payoff strategy-payoff
     :oracle/challenge-valid? challenge-valid?
     :target target :challenge challenge
     :interaction-records (:interaction-records adjudicated)
     :relationship-records (:relationship-records adjudicated)
     :responsibility/consent (:responsibility/consent adjudicated)
     :bond/initial bond-initial-state :bond/post bond-post
     :prior-ratification prior-ratification
     :successor-target (:successor-target adjudicated)
     :challenge/disposition disposition
     :successor-ratification successor-ratification
     :bond/settlement bond-settlement
     :bond/final final-bond-state
     :bond/required? bond-required?
     :bond/policy-status (cond (not bond-required?) :not-required
                               inconclusive? :held
                               :else :settled)
     :bond/amount bond-amount
     :bond/held-amount held-amount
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
                          (case adjudication
                            :successful (= expected-prior-status prior-status)
                            :inconclusive (= :contested-unresolved prior-status)
                            true)
                          :successor-ratified? (if successful?
                                                 (= :ratified-with-dissent
                                                    (:ratification/status successor-ratification))
                                                 true)
                          :adversarial-challenge-rejected? (if unsuccessful?
                                                             (= :rejected (:challenge/status disposition))
                                                             true)
                          :accounting-reconciles? (= 500 (+ actual-balance actual-reserve held-amount))}
                   bond-required? (assoc :bond-posted? (:accepted? bond-post)
                                         :bond-settled? (:accepted? bond-settlement)
                                         :bond-disposition-correct?
                                         (= expected-disposition (:disposition bond-settlement)))
                   (not bond-required?) (assoc :bond-not-required? true)
                   inconclusive? (assoc :held-while-unresolved?
                                        (and (= :held (:disposition bond-settlement))
                                             (= :contested-unresolved prior-status))))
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

(defn- public-view
  "Drop the keys one stage hands to the next."
  [stage-result]
  (dissoc stage-result ::prior-valid? ::successor-valid? ::expected-prior-status))

;; ---------------------------------------------------------------------------
;; Entry point
;; ---------------------------------------------------------------------------

(defn execute-reference
  "Run the challenge lifecycle up to `:stop-after` and return that stage's
   result: :prior-ratified, :admitted, :adjudicated, or the complete workflow
   when `:stop-after` is nil or :settled. Later stages do not run, so their
   failures cannot reject an earlier stage.

   Admission throws ex-info (with :error or :reason) when consent or
   relationship specifications fail. Adjudication reports an invalid result as
   `:adjudication/valid? false`. Only settlement throws, when the lifecycle does
   not close.

   `:adjudication` is :successful, :unsuccessful or :inconclusive (a held bond).
   When absent it follows `:challenge-valid?`."
  [input]
  (let [stop (:stop-after input)]
    (when-not (or (nil? stop) (contains? stages stop))
      (throw (ex-info "Challenge reference received an unsupported stop stage"
                      {:error :unsupported-stage :stop-after stop})))
    (let [ctx (prepare input)]
      (if (= :prior-ratified stop)
        (prior-ratified-view ctx)
        (let [admitted (admit ctx)]
          (if (= :admitted stop)
            admitted
            (let [adjudicated (adjudicate ctx admitted)]
              (if (= :adjudicated stop)
                (public-view adjudicated)
                (settle ctx adjudicated)))))))))
