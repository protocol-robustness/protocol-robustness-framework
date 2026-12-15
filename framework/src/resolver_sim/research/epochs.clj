(ns resolver-sim.research.epochs
  "Research-specific state continuity checks for the existing generic
   multi-epoch simulation seam. No alternate epoch engine is introduced."
  (:require [resolver-sim.sim.engine :as engine]
            [resolver-sim.hash.reference :as hash-ref]))

(defn- root? [value] (hash-ref/valid-sha256-ref? value))
(defn- nonnegative-budget? [value]
  (and (integer? value) (not (neg? value))))

(defn- unresolved-responsibilities [state]
  (into {}
        (filter (fn [[_ responsibility]]
                  (not (contains? #{:fulfilled :breached :withdrawn :cancelled}
                                  (:status responsibility)))))
        (:responsibilities state {})))

(defn- held-bonds [state]
  (into {}
        (filter (fn [[_ bond]] (= :held (:status bond))))
        (:bonds state {})))

(defn- prefix? [prefix values]
  (= prefix (subvec (vec values) 0 (min (count prefix) (count values)))))

(defn- validate-continuity! [before after epoch]
  (let [before-responsibilities (unresolved-responsibilities before)
        after-responsibilities (unresolved-responsibilities after)
        before-bonds (held-bonds before)
        after-bonds (held-bonds after)
        resolved-responsibilities (set (:responsibilities/resolved after))
        disposed-bonds (set (:bonds/disposed after))
        before-challenge-history (vec (:challenge-history before []))
        after-challenge-history (vec (:challenge-history after []))
        before-strategies (:strategy-state before {})
        after-strategies (:strategy-state after {})
        before-budgets (:budgets before {})
        after-budgets (:budgets after {})
        dropped-responsibilities (remove (fn [[id _]]
                                           (or (contains? after-responsibilities id)
                                               (contains? resolved-responsibilities id)))
                                         before-responsibilities)
        dropped-bonds (remove (fn [[id _]]
                                (or (contains? after-bonds id)
                                    (contains? disposed-bonds id)))
                              before-bonds)
        dropped-strategies (remove (fn [[participant _]]
                                     (contains? after-strategies participant))
                                   before-strategies)
        budget-errors
        (for [[participant opening] before-budgets
              :let [closing (get after-budgets participant ::missing)
                    credit (reduce + 0 (for [{p :participant amount :amount}
                                             (:budget-credits after [])
                                             :when (= p participant)] amount))
                    debit (reduce + 0 (for [{p :participant amount :amount}
                                            (:budget-debits after [])
                                            :when (= p participant)] amount))]
              :when (or (not (nonnegative-budget? opening))
                        (not (nonnegative-budget? closing))
                        (not (every? #(nonnegative-budget? (:amount %))
                                     (concat (:budget-credits after [])
                                             (:budget-debits after []))))
                        (not= closing (+ opening credit (- debit))))]
          participant)]
    (when (seq dropped-responsibilities)
      (throw (ex-info "Unresolved research responsibilities cannot disappear between epochs"
                      {:epoch epoch :responsibilities (vec (keys dropped-responsibilities))})))
    (when (seq dropped-bonds)
      (throw (ex-info "Held research bonds cannot disappear without disposition"
                      {:epoch epoch :bonds (vec (keys dropped-bonds))})))
    (when-not (and (vector? after-challenge-history)
                   (prefix? before-challenge-history after-challenge-history))
      (throw (ex-info "Challenge history cannot be removed or rewritten between epochs"
                      {:epoch epoch})))
    (when (seq dropped-strategies)
      (throw (ex-info "Researcher strategy state cannot disappear between epochs"
                      {:epoch epoch :participants (vec (keys dropped-strategies))})))
    (when (seq budget-errors)
      (throw (ex-info "Research budgets require explicit reconciled debits and credits"
                      {:epoch epoch :participants (vec budget-errors)})))
    after))

(defn run-research-epochs
  "Run a seeded research workload through the existing sim.engine epoch loop.

  `transition` performs the workload's participant selection, investigation,
  reproduction/challenge, adjudication, acceptance, accounting and strategy
  update for one epoch. Its returned state must append an `:epoch/events`
  vector and retain unresolved responsibilities and held bonds unless it
  records explicit resolution/disposition IDs. History is retained by the
  generic engine and returned unchanged."
  [{:keys [label initial-state transition epochs seed params summary-fn
           persist-trace-fn]}]
  (when-not (and (ifn? transition) (pos-int? epochs) (integer? seed))
    (throw (ex-info "Research epochs require a transition, positive count, and integer seed"
                    {:epochs epochs :seed seed})))
  (let [summary-fn (or summary-fn
                       (fn [history _]
                         {:status :COMPLETE :epochs (count history)
                          :unresolved-responsibilities
                          (count (unresolved-responsibilities (last history)))
                          :held-bonds (count (held-bonds (last history)))}))]
    (engine/run-epoch-simulation
     {:label (or label "Researcher interaction epochs")
      :initial-state initial-state :epochs epochs :seed seed :params params
      :update-fn (fn [epoch state parameters seeded-rng]
                   (let [next-state (transition epoch state parameters seeded-rng)
                         next-state (validate-continuity! state next-state epoch)
                         events (get next-state :epoch/events ::missing)]
                     (when-not (and (vector? events) (every? map? events))
                       (throw (ex-info "Research epoch must return an ordered event vector"
                                       {:epoch epoch :events events})))
                     (-> next-state
                         (assoc :epoch/index epoch)
                         (assoc :epoch/rng-seed seed)
                         (update :epoch/history (fnil conj [])
                                 {:epoch epoch :events events}))))
      :summary-fn summary-fn :persist-trace-fn persist-trace-fn})))

(defn run-policy-sweep
  "Run a paired, one-policy-variable-at-a-time sweep through the existing
   generic parameter-sweep and epoch runners. Each seed must contain the same
   policy rows, with identical policy roots, values and fixed parameters, so
   rows remain paired across a declared seed schedule. Every result pins
   workload, opening state, changed variable, policy root and seed."
  [{:keys [experiments transition epochs initial-state workload-root initial-state-root
           baseline-id persist-trace-fn]}]
  (when-not (and (vector? experiments) (seq experiments)
                 (root? workload-root) (root? initial-state-root)
                 (keyword? baseline-id) (ifn? transition))
    (throw (ex-info "Policy sweep requires paired rooted workload and state inputs"
                    {:baseline-id baseline-id :experiment-count (count experiments)})))
  (let [changed (set (map :changed-variable experiments))
        seeds (set (map :seed experiments))
        rows-by-seed (group-by :seed experiments)
        ids-by-seed (map (fn [[_ rows]] (mapv :id rows)) rows-by-seed)
        rows-by-id (group-by :id experiments)
        seed-count (count seeds)
        id-counts (map count ids-by-seed)
        baseline-rows (get rows-by-id baseline-id)
        changed-values-by-id (into {} (map (fn [[id rows]]
                                             [id (first (set (map :changed-value rows)))])
                                           rows-by-id))
        consistent-policy-rows?
        (every? (fn [[_ rows]]
                  (and (= seed-count (count rows))
                       (= 1 (count (set (map :policy-root rows))))
                       (= 1 (count (set (map :changed-value rows))))
                       (= 1 (count (set (map :parameters rows))))))
                rows-by-id)]
    (when-not (and (= 1 (count changed))
                   (every? integer? seeds)
                   (apply = id-counts)
                   (every? #(= (set (first ids-by-seed)) (set %)) ids-by-seed)
                   (every? (fn [[_ rows]]
                             (= (count rows) (count (set (map :id rows)))))
                           rows-by-seed)
                   (= seed-count (count baseline-rows))
                   (= 1 (count (set (map :parameters experiments))))
                   (< 1 (count (set (vals changed-values-by-id))))
                   consistent-policy-rows?
                   (every? (fn [experiment]
                             (and (keyword? (:id experiment))
                                  (root? (:policy-root experiment))
                                  (keyword? (:changed-variable experiment))
                                  (contains? experiment :changed-value)
                                  (map? (:parameters experiment))))
                           experiments))
      (throw (ex-info "Policy sweep must pair the same single-variable policy rows across seeds"
                      {:changed-variables changed :seeds (vec (sort-by pr-str seeds))
                       :rows-by-seed (into {} (map (fn [[seed rows]]
                                                     [seed (mapv :id rows)]))
                                           rows-by-seed)})))
    (engine/run-parameter-sweep
     experiments
     (fn [{:keys [id policy-root changed-variable changed-value seed parameters]}]
       (let [result (run-research-epochs
                     {:label (str "Research policy sweep " (name id))
                      :initial-state initial-state :transition transition :epochs epochs
                      :seed seed :params (merge parameters
                                                {changed-variable changed-value})
                      :persist-trace-fn persist-trace-fn})]
         {:experiment/id id :baseline/id baseline-id :policy/root policy-root
          :workload/root workload-root :initial-state/root initial-state-root
          :changed-variable changed-variable :changed-value changed-value
          :seed seed :comparison/scope :paired-controlled-variation
          :result result})))))

