PRF Manifest Resolution and Composition V1
Exact Dependencies, Compatibility, Invariant Inheritance and Verifiable Composition
Proposed specification: docs/specs/PRF_MANIFEST_RESOLUTION_AND_COMPOSITION_V1.md

Status: Proposed implementation contract
Depends on: PRF Manifest V1
Primary reference application: Protected pro-rata withdrawal
Secondary reference application: Independent researcher ratification
1. Purpose
PRF Manifest Resolution and Composition defines how independently authored concepts, use-cases, capabilities, policies, invariants and other manifests are resolved and combined into a coherent, independently verifiable application.

It enables developers and researchers to answer:
- What exactly does this application depend upon?
- Are its constituent capabilities compatible?
- Which invariants and obligations must the application preserve?
- Has anything been omitted, substituted or weakened?
- Can another researcher independently reconstruct the same composition?
- What is affected when a dependency changes?
The objective is to make composition verifiable, rather than merely configurable.
Approach
- Reuse existing PRF resolution, composition, canonical hashing and capability infrastructure.
- Introduce only the missing manifest-level resolution and dependency closure semantics.
- Qualify the implementation through protected withdrawals and researcher ratification, demonstrating reuse across economic and assurance applications.
2. Architectural boundary
Concept catalogue


Use-cases


Capabilities


Policies


Invariants


Other manifests




PRF Manifest
Declared references and intended application

Resolution and Composition
Resolve exact identities

Derive dependency closure

Examine compatibility

Derive mandatory invariants

Compile composition

Produce reproducible commitment



Resolved composition
Exact dependencies · Required obligations · Composition plan · Root

Economic execution
Application and operations

Assurance execution
Simulation and research



Plain-text equivalent:
Concepts + Use-cases + Capabilities
+ Policies + Invariants + Other manifests
              |
         PRF Manifest
              |
    Resolution and Composition
              |
    Resolved Composition Root
              |
 Economic Execution / Assurance Execution


Resolution and composition do not execute the application, establish legal compliance, grant authority or prove that its invariants hold at runtime.

They establish the exact application definition against which those subsequent activities can be performed.
3. Design principles
Principle	Requirement
Single source of truth	Definitions remain in their existing authoritative packages
Explicit selection	No implicit discovery or fallback to the latest version
Exact identity	All resolved references bind immutable content roots
Determinism	Independent resolution produces identical canonical results
Composability	Independently authored definitions can be combined
Non-weakening	Composition cannot silently remove mandatory requirements
Independent ownership	Organisations retain authority over their definitions
Fail closed	Missing mandatory dependencies prevent qualification
Historical stability	New releases do not reinterpret existing compositions
Minimal implementation	Reuse existing PRF components rather than introduce parallel systems

V1 should not introduce another programming language, generic dependency package manager, execution engine or governance mechanism.

4. Existing implementation to reuse
Based on the previous PRF repository review, the following components provide the foundations.
Existing component	Responsibility
Concept bundle loader	Concept catalogue and dependency identity
ConceptCatalogueV1.sol	On-chain concept commitments
Use-case registry	Explicit use-case resolution
Extension manifests	Capability and package identity
Extension registry	Capability registration and selection
Composition contracts	Capability compatibility
Existing composition compiler	Composition validation and compilation
Application bindings	Actual invocation and sequence evidence
Canonical hashing	Deterministic artifact identity
PrfRegistry.sol	Publication and authoritative revision selection
NCF-05	Normative concept and use-case composition

The implementation must first establish which of these capabilities are reusable as-is, which require narrow adapters, and which remain incomplete.

In particular, existing use-case application bindings represent actual capability invocations. They must not be repurposed as prospective composition plans.
5. Semantic model
The following distinctions are fundamental.
Object	Meaning
Definition	What something means
Reference	Which exact definition is selected
Relationship	How definitions relate
Composition	How selected definitions work together
Resolution	Establishing the exact constituent artifacts
Obligation	A requirement that must be satisfied
Composition plan	A validated prospective arrangement of capabilities
Application instance	A particular application of the composition
Invocation	An actual capability execution
Outcome	The result of execution or evaluation

For example, pro-rata fairness is a concept. A deterministic allocator is a capability. Conservation is an invariant. Protected withdrawal is a use-case. Their combination constitutes an application composition.

These objects should remain separately identifiable.
5.1 Definition versus implementation
A concept may have multiple valid implementations.
Pro-rata fairness
Concept definition

Clojure allocator
Implementation

Rust allocator
Implementation

Solidity allocator
Implementation



Common requirements
Conservation · Proportionality · Capacity bounds · Determinism

Plain text: One concept → multiple candidate implementations → common normative requirements.

Each implementation may be independently qualified against the same requirements.

Equivalent intended semantics must not be confused with identical implementation identity or established behavioural equivalence.

6. Manifest references
6.1 Canonical reference structure
Reuse the reference structure introduced in PRF Manifest V1.
{:ref/role   :capability
 :ref/id     :prf/pro-rata-allocation
 :ref/schema :prf/capability-descriptor.v1
 :ref/root   "sha256:CAPABILITY_ROOT"}


Each reference must identify the role, logical identity, schema and exact content root.

For capabilities, resolution must additionally establish the existing capability kind, version and contract version from the authenticated descriptor. These need not be duplicated in the manifest if the descriptor root already commits them.

All hash placeholders and new schema identifiers in this specification are illustrative until the implementation freeze.
6.2 Reference resolution
A reference is resolved only when:
1. The referenced artifact can be retrieved.
2. Its canonical content root is independently recomputed.
3. Its logical identity and schema agree with the reference.
4. Its artifact-specific validation succeeds.
5. Its use is permitted within the requested resolution context.
A successful hash comparison alone is insufficient.

For example, a correctly hashed allocation descriptor cannot satisfy a reference requiring an evidence verifier.
6.3 Authoring versus sealed references
Human-readable authoring may use names or locally configured aliases.
concepts:
  - allocation/pro-rata-fairness
  - allocation/shortfall

use-case: prf/protected-withdrawal


However, the sealed manifest must resolve those names to exact identities.
concepts:
  - id: allocation/pro-rata-fairness
    root: sha256:FAIRNESS_DEFINITION

  - id: allocation/shortfall
    root: sha256:SHORTFALL_DEFINITION

use-case:
  id: prf/protected-withdrawal
  root: sha256:WITHDRAWAL_DEFINITION


Aliases are an authoring convenience only.

An unresolved alias must never participate in a sealed or executable composition.

7. Concept catalogue resolution
The existing minimal Solidity concept catalogue fits directly into this specification.
7.1 Resolution requirements
When a manifest references a concept from the catalogue, PRF must establish:
Check	Requirement
Catalogue identity	Matches the pinned catalogue root
Concept identity	Concept ID exists within the catalogue
Definition identity	Definition hash matches the selected concept
Content integrity	Retrieved definition reproduces its committed hash
Schema compatibility	Definition can be interpreted under the selected profile
Normative status	Explanatory and enforceable definitions remain distinguishable

Example:
{:ref/role   :concept
 :ref/id     :allocation/pro-rata-fairness
 :ref/schema :prf/concept-definition.v1
 :ref/root   "sha256:FAIRNESS"

 :ref/catalogue-root "sha256:CATALOGUE"}


The catalogue-root field is a proposed concept-specific extension to the common reference contract. Its exact representation should be frozen alongside Manifest V1.

The existing Solidity catalogue can be used to verify that a concept identity and definition commitment belong to the pinned catalogue.

The index of a concept must not become its semantic identity.
7.2 External catalogues
An application may compose concepts from multiple independently owned catalogues.
PRF Foundation Catalogue
    ├── Pro-rata fairness
    └── Conservation

Stablecoin Concepts Catalogue
    ├── Redemption entitlement
    └── Reserve adequacy

Organisation Catalogue
    ├── Customer withdrawal policy
    └── Recovery obligations


Composition must preserve each definition's identity, origin and normative status.

No Foundation-level approval is implicitly required to publish or examine external concepts. Adoption and enforcement remain governed by the application's selected authority policy.

8. Relationships and dependency semantics
Relationships are important because they determine how composition affects obligations.

V1 should distinguish a small number of relationship types.
Relationship	Meaning	Effect
:requires	A mandatory dependency	Included in dependency closure
:uses	Selects a constituent for the application	Included in dependency closure
:imports	Incorporates another manifest	Resolves its declared composition and obligations
:implements	Capability claims to realise a definition	Requires appropriate qualification evidence
:constrains	A normative requirement restricts behaviour	Derives an applicable obligation
:related-to	Explanatory semantic relationship	No automatic enforcement

These are proposed semantics. Existing equivalent relationships should be reused rather than renamed or duplicated.
Example
relationships:

  - subject: protected-withdrawal
    relationship: requires
    object: pro-rata-allocation

  - subject: pro-rata-allocation
    relationship: constrains
    object: conservation

  - subject: shortfall
    relationship: related-to
    object: solvency


In this example, conservation is a normative obligation on the allocation. The relationship between shortfall and solvency is explanatory unless separately defined as normative.

A relationship must not introduce execution authority merely by being declared.
8.1 Composition and descriptive relationships
Not every relationship between concepts should influence execution.

For example:
Relationship	Consequence
Shortfall is related to liquidity	Explanatory
Allocation requires conservation	Mandatory
Withdrawal requires an entitlement	Mandatory
Researcher independence constrains ratification	Mandatory
Researchers have collaborated previously	Evidence input to independence evaluation
Privacy policy restricts evidence disclosure	Mandatory within applicable scope

This distinction prevents the entire concept catalogue from becoming an implicit executable dependency graph.

9. Dependency closure
9.1 Definition
The dependency closure is the complete set of exact artifacts required to interpret and compile the selected manifest.

It includes direct dependencies and all transitive mandatory dependencies.

For example:
Illustrative dependency graph. Shared dependencies are resolved once but retain every relevant relationship.
Plain-text equivalent:
Protected withdrawal
  ├── Allocation
  │     ├── Pro-rata policy
  │     └── Conservation
  ├── Withdrawal
  │     └── Conservation
  └── Recovery
        └── Accounting

Conservation and Accounting
  └── Forensic evidence requirements


9.2 Closure requirements
The resolver must:
- Start from the exact sealed manifest references.
- Retrieve and validate each referenced artifact.
- Derive mandatory dependencies from those authenticated artifacts.
- Traverse their transitive dependencies.
- Preserve typed relationships and their origins.
- Detect missing artifacts, conflicts and prohibited cycles.
- Produce a deterministic closure commitment.
The caller must not supply a dependency list as authoritative proof of completeness.
9.3 Conflict handling
If two dependencies require different definitions under the same semantic role, the resolver must not silently select one.
Situation	Result
Same identity and exact root	Deduplicate
Same identity, different roots, same binding role	Reject as ambiguous
Different versions in explicitly isolated compatible scopes	Permit if composition contract allows
Mandatory dependency missing	Unresolved
Unsupported mandatory schema	Reject
Cycle in mandatory manifest imports	Reject
Cycle between explanatory concepts	Permit
Unresolved explanatory reference	Report separately; never treat as resolved

A cycle in an economic application lifecycle is not necessarily a dependency cycle. Recovery may repeat, for example, without requiring circular artifact resolution.

10. Composition
Resolution establishes what is present. Composition establishes whether those parts can work together.
10.1 Composition requirements
A valid composition must establish:
Area	Requirement
Semantic compatibility	Definitions are used according to their declared meaning
Capability compatibility	Input and output contracts agree
Parameter compatibility	Units, types, ranges and constraints agree
Authority compatibility	No unauthorised transfer of responsibility
State compatibility	State identities and transition requirements agree
Evidence compatibility	Required evidence can be produced and consumed
Invariant preservation	Applicable normative requirements are retained
Outcome compatibility	Produced outcomes have defined interpretations
Execution safety	Effects are permitted by the selected execution boundary

A composition must not be considered valid merely because its dependencies resolve.
10.2 Reference composition — Protected withdrawal
composition: protected-withdrawal

steps:
  - validate-starting-statement
  - compute-pro-rata-allocation
  - verify-allocation
  - establish-entitlements
  - authorise-activation
  - execute-withdrawal
  - reconcile-accounting


Each step must reference an exact capability descriptor through the existing composition mechanism.
Starting statement
Requests, available resources, restrictions

Pro-rata allocation
Allocation result and witness

Allocation verification
Verified allocation statement

Entitlement derivation
Committed beneficiary entitlements

Protected withdrawal
Authorised economic transition

Accounting
Realised statement and remaining obligations

Plain text: Starting statement → Allocation → Verification → Entitlements → Withdrawal → Accounting.

The diagram expresses semantic progression, not a claim that the existing sequential composition executor can perform every live step atomically.

Live funding, activation and withdrawal must remain within their respective authoritative execution boundaries.
10.3 Supported composition models
V1 should support existing composition models only.
Model	V1 treatment
Sequential capability composition	Reuse existing compiler
Combining independent definitions	Supported through dependency resolution
Combining multiple manifests	Supported through explicit imports
Parallel independent research	Reuse existing research execution machinery
Conditional economic transitions	Reuse existing lifecycle rules
Arbitrary branching workflow language	Deferred
Distributed atomic transactions	Deferred
Automatic composition discovery	Deferred

This is not an invitation to build a general-purpose workflow engine.

11. Invariant inheritance and obligations
This is one of the most important aspects of the specification.

When capabilities, use-cases and normative concepts are composed, their applicable mandatory requirements must follow them into the resulting application.
11.1 Example
Pro-rata allocation

Conservation

Proportionality

Capacity bounds

Determinism


Protected withdrawal

Conservation

Entitlement integrity

No duplicate claims

Authorised execution




Combined application requirements

Conservation

Proportionality

Capacity bounds

Determinism

Entitlement integrity

No duplicate claims

Authorised execution



Plain text: The composition retains the applicable invariants from both allocation and withdrawal, including any additional requirements arising from their interaction.

The example simplifies conservation into one entry. In an actual composition, allocation conservation and withdrawal accounting conservation may have different scopes and therefore remain distinct obligations.
11.2 Obligation derivation
The obligation set must be independently derived from:
Applicable manifest requirements
+ Imported mandatory requirements
+ Normative concept requirements
+ Use-case requirements
+ Capability requirements
+ Applicable policy requirements
+ Explicit composition-level requirements


Every obligation must preserve its origin.

The resulting obligation must identify, using existing normative schemas where available:
Field	Purpose
Invariant identity and root	Exact required property
Origin	Definition introducing the requirement
Scope	Operations, participants or state to which it applies
Parameters	Exact constraints
Evaluation boundary	Where it must be evaluated
Enforcement requirement	Preventative, retrospective or other declared mode
Applicability conditions	When the requirement applies

An obligation can be deduplicated only when its complete normative meaning and scope agree.
11.3 Non-weakening
A composition may impose stronger compatible requirements, but must not silently weaken existing mandatory requirements.

For example:
Parent requirement	Composed requirement	Result
At least 3 independent approvals	At least 5 under the same eligibility policy	Valid strengthening
At least 3 independent approvals	At least 2	Reject
Exact entitlement binding	Exact entitlement binding plus proof verification	Valid strengthening
Mandatory conservation	Conservation becomes optional	Reject
Preventative duplicate-claim protection	Retrospective duplicate-claim detection only	Reject

V1 should not attempt arbitrary logical implication or theorem proving between policy definitions.

For supported policy types, reuse their existing typed comparison and compatibility rules. Where strengthening cannot be established, report unresolved compatibility.

A materially different requirement must be introduced through an explicitly authorised successor definition or applicable exception process—not a composition-time override.
11.4 Cross-component invariants
Combining components can introduce obligations not present in either component independently.

For protected pro-rata withdrawal:
- The entitlement table must correspond exactly to the verified allocation.
- Actual withdrawals must correspond to the committed beneficiary mapping.
- Remaining obligations must reconcile against realised transfers.
- Recovery must preserve the parent allocation and applicable claim priorities.
The interaction between components must therefore be examinable in its own right.

Cross-component obligations should be declared through existing composition contracts and normative invariant definitions, not inferred heuristically from concept names.

12. Policy and authority compatibility
Policies remain separately owned artifacts.

A composition may be governed by several authorities.
Activity	Possible authority
Concept publication	Concept catalogue owner
Application definition	Application owner
Research acceptance	Independent researcher policy
Deployment approval	Deployment authority
Funding approval	Funding authority
Activation	Activation authority
Beneficiary withdrawal	Entitlement-based contract rules
Regulatory interpretation	Organisation's compliance authority

These need not be the same authority.

For example, a protected withdrawal should not require the researcher ratification authority to authorise every beneficiary withdrawal after activation.

The resolution process must preserve such operation-specific distinctions.
12.1 Policy composition
When multiple applicable policies exist:
- Reuse their existing composition semantics.
- Preserve all mandatory restrictions.
- Reject incompatible authority requirements.
- Reject unauthorised policy substitution.
- Do not introduce precedence based on load order.
- Do not infer permission from the absence of a restriction.
An application adopting an external definition does not thereby acquire the authority to modify that definition.

13. Resolved composition artifact
Introduce one principal new canonical artifact:

prf/resolved-composition.v1

The existing Manifest V1 remains the prospective definition. The resolved composition records its exact constituent identities, composition plan and applicable obligations.
13.1 Proposed representation
{:composition/schema :prf/resolved-composition.v1

 :composition/manifest-root
 "sha256:MANIFEST"

 :composition/resolution-policy-root
 "sha256:RESOLUTION_POLICY"

 :composition/dependency-root
 "sha256:DEPENDENCY_CLOSURE"

 :composition/obligation-root
 "sha256:DERIVED_OBLIGATIONS"

 :composition/plan-root
 "sha256:COMPILED_PLAN"

 :composition/root
 "sha256:RESOLVED_COMPOSITION"}


The referenced closure, obligation set and compiled plan must be retrievable and independently verifiable.

Reuse existing canonical artifact schemas for those objects wherever equivalent representations already exist.

For a catalogue-only manifest, no executable plan is required. Its profile determines whether a plan or obligation set is mandatory.
13.2 Identity boundaries
Identity	What it commits
Concept catalogue root	Exact catalogue contents
Definition root	Exact definition
Manifest root	Declared application and references
Dependency closure root	Complete resolved dependencies and relationships
Obligation root	Applicable normative requirements
Composition plan root	Validated capability arrangement
Resolved composition root	Combination of the above
Application instance root	Particular inputs, environment and parameters
Execution evidence root	Observed execution and outcomes
Ratification root	Acceptance of an exact identified subject

These roots must never be interchangeable.
13.3 Canonical hashing
Use PRF's existing canonical codec and hashing intent registry.

Register a new hash intent for the resolved composition if an equivalent does not already exist.

Provisionally:
PRF_RESOLVED_COMPOSITION_V1


The commitment must exclude only its own derived root.

Filesystem locations, transport URLs, retrieval durations, local process identifiers and other non-semantic discovery metadata must not change composition identity.

Ordered steps preserve their order. Unordered collections must use explicitly defined canonical ordering.

Historical roots must remain reproducible.

14. Reference example — Protected pro-rata withdrawal
This example demonstrates the difference between the manifest, its resolved composition and a particular economic application.
14.1 Manifest
manifest: prf/protected-withdrawal
version: 1

concepts:
  - pro-rata-fairness
  - partial-fill
  - shortfall
  - conservation
  - deferred-claim
  - forensic-evidence-chain

use-cases:
  - protected-withdrawal
  - shortfall-recovery
  - settlement

capabilities:
  - deterministic-allocation
  - entitlement-verification
  - protected-withdrawal
  - accounting

policies:
  - pro-rata-policy
  - activation-policy
  - recovery-policy

assurance:
  - withdrawal-benchmark
  - forensic-verification
  - independent-research


This is a simplified authoring view. The sealed form binds exact artifact roots.
14.2 Resolved composition
Protected withdrawal — composition inspection
Illustrative qualification targetConcept definitions

6

Use-cases

3

Direct capabilities

4

Direct policies

3

Mandatory dependency closure

Resolved

Capability compatibility

Passed

Mandatory invariant coverage

Complete in declaration

Live execution qualification

Not established


14.3 Economic application
Explore the composed economic application
Fixed claimant population · Illustrative largest-remainder allocation with claimant-order tie-breakingAvailable resources

70 units

0
50
100




Requested100

Allocated70

Unmet30





Alice

35 / 50




Bob

21 / 30




Carol

14 / 20





Conservation

70 = 70

Capacity bounds

Satisfied

Manifest definition

Unchanged

This is an explanatory calculation, not execution or verification of the actual PRF allocator.Reset reference example
At the reference starting statement, 100 units are requested and 70 are available. Alice, Bob and Carol receive allocations of 35, 21 and 14 units respectively, leaving 30 units unmet.

Changing the available resources changes the application instance and resulting economic statement. It does not change the manifest or composition identity, provided the new values fall within the declared parameter domain.

Changing the allocation policy, rounding rules or required invariants changes the committed composition.

This distinction is essential for reproducible simulation, accounting and research.

15. Reference example — Researcher ratification
The second reference application must demonstrate that the composition architecture is not specific to financial operations.
manifest: prf/independent-research-ratification

concepts:
  - consensus-authority
  - consensus-evidence
  - researcher-independence
  - accountability
  - incentive-compatibility

compose:
  - evidence-verification
  - independent-reproduction
  - researcher-review
  - application-specific-appeal-bond
  - challenge-resolution
  - ratification

policies:
  - researcher-independence
  - research-acceptance
  - appeal-bond-disposition


15.1 Derived requirements
Source	Required property
Researcher independence	Eligible independent principals
Evidence verification	Findings bind exact evidence
Research reproduction	Reproduction binds the original subject
Appeal bond	Custody and disposition conservation
Challenge resolution	Required challenges receive valid dispositions
Ratification	Required eligible approvals
Accountability	Decisions and responsibilities remain attributable

A policy requiring three independent researchers cannot be satisfied by three signatures without the necessary eligibility and independence evidence.

Likewise, a successful research ratification cannot automatically authorise an appeal-bond disposition unless the relevant policy explicitly gives that authority.

The same resolution and obligation derivation machinery should support both reference applications.

16. Manifest composition across organisations
An organisation should be able to incorporate existing PRF manifests without modifying them.

For example:
PRF Protected Withdrawal
Economic requirements

PRF Research Ratification
Assurance requirements


External regulatory profile
Jurisdiction-specific requirements and applicability

Stablecoin issuer assurance manifest
Exact imported definitions and additional organisation-specific requirements

Plain text: Protected withdrawal + Research ratification + External regulatory profile → Stablecoin issuer assurance manifest.

Illustrative authoring form:
manifest: issuer/stablecoin-assurance
version: 1

imports:
  - id: prf/protected-withdrawal
    root: sha256:WITHDRAWAL_MANIFEST

  - id: prf/researcher-ratification
    root: sha256:RESEARCH_MANIFEST

requirements:
  - id: issuer/reserve-adequacy
    root: sha256:RESERVE_REQUIREMENTS

  - id: issuer/redemption-policy
    root: sha256:REDEMPTION_POLICY

  - id: issuer/regulatory-mapping
    root: sha256:REGULATORY_MAPPING


The resulting composition must preserve all applicable imported requirements alongside the organisation's additional requirements.

It should be possible for multiple organisations to compose the same PRF capabilities under different governance and regulatory policies.

Technical compatibility does not establish that those policies are legally sufficient.

17. Resolution, qualification and current applicability
A valid historical composition must remain verifiable even if one of its dependencies is subsequently superseded.

For example:
Event	Historical composition	Current applicability
New concept catalogue published	Unchanged	Depends on adoption policy
Capability released in a new version	Unchanged	Existing version may remain applicable
Mandatory dependency qualification revoked	Unchanged	Affected operations may become blocked
Acceptance policy amended	Unchanged	Reassessment may be required
Evidence becomes unavailable	Commitment remains unchanged	Independent examination may become unavailable
Deployment configuration changes	Unchanged	Affected deployment qualification may expire

The resolver must not replace old dependencies with current versions automatically.

Currentness and applicability must be evaluated separately through existing authority, dependency qualification and observation mechanisms.

18. Verification results
The resolution process should produce structured results, rather than a single success flag.
resolution:
  manifest-integrity: pass
  reference-resolution: pass
  dependency-closure: pass
  compatibility: pass
  obligation-derivation: pass
  composition-compilation: pass

qualification:
  implementation-qualified: not-evaluated
  execution-authorised: not-evaluated
  researcher-ratification: not-evaluated
  current-applicability: not-evaluated


Supported check results should reuse PRF's existing status vocabulary wherever possible.

Conceptually, the evaluator must distinguish:
Result	Meaning
PASS	Requirement established
FAIL	Requirement violated
UNKNOWN	Insufficient information
NOT_APPLICABLE	Demonstrably outside the applicable scope
NOT_EVALUATED	Evaluation has not occurred

A missing mandatory dependency or unresolved mandatory compatibility check must prevent the composition from being eligible for execution.

NOT_APPLICABLE must not be a caller-controlled mechanism for bypassing mandatory requirements.

19. Comparison
Comparison is a particularly useful researcher-facing capability.

It should operate at the resolved semantic level, not merely compare files.
19.1 Example comparison
Protected withdrawal — composition comparison
BaselineComposition V1

CandidateComposition V2



Concept catalogue

Unchanged

Allocation capability

Unchanged

Recovery capability

Added

Activation policy

Modified

Conservation

Preserved

Recovery accounting

New mandatory obligation

Existing acceptance

Reassessment required


Affected examination scope

Recovery, accounting and activation assurance.
Any reuse of prior qualification remains subject to the applicable qualification policy.
19.2 Required comparison dimensions
Dimension	Examine
Definitions	Added, removed or modified definitions
Capabilities	Changed implementation and descriptor identities
Relationships	Changed dependencies and composition edges
Policies	Strengthening, weakening or incompatibility
Obligations	Added, removed or changed requirements
Composition	Changed operation ordering or bindings
Evidence	Changed evidence requirements
Qualification	Potentially affected existing acceptance

The comparison identifies impact. It must not independently grant continued acceptance to unchanged components without an applicable reuse policy.

Reuse the existing research comparison, baseline and dependency invalidation mechanisms.

20. Minimal implementation interface
A narrow functional interface should be sufficient.

Illustrative Clojure:
(resolve-manifest manifest resolution-context)

(derive-obligations resolved-dependencies)

(compile-manifest-composition resolved-manifest)

(verify-resolved-composition
  composition
  trusted-context)

(compare-compositions baseline candidate)


The functions should be pure or depend on explicitly injected artifact resolution interfaces wherever practical.

Artifact retrieval and network observation are external effects. Canonical verification and obligation derivation should be independently executable without relying on mutable process-global registries.
20.1 CLI
Extend the existing manifest command family rather than introduce another command hierarchy.
prf manifest resolve --input manifest.edn

prf manifest validate --input manifest.edn

prf manifest compose --input manifest.edn

prf manifest inspect --input composition.edn

prf manifest verify --input composition.edn

prf manifest compare \
  --baseline baseline.edn \
  --candidate candidate.edn


These are proposed command forms. Final syntax should follow existing CLI conventions, including the manifest commands already proposed in Manifest V1.

The comparison command should report both direct and transitive changes.
20.2 On-chain integration
No additional Solidity contract is required for basic manifest resolution and composition.

The existing registry and concept catalogue provide publication and commitment verification.

The resolved composition root may subsequently be bound into:
- Application adoption records.
- Research ratification certificates.
- Deployment profiles.
- Authorised operation definitions.
- Verification and evidence receipts.
Where normative enforcement requires on-chain parameters or checks, reuse the NCF normative enforcement contracts and existing assured-operation boundaries.

A registered composition root must not be interpreted as an executable permission.

21. Mandatory invariants
ID	Invariant
MRC-I01	Identical manifest and resolution context produce identical resolved identities
MRC-I02	Every required reference resolves to its exact committed artifact
MRC-I03	Artifact schema, logical identity and root agree
MRC-I04	All transitive mandatory dependencies are included
MRC-I05	Mandatory dependency cycles are rejected
MRC-I06	Ambiguous or incompatible bindings are rejected
MRC-I07	Required capability contracts are compatible
MRC-I08	All applicable mandatory obligations are retained
MRC-I09	No mandatory requirement is silently weakened
MRC-I10	Explanatory relationships do not create implicit enforcement
MRC-I11	Obligation origin and scope remain independently reconstructable
MRC-I12	Capability selection cannot implicitly grant authority
MRC-I13	Historical compositions cannot be silently reinterpreted
MRC-I14	Unresolved mandatory requirements block execution eligibility
MRC-I15	Composition validity does not imply implementation qualification
MRC-I16	Composition commitments bind their exact dependency and obligation roots
MRC-I17	Comparison detects material changes in requirements and dependencies
MRC-I18	Independent verification does not trust producer-supplied success flags


22. Qualification scenarios
The implementation must demonstrate positive cases and adversarial failures.
ID	Scenario	Expected result
MRC-S01	Resolve Foundation concept catalogue	Exact catalogue and definition commitments
MRC-S02	Resolve protected withdrawal	Complete valid composition
MRC-S03	Resolve researcher ratification	Complete valid composition
MRC-S04	Import multiple manifests	All applicable dependencies and obligations retained
MRC-S05	Resolve in two independent processes	Identical roots
MRC-S06	Shared transitive dependency	Correct deduplication and relationship preservation
MRC-S07	Substitute definition with same name	Reject
MRC-S08	Substitute catalogue root	Reject
MRC-S09	Omit mandatory transitive dependency	Reject or unresolved
MRC-S10	Introduce mandatory import cycle	Reject
MRC-S11	Compose incompatible capability schemas	Reject
MRC-S12	Mix incompatible units or parameter domains	Reject
MRC-S13	Remove inherited conservation requirement	Reject
MRC-S14	Weaken independent approval threshold	Reject
MRC-S15	Replace preventative invariant with retrospective check	Reject
MRC-S16	Treat descriptive concept relationship as normative	No implicit enforcement
MRC-S17	Use unqualified implementation in structurally valid composition	Valid definition; qualification not established
MRC-S18	Substitute resolved obligation root	Reject
MRC-S19	Publish a newer dependency version	Historical composition unchanged
MRC-S20	Attempt execution using only publication evidence	Reject at authority boundary
MRC-S21	Change recovery requirements	Comparison identifies affected obligations
MRC-S22	Change application input amounts within permitted domain	Manifest and composition unchanged
MRC-S23	Compose irreversible external effects through pure executor	Reject
MRC-S24	Remove retained dependency evidence	Verification reports unavailable or unresolved

These scenarios should reuse the existing PRF simulation and adversarial fixture machinery where execution or economic behaviour is relevant.

Pure structural resolution cases should remain inexpensive deterministic tests.

23. Implementation work packages
I would keep this to six narrowly scoped work packages.
ID	Work package	Estimate
MRC-01	Freeze reuse inventory and resolution contract	0.5 day
MRC-02	Exact artifact resolution and dependency closure	0.5–1 day
MRC-03	Compatibility and mandatory obligation derivation	1–1.5 days
MRC-04	Existing composition compiler integration	0.5–1 day
MRC-05	Inspection, verification and comparison integration	0.5–1 day
MRC-06	Reference applications and adversarial qualification	1–1.5 days

Dependencies
MRC-01
Freeze interfaces and reuse boundaries

MRC-02
Resolution and dependency closure

MRC-03
Compatibility and obligations

MRC-04
Compiler adapter



MRC-05
Inspection and independent verification

MRC-06
End-to-end qualification

Plain text:
MRC-01 -> MRC-02
MRC-02 -> MRC-03 + MRC-04
MRC-03 + MRC-04 -> MRC-05
MRC-05 -> MRC-06


MRC-04 adapter preparation may proceed in parallel with MRC-03. Final composition compilation must consume or bind the derived obligations.
Minimal structural iteration1–2 days
Exact resolution and existing compiler integration for one simple composition
Qualified V14–7 days
Full scope, assuming reusable foundations are available


These estimates exclude outstanding normative schema, evaluator enforcement, researcher independence and execution-boundary implementation.
23.1 Alignment with existing work
Existing task	Required coordination
NCF-R01	Preserve semantic definition, publication and adoption identities
NCF-R03	Reuse canonical concept catalogue
NCF-R06	Reuse invariant definition and evaluation interfaces
NCF-R07	Preserve application and canonical operation boundaries
NCF-02	Reuse normative definition schemas
NCF-05	Own shared normative composition semantics
NCF-09	Own actual invariant enforcement
NCF-11	Reuse authoring and publication tooling
EAS-06	Reuse simulation composition reference application
MF-02 and MF-03	Reuse manifest resolution and catalogue integration work

MRC should not become a duplicate implementation of NCF-05 or Manifest V1. Existing tasks should be amended or extended where their scope already covers these requirements.

24. Repository structure
Proposed additions, subject to the initial reuse inventory:
framework/src/resolver_sim/manifest/
  resolution.clj
  composition.clj
  verification.clj

framework/test/resolver_sim/manifest/
  resolution_test.clj
  composition_test.clj
  adversarial_test.clj

examples/manifests/
  protected-withdrawal/
  researcher-ratification/
  stablecoin-assurance/

docs/specs/
  PRF_MANIFEST_RESOLUTION_AND_COMPOSITION_V1.md


Existing composition, concept, capability and canonical artifact packages must retain ownership of their respective semantics.

The manifest namespace should remain a thin integration layer.
25. Acceptance criteria
V1 is complete when:
- [ ] An independently authored manifest can be resolved without modifying PRF Core.
- [ ] Exact concept definitions can be verified against the pinned on-chain catalogue commitment.
- [ ] Existing capability descriptors and composition contracts are reused.
- [ ] Mandatory transitive dependencies are independently reconstructed.
- [ ] Applicable obligations are derived and retain their origin and scope.
- [ ] Incompatible or weakened requirements are rejected.
- [ ] A reproducible resolved composition root is produced.
- [ ] Protected pro-rata withdrawal serves as an end-to-end economic reference composition.
- [ ] Researcher ratification serves as an assurance reference composition, with unsupported dependencies reported rather than mocked as implemented.
- [ ] Composition comparison identifies changed dependencies and obligations.
- [ ] Independent verification reproduces the same canonical result.
- [ ] The adversarial qualification scenarios pass for all supported scope.
- [ ] Existing historical artifact commitments and verification behaviour remain unchanged.
If a necessary dependency is unfinished, the affected reference composition must remain explicitly blocked.

Passing structural tests alone must not be used to claim completed economic or assurance integration.

26. Explicitly out of scope
Excluded	Reason
New concept registry	Existing catalogue and registry
New capability registry	Existing extension registry
New composition compiler	Existing compiler
General-purpose policy language	Existing typed policies
Automated theorem proving	Disproportionate complexity for V1
New invariant evaluator	Existing evaluation machinery
New execution engine	Existing application and operation boundaries
Automatic researcher consensus	Existing ratification machinery
New Solidity registry	Existing PrfRegistry
Automatic legal interpretation	External regulatory authority
Automatic dependency upgrades	Violates exact identity and reproducibility


27. Architectural outcome
This specification establishes an important capability for PRF: the ability to combine independently defined concepts, use-cases, mechanisms and assurance requirements without losing their identity or normative meaning.

It provides the foundation for the following progression.

Define
PRF Manifest V1


Resolve and compose
Manifest Resolution and Composition V1


Apply and execute
Manifest Application and Execution V1


Investigate and verify
Manifest Assurance and Qualification V1


Establish agreement
Existing Consensus and Accountability


Publish and share
Existing PRF Network and Registry


Plain text: Define → Resolve and compose → Apply and execute → Investigate and verify → Establish agreement → Publish and share.

The essential distinction is:

A manifest declares an application. A resolved composition establishes its exact constituents and obligations. Execution produces outcomes. Assurance establishes whether those obligations have been satisfied.
Assumptions and limitations
- The existing PRF composition compiler and canonical hashing infrastructure are the intended reusable foundations.
- The agent's generated Solidity concept catalogue remains the initial on-chain concept commitment mechanism.
- This specification is grounded in previous repository reviews; it has not been reconciled against the latest uncommitted implementation.
- The proposed schemas, relationship vocabulary and command forms require an implementation-level freeze.
- No repository or Linear changes have been made.
