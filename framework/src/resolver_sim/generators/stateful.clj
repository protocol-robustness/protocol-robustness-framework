(ns resolver-sim.generators.stateful
  "Deterministic stateful scenario sequence generation."
  (:require [resolver-sim.generators.actions :as actions]
            [resolver-sim.generators.adversarial :as adv]
            [resolver-sim.protocols.protocol :as proto]))

(declare generate-event-sequence-from-intents)

(defn- choose-event
  "Pick one valid event deterministically from preferred lifecycle phase,
   then seeded tie-break among same-action candidates."
  [valid-events rng profile protocol]
  (when (seq valid-events)
    (let [rank-fn (fn [ev]
                    (if profile
                      (adv/profile-priority profile protocol (:action ev))
                      999))
          sorted (sort-by rank-fn valid-events)
          best-k (rank-fn (first sorted))
          cohort (vec (filter #(= best-k (rank-fn %)) sorted))]
      (nth cohort (.nextInt rng (count cohort))))))

(defn generate-event-sequence
  "Generate a deterministic event sequence and evolved world.
   Returns {:events [...], :world world-final}."
  [{:keys [seed max-steps context world0 initial-time profile protocol]
    :or {seed 42 max-steps 4 initial-time 1000 profile :phase1-lifecycle}}]
  (when-not protocol
    (throw (ex-info "Stateful generation requires an explicit protocol adapter"
                    {:reason :generator/missing-protocol})))
  (let [rng (java.util.Random. (long seed))]
    (loop [i 0
           world world0
           events []]
      (if (>= i max-steps)
        {:events events :world world}
        (let [seqn  i
              prev-t (or (:time (last events)) initial-time)
              t     (if (zero? i)
                      initial-time
                      (if (#{:same-block-ordering :timeout-boundary} profile)
                        (adv/next-time profile protocol world prev-t i)
                        (inc prev-t)))
              valid (if (= profile :phase1-lifecycle)
                      (actions/valid-next-actions protocol context world seqn t)
                      (adv/valid-next-actions profile protocol context world seqn t))
              ev    (choose-event valid rng profile protocol)]
          (if-not ev
            {:events events :world world}
            (let [r (proto/dispatch-action protocol context world ev)]
              (if (:ok r)
                (recur (inc i) (:world r) (conj events ev))
                {:events events :world world}))))))))

(defn generate-event-sequence-from-intents
  "Shrink-friendly interpreter: given an intent vector (nat indices),
   deterministically selects among currently valid actions and executes them.
   Shorter/changed intent vectors naturally shrink failing traces."
  [{:keys [intents context world0 initial-time profile protocol]
    :or {initial-time 1000 profile :phase1-lifecycle}}]
  (when-not protocol
    (throw (ex-info "Intent generation requires an explicit protocol adapter"
                    {:reason :generator/missing-protocol})))
  (loop [i 0
           world world0
           events []]
      (if (>= i (count intents))
        {:events events :world world}
        (let [seqn  i
              prev-t (or (:time (last events)) initial-time)
              t     (if (zero? i)
                      initial-time
                      (if (#{:same-block-ordering :timeout-boundary} profile)
                        (adv/next-time profile protocol world prev-t i)
                        (inc prev-t)))
              valid (if (= profile :phase1-lifecycle)
                      (actions/valid-next-actions protocol context world seqn t)
                      (adv/valid-next-actions profile protocol context world seqn t))
              idx   (nth intents i 0)
              ev    (when (seq valid)
                      (nth (vec valid) (mod idx (count valid))))]
          (if-not ev
            {:events events :world world}
            (let [r (proto/dispatch-action protocol context world ev)]
              (if (:ok r)
                (recur (inc i) (:world r) (conj events ev))
                {:events events :world world})))))))
