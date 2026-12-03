(ns resolver-sim.protocols.sew.prf-snapshot-fixtures
  "PRF-owned test constructors for protocol snapshot maps."
  (:require [resolver-sim.protocols.sew.snapshot :as snap]
            [resolver-sim.protocols.sew.snapshot-presets :as presets]))

(defn escrow-snapshot
  "Build a validated snapshot for PRF integration tests."
  ([params]
   (escrow-snapshot nil params nil))
  ([preset-id params]
   (if (map? preset-id)
     (escrow-snapshot nil preset-id params)
     (escrow-snapshot preset-id params nil)))
  ([preset-id params opts]
   (let [base (when (and preset-id (not (map? preset-id)))
                (presets/preset->snapshot preset-id (assoc opts :validate? false)))
         snapshot (snap/make-escrow-snapshot (if base (merge base params) params))]
     (if (false? (:validate? opts))
       snapshot
       (snap/validate-snapshot
        snapshot
        (cond-> {}
          (:world opts) (assoc :world (:world opts))
          (:validate-world? opts) (assoc :world (:world opts))))))))

(defn protocol-params-snapshot
  "Construct a snapshot from protocol parameters."
  [protocol-params & [opts]]
  (snap/snapshot-from-protocol-params protocol-params opts))

(defn baseline-snapshot
  "Baseline preset with optional snapshot-field overrides."
  ([] (presets/preset->snapshot :sew.preset/baseline))
  ([overrides] (escrow-snapshot :sew.preset/baseline overrides)))

(defn zero-fee-snapshot
  "Zero-fee preset with optional snapshot-field overrides."
  ([] (presets/preset->snapshot :sew.preset/zero-fee))
  ([overrides] (escrow-snapshot :sew.preset/zero-fee overrides)))

(defn yield-aave-snapshot
  "Aave-yield preset with optional snapshot-field overrides."
  ([] (presets/preset->snapshot :sew.preset/yield-aave))
  ([overrides] (escrow-snapshot :sew.preset/yield-aave overrides)))
