(ns resolver-sim.evidence.forensic-claims
  "Compatibility view of Sew forensic claims in the immutable core registry."
  (:require [resolver-sim.definitions.passive-registries :as registries]))

(def forensic-claim-ids
  #{:registry-hash-verifies :registry-hash-signed :cursor-verifies
    :tsa-token-verified :evidence-chain-reconciled :forensic-grade})

(def forensic-claim-definitions
  (->> (:claim-definitions registries/claim-definition-registry)
       (filterv (comp forensic-claim-ids :id))))

(defn register-forensic-claims!
  "Compatibility check; forensic claims are part of the immutable registry.

   No namespace-level state is modified. Returns the number of definitions
   already present in the canonical registry."
  []
  (let [found (set (map :id forensic-claim-definitions))]
    (when-not (= forensic-claim-ids found)
      (throw (ex-info "Canonical registry is missing forensic claim definitions"
                      {:missing (into #{} (remove found) forensic-claim-ids)})))
    (count found)))
