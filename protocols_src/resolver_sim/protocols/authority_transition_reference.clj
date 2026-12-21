(ns resolver-sim.protocols.authority-transition-reference
  "Minimal executable reference transition for
   `resolver-sim.protocols.authority-transition`.

   `reference-case` returns a complete request that the evaluator accepts: a
   predecessor and a successor adjudicator, two dispute parties and one piece of
   infrastructure, with an admitted independence assessment for every pair. It
   is a fixture to run and perturb, not a transition producer. No protocol
   produces authority transitions through this namespace; that integration is
   outstanding (docs/architecture/AUTHORITY_TRANSITION_INTEGRATION.md)."
  (:require [resolver-sim.hash.canonical :as hc]
            [resolver-sim.protocols.adjudication-transition :as adjudication-transition]
            [resolver-sim.protocols.adjudicator-identity :as adjudicator-identity]
            [resolver-sim.research.interactions :as interactions]))

(defn- root [x] (str "sha256:" (hc/domain-hash :evidence-record {:reference x})))
(defn- principal [ref] {:principal/kind :opaque-id :principal/ref ref})

(defn- admitted-assessment [activity policy-root authority-root a b]
  (interactions/build-independence-assessment
   {:activity-root activity :researcher a :reviewer b
    :relationships [] :as-of nil
    :completeness {:completeness/basis "reference scoped relationship universe"
                   :completeness/as-of nil
                   :completeness/principal-refs [(:principal/ref a) (:principal/ref b)]}
    :responsibility-root nil :policy-root policy-root :authority-root authority-root
    :admission-status :admitted :result :independent}))

(defn reference-case
  "A complete, accepted-by-construction request for `evaluate-authority-transition`.

   Options: `:kind` (default `:appeal`), `:successor-principal` (default
   `\"adjudicator-l1\"`), `:successor-type` (default `:resolver`) and the
   `:policy-root` / `:authority-root` the assessments are bound to. Choosing
   the predecessor's or a party's principal for the successor yields a request
   the evaluator rejects as self-review; assessments are not built for a pair
   of identical principals."
  ([] (reference-case {}))
  ([{:keys [kind successor-principal successor-type policy-root authority-root]
     :or {kind :appeal successor-principal "adjudicator-l1" successor-type :resolver
          policy-root (root :policy) authority-root (root :authority)}}]
   (let [protocol (root :protocol)
         subject (root :subject)
         predecessor (adjudicator-identity/build-adjudicator-identity
                      {:adjudicator/type :resolver :adjudicator/principal "adjudicator-l0"
                       :protocol-instance/root protocol})
         successor (adjudicator-identity/build-adjudicator-identity
                    {:adjudicator/type successor-type :adjudicator/principal successor-principal
                     :protocol-instance/root protocol})
         predecessor-adjudication (root :predecessor-adjudication)
         successor-adjudication (root :successor-adjudication)
         decision (adjudication-transition/build-decision
                   {:decision/subject-root subject :decision/case-root (root :case)
                    :decision/adjudication-root predecessor-adjudication
                    :decision/adjudicator-root (:adjudicator/root predecessor)
                    :decision/outcome :release :decision/temporal-basis-root (root :time)})
         eligibility (adjudication-transition/build-eligibility
                      {:transition/type kind
                       :transition/predecessor-adjudication-root predecessor-adjudication
                       :transition/predecessor-decision-root (:decision/root decision)
                       :transition/state-root (root :state)
                       :transition/temporal-basis-root (root :time)
                       :transition/eligibility :eligible})
         selection-basis (adjudication-transition/build-selection-basis
                          {:transition/subject-root subject
                           :transition/predecessor-adjudication-root predecessor-adjudication
                           :transition/predecessor-decision-root (:decision/root decision)
                           :transition/eligibility-root (:transition/eligibility-root eligibility)
                           :transition/module-binding-root (root :module)
                           :transition/protocol-instance-root protocol
                           :transition/state-root (root :state)})
         selection-result (adjudication-transition/build-selection-result
                           {:transition/selection-basis-root (:transition/selection-basis-root selection-basis)
                            :transition/successor-adjudication-root successor-adjudication
                            :transition/successor-adjudicator-root (:adjudicator/root successor)
                            :transition/selection :selected})
         transition (adjudication-transition/build-authority-transition
                     {:transition/subject-root subject
                      :transition/predecessor-adjudication-root predecessor-adjudication
                      :transition/predecessor-decision-root (:decision/root decision)
                      :transition/predecessor-adjudicator-root (:adjudicator/root predecessor)
                      :transition/successor-adjudication-root successor-adjudication
                      :transition/successor-adjudicator-root (:adjudicator/root successor)
                      :transition/eligibility-root (:transition/eligibility-root eligibility)
                      :transition/selection-basis-root (:transition/selection-basis-root selection-basis)
                      :transition/selection-result-root (:transition/selection-result-root selection-result)
                      :transition/module-binding-root (root :module)
                      :transition/protocol-instance-root protocol})
         parties [(principal "buyer") (principal "seller")]
         infrastructure [(principal "sequencer-operator")]
         successor-ref (principal successor-principal)
         counterparties (concat [(principal "adjudicator-l0")] parties infrastructure)
         assessments (->> counterparties
                          (remove #(= (:principal/ref %) successor-principal))
                          (mapv #(admitted-assessment subject policy-root authority-root successor-ref %)))]
     {:kind kind
      :transition transition :decision decision :eligibility eligibility
      :selection-basis selection-basis :selection-result selection-result
      :predecessor predecessor :successor successor
      :parties parties :infrastructure infrastructure
      :relationships [] :relationships-complete? true :as-of nil
      :assessments assessments})))
