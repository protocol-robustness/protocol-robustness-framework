PRF Execution Foundation V1 — Strategic Checkpoints and Recovery

Document status: The opening sections record design rationale. The section titled “Checkpoint, Recovery and Progression Amendment” is the target implementation contract; its requirements remain open until demonstrated by its acceptance criteria.

1. Existing PRF capabilities to reuse
I checked the newer integration-dev revision 1b78c9a1.

There is already considerable machinery supporting this.
Existing capability	Relationship to checkpoints
Subgame counterfactual analysis	Explore alternative continuations from a decision point
Equilibrium evaluation	Evaluate mechanism properties and equilibrium claims
Incentive deviation domain	Identify baseline strategies, participants and deviations
Incentive model	Establish applicable economic incentives
Stochastic equilibrium	Examine population behaviour and repeated-game incentives
Strategic property results	Report bounded deviation resistance and counterexamples
Subgame-perfect equilibrium regression fixtures	Existing qualification basis
Subgame counterfactual notebook workbench	Existing presentation foundation

The important opportunity is connecting these capabilities explicitly to checkpoint-bound execution and progression.
2. Checkpoints as strategic examination boundaries
A checkpoint should enable researchers to ask:
Given everything that has happened up to this point, what advantage can a participant obtain by behaving differently?

Illustrative counterfactual examination from an identical checkpoint.
Plain-text equivalent:
Checkpoint C0
  -> Honest strategy: utility 100
  -> Adversarial strategy A: utility 140
  -> Adversarial strategy B: utility 70

Maximum observed adversarial advantage: 40
Profitable unilateral deviation found.
Candidate equilibrium falsified under the model.


This is particularly valuable because all three continuations can execute in parallel.
3. Adversarial advantage
For participant \(i\), starting from checkpoint \(C\):
\[
A_i(C,d)=U_i(C,d)-U_i(C,b)
\]

Where:
Term	Meaning
\(C\)	Common starting checkpoint
\(d\)	Alternative or deviating strategy
\(b\)	Declared baseline strategy
\(U_i\)	Participant's applicable utility
\(A_i\)	Advantage obtained through deviation

Utility should account for applicable rewards, costs, penalties, opportunity costs, risks and future consequences.

For stochastic scenarios, compare expected utility under the declared probability model rather than a single favourable outcome.
Interactive example — challenging a research finding
Illustrative appeal-bond incentive modelReward for successful challenge

200 USDC



Bond forfeited on unsuccessful challenge

100 USDC



Probability of successful challenge

20%



Cost of submitting challenge

10 USDC




Expected advantage over not challenging-50.00 USDC
Challenging is economically unattractive under these assumptions.
Break-even success probability: 36.7%
At the default values, the expected advantage is −50 USDC. The break-even probability of success is approximately 36.7%.

The model assumes the bond is returned on success, forfeited on failure and that not challenging has zero incremental utility.

This illustrates the type of examination PRF should support at a strategic checkpoint. It is not a complete model of researcher behaviour or challenge equilibrium.
4. Equilibrium from checkpoints
Checkpoints are particularly relevant to subgame-perfect equilibrium (SPE).

A mechanism might appear incentive-compatible at its initial state but create profitable deviations later in its progression.
Equilibrium or property	Checkpoint application
Nash equilibrium	Examine unilateral deviations from a candidate strategy profile
Subgame-perfect equilibrium	Examine equilibrium across every applicable subgame, including off-path states
Bayesian Nash equilibrium	Examine deviations under private information and participant beliefs
Dominant-strategy incentive compatibility	Examine whether the intended strategy remains optimal across other participants' strategies
Coalition resistance	Examine coordinated deviations
Repeated-game equilibrium	Examine future rewards, reputation and credible punishments
Individual rationality	Examine whether participation is preferable to non-participation
Evolutionary stability	Examine whether alternative strategies can invade a participant population
Bounded regret	Measure the maximum observed benefit of changing strategy

A checkpoint is not automatically a valid subgame. In games with imperfect information, the applicable information sets must be respected.
Equilibrium across progression
Illustrative progression: a mechanism may be vulnerable at an intermediate state even when its initial incentives appear sound.
This matters considerably for partial-fill withdrawals, research incentives, staking, appeal bonds and distributed execution.
5. What adversarial advantages should be examined?
Adversarial advantage is broader than immediate financial profit.
Advantage	Example
Financial	Extracting more capital than entitled
Temporal	Obtaining earlier access to funds
Ordering	Benefiting from withdrawal or execution order
Informational	Exploiting knowledge unavailable to other participants
Optionality	Choosing whether to commit after observing an outcome
Computational	Avoiding costs while claiming execution rewards
Strategic	Manipulating another participant's future choices
Governance	Increasing influence over acceptance decisions
Reputational	Damaging a competing researcher
Availability	Withholding required evidence
Recovery	Exploiting retry or checkpoint restoration semantics
Settlement	Receiving duplicate payments
Coalition	Coordinating strategies across participants
External	Benefiting from economic positions outside PRF

Not all advantages are necessarily violations. The applicable policy determines which advantages are legitimate and which constitute undesirable deviations.
6. Adversarial advantages specific to checkpoints
The checkpoint mechanism itself should be subject to adversarial modelling.
Attack scenario	Potential advantage
Selectively publishing checkpoints	Conceal adverse outcomes
Withholding a completed result	Extract additional compensation
Replaying completed work	Claim repeated rewards
Submitting conflicting successors	Influence authoritative progression
Exploiting stale checkpoints	Obtain outdated economic entitlements
Selectively abandoning branches	Present artificially favourable results
Manipulating checkpoint timing	Gain an ordering advantage
Accessing privileged checkpoint state	Exploit information asymmetry
Colluding during certification	Obtain unjustified acceptance
Recovering after settlement	Attempt duplicate payment
Publishing only successful simulations	Misrepresent mechanism robustness
Generating excessive checkpoints	Increase other participants' costs

In particular, the researcher should not be able to select only checkpoints that support their hypothesis and present the findings as an exhaustive equilibrium examination.

The research execution manifest should establish the declared examination domain, including required checkpoints, deviations and coverage.
7. Manifest integration
I would extend the checkpoint policy to reference existing strategic analysis definitions.

Illustrative EDN:
{:checkpoint-policy/id :strategic-examination-v1

 :checkpoint/boundaries
 [:before-funding
  :before-withdrawal
  :after-partial-fill
  :before-recovery]

 :strategic-analysis
 {:baseline/ref :honest-strategy-v1

  :incentive-model/root "sha256:..."

  :deviation-domain/root "sha256:..."

  :utility-model/root "sha256:..."

  :information-model/root "sha256:..."

  :analysis
  [:adversarial-advantage
   :unilateral-deviation
   :coalition-deviation
   :bounded-regret
   :subgame-perfect-equilibrium]

  :execution/strategy :parallel

  :evidence/coverage :declared-domain

  :advantage/tolerance 0}}


The implementation should reuse existing incentive models, deviation domains and equilibrium definitions rather than create duplicates of them.

The checkpoint binds the strategic starting state. The research manifest binds how that state must be examined.
8. Composition with the concepts catalogue
These concepts should be explicitly related.
1

Checkpoint
Defines the state from which examination begins.


2

Information set
Defines what a participant can distinguish or know.


3

Strategy
Defines participant behaviour across applicable states.


4

Deviation
Defines alternative behaviour.


5

Outcome
Defines the consequences of behaviour.


6

Utility
Defines participant preferences over outcomes.


7

Advantage
Measures utility improvement relative to a baseline.


8

Equilibrium
Establishes the applicable conditions under which deviations are not profitable.


Plain-text equivalent: Checkpoint → information set → strategy → deviation → outcome → utility → advantage → equilibrium examination.

This is where the concepts catalogue becomes particularly powerful. Applications can declare the strategic and economic properties they intend to satisfy, with PRF supplying executable examination.
9. Equilibrium evidence strength
The current PRF equilibrium implementation already explicitly distinguishes single-trace proxies from stronger evidence.

That distinction must be retained.
Evidence	Permitted conclusion
Single successful trace	No violation observed in that trace
Multiple counterfactual branches	Comparative evidence
Bounded deviation search	No profitable deviation found within the examined domain
Profitable counterexample	Applicable equilibrium claim falsified
Exhaustive finite-game examination	Equilibrium established within the defined game, if all required conditions hold
Stochastic simulations	Empirical evidence under stated assumptions
Mathematical proof	Property established under the proof's assumptions

A certified checkpoint does not prove equilibrium.

Similarly, finding no profitable deviation among ten strategies does not establish that no profitable strategy exists.

The distinction between maximum observed advantage and maximum possible advantage is essential.
10. Minimal amendment to include now
Strategic Checkpoints, Adversarial Advantage and Equilibrium
The execution foundation shall support strategic examination from identifiable checkpoints using existing PRF simulation, counterfactual, incentive and equilibrium machinery.

A strategic checkpoint shall establish the applicable starting state and references to the participant, strategy, information, incentive and utility definitions required for examination.

A research execution manifest may define alternative continuations from a common checkpoint, including baseline strategies, unilateral deviations, coalition deviations and adversarial strategies.

Compatible alternative continuations shall be independently executable in parallel.

The resulting evidence shall support comparison of outcomes, participant utility, adversarial advantage, bounded regret and applicable equilibrium properties.

Checkpoint-bound examination shall preserve the declared information sets, feasible actions, execution constraints and applicable continuation semantics.

Where subgame-perfect equilibrium is claimed, the examination shall distinguish observed decision points from the complete set of relevant subgames, including off-path states.

The examination shall bind its evaluated checkpoint set, deviation domain, utility model, assumptions and coverage. Missing coverage must remain explicit.

Execution recovery, checkpoint publication, evidence availability, certification and economic settlement shall themselves be eligible subjects of adversarial examination.

No profitable deviation observed within a bounded examination must not be represented as unrestricted equilibrium proof.

Existing subgame counterfactual analysis, incentive models, deviation domains, equilibrium evaluators and strategic property result contracts shall be reused.

No new equilibrium engine or mandatory strategic fields in operational recovery checkpoints are required.




11. Additional qualification scenarios
ID	Scenario	Required examination
CP-S25	Baseline and adversarial branches	Common starting-state equivalence
CP-S26	Profitable unilateral deviation	Advantage correctly identified
CP-S27	Profitable coalition deviation	Coalition utility and individual consequences
CP-S28	Profitable deviation at an intermediate checkpoint	Initial-state analysis does not conceal later vulnerability
CP-S29	Off-path strategic checkpoint	Subgame coverage limitation exposed
CP-S30	Selective checkpoint publication	Required examination omission detected
CP-S31	Retry-based reward exploitation	Duplicate economic advantage prevented
CP-S32	Information asymmetry	Participant observations and beliefs respected
CP-S33	Repeated-game strategy	Future incentives and punishment credibility examined
CP-S34	Valid negative research finding	Incentives do not penalise an honest adverse conclusion
CP-S35	Insufficient deviation coverage	Equilibrium claim remains bounded or inconclusive
CP-S36	Parallel versus sequential strategic examination	Equivalent comparative results

I would add these to EXE-09 and reuse existing strategic qualification suites wherever possible.
12. Where this becomes especially compelling for PRF
Application	Key strategic question
Pro-rata	Can a participant improve their allocation by splitting or manipulating requests?
Partial-fill	Can a participant benefit from withdrawal ordering?
Appeal bonds	Is malicious challenging economically attractive?
Research ratification	Can researchers profit through collusion or dishonest findings?
Staking	Is misconduct more profitable than honest participation?
Parallel execution	Can workers benefit from withholding results or manipulating retries?
Network checkpoints	Can witnesses benefit from equivocation?
Economic receipts	Can participants profit from selective publication or false attribution?
Economic recipes	Can participants exploit intermediate economic states?
Settlement	Can recovery create duplicate economic benefits?

PRF Execution Foundation V1 — Checkpoint, Recovery and Progression Amendment
Parent specification: PRF_EXECUTION_FOUNDATION_V1.md
Proposed amendment: PRF_EXECUTION_FOUNDATION_V1_CHECKPOINT_AMENDMENT.md
Target package: packages/prf-execution
Status: Target implementation contract; implementation remains open.
Scope: Checkpoint semantics, recovery, progression, evidence, manifest integration and economic continuity.
Implementation status: The acceptance checklist at Section 23 currently records 0 of 22 requirements checked. Existing subsystem checkpoints are partial evidence only; they do not close this contract.
Authority boundary: This amendment owns generic execution checkpoint and recovery mechanics: work/result retention, outstanding-work reconstruction, fencing, resume and execution evidence. It does not define application-instance identity, domain-specific starting or realised statements, accounting policy, economic closure, or research acceptance. Those remain owned by PRF Manifest Application and Execution V1 and the relevant domain contracts. An execution checkpoint may bind an application state root; it must not replace or reinterpret that state.
Approach
- Reuse existing checkpoint, coordination, evidence and authoritative progression mechanisms.
- Establish the minimum shared checkpoint contract while preserving domain-specific semantics.
- Enable recoverable parallel execution without compromising determinism, authority or economic conservation.

1. Purpose
This amendment extends PRF Execution Foundation V1 to establish checkpoints as explicit boundaries within execution, progression, recovery and forensic examination.

Checkpoints enable PRF to establish:
- Which state execution started from.
- Which work has been performed.
- Which work remains outstanding.
- Which results can be reused.
- Which state has been reached.
- Which evidence supports that state.
- Which authorities have accepted that state.
- Which economic obligations remain outstanding.
A checkpoint must make its guarantees explicit.

Capturing a state does not necessarily establish its validity, availability, acceptance, recoverability or authority.
1.1 Starting statement
Given a frozen manifest, an identified starting state and applicable checkpoint policies, PRF shall support execution and progression through identifiable, examinable checkpoint boundaries.

1.2 Recovery starting statement
Given a previously established checkpoint and its required evidence, PRF shall reconstruct the applicable execution state, establish which work remains valid, determine outstanding work and resume under a valid execution authority without duplicating accepted results or economic consequences.

1.3 Completion statement
Checkpoint-bound execution is complete when the required work has been accounted for, the resulting state has been validated, contributing execution has closed and the applicable completion evidence has been produced.

Application-level semantic progression is specified by the application contract. This amendment concerns the recoverability and evidence of execution work that supports that progression; it does not prescribe the application's economic or research state transitions.


2. Architectural position
Use-case / Programme / Research definition
Purpose, concepts, policies and required work

Execution manifest
Frozen work set and checkpoint policy

Starting checkpoint
Identified and validated starting basis

PRF Execution
Work A
Results and evidence

Work B
Results and evidence

Work C
Results and evidence



Progress checkpoint
Completed work · outstanding work · recovery basis

Closing checkpoint
Validated result set and closure evidence


Assurance Core
ExaminationAcceptanceRatificationCertification

Economic Core
ObligationsAccountingAllocationSettlement



Network checkpoint
Optional certification of accepted evidence state

Plain-text equivalent:
Definition
  -> Execution manifest
  -> Starting checkpoint
  -> Parallel execution
  -> Progress checkpoints
  -> Closing checkpoint
  -> Assurance and/or economic consequences
  -> Optional network checkpoint certification


This represents composable boundaries, not a mandatory linear lifecycle for every application.

3. Checkpoint concepts
3.1 Definition
A checkpoint is an identifiable commitment to an established state, execution basis or evidence collection at a defined boundary.

Its meaning is determined by its applicable profile, underlying definition, evidence and authority.
3.2 Checkpoint profiles
Profile	Meaning
Snapshot checkpoint	Captured application or simulation state
Starting checkpoint	Established initial execution basis
Progress checkpoint	Intermediate execution or programme state
Recovery checkpoint	State from which qualified execution may resume
Decision checkpoint	State from which alternative actions may be examined
Closing checkpoint	Established completion or termination boundary
Assurance checkpoint	Frozen examination basis
Authoritative checkpoint	State established under application authority
Certified checkpoint	State endorsed under an applicable certification policy
Settlement checkpoint	Economic state supported by settlement evidence

These are semantic profiles, not a requirement to implement ten artifact schemas.

Existing artifacts may satisfy multiple profiles when the required properties are independently established.
3.3 Checkpoint properties
A checkpoint definition may require the following properties.
Property	Required meaning
Identifiable	Canonical identity can be established
Reconstructible	Required state can be reconstructed from evidence
Available	Required underlying artifacts can be retrieved
Continuous	Applicable predecessor relationship validates
Comparable	Differences can be examined against another compatible checkpoint
Recoverable	Execution can resume under qualified conditions
Validated	Applicable invariants and predicates have been evaluated
Authoritative	State is established under applicable authority
Certified	Applicable endorsement policy is satisfied
Current observed	Freshness is established relative to configured sources
Economically reconciled	Applicable balances, obligations and payments reconcile

These properties should be integrated with the existing PRF normative concepts foundation.

No property may be inferred solely from the artifact being named a checkpoint.

4. Existing implementation and ownership
The amendment shall reuse the existing checkpoint families reviewed at integration-dev revision dfb2ec695.
Existing implementation	Treatment
contract_model/replay/checkpoints.clj	Retain simulation capture and branching semantics
network/checkpoint.clj	Retain network certification and observation semantics
resubmission/authoritative_checkpoint.clj	Retain authoritative state progression semantics
scripts/assurance/verify_checkpoint.clj	Preserve historical assurance verification
benchmark/distributed/local_coordinator.clj	Reuse coordination, leases and fencing
benchmark/distributed/result_store.clj	Examine for retained execution results
benchmark/distributed/chunk_result.clj	Reuse detached result identity and verification
execution/finalization_lane.clj	Reuse execution closure and finalization
research/execution_manifest.clj	Reuse frozen research work definitions
research/execution_cell_runner.clj	Reuse canonical research results

4.1 Package ownership
Responsibility	Owner
Generic checkpoint references	Shared artifact contracts
Execution recovery checkpoints	prf-execution
Simulation world checkpoints	Simulation
Strategic decision checkpoints	Simulation and adversarial modelling
Assurance checkpoints	Assurance Core
Research acceptance checkpoints	Research and ratification
Authoritative state checkpoints	Application transition foundation
Network certification	Network
Settlement checkpoints	Economic Core

A new standalone prf-checkpoints package is not required.

The execution package shall expose only the checkpoint capabilities necessary for execution and recovery.

5. Manifest integration
5.1 Principle
A manifest defines required work and applicable policies.

A checkpoint establishes state reached relative to those requirements.

A checkpoint must not silently modify the manifest from which it was derived.
5.2 Checkpoint policy
An application, programme or research definition may specify an applicable checkpoint policy.

The policy may establish:
Policy element	Purpose
Starting checkpoint requirement	Required initial state
Capture conditions	When checkpoints must be established
Required properties	Validation, recoverability or authority requirements
Retention	Which checkpoint artifacts must be preserved
Evidence requirements	Required supporting artifacts
Recovery policy	Conditions under which execution may resume
Comparison policy	Compatible checkpoint examination
Certification policy	Optional authority endorsements

Illustrative definition:
{:checkpoint-policy/id :protected-pro-rata-v1

 :checkpoint/starting-required? true

 :checkpoint/required-boundaries
 [:allocation-computed
  :proof-verified
  :admission-completed
  :before-activation
  :after-activation
  :execution-closed]

 :checkpoint/required-properties
 [:identifiable
  :reconstructible
  :validated]

 :checkpoint/recovery-policy
 :reuse-verified-results

 :checkpoint/retention
 :required-evidence}


The representation is illustrative. Existing definition and policy contracts shall be reused.
5.3 Semantic versus operational checkpoints
Semantic checkpoint	Operational checkpoint
Required by an application or research definition	Required for runtime recovery
May affect programme progression	Does not change programme meaning
May require domain-specific validation	Requires execution-state validation
May require independent acceptance	Normally does not require ratification
May bind an authoritative state transition	Must not independently authorise one

For example, a checkpoint required before activating protected pro-rata entitlements is semantic.

Saving completed benchmark results every 100 work units is operational.

Changing operational checkpoint frequency must not change canonical work identities or deterministic results.
5.4 Starting checkpoint binding
Where execution requires an existing state, the manifest must bind its applicable starting checkpoint or state root.

If the starting checkpoint changes, a new execution basis must be established.

Historical execution evidence must retain its original starting basis.

6. Minimal execution checkpoint contract
The execution foundation shall establish the minimum information required to recover and examine a partially completed execution.
6.1 Required semantics
Element	Responsibility
Checkpoint identity	Canonical identification
Execution scope	Identifies the logical execution
Manifest root	Binds required work
Starting basis	Identifies original execution state
Predecessor	Identifies checkpoint lineage where applicable
Execution generation	Identifies applicable coordination authority
Completed results	Identifies retained qualifying work
Outstanding work	Identifies remaining required work
Failure evidence	Identifies unsuccessful work
Dependency basis	Establishes applicable input continuity
Closure status	Distinguishes open and closed execution

Illustrative artifact:
{:artifact/schema "execution-checkpoint.v1"

 :execution/id "research-run-001"

 :execution-manifest/root "sha256:..."

 :execution/starting-basis-root "sha256:..."

 :checkpoint/sequence 3

 :checkpoint/previous-root "sha256:..."

 :execution/generation 2

 :execution/completed-result-set-root "sha256:..."

 :execution/outstanding-work-set-root "sha256:..."

 :execution/failure-evidence-root "sha256:..."

 :execution/dependency-basis-root "sha256:..."

 :execution/closure-status :open

 :checkpoint/root "sha256:..."}


6.2 Avoid duplicate state
The implementation shall first establish whether the existing manifest, coordinator, detached result and result-store artifacts can supply this projection.

A new authoritative execution database or duplicate work ledger must not be introduced merely to represent checkpoints.

Outstanding work should normally be derived from the frozen required work set and validated completed results.

If materialized, the outstanding work set must be independently checked against that derivation.
6.3 Durable recovery
A checkpoint advertised as recoverable must not depend on the continued existence of the original JVM process.

Required artifacts must be persisted through existing storage mechanisms or a minimal compatible local persistence adapter.

A checkpoint containing references to unavailable result artifacts cannot establish recoverability solely through its root.

7. Checkpoint-bound progression
7.1 Progression semantics
Progression establishes movement from one qualified state to another.

A successor checkpoint must bind:
- Its applicable predecessor or starting basis.
- The operation or work that produced the successor.
- The resulting state.
- Applicable validation evidence.
- Applicable authority evidence.
- Any outstanding conditions.
7.2 Reaching versus reached
The amendment shall preserve the distinction between a process attempting to reach a state and the state having been established.
Status	Meaning
Reaching	Required progression work remains underway
Candidate reached	A proposed resulting state has been produced
Validated	Applicable predicates establish that the candidate satisfies the required conditions
Authoritatively reached	Applicable authority has established the resulting state
Closed	No further contributing work may modify the established execution set

These are conceptual distinctions and should be mapped onto existing PRF progression, resolution and closure definitions.

No new universal progression state machine is required.
7.3 Branching and authoritative progression
Multiple computational candidates may coexist without establishing multiple authoritative successors.
Plain-text equivalent: Starting checkpoint → parallel candidate states → validation and policy-authorised selection → authoritative successor checkpoint.

Simulation and research branches may coexist.

Authoritative application transitions must obey their applicable fencing, continuity and mutation rules.

8. Recovery
8.1 Recovery procedure
The execution foundation shall support the following minimum recovery procedure.
Stage	Required behaviour
Resolve	Retrieve checkpoint and required artifacts
Validate	Recompute identities and verify applicable checkpoint properties
Reconstruct	Reconstruct the required execution work set
Examine	Validate retained results against their original work
Reconcile	Derive completed and outstanding work
Fence	Establish valid recovery coordination authority
Resume	Execute remaining eligible work
Collect	Combine retained and newly produced results
Close	Validate coverage and establish closure
Record	Produce recovery and completion evidence

8.2 Recovery outcomes
Outcome	Meaning
Recoverable	Required evidence supports qualified resumption
Partially recoverable	Some work must be recomputed
Dependency unavailable	Required evidence or inputs cannot be resolved
Incompatible	Manifest, inputs or semantic basis do not match
Conflicting	Incompatible retained results or checkpoint histories exist
Already closed	Execution cannot be reopened under its existing generation
Invalid	Checkpoint integrity or applicable validation fails

Recovery must not assume that every stored result is reusable.
8.3 Generation and fencing
Recovery must establish valid attempt or coordination authority before accepting new results.

Where old workers may remain active, the new recovery authority must prevent stale submissions from committing.

Existing lease and fencing mechanisms shall be reused.

Incrementing a generation in an artifact without enforcing it at the actual completion boundary is insufficient.
8.4 Recovery and identity
The following distinction is mandatory.
Identity	Recovery behaviour
Manifest	Preserved
Required work	Preserved
Valid retained result	Preserved
Execution attempt	May change
Coordination authority	May change
Runtime observations	May change
Execution checkpoint	New successor
Economic contribution	Preserved according to applicable entitlement identity
Existing obligation	Preserved
Existing settlement	Preserved

A semantic dependency change may require a new manifest rather than resumption of the original execution.
8.5 Recovery example
Checkpoint recovery
Required work units
1,000



Results retained at interruption
65%



Retained results failing revalidation
10%








Validated reusable results

585


Retained but rejected results

65


Previously unfinished work

350


Work reused585

Work requiring execution415



At the default values, 1,000 work units are required, 650 results were retained, and 65 retained results fail revalidation.

Recovery therefore reuses 585 results and executes the remaining 415.

9. Checkpoints and parallel execution
9.1 Required capabilities
Checkpoint-bound parallel execution shall support:
Capability	Requirement
Common starting state	Independent work can reference the same starting checkpoint
Parallel branches	Alternative states can be examined independently
Intermediate capture	Valid completed work can be retained
Canonical collection	Completion order does not change semantic result identity
Partial recovery	Unfinished work can be resumed
Speculation	Candidate work remains distinct from committed work
Branch comparison	Compatible outcomes can be examined
Closure	Contributing work is sealed before authoritative finalization

9.2 Checkpoint consistency
Checkpoint capture must establish a consistent view of the retained completion set.

A checkpoint must not combine incompatible observations of coordinator state.

For V1, a safe checkpoint boundary may be established using existing coordination mechanisms or a quiescent collection boundary.

A new distributed snapshot algorithm is not required.
9.3 In-flight work
Work that is still executing at the checkpoint boundary must not be recorded as completed.

It may be recorded as an outstanding or observed attempt, but resumption must independently establish whether a valid result subsequently became available.
9.4 Determinism
For deterministic workloads:
Uninterrupted execution

    must produce an equivalent canonical result set to

Checkpointed execution
  + interruption
  + qualified recovery
  + completion


Operational recovery artifacts may differ.

Semantic result identities must remain equivalent where inputs and applicable execution semantics are unchanged.

10. Simulation checkpoints
Existing simulation checkpoint mechanisms shall be preserved.

The amendment introduces three narrowly scoped improvements.
Improvement	Requirement
Configurable decision boundaries	Strategic checkpoint selection can be supplied by an applicable use-case or research definition
Capture efficiency	Avoid retaining unnecessary full-world snapshots where compatible with existing replay requirements
Required evidence enforcement	Failure to produce mandatory checkpoint evidence must not be silently treated as qualified completion

10.1 Existing behaviour
The existing replay implementation captures pre-event worlds and supports retention policies including :retain-all, :decision-nodes-only and :omit.

These policies must remain compatible with existing consumers.

Unknown checkpoint policy values should be explicitly rejected in new qualified interfaces rather than silently interpreted.
10.2 Conflict preservation
An incompatible checkpoint for an already occupied event or sequence must not silently replace the original.

Depending on the profile, it must be rejected or retained as explicitly conflicting evidence.

Identical repeated capture may be treated idempotently.
10.3 Use-case-defined decision boundaries
Use case	Relevant checkpoint boundaries
Protected pro-rata	Funding, activation, withdrawal and recovery
Cancellation	Request, authorization, execution and resulting state
Appeal bond	Challenge, escalation, resolution and disposition
Researcher interaction	Submission, challenge, examination and ratification
Staking	Commitment, exposure, slashing and withdrawal
Forensics	Observed divergence, reconstructed state and finding

The simulation foundation must not require all applications to use Sew-specific dispute action names to define strategic checkpoints.

11. Evidence and receipts
11.1 Distinct responsibilities
Artifact	Responsibility
Checkpoint	Identifies state at a boundary
Execution receipt	Establishes evidence of performed execution
Recovery receipt	Establishes evidence of resumed execution
Validation result	Establishes evaluated predicates
Acceptance decision	Establishes application or research acceptance
Certificate	Establishes applicable endorsements
Settlement receipt	Establishes economic discharge evidence

These responsibilities may be represented through existing artifact compositions.

They must not be collapsed into a single ambiguous verified or complete status.
11.2 Recovery evidence
Recovery evidence must enable independent examination of:
- Which checkpoint was selected.
- Which manifest was recovered.
- Which retained results were verified.
- Which results were rejected or unavailable.
- Which work remained outstanding.
- Which new execution authority applied.
- Which work was executed again.
- Which resulting checkpoint was reached.
- Whether final coverage and closure requirements were satisfied.
11.3 Evidence lineage
Checkpoint references shall be compatible with the existing evidence DAG and artifact registry.

Historical evidence must not be rewritten when a checkpoint is superseded.

A successor checkpoint may establish a different state, but the previous checkpoint and its applicable evidence remain independently examinable.

12. Checkpoint comparison and forensics
Checkpoint comparison should become a reusable examination capability.
12.1 Required comparison dimensions
Dimension	Examination
Identity	Are the checkpoints identical?
Scope	Do they refer to compatible definitions and manifests?
Lineage	Does one validly descend from the other?
State	Which state elements changed?
Work	Which work was added, completed or remained outstanding?
Results	Which results changed or conflicted?
Dependencies	Which inputs, policies or executables changed?
Authority	Which authority context changed?
Accounting	Which assets, balances or liabilities changed?
Evidence	Which supporting artifacts were added or became unavailable?

The generic execution package owns work, execution and recovery comparison.

Domain-specific state and accounting comparison shall remain the responsibility of applicable adapters.
12.2 Comparison outcomes
:identical
:valid-successor
:compatible-branch
:incompatible-scope
:conflicting
:incomplete-evidence
:invalid


A larger sequence number must not independently establish valid succession.
12.3 Baseline comparison
A checkpoint may serve as an explicitly selected research baseline.

Researchers should be able to compare alternative execution outcomes against the same checkpoint without changing the original baseline.

This supports controlled comparative examination, counterexamples, adversarial modelling and forensic reconstruction.

13. Checkpoints and network certification
The existing Network Checkpoint Protocol V1 remains authoritative for network checkpoint semantics.

The execution foundation shall not create a replacement certification protocol.
13.1 Composition
Execution receipt


Research acceptance


Settlement evidence




Applicable evidence admission
Domain-specific verification and authority

Accepted evidence DAG


Network checkpoint candidate


Policy-certified checkpoint
Applicable membership and endorsement policy

Plain-text equivalent: Domain evidence → applicable admission → accepted evidence DAG → network checkpoint candidate → policy-certified checkpoint.
13.2 Authority limitations
Network certification must not substitute for:
Required authority	Cannot be replaced by
Research ratification	Generic checkpoint certification
Proof verification	Checkpoint endorsement
Capital movement authorization	Network checkpoint
Application transition validation	DAG inclusion
Researcher independence	Multiple checkpoint signatures
Settlement verification	Checkpoint inclusion
Availability	Content-addressed identity

13.3 Currentness
Where an application requires a recently observed certified network head, it may reference the existing network checkpoint observation mechanisms.

Freshness, source independence and conflict handling remain governed by the Network Checkpoint Protocol.

V1 execution recovery must not require live network certification.

14. Incentives and economic continuity
14.1 Principle
Checkpoints preserve economic continuity; they do not create economic authority.

An execution checkpoint may reference existing contribution, acceptance, obligation or settlement artifacts.

It must not independently:
- Create a reward entitlement.
- Authorize funding.
- Authorize payment.
- Distribute a bond.
- Modify an obligation.
- Declare a payment settled.
14.2 Economic progression
C0

Starting economic basis
Applicable funding, incentive policy and existing obligations.


C1

Execution contributions
Attributed work and qualifying results.


C2

Acceptance
Applicable accepted contribution or research finding.


C3

Obligations
Recognised liabilities under the incentive policy.


C4

Allocation
Authorised distribution and outstanding shortfall.


C5

Settlement
Verified payment and reconciled remaining liability.


Plain-text equivalent: Economic starting basis → contributions → acceptance → obligations → allocation → settlement.

These are possible economic checkpoint boundaries, not mandatory new lifecycle stages.
14.3 Contribution identity across recovery
A recovered execution attempt must not independently generate a second entitlement for the same accepted contribution.

The applicable incentive policy must distinguish:
Event	Economic significance
First qualifying contribution	Potential entitlement
Retried execution attempt	Not automatically a new entitlement
Replayed receipt	No additional entitlement
Reconstructed accepted result	Existing entitlement preserved
Independently contracted examination	May establish a separate entitlement
Newly authorised challenge	May establish a separate bond or reward lifecycle

The execution attempt identifier alone is insufficient as an economic entitlement identifier.
14.4 Settlement recovery
Recovery after a possible payment must establish the authoritative status of the obligation and any external payment before attempting settlement again.

If payment status is unknown, the result must remain unresolved.

Local checkpoint absence is not evidence that an external payment did not occur.
14.5 Subsequent challenges
A later challenge to an accepted contribution must not rewrite earlier checkpoint or settlement history.

Where an accepted challenge creates economic consequences, those consequences must be represented through separately authorised obligations, adjustments, bond dispositions or recovery operations.
14.6 Accounting invariants
The existing accounting foundation must establish applicable conservation across checkpoint boundaries.

For an existing obligation:
\[
L_{\mathrm{before}}
=
P_{\mathrm{settled}}
+
L_{\mathrm{remaining}}
+
A_{\mathrm{authorised}}
\]

Where:
Term	Meaning
\(L_{\mathrm{before}}\)	Liability before settlement
\(P_{\mathrm{settled}}\)	Verified settled amount
\(L_{\mathrm{remaining}}\)	Remaining outstanding liability
\(A_{\mathrm{authorised}}\)	Applicable authorised net liability reduction excluding payment

The equation must be adapted to the authoritative accounting profile where new liabilities or upward adjustments occur.

Checkpoint recovery must not silently discard outstanding obligations.

15. Protected pro-rata reference progression
Protected pro-rata shall provide the first economic reference for checkpoint composition.
Boundary	Required commitment
Starting statement	Initial state, requests, available capital and policy
Allocation computation	Allocator inputs, outputs and calculation identity
Proof generation	Exact proof artifact and statement binding
Verification	Applicable verification evidence
Admission	Authoritative admission decision
Funding	Applicable authorization and observed funding
Activation	Activated entitlement state
Withdrawal	Updated claim and accounting state
Recovery	Outstanding work, entitlements and liabilities
Closure	Applicable terminal state and supporting evidence

Starting statement
Checkpoint P0

Simulation and research
Parallel comparative and adversarial branches

Allocation computation
Canonical allocation result



Proof · Verification · Admission
Separately established evidence boundaries

Pre-activation checkpoint
Validated and authorised activation basis

Authoritative activation
Application mutation boundary

Withdrawal progression
Claims · recovery · accounting · settlement

Closing checkpoint


Plain-text equivalent: Starting statement → simulation and allocation → proof → verification → admission → qualified pre-activation basis → authoritative activation → withdrawal progression → closure.

These are conceptual dependencies. The existing protected pro-rata funding and activation ordering remains authoritative.
15.1 Important boundary
A checkpoint taken after successful allocation computation does not establish cryptographic proof verification.

A checkpoint taken after proof verification does not establish application admission.

A checkpoint taken after admission does not establish successful activation.

A checkpoint taken after activation does not establish completed withdrawals.

Each checkpoint must accurately represent which conditions have actually been satisfied.

16. Research and adversarial modelling reference
The existing research execution manifest shall be the primary computational reference.

Qualification must demonstrate:
Scenario	Required result
Common research starting checkpoint	Reproducible starting basis
Multiple policy branches	Independently comparable results
Parallel execution interruption	Retained results preserved
Execution recovery	Remaining work correctly derived
Alternative strategic actions	Branch-specific results
Repeated researcher examination	Distinct attribution where supported
Conflicting conclusions	Evidence preserved for resolution
Ratification	Separate applicable acceptance decision
Incentive evaluation	No duplicate entitlement across recovery

Researchers must be able to distinguish alternative simulated outcomes from conflicting authoritative decisions.

17. Public API
The execution foundation should expose a narrow checkpoint interface.
;; Construct or project an execution checkpoint.
(build-checkpoint execution-state)

;; Validate structure, identity and applicable properties.
(validate-checkpoint checkpoint context)

;; Establish required recovery conditions.
(recovery-basis checkpoint manifest evidence)

;; Determine validated completed and outstanding work.
(reconcile-execution checkpoint manifest evidence)

;; Resume execution under qualified coordination authority.
(resume-execution! recovery-basis options)

;; Compare compatible checkpoint projections.
(compare-checkpoints left right context)

;; Examine checkpoint lineage.
(verify-checkpoint-lineage checkpoint predecessors)

;; Construct applicable recovery evidence.
(build-recovery-receipt recovery-result)


These names describe capabilities, not mandatory new functions.
17.1 Interface constraints
The implementation must preserve explicit storage and authority boundaries.

A generic checkpoint verifier must not imply that domain-specific predicates, authoritative transitions or economic settlement have been verified unless the corresponding verifier was actually invoked.
17.2 Command surface
Subject to examination of existing commands, the intended researcher-facing capabilities are:
bin/prf checkpoint inspect
bin/prf checkpoint verify
bin/prf checkpoint compare
bin/prf checkpoint lineage
bin/prf checkpoint reconstruct


Execution-specific capabilities:
bin/prf execution checkpoint create
bin/prf execution checkpoint verify
bin/prf execution recover
bin/prf execution resume


Command implementation should follow existing PRF conventions and reuse current artifact-specific verifiers.

A generic command must dispatch by an explicitly supported artifact profile rather than applying an inappropriate verifier.

18. Checkpoint invariants
ID	Invariant
CP-I01	Checkpoint identity is canonically reproducible.
CP-I02	A checkpoint binds its applicable execution or state scope.
CP-I03	Required manifest identity remains unchanged during ordinary recovery.
CP-I04	Required work cannot silently disappear between checkpoints.
CP-I05	Retained results are independently revalidated before reuse.
CP-I06	Completed and outstanding work reconcile against the required work set.
CP-I07	In-flight work cannot be represented as verified completion.
CP-I08	Missing evidence cannot establish recoverability.
CP-I09	Stale execution authority cannot commit recovered work.
CP-I10	Incompatible semantic dependencies prevent ordinary recovery.
CP-I11	Conflicting checkpoint evidence cannot be silently overwritten.
CP-I12	Checkpoint sequence alone does not establish valid progression.
CP-I13	Operational checkpoint frequency does not alter semantic work identity.
CP-I14	Qualified recovery preserves deterministic result equivalence.
CP-I15	Closed execution cannot be silently reopened.
CP-I16	Checkpoint capture does not establish application authority.
CP-I17	Checkpoint certification does not establish domain acceptance.
CP-I18	Recovery does not duplicate economic entitlements.
CP-I19	Recovery does not duplicate settled payments.
CP-I20	Outstanding liabilities remain represented across recovery.
CP-I21	Historical evidence remains independently examinable.
CP-I22	Checkpoint guarantees are reported according to established evidence.


19. Required qualification scenarios
These scenarios extend the existing Execution Foundation qualification suite.
ID	Scenario	Expected behaviour
CP-S01	Interrupted parallel execution	Valid completed work retained
CP-S02	Recovery in a fresh JVM process	Qualified execution resumes
CP-S03	Missing retained result artifact	Result recomputed or recovery blocked
CP-S04	Corrupted retained result	Result rejected
CP-S05	Different manifest supplied during recovery	Recovery rejected
CP-S06	Semantic dependency changed	Incompatible recovery rejected
CP-S07	Operational concurrency changed	Canonical results preserved
CP-S08	Duplicate retained result	Idempotent handling
CP-S09	Conflicting retained result	Conflict retained and reported
CP-S10	Old worker submits after recovery	Stale completion rejected
CP-S11	Checkpoint captured with active workers	Consistent completion basis preserved
CP-S12	Required work omitted	Successful closure prevented
CP-S13	Recovery attempted after closure	Reopening rejected
CP-S14	Multiple simulation branches	Common starting basis preserved
CP-S15	Custom strategic checkpoint policy	Use-case-specific boundaries respected
CP-S16	Mandatory checkpoint evidence emission fails	Qualified completion prevented
CP-S17	Incompatible checkpoints compared	Invalid comparison prevented
CP-S18	Conflicting certified network checkpoints	Conflict retained, no implicit fork choice
CP-S19	Repeated reward evaluation after recovery	No duplicate obligation
CP-S20	Payment occurred before interruption	No duplicate payment
CP-S21	Payment status unavailable	Settlement remains unresolved
CP-S22	Pro-rata shortfall recovery	Remaining liabilities preserved
CP-S23	Research acceptance subsequently challenged	Historical evidence preserved
CP-S24	Uninterrupted versus recovered execution	Equivalent canonical result set

19.1 Qualification priorities
Scope	Scenarios
Mandatory execution recovery	CP-S01–13, CP-S24
Simulation and forensic integration	CP-S14–17
Network certification	CP-S18, reusing existing network qualification
Economic and assurance integration	CP-S19–23

The existing simulation, researcher incentive and economic assurance work should be reused.

These scenarios do not require a separate checkpoint simulation framework.

20. Amendments to existing implementation tasks
No separate Linear project is required.

The existing EXE-01–10 work packages shall be extended as follows.
Task	Amendment
EXE-01	Include checkpoint ownership, recovery mechanisms and persistence inventory
EXE-02	Ensure consistent parallel completion boundaries
EXE-03	Define checkpoint properties, manifest bindings and recovery contracts
EXE-04	Expose minimal checkpoint interfaces through prf-execution
EXE-05	Implement qualified recovery using existing coordination and result mechanisms
EXE-06	Establish checkpoint lineage, recovery evidence and contribution continuity
EXE-07	Preserve obligation and settlement identity across recovery
EXE-08	Qualify research, benchmark and protected pro-rata checkpoint composition
EXE-09	Add checkpoint adversarial and recovery qualification scenarios
EXE-10	Examine checkpoint dependencies as part of package extraction readiness

20.1 Additional implementation requirements
EXE-01 — Inventory

Establish whether current result-store and detached-result mechanisms already provide durable recovery capabilities sufficient for V1.

Do not implement a new checkpoint state model before this examination.

EXE-03 — Contracts

Define the minimum checkpoint and recovery projection. Preserve existing simulation, authoritative and network checkpoint identities.

EXE-05 — Recovery

Demonstrate actual interruption and resumption across separate JVM processes.

An in-memory reconstruction test alone does not qualify durable recovery.

EXE-06 — Evidence

Enable independent reconstruction of retained, rejected and recomputed work.

EXE-07 — Economic continuity

Demonstrate that recovery preserves existing entitlement and obligation identities. Where settlement integration is not qualified, explicitly retain that limitation.

21. Implementation progression
Inventory existing checkpoint and recovery mechanisms
EXE-01

Shared contracts and package boundary
EXE-02–04

Checkpoint-bound execution and recovery
EXE-05 · First substantive recovery milestone

Evidence and forensics
EXE-06Lineage and examination

Economic continuity
EXE-07Entitlements and settlement



Reference consumers and qualification
EXE-08–09

Plain-text equivalent: Inventory → shared contracts → package boundary → durable checkpoint recovery → forensic and economic integration → reference qualification.

The initial package refactor need not wait for full checkpoint, network and economic integration.

22. Explicitly excluded
Exclusion	Rationale
Universal checkpoint schema	Existing profiles make different guarantees
Standalone checkpoint package	Common implementation boundary not yet established
New distributed snapshot protocol	Local consistent capture is sufficient for V1
New workflow engine	Existing programme and coordination machinery
New consensus protocol	Existing network checkpoint protocol
Mandatory blockchain anchoring	Storage and authority independence
Mandatory network certification	Local execution must remain independently usable
Automatic fork choice	Requires explicit applicable authority
Automatic payment upon checkpoint	Violates economic authority boundaries
New settlement implementation	Reuse existing Economic Core capabilities
Mandatory checkpoint at every event	Excessive storage and execution overhead
Retroactive rewriting of existing roots	Historical integrity must be preserved


23. Acceptance criteria
Checkpoint amendment acceptance
0 of 22 requirements checked
Reset


Checkpoint foundation
[ ] Existing checkpoint families inventoried
[ ] Ownership and profile distinctions documented
[ ] Manifest checkpoint references supported
[ ] Existing canonical identities preserved


Recovery
[ ] Consistent checkpoint capture demonstrated
[ ] Retained results independently revalidated
[ ] Outstanding work correctly reconstructed
[ ] Fresh-process recovery demonstrated
[ ] Stale authority rejected
[ ] Recovered and uninterrupted results equivalent


Evidence and progression
[ ] Checkpoint lineage independently examinable
[ ] Required evidence failures explicitly reported
[ ] Checkpoint comparison supported for execution scope
[ ] Execution closure and authoritative progression remain distinct


Economic and assurance boundaries
[ ] Contribution identity preserved across recovery
[ ] Duplicate obligations prevented by applicable economic integration
[ ] Existing settlement status preserved
[ ] Network certification does not imply domain acceptance


Qualification
[ ] Mandatory execution recovery scenarios pass
[ ] Existing simulation behaviour preserved
[ ] Reference consumers demonstrated
[ ] Unsupported downstream capabilities explicitly documented

 Copy acceptance criteria
A checkpoint artifact, package API or passing serialization test alone is insufficient to establish qualified recovery.

Execution recovery must be demonstrated through actual retained results, interruption, revalidation and successful resumption.

24. Estimated additional implementation effort
Work	Estimated additional effort
Checkpoint inventory and ownership	0.5 day
Manifest and checkpoint contracts	0.5–1 day
Durable execution recovery	1–3 days
Evidence, lineage and comparison	1–2 days
Simulation checkpoint improvements	0.5–1 day
Economic continuity integration	1–2 days
Qualification	1–2 days
Total	5.5–11.5 engineering days

This is the estimated additional effort before accounting for overlap with existing EXE-01–10 tasks.

The principal uncertainty is whether existing result stores and coordination mechanisms already support sufficient durable recovery.

I would prioritise the inventory, checkpoint contracts and actual recovery implementation before expanding checkpoint command coverage or network integration.

25. Engineering agent starting statement
Implement the PRF Execution Foundation V1 — Checkpoint, Recovery and Progression Amendment as an extension of the existing EXE-01–10 work packages.

Begin by examining the existing simulation replay, network certification, authoritative resubmission, historical assurance, execution coordination and result-store mechanisms.

Preserve their respective identities, ownership and semantics.

Establish a minimal execution checkpoint and recovery contract bound to the existing frozen manifest, retained results, required work, semantic dependencies and coordination authority.

Reuse existing detached results, result stores, leases, fencing, validation, evidence registration and finalization mechanisms wherever possible.

Do not introduce a universal checkpoint schema, a separate checkpoint package, a new scheduler, a new consensus protocol or a duplicate authoritative execution state model.

Support configurable use-case checkpoint boundaries while distinguishing semantic progression checkpoints from operational recovery checkpoints.

Demonstrate actual interrupted execution and qualified resumption in a separate JVM process. Revalidate retained results, derive outstanding work, reject stale authority and establish equivalent canonical results to uninterrupted execution.

Preserve the distinction between checkpoint capture, validation, reaching, authoritative progression, acceptance, certification, economic obligation and settlement.

Ensure recovery does not duplicate contribution entitlements, economic obligations or settled payments. Where downstream integration is not qualified, explicitly report that limitation.

Use the existing research execution manifest as the first computational reference and protected pro-rata as the first economic progression reference.

Do not claim durable recovery or economic continuity based solely on artifact construction, API presence or in-memory tests.





26. Architectural outcome
The combined Execution Foundation and this amendment establish the following reusable PRF composition.
Foundation	Establishes
Concepts	Meaning and required properties
Definitions	Applicable semantics
Manifests	Required work and policies
Starting statements	Initial execution and economic basis
Execution	Performed computation
Checkpoints	Established intermediate states
Progression	Movement between states
Recovery	Qualified continuation
Receipts	Evidence of performed operations
Forensics	Examination and reconstruction
Consensus	Applicable collective decisions
Ratification	Independent acceptance
Incentives	Economic consequences
Settlement	Authorised discharge of obligations
Closure	Established completion boundary

The important architectural outcome is that PRF can support manifest-defined work that is independently executable, interruptible, recoverable, examinable, verifiable and economically accountable.

This provides a meaningful foundation for the eventual PRF network while retaining immediate usefulness for local research, simulation and protected pro-rata programmes.
Assumptions
- This amendment extends the existing Execution Foundation specification rather than replacing it.
- Existing checkpoint implementations remain authoritative within their respective domains.
- Durable local recovery is required; live distributed recovery is deferred.
- No new mandatory on-chain components are required.
- The contract is grounded in the previously inspected repository revision. Current implementation and test status must be reconciled before development.
- No repository files or Linear tasks have been modified.
