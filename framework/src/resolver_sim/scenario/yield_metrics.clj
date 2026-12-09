(ns resolver-sim.scenario.yield-metrics
  "Yield-specific metrics derived from replay snapshots for scenario expectations."
  (:require [resolver-sim.yield.market-state :as market-state]))

(defn- yield-position [world oid]
  (or (get-in world [:yield/positions oid])
      (get-in world [:yield-positions oid])))

(defn compute-yield-metrics
  "Extract numeric yield metrics from the final trace snapshot.

   Selects an explicit owner, a scenario-declared default owner, or the sole
   yield position in the snapshot.
   All amounts are integer base units."
  [result & {:keys [owner-id]}]
  (let [trace      (:trace result)
        last-world (when (seq trace) (:world (last trace)))
        positions  (when last-world (or (:yield/positions last-world)
                                        (:yield-positions last-world)
                                        {}))
        oid        (or owner-id
                       (get-in result [:scenario :protocol-params :default-owner-id])
                       (when (= 1 (count positions)) (first (keys positions))))
        pos        (yield-position last-world oid)
        shortfall  (:shortfall pos)
        token      (or (:token pos) :USDC)
        mid        (or (:module/id pos) :aave-v3)
        ms         (when last-world
                     (market-state/get-market-state last-world mid token (:block-time last-world)))]
    (cond-> {:yield/principal     (long (or (:principal pos) 0))
             :yield/unrealized    (long (or (:unrealized-yield pos) 0))
             :yield/current-value (long (or (:current-value pos)
                                            (+ (or (:principal pos) 0)
                                               (or (:unrealized-yield pos) 0))))
             :yield/realized      (long (or (:realized-yield pos) 0))
             :yield/accrual-loss         (long (or (:amount (:yield-loss pos)) 0))
             :yield/deferred      (long (or (:deferred-amount shortfall) 0))
             :yield/haircut       (long (or (:haircut-amount shortfall) 0))
             :yield/reclaimed     (long (or (:reclaimed-amount pos) 0))
             :yield/gross         (long (+ (or (:principal pos) 0)
                                           (or (:unrealized-yield pos) 0)))
             :yield/available-ratio (or (:available-ratio ms) 1.0)}
      ;; Backwards compatibility aliases for :yield/escrow-* and the older
      ;; provider scenario metric names (:yield/position-*).
      true (assoc :yield/escrow-principal (long (or (:principal pos) 0))
                  :yield/escrow-unrealized (long (or (:unrealized-yield pos) 0))
                  :yield/escrow-realized (long (or (:realized-yield pos) 0))
                  :yield/escrow-deferred (long (or (:deferred-amount shortfall) 0))
                  :yield/escrow-haircut (long (or (:haircut-amount shortfall) 0))
                  :yield/escrow-reclaimed (long (or (:reclaimed-amount pos) 0))
                  :yield/escrow-current-value (long (or (:current-value pos)
                                                        (+ (or (:principal pos) 0)
                                                           (or (:unrealized-yield pos) 0))))
                  :yield/escrow-gross (long (+ (or (:principal pos) 0)
                                               (or (:unrealized-yield pos) 0)))
                  :yield/position-principal (long (or (:principal pos) 0))
                  :yield/position-unrealized (long (or (:unrealized-yield pos) 0))
                  :yield/position-realized (long (or (:realized-yield pos) 0))
                  :yield/position-deferred (long (or (:deferred-amount shortfall) 0))
                  :yield/position-haircut (long (or (:haircut-amount shortfall) 0))
                  :yield/position-reclaimed (long (or (:reclaimed-amount pos) 0))
                  :yield/position-current-value (long (or (:current-value pos)
                                                          (+ (or (:principal pos) 0)
                                                             (or (:unrealized-yield pos) 0))))
                  :yield/position-gross (long (+ (or (:principal pos) 0)
                                                 (or (:unrealized-yield pos) 0)))
                  :yield/position-status (when (:status pos) (name (:status pos))))

      (:current-index pos) (assoc :yield/current-index (:current-index pos)
                                  :yield/escrow-current-index (:current-index pos))
      (:entry-index pos) (assoc :yield/entry-index (:entry-index pos)
                                :yield/escrow-entry-index (:entry-index pos))
      (:status pos) (assoc :yield/status (name (:status pos))
                           :yield/escrow-status (name (:status pos)))
      (or (:reason shortfall) (:reason (:yield-loss pos)))
      (assoc :yield/loss-reason (name (or (:reason shortfall) (:reason (:yield-loss pos))))))))

(defn merge-yield-metrics
  [result & opts]
  (update result :metrics merge (apply compute-yield-metrics result opts)))

(def ^:private yield-display-keys
  #{:yield/escrow-principal :yield/escrow-unrealized :yield/escrow-realized
    :yield/escrow-deferred :yield/escrow-haircut :yield/escrow-reclaimed
    :yield/escrow-status})

(defn yield-metric-key?
  "True when k names a yield/* metric.

   Accepts namespaced keywords (`:yield/escrow-principal`), plain strings
   (`\"yield/escrow-principal\"`), and JSON-normalized keyword strings
   (`\":yield/escrow-principal\"`)."
  [k]
  (cond
    (and (keyword? k) (= "yield" (namespace k))) true
    (string? k)
    (let [s (if (and (.startsWith ^String k ":") (> (count k) 1))
              (subs k 1)
              k)]
      (.startsWith ^String s "yield/"))
    :else false))

(defn yield-metric-label
  "Stable display label for a yield metric key."
  [k]
  (if (keyword? k)
    (if-let [ns (namespace k)]
      (str ns "/" (name k))
      (name k))
    (str k)))

(defn yield-metrics-for-display
  "Compact yield subset for human reports — no world paths."
  [metrics]
  (select-keys metrics yield-display-keys))
