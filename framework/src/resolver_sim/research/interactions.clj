(ns resolver-sim.research.interactions
  "Small, activity-scoped researcher interaction and independence records.

   Principals are opaque application identifiers. This namespace records
   declarations and admitted determinations; it does not resolve identities or
   turn signatures/content roots into real-world independence evidence."
  (:require [clojure.set :as set]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]))

(def roles #{:researcher :investigator :challenger :reproducer :reviewer
             :ratifier :policy-authority})
(def relationship-types #{:common-control :authorship :collaboration
                          :financial-interest :funding :review-conflict})
(def statuses #{:declared :observed :verified :disputed :unresolved
                 :superseded :expired})
(def dispositions #{:accepted :rejected :inconclusive :withdrawn})
(def ^:private symmetric-types #{:common-control :collaboration
                                 :financial-interest :review-conflict})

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
   `:unknown`, never a claim of real-world independence. An explicit
   application-admitted assessment may establish contextual eligibility."
  [{:keys [activity-root researcher reviewer relationships as-of
           eligibility-assessment]}]
  (let [applicable (filter #(and (= activity-root (:relationship/activity-root %))
                                 (or (nil? as-of)
                                     (and (or (nil? (:relationship/valid-from %))
                                              (<= (:relationship/valid-from %) as-of))
                                          (or (nil? (:relationship/valid-until %))
                                              (< as-of (:relationship/valid-until %)))))
                                 (= #{(:principal/ref researcher) (:principal/ref reviewer)}
                                    (set (map :principal/ref (:relationship/subjects %)))))
                           relationships)
        conflicts (filter #(contains? #{:common-control :financial-interest
                                        :authorship :review-conflict}
                                      (:relationship/type %)) applicable)
        verified (filter #(= :verified (:relationship/status %)) conflicts)
        uncertain (filter #(contains? #{:disputed :unresolved :observed}
                                      (:relationship/status %)) conflicts)]
    (cond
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
