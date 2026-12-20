# Cancellation Artifact Map — source-backed inventory (M0)

> **Path note (2026-12-20).** Paths, commands and revisions in this document may predate the repository extraction. Treat cited paths as historical unless the text says otherwise. Current layout: [`../research/REPOSITORY_LAYOUT.md`](../research/REPOSITORY_LAYOUT.md); current pins: [`../research/EXTRACTED_REPOSITORIES.md`](../research/EXTRACTED_REPOSITORIES.md). Tracked in [`docs/research/DOCUMENTATION_GAP_REGISTER.md`](../research/DOCUMENTATION_GAP_REGISTER.md).

Scope: answer, per candidate cancellation identity, what already exists in this
repository, what it means, and where genuine gaps are. Every claim cites a file
and line. Companion work: `framework/src/resolver_sim/cancellation/statement_boundary.clj`
(M1 guard — operation/STATEMENT classification), and
`test/resolver_sim/cancellation/dispute_separation_test.clj` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)* +
`test/resolver_sim/cancellation/admission_transplant_test.clj` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)* (M2/M-follow-up
evidence), plus clean-room counterpart
`prf-clean-room/resources/exploration/cancellation-provisional-v1.edn`.

## Headline answers

* **Timeline (traced):** there are TWO unrelated cancellation surfaces.
  1. *Certified allocation-cancellation surface* —
     `assurance/canonical_force_authorisation.clj` supplies lifecycle binding
     and cutpoint classification; `allocation/certified_cancellation.clj`
     verifies a signed 2-of-3 decision and commits pre-randomness cancellation
     through the shared transition store. The older `allocation/round_state.clj`
     classifier remains a separate existing consumer.
  2. *Party-cancellation surfaces* — retrospective
     `cancellation/{operation,admission,ordinary-planner,party-command,
     party-preconditions,sew-escrow-snapshot,semantic}` remains unchanged.
     Prospective `cancellation/prospective.clj` now signs party intent, issues
     permits, and commits ordinary SEW cancellation through the shared seam.
     Both prospective adapters are exercised by integration tests; neither is
     wired into the primary SEW runtime orchestration yet.
* **Model disposition:** `cancellation.admission/admit` implements
  **retrospective evidence admission (model A)** — completeness requires
  `:execution :status :applied` (`operation.clj:30`) and admission verifies the
  already-applied statement (authority from an attached signed command,
  per-stage root+semantic validation, recomputation match). It must NOT be
  described as prospective execution authorization (model B). That is a
  distinct implemented path in `cancellation/prospective.clj`.
* **`canonical-cancellation.v1` does not exist** anywhere in this repository
  (`grep -rn "canonical-cancellation.v1"` → only a *test comment*,
  `test/resolver_sim/cancellation/role_substitution_probe.clj:275` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)*, stating
  that `:record-party-agreement` is "never canonical-cancellation.v1").
  It is therefore neither a usable action identity nor an execution fact.
* The **actual operation identity** is `cancellation-operation.v1`
  (`src/resolver_sim/cancellation/operation.clj:8` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)*). Per
  `docs/architecture/STABILITY_AFTER.md` ("Cancellation statement boundary"),
  its root is "a content-addressed, self-consistent statement only; it does
  not establish reference resolution, authority, admission, or authoritative
  commit."
* **Dispute timeout now has a distinct prospective profile.**
  `resolver-sim.cancellation.disputed-timeout` roots a signed protocol-block
  time observation, rejects pending settlement, and routes the existing SEW
  refund/slash/bond operation through the shared fence. This does not add
  certified dispute remediation or chain-level atomicity.
* **Doc drift:** `docs/architecture/STABILITY_AFTER.md` cited
  `cancellation/operation.clj:235-248` / `effective-decision-valid?` /
  `:authorized-by-override` — none exist. Row corrected in-place (now cites
  `cancellation/admission.clj:130,147` and `ordinary-planner.clj`);
  reconciliation done as part of this follow-up.

## Per-artifact inventory

| Candidate artifact | Exists? | Namespace / constructor | Schema & hash domain | Committed projection | Registered? | Status |
| --- | --- | --- | --- | --- | --- | --- |
| canonical-action.v1 | **No** | — | — | — | — | name appears nowhere; do not invent without M3 decision |
| canonical-cancellation.v1 | **No** | — | — | — | — | only referenced negatively in a test comment (see headline) |
| canonical-dispute-remediation.v1 | **No** | — | — | — | — | remediation logic absent from contract layer entirely |
| canonical-terminal-refund.v1 | **No** | refund exists as an *effect kind*, not a schema: `:effects/kind :refund-sender` inside `sew-party-cancellation-derived-effects.v1` (`cancellation/semantic.clj:14,16`; planner `ordinary_planner.clj:18-20`) | derived-effects domain `SEW_PARTY_CANCELLATION_DERIVED_EFFECTS_V1` | effects map + root | no registry entry | effect vocabulary only; not a standalone receipt/refund artifact |
| cancellation-operation.v1 | **Yes** | `resolver-sim.cancellation.operation` / `operation-root` (`operation.clj:34-36`) | `"cancellation-operation.v1"`; domain tag `CANCELLATION_OPERATION_V1` (`hash/canonical.clj:162`) | full statement incl. target snapshot/state-before/lifecycle-head, policy, evaluation+derived-effects, authorization, execution effects + state-after roots | **Not registered**: `results/test-artifacts/test-artifacts.json` (915 artifacts) contains zero `cancellation-operation*` entries | validated for shape/reference-syntax only; admission separately resolves/recomputes; execution status is asserted, never proven |
| cancellation-operation-admission.v1 | **Yes** | `resolver-sim.cancellation.admission` / `admit`, `admission-root` (`admission.clj:52-165,15`) | `"cancellation-operation-admission.v1"`; dedicated string domain `CANCELLATION_OPERATION_ADMISSION_V1` (`admission.clj:13`) | authority verification (ed25519 signed party command via `party-command/verify-command`), per-stage root+semantic validation, recomputed plan match, blocking reasons | **Not registered** in test-artifacts.json; also absent from intent/schema registries under `resources/`, `schemas/`, `etc/` | decision artifact; distinguishes `:state-after-integrity` (verified when resolved) from `:state-transition-binding` (`:reason :transition/unimplemented`, `admission.clj:104`) — admission ≠ execution |
| sew-party-cancellation-intent.v1 | **Yes** | `resolver-sim.cancellation.prospective/sign-intent` | `SEW_PARTY_CANCELLATION_INTENT_V1` | deployment, workflow/resource, predecessor, lifecycle profile/version, policy, party/principal, effect intent, operation id, signature | def-inventory; no JSON schema | prospective signed intent executed by ordinary SEW profile adapter |
| sew-party-cancellation-permit.v1 | **Yes** | `resolver-sim.cancellation.prospective/issue-permit` | `SEW_PARTY_CANCELLATION_PERMIT_V1` | signed intent, issuer/config, authority profile, predecessor and shared fence version | def-inventory; no JSON schema | profile-specific prospective permit; separate from retrospective admission |
| sew-authoritative-time-observation.v1 | **Yes** | `resolver-sim.cancellation.disputed-timeout/sign-time-observation` | `SEW_AUTHORITATIVE_TIME_OBSERVATION_V1` | deployment, time source, block number/hash/timestamp, observation root and protocol-time-authority signature | def-inventory; no JSON schema | committed protocol time evidence; never uses operator wall clock |
| sew-disputed-timeout-cancellation-evidence.v1 | **Yes** | `resolver-sim.cancellation.disputed-timeout/build-timeout-evidence` | `SEW_DISPUTED_TIMEOUT_CANCELLATION_EVIDENCE_V1` | predecessor and fence, active-dispute/pending-settlement guard, timeout basis, source observation and workflow | def-inventory; no JSON schema | distinct timeout authority profile; refund/slash/bond effects use the shared transition boundary |
| canonical-state-transition.v1 | **Yes** | `resolver-sim.canonical-transition/commit!` | `:canonical-state-transition-v1` | deployment, stable contention key, operation/intent identity, authority/profile roots, predecessor/version, successor/effects roots | def-inventory; no JSON schema | shared transition identity; in-memory and durable filesystem stores; not a universal cancellation identity |
| canonical-transition-receipt.v1 | **Yes** | `resolver-sim.canonical-transition/commit!` | `:canonical-transition-receipt-v1` | committed transition, resource, operation, predecessor/successor/effects roots, fence version, outcome | def-inventory; no JSON schema | exact replay receipt; independently reconstructible from profile and predecessor |
| certified-allocation-cancellation.v1 | **Yes** | `resolver-sim.allocation.certified-cancellation/assemble-certificate` | `CERTIFIED_ALLOCATION_CANCELLATION_V1` | deployment, full cfa binding, panel policy, three signed member positions | def-inventory; no JSON schema | operation-specific 2-of-3 authority for pre-randomness allocation cancellation |
| cancellation-commit-receipt.v1 | **No** | — | — | — | — | named in STABILITY_AFTER.md as *planned* separate receipt boundary; canonical-transition-receipt.v1 now supplies the shared reference receipt |
| command-lineage cancel-and-terminate | **Yes (CC3, frozen)** | `resolver-sim.composition.command-lineage` (`command_lineage.clj`) | lineage-specific tags `PRF_COMMAND_LINEAGE_{COMBINATION,COMMAND,…}_V1` (file-local, deliberately outside central registry) | combination/command/concatenation chain roots | n/a (primitive, not evidence artifact) | terminal append rejects `:predecessor-terminal`; identical terminal replay idempotent (`:already-terminated`); "concatenation-chain-root … carries no semantic authority"; validity layers pairwise ≠ chain ≠ injectivity. This is interpretation A of cancel-and-terminate |

Related non-identities (for M5 bookkeeping): `with-claimant-options` /
`related-claims` appear in this repo only as force-authorisation action-name
strings (`composition/semantic.clj:64`) and unrelated yield/workflow code —
there is **no cancellation wrapper/scope construct** to bind today.

## Registration status summary (M4 input)

* **Registry ownership resolved:** `results/test-artifacts/test-artifacts.json`
  (schema `test-artifacts.v1.2`; consumed by
  `validation.integration.artifact-registry` → validation-root.v1) is a
  **run-generated evidence index** of artifacts produced by test runs — not a
  hand-maintained contract registry. Contracts appear there only when a run
  actually emits them; hand-registering operation/admission there would be a
  category error. The authoritative homes today are:
  - **hash-intent/domain registration** — satisfied for the prospective
    intents, permits, transition, receipt, and certified-allocation artifacts
    through `domain-tags` (`hash/canonical.clj`). Historical admission keeps
    its existing string domain (`admission.clj:13`); prefix-free tag validation guards ambiguity
    (`hash/canonical.clj:2893+`).
  - **def-inventory** — `scripts/checks/ns-defs.edn` regenerated via
    `bb check:defs --generate`; the retrospective and prospective cancellation
    namespaces, canonical transition seam, and certified allocation adapter
    are listed.
  - **JSON Schemas** (`schemas/*.json`) — none exist for operation/admission.
    That is the correct state while the layer is library-only and unwired;
    schema registration belongs with first real emission/export (M7-era), not
    before the timeline decision lands.
* Aggregate/check tooling has no cancellation-operation/admission
  classification — acceptable for an unwired layer; revisit with M6/M7.

## Consumer guard disposition (M1 follow-up #3)

`grep ':canonical-cancellation/action|composition-sequence'` over production
src shows only `composition/v1.clj` (the generic V1 validator, deliberately
untouched). No production consumer feeds composition-shaped maps into a
cancellation-action role, so `cancellation/statement_boundary.clj` ships as a
**tested defensive utility**: it is the designated stage-2 boundary for the
first consumer that appears, classified as OPERATION/STATEMENT acceptance with
`:assurance :structural-shape-only` and explicit `non-claims` (no execution /
authority / admissibility / transition / state-change asserted). It makes no
prospective-authorization claim whatsoever.

## Transplant evidence upgrade (follow-up #4)

`test/resolver_sim/cancellation/admission_transplant_test.clj` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)* now proves
rejection through the PUBLIC entry point `admission/admit`, beyond root
inequality:
* edited agreement content served under the original snapshot root →
  `:snapshot/invalid-artifact` blocking reason;
* execution-effects bound to another state's derived-effects root →
  `:operation/execution-effects-mismatch` from recomputation matching;
* honest control context admits.

## Genuine gaps (prioritized)

1. **GAP-A (registry):** RESOLVED for now — ownership established (run-index
   vs intent registry vs def-inventory; see Registration status). Schema
   registration in `schemas/` deferred until first real artifact emission.
2. **GAP-B (retrospective binding):** admission's `:state-transition-binding` remains
   `:reason :transition/unimplemented` (`admission.clj:104`,
   probe test `check1-state-transition-binding-reports-unimplemented`). That
   is intentionally retrospective and non-blocking. A separate prospective
   shared transition is implemented and tested; production-store orchestration
   remains open.
3. **GAP-C (dispute remediation):** timeout cancellation has a rooted protocol-
   time profile and focused tests. Certified dispute remediation and
   contract-enforced timeout settlement remain unimplemented. Ordinary party
   cancellation still rejects disputed state; timeout authority cannot satisfy
   the ordinary party-consent profile.
4. **GAP-D (doc drift):** RESOLVED — STABILITY_AFTER.md classification row
   corrected with live citations; statement-boundary prose verified accurate.
5. **GAP-E (consumer guard):** prior to `statement_boundary.clj`, nothing
   stopped a consumer from treating a generically-valid composition-sequence
   vector (purpose `:canonical-cancellation/action`) as a cancellation action.
   Closed as a tested defensive utility at the consumer layer; generic V1
   untouched; this remains a defensive utility, separate from execution.
6. **GAP-F (wiring/timeline):** decision and first reference consumers are
   implemented — see `docs/architecture/SURFACE_B_TIMELINE_DECISION.md`
   (Choice 2: additive prospective flow; retrospective artifacts retain stable
   meanings; ordinary and certified allocation consumers share one fence).
   Explicit SEW `apply-action` routes now call party and disputed-timeout
   adapters in authoritative mode. Full orchestration of all competing SEW
   mutations, trusted active-deployment configuration, and external effect
   enforcement remain open.
