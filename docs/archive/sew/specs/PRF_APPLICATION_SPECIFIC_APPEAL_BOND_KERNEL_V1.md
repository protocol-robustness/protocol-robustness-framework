# PRF Application-Specific Appeal Bond Kernel V1

> **Archived — extracted to Sew-owned repositories.** This document describes Sew-specific behaviour, qualification, or research that is no longer owned by the protocol-neutral PRF repository. A frozen copy is retained in `Sew-Protocol/prf-sew-model-extensions` (`migration/prf-docs/docs/`). Revalidate every path, revision and status claim before relying on it; it is not a current PRF specification or qualification claim. Original location: `docs/specs/PRF_APPLICATION_SPECIFIC_APPEAL_BOND_KERNEL_V1.md`. See [`archive/README.md`](../../../../README.md) and `docs/research/EXTRACTED_REPOSITORIES.md`.

## Identity, Custody, Outcome and Disposition

**Status:** Proposed implementation contract  
**Suggested location:** `docs/archive/sew/specs/PRF_APPLICATION_SPECIFIC_APPEAL_BOND_KERNEL_V1.md`

**Initial implementation:** `mechanisms/appeal-bond-kernel/`

## 1. Objective

Establish a minimal, reusable appeal-bond kernel that supports application-specific challenges through deterministic economic transitions.

An application must be able to require a participant to commit capital against a formal challenge and subsequently determine the disposition of that capital according to a verified outcome and a previously established policy.

The kernel must support different applications without interpreting their domain-specific meanings.

Initial reference applications:

1. Sew dispute-resolution appeals.
2. Researcher challenges against research findings.

The kernel shall preserve relevant semantics already implemented in Sew rather than independently reinventing appeal-bond behaviour.

## 2. Definition

An appeal bond is a quantity of an identified asset committed by or on behalf of a participant against a specific application-scoped challenge or appeal.

Its disposition is governed by an identified policy and an applicable, authorised outcome.

An appeal bond is distinct from:

- Persistent staking.
- An ordinary escrow payment.
- A researcher reward.
- A general-purpose penalty.
- An unbacked payment obligation.

A successful challenge and the return of its bond are separate from eligibility for any additional reward.

## 3. Implementation principles

- Maximise appropriate reuse of existing PRF and Sew implementations.
- Keep the kernel pure and deterministic.
- Make application scope explicit.
- Use exact integer arithmetic.
- Preserve existing canonical identities and historical artifacts.
- Separate outcome determination from economic disposition.
- Separate transition calculation from authoritative execution.
- Reuse existing accounting, economic effect and evidence contracts.
- Introduce no unnecessary extension, registry or workflow infrastructure.
- Do not require Sew, research infrastructure or simulation dependencies to execute the kernel.

## 4. Existing implementation reuse

Review and reuse the following authoritative implementations:

### Sew appeal-bond semantics

From `Sew-Protocol/prf-sew-model-extensions`:

- `appeal_bond_projection.clj`
- `accounting.clj`
- `resolution.clj`
- Existing appeal-bond conservation and attribution queries.
- Existing appeal-bond lifecycle and disposition scenarios.

Relevant operations include:

- `post-appeal-bond`
- `record-bond-disposition-by-id`
- `settle-appeal-bond-on-resolution`
- `slash-bond`
- `return-bond`
- `return-all-bonds-for-workflow`

### PRF shared functionality

Reuse where appropriate:

- Held-position accounting.
- Held-adjustment records.
- Economic effect contracts.
- Slash-distribution calculation.
- Pro-rata allocation.
- Canonical encoding and commitments.
- Operation identity and idempotency.
- Existing transition and capital lifecycle machinery.
- Evidence attribution and verification.

The implementation must identify which existing functions can be reused directly, which require extraction, and which remain application-owned.

Do not copy an existing implementation into a competing authoritative namespace.

## 5. Kernel boundary

### The kernel owns

- Bond identity and immutable economic terms.
- Bond lifecycle.
- Exact amount validation.
- Funding and custody requirements.
- Binding to the application challenge.
- Binding to the applicable disposition policy.
- Disposition derivation.
- Remaining held amount.
- Terminal-state exclusivity.
- Economic conservation.

### The application owns

- Challenge eligibility.
- Meaning of the challenged subject.
- Bond amount selection.
- Adjudication requirements.
- Outcome verification.
- Authority selection.
- Appeal and expiry policy.
- Distribution recipient selection.
- Research or protocol-specific consequences.

### Execution adapters own

- Actual asset transfers.
- Custody mutation.
- Authority and predecessor-state verification.
- Atomic commitment.
- Concurrent operation fencing.
- Persistence and evidence publication.

The kernel shall not directly modify a database, wallet, smart contract or mutable global ledger.

## 6. Identity

Every appeal bond must be bound to an exact application scope and challenge identity.

Required semantic fields:

- Bond identity.
- Application identity.
- Challenge identity or root.
- Challenged subject identity or root.
- Payer identity.
- Funder identity.
- Asset identity.
- Posted amount.
- Custodied amount.
- Applicable policy identity or root.
- Posting operation identity.
- Custody position reference.

Where an application uses review rounds, dispute levels or appeal ordinals, retain these as application-scoped references.

The generic kernel must not require an escrow workflow, dispute resolver or specific escalation structure.

A bond must not be identified solely by a participant address, aggregate balance or challenged subject.

Distinct challenges against the same subject must have distinguishable bond identities.

### Anonymous and pseudonymous participants

A researcher may submit a formal finding challenge anonymously. The kernel must not require a legal name, public researcher profile or other real-world identity. It must bind the challenge and bond to a stable, verifiable principal within the application, which may be represented by an opaque identifier, pseudonym or cryptographic commitment.

Anonymity does not remove the need to verify authority and control. The research application or its execution adapter must verify the credential, signature or other permitted proof that authorizes the challenge and controls any refund claim, without requiring public disclosure of the researcher's identity. The kernel treats the verified principal as opaque and must not perform identity resolution.

The payer, funder, challenger and refund beneficiary may be different parties. A relayer or third party may fund a challenge where the application policy permits it. The frozen policy must specify who may receive a refund and how that beneficiary is bound to the custody position or a verifiable claim credential; the kernel must not infer that the payer or funder is the challenger or beneficiary. Identity disclosure, Sybil resistance and any eligibility rules remain application-owned policy concerns.

## 7. Application-specific policy

The application must supply a policy that determines:

- Required bond amount.
- Permitted asset.
- Any applicable posting fee.
- Permitted disposition outcomes.
- Refund beneficiary.
- Forfeiture destination or distribution rule.
- Applicable authority.
- Expiry or cancellation conditions.

The applicable policy must be frozen or immutably referenced when the bond is posted.

Changes to an application's default policy must not silently modify existing bond terms.

The kernel must not introduce a general-purpose policy language.

For V1, explicit policy parameters and existing policy references are sufficient.

## 8. Lifecycle

The minimum persistent lifecycle consists of:

- Unfunded, if preparation is represented separately.
- Held.
- Refunded.
- Forfeited.

Unfunded preparation is not evidence that capital has been committed.

A bond enters the held state only after the applicable funding condition has been established.

Refunded and forfeited are terminal economic dispositions.

An inconclusive or unresolved application outcome does not automatically create a terminal bond disposition.

Expiry and cancellation may result in a refund only where explicitly permitted by the frozen policy.

Avoid adding intermediate states that do not affect eligibility, custody or permitted transitions.

## 9. Posting and custody

Posting must establish:

1. A valid bond identity.
2. A valid application and challenge reference.
3. Valid immutable economic terms.
4. A positive integer amount.
5. An identified asset.
6. The applicable funding condition.
7. A unique custody position.

The kernel must not infer funding from a caller assertion that a payment occurred.

For modeled execution, the simulation adapter must supply an explicit modeled custody result.

For authoritative execution, the adapter must verify the actual custody outcome according to the applicable execution contract.

Where fees are permitted, preserve the distinction between:

- Gross amount posted.
- Posting fee.
- Amount actually held.
- Remaining custody.

No fee shall be introduced by default.

## 10. Application outcome binding

The kernel consumes an application outcome through a narrowly defined admission boundary.

An admitted outcome must be bound to:

- Exact application.
- Exact challenge.
- Exact challenged subject.
- Applicable policy.
- Outcome identity.
- Applicable adjudication or verification authority.

The application determines whether the outcome is valid and authorised.

The kernel verifies that the admitted outcome context matches the bond being disposed of and that its proposed disposition is permitted.

An arbitrary Boolean, outcome label or non-empty hash is not sufficient evidence of valid adjudication.

Reuse existing application outcome and authority-verification contracts where available.

The kernel shall not implement a new consensus, adjudication or research-validity system.

## 11. Disposition

The minimum supported dispositions are:

### Refund

Release the held amount to the beneficiary determined by the frozen refund policy.

### Forfeit

Release the held amount according to the frozen forfeiture policy.

Forfeited amounts may be assigned to:

- A reserve.
- A specified beneficiary.
- Multiple eligible beneficiaries.
- Another explicitly supported economic destination.

Where distribution is required, reuse existing slash-distribution or pro-rata functionality.

The kernel must not implement another allocation algorithm.

### No disposition

An unresolved, inconclusive or unauthorised outcome shall not cause a refund or forfeiture unless an independently applicable expiry or cancellation condition permits it.

A failed disposition attempt must leave the committed bond state unchanged.

## 12. Economic invariants

Every accepted transition must preserve the following properties:

### AB-I01 — Identity uniqueness

A bond has an unambiguous identity within its application scope.

### AB-I02 — Exact amounts

Economic amounts use non-negative integer units.

Posting requires a positive amount.

### AB-I03 — Asset consistency

Funding, custody and disposition refer to the same identified asset.

### AB-I04 — Funding conservation

Gross posted capital equals permitted posting fees plus custodied capital.

### AB-I05 — Custody conservation

Custodied capital equals remaining custody plus completed dispositions.

### AB-I06 — Non-negative custody

Remaining custody cannot become negative.

### AB-I07 — Bounded disposition

A disposition cannot exceed the remaining held amount.

### AB-I08 — Terminal exclusivity

A bond cannot be both refunded and forfeited.

### AB-I09 — Terminal immutability

A terminal bond cannot be disposed of again.

### AB-I10 — Outcome binding

An outcome associated with one application, subject or challenge cannot dispose of a different bond.

### AB-I11 — Policy binding

Disposition must follow the policy applicable when the bond was posted.

### AB-I12 — Authority boundary

An unauthorised outcome cannot cause authoritative disposition.

### AB-I13 — Atomic execution

Bond disposition and corresponding custody and accounting effects must commit consistently at the execution boundary.

### AB-I14 — Historical reproducibility

The recorded lifecycle and accepted transition inputs must permit deterministic reconstruction of the resulting bond state.

## 13. Minimal public interface

The initial interface should support:

- Construct and validate bond terms.
- Derive a posting transition.
- Inspect bond state.
- Derive a disposition transition.
- Validate a transition.
- Check conservation and lifecycle invariants.

The exact namespace and function names should follow the existing PRF conventions.

Use ordinary immutable Clojure data structures.

The kernel receives explicit inputs and returns accepted or rejected transition results, including the resulting state and required economic effects.

Do not introduce a new DSL, database or service.

## 14. Economic effects

The kernel shall return or derive effects using existing PRF economic effect contracts wherever applicable.

Potential effects include:

- Recognition of held capital.
- Deduction from a held position.
- Creation of a refund entitlement.
- Creation of a distribution entitlement.
- Recognition of a permitted fee.

An entitlement or effect intent does not establish that a transfer occurred.

The execution adapter remains responsible for admission, atomic application, and recording the realised custody outcome.

Where existing effect contracts cannot express a required operation, identify the precise gap before extending them.

## 15. Idempotency and concurrency

Every state-changing operation must have an explicit operation identity.

Identical retries must not produce duplicate economic effects.

A conflicting operation reusing an existing identity must be rejected.

Competing terminal dispositions must not both commit.

The pure kernel establishes transition legality against its supplied predecessor state.

The authoritative execution adapter must enforce the relevant current-state fence.

Do not claim that a pure function alone provides concurrent execution safety.

## 16. Evidence and forensics

The existing evidence machinery should record, where applicable:

- Bond identity.
- Application and challenge references.
- Applicable policy.
- Posting operation.
- Funding basis.
- Asset and amount.
- Before and after custody.
- Admitted outcome.
- Disposition operation.
- Derived economic effects.
- Realised execution result.

Researchers must be able to reconstruct the lifecycle and inspect why a particular bond was refunded or forfeited.

For anonymous or pseudonymous challenges, lifecycle evidence must retain the stable application-scoped principal and the proofs or references needed for authorized verification, while avoiding any implication that the researcher's real-world identity is known or publicly attributable. Evidence must support deterministic reconstruction without requiring public identity disclosure.

Modeled execution evidence must remain distinguishable from observed or authoritative execution evidence.

Do not introduce a separate appeal-bond evidence registry.

## 17. Sew compatibility

Existing Sew appeal-bond behaviour provides the first reference.

Preserve:

- Existing bond identities.
- Existing projection schemas and canonical roots.
- Existing application-specific resolution rules.
- Existing fee and distribution semantics.
- Existing recorded evidence.

Extract common transitions only where their equivalence can be established.

The initial implementation must exercise the extracted kernel against representative Sew-derived lifecycle vectors.

Where practical, migrate one existing Sew application path to consume the kernel through a narrow adapter.

If migration would alter historical semantics, introduce a dependency cycle or exceed the V1 budget, retain the existing Sew implementation and document the precise compatibility blocker.

Do not claim that the existing Sew implementation has been migrated unless its actual execution path consumes the shared kernel.

## 18. Researcher finding challenges

The first additional application shall demonstrate a researcher formally challenging another researcher's finding.

The application binds the bond to:

- Exact research finding.
- Challenge submission.
- Challenger, represented by a stable application-scoped principal that may be anonymous or pseudonymous.
- Research policy.
- Applicable review or adjudication authority.

The application must verify that the challenger controls the relevant challenge and any refund claim under its policy. A public researcher identity is not required by the kernel. Funding may be relayed or provided by another party where the policy allows it, and must not itself reveal or establish the challenger's identity.

The minimum outcome mapping is:

- Successful challenge → refund.
- Unsuccessful challenge → forfeiture.
- Unresolved or inconclusive challenge → no automatic disposition.

Expiry and cancellation follow explicit policy.

A successful challenge may separately establish eligibility for an existing researcher reward contribution class.

The appeal-bond kernel must not determine reward eligibility, grant ratification or supersede a finding.

These remain responsibilities of existing research and incentive contracts.

Ordinary questions, reproduction attempts and dissent must not automatically require a bond.

The bonded interaction is a formal finding challenge, distinct from the existing researcher challenge campaign mechanism.

## 19. Simulation integration

The kernel must support deterministic modeled execution without modification.

Simulation should invoke the same kernel functions as the application adapter.

The initial simulation example must demonstrate:

1. Posting an appeal bond.
2. A successful challenge and refund.
3. An unsuccessful challenge and forfeiture.
4. An unresolved challenge.
5. Rejection of duplicate disposition.
6. Conservation across the simulated lifecycle.

The model supplies participant behaviour, modeled funding and adjudication outcomes.

The kernel supplies the actual economic transition logic.

Do not create separate simulation-only implementations of refund or forfeiture arithmetic.

Broader researcher incentive, collusion and ratification simulation is a downstream consumer of this contract.

## 20. Concepts, use cases and manifests

Reference existing concept identities where available.

Relevant concepts include:

- Appeal bond.
- Challenge.
- Custody.
- Outcome.
- Accountability.
- Refund.
- Forfeiture.
- Economic disposition.
- Conservation.

Any missing normative concept must be identified rather than silently redefined.

Researcher finding challenges should be represented through the existing use-case and application contracts.

Application manifests should identify the selected bond capability, policies, participants, required outcomes and economic effects.

The kernel must not introduce another concept or use-case registry.

## 21. Source organisation

Suggested in-tree layout:

    mechanisms/
      appeal-bond-kernel/
        README.md
        src/
        test/

    examples/
      research/
        bonded-finding-challenge/

    evaluation/
      scenarios/
        research/

The kernel source location must respect existing namespace and component-profile conventions.

Existing research implementation remains with its current owner.

Existing Sew-specific implementation remains Sew-owned.

A separate repository, additional language implementations and onchain deployment are not V1 requirements.

## 22. Explicit exclusions

V1 does not include:

- A new escrow system.
- General-purpose staking.
- A new slash-distribution algorithm.
- An adjudication engine.
- A new researcher consensus mechanism.
- A new rewards system.
- A universal application outcome language.
- Partial or repeated dispositions unless required for compatibility with an existing reference profile.
- Cross-chain custody.
- Production smart-contract deployment.
- A new persistence or evidence system.
- Comprehensive researcher incentive simulation.

These capabilities may compose with the kernel through existing contracts or subsequent narrowly scoped work.

## 23. Completion criteria

V1 is complete when:

1. A pure application-independent appeal-bond kernel exists.
2. Existing relevant lifecycle logic has been reused or extracted rather than duplicated.
3. Bond identity, asset, amount and policy are explicitly bound.
4. Posting, refund and forfeiture are supported.
5. Unresolved or unauthorised outcomes cannot cause disposition.
6. Conservation and terminal exclusivity are tested.
7. Representative Sew-derived lifecycle vectors execute against the kernel.
8. A researcher finding challenge demonstrates a second application.
9. Both applications exercise the same generic economic transitions.
10. Modeled execution and authoritative custody claims remain distinct.
11. Existing canonical identities and historical evidence remain intact.
12. Existing affected consumers and focused tests pass.
13. Remaining integration limitations are documented.

A production deployment is not necessary to accept V1 as an in-tree kernel implementation.

## 24. Definition of success

An application developer can define a formal challenge, require an appeal bond, establish its custody, supply an admitted outcome and derive the correct disposition without implementing bond lifecycle or conservation logic independently.
