# GAP-F Decision — Future of the Party-Cancellation Contract Layer (Surface B)

> **Path note (2026-12-20).** Paths, commands and revisions in this document may predate the repository extraction. Treat cited paths as historical unless the text says otherwise. Current layout: [`../research/REPOSITORY_LAYOUT.md`](../research/REPOSITORY_LAYOUT.md); current pins: [`../research/EXTRACTED_REPOSITORIES.md`](../research/EXTRACTED_REPOSITORIES.md). Tracked in [`docs/research/DOCUMENTATION_GAP_REGISTER.md`](../research/DOCUMENTATION_GAP_REGISTER.md).

Status: **DECIDED; reference implementation underway.** The prospective party
adapter, certified allocation adapter, and shared transition seam now have
working implementations and integration tests. Production orchestrator
integration, external effect atomicity, and broader M7 export remain open.
Supersedes: nothing. Complements: `docs/cancellation/CANCELLATION_ARTIFACT_MAP.md`,
`docs/architecture/STABILITY_AFTER.md`, CC3 (`composition/command_lineage.clj`).

## 1. Decision

**Choice 2 — add a prospective flow, implemented additively.** Party
cancellation is treated as part of the intended protocol, so Surface B gains a
signed-intent → prospective-authorization stage **in front of** the existing
retrospective machinery. The existing artifacts keep their current meaning,
names, domains, and roots:

```
   signed party-cancellation intent          NEW artifact/flow (implemented)
   ↓
 prospective authorization/admission       NEW permit surface (implemented; NOT
   ↓                                      cancellation-operation-admission.v1)
 fenced state transition                   shared transition seam (reference implementation)
   ↓
cancellation-operation.v1                 EXISTING applied-statement artifact
   ↓                                      (unchanged semantics/roots)
retrospective statement verification      EXISTING admission/admit
   ↓                                      (unchanged semantics/roots)
commit / terminal receipt                 receipt boundary (planned; see
                                          STABILITY_AFTER.md "statement
                                          boundary" section)
```

Explicit non-decisions preserved:

* `cancellation-operation-admission.v1` is **never reinterpreted as the
  prospective permit**. It remains retrospective verification of an applied
  statement. Its domain string, root derivation, and blocking-reason
  vocabulary stay stable.
* `cancellation-operation.v1` stays an applied-statement artifact. No intent or
  permit may be shoehorned into it.

## 2. Why Choice 2

* The ordinary path already enforces pending-state eligibility structurally
  (`sew_escrow_snapshot.clj` `:snapshot/not-pending`) and has complete rooted
  semantic artifacts (policy/preconditions/evaluation/derived-effects/
  execution-effects) plus ed25519 command machinery — the natural substrate
  for a signed intent.
* Retiring (Choice 3) would discard working retrospective verifiers that the
  clean-room exploration and transplant tests exercise through the public
  entry point.
* Retrospective-only (Choice 1) would leave "who may cause this transition?"
  unanswered at the layer where state actually changes, forcing ad-hoc
  authorization elsewhere later.

## 3. Cross-surface coordination with Surface A (mandatory before any
state-changing implementation)

Surface A = certified decisions over allocation rounds
(`assurance/canonical_force_authorisation.clj`, consumed by
`allocation/round_state.clj`). Before Surface B becomes state-changing, the
following must be specified and tested:

| Requirement | Existing anchor | Open work |
| --- | --- | --- |
| Shared conflict key | `canonical-transition/contention-key` binds deployment + target id, excluding profile/version | implemented; integration race proves party and certified profiles contend through two durable-store handles |
| Authoritative state-before root | Both profiles bind the full shared-world root; the certified binding also roots the exact allocation-round record | implemented in reference adapters; production deployment-root trust binding remains open |
| Serialization / fence / version | shared world slot has one monotonic version; durable filesystem backend uses process locks and atomic replacement | implemented for reference store; production orchestrator store and a separate permit-reservation state machine remain open |
| Precedence between certified and party cancellation | lifecycle profile rejects ordinary cancellation after dispute; allocation profile closes at `:randomness-requested` | first committed transition wins the fence; the losing permit/certificate must be reissued against the new predecessor. Dispute timeout is implemented as a separate protocol-time authority profile and remains outside the two-consumer V1 acceptance gate |
| Terminal idempotency | canonical transition identity and receipt are replay-stable | exact transition replay returns the stored receipt; incompatible operation-id reuse is rejected |
| Single effect application | SEW adapter calls existing sender/recipient lifecycle operation once inside deterministic derivation; allocation adapter commits reservation/auth/consumption effects | state and effects roots commit atomically in the shared reference store; external-chain effects require execution-contract enforcement |
| Separate authority proofs | Surface A: three-member certificate; Surface B: Ed25519 party intent + issuer permit | implemented as distinct signed artifacts and independently reconstructed profile results |

## 4. Consequences

* Prospective permit gets its OWN schema version, hash domain (registered in
  `hash/canonical.clj domain-tags`), and JSON Schema at first emission — never
  a reuse of admission's domain string.
* `action_boundary`/`statement_boundary` vocabulary stays as-is: it classifies
  applied statements only.
* The clean-room remains authoritative for generic composition semantics only;
  production cancellation-action schemas, if introduced by the prospective
  flow, are defined here first and exported to the clean room last (M7).
* The prospective flow now exists as callable reference adapters under the
  shared seam. The adapters are not yet invoked by the primary SEW runtime or
  an external execution service; library integration is tested separately.

## 5. Verification hooks

* `framework/test/resolver_sim/cancellation/statement_boundary_test.clj` — closed-shape
  envelope + assurance vocabulary.
* `test/resolver_sim/cancellation/admission_transplant_test.clj` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)* — public-entry
  rejection of transplanted agreements/effects.
* `test/resolver_sim/cancellation/dispute_separation_test.clj` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)* — pending-vs-
  disputed structural separation.
* Future: cross-surface coordination suite under
  `test/resolver_sim/cancellation/cross_surface_test.clj` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)* (first M6 deliverable).

## 6. First follow-on design artifact

The implementation contract, artifact taxonomy, and remaining production
integration requirements live in
`docs/architecture/PROSPECTIVE_FLOW_CONTRACT.md`.
