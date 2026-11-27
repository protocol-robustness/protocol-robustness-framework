# PRF Investigation View V1

**Status:** Read-only derived projection contract

`prf.investigation-view.v1` is an in-memory projection over existing PRF
findings, evidence-node DAGs, application bindings, replay frames, publication
records, and independent verifier reports. It is not a persisted canonical
finding, evidence artifact, graph, or authority record. It has no root of its
own. Source identities remain owned by their existing artifacts and validators.

## Ownership

- `resolver-sim.evidence.node` owns evidence-node identity and the canonical
  evidence DAG.
- `resolver-sim.evidence.forensic-graph` and `graph-producer` own typed forensic
  graph composition and structural validation.
- Domain validators own the meaning, authenticity, and qualification of their
  source artifacts and verification reports.
- `resolver-sim.evidence.investigation-view` assembles a read-only view over
  those existing identities. A structurally valid projection is not a
  verified finding or evidence-admission result.

The view may contain no accepted replay frame. Rejected, interrupted,
uncommitted, or unsupported operations remain inspectable without fabricating
an accepted frame or a state-after commitment.

## Projection content

The projection preserves:

- An exact typed subject root and source finding root, reason, classification,
  and status.
- Optional application and invocation roots with their declared or validated
  correspondence status.
- An optional operation, attempt, and accepted-frame reference.
- Artifact roots and explicit availability (`available`, `missing`, `failed`,
  `conflicting`, `unresolved`, or `unsupported`), with a declared trust class.
- Frozen `current-world` snapshots with observation time, source provenance,
  declared trust class, availability, and exact observation roots. An unrooted
  snapshot may be retained only with non-available status; the projection does
  not invent an identity for it.
- The existing graph-producer result and its gaps, conflicts, and validation.
- Execution status, before/after/publication roots, correspondence, and
  independently produced verifier report references with their achieved scope
  and limitations.
- Reproduction inputs, command, result root, and execution status.
- Causal relations and investigation limitations.

Research investigations may additionally supply an existing
`research-analytical-claim.v2` through `:research-claim`. The projection checks
the existing claim validator and canonical root, and binds its distinct
subject, model, analysis, domain, evidence, verification, metric descriptor,
case, and witness roots to the declared artifact references. Its source status
is preserved verbatim as claim metadata; it is not upgraded by this projection.
The referenced research verifier report must name the same analysis, model,
domain, and evidence roots. Its status and source authentication remain
subject to the research artifact's own validator. This composes the existing
research claim contract rather than defining a second research finding schema.

The bounded shortfall pilot is exercised through this projection using its
existing claim, analysis output, and verifier. When a request supplies the
full existing research-analysis context, the projection invokes
`research-analysis/verify-output`, derives the claim through
`derive-claim`, and reports whether it exactly matches the supplied claim and
whether all context roots are declared available. Missing context is
`not-performed`; invalid, mismatched, or unavailable inputs are `failed`, and
the DX command exits nonzero for that failure. This check establishes only the
existing verifier's artifact binding and context closure. It does not establish
the truth of a proposition, method-specific arithmetic, source authentication,
or external provenance. The fixture is local model evidence from the
non-calibration pilot inputs; it does not establish public-chain observation,
external authentication, or a production protocol defect. Fresh reconstruction
of the pinned inputs must reproduce the same canonical claim.

Any `verified` application/state correspondence must reference a passing
validator report whose declared source roots cover the exact corresponding
roots. A passed reproduction must resolve its result root to an artifact marked
available. These are reference-closure checks only; source-specific validators
must still authenticate and interpret the referenced reports and artifacts.

SPEDS exposes `render-investigation-view` as a presentation consumer of the
same projection result used by `dx inspect`. It labels a structurally valid
projection `NOT QUALIFIED`, displays evidence availability and trust classes,
and shows limitations. Invalid projections render their issues without the
view claims. This renderer creates no persisted artifact or verification.
Wiring this consumer into broader Assurance Explorer or Clerk navigation remains
with PRO-121; this helper does not replace that presentation contract.

The projection does not resolve artifact bodies or rerun domain validators.
Its `projection/valid?` result means only that the projection input has the
required shapes, roots, and references, and that graph input was accepted by
the existing graph producer. Consumers must resolve source bodies and validate
them under the applicable domain contract before presenting a conclusion as
verified. The projection explicitly marks source validation and evidence
authentication as `not-performed`; passing report statuses remain referenced
claims until a domain consumer resolves and independently validates them.

## Causality

Allowed relation labels are `evidence-for`, `precedes`, `depends-on`,
`corresponds-to`, `contradicts`, `candidate-cause`, and `verified-cause`.
An input `verified-cause` assertion must reference a report declared passing
whose source scope includes both endpoints. Because this projection does not
resolve or validate that report, it renders the relation as `candidate-cause`,
retains `verified-cause` as `relation/asserted-type`, and marks it
`awaiting-domain-validation`. Only a domain consumer that resolves and
independently validates the report may present the cause as established.

The projection does not infer the earliest divergence from suspicious event
order. That conclusion must be supplied by a validator that establishes the
ordering evidence, preceding state, action/event, resulting observation, failed
check, and witness. If the evidence does not establish it, the view should
retain `unknown` or `not-observed` in the source-owned status.

## Authority and use

The view is read-only. It cannot admit evidence, verify authenticity, approve
research, create issues, mutate protocol state, authorize settlement, or
publish assurance artifacts. A source-reported failure does not establish its
root cause. Missing, conflicting, stale, and unsupported evidence remains
visible and is never converted to success by projection.

The V1 implementation API is
`resolver-sim.evidence.investigation-view/build-investigation-view`. A CLI,
renderer, or publication workflow must consume the same projection and may not
assign it a new evidence identity. Publication remains subject to existing
manifest, evidence, sensitivity, and provenance gates.

The read-only CLI entry point accepts exactly one source:
`prf-dev dx inspect --input REQUEST.edn` for an explicit projection request,
or `prf-dev dx inspect --review REVIEW_DIR` for an existing dispute-review
package. The review adapter invokes the existing PRF dispute-review verifier
and maps its findings, pinned evidence, and frozen snapshots into the same
view. Neither path reads live services, executes a reproduction command, or
publishes output. `--json` selects machine output. A structurally invalid
request, failed verification reference, failed reproduction,
failed/conflicting artifact, or invalid graph exits nonzero. Missing and
unresolved evidence remains explicitly incomplete in the output; zero means
inspection completed without a failed check, not that the case is qualified.

An input artifact may optionally pin a retained file with
`:artifact/source-reference {:path "relative/path" :sha256 "<64 lowercase hex>"}`
(an existing optional `:role` field is preserved). `dx inspect` confines these
reads to the directory containing the request, rejects absolute and escaping
paths, and checks SHA-256 over the exact file bytes with a 16 MiB per-file
limit, 64 MiB total, and 256 references. It records passed, absent, failed, or
unsupported checks and never replaces the declared artifact root or evidence
reference. A passed check establishes only that the pinned file bytes match;
it does not verify the artifact's canonical root, schema, semantics, source
authenticity, or external provenance. Those remain with the artifact's domain
validator.
