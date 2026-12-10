# EAS implementation and SIM-R acceptance reconciliation

This note records what the current source exercises, what remains unproven,
and where the existing implementation is reused. It is an engineering status
record, not a qualification claim. Test results below are local fixtures and
do not establish operator identity, real researcher independence, real funds,
or deployment behavior.

## SIM-R acceptance criteria in scope

| Requirement | Implementation evidence | Status and remaining gap |
|---|---|---|
| SIM-R01 — fail-closed scenario and theory qualification | `scenario.runner/build-suite-options` enables strict qualification by default; explicit `:ok? true`, expected halt reasons, and conclusive theory results are required. `build-entry-result` now preserves fixture `:expected-halt-reason` for the strict comparison. `outcome-semantics` rejects unknown/not-checked and required not-evaluated states. | Focused tests exercise missing required checks, absent `:ok?`, unknown status, inconclusive theory, mismatched expected halt, the EAS-08 intended negative control, and a valid positive workflow. Strict qualification can still be explicitly disabled by a caller; that caller-selected profile is not qualification evidence and must be labeled accordingly. No general assurance gate is duplicated. |
| SIM-R02 — remove Sew-specific assumptions from generic simulation seams | `scenario.runner/derive-resolution-attributes` no longer infers resolution fields from Sew-only escrow/dispute keys; the adapter registry and hooks remain the extension seam. | A non-Sew projection test verifies Sew-shaped keys do not leak into its report. The `research-v1` adapter executes the generic replay API. Action priority/strategic alternatives are still represented by application-owned research strategy code rather than Sew assumptions. Global default protocol ID remains `sew-v1` for compatibility, so a non-Sew caller must select `research-v1`; Sew regression parity was not re-run as part of the focused acceptance batch. |
| SIM-R04 — explicit evidence classification and bound execution scope | `sim.engine/make-result` requires `:protocol-kernel-evidence` or `:analytic`; tests reject omitted and invalid classes. Outcome manifests support pinned baseline and variation roots. | Explicit class criterion is met. The issue additionally requires binding resolved profile/flags, model and adapter revision, scenario/input roots, seed schedule, required checks, and result/evidence roots; the minimal determinism self-test must distinguish deterministic failure from successful qualification. Those fields are not consistently committed together across every benchmark/run path, and the acceptance matrix for flag mutation, same-input roots, minimal execution, and repeatable failure is not complete. Do not infer full SIM-R04 from the class check. |
| SIM-R08 — application-independent reference qualification | `protocols.research-withdrawal` implements existing `SimulationAdapter`; the registered EAS-08 suite now contains a passing withdrawal/challenge workflow and an expected-failing restricted-capital control. `scenario.runner/run-collection` replays both through `replay-events` under strict qualification; the negative case must halt for `:invariant-violation`, and the valid case is independently replayed with persisted standard evidence. | The essential adapter smoke criteria now pass through generic replay and strict suite qualification, without Sew semantics. The outer scenario-runner's durable `replay-output.json` still retains only a partial-fill projection, and the structured canonical suite publisher refuses this full research suite package. These are publication/projection gaps beyond the in-memory qualification check; do not claim canonical package qualification from the smoke test. |
| SIM-R09 — explicit baseline identity and comparison scope | `research-benchmark-model` accepts named/versioned descriptors; `outcome-manifest` pins a baseline descriptor and variation roots, and classifies one-factor controlled variation. | The descriptor and variation scope are validated, but the manifest baseline root is not resolved against the selected model's `:model/baselines`. Exact replication, controlled variation and incompatible scope have focused checks; acceptance coverage for independent sampling, historical baseline preservation, discoverability/catalogue selection, fixed-input mutation, and rejecting unpinned aliases is incomplete. The run comparison path also needs exact candidate references and root validation across every execution package. |
| SIM-R10 — comparison status, precision and missing values | `scripts/trace_compare.py` uses decimal arithmetic and reports execution status, comparability, observed equality/difference and hypothesis verdict separately. `scenario compare --mode regression|research` exposes the existing distinction; regression is the default. `compare-runs --mode compatibility|regression|research` now lets package comparison select legacy-compatible, regression-failing, or observation semantics explicitly; compatibility remains its default. | Python tests cover 0.15→0.25 (+0.10), 0.8→0.6 (−0.2), large integer preservation, missing→100, true zero versus absent, incompatible units, and empty traces. Clojure tests cover research differences, regression divergence, incomplete traces, CLI mode declaration, and package-comparison mode outcomes. Retained semantic negative/failing package fixtures and full parity between trace and metric status remain incomplete. |

## Verification record

The focused Clojure run after removing the EAS-09 direct-outcome helper:

```text
clojure -M:with-sew:test -e '(require (quote resolver-sim.research.interactions-test) (quote resolver-sim.research.ratification-test) (quote resolver-sim.research.appeal-bond-test) (quote resolver-sim.research.strategies-test) (quote resolver-sim.research.coalitions-epochs-test) (quote resolver-sim.research.incentive-report-test) (quote resolver-sim.protocols.research-withdrawal-test) (quote resolver-sim.scenario.strict-qualification-test) (quote resolver-sim.sim.engine-test) (quote resolver-sim.commands.scenario-compare-semantics-test) (quote resolver-sim.run.comparison-test) (quote resolver-sim.benchmark.research-benchmark-model-test) (quote resolver-sim.benchmark.outcome-manifest-test)) (clojure.test/run-tests (quote resolver-sim.research.interactions-test) (quote resolver-sim.research.ratification-test) (quote resolver-sim.research.appeal-bond-test) (quote resolver-sim.research.strategies-test) (quote resolver-sim.research.coalitions-epochs-test) (quote resolver-sim.research.incentive-report-test) (quote resolver-sim.protocols.research-withdrawal-test) (quote resolver-sim.scenario.strict-qualification-test) (quote resolver-sim.sim.engine-test) (quote resolver-sim.commands.scenario-compare-semantics-test) (quote resolver-sim.run.comparison-test) (quote resolver-sim.benchmark.research-benchmark-model-test) (quote resolver-sim.benchmark.outcome-manifest-test))'
119 tests, 399 assertions, 0 failures, 0 errors
```

The namespaces were interactions, ratification, appeal-bond, strategies,
coalitions/epochs, incentive report, withdrawal replay, strict qualification,
simulation engine, scenario comparison semantics, research benchmark model,
and outcome manifest. The Python trace comparator was run from `scripts/`:

```text
python3 -m unittest test_trace_compare.py
10 tests, OK
```

Two separate JVM runs of the EAS-08 replay produced semantic root
`sha256:332a8c9bf3bf84018df2d0dcf2a526d8b63d3c683a218d6af768c5b6d8ab1733`.
The workspace did not expose a readable Git revision, and `jj status` reports
that its working copy is stale, so this note does not assign a revision to the
uncommitted changes. The broader EAS matrix is not yet a qualified suite.

## EAS workflow status

| Issue | Source and exercise | Remaining acceptance gap |
|---|---|---|
| EAS-02 — interactions, independence, accountability | `research.interactions` supplies rooted scoped records, relationships, eligibility bases, and responsibility artifacts. Challenge references now pass activity-specific interaction records into both ratification rounds. | The entire CA-02/03 negative matrix (unknown, stale, expired, superseded, missing/wrong signed consent and retained history) is not yet exercised end to end in the reference scenario. No production identity or real-world independence claim is made. |
| EAS-03 — appeal bond | `economics.appeal-bond` and `research.appeal-bond` are used for posting and settlement, with accounting and idempotency tests. | The EAS reference workflow currently demonstrates the successful refund path. The full invalid/forfeit and unresolved/held challenge paths, plus production custody execution, are not all integrated into the generic reference replay. Sew runtime migration is not claimed. |
| EAS-04 — forensic/accounting fixtures | Pinned EAS-04 fixtures and WD cases preserve oracle separation, 80/70/10 accounting, 35/21/14 allocation, and evidence classes. | The complete required negative matrix for unreadable/substituted evidence and failed/interrupted recovery is not yet composed into the single reference run. |
| EAS-05 — acceptance and challenge closure | `research.ratification` uses signed decisions, dispositions, contextual independence and successor roots. The EAS-08 workflow reconstructs a blocked predecessor and a ratified-with-dissent successor. | Multi-organisation policies, invalid/unresolved adjudication variants, mandatory accounting qualification failure, and reconsideration after ratification are not all exercised by the reference scenario. |
| EAS-08 — withdrawal use case and adversarial modelling | The registered withdrawal use case reuses exact largest-remainder allocation and withdrawal settlement. Generic replay processes allocation, independent recomputation, all three owner payouts, and researcher challenge closure; invariant checks cover restricted capital, fixed entitlements, payments, and conservation. | WD-13 operator liveness remains unsupported. Full WD-01–15 coverage and the requested adversarial failure/retry witnesses are not all executed by the one reference scenario. The outer structured-suite publication limitation remains. |
| EAS-06 — concept/use-case composition | `research.composition` validates rooted capability bindings and ordered phase continuity; concept and application fixtures are present. | The complete EAS-001/WD-15 phase chain is not yet produced and consumed by one normal registered suite run. |
| EAS-09 — strategy variants | `research.strategies` keeps oracle/hidden fields out of participant projections; reward farming consumes the existing incentive eligibility API. The prior test-only `bonded-challenge` helper that supplied an outcome directly has been removed so it cannot stand in for workflow evidence. | Strategy proposals and reward eligibility are unit exercised, but no normal replay path currently binds strategy proposals to admission, challenge, adjudication, settlement, and payoff. Implement that in the registered generic workflow before claiming honest/profitable and adversarial/unprofitable acceptance. |
| EAS-10 — coalitions and hidden relationships | `research.coalitions` uses the existing interaction independence predicate and strategy payoff projection. Peer transfers must reconcile and cancel from coalition net; a rooted deviation domain is emitted only when subject and model roots are supplied. | No replayed reciprocal approval/reward-farming abuse witness yet; the bounded payoff function does not implement the full coalition behavior matrix. Concealed-control cases remain residual-risk demonstrations, not a general relationship discovery mechanism. |
| EAS-11 — epochs and sweeps | `research.epochs` delegates to the existing generic seeded epoch loop and parameter sweep, checks continuity for held bonds, unresolved responsibilities, challenge history, strategy state and budget debits/credits, and forwards the existing trace-persistence callback. The paired sweep test repeats identical inputs and reproduces the same semantic history. | `examples/researcher-incentive/eas-11/policy-sweep-plan.edn` declares the comparison matrix, but the complete no-bond/fixed-bond/reward/higher-bond/independence/pending-challenge experiment set and full metric suite are not yet run or persisted. |
| EAS-07 — qualification and deterministic replay | Focused replay test runs `replay-with-protocol`, confirms the six transitions and final accounting, checks persisted standard evidence files, then independently replays and compares semantic results. Two fresh JVM runs also produced the same semantic root for the completed EAS-08 path. | This is one successful workflow, not the EAS-001–018/EAI-01–18 matrix. Full fresh-process verification of every negative case, independent evidence pin verification, and a canonical research suite package remain incomplete. |
| EAS-12 — comparison/report | `research.incentive-report` composes the existing outcome-manifest classifier with research analysis comparison and retains missing metrics and an unprovided hypothesis verdict. | A concrete rooted report over executed EAS-09–11 policy experiments and preserved counterexamples has not yet been generated. The current module test uses controlled fixture manifests. |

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
