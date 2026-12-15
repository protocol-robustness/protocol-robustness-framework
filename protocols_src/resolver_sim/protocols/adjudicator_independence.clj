(ns resolver-sim.protocols.adjudicator-independence
  "Independence gate for the successor adjudicator of an authority transition.

   Applies the existing researcher independence contract
   (`resolver-sim.research.interactions`) to the `challenge-resolution`
   activity of the independent-research policy: the successor adjudicator must
   be independent of the predecessor adjudicator and of every other supplied
   related principal, for example the appellant and earlier-level adjudicators.

   Independence is established only by an admitted assessment over a complete
   relationship set. Missing, unresolved or unknown evidence is never treated
   as independence, and the determination is scoped to the transition's
   subject root so it cannot be reused for another dispute."
  (:require [resolver-sim.protocols.adjudicator-identity :as adjudicator-identity]
            [resolver-sim.research.interactions :as interactions]))

(defn- ->principal [identity]
  {:principal/kind :opaque-id :principal/ref (:adjudicator/principal identity)})

(defn- binding-errors
  "Identity artifacts must be canonical and be the ones the transition names."
  [transition predecessor successor]
  (cond-> []
    (not (:valid? (adjudicator-identity/validate-adjudicator-identity predecessor)))
    (conj :invalid-predecessor-identity)
    (not (:valid? (adjudicator-identity/validate-adjudicator-identity successor)))
    (conj :invalid-successor-identity)
    (not= (:adjudicator/root predecessor) (:transition/predecessor-adjudicator-root transition))
    (conj :predecessor-identity-mismatch)
    (not= (:adjudicator/root successor) (:transition/successor-adjudicator-root transition))
    (conj :successor-identity-mismatch)))

(defn- distinct-by-ref [principals]
  (:out (reduce (fn [{:keys [seen] :as acc} p]
                  (let [ref (:principal/ref p)]
                    (if (contains? seen ref)
                      acc
                      (-> acc (update :seen conj ref) (update :out conj p)))))
                {:seen #{} :out []}
                principals)))

(defn- assessment-for
  "The admitted assessment whose principal pair is exactly `a` and `b`."
  [assessments a b]
  (let [pair (set [(:principal/ref a) (:principal/ref b)])]
    (some #(when (= pair (set (:assessment/principal-refs %))) %) assessments)))

(defn evaluate-successor-independence
  "Evaluate the successor adjudicator of `transition` against the predecessor
   adjudicator and every principal in `related-principals`.

   `predecessor` and `successor` are `prf/adjudicator-identity.v1` artifacts
   whose roots must equal the transition's. `related-principals` are principal
   maps (`:principal/kind`, `:principal/ref`), such as the appellant or earlier
   adjudicators. `assessments` are admitted independence assessments, one per
   pair, as built by `interactions/build-independence-assessment`.
   `relationships-complete?` must be true only when `relationships` is the
   complete set for the transition subject at `as-of`.

   Every pair is evaluated. The result is `:independent` only if all pairs are;
   any `:not-independent` pair dominates; everything else, including
   `:independence-unknown`, is `:independence-unresolved`. `:valid?` is true
   only for `:independent`. Binding errors yield an invalid, unresolved result."
  [{:keys [transition predecessor successor related-principals relationships
           relationships-complete? as-of assessments]}]
  (let [errors (binding-errors transition predecessor successor)]
    (if (seq errors)
      {:valid? false :status :independence-unresolved :errors errors :pairs []}
      (let [activity-root (:transition/subject-root transition)
            subject (->principal successor)
            others (distinct-by-ref (cons (->principal predecessor) related-principals))
            pairs (mapv (fn [other]
                          (let [result (interactions/independence-result
                                        {:activity-root activity-root
                                         :researcher subject
                                         :reviewer other
                                         :relationships relationships
                                         :relationships-complete? relationships-complete?
                                         :as-of as-of
                                         :eligibility-assessment (assessment-for assessments subject other)})]
                            {:counterparty (:principal/ref other)
                             :status (:status result)
                             :reason (:reason result)
                             :relationship-roots (:relationship-roots result)}))
                        others)
            statuses (set (map :status pairs))
            status (cond (contains? statuses :not-independent) :not-independent
                         (= #{:independent} statuses) :independent
                         :else :independence-unresolved)]
        {:valid? (= :independent status) :status status :errors [] :pairs pairs}))))
