# PRF General Simulation V1
## Implementation Boundary, Financial Transition Foundation, Escrow, Canonical Cancellation and Application Composition

**Status:** Proposed implementation contract  
**Date:** 15 December 2026  
**Branch:** `integration-dev`  
**Reviewed revision:** `258f65e9c8fc37c3bfb9c8f1a1c5b22dbf0f84b7`  
**Suggested location:** `docs/specs/PRF_GENERAL_SIMULATION_V1.md`

## 1. Objective

Establish a general-purpose, deterministic application simulation and examination foundation following the extraction of Sew.

PRF shall support applications composed from reusable financial mechanisms, participant responsibilities, conditions, policies, relationships, consensus, assumptions and assurances.

The resulting applications must be executable, reproducible and independently examinable.

The initiative shall demonstrate that a new economic application can reuse existing PRF capabilities without implementing its own simulation engine, accounting system, evidence machinery or strategic examination framework.

Sew shall remain an application of the framework rather than the implicit semantic model of the framework.

## 2. Implementation principles

1. Reuse the existing simulator and adapter interfaces.
2. Preserve established semantic ownership and canonical identities.
3. Generalise existing implementations before introducing new abstractions.
4. Separate financial mechanics from application-specific decisions.
5. Separate economic effects from their authorisation and realisation.
6. Distinguish modeled, analytical, observed and authoritative evidence.
7. Support examination of unsuccessful and adversarial actions, not only valid progression.
8. Preserve deterministic replay and historical reproducibility.
9. Establish generality through executable reference applications.
10. Introduce no new infrastructure or dependencies without a demonstrated requirement.

The implementation shall favour ordinary immutable Clojure data, existing contracts and narrow adapters.

## 3. Existing implementation baseline

The initiative builds upon the following existing capabilities.

| Existing implementation | Required treatment |
|---|---|
| `protocols/protocol.clj` | Retain simulation interfaces |
| `scenario/runner.clj` | Retain scenario execution and qualification |
| `protocols/research_withdrawal.clj` | Reuse non-Sew reference application |
| `state.clj` | Retain protocol-neutral state inspection |
| `canonical_transition.clj` | Reuse transition commitment and fencing |
| `economics/effects.clj` | Reuse versioned economic effect contracts |
| `accounting/held_adjustment.clj` | Reuse held-capital adjustment semantics |
| `accounting/held_ledger_index.clj` | Reuse held-position indexing |
| `economics/staking.clj` | Retain staking kernel |
| `economics/staking_store.clj` | Reconcile reference execution semantics |
| `economics/appeal_bond.clj` | Retain appeal-bond kernel |
| `research/appeal_bond.clj` | Reuse research application adapter |
| Capital lifecycle package | Establish runtime reference integration |
| Pro-rata allocation package | Reuse allocation and verification |
| Canonical cancellation | Generalise integration boundaries |
| Manifest V1 | Reuse application definition and composition |
| Research ratification | Reuse policy-governed decisions |
| Execution checkpoints | Reuse recovery and comparison |
| Strategic examination | Reuse counterfactual and equilibrium machinery |

The agent shall refresh this inventory against the actual integration revision before implementation.

Relevant external repositories, dependencies and execution profiles must be pinned where used.

## 4. Semantic ownership

| Capability | Semantic owner |
|---|---|
| Simulated progression and event ordering | Simulation foundation |
| Action interpretation | Application or mechanism |
| Financial position and custody accounting | Economic foundation |
| Financial lifecycle | Relevant mechanism kernel |
| Conditions and condition evaluation | Existing condition owner |
| Application policies | Application |
| Participant responsibilities | Application and subject-decision machinery |
| Relationships | Existing relationship owners |
| Consensus | Applicable consensus mechanism |
| Consensus-policy | Application or governing authority |
| Cancellation | Canonical cancellation and domain profile |
| Settlement eligibility | Application and settlement policy |
| Economic effects | Economic effect contracts |
| Transition commitment | Canonical transition machinery |
| Assumptions and assurances | Existing assurance capabilities |
| Invariants | Financial, mechanism or application invariant owner |
| Stability and effectiveness conclusions | Examination and conclusion machinery |
| Actual custody and asset transfer | Authoritative execution adapter |
| Independent research acceptance | Research and ratification infrastructure |

The general simulator shall consume these capabilities without assuming ownership of all their semantics.

## 5. Scope

### 5.1 Essential simulation foundation

In scope:

- Deterministic state-machine progression.
- Explicit initial state and environment.
- Participants, actions and attempted actions.
- Time, deadlines and ordering.
- State transitions and economic effects.
- Financial position accounting.
- Mechanism composition.
- Canonical transition integration.
- Canonical cancellation.
- State inspection, evidence and replay.
- Checkpoint and recovery integration.
- Invariant evaluation.

### 5.2 Financial mechanisms

In scope:

- General financial state transitions.
- Money movement.
- Reservations and held capital.
- Obligations and entitlements.
- Escrow.
- Existing staking and appeal-bond kernels.
- Existing protected-capital lifecycle.
- Existing pro-rata allocation.
- Settlement and disposition.

### 5.3 Application composition

In scope:

- Manifest-defined applications.
- Participant roles and accepted responsibilities.
- Conditions.
- Relationships and relating actions.
- Economic and invariant policies.
- Consensus and consensus-policy.
- Application outcomes.
- Cancellation and settlement authorisation.
- Assumptions, assumption assembly and assurance.
- Applicable finality policies.

### 5.4 Examination

In scope:

- Financial and lifecycle invariants.
- Application-specific invariants.
- Invalid-challenge examination.
- Incentives and disincentives.
- Stability statements.
- Effectiveness and defectiveness.
- Assumption sensitivity.
- Adversarial advantage.
- Counterfactual progression.
- Bounded equilibrium examination.
- Comparative outcomes.
- Reproducible evidence packages.

## 6. Existing simulation interface

Retain the existing interfaces:

- `SimulationAdapter`
- `TransitionAssurance`
- `TemporalDeadlines`
- `EconomicModel`
- `AnalysisModule`
- `BatchConflictModel`
- `ValidatorDescriptorCatalog`

The general application reference shall execute through the existing `SimulationAdapter` contract, including initialization, action dispatch, state inspection, invariant evaluation and action discovery.

Do not introduce a parallel simulation interface or extension registry.

Application-specific action vocabulary, metrics, strategies, deadlines and outcome interpretations shall remain application-owned.

Generic simulation code must not require Sew-specific namespaces or infer semantics from Sew action names.

## 7. Financial transition foundation

### 7.1 Purpose

Establish the minimum reusable financial state-transition capability required to compose multiple economic mechanisms against a consistent modeled financial state.

The foundation shall build upon existing economic effects, held-position accounting, transaction ordering and canonical transition machinery.

### 7.2 Required financial distinctions

| Concept | Required meaning |
|---|---|
| Available capital | Capital available for permitted consumption |
| Reserved capacity | Capacity committed to an identified purpose |
| Held capital | Capital subject to an explicit restriction |
| Obligation | An amount or performance owed |
| Entitlement | Eligibility to receive an identified benefit |
| Funded claim | Entitlement backed by assigned capital |
| Unfunded claim | Entitlement without sufficient backing |
| Economic effect | Intended financial consequence |
| Realised movement | Applied movement within the declared execution basis |
| Disposition | Determination and application of committed capital's treatment |
| Settlement | Satisfaction of the applicable obligation or claim |
| Shortfall | Difference between eligible commitments and available backing |

These concepts must not be collapsed into a single balance or lifecycle status.

### 7.3 Required capabilities

The foundation shall support:

- Movement between financial positions.
- Reservation and release of available capacity.
- Holding and releasing capital.
- Partial and complete consumption of held capital.
- Establishment and discharge of obligations.
- Establishment and consumption of claims.
- Application of authorised economic effects.
- Consistent accounting across multiple mechanisms.
- Atomic application of dependent financial effects.
- Explicit external inflows, outflows, issuance and burning where applicable.

These are semantic requirements, not instructions to create new functions for every operation.

The implementation shall first identify existing equivalent functions and contracts.

### 7.4 Execution boundary

Reuse `canonical_transition.clj` and existing transaction-ordering capabilities where applicable.

Reconcile the staking store's existing execution semantics against the shared canonical transition foundation.

The system must distinguish:

1. Action request.
2. Action and condition evaluation.
3. Authority and outcome admission.
4. Derived state transition and economic effects.
5. Application against the current predecessor state.
6. Committed result and evidence.

A derived effect is not evidence that capital has moved.

A modeled custody result is not evidence of authoritative external custody.

### 7.5 Shared accounting requirements

Multiple mechanisms must be capable of operating against the same modeled financial positions without silently duplicating backing or maintaining incompatible balance projections.

Where shared collateral or fractional backing is explicitly permitted, the simulator shall expose outstanding exposure and shortfalls rather than prohibit the application by default.

No mechanism may silently assign the same exclusively committed capital to another obligation.

## 8. Escrow kernel

### 8.1 Objective

Extract a minimal application-independent escrow capability from relevant Sew semantics and existing financial foundations.

The kernel shall not depend on Sew dispute resolution.

### 8.2 In scope

- Escrow identity.
- Immutable or explicitly versioned economic terms.
- Funding and custody basis.
- Payer, funder and beneficiary references.
- Held-capital restrictions.
- Partial and complete release.
- Partial and complete refund.
- Split settlement.
- Policy-authorised cancellation.
- Expiry where applicable.
- Remaining committed amount.
- Settlement and disposition evidence.

### 8.3 Application-owned semantics

The escrow kernel shall not own:

- Dispute eligibility.
- Resolver selection.
- Appeal procedures.
- Merchant fulfilment criteria.
- Research acceptance criteria.
- Consensus requirements.
- Product-specific fees.
- Yield policy.
- Selection of applicable settlement authority.

Applications supply these through existing policy, outcome and admission boundaries.

### 8.4 Compatibility

Identify and reuse relevant Sew lifecycle behaviour.

Preserve historical Sew identities, projections and evidence.

Where behavioural equivalence is established, demonstrate it through retained compatibility vectors.

Do not claim Sew migration unless an actual Sew execution path consumes the shared kernel.

The initial non-Sew reference application shall be a stablecoin prepayment.

## 9. Staking, appeal bonds and protected capital

Retain the existing mechanisms and their distinct meanings.

Staking backs an accepted continuing responsibility.

An appeal bond backs a specific challenge or appeal.

Escrow commits capital towards an application-defined conditional settlement.

Protected capital establishes controlled funding, activation, entitlement and withdrawal progression.

These mechanisms must share appropriate financial primitives without being collapsed into a single universal lifecycle.

The initial implementation shall demonstrate:

- Existing staking transitions through a general simulation application.
- Existing appeal-bond transitions against shared modeled accounting.
- Protected-capital lifecycle integration in one reference path.
- Reuse of existing pro-rata allocation.

Do not redesign these kernels where adapter integration is sufficient.

## 10. Canonical cancellation

### 10.1 Objective

Establish cancellation as an application-independent simulation capability while preserving existing canonical cancellation semantics.

### 10.2 Existing boundaries

Reuse:

- `cancellation/operation.clj`
- `cancellation/statement_boundary.clj`
- `cancellation/transition_join.clj`
- `canonical_transition.clj`
- `allocation/certified_cancellation.clj`
- Existing cancellation observation and benchmark machinery.

Reconcile the Sew-specific schemas in `cancellation/semantic.clj` and `cancellation/party_command.clj` against the general cancellation boundary.

Sew-specific policy and authority semantics shall remain application-owned.

### 10.3 Required applicability

Cancellation shall be examinable for:

- Escrow commitments.
- Stablecoin prepayments.
- Reserved capacity.
- Pending allocations.
- Pre-activation capital funding.
- Pending researcher commitments.
- Pending settlement instructions.

Each application determines whether its subject is cancellable.

### 10.4 Required distinctions

The simulator must distinguish cancellation request, evaluation, approval, rejection, unresolved decision, authorised transition and committed cancellation.

Cancellation must remain distinct from expiry, refund, reversal and compensating action.

A cancellation request may succeed at one stage and fail at a later stage.

For example, consensus may authorise cancellation, but a competing settlement may already have consumed the relevant commitment.

### 10.5 Canonical compatibility

Do not silently modify existing cancellation root semantics.

Where a broader semantic contract is required, introduce an explicitly versioned extension with documented compatibility.

The existing allocation cancellation reference shall be retained as an independent demonstration of non-Sew cancellation.

## 11. Application composition

### 11.1 Objective

Enable applications to compose existing financial and decision capabilities using Manifest V1 and established use-case application contracts.

A manifest declaration shall not be treated as evidence that its referenced capability has executed.

### 11.2 Required application definition

An executable application shall identify, where applicable:

- Application identity and version.
- Participants and responsibilities.
- Assets and starting financial positions.
- Financial mechanisms.
- Available actions and interactions.
- Conditions.
- Economic policies.
- Invariant policies.
- Relationships.
- Consensus policies.
- Assumptions and assurances.
- Outcome definitions.
- Cancellation and settlement policies.
- Examination objectives.

### 11.3 Execution

The resolved application shall execute through the existing simulation adapter and scenario machinery.

Manifest-resolved capabilities must be connected to actual executable operations and evidence.

Unsupported or unresolved capabilities must be reported explicitly.

Do not introduce a new universal policy language, state-machine DSL or manifest format.

### 11.4 Capability status

Distinguish:

| Status | Meaning |
|---|---|
| Defined | Semantic definition exists |
| Implemented | Executable implementation exists |
| Composed | Included in the resolved application |
| Exercised | Actual execution invoked the capability |
| Examined | Applicable checks evaluated |
| Qualified | Declared qualification requirements satisfied |
| Independently accepted | Separate acceptance requirements satisfied |

These statuses shall be derived from the applicable existing evidence rather than inferred from configuration presence.

## 12. Conditions, assumptions and assurance

Conditions shall be available for evaluating permitted actions, lifecycle progression, cancellation and settlement.

Assumptions shall establish the declared scope within which examination conclusions apply.

Assurance shall retain its existing evidence and verification semantics.

The implementation shall reconcile the exact existing owners of condition evaluation, assumption assembly and assurance before extending them.

The general simulator must support:

- Evaluating conditions against a specified state.
- Assembling assumptions from composed mechanisms.
- Identifying incompatible or unsatisfied assumptions.
- Applying controlled assumption changes.
- Examining the resulting effect on application behaviour.
- Binding conclusions to the assumptions and evidence supporting them.

Unknown conditions must not silently evaluate as satisfied.

Unsupported assurance must not be interpreted as established assurance.

Example assumptions include asset valuation, available liquidity, participant independence, availability of eligible decision-makers and execution availability.

Actual external assurance is outside the modeled simulation boundary.

## 13. Consensus and consensus-policy

Consensus shall be an optional, composable application capability.

Relevant existing foundations include research ratification, subject decisions, signed decision artifacts, review certificates and certified allocation cancellation.

Coordinate with the existing consensus-profile work under PRO-243.

Consensus may relate to:

- Settlement eligibility.
- Cancellation acceptance.
- Finding validity.
- Challenge validity.
- Responsibility fulfilment.
- Slashing.
- Acceptance of an allocation.
- Establishment of an outcome.

The simulator shall distinguish consensus, authority, admission, execution and finality.

A valid consensus determination does not independently establish that the corresponding financial transition can execute.

The reference application must examine acceptance, rejection and unresolved consensus, including insufficient eligible participation and competing outcomes.

No new universal consensus engine is required for V1.

## 14. Relationships and relating actions

Applications shall be capable of consuming established relationship semantics and recording evidenced relationships between actions, participants, responsibilities, conditions, effects and outcomes.

The initial scope includes relationships that express:

- Dependency.
- Authorisation.
- Satisfaction.
- Conflict.
- Contribution.
- Challenge.
- Cancellation.
- Compensation.
- Incentivisation.
- Disincentivisation.
- Evidence support and contradiction.

These are illustrative semantic categories, not new canonical identifiers.

Reconcile existing related-claim, research interaction, composition and transition-lineage capabilities.

Do not establish a second authoritative relationship model.

A recorded relationship must remain distinguishable from an independently established causal relationship.

Relationship examination should enable the identification of indirect economic consequences spanning multiple mechanisms.

## 15. Invariant policies

The simulator shall support financial, mechanism, composition and application-specific invariant policies.

| ID | Minimum invariant requirement |
|---|---|
| GS-I01 | Conservation within each asset and declared boundary |
| GS-I02 | Non-negative available and held capital |
| GS-I03 | No duplicate or excessive consumption |
| GS-I04 | Consistency of assigned backing |
| GS-I05 | Asset and position identity consistency |
| GS-I06 | Applicable authority and policy binding |
| GS-I07 | Atomic dependent economic effects |
| GS-I08 | Rejected actions preserve protected state |
| GS-I09 | Terminal disposition consistency |
| GS-I10 | Accounting, effects and outstanding liabilities reconcile |
| GS-I11 | Idempotent operation application |
| GS-I12 | Deterministic reconstruction |
| GS-I13 | Conflicting terminal transitions cannot both consume the same commitment |
| GS-I14 | Application-wide composition preserves declared invariants |

Map these requirements onto existing invariant definitions wherever possible.

Do not introduce new canonical invariant identities merely to reproduce this requirements table.

Invariants must be evaluated at applicable progression points, not only at terminal state.

## 16. Invalid-challenge invariant

A reusable application-specific invariant shall examine whether an invalid challenge receives a reward reserved for valid challenges.

The application determines challenge validity through its applicable decision and admission machinery.

The examination must distinguish:

- Valid challenge.
- Invalid challenge.
- Inconclusive challenge.
- Unauthorised challenge.
- Bond disposition.
- Reward eligibility.
- Reward obligation.
- Actual modeled reward payment.
- Indirect economic or strategic benefit.

An invalid challenge must not create or receive a valid-challenge reward.

A pending or inconclusive challenge must not silently be classified as valid or invalid.

Any applicable bond forfeiture remains policy-defined.

The simulator shall separately examine whether an invalid challenge can produce a net advantage through delay, manipulation, external positions or related actions.

An invalid challenge receiving no direct reward does not establish incentive compatibility.

## 17. Stability statements and incentive examination

Reuse the existing payoff, incentive, theory, equilibrium and counterfactual examination machinery.

The initiative shall support scope-bound examination of:

| Dimension | Examination objective |
|---|---|
| Financial stability | Conservation, liquidity and backing |
| Lifecycle stability | Valid and consistent progression |
| Incentive stability | Economic consequences of intended behaviour |
| Strategic stability | Advantage available through deviations |
| Consensus stability | Consistency of accepted decisions |
| Settlement stability | Exclusivity and applicable finality |
| Logical identity stability | Consistency of subject, meaning and scope |
| Assurance stability | Continued applicability of supporting assumptions |
| Composition stability | Preservation of properties across mechanisms |

Stability statements shall identify the subject, applicable policies, assumptions, method, examination scope, observed results and limitations.

They must distinguish demonstrated invariants, bounded strategic findings, analytical projections and inconclusive examinations.

Do not claim equilibrium from a single successful execution.

The existing source-stability checker is not a substitute for economic or strategic stability examination.

## 18. SIM-R incorporation

All existing SIM-R requirements remain applicable. This contract supplements them; it does not replace their original acceptance criteria.

| Existing requirement | Linear issue | General Simulation V1 application |
|---|---|---|
| SIM-R01 — Fail-closed qualification | PRO-268 | Mandatory strict qualification |
| SIM-R02 — Application independence | PRO-269 | General applications execute without Sew semantics |
| SIM-R03 — Outcome evaluation | PRO-270 | Reuse outcome policies and typed determinations |
| SIM-R04 — Evidence classification | PRO-271 | Bind execution scope and distinguish evidence classes |
| SIM-R05 — Negative actions and ordering | PRO-272 | Cancellation races, invalid actions and cross-mechanism conflicts |
| SIM-R06 — Observed coverage | PRO-273 | Execution-derived mechanism and concept coverage |
| SIM-R07 — Implementation parity | PRO-274 | Pinned Sew and PRF lifecycle compatibility |
| SIM-R08 — Application-independent reference | PRO-275 | Retain existing reference and qualify prepayment |
| SIM-R09 — Baseline identity | PRO-276 | Explicit fixed and changed variables |
| SIM-R10 — Comparison semantics | PRO-277 | Exact, status-aware comparisons |
| SIM-R11 — Material divergence | PRO-278 | Participant-level and composition-level differences |
| SIM-R12 — Research presentation | PRO-279 | Existing CLI, reports and Simulation Observatory |
| SIM-R13 — Reproducible packages | PRO-280 | Retained baseline/candidate evidence |

### 18.1 Qualification semantics

Preserve strict separation between:

- Execution completion.
- Expected rejection.
- Observed invariant result.
- Scenario qualification.
- Hypothesis outcome.
- Independent research acceptance.

A negative control passes its scenario qualification only when it detects the intended defect.

It must not present the defective mechanism as satisfying the violated invariant.

Missing, unknown, ambiguous or inconclusive required checks must prevent qualification.

### 18.2 Negative action exploration

Use existing seeded generation and explicit negative fixtures.

Do not generate only actions that the application already declares valid.

Include unauthorised actions, malformed requests, boundary mutations, conflicting commitments, duplicate operations, same-time ordering variations and interruption/recovery.

Preserve seeds, budgets and minimal reproductions.

### 18.3 Coverage

Report declared coverage separately from observed execution.

Record attempted actions, applied transitions, rejected actions, reached states, evaluated invariants, outcomes and unexercised requirements.

An invariant must not count as meaningfully exercised merely because it was declared.

### 18.4 Evidence and comparison

Reuse existing execution descriptors, benchmark manifests and verified run packages.

Bind exact model and adapter revisions, scenario inputs, initial-state basis, applicable policy roots, flags, evidence class, seed schedule and required checks.

Comparison shall preserve exact numeric values, units, missing values and scope compatibility.

Intentional differences between mechanisms shall not be treated as execution errors.

### 18.5 Existing SIM-R work

SIM-R01–04 and SIM-R08–10 are currently marked Done in Linear. Reuse their implementations and rerun relevant regression checks.

SIM-R05–07 and SIM-R11–13 remain existing follow-up tasks.

General Simulation V1 shall contribute reference fixtures and integration requirements to these tasks rather than create duplicate work packages.

Their broader completion is not a prerequisite for starting GS-01 or GS-02. Outstanding applicable acceptance requirements must nevertheless remain visible at the final qualification gate.

## 19. Reference applications

### GS-REF01 — Stablecoin prepayment

A customer commits capital against a merchant fulfilment obligation.

Demonstrate funding, conditions, partial release, full settlement, cancellation, refunds and competing settlement/cancellation attempts.

Include a consensus-authorised settlement or cancellation variant and a non-consensus variant.

### GS-REF02 — Protected withdrawals

Reuse the existing protected withdrawal application and EAS-08 evidence corpus.

Demonstrate allocation, restricted capital, entitlements, withdrawal progression, shortfall and recovery.

Establish the applicable capital lifecycle integration without replacing the existing qualified reference.

### GS-REF03 — Researcher bounty

Compose prefunded escrow, accepted researcher responsibilities, fulfilment conditions, assurance, acceptance and settlement.

Demonstrate that a reward obligation and its funding are independently examinable.

### GS-REF04 — Researcher finding challenge

Reuse the existing research and appeal-bond application.

Demonstrate valid, invalid and inconclusive challenges, bond disposition, reward eligibility, direct and indirect incentives, and stability examination.

Reuse EAS-09–12 strategic and comparative work where applicable.

### GS-REF05 — Sew compatibility

Retain a representative Sew regression path covering escrow, staking, appeal bonds and cancellation.

Establish compatibility evidence for extracted semantics.

Do not require complete Sew migration to qualify the general simulation foundation.

## 20. Minimum executable examination matrix

| ID | Examination | Expected result |
|---|---|---|
| GS-E01 | Shared financial movement | Exact conservation |
| GS-E02 | Insufficient available capital | Rejected without protected-state mutation |
| GS-E03 | Competing exclusive commitments | Second commitment rejected |
| GS-E04 | Explicit permitted under-backing | Shortfall correctly reported |
| GS-E05 | Multi-effect transition failure | No partial economic commitment |
| GS-E06 | Duplicate operation | No duplicate effect |
| GS-E07 | Escrow funding and release | Correct beneficiary movement |
| GS-E08 | Partial release and refund | Remaining custody reconciles |
| GS-E09 | Unauthorised settlement | Rejected |
| GS-E10 | Permitted cancellation | Commitment released and effects recorded |
| GS-E11 | Forbidden cancellation | No cancellation effect |
| GS-E12 | Unresolved cancellation decision | Remains unresolved |
| GS-E13 | Cancellation versus settlement | Only the permitted committed outcome |
| GS-E14 | Stale cancellation request | Rejected or safely re-evaluated |
| GS-E15 | Staking and escrow composition | Shared backing remains consistent |
| GS-E16 | Appeal bond and reward composition | Disposition and reward remain distinct |
| GS-E17 | Invalid-challenge reward | Invariant detects injected prohibited reward |
| GS-E18 | Indirect challenge advantage | Strategic defect identified despite forfeiture |
| GS-E19 | Assumption invalidated | Affected conclusion becomes conditional or unavailable |
| GS-E20 | Consensus accepted but execution unavailable | No false settlement claim |
| GS-E21 | Manifest capability declared but not executed | Coverage gap reported |
| GS-E22 | Checkpoint recovery | Recovered progression matches applicable baseline |
| GS-E23 | Counterfactual progression | Comparable divergence and participant outcomes |
| GS-E24 | Tampered evidence | Verification fails |
| GS-E25 | Fresh-process replay | Reproducible semantic results |
| GS-E26 | Sew compatibility | Preserved mapped behaviour or explicit blocker |

Use existing fixtures and parameterized variants wherever possible.

This matrix defines required examinations, not twenty-six independently implemented scenario systems.

## 21. Checkpoint, recovery and progression

Reuse the recently extended checkpoint and recovery machinery.

The application must be capable of restoring the relevant execution basis, including outstanding reservations, held capital, obligations, consumed claims, unresolved decisions, applicable policies and pending actions.

Recovery must not create duplicate economic effects or permit stale authorisations to execute.

Counterfactual branches must retain their common starting basis while distinguishing changed actions, policies and assumptions.

The existing execution-checkpoint and strategic examination contracts remain authoritative.

## 22. Researcher-facing experience

Reuse the existing PRF CLI, workspace, Clerk notebooks and Simulation Observatory work under SIM-R12.

The reference experience shall allow a researcher to:

1. Select an application and examination.
2. Inspect the manifest, mechanisms and policies.
3. Run deterministic progression.
4. Inspect financial positions and relationships.
5. Examine successful and rejected actions.
6. Compare a baseline and alternative.
7. Inspect invariant and stability findings.
8. Access the underlying evidence and replay inputs.

Presentation shall consume existing execution and examination artifacts.

No notebook or frontend shall independently calculate a competing authoritative outcome.

## 23. Implementation work packages

### GS-01 — Financial transition foundation and shared accounting

**Priority:** P0  
**Dependencies:** Existing SIM-R01–04 and SIM-R08 foundations

Deliverables:

- Refresh semantic-owner and dependency inventory.
- Reconcile economic effects, held accounting, canonical transitions and staking execution.
- Establish the minimum shared financial state and effect application boundary.
- Integrate existing staking and appeal-bond behaviour where practical.
- Demonstrate competing commitments, atomic effects, idempotency and conservation.
- Provide one minimal protected-capital compatibility fixture (see Section 29).

Acceptance:

A deterministic non-Sew application executes shared financial operations through existing simulation machinery, preserves financial invariants and detects an injected cross-mechanism accounting defect.

### GS-02 — Escrow and canonical cancellation

**Priority:** P0  
**Dependencies:** GS-01

Deliverables:

- Extract minimal reusable escrow semantics.
- Reconcile Sew-specific cancellation policy and authority boundaries.
- Connect escrow to canonical cancellation and shared economic effects.
- Implement the stablecoin prepayment reference.
- Exercise cancellation, refund, settlement and competing transitions.
- Retain representative Sew compatibility vectors.

Acceptance:

A non-Sew prepayment application executes funding, partial settlement, refund and canonical cancellation without an independent escrow accounting system.

### GS-03 — Manifest-driven application composition

**Priority:** P0/P1  
**Dependencies:** GS-01; GS-02 for escrow-dependent references

Deliverables:

- Compose mechanisms through existing manifest and use-case contracts.
- Reconcile executable conditions, relationships, assumptions and assurance.
- Integrate applicable consensus-policy and outcome admission.
- Bind invariant policies to executed checks.
- Demonstrate the researcher bounty and protected withdrawal references.

Acceptance:

A manifest-resolved application executes multiple financial and decision capabilities, with evidence identifying the actual invoked mechanisms, policies and evaluated conditions.

### GS-04 — General strategic examination and qualification

**Priority:** P1  
**Dependencies:** GS-01–03; applicable SIM-R follow-up capabilities

Deliverables:

- Extend existing invalid-challenge and researcher incentive examinations.
- Examine stability, indirect incentives and cross-mechanism defects.
- Exercise checkpoint recovery and counterfactual progression.
- Produce pinned baseline/candidate comparisons.
- Supply observed coverage and evidence to SIM-R06 and SIM-R11–13.
- Produce the final qualification and compatibility report.

Acceptance:

The existing simulation and examination infrastructure detects a reproducible composition-level defect, explains its participant-level consequences, records the applicable assumptions and supports independent replay.

## 24. Hard minimum acceptance gate

General Simulation V1 shall not be considered complete merely because individual kernels compile or pass isolated unit tests.

The minimum gate requires:

- One non-Sew escrow application executed through the existing normal scenario entry point.
- Shared modeled financial state used by multiple financial mechanisms.
- Canonical cancellation exercised against actual application state.
- Conditions and applicable consensus decisions connected to financial progression.
- At least one executable application-level invariant policy.
- One invalid-challenge negative control.
- One cross-mechanism accounting or strategic counterexample.
- Checkpoint/replay reproducibility.
- Exact execution scope and evidence classification.
- Existing SIM-R strict qualification semantics preserved.
- Observed execution coverage available.
- Retained verification evidence and documented reproduction commands.
- Explicit Sew compatibility results and limitations.

Where an applicable requirement remains unqualified, the completion report must identify it. It must not silently promote partial implementation to full qualification.

## 25. Explicit exclusions

Out of scope:

- Replacement simulation engine.
- Replacement simulation adapter interface.
- New general-purpose policy language.
- New state-machine DSL.
- New canonical transition system.
- Replacement canonical cancellation system.
- Universal consensus engine.
- Universal relationship engine.
- New assumption or assurance framework.
- New evidence or artifact registry.
- New manifest system.
- New parallel execution scheduler.
- Production custody and live financial execution.
- Actual researcher independence verification.
- Production consensus infrastructure.
- New Solidity kernel implementations.
- Complete lending, AMM or derivatives implementations.
- Broad repository restructuring.
- Universal game-theoretic solver.

Any proposed addition must identify the concrete missing capability and demonstrate why the existing implementation cannot be reused.

## 26. Required delivery artifacts

Deliver:

- Updated implementation and reuse inventory.
- Minimal source changes and integration adapters.
- Executable reference applications.
- Reused and new examination fixtures.
- Observed coverage and qualification results.
- Baseline/candidate comparison packages.
- Canonical compatibility evidence.
- Exact execution and reproduction commands.
- Updated documentation and relevant SIM-R acceptance records.
- Explicit implementation, evidence and qualification limitations.

The final report shall distinguish implementation existence, execution integration, examination coverage, local qualification and independent acceptance.

## 27. Normative implementation references

- [Current integration-dev baseline](https://github.com/protocol-robustness/protocol-robustness-framework/commit/258f65e9c8fc37c3bfb9c8f1a1c5b22dbf0f84b7)
- [EAS and SIM-R acceptance reconciliation](https://github.com/protocol-robustness/protocol-robustness-framework/blob/258f65e9c8fc37c3bfb9c8f1a1c5b22dbf0f84b7/docs/specs/PRF_EAS_ACCEPTANCE_RECONCILIATION_V1.md)
- SIM-R01–13, Linear PRO-268–280
- EAS-01–12 and existing withdrawal/researcher incentive reference applications
- Existing Manifest V1, application outcomes, staking, appeal-bond, canonical cancellation and execution checkpoint contracts

## 28. Definition of success

PRF can define an application, compose existing capabilities, execute financial and non-financial interactions, examine the resulting behaviour and produce reproducible evidence without depending on Sew-specific semantics.

The generality of the framework is demonstrated through actual application composition, not the number of abstractions or kernels introduced.

## 29. Amendment — Protected Pro-Rata Protocol Readiness

General Simulation V1 shall accommodate the subsequent simulation of the protected pro-rata protocol without implementing that complete application within GS-01–04.

The financial transition and application composition foundations shall preserve the following distinctions and capabilities:

- Economic ownership independent of physical custody.
- Independently identifiable contributions, capital slices, restrictions and commitments.
- Available-credit movement independent of existing committed slices.
- Economic authorisation independent of execution identity.
- Atomic transitions spanning multiple financial positions and liabilities.
- Application-defined irreversible economic cutpoints.
- Economic allocation identity independent of executable entitlement identity.
- Cancellation consequences that may restore available credit without immediate external transfer.
- Distinct calculation, verification, admission, authorisation and execution stages.
- Explicitly versioned policy profiles, including commitment-bound and mutable configuration semantics.
- Examination of both financial safety and bounded liveness.
- Examination of unavailable operators, governance authorities, verifiers and other external dependencies.
- Checkpoint and recovery coverage of outstanding commitments, consumed authorisations and established entitlements.

GS-01 shall include one minimal protected-capital compatibility fixture using existing capital lifecycle semantics where applicable.

The fixture shall demonstrate independently owned capital contributions, partial commitments, movement of uncommitted capital, mutually exclusive activation and terminal recovery, and reconciled financial outcomes.

Preserve the semantic ownership of `prf-capital-lifecycle`, `prf-pro-rata-allocation`, settlement and execution adapters. Do not introduce a competing authoritative lifecycle, allocation or entitlement implementation.

The full protected pro-rata protocol simulation, depositor-consent semantics, bucket projection, proof-specific integration and deployment conformance remain subsequent work.

Candidate protocol profiles must be explicitly identified as candidate. General Simulation V1 shall not establish semantic adoption or production qualification.

The amendment shall reuse existing GS-01–04 and SIM-R01–13 work packages. No separate foundation programme is required.

## 30. Amendment — Simplest simulation entry point

This amendment records the minimum executable path that §6 requires and the work packages assume. It adds no interface. It follows §6: an application executes through the existing `SimulationAdapter`, with no parallel simulation interface and no extension registry.

Status: implemented and exercised. Not independently qualified.

### 30.1 Entry point

`resolver-sim.scenario.simulate/simulate` takes an adapter instance, a scenario and optional replay options, and runs `contract-model.replay/replay-events`. The result reports two facts that are never collapsed.

| Field | Meaning | Values |
|---|---|---|
| `:execution` | What happened when the events ran | `:status` `:completed`, `:halted` (a halt reason other than an expected-error mismatch) or `:error` (the adapter or replay threw); plus `:outcome`, `:halt-reason`, `:events-processed`, `:events-total`, `:rejected` |
| `:qualification` | Whether the run may be used as evidence for the declared checks | `:status` `:qualified`, `:not-qualified` or `:not-evaluated`; plus `:reasons`, per-check `:checks`, and the replay's own `:replay-qualification` |

A completed execution is not qualification. The replay kernel's aggregate verdict is retained as `:replay-qualification` for transparency and is not the answer: a run with no declared check can report an aggregate pass.

### 30.2 Declared checks

A run is accountable for the invariants the scenario requires under `[:expectations :invariants]` plus every id the adapter declares through the optional `InvariantCatalog`. Qualification is:

- `:not-evaluated` with reason `:no-checks-declared` when neither declares any check. A completed run with nothing to check proves nothing.
- `:qualified` only when the replay's own qualification holds and every declared check has positive evidence (`:passed`).
- `:not-qualified` otherwise. A declared check with no evidence is `:not-evaluated`, an undeclared one is `:unknown`, and a failed one is `:failed`. All fail closed.
- `:not-evaluated` with reason `:execution-error` when execution threw.

A halted run has no final world. It reports `:last-valid-state` (the state before the halting step) and never `:final-state`. A halted run never qualifies, whatever its checks report; it carries the reason `:execution-halted`. (Corrected 2026-12-19: an earlier version let a halted run with passing checks qualify.)

### 30.3 Strictness

The entry point adds no way to relax the replay kernel. Expected errors are enforced and invariant statuses fail closed. Replay options that disable checking (`:flags`) make the run exploratory, which never qualifies and is reported with its reason (for example `:invariant-checking-disabled`).

### 30.4 Reference applications

| Adapter | Declared invariants | Purpose |
|---|---|---|
| `protocols/counter.clj` (`counter-v1`) | `:counter-non-negative` | Smallest meaningful adapter: dispatch, rejection, invariant evidence, action discovery, projection |
| `protocols/transfer.clj` (`transfer-v1`) | `:conservation`, `:non-negative-balances` | Transfer with exact conservation. `credit-without-debit` is a negative control that breaks conservation to show the run halts and qualification names the failed check |

Neither adapter is registered in the core protocol registry. They are reference applications passed to `simulate` directly, in the manner of `protocols/dummy.clj`. Tests: `scenario/simulate_test.clj`. They assert the specific rejection error or failed check for each negative case, and a mutation that disables the conservation check fails the corruption test.

### 30.5 Not covered

- No manifest or CLI entry. `PRF_MANIFEST_V1.md` shows `prf simulate --manifest`, which this does not implement. The wrapper takes an in-process adapter.
- No strategic examination, counterfactual or equilibrium analysis (GS-04).
- No shared financial state or commit path (GS-01). The transfer adapter keeps its own balances and is not a financial transition kernel.
- No checkpoint or recovery use.
- No theory evaluation. The wrapper uses replay directly, not `scenario.runner/run-scenario`, so `:theory` blocks and golden checks are not evaluated.
