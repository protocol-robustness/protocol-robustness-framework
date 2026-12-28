(ns resolver-sim.time.invariants
  "Cross-cutting temporal invariants for simulation traces/world transitions.
   Protocol-specific data (for example terminal entity states) is supplied by
   the host application as an explicit argument; nothing is resolved lazily."
  (:require [resolver-sim.time.context :as time-ctx]))

(defn non-decreasing-time?
  "Transition invariant: block-time must be monotonic non-decreasing."
  [world-before world-after]
  (let [tb (time-ctx/block-ts world-before)
        ta (time-ctx/block-ts world-after)]
    {:holds? (<= tb ta)
     :violations (when (> tb ta)
                   [{:before tb :after ta :violation :time-decreased}])}))

(defn non-decreasing-step?
  "Transition invariant: scenario step must be monotonic non-decreasing."
  [world-before world-after]
  (let [sb (time-ctx/step world-before)
        sa (time-ctx/step world-after)]
    {:holds? (<= sb sa)
     :violations (when (> sb sa)
                   [{:before sb :after sa :violation :step-decreased}])}))

(defn check-temporal-consistency
  "Single-state invariant: ensures legacy root matches canonical context."
  [world]
  (time-ctx/check-temporal-consistency world))

(defn no-action-after-finality?
  "Transition invariant: terminal escrow states must remain terminal and unchanged.
   This is temporal framing over terminal-state irreversibility.

   The host must supply `:terminal-states` (a set of terminal entity states);
   it throws ex-info naming the missing option when absent."
  [world-before world-after & {:keys [entities-before-fn state-after-fn terminal-states]
                               :or   {entities-before-fn (fn [w] (:escrow-transfers w {}))
                                      state-after-fn     (fn [w entity-id]
                                                           (get-in w [:escrow-transfers entity-id :escrow-state]))}}]
  (when-not (set? terminal-states)
    (throw (ex-info "no-action-after-finality? requires the host to supply :terminal-states (a set)"
                    {:missing-option :terminal-states
                     :provided (some-> terminal-states type str)})))
  (let [terminals terminal-states
        violations
        (for [[entity-id entity-before] (entities-before-fn world-before)
              :let [sb (:escrow-state entity-before)
                    sa (state-after-fn world-after entity-id)]
              :when (and terminals (contains? terminals sb) (not= sb sa))]
          {:entity-id entity-id :before sb :after sa :violation :action-after-finality})]
    {:holds? (empty? violations)
     :violations (vec violations)}))
