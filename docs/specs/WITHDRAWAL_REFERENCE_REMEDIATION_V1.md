# Withdrawal Reference Remediation V1 (status record)

Status: in progress. Not qualified. Remediation is committed as `zzmptqok`, on top of
`integration-dev` at `891aa68a`. The admission gate design (step 1) is in the
section of that name below. Probe scripts are in
`evidence/withdrawal-remediation-v1/probe-e3-reference*.clj`. Run them from the repo
root with `clojure -M:test -i docs/specs/evidence/withdrawal-remediation-v1/probe-e3-reference-replay.clj`.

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

### Still unimplemented

Reclassified by the admission gate design below. The first, second, fourth and fifth
items are a regression (lost code), not missing capability. Only operator disposition
has no prior implementation.

- Responsibility consent record lifecycle (`:status :accepted`, `:history/sequence`,
  `:decision/root`). Previously implemented, then lost (see design below).
- Successor relationship records (3 records, supersession chain, `valid-until 900`).
  Previously implemented, then lost.
- Operator disposition (see above). No prior implementation found.
- Admission gates over consent, independence and interaction activity. Previously
  implemented, then lost.
- Inconclusive (held) adjudication. Previously implemented, then lost.

## Admission gate design (step 1)

### Finding: the gap is a regression, not a missing design

The consent, independence and interaction gates, held adjudication, relationship
records and `:workflow/input-root` were implemented, then lost in a rebase.

- Introduced in `tztzkkwy`/`230c4178` ("Complete generic simulation and EAS-08
  workflows", 12-10) and carried in `e3fa0c55` (bookmark `agent-c-3`). The file was
  659 lines. Both commits are ancestors of `integration-dev`.
- Lost in `rxtkzsox`/`9061656b` ("feat(research): complete accountable withdrawal
  workflow"). It was authored 12-06 and rebased on 12-11 onto `3b3e7258`, which had
  the 659-line file. The rebase replaced `research/challenge_reference.clj` with the
  author's 356-line copy (905 lines of churn). Later commits (`7bfe00df` higher bond,
  `c58a32a7` no-bond, `de800df1` EAS-11 variants) built on the reduced file. This is
  the 405-line `integration-dev` version.
- Scope: this file was clobbered outright. The same commit also changed
  `ratification/build-policy` (deliberately, with a comment). It now omits
  `:policy/require-independent?`, `:policy/require-validation?` and
  `:policy/validation-policy-root` unless the caller passes them ("legacy root"
  encoding). The EAS-08 consent fixtures were signed when they were always included.
  The policy root is part of the target root, and the consent is bound to the target
  root. So every valid consent now fails with `:verification-binding-mismatch`: the
  verifier reports `:verified? false`, which changes the verification root. See
  decision 9. The other files in `9061656b` grew, consistent with additive changes.
- The tests, scenarios and EAS-08 README still describe the original behaviour. That
  is why the negative controls now fail.
- `agent-c-2` change `yquvotvu`/`48e45a2a` ("reconcile staged and no-bond challenge
  paths", never integrated) restores most of it on top of `de800df1`. It makes consent
  optional (`(when consent ...)`), so a missing consent is admitted. Do not take it
  wholesale.

Check: `jj file show -r <rev> framework/src/resolver_sim/research/challenge_reference.clj | grep -c responsibility-consent`
gives 10 at `3b3e7258`/`e3fa0c55`, 0 at `9061656b` and every later integration
revision, and 7 at `48e45a2a`.

Decision: restore the `e3fa0c55` semantics into the current file. Do not redesign
them. This settles "don't invent their semantics" for consent lifecycle, relationship
records and held adjudication. Their semantics are recovered.

### Gates, by stage

Each gate uses existing validators. The reason column is the stable `:error` code the
reference raises. Every negative control must be asserted against that code, not
just against rejection.

| stage (adapter action) | gate | validator | failure | reason code |
|---|---|---|---|---|
| admit | adjudicator responsibility consent present | (shape) | throw | `:responsibility-consent-required` |
| admit | consent policy pinned (root, validation root, domain, purpose, schema, scope, reviewer) and responsibility bound to this target's root, role `:reviewer`, principal, validity window at `:as-of` | `subject-decisions/reconstruct-at` with checkpoint, `interactions/accepted-responsibility?` | throw | `:responsibility-consent-invalid` (a truncated history raises `:checkpoint-mismatch` from `reconstruct-at` first) |
| admit | relationship specs well formed, supersession index valid | `interactions/build-relationship` | throw | `:invalid-independence-relationship-specifications`, `:invalid-relationship-supersession` |
| admit | bond posted | `bond/post-challenge` | stage `:bond-rejected` | adapter `:research-challenge-admission-failed` |
| adjudicate | inputs unchanged since admission | `:workflow/input-root` equality (adapter `same-challenge?`) | stage result | `:research-challenge-adjudication-invalid` |
| adjudicate | adjudicator independent of author and challenger, from relationship records, admitted assessment and `as-of` | `interactions/independence-result` through `ratification/validate-challenge-disposition` | `:adjudication/valid? false` | `:research-challenge-adjudication-invalid` |
| adjudicate | interaction records bound to the target's activity root | `ratification` interaction-record validation | to be confirmed in step 2 | `:research-transition-rejected` (pinned) |
| adjudicate | successor ratified under organisation quotas, from the vote plan | `ratification/reconstruct-ratification` / `validate-ratification` | `:adjudication/valid? false` | `:research-challenge-adjudication-invalid` |
| settle | lifecycle closes (bond disposition, balances, reserve) | existing checks | throw | "did not close" |

Changes from `e3fa0c55`, each a deliberate decision:

1. Consent is checked at admission, not at the start of the run. In `e3fa0c55` it ran
   before the prior-ratified stage, so `research-ratification-confirm` (Model B) also
   needed adjudicator consent. Prior ratification does not depend on the adjudicator,
   so the gate belongs at admission. No current control distinguishes the two.
2. Staged execution, not projection. The current `stage-view` runs the whole
   workflow and then projects it. A defect at a later stage therefore fails an
   earlier one. Example: the quota-deficient successor makes the full run throw "did
   not close", so admission at seq 9 rejects instead of admitting. That fails the
   control for the wrong reason. Stages must run in order and return at
   `:stop-after`. Use early return or stage functions, not the `e3fa0c55`
   exception-for-control-flow (`stop-at-stage!`). Keep the `stage-view` guarantee
   that an admission record carries no adjudication data, by construction.
3. Adjudicate must not throw on a legitimate invalid adjudication. It returns
   `:adjudication/valid? false` with the successor ratification, so the adapter
   reports `:research-challenge-adjudication-invalid` and the `:extra` diagnostics the
   quota control pins. Only settle may throw "did not close".
4. Adjudication validity covers the successor. For a successful challenge,
   `:adjudication/valid?` means the disposition is valid and the successor is
   `:ratified-with-dissent` and valid. Disposition validity alone admits a
   quota-deficient successor.
5. Reasons are carried through the adapter. Gate failures are thrown as `ex-info`
   with `:error`. The adapter catch-all keeps the pinned `:research-transition-rejected`
   (tests and sealed packages depend on it), but adds `(:error (ex-data e))` as
   `:extra :reason`. Tests assert that reason. This is the fix for controls that
   reject for the wrong reason.
6. `:workflow/input-root` commits every reference input, as in `e3fa0c55`, including
   adjudication inputs (oracle, adjudication, vote plan). This is what makes
   `challenge-stage-rejects-changed-adjudication-inputs` reject. It also means
   admission pins adjudication-time inputs, which is acceptable for a reference
   replay but is not a model of a live adjudicator.
7. Preserved from the current file (`de800df1` and `zzmptqok`): `bond-amount`,
   no-bond path, `require-independent?`, `pending-challenge-policy`, Model A/B
   (`challenge-after-ratification?`; `e3fa0c55` used `:prior-ratified?` and
   `:prior-ratification`, and the adapter passes both), organisation quotas, flat
   accounting keys, and one fixed signing time. The current `fixture-signed-at`
   replaces the `e3fa0c55` `signed-at` default. Changing it changes decision roots,
   so pick one and regenerate nothing else.
8. The hard-coded `independence-check` (always `:admitted :independent`) is removed.
   It is the independence half of the current gap.
9. The reference passes `:require-independent?`, `:require-validation? false` and
   `:validation-policy-root nil` explicitly to `ratification/build-policy`. That
   reproduces the policy root the consent fixtures were signed under. Do not change
   the `build-policy` default, since other fixtures depend on the legacy encoding.
   Do not regenerate the consent fixtures either, since that would hide the
   compatibility break instead of pinning it. Add a test that the reference policy
   root equals the fixture's bound value.
10. Stage order follows the expected errors. In `e3fa0c55`, the Model A prior round
   (which contains the interaction records) was reconstructed before the admitted
   stop. A stale interaction root therefore also rejected at admit (seq 3). The
   control expects only seq 4. In the staged design, admission needs only target,
   challenge, consent, relationship specs and bond. The challenged-round
   reconstruction happens at adjudication.

Known limits, unchanged from `e3fa0c55` and recorded rather than fixed: the
adjudicator is fixed to `principal/d`, and the responsibility policy root and
validation root are pinned constants. These are reference fixtures, not a general
consent model.

### Expected rejection per control (acceptance for step 2)

| control | seq, action | adapter error | reference reason | probe result |
|---|---|---|---|---|
| missing-consent | 7 admit | `:research-transition-rejected` | `:responsibility-consent-required` | confirmed |
| wrong-consent | 7 admit | `:research-transition-rejected` | `:invalid-or-unauthorized-signature` | confirmed |
| truncated-consent-history | 7 admit | `:research-transition-rejected` | `:checkpoint-mismatch` | confirmed |
| stale-interaction | 4 adjudicate | `:research-transition-rejected` | "Research ratification inputs failed verification" (no `:error` code; step 2 adds one) | right reason, but also rejects at seq 3 (decision 10) |
| unknown-independence | 4 adjudicate | `:research-challenge-adjudication-invalid` | adjudicator independence `:independence-unknown` | confirmed |
| quota-deficient | 10 adjudicate | `:research-challenge-adjudication-invalid` | `:organisation/b {:required 1 :approved 0}`, `:contested-unresolved` | matches at seq 10, but seq 8 also rejects (Model B, below) |
| changed adjudication inputs | 10 adjudicate | `:research-challenge-adjudication-invalid` | input root mismatch | not probed |

Probe (2026-12-18, not committed code). The adapter in the working copy was replayed
with `challenge/execute-reference` redefined to the `e3fa0c55` file, loaded under
another namespace, with decision 9 applied. Without decision 9, every valid consent
failed with `:verification-binding-mismatch`, and only the three consent controls
passed. With it:

- forfeit, held, unknown-independence and the three consent controls pass for their
  intended reasons.
- Remaining failures are reconciliation items, not gate defects:
  - `research-ratification-confirm` at seq 8 rejects with
    `:research-prior-ratification-invalid` in challenge-run and quota-deficient. This
    is the Model B / `:invariants` nesting issue that `zzmptqok` fixed. The restore
    must keep that fix.
  - stale-interaction also rejects at seq 3 (decision 10).

The consent fixtures' activity roots differ per scenario. That is correct: each is
bound to its own scenario's target root under the pinned policy encoding.

### Order of work for step 2

1. Port `relationship-records`, `independence-check` (with relationships,
   assessment, as-of), `verify-responsibility-consent`, the vote plan, the
   `:workflow/input-root` and the held/inconclusive path from `e3fa0c55` into the
   current file.
2. Pin the policy encoding (decision 9) first. The probe shows nothing else can be
   checked until consent verifies.
3. Convert to staged execution with the stage order of decision 10, and fix
   adjudication validity (decisions 3 and 4). Keep the `zzmptqok` Model B fix.
4. Add `:reason` to the adapter catch-all (decision 5). Give the ratification
   input-verification throw an `:error` code.
5. Strengthen the negative-control assertions to the reason column above.
6. Run the research-withdrawal tests, the 68-namespace regression comparison and
   `bb validate`.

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

## Step 2 outcome: admission gates restored

Implemented in `challenge_reference.clj` per the design above. Differences and
additions found during implementation:

- **Default organisation quotas and mapping removed.** They were added by
  `zzmptqok` but are absent from the baseline and the recovered e3 reference.
  Quotas commit into the policy root, hence the target root, so a default
  changes the bound root of every fixture that omits quotas and breaks its
  consent. Quotas apply only when a scenario declares them.
- **Accounting shape.** The reference emits the nested shape pinned by
  `research_strategy_replay_test` plus `:bond/held-amount`.
  `challenge/flat-accounting` projects the flat shape pinned by the EAS-08
  tests; the adapter's `research-challenge-settle` applies it.
- **Reason codes.** The adapter keeps the pinned `:research-transition-rejected`
  error and now carries `:extra :reason`. Ratification input failure has code
  `:ratification-inputs-invalid`. Tests assert the reason per negative control:
  missing `:responsibility-consent-required`, wrong
  `:invalid-or-unauthorized-signature`, truncated `:checkpoint-mismatch`, stale
  `:ratification-inputs-invalid`.
- **EAS-11 consents re-signed.** All five EAS-11 scenarios carried consents
  copied from EAS-09, bound to another scenario's target root, so the restored
  gate rejected them. `scripts/research/resign_eas11_consents.clj` binds each
  to its own target root and signs it with the fixture reviewer key. Only the
  `:responsibility-consent` value changes. Outcomes match the baseline.
- **Pin.** `reference-policy-root-matches-the-root-fixtures-are-bound-to`
  guards the policy encoding (decision 9).

Verification: every EAS-08 positive path and negative control rejects (or
completes) for its intended reason; EAS-09 and EAS-11 outcomes equal baseline;
`research_withdrawal_test` failures drop from 59 to 22. The remaining 22
failures plus 9 errors are the `ordinary-scenario-command-*` tests, which fail
identically at baseline because `resolver-sim.io.scenario-runner` is missing.
`bb lint`: 0 errors, 156 warnings (baseline).
