PRF Manifest Application and Execution V1
Instance Identity, Starting Statements, Authority, Progression and Realised Outcomes
Proposed location: docs/specs/PRF_MANIFEST_APPLICATION_AND_EXECUTION_V1.md

Status: Proposed implementation contract
Primary reference application: Protected pro-rata withdrawal
Secondary reference application: Independent researcher ratification

Dependencies:
- PRF Manifest V1.
- PRF Manifest Resolution and Composition V1.
- Existing canonical operations, application bindings, economic lifecycle, accounting and authority infrastructure.

Authority boundary: This specification owns application-instance identity and domain-level progression, including starting statements, realised statements, accounting, application-specific recovery basis and closure. Generic execution checkpointing, retained-work reconstruction, fencing and resume are owned by PRF Execution Foundation V1. This contract binds application state to those checkpoints where needed, but does not define a second execution checkpoint format or recovery engine. Network checkpoint certification remains owned by the Network Checkpoint Protocol.

1. Purpose
This specification defines how a resolved PRF manifest is applied to a particular situation, executed within an authorised environment, and connected to independently verifiable outcomes.

A manifest defines what an application does and the requirements it must satisfy. An application instance identifies a particular use of that manifest. Execution establishes what actually happens.

The framework must support the complete progression from an initial statement of circumstances through validation, economic or assurance operations, accounting, recovery and closure.

It must enable a researcher to reconstruct and examine this progression without trusting the original executor's assertions.
Approach
- Establish a small, common application-instance identity and execution binding contract.
- Reuse existing transition, authority, simulation, accounting and evidence machinery.
- Qualify the boundary through actual protected withdrawal operations and independent reconstruction.
2. Architectural position
Manifest
Intended behaviour and requirements

Resolved composition
Exact definitions, capabilities, policies and obligations

Application instance
Participants · Parameters · Starting statement · Environment

Simulated execution
Scenarios and adversarial models

Authorised execution
Actual economic or assurance operations



Progression and accounting
Transitions · Effects · Receipts · Recovery

Realised outcomes and closure
Independently examinable evidence

Manifest Assurance and Qualification
Subsequent examination, conclusions, challenges and ratification

Plain-text equivalent:
Manifest
  -> Resolved composition
     -> Application instance
        -> Starting statement and validation
           -> Simulated or authorised execution
              -> Progression and accounting
                 -> Realised outcomes and closure
                    -> Assurance and qualification


Each layer must have a distinct identity. None can substitute for another.
3. Existing implementation and reuse boundaries
I checked relevant PRF source files at revision dfb2ec69. The existing canonical transition machinery provides a particularly strong foundation for this specification.
Existing component	Responsibility
Canonical transition	Transition identity, deterministic derivation, fencing, idempotency and receipt verification
AllocationBindingV1	Binding a validated allocation to its application context
Assured Operations V1	Prospective operation intent and protected execution boundaries
Use-case application bindings	Actual capability invocations and sequence evidence
Economic and Assurance Simulation	Modelled execution and adversarial scenarios
Validation Hardening	Starting statements, realised statements and progression
Capital lifecycle	Economic state, obligations, withdrawal and cancellation
Application Outcomes	Outcome definitions and evaluation
Dependency qualification	Operation-specific dependency validity
Research ratification	Acceptance of research conclusions
Resolution Lifecycle and Closure	Challenges, dispositions and resolution

The existing canonical transition implementation explicitly excludes lifecycle profile and profile version from its resource contention identity. This is an important property to preserve: different applications or profiles acting on the same economic resource must not accidentally obtain separate execution locks.

This specification must not introduce a second authoritative execution engine, economic state store or transition receipt format.

Instead, it introduces the missing binding between manifest compositions and those existing capabilities.

4. Identity model
The identity model distinguishes reusable definitions from particular economic or assurance activities.
Identity	What it identifies
Manifest root	Intended application definition
Resolved composition root	Exact dependencies and obligations
Application instance ID	A particular application occurrence
Application instance root	Immutable initial instance specification
Starting statement root	Initial circumstances
Environment root	Execution environment and its declared configuration
Operation identity	A particular requested action
State root	State at a particular point in progression
Transition root	An authoritative change of state
Receipt root	Evidence of a committed transition
Realised statement root	Derived facts about what occurred
Closure root	Completion under a defined closure policy

4.1 Application identity must remain stable
An application instance must not acquire a different identity every time an operation occurs.

For example, a protected withdrawal instance retains its identity through:
Creation
  -> Allocation
  -> Funding
  -> Activation
  -> First withdrawal
  -> Subsequent withdrawals
  -> Recovery
  -> Closure


Each progression step changes the applicable state root, not the original instance root.

Two independently initiated withdrawal batches with identical participants and amounts must remain distinguishable. Conversely, retrying the creation of the same instance must not create duplicate economic obligations.

Reuse existing target, resource and occurrence identities where available.
4.2 Immutable and mutable information
Immutable instance information	Evolving application information
Manifest root	Current state
Resolved composition root	Available resources
Initial parameter root	Realised transfers
Starting statement root	Outstanding obligations
Initial environment binding	Dependency observations
Application occurrence identity	Authority status
Execution classification	Progression and recovery
Initial authority policy	Closure status

Changes requiring a new semantic definition must be represented through an authorised successor or new application instance, not by overwriting historical identity.

5. Application instance
5.1 Canonical representation
Introduce a small application-instance artifact, unless an existing application context artifact can be extended without breaking its established semantics.

Proposed schema:

prf/application-instance.v1
{:instance/schema :prf/application-instance.v1

 :instance/id :withdrawal/batch-001

 :instance/manifest-root
 "sha256:MANIFEST"

 :instance/composition-root
 "sha256:COMPOSITION"

 :instance/parameters-root
 "sha256:PARAMETERS"

 :instance/starting-statement-root
 "sha256:STARTING_STATEMENT"

 :instance/environment-root
 "sha256:ENVIRONMENT"

 :instance/authority-policy-root
 "sha256:AUTHORITY_POLICY"

 :instance/execution-class
 :simulation

 :instance/root
 "sha256:INSTANCE"}


This is proposed syntax. Hash placeholders and new schema identifiers throughout this specification are illustrative.

The instance artifact must not commit to subsequent execution receipts or outcomes. Those artifacts must reference the instance, preserving an acyclic commitment graph.
5.2 Parameter binding
Application parameters must be validated against the resolved manifest's declared parameter requirements.

Examples include:
Economic parameters	Assurance parameters
Settlement asset	Research subject
Claimant population	Research question
Available capacity	Candidate implementation
Eligible requested amounts	Researcher population
Allocation constraints	Challenge period
Recovery restrictions	Acceptance threshold

An application instance cannot override an immutable economic policy by supplying conflicting parameters.

For example, available resources may vary between instances, but a caller cannot replace mandatory pro-rata allocation with first-come-first-served settlement merely by changing an instance parameter.

6. Starting statements
The starting statement is the canonical description of the circumstances from which an application progresses.

It is not simply an arbitrary collection of inputs.

It must establish what is known, what is claimed, what is assumed, and what remains unverified.
6.1 Starting statement requirements
Element	Responsibility
Subject	Exact economic or assurance activity
Scope	Relevant participants, resources and obligations
Initial state	State from which execution begins
Parameters	Applicable instance parameters
Constraints	Restrictions on permissible operations
Evidence	Supporting observations and commitments
Cutoff	Relevant state observation boundary
Provenance	Source of each material fact
Assumptions	Explicit modelled or unverified circumstances

Reuse existing domain-specific statement and accounting schemas.

The framework should standardise their binding and examination rather than introduce a universal statement format containing every possible economic field.
6.2 Protected withdrawal starting statement
Protected withdrawal — starting statement
Illustrative economic basis · One asset · Equal-priority eligible claimsEligible requests100

Available70

Shortfall30


70%

30%


Claimant	Requested
Alice	50
Bob	30
Carol	20
Total	100


Proposed examination requirementsClaimant completeness · Asset identity · Eligibility · Available capacity · Restrictions · Observation cutoff

Illustrative authoring representation:
starting-statement:
  subject: withdrawal/batch-001
  asset: USDC

  claims:
    - claimant: alice
      requested: 50

    - claimant: bob
      requested: 30

    - claimant: carol
      requested: 20

  available-capacity: 70
  allocation-policy-root: sha256:POLICY

  evidence-class: modelled
  observation-root: sha256:INITIAL_STATE


Amounts are displayed in whole units for readability. Actual token accounting must use exact integer quantities in the token's declared base units.

The presence of these values does not establish that the resources exist or that the claim population is complete.

Those are separate validation requirements.
6.3 Starting statement validation
Before authoritative execution, PRF must establish all mandatory starting statement requirements.
Validation	Example
Integrity	Recompute canonical roots
Completeness	Include the required claim population
Eligibility	Verify claimant entitlement
Economic validity	Non-negative amounts and consistent units
Resource availability	Verify relevant balance and restrictions
Policy compatibility	Correct allocation and recovery policy
Authority	Valid creation and starting basis approval where required
Temporal validity	Correct snapshot and observation freshness
Environment compatibility	Correct deployment and asset identity

A starting statement may be:
- Structurally valid.
- Economically valid under its declared assumptions.
- Independently observed.
- Authorised for a particular operation.
- Currently applicable.
These properties must remain distinct.

A valid historical starting statement is not necessarily a valid current execution basis.

7. Execution classification and environment
The framework must distinguish what kind of execution occurred and what the resulting evidence establishes.
7.1 Execution classes
Class	Meaning
:simulation	Execution against modelled state
:calculation	Deterministic evaluation without authoritative state mutation
:authoritative	Execution against an actual authoritative application state

Retrospective verification is an examination of an existing execution, not another occurrence of that execution.

Evidence should additionally distinguish modelled, reconstructed, independently observed and proof-verified facts according to the existing PRF evidence vocabulary.

For example, execution on Base Sepolia is authoritative for that testnet deployment, but does not establish execution or readiness on Base mainnet.
7.2 Environment binding
The instance must reference an appropriate environment envelope.

For economic execution, this may identify:
environment:
  execution-class: authoritative

  network:
    chain-id: 84532
    chain-instance-root: sha256:CHAIN

  deployment:
    deployment-root: sha256:DEPLOYMENT
    configuration-root: sha256:CONFIGURATION

  dependencies:
    token-root: sha256:TOKEN
    settlement-root: sha256:SETTLEMENT
    verifier-root: sha256:VERIFIER


This is illustrative, not a claim that the protected withdrawal application has been deployed or qualified on Base Sepolia.

For simulation, the environment should bind the model, runner, implementation identities, scenario scope and deterministic inputs.

Reuse the existing environment envelope and deployment dependency closure mechanisms. Do not create a parallel manifest-specific environment system.
7.3 Simulation and authoritative execution
Resolved application composition

Simulation instance

Modelled starting statement

Model environment

Simulated transitions

Modelled outcomes


Authoritative instance

Observed starting statement

Actual deployment

Authorised transitions

Realised outcomes



Independent conformance examination
Compare modelled and actual behaviour under an explicit equivalence policy

Plain text: The same resolved composition supports separate simulation and authoritative instances. Their outputs can be compared, but their identities and evidentiary meanings remain distinct.

Simulation evidence must never be relabelled as actual settlement evidence.

8. Authority and adoption
Authority must be operation-specific.

The fact that a manifest is valid, published, adopted or ratified does not automatically authorise all operations described by it.
8.1 Authority distinctions
Authority	Responsibility
Manifest author	Defines the intended application
Manifest publisher	Publishes an exact definition
Adoption authority	Selects a definition for an organisation or deployment
Qualification authority	Accepts implementation evidence
Deployment authority	Authorises deployment
Operation authority	Authorises a particular state transition
Beneficiary	Holds entitlement-based rights
Researcher	Examines evidence and produces findings
Ratification authority	Accepts conclusions under defined policy

Several roles may be held by the same principal if permitted by policy. Their permissions must not be conflated.
8.2 Protected withdrawal authority
Operation	Required authority
Create proposal	Application-defined proposer
Validate allocation	Qualified verification mechanism
Authorise funding	Applicable funding authority
Fund	Depositor or authorised funding mechanism
Activate	Approved activation policy
Beneficiary withdrawal	Committed entitlement and applicable contract rules
Pre-activation cancellation	Depositor or applicable cancellation authority
Recovery	Applicable recovery policy
Research ratification	Eligible independent researchers

This should preserve the existing separation between funding, activation and beneficiary withdrawal.

In particular, a permissionless beneficiary withdrawal after activation should not acquire a new dependency on researcher approval, the original depositor or Safe governance unless the adopted economic contract explicitly requires it.
8.3 Operation-specific dependency qualification
Different operations may have different mandatory dependencies.
Dependency	Funding	Activation	Beneficiary withdrawal
Settlement contract	Required	Required	Required
Token contract	Required	Profile-dependent	Required
Funding authority	Required	Not inherently	Not inherently
Activation authority	Not inherently	Required	Not inherently
Allocation proof admission	Profile-dependent	Required by proof-protected profile	Not necessarily
Research ratification	Only if required by adopted policy	Only if required by adopted policy	Not inherently

This table is illustrative. The authoritative dependency sets must be derived from the existing operation qualification policies.

A dependency invalidation should block the operations that rely upon it, not indiscriminately freeze every operation in the application.

9. Canonical operations and execution binding
The application must reuse existing canonical operation and transition identities.
9.1 Prospective operation
A proposed operation must bind the applicable identities before execution.

Illustrative logical representation:
operation:
  id: withdrawal/alice/001

  instance-root: sha256:INSTANCE
  composition-root: sha256:COMPOSITION

  operation-kind: beneficiary-withdrawal
  resource-key: sha256:SETTLEMENT_RESOURCE

  intent-root: sha256:INTENT
  expected-predecessor-root: sha256:STATE_004

  deployment-root: sha256:DEPLOYMENT
  authority-evidence-root: sha256:AUTHORITY


These bindings should be incorporated into the existing operation envelope or authenticated companion artifact rather than introduce a competing canonical operation format.
9.2 Authoritative execution boundary
Before any consequential transition, the authoritative executor must establish:
1. The instance and composition are compatible with the actual operation.
2. The relevant operation is permitted under the selected policy.
3. Mandatory current dependencies and preconditions are satisfied.
4. The intent is bound to the exact resource and deployment.
5. The expected predecessor and fence remain valid.
6. Effects are derived from the authoritative state.
7. The operation commits through the existing atomic transition boundary.
For an EVM operation, the actual protected contract or mandatory dispatch path must enforce preventative requirements.

A subsequent PRF evidence record cannot compensate for an execution path that bypassed required on-chain enforcement.
9.3 Fencing and contention
Manifest instances must not introduce independent locks for the same underlying resource.

For example:
Withdrawal operation
Resource version 4

Competing cancellation
Resource version 4



Shared authoritative resource fence

One commits
Resource version 5

Stale attempt rejected
Re-evaluation required



Plain text: Two otherwise eligible competing operations reference version 4 of the same resource. One commits version 5. The other must re-evaluate against the new authoritative state.

The outcome depends on domain-specific eligibility and transition rules.

This is already the intended responsibility of PRF's canonical transition boundary. The manifest must preserve it.
9.4 Idempotency
An exact retry must not produce additional economic effects.
Situation	Required behaviour
Same committed operation and intent	Return or verify the existing result
Same operation identity with conflicting intent	Reject identity conflict
Unknown transaction outcome	Reconcile before resubmission
Stale predecessor	Reject or re-evaluate under existing policy
Failed transaction	No fabricated successful effect
New valid operation	Evaluate against current state

A manifest-level replay identifier cannot replace contract-level duplicate-claim protection.

10. Progression
Progression describes the application as a sequence of actual or modelled transitions from its starting statement.

This is semantic application progression. Operational checkpoint frequency, retained computation results and resumption of unfinished execution work are governed by PRF Execution Foundation V1 and do not, by themselves, advance application state.

It must be possible to reconstruct every material prefix of that progression.
10.1 Progression is not a workflow status
The following must remain separate:
Property	Meaning
Operational progress	A process has reached a particular stage
Semantic progression	Application state has changed according to its rules
Authoritative progression	The change has committed in the authoritative state
Observed progression	Evidence establishes that the change occurred
Verified progression	Independent reconstruction establishes consistency

A UI displaying “withdrawal complete” is not evidence that a withdrawal occurred.
10.2 Progression records
Reuse canonical state transitions and receipts.

The application-level progression view should derive:
Application instance
Starting statement
    |
    +-- Operation 1
    |     Predecessor
    |     Authority
    |     Derived effects
    |     Successor
    |     Receipt
    |
    +-- Operation 2
    |     Predecessor
    |     Authority
    |     Derived effects
    |     Successor
    |     Receipt
    |
    +-- Current statement


Rejected, reverted and pending attempts may be retained as evidence, but they do not advance the authoritative semantic state.

For applications spanning independent resources, progression must preserve the applicable per-resource ordering and causal relationships rather than manufacture a global atomic sequence.
10.3 Per-prefix validation
At every material progression point, the applicable requirements should be independently examinable.

For protected withdrawals, this includes:
- Conservation of economic resources.
- Cumulative withdrawal bounds.
- Remaining entitlement integrity.
- No duplicate claim consumption.
- Correct accounting of realised effects.
- Preservation of restricted resources.
- Correct authority and predecessor binding.
This should reuse the existing Validation Hardening work on per-prefix pro-rata economic progression.

11. Reference application — Protected pro-rata withdrawal
Consider the starting statement from Section 6.

Three claimants request 100 units in total, while 70 units are available for distribution.
11.1 Application progression
Interactive reference execution · Modelled, not a live transactionStarting statement

1 / 6
100 requested; 70 available for allocation
Allocated0

Funded, unpaid0

Actually paid0


Alice

0 paid / 50 requested






Bob

0 paid / 30 requested






Carol

0 paid / 20 requested







Paid

Allocated, unpaid

Not allocated


Resource conservation

70 + 0 + 0 = 70

Outstanding original requests

100

 PreviousNext operation 
Reset progression
This illustrates a key distinction: allocation, funding, activation and actual payment are different economic facts.

The original instance remains unchanged while its state and accounting statements progress.
Plain-text progression
Stage	Allocated	Funded, unpaid	Paid	Not yet funded
Starting statement	0	0	0	70
Allocation	70	0	0	70
Funding and activation	70	70	0	0
Alice withdraws	70	35	35	0
Bob withdraws	70	14	56	0
Carol withdraws	70	0	70	0

The model combines funding and activation into one displayed milestone for simplicity. Actual execution must preserve them as separate operations wherever the adopted settlement lifecycle requires this.
11.2 Allocation statement
allocation-statement:
  instance-root: sha256:INSTANCE
  starting-statement-root: sha256:START

  allocations:
    alice: 35
    bob: 21
    carol: 14

  total-allocated: 70
  total-unmet: 30

  allocation-result-root: sha256:ALLOCATION
  allocation-binding-root: sha256:BINDING


This establishes the calculated allocation, not actual payments.

The existing AllocationBindingV1 should establish the binding to the correct application context.

The underlying allocator must retain responsibility for validating rounding, tie-breaking, redistribution, capacity bounds and conservation.

12. Accounting and realised statements
A realised statement describes what has actually occurred within the selected execution class and evidence boundary.

It must be derived from the canonical starting basis and verified progression.
12.1 Distinct economic statements
Statement	What it establishes
Starting statement	Initial requests, resources and obligations
Allocation statement	Calculated distribution
Funding statement	Resources committed to the application
Entitlement statement	Rights established under the applicable policy
Progression statement	Economic position after a particular prefix
Realised statement	Actual or modelled economic effects, explicitly classified
Recovery starting statement	Basis for a subsequent recovery operation
Closure statement	Final position under the applicable closure policy

The framework should reuse existing canonical statement types wherever available.
12.2 Realised withdrawal statement
Realised withdrawal statement
Illustrative outcome after all activated entitlements have been withdrawnClaimant	Requested	Paid	Unmet
Alice	50	35	15
Bob	30	21	9
Carol	20	14	6
Total	100	70	30


Activated entitlements remaining

0

Settlement resources remaining

0

Original requests unmet

30

Distribution completed

Yes

All original obligations extinguished

Not established


Plain-text equivalent: All 70 allocated units have been paid. No activated entitlement remains unpaid. However, 30 units of the original requests remain unmet.

Successful completion of a distribution is not necessarily complete economic settlement.

The outstanding amount must be classified according to the applicable policy. It could represent deferred obligations, extinguished claims following an authorised disposition, or unresolved liabilities.

The manifest must not determine that classification solely from the numerical shortfall.
12.3 Derivational accounting
Realised statements must be derived rather than independently asserted.

Conceptually:
\[
S_n = \operatorname{Fold}(S_0,T_1,\ldots,T_n)
\]

Where:
- \(S_0\) is the validated starting state.
- \(T_1,\ldots,T_n\) are verified applicable transitions.
- \(S_n\) is the reconstructed state at the selected cutoff.
For the simple withdrawal example:
\[
100 = 70 + 30
\]

Original requests equal realised payments plus unmet requests.

This is not a universal accounting equation for every financial application. More complex profiles must account for authorised fees, restricted resources, new liabilities, losses, cancellations and other economic consequences.

13. Recovery
Recovery must be treated as an explicit economic progression, not an adjustment to the original allocation history.
13.1 Recovery starting statement
A recovery operation should bind:
Element	Responsibility
Parent application	Original economic context
Parent realised statement	Established previous outcome
Outstanding obligations	Remaining eligible claims
New resources	Available recovery capacity
Restrictions	Permitted use of those resources
Recovery policy	Applicable distribution rules
Authority	Permission to execute recovery
Evidence cutoff	Exact basis for the recovery

recovery-starting-statement:
  parent-instance-root: sha256:INSTANCE
  parent-realised-statement-root: sha256:REALISED

  outstanding:
    alice: 15
    bob: 9
    carol: 6

  new-available-resources: 10
  recovery-policy-root: sha256:RECOVERY_POLICY


13.2 Example recovery
Suppose ten additional unrestricted units become available and the adopted policy distributes them proportionally across the remaining equal-priority eligible claims.
Recovery allocation
Illustrative proportional recovery · 10 additional unitsClaimant	Before	Recovery	After
Alice	15	5	10
Bob	9	3	6
Carol	6	2	4
Total	30	10	20

Cumulative payment after successful recovery executionOriginal 70

10

20 unmet




The recovery allocation is 5 units to Alice, 3 to Bob and 2 to Carol. Once all three transfers are executed successfully, cumulative payments are 80 units and 20 remain unmet.

The recovery must not:
- Recalculate historical payments as though they had never occurred.
- Reopen consumed entitlements.
- Distribute restricted funds outside their permitted scope.
- Change original claim priority without applicable authority.
- Count the same recovery resources more than once.
Recovery may use a child application instance or an existing authorised lifecycle continuation. The domain profile determines which is appropriate.

V1 does not require a new generic recovery engine.

14. Cancellation, failure and resubmission
Applications must account for unsuccessful execution paths.
Event	Required treatment
Invalid starting statement	Block affected operations
Insufficient funding	Remain unactivated where full funding is required
Failed transfer	No successful payment recorded
Stale authority evidence	Reject or obtain new authority
Stale predecessor	Re-evaluate against current state
Cancellation before activation	Apply existing cancellation and refund policy
Cancellation after irreversible effects	Preserve realised effects; apply permitted remaining transitions
Temporary infrastructure failure	Reconcile before retrying
Dependency invalidation	Block affected operations
Reorganisation of observed chain state	Reassess affected observations and current conclusions

A failed or rejected operation can be important forensic evidence even though it did not change economic state.
14.1 Cancellation is not deletion
An application that is cancelled must remain independently examinable.

Its history should preserve:
- Original starting circumstances.
- Actions attempted and completed.
- Reason and authority for cancellation.
- Released or refunded resources.
- Remaining obligations.
- Evidence of terminal consequences.
Reuse the existing cancellation and resubmission machinery.

15. Outcomes and closure
The framework must distinguish an outcome from the operation that produced it.

For example:
Operation:
  Alice withdraws

Economic effect:
  35 units transferred

Outcome:
  Alice's activated entitlement fully consumed

Application-level consequence:
  15 units of original request remain unmet


Each is a different proposition requiring an appropriate evidentiary basis.
15.1 Outcome classification
Outcome	Example
Calculated	Pro-rata allocation produced
Authorised	Funding permission granted
Executed	Token transfer committed
Observed	Transfer independently reconstructed
Economic	Activated entitlement extinguished
Assurance	Invariant evaluation passed
Research	Conclusion independently reproduced
Accepted	Ratification requirements satisfied
Terminal	Applicable closure criteria established

These are conceptual distinctions, not a proposed replacement for the existing Application Outcomes V1 vocabulary.
15.2 Closure requirements
Closure must be derived under the selected use-case and closure policy.

For an economic application, closure may require:
- All mandatory terminal operations completed.
- All activated entitlements settled or otherwise validly disposed.
- Custodied resources accounted for.
- Required recovery obligations established.
- No unresolved mandatory economic discrepancies.
- Applicable final evidence retained.
For a research application, closure may require valid dispositions of material challenges, sufficient independent approvals and disposition of associated bonds.

The framework must support scoped closure.
Closure scope	Example
Allocation closure	Allocation result finalised
Distribution closure	All activated entitlements consumed
Economic closure	Applicable outstanding obligations resolved
Research closure	Required challenge dispositions established
Assurance closure	Required examination and acceptance completed

An application can be distribution-closed but economically unresolved.

A signed assertion of closure must not substitute for independent derivation.

16. Secondary application — Researcher ratification
The same application and execution architecture must support non-financial use-cases.
16.1 Research application instance
instance:
  id: research/protected-withdrawal-001

  manifest-root: sha256:RESEARCH_MANIFEST
  composition-root: sha256:RESEARCH_COMPOSITION

  starting-statement:
    subject-root: sha256:WITHDRAWAL_CANDIDATE
    evidence-root: sha256:WITHDRAWAL_EVIDENCE
    question-root: sha256:RESEARCH_QUESTION

  policies:
    independence-root: sha256:INDEPENDENCE
    acceptance-root: sha256:ACCEPTANCE
    challenge-root: sha256:CHALLENGE_POLICY


16.2 Research progression
1

Research starting statement
Exact candidate, question and retained evidence



2

Investigation
Evaluate evidence and reproduce findings



3

Conclusion
Publish a scoped researcher conclusion



4

Challenge
Submit counterargument, evidence and bond where required



5

Disposition
Evaluate challenge under the applicable policy



6

Ratification
Establish sufficient independent agreement



7

Closure
Account for decisions, obligations and bond dispositions


Plain text: Starting statement → Investigation → Conclusion → Challenge → Disposition → Ratification → Closure.

This is an illustrative research progression; challenge rounds may repeat, and the adopted policy determines when ratification is permitted.
16.3 Research execution consequences
A research challenge may have both assurance and economic consequences.
Assurance consequence	Economic consequence
Finding upheld	Bond returned or other authorised disposition
Finding overturned	Applicable reward or bond disposition
Challenge dismissed	Potential bond slashing
Challenge inconclusive	Bond remains subject to applicable policy
Ratification achieved	Acceptance certificate produced
Ratification not achieved	No false acceptance recorded

The precise economic consequences are determined by the existing application-specific appeal-bond policy.

This demonstrates why the same application boundary should support both the Economic Core and Assurance Core. Research can itself involve custody, incentives, accounting, progression and closure.

17. Forensic evidence
Every material application transition should be independently examinable through existing PRF forensic capabilities.
17.1 Minimum forensic questions
A researcher should be able to determine:
Question	Evidence
What was supposed to happen?	Manifest and composition
What were the initial circumstances?	Starting statement
Who could perform the operation?	Authority policy and evidence
What was requested?	Canonical operation intent
What state was affected?	Resource and predecessor identity
What actually happened?	Transition, receipt and observation
Was the operation valid?	Independent verification
Were requirements satisfied?	Invariant evaluation
What remains outstanding?	Realised and recovery statements
Was the application properly closed?	Closure derivation

17.2 EVM evidence
For live smart-contract operations, the application evidence should bind the relevant chain and deployment identity, transaction identity, receipt and canonical block observation.

Where intermediate effects matter, additional trace or state-delta evidence may be required by the selected verification profile.

A transaction receipt with a successful status is not by itself sufficient evidence of all claimed economic effects.

Likewise, a sampled execution trace must not be represented as a consensus commitment to every intermediate state.

Reuse existing PRF EVM observation and forensic evidence mechanisms.

18. Application inspection and developer experience
Developers and researchers should be able to inspect an application without manually reconstructing dozens of low-level artifacts.
Illustrative generated application viewProtected Withdrawal — Batch 001
Manifest V1 · Modelled instance · Reference execution
Original requests100

Cumulative paid80

Outstanding20

Restricted balance0



Manifest identity

Resolved

Starting statement

Model validated

Initial allocation

Completed

Initial distribution

Completed

Recovery distribution

Completed

Economic closure

Outstanding obligations

Independent research

Not evaluated

Live execution

Not established


This view must be derived from the canonical application artifacts. It is not another authority over application state.

A plain-text equivalent would report 100 originally requested, 80 cumulatively paid in the reference model, 20 outstanding, completed initial and recovery distributions, and economic closure not established.
18.1 CLI
Extend the existing manifest and application command families.

Proposed forms:
prf application create \
  --manifest protected-withdrawal.edn \
  --starting-statement starting.edn


prf application validate \
  --input instance.edn


prf application show \
  --input instance.edn


prf application progression \
  --input instance.edn


prf application accounting \
  --input instance.edn


prf application verify \
  --input instance.edn


prf application closure \
  --input instance.edn


Actual execution should use existing domain operation entry points, simulation commands and protected contract interfaces.

A generic application execution command should not become an unrestricted dispatcher capable of bypassing operation-specific authority.

19. Minimal implementation interface
A narrow integration interface should be sufficient.

Illustrative Clojure:
(build-application-instance
  resolved-composition
  starting-statement
  instance-context)

(validate-application-instance
  instance
  trusted-context)

(bind-application-operation
  instance
  canonical-operation)

(verify-application-progression
  instance
  transition-evidence
  trusted-context)

(derive-realised-statement
  instance
  verified-progression)

(evaluate-application-closure
  instance
  verified-progression
  closure-policy)


These functions should delegate to the existing domain-specific implementations.

Do not introduce generic placeholders that return successful validation without establishing the underlying domain proposition.
19.1 Persistence
The application-instance definition and its associated evidence may be stored through existing canonical artifact and publication infrastructure.

Authoritative state remains owned by the relevant domain:
Domain	Authoritative state
Smart-contract application	Relevant deployed contract state
Governed off-chain application	Qualified transactional state store
Simulation	Model state within the simulation
Research	Existing authenticated research and decision records
Manifest publication	Existing registry and publication authority

The application layer may provide derived read models.

It must not create a second source of economic or assurance truth.

20. Mandatory invariants
ID	Invariant
MAE-I01	Application identity binds exact manifest and composition
MAE-I02	Separate application occurrences remain distinguishable
MAE-I03	Progression does not mutate initial instance identity
MAE-I04	Starting statements bind exact scope and initial conditions
MAE-I05	Missing mandatory starting requirements block affected execution
MAE-I06	Instance parameters cannot weaken normative requirements
MAE-I07	Simulation and authoritative execution remain distinguishable
MAE-I08	Each consequential operation requires applicable authority
MAE-I09	Operation identity binds the correct application context
MAE-I10	Competing operations on the same resource share its authoritative fence
MAE-I11	Exact retries do not duplicate economic effects
MAE-I12	Failed transitions do not produce fabricated realised effects
MAE-I13	Authoritative progression preserves predecessor continuity
MAE-I14	Applicable invariants hold at required progression boundaries
MAE-I15	Realised statements derive from verified effects
MAE-I16	Outstanding obligations remain explicitly accounted for
MAE-I17	Recovery binds the applicable parent economic position
MAE-I18	Cancellation preserves historical and irreversible effects
MAE-I19	Closure is independently derived under applicable policy
MAE-I20	Dependency invalidation affects the operations that rely upon it
MAE-I21	Publication, ratification and operation authority remain distinct
MAE-I22	Independent verification does not trust producer success flags


21. Qualification scenarios and adversarial modelling
The reference implementation must demonstrate both ordinary progression and adversarial behaviour.
ID	Scenario	Expected result
MAE-S01	Create instance from resolved withdrawal manifest	Valid exact identity
MAE-S02	Create two separate batches with identical amounts	Distinct occurrences
MAE-S03	Retry creation of same batch	No duplicate obligations
MAE-S04	Change a permitted instance parameter	New applicable instance root
MAE-S05	Override mandatory economic policy	Reject
MAE-S06	Omit an eligible claimant	Completeness check fails or remains unresolved
MAE-S07	Substitute token or deployment	Reject context mismatch
MAE-S08	Use expired starting observation	Block dependent operation
MAE-S09	Compute allocation for 100 requested and 70 available	Correct policy-derived result
MAE-S10	Attempt activation with insufficient funding	Reject under full-funding policy
MAE-S11	Activate without required authority	Reject
MAE-S12	Withdraw in every claimant order	Exact entitlement preservation
MAE-S13	Repeat a completed withdrawal	No duplicate payment
MAE-S14	Simulate failed token transfer	No false successful effect
MAE-S15	Race two competing transitions	Authoritative fencing preserved
MAE-S16	Retry after lost response	Recover original result safely
MAE-S17	Submit stale predecessor	Reject or require re-evaluation
MAE-S18	Substitute a transition receipt	Independent verification fails
MAE-S19	Invalidate activation dependency	Affected activation blocked
MAE-S20	Withdraw after activation without unnecessary former authority	Succeeds where adopted contract permits
MAE-S21	Add recovery resources	Correct parent-relative recovery
MAE-S22	Attempt to use restricted recovery funds incorrectly	Reject
MAE-S23	Cancel before activation	Correct authorised disposition
MAE-S24	Cancel after irreversible transfers	Historical effects retained
MAE-S25	Claim complete settlement despite unmet obligations	Reject unsupported closure
MAE-S26	Relabel simulation evidence as live evidence	Reject
MAE-S27	Execute researcher challenge and disposition	Correct assurance and bond consequences
MAE-S28	Duplicate or ineligible researcher approvals	Acceptance not established
MAE-S29	Reconstruct progression in a fresh process	Identical applicable statements
MAE-S30	Change manifest after execution	Existing history retains original meaning

Use the existing simulator and adversarial modelling machinery to generate ordering variations, resource shortfalls, policy changes, competing transitions, invalid authority and recovery scenarios.

Actual execution qualification must additionally exercise the real authoritative boundary. Passing simulator tests alone is insufficient.

22. Implementation work packages
Keep the work narrowly scoped to the manifest integration.
ID	Work package	Estimate
MAE-01	Freeze instance identity and existing artifact reuse boundaries	0.5 day
MAE-02	Starting statement and parameter binding	0.5–1 day
MAE-03	Authority and canonical operation integration	1–1.5 days
MAE-04	Progression and transition evidence integration	0.5–1 day
MAE-05	Realised accounting, recovery and closure integration	1–1.5 days
MAE-06	Simulation and researcher application integration	0.5–1 day
MAE-07	Inspection, independent verification and qualification	1–1.5 days

22.1 Dependencies
Manifest Resolution and Composition


MAE-01 — Instance identity


MAE-02 — Starting statement


MAE-03
Authority and operations

MAE-06
Simulation integration preparation



MAE-04 — Progression


MAE-05 — Accounting and closure


MAE-07 — Independent qualification


Plain-text dependencies:
MRC -> MAE-01 -> MAE-02
MAE-02 -> MAE-03 -> MAE-04 -> MAE-05
MAE-02 -> MAE-06 preparation
MAE-04 + MAE-05 -> MAE-06 completion
MAE-05 + MAE-06 -> MAE-07


Minimal simulation-first iteration2–3 days
Instance binding, starting statement and one reference progression
Full integration scope5–8 days
Assuming qualified reusable dependencies


These are estimates of additional integration engineering, excluding unfinished settlement, normative enforcement, network, research and other foundational work.
22.2 Existing workstream alignment
Existing workstream	Reuse
Manifest Resolution and Composition	Exact application definition
NCF-09	Mandatory invariant enforcement
Validation Hardening	Starting statements and per-prefix progression
Economic Reference Use Cases	Withdrawal, cancellation and settlement semantics
Economic and Assurance Simulation	Simulation and adversarial modelling
Application Outcomes	Outcome evaluation
Researcher Interaction	Challenges and research progression
Application-Specific Appeal Bond	Economic consequences of challenges
Resolution Lifecycle and Closure	Dispositions and closure
Dependency Qualification	Operation-specific current applicability

Do not create MAE tasks that duplicate implementation already assigned to these workstreams.

23. Repository structure
Proposed minimal structure, subject to the reuse inventory:
docs/specs/
  PRF_MANIFEST_APPLICATION_AND_EXECUTION_V1.md

src/resolver_sim/application/
  instance.clj
  progression.clj
  verification.clj

examples/applications/
  protected-withdrawal/
    instance.edn
    starting-statement.edn

  researcher-ratification/
    instance.edn
    starting-statement.edn

test/resolver_sim/application/
  instance_test.clj
  progression_test.clj
  verification_test.clj


Existing application contexts, accounting, authority, transition and evidence packages retain ownership of their semantics.

Current Manifest V1 integration can add the exact manifest root and resolved-composition root to a canonical benchmark run's content-committed `manifest/run.json`. The benchmark command labels this pair as caller-supplied roots only; it does not resolve the manifest or assert that the roots are valid together. Research execution and ratification can bind these roots in their own domain artifacts. This optional provenance is not an application-instance artifact and does not satisfy the full progression criteria below.

A new namespace should only be introduced where existing application-level code cannot reasonably accommodate the required binding.
24. Acceptance criteria
V1 is complete when an independent developer or researcher can:
- [ ] Create an application instance from a verified resolved manifest composition.
- [ ] Validate its starting statement and permitted parameters.
- [ ] Distinguish separate occurrences and exact retries.
- [ ] Execute the supported simulation against the exact instance.
- [ ] Bind actual protected withdrawal operations to the same applicable definition and appropriate authoritative instance.
- [ ] Independently verify authority, operation identity, predecessor continuity and realised effects.
- [ ] Reconstruct the accounting statement at every material progression point.
- [ ] Demonstrate withdrawal, failure, retry, cancellation where permitted, and recovery.
- [ ] Distinguish distribution completion from economic closure.
- [ ] Demonstrate application of the same integration contract to researcher ratification.
- [ ] Reject substituted, incomplete, stale and unauthorised execution evidence.
- [ ] Reproduce the final applicable statements in a fresh verification process.
- [ ] Preserve all existing historical artifact identities and verification behaviour.
A local authoritative execution environment is sufficient for initial qualification.

Base Sepolia and mainnet deployment remain separate deployment gates. Unsupported execution paths must remain explicitly blocked rather than simulated and reported as operational.

25. Explicitly out of scope
Excluded	Reason
New economic execution engine	Reuse existing domain execution
New authoritative state store	Preserve existing resource ownership
New allocator	Reuse qualified pro-rata primitive
New accounting system	Reuse canonical accounting
New governance system	Reuse operation authority
New transition receipt format	Reuse canonical transitions
General-purpose workflow orchestration	Existing use-case lifecycle suffices
Distributed atomic execution	Beyond V1 requirements
New research consensus engine	Reuse ratification
Automated legal compliance determination	Requires external interpretation and authority

26. Architectural result
The normative manifest architecture separates responsibilities as follows. The Multi-Actor Settlement Reference-Case Annex is illustrative and does not add an architectural layer.
Specification	Question answered
PRF Manifest V1	What is this application intended to do?
Manifest Resolution and Composition V1	What exactly does it consist of, and what must it satisfy?
Manifest Application and Execution V1	How is it applied, what happens, and what is the resulting state?
Manifest Assurance and Qualification V1	How do we establish confidence that it behaves correctly?
PRF Execution Foundation V1	How is computational work checkpointed, recovered and examined?

The resulting architecture should enable PRF applications to be defined once, applied repeatedly, simulated adversarially, executed within qualified authority boundaries and independently investigated.

Definition → Composition → Application → Execution → Outcomes → Assurance

That progression should become a common foundation across financial mechanisms, researcher interactions, regulatory assurance and future PRF applications.
