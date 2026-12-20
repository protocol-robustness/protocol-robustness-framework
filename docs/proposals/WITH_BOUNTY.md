# WITH-BOUNTY: Generic Bounty Composition for Framework Extensions

> **Path note (2026-12-20).** Paths, commands and revisions in this document may predate the repository extraction. Treat cited paths as historical unless the text says otherwise. Current layout: [`../research/REPOSITORY_LAYOUT.md`](../research/REPOSITORY_LAYOUT.md); current pins: [`../research/EXTRACTED_REPOSITORIES.md`](../research/EXTRACTED_REPOSITORIES.md). Tracked in [`docs/research/DOCUMENTATION_GAP_REGISTER.md`](../research/DOCUMENTATION_GAP_REGISTER.md).

Status: **Design note; implementation status qualified below**
Date: 2026-08-04
Review status: Pre-review revision incorporating boundary and sequencing corrections.
Decisions are locked in `docs/architecture/ADR-0006-with-bounty-composition.md`.

Scope: Generic economics composition, typed effects, protocol adapters, evidence,
verification, and the Sew reference mapping — as the first post-review reference
composition of ADR-0005 Phase 6.

## 1. Purpose

`with-bounty` is a reusable composition construct for attaching a conditional
bounty to an otherwise valid framework operation. It is not a new protocol
action, a direct custody mutation, or a Sew-specific calculation.

The intended shape:

```text
base operation
    ↓
with-bounty policy
    ↓
eligibility evaluation
    ↓
bounty amount calculation
    ↓
normalised bounty effect (obligation-create.v2)
    ↓
adapter support validation
    ↓
composition application plan
    ↓
protocol transition (Sew canonical paths only)
    ↓
evidence and verification
```

## 2. This revision separates four objectives

A single implementation cannot carry all four of these at once without
expanding the pre-review surface:

1. **Proving ADR-0005's composition model.**
2. **Implementing a bounty composition.**
3. **Extending Sew's custody and obligation lifecycle.**
4. **Demonstrating an extension ecosystem with independent assurance.**

| Objective | Tranche | Evidence |
|---|---|---|
| Composition model | Before review (optional, compile/hash-only) | Pure compile/evaluate fixture, no mutation |
| Bounty composition | Immediately after review (Stage B) | Vertical slice with structural verification |
| Sew custody + obligation lifecycle | After review (Stage B), then split | Creation rules in the slice; lifecycle later |
| Ecosystem + independent assurance | Later roadmap (Stages C–D) | Only after package boundaries are stable |

## 3. Component-to-primitive mapping

Every proposed component reuses an existing primitive; nothing in this note
introduces a second representation of an existing concept.

| Proposed component | Existing primitive |
|---|---|
| Extension manifest, sealed classification | `framework/src/resolver_sim/extensions/manifest.clj` (ADR-0005) |
| Capability registry, collision, freeze | `framework/src/resolver_sim/extensions/registry.clj` |
| Frozen transitive resolution, resolution root | `framework/src/resolver_sim/extensions/resolution.clj` |
| Lockfile | `framework/src/resolver_sim/extensions/lockfile.clj` |
| Invocation + envelope | `framework/src/resolver_sim/extensions/execution.clj`, `envelope.clj` |
| Base composition pipeline | `src/resolver_sim/composition/{contract,combination,compiler,plan,execution}.clj` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)* |
| Eligibility / amount schemas | `framework/src/resolver_sim/economics/schemas.clj` (`core-schemas`) |
| Effect schema + validation + adapter support | `framework/src/resolver_sim/economics/effects.clj` |
| Parameter attribution | `framework/src/resolver_sim/util/attribution.clj` (reused, not redefined) |
| Base application plan (v1/v2 precedent) | `framework/src/resolver_sim/economics/slash_distribution_application_plan.clj` |
| Bounty payable + backing lifecycle | `framework/src/resolver_sim/economics/bounty_payable.clj`, `bounty_payable_backing.clj` |
| Sew application of plans | `protocols_src/resolver_sim/protocols/sew/apply_slash_distribution.clj` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)* |
| Held-custody canonical path | `resolver-sim.accounting.held-adjustment`, `sew/accounting.clj` (`add-held`) |
| Domain hashing | `framework/src/resolver_sim/hash/canonical.clj` |

## 4. Core semantic model

A `with-bounty` policy wraps a **committed base result** and adds one bounty step.
The base remains authoritative; the bounty is supplementary and cannot rewrite it.

A first-version policy shape:

```clojure
{:composition/type :economics/with-bounty
 :composition/version 1

 :base
 {:plan/ref :plan/root
  :result/schema :prf/base-result.v1
  :result/root "sha256:..."}

 :bounty
 {:bounty/id :review-completion
  :eligibility
  {:capability/ref
   {:capability/kind :economics/eligibility
    :capability/id :organisation/review-bounty-eligible
    :capability/version 1}}
  :amount
  {:capability/ref
   {:capability/kind :economics/award-amount
    :capability/id :organisation/review-bounty-amount
    :capability/version 1}
   :basis {:source :base/result :field :resolved-amount}}
  :funding
  {:source :declared-reserve
   :parameter/address [:bounties :review-reserve]}
  :recipient
  {:source :event/actor}
  :effect-contract :prf.effect/obligation-create.v2
  :on-ineligible :skip
  :on-calculation-failure :abort-bounty
  :on-unsupported-effect :abort-before-mutation}}
```

### 4.1 The base is generic

The evaluator consumes a committed base result (`:base/result-root`), never a
Sew or slash-distribution invocation. The slash-distribution reference fixture
supplies a base *for the fixture only*; a later use over settlement, review
completion, or another economic action does not revise the generic v1 contract.

## 5. Capability separation

`with-bounty` uses distinct capability kinds (ADR-0005 §10, §13):

- `:economics/eligibility` — whether the bounty step may execute.
- `:economics/award-amount` — how much is owed.
- Funding — declared separately (`:declared-reserve`, `:base/gross`,
  `:external-sponsor`); v1 prefers declarative references.
- `:evidence/verifier` (Stage C+) — verification, selected independently.

The separation is:

```text
who may earn
≠ how much is earned
≠ where funding comes from
≠ what economic effect is created
≠ how a protocol applies it
≠ who verifies it
```

For `:declared-reserve`, evaluation and the Sew adapter both require a signed
`bounty-funding-source.v1` statement verified against an out-of-band trust
policy. It binds source root, reserve account, token, available amount,
operation, beneficiary and parameter context. `:base/gross` and
`:external-sponsor` remain unsupported until they have their own authenticated
source adapters. A funding authority signature authenticates that authority's
assertion; it does not by itself prove live on-chain reserves or token custody.

A direct payout is accepted only with a full-amount, signed
`bounty-direct-payout.v1` receipt from a trusted payout authority. The receipt
binds predecessor and successor payable roots, backing root, beneficiary,
token, operation, amount, sequence and payment reference. The adapter records
the externally executed payout; it does not implement a transfer rail. Partial
payouts, stale receipts, replays and unauthenticated settlement labels fail
closed.

## 6. Effect contract: obligation-create.v2

`:prf.effect/obligation-create.v1` keeps its committed meaning for historical
slash-distribution evidence. `with-bounty` introduces
`:prf.effect/obligation-create.v2`, which carries the fuller obligation shape
(token, owner, funding, subject, provenance). A migration/normalisation function
translates compatible v1 effects into the v2 internal representation.

```clojure
{:effect/type :obligation/create
 :effect/contract :prf.effect/obligation-create.v2
 :obligation/type :bounty-payable
 :obligation/id "sha256:..."
 :obligation/amount 500
 :obligation/token :token/usdc
 :obligation/owner :researcher/alice
 :obligation/funding
 {:source :declared-reserve
  :parameter-address [:bounties :review-reserve]
  :parameter-context-root "sha256:..."}
 :obligation/subject
 {:operation-root "sha256:..." :bounty-id :review-completion}
 :effect/provenance
 {:policy-root "sha256:..."
  :eligibility-invocation-id "sha256:..."
  :amount-invocation-id "sha256:..."
  :extensions/resolution-root "sha256:..."}}
```

The obligation ID is deterministic and versioned:

```clojure
(hash
 [:bounty-payable
  operation-root
  bounty-id
  recipient
  token
  amount
  policy-root])
```

## 7. Composition application plan

A dedicated, content-addressed composition plan composes **over** a base plan —
it is not an expanded slash-distribution v2 plan:

```text
with-bounty plan
├── base application-plan root
├── base result root
├── bounty effect root
├── combined effect-set root
└── composition preconditions
```

The plan is invalid unless the eligibility and amount capabilities resolve from
the frozen snapshot, all effects validate against their versioned schemas, the
selected adapter supports the exact effect contract, funding is available, and
all creation-time preconditions pass — **before any mutation**.

## 8. Creation rules vs lifecycle rules

`with-bounty` the composition owns **creation-time** invariants only:

- deterministic obligation identity;
- whether an obligation effect should be created;
- the amount and declared funding source;
- creation preconditions (funding availability, adapter support);
- no duplicate creation for the same composition operation.

A generic obligation / bounty-payable lifecycle owns the rest:

- paid / cancelled / outstanding reconciliation;
- partial payment;
- release of backing;
- terminal settlement conservation.

The payable artifact defines lifecycle labels and permitted transition edges.
The current Sew path records a locally modelled reserve adjustment and a backed
claimable. It does not authenticate external custody or payment, persist a
complete transition history, or provide bounty-specific payout reconciliation.
Those gaps are tracked in PRO-80 and PRO-81; do not read lifecycle labels as
evidence that settlement is complete.

The controlled direct-payout path now has a separate
`obligation-settlement.v1` record. It canonically binds the payable and backing
roots, payout receipt, parsed chain observation, chain/transaction/log location,
asset, recipient, fees, paid amount and residual liability. Replay verifies the
payout signer and a distinct chain-observer signer, reconstructs the full
payment deltas and recomputes the settlement root. A retained observation
signature is still an attestation by its configured observer: this verifier
does not by itself query a node or establish consensus inclusion/finality. An
optional JSON-RPC verifier now independently fetches the transaction receipt,
checks the exact `BountyPaid` event and canonical block identity, and verifies
that the configured endpoint's sampled `latest` or `finalized` head descends
from the receipt block. It returns the sampled head number and hash as the
`rpc-included-head-attestation` or `rpc-finalized-head-attestation`, so the
observation can be retained. Local qualification can require the included-head
attestation without requiring public-chain consensus finality. Both results are
RPC endpoint attestations, not consensus proofs or light clients.
The retained settlement binds chain-instance root, genesis hash, contract
runtime-code digest and observation-source identifier. Local qualification also
walks parent links from the payout block to the configured genesis and replays
the canonical signed settlement in a fresh Clojure process. The ancestry walk is
bounded and is intended for local qualification; public-chain qualification is
tracked separately.
Application-world reconciliation can be configured to require that live check;
without it, replay remains based on retained signed evidence. Observation classes
distinguish controlled execution, inclusion and finalized claims.
The caller supplies the expected chain ID, contract, asset and on-chain funding
source root; replay rejects substitutions. Because framework and EVM reserve
roots can use different hash schemes, the signed observation explicitly binds
the on-chain source root to the PRF funding-source root.
Sew can require and retain this artifact for an observed direct payout; its
existing receipt-only entry point remains an authority-attested local
accounting path and is not chain-settlement evidence.

The policy-bound shared-reserve shortfall model is described in
[`bounty-shortfall-allocation-v1.md`](../architecture/bounty-shortfall-allocation-v1.md).
It preserves approved liabilities across funding rounds and delegates realized
payments to `obligation-settlement.v1`. Current shortfall tests use local
fixtures; they do not qualify an EVM allocation or payout.

## 9. Verification

- **Structural verification is delivered per phase** with the artifact it checks
  (policy root; invocation/envelope; effect/plan; transition evidence).
- **Implementation replay** re-runs the exact sealed eligibility and amount
  implementations against committed inputs (Stage C).
- **Verifier terminology.** A separate extension package in this repository is a
  *separate/secondary verifier capability* — it is **not** described as
  *independent*. "Independent verifier" is reserved for meaningful implementation
  independence (clean-room, another runtime, or no reuse of producer evaluation
  code). This follows the existing conformance work's producer-vs-verifier
  distinction.

Evidence must never label implementation replay as independent verification.

## 10. Execution evidence

Each evaluation produces a composition envelope:

```clojure
{:composition/type :economics/with-bounty
 :composition/version 1
 :composition/policy-root "sha256:..."
 :composition/base-operation-root "sha256:..."
 :composition/status :applied

 :bounty/id :review-completion
 :bounty/eligibility {:invocation/evidence-envelope ... :result/domain-evidence ...}
 :bounty/amount      {:invocation/evidence-envelope ... :result/domain-evidence ...}

 :bounty/effect-root "sha256:..."
 :bounty/application-plan-root "sha256:..."
 :bounty/transition-evidence-root "sha256:..."

 :extensions/resolution-root "sha256:..."
 :verification/profile :implementation-replay}
```

For an ineligible bounty:

```clojure
{:composition/status :skipped
 :composition/reason :bounty-ineligible
 :bounty/effect-root nil
 :bounty/application-plan-root nil}
```

Omission is not acceptable: the evidence must show the declared bounty step
existed and why it produced no effect.

## 11. Failure semantics (creation-time)

| Condition | Result |
|---|---|
| Bounty ineligible | Base continues; bounty recorded as `:skipped` |
| Malformed eligibility / capability failure | Policy-defined; default aborts composition |
| Amount calculation failure | No bounty effect |
| Negative / non-numeric amount | Loud validation failure |
| Zero amount | Explicit `:zero-bounty`; no obligation |
| Unsupported effect | Planning fails before mutation |
| Insufficient declared funding | No obligation creation; loud funding violation |
| Adapter mutation failure | Transition fails atomically |
| Evidence construction failure | Transition non-admissible |

The policy declares `:bounty/failure-mode :base-independent | :transaction-fatal`.

## 12. Reference fixture (Stage B scope)

The first vertical slice stays narrow:

- one base type in the reference fixture (slash distribution as base result);
- one obligation type (`:bounty-payable`);
- one protocol (Sew), through canonical `add-held` and payable/backing paths;
- no partial payments unless already supported generically;
- no compatibility attestation;
- no benchmark publication claim;
- no "independent verification" claim.

## 13. Implementation sequence

### Stage A — before review: specification gate

1. Revise this note (done).
2. Land `docs/architecture/ADR-0006-with-bounty-composition.md` with the six
   framework-contract decisions.
3. Choose `:prf.effect/obligation-create.v2`.
4. Define the generic base-plan/result contract.
5. Reuse `resolver-sim.util.attribution`; do not create a second primitive.
6. Define creation vs lifecycle ownership.
7. Map every proposed claim to: design only | structural test | implementation
   replay | external evidence.
8. Optional: one pure compile/evaluate fixture (policy normalisation + hashing,
   frozen resolution, pure evaluation → effect candidate, structural composition
   receipt; no Sew mutation, no custody reservation, no released attestation).

   Implemented as the Stage A thin proof:
   `src/resolver_sim/economics/with_bounty/{policy,identity,composition}.clj` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)* +
   `test/resolver_sim/economics/with_bounty/{fixture,fixtures,proof,stage_a_test}.clj` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)*.

### Stage B — immediately after review: minimum complete vertical slice

Policy, identity and domain hashes; test fixture extension for eligibility and
amount; frozen resolution and invocation; pure evaluation and normalised v2
obligation effect; dedicated composition application plan; Sew preflight
validation; Sew application through canonical payable and `add-held` paths;
bound transition evidence; structural verification for every artifact;
end-to-end idempotency and fail-before-mutation tests.

Implemented:

- `framework/src/resolver_sim/economics/effects.clj` — `:prf.effect/obligation-create.v2`
  (ADR-0006 D1) + `normalize-v1-obligation-create` migration.
- `src/resolver_sim/economics/with_bounty/{policy,identity,composition}.clj` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)* —
  Stage A policy/identity/receipt.
- `src/resolver_sim/economics/with_bounty/{application_plan,transition_evidence}.clj` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)*
  — composition plan and bound transition evidence.
- `framework/src/resolver_sim/economics/with_bounty/evaluation.clj` — pure evaluation.
- `framework/src/resolver_sim/economics/with_bounty/verification.clj` — per-artifact
  structural verification (ADR-0006 D8).
- `Sew-Protocol/prf-sew-model-extensions/extensions/sew-bounty/src/resolver_sim/protocols/sew/with_bounty.clj` — Sew adapter:
  preflight fail-before-mutation, canonical `add-held` reservation, payable +
  backing + claimable, idempotent application.
- Tests: `test/resolver_sim/economics/with_bounty/*`,
  `test/resolver_sim/protocols/sew/with_bounty_test.clj` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)*, and
  `Sew-Protocol/prf-sew-model-extensions/extensions/sew-bounty/test/resolver_sim/protocols/sew/with_bounty_contract_test.clj`.

The slice stays narrow: one base type (slash distribution as committed base
result), one obligation type (`:bounty-payable`), one protocol (Sew), no
partial payments, no compatibility attestation, no benchmark publication claim,
no independent-verification claim.

### Stage C — replay release

**C1 (implementation replay) — implemented.**
`framework/src/resolver_sim/economics/with_bounty/replay.clj` re-runs the exact sealed
eligibility and amount implementations against the committed inputs
(`:replay/inputs`) and reconciles receipt, plan, and effect roots, classified
explicitly `:implementation-replay`. Replay stops at the capability boundary
(protocol transition reproduction requires a sealed Sew runtime + state fixture
and is not claimed).

Planned for the rest of Stage C (see ADR-0006 pre-C2 specification review
R1–R12):

- `verification-basis.v1` committed into every verifier attestation (R1);
- complete mismatch/dispute taxonomy; `:disputed` only from conflicting, valid,
  conforming attestations over an identical basis (R2);
- verifier-set authority, implementation-lineage/independence class, and
  in-repo verifier described as secondary/diverse, never independent (R3);
- `:disputed` consequences and immutable supersession lifecycle, fail-closed on
  technical disputes (R4);
- canonical public-result projection with canonical-byte equality (R5);
- source/build/executable correspondence and reproducibility classification (R6);
- hermetic environment contract, fail-closed on undeclared ambient reads (R7);
- full namespace/resource ownership and entrypoint-origin binding (R8);
- compatibility-attestation schema with explicit non-claims (R9);
- canonical `with-bounty-v1` benchmark pack published in C3 (R10) — external
  execution and attestations stay in Stage D;
- application-plan projection frozen (golden-preimage test) (R11);
- declarative funding v1 semantics: the plan commits a declared source and
  amount; it does not prove custody/availability/reservation/transfer unless
  separate evidence is supplied (R12).

C2 (`:disputed`, status derivation, verifier attestations) is a separate change
after C1; C3 release gates are defined in ADR-0006.

### Stage D — later roadmap (deferred until an external or genuinely separate use exists)

Independent-verifier claim (clean-room / other runtime); external Sew execution
and compatibility attestations against the published pack; generalised
`with-obligation` / `with-incentive` / governance-triggered composition;
extension-team incentives and package distribution; third-party conformance
certification. Any public C3 claim must state that verification diversity is
still in-repo and not independently implemented.

A benchmark pack reports an established capability; it is not the first place
where semantics are stabilised.

## 14. Deferred / non-goals

- Universal protocol-level bounty claim action.
- Direct `adjust-held`, balance, or protocol-record mutation by extensions.
- How a protocol exposes a resulting bounty through `available-actions`.
- Guaranteeing a bounty is economically desirable.
- A bounty discovery or funding marketplace.
- Collapsing eligibility, calculation, funding, effect application, and
  verification into one capability.
- Out-of-process execution profile.

## 15. References

- `docs/architecture/ADR-0005-framework-extension-packages.md` (Phases 1–5
  substrate; Phase 6 is this note).
- `docs/architecture/ADR-0006-with-bounty-composition.md` (decisions).
