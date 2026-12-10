(ns resolver-sim.generators.equilibrium
  "Phase 3: generator-driven equilibrium evaluation helpers."
  (:require [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.generators.scenario :as gsc]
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

(defn- payoff-view
  []
  ;; The generic adapter contracts do not define a cross-protocol payoff
  ;; projection. Preserve that absence instead of interpreting protocol metric
  ;; names (or zero-filling missing values) as strategic payoffs.
  {:basis :unavailable
   :honest nil
   :malicious nil
   :delta nil
   :reason :protocol-payoff-projection-unavailable})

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
     :payoff (payoff-view)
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
        payoff-views (map :payoff runs)
        payoff-complete? (every? #(and (number? (:honest %)) (number? (:malicious %))) payoff-views)
        malicious-payoff-total (when payoff-complete? (reduce + (map :malicious payoff-views)))
        honest-payoff-total (when payoff-complete? (reduce + (map :honest payoff-views)))
        terminal-count (count (filter #(nil? (:halt-reason %)) runs))
        stuck-count (- (count runs) terminal-count)
        convergence-counts (frequencies (map :convergence runs))]
    {:profile profile
     :seed-range [start-seed (+ start-seed (dec n))]
     :runs runs
     :summary {:outcome-counts (counts :outcome)
               :liveness {:terminal terminal-count :stuck stuck-count}
               :payoffs {:complete? payoff-complete?
                         :missing-count (count (remove #(and (number? (:honest %))
                                                             (number? (:malicious %)))
                                                        payoff-views))
                         :malicious-total malicious-payoff-total
                         :honest-total honest-payoff-total
                         :delta-total (when payoff-complete?
                                        (- honest-payoff-total malicious-payoff-total))}
               :payoff-basis-counts (frequencies (map #(get-in % [:payoff :basis]) runs))
               :convergence-counts convergence-counts
               :mechanism-status-counts (counts :mechanism-status)
               :equilibrium-status-counts (counts :equilibrium-status)}}))
