# EAS-08 withdrawal reference

`examples/researcher-accountability-registry.edn` explicitly registers the
pro-rata reference, the withdrawal use case and the accountable-withdrawal
composition. The withdrawal concept reuses the pro-rata allocation capability
and binds its supported sequence step to that capability. It identifies unsupported
settlement and operator-liveness mappings instead of implying execution.

`cases.edn` records WD-01–15 coverage status. The deterministic model in
`framework/src/resolver_sim/research/withdrawal.clj` compares equal requests
and opening capital under all six claimant orders. The FCFS baseline is
synthetic. Protected 35/21/14 allocation is computed with the existing exact
largest-remainder primitive. Retained local evidence remains independently
pinned in EAS-04 and is never relabelled as synthetic or deployed evidence.

The model preserves the distinction between 30 units of initially unmet
requests and funded outstanding liability. Fixed entitlements never grow
during recovery. Rolling residual recovery requires an explicit profile,
recovery ID, and once-only credit. WD-13 now has a bounded registered replay:
after the declared operator deadline, each claimant uses the configured
self-service route within its delay bound. This models the fallback assumption;
it does not establish general or production operator liveness. WD-15's bonded
challenge and ratification composition is exercised by EAS-06.

The bounded split witness reproduces the documented largest-remainder gain:
with weights `[2,1]` and capacity `2`, the first owner receives `1`; splitting
that owner's request into `[1,1,1]` gives the same owner `2`, a one-unit gain.
This is an exact witness for this policy and ordering, not a universal Sybil
resistance conclusion. The model has no chain or payment adapter, and the
bounded WD-13 fallback does not provide general concurrency or operator
liveness guarantees.

The registered `eas-08-withdrawal-challenge` suite includes
[withdrawal-challenge-run.edn](withdrawal-challenge-run.edn) and the deliberate
[withdrawal-challenge-forfeit.edn](withdrawal-challenge-forfeit.edn) for the
conclusive rejected-challenge/forfeit path,
[withdrawal-challenge-held.edn](withdrawal-challenge-held.edn) for the
inconclusive held-bond path, and the deliberate
[withdrawal-stale-interaction.edn](withdrawal-stale-interaction.edn) for the
expected fail-closed rejection of a stale interaction root, plus the
[withdrawal-unknown-independence.edn](withdrawal-unknown-independence.edn) for
the expected fail-closed rejection when no admitted independence assessment is
provided. The suite also has
[missing-consent](withdrawal-missing-consent.edn),
[wrong-signature](withdrawal-wrong-consent.edn), and
[truncated-history](withdrawal-truncated-consent-history.edn) controls, plus
the [restricted-capital negative control](withdrawal-negative-control.edn). The
registered [quota-deficient successor control](withdrawal-quota-deficient-ratification.edn)
persists an admitted challenge and the rejected adjudication's reconstructed
successor ratification, including the missing organisation approval count.
Challenge applicability is causal. When `challenge-after-ratification?` is set,
the prior ratification is built only from the approvals available at
confirmation, so a challenge filed later cannot retrospectively block it; it
contests the conclusion through the successor ratification instead. When the
challenge precedes confirmation, its blocking root keeps the prior contested.
An unsustained challenge must not contest the conclusion it was filed against
(`:invalid-challenge-non-blocking?` in the workflow invariants).
It keeps the same signed policy and two-approval prior-ratified workflow while
reducing the successor vote plan. Its synthetic reviewer consent is signed for
that scenario's exact target. The
registered [operator-timeout case](withdrawal-operator-timeout.edn) records the
deadline, owner-only fallback, maximum delay, all funded payouts, and preserved
restricted balance. Wrong-actor and expired-delay variants are rejected by
strict generic replay. The
generic replay integration test calls the registered `research-v1` adapter
through `replay-with-protocol`, writes a full serialized replay result and a
standard evidence registry, verifies the registry hash and all thirteen
transitions (pinned accounting qualification precedes challenge admission and
adjudication; bond settlement and the EAS-06 composition event are separate
replay events),
then independently replays the semantic result and composition root. The
accounting review consumes the retained V3 live-context manifest pin, verifies
the allocation and realized settlement statements, rejects the deterministic
restricted-capital candidate, and checks their shared source, operation and
policy roots through the existing accounting verifier. Every challenge stage is bound to the
same input root so later events cannot silently change the adjudication inputs.
That input root includes the successful accounting-review evidence root, which
is also recorded in each challenge-stage snapshot.
Standard `scenario/run-argv` checks also reject a substituted manifest pin, a
missing evidence directory, and a corrupted transfer file through the expected
error path. Generic replay persists each rejected review action with its inputs,
error, and unchanged before/after state. The registered accounting-gate negative
control rejects missing accounting evidence and then rejects challenge
adjudication without a qualified review, while preserving the admitted state.
Failed/interrupted recovery remains
covered by the retained EAS-04 fixture evidence but is not yet a registered
scenario control.
Independence is canonical. The scenario's relationship specs are built through
`interactions/build-relationship`. Eligibility requires an admitted assessment,
built with `interactions/build-independence-assessment`, that binds the activity,
participants, responsibility, policy, evaluation time, the scoped relationship
set and an explicit completeness basis (`:independence-evidence-universe`). No
verdict is injected. A verified conflict is removed only by a valid supersession:
a verified, applicable, same-type record that explicitly names it. A declared
correction does not supersede a verified conflict. A verified record without
determination-backed evidence is refused by the canonical builder, and the
relationship set is then reported incomplete (fail closed).
A signed, locally synthetic adjudicator responsibility is reconstructed through
the existing subject-decision policy and verifier before challenge admission.
Its head/count checkpoint is committed with the scenario input and
its consent roots are present in all three persisted challenge-stage snapshots.
The suite rejects missing consent, a modified Ed25519 signature, and truncation
of the accepted history against its retained checkpoint. The consent is verified
by rebuilding the responsibility from its declared fields, reproducing the
subject root, replaying the pinned policy with `subject-decisions`, and checking
each envelope and the authority that signed it. The regenerated fixtures were
produced by `resolver-sim.research.responsibility-consent/accept-responsibility`
with the existing fixture key for `principal/d`. Their policy root changed because
the pinned verifier method is now a versioned, hashed validation root
(`sha256:1f77…` to `sha256:bb60…`). The responsibility and subject roots changed
with the target root. These fixture keys do
not establish external identity or real participant consent. The checkpoint
detects truncation relative to the committed scenario input; it is not an
external trust anchor.
A strict suite-runner check requires
the positive workflow, conclusive rejected challenge/forfeit, and inconclusive
held-bond workflows to pass (status: see the P1-35 note below); the restricted-capital control must halt on its
expected invariant violation. Stale interaction roots and missing independence
assessments must be rejected at adjudication. The held case retains 100 units, blocks the
challenged round as `contested-unresolved`, and does not ratify a successor.
The successful withdrawal scenario includes a failed transfer, retry using the
same operation ID, and idempotent replay; final payment remains exactly the
35/21/14 entitlement.
Run the replay test with:

```sh
clojure -M:with-sew:test -e '(require (quote clojure.test) (quote resolver-sim.protocols.research-withdrawal-test)) (clojure.test/run-tests (quote resolver-sim.protocols.research-withdrawal-test))'
```

The saved evidence is local synthetic fixture evidence. The ordinary
`bin/prf run-scenario` entry point completes this workflow, writes thirteen
transition evidence files, finalizes the evidence chain, and seals a package
that registers the replay output. `world-final.json` uses the selected adapter's
curated public research projection from persisted terminal transition
evidence. The registered `prf-core/researcher-withdrawal-challenge-v1` benchmark
also runs the suite through canonical `run-benchmark`. The retained RCC-05
archive records 14 passed executions across 13 unique scenarios, including the
scope-bound protected-order scenario and its protocol-owned terminal invariant
checks. Its research artifacts were created with the earlier symbolic trust
roots and are historical under the current implementation-root contract; a
fresh qualification and archive have not been run. The held-bond scenario also completes through
`run-scenario`; its nine transition snapshots persist the unresolved
ratification and held custody state. The separate six-event operator-timeout
scenario demonstrates only the configured owner fallback and delay bound.

The successful thirteen-event scenario first commits a reconstructed
`ratified` predecessor through the ordinary `research-ratification-confirm`
transition. It has two approvals and no pending challenge records. The admitted
challenge supersedes that exact predecessor, and the successor target is
independently ratified under the same two organisation quotas. The ordinary
scenario command persists both ratifications alongside the signed disposition
and bond settlement.

The composition output and root are included in persisted replay state. The
reference uses a fixed signed-at value so independent replay can verify exact
composition-root identity. This timestamp is synthetic fixture data.

## P1-35 status (not qualified)

No qualification is declared. The acceptance criteria below are met in
simulation only. Phase 0 qualification is not declared.

### Qualification scopes

The synthetic evidence and the deterministic test keys in this scenario support
these scopes:

- simulation qualification of the EAS-08 workflow;
- deterministic replay (the committed histories and fixtures reproduce their
  roots and checkpoints);
- semantic conformance to the research ratification contract; and
- adversarial controls (the negative variants below are rejected for the stated
  reason).

They do not support, and no document here may claim:

- real-world independence or conflict-of-interest findings about any researcher
  or organisation;
- production determination authority (`principal/e` is a deterministic test key,
  not an operating authority); or
- the authenticity of any external evidence.

The relationship evidence is a simulator premise, labelled `:source`
(`:synthetic-from-simulator-organisation-state`,
`:synthetic-earlier-registry-entry` or `:synthetic-premise-disclosure`). It is not
researcher-attested.

### Correction to the previous status

An earlier revision of this section said the main path completed on
determination-backed evidence. That was not established. Ratification scoped its
independence evaluation to the challenged target root, while the relationship
records had been re-scoped to the original research subject root. The records were
therefore filtered out and the correction was never consulted: the evaluation at
every `as-of`, including a point where a verified conflict is in force, was
accepted. The temporal matrix below found it. Relationship scope is now carried
through the evaluation (`:eligibility/scope-root`), and a determination is bound to
the activity, type and pair it governs. The main path completes because the
correction supersedes the conflict, and a variant where it does not is refused.

### Determination-backed main path

`withdrawal-challenge-run.edn` completes. All 13 events are accepted, settlement
is accepted, composition is valid, consent is accepted, and the scenario outcome
is `:pass`. The main test checks every invariant and zero invariant violations.

- Relationship records come only from accepted determinations. A verified
  relationship with no determination root, or one whose determination is not
  accepted, is refused by the canonical builder, so the whole relationship set is
  incomplete and independence is unresolved. Declared fields are never a fallback.
- A determination governs only the activity, relationship type and principal pair
  it names (`:determination-activity-mismatch`, `:determination-type-mismatch`,
  `:determination-pair-mismatch`). The determinations are therefore bound to each
  scenario's own original research subject root, which the withdrawal flow derives
  from the scenario id, so every scenario file carries its own determinations.
- Reviewer (determining authority): `principal/e`, a non-party non-researcher
  determiner, with its canonical PEM pinned by the policy root. The ratifier is the
  independent ratifier from the responsibility-consent policy; it does not
  determine relationships. Scope `research/relationship-determination`.
- Determinations: D1 common control (a, d), effective from 100, evidence E1 (an
  earlier registry entry); D2 financial interest (a, d), effective from 100 until
  900, evidence E2; D3 correction of D1, effective from 900, evidence E3 derived
  from the simulator's internal organisation state. That state constructs E3 only;
  it is not passed to a determination as researcher knowledge.
- The prior and the successor ratification each get their own eligibility basis,
  bound to their own target root. No independence verdict is inherited between
  them, and an assessment is bound to the exact relationship set it was decided
  over.

### Temporal outcome matrix

Canonical time semantics: a record applies when `valid-from <= as-of < valid-until`
(`valid-from` inclusive, `valid-until` exclusive), and a verified, applicable,
same-type record that names another supersedes it and is itself a correction.
The expected outcomes were derived from the determination contents first
(`research_correction_temporal_test`'s oracle) and then compared with the real
scenario, independence assessment and adjudication paths. Each variant is
generated from the main scenario; only the evaluation point (and its universe
as-of) differs, and no event is moved or re-timed. Events 0 to 9 are accepted in
every variant, so no adjudication precedes a prerequisite.

| As-of | In force (decided on) | Superseded / lapsed / not yet effective | Independence (d, a) | Adjudication (seq 10) | Closure and settlement (seq 11) | Composition (seq 12) |
| --- | --- | --- | --- | --- | --- | --- |
| 899 | D1, D2 (conflicts) | none / none / D3 | `:not-independent`, `:verified-conflict` | refused, `:research-challenge-adjudication-invalid` | successor `:contested-unresolved`; settle refused, "did not close"; no accounting | refused, `:research-composition-invalid` |
| 900 | D3 (correction) | D1 superseded / D2 lapsed / none | `:independent`, `:application-admitted-assessment` | accepted | `:ratified-with-dissent`; settled; accounting `{:challenger/opening 500 :challenger/after-post 400 :challenger/closing 500 :reserve/closing 0 :bond/held 0}` | valid |
| 901 | D3 | D1 superseded / D2 lapsed / none | as 900 | accepted | as 900 | valid |

At 900 the independent verdict rests on the application-admitted assessment that
the main scenario already carries (the same input in every variant); removing the
verified conflicts is what lets it apply. Nothing about independence, relationship
completeness, adjudication or evidence selection is injected into a variant.
Invariants hold in every event of every variant, with zero violations.

The change between 899 and 900 has two simultaneous causes (D2 lapses; D3 takes
effect and supersedes D1). One-cause controls at 900 show that each is necessary:

| Control | Change from the 900 variant | Independence (d, a) | Result |
| --- | --- | --- | --- |
| `withdrawal-correction-control-no-correction` | D3 never existed | `:not-independent`, `:verified-conflict`, decided by D1 only | refused |
| `withdrawal-correction-control-no-expiry` | D2 has no `valid-until` | `:not-independent`, `:verified-conflict`, decided by D2 only | refused |
| `withdrawal-correction-control-missing-determination` | the specs name D3 but it is absent from the history | `:independence-unresolved`, `:relationship-set-incomplete` | refused |
| `withdrawal-correction-control-premature-correction` | D3 is effective from 800 but determined at 900 | rejected `:correction-premature`; set incomplete, unresolved | refused |

All seven are registered as the strict suite `:eas-08-determination-correction`,
separate from the registered EAS-08 benchmark suite, whose planned executions are
unchanged. Each variant is generated: the files say so in a header and are
reproduced by the fixture tool below.

### Historical replay

A later determination does not silently alter an earlier recorded assessment:

- A history replays only against the checkpoint it was recorded with. The full
  three-entry history is not accepted under the checkpoint taken after two entries,
  and the two-entry prefix is not accepted under the later checkpoint.
- An assessment recorded at 899 over the first two determinations verifies against
  that relationship set. Over the later set (with the correction) it no longer
  verifies, so the verdict is not inherited. At 899 the later set reaches the same
  verdict; at 900 a stale assessment is not honoured against the later set
  (`:independence-unknown`) and a fresh assessment over it is required.

Effective time and availability time are different things. Effective time is
`valid-from`/`valid-until`, applied to `as-of`. Availability is only the
signer-asserted `published-at` in a determination's evidence lifecycle, which must
not post-date the determination. The history records sequence and checkpoint, not
when an entry was appended, so this machinery cannot establish when a determination
became available to an evaluator. That is a limitation, recorded here and in the
ratification contract. No general research-artifact availability system is
introduced.

### Fixture regeneration and verification

The scratch generator is now repository-owned:
`framework/test/resolver_sim/research/relationship_determination_fixture.clj`. It
rebuilds the policy, history, checkpoint, determinations, evidence and subject
(activity) roots for every scenario that carries a determination block, rebinds
the roots named in the specs, regenerates the three temporal variants and four
controls in full (with their own consent), and checks that the main scenario's
consent reproduces. Signing is deterministic (Ed25519, committed test key), so
regeneration reproduces the committed commitments exactly.

```
# verify: read and replay only; exit 0 on PASS, 1 on any mismatch
clojure -M:test -m resolver-sim.research.relationship-determination-fixture verify

# regenerate on purpose (rewrites the blocks and generated variants); review the diff
clojure -M:test -m resolver-sim.research.relationship-determination-fixture regenerate
```

Both run from the repository root. Ordinary tests
(`relationship_determination_fixture_test`) verify and assert that no fixture file
changed; they never rewrite a fixture or update an expected commitment.

### Determination rules (`relationship-determination`)

Each determination is a `subject-decision.v2` over a rooted body. The typed
rejections are:

- `:determiner-is-relationship-party` (the determiner is in the pair);
- `:determiner-conflict`;
- `:evidence-missing`, `:evidence-not-found`, `:evidence-tampered`;
- lifecycle reasons (`:evidence-lifecycle-incomplete`, `:evidence-not-published`,
  `:evidence-not-available-to-pair`);
- `:determiner-possession-not-established`;
- `:unsupported-relationship-type`;
- `:evidence-does-not-support-relationship`;
- `:correction-target-unknown`, `:correction-target-mismatch`;
- `:correction-premature` (effective before it was determined); and
- `:correction-not-justified`, when the correction does not change a value the
  evidence supports, or its evidence is not later than the original.

An unauthorised signer fails the authenticated replay and rejects every subject. The
normal append path refuses each ineligible subject (`:subject-ineligible`);
malformed histories are built by hand only in the negative tests.

### Quota control (`withdrawal-quota-deficient-ratification`)

Adjudication is valid while the successor is contested. Organisation b has approval
0 of 1, the successor is `:contested-unresolved`, and settlement (sequence 11) is
refused with `:research-transition-rejected` ("did not close"). With the quota
satisfied the full run completes as `:ratified-with-dissent`
(`challenge_causal_ordering_test`). Adjudication is not required to fail for an
unmet quota; closure and settlement stay blocked.

### Oracle output

`:oracle/challenge-valid?` is the effective value the reference applied (default
`true` when no input is supplied); `:oracle/input-challenge-valid?` is the supplied
value. Absent (nil), explicit false and explicit true stay distinguishable and are
covered in `challenge_causal_ordering_test`. Consumers read the effective key: the
composition's challenge outcome and the strategy replay.

### Other variants

- Held (`withdrawal-challenge-held`): inconclusive adjudication settles as `:held`
  through the bond kernel and reaches no successor.
- Empty-universe variants (forfeit, stale interaction, EAS-09): the relationship
  universe is synthetic, complete and empty; the basis text says `SYNTHETIC
  PREMISE`.
- Consent controls are refused at admission with
  `:research-challenge-admission-failed`: `:consent-not-supplied`,
  `:responsibility-root-not-reproduced` and `:acceptance-not-established`.
- Stale interaction: rejected at adjudication; removing only
  `:initial-interaction-activity-root` makes the same adjudication valid.
- Accounting gate: the review rejects the substituted evidence path; adjudication is
  rejected as `:research-ratification-accounting-unqualified`.
- Unknown independence: admits, then fails closed at adjudication.

### Verification

Run from the repository root. Namespaces are run
one at a time (`clojure -M:test -e "(require 'clojure.test 'NS) (clojure.test/run-tests 'NS)"`).

| Namespace | Tests | Assertions | Result |
| --- | --- | --- | --- |
| `relationship-determination-test` | 11 | 38 | pass |
| `relationship-determination-fixture-test` | 2 | 21 | pass |
| `research-correction-temporal-test` | 8 | 217 | pass |
| `research-withdrawal-test` (includes the complete withdrawal and the registered strict suite, both passing) | 14 | 181 | 22 failures, 9 errors, all `ordinary-scenario-command-*` (P1-30) |
| `challenge-causal-ordering-test` | 13 | 69 | pass |
| `responsibility-consent-test` | 9 | 18 | pass |
| `interactions-test` | 11 | 48 | pass |
| `ratification-test` | 24 | 121 | pass |
| `research-strategy-replay-test` | 1 | 24 | pass |

The documented command `clojure -M:test -m
resolver-sim.research.relationship-determination-fixture verify` exits 0
("fixture verification: PASS"): six hand-authored determination blocks, seven
generated variants and the main scenario's consent all reproduce.

Extended suite: the 20 namespaces in the original extended-suite script (recovered
from the session record) now give 158 tests and 1469 assertions, with 22 failures
and 9 errors (previously measured: 156 tests, 1479 assertions, 38 failures and 9
errors). `resolver-sim.scenario.spe-fork-event-id-test` does not load, here and in
the baseline (a syntax error unrelated to this work), so it contributes no tests.

P1-30 classification against a comparable baseline. The parent commit was exported
read-only and the same namespaces were run there. In `research-withdrawal-test` the
baseline had 59 failures and 9 errors; 22 failures and 9 errors are
`ordinary-scenario-command-*`, with the same test names and the same counts as now
(`...-rejects-missing-substituted-or-unreadable-accounting-evidence` 15 failures and
3 errors, `...-persists-quota-deficiency-diagnostic` 7 failures, and one error each
in six other command tests). The other 37 baseline failures were P1-35 defects
(18 in the registered strict suite, 18 in the complete withdrawal and 1 in the
challenge stage) and are now zero. Every remaining failure is in a command test
whose execute phase needs `resolver_sim/io/scenario_runner`, so the remaining
failures are exclusively P1-30. No P1-35 test fails.

### Remaining limitations

- Availability time cannot be established (above); effective time is modelled.
- The independent verdict at 900 and 901 rests on the application-admitted
  assessment carried by the scenario; synthetic evidence only.
- The registered benchmark `prf-core/researcher-withdrawal-challenge-v1` and the
  RCC qualification scripts were not re-run (they need the external runner).
- The `ordinary-scenario-command-*` tests need `resolver_sim/io/scenario_runner`,
  which is absent from this repository: external (P1-30) failures, classified
  separately and not counted as P1-35 evidence.
