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
            [resolver-sim.research.responsibility-consent :as consent]
            [resolver-sim.research.relationship-determination :as determination]
            [resolver-sim.research.strategies :as strategies]))

(def ^:private private-key "framework/test/fixtures/signing-keys/test-researcher-signing-key")
(def ^:private public-key "framework/test/fixtures/signing-keys/test-researcher-signing-key.pub")
;; The reference workflow is deterministic. Its signed decisions carry a fixed
;; `signed-at` that represents simulated signing time in the reference scenario,
;; not an authentic historical signing event. It is not read from the wall clock,
;; so every root the workflow produces is reproducible.
(def ^:private reference-signed-at "2026-01-01T00:00:00Z")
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
                :signing-key-id "eas-reference-fixture-key"
                :signed-at reference-signed-at
                :dissent-reason (when (= outcome :dissent) "challenge is under adjudication"))]
    (ratification/build-contribution
     {:target target :principal-id principal-ref :decision signed :kind kind
      :evidence-root evidence-root})))

(defn- relationship-set
  "Build the scenario's relationship specs as canonical records for one activity
   through `interactions/build-relationship`. A spec's `:supersedes-index` links to
   an earlier record's root; the link takes effect only under the canonical
   supersession rule. A spec the canonical builder refuses (for example a verified
   record without determination-backed evidence) is reported in `:errors`, never
   repaired, and makes the whole set incomplete."
  [activity-root specs determinations]
  (reduce
   (fn [{:keys [records errors]} [index spec]]
     (try
       (let [superseded (some->> (:supersedes-index spec) (nth records))
             ;; A verified record is built only from an accepted determination
             ;; (its evidence, status and temporal applicability come from it).
             determination (get determinations (:determination-root spec))
             ;; A spec that names a determination uses it only if it was accepted
             ;; and is scoped to this activity, type and pair. Otherwise the spec
             ;; is refused (fail closed) and never falls back to declared fields.
             _ (when (:determination-root spec)
                 (when-not determination
                   (throw (ex-info "determination not accepted"
                                   {:error :determination-not-accepted})))
                 (when-let [violation (determination/binding-violation
                                       determination
                                       {:activity-root activity-root
                                        :relationship-type (:type spec)
                                        :pair (:subjects spec)})]
                   (throw (ex-info "determination not applicable" {:error violation}))))]
         {:records (conj records
                         (interactions/build-relationship
                          {:type (:type spec)
                           :subjects (mapv principal (:subjects spec))
                           :activity-root activity-root
                           :provenance (if determination
                                         :independent-determination (:provenance spec))
                           :evidence-roots (if determination
                                             (vec (:determination/evidence-roots determination))
                                             (vec (:evidence-roots spec [])))
                           :status (if determination
                                     (:determination/status determination) (:status spec))
                           :valid-from (if determination
                                         (:determination/valid-from determination)
                                         (:valid-from spec))
                           :valid-until (if determination
                                          (:determination/valid-until determination)
                                          (:valid-until spec))
                           :determination-root (:determination-root spec)
                           :supersedes-root (:relationship/root superseded)}))
          :errors errors})
       (catch Exception e
         {:records records
          :errors (conj errors {:index index
                                :error (or (:error (ex-data e)) :invalid-relationship-spec)})})))
   {:records [] :errors []}
   (map-indexed vector specs)))

(defn- independence-check
  "Canonical eligibility basis for one participant pair. The relationship set is
   complete only when the scenario's explicit universe basis covers both
   participants at the evaluation point and every spec built. An admitted
   assessment is bound to the exact relationship set, responsibility, policy and
   admitting authority. Without those, the pair resolves to unknown or unresolved,
   never independent. Nothing here asserts independence by itself."
  [{:keys [activity relationships set-errors? universe as-of assessment
           responsibility-root policy-root authority-root]}
   left right]
  (let [researcher (principal left)
        reviewer (principal right)
        refs (set (:completeness/principal-refs universe))
        complete? (boolean (and (not set-errors?)
                                (map? universe)
                                (string? (:completeness/basis universe))
                                (seq (:completeness/basis universe))
                                (= as-of (:completeness/as-of universe))
                                (contains? refs left)
                                (contains? refs right)))
        assessment-record
        (when (and complete? (map? assessment) (some? responsibility-root))
          (interactions/build-independence-assessment
           {:activity-root activity :researcher researcher :reviewer reviewer
            :relationships relationships :as-of as-of :completeness universe
            :responsibility-root responsibility-root :policy-root policy-root
            :authority-root authority-root
            :admission-status (:admission-status assessment)
            :result (:result assessment)}))]
    {:eligibility/scope-root activity
     :eligibility/researcher researcher
     :eligibility/reviewer reviewer
     :eligibility/relationships relationships
     :eligibility/relationships-complete? complete?
     :eligibility/as-of as-of
     :eligibility/assessment assessment-record}))

(defn- pair-checks [{:keys [activity relationship-set] :as context} pairs]
  (mapv (fn [[left right]]
          (independence-check
           (-> context
               (dissoc :relationship-set)
               (assoc :activity activity
                      :relationships (:records relationship-set)
                      :set-errors? (boolean (seq (:errors relationship-set)))))
           left right))
        pairs))

(defn- execute-full
  "Run the complete success path: sign an exact-target challenge, post its
   synthetic bond, reconstruct the challenged round, independently supersede
   the finding onto a successor, ratify that successor, and refund the bond.
   Returns every rooted intermediate artifact and the final bond state, plus
   the staged views (`:stage-views`) of the same computation."
  [{:keys [subject-root evidence-root successor-evidence-root strategy
           challenge-valid? payoff-costs bond-amount require-independent?
           pending-challenge-policy prior-ratified? accounting-review-root
           organisation-quotas principal-organisations
           independence-relationship-specs independence-assessment
           independence-as-of independence-evidence-universe
           responsibility-consent adjudication stage-only? successor-vote-plan
           initial-interaction-activity-root relationship-determinations]}]
  (let [subject-root (or subject-root (root :research-subject-v1 :withdrawal))
        ;; Causal ordering: when true, the challenge is filed after the prior
        ;; ratification was confirmed. The prior is built from the evidence
        ;; available at confirmation (approvals only) and must not be
        ;; retrospectively blocked by the later challenge.
        challenge-after-prior? (boolean prior-ratified?)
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
        oracle-challenge-valid? challenge-valid?
        challenge-valid? (if (some? challenge-valid?) challenge-valid? true)
        ;; An inconclusive adjudication is neither sustained nor rejected. It blocks
        ;; the prior, is settled by the canonical bond kernel as a hold, and never
        ;; reaches the successor ratification.
        held? (= :inconclusive adjudication)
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
        policy (ratification/build-policy
                (cond-> {:id :research/eas-challenge
                         :authority-root authority-root
                         :eligible-principals (set (vals principals))
                         :threshold 2 :allow-dissent? true
                         :challenges-block? challenges-block?
                         ;; The :block-ratification policy is the explicit hold on pending submissions.
                         :pending-challenge-hold? challenges-block?}
                  require-independent? (assoc :require-independent? true)
                  (some? organisation-quotas) (assoc :organisation-quotas organisation-quotas)
                  (some? principal-organisations)
                  (assoc :principal-organisations principal-organisations)))
        target (ratification/build-target
                {:domain :prf/research :subject-root subject-root
                 :evidence-root evidence-root :round-root round-root
                 :policy-root (:policy/root policy) :schema "withdrawal-accounting.v1"})
        ;; Responsibility consent. The responsibility is rebuilt from its declared
        ;; fields against this exact target; a recorded root that does not
        ;; reproduce, or a history that does not accept this responsibility, is
        ;; rejected. Only an accepted consent admits the challenge.
        consent-status
        (cond
          (nil? responsibility-consent)
          {:status :missing :reason :consent-not-supplied}

          :else
          (let [fields (:responsibility responsibility-consent)
                rebuilt (try (consent/responsibility-from-fields
                              {:activity-root (:target/root target)
                               :policy-root (get-in responsibility-consent [:policy :artifact/root])
                               :principal (:responsibility/principal fields)
                               :role (:responsibility/role fields)
                               :scope (:responsibility/scope fields)
                               :obligations (:responsibility/obligations fields)
                               :valid-from (:responsibility/valid-from fields)
                               :valid-until (:responsibility/valid-until fields)
                               :predecessor-root (:responsibility/predecessor-root fields)})
                             (catch Exception _ nil))]
            (cond
              (nil? rebuilt) {:status :rejected :reason :responsibility-not-constructible}
              (not= (:responsibility/root fields) (:responsibility/root rebuilt))
              {:status :rejected :reason :responsibility-root-not-reproduced}
              :else (assoc (consent/verify-consent
                            {:consent responsibility-consent
                             :responsibility rebuilt
                             :as-of (:as-of responsibility-consent)})
                           :responsibility rebuilt))))
        consent-responsibility (:responsibility consent-status)
        ;; Relationships concern the research activity under review, the original
        ;; subject root. The challenged finding and its successor are both acts in
        ;; that activity, so both sets come from the same specs and determinations.
        determination-results
        (when relationship-determinations
          (determination/verify-history relationship-determinations))
        accepted-determinations
        (into {} (keep (fn [[root result]]
                         (when (= :accepted (:status result))
                           [root (:body result)])))
              determination-results)
        prior-relationship-set (relationship-set subject-root
                                                 independence-relationship-specs
                                                 accepted-determinations)
        independence-context
        {:universe independence-evidence-universe
         :as-of independence-as-of
         :assessment independence-assessment
         :responsibility-root (:responsibility/root consent-responsibility)
         :policy-root (:policy/root policy)
         :authority-root authority-root}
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
        prior-contributions (cond-> [(contribution target "researcher-a" "principal/a" :approve :approve nil)
                                     (contribution target "researcher-b" "principal/b" :approve :approve nil)]
                              (not challenge-after-prior?)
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
         :signing-key-id "eas-reference-fixture-key"
         :signed-at reference-signed-at)
        rejected-disposition
        (ratification/build-challenge-disposition
         {:challenge challenge :status :rejected
          :adjudicator (principal (principals "researcher-d"))
          :evidence-root evidence-root :decision rejected-adjudication})
        inconclusive-disposition-base
        {:schema/version "prf/research-finding-challenge-disposition.v1"
         :challenge/root (:challenge/root challenge)
         :challenge/target-root (:target/root target)
         :challenge/policy-root (:policy/root policy)
         :challenge/round-root (:target/round-root target)
         :challenge/status :inconclusive
         :challenge/adjudicator (principal (principals "researcher-d"))
         :challenge/evidence-root evidence-root
         :challenge/successor-target-root nil}
        inconclusive-disposition-root
        (ratification/challenge-disposition-root inconclusive-disposition-base)
        inconclusive-adjudication
        (decisions/build-signed-decision-v2
         "researcher-d" (:target/root target) (:target/root target)
         (:target/round-root target) inconclusive-disposition-root :approve private-key
         :signing-key-id "eas-reference-fixture-key"
         :signed-at reference-signed-at)
        inconclusive-disposition
        (ratification/build-challenge-disposition
         {:challenge challenge :status :inconclusive
          :adjudicator (principal (principals "researcher-d"))
          :evidence-root evidence-root :decision inconclusive-adjudication})
        prior-independence-checks
        (pair-checks (assoc independence-context
                            :activity subject-root
                            :relationship-set prior-relationship-set)
                     (cond-> []
                       require-independent? (conj ["principal/a" "principal/b"])
                       (or held? (not challenge-valid?)) (into [["principal/d" "principal/a"]
                                                                ["principal/d" "principal/c"]])))
        prior-input {:target target :policy policy :contributions prior-contributions
                     :key-bindings (key-bindings)
                     :challenge-records (if challenge-after-prior? [] [challenge])
                     :challenge-dispositions (cond
                                               challenge-after-prior? []
                                               held? [inconclusive-disposition]
                                               challenge-valid? []
                                               :else [rejected-disposition])
                     :interaction-records interaction-records
                     :independence-checks prior-independence-checks}
        held-adjudication-valid?
        (boolean (:valid? (ratification/validate-challenge-disposition
                           target policy challenge inconclusive-disposition
                           (key-bindings) prior-independence-checks)))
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
                      :signing-key-id "eas-reference-fixture-key"
                      :signed-at reference-signed-at)
        superseded-disposition
        (ratification/build-challenge-disposition
         {:challenge challenge :status :superseded
          :adjudicator (principal (principals "researcher-d"))
          :evidence-root successor-evidence-root
          :successor-target-root (:target/root successor)
          :decision adjudication})
        disposition (cond held? inconclusive-disposition
                          challenge-valid? superseded-disposition
                          :else rejected-disposition)
        ;; A declared successor vote plan replaces the default approvals, so a
        ;; scenario can express an organisation without approval (quota
        ;; deficiency). Without a plan the default ratification is unchanged.
        successor-contributions
        (if (seq successor-vote-plan)
          (mapv (fn [{:keys [researcher principal-id outcome kind]}]
                  (contribution successor researcher principal-id outcome kind
                                (when (= :challenge kind) (:challenge/root challenge))))
                successor-vote-plan)
          [(contribution successor "researcher-a" "principal/a" :approve :approve nil)
           (contribution successor "researcher-b" "principal/b" :approve :approve nil)
           (contribution successor "researcher-c" "principal/c" :dissent :challenge
                         (:challenge/root challenge))])
        successor-relationship-set (relationship-set subject-root
                                                     independence-relationship-specs
                                                     accepted-determinations)
        independence-checks
        (pair-checks (assoc independence-context
                            :activity subject-root
                            :relationship-set successor-relationship-set)
                     (cond-> [["principal/d" "principal/a"]
                              ["principal/d" "principal/c"]]
                       require-independent? (conj ["principal/a" "principal/b"])))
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
        successor-ratification (when (and challenge-valid? (not held?))
                                 (ratification/reconstruct-ratification successor-input))
        prior-valid? (:valid? (ratification/validate-ratification prior-ratification
                                                                  prior-input))
        successor-valid? (and challenge-valid? (not held?)
                              (= :ratified-with-dissent
                                 (:ratification/status successor-ratification))
                              (:valid? (ratification/validate-ratification
                                        successor-ratification successor-input)))
        expected-prior-status (cond
                                challenge-after-prior? :ratified
                                (or challenges-block? require-independent?) :contested-unresolved
                                :else :ratified-with-dissent)
        valid? (and (or (not bond-required?) (:accepted? bond-post))
                    (cond
                      held? (and prior-valid?
                                 (= :contested-unresolved
                                    (:ratification/status prior-ratification))
                                 held-adjudication-valid?)
                      challenge-valid?
                      (and (= expected-prior-status
                              (:ratification/status prior-ratification))
                           successor-valid?)
                      :else
                      (and prior-valid?
                           (= (if challenge-after-prior? :ratified :ratified-with-dissent)
                              (:ratification/status prior-ratification)))))
        input-root (root :research-challenge-input-v1
                         {:subject-root subject-root :evidence-root evidence-root
                          :successor-evidence-root successor-evidence-root
                          :challenge/root (:challenge/root challenge)
                          :target/root (:target/root target)
                          :strategy strategy :challenge-valid? challenge-valid?
                          :prior-ratified? challenge-after-prior?})
        ;; The adjudication relies on an initial interaction. When the scenario
        ;; names the activity that interaction was recorded in, it must be the
        ;; challenged target's activity; otherwise the adjudication is stale.
        initial-interaction-current?
        (or (nil? initial-interaction-activity-root)
            (= initial-interaction-activity-root (:target/root target)))
        adjudication-valid?
        (boolean
         (and initial-interaction-current?
         ;; A superseded disposition is validated against the successor target
         ;; it names; a rejected one against the challenged target.
              (:valid? (ratification/validate-challenge-disposition
                        (if (and challenge-valid? (not held?)) successor target)
                        policy challenge disposition
                        (key-bindings)
                        (if (and challenge-valid? (not held?))
                          independence-checks prior-independence-checks)))))
        ;; Read-out of the independence evaluations the adjudication relied on: the
        ;; same canonical basis ratification evaluates, per participant pair. It is
        ;; an evaluation artifact (not proof of real-world independence).
        adjudication-independence
        (let [sustained? (and challenge-valid? (not held?))
              evaluated-target (if sustained? successor target)]
          (mapv (fn [check]
                  (let [{:keys [basis result]}
                        (ratification/eligibility-evaluation-for evaluated-target policy check)]
                    {:pair (mapv :principal/ref [(:eligibility/researcher check)
                                                 (:eligibility/reviewer check)])
                     :result (select-keys result [:status :reason :relationship-roots])
                     :basis (select-keys basis [:eligibility/result :eligibility/reason
                                                :eligibility/as-of :eligibility/activity-root
                                                :eligibility/target-root
                                                :eligibility/relationships-complete?
                                                :eligibility/relationship-roots
                                                :eligibility/root])}))
                (if sustained? independence-checks prior-independence-checks)))
        stage-views
        {:prior-ratified {:workflow/stage :prior-ratified
                          :workflow/input-root input-root
                          :target target :challenge challenge
                          :prior-ratification prior-ratification
                          :prior-ratification-valid? prior-valid?
                          :prior-ratified? challenge-after-prior?}
         :admitted {:workflow/stage :admitted
                    :workflow/input-root input-root
                    :accounting-review/root accounting-review-root
                    :target target :challenge challenge
                    :strategy/proposal proposal :admission admission
                    :bond/post bond-post
                    :responsibility/consent consent-status
                    :interaction-records interaction-records
                    :relationship-records {:prior (:records prior-relationship-set)
                                           :prior-errors (:errors prior-relationship-set)}}
         :adjudicated {:workflow/stage :adjudicated
                       :workflow/input-root input-root
                       :accounting-review/root accounting-review-root
                       :target target :challenge challenge
                       :prior-ratification prior-ratification
                       :successor-target successor
                       :challenge/disposition disposition
                       :successor-ratification successor-ratification
                       :adjudication/valid? adjudication-valid?
                       :adjudication/independence adjudication-independence
                       :adjudication/initial-interaction-current? initial-interaction-current?
                       :responsibility/consent consent-status
                       :interaction-records interaction-records
                       :relationship-records {:prior (:records prior-relationship-set)
                                              :successor (:records successor-relationship-set)}}}
        outcome-root (root :research-challenge-outcome-v1
                           {:challenge/root (:challenge/root challenge)
                            :disposition/root (:challenge/disposition-root disposition)
                            :ratification/root (if (and challenge-valid? (not held?))
                                                 (:ratification/root successor-ratification)
                                                 (:ratification/root prior-ratification))})
        outcome {:application/root app-root :challenge/root (:challenge/root challenge)
                 :subject/root subject-root :policy/root (:policy/root bond-policy)
                 :outcome/kind (cond held? :inconclusive
                                     challenge-valid? :successful
                                     :else :unsuccessful)
                 :outcome/root outcome-root
                 :outcome/admission-status :admitted :outcome/authority-root authority-root
                 :outcome/admission-root (root :research-challenge-outcome-admission-v1
                                               {:outcome/root outcome-root
                                                :authority/root authority-root})}
        bond-settlement (when (and valid? bond-required?)
                          (bond/settle-challenge
                           (:state bond-post) {:bond-id "eas-research-challenge-1"
                                               :outcome outcome :operation-id "eas-settle-1"}))
        ;; An unsettled bond (no settlement because the lifecycle did not
        ;; reach it) remains in its posted state; it must not be nil.
        final-bond-state (if bond-required?
                           (:state (or bond-settlement bond-post))
                           (:state bond-initial))
        expected-disposition (cond (not bond-required?) :not-required
                                   held? :held
                                   challenge-valid? :refund
                                   :else :forfeit)
        expected-balance (if (or held? (not challenge-valid?)) (- 500 bond-amount) 500)
        actual-balance (get-in final-bond-state [:accounts "principal/c" :synthetic-unit])
        actual-reserve (get-in final-bond-state [:reserve :synthetic-unit] 0)
        lifecycle-valid? (and valid?
                              (if bond-required?
                                (and (:accepted? bond-settlement)
                                     (= expected-disposition (:disposition bond-settlement))
                                     (= expected-balance actual-balance)
                                     (= (if (and (not held?) (not challenge-valid?))
                                          bond-amount 0)
                                        actual-reserve))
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
    ;; Only the complete workflow must close; a staged view reports the
    ;; computation up to its stage, so an early refusal stays observable.
    (when (and (not stage-only?) (not lifecycle-valid?))
      (throw (ex-info "Research challenge reference did not close"
                      {:bond-required? bond-required?
                       :bond-post (:accepted? bond-post)
                       :prior-status (:ratification/status prior-ratification)
                       :successor-status (:ratification/status successor-ratification)
                       :bond-settlement bond-settlement})))
    {:workflow/schema "prf/research-challenge-reference.v1"
     :workflow/status (if held? :held :complete)
     :workflow/stage :settled
     :workflow/input-root input-root
     :accounting-review/root accounting-review-root
     :strategy/id strategy :strategy/participant-view strategy-view
     :strategy/proposal proposal :strategy/payoff strategy-payoff
     ;; The oracle outcome the workflow actually applied (an absent verdict is
     ;; sustained by the reference default); the raw input is kept for audit.
     :oracle/challenge-valid? challenge-valid?
     :oracle/input-challenge-valid? oracle-challenge-valid?
     :target target :challenge challenge
     :interaction-records {:initial interaction-records
                           :successor successor-interaction-records}
     :bond/initial (:state bond-initial) :bond/post bond-post
     :prior-ratification prior-ratification
     :successor-target (when (and challenge-valid? (not held?)) successor)
     :challenge/adjudication (:challenge/status disposition)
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
     ;; Flat keys match the EAS-08 accounting contract.
     :accounting {:challenger/opening 500
                  :challenger/after-post (if bond-required?
                                           (get-in bond-post [:state :accounts "principal/c" :synthetic-unit])
                                           500)
                  :challenger/closing actual-balance
                  :reserve/closing actual-reserve
                  :bond/held (if (= :held (:disposition bond-settlement)) bond-amount 0)}
     :invariants (cond-> {:prior-ratification-valid? prior-valid?
                          :pending-challenge-policy-applied?
                          (if challenge-valid?
                            (= expected-prior-status
                               (:ratification/status prior-ratification))
                            true)
                          :successor-ratified? (if (and challenge-valid? (not held?))
                                                 (= :ratified-with-dissent
                                                    (:ratification/status successor-ratification))
                                                 true)
                          :adversarial-challenge-rejected? (if (or held? challenge-valid?)
                                                             true
                                                             (= :rejected
                                                                (:challenge/status disposition)))
                          ;; Invalid-challenge invariant: a challenge that is
                          ;; not sustained (oracle-invalid) must not contest the
                          ;; prior conclusion it was filed against.
                          :invalid-challenge-non-blocking?
                          (if challenge-valid?
                            true
                            (not= :contested-unresolved
                                  (:ratification/status prior-ratification)))
                          :accounting-reconciles? (= 500
                                                     (+ actual-balance actual-reserve
                                                        (if held? bond-amount 0)))}
                   bond-required? (assoc :bond-posted? (:accepted? bond-post)
                                         :bond-settled? (:accepted? bond-settlement)
                                         :bond-disposition-correct?
                                         (= expected-disposition (:disposition bond-settlement)))
                   (not bond-required?) (assoc :bond-not-required? true))
     :stage-views stage-views
     :responsibility/consent consent-status
     :relationship-records {:prior (:records prior-relationship-set)
                            :successor (:records successor-relationship-set)}
     :relationship-errors {:prior (:errors prior-relationship-set)
                           :successor (:errors successor-relationship-set)}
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

(defn execute-reference
  "Run the challenge reference workflow. With `:stop-after` one of
   `:prior-ratified`, `:admitted` or `:adjudicated`, return the staged view of
   that computation; without it, return the complete workflow."
  [{:keys [stop-after] :as input}]
  (let [full (execute-full (-> input
                               (dissoc :stop-after)
                               (assoc :stage-only? (boolean stop-after))))]
    (if stop-after
      (or (get-in full [:stage-views stop-after])
          (throw (ex-info "Challenge reference received an unknown stage"
                          {:stop-after stop-after})))
      (dissoc full :stage-views))))
