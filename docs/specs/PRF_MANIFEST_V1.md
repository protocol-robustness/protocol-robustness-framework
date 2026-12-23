PRF Manifest V1
Declarative Definition, Composition, Execution and Assurance
Status: Implemented local reference; qualification limits are recorded in §12
Design principle: Maximum reuse of existing PRF capabilities, with minimal additional infrastructure.
1. Purpose
The PRF Manifest provides a standard, human-readable and machine-verifiable way to describe what a system does, how it should behave, which capabilities it uses, and how its behaviour can be examined, verified and accepted.

A manifest could define a financial mechanism, a complete application, a research procedure, a regulatory assurance profile or a combination of these.

It should become one of the primary entry points into PRF for developers, researchers and organisations.
Approach
- Compose existing concepts, use-cases, capabilities, policies and invariants rather than redefine them.
- Make manifests independently verifiable, publishable on-chain and capable of being ratified.
- Support both economic and assurance applications through the same foundation.
2. Architectural position
Concepts


Use-cases


Capabilities


Invariants


Policies


Outcomes




PRF Manifest
Definition · Composition · Requirements · Identity

Economic Core
Allocation

Withdrawals

Settlement

Incentives


Assurance Core
Simulation

Adversarial modelling

Validation

Forensic verification




Evidence, accounting and outcomes


Consensus, ratification and accountability


PRF Network and On-chain Registry
Publication · Authority · Availability · Canonical history

Plain-text equivalent:
Concepts + Use-cases + Capabilities
+ Invariants + Policies + Outcomes
              |
         PRF Manifest
              |
    Economic Core + Assurance Core
              |
    Evidence, Accounting, Outcomes
              |
 Consensus, Ratification, Accountability

 PRF Network and Registry support all layers.


The manifest connects the existing architectural components. It does not replace them, and neither publication nor manifest validation independently grants execution authority.
3. Reuse of existing PRF implementation
The Manifest V1 should be a thin composition layer over existing artifacts.

I inspected the existing application, capability, composition, use-case, research execution and benchmark implementations.
Existing component	Responsibility
Concept bundles	Concept definitions and catalogue commitments
ConceptCatalogueV1.sol	Minimal on-chain concept representation
Use-case registry	Use-case definitions and sequences
Extension manifests	Capabilities and package definitions
Composition contracts	Capability composition requirements
Application bindings	Binding actual capability invocations to use-cases
Benchmark manifests	Evaluation and outcome requirements
Research execution manifests	Frozen research execution scope
PrfRegistry.sol	On-chain publication and canonical revisions
Research ratification	Independent acceptance and researcher decisions

One particularly important distinction from the source review: the existing use-case-application.v1 artifact binds actual invocation inputs, outputs and evidence. It is not simply a prospective application definition.

Manifest V1 should therefore describe the intended application before execution, with existing application bindings recording what subsequently occurred.

No existing artifact needs to be replaced or rehashed.

4. Manifest specification
4.1 Canonical format
Use EDN as the initial authoring format, consistent with the existing PRF ecosystem. JSON can be supported subsequently through an explicitly defined lossless conversion.

A manifest has a small common structure.
{:manifest/schema  :prf/manifest.v1
 :manifest/id      :organisation/application
 :manifest/version 1
 :manifest/profile :application

 :manifest/refs
 [{:ref/role   :use-case
   :ref/id     :organisation/use-case
   :ref/schema :prf/use-case-definition.v1
   :ref/root   "sha256:..."}]

 :manifest/root "sha256:..."}


All examples in this specification use shortened, illustrative hash references and proposed identifiers where necessary. They are authoring examples, not sealed or executable artifacts.
Core fields
Field	Meaning
schema	Manifest encoding and validation contract
id	Stable namespaced manifest identity
version	Version of the manifest definition
profile	Requirements governing its interpretation
refs	Typed references to existing PRF artifacts
root	Canonically derived manifest identity

The sealed manifest must bind exact artifact roots. Names, paths and version numbers alone are insufficient.
4.2 Supported references
A manifest may compose the following artifacts.
Reference	What it defines
:concept-catalogue	Available concept definitions
:concept	Exact concept definition
:use-case	Purpose, roles and lifecycle
:capability	Available implementation capability
:composition	Relationships between capabilities
:invariant-policy	Required properties
:economic-policy	Economic parameters and rules
:authority-policy	Decision and execution permissions
:outcome-policy	Evaluation and success criteria
:benchmark	Required examinations
:research-definition	Research questions, cases and measures
:acceptance-policy	Required consensus and ratification
:evidence-policy	Evidence production and retention
:environment	Execution and deployment requirements
:requirement-mapping	External regulatory or standards requirements
:manifest	Another independently defined manifest

These are reference roles, not new implementations of those artifact types. The exact supported schema and resolver for each role must be registered explicitly.

The current `:prf/invariant-policy.v1` resolver is a derived view of a compiled composition, not a caller-authored policy body. Its ID is the composition ID; its root is the domain-separated hash `PRF_MANIFEST_INVARIANT_POLICY_V1` over `{:plan/root <compiled-plan-root>, :invariant-policy/obligations <sorted typed invariant obligations>}`. Each obligation retains its compiler-validated ID, root, input-contract root, satisfaction-contract root and scope contract. Resolution requires this root to match the policy projected from the exact recompiled plan. The reference establishes the invariant obligations committed by that plan; execution evidence must separately establish whether they held.

The current `:prf/benchmark-outcome-policy.v1` resolver is a derived view of the `:benchmark/outcome-policy` embedded in a valid `benchmark-manifest.v1`. Its ID is the benchmark ID; its root commits both the benchmark-manifest root and the policy body under `PRF_MANIFEST_BENCHMARK_OUTCOME_POLICY_V1`. Resolving it adds the exact benchmark reference to the dependency closure. It establishes the declared all-of evaluation rule; it does not evaluate results.
4.3 Profiles
Profiles establish which references and validations are required.
Profile	Purpose
:catalogue	Publish a collection of definitions
:application	Define an economic or other application
:research	Define a research application or investigation
:assurance	Define an assurance or regulatory assessment

These can all use the same manifest schema. There is no need for four separate manifest engines.

A catalogue manifest does not require an execution or acceptance policy merely to be published. An application claiming enforceable financial behaviour requires substantially more.

V1 structural minima are:

| Profile | Required reference roles |
| --- | --- |
| `:catalogue` | `:concept-catalogue` |
| `:application` | `:use-case`, `:capability`, `:composition`, `:invariant-policy`, `:economic-policy`, `:outcome-policy`, `:evidence-policy`, `:environment` |
| `:research` | `:use-case`, `:research-definition`, `:acceptance-policy`, `:evidence-policy` |
| `:assurance` | `:benchmark`, `:evidence-policy`, `:requirement-mapping`, `:invariant-policy` |

These are minima, not claims that the roles are semantically compatible. Exact role/schema pairs must have registered artifact resolvers. An application-specific composition check must pass before a multi-artifact composition is accepted. The current check requires exactly one compiled composition, binds its derived invariant-policy projection, and requires every capability in the plan to be declared by a use-case step. Other declared use-case capabilities, such as validation or proof admission, remain mandatory in the resolved capability closure and are bound by the ordered use-case application sequence. This is a structural compatibility check; it does not establish that the economic policy, benchmark, or environment is suitable for the use-case.

The existing use-case definition and capability descriptor roots are used directly. Their Manifest V1 schema identifiers are `:prf/use-case-definition.v1` and `:prf/capability-descriptor.v1`. Capability reference IDs encode the complete extension registry key: `:capability.<kind-namespace>.<kind-name>/<id-namespace>.<id-name>`. This keeps two capabilities with the same short ID but different kinds distinct.

5. Example manifests
The following examples progressively demonstrate the architecture.
Example 1 — Foundation concept catalogue
The simplest possible PRF Manifest: identify an exact catalogue of concepts.
PRF Foundation Concepts
Catalogue manifest · Version 1

Concepts50

RepresentationSolidity + EDN



{:manifest/schema  :prf/manifest.v1
 :manifest/id      :prf/foundation-concepts
 :manifest/version 1
 :manifest/profile :catalogue

 :manifest/refs
 [{:ref/role   :concept-catalogue
   :ref/id     :prf/foundation-concepts
   :ref/schema :prf/concept-catalogue.v1
   :ref/root   "sha256:CATALOGUE_ROOT"}]

 :manifest/root "sha256:MANIFEST_ROOT"}


The manifest references the same catalogue commitment represented by the agent's ConceptCatalogueV1.sol.

It does not need to enumerate all 50 concepts or reproduce their hashes.

This provides:
- A single canonical definition source.
- A deterministic Solidity representation.
- An independently verifiable catalogue identity.
- A reusable dependency for other manifests.
- Optional publication through PrfRegistry.
The catalogue root, manifest root and registry revision root remain distinct identities.
Example 2 — Pro-rata protected withdrawals
An economic application using PRF's allocation, accounting and assurance capabilities.
Pro-rata protected withdrawals
Illustrative starting statement · 100 units requested, 70 availableAvailable resources

70 / 100

70 allocated

30 unmet



Alice

35 allocated / 50 requested




Bob

21 allocated / 30 requested




Carol

14 allocated / 20 requested




Each claimant receives 70% of their eligible request under this illustrative equal-priority policy.
Human-readable manifest view
manifest: protected-withdrawal
version: 1
profile: application

concepts:
  - Pro-rata fairness
  - Conservation
  - Partial fill
  - Shortfall
  - Deferred claim recovery
  - Forensic evidence chain

use-case: protected-withdrawal

capabilities:
  - Pro-rata allocation
  - Entitlement verification
  - Protected funding
  - Activation
  - Beneficiary withdrawal
  - Accounting
  - Recovery

invariants:
  - Conservation
  - No duplicate withdrawal
  - No over-withdrawal
  - Exact entitlement binding
  - Authorised activation

assurance:
  - Starting statement validation
  - Adversarial simulation
  - Allocation verification
  - Execution verification
  - Recovery statement validation

acceptance:
  policy: protected-withdrawal-acceptance-v1


Canonical EDN representation
{:manifest/schema  :prf/manifest.v1
 :manifest/id      :prf/protected-withdrawal
 :manifest/version 1
 :manifest/profile :application

 :manifest/refs
 [{:ref/role :concept-catalogue
   :ref/id   :prf/foundation-concepts
   :ref/schema :prf/concept-catalogue.v1
   :ref/root "sha256:CATALOGUE"}

  {:ref/role :use-case
   :ref/id   :prf/protected-withdrawal
   :ref/schema :prf/use-case-definition.v1
   :ref/root "sha256:WITHDRAWAL_DEFINITION"}

  {:ref/role :composition
   :ref/id   :prf/withdrawal-composition
   :ref/schema :prf/composition-definition.v1
   :ref/root "sha256:COMPOSITION"}

  {:ref/role :economic-policy
   :ref/id   :prf/pro-rata-policy
   :ref/schema :prf/pro-rata-policy.v1
   :ref/root "sha256:ECONOMIC_POLICY"}

  {:ref/role :invariant-policy
   :ref/id   :prf/withdrawal-invariants
   :ref/schema :prf/invariant-policy.v1
   :ref/root "sha256:INVARIANTS"}

  {:ref/role :benchmark
   :ref/id   :prf/withdrawal-benchmark
   :ref/schema "benchmark-manifest.v1"
   :ref/root "sha256:BENCHMARK"}

  {:ref/role :acceptance-policy
   :ref/id   :prf/withdrawal-acceptance
   :ref/schema :prf/acceptance-policy.v1
   :ref/root "sha256:ACCEPTANCE"}]

 :manifest/root "sha256:MANIFEST"}


The referenced composition and use-case definitions must resolve the necessary capabilities, concept references, authority requirements and execution constraints. An incomplete dependency closure cannot qualify for execution.

The human-readable view should ultimately be generated from resolved artifacts, not maintained as a second source of truth.
Execution progression
1

Starting statement
Requests, resources and restrictions



2

Validation
Complete population and eligible entitlements



3

Allocation
Deterministic pro-rata result



4

Funding and activation
Independent authority and admission gates



5

Withdrawals
Execution against exact entitlements



6

Accounting
Realised transfers and remaining obligations



7

Recovery
Subsequent resources and outstanding claims



8

Closure
Final statement and unresolved obligations


Associated adversarial scenarios
Scenario	Expected behaviour
Withdrawal ordering changes	Exact protected entitlements remain unchanged
Duplicate withdrawal	Rejected
Insufficient funding	Activation blocked under full-funding policy
Unauthorised activation	Rejected
Failed token transfer	No false accounting of successful payment
Stale allocation proof	Rejected
Additional recovery resources	Processed under the declared recovery policy
Dependency changes	Affected operations blocked pending requalification

The manifest defines which examinations are mandatory through its referenced benchmark and invariant policies. The benchmark execution artifacts record actual results.

Example 3 — Independent researcher ratification
This illustrates PRF as an assurance application rather than a financial application.
manifest: independent-research-ratification
version: 1
profile: research

concepts:
  - Consensus authority
  - Consensus evidence
  - Consensus legitimacy
  - Researcher independence
  - Accountability
  - Incentive compatibility

roles:
  - Researcher
  - Independent reproducer
  - Reviewer
  - Challenger
  - Ratifier

use-case: establish-consensus

capabilities:
  - Evidence verification
  - Research reproduction
  - Counterexample submission
  - Appeal bond
  - Challenge disposition
  - Ratification

policy:
  minimum-independent-approvals: 3
  unresolved-material-objections: prohibited
  independence-policy: research-independence-v1

appeal-bond:
  currency: USDC
  amount: 100
  valid-challenge: return-bond
  invalid-challenge: slash-bond
  inconclusive-challenge: hold-pending-disposition

evidence:
  - Research results
  - Reproduction receipts
  - Signed researcher decisions
  - Challenges and counterexamples
  - Dispositions
  - Ratification certificate


The policy values above are illustrative application-owned parameters, not framework-wide defaults.
Proposed research conclusion
Exact candidate and evidence root
Researcher A
Independent review

Researcher B
Independent review

Researcher C
Independent review


Challenge and counterexample window
Appeal bond · Investigation · Authorised disposition

Ratification certificate
Bound to exact manifest, evidence, membership and policy

Canonical composition
{:manifest/schema  :prf/manifest.v1
 :manifest/id      :prf/researcher-ratification
 :manifest/version 1
 :manifest/profile :research

 :manifest/refs
 [{:ref/role :use-case
   :ref/id :prf/establish-consensus
   :ref/schema :prf/use-case-definition.v1
   :ref/root "sha256:CONSENSUS_USE_CASE"}

  {:ref/role :composition
   :ref/id :prf/research-composition
   :ref/schema :prf/composition-definition.v1
   :ref/root "sha256:RESEARCH_COMPOSITION"}

  {:ref/role :economic-policy
   :ref/id :prf/researcher-appeal-bond
   :ref/schema :prf/appeal-bond-policy.v1
   :ref/root "sha256:BOND_POLICY"}

  {:ref/role :research-definition
   :ref/id :prf/independent-reproduction
   :ref/schema :prf/research-definition.v1
   :ref/root "sha256:RESEARCH_DEFINITION"}

  {:ref/role :acceptance-policy
   :ref/id :prf/research-acceptance
   :ref/schema :prf/acceptance-policy.v1
   :ref/root "sha256:RESEARCH_ACCEPTANCE"}

  {:ref/role :evidence-policy
   :ref/id :prf/research-evidence
   :ref/schema :prf/evidence-policy.v1
   :ref/root "sha256:EVIDENCE_POLICY"}]

 :manifest/root "sha256:MANIFEST"}


Researcher independence must be evaluated according to the selected identity, relationship and membership policy. Three distinct addresses are not sufficient evidence of three independent researchers.

The existing researcher ratification and appeal-bond work should supply these capabilities. The manifest merely selects and composes them.

Example 4 — Stablecoin regulatory assurance
This demonstrates composition across multiple existing manifests.

An organisation could create its own assurance profile without changing PRF Core.
manifest: stablecoin-regulatory-assurance
version: 1
profile: assurance
owner: example-stablecoin-issuer

imports:
  - prf/foundation-concepts
  - prf/protected-withdrawal
  - prf/researcher-ratification

regulatory-profile:
  jurisdiction: EU
  instrument: MiCA
  requirements: issuer-requirement-mapping-v1
  applicability: independently-reviewed-policy

concepts:
  - Reserve adequacy
  - Liability completeness
  - Liquidity adequacy
  - Redemption entitlement
  - Conservation
  - Shortfall recovery
  - Operational resilience
  - Accountability

use-cases:
  - Reserve reconciliation
  - Redemption
  - Withdrawal
  - Shortfall recovery
  - Orderly settlement

assurance:
  - Accounting validation
  - Stress simulation
  - Adversarial modelling
  - Forensic verification
  - Independent research

required-evidence:
  - Starting statement
  - Reserve observation
  - Liability statement
  - Realised statement
  - Recovery statement
  - Independent review

acceptance:
  policy: issuer-assurance-policy-v1


The same manifest could use a UK-specific requirements mapping without replacing the underlying economic primitives.
Resulting assurance view
Stablecoin Assurance Report
Example output — not an actual assessment
Illustrative

Reserve reconciliation

Passed

Liability completeness

Passed

Conservation

Passed

Withdrawal invariants

Passed

Adversarial scenarios

Passed

Recovery adequacy

Unresolved

Researcher ratification

Pending

Legal compliance

Not established


Manifest identity: pinnedEvidence identity: pinnedAcceptance and current applicability: separate evaluations
This is the distinction between a compliance claim and independently examinable assurance evidence.

A regulator or industry organisation could publish its own normative assurance manifest. Developers could then evaluate their applications against that exact version, and researchers could investigate the results independently.

6. Manifest lifecycle
The following lifecycle must be supported, with publication, adoption and execution deliberately separated.
1

Author
Define the intended application.



2

Resolve
Resolve exact definitions and dependencies.



3

Validate
Examine structure, composition and requirements.



4

Seal
Derive the immutable manifest root.



5

Publish
Make the commitment and permitted content discoverable.



6

Ratify / adopt
Accept under a specified organisational policy.



7

Qualify
Establish implementation and evidence requirements.



8

Execute
Run within the authorised execution context.



9

Verify
Independently examine actual results.



10

Reassess
Determine ongoing applicability.


This is an illustrative governed application lifecycle, not a mandatory sequence for every manifest. Drafts can be simulated before publication or ratification, and actual operational authority depends on the adopted policy.
6.1 Distinct assurance properties
Property	Meaning
Defined	Definition exists
Valid	Structural and reference requirements satisfied
Sealed	Immutable identity derived
Published	Publication independently observable
Ratified	Accepted under an identified policy
Qualified	Implementation satisfies required examinations
Authorised	Particular operation permitted
Executed	Operation actually occurred
Verified	Evidence independently examined
Currently applicable	Relevant conditions remain satisfied

These are separate properties, not one universal status enumeration.

A manifest can be published and valid but unratified. A previously qualified implementation may cease to be currently applicable.
7. On-chain integration
7.1 Reuse the existing Solidity infrastructure
ConceptCatalogueV1.sol
Concept IDsDefinition hashesCatalogue rootIndexed lookup

PrfRegistry.sol
PublicationOwnershipCanonical revisionsImmutable history



PRF Manifest
References exact published definitions and catalogue roots

The existing registry's Definition structure is sufficient for the initial manifest publication mechanism.
Registry field	Manifest binding
scopeId	Organisational namespace
definitionId	Stable manifest ID
kind	Manifest definition kind
contentRoot	Exact sealed manifest root
policyRoot	Applicable registry authority policy
predecessorRoot	Previous registry revision root
version	Registry revision version
owner	Designated scope authority

The publication adapter must preserve the existing registry hash encoding and authority semantics.

There is no need for a new ManifestRegistry.sol in V1.
7.2 On-chain versus off-chain
Material	Location
Concept catalogue commitments	On-chain
Manifest commitments	On-chain
Registry revisions	On-chain
Normative parameters required by contracts	On-chain where enforcement requires them
Execution guards	On-chain for protected smart-contract operations
Full application definitions	Content-addressed storage
Simulation results	Off-chain evidence storage
Research notebooks	Off-chain evidence storage
Ratification certificates	Off-chain, optionally anchored
Sensitive regulatory evidence	Controlled storage

Publication does not establish availability. The existing network availability and checkpoint work should provide independent retrieval and currentness verification.

8. Mandatory invariants
The manifest infrastructure itself must satisfy a small set of invariants.
ID	Invariant
M-01	Identical canonical manifest content produces identical roots
M-02	Changes to committed requirements produce a different root
M-03	All required references resolve to exact artifacts
M-04	Reference IDs, schema identities and roots agree
M-05	Mandatory dependencies cannot be silently omitted
M-06	Cyclic or incompatible composition is rejected
M-07	Mandatory invariants cannot be silently weakened
M-08	Historical manifests retain their original interpretation
M-09	Publication does not imply acceptance or execution authority
M-10	Ratification cannot transfer implicitly to a successor root
M-11	Execution evidence binds the exact manifest and execution context
M-12	Missing or unknown mandatory verification results cannot produce acceptance
M-13	Simulation evidence cannot masquerade as live execution evidence
M-14	Registry publication cannot overwrite historical definitions
M-15	Changes affecting applicability require reassessment

Reuse the existing canonical hash library with a registered manifest-specific hash domain, provisionally PRF_MANIFEST_V1.

The manifest root must commit all semantic fields, excluding only its own derived root. Signatures, publication receipts and observed outcomes are separate artifacts.

Ordered composition retains its declared order. Unordered references use a specified canonical ordering. The validator rejects duplicate or conflicting references.
9. Minimal CLI
The manifest should become an approachable entry point for PRF.

Registered Manifest V1 CLI commands:
Command	Responsibility
prf manifest show	Inspect a manifest and report structural validation
prf manifest validate	Validate structure and reference shape
prf manifest seal	Derive the canonical manifest root
prf manifest compare	Compare definitions and resolved dependency references
prf manifest publish	Publish through the existing Registry mechanism
prf manifest verify	Resolve supported artifact references and verify dependency closure

The following are integrations with existing research and execution tooling, rather than additional engines:
prf simulate --manifest protected-withdrawal.edn

prf benchmark --manifest protected-withdrawal.edn

prf research --manifest researcher-ratification.edn

prf ratify --manifest researcher-ratification.edn


The six `prf manifest` subcommands above are registered PRF commands. The
short `--manifest` forms for simulation, benchmark, research and ratification
are design examples, not a shared implemented route. The benchmark runner's
current Manifest V1 integration is `--prf-manifest` plus explicit artifact
inputs; research and ratification bind roots through their existing artifacts.
Comparing manifests
This will be particularly useful to researchers, reviewers and regulators.
Manifest comparison
BaselineProtected withdrawal V1

CandidateProtected withdrawal V2



Pro-rata policy

Unchanged
Recovery capability

Added

Activation policy

Modified

Conservation invariant

Unchanged
Adversarial scenarios

+4 required


Previous acceptance

Reassessment required


Comparison should identify changes in semantic dependencies, not just differences in EDN files. Reuse existing comparison capabilities where possible.

10. Repository structure
Keep the implementation small.
framework/src/resolver_sim/manifest/
  adapters.clj
  cli.clj
  compare.clj
  definition.clj
  publication.clj
  requirement_mapping.clj
  resolution.clj
  validation.clj

schemas/
  prf-manifest.v1.json
  prf-requirement-mapping.v1.json

examples/manifests/
  foundation-concepts.edn

framework/test/resolver_sim/manifest/
  adapters_test.clj
  compare_test.clj
  definition_validation_test.clj
  publication_test.clj
  requirement_mapping_test.clj
  resolution_test.clj

docs/specs/
  PRF_MANIFEST_V1.md


Publication, hashing, composition, comparison, simulation, execution and ratification should remain in their existing packages.

The manifest layer should orchestrate their existing public interfaces, not reproduce them.
11. Implementation work packages
ID	Scope	Current status
MF-01	Schema, profiles and artifact reference contract	Implemented in the EDN definition, JSON schema, validation and examples.
MF-02	Canonical hashing, reference resolution and validation	Implemented for the registered artifact roles; unsupported role/schema pairs fail closed.
MF-03	Concept catalogue and use-case integration	Implemented locally against the locked catalogue and explicit use-case registries.
MF-04	CLI and reference examples	Manifest subcommands and the catalogue example are implemented. The bounded application profile is exercised through the packaged CLI by an integration qualification test; a checked-in, hand-authored application fixture and walkthrough remain a usability improvement.
MF-05	Existing Solidity Registry publication adapter	A local publish/read-back integration is qualified against the existing PRF-EVM Registry; production publication and read-back remain unqualified.
MF-06	Simulation, benchmark and research integration	Manifest-bound benchmark and research/ratification paths are implemented; recorded qualification covers the bounded local benchmark described in §12.
MF-07	Comparison, ratification binding and independent qualification	Manifest comparison, mapped requirement diffs, and ratification binding are implemented. The bounded packaged application path is qualified locally. External requirement source authority and interpretation remain outside local qualification; see §12.

The original engineering estimates are historical planning estimates and are not
completion evidence. Remaining work is defined by the boundaries in §12,
including authority and authenticity for external requirement sources, broader
application profiles such as pro-rata settlement, and deployment-specific
production availability. These are separate from the qualified local reference
path; mainnet deployment is not required for V1.

Implementation boundary in this repository:
- `manifest show`, `validate`, `seal`, `verify`, `compare` and `publish` are available through the registered PRF CLI.
- `manifest verify` establishes exact registered artifact resolution and composition compatibility. It does not establish execution, evidence, acceptance, publication or authority.
- The `prf-runnable` and Sew packaged build bases include the pinned `prf-concepts` dependency. A sealed foundation-catalogue manifest was sealed and resolved successfully with `java -jar target/prf-runnable.jar manifest verify`; the package loaded 50 concepts at the locked catalogue root and returned `:valid? true`. This qualifies packaged catalogue resolution only.
- `prf-runnable.jar` also includes the pinned `prf-pro-rata-allocation` API. A packaged API smoke check allocated `examples/canonical-artifacts/pro-rata-request.edn` to rows `[3, 2]`, verified the result through `prf.pro-rata.api/verify-result`, and conserved the requested capacity of 5. This checks packaging and that exact allocation contract only; it does not qualify an application-profile execution or proof/admission path.
- `manifest verify --composition-artifacts FILE` recompiles each supplied combination with PRF's existing sequential composition compiler and resolves exact capability descriptor roots from that compiled plan. A compatible-plan check is required when the resolved manifest closure contains a composition; catalogue and research closures without a composition do not need a plan checker. Unsupported composition shapes and artifact roles without registered resolvers fail closed.
- `manifest verify --benchmark-manifests FILE` resolves explicit `benchmark-manifest.v1` artifacts through the existing benchmark validator and recomputes their domain-separated roots. `--acceptance-policies FILE` resolves only existing researcher-ratification policy artifacts through their policy validator and root function. These checks establish artifact identity, not benchmark results or a ratification decision.
- A `:prf/benchmark-outcome-policy.v1` reference resolves only from a validated benchmark manifest that embeds the referenced policy, and brings that exact benchmark into the resolved dependency closure. This establishes the declared outcome rule, not its evaluation result.
- `manifest verify --environments FILE` resolves explicit hermetic `conformance.environment/v1` receipts by recomputing the existing committed environment root. Runtime and source-revision fields remain informational as defined by that artifact contract.
- `manifest verify --economic-policies FILE` resolves explicit `risk-limit-policy.v1` artifacts under the economic-policy role using their closed-schema validator and domain-separated policy root. This identifies a risk limit policy; it does not assert that a benchmark or execution satisfied it.
- `manifest verify --composition-artifacts FILE` also projects typed `:invariant` obligations from each successfully compiled composition into a `prf/invariant-policy.v1` reference. The projection is bound to that exact compiled plan root and its obligation roots; a multi-artifact manifest rejects a policy bound to another plan or one that omits a required invariant. This establishes the properties committed to by the composition contract, not that a runtime execution satisfied them.
- Composition artifact inputs may name `:passive-invariant-claims` by ID. Those IDs are resolved from PRF's validated passive invariant registry. The definition root uses the claim's structural canonical hash; the satisfaction-contract root commits to its transitive concept hash, version, evaluator and outputs; the input-contract root commits to its consumed inputs and version. Unknown/non-invariant IDs and collisions with explicitly supplied obligations fail closed. This binds registered invariant identity and semantics into the compiled composition; it does not execute the evaluator or prove that an execution satisfied the invariant.
- A `:concept` reference resolves against the locked foundation catalogue and binds the source-file content root of the selected definition. The lock validates the catalogue before concepts are indexed.
- `manifest verify --research-definitions FILE` accepts only frozen `research-definition.v1` artifacts that reproduce exactly when recompiled from their embedded parameters, cases and measures.
- `manifest verify --authority-policies FILE` resolves local-authority-policy.v1/v2/v3 artifacts using PRF's closed validator and version-specific root. This establishes policy identity only; it does not establish that a governor approved the policy or authorize an effect.
- `manifest verify --application-binding FILE` accepts an EDN map with exactly `:application` and ordered `:invocation-bindings`, then checks the `use-case-application.v1` root, use-case registry and definition roots, ordered step bindings, and capability descriptor roots against the same successfully resolved `:application` closure. Legacy `capability-invocation-binding.v1` entries establish identity roots only. Version 2 entries carry canonical evidence content and recomputed `:application-evidence-content.v1` roots; a fully v2 binding reports `:contents-verified`. This verifies content/root correspondence, not the evidence source or truth. Neither result executes capabilities or evaluates outcome policies.
- `run-benchmark --prf-manifest FILE --manifest-application-binding FILE` requires a fully v2, `:contents-verified` application binding against the exact resolved closure before creating a canonical run. `--manifest-application-input FILE` instead executes the supported `:research/accountable-withdrawal` adapter from a closed input map, verifies the generated binding against that same closure, and snapshots replayable input/output evidence. Unknown use-cases, missing or duplicate capability descriptors, and simultaneous input/binding options fail closed. `verify-benchmark` independently replays the pure allocation and recomputes the application, invocation, and execution roots. The canonical run records the exact outcome-policy root derived from the benchmark in the closure; verification recomputes the policy decision from the benchmark definition and run evidence. Neither path repeats full artifact-closure resolution or establishes external evidence authenticity, deployment authority, or payment effects.
- The closed `--manifest-application-input` EDN shape is `{:use-case/id :research/accountable-withdrawal :application/id :example/app :case {:gross 80 :available 70 :restricted 10 :claims [{:owner :alice :requested 50} ...]}}`. Claims have exactly `:owner` and `:requested`; the case has exactly `:gross`, `:available`, `:restricted`, and `:claims`. The adapter is a deterministic synthetic allocation executor, not a generic plugin or a settlement interface.
- The packaged application integration test executes the existing `:research/accountable-withdrawal` use-case through its protected pro-rata allocator, compiles its exact allocation capability with the registered `:pro-rata/conservation` invariant, resolves an application-profile manifest containing economic, benchmark/outcome, evidence and environment references, and verifies v2 application evidence against that closure. The canonical run includes the policy-bearing benchmark; a fresh process replays the allocation and recomputes the outcome-policy result. Evidence content roots are checked, but source authenticity, operational authority, and payment effects are not established.
- `manifest verify --requirement-mappings FILE` resolves explicit `prf/requirement-mapping.v1` artifacts, verifies their content roots, and closes over the exact PRF references listed for each external requirement. The committed issuer, source locator, source excerpt and declared source root are claims supplied in the artifact: this check authenticates neither issuer nor source, does not retrieve or hash the source document, and does not establish legal correctness, applicability or compliance.
- `manifest compare BASELINE CANDIDATE --baseline-requirement-mappings FILE --candidate-requirement-mappings FILE` compares mapped requirement IDs and their source identity, locator, excerpt and exact PRF references. It reports changed/added/removed external requirement IDs. Supply both artifact sets when either manifest references mappings; without them, that portion is explicitly `:not-supplied` and no affected external requirements are claimed.
- Canonical `run-benchmark --prf-manifest FILE --manifest-benchmark-manifests FILE --run-root DIR` runs a benchmark under an exact manifest closure. When that closure names a benchmark, execution fails unless the selected existing runner benchmark has the same ID and the same complete rooted definition as the resolved benchmark artifact. This prevents a same-ID/different-definition substitution. The existing benchmark runner remains responsible for evaluating any embedded benchmark outcome policy; the Manifest layer does not duplicate that evaluator. A closure with no benchmark reference remains an identity binding only and makes no claim that the selected benchmark was required by the manifest.
- Evidence-policy references resolve against the repository's validated passive evidence-policy registry and use the existing per-policy evidence hash. No caller-supplied policy body or root is trusted.
- `manifest publish` prepares a Registry definition by default. `--broadcast` explicitly sends it to the existing Registry and requires successful read-back verification. It does not select a canonical revision.
- Canonical benchmark runs accept `--prf-manifest` plus explicit artifact inputs, including `--manifest-requirement-mappings` for mapped external requirements. Before creating the run bundle, the command resolves the sealed manifest through registered adapters and derives both roots from the successful exact-artifact closure. The content-committed run manifest records `exact-artifact-closure`; the run separately records execution and evaluates the exact embedded outcome policy. Closure resolution alone does not claim policy satisfaction.
- The legacy `--manifest-root` and `--resolved-composition-root` pair remains available for externally resolved inputs and is explicitly recorded as `caller-supplied-roots-only`. It cannot be combined with `--prf-manifest`.
- Research execution and ratification artifacts can bind the manifest and resolved-composition roots. Ratification remains a separate acceptance result and never grants operational authority.
- These adapters preserve the existing package validators and evidence roots. Invariant-policy and outcome-policy references are supported only as the derived projections described above. Requirement mappings have a closed, content-addressed local schema and resolver, but source authenticity, authoritative interpretation and legal/compliance correctness remain unestablished; unknown role/schema pairs fail closed. A local packaged run of the existing three-scenario protocol-robustness benchmark has resolved an exact Manifest V1 closure, passed all 276 evaluated invariants, passed independent benchmark verification, and reproduced the same stable-result hash in a fresh run. A separate 9-scenario packaged application run qualifies its embedded outcome policy and application replay. Both results are limited to their exact closures; production Registry publication/read-back remains local-chain qualification only. No external publication is implied by implementation or tests.
Existing work to reuse
Existing initiative	Relevance
NCF-02	Normative schemas
NCF-04	Solidity representation
NCF-05	Concept and use-case composition
NCF-08	Normative contracts
NCF-11	Authoring and publication tooling
EAS-06	Economic and assurance simulation composition
Network Foundation	Publication, checkpoints and availability

Do not duplicate those work packages. MF tasks should cover only the missing composition and integration work.
12. Acceptance criteria
Manifest V1 is complete when a developer or researcher can:
- Author a manifest using existing PRF definitions.
- Resolve and verify the exact on-chain concept catalogue commitment.
- Validate and seal the manifest deterministically.
- Compose an existing use-case with economic and assurance policies.
- Execute a supported benchmark against the manifest and verify the resulting evidence.
- Compare the manifest against a successor and identify affected requirements.
- Publish and retrieve its commitment through the existing registry.
- Bind researcher ratification to the exact manifest without implying operational authority.
- Reproduce the result in an independent process.
- Demonstrate rejection of modified, substituted, incomplete and unauthorised inputs.
A local reference implementation is sufficient for initial qualification. Mainnet deployment is not required.

### Implementation and qualification status

The criteria above describe the complete V1 target. They are not all established
by the current implementation or qualification evidence. The current status is:

| Criterion | Status | Evidence boundary |
| --- | --- | --- |
| Author, validate, seal, and resolve a manifest against exact registered artifact roots | Implemented | CLI and registered adapters recompute supported artifact roots; unsupported role/schema pairs fail closed. |
| Verify the pinned concept catalogue and its generated Solidity commitment | Qualified in the local EVM | The generator recomputes the source root, authoritative order, every ID and definition hash, and exact Solidity output. Foundry compiles and executes the lookup harness, checks root/count/unique lookups and out-of-bounds rejection. The harness runtime is 4,817 bytes, below the EVM runtime limit. This identifies catalogue contents; it does not enforce concept semantics or establish production deployment. |
| Compose an existing use-case with economic and assurance policies as an `:application` profile | Qualified locally for the bounded packaged `:research/accountable-withdrawal` path | The Sew-enabled runner includes benchmark execution while the framework-only `prf-runnable` surface remains restricted to framework commands. A packaged run accepts `--manifest-application-input`, executes the application, resolves the exact manifest and benchmark closure, and emits replayable application evidence. A fresh verifier process replays the allocation, checks the application roots and recomputes the benchmark outcome policy. The integration test asserts the packaged run exits successfully, executes 9/9 scenarios, and passes fresh-process verification of application execution and outcome policy. The exact yield-v1 benchmark path is separately qualified at 9/9 scenarios, 171/171 invariants, and 37 passed claims. This path remains synthetic research evidence and does not establish evidence source authenticity or truth, operational authority, or payment. The pro-rata settlement use-case still lacks registered descriptors and an executable sequence for its declared validation and proof-admission steps. |
| Execute and independently verify the exact benchmark named by a Manifest V1 closure | Qualified locally for the exact yield-v1 benchmark closure | The packaged runner resolved the exact manifest and benchmark roots, executed all 9 scenarios (9 passed), evaluated 171/171 invariants, and reported 37 passed claims with none failed, inconclusive, or unexercised. It produced a completed canonical run bundle. A separate `verify-benchmark` process passed package verification. Tests reject a same-ID/different-root benchmark and accept the exact match. This qualifies the named benchmark path, not every application profile or policy. |
| Compare manifests and identify affected requirements | Implemented for exact local artifacts | Manifest roots and dependency references are compared. With both mapping artifact sets supplied, the CLI reports added, removed and changed external requirement IDs and mapped source, excerpt and PRF-reference changes. Without those sets, external requirement analysis is explicitly `:not-supplied`; callers must not infer affected external requirements. Mapping roots and declared PRF references are checked locally; source authenticity, authoritative interpretation, applicability and compliance are not established. |
| Publish and retrieve a commitment through the existing Registry | Qualified against a local PRF-EVM deployment | The registered `manifest publish --broadcast` command published the sealed foundation manifest to a temporary Anvil chain and verified the exact Definition by read-back. This meets local V1 qualification; production deployment and availability are deployment-specific and are not required here. |
| Bind researcher ratification to the exact manifest without granting operational authority | Implemented as a binding path | Research execution and ratification artifacts can bind manifest and resolved-composition roots; this does not itself qualify the policy or authorize operations. |
| Reject stale, substituted, incomplete, and unauthorized inputs | Implemented for registered local resolution paths | Exact roots and registered resolvers are checked; unknown roles/schemas fail closed. External Registry behavior and source authenticity for requirement mappings are outside the local qualification evidence. |
| Reproduce results in an independent process | Qualified for the exact yield-v1 manifest-bound path | Two fresh packaged executions produced the same execution-plan hash and evidence bundle root; each completed bundle passed a separate `verify-benchmark` process. This does not imply independent reviewer approval or production qualification. |

Local Registry integration evidence:
- Contract source: `PrfRegistry` at PRF-EVM revision `6cf687d76aa3df87a7f8d092a09686cc3591c311`, source SHA-256 `02b7df9a63571030324cc5697a289e9d730d28eb8b054e5748a917f4a05882df`. The deployed runtime bytecode matched a fresh build of that source.
- Local chain: temporary Anvil, chain ID 31337. The registered `manifest publish --broadcast` command published the sealed foundation manifest and read back a byte-for-byte matching Definition. The temporary chain and keystore were removed afterward.
- Manifest root: `sha256:b7c25196aa8e549423fb92f12f3c49db05c032c27025e31e836627c52aa24247`. Registry revision root: `0x381602ffa8b18f9ebbca96e309cdc8179916ab4c607de6aabc77c78d6a0aaf3c`.
- The supplied policy root was test data. This establishes Registry binding and read-back only; it does not validate that policy root, select a canonical revision, or establish production availability or external authority.

Accordingly, the implementation is a qualified local foundation for the listed
paths, not a completed qualification of every V1 profile or external boundary.
The bounded local application-model path, including the packaged canonical
command and fresh-process verification, is qualified as described in §12.
Version 2 application bindings carry evidence contents and their roots are
recomputed locally; evidence source authenticity and truth remain external
claims. This qualification applies only to the named synthetic withdrawal
adapter and benchmark closure. It does not qualify the pro-rata settlement
sequence or ecommerce use-case, which still need registered descriptors and
execution contracts.
Mainnet deployment is not a V1 requirement. The pro-rata settlement sequence
and ecommerce use-case are additional unsupported use-cases; they are not
required to claim the one bounded application path above, but must remain
unqualified until their descriptors and execution contracts exist. External
requirement source authenticity, authoritative interpretation and legal
applicability remain outside local qualification. Local Registry publication
and read-back are qualified; production deployment and availability are
deployment-specific and not required for this local V1 implementation. None of
these claims follows from a successful local `manifest verify` alone.

Exact benchmark-bound local qualification record (2026-12-10): manifest root
`sha256:3acc038d863190f26fe1727aa8506ff516fe696a661ff49361859193f1da4299`;
benchmark `:benchmark/prf-yield-partial-fill-v1` at
`sha256:46fb620b3dba90afe3217fa3cc5f83fcef66a92a58480b41710c1cf7d638f4a5`;
packaged runner JAR SHA-256
`856a9f6d9550a00c9a9e3af409355b201c0531babbb4becabaeb1349cb554f0a`.
Two fresh packaged executions reported 9/9 scenarios, 171/171 invariants, and
37 passed claims (none failed, inconclusive, or unexercised). Both produced the
same execution-plan SHA-256
`ed6e7104244c24d7353eb3e9668ef16441d9b80186fcf6bbb39e773f378e808c` and
evidence bundle root
`f1230102cb74feacbe3d4a995315f7ed6f472677dab6ba5667b2d62e933cbfb0`;
independent `verify-benchmark` passed for each completed bundle. The primary
evidence bundle is under
`/tmp/prf-manifest-exact-run.XbneaP/run-qualification-retry`; the reproduced
bundle is under `/tmp/prf-manifest-exact-run.XbneaP/run-reproduction`. Neither
bundle was added to the repository. This local run does not establish an
application-profile result, external requirement authority, production
publication, or a trust-sequence witness (none was configured).

Packaged application qualification (2026-12-11): the integration test invoked
a fresh Sew-enabled runner build with the CLI, application input,
the exact manifest artifact closure, and a policy-bearing benchmark. The JAR
SHA-256 was
`6c789713de70c960e3aad1057f6ba3f4153163edb09e0227336522547e41a690`. The
application-bearing canonical run passed 9/9 scenarios. A separate verifier
process passed and reported both application-execution replay and outcome-policy
checks as true. The test
also rejects tampered application roots and execution output. Its temporary
bundle is removed after the test; rerun
`clojure -T:build uberjar :variant :sew :output '"/tmp/prf-runner-sew.jar"'` followed by
`PRF_RUNNER_JAR=/tmp/prf-runner-sew.jar clojure -M:test -e '(require (quote clojure.test) (quote resolver-sim.manifest.application-execution-test)) (let [r (clojure.test/run-tests (quote resolver-sim.manifest.application-execution-test))] (System/exit (if (pos? (+ (:fail r) (:error r))) 1 0)))'`
to reproduce the package-bound qualification. This does not establish external
evidence authenticity or operational/payment authority.

Solidity catalogue qualification (2026-12-11): `bb concepts:solidity:generate`
and `bb concepts:solidity:check` passed against the lock at
`framework/resources/prf/concept-catalogue-lock.edn`. Seven generator tests
passed, including byte-identical repeated rendering and rejection of modified
definitions, duplicate and omitted IDs, reordered concepts, and an incorrect
root. Foundry compiled the catalogue with Solidity 0.8.33 and passed all four
local-EVM lookup tests. `forge build --sizes` reported a 4,817-byte harness
runtime (19,759 bytes below the EVM limit) and a 57-byte library runtime.
This verifies the generated commitment and lookup behavior in a local EVM;
production deployment and semantic enforcement remain separate work.

13. Explicitly out of scope for V1
To prevent overengineering:
Excluded	Reason
New programming language	EDN and existing PRF artifacts are sufficient
New execution engine	Reuse registered capabilities
New consensus engine	Reuse existing consensus and ratification
New registry smart contract	Existing PrfRegistry provides the initial boundary
Mandatory token economics	Not required for manifest publication
Arbitrary executable code inside manifests	Preserve declarative, inspectable semantics
General-purpose workflow orchestration	Reuse existing supported compositions
Automated legal compliance certification	Requires external authority and legal interpretation
Universal on-chain storage	Most material is better content-addressed off-chain


14. Longer-term significance
The manifest could become to PRF what a package manifest is to a software ecosystem — but extended to describe economic semantics, correctness requirements, evidence, authority and accountability.
Conventional software manifest	PRF Manifest
Dependencies	Concepts and capabilities
Build configuration	Application composition
Tests	Invariants and benchmarks
Package version	Immutable semantic identity
Release	Authoritative publication
Maintainers	Explicit ownership and responsibility
Code review	Independent research and ratification
Runtime configuration	Qualified execution environment
Logs	Verifiable forensic evidence

This provides a particularly compelling answer to what PRF enables:

Define an application. Specify how it should behave. Investigate its weaknesses. Verify its outcomes. Establish consensus. Publish the evidence.

All bound to an independently verifiable manifest.
