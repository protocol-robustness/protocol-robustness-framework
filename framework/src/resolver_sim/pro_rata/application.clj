(ns resolver-sim.pro-rata.application
  "Exact authorization and full-application receipts for refined pro-rata effects."
  (:require [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.economics.effects :as effects]
            [resolver-sim.pro-rata.allocation :as allocation]
            [resolver-sim.pro-rata.evidence :as evidence]
            [resolver-sim.pro-rata.effect-compilation-binding-v2 :as compilation-binding]))

(def authorization-schema "authorized-effect-execution.v1")
(def receipt-schema "applied-effect-receipt.v1")
(def receipt-v2-schema "applied-effect-receipt.v2")

(defn authorize
  "Commits permission to apply exactly one refined effect set to exactly one
   pre-state. Callers supply an already verified authority root."
  [{:keys [allocation-root proposed-effects-root protocol-effect-set-root
           state-before-root policy-root authorization-root consumption-key] :as x}]
  (when-not (every? some? [allocation-root proposed-effects-root protocol-effect-set-root
                           state-before-root policy-root authorization-root consumption-key])
    (throw (ex-info "incomplete exact effect authorization" {:value x})))
  (let [base {:schema-version authorization-schema
              :allocation/root allocation-root :proposed-effects/root proposed-effects-root
              :protocol-effect-set/root protocol-effect-set-root :state-before/root state-before-root
              :policy/root policy-root :authorization/root authorization-root
              :conflict/consumption-key consumption-key}]
    (assoc base :authorized-effect-execution/root
           (hc/domain-hash :authorized-effect-execution base))))

(defn authorization-valid? [authorization]
  (= (:authorized-effect-execution/root authorization)
     (hc/domain-hash :authorized-effect-execution
                     (dissoc authorization :authorized-effect-execution/root))))

(defn applied-adjustment-refinement
  "Commits the verified bijection between a protocol effect set and canonical
   applied held-adjustments. The two roots are intentionally distinct: they
   represent different schemas." [protocol-effect-set-root adjustments-root pairs]
  (let [base {:schema-version "applied-adjustment-refinement.v1"
              :protocol-effect-set/root protocol-effect-set-root
              :applied-adjustments/root adjustments-root
              :pairs pairs}]
    (assoc base :applied-adjustment-refinement/root
           (hc/domain-hash :applied-adjustment-refinement base))))

(defn applied-adjustment-refinement-violations
  "Checks a total one-to-one mapping from protocol add-held effects to applied
   canonical held-adjustments. `pairs` contain effect and adjustment indices."
  [protocol-effects adjustments refinement]
  (let [pairs (:pairs refinement)
        effect-ids (mapv :effect/root protocol-effects)
        adjustment-roots (mapv effects/held-adjustment-root adjustments)
        p-effects (mapv :effect/root pairs)
        p-adjustments (mapv :adjustment/root pairs)]
    (vec (concat
          (when-not (= (set effect-ids) (set p-effects)) [{:reason :pro-rata/applied-refinement-not-total}])
          (when-not (= (count p-effects) (count (distinct p-effects))) [{:reason :pro-rata/applied-refinement-effect-duplicate}])
          (when-not (= (set adjustment-roots) (set p-adjustments)) [{:reason :pro-rata/applied-refinement-adjustment-not-total}])
          (when-not (= (count p-adjustments) (count (distinct p-adjustments))) [{:reason :pro-rata/applied-refinement-adjustment-duplicate}])
          (mapcat (fn [pair]
                    (let [effect (:effect (first (filter #(= (:effect/root %) (:effect/root pair)) protocol-effects)))
                          adjustment (first (filter #(= (effects/held-adjustment-root %) (:adjustment/root pair)) adjustments))]
                      (when (or (nil? effect) (nil? adjustment)
                                (not= "add-held" (:effect/action effect))
                                (not= :in (:held/direction adjustment))
                                (not= (:effect/amount effect) (:amount adjustment))
                                (not= (:effect/token effect) (:token adjustment))
                                (not= (:effect/account effect) (:held/account adjustment))
                                (not= (:held/kind effect) (:held/reason adjustment))
                                (not= (:owner/address effect) (:owner/address adjustment))
                                (not= (:parameter/context effect) (:parameter/context adjustment))
                                (not= (:parameter/address effect) (:parameter/address adjustment)))
                        [{:reason :pro-rata/applied-refinement-semantic-mismatch
                          :effect/root (:effect/root pair) :adjustment/root (:adjustment/root pair)}])))
                  pairs)))))

(defn applied-adjustment-refinement-valid?
  [protocol-effects adjustments refinement]
  (empty? (applied-adjustment-refinement-violations protocol-effects adjustments refinement)))

(defn applied-receipt
  "Builds a full-application receipt. The supplied refinement proof—not root
   equality—links executable effects to canonical applied adjustments."
  [{:keys [authorization state-before-root state-after-root executed-effect-set-root
           applied-adjustment-refinement protocol-effects applied-adjustments
           ledger-before-root ledger-after-root] :as x}]
  (let [adjustments-root (:applied-adjustments/root applied-adjustment-refinement)]
    (when-not (and (authorization-valid? authorization)
                   (applied-adjustment-refinement-valid?
                    protocol-effects applied-adjustments applied-adjustment-refinement)
                   (= state-before-root (:state-before/root authorization))
                   (= executed-effect-set-root (:protocol-effect-set/root authorization))
                   (= executed-effect-set-root (:protocol-effect-set/root applied-adjustment-refinement))
                   (= (:applied-adjustment-refinement/root applied-adjustment-refinement)
                      (hc/domain-hash :applied-adjustment-refinement
                                      (dissoc applied-adjustment-refinement :applied-adjustment-refinement/root)))
                   (every? some? [adjustments-root state-after-root ledger-before-root ledger-after-root]))
      (throw (ex-info "invalid full pro-rata effect application" {:value x})))
    (let [base {:schema-version receipt-schema
                :authorization/root (:authorized-effect-execution/root authorization)
                :protocol-effect-set/root executed-effect-set-root
                :executed-effect-set/root executed-effect-set-root
                :applied-adjustment-refinement/root (:applied-adjustment-refinement/root applied-adjustment-refinement)
                :applied-adjustments/root adjustments-root
                :state-before/root state-before-root :state-after/root state-after-root
                :ledger-before/root ledger-before-root :ledger-after/root ledger-after-root
                :application/status :applied}]
      (assoc base :applied-effect-receipt/root (hc/domain-hash :applied-effect-receipt base)))))

(defn applied-receipt-v2
  "Build a V2 receipt bound to a V2 compilation binding verified from retained bodies."
  [{:keys [effect-compilation-binding compilation canonical-transition resolve-body] :as input}]
  (let [v1 (applied-receipt input)]
    (when-not (and (= "pro-rata-effect-compilation.v3" (:schema-version compilation))
                   (compilation-binding/valid? effect-compilation-binding compilation canonical-transition resolve-body))
      (throw (ex-info "invalid effect compilation binding" {})))
    (when-not (and (= (:protocol-effect-set/root v1) (:effects/root compilation))
                   (= (:state-before/root v1) (:state-before/root canonical-transition))
                   (= (:state-after/root v1) (:state-after/root canonical-transition)))
      (throw (ex-info "receipt does not match compiled canonical transition" {})))
    (let [base (assoc (dissoc v1 :applied-effect-receipt/root)
                      :schema-version receipt-v2-schema
                      :effect-compilation-binding/root
                      (:effect-compilation-binding/root effect-compilation-binding))]
      (assoc base :applied-effect-receipt/root (hc/domain-hash :applied-effect-receipt base)))))

(defn receipt-valid?
  "Validate V1 from its self-contained receipt root. V2 additionally requires
  its compilation, canonical transition, and retained-body resolver."
  ([receipt]
   (and (= receipt-schema (:schema-version receipt))
        (= (:applied-effect-receipt/root receipt)
           (hc/domain-hash :applied-effect-receipt
                           (dissoc receipt :applied-effect-receipt/root)))))
  ([receipt _compilation _canonical-transition]
   (case (:schema-version receipt)
     "applied-effect-receipt.v1" (receipt-valid? receipt)
     "applied-effect-receipt.v2" false
     false))
  ([receipt compilation canonical-transition resolve-body]
   (case (:schema-version receipt)
     "applied-effect-receipt.v1" (receipt-valid? receipt)
     "applied-effect-receipt.v2"
     (and (= "pro-rata-effect-compilation.v3" (:schema-version compilation))
          (= (:applied-effect-receipt/root receipt)
             (hc/domain-hash :applied-effect-receipt
                             (dissoc receipt :applied-effect-receipt/root)))
          (= (:protocol-effect-set/root receipt) (:effects/root compilation))
          (= (:state-before/root receipt) (:state-before/root canonical-transition))
          (= (:state-after/root receipt) (:state-after/root canonical-transition))
          (compilation-binding/valid?
           {:effect-compilation-binding/schema compilation-binding/schema-version
            :effect-compilation/root (:effect-compilation/root compilation)
            :canonical-transition/root (:canonical-effect-transition/root canonical-transition)
            :effect-compilation-binding/root (:effect-compilation-binding/root receipt)}
           compilation canonical-transition resolve-body))
     false)))

(defn protected-lineage-valid?
  "Return true when an allocation witness is bound to protected application state."
  [{:keys [allocation proposal evidence receipt]}]
  (boolean
   (and allocation proposal evidence receipt
        (allocation/allocation-hash-valid? allocation)
        (evidence/evidence-valid? evidence)
        (evidence/proposed-effects-valid? allocation proposal)
        (receipt-valid? receipt)
        (= (:allocation/hash allocation) (:allocation/hash proposal))
        (= (:allocation/hash allocation)
           (:mechanism/result-hash evidence)))))

(defn protected-lineage
  "Return the verified lineage from an allocation/evidence witness to protected
   application state. This is a read-only projection; state can only be changed
   through the protocol application boundary and authoritative publication."
  [{:keys [allocation proposal evidence receipt]}]
  (when-not (protected-lineage-valid? {:allocation allocation
                                       :proposal proposal
                                       :evidence evidence
                                       :receipt receipt})
    (throw (ex-info "invalid protected pro-rata lineage" {})))
  {:allocation {:root (:allocation/hash allocation)
                :evidence-root (:evidence/hash evidence)}
   :effects {:root (:proposed-effects/root proposal)
             :allocation-root (:allocation/hash proposal)}
   :protected-state {:before-root (:state-before/root receipt)
                     :after-root (:state-after/root receipt)
                     :receipt-root (:applied-effect-receipt/root receipt)}})

(defn- checkpoint-ref [value]
  (try (hash-ref/sha256-ref value) (catch Exception _ nil)))

(defn checkpoint-manifest-bindings
  "Derive generic execution-manifest bindings from a validated applied receipt.

   The execution manifest commits the effect receipt, authorisation and both
   state roots. Its starting basis is the receipt's resulting state. V2 receipts
   require their compilation, canonical transition and retained-body resolver."
  ([receipt]
   (checkpoint-manifest-bindings receipt nil nil nil))
  ([receipt compilation canonical-transition resolve-body]
   (let [valid? (if (= receipt-v2-schema (:schema-version receipt))
                  (receipt-valid? receipt compilation canonical-transition resolve-body)
                  (receipt-valid? receipt))
         receipt-root (checkpoint-ref (:applied-effect-receipt/root receipt))
         authorization-root (checkpoint-ref (:authorization/root receipt))
         state-before-root (checkpoint-ref (:state-before/root receipt))
         state-after-root (checkpoint-ref (:state-after/root receipt))]
     (when-not (and valid? receipt-root authorization-root state-before-root state-after-root)
       (throw (ex-info "Cannot bind an invalid protected pro-rata receipt to execution"
                       {:reason :invalid-pro-rata-checkpoint-receipt})))
     {:checkpoint/starting-basis-root state-after-root
      :checkpoint/evidence-roots
      (into (sorted-map)
            {:pro-rata/applied-effect-receipt receipt-root
             :pro-rata/authorization authorization-root
             :pro-rata/state-before state-before-root
             :pro-rata/state-after state-after-root})})))

(defn verify-checkpoint-manifest-binding
  "Verify that a research execution manifest commits the validated receipt and
   begins from its resulting state. The caller still validates the manifest's
   schema and root through its owning execution-manifest contract."
  ([execution-manifest receipt]
   (verify-checkpoint-manifest-binding execution-manifest receipt nil nil nil))
  ([execution-manifest receipt compilation canonical-transition resolve-body]
   (try
     (let [expected (checkpoint-manifest-bindings receipt compilation
                                                   canonical-transition resolve-body)
           declared-evidence (or (:checkpoint/evidence-roots execution-manifest) {})
           errors (cond-> []
                    (not= (:checkpoint/starting-basis-root expected)
                          (:checkpoint/starting-basis-root execution-manifest))
                    (conj :pro-rata/checkpoint-starting-state-mismatch)
                    (not (every? (fn [[id root]] (= root (get declared-evidence id)))
                                 (:checkpoint/evidence-roots expected)))
                    (conj :pro-rata/checkpoint-evidence-not-committed))]
       {:valid? (empty? errors) :errors errors})
     (catch Exception error
       {:valid? false
        :errors [:pro-rata/invalid-checkpoint-manifest-binding]
        :message (.getMessage error)}))))
