(ns resolver-sim.research.interactions
  "Small, activity-scoped researcher interaction and independence records.

   Principals are opaque application identifiers. This namespace records
   declarations and admitted determinations; it does not resolve identities or
   turn signatures/content roots into real-world independence evidence."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.assurance.subject-decisions :as subject-decisions]))

(def roles #{:researcher :investigator :challenger :reproducer :reviewer
             :ratifier :policy-authority})
(def relationship-types #{:common-control :authorship :collaboration
                          :financial-interest :funding :review-conflict})
(def statuses #{:declared :observed :verified :disputed :unresolved
                :superseded :expired})
(def dispositions #{:accepted :rejected :inconclusive :withdrawn})
(def ^:private symmetric-types #{:common-control :collaboration
                                 :financial-interest :review-conflict
                                 :authorship})

(defn- rooted [domain artifact root-key]
  (ref/sha256-ref (canonical/domain-hash domain (dissoc artifact root-key))))

(defn interaction-root [artifact]
  (rooted "PRF_RESEARCHER_INTERACTION_V1" artifact :interaction/root))

(defn relationship-root [relationship]
  (rooted "PRF_RESEARCHER_RELATIONSHIP_V1" relationship :relationship/root))

(defn valid-principal? [principal]
  (and (map? principal)
       (contains? #{:opaque-id :pseudonym :commitment} (:principal/kind principal))
       (string? (:principal/ref principal))
       (not-empty (:principal/ref principal))))

(defn build-interaction
  "Create an append-only activity record. `:interaction/actor` is a stable,
   opaque principal and may represent an anonymous participant."
  [{:keys [activity-root actor role action subject-root evidence-roots
           response-to responsibility outcome disposition]}]
  (when-not (and (ref/valid-sha256-ref? activity-root)
                 (valid-principal? actor)
                 (contains? roles role)
                 (keyword? action)
                 (or (nil? subject-root) (ref/valid-sha256-ref? subject-root))
                 (vector? evidence-roots)
                 (every? ref/valid-sha256-ref? evidence-roots)
                 (or (nil? response-to) (ref/valid-sha256-ref? response-to))
                 (or (nil? disposition) (contains? dispositions disposition)))
    (throw (ex-info "Invalid researcher interaction" {:error :invalid-interaction})))
  (let [record {:interaction/schema "researcher-interaction.v1"
                :interaction/activity-root activity-root
                :interaction/actor actor
                :interaction/role role
                :interaction/action action
                :interaction/subject-root subject-root
                :interaction/evidence-roots (vec (sort (distinct evidence-roots)))
                :interaction/response-to response-to
                :interaction/responsibility responsibility
                :interaction/outcome outcome
                :interaction/disposition disposition}]
    (assoc record :interaction/root (interaction-root record))))

(defn responsibility-root [responsibility]
  (rooted "PRF_RESEARCHER_RESPONSIBILITY_V1" responsibility :responsibility/root))

(defn responsibility-subject
  "Adapt an immutable responsibility to the domain-neutral authenticated
   subject-decision contract. Its subject root commits the responsibility root
   and full content; it does not confer acceptance or create obligations."
  [responsibility]
  (when-not (= (:responsibility/root responsibility)
               (responsibility-root responsibility))
    (throw (ex-info "Responsibility identity mismatch"
                    {:error :responsibility-identity-mismatch})))
  (subject-decisions/rooted
   "researcher-responsibility.v1"
   {:domain :prf/research :purpose :prf/accountability
    :responsibility/root (:responsibility/root responsibility)
    :responsibility/body (dissoc responsibility :responsibility/root)}))

(defn build-responsibility
  "Build an immutable responsibility subject for explicit acceptance through
   `resolver-sim.assurance.subject-decisions`. This function creates no
   obligation by itself; admission and signature verification belong to that
   existing subject-decision protocol."
  [{:keys [activity-root policy-root principal role scope obligations
           valid-from valid-until predecessor-root]}]
  (let [responsibility {:responsibility/schema "researcher-responsibility.v1"
                        :responsibility/activity-root activity-root
                        :responsibility/policy-root policy-root
                        :responsibility/principal principal
                        :responsibility/role role
                        :responsibility/scope scope
                        :responsibility/obligations (vec (sort (distinct obligations)))
                        :responsibility/valid-from valid-from
                        :responsibility/valid-until valid-until
                        :responsibility/predecessor-root predecessor-root}]
    (when-not (and (ref/valid-sha256-ref? activity-root)
                   (ref/valid-sha256-ref? policy-root)
                   (valid-principal? principal)
                   (contains? roles role)
                   (string? scope) (seq scope)
                   (vector? obligations) (seq obligations)
                   (every? keyword? obligations)
                   (or (nil? valid-from) (integer? valid-from))
                   (or (nil? valid-until) (integer? valid-until))
                   (or (nil? valid-from) (nil? valid-until)
                       (< valid-from valid-until))
                   (or (nil? predecessor-root)
                       (ref/valid-sha256-ref? predecessor-root)))
      (throw (ex-info "Invalid researcher responsibility"
                      {:error :invalid-responsibility})))
    (assoc responsibility :responsibility/root
           (responsibility-root responsibility))))

(defn accepted-responsibility?
  "Check an acceptance in a state freshly reconstructed by subject-decisions
   V2. Reconstructing the state is essential: an arbitrary map is not signed
   evidence. Acceptance is bound to this exact responsibility, policy, and
   principal; an approval does not imply acceptance."
  [decision-state responsibility]
  (let [root (:responsibility/root responsibility)
        subject (try (responsibility-subject responsibility)
                     (catch Exception _ nil))
        subject-root (:artifact/root subject)
        accepted (get-in decision-state [:decisions subject-root])]
    (and (= root (responsibility-root responsibility))
         (= subject-root (:subject/root accepted))
         (= :accept (:decision accepted))
         (= (:responsibility/policy-root responsibility) (:policy/root accepted))
         (= (get-in responsibility [:responsibility/principal :principal/ref])
            (:authority/id accepted))
         (ref/valid-sha256-ref? (:verification/root accepted)))))

(defn accountability-outcome
  "Summarise an accepted responsibility from attributable fulfillment evidence.
   Missing or unreadable evidence remains unresolved. This derives no payment,
   penalty or reputation effect; those require a separately admitted authority."
  [responsibility decision-state evidence]
  (let [accepted? (accepted-responsibility? decision-state responsibility)
        by-obligation (group-by :evidence/obligation evidence)
        results (mapv (fn [obligation]
                        (let [records (filter #(and (= :admitted (:evidence/status %))
                                                    (ref/valid-sha256-ref?
                                                     (:evidence/root %)))
                                              (get by-obligation obligation))
                              conclusions (set (map :evidence/conclusion records))]
                          {:obligation obligation
                           :status (cond
                                     (not accepted?) :unresolved
                                     (= #{:fulfilled} conclusions) :fulfilled
                                     (= #{:breached} conclusions) :breached
                                     :else :unresolved)
                           :evidence-roots (vec (sort (map :evidence/root records)))}))
                      (:responsibility/obligations responsibility))
        statuses (set (map :status results))
        outcome (cond
                  (not accepted?) :unresolved
                  (contains? statuses :breached) :breached
                  (and (seq statuses) (= #{:fulfilled} statuses)) :fulfilled
                  :else :unresolved)]
    {:responsibility/root (:responsibility/root responsibility)
     :accepted? accepted? :obligations results :outcome outcome
     :consequence {:status :not-applied
                   :requires-separate-authorization? true}}))

(defn build-relationship
  "Build a typed relationship assertion or determination. `:verified` is
   accepted only with an explicit determination reference; declarations and
   observations remain non-authoritative regardless of their content roots."
  [{:keys [type subjects activity-root provenance evidence-roots status
           valid-from valid-until determination-root supersedes-root]}]
  (let [subjects (vec subjects)
        symmetric? (contains? symmetric-types type)
        subjects (if (and symmetric? (= 2 (count subjects)))
                   (vec (sort-by :principal/ref subjects)) subjects)
        relationship {:relationship/schema "researcher-relationship.v1"
                      :relationship/type type
                      :relationship/subjects subjects
                      :relationship/activity-root activity-root
                      :relationship/provenance provenance
                      :relationship/evidence-roots (vec (sort (distinct evidence-roots)))
                      :relationship/status status
                      :relationship/valid-from valid-from
                      :relationship/valid-until valid-until
                      :relationship/determination-root determination-root
                      :relationship/supersedes-root supersedes-root}]
    (when-not (and (contains? relationship-types type)
                   (= 2 (count subjects))
                   (every? valid-principal? subjects)
                   (not= (:principal/ref (first subjects)) (:principal/ref (second subjects)))
                   (ref/valid-sha256-ref? activity-root)
                   (contains? statuses status)
                   (vector? evidence-roots)
                   (every? ref/valid-sha256-ref? evidence-roots)
                   (or (not= status :verified)
                       (and (ref/valid-sha256-ref? determination-root)
                            (seq evidence-roots)))
                   (or (nil? supersedes-root) (ref/valid-sha256-ref? supersedes-root)))
      (throw (ex-info "Invalid researcher relationship" {:error :invalid-relationship})))
    (assoc relationship :relationship/root (relationship-root relationship))))

(def assessment-schema "researcher-independence-assessment.v1")

(defn- assessment-root [assessment]
  (rooted "PRF_RESEARCHER_INDEPENDENCE_ASSESSMENT_V1"
          assessment :assessment/root))

(defn build-independence-assessment
  "Build a content-rooted assessment bound to an activity, participant pair,
   policy, evaluation time, explicit completeness basis and exact relationship
   roots. This records an admission; callers must still verify its bindings."
  [{:keys [activity-root researcher reviewer relationships as-of completeness
           responsibility-root policy-root authority-root admission-status result]}]
  (let [principal-refs (vec (sort [(:principal/ref researcher)
                                   (:principal/ref reviewer)]))
        completeness-refs (set (:completeness/principal-refs completeness))
        scoped-roots (->> relationships
                          (filter #(and (= activity-root (:relationship/activity-root %))
                                        (= (set principal-refs)
                                           (set (map :principal/ref
                                                     (:relationship/subjects %))))))
                          (map :relationship/root) sort vec)]
    (when-not (and (valid-principal? researcher)
                   (valid-principal? reviewer)
                   (not= (first principal-refs) (second principal-refs))
                   (ref/valid-sha256-ref? activity-root)
                   (ref/valid-sha256-ref? policy-root)
                   (ref/valid-sha256-ref? authority-root)
                   (or (nil? responsibility-root)
                       (ref/valid-sha256-ref? responsibility-root))
                   (map? completeness)
                   (string? (:completeness/basis completeness))
                   (seq (:completeness/basis completeness))
                   (= as-of (:completeness/as-of completeness))
                   (every? completeness-refs principal-refs)
                   (contains? #{:independent :not-independent :unresolved} result))
      (throw (ex-info "Independence assessment requires a bound complete evidence basis"
                      {:error :incomplete-evidence-basis})))
    (let [assessment {:assessment/schema assessment-schema
                      :assessment/activity-root activity-root
                      :assessment/principal-refs principal-refs
                      :assessment/responsibility-root responsibility-root
                      :assessment/policy-root policy-root
                      :assessment/authority-root authority-root
                      :assessment/as-of as-of
                      :assessment/completeness-basis
                      (:completeness/basis completeness)
                      :assessment/relationships-complete? true
                      :assessment/relationship-roots scoped-roots
                      :assessment/admission-status admission-status
                      :assessment/result result}]
      (assoc assessment :assessment/root (assessment-root assessment)))))

(defn assessment-verified?
  "Verify an assessment root and its exact scoped relationship set."
  [assessment scoped-roots]
  (and (map? assessment)
       (= assessment-schema (:assessment/schema assessment))
       (= (:assessment/root assessment)
          (assessment-root (dissoc assessment :assessment/root)))
       (= (vec (sort scoped-roots))
          (:assessment/relationship-roots assessment))
       (true? (:assessment/relationships-complete? assessment))))

(defn- relationship-applicable? [relationship as-of]
  (or (nil? as-of)
      (and (or (nil? (:relationship/valid-from relationship))
               (<= (:relationship/valid-from relationship) as-of))
           (or (nil? (:relationship/valid-until relationship))
               (< as-of (:relationship/valid-until relationship))))))

(defn- supersession-cycle-roots [relationships]
  (let [edges (into {} (keep (fn [relationship]
                               (when-let [target (:relationship/supersedes-root relationship)]
                                 [(:relationship/root relationship) target])))
                    relationships)]
    (reduce
     (fn [cycles start]
       (loop [current start path [] positions {}]
         (cond
           (nil? current) cycles
           (contains? positions current)
           (into cycles (subvec (vec path) (get positions current)))
           :else
           (recur (get edges current) (conj path current)
                  (assoc positions current (count path))))))
     #{} (keys edges))))

(defn- canonical-relationship? [relationship]
  (= (:relationship/root relationship) (relationship-root relationship)))

(defn independence-policy-root
  "Return the canonical root committing an independence policy map."
  [policy]
  (when-not (and (map? policy)
                 (set? (:policy/disqualifying-relationship-types policy)))
    (throw (ex-info "Independence policy requires a disqualifying relationship type set"
                    {:error :invalid-independence-policy})))
  (ref/sha256-ref
   (canonical/domain-hash
    "PRF_RESEARCHER_INDEPENDENCE_POLICY_V1"
    (update policy :policy/disqualifying-relationship-types
            #(vec (sort %))))))

(defn independence-evaluation
  "Return the canonical policy-scoped verdict with completeness and reasons.
   A verified applicable conflict remains decisive when the wider relationship
   set is incomplete, unless an admitted, applicable unresolved correction
   could invalidate that conflict. Complete evidence with no disqualifying
   conflict establishes contextual independence."
  [{:keys [activity-root researcher reviewer relationships as-of
           relationships-complete? eligibility-assessment policy-root
           admitted-determination-roots policy]
    :or {relationships []}}]
  (let [same-principal? (and (valid-principal? researcher)
                             (valid-principal? reviewer)
                             (= (:principal/ref researcher) (:principal/ref reviewer)))
        pair (set (keep :principal/ref [researcher reviewer]))
        contextual (->> relationships
                        (filter #(and (= activity-root (:relationship/activity-root %))
                                      (= pair (set (map :principal/ref
                                                        (:relationship/subjects %))))))
                        (filter canonical-relationship?)
                        (sort-by :relationship/root)
                        vec)
        roots (mapv :relationship/root contextual)
        by-root (into {} (map (juxt :relationship/root identity)) contextual)
        cycle-roots (supersession-cycle-roots contextual)
        admitted-roots (set admitted-determination-roots)
        verified-determination?
        (fn [relationship]
          (and (ref/valid-sha256-ref? (:relationship/determination-root relationship))
               (seq (:relationship/evidence-roots relationship))))
        authorized-determination?
        (fn [relationship]
          (and (verified-determination? relationship)
               (contains? admitted-roots
                          (:relationship/determination-root relationship))))
        valid-supersessions
        (filter (fn [superseding]
                  (let [superseded (get by-root (:relationship/supersedes-root superseding))]
                    (and (= :verified (:relationship/status superseding))
                         (authorized-determination? superseding)
                         (relationship-applicable? superseding as-of)
                         superseded
                         (not (contains? cycle-roots (:relationship/root superseding)))
                         (not (contains? cycle-roots (:relationship/root superseded)))
                         (= (:relationship/type superseded)
                            (:relationship/type superseding)))))
                contextual)
        superseded-roots (into #{} (map :relationship/supersedes-root) valid-supersessions)
        correction-roots (into #{} (map :relationship/root) valid-supersessions)
        effective (->> contextual
                       (remove #(contains? superseded-roots (:relationship/root %)))
                       (remove #(contains? #{:superseded :expired} (:relationship/status %)))
                       (filter #(relationship-applicable? % as-of)))
        conflict-types (or (:policy/disqualifying-relationship-types policy)
                           #{:common-control :financial-interest :authorship :review-conflict})
        policy-valid? (or (nil? policy)
                          (and (map? policy)
                               (ref/valid-sha256-ref? policy-root)
                               (= policy-root (independence-policy-root policy))))
        conflicts (filter #(and (contains? (set conflict-types) (:relationship/type %))
                                (not (contains? correction-roots (:relationship/root %))))
                          effective)
        verified (filter #(and (= :verified (:relationship/status %))
                               (verified-determination? %)
                               (or (nil? admitted-determination-roots)
                                   (contains? admitted-roots
                                              (:relationship/determination-root %))))
                         conflicts)
        uncertain (filter #(contains? #{:disputed :unresolved :observed}
                                      (:relationship/status %)) conflicts)
        verified-roots (set (map :relationship/root verified))
        unadmitted-verified
        (filter
         (fn [relationship]
           (and (= :verified (:relationship/status relationship))
                (not (and (verified-determination? relationship)
                          (or (nil? admitted-determination-roots)
                              (contains? admitted-roots
                                         (:relationship/determination-root relationship)))))))
         conflicts)
        uncertain-corrections
        (filter (fn [correction]
                  (let [target (get by-root (:relationship/supersedes-root correction))]
                    (and (contains? #{:disputed :unresolved :observed}
                                    (:relationship/status correction))
                         (seq (:relationship/evidence-roots correction))
                         target
                         (contains? verified-roots (:relationship/root target))
                         (= (:relationship/type target) (:relationship/type correction))
                         (relationship-applicable? correction as-of))))
                contextual)
        scoped-roots (mapv :relationship/root contextual)
        assessment-present? (some? eligibility-assessment)
        assessment-valid? (and assessment-present?
                               (= activity-root (:assessment/activity-root eligibility-assessment))
                               (= pair (set (:assessment/principal-refs eligibility-assessment)))
                               (= policy-root (:assessment/policy-root eligibility-assessment))
                               (= as-of (:assessment/as-of eligibility-assessment))
                               (assessment-verified? eligibility-assessment scoped-roots)
                               (= :admitted (:assessment/admission-status eligibility-assessment))
                               (contains? #{:independent :not-independent :unresolved}
                                          (:assessment/result eligibility-assessment)))
        complete? (or (true? relationships-complete?)
                      (and assessment-valid?
                           (true? (:assessment/relationships-complete?
                                   eligibility-assessment))))
        result (cond
                 (not policy-valid?) :unresolved
                 (not= 2 (count pair)) :unresolved
                 same-principal? :not-independent
                 (seq uncertain-corrections) :unresolved
                 (seq verified) :not-independent
                 (seq unadmitted-verified) :unresolved
                 (seq uncertain) :unresolved
                 (and assessment-present? (not assessment-valid?)) :unresolved
                 assessment-valid? (:assessment/result eligibility-assessment)
                 complete? :independent
                 :else :unresolved)
        reasons (cond-> []
                  (not policy-valid?) (conj :policy-binding-invalid)
                  same-principal? (conj :self-review)
                  (and (not same-principal?) (not= 2 (count pair)))
                  (conj :invalid-or-duplicate-principal)
                  (seq verified) (into (map (fn [r]
                                              (keyword "verified" (name (:relationship/type r))))
                                            verified))
                  (seq unadmitted-verified) (conj :conflict-determination-not-admitted)
                  (seq uncertain) (conj :conflict-not-adjudicated)
                  (seq uncertain-corrections) (conj :possible-conflict-correction)
                  (seq cycle-roots) (conj :invalid-supersession-cycle)
                  (and assessment-present? (not assessment-valid?))
                  (conj :assessment-binding-invalid)
                  (and (not complete?) (empty? verified))
                  (conj :relationship-set-incomplete)
                  (and complete? (empty? conflicts) (not assessment-present?))
                  (conj :complete-no-disqualifying-conflict)
                  assessment-valid? (conj :application-admitted-assessment))
        evidence-roots (->> (concat (map :relationship/root verified)
                                    (map :relationship/root unadmitted-verified)
                                    (map :relationship/root uncertain)
                                    (map :relationship/root uncertain-corrections))
                            distinct sort vec)]
    {:independence/result result
     :relationships/complete? complete?
     :reasons (vec (distinct reasons))
     :evidence evidence-roots
     :policy-ref policy-root
     :assessment-root (when assessment-present? (:assessment/root eligibility-assessment))
     :relationship-roots roots}))

(defn independence-result
  "Compatibility adapter for existing consumers of the canonical evaluator.
   `:status`, `:reason` and `:relationship-roots` remain available; new callers
   should use `independence-evaluation` and inspect verdict and completeness."
  [request]
  (let [evaluation (independence-evaluation request)
        result (:independence/result evaluation)]
    (assoc evaluation
           :status (case result
                     :independent :independent
                     :not-independent :not-independent
                     (if (= [:relationship-set-incomplete]
                            (:reasons evaluation))
                       :independence-unknown
                       :independence-unresolved))
           :reason (if (and (valid-principal? (:researcher request))
                            (valid-principal? (:reviewer request))
                            (= (get-in request [:researcher :principal/ref])
                               (get-in request [:reviewer :principal/ref])))
                     :self-review
                     (first (:reasons evaluation))))))

(defn eligibility-basis
  "Freeze a policy-scoped reviewer decision together with every relationship
   record considered and a stable reason code. This is an evaluation artifact,
   not proof of real-world independence. Callers retain it with the round."
  [{:keys [activity-root researcher reviewer relationships policy-root as-of]
    :as request}]
  (when-not (and (ref/valid-sha256-ref? activity-root)
                 (ref/valid-sha256-ref? policy-root)
                 (valid-principal? researcher)
                 (valid-principal? reviewer)
                 (vector? relationships))
    (throw (ex-info "Invalid researcher eligibility request"
                    {:error :invalid-eligibility-request})))
  (let [result (independence-result request)
        relationship-roots (->> relationships
                                (filter #(= activity-root (:relationship/activity-root %)))
                                (map :relationship/root)
                                (filter ref/valid-sha256-ref?)
                                distinct sort vec)
        basis {:eligibility/schema "researcher-eligibility-basis.v1"
               :eligibility/activity-root activity-root
               :eligibility/policy-root policy-root
               :eligibility/researcher researcher
               :eligibility/reviewer reviewer
               :eligibility/as-of as-of
               :eligibility/relationship-roots relationship-roots
               :eligibility/result (:status result)
               :eligibility/reason (:reason result)}]
    (assoc basis :eligibility/root
           (ref/sha256-ref
            (canonical/domain-hash "PRF_RESEARCHER_ELIGIBILITY_BASIS_V1" basis)))))

(defn eligible-reviewer?
  "True only for an explicitly admitted contextual independence assessment."
  [result]
  (= :independent (:status result)))

(defn classify-independence
  [result policy]
  (case (:status result)
    :not-independent :ineligible
    :independence-unresolved :unresolved
    :independence-unknown (if (= :allow-unknown (:unknown-policy policy))
                            :eligible-with-unknown-independence
                            :unresolved)
    :independent :eligible
    :unresolved))

(defn append-interaction
  "Append one exact interaction artifact to an immutable event history. A
   repeated root is idempotent; conflicting content with the same root is
   rejected. The predecessor root makes the activity record reconstructable."
  [history interaction]
  (let [events (vec (:history/events history))
        root (:interaction/root interaction)
        existing (some #(when (= root (:interaction/root %)) %) events)]
    (cond
      (not= root (interaction-root interaction))
      {:accepted? false :error :invalid-interaction-root :history history}
      (and existing
           (not= interaction (dissoc existing :interaction/sequence
                                     :interaction/previous-root)))
      {:accepted? false :error :interaction-root-conflict :history history}
      existing {:accepted? true :idempotent? true :history history}
      :else
      (let [event (assoc interaction
                         :interaction/sequence (count events)
                         :interaction/previous-root (:history/root history))
            next (assoc history :history/events (conj events event))]
        {:accepted? true :idempotent? false
         :history (assoc next :history/root
                         (rooted "PRF_RESEARCHER_INTERACTION_HISTORY_V1"
                                 next :history/root))}))))
