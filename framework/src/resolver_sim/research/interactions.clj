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

(defn independence-result
  "Evaluate two activity participants against the supplied, admitted records.
   Only verified conflicts can establish ineligibility. Disputed or unresolved
   applicable records yield `:unresolved`; absence of a record yields
   `:unknown`, never a claim of real-world independence. The caller must set
   `:relationships-complete?` true only when the relationship set is complete
   for this activity, participant pair and `as-of` point. Missing completeness
   makes the result unresolved because an omitted superseding record could
   change which records are active. An explicit application-admitted assessment
   may establish contextual eligibility only over a complete relationship set."
  [{:keys [activity-root researcher reviewer relationships as-of
           relationships-complete? eligibility-assessment]}]
  (let [same-principal? (and (valid-principal? researcher)
                             (valid-principal? reviewer)
                             (= (:principal/ref researcher)
                                (:principal/ref reviewer)))
        distinct-principals? (and (valid-principal? researcher)
                                  (valid-principal? reviewer)
                                  (not= (:principal/ref researcher)
                                        (:principal/ref reviewer)))
        contextual (->> relationships
                        (filter #(and (= activity-root (:relationship/activity-root %))
                                      (= #{(:principal/ref researcher) (:principal/ref reviewer)}
                                         (set (map :principal/ref
                                                   (:relationship/subjects %))))))
                        (filter #(= (:relationship/root %) (relationship-root %))))
        superseded-roots (into #{} (keep :relationship/supersedes-root) contextual)
        applicable (->> contextual
                        (remove #(contains? superseded-roots (:relationship/root %)))
                        (remove #(contains? #{:superseded :expired}
                                            (:relationship/status %)))
                        (filter #(or (nil? as-of)
                                     (and (or (nil? (:relationship/valid-from %))
                                              (<= (:relationship/valid-from %) as-of))
                                          (or (nil? (:relationship/valid-until %))
                                              (< as-of (:relationship/valid-until %)))))))
        conflicts (filter #(contains? #{:common-control :financial-interest
                                        :authorship :review-conflict}
                                      (:relationship/type %)) applicable)
        verified (filter #(= :verified (:relationship/status %)) conflicts)
        uncertain (filter #(contains? #{:disputed :unresolved :observed}
                                      (:relationship/status %)) conflicts)]
    (cond
      (not distinct-principals?)
      {:status :not-independent
       :reason (if same-principal? :self-review :invalid-or-duplicate-principal)
       :relationship-roots []}

      (not (true? relationships-complete?))
      {:status :independence-unresolved
       :reason :relationship-set-incomplete
       :relationship-roots (mapv :relationship/root contextual)}

      (seq verified) {:status :not-independent
                      :reason :verified-conflict
                      :relationship-roots (mapv :relationship/root verified)}
      (seq uncertain) {:status :independence-unresolved
                       :reason :conflict-not-adjudicated
                       :relationship-roots (mapv :relationship/root uncertain)}
      (and (= activity-root (:assessment/activity-root eligibility-assessment))
           (= #{(:principal/ref researcher) (:principal/ref reviewer)}
              (set (:assessment/principal-refs eligibility-assessment)))
           (ref/valid-sha256-ref? (:assessment/root eligibility-assessment))
           (= :admitted (:assessment/admission-status eligibility-assessment))
           (contains? #{:independent :not-independent :unresolved}
                      (:assessment/result eligibility-assessment)))
      {:status (case (:assessment/result eligibility-assessment)
                 :independent :independent
                 :not-independent :not-independent
                 :unresolved :independence-unresolved)
       :reason :application-admitted-assessment
       :assessment/root (:assessment/root eligibility-assessment)
       :relationship-roots (mapv :relationship/root applicable)}
      :else {:status :independence-unknown
             :reason (if (seq applicable) :no-established-conflict
                         :no-applicable-relationship-record)
             :relationship-roots (mapv :relationship/root applicable)})))

(defn eligibility-basis
  "Freeze a policy-scoped reviewer decision together with every relationship
   record considered and a stable reason code. This is an evaluation artifact,
   not proof of real-world independence. Callers retain it with the round."
  [{:keys [activity-root researcher reviewer relationships relationships-complete?
           policy-root as-of]
    :as request}]
  (when-not (and (ref/valid-sha256-ref? activity-root)
                 (ref/valid-sha256-ref? policy-root)
                 (valid-principal? researcher)
                 (valid-principal? reviewer)
                 (boolean? relationships-complete?)
                 (vector? relationships))
    (throw (ex-info "Invalid researcher eligibility request"
                    {:error :invalid-eligibility-request})))
  (let [result (independence-result request)
        relationship-roots (->> relationships
                                (filter #(= activity-root (:relationship/activity-root %)))
                                (map :relationship/root)
                                (filter ref/valid-sha256-ref?)
                                distinct sort vec)
        basis {:eligibility/schema "researcher-eligibility-basis.v2"
               :eligibility/activity-root activity-root
               :eligibility/policy-root policy-root
               :eligibility/researcher researcher
               :eligibility/reviewer reviewer
               :eligibility/as-of as-of
               :eligibility/relationships-complete? relationships-complete?
               :eligibility/relationship-roots relationship-roots
               :eligibility/result (:status result)
               :eligibility/reason (:reason result)}]
    (assoc basis :eligibility/root
           (ref/sha256-ref
            (canonical/domain-hash "PRF_RESEARCHER_ELIGIBILITY_BASIS_V2" basis)))))

(defn eligible-reviewer?
  "True only for an explicitly admitted contextual independence assessment."
  [result]
  (= :independent (:status result)))

(defn classify-independence
  "Classify a contextual independence result while retaining the policy basis.
   An unknown result accepted by policy is explicitly provisional and carries
   the `:allow-unknown` policy citation for downstream consumers."
  [result policy]
  (let [unknown? (= :independence-unknown (:status result))
        allow-unknown? (= :allow-unknown (:unknown-policy policy))
        status (case (:status result)
                 :not-independent :ineligible
                 :independence-unresolved :unresolved
                 :independence-unknown (if allow-unknown?
                                         :provisionally-eligible
                                         :unresolved)
                 :independent :eligible
                 :unresolved)]
    (when (and unknown? allow-unknown?
               (not (ref/valid-sha256-ref? (:policy/root policy))))
      (throw (ex-info "Allow-unknown classification requires a rooted policy citation"
                      {:error :missing-independence-policy-root})))
    {:status status
     :reason (if (= :provisionally-eligible status)
               :policy-allows-unknown-independence
               (:reason result))
     :independence/status (:status result)
     :policy/root (:policy/root policy)
     :policy/unknown-policy (when unknown? (:unknown-policy policy))}))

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
