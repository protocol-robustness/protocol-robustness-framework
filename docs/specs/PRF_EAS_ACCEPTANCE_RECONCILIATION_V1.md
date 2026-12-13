# EAS implementation and SIM-R acceptance reconciliation

This note records what the current source exercises, what remains unproven,
and where the existing implementation is reused. It is an engineering status
record, not a qualification claim. Test results below are local fixtures and
do not establish operator identity, real researcher independence, real funds,
or deployment behavior.

## SIM-R acceptance criteria in scope

| Requirement | Implementation evidence | Status and remaining gap |
|---|---|---|
| SIM-R01 — fail-closed scenario and theory qualification | `scenario.runner/run-collection` now defaults to strict qualification. Explicit `:ok? true`, expected halt reasons, and conclusive theory results are required; fixture halt reasons survive entry construction. Unknown/not-checked and required not-evaluated states fail. | Tests exercise default strict behavior, explicit exploratory opt-out, missing required checks, absent `:ok?`, unknown status, inconclusive theory, mismatched halt, and the EAS-08 negative control. Explicitly disabled strictness remains exploratory only. No general assurance gate is duplicated. |
| SIM-R02 — remove Sew-specific assumptions from generic simulation seams | Generic scenario reporting derives only framework-neutral protocol/purpose attributes; the non-Sew `research-v1` adapter uses generic replay and suite qualification. The resolver-fee/bond/slashing PTE search and kernel-validation bridge are scoped under `resolver-sim.sew.*`; Phase Z scenarios live in `resolver-sim.sew.phase-z-scenarios` and receive an explicit adapter. Suite resolution, benchmark identity/worker lanes, generic child execution, stateful session creation, trace minimization, generator/equilibrium helpers, and the subgame counterfactual workbench require explicit protocol declarations. Generic scenario generation also requires explicit agent rosters and protocol parameters. Stateful generation now resolves optional action and profile providers through the selected adapter's extension namespace and otherwise uses the existing `SimulationAdapter/available-actions` contract; generic generation contains no protocol-ID or Sew action-name branches. Generic fallback time progression is explicit; deadline-boundary semantics require a provider implementation. The invariant command, generic core CLI, Cartesi handler, game-theory suite runner, and fixture-suite scripts now require or pass an explicit adapter selection. The generic registry has no selected default; `default-protocol-id` remains only as a compatibility symbol with value nil for the pinned optional runner's source compatibility. The deterministic test names `sew-v1` explicitly. Generator payoff reporting no longer interprets Sew metric names or substitutes zero for absent strategic values; convergence no longer infers attack success from a Sew-specific metric. The generic benchmark runner resolves replay, native invariant checks, and worker-safety declarations through existing protocol capabilities; unknown adapters default to exclusive execution, and the runner contains no protocol-ID branches. `trace_compare.py --scenario-a/--scenario-b` invokes the normal CLI and projects persisted artifacts rather than calling Sew replay directly. | Sew-shaped fields no longer leak into generic projections or the PTE module's public namespace, and unknown/malformed suite or execution protocol mappings fail explicitly. The existing `AnalysisModule/io-projection` contract now defines an adapter-owned `:strategic-payoff-view`; generic strategic totals remain unavailable for adapters that do not supply that valid projection. The runner preserves missing and incompatible projections instead of interpreting protocol metric names. The generic `run-scenario` shell resides in the optional `prf-sew-runner` extension: framework-only CLI fails closed when its namespace is absent, while the supported source command works with `:with-sew`. Generic benchmark validation discovers pack registries from the canonical root registry, and evidence reproduction refuses bundles without their recorded manifest. Sew-wide regression parity was not rerun in this batch. The retained Yield shortfall/recovery cases now pass: Y04 records 5,800 deferred (half of the 10,000 custody budget fulfills principal and accrued 800 yield is deferred); Y05 applies the yield-only ratio while preserving principal, then reclaims the 400 deferred yield after liquidity restoration. |
| SIM-R04 — explicit evidence classification and bound execution scope | `sim.engine/make-result` still requires `:protocol-kernel-evidence` or `:analytic`; its tests reject omitted/invalid classes. The canonical benchmark manifest now requires that same explicit vocabulary, and `run-benchmark` rejects missing/invalid class. It copies the declaration into descriptor v4 (the class changes execution ID) and preserves it in execution summaries, run manifest, and report. A focused normal runner integration executes two dummy-protocol scenarios serially and in parallel and verifies the class in both persisted evidence projections and descriptors. Manifest-level `:benchmark/execution-protocol` can explicitly supply a protocol to legacy scenario inputs; conflicts with scenario-level protocol fail, and the resolved protocol is bound to descriptor v4. Descriptor hashing uses the existing committable-content projection for doubles/ratios in model inputs. Descriptors bind scenario content, model inputs, parameters, resolved flags, declared checks, protocol config/version, registry-resolved adapter revision, seed/repetition schedule, class, and execution profile. Research execution recording separately requires an explicit supported outcome classification for v1 and v2; it no longer defaults missing values to `:completed` (10 workflow tests, 34 assertions). | The two evidence classes remain explicit manifest declarations, not automatic proof that a scenario invoked the protocol kernel. The old `sim.engine/make-result` helper remains disconnected; canonical benchmark manifests and descriptors are now the authoritative class path. RCC verifier and adapter implementation roots now bind the current loose-source closure (implementation source roots, dependency descriptor, resolved dependency JARs) or packaged runner JAR bytes. This identifies the code used for current rederivation; it still does not prove that a submitted benchmark execution invoked that implementation, bind the protocol code used during the original run, or make historical source/JAR bytes downloadable. Protocol revisions without registered metadata remain `:unspecified`. Same-input cross-root verification, minimal-execution classification, and repeatable-failure versus successful qualification remain incomplete across direct, distributed, and packaged paths. |
| SIM-R08 — application-independent reference qualification | `protocols.research-withdrawal` implements existing `SimulationAdapter`; the registered EAS-08 suite strictly qualifies success, bounded operator-timeout self-service, conclusive-forfeit, inconclusive-held, expected rejection controls, an accounting-failure-to-ratification-gate control, quota-deficient successor ratification, the expected-failing restricted-capital control, and the scope-bound RCC-05 protected-order scenario. `scenario.runner/run-collection` replays them under strict qualification. Generic replay persists accepted and rejected transition evidence; rejected actions record inputs, error, and unchanged world. Rejected event evidence includes the protocol's existing `:extra` diagnostic in the committed calculation projection. Scenario inventory registers artifacts relative to the supplied run root. The ordinary extraction command resolves the selected adapter and persists its curated public projection from terminal transition evidence when the execution result omits a world snapshot. A canonical registered `prf-core/researcher-withdrawal-challenge-v1` manifest routes these workflows through `run-benchmark` and the existing `research-v1` execution protocol. | Normal single-scenario commands finalize and seal packages for the thirteen-event successful composition workflow, nine-event held challenge, six-event timeout/self-service workflow, ten-event accounting gate negative control, quota-deficient successor control, and stale-interaction expected rejection. The retained scope-bound RCC-05 archive documents 14 passed executions across 13 unique scenarios, including native terminal-state, order-conservation, protected-order-invariance, and baseline-order-sensitivity checks; its benchmark and scenario package verifiers are documented in the archive README. The research artifacts use prior symbolic implementation roots and are not verifiable under the current source-closure contract until regenerated. That retained package qualifies only the registered local suite; it is not production or full acceptance-matrix qualification. No qualification workflow was rerun for this update. Prior ratification confirmation, challenge admission, adjudication, accounting review, bond settlement, and bounded owner fallback are distinct replay events with committed states. |
| SIM-R09 — explicit baseline identity and comparison scope | `research-benchmark-model` accepts named/versioned descriptors; `outcome-manifest/validate-manifest-against-model` resolves the exact ID/version and verifies both model root and descriptor equality. `catalogue-baselines` discovers the descriptors embedded in a validated, content-addressed model in stable ID/version order; it rejects invalid model hashes and does not resolve aliases. Comparison now binds each run's fixed-variable roots to the roots pinned in the baseline descriptor, including rejecting a shared mutation across both runs. | Exact selection rejects `:latest`; focused coverage for independent sampling and controlled variation exists. The model API provides historical pin retention when old model artifacts are retained. The archived README now indexes the durable EAS-09/10/11 synthetic replay bundles, but these are not formal executed baseline manifests/catalogue entries. Exact candidate-root validation across every execution package remains incomplete. |
| SIM-R10 — comparison status, precision and missing values | `scripts/trace_compare.py`, `scenario compare`, and `compare-runs` expose execution status, comparability, observation equality/difference, and a distinct hypothesis verdict. Package comparison marks invalid packages unavailable/not-comparable/not-evaluated. In package research mode, verified runs are comparable only when verdict policy, evaluator implementation, and distribution provenance match; otherwise the result is `:incomparable-scope`, the observation is withheld, and the hypothesis is not evaluated. Comparable semantic pass/fail differences remain observations with no supplied hypothesis verdict. `scenario compare --json` carries the same status fields on successful, failed-execution, missing-replay, usage-error, and exception paths. compare-runs resolves the flat scenario/id package-index field into each normalized submission. Python trace comparison now requires explicit `complete: true` and a recognized completed status before traces or metrics are comparable; missing metadata is `unavailable`, explicit failure is `failed`, and incomplete markers are `incomplete`. Two independent normal-CLI EAS-08 runs completed 13 persisted events each and reproduced identical projected worlds; comparison reports comparable/observed-equal with hypothesis `not-provided`, while absent `available_ratio` remains metric-incomparable. Extraction no longer exports generic replay's Sew-oriented initialized zero counters as research metrics; missing values remain missing. | Python tests cover decimal deltas, large integers, missing versus zero, units, empty traces, failed and metadata-missing execution gating, and normal-CLI package projection (14 tests pass). Clojure tests cover research differences, regression divergence, incomplete traces, CLI mode declaration, package invalidity, and package comparability rejection for policy/evaluator/distribution mismatch (2 tests, 31 assertions). A retained invalid-bond fixture records an ordinary-CLI rejected transition and unchanged state, but its scenario outcome is pass; retained semantic-failure packages remain incomplete. Complete parity across every package comparison path also remains open. |

Replay-kernel coupling update (2026-12-14): Shared replay execution now requests optional accounting evidence through the existing `:replay/execution-node` adapter capability. Yield and legacy Sew register their accounting projection in protocol replay extensions; protocol-neutral replay no longer scans Yield action names or reads its state fields. Protocol-less flag resolution uses neutral metrics and no implicit Sew decision actions. This is source-level genericization only; SIM-R02 remains bounded by its existing stated extraction and parity gaps, and no regression suite was run for this update.

Latest focused verification after requiring explicit research execution
classification for v1 and v2 recording:

```text
clojure -M:test -e "(require 'resolver-sim.benchmark.research-workflow-test)(clojure.test/run-tests 'resolver-sim.benchmark.research-workflow-test)"
10 tests, 34 assertions, 0 failures, 0 errors
```

Normal-entrypoint EAS-08 verification (2026-12-10): `bin/prf run-scenario`
executed `withdrawal-challenge-run.edn` to a fresh run root and returned
`completed` / `pass` with twelve replay transitions. Accounting review is
transition 7 and challenge admission/adjudication follow at 8/9. A separate
normal `bin/prf run-scenario` package for the registered accounting-failure
control completes with ten transitions; its evidence shows the review rejected
at 7, admission succeeded at 8, and adjudication rejected at 9 with
`research-ratification-accounting-unqualified`, leaving the challenge admitted
and no ratification persisted. `bin/prf verify-scenario` passed this failure
package's 16 canonical-integrity checks. The positive package's verifier
passed the same 16 checks. The
`scripts/trace_compare.py --scenario-a ... --scenario-b ...` path independently
replayed the scenario twice through the normal CLI: both runs passed with
twelve events, comparable complete traces, and identical worlds; the
hypothesis verdict remained `not-provided`. Metrics remained incomparable
because `available_ratio` was absent. The persisted public projection
shows 35/21/14 payouts, 10 restricted units retained, a settled challenge, and
a valid EAS-06 composition root. The accounting review is recorded before
admission and adjudication; those transitions and settlement, invariant and
successor-ratification evidence are separately committed. After binding the
accounting-review root into the challenge workflow input and persisted stage
snapshots, a fresh ordinary CLI package again passed all 16 canonical-integrity
checks and its evidence bundle contains the stage root. After removing the
registry's Sew default (retaining only a nil compatibility symbol for the
pinned optional runner), the explicit `research-v1` scenario again completed
through `bin/prf run-scenario`; its package passed all 16 canonical-integrity
checks. These are local fixture runs in unsigned PRE-ASSURANCE
packages, not signer or production identity evidence. A fresh repeat after
adding explicit organisation quotas passed the same 16 canonical-integrity
checks; its persisted predecessor and successor ratifications each reconstruct
one approval from organisation/a and one from organisation/b. The focused
withdrawal namespace passed 12 tests and 234 assertions, and `bb check:defs`
passed with 945 namespaces / 12,510 golden definitions.

## Verification record

Fresh current-tree verification on 2026-12-11 used the ordinary `bin/prf`
entry points. Two independent runs of the successful EAS-08 workflow completed
all thirteen transitions; `verify-scenario` accepted the first package at
PRE-ASSURANCE with 16/16 canonical-integrity checks. Running
`scripts/trace_compare.py --scenario-a ... --scenario-b ...` performed two
additional normal CLI replays, reported completed execution and identical
worlds across thirteen persisted events, kept missing metrics incomparable,
and left the hypothesis verdict `not-provided`.

The registered quota-deficiency control also ran through `bin/prf
run-scenario`, passed its expected-failure qualification across eleven events,
and passed package verification at 16/16. Its persisted seq 10 adjudication
record contains `research-challenge-adjudication-invalid`, the reconstructed
successor counts (`organisation/a` 1/1, `organisation/b` 0/1), unresolved
candidate status, and equal before/after world hashes. This exercises the
quota guard, generic rejected-action evidence, and package path together.

The focused Clojure run after removing the EAS-09 direct-outcome helper:

```text
clojure -M:with-sew:test -e '(require (quote resolver-sim.research.interactions-test) (quote resolver-sim.research.ratification-test) (quote resolver-sim.research.appeal-bond-test) (quote resolver-sim.research.strategies-test) (quote resolver-sim.research.coalitions-epochs-test) (quote resolver-sim.research.incentive-report-test) (quote resolver-sim.protocols.research-withdrawal-test) (quote resolver-sim.scenario.strict-qualification-test) (quote resolver-sim.sim.engine-test) (quote resolver-sim.commands.scenario-compare-semantics-test) (quote resolver-sim.run.comparison-test) (quote resolver-sim.benchmark.research-benchmark-model-test) (quote resolver-sim.benchmark.outcome-manifest-test)) (clojure.test/run-tests (quote resolver-sim.research.interactions-test) (quote resolver-sim.research.ratification-test) (quote resolver-sim.research.appeal-bond-test) (quote resolver-sim.research.strategies-test) (quote resolver-sim.research.coalitions-epochs-test) (quote resolver-sim.research.incentive-report-test) (quote resolver-sim.protocols.research-withdrawal-test) (quote resolver-sim.scenario.strict-qualification-test) (quote resolver-sim.sim.engine-test) (quote resolver-sim.commands.scenario-compare-semantics-test) (quote resolver-sim.run.comparison-test) (quote resolver-sim.benchmark.research-benchmark-model-test) (quote resolver-sim.benchmark.outcome-manifest-test))'
119 tests, 399 assertions, 0 failures, 0 errors
```

The namespaces were interactions, ratification, appeal-bond, strategies,
coalitions/epochs, incentive report, withdrawal replay, strict qualification,
simulation engine, scenario comparison semantics, research benchmark model,
and outcome manifest. The Python trace comparator was run from `scripts/`:

The EAS-04 forensic fixture tests were rerun after separating semantic JSON
equality from serialized-byte identity in recovery assessment:

```text
3 tests, 46 assertions, 0 failures, 0 errors
```

The retained source-evidence bundle remains unchanged. The assessment records
the equality and Foundry finalization observations separately and keeps the
unspecified comparison and execution scopes unresolved.

The ordinary EAS-08 package test was rerun after adding the accounting review
root explicitly to the admitted and adjudicated challenge snapshots. It now
asserts that all three persisted challenge stages carry the same review root;
the normal `scenario/run-argv` package test passed. The independent replay
namespace test also passed with the revised semantic-versus-byte recovery
equality fields.

After aligning the withdrawal tests with the explicit semantic replay-equality
field and persisting the review root on all challenge stages, the full focused
withdrawal namespace passed:

```text
12 tests, 241 assertions, 0 failures, 0 errors
```

```text
python3 -m unittest test_trace_compare.py
14 tests, OK
```

The command registry validation namespace passed with the supported
`:with-sew:test` source classpath: 9 tests, 105 assertions, zero failures or
errors. Its fixed availability matrix and checked-in CLI documentation now
match the current 134-command registry.

The Python scenario-comparison integration was also run against the EAS-08
reference twice through `resolver-sim.cli.main run-scenario` with distinct
run roots. Both normal commands finalized packages with twelve transition
records; comparison reported completed execution, comparable/equal traces,
and no hypothesis verdict. The nullable `available_ratio` remained explicitly
incomparable. A valid-vs-missing-scenario run reported failed execution,
not-comparable traces, and unavailable metric deltas. The CLI helper still
requires the optional `:with-sew` runner
dependency because `resolver-sim.io.scenario-runner` has not yet moved into the
framework-only source closure.

A fresh normal-CLI reproduction on 2026-12-10 produced distinct baseline and
candidate roots, each with twelve completed transitions. `verify-scenario`
accepted both packages at PRE-ASSURANCE with 16/16 canonical-integrity checks.
`trace_compare.py` reported completed execution, complete comparable traces,
identical worlds, absent metrics as incomparable, and hypothesis verdict
`not-provided`.

An earlier focused cross-cut run covered the withdrawal and challenge workflows, strict
qualification defaults, baseline/model binding, and comparison semantics,
including the stale-interaction normal-command package test:

```text
4 test namespaces, 60 tests, 205 assertions, 0 failures, 0 errors
```

The namespaces are withdrawal replay, strict qualification, outcome manifest,
and run comparison. The registered EAS-08 suite includes stale
interaction and unknown-independence rejections. Ordinary `scenario/run-argv`
integration tests verify completed packages for both expected-rejection cases,
with five committed transition evidence files each, including the accounting
review and the rejected action's state-preserving record. Normal
`scenario/run-argv`
tests execute both the successful twelve-event withdrawal/challenge/accounting/composition
run and the nine-event inconclusive held-bond run. They verify persisted
transition snapshots, finalization and package registration. The ordinary
`scenario/run-argv` integration checks also seal the stale-interaction and
unknown-independence expected-rejection packages. The held run's
saved state records unresolved ratification, held bond, reconciled accounting,
and passing invariants. Independent replay reproduces the exact composition
root. The ordinary command's `world-final.json` now derives a curated public
research projection from terminal transition evidence. The broader EAS matrix and
structured multi-scenario package publication are not qualified by these runs.
After adding this projection and suppressing generic replay's initialized
counters for research runs, the extraction parity namespace passed 8 tests /
29 assertions, and the complete withdrawal namespace passed 10 tests /
203 assertions. The direct ordinary-command package test passed 41 assertions,
including persisted payouts, ratification, invariants, accounting review,
redaction, and absent research metrics.
The WD-13 timeout/self-service scenario also passed strict suite qualification
and the ordinary `run-scenario` package path: six persisted transitions,
complete 35/21/14 payouts, unchanged 10-unit restricted balance, and a passing
bounded-liveness assessment. Generic-runner negative cases reject a different
actor (even with the legacy authorization flag set) and a request outside the
declared delay bound. The WD case matrix now records WD-13 as bounded-modelled
and WD-15 as composed by EAS-06; general/production operator liveness remains
unsupported.
Final strict-suite, wrong-actor/expired-bound, WD coverage, and ordinary CLI
package checks passed together: 4 targeted tests, 80 assertions, no failures.
After removing the generic Sew protocol fallback from suite resolution, the
withdrawal integration namespace passed after wiring relationship evidence:
8 tests, 109 assertions, no failures/errors after relationship records and
unknown-independence coverage were added to the normal workflow. It checks that
each persisted challenge stage
carries the same input root, records the correct ratification and bond state,
retains the verified-to-declared supersession pair and its eligibility basis,
and rejects adjudication when its inputs change. A registry
scan confirmed all 19 registered scenario/pack suites declare protocol IDs.
The scenario comparison status namespace was also rerun after unifying its
early-return semantics: 3 tests, 16 assertions, no failures/errors.
The benchmark runner test for output packaging and execution identity passes
when isolated, including the missing-protocol rejection from both descriptor
construction and the normal execution-plan builder. Running the whole runner
namespace from the repository root is not a valid fixture configuration here:
it reports 6 missing `evaluation/benchmarks/packs/sew/...` fixture errors (103
assertions pass), because that namespace expects a different working directory.
The researcher interaction namespace passes after adding superseded/expired
relationship handling, retained-history checks, and signed responsibility
acceptance reconstruction: 6 tests, 21 assertions, zero failures or errors. The positive twelve-event EAS-08 scenario persists
the superseded relationship pair and its eligibility basis roots; workflow
assertions verify root linkage and independent replay equality.
The EAS-09 strategy replay namespace passes after requiring explicit synthetic
independence assessments: 1 test, 24 assertions, zero failures or errors.
The combined focused regression run for interaction roots, signed subject
decision replay, ordinary withdrawal/challenge commands, strict qualification,
baseline binding, and comparison semantics passed: 89 tests, 353 assertions,
zero failures or errors. The command tests include the successful twelve-step
withdrawal/challenge/accounting/composition run, the held-bond run, and expected stale and
unknown-independence rejections.
The final combined regression run passed after consent became mandatory for
every research challenge: 16 tests, 191 assertions, zero failures or errors.
It includes all nine withdrawal integration tests (146 assertions), the EAS-09
normal replay test, and the six interaction tests (21 assertions). The
withdrawal suite strictly qualifies all ten registered EAS-08 scenarios and
normal `scenario/run-argv` packages the successful workflow and missing,
invalid-signature, and truncated-history consent cases.

After composing the retained partial-fill accounting and recovery assessors
into the registered EAS-08 positive replay, the full withdrawal integration
namespace passed: 10 tests, 190 assertions, zero failures or errors. Replay
event and evidence-finalization/registry regressions also passed: 38 tests,
142 assertions. The EAS-04 retained-fixture namespace passed: 3 tests, 34
assertions, including checks that expose the replay-metadata inconsistency.
The normal command
test persists twelve transition records, including allocation/realized
statement verification, candidate-B rejection, and cross-history consistency;
independent replay reproduces the same semantic evidence. Separate normal
`scenario/run-argv` runs qualify the expected fail-closed outcome for a wrong
manifest pin and a missing evidence directory. Rejected dispatched actions
persist state-preserving transition-error evidence in generic replay.

Current-tree follow-up verification also passed: the normal withdrawal/challenge
replay and ordinary sealed-package paths (2 selected tests, 88 assertions);
strict qualification plus explicit benchmark evidence-class checks (6 tests,
22 assertions); scenario and package comparison semantics (4 tests, 29
assertions); Python trace comparison (13 tests); explicit-protocol
generator/equilibrium checks (6 selected tests, 28 assertions); Phase Z adapter
entry point (1 test, 4 assertions); multi-epoch integration after moving the
Sew kernel bridge (10 tests, 408 assertions); and `bb check:defs` (945
namespaces, 12,508 definitions). The focused benchmark runner integration
namespace also passed (3 tests, 28 assertions), exercising ordinary
`run-benchmark` replay of two explicitly classified dummy-protocol scenarios
serially and in parallel, with class and protocol retained in the persisted
execution descriptors, run manifests, and published packages. Source-mode
runtime distribution binding now uses the existing source-hash machinery and
resolved dependency artifacts, allowing canonical package finalization.

Further current-tree verification (2026-12-11) ran the ordinary
`bin/prf run-scenario` command on the successful EAS-08 withdrawal/challenge
fixture: it completed all 13 events, including allocation, reproduction,
settlement retries, accounting review, predecessor ratification, challenge
admission/adjudication/settlement, and composition. The package passed
`bin/prf verify-scenario` with 16/16 canonical-integrity checks. Its persisted
accounting review is valid and cross-history consistent, verifies restricted
capital and settlement coverage, and carries explicit local-fixture scope
limitations. Two independent normal-CLI runs completed 13 transition records
apiece; `trace_compare.py` reported complete comparable traces and identical
worlds, with no hypothesis verdict and absent metrics incomparable. The
focused EAS/SIM regression selection passed 136 tests and 685 assertions;
benchmark report tests passed 26 tests and 117 assertions; canonical benchmark
validation reported zero errors. The two retained report evidence fixtures now
declare `bundle-root.v2` and use the runner's canonical hash function, and
report-test evidence construction uses that same function. `bb check:defs`
also passed with 947 namespaces and 12,508 golden definitions.

The registered `prf-core/researcher-withdrawal-challenge-v1` benchmark then ran
through ordinary `bin/prf run-benchmark` into
`/tmp/eas08-generic-benchmark-runner-capabilities-v2`: all 12 planned executions (11 unique
scenarios) passed, and ordinary `bin/prf verify-benchmark` passed the
completion, input-set, registry, conservation, integrity, and composition
commitment checks. Canonical benchmark validation reports zero errors. This
qualifies the registered local EAS suite only; it does not close the broader
EAS acceptance matrix or establish deployment behavior.

After the generic action/profile fallback and Yield Y04/Y05 accounting changes,
the same registered manifest was rerun from the current source tree through
`bin/prf run-benchmark` into
`/tmp/eas08-current-generic-runner-retry`. The command returned successfully;
the sealed package contains 12 passing executions and passed
`bin/prf verify-benchmark`. The independent verifier recalculated completion,
input-set, artifact registry, conservation, canonical integrity, and
composition commitments. `bin/prf benchmark validate` reported zero errors.
The initial interrupted attempt at `/tmp/eas08-current-generic-runner` was
incomplete and is not used as qualification evidence. The completed package is
retained at
`evaluation/benchmarks/archived/eas-08-reference-run-2026-12-11/benchmark-run.tar.gz`;
its README records the semantic bundle root, completion reference, archive
SHA-256, and extraction/verification steps. The archive is excluded from the
canonical benchmark registry and remains local synthetic reference evidence.

After moving protocol-specific benchmark replay, post-invariant checks, and
worker-safety selection to adapter-owned runner capabilities, focused runner,
registry, and all-manifest smoke tests passed: 49 tests, 218 assertions. The
yield runner capability also replayed its fixture and evaluated native
invariants. After removing protocol-ID and Sew action-name checks from generic
stateful generation, the generic adapter-action test passed (1 test, 1
assertion); the stateful generator properties and equilibrium shape/batch
tests passed (8 tests, 31 assertions) with generated evidence isolated in
`/tmp`. The retained Yield protocol namespace passed after reconciling Y04's
custody-based shortfall expectation and routing Y05 through yield-only
availability while preserving the same partial-fill decision and budget
provenance machinery: 10 tests, 36 assertions. The generic adapter-action
test passed separately (1 test, 1 assertion). `bb check:defs` passed with 947
namespaces and 12,508 definitions.

## EAS workflow status

| Issue | Source and exercise | Remaining acceptance gap |
|---|---|---|
| EAS-01 — reuse map and integration boundary | The research withdrawal adapter reuses the existing `SimulationAdapter`, generic replay and suite qualification, exact allocation and settlement, evidence registry, challenge interactions, shared appeal bond, and ratification contracts. The ordinary unified `run-scenario` CLI persists transitions, a curated public research world, and a sealed package; the trace comparator invokes that CLI for both sides and reads persisted outputs. The registered aggregate EAS benchmark runs through canonical `run-benchmark`, and its persisted package passes `verify-benchmark`. Missing research metrics stay absent, and non-Sew summaries no longer claim Sew claimable or mechanism results. | The aggregate package qualifies the registered local EAS-08 suite, not the full framework or production deployment. The generic source CLI still loads `run-scenario` from the optional `prf-sew-runner` extension; framework-only profiles intentionally fail closed when that extension is absent. Broader acceptance-matrix publication remains incomplete. |
| EAS-02 — interactions, independence, accountability | `research.interactions` supplies rooted scoped records, relationships, eligibility bases, responsibility artifacts, and a subject-decision-compatible responsibility subject. Before admission, EAS-08 reconstructs the signed adjudicator acceptance with the existing subject-decision verifier and a policy root pinned by the adapter; it checks the result against a head/count checkpoint committed in scenario input. Persisted admission, adjudication, and settlement snapshots carry the verified consent roots and head. Registered generic replay and ordinary `scenario/run-argv` cases cover accepted consent and fail-closed missing consent, invalid signature, and history truncation against that checkpoint. The normal EAS-08 fixture also retains a verified relationship superseded by a later declaration and a time-bounded conflict expired at committed `:as-of`; stale-activity and unknown-independence rejections remain covered. | The scenario checkpoint detects truncation relative to its committed input but is not an external trust anchor. Consent uses local synthetic fixture keys and one reviewer role/action; it does not prove production identity or external consent collection. Broader consent validity, successor/revocation, and role/policy matrices remain incomplete. Synthetic admitted independence assessments do not establish real-world independence. |
| EAS-03 — appeal bond | `economics.appeal-bond` and `research.appeal-bond` handle posting and disposition. Registered replay covers refund, conclusive forfeiture, and inconclusive held custody; held accounting includes the 100-unit liability and reserve remains unchanged. | Production custody execution is not claimed. Sew runtime migration is not claimed. |
| EAS-04 — forensic/accounting fixtures | Pinned EAS-04 fixtures preserve oracle separation, 80/70/10 accounting, 35/21/14 allocation, and evidence classes. The ordinary EAS-08 `research-accounting-review` action uses the existing partial-fill verifier for allocation/realized accounting, restricted-capital rejection, and cross-history binding, then checks pinned recovery context/witness, reserve snapshot, entitlements, semantic Rust/Clojure replay equality, serialized-byte equality, and Foundry run-log presence. It persists the recovery assessment with the review transition; independent scenario replay reproduces that assessment. Standard `scenario/run-argv` expected-error runs reject a substituted manifest pin, a missing evidence directory, and unreadable transfer evidence, with unchanged-state error records. | The parsed replay objects compare equal but their serialized bytes differ; the pinned `sourceReplay.equal: false` matches byte inequality, yet its equality semantics are undocumented. The proof summary says terminal finalization was not attempted, while the bound Foundry test attempts it and confirms a revert with unchanged state; the summary does not identify which execution layer it describes. The assessment now records both observations and retains these scope issues as unresolved. The proof itself remains unqualified, and the retained local Foundry evidence is not public-chain execution. |
| EAS-05 — acceptance and challenge closure | `research.ratification` uses signed decisions, dispositions, contextual independence and successor roots. The ordinary EAS-08 success replay commits a reconstructed two-approval `:ratified` predecessor in the distinct `research-ratification-confirm` event before challenge admission; admission verifies that persisted artifact against reconstruction and binds the challenge to its exact target. A signed `:superseded` disposition then binds a successor target whose ratification independently reconstructs one approval from each required organisation. The workflow input root commits to the prior-ratification mode. The separate held case still exercises a blocked predecessor and no successor; rejected adjudication is also retained. Existing ratification tests cover accepted, rejected and missing mandatory validation results. Optional per-organisation approval quotas are enforced by the existing policy and reconstruction path. A registered ordinary-replay control reduces successor approvals while retaining the signed policy and prior ratification; adjudication is rejected with the `:organisation/b` required/approved count `1/0`, `:contested-unresolved` candidate status, and unchanged admitted world persisted in event evidence. The normal replay requires a successful persisted accounting review before challenge adjudication/ratification; its evidence root is bound into all three persisted challenge-stage snapshots. A separate registered negative scenario fails accounting evidence loading before adjudication, then records rejection with the admitted challenge state preserved. | Broader quota and multi-organisation policy matrices beyond the registered one-organisation-deficiency witness remain incomplete. |
| EAS-08 — withdrawal use case and adversarial modelling | The registered use case reuses exact largest-remainder allocation and settlement. Replay performs independent recomputation, all three payouts, failed-transfer retry, idempotent repeat, retained accounting review, and challenge closure; those states persist as separate transitions. A second registered scenario models operator timeout followed by owner self-service for all funded claimants, enforces an explicit delay bound, preserves restricted capital, and persists the liveness assessment through ordinary `run-scenario`. The retained scope-bound RCC-05 benchmark archive documents 14 passed executions across 13 unique scenarios and includes protected withdrawal order comparison. | WD-13 is demonstrated only for the configured local fallback and declared timing bound; general or production operator liveness remains unsupported. WD-01–15 have bounded or reused coverage entries, but the acceptance matrix is limited to these documented cases and does not establish deployment behavior. |
| EAS-06 — concept/use-case composition | `research.composition` validates rooted capability bindings and ordered phase continuity. The registered EAS-08 replay consumes actual allocation, reproduction, settlement, accounting, challenge-disposition, and successor-ratification outputs in a final composition transition. The ordinary command persists composition in transition evidence. | The reference supplies a deterministic fixture signing timestamp and independently reproduces the exact composition root. Production signing time/authority remains outside the synthetic fixture. |
| EAS-09 — strategy variants | The registered `eas-09-researcher-strategies` suite replays honest and spam challenge scenarios through the ordinary generic `research-v1` adapter. `research-challenge-lifecycle` derives each participant proposal from role-visible input, then runs admission, challenge, signed adjudication, ratification, bond settlement, accounting, invariants, and payoff as one replay action. The existing `AnalysisModule/io-projection` now exposes a terminal net-payoff row only when this workflow completed with all invariants true and its actor and strategy are present. The participant projection omits oracle and hidden relationship fields. | The challenge lifecycle is atomic within one replay action; its internal stages are not separate replay events. Reward farming still exercises eligibility/proposal/obligation APIs without a replayed payout. The honest and spam challenge cases have now been executed through the ordinary CLI and retained with package/world hashes. Their participant net-payoff projection is not present in the persisted worlds, so these runs are not treated as payoff evidence. They establish neither profitability for honest researchers nor that every adversarial strategy is unprofitable. |
| EAS-10 — coalitions and hidden relationships | The registered `eas-10-researcher-coalitions` ordinary `research-v1` scenario records two reciprocal approval proposals, two reward-farming submissions, and a 20-unit peer transfer as separate replay transitions. Strategy views omit evaluator-only control data. The existing reward-eligibility contract rejects both submissions against the verified conflict, creates no reward obligation/payment, and `research.coalitions` records known control as `:not-independent` while an omitted relationship remains `:independence-unknown`. The existing coalition payoff projection reconciles the transfer and derives −30 synthetic units from replay policy inputs. | The bounded witness stops before signed ratification because the verified conflict blocks review; it models no reward payment and no relationship discovery. It does not cover the full coalition behavior matrix or establish general collusion resistance. |
| EAS-11 — epochs and sweeps | `research.epochs` delegates to the existing generic seeded epoch loop and parameter sweep, checks continuity for held bonds, unresolved responsibilities, challenge history, strategy state and budget debits/credits, and forwards the existing trace-persistence callback. Its policy-sweep seam accepts multiple seeds while requiring the same baseline/candidate IDs, roots, changed values and fixed parameters at every seed, preserving paired random conditions. Ordinary `research-v1` scenarios cover the fixed 100-unit baseline (EAS-09), 200-unit higher bond, successful and rejected no-bond cases, required-independent approvals, and allowing prior ratification while a challenge is pending. The last two policy scenarios now bind their settings in the ratification policy root, exercise the actual ratification validator, persist accounting and ratification state, and retain all eight lifecycle invariants as true. Their two run bundles are retained and each passes `verify-scenario` pre-assurance integrity checks (16/16). The 200-unit scenario also persists signed adjudication, ratification, refund, and separate challenger/reserve balances. | These are separate single-scenario references, not a paired seeded policy sweep. The existing reward evaluator consumes a rooted research assignment and verified analysis/claim evidence, while the challenge reference emits ratification contributions but no assignment or analytical claim. Its caller-supplied verification and claim-status fields are not used as substitutes. The reward-eligibility policy variant therefore remains unimplemented. The complete fixed-bond/no-bond/reward/higher-bond/independence/pending-challenge comparison, paired multi-seed runs, and full EAS-11 metric suite remain unexecuted and unpersisted. The multi-seed API has namespace-load verification only; it is not evidence that the experiment plan was run. No policy effect or incentive hypothesis is asserted. The 200-unit run remains path-bound to `/tmp/eas11-high-bond-reference-final-clean`; the new two bundles have extraction paths and hashes in the EAS-11 ratification-policy archive README. |
| EAS-07 — qualification and deterministic replay | Focused replay checks the thirteen-event workflow, explicit prior-ratification state transition, accounting, composition, generic registry, independent semantic reproduction, and exact composition-root identity. The ordinary scenario command verifies thirteen persisted transition records, verified evidence finalization, replay-output registration, public research settlement/challenge/accounting state, and privacy filtering. The public world is projected through the selected adapter from the persisted terminal transition evidence. The canonical benchmark package executes the registered EAS scenarios and passes normal package verification. | This is one bounded workflow suite, not the EAS-001–018/EAI-01–18 matrix. Full fresh-process negative-case verification and independent evidence-pin verification remain incomplete. |
| EAS-12 — comparison/report | `research.incentive-report` composes the existing outcome-manifest classifier with research analysis comparison and retains missing metrics and an unprovided hypothesis verdict. It now reports `:incomplete` unless the supplied model validates both exact baseline pins and the declared workload, initial-state, policy-variable and sampling-policy roots match the corresponding outcome manifests. Matching those outcome inputs yields `:outcomes-bound`, not a fully verified report: this module does not reconstruct analysis roots, source revisions or seed schedules from execution artifacts. | Ordinary CLI replays for the bounded EAS-09 honest/spam cases are retained, alongside EAS-10 and EAS-11 bundles. These runs do not constitute a paired EAS-09–11 policy experiment: they use different workloads, and no executed outcome manifests bind them to one rooted comparison model. A concrete report can only mark those cross-case metrics missing or not-comparable until paired experiment outputs are produced. The existing `compare-runs --mode research` CLI compared the EAS-09 honest/spam packages and withheld the observation as `:incomparable-scope` because their verdict-policy hashes differed; this CLI result is retained with the pair. It does not complete EAS-12: the rooted incentive-report artifact still needs actual paired experiment manifests. The report module has only fixture-manifest execution evidence. |

## Reused seams

- Generic deterministic replay and its existing `SimulationAdapter` protocol.
- Existing exact pro-rata allocation and withdrawal settlement contracts.
- Shared appeal-bond kernel and research adapter.
- Researcher interaction, independence, signed decision, ratification and
  successor-round validation.
- Existing incentive eligibility, payoff projection, seeded RNG, epoch loop,
  parameter sweep, outcome-manifest comparison and evidence chain.

No additional scenario runner, evidence registry, qualification layer, ledger,
identity service, or simulation engine is introduced by this work.
