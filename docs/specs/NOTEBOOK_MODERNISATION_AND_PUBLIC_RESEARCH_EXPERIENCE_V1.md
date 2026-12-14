# PRF Notebook Modernisation and Public Research Experience V1

**Application Separation, Manifests, Progressions, Simulation and Independent Examination**

| Property | Definition |
|---|---|
| Status | Proposed implementation contract |
| Primary repository | `prf-notebooks` |
| Supporting repositories | PRF core, `prf-site`, extracted packages and external applications |
| Version | V1 |
| Proposed filename | `PRF_NOTEBOOK_MODERNISATION_V1.md` |

## 1. Purpose

Modernise the PRF notebook collection following the extraction of Sew and other independently owned PRF components.

Establish the notebooks as an accessible, compelling and executable research environment through which users can discover, understand, explore and independently examine PRF capabilities.

The notebooks must demonstrate how PRF enables applications and researchers to:

- Define economic mechanisms, concepts, use-cases and applicable rules.
- Compose reusable capabilities through manifests.
- Execute defined programmes and inspect their progression.
- Simulate economic behaviour and adversarial scenarios.
- Compare alternative policies, implementations and outcomes.
- Examine evidence, accounting and state transitions.
- Independently reproduce and verify results.
- Challenge findings and establish acceptance under defined policies.

The public experience must communicate these capabilities without requiring prior knowledge of PRF or its implementation architecture.

## 2. Governing principles

### 2.1 Executable truth

Notebooks are presentations of actual implementations, evaluations and evidence.

They must not independently implement authoritative economic semantics, verification rules, accounting rules or protocol state transitions.

Illustrative examples are permitted where explicitly identified as such.

### 2.2 Progressive disclosure

Present the problem and its significance before introducing implementation details.

Every flagship notebook should support three levels of engagement:

| Level | Purpose |
|---|---|
| Discover | Understand the problem, result and value in approximately five minutes |
| Explore | Examine inputs, rules, progression, alternative scenarios and outcomes |
| Verify | Inspect implementation, evidence, dependencies and reproduction instructions |

### 2.3 Application independence

PRF must be presented as a protocol-agnostic framework.

Sew is an external application and research subject, not the defining identity of PRF.

Pro-rata is the primary financial reference application for demonstrating reusable PRF capabilities.

### 2.4 Compositional presentation

Where multiple notebooks demonstrate the same operation or application progression, they should reuse the same underlying definitions, reference fixtures and evidence identities where supported.

A visitor should not need to reconstruct the relationships between disconnected demonstrations.

### 2.5 Accurate assurance claims

Distinguish:

- An illustrative result.
- An executed result.
- A deterministically reproduced result.
- An independently verified result.
- A cryptographically proven statement.
- An authorised or admitted result.
- A locally observed settlement.
- A production-qualified operation.

These are distinct properties, not interchangeable descriptions of correctness.

## 3. Scope

### Included

- Notebook ownership and dependency reconciliation.
- PRF and Sew separation.
- Notebook registry and navigation refresh.
- Manifest-based introductory demonstrations.
- Pro-rata programme and lifecycle progressions.
- Simulation and adversarial comparison presentation.
- Concepts, use-cases and invariant presentation.
- Independent examination and researcher interaction.
- Extracted-package demonstrations.
- Public website integration.
- Bounded notebook validation and publication.

### Excluded

- Replacement of Clerk.
- New simulation engines.
- New economic or assurance kernels.
- New proof systems.
- New authoritative evidence stores.
- New orchestration infrastructure.
- Completion of unimplemented PRF capabilities.
- Production deployment or protocol security qualification.
- Comprehensive rewriting of every historical notebook.

Missing underlying capabilities must be recorded as dependencies or limitations rather than implemented indirectly within notebooks.

## 4. Repository ownership and separation

### 4.1 Ownership model

| Owner | Responsibility |
|---|---|
| PRF core | Generic execution, assurance, simulation and integration machinery |
| Extracted packages | Their respective semantics, implementations and authoritative fixtures |
| External applications | Application-specific policies, models, scenarios and integrations |
| `prf-notebooks` | Executable presentation, notebook navigation and learning experiences |
| `prf-site` | Public communication, introductory demonstrations and discovery |

Notebook presentation must not become the authoritative owner of underlying protocol semantics.

### 4.2 Notebook domains

Every runnable notebook must be classified into one of the following domains:

| Domain | Description |
|---|---|
| PRF foundations | Manifests, concepts, execution, evidence and reusable mechanisms |
| PRF reference applications | Pro-rata and other framework reference applications |
| Research and assurance | Simulation, forensics, independent examination and ratification |
| External applications | Sew and other externally owned applications |
| Engineering workbench | Internal tooling, telemetry and implementation diagnostics |

### 4.3 Sew separation

Sew-specific notebooks must:

- Be explicitly identified as Sew application notebooks.
- Resolve Sew-specific functionality from the appropriate pinned owning repository where migration is supported.
- Avoid implying that Sew-specific policies are universal PRF policies.
- Preserve historical evidence identities and source provenance.
- Identify any remaining dependency on legacy in-tree Sew models.

Sew-specific notebooks may remain in `prf-notebooks`.

No additional notebook repository is required for V1.

### 4.4 Initial notebook dispositions

| Existing notebook | V1 disposition |
|---|---|
| `index` | Replace Sew-centric landing page with PRF Research Lab |
| `not_governance` | Reclassify as Sew research quickstart |
| `protocol_provenance` | Remove Sew-centric branding; retain detailed provenance inspection |
| `pro_rata_allocation_result` | Classify existing slashing demonstration as Sew-specific |
| `ef_demo_pro_rata_allocation` | Retain as Sew-specific allocation and evidence example |
| `evaluate_pro_rata_allocation` | Incorporate into protocol-neutral pro-rata learning path |
| `composed_pro_rata_v2_settlement` | Incorporate into protected settlement progression |
| `appeal_analysis` | Identify the specific appeal model being evaluated |
| `dispute_resolution` | Classify according to application ownership |
| `research_resolution` | Incorporate into independent examination learning path |
| `portable_canonical_package` | Promote as a standalone capability demonstration |
| XTDB and telemetry notebooks | Place under engineering workbench |

Existing notebook identifiers and historical links should remain stable wherever practical.

## 5. Public research experience

### 5.1 Landing page

The notebook homepage shall be presented as:

# PRF Research Lab

*Explore how financial mechanisms can be defined, executed, challenged and independently verified.*

The homepage must prioritise questions and outcomes rather than technical subsystem names.

### 5.2 Primary entry points

| Entry point | Visitor question |
|---|---|
| Provably Fair Pro-Rata | What happens when there isn't enough money? |
| Manifests and composition | How can we explicitly define what an application executes? |
| Simulation and adversarial modelling | What happens when participants behave unexpectedly or strategically? |
| Independent research | How can we establish whether a claim is supported? |

### 5.3 Secondary exploration

The homepage should provide access to:

- Concepts, use-cases and invariants.
- Building applications with PRF.
- Capital lifecycle and accounting.
- Evidence and forensic examination.
- Independent implementations and proof systems.
- Sew and external applications.
- Engineering workbenches.
- The complete notebook catalogue.

### 5.4 Audience-oriented learning paths

| Audience | Recommended starting point |
|---|---|
| Financial application builders | Pro-rata and manifests |
| Engineers | Manifest execution and programme progression |
| Security researchers | Adversarial simulation and independent examination |
| Grant reviewers | Pro-rata, security implications and research incentives |
| Financial institutions | Policy adherence, accounting and portable evidence |
| External protocol teams | Application composition and Sew reference integration |

These paths should be generated from the notebook registry rather than maintained as separate duplicated content.

## 6. Manifest experience

### 6.1 Objective

Demonstrate manifests as practical mechanisms for defining, identifying, composing and examining work.

Do not present manifests exclusively as provenance records or technical configuration files.

### 6.2 Reference notebook

**From Manifest to Outcome**

Proposed notebook:

`notebooks/manifest_to_outcome.clj`

The notebook shall use an existing pro-rata operation or programme as its primary example.

Present the following progression:

```text
Application definition
    → Applicable use-case
    → Manifest and referenced definitions
    → Resolved capabilities and dependencies
    → Inputs and policy
    → Execution
    → Outcomes and checks
    → Evidence and receipt
```

The actual progression must follow the supported PRF execution interfaces.

### 6.3 Manifest inspection

The notebook should make the following understandable wherever represented by the relevant manifest type or its resolved references:

| Information | Visitor-facing explanation |
|---|---|
| Application | What are we building or executing? |
| Use-case | What problem are we addressing? |
| Concepts | What do the relevant terms and guarantees mean? |
| Capabilities | What reusable functionality is involved? |
| Inputs | What information determines the result? |
| Policies | What rules govern the operation? |
| Invariants | What must remain true? |
| Dependencies | Which exact definitions and implementations are used? |
| Progression | What happens, and in what dependency order? |
| Evidence requirements | What must be available for examination? |

The notebook must distinguish actual manifest fields from information resolved through referenced artifacts.

It must not introduce a fictional universal manifest schema.

### 6.4 Manifest comparison

Demonstrate controlled changes using actual supported inputs or manifest definitions.

Examples:

- Change outcome policy in manifest to outcome notebook.
- Change available liquidity.
- Change allocation policy.
- Change the participant population.
- Change an applicable verification requirement.
- Change a dependency revision in a controlled comparison.

Show the resulting differences in applicable identity, execution, outcome and evidence.

Where a change invalidates an earlier result or its applicability, make that consequence visible.

## 7. Pro-rata flagship experience

### 7.1 Objective

Present a coherent financial application journey that introduces PRF's reusable capabilities through an easily understood economic problem.

### 7.2 Reference scenario

Three participants request 100 units of capital, while only 70 units are available.

| Participant | Requested | Allocated | Unmet |
|---|---:|---:|---:|
| Alice | 50 | 35 | 15 |
| Bob | 30 | 21 | 9 |
| Carol | 20 | 14 | 6 |
| Total | 100 | 70 | 30 |

The reference scenario should reuse the existing canonical fixture and policy where appropriate.

Additional reserve amounts, recovery payments and restricted refunds must be presented separately from the original allocation.

### 7.3 Learning progression

| Stage | Visitor-facing question |
|---|---|
| Problem | What happens when liquidity is insufficient? |
| Definition | What constitutes an acceptable allocation? |
| Manifest | How do we identify the exact operation? |
| Computation | How are allocations calculated? |
| Invariants | What properties must remain true? |
| Simulation | What happens under alternative conditions? |
| Reconstruction | Can another implementation reproduce the result? |
| Proof | Can the specified computation be proven? |
| Verification | What exactly has been verified? |
| Admission | Is the result permitted to enter the next authoritative stage? |
| Settlement | How are entitlements activated and withdrawn? |
| Accounting | How do balances and outstanding liabilities change? |
| Examination | Can an independent party reconstruct what happened? |

Not every stage needs its own notebook.

The progression should link to existing notebooks wherever their scope and evidence are appropriate.

### 7.4 Minimum new or consolidated notebooks

| Notebook | Purpose |
|---|---|
| Pro-Rata Introduction | Accessible problem, policy and allocation |
| Manifest to Outcome | Define and execute the reference operation |
| Pro-Rata Programme Progression | Inspect programme stages and evidence |
| Pro-Rata Simulation | Compare normal and adversarial scenarios |
| From Allocation to Settlement | Inspect funding, activation, withdrawals and accounting |
| Independently Examine an Allocation | Reconstruct and challenge the result |

Existing notebooks should be reused or consolidated before creating replacements.

## 8. Programme progression presentation

### 8.1 Objective

Make programme execution comprehensible without requiring a visitor to read implementation code.

### 8.2 Progression viewer

Introduce a small reusable presentation component for rendering actual programme progression.

For each stage, display where available:

- Stage identity and purpose.
- Dependencies.
- Inputs.
- Execution or artifact source.
- Result.
- Checks and outcomes.
- Evidence references.
- Status and reason.
- Applicable authority or verification boundary.
- Runtime or implementation responsible.

The component must consume existing programme outputs or a thin read-only presentation projection.

It must not introduce another execution lifecycle.

### 8.3 Runtime distinctions

The pro-rata progression should distinguish:

| Runtime or component | Responsibility |
|---|---|
| JVM / Clojure | Programme coordination, evaluation and supported reconstruction |
| Portable allocation package | Allocation semantics and computation |
| Rust | Independent computation and applicable witness processing |
| SP1 tooling | Proof generation and applicable cryptographic verification |
| PRF admission | Evaluation of the applicable admission and trust requirements |
| Solidity / EVM | Supported on-chain lifecycle and settlement enforcement |
| Notebook | Presentation and examination |

The notebook must accurately reflect the actual responsibility of each component in the selected execution profile.

For example, importing an externally generated proof and checking a signed verifier receipt must not be presented as generating or cryptographically verifying that proof within the JVM.

### 8.4 Progression status

Use the existing authoritative status values.

Presentation may simplify them, but must preserve distinctions such as:

- Completed.
- Rejected.
- Blocked.
- Failed.
- Not executed.
- Not implemented.
- Not established.

A stage that has not been executed must never be displayed as completed merely because another example demonstrates similar functionality.

## 9. Simulation and adversarial modelling

### 9.1 Objective

Enable visitors to explore how economic mechanisms and assurance workflows behave under differing conditions.

### 9.2 Generic simulation viewer

Introduce a small reusable presentation component that consumes existing simulation outputs.

Where available, display:

- Scenario and baseline.
- Parameters and participant roles.
- Event progression.
- Relevant state changes.
- Economic outcomes.
- Assurance outcomes.
- Invariant evaluations.
- Differences from baseline.
- Counterexamples.
- Reproduction information.

Do not build a new simulator, scenario language or event model.

### 9.3 Primary financial demonstration

**Withdrawal races and insufficient liquidity**

Compare an illustrative or executable first-come-first-served policy with an applicable pro-rata policy.

Make clear which differences are produced by actual simulation and which are explanatory comparisons.

Where supported, demonstrate:

| Scenario | Examination objective |
|---|---|
| Normal withdrawal | Expected economic behaviour |
| Insufficient liquidity | Allocation under constrained capital |
| Withdrawal order variation | Ordering dependence |
| Partial liquidity recovery | Outstanding liabilities across time |
| Failed transfer and retry | Preservation of entitlements and accounting |
| Concurrent execution | State and authority consistency |
| Stale authorisation | Rejection of an inapplicable operation |
| Modified evidence | Detection of an inconsistent result |

### 9.4 Research simulation

Reuse the existing Economic and Assurance Simulation work to demonstrate supported researcher workflows.

Include representative examples of:

- Independent reproduction.
- Comparable and non-comparable findings.
- Researcher disagreement.
- Supported and unsupported challenges.
- Application-specific appeal bonds.
- Researcher independence deficiencies.
- Acceptance-policy deficiencies.
- Ratification and unresolved outcomes.

Local fixture identities, simulated actors and simulated custody must be identified as such.

## 10. Concepts, use-cases and invariants

### 10.1 Objective

Demonstrate how PRF supports explicit definitions of application meaning and applicable guarantees.

### 10.2 Reference presentation

Use existing concept definitions and supported evaluation interfaces to explain:

| Concept | Reference use-case |
|---|---|
| Pro-rata | Allocate constrained capital |
| Withdrawal | Exercise a defined entitlement |
| Independence | Evaluate researcher eligibility and relationships |
| Consensus | Establish satisfaction of an agreement policy |
| Accountability | Associate responsibility with an actor and scope |
| Availability | Examine whether required evidence is obtainable |
| Resolution | Establish whether closure requirements are satisfied |

### 10.3 Required distinctions

The notebook must distinguish:

- A concept definition.
- An application or use-case adopting that definition.
- An applicable invariant.
- Evaluation of the invariant.
- Enforceable admission or transition restrictions.
- Acceptance or ratification under a defined policy.

A descriptive concept must not be presented as an enforced invariant unless the applicable enforcement mechanism exists and is exercised.

Use the existing concept catalogue and extracted bundles. Do not create a notebook-owned catalogue.

## 11. Independent examination and researcher interaction

### 11.1 Objective

Demonstrate that a financial or research result can be examined beyond trusting its producer.

### 11.2 Reference notebook

**Can We Establish This Claim?**

Use a claim arising from the flagship pro-rata application.

Example:

> Under the declared entitlement and settlement policy, changing beneficiary withdrawal order does not change each beneficiary's committed entitlement.

The claim must be bounded to the actual evaluated policy and scenario population.

### 11.3 Examination progression

```text
Claim
    → Research definition
    → Evidence and execution scope
    → Independent reproduction
    → Comparison
    → Researcher findings
    → Challenge or counterexample
    → Evaluation
    → Resolution status
    → Acceptance or ratification
```

The progression must reflect the existing research interfaces and supported evidence.

### 11.4 Researcher interaction presentation

Where supported, show:

- Researcher identity within the relevant scope.
- Applicable independence and relationship policies.
- Assigned research work.
- Comparable reproduction results.
- Researcher findings and conclusions.
- Challenges and counterarguments.
- Application-specific appeal bond disposition.
- Economic and assurance outcomes.
- Acceptance of accountability.
- Applicable resolution and ratification decisions.

The demonstration should include both agreement and disagreement.

It must not imply that researcher agreement alone establishes semantic correctness or that simulated independence establishes real-world independence.

### 11.5 Independent examination experience

Provide an explicit reproduction path allowing a researcher to obtain the relevant inputs, implementation revision, policy, expected evidence and verification instructions.

Where available, link to the independent clean-room implementation and its bounded conformance evidence.

## 12. Extracted package integration

### 12.1 Objective

Demonstrate that PRF capabilities can be consumed independently of the full integration workspace.

### 12.2 Dependency reconciliation

Review each notebook against its actual dependency closure.

Use immutable, compatible source revisions and existing package interfaces.

| Repository | Presentation responsibility |
|---|---|
| `prf-canonical` | Canonical encoding and reproducible identities |
| `prf-pro-rata-allocation` | Portable allocation computation |
| `prf-capital-lifecycle` | Pure lifecycle transitions |
| `prf-coprocessor` | Witness and proof execution tooling |
| `prf-evm` | EVM admission and application integration |
| `prf-pro-rata-evm` | Independent entitlement settlement candidate |
| `prf-effect-transition-contract` | Exploratory transition contract |
| `prf-extensions` | Reusable capabilities and concept bundles |
| `prf-clean-room` | Independent reconstruction and verification |
| Sew model extensions | External application models and adapters |

An extracted source candidate must not be treated as an adopted dependency or qualified release.

### 12.3 Runtime classification

Extend the existing runtime configuration only as necessary to express:

- Standalone notebooks.
- Portable-package notebooks.
- PRF-hosted notebooks.
- External-application notebooks.
- Notebooks examining retained external artifacts.

Notebook execution must not silently clone or resolve unpinned repositories.

Setup remains an explicit operation.

### 12.4 Existing revision discrepancies

Reconcile the notebook host and allocation pins against the selected PRF integration revision and the applicable coprocessor, EVM and external-application revisions.

Different revisions may be retained where compatibility is established and documented.

Do not require all repositories to share identical release timing.

## 13. Notebook registry and presentation metadata

Retain the existing registry as the primary notebook catalogue and navigation definition.

Add only the minimum metadata necessary to express ownership and ordered learning paths.

Illustrative extension:

```clojure
{:id :pro-rata-introduction

 :ownership
 {:domain :prf
  :application :pro-rata}

 :presentation
 {:learning-path :pro-rata
  :sequence 1
  :audience-level :intro
  :duration-min 5
  :featured? true
  :question
  "What happens when there isn't enough money?"}}
```

Reuse existing registry fields where they already express the required meaning.

Do not create:

- A separate content database.
- A separate navigation framework.
- A second authoritative dependency registry.
- A second evidence model.

Runtime configuration, evidence status and editorial categorisation remain distinct concerns.

## 14. Notebook presentation standard

Every flagship notebook must begin with:

1. A question or problem.
2. Why the problem matters.
3. A comprehensible result or demonstration.
4. What the notebook establishes.
5. What it does not establish.

The deeper sections should expose:

- Definitions and inputs.
- Actual execution or retained evidence.
- Progression and outcomes.
- Counterexamples or alternative conditions.
- Code and implementation details.
- Reproduction instructions.
- Source and evidence identities.

### Visual presentation

Prefer:

- Human-readable participant names.
- Familiar financial examples.
- Allocation and balance charts.
- Before-and-after comparisons.
- Progression timelines.
- Small, intelligible evidence graphs.
- Explicit distinctions between observed, verified and unresolved results.

Avoid:

- Large hashes dominating the introductory experience.
- Unexplained technical vocabulary.
- Excessive internal status indicators.
- Long source listings before showing the result.
- Large undifferentiated notebook catalogues.
- Treating every notebook as a security audit report.

Visualisations must have a readable textual or tabular equivalent.

Use existing Clerk rendering facilities and a small number of shared presentation helpers.

## 15. Website integration and publication

Maintain the existing separation between the public product site and executable notebook environment.

```text
Owning implementations and evidence
               |
               v
       Executable notebooks
               |
               v
      Public evidence projection
               |
               v
         PRF product site
```

Where the website and notebook present the same result, both must reference the same applicable source evidence identity.

The website owns introductory communication.

The notebook owns executable exploration and deeper inspection.

The implementation repository owns the underlying semantics.

### Publication requirements

For every featured notebook:

- Provide a stable public link.
- Identify the relevant source revision.
- Identify the applicable evidence and execution scope.
- Distinguish a retained result from a live evaluation.
- State relevant limitations.
- Provide a deeper inspection or reproduction path.

Public interactive parameters must be restricted to supported, bounded inputs.

No public notebook interaction should directly expose production credentials, privileged execution, live financial effects or unrestricted proof-generation workloads.

## 16. Validation and acceptance

V1 validation should remain proportionate to a presentation and consumer-integration release.

Reuse the existing notebook runner, release records and validation mechanisms.

### 16.1 Minimum checks

| Check | Acceptance requirement |
|---|---|
| Registry | All featured and runnable entries resolve correctly |
| Ownership | PRF and application-specific notebooks are correctly classified |
| Dependency resolution | Selected profiles resolve their declared immutable dependencies |
| Standalone execution | Representative package examples run without Sew or an existing PRF checkout |
| Manifest example | Actual manifest or referenced definition and outcome are displayed |
| Pro-rata | Reference allocation and unmet amounts match the authoritative result |
| Progression | Stage ordering and status match the underlying programme |
| Simulation | Displayed comparisons match the underlying scenario results |
| Independent examination | Reproduction instructions and evidence resolve |
| Negative cases | Rejections and unresolved outcomes are displayed accurately |
| Public rendering | Featured notebooks render successfully |
| Website links | Featured public links resolve to the intended notebook |
| Claim consistency | Public presentation does not overstate the underlying evidence |

### 16.2 Regression boundaries

Preserve existing canonical identities, application semantics, historical evidence and source provenance.

Do not modify normative fixtures merely to improve presentation.

Historical notebooks that are not migrated may be explicitly archived or retained as historical evidence.

### 16.3 Qualification

A successful render is not protocol qualification.

A successful execution is not independent verification.

A passing local settlement demonstration is not production deployment qualification.

The release record must reflect the actual completed notebook validation scope.

## 17. Implementation work packages

### NME-01 — Inventory and ownership reconciliation

Classify existing notebooks by domain, owning application, dependency closure and intended audience.

Record dispositions: retain, migrate, consolidate, reclassify or archive.

**Acceptance:** Every registry entry has an explicit disposition; featured notebooks have identified dependency and evidence owners.

### NME-02 — PRF/Sew separation and dependency migration

Remove Sew-centric PRF branding and migrate selected notebooks to the appropriate pinned owners.

Reconcile host, package and external-application dependencies.

**Acceptance:** A flagship protocol-neutral PRF notebook executes without Sew-specific imports or runtime requirements.

### NME-03 — Public Research Lab homepage

Implement the new visitor-oriented homepage and ordered learning paths using the existing registry.

**Acceptance:** A newcomer can navigate to the pro-rata, manifest, simulation and independent research experiences without understanding internal subsystem names.

### NME-04 — Manifest to Outcome

Implement the introductory manifest experience using existing application and execution definitions.

**Acceptance:** The visitor can inspect a real definition, its applicable inputs and execution result, and compare a supported controlled variation.

### NME-05 — Pro-Rata Progression

Consolidate the flagship pro-rata journey and introduce the minimal reusable programme progression presentation.

**Acceptance:** The visitor can follow the reference scenario from definition through supported execution and examination stages, with unimplemented or unqualified connections identified.

### NME-06 — Simulation and Adversarial Comparison

Implement reusable rendering of simulation progression, baseline comparison and outcomes.

**Acceptance:** A withdrawal-related baseline and adversarial variation can be examined, compared and reproduced from their underlying results.

### NME-07 — Independent Examination and Researcher Interaction

Modernise the existing research notebooks and connect supported researcher interaction and appeal-bond scenarios.

**Acceptance:** At least one supported agreement scenario and one challenge, disagreement or acceptance-deficiency scenario are presented accurately.

### NME-08 — Concepts, Use-Cases and External Applications

Present existing concept definitions, applicable invariant evaluations and representative external application composition.

**Acceptance:** Visitors can distinguish a concept definition from its application and enforcement, and examine Sew as an external PRF consumer.

### NME-09 — Portable Package Demonstrations

Modernise selected extracted-package demonstrations and validate dependency isolation.

**Acceptance:** At least canonical encoding and portable allocation examples execute using their appropriate pinned package dependencies without Sew.

### NME-10 — Publication and Bounded Qualification

Run featured notebook validation, update release records and connect the public website.

**Acceptance:** All featured notebook paths render, resolve their evidence, accurately describe qualification scope and link to their intended implementations.

## 18. Work package dependencies

```text
NME-01 Inventory
    |
    +-- NME-02 Separation and migration
    |       |
    |       +-- NME-04 Manifest to Outcome
    |       |       |
    |       |       +-- NME-05 Pro-rata progression
    |       |
    |       +-- NME-06 Simulation
    |       |
    |       +-- NME-07 Independent examination
    |       |
    |       +-- NME-08 Concepts and applications
    |       |
    |       +-- NME-09 Portable packages
    |
    +-- NME-03 Research Lab homepage

NME-02 through NME-09
    |
    v
NME-10 Publication and qualification
```

The homepage, presentation helpers and notebook editorial work may proceed in parallel with dependency migration.

Only actual implementation dependencies should block execution work.

NME-07 must reuse the existing research and Economic and Assurance Simulation implementations. It must not duplicate their outstanding qualification work.

## 19. Definition of done

V1 is complete when:

- PRF is presented independently of Sew.
- Sew is recognisable as an external application.
- The homepage communicates PRF's value to newcomers.
- Manifests are prominently demonstrated through executable work.
- Pro-rata provides a coherent financial application progression.
- Simulation exposes economic behaviour, comparisons and counterexamples.
- Independent examination demonstrates supported research workflows.
- Concepts and use-cases connect definitions to applicable evaluation and enforcement.
- Extracted packages are represented accurately and consumed where appropriate.
- Featured notebooks are reproducible within their declared scope.
- Publication does not overstate implementation or qualification status.

## 20. Starting instruction

Begin with repository inspection, notebook ownership classification and dependency reconciliation.

Reuse existing notebook implementations, fixtures, programme outputs, registry metadata and presentation helpers wherever sufficient.

Prioritise the visitor's understanding of the problem and outcome.

Do not begin by redesigning PRF internals, introducing new abstractions or migrating every historical notebook.

Where the underlying capability is missing, incomplete or unqualified, expose that limitation explicitly and identify the owning implementation dependency.

The primary objective is a compelling, accurate and executable demonstration of what PRF enables.





1. Improve the types of fixtures
I would distinguish five fixture categories, reusing the existing fixture and artifact mechanisms.
Fixture category	Purpose	Primary audience
Learning fixtures	Small, understandable examples explaining one concept	Newcomers
Application fixtures	Realistic sequences of economic operations	Builders
Adversarial fixtures	Alternative behaviour, failures and counterexamples	Security researchers
Conformance fixtures	Reproduction across implementations and runtimes	Engineers
Forensic fixtures	Retained transactions, receipts, state observations and evidence	Auditors and researchers

The same reference application should support multiple categories.

For example, the pro-rata shortfall scenario can be a simple introductory allocation, a complete settlement application, an adversarial withdrawal simulation, a cross-runtime conformance exercise and a forensic investigation.

Do not replace existing golden fixtures or canonical conformance vectors. Add learning-oriented compositions that reference them where appropriate.
2. Proposed flagship fixture collection
Rather than creating dozens of unrelated examples, I would establish six fixture families that progressively reveal the capabilities of PRF.
ID	Fixture family	What it demonstrates	Priority
FX-01	Transacting and economic effects	Transactions, atomicity, state, effects and ordering	P0
FX-02	Multi-actor pro-rata settlement	Allocation, funding, rounding, obligations and entitlements	P0
FX-03	Manifest-defined applications	Composition, capabilities, policies and execution	P0
FX-04	Protected capital and withdrawal	Reservation, authority, activation, recovery and accounting	P0
FX-05	Independent examination	Forensics, counterexamples, reproduction and verification	P1
FX-06	Research economics and accountability	Incentives, appeal bonds, independence and ratification	P1

Sew would remain an additional application fixture family, demonstrating external integration and reuse.
3. Transacting — a significant presentation opportunity
I looked at the current PRF integration-dev implementation. There are already several relevant foundations:
Existing implementation	Presentation opportunity
pro_rata/transact.clj	Ordered operations, transient states and bounded transaction witnesses
transaction/protocol.clj	Atomic versioned state mutation and contention handling
transaction/ordering.clj	Transaction ordering evidence
protocol_transaction_realization.clj	Binding transaction witnesses and protocol realizations to the same canonical transition
Protected Capital Reservation Demo	Locally mined EVM transactions, rejection, reservation and stale-state protection

These provide the basis for several particularly compelling notebooks.
Notebook: Anatomy of a transaction
Start with something immediately recognisable: transferring money between two participants.
Illustrative transaction fixtureAlice
100
Opening balance

Bob
20
Opening balance


Transfer amount30 USDC

0
60
120





Alice — resulting balance70 USDC

Bob — resulting balance50 USDC


 Valid under the example balance rule
Effects: Alice −30, Bob +30. Total balance remains 120 USDC.Educational calculation, not a live PRF transaction. The notebook implementation should invoke the existing transaction and effect machinery.
Then progressively reveal what PRF can establish about the transaction.
Layer	What to expose
Intent	What Alice requested
Authority	Whether Alice is permitted to perform the operation
State before	The exact balances and applicable state version
Transaction	Ordered operations
Effects	Quantities debited and credited
Invariants	Conservation and non-negative balances
State after	Independently derivable resulting state
Admission	Whether the proposed transition can be committed
Receipt	Evidence of the supported execution outcome
Forensics	How another party reconstructs the transaction

This provides a foundation for explaining much more sophisticated financial activity.
Notebook: Same outcome, different transaction
This is potentially one of PRF's most interesting technical demonstrations.

Consider three participants with opening balances of 100, 0 and 0.
Transaction A
Alice pays Bob 40. Bob pays Carol 30.
Transaction B
Alice pays Bob 10 and Carol 30.


Identical final balances
Alice60


Bob10


Carol30



Equivalent net balance changes do not establish equivalent transaction histories, authority or intermediate behaviour.
Both transaction sequences produce the same final balances. But they have different:
- Ordered operations and intermediate states.
- Gross economic flows.
- Potential authority requirements.
- Transaction identities and forensic histories.
- Exposure to intermediate invariant failures.
PRF already distinguishes effect-exact and net-equivalent transaction bindings. This is a natural way to communicate their significance.
Notebook: A transaction that looks valid — but isn't
Reverse the ordering in Transaction A.
Step	Valid ordering	Reversed ordering
Opening	Alice 100, Bob 0, Carol 0	Alice 100, Bob 0, Carol 0
Operation 1	Alice pays Bob 40	Bob attempts to pay Carol 30
Intermediate state	Alice 60, Bob 40, Carol 0	Bob would have −30
Operation 2	Bob pays Carol 30	Alice would pay Bob 40
Result	Valid final balances	Transaction rejected

The net effects would appear identical if one simply aggregated the requested operations.

However, the reversed sequence violates the intermediate non-negative balance requirement. The existing ordered transaction witness implementation explicitly rejects intermediate underflow even when a later operation would repair it.

This is an excellent example of why verifying final balances is not always sufficient.
4. Improve pro-rata fixtures substantially
I would move beyond a single pool, three claimants and one allocation.

Keep that introductory fixture, but add increasing economic complexity through controlled variations.
Multi-actor settlement
Illustrative composed settlement fixture
Contributed70

Allocated70

Outstanding30



Plain text: two funders contribute 40 and 30 USDC. The application pools 70 USDC, where permitted by policy, and allocates 35, 21 and 14 against total claims of 100.

This builds on the existing Manifest Application and Execution extension, which already identifies multi-actor settlement and rounding as important examination cases.
Recommended pro-rata fixture variations
Fixture	Demonstrates
Multiple funders	Contribution ownership and provenance
Multiple obligations per beneficiary	Distinction between obligations and claim identities
Restricted funds	Eligibility and permitted use of capital
Different allocation weights	Configurable economic policies
Capped participants	Redistribution of excess allocation
Indivisible units	Rounding and deterministic tie-breaking
Fragmented funding	Differences between pooled and independently rounded settlement
Identity splitting	Whether changing allocation-row structure changes economic outcomes
Additional liquidity	Recovery and cumulative entitlement policies
Failed withdrawal	Retry without losing entitlements
Duplicate withdrawal	Prevention of repeated settlement
Different claim orders	Order independence under the applicable policy
Invalid proof or authority	Separation of computation from admission

These variations would also make the existing manifest experience more meaningful.
5. Make rounding a featured research demonstration
Rounding is often treated as a minor implementation detail. In reality, it can materially change who receives money.

Consider three contributors each providing one indivisible unit, with three beneficiaries of equal weight.
Pool before allocation
One allocation of 3 unitsAlice

1



Bob

1



Carol

1




Allocate independently
Three allocations of 1 unitAlice

3



Bob

0



Carol

0






Both approaches distribute exactly 3 units.
Illustrative largest-remainder allocation with fixed Alice-first tie-breaking in each independent allocation.
Both conserve funds. Both can correctly implement their declared allocation policy. Yet the outcomes differ dramatically.

This raises questions that researchers could immediately investigate: batching, aggregation, identity splitting, residual handling and cumulative settlement fairness.
Another compelling counterexample
Increasing available capital does not necessarily increase every participant's allocation under largest-remainder rounding.

With weights of 5:3:1:
Participant	4 units available	5 units available	Change
Alice	2	3	+1
Bob	1	2	+1
Carol	1	0	−1

Carol receives less despite more capital becoming available.

This is a particularly good introduction to the difference between:

Correct computation, desirable economic properties and proven guarantees.

The existing allocator and rounding fixtures should be used to examine these cases. No new rounding implementation is required.

6. Capital reservation, custody and accounting
Another underrepresented capability is the distinction between money being held, money being available and money being committed to an obligation.

The current PRF local EVM reservation demonstration already provides a strong fixture that can be adapted for the notebooks.
Where is the money?

DepositReserveRelease

Total custody100 USDC
10

20

70



Protected capital

10 USDC


Reserved for obligation

20 USDC


Available capital

70 USDC


State revision
1

Reserving 20 USDC reduces available capital without moving funds out of custody.Presentation prototype based on PRF's documented local EVM reservation demonstration.
The interesting security lesson is that a system can return to exactly the same economic balances while having a different history and state revision.

An old authorisation must not automatically become valid again just because those balances have returned.

The existing demonstration specifically examines this behaviour, including stale requests, duplicate release attempts and protection of the reserve floor.

I would feature it in a notebook titled Same Balance. Different State.
7. Programme progression, parallelism and transacting
The programme notebook should go beyond a list of successful stages.

There is substantial value in demonstrating the difference between execution progress and authoritative economic progress.
Progression	What it represents
Operational progression	Which computations are running or have finished
Semantic progression	Which defined stages and obligations have been satisfied
Transaction progression	Which ordered operations are being examined
Economic progression	Which allocations, effects or payments have occurred
Authority progression	Which approvals and admission requirements have been satisfied
Evidence progression	Which artifacts and receipts have been produced
Research progression	Which claims are established, challenged or unresolved

Parallel execution demonstration
Illustrative parallel execution timeline: independent workers finish at different times, followed by deterministic reduction and controlled finalization.
A compelling fixture would run the same supported workload with different worker counts, completion orders or interruption patterns, and examine whether the resulting semantic commitments remain identical.

This would introduce deterministic reduction, concurrency, checkpoints, recovery and finalization through an understandable example.

Important current boundary: PRF's SP-C closure document explicitly describes the pro-rata programme as a single-allocation vertical slice. Multi-allocation batch execution and hierarchical progress remain open.

The parallelism example should therefore use an existing supported parallel execution workload rather than imply that multi-allocation programmes already execute end to end.
8. Additional capabilities worth highlighting
I would considerably broaden the public notebook themes beyond simulation and protocol security.
Capability	Compelling notebook title	Presentation value
Transacting	What Actually Happens When Money Moves?	10/10
Manifests	From Financial Rules to Executable Outcomes	10/10
Economic composition	Build a Financial Application from Reusable Capabilities	10/10
Pro-rata	When There Isn't Enough Money	10/10
Forensics	Follow the Money. Reconstruct the Decision.	10/10
Independent examination	Don't Trust My Result — Reproduce It	10/10
Authority	A Valid Calculation Is Not Permission to Execute	9.5/10
Rounding	Where Does the Last Cent Go?	9.5/10
Accounting	Every Unit of Capital, Accounted For	9.5/10
Parallel execution	Different Execution Orders. Same Result?	9/10
Research incentives	When Researchers Disagree	9/10
Concepts	What Does Fair Actually Mean?	9/10
Cancellation	Can an Authorised Operation Be Safely Cancelled?	8.5/10
Recovery	What Happens After Something Fails?	8.5/10
Availability	Can You Still Verify the Result Without Its Producer?	8.5/10
Portability	One Definition, Multiple Implementations	8.5/10
Checkpoints	How Do We Know Which State Is Current?	8/10
Dependency qualification	What If a Dependency Changes?	8/10

Scores are subjective assessments of communication value, not implementation maturity.
Forensics should be particularly prominent
Rather than showing an evidence graph immediately, start with an incident.
Carol expected to receive 14 USDC but claims she received nothing. The operator reports that settlement completed successfully. Can an independent investigator establish what happened?

The researcher should be able to examine:

Find the obligation
Identify the original claim and applicable policy.


Inspect the manifest
Establish which operation and rules applied.


Reconstruct the allocation
Determine Carol's committed entitlement.


Examine admission
Check which result was accepted and under which authority.


Inspect transactions
Identify successful, rejected or missing transfers.


Examine receipts
Determine what the retained evidence actually establishes.


Reconcile accounting
Identify any outstanding liability.


Publish a finding
Record the conclusion and its limitations.


This makes evidence graphs, canonical identities, transaction receipts and research findings relevant to a practical problem.

The incident can be a deliberately constructed fixture; it must not be represented as an actual historical incident.

9. Connect the Economic Core and Assurance Core through fixtures
Rather than presenting the two cores as separate technical subsystems, demonstrate how they participate in the same application.
Application manifest
Definitions · Use-cases · Policies · Capabilities

Economic Core

Transacting

Allocation

Custody

Accounting

Settlement

Incentives


Assurance Core

Simulation

Invariant evaluation

Reconstruction

Verification

Forensics

Ratification




Economic and assurance outcomes
Effects · Decisions · Evidence · Receipts

Plain-text equivalent: the manifest identifies the application composition. Economic capabilities produce and account for applicable effects, while assurance capabilities examine execution and establish bounded claims about its correctness and acceptance.

This is a conceptual presentation of the architecture, not a claim that every listed capability is composed into one currently qualified execution route.
10. Fixture design improvements
There are some general improvements I would apply to all new public fixtures.
Improvement	Reason
Stable, readable actor names	Follow participants across multiple notebooks
Explicit economic roles	Distinguish funder, owner, beneficiary, operator and researcher
Explicit starting state	Make state transitions understandable
Integer base units with human-readable display	Preserve exact arithmetic while remaining accessible
Multiple operations over time	Demonstrate progression rather than isolated calculations
Baseline and controlled variants	Make comparative examination straightforward
Expected invariants	Explain what is supposed to remain true
Expected rejection cases	Show what must not happen
Observable accounting	Explain the disposition of every unit
Actual versus expected outcomes	Avoid circular verification
Explicit evidence references	Support independent examination
Fixed logical time or deterministic seeds	Improve reproducibility
Declared implementation revisions	Preserve source and dependency identity
Fixture lineage	Relate variants to their originating scenario

Separate expected outcomes from executable inputs
This is particularly important for researcher workflows.

A researcher should be able to receive the input fixture, manifest, definitions and evaluation requirements without necessarily receiving the expected result.

Otherwise, the demonstration risks showing reproduction of a supplied answer rather than independent computation.

The existing research/reproduction_fixture.clj already follows this principle for a deliberately small reference computation.

Extend that presentation pattern to richer financial examples.
Fixture variations rather than duplication
For example:
pro-rata-shortfall-v1
    baseline
    insufficient-funding
    restricted-capital
    rounding
    split-obligation
    reordered-withdrawals
    failed-transfer
    duplicate-withdrawal
    additional-liquidity
    stale-authority
    modified-evidence


These are conceptual fixture identifiers, not a proposed replacement fixture schema.

Where supported, variants should reference a baseline and declare a controlled difference. Existing immutable fixtures should remain unchanged.
11. Demonstrate composition across applications
A particularly valuable way to communicate the separation of PRF and Sew is to show the same reusable mechanism in multiple contexts.
Reusable capability	Financial application	Research application	Sew application
Pro-rata	Shortfall settlement	Research reward distribution	Slashing distribution
Appeal bond	Challenge an economic claim	Challenge a research finding	Challenge a dispute outcome
Accounting	Capital and liabilities	Rewards and bond disposition	Escrow and resolver balances
Authority	Approve settlement	Accept research responsibility	Authorise dispute actions
Cancellation	Cancel pending operation	Withdraw an eligible submission	Cancel eligible escrow
Consensus	Approve defined decisions	Ratify findings	Application-defined resolver agreement
Forensics	Investigate payment discrepancy	Examine conflicting research	Reconstruct dispute settlement

This could become a notebook titled One Capability. Many Applications.

The demonstration should explicitly identify shared implementation boundaries. Similar names or economic behaviour alone do not establish implementation reuse.
12. Proposed revised notebook navigation
PRF Lab
Explore, transact, build, challenge and verify.
Transact
Transactions, effects, authority and state.


Allocate and settle
Pro-rata, rounding, capital and withdrawals.


Build applications
Manifests, composition, concepts and use-cases.


Simulate and challenge
Scenarios, strategies, adversarial behaviour.


Investigate
Transactions, accounting, receipts and forensics.


Research and ratify
Independence, findings, incentives and challenges.


Verify
Reconstruction, conformance, proofs and admission.


Explore execution
Progressions, parallelism, checkpoints and recovery.


Integrate
Portable packages, Sew and external applications.


This is much closer to how a prospective user thinks about what they want to accomplish.
13. Minimal additions to the implementation contract
I would extend the existing NME work packages rather than establish a separate project.
ID	Additional work package	Acceptance criterion
NME-11	Shared public reference fixtures	Reusable baseline fixtures and controlled variations without duplicating normative semantics
NME-12	Transacting and effects	Demonstrate successful, rejected and reordered transactions with state and effects
NME-13	Multi-actor settlement and rounding	Demonstrate pooling, fragmentation, rounding and allocation identity differences
NME-14	Capital, accounting and progression	Present capital reservation, liabilities, withdrawals and stale-state rejection
NME-15	Incident-based forensic examination	Reconstruct a disputed economic outcome using existing evidence machinery
NME-16	Cross-application capability demonstration	Show actual reusable boundaries across pro-rata, research and Sew

NME-11 should begin alongside the existing inventory work. The other tasks should be incorporated into the corresponding manifest, pro-rata, simulation and research learning paths.
14. Prioritisation
Transacting and atomic effects

10.0




Multi-actor settlement and rounding

9.8




Manifest-defined execution

9.8




Incident-based forensic examination

9.7




Capital reservation and accounting

9.5




Adversarial fixture comparisons

9.4




Programme progression

9.3




Cross-application reuse

9.0




Research incentives and challenges

9.0




Parallelism and recovery

8.5




Estimated presentation value for the next notebook refresh, out of 10.
15. The sweet spot
I would aim for six exceptional introductory notebooks before expanding the wider catalogue.
Notebook	Fundamental value demonstrated
1. Anatomy of a Transaction	Transacting, effects, state and atomicity
2. From Manifest to Outcome	Definable and composable financial applications
3. When There Isn't Enough Money	Pro-rata, settlement, fairness and rounding
4. Same Balance. Different State.	Authority, capital lifecycle and security
5. Follow the Money	Accounting, receipts and forensic reconstruction
6. When Researchers Disagree	Independent examination, incentives and ratification

Together, these communicate an important distinction:

PRF is not merely concerned with whether a financial mechanism calculates the correct answer. It is concerned with how that mechanism is defined, how participants transact, how outcomes are authorised, what economic consequences occur, and how independent parties can subsequently examine those consequences.

That is a considerably more compelling proposition than presenting PRF predominantly as a protocol security simulator.
