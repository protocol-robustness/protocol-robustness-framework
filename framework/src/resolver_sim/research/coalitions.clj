(ns resolver-sim.research.coalitions
  "Coalition payoff and hidden-relationship analysis over existing researcher
   interaction and incentive contracts. Internal transfers are reported per
   member but excluded from coalition profit."
  (:require [resolver-sim.research.interactions :as interactions]
            [resolver-sim.research.strategies :as strategies]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.benchmark.incentive-deviation-domain :as deviation-domain]))

(defn coalition-view
  "Return participant-visible information. Evaluator-only truth and hidden
   relationships are not disclosed to the strategy function."
  [participant scenario]
  (strategies/participant-view participant scenario))

(defn independence-assessment
  "Evaluate apparent reviewer independence against the evaluator's complete
   relationship set using the existing activity-scoped independence contract."
  [{:keys [activity-root author reviewer relationships relationships-complete?
           as-of assessment]}]
  (interactions/independence-result
   {:activity-root activity-root :researcher author :reviewer reviewer
    :relationships relationships :relationships-complete? relationships-complete?
    :as-of as-of
    :eligibility-assessment assessment}))

(defn- nonnegative-integer? [x]
  (and (integer? x) (not (neg? x))))

(defn coalition-payoff
  "Aggregate modeled payoff for a declared coalition.

  Each member is keyed by a participant ID and supplies non-negative integer
  components: reward obligations, realised rewards, bond refunds and
  forfeitures, other penalties, costs, external benefits, held capital, and
  peer transfers. Refunds, obligations, and held capital are reported without
  being treated as profit or loss. Peer transfers must balance."
  [{:keys [coalition/id members subject-root incentive-model-root]}]
  (when-not (and (keyword? id) (map? members) (seq members))
    (throw (ex-info "Coalition requires an id and members" {:coalition/id id})))
  (let [required [:reward-obligation :reward-realised :bond-refund :bond-forfeiture
                  :other-penalties :investigation-cost :operating-cost :external-benefit
                  :held-capital :transfers-in :transfers-out]
        invalid (for [[member values] members
                      field required
                      :when (not (nonnegative-integer? (get values field 0)))]
                  [member field (get values field)])
        transfer-in (reduce + 0 (map #(get % :transfers-in 0) (vals members)))
        transfer-out (reduce + 0 (map #(get % :transfers-out 0) (vals members)))]
    (when (seq invalid)
      (throw (ex-info "Coalition payoff components must be non-negative integers"
                      {:invalid-components (vec invalid)})))
    (when-not (= transfer-in transfer-out)
      (throw (ex-info "Coalition peer transfers do not reconcile"
                      {:transfers-in transfer-in :transfers-out transfer-out})))
    (let [sum-field (fn [field]
                      (reduce + 0 (map #(get % field 0) (vals members))))
          obligations (sum-field :reward-obligation)
          rewards (sum-field :reward-realised)
          refunds (sum-field :bond-refund)
          forfeitures (sum-field :bond-forfeiture)
          penalties (+ forfeitures (sum-field :other-penalties))
          investigation (sum-field :investigation-cost)
          operations (sum-field :operating-cost)
          external (sum-field :external-benefit)
          held (sum-field :held-capital)
          individual-payoffs
          (into (sorted-map)
                (map (fn [[member values]]
                       (let [payoff (strategies/payoff
                                     {:reward-realised (get values :reward-realised 0)
                                      :penalties (+ (get values :bond-forfeiture 0)
                                                    (get values :other-penalties 0))
                                      :investigation-cost (get values :investigation-cost 0)
                                      :operating-cost (get values :operating-cost 0)
                                      :external-benefit (get values :external-benefit 0)
                                      :held-capital (get values :held-capital 0)})]
                         [member (assoc (update payoff :net + (- (get values :transfers-in 0)
                                                                 (get values :transfers-out 0)))
                                        :reward-obligation (get values :reward-obligation 0)
                                        :bond-refund (get values :bond-refund 0)
                                        :bond-forfeiture (get values :bond-forfeiture 0))]))
                     members))
          domain (when (and (ref/valid-sha256-ref? subject-root)
                            (ref/valid-sha256-ref? incentive-model-root))
                   (deviation-domain/build-domain
                    {:deviation-domain/id (keyword "research" (str (name id) "-coalition"))
                     :deviation-domain/subject-root subject-root
                     :deviation-domain/incentive-model-root incentive-model-root
                     :deviation-domain/baseline-strategy :strategy/reference
                     :deviation-domain/participants (vec (sort (keys members)))
                     :deviation-domain/deviations [:deviation/coalition-coordination]
                     :deviation-domain/coalition-scope :declared-coalitions
                     :deviation-domain/constraints {:coalition/id id}
                     :deviation-domain/evaluation-method :observed-single-trace}))]
      {:coalition/id id
       :members (vec (sort (keys members)))
       :reward-obligations obligations :realised-rewards rewards
       :bond-refunds refunds :bond-forfeitures forfeitures :penalties penalties
       :investigation-cost investigation :operating-cost operations
       :external-benefit external :held-capital held
       :peer-transfers {:in transfer-in :out transfer-out :net 0}
       :individual-payoffs individual-payoffs
       :net (- (+ rewards external) (+ penalties investigation operations))
       :scope :declared-coalition-single-trace
       :deviation-domain domain
       :evidence-class (if domain (deviation-domain/evidence-class domain)
                           :evidence/unsupported)})))

