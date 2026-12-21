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

## 0. Amendment record

| Amendment | Decision |
|---|---|
| Original | Proposed template (commit `lvnupyrx`) |
| A1 | Five relations are separated (identity, derivation, replication, composition, supersession); unique-head applies only to **declared supersession lineages** (8) |
| A2 | The repository is described by a single `:prf/manifest.v1` profile `:research`; one new generic role `:researcher-policy` is requested upstream (3.1) |
| A3 | Cross-repository compare, combine, complete are mapped to existing RCC operations; `therefore` is not defined upstream and is carried as a no-inference `:conclusion` envelope with the dependency recorded (9.3) |
| A4 | Availability is five separate observation types: retained, published, retrieved, verified, reproduced (7.1) |
| A5 | Publication is a ladder draft → candidate → claim; independent reproduction is not a publication requirement, so candidates can be examined (6.3) |
| A6 | Verification and the publication gate are separate pure evaluations joined by a rooted report; no cycle (10) |
| A7 | Minimal signed repository checkpoints make conflicting histories observable; no guaranteed discovery, no witness (9.2) |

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

## 3. Repository layout and research manifest (proposed)

```
prf-researcher-repackaging-repository/
  research-manifest.edn          repository research manifest (section 3.1)
  researcher.edn                 identity, roles, relationship declarations
  pins.edn                       simulator, protocol, profile, contract pins
  policies/
    policy-set.edn               shared policy mechanism (section 5.0)
    evidence-policy.edn          (forensic spec 3.1, extended)
    execution-policy.edn         (forensic spec 3.2, extended)
    output-policy.edn            (output-policy.v2; section 6)
    independence-policy.edn
    acceptance-policy.edn
    incentive-policy.edn         (declaration only in v1)
    supersession-policy.edn
    interaction-policy.edn
    disclosure-policy.edn
    identity-policy.edn
    retention-policy.edn
    compatibility-policy.edn
    publication-policy.edn
    checkpoint-policy.edn
  scenarios/                     researcher scenarios (executable, strict)
  evidence/
    commitments/                 content-addressed, append-only
    supersessions/               supersession records (declared lineages only)
    envelopes/                   outbound interaction envelopes
    inbox/                       verified inbound envelopes (by root)
    candidates/                  candidate publication records (section 6.3)
    availability/                availability observations (section 7.1)
    checkpoints/                 signed repository checkpoints (section 9.2)
  packages/                      repackaged upstream artifacts (vendored by root)
  reports/                       derived, regenerable (never authoritative)
  scripts/verify.clj             fail-closed verification entry point
  docs/                          researcher-owned Markdown
```

Rules: `evidence/` is append-only; `reports/` is derived and may be deleted and
regenerated; `packages/` content is addressed by root and verified against
`pins.edn`.

### 3.1 Repository research manifest

The repository is described by one PRF manifest using the existing mechanism
(`PRF_MANIFEST_V1.md` §4): schema `:prf/manifest.v1`, profile `:research`. No
second manifest engine, schema or resolver is introduced.

| Manifest role | Used for | Status upstream |
|---|---|---|
| `:use-case` | The researcher's research purpose and lifecycle | existing |
| `:research-definition` | Frozen research questions, cases, measures and completion requirements | existing (RCC) |
| `:acceptance-policy` | What this repository accepts from others (5.5) | existing |
| `:evidence-policy` | Evidence production and retention (5.1) | existing |
| `:benchmark`, `:invariant-policy`, `:outcome-policy`, `:environment` | Examinations, invariants, evaluation criteria and the pinned runtime (`pins.edn` is the environment reference) | existing roles |
| `:economic-policy` | Incentive declaration (5.6), when present | existing role; schema registration for the declaration is a dependency |
| `:manifest` | Other repositories' manifests, for cross-repository composition (9.3) | existing role |
| `:researcher-policy` | Researcher-specific policies with no existing role: output, independence profile binding, supersession, interaction, disclosure, identity, retention, compatibility, publication, checkpoint | **new role**, one generic role rather than one role per policy; registration is an upstream dependency (section 12) |

The manifest binds exact roots. A resolvable policy-set (5.0) is bound as one
`:researcher-policy` reference whose closure includes every member policy.

The manifest is immutable per version. A new manifest version is a
supersession within the lineage `:manifest/<id>` (8.3). The manifest does not
bind the evolving heads of logs (commitments, envelopes, availability,
checkpoints); those advance and are bound by signed checkpoints (9.2), which
reference the manifest root in force.

Verification of the manifest reuses `manifest verify` (artifact identity and
closure only: it establishes neither that the repository's claims hold nor
that a policy is suitable). Unregistered role/schema pairs fail closed.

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

### 6.3 Publication states and gate

Publication is a ladder, not a switch. Requiring independent reproduction
before anything may be published would be a bootstrap deadlock: nobody can
reproduce what is not available. The ladder therefore separates *making
available for examination* from *asserting a claim*.

| State | Meaning | Label (mandatory) | May be cited as a claim? |
|---|---|---|---|
| `:draft` | Local only; not offered to anyone | none (not published) | no |
| `:candidate` | Offered for independent examination; no assertion that it holds | `:candidate/unreplicated` (plus `:candidate/self-qualified` or `:candidate/not-qualified`) | no |
| `:claim` | Published as an assertion by the author, with the attestation level the claim requires | `:claim/<attestation-label>` | yes, by the author's assertion only |
| `:replicated`, `:ratified`, `:superseded`, `:retracted` | Derived from other records (replication, ratification, supersession); never set by the author alone | derived | as per the record |

A `:candidate` is an ordinary artifact plus a **candidate record**
(`evidence/candidates/`): the artifact roots, the label, the examiner scope
(`:public` or a named examiner set under the disclosure policy), the
verification report root (10.1), and a statement of what the author asks
examiners to check. Candidates may be replicated, compared and challenged. They
may not be ratified, and they may be composed only into candidate-grade
artifacts (9.3, RCC-I02). The author may promote a candidate to a claim without
anyone's permission once the claim gate holds; promotion is a new record and
does not rewrite the candidate record.

**Requirements by state.** Each gate evaluation consumes a rooted
verification report (section 10) and returns a rooted decision. It never runs
verification itself and verification never runs it.

| # | Requirement | `:candidate` | `:claim` | Failure reason |
|---|---|---|---|---|
| 1 | The verification report covers the artifact and its dependency closure and has no failed check in scope | yes | yes | `:verification-failed` |
| 2 | All pins in scope resolve | yes | yes | `:pin-unresolved` |
| 3 | Execution status and qualification are both recorded; halted runs never qualify | yes | yes | `:qualification-unrecorded` |
| 4 | Result is `:qualified` | no (label states the result) | yes | `:not-qualifiable` |
| 5 | Run persisted with the attestation level the claim requires; `:memory` runs never back a claim | no (labelled `:unattested` is permitted) | yes | `:evidence-insufficient` |
| 6 | Disclosure class permits publication, or a redaction map is present; examiners can obtain content sufficient to reproduce | yes | yes | `:disclosure-violation` |
| 7 | Derived outputs cite primary roots | yes | yes | `:derived-uncited` |
| 8 | Declared relationships are current for the interaction type | yes | yes | `:relationship-undeclared` |
| 9 | Candidate record exists and is labelled | yes | n/a | `:candidate-unlabelled` |

Independent reproduction is **not** a requirement of either state. It is a
requirement that *others'* acceptance policies may impose before they build on a
claim (5.5), and it is what moves a claim toward `:replicated`.

A failed gate evaluation is recorded; a failed requirement cannot be bypassed
by relabelling. A candidate cannot be published as a claim label-by-omission:
an artifact published without a state label is rejected on receipt.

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

### 7.1 Availability observations

Whether research can be examined depends on facts that are easy to conflate.
Five are kept distinct, each is a separate observation type, and none implies
another.

| Observation | Asserted by | Meaning | Does not imply |
|---|---|---|---|
| `:retained` | holder | The holder states it keeps these bytes under the retention policy | that anyone else can obtain them; that they are valid |
| `:published` | holder | The holder offers the artifact at a locator under a stated disclosure class | that the locator works; that the bytes match |
| `:retrieved` | any observer | The observer fetched bytes from a locator and they hash to the root | that the content is valid or reproduces |
| `:verified` | any observer | The observer ran verification and holds a rooted verification report for the artifact | that results reproduce; qualification |
| `:reproduced` | any observer | The observer re-executed under the cited pins and holds its own run bundle root and result | agreement on interpretation; ratification |

**Observation record** (proposed fields): `:observation/type`, `:artifact/root`,
`:observer` (identity), `:locator` (for published/retrieved), `:evidence-root`
(the report or run bundle root for verified/reproduced), `:result`,
`:observer/checkpoint` (observer's checkpoint sequence and root at the time),
optional `:declared-time` (explicitly untrusted), `:signature` per identity
policy.

Rules:

1. Observations are authoritative records of what the observer claims to have
   done, and of nothing else. They are not evidence about the content.
2. Ordering uses checkpoint sequence and cited roots (causal), never the
   declared time.
3. Absence of an observation is not evidence of unavailability, and a failed
   retrieval is recorded as `:retrieved` with a failure result, not as
   evidence the artifact does not exist. No negative proof is claimed.
4. A `:retained` or `:published` assertion contradicted by a failed retrieval
   is recorded as an observed inconsistency; its consequence is determined by
   the acceptance and identity policies and is never an automatic penalty.
5. Retention (policy) is distinct from publication (offer) is distinct from
   retrieval (fact observed) is distinct from verification (check run) is
   distinct from reproduction (re-execution): a report, dashboard or envelope
   must not use one word for several of them.
6. Cross-repository composition (9.3) treats an artifact as an available
   source only on the strength of the composer's own `:retrieved` and
   `:verified` observations, not on the holder's assertions.
7. Observations by others about this repository's artifacts are stored in
   `evidence/availability/` after receipt verification (9.1) like any envelope.

## 8. Artifact relations, refactoring and supersession

Evidence is never edited. Five relations are kept distinct. Conflating them is
the failure this section prevents: only the last has a uniqueness rule.

### 8.1 Relations

| Relation | Question it answers | Cardinality | Effect on status of the target |
|---|---|---|---|
| **Identity** | What exactly is this artifact? | Content root; one artifact per root | none |
| **Derivation** (`:derived-from`) | From what inputs, by what transformation, was this produced? | Many outputs per input; many inputs per output | none; a derived artifact never changes its inputs |
| **Replication** (`:replicates`) | Did an independent execution reproduce this claim under the same pins? | Any number of replications of one claim, by any researcher | none on the claim; recorded as evidence; counts toward independence only under the acceptance and independence policies (no duplicate weighting, RCC-I03) |
| **Composition** (`:composed-of`) | Which exact sources were combined, compared or completed into this? | Any number of compositions over overlapping sources | none on the sources; sources are retained with their roots and provenance (RCC-I01, RCC-I09) |
| **Supersession** (`:supersedes`) | Has the author replaced this artifact within a declared lineage? | At most one head per declared lineage | the superseded artifact is flagged superseded; it stays verifiable |

Citation (any other reference to a root) is none of these and implies nothing.

Consequences:

- A replication is not a supersession and cannot make its target a non-head.
  Two replications, two compositions or two derivations from one claim are
  normal and are not forks.
- Two independent researchers publishing artifacts on the same question are
  not forks; they are distinct artifacts with distinct identities.
- A composition does not supersede its sources and no composition is "the
  head" of its sources.
- Only supersession can mark an artifact superseded, and only the author of the
  artifact may supersede it.

### 8.2 Supersession lineages

A lineage is declared explicitly: the author publishes a
`:lineage/declaration` naming a `:lineage/id`, its subject kind and its first
artifact. An artifact belongs to a lineage only through a declaration or a
supersession record that names the lineage. Artifacts outside any declared
lineage have no head and no uniqueness constraint.

#### Supersession record (proposed fields)

| Field | Description |
|---|---|
| `:lineage/id` | Declared lineage |
| `:supersedes` | Root(s) of the superseded artifact(s) |
| `:superseded-by` | Root(s) of the replacement(s) |
| `:kind` | See 8.4 |
| `:transformation` | Reference to the transformation (script root, simulator pin) so it can be re-run |
| `:equivalence` | Result of the equivalence check required by the kind |
| `:affected-claims` | Claims whose status changes |
| `:declared-deltas` | Any difference in results, with explanation |
| `:author` / `:signature` | Per identity and attestation policy |
| `:previous-record` | Link to the previous supersession record (hash chain) |

### 8.3 Lineage invariants

1. **Unique head, declared lineages only.** In a declared lineage the head is
   the unique artifact not superseded. Two heads in one lineage is a fork and
   fails verification (`:lineage-fork`). No other relation can produce a fork.
2. A superseded artifact remains retrievable and verifiable (retention policy
   permitting; unavailability is recorded as an observation, not as
   invalidity, section 7.1).
3. Inbound citations, replications and compositions bind to the exact root
   cited, never to "latest"; a citer decides whether to follow the lineage
   (acceptance policy).
4. A supersession that changes a result must declare the delta; an undeclared
   delta found by replay is a verification failure and an accountability event.
5. Only the author may supersede; others interact by challenge, replication,
   comparison or composition.
6. Supersession cannot remove or alter an open challenge, bond or obligation
   referencing the superseded artifact; those continue to bind the old root.
7. Manifests (3.1) and policies are versioned through lineages
   (`:manifest/<id>`, `:policy/<id>`).

### 8.4 Supersession kinds and required checks

| Kind | Meaning | Required check |
|---|---|---|
| `:canonicalize` | Re-encoding with no semantic change | Canonical-form equality of decoded content |
| `:re-derive` | Regenerate derived data from the same primary evidence | Identical output roots |
| `:re-run` | New execution under a new pin | Compatibility policy; declared deltas |
| `:correct` | Fix an error in the researcher's own scenario/claim | Replay of old and new; deltas declared |
| `:narrow` / `:widen` | Change a claim's scope | Scope diff plus affected-claim list |
| `:merge` | Combine the author's own lineages | Each source root retained and cited |
| `:retract` | Withdraw a claim | Reason; the claim stays verifiable and is flagged retracted |

Combining evidence **between researchers** is composition (8.1, 9.3), never
`:merge`.

## 9. Interaction envelopes

An envelope is a signed (where policy requires) record citing evidence roots.
Types map onto the existing operations (interaction spec §6); the template adds
no new semantics.

| Type | Maps to | Must cite |
|---|---|---|
| `:claim` | finding submission | scenario root, run bundle root, qualification, pins, policy roots |
| `:replication` | reproduction (relation `:replicates`, 8.1) | cited claim root, own run bundle root, deltas |
| `:comparison` | `compare` | both subjects, the rooted comparison |
| `:combination` | `combine` | combination root; every source root |
| `:completion` | `complete` | completion root; frozen research-definition root |
| `:conclusion` | (no upstream operation; see 9.3) | completion root; retained source roots |
| `:agreement` / `:dissent` | agreement/dissent | claim root; dissent must cite counter-evidence |
| `:counterexample` | counterexample | claim root, counterexample scenario root and run |
| `:challenge` | formal challenge | claim root, grounds, evidence, bond reference |
| `:challenge-response` | resolution input | challenge root, response evidence |
| `:ratification` | ratifying an exact subject | exact subject root, independence evaluation root |
| `:supersession-notice` | supersession within a declared lineage (8.2) | supersession record root, lineage id |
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

### 9.2 Repository checkpoints and observed conflicting histories

Each repository orders its own records by hash chain. Cross-repository
ordering uses cited roots (causal), not clocks. To make a researcher showing
two parties different histories *observable*, V1 specifies a minimal signed
checkpoint. It does not guarantee that such conduct is discovered.

**`repository-checkpoint.v1`** (proposed fields):

| Field | Description |
|---|---|
| `:repository/identity` | Identity under the identity policy |
| `:checkpoint/seq` | Integer, starting at 0, strictly increasing |
| `:checkpoint/previous` | Root of the previous checkpoint (nil for seq 0) |
| `:checkpoint/manifest-root` | Research manifest in force (3.1) |
| `:checkpoint/policy-set-root` | Effective policy-set root (5.0) |
| `:checkpoint/heads` | Heads of the append-only logs: commitments, supersessions, envelopes, candidates, availability |
| `:checkpoint/lineage-heads` | Declared lineage ids to their current head roots |
| `:signature` | Over the canonical checkpoint body, by the repository identity key |

**Emission.** A checkpoint is appended whenever the policy requires (default:
before any outbound envelope and before any publication record). Every
outbound envelope cites the sender's latest checkpoint root.

**Reception.** A receiver stores, per sender identity, every checkpoint it has
seen. On receiving a checkpoint, it verifies the signature, then checks it
against those held.

**Conflict.** The following are *observed conflicting histories*:

1. two validly signed checkpoints from one identity with the same `:seq` and
   different roots;
2. a checkpoint at a higher `:seq` whose `:previous` chain, as far as the
   observer holds it, does not extend a checkpoint the observer already
   holds;
3. a checkpoint whose log heads do not extend heads in an earlier held
   checkpoint (a head that is not a successor of the earlier head in an
   append-only log);
4. a declared lineage head that differs from, and is not a successor of, the
   head in an earlier checkpoint.

On observing a conflict the receiver writes a **conflict record** containing
the checkpoints involved, which is independently verifiable by any third party
from the signatures alone. Consequences are set by the acceptance and
identity policies; the default is to stop accepting new envelopes from that
identity, retain existing material unchanged, and cite the conflict record in
any composition that used that identity's material. No automatic financial
consequence exists in V1.

**Exchange.** Observers may exchange checkpoints they hold through
`:checkpoint-observation` envelopes. The more independent observers hold
checkpoints from an identity, the more likely a conflict is observed, but the
template makes no claim of guaranteed discovery: with no witness or anchor,
an identity that shows disjoint observers disjoint histories is not detected
until the observers' checkpoints meet. Witness infrastructure, external
anchoring and peer-to-peer distribution are outside V1.

### 9.3 Cross-repository research composition

Researchers in different repositories compare, combine and complete one
another's research through the existing operations of
`PRF_RESEARCH_COMBINATION_AND_COMPLETION_V1.md` (RCC). The template owns none
of their semantics; it only defines where the artifacts live, what is cited,
and what the receiving repository must retain.

| Operation | Upstream status | Template behaviour |
|---|---|---|
| `compare` | existing (`research compare`, rooted analysis comparison) | `:comparison` envelope cites the comparison root and both subjects |
| `combine` | existing (`research combine`, `research-combination.v1`) | `:combination` envelope cites the combination root and every source root |
| `complete` | existing (`research complete`, `research-completion.v1`) | `:completion` envelope cites the completion root and the frozen definition root |
| `therefore` | **not defined upstream** | `:conclusion` envelope (below); dependency recorded in section 12 |
| `verify` | existing | Receipt check (9.1) and `verify.clj` (10) |
| `ratify` | existing (independence/acceptance) | `:ratification` envelope; unchanged |

**Conclusion envelope.** A `:conclusion` is a researcher's statement bound to
an exact `research-completion.v1` root (and through it to the combination, its
sources and the frozen definition). Fields: `:conclusion/statement`,
`:conclusion/scope`, `:conclusion/completion-root`, and the retained list of
source evidence roots. V1 attaches **no inference semantics**: it does not
prove that the statement follows from the completion, and it grants no
approval, ratification or authority (RCC-I10). A typed derivation assertion
("therefore" as an operation) is an upstream proposal owned by RCC §3.2; until
accepted, a conclusion is only as strong as its completion.

**Where artifacts live.** The composing researcher's repository hosts the
comparison, combination, completion and conclusion. The sources remain in
their own repositories and are retrieved by root (observed through
availability observations, 7.1) into `packages/` or the offline context. A
source that cannot be retrieved and verified contributes `:unavailable` or
`:unverified` rows exactly as RCC defines; a root alone contributes nothing.

**What is retained.** A cross-repository composition must:

1. retain every source's evidence root, package root and provenance
   (RCC-I01), so that both researchers' evidence is recoverable from the
   composed conclusion;
2. cite each source repository's latest known checkpoint (9.2) and manifest
   root at retrieval time;
3. collapse duplicate or overlapping sources deterministically without
   increasing coverage or independence counts (RCC-I03);
4. preserve contradictions and counterexamples (RCC-I05, RCC-I12);
5. bind sources to their actual subject, revision and scope (RCC-I06);
6. not alter or supersede any source (RCC-I09); a later re-composition over
   different roots is a new composition, optionally in a declared lineage;
7. not raise the trust level of any input: a composition including a
   candidate (6.3) input is itself candidate-grade (RCC-I02).

**Source types.** V1 cross-repository composition is limited to what RCC-02
adapters already accept: benchmark and single-scenario run packages, rooted
analysis comparisons, rooted differentials and independently verified nested
combinations. Researcher claim artifacts are composed through the run packages
they cite. Registering an adapter for claim-level artifacts is a dependency
(section 12).

**Authority separation.** Composing, completing or concluding grants no
ratification and no incentive entitlement; those remain governed by the
acceptance policy and the existing reward API.

## 10. Verification and the publication gate

Verification and the publication gate are separate pure evaluations over
repository content. The dependency runs one way:

```
repository content ──► verify-repository ──► verification-report (rooted)
                                                      │
 target artifact + target state ───────────────► evaluate-publication ──► gate decision (rooted)
                                                      │
                                              publish (append record citing both roots)
```

- **`verify-repository`** (`scripts/verify.clj`, proposed) depends only on
  repository content. It never reads a gate decision as an input and never
  depends on whether anything has been published. It exits nonzero on any
  failure and emits a rooted **verification report** listing each check, its
  scope (artifacts examined), and its result.
- **`evaluate-publication`** takes a verification-report root, a target artifact
  and a target state, and checks the requirements in 6.3. It does not execute
  verification; a stale or missing report fails with `:verification-failed`.
- **`publish`** appends a publication record citing the report root and the gate
  decision root. A later `verify-repository` run checks that each *previous*
  publication record cites a gate decision that permitted it and a report that
  existed before the record; that checks history and does not depend on the
  current gate, so there is no cycle.

Checks performed by `verify-repository`:

1. policy schema, shared-floor and root validation (5.0), including that the
   effective policy set is not below the floor;
2. manifest verification (3.1), pin resolution and package root checks;
3. evidence commitment chain integrity and append-only check against the
   previously recorded head;
4. relation integrity: declared lineages have unique heads and no orphans;
   declared deltas are present; replication, composition and derivation records
   cite resolvable roots;
5. replay of every claim and candidate under pinned versions, strict
   qualification;
6. envelope verification (outbound and inbox);
7. checkpoint chain verification and conflict detection over all checkpoints
   held (9.2);
8. availability observation integrity (7.1);
9. incentive declaration check against the pinned financial profile, including
   modeled-run reconciliation invariants and ledger replay verification;
10. publication-record history check (above).

The template CI runs `verify-repository`; a repository that does not pass it
must not be cited as qualified. A verification report is not a qualification of
the research itself: it states what was checked and with what result.

### 10.1 Verification report

The verification report is an output of class `:primary-evidence` (6.1),
rooted and content-addressed; the output policy (section 6) requires every candidate and
claim publication to cite one.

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
