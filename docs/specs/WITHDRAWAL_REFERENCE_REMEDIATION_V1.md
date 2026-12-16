# Withdrawal Reference Remediation V1 (status record)

Status: in progress. Not qualified. Changes are uncommitted in the jj working copy
on top of `integration-dev` at `891aa68a`.

## Direction decision: the canonical command runner is NOT restored into core

`resolver-sim.io.scenario-runner` is absent from `integration-dev`. A restore was
tried and works mechanically, but it re-adds roughly 1,480 lines to core that reach
into Sew (`requiring-resolve` of Sew replay, scenarios and narrative) and into the
evidence and forensic namespaces. That contradicts the extraction direction
(GS-00 section 10), so it is kept out of core.

- The restore lives in its own jj change `pzyzkwrz` ("WIP(runner-restore)"), a
  sibling of the working stack, not an ancestor. Drop or reapply it with `jj`.
- Provenance of that change: copied from
  `agent-d/prf-pro133/src/resolver_sim/io/scenario_runner.clj`, sha256
  `f3a82fbab783086970de87eca650b643b97be3a2e893a296fa6db3bf3f884c44`
  (byte-identical to `coprocessor-linkage`). It also holds a narrowed
  `definitions/runner_execution_registry.clj` (`:execution/replay` and
  `:evidence/commitment-root` only, adapted from the sew-runner registration).
- With it applied, `run-argv` on EAS-08 completes with status `:completed` and a
  semantic outcome of `:fail`. Without it the ordinary-command tests error with
  `FileNotFoundException`, as on baseline.

## Consequence for verification

The withdrawal reference is verified through `scenario.runner/run-collection` and
`contract-model.replay`, the normal scenario entry points that do not need the
command surface. Tests named `ordinary-scenario-command-*` exercise the command
surface and stay failing until the runner has an owner outside core. They are
classified as blocked by the extraction decision, not as reference defects.

Open decision for the extraction owner: the call sites of the missing namespace
(`commands/scenario_orchestration`, `commands/invariants`, `commands/suite_list`,
`validation/scenario_registry`, `minimal_runner`) either move to the extension or
are removed.

## Challenge temporal model (R01, partial)

- `execute-reference` accepts `challenge-after-ratification?`. The EAS-08 adapter
  passes it from `:research/challenge-after-ratification?`.
- Model B (challenge after ratification): the prior round contains only
  researchers a and b. Prior status is `:ratified`. The challenge enters through the
  successor only.
- Model A (challenge before ratification): unchanged. The prior round includes
  researcher c's challenge, with status `:contested-unresolved` or
  `:ratified-with-dissent` depending on policy.
- Seq 8 root cause: the adapter read `:prior-ratification-valid?` at the top level.
  The reference nests it under `:invariants`.

## Still open

- EAS-08 seq 9 onward: the adapter expects staged results (`:workflow/stage` at
  admit, adjudicate and settle). `challenge_reference.clj` ignores `:stop-after` and
  returns one complete workflow.
- Operator accountability (R03) is not implemented.
- Baseline versus working reconciliation (R04) is not complete.

## Stage projection (EAS-08 seq 9-12), status

- `challenge_reference/execute-reference` now honours `:stop-after` through a
  `stage-view` projection. Views expose only artifacts available at each boundary:
  `:prior-ratified`, `:admitted` (no disposition, no successor), `:adjudicated`
  (adds disposition, successor and `:adjudication/valid?`), and the complete
  workflow for `:settled`. Admission carries no adjudication data (checked at seq 9).
- `:adjudication/valid?` is computed by `ratification/validate-challenge-disposition`
  against the independence checks of the round that produced the disposition.
- Settle copies the accounting-review root and responsibility consent from the world.
- Result: all 13 events complete with `:pass`, invariant status `:passed` on every
  step, bond refunded on a valid challenge.
- Caveat: the research adapter declares no named invariants (`checked-ids` is
  empty), so `:passed` is an aggregate. Strict qualification is not blocked only
  because the scenario requires no named invariants. Declaring the research
  invariants is open work.
- Remaining EAS-08 assertions: successor organisation approval counts, responsibility
  consent shape (`:status`, `:history/sequence`, `:decision/root`), relationship
  records (the reference does not yet emit them), the accounting shape
  (`:challenger/opening` and similar keys), and replay equivalence on
  `semantic-result`. Replay traces are identical across two runs. The final worlds
  differ in hashed roots keyed by run id. Equivalence should compare the semantic
  result, which is an inference to verify.

## Round status (current)

Baseline: `integration-dev` 891aa68a. Working: jj change `ykzutlny` (uncommitted, on
891aa68a). Runner restore remains in separate change `pzyzkwrz`, not in the working
copy. Logs: `docs/specs/evidence/withdrawal-remediation-v1/{baseline,working}-research-withdrawal.log`.

Same command for both: `clojure -M:test -e "(run-tests 'resolver-sim.protocols.research-withdrawal-test)"`.

| | tests | assertions | failures | errors |
|---|---|---|---|---|
| baseline | 13 | 169 | 59 | 9 |
| working | 14 | 175 | 60 | 9 |

The working copy adds one test (`withdrawal-completion-does-not-discharge-operator-obligation`, passing, 6 assertions). The 9 errors are `ordinary-scenario-command-*` tests that need the runner, which is absent from the working copy by design.

Assertion-level comparison (set difference of failing `expected:` expressions, keyed by test name):
Assertions are independent, so an expression failing in working but not in baseline had passed in baseline.
- Resolved (baseline-only): 19, mostly `complete-withdrawal-and-challenge-replay` (18 to 5).
- Newly failing (working-only): 20. These are regressions, and are classified below.

### Regressions (20 newly failing assertions)

Root cause: the baseline's negative controls were rejecting for the wrong reason.
In baseline, `research-challenge-admit` always failed (`:workflow/stage` was absent
from the full result), so every challenge scenario rejected at seq 3–7 regardless of its
intended defect. The stage fix made admission succeed. The intended checks then did not
fire, because the reference never reads its inputs:

- `challenge_reference/execute-full` destructures neither `responsibility-consent`,
  `independence-assessment`, `independence-as-of`, `initial-interaction-activity-root`
  nor `independence-relationship-specs`. The adapter passes all of them (checked by grep:
  zero occurrences in `challenge_reference.clj`).
- `admission` (line 206) is hard-coded to `:admitted`.

Current rejection behaviour per registered scenario (working):

| scenario | expected rejection | working |
|---|---|---|
| withdrawal-missing-consent (`responsibility-consent nil`) | admit, seq 7 | none, outcome :fail |
| withdrawal-wrong-consent | admit, seq 7 | none, outcome :fail |
| withdrawal-truncated-consent-history | admit, seq 7 | none, outcome :fail |
| withdrawal-stale-interaction | seq 3–4 | none, outcome :fail |
| withdrawal-unknown-independence | seq 3–4 | none, outcome :fail |
| withdrawal-quota-deficient-ratification | seq 10 adjudicate | none, outcome :fail |
| withdrawal-challenge-run (valid) | none | passes |

Working is fail-closed at the suite level, since strict expected-error checking reports
the missing rejections. However, the application currently admits a challenge with no
responsibility consent. That is a real admission gap, not a test artifact.

Not fixed in this round. Closing it means implementing admission gates over consent,
independence and interaction activity, using the existing validators
(`interactions`, `coalitions/independence-assessment`, `ratification`). That is a design
change to the reference, so I have not made it. The gap is also visible in
`challenge-stage-rejects-changed-adjudication-inputs`, where changed adjudication inputs
are not rejected at seq 10.

### Fixed in this round

- Determinism: `build-signed-decision-v2` defaults `signed-at` to `Instant/now`, which
  is hashed into decision roots. The reference now pins `fixture-signed-at`. Two calls
  with identical inputs were previously unequal. Replay equivalence now holds on
  `semantic-result`.
- Organisation quotas: the scenario's quotas and principal mapping are now passed into
  the reference policy. Successor artifacts carry approval counts (a 1/1, b 1/1).
- Accounting shape: the reference emits the flat `challenger/*`, `reserve/closing` and
  `bond/held` keys the tests pin. `bond/held` is 0 by construction, since held capital
  is not modelled.
- Operator accountability (R03): `withdrawal-completion-does-not-discharge-operator-obligation`
  passes. Owners are paid (35, 21, 14). Liveness is recorded as valid. The operator
  remains `:unavailable` with deadline 1010 after completion. There is no
  `:research/operator-disposition`. No existing disposition mechanism is bound to
  withdrawal operators (bond settlement and slashing are bound to challenges and staking).
  The accountability position is therefore recorded as outstanding, with no penalty.

### Still unimplemented (classified as missing capability, not defects)

- Responsibility consent record lifecycle (`:status :accepted`, `:history/sequence`,
  `:decision/root`). No such mechanism exists in `src`.
- Successor relationship records (3 records, supersession chain, `valid-until 900`). The
  builder exists in `research/interactions.clj` (`build-relationship`), but the reference
  does not emit the relationship semantics the test expects.
- Operator disposition (see above).
- Admission gates over consent, independence and interaction activity (see regressions).
- Inconclusive (held) adjudication, which the `withdrawal-challenge-held` expectations need.

## Pre-simple-simulation checks (status)

1. Shared-core regression comparison. 68 test namespaces that reference changed code,
   run against `integration-dev` 891aa68a and the working copy. Logs:
   `docs/specs/evidence/withdrawal-remediation-v1/{baseline,working}-regress.txt`.
   - Found and fixed: `research-strategy-replay-test` regressed (24 to 23 passing).
     Cause: my accounting-shape change; that test pins the nested shape. Reverted.
   - Remaining differences: new passing tests (idempotency, dummy, appeal-bond,
     qualification) and `research-withdrawal-test`, whose 20 newly failing assertions
     are the admission-gap negative controls documented above.
   - Load errors: 7 namespaces fail identically on baseline (pre-existing syntax errors).
2. Adapter-declared invariant identities (GS-00A). Added optional protocol
   `InvariantCatalog` (`invariant-ids`) in `protocols/protocol.clj`. The run threads the
   declared ids into `:invariant-status :declared-ids`. A declared id with no evidence is
   `:not-evaluated`. An undeclared id is `:unknown`. Neither qualifies. Tests:
   `scenario/invariant_declaration_test.clj` (5 tests, passing). No production adapter
   implements the capability yet; the research adapter still reports `checked-ids` only.
3. Project validation. `bb lint`: 0 errors, 156 warnings. None are in lines I changed.
   `bb validate` fails at `test:notebooks` with 9 of 56 notebooks failing. The baseline
   fails the identical 9 notebooks, so this predates the work.
4. Working-copy hygiene. `AGENTS.md` in the working copy is the "Engineering Mandates"
   version. `integration-dev` has the "Documentation maintenance" version. Not reverted,
   since it matches the project rules provided. Committing requires choosing one.
   The runner restore stays parked in `pzyzkwrz`.
