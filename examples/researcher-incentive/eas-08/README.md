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
The positive workflow's eligibility records preserve a superseded verified
relationship and a verified conflict that is expired at its committed
independence time.
A signed, locally synthetic adjudicator responsibility is reconstructed through
the existing subject-decision policy and verifier before challenge admission.
Its head/count checkpoint is committed with the scenario input and
its consent roots are present in all three persisted challenge-stage snapshots.
The suite rejects missing consent, a modified Ed25519 signature, and truncation
of the accepted history against its retained checkpoint. These fixture keys do
not establish external identity or real participant consent. The checkpoint
detects truncation relative to the committed scenario input; it is not an
external trust anchor.
A strict suite-runner check requires
the positive workflow, conclusive rejected challenge/forfeit, and inconclusive
held-bond workflows to pass; the restricted-capital control must halt on its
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

## Operator accountability and disposition

Withdrawal completion, operator availability, operator accountability and
disposition are evaluated independently. A successful owner self-service
fallback shows withdrawal liveness under the declared assumptions. It neither
establishes operator performance nor excuses operator failure. The six-event
`withdrawal-operator-timeout.edn` scenario is unchanged and still qualifies on
its own.

The `eas-08-operator-accountability` suite adds five scenarios, each with an
explicit `research-operator-disposition` action:

| Scenario | Accountability | Disposition |
|---|---|---|
| `withdrawal-operator-performs-within-deadline.edn` | fulfilled | none |
| `withdrawal-operator-timeout-disposition.edn` (the six-event scenario extended) | breach-established | record-only |
| `withdrawal-operator-exception-excused.edn` | excused | none |
| `withdrawal-operator-insufficient-evidence.edn` | undetermined | pending |
| `withdrawal-operator-fallback-fails.edn` | breach-established | record-only |

Each scenario requires `:operator-determination-bound` and
`:operator-disposition-consistent`. Those are reported as checked only once a
determination exists, so a run that never determined accountability cannot
qualify. The disposition has no economic effect. See
`docs/specs/EAS_08_OPERATOR_ACCOUNTABILITY_V1.md`.
