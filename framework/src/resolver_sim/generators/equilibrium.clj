(ns resolver-sim.generators.equilibrium
  "Phase 3: generator-driven equilibrium evaluation helpers."
  (:require [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.generators.scenario :as gsc]
            [resolver-sim.protocols.protocol :as protocol]
            [resolver-sim.scenario.equilibrium :as eq]))

(def default-theory
  {:mechanism-properties [:budget-balance :incentive-compatibility :individual-rationality]
   :equilibrium-concept  [:dominant-strategy-equilibrium :nash-equilibrium]})

(defn- convergence-class
  [{:keys [outcome halt-reason metrics]}]
  (cond
    (= :fail outcome) :execution-failed
    (#{:open-entities-at-end :open-disputes-at-end} halt-reason) :stuck
    (pos? (get metrics :invariant-violations 0)) :invariant-failed
    (nil? halt-reason) :terminal
    :else :inconclusive))

(def ^:private payoff-projection-keys
  #{:projection/id :projection/revision :basis :entries})

(def ^:private payoff-entry-keys
  #{:measure/id :unit :agent/id :strategy/id :value})

(defn- identifier? [value]
  (or (and (keyword? value) (namespace value))
      (and (string? value) (not-empty value))))

(defn- qualified-keyword-id? [value]
  (and (keyword? value) (namespace value)))

(defn- finite-number? [value]
  (and (number? value)
       (or (not (or (instance? Double value) (instance? Float value)))
           (Double/isFinite (double value)))))

(defn- payoff-entry-key [entry]
  (select-keys entry [:measure/id :unit :agent/id :strategy/id]))

(defn- valid-payoff-projection? [projection]
  (and (map? projection)
       (= payoff-projection-keys (set (keys projection)))
       (qualified-keyword-id? (:projection/id projection))
       (string? (:projection/revision projection))
       (not-empty (:projection/revision projection))
       (keyword? (:basis projection))
       (vector? (:entries projection))
       (seq (:entries projection))
       (every? (fn [entry]
                 (and (map? entry)
                      (= payoff-entry-keys (set (keys entry)))
                      (qualified-keyword-id? (:measure/id entry))
                      (identifier? (:unit entry))
                      (identifier? (:agent/id entry))
                      (identifier? (:strategy/id entry))
                      (finite-number? (:value entry))))
               (:entries projection))
       (= (count (:entries projection))
          (count (distinct (map payoff-entry-key (:entries projection)))))))

(defn- payoff-view
  [adapter replay-result]
  (if-not (satisfies? protocol/AnalysisModule adapter)
    {:status :unavailable
     :basis :unavailable
     :entries []
     :reason :protocol-payoff-projection-unavailable}
    (let [projection (protocol/io-projection adapter replay-result
                                             :strategic-payoff-view)]
      (cond
        (nil? projection)
        {:status :unavailable
         :basis :unavailable
         :entries []
         :reason :protocol-payoff-projection-unavailable}

        (valid-payoff-projection? projection)
        (-> projection
            (assoc :status :available)
            (update :entries
                    #(vec (sort-by (juxt (comp str :measure/id)
                                         (comp str :unit)
                                         (comp str :agent/id)
                                         (comp str :strategy/id)) %))))

        :else
        {:status :invalid
         :basis :unavailable
         :entries []
         :reason :invalid-protocol-payoff-projection}))))

(defn- payoff-coordinate-set [projection]
  (set (map payoff-entry-key (:entries projection))))

(defn- complete-payoff-summary [runs]
  (let [views (mapv :payoff runs)
        available (filterv #(= :available (:status %)) views)
        identities (set (map #(select-keys % [:projection/id :projection/revision :basis])
                             available))
        coordinates (set (map payoff-coordinate-set available))
        incompatible? (or (> (count identities) 1)
                          (> (count coordinates) 1))
        complete? (and (= (count available) (count runs))
                       (= 1 (count identities))
                       (= 1 (count coordinates))
                       (not incompatible?))
        totals (when complete?
                 (let [entries (mapcat :entries views)]
                   (->> entries
                        (group-by payoff-entry-key)
                        (map (fn [[coordinate values]]
                               (assoc coordinate :value (reduce +' (map :value values)))))
                        (sort-by (juxt (comp str :measure/id)
                                       (comp str :unit)
                                       (comp str :agent/id)
                                       (comp str :strategy/id)))
                        vec)))]
    {:status (cond complete? :complete
                   incompatible? :incompatible
                   (seq available) :partial
                   :else :unavailable)
     :complete? (boolean complete?)
     :missing-count (count (filter #(= :unavailable (:status %)) views))
     :invalid-count (count (filter #(= :invalid (:status %)) views))
     :incompatible? incompatible?
     :projection (when (= 1 (count identities)) (first identities))
     :totals (or totals [])}))

(defn evaluate-generated-scenario
  "Build one generated scenario, replay it, and evaluate trace-end equilibrium proxies."
  [{:keys [seed max-steps profile theory protocol agents protocol-params]
    :or {seed 42 max-steps 6 profile :phase1-lifecycle theory default-theory}}]
  (when-not protocol
    (throw (ex-info "Equilibrium generation requires an explicit protocol adapter"
                    {:reason :generator/missing-protocol})))
  (let [scenario (gsc/build-scenario {:seed seed :max-steps max-steps :profile profile :protocol protocol
                                      :agents agents :protocol-params protocol-params})
        result   (replay/replay-with-protocol protocol scenario)
        eqr      (eq/evaluate-equilibrium theory result)]
    {:seed seed
     :profile profile
     :scenario-id (:scenario-id scenario)
     :outcome (:outcome result)
     :halt-reason (:halt-reason result)
     :metrics (:metrics result)
     :payoff (payoff-view protocol result)
     :convergence (convergence-class result)
     :mechanism-status (:mechanism-status eqr)
     :equilibrium-status (:equilibrium-status eqr)
     :mechanism-results (:mechanism-results eqr)
     :equilibrium-results (:equilibrium-results eqr)}))

(defn evaluate-generated-batch
  "Evaluate a deterministic seed range and return aggregate status summary."
  [{:keys [start-seed n max-steps profile theory protocol agents protocol-params]
    :or {start-seed 1 n 20 max-steps 6 profile :phase1-lifecycle theory default-theory}}]
  (let [seeds   (range start-seed (+ start-seed n))
        runs    (mapv (fn [s] (evaluate-generated-scenario {:seed s :max-steps max-steps :profile profile :theory theory :protocol protocol
                                                            :agents agents :protocol-params protocol-params})) seeds)
        counts  (fn [k] (frequencies (map k runs)))
        terminal-count (count (filter #(nil? (:halt-reason %)) runs))
        stuck-count (- (count runs) terminal-count)
        convergence-counts (frequencies (map :convergence runs))]
    {:profile profile
     :seed-range [start-seed (+ start-seed (dec n))]
     :runs runs
     :summary {:outcome-counts (counts :outcome)
               :liveness {:terminal terminal-count :stuck stuck-count}
               :payoffs (complete-payoff-summary runs)
               :payoff-basis-counts (frequencies (map #(get-in % [:payoff :basis]) runs))
               :convergence-counts convergence-counts
               :mechanism-status-counts (counts :mechanism-status)
               :equilibrium-status-counts (counts :equilibrium-status)}}))
