(ns resolver-sim.protocols.authority-transition
  "Protocol-independent evaluation of a proposed authority transition.

   A transition moves adjudicative authority from a predecessor to a successor:
   dispute escalation, appeal to a higher authority, adjudicator replacement,
   or reassignment after a conflict of interest. This namespace decides whether
   the successor may be accepted. It does not select a successor, publish a
   transition, or manage authority over time; protocols own those.

   Acceptance requires, in order:
   1. the transition artifacts are consistent and the transition is eligible
      (`resolver-sim.protocols.adjudication-transition`);
   2. the declared kind matches the eligibility artifact's transition type;
   3. the successor is independent, under the governing policy, of the
      predecessor and, where the policy requires it, of the dispute parties and
      the applicable infrastructure
      (`resolver-sim.protocols.adjudicator-independence`).

   Decisions are `:accepted`, `:rejected` and `:undetermined`. Missing,
   unresolved or incomplete independence evidence is `:undetermined` and is
   never accepted: independence is mandatory for every dimension the policy
   requires. A verified conflict or a structural defect is `:rejected`."
  (:require [resolver-sim.protocols.adjudication-transition :as adjudication-transition]
            [resolver-sim.protocols.adjudicator-independence :as independence]))

(def transition-kinds
  "Kinds of authority transition. The kind must equal the eligibility
   artifact's `:transition/type`, so a transition cannot be evaluated under a
   different kind than the one it declared."
  #{:escalation :appeal :replacement :conflict-reassignment})

(def dimensions
  "What the successor may be required to be independent of."
  #{:predecessor :parties :infrastructure})

(def default-policy
  "Reference governing policy: independence from the previous authority, the
   dispute parties and the applicable infrastructure is mandatory. A deployment
   with no applicable infrastructure supplies a policy that omits
   `:infrastructure`."
  {:policy/id :prf/authority-transition-default-v1
   :policy/require-independence-from #{:predecessor :parties :infrastructure}})

(defn- valid-policy?
  "A policy must name itself and require at least independence from the
   predecessor; a successor that is not independent of the authority it
   replaces is never acceptable."
  [policy]
  (let [required (:policy/require-independence-from policy)]
    (and (keyword? (:policy/id policy))
         (set? required)
         (contains? required :predecessor)
         (every? dimensions required))))

(defn- precondition-errors
  [{:keys [kind transition decision eligibility selection-basis selection-result]} policy]
  (cond-> (vec (:errors (adjudication-transition/validate-authority-transition
                         transition decision eligibility selection-basis selection-result)))
    (not (contains? transition-kinds kind)) (conj :unknown-transition-kind)
    (not= kind (:transition/type eligibility)) (conj :transition-kind-mismatch)
    (not= :eligible (:transition/eligibility eligibility)) (conj :transition-ineligible)
    (not (valid-policy? policy)) (conj :invalid-policy)))

(defn- dimension-result
  "Aggregate the pair results for the counterparties of one dimension. A
   required dimension with no counterparties is unresolved, not vacuously
   independent."
  [refs pairs-by-ref]
  (if (empty? refs)
    {:status :independence-unresolved :reason :no-counterparties-supplied :pairs []}
    (let [pairs (mapv #(get pairs-by-ref %
                            {:counterparty % :status :independence-unresolved
                             :reason :not-evaluated})
                      refs)
          statuses (set (map :status pairs))]
      {:status (cond (contains? statuses :not-independent) :not-independent
                     (= #{:independent} statuses) :independent
                     :else :independence-unresolved)
       :pairs pairs})))

(defn- outcome [decision kind policy errors dimensions]
  {:decision decision
   :accepted? (= :accepted decision)
   :transition-kind kind
   :policy/id (:policy/id policy)
   :errors errors
   :dimensions dimensions})

(defn evaluate-authority-transition
  "Decide whether the successor of a proposed authority transition is accepted.

   Request keys:
   - `:kind` one of `transition-kinds`; `:policy` (default `default-policy`).
   - `:transition`, `:decision`, `:eligibility`, `:selection-basis`,
     `:selection-result`: the `adjudication-transition` artifacts.
   - `:predecessor`, `:successor`: `prf/adjudicator-identity.v1` artifacts.
   - `:parties`, `:infrastructure`: principal maps (`:principal/kind`,
     `:principal/ref`) for the dispute parties and the applicable infrastructure
     (operator, sequencer, oracle, registry, ...).
   - `:relationships`, `:relationships-complete?`, `:as-of`, `:assessments`: the
     independence evidence, as accepted by
     `adjudicator-independence/evaluate-successor-independence`.

   Returns `{:decision :accepted-or-rejected-or-undetermined :accepted? bool
   :errors [...] :dimensions {dimension {:status :pairs}}}`. Only
   `:decision :accepted` permits the successor to take authority."
  [{:keys [kind policy predecessor successor parties infrastructure transition
           relationships relationships-complete? as-of assessments]
    :as request}]
  (let [policy (or policy default-policy)
        errors (precondition-errors request policy)]
    (if (seq errors)
      (outcome :rejected kind policy errors {})
      (let [required (:policy/require-independence-from policy)
            related (concat (when (contains? required :parties) parties)
                            (when (contains? required :infrastructure) infrastructure))
            evaluation (independence/evaluate-successor-independence
                        {:transition transition :predecessor predecessor :successor successor
                         :related-principals related :relationships relationships
                         :relationships-complete? relationships-complete?
                         :as-of as-of :assessments assessments})]
        (if (seq (:errors evaluation))
          (outcome :rejected kind policy (:errors evaluation) {})
          (let [pairs-by-ref (into {} (map (juxt :counterparty identity)) (:pairs evaluation))
                refs {:predecessor [(:adjudicator/principal predecessor)]
                      :parties (vec (distinct (map :principal/ref parties)))
                      :infrastructure (vec (distinct (map :principal/ref infrastructure)))}
                results (into (sorted-map)
                              (map (fn [dimension]
                                     [dimension (dimension-result (get refs dimension) pairs-by-ref)]))
                              required)
                statuses (set (map :status (vals results)))
                decision (cond (contains? statuses :not-independent) :rejected
                               (= #{:independent} statuses) :accepted
                               :else :undetermined)]
            (outcome decision kind policy [] results)))))))
