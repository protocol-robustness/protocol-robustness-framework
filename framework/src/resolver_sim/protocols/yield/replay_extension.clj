(ns resolver-sim.protocols.yield.replay-extension
  "Yield-owned replay accounting evidence.

   The shared replay loop asks this capability for an optional execution node
   and trace extension. Yield action names and state projections stay here."
  (:require [clojure.string :as str]
            [resolver-sim.protocols.registry :as registry]))

(defn- yield-accounting-action? [action]
  (or (= action "trigger-accrue")
      (= action "claim-deferred-yield")
      (str/includes? (or action "") "yield")))

(defn- numeric-map-delta [before after]
  (into {}
        (for [k (into (set (keys (or before {}))) (keys (or after {})))
              :let [delta (- (long (get (or after {}) k 0))
                             (long (get (or before {}) k 0)))]
              :when (not (zero? delta))]
          [k delta])))

(defn- claimable-total [world]
  (reduce + 0
          (for [[_ domains] (:claimable-v2 world {})
                [_ recipients] domains
                [_ amount] recipients]
            (long amount))))

(defn- accounting-delta [world-before world-after]
  {:held-by-token (numeric-map-delta (:total-held world-before)
                                     (:total-held world-after))
   :fees-by-token (numeric-map-delta (:total-fees world-before)
                                     (:total-fees world-after))
   :claimable-delta (- (claimable-total world-after) (claimable-total world-before))
   :held-adjustment-ids (mapv :held-adjustment/id
                              (drop (count (:held-adjustments world-before))
                                    (:held-adjustments world-after)))})

(defn execution-evidence
  "Build the legacy yield accounting projection for a protocol that explicitly
  opts into this compatible world schema."
  [event world-before world-after]
  (when (yield-accounting-action? (:action event))
    (let [delta (accounting-delta world-before world-after)]
      {:execution/node
       {:execution-id :execution/yield-accounting
        :status :pass
        :inputs {:event/seq (:seq event)
                 :event/action (:action event)
                 :event/params (:params event)}
        :outputs delta
        :extensions {:yield/accounting-delta delta}
        :execution-kind :yield-accounting
        :runner :replay-kernel}
       :execution/trace-extensions {:yield/accounting-delta delta}
       :execution/node-hash-trace-key :yield/execution-node-hash})))

(defn- register-capabilities! []
  (registry/register-capability! "yield-v1" :replay/execution-node
                                 execution-evidence))

(registry/register-capability-provider! "yield-v1" :replay register-capabilities!)
(register-capabilities!)
