(ns resolver-sim.protocols.protocol
  "Tiered adapter interfaces for the Protocol Robustness Framework.

   Protocol implementations should implement SimulationAdapter (mandatory) and
   optionally EconomicModel or AnalysisModule depending on their
   intended simulation depth.

   The replay engine handles these by checking `satisfies?` at runtime.")

;; ---------------------------------------------------------------------------
;; 1. SimulationAdapter (Mandatory)
;;
;; Minimal set required for deterministic scenario replay, invariant checking,
;; and trace generation.
;; ---------------------------------------------------------------------------

(defprotocol SimulationAdapter
  "Essential interface for deterministic state-machine replay."

  (protocol-id [adapter]
    "Return a stable string identifier for this protocol (e.g. \"sew-v1\").")

  (init-world [adapter scenario]
    "Return an initial world-state map from the scenario.")

  (build-execution-context [adapter agents protocol-params]
    "Build a context map passed opaquely to dispatch-action.")

  (dispatch-action [adapter context world event]
    "Apply one event to the world state. Returns {:ok bool :world world' :error kw :extra {...}}.")

  (check-invariants-single [adapter world]
    "Single-world invariant checks. Returns {:ok? bool :violations map-or-nil}.")

  (check-invariants-transition [adapter world-before world-after]
    "Cross-world invariant checks. Returns {:ok? bool :violations map-or-nil}.")

  (world-snapshot [adapter world]
    "Create a lean, serializable map of the world state for trace output.")

  (available-actions [adapter world actor]
    "Return a seq of all valid action maps {:action str :params map} for the actor in the given world state.")

  (resolve-id-alias [adapter event id-alias-map]
    "Resolve entity aliases in the event. Returns {:ok bool :event event' :error kw}.")

  (created-id [adapter action extra]
    "Extract the ID of a newly created entity from an action's extra metadata.")

  (open-entities [adapter world]
    "Return a seq of entity IDs still open/unresolved at end of scenario.")

  (project-state [adapter world query]
    "Query the world state using a protocol-specific projection query."))

(defprotocol TransitionAssurance
  "Optional rooted, replayable transition assurance.

   Implementations must derive a deterministic basis from the supplied exact
   before/after states and event, then independently validate that supplied
   basis before reporting semantic assurance."
  (transition-basis [adapter world-before world-after event]
    "Return the deterministic transition basis artifact.")
  (check-transition-assurance [adapter world-before world-after event basis]
    "Return {:ok? bool :violations map-or-vector} after authenticating basis."))

;; ---------------------------------------------------------------------------
;; 1b. TemporalDeadlines (Optional)
;;
;; Generic deadline lookup for temporal rule enforcement.
;; Protocols that enforce time-based gates (evidence windows, appeal windows,
;; settlement timelocks) implement this to supply deadline timestamps.
;; The replay engine's built-in :deadline-enforcement temporal rule uses
;; this to reject actions that violate temporal boundaries.
;; ---------------------------------------------------------------------------

(defprotocol TemporalDeadlines
  "Optional interface for deadline-driven temporal rule enforcement."

  (deadline-for [model world deadline-kind subject context]
    "Return the deadline timestamp (integer) for deadline-kind and subject,
     or nil if no deadline applies (action allowed).
     deadline-kind is a keyword such as :evidence-submission, :settlement,
     or :appeal. subject is protocol-specific (e.g., a workflow-id).
     context is the opaque execution context from build-execution-context."))

;; ---------------------------------------------------------------------------
;; 2. EconomicModel (Optional)
;;
;; Required for economic simulations, adversarial metrics, and payoff analysis.
;; ---------------------------------------------------------------------------

(defprotocol EconomicModel
  "Interface for models supporting economic and adversarial metrics."

  (adversarial-event? [model event agent]
    "Return true if the event is an adversarial action.")

  (classify-event [model event result-kw error-kw]
    "Return a set of metric tags for the event.")

  (metric-vocabulary [model]
    "Return the set of protocol-specific metric keywords.")

  (accum-protocol-metrics [model metrics event-tags event accepted? attack? world-before world-after]
    "Update the metrics map with protocol-specific values.")

  (summarise-batch [model outcomes]
    "Compute summary statistics over a batch of trial outcomes.")

  (advisory [model world request-type context]
    "Protocol-specific analysis results (e.g. action suggestions, signals)."))

;; ---------------------------------------------------------------------------
;; 3. AnalysisModule (Optional)
;;
;; Required for theoretical validation, formal projections, and property testing.
;; ---------------------------------------------------------------------------

(defprotocol AnalysisModule
  "Interface for formal analysis, projections, and reference modeling."

  (compute-projection [module world]
    "Return [projection projection-hash] for differential testing.")

  (classify-transition [module action result-kw]
    "Return trace metadata for a completed transition.")

  (trace-projection [module result]
    "Return the terminal trace projection for a replay result.")

  (io-projection [module data target-type]
    "Protocol-specific I/O projection of data for external targets.

     Scope-1 cross-protocol contract note (optional):
     - target-type :funds-ledger-view is reserved for a read-only
       use-of-funds projection contract.
     - Adapters MAY implement it; when implemented, they should emit:

       {:as-of-block-time nat-int
        :by-token {token {:held nat-int
                          :released nat-int
                          :refunded nat-int
                          :withdrawn nat-int
                          :bond-posted nat-int
                          :bond-slashed nat-int}}
        :global {:claimable-total nat-int
                 :bond-locked-total nat-int
                 :bond-fees-total nat-int
                 :bond-distribution-total nat-int
                 :retained-slash-reserves nat-int}
        :conservation {:holds? boolean
                       :drift-total int
                       :drift-by-token {token int}
                       :violations vector}}

     - This target must be read-only and must not mutate world/session state.

     - For target-type :strategic-payoff-view, return either nil when the
       adapter cannot derive strategic payoffs, or a map with exactly
       {:projection/id qualified-keyword
        :projection/revision non-empty-string
        :basis keyword
        :entries [{:measure/id qualified-keyword
                   :unit qualified-keyword-or-non-empty-string
                   :agent/id qualified-keyword-or-non-empty-string
                   :strategy/id qualified-keyword-or-non-empty-string
                   :value finite-number} ...]}.
       Each entry is an adapter-derived payoff for one agent, strategy,
       measure and unit. The generic caller preserves missing projections and
       only sums entries when projection identity and entry coordinates match
       across every run.")

  (mechanism-property-validators [module]
    "Return validators for protocol-specific mechanism properties.")

  (equilibrium-concept-validators [module]
    "Return validators for protocol-specific equilibrium concepts.")

  (reference-model [module scenario]
    "Return results of an idealised reference implementation."))

;; ---------------------------------------------------------------------------
;; 4. BatchConflictModel (Optional)
;;
;; Used by deterministic same-timestamp batch replay to classify event-level
;; serialization/conflict domains.
;; ---------------------------------------------------------------------------

(defprotocol BatchConflictModel
  "Optional interface for deterministic batch conflict classification.
   Returns a set of structured tuples, e.g. #{[:workflow 1] [:resolver \"0xabc\"]}.
   Unknown or unsupported actions should map conservatively (for example,
   #{[:global :unknown]}), never to an empty set."

  (event-conflict-domains [model world event agent-index]
    "Return serialization/conflict domains touched by event in world.
     agent-index maps agent ID strings to agent maps — needed for actions
     (e.g. register-stake) where the resolver address is the performing
     actor, not a param key."))

;; ---------------------------------------------------------------------------
;; 5. ValidatorDescriptorCatalog (Optional)
;;
;; First-class game-theoretic validator descriptors.  A protocol that
;; supplies mechanism-property or equilibrium-concept validators via
;; AnalysisModule's mechanism-property-validators /
;; equilibrium-concept-validators MAY also implement this protocol to expose
;; the semantic descriptors for those validators (prf/game-theoretic-validator.v1).
;; Consumers check (satisfies? ValidatorDescriptorCatalog module) and compose
;; the descriptors into rooted registries; the executable maps remain the
;; runtime association, and descriptors are the committed identity.
;; ---------------------------------------------------------------------------

(defprotocol ValidatorDescriptorCatalog
  "Optional interface exposing first-class validator descriptors for a
   protocol's mechanism-property and equilibrium-concept validators."

  (validator-descriptors [module]
    "Return a vector of prf/game-theoretic-validator.v1 descriptor maps for
     the protocol's validators.  Unknown kinds are ignored by consumers."))

;; 6. InvariantCatalog (Optional)
;;
;; Declares the invariant identities an adapter can evaluate. Qualification
;; treats a declared identity with no evidence as :not-evaluated, and an
;; undeclared identity as :unknown. Neither qualifies. Adapters without this
;; capability are checked only against the ids the run reports as checked.
(defprotocol InvariantCatalog
  "Optional interface declaring the invariant ids an adapter can evaluate."
  (invariant-ids [adapter]
    "Return a set of keyword invariant ids this adapter can evaluate."))
