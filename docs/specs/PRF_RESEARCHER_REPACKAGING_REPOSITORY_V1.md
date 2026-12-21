# PRF Researcher Repackaging Repository V1

## Template for independent researcher repositories

**Status: PROPOSED.** Nothing in this document is implemented, exercised or
qualified. Field names, schema identifiers and file names are proposals until a
section is marked otherwise in the status ladder (section 14).

This document specifies a template repository, `prf-researcher-repackaging-repository`.
A researcher instantiates it to obtain their own repository that packages
(repackages) upstream PRF components, their own scenarios and their own
evidence into a self-contained, independently verifiable unit.

It amends and connects existing specifications. It introduces **no** second
simulation interface, replay engine, evidence registry, financial ledger,
reward calculation or eligibility system.

## 1. Objective

1. Each researcher owns a repository; no researcher depends on another's write access.
2. Every claim a researcher publishes is reproducible from pinned inputs.
3. Interactions between researchers (claims, replications, challenges,
   ratifications, supersessions) are evidence-backed and forensically verifiable.
4. Researchers may refactor and update their evidence without destroying the
   history others have cited.
5. Incentives are declared as policy data and executed only through the shared
   financial state and versioned effect contracts.
6. Every output is governed by an explicit, versioned policy.

Non-goals (v1): real value movement, a new identity system, a new
consensus/ordering service, hosting infrastructure, key rotation (deferred),
staking_store receipt migration (deferred).

## 2. Relationship to existing specifications (reuse map)

| Concern | Authority | Template behaviour |
|---|---|---|
| Researcher roles, interaction operations | `PRF_RESEARCHER_INTERACTION_AND_INCENTIVE_ROBUSTNESS_V1.md` §6 | Reuse role/operation vocabulary; add none |
| Relationships, independence, ratification | `PRF_RESEARCHER_INDEPENDENCE_V1.md` | Independence policy is a template policy; evaluation stays upstream |
| Challenge / ratification / accountability | `EAS_08_OPERATOR_ACCOUNTABILITY_V1.md`, interaction spec §8–11 | Envelope types map onto existing operations; EAS-08 remediation remains independently scoped |
| Incentive lifecycle | interaction spec §12 (policy → eligibility → proposal → obligation) | Template declares terms only; existing reward API decides eligibility |
| Evidence commitments, chain, attestation | `EVIDENCE_COMMITMENT_ROOT_SPEC_V1.md`, `ATTESTATION_*`, `GS00_SIMULATOR_EXTRACTION_INVENTORY.md` R9/R10 | Commitments in-repo; signing/attestation where an interaction requires it |
| Evidence/execution/output policy files | `docs/forensic/POLICY_DEFINITIONS_SPEC_V1.md` §3 | Template ships all three, extended per section 6 |
| Shared financial state, effect contracts | `GS01_FINANCIAL_FOUNDATION_V1.md` | Incentive execution only through `financial_state` + versioned profile |
| Simulator / extraction | `PRF_GENERAL_SIMULATION_V1.md`, `GS_COMPLETION_EVIDENCE.md` | Simulator pinned by version; extraction not required |
| Manifests | `PRF_MANIFEST_V1.md` and extensions | Researcher repository manifest is a PRF manifest |

Where this document and an upstream spec conflict, the upstream spec governs
and this document must be corrected.

## 3. Repository layout (proposed)

```
prf-researcher-repackaging-repository/
  researcher.edn                 identity, roles, relationships declaration
  pins.edn                       simulator, protocol, profile, contract pins
  policies/
    evidence-policy.edn          (forensic spec 3.1, extended)
    execution-policy.edn         (forensic spec 3.2, extended)
    output-policy.edn            (forensic spec 3.3, extended; section 6)
    independence-policy.edn
    acceptance-policy.edn
    incentive-policy.edn         (declaration only in v1)
    supersession-policy.edn
    interaction-policy.edn
    disclosure-policy.edn
    identity-policy.edn
    retention-policy.edn
    compatibility-policy.edn
  scenarios/                     researcher scenarios (executable, strict)
  evidence/
    commitments/                 content-addressed, append-only
    supersessions/               supersession records
    envelopes/                   outbound interaction envelopes
    inbox/                       verified inbound envelopes (by root)
  packages/                      repackaged upstream artifacts (vendored by root)
  reports/                       derived, regenerable (never authoritative)
  scripts/verify.clj             fail-closed verification entry point
  docs/                          researcher-owned Markdown
```

Rules: `evidence/` is append-only; `reports/` is derived and may be deleted and
regenerated; `packages/` content is addressed by root and verified against
`pins.edn`.

## 4. Pins

`pins.edn` is the single source of what a verifier must run:

| Pin | Meaning |
|---|---|
| `:simulator` | Version/commit of the simulator (monorepo commit until extraction; extracted repo version afterwards) |
| `:protocol-profile` | Protocol/profile identifiers and roots (e.g. `sew-v1`) |
| `:financial-profile-root` | `financial_effects/profile-root` bound as the commit profile root |
| `:effect-contracts` | Pinned effect contract roots (`:prf.financial-effect/<type>.v1`) |
| `:policy-roots` | Root of every file under `policies/` |
| `:upstream-packages` | Root of every vendored package |

A verifier that cannot resolve a pin fails closed (`:pin-unresolved`). A pin
change is a recorded event, not an edit (section 8).

## 5. Policy set

Every policy is EDN data with `:schema-version`, `:id`, `:description`
(forensic spec 2.4), is content-rooted, and its root is listed in
`pins.edn`. A run records the policy roots it used. Unknown fields fail closed.

### 5.1 Evidence policy (extends forensic 3.1)

Existing fields unchanged. Added: `:evidence-policy/persistence`
(`:persisted` | `:memory`, the existing replay flag), `:evidence-policy/attestation`
(`:unattested` | `:signed` | `:signed+timestamped`), `:evidence-policy/must-retain`
(artifact classes that may never be `:discard`, minimum: claims, supersessions,
envelopes, pins). `:memory` is permitted only for exploratory runs and may never
back a published claim.

### 5.2 Execution policy (extends forensic 3.2)

Existing fields unchanged. Added: `:execution-policy/strictness` (must be
`:strict`; relaxing is not expressible), `:execution-policy/reproduction`
(minimum independent re-executions before publication, default 1),
`:execution-policy/network-policy` default `:deny`.

### 5.3 Output policy: see section 6 (detailed).

### 5.4 Independence policy

Adopts `PRF_RESEARCHER_INDEPENDENCE_V1.md` dimensions and outcomes. Template
fields: declared relationships (with assurance level), disclosure deadline,
AI-assistance declaration (required when used), and the independence
requirement attached to each outgoing interaction type. Evaluation remains in
the upstream implementation.

### 5.5 Acceptance policy

Which incoming claims this researcher will build on or cite: required evidence
classes, minimum replication count, required attestation level, required
independence outcome, and treatment of superseded or retracted claims
(default: cite only the head of the supersession chain, record the root cited).

### 5.6 Incentive policy (declaration only in v1)

Declares terms; executes nothing. Fields:

- `:modeled-only true` (the only permitted value in v1);
- stake required to publish a claim (amount, denomination, hold semantics);
- bond required to challenge (amount, forfeiture and refund rules);
- reward classes and terms (accepted adversarial finding, successful
  replication, accepted correction), referencing existing supported
  contribution classes;
- penalties (rejected challenge, retracted claim, undisclosed relationship);
- investigation and verification cost assumptions;
- capital opportunity cost assumption;
- payoff interpretation (modeled settlement versus authoritative obligation).

Accounting rules inherited from the interaction spec §12: a bond refund is not
profit; a reward obligation is not a realised payment; a successful challenge
does not automatically create an obligation; eligibility is decided only by the
existing reward API. Execution uses the shared financial state, the
fee-free modeled policies, and the pinned `:financial-profile-root`. Any new
persistent effect type must be pinned in `financial_effects` before this
policy may reference it. Claims/entitlements and GS-02 are prerequisites for
non-modeled operation.

### 5.7 Supersession policy

Governs section 8: permitted refactor kinds, required equivalence check per
kind, notice period before a head changes, who may supersede (author only;
others may only challenge), retraction rules, and whether superseded evidence
remains cited-valid (default: remains verifiable, flagged superseded).

### 5.8 Interaction policy

Which envelope types the repository emits and accepts (section 9), maximum
response windows, required content per type, and handling of unanswered
challenges (default: recorded as unanswered; never silently dropped).

### 5.9 Disclosure policy

Classes `public`, `restricted`, `embargoed`; for restricted/embargoed content
the repository publishes the commitment root and the redaction map but not the
content; embargo release conditions; mandatory disclosure triggers (a
challenge citing the content, a ratification, a payment-relevant event).
Undisclosable content cannot support a claim that requires `:public` evidence.

### 5.10 Identity policy

Researcher identifier scope, signing key identifiers, and key-status handling.
Key rotation is deferred; v1 supports a single active key per identity and
fails closed on an unknown or revoked key. Pseudonymous identities are
permitted; relationship declarations bind to the identifier, not to a person.

### 5.11 Retention policy

Per artifact class: permanent, until-superseded-plus-N, session. Evidence,
supersessions, envelopes and pins are permanent. Retention may not be shortened
for anything cited by an inbound envelope.

### 5.12 Compatibility policy

How pin upgrades are adopted: required compatibility run over all published
scenarios, required golden-vector comparison, allowed deltas, and what a
researcher must publish when results change (a supersession per affected claim).
Upgrading the simulator to the extracted `prf-simulator` repository is a pin
change under this policy.

## 6. Output policy (detailed)

Extends `docs/forensic/POLICY_DEFINITIONS_SPEC_V1.md` §3.3
(`output-policy.v1`); existing fields keep their meaning. The extended schema
is proposed as `output-policy.v2`; v1 files remain valid and are interpreted as
all-`public`, unattested, local-only.

### 6.1 Output classes

| Class | Examples | Authority |
|---|---|---|
| `:primary-evidence` | commitments, execution nodes, run bundle roots | authoritative, immutable |
| `:interaction` | outbound/inbound envelopes | authoritative, immutable |
| `:supersession` | supersession records | authoritative, immutable |
| `:derived` | reports, summaries, notebooks, dashboards | non-authoritative, regenerable, must cite the primary roots they derive from |
| `:declaration` | incentive terms, relationship declarations | authoritative once rooted |
| `:diagnostic` | debug logs, timings | non-authoritative, never cited |

### 6.2 Fields added

| Field | Type | Description |
|---|---|---|
| `:output/classes` | map | Per class: destination, serialization, include flags, `:publish?` |
| `:output/attestation-label` | keyword | Required label on every published artifact: `:unattested`, `:signed`, `:signed+timestamped`; may never be stronger than what the evidence policy produced |
| `:output/publication-gate` | map | Conditions before anything is published (below) |
| `:output/redaction` | map | Redaction rules; a redacted artifact publishes its commitment root and a redaction map |
| `:output/derived-must-cite` | boolean | Derived outputs must list the roots they were generated from (default `true`) |
| `:output/overwrite` | keyword | `:never` for authoritative classes (not configurable); `:regenerate` allowed only for `:derived` |
| `:output/provenance-footer` | boolean | Embed pin roots and policy roots in every published artifact |
| `:output/mirrors` | vector | Additional destinations; mirrors must be byte-identical and are verified by root |

### 6.3 Publication gate

Nothing is published unless all hold, otherwise publication fails closed with
a named reason:

1. `scripts/verify.clj` passes over the full repository (`:verification-failed`).
2. All pins resolve (`:pin-unresolved`).
3. The run was `:persisted` with the attestation level the claim requires
   (`:evidence-insufficient`).
4. Execution status and qualification are both recorded; only `:qualified`
   results may be published as claims; `:not-qualified` and `:not-evaluated`
   may be published only as labelled non-claims (`:not-qualifiable`).
5. Halted runs never qualify (inherited from `simulate`).
6. Disclosure class permits publication of the artifact, or the redaction map
   is present (`:disclosure-violation`).
7. Derived outputs cite primary roots (`:derived-uncited`).
8. Declared relationships are current for the interaction type
   (`:relationship-undeclared`).

### 6.4 Output integrity rules

- Authoritative classes are write-once and content-addressed; a changed byte is
  a new root and therefore a supersession (section 8).
- Derived outputs are not evidence. Any interaction envelope that cites only a
  derived output is invalid (`:non-authoritative-citation`).
- An output must not state or imply a stronger status than the status ladder
  allows (proposed / implemented / exercised / independently qualified).
- Published artifacts carry the attestation label even when `:unattested`; an
  unlabelled artifact is rejected on receipt.

## 7. Evidence model

Three layers, as in `GS00_SIMULATOR_EXTRACTION_INVENTORY.md` R9/R10:

1. **Commitments:** content-addressed, in-repo, append-only. Sufficient for
   local reproduction, labelled unattested.
2. **Persistence:** event evidence, execution nodes/DAG, checkpoints; required
   for any published claim.
3. **Signing/timestamping/attestation:** required where an interaction type
   demands it (acceptance policy, interaction policy). Fail closed: an
   interaction requiring attestation is not emitted without it.

## 8. Refactoring and updating evidence (supersession)

Evidence is never edited. A change creates new evidence and a **supersession
record** linking old to new.

### 8.1 Supersession record (proposed fields)

| Field | Description |
|---|---|
| `:supersedes` | Root(s) of the superseded artifact(s) |
| `:superseded-by` | Root(s) of the replacement(s) |
| `:kind` | See 8.2 |
| `:transformation` | Reference to the transformation (script root, simulator pin) so it can be re-run |
| `:equivalence` | Result of the equivalence check required by the kind |
| `:affected-claims` | Claims whose status changes |
| `:declared-deltas` | Any difference in results, with explanation |
| `:author` / `:signature` | Per identity and attestation policy |
| `:previous-record` | Link to the previous supersession record (hash chain) |

### 8.2 Kinds and required checks

| Kind | Meaning | Required check |
|---|---|---|
| `:canonicalize` | Re-encoding with no semantic change | Canonical-form equality of decoded content |
| `:re-derive` | Regenerate derived data from the same primary evidence | Identical output roots |
| `:re-run` | New execution under a new pin | Compatibility policy; declared deltas |
| `:correct` | Fix an error in the researcher's own scenario/claim | Replay of old and new; deltas declared |
| `:narrow` / `:widen` | Change a claim's scope | Scope diff plus affected-claim list |
| `:merge` | Combine evidence from several sources | Each source root retained and cited |
| `:retract` | Withdraw a claim | Reason; the claim stays verifiable and is flagged retracted |

### 8.3 Invariants

1. The head of a chain is the unique artifact not superseded; two heads is a
   fork and fails verification (`:supersession-fork`).
2. A superseded artifact remains retrievable and verifiable forever.
3. Inbound citations bind to the exact root cited, never to "latest"; a citer
   decides whether to follow the chain (acceptance policy).
4. A supersession that changes a result must declare the delta; an undeclared
   delta found by replay is a verification failure and an accountability event.
5. Only the author may supersede; others interact by challenge.
6. Supersession cannot remove or alter an open challenge, bond or obligation
   referencing the superseded artifact; those continue to bind the old root.

## 9. Interaction envelopes

An envelope is a signed (where policy requires) record citing evidence roots.
Types map onto the existing operations (interaction spec §6); the template adds
no new semantics.

| Type | Maps to | Must cite |
|---|---|---|
| `:claim` | finding submission | scenario root, run bundle root, qualification, pins, policy roots |
| `:replication` | reproduction | cited claim root, own run bundle root, deltas |
| `:comparison` | comparing conclusions | both claim roots |
| `:agreement` / `:dissent` | agreement/dissent | claim root; dissent must cite counter-evidence |
| `:counterexample` | counterexample | claim root, counterexample scenario root and run |
| `:challenge` | formal challenge | claim root, grounds, evidence, bond reference |
| `:challenge-response` | resolution input | challenge root, response evidence |
| `:ratification` | ratifying an exact subject | exact subject root, independence evaluation root |
| `:supersession-notice` | supersession | supersession record root |
| `:relationship-declaration` | relating | relationship record |
| `:accountability-acceptance` | accepting accountability | subject, terms root |

### 9.1 Verification on receipt (fail closed)

An inbound envelope is accepted into `evidence/inbox/` only if: the signature
and key status verify under the sender's identity policy; every cited root is
present or retrievable and matches; the cited run replays to the cited
qualification under the cited pins (or the pins are resolvable and the
recipient's interaction policy accepts verification by attested summary only);
the envelope type's required content is complete; and the relationship
declarations satisfy the independence requirement of the type. Rejections are
recorded with a named reason, not discarded.

### 9.2 Ordering and divergence

Each repository orders its own envelopes by hash chain. Cross-repository
ordering uses cited roots (causal), not clocks. Detecting a researcher
presenting two different histories to two parties (equivocation) requires a
witness or anchoring mechanism; this is an **open question** (section 12), and
until resolved the template must not claim equivocation resistance.

## 10. Verification entry point

`scripts/verify.clj` (proposed) performs, and exits nonzero on any failure:

1. policy schema and root validation;
2. pin resolution and package root checks;
3. evidence commitment chain integrity and append-only check against the
   previously recorded head;
4. supersession chain integrity (no forks, no orphans, declared deltas);
5. replay of every published claim under pinned versions, strict qualification;
6. envelope verification (outbound and inbox);
7. output policy publication gate;
8. incentive declaration check against the pinned financial profile, including
   modeled-run reconciliation invariants and ledger replay verification.

The template CI runs this script; a repository that does not pass it must not
be cited as qualified.

## 11. Template governance

The template is versioned. A researcher repository records the template
version it was instantiated from and may diverge in `docs/`, `scenarios/` and
non-normative policy values, but not in the fail-closed rules of sections 6.3,
8.3 and 9.1. Template updates are adopted through the compatibility policy.

## 12. Open questions and dependencies

1. Equivocation/witness mechanism (9.2).
2. Identity binding and sybil resistance: bonds alone do not establish
   distinct identities; the independence policy relies on declared
   relationships. The sybil roadmap document is being archived by the
   docs-archive work; its status needs confirming before this is closed.
3. Key rotation (deferred by decision): v1 single active key.
4. Dependencies: EAS-08 challenge/ratification remediation; claims/entitlements
   and GS-02 before non-modeled incentives; extraction of `prf-simulator` for
   pin target (monorepo commit pin in the interim).
5. Whether `output-policy.v2` supersedes `v1` or is a separate schema.
6. Cost model for third-party replay of expensive runs.

## 13. Explicit exclusions

No new simulator, registry, replay engine, ledger, reward calculator or
eligibility system. No automatic reward from a successful challenge. No
relaxation of strict qualification. No mutation of published evidence. No
real value movement in v1.

## 14. Status ladder

| Capability | Status |
|---|---|
| This specification | proposed |
| Template repository | not created |
| Policy schemas (5.1–5.12, `output-policy.v2`) | proposed |
| Supersession record and chain verification | proposed |
| Interaction envelopes and receipt verification | proposed |
| Verification script | proposed |
| Modeled incentive execution via shared financial state | implemented for staking/bond/protected-capital scenarios in this repository (see `GS01_FINANCIAL_FOUNDATION_V1.md`); not wired to researcher incentives |
| Independent qualification | none |

## 15. Delivery phases and acceptance

1. **Spec review and amendment** of upstream specs where the proposal needs
   hooks (output policy v2, supersession of findings, envelope mapping).
2. **Template skeleton:** layout, `pins.edn`, policy files with schemas and
   validators, `verify.clj` covering items 1–4 and 7 of section 10.
3. **Supersession and envelopes** implemented over existing commitments and
   chain; negative controls for forks, undeclared deltas, uncited derived
   output, unlabelled attestation.
4. **Modeled incentives:** incentive policy executed as scenarios through
   `simulate` over shared accounts, with replay verification and named
   invariants.
5. **Two-repository exercise:** two instantiated repositories exchange claim,
   replication, challenge, response, supersession and ratification
   envelopes; verified end to end with deterministic replay.
6. **Independent qualification** by a party other than the implementer.

Acceptance of each phase requires strict qualification, negative controls with
recorded mutation checks, deterministic replay, and `bb validate`, with
separate completion evidence in `GS_COMPLETION_EVIDENCE.md` style (functional,
exercised, independently qualified recorded separately).
