# Review package: PRF/Sew extraction (candidate 6)

Draft for independent review. Facts below were checked against the `integration-dev` baseline
(`aa44b051`) and the candidate trees; items I could not verify are marked as such. Nothing here
is merged or published.

## 1. `claims.clj` changes

`framework/src/resolver_sim/benchmark/claims.clj`:

- Removed the six application evaluators and their coverage tables from the built-in registry
  (`reversal-reviewer-due-process`, `reversal-slash-conservation`, `vindication-stability`,
  `challenge-bounty-correctness`, `governance-force-reversal-authorized`,
  `appeal-decision-rationality`). They now live in Sew (`extensions/sew-reference-validation`).
- Added `application-evaluated-claims` (the six ids), `validate-evaluators!` (shape check; an
  application evaluator may not shadow a built-in), `require-evaluator!` (fail closed with ex-info
  `:benchmark.claims/missing-evaluator`), `evaluator-resolver` 2-arity, `evaluate-claim` 4-arity
  and an `:evaluators` option on the manifest evaluation entry. There is no global registry: the
  host passes the map explicitly. Generic claims (`hash-consistency-across-runs` and the other
  built-ins) are unchanged and still evaluated and validated in PRF.
- SHA-256 of the file: `572441bb13c10a430f6b4c15667318484924762e9c45b6c9a984e533f65cf66f`
  (baseline) to `496f821599bcf9e418741d229fa3039c8cf0e24f104759ae6044ad4d720c9de0` (candidate,
  recomputed with `sha256sum`).
- Behaviour change: a manifest that declares one of the six claims without an evaluator now throws
  instead of reporting `:not-implemented`.

## 2. Headline claim ownership and pins

`evaluation/benchmarks/public-headline-claims.edn` (all eight claims; none `:published`, so none
is rendered publicly):

| Claim | Benchmark binding | Change |
|---|---|---|
| PHC-0001 | `:benchmark/prf-deterministic-replay-v1` / `hash-consistency-across-runs` | `:manifest/owner :application` added; evaluator pin updated |
| PHC-0002 | `:benchmark/sew-escrow-dispute-v1` / `no-unauthorized-release` | `:manifest/owner :application` added; evaluator pin updated |
| PHC-0003 | `:benchmark/sew-escrow-dispute-v1` / `funds-conserved` | `:manifest/owner :application` added; evaluator pin updated |
| PHC-0004..0008 | `:benchmark/sew-reversal-slashing-v1` / the five reversal claims | `:manifest/owner :application` added and `:benchmark/sew-reversal-slashing-v1` allowlisted; evaluator pin updated; `:publication/status :draft` |

- Every `:evaluator/implementation :sha256` moved from `572441bb...` to `496f8215...` (the new
  `claims.clj`). Policy hashes (`f8a6cd33...`, `6aa5f322...`) and claim wording are unchanged.
- `:manifest/owner :application` makes the generator and `claim-bindings:validate` skip PRF manifest
  resolution for that binding (`scripts/validate_claim_bindings.clj:90`); the application verifies
  the manifest against its own pack registry. Recomputed here: `clojure -M -m
  scripts.validate-claim-bindings` passes on the candidate.
- PHC-0004..0008 name a Sew benchmark and carry `:manifest/owner :application`, allowlisted like
  PHC-0001..0003; they remain drafts and are not published.
- The registry has no pin of its own; the pins are the evaluator file hash and the policy hash.
- Review finding F1 (rb4): PHC-0001..0003 use built-in generic PRF evaluators
  (`hash-consistency-across-runs`, `no-unauthorized-release`, `funds-conserved`) but name
  Sew-owned manifests, so `:application` there concerns the manifest only. The opt-out is no longer
  generic: the registry carries an `:application/manifests` allowlist
  (`:benchmark/prf-deterministic-replay-v1`, `:benchmark/sew-escrow-dispute-v1`); the generator
  and validator reject `:manifest/owner :application` for any other benchmark, or when a PRF-local
  manifest exists (negative control run). PHC-0004..0008 pin `claims.clj` (`496f8215...`, unchanged)
  although their evaluators now live in Sew; Sew therefore pins its own
  `claim_evaluators.clj` SHA-256 in `extensions/sew-reference-validation/resources/sew/claim-evaluators-pin.edn`
  (asserted by `claim-evaluators-test`, so weakening an evaluator needs a visible hash change), and
  Sew's `prf-application-owned-bindings-resolve-in-sew-pack-registry` test reads this registry from
  the PRF classpath and asserts every application-owned binding's benchmark id and claim id
  resolves in Sew's pack registry and manifests. `claims.clj` is unchanged in rb4, so its
  SHA-256 was not re-pinned.

## 3. Reference provenance changes

Sew `extensions/sew-reference-validation/etc/trace-solidity-manifest.edn` versus PRF
`etc/trace-solidity-manifest.edn` at the baseline (13 records moved: the baseline's 18 less the 5 `sew-*` records PRF keeps):

- The source traces themselves are byte-identical between baseline PRF
  (`evaluation/suites/reference-validation-v1/expected/traces/`) and Sew
  (`resources/evaluation/suites/...`): compared by SHA-256, all 8 traces and their
  `.conformance.json` files match.
- Identity preserved for every record: `:id`, `:scenario`, `:destination`, `:fixture-sha256`,
  `:cdrs-version`, `:purpose` are unchanged. `:source` gains the `evaluation/` prefix (layout only).
- `:source-sha256` was corrected to the actual file hash for ref-001..007 (and ref-008 path only).
  At the baseline the recorded value did not match the file (for example ref-001 recorded
  `632a3122...`, file `8f605a22...`), so the recorded provenance was stale, not the file.
- Substantive semantic change, for ref-001, ref-004, ref-005 and ref-007:
  `:record-status "byte-identical-unprovenanced"` became `"historical-metadata-only"` with
  `:allowed-difference-keys "generated_by"`. That is, the manifest no longer claims the Solidity
  fixture is byte-identical to the source trace; it records that they differ only in the
  `generated_by` metadata key. The metadata-only claim is verified. The Solidity fixtures at
  `/home/user/Code/sew-protocol/test/foundry/traces/v2/` (a worktree link that is broken; the Solidity
  repository revision is unknown) hash to the recorded `:fixture-sha256` values (`632a3122...`,
  `536223c0...`, `8960f2f2...`, `11a3cecc...`), and a JSON comparison against the current Sew source
  differs only at the root key `generated_by` for ref-001/004/005/007 (ref-002/006 differ in
  steps/expected_semantics, ref-003 in `generated_by` and `trace_kind`, ref-008 identical).
  `scripts/trace-solidity-verify --manifest <sew manifest> --source-root <sew resources> --sew-repo
  /home/user/Code/sew-protocol` reports 13 entries, 0 integrity errors (equivalence stays UNQUALIFIED).
  The other records
  (ref-002, ref-003, ref-006) keep their existing divergence statuses.
- Original provenance is retained in git history of PRF (`aa44b051`) and is not rewritten.
  Historical attestations (`docs/review/EQUIVALENCE_ATTESTATION.md`, release baselines) were
  not edited.

## 4. Replay and CLI contracts

Full detail and callers: `docs/migration/consumer-inventory.md`. Summary:

- Hooks Sew used to supply by lazy loading are explicit options: `:terminal-states`,
  `:post-replay-checks`, `:invariant-registry`, `:evidence-adapters`,
  `:claimable-classification-fns`; `cli.dispatch/run` and `commands.scenario/run-argv` accept
  `host-opts`. Each missing option throws ex-info naming it.
- Boundary contract and executable test: `docs/architecture/application-boundary.md`; PRF
  `resolver-sim.boundary.application-boundary-test` (unit lane), Sew
  `resolver-sim.boundary.sew-host-boundary-test`.
- Incompatible published change: the CLI ids `prf-core/prf-deterministic-replay-v1`,
  `prf-core/force-authorisation-custody-v1` and `prf/*` equivalents no longer resolve in PRF. Recorded
  in `CHANGELOG.md`. Unmigrated callers: two Sew runner scripts (not runnable in Sew today).
- Replay equivalence: 8 `sew-v1` scenarios give identical outcome, halt reason, event counts and
  trace, world and metrics hashes on the baseline and the candidate (table in the inventory).

## 5. Deleted scenario and test ownership

- Scenarios: baseline 309 scenario EDN files under `evaluation/scenarios/edn`; candidate PRF
  holds 23 (Y01-Y14, `yield/`, S107, S99), Sew holds 291 (`docs/migration/extraction-status.md`).
  The per-scenario mapping (`final_owner`, `disposition`, `evidence`) is
  `docs/migration/scenario-ownership.tsv`, kept in the separate slice workspace
  `/tmp/ws-s7/docs/migration/` (not in either candidate tree): 310 rows, 23 retained in PRF, 284
  moved to Sew (222 moved as-is, 62 moved with a generic fixture left behind), 3 preserved pending a
  retirement review (S99 stays in PRF pending restricted review;
  `docs/migration/s99-restricted-review.md`). Also there: `consumer-coverage-mapping.tsv` (52
  consumers, classes A/B/C), `sew-namespace-disposition.tsv`, `prf-deletion-remaining-references.tsv`.
  Those TSVs were not copied into the candidate trees.
- Tests: the 19 PRF test files deleted in `6ce592ed` (14, identical to the Sew twin) and `81f0889c`
  (5, wiring-only differences) are mapped to Sew twins, with assertion diffs and execution status, in
  `docs/migration/deleted-test-equivalence.md`.

## 6. Cross-repository dependency direction

PRF must not depend on Sew. Checked on the candidate:

- `deps.edn`, `bb.edn` and `packages/*/deps.edn`: no Sew dependency, no Sew alias (the strings found
  are comments and doc strings).
- `framework/src`: no `:require` of a Sew namespace and no `requiring-resolve` of one. Remaining
  mentions are docstrings, the protocol id string `"sew-v1"` in data checks, and the documented
  residual implicit coupling (`prf/host.edn` capability descriptor, `resolver-sim.capability`,
  `cli.dispatch` handler resolution), which is by design and recorded in
  `docs/migration/extraction-status.md`.
- `scripts/`: some Sew-aware helper scripts remain that `require` Sew namespaces and are only
  useful with a host alias (`scenarios/probe-negative-yield.clj`, `scenarios/run_invariants.clj`,
  `scenarios/check_direct_writes.clj`, `scenarios/layering_lint.clj` rules); they are not wired into
  `bb validate`, `bb backstop` or the unit lane.
- CI: `.github/workflows/unit-and-framework.yml` still labels a step "Run full unit tests
  (framework + Sew)" although `bb test:unit` is PRF-only (label is stale);
  `reference-validation-v1.yml` checks out `Sew-Protocol/sew-protocol` (the Solidity side) for the
  trace provenance gate, a CI-time read, not a build dependency.
- Direction in the other repository: Sew depends on PRF by pinned git SHA
  (`extensions/sew-integration-tests/deps.edn`, `prf-core` and `benchmark-data`; Sew HEAD pins PRF `96901a70`, candidate 7).
  The pin must be repinned to the PRF revision carrying the rb4 review fixes once published, and again to the published PRF revision
  after merge (see obligations).

## 7. Remaining qualification obligations

Tracked separately; none is done or claimed here:

- Release evidence regeneration (the stale `etc/deployments/baselines/*.json` and
  `docs/review/EQUIVALENCE_ATTESTATION.md` stay as historical records; not modified).
- Signing and deployment baselines.
- Sew conformance CI, including a Sew-owned runner jar build, which also unblocks the two Sew
  review-packet scripts and the PRF-versus-Rust conformance gate.
- Restricted S99 review (S99 stays in PRF).
- Repin Sew to the published PRF revision after the PRF merge, and rerun the Sew integration suite
  with no dependency overrides.
- Verify the ref-001/004/005/007 `generated_by`-only claim against the Solidity fixtures.
- Deleted-test gaps in `docs/migration/deleted-test-equivalence.md`: `runner-test/test-repo-metadata` stays uncovered in both repositories pending the separate `vcs-dirty-tristate` bookmark (verified to fail on a clean checkout, so not restored); the `replay-temporal` twin carries an input change needing reviewer sign-off. The `runner-test` strictness changes were resolved (generic tests restored in PRF, latch reverted, `:classpath` justified and tightened).
- Notebook pin: now `prf-notebooks` `528a6b36051583f42f1184d015fc2298ec9ecf5c` (branch `forensic-source-paths-main` (`b762a4d` plus one commit making `pro_rata_allocation_result` resolve forensic sources classpath-relative; forensic hashing preserved; host `deps.edn` is still read from the working directory; the notebooks `main` already contains the rest)). The pin sits on a non-main branch: if the branch is deleted or rewritten the pin breaks. The one commit should be merged into `prf-notebooks` `main` (owner decision), after which the pin can move to that merge sha. Notebooks that moved on `main` are re-pointed in `data/notebook-delegations.edn` (`notebooks/blocked/report.clj`, `notebooks/external/ef_demo_pro_rata_allocation.clj`). 56 notebooks load in the PRF lane, including `allocation-activation` and `authorization-chain`; 12 Sew-dependent notebooks are delegated; `ef-demo-pro-rata-allocation` and `pro-rata-allocation-result` remain Sew-delegated. The earlier `db899d81` pin (branch `forensic-source-paths-classpath`) and pin `2e3175ac` are superseded.

## 8. Fixes after verification (rb3)

- `check:defs`: eight stale `resolver-sim.scenario.suites` entries removed by hand from
  `scripts/checks/ns-defs.edn`; the reported missing set is now identical to the 68-entry baseline set
  (`diff` against the baseline set is empty).
- Notebook lane (`bb test:notebooks`, `clojure -M:cli validate`): the baseline lane ran with `:with-sew`;
  the standalone lane has no Sew runtime. Notebook sources live in `prf-notebooks` (pin in `deps.edn`),
  so nothing is copied.
  - Twelve notebooks need Sew namespaces or the Sew-owned `scenario-fixture-sync` and are listed in
    `data/notebook-delegations.edn` (`:owner :sew`): appeal-analysis, dispute-resolution,
    ef-demo-dispute-refund, ef-demo-pro-rata-allocation, not-governance, pro-rata-allocation-result,
    security-validation, workbench-v2, report, appealed-escrow-walkthrough,
    state-after-assurance-workbench, world-structure-workbench. The lane reports them as `:delegated`, fails on a
    stale entry, and loads everything when `PRF_APPLICATION_ALIAS` is set. Sew validates them in
    `extensions/sew-integration-tests` (`resolver-sim.notebooks.sew-owned-load-test`, data in
    `data/sew-owned-notebooks.edn`, against the same pin; it also asserts that every PRF `:sew`
    delegation is owned in Sew once PRF's file is on the classpath). Result: 7 load; 2 are marked
    `:known-blocker` in Sew's `data/sew-owned-notebooks.edn`: `ef-demo-pro-rata-allocation` and
    `pro-rata-allocation-result`, both with "Forensic source file is unavailable" at the former pin `2e3175ac`; at `db899d81d4edafbfade610cdf19dc514cc960031` they load in the Sew lane (Sew PR #43).
  - `concept-configuration` is generic and only lacked `prf-concepts`; the lane alias now includes
    `:with-concepts` and it loads.
  - Result: PRF lane 41 of 47 loadable notebooks pass, 9 delegated; the 6 failures are the 5 baseline
    failures plus `yield-shortfall-partial-withdrawal-fills` (pin issue above, resolved at `db899d81d4edafbfade610cdf19dc514cc960031`; it now loads). After the three
    Sew-dependent notebooks were delegated: 12 delegated, 0 stale, 42 of 44 loadable pass; the 2
    remaining failures are `allocation-activation` and `authorization-chain`.
- Restored the generic `runner_test` in PRF (see `deleted-test-equivalence.md`) and gated it, with
  the delegation-file test, in `bb test:framework`.

## 9. Baseline exceptions (proposed)

Ownership and inventory tables reviewers can examine: `docs/migration/consumer-coverage-mapping.tsv`,
`prf-deletion-remaining-references.tsv`, `scenario-ownership.tsv`, `sew-namespace-disposition.tsv`
(from the inventory branch `sew-suite-extraction-inventory`; the restricted S99 row is reduced to its
id and path as a retained-in-PRF row).

Each was reproduced on the exact baseline (`aa44b051`, `/tmp/inv/verify/MATRIX.md`). None is introduced
by the extraction, and the changed behaviour is verified independently as listed.

| Exception | Baseline vs candidate | Why unrelated | What verifies the changed behaviour instead |
|---|---|---|---|
| `fmt:check` | 20 files at baseline; candidate set is a strict subset (15), 0 new | Pre-existing formatting drift; `bb fmt` run for this work reformatted unrelated files and was reverted | `bb lint` 0 errors (candidate warnings a subset of baseline); touched files are fmt-clean |
| `docs:links` 6 | identical 6 dead links to `../../../sew-protocol/contracts/*.sol` | Needs a sibling `sew-protocol` checkout, not present in either tree | `docs/migration/*` links checked by the same task: no new dead link |
| `check:defs` 68 | the same 68 entries as baseline (after rb3 fix of the 8) | Golden drift present at baseline | Set equality with baseline verified by `diff`; the 8 extraction entries were fixed, not excepted |
| `check:load` 6 | subset of baseline's 11 | Namespaces needing Sew or host classpath; failures reproduced on baseline by direct `require` | Sew integration suite loads the Sew-owned namespaces (533 pass); PRF standalone suites load the rest |
| `scenario_extraction_parity_test` 2 assertions | identical at baseline (`normalize-replay-projects-runtime-only-world-leaves`: `:time` Instant vs string, `:operation` fn) | Test expectation drift at baseline, not extraction | The other 6 tests and 27 assertions pass; replay equivalence in the consumer inventory (`docs/migration`); Sew `scenario-cli-parity-test` twin passes |
| `y03-replay-passes-invariant-expectations` (`framework/test/resolver_sim/yield/invariants_test.clj:74`) | Fails identically at `aa44b051` and at this branch: `replay-yield-scenario` returns `:outcome :fail`, `:halt-reason :expectation-mismatch` (terminal status `:active`, not `:unwinding`; `:yield/position-deferred` 0, not 5500; `:yield/loss-reason` not evaluated). The invariant checks themselves pass. Not gated since the test was added (`addca34d`): `run_yield` in `scripts/test.sh` and `run_unit` do not list `resolver-sim.yield.invariants-test`. | Pre-existing baseline defect, not extraction. The scenario file `Y03_partial-liquidity-shortfall-affected.edn` is unchanged since `addca34d` and never enters shortfall mode (no `set-yield-risk` event, unlike Y04). Adding that event does not cure it (the withdrawal still reverts), and Y04 fails through the same replay path with the same `:expectation-mismatch`. The archived `evaluation/suites/liquid-lending-v1/expected/` artifacts record Y03 as pass, but no runner in this repo executes that suite. Left ungated (not hidden); restoration condition: the replay shortfall path reproduces the Y03/Y04 expectations (deferred 5500, status `:unwinding`) and the test is then added to `run_yield`. | `bb test:yield-provider-scenarios` passes 14/14, but covers the yield-v1 provider suite (vault-* Y01-Y14), not the liquid-lending partial-liquidity scenario. Invariant coverage for Y03 passes in the same test. |
| 5 baseline notebook failures | allocation-activation, authorization-chain (missing `scenarios/allocation/a-vs-b-plus-c/kernel-input.json`), appealed-escrow-walkthrough, state-after-assurance-workbench (held-mutation admission rejected), world-structure-workbench (NPE) | Fail at baseline with Sew present; three also need Sew and now fail earlier on the missing Sew namespaces | Not changed behaviour; the underlying admission and NPE defects are independent of the extraction. They should be delegated to Sew, with their defects fixed there, once triaged |
| Notebook pin (resolved at `528a6b36051583f42f1184d015fc2298ec9ecf5c`, branch `forensic-source-paths-main`): `yield-shortfall-partial-withdrawal-fills` (PRF lane), `ef-demo-pro-rata-allocation` and `pro-rata-allocation-result` (Sew lane) | At the former pin `2e3175ac`, the fingerprint paths followed the old root `src/resolver_sim/...` layout, so the two pro-rata notebooks failed with "Forensic source file is unavailable" and `yield-shortfall-partial-withdrawal-fills` did not load | Pin advanced to `528a6b36051583f42f1184d015fc2298ec9ecf5c` (branch `forensic-source-paths-main` (`b762a4d` plus one commit making `pro_rata_allocation_result` resolve forensic sources classpath-relative; forensic hashing preserved; host `deps.edn` is still read from the working directory; the notebooks `main` already contains the rest)). `yield-shortfall-partial-withdrawal-fills` now loads in the PRF lane; the two pro-rata notebooks are Sew-delegated and load in the Sew lane (Sew PR #43). Residual risk: the pin is a commit on non-main branch `forensic-source-paths-main`; if the branch is deleted or rewritten the pin breaks until the commit is merged to `main` (owner decision) |
| `bb test:staging` | failed at baseline and on the candidate (SEW-1/SEW-2) | `scripts/test_run_root_staging.clj` invoked `scripts.run-sew-tests`, which `be0a6cf9` removed from PRF and which is absent from the Sew `sew-deletion-green-8` tree | Repaired, not hidden: the dead Sew-runner section is retired. The PRF-owned checks remain (PTR-1..5 for `scripts.parallel-test-runner` staging under `PARALLEL_TEST_RUN_ROOT`; COL-1..2 for the collector). Residual gap: `scripts/parallel_suite_runner.clj` `PARALLEL_TEST_RUN_ROOT` staging has no check, since its only exercise is the full fixture suites. The Sew-side copy at `extensions/sew-runner/scripts/test_run_root_staging.clj` still carries the dead section and is for Sew to remove |

Not excepted: the 8 stale `check:defs` entries (fixed), the 12 Sew-runtime notebooks (delegated and
validated by Sew), `concept-configuration` (fixed), `runner_test` coverage (restored).

## 10. Review fixes (rb4)

- F2: `:evaluators` option threaded through coverage and claim availability (PRF tests with negative
  control; Sew validates its active reversal-slashing pack with Sew evaluators supplied).
- F3: CLI host options `:suite-registry`, `:evaluators`, `:evidence-adapters` carried to
  `benchmark validate` and the run commands (`host-opts-benchmark-test`). `execution.child/execute!`
  has no production caller in PRF; documented in its docstring and intentionally retained.
- F4: `scenario-registry` `-main` prints UNAVAILABLE and exits 1 unless
  `--allow-unavailable-invariants`. That namespace requires `resolver-sim.io.scenario-runner`, which
  lives in Sew, so it cannot load in PRF alone (this is part of the `check:load` baseline exception);
  its `-main` test therefore lives in Sew. Sew's known-gap entry for
  `scenario-registry-test/canonical-scenario-registry-validates` was stale and was removed (the test
  passes).
- F5: Sew's delegation-ownership test now fails when PRF's list is missing; PRF tests the stale
  delegation failure path. PRF does not cross-check Sew's list (contract documented in
  `host_load_check_test.clj`). The two `:known-blocker` notebooks are listed in section 8 and the
  exception table.
- F8: `:suite/registry` option wins over the adapter's registry everywhere (`resolve-run-adapter`).
- F9: duplicate `runner-suite-registry-test` removed from `scripts/test.sh`; the `all` lane prints
  `SKIPPED-no-application-alias` lanes; gated commands report the missing capability; the replay
  bridge error text no longer says to supply an adapter.
- Not fixed: none outstanding from this list.
