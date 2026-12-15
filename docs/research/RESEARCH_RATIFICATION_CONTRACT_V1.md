# PRF researcher ratification contract v1

Status: **Proposed; policy approval not recorded**  
Schema: `prf/research-ratification.v1`  
Related decision: [ADR-0007](../architecture/ADR-0007-three-member-consensus-system-wide.md)

## Purpose

This contract defines what it means for researchers to agree about one
immutable research claim or resolution basis. It does not grant governance,
Sew ruling, settlement, or payment authority. A domain adapter supplies the
target and the applicable policy; the generic verifier checks their exact
bindings and reconstructs the result.

## Immutable target

Every contribution and ratification binds the same target tuple:

```clojure
{:target/domain keyword
 :target/subject-root "sha256:..."
 :target/root "sha256:..."
 :target/evidence-root "sha256:..."
 :target/round keyword-or-root
 :target/policy-root "sha256:..."
 :target/schema string
 :target/predecessor-root nil-or-sha256}
```

For a Sew resolution basis, the adapter additionally binds the workflow,
subject, authoritative adjudication round, frozen snapshot, question and
evidence roots, and snapshot predecessor. A successor basis has a new target
root and names its predecessor. Existing approvals remain attached only to
their original target.

## Contributions and result

Positions, signed decisions, policy ratification, and operational authority
are separate artifacts. A contribution records its principal, signing-key
identity, exact target root, outcome, content root, signature reference, and
optional dissent/challenge/reproduction references. The signed
`researcher-decision.v2` outcome root commits to the exact target, principal,
contribution kind, and evidence root, so challenge evidence cannot be swapped
after signing. Contribution outcomes are
`approve`, `dissent`, `challenge`, and `reproduction`. Challenges are admitted
as evidence of an objection; admission does not establish scientific
correctness.

Policy evaluation yields exactly one of `ratified`, `ratified-with-dissent`,
`contested-unresolved`, or `rejected`. Policy specifies eligible principals,
principal distinctness, threshold, allowed dissent, equivocation handling,
material blocking challenges, and revision/new-round rules. No default
threshold is approved by this document.

A challenge blocks ratification only when it is admitted, applicable to the
target and policy it names, unresolved, and authorised to block. Each
challenge is classified as `inapplicable` (it never claimed this context),
`defective` (it claims this context but violates a mandatory binding),
`undetermined` (its applicability or resolution cannot be established),
`resolved`, or `pending` (submitted, with no disposition). Inapplicable,
defective and resolved challenges do not block. Undetermined challenges block,
failing closed. A pending submission does not block unless the policy sets
`pending-challenge-hold?`. A challenge admitted after a ratification is
confirmed contests the conclusion through a successor ratification; the
historical ratification record is not rewritten. A signature collection alone is not a
ratification, and a ratification alone is not authority to execute an
operation.

## Verification and trust

Verification recomputes target and contribution hashes, verifies signatures
against explicit key/principal bindings, evaluates the named policy, and
derives the result from retained inputs. Legacy `researcher-decision.v1`
artifacts may be verified for history, but cannot create new authority-bearing
approvals. A verifier reports separately the artifacts it verified and the
external trust roots it relied on. Policy approval and key/principal
eligibility require an explicitly identified authority source.

## Independence and responsibility consent

Independence is established only by a canonical assessment
(`researcher-independence-assessment.v1`, built by
`resolver-sim.research.interactions/build-independence-assessment`). The
assessment must be admitted by a named, policy-authorised authority, bound to
its participants, responsibility, policy, authority, evaluation as-of and the
exact relationship roots, and it must recompute its own root. Its relationship
records are built canonically from declared specs. Completeness requires an
explicit evidence-universe basis at the evaluation point that covers both
participants; a missing or empty basis fails closed.

A verified conflict is superseded only by a verified contextual record of the
same type that names it, inside its temporal applicability. A declared or
unverified correction does not supersede a verified conflict.

Responsibility consent (`resolver-sim.research.responsibility-consent`) is
accepted only when the responsibility root reproduces from its declared fields,
the policy root reproduces, the subject-decision history replays to the recorded
checkpoint, and the accepted responsibility is authorised for the scope and
window. Consent is refused at admission with a typed reason; it does not
substitute for independence.

## Relationship determinations

Relationship records admitted to independence assessment are backed by canonical
determinations, not by declared fields alone.

- A determination is a `subject-decision.v2` over a rooted body
  (`researcher-relationship-determination.v1`). It binds the pair, the relationship
  type, the activity root, the determining principal, the evidence roots, the
  evidence lifecycle, and its own temporal applicability. A correction also
  binds the determination it supersedes.
- Determinations are issued under a versioned, scenario-scoped determination
  policy. The policy pins the determining authority (reviewer) and the independent
  ratifier. The policy root must be reproduced exactly. The ratifier is required
  by the protocol but does not determine relationships.
- A determining principal must not be a party to the pair. The determiner must also
  have no recorded conflict with the pair. Non-party status alone is not
  sufficient authority: the signer must be the key the policy pins for the
  determining authority.
- A verified relationship record without an accepted determination root is
  refused. The canonical builder fails closed. A spec that names a determination
  which is not accepted (absent from the history, or rejected by a typed rule) is
  refused the same way and never falls back to declared fields. One refused spec
  makes the whole relationship set incomplete, so independence is unresolved.
- A determination is scoped. It governs a relationship only for the activity,
  relationship type and principal pair it names (`binding-violation`:
  `:determination-activity-mismatch`, `:determination-type-mismatch`,
  `:determination-pair-mismatch`). A determination about one activity never governs
  another.
- A correction is admitted only if the evidence supports a value that the original
  did not, and the evidence is later than the original. A correction takes effect
  no earlier than it was determined (`:correction-premature` otherwise). A later
  correction does not retrospectively validate an earlier invalid action. Both the
  original and the correction are preserved in the history.
- The ineligible subjects above are refused by the normal append path
  (`:subject-ineligible`). Malformed histories exist only inside negative tests.

### Evaluation scope, identities and time

- Relationship records are scoped to the original research subject root, for both
  the prior and the successor ratification. An independence check may carry
  `:eligibility/scope-root`; ratification then evaluates the pair's relationships
  under that scope and binds the resulting eligibility basis to the specific target
  (`:eligibility/target-root`). A prior and a successor ratification therefore
  keep distinct bases, and no independence verdict is inherited from one to the
  other. A check without a scope root is evaluated under the target root, as before.
- Identities stay distinct: the determination (original subject), the relationship
  record, the independence assessment, the eligibility basis (per target), the
  ratification and the conclusion each have their own root.
- Effective time. A record applies when `valid-from <= as-of < valid-until`:
  `valid-from` is inclusive and `valid-until` is exclusive. A verified, applicable,
  same-type record that names another supersedes it; it is then a correction, not
  a conflict. An example set (D1 common control from 100, D2 financial interest
  from 100 until 900, D3 correction of D1 from 900) therefore has D1 and D2 in force
  at 899 and, at 900 and later, D2 lapsed and D1 superseded with D3 in force.
- An assessment binds the exact relationship set it was decided over. When a later
  determination changes that set, the earlier assessment no longer verifies and a
  new assessment is required; it is not inherited.
- Availability time. The history records order (sequence and checkpoint), not the
  time an entry was appended. The only availability evidence is the signer-asserted
  `published-at` in the determination's evidence lifecycle, which must not post-date
  the determination. Whether a determination had actually become available to an
  evaluator at some earlier moment cannot be established by this machinery. It is
  not a general research-artifact availability system, and none is introduced here.
  A checkpoint detects truncation and extension of a history against an
  independently retained head; it does not date entries.

Implementation: `framework/src/resolver_sim/research/relationship_determination.clj`.
Tests: `framework/test/resolver_sim/research/relationship_determination_test.clj`.

### Qualification scopes

Synthetic evidence and deterministic test keys are admissible for the following
scopes, and only these:

- simulation qualification;
- deterministic replay;
- semantic conformance to this contract; and
- adversarial controls.

They do not establish, and documents must not claim:

- real-world independence or conflict-of-interest findings;
- production determination or ratification authority; or
- the authenticity of any external evidence.

Synthetic evidence carries an explicit `:source` naming the simulator premise. It
is never treated as researcher knowledge or attestation.

## Rejection rules

Reject a contribution or ratification when any target field, policy, round,
subject, or evidence root differs; when a contribution is stale or
superseded; when a principal is ineligible or duplicated; when signatures or
canonical hashes fail; when equivocation or a material challenge violates
policy; or when dissent/challenge history is omitted. Never infer approval from
absence of dissent or from a stored `ratified` flag.

## Retained artifact

`prf/research-ratification-artifact.v1` retains the analytical claim and its
analysis inputs, exact target, policy, signed contributions, reconstructed
result, trust-root references, and optional incentive-policy, eligibility,
and obligation roots. The artifact is stored by semantic root in PRF's
immutable content-addressed store. A fresh verifier replays analysis
verification and policy evaluation from these inputs and reports claim,
ratification, and external trust-root verification separately. Incentive roots
are references to separate PRF obligation machinery; they neither change the
ratification result nor create or mutate reward obligations.

## Reuse boundary

| Existing mechanism | Reuse | Does not supply |
|---|---|---|
| `researcher-position.v1` | Research assessment content | Signed exact-basis approval |
| `researcher-decision.v2` | Signed outcome-bound decision primitive | Generic target tuple or ratification policy |
| Three-member certificates | Benchmark replication/consensus projection | Domain-neutral researcher ratification |
| Research claim acceptance/lifecycle | Authority-issued claim acceptance and append-only status | Researcher consensus |
| Sew resolution-basis reconstruction | Workflow/snapshot/round integrity | Research approval or Sew authority |
| Replay frames | Accepted transition lineage | Live-chain provenance or signatures |

## Conformance plan

The verifier fixture suite must accept one correctly bound result and reject
foreign subject, claim, evidence, round, policy, or predecessor; duplicate
principals with distinct keys; ineligible signers; invalid signatures; v1
approval used for new authority; equivocation; missing dissent/challenge; and
stale successor reuse. The schema remains proposed until an authorized policy
owner records explicit approval and a trust-root reference.
