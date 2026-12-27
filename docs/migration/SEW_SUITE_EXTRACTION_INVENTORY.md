# Sew suite extraction: persistent migration inventory

Purpose: a resumable record of the extraction of Sew-owned suites, fixtures,
examples and benchmark configurations from PRF. Update this file in each change.

## Design (approved)

1. Pure registry composition (`compose-suite-registry`, pure, rejects duplicates).
2. Explicit registry lookup arities (`suite-definition`, `suite-protocol-id`,
   `suite-paths` take an optional registry; one-argument forms read the generic registry).
3. Generic PRF registry is the default.
4. Host-owned application suite definitions (Sew).
5. Host composition at the application boundary (Sew composes; PRF never reads Sew).
6. Standalone PRF execution with no Sew dependency.
7. Sew owns its scenarios, fixtures, examples, benchmark configurations and expected outputs.

Existing mechanism reused: host capabilities are supplied as data by Sew in
`extensions/sew-runner/resources/prf/host.edn` and resolved lazily by
`resolver-sim.capability`. Suite definitions follow the same host-data pattern.

## Published bookmarks (base: integration-dev 7c00e993acd91e4cd8ce5bfa4a1e83bd35027e32)

| Bookmark | Commit | Change | Status |
|---|---|---|---|
| suite-composition-registry | f3888030006c2a806aa0fe5a812ed51643bff10e | vqnrprnmwtvu | pushed; 3 tests pass |
| generator-missing-traces-nil-default | 543c9558dfc13b9c0518258b044ad50f51d76e45 | kkzvryrytspr | pushed; generator exit 0 |
| suite-explicit-registry-lookups | 6767e9c63679dd3730848620689d75edda58a3 | lornzqrzqxux | pushed; 5 tests pass |

## Classification (143 PRF files that reference Sew suite identifiers)

Source: text match of Sew suite keywords and IDs (false positives possible).
Working file: `/tmp/classification.tsv` (not committed; regenerate with the same
text-match rule if missing).

| Group | Count | Decision |
|---|---|---|
| examples/researcher-incentive (EAS-06..11) | 45 | Stay in PRF. research-v1 is implemented by PRF research code (`protocols/research_withdrawal.clj`); suites are described as generic research replays. Sew-specific references, if any, move. |
| data/fixtures | 30 | Split per file: generic protocol fixtures stay; fixtures for `sew-v1` suites move to Sew. Per-file decision pending. |
| docs (historical/archive/specs) | 18 | Stay as historical text. |
| evaluation/benchmarks/packs | 13 | Repoint to host-supplied registry; pack IDs `:suite/sew-*` move with Sew suite definitions. |
| evaluation/benchmarks/archived | 8 | Historical evidence; stay unchanged. |
| framework/src (suites.clj and direct consumers) | 8 | Core of the move (see below). |
| framework/test | 8 | Replace generic dependencies with synthetic fixtures; move Sew-specific tests to Sew. |
| scripts and examples/forensic | 5 | Repoint or move per use. |
| other (review) | 4 + 3 + 1 | Per-file decision pending. |

## Core registry (framework/src/resolver_sim/scenario/suites.clj)

Sew-owned suites that must leave the generic `suites` map (identities preserved):
`:sew-yield-scenarios`, `:sew-reversal-slashing`, `:sew-reference-v1`,
`:dispute-resolution-scenarios` (sew-v1), `:force-authorisation-custody-v1` (sew-v1),
and the `:suite/sew-*` pack aliases in `pack-suites`.

Generic (research-v1, yield-v1) suites stay in PRF: `:yield-provider-scenarios`,
`:yield-partial-fill-v1`, the `:eas-*` research suites.

## Known exclusions (11) and status

Not yet started. See `known-gaps.edn` in Sew for reasons and owners.

## Remaining work (in order)

1. Per-file decisions for data/fixtures and the review groups.
2. Move Sew-owned suite definitions to Sew host data; PRF `suites` keeps generic only.
3. Repoint consumers (scripts, benchmark packs, framework tests) to explicit registries.
4. Replace generic PRF test dependencies on Sew namespaces with synthetic fixtures
   (`scenario_registry_test`, `all_manifest_smoke_test`).
5. Registry hash migration: before/after identity evidence; deterministic reconstruction.
6. DummyProtocol: confirmed already complete on integration-dev (all required
   SimulationAdapter methods present); the Sew failure was a stale pin, resolved by repin.
7. vcs/dirty? tri-state (clean false, modified true, unknown distinct).
8. Telemetry held-ledger work (initialise required runner state; explicit applicability).
9. Resolve the 11 known-gap exclusions; no deletion or relabelling.
10. PRF: `bb test:unit`, `bb validate`, applicable checks.
11. Sew validation against the exact PRF candidate; combined registry validation.
12. Verify seven reference traces and their conformance classifications.
13. Consolidated integration PRs; repin Sew to the final accepted PRF revision.

## Genuine blockers

- Baseline comparison for `all_manifest_smoke_test` was denied by the auto-mode
  classifier (combined command containing an abandon). Not retried. Use a separate
  checkout or workspace for the baseline run.

## Validation log

- suite-composition-registry: 3 tests, 6 assertions, 0 failures.
- suite-explicit-registry-lookups: 5 tests, 12 assertions, 0 failures.
- generator-missing-traces-nil-default: exit 0, 213 golden, 202 traces, 11 orphans.
- scenario_registry_test: cannot load in standalone PRF (requires Sew invariant_scenarios).
- all_manifest_smoke_test: fails `:unavailable-frozen-protocol` for `sew-v1` (standalone PRF).

## Fixture classification (data/fixtures/suites: 29 suites + manifest.edn)

Decided by the `:protocol` each suite declares (grep of `data/fixtures/suites/*.edn`).

- Stay in PRF (generic `:protocol/baseline` or `:protocol/slow-timeouts`, 27 files):
  all-invariants, baseline-safety, cancellation-equilibrium-validation, dr3-critical,
  equilibrium-validation, equivalence-accounting-min, equivalence-alias-boundaries,
  equivalence-auth-paths, equivalence-economic-stress, equivalence-escalation-boundaries,
  equivalence-governance-snapshot, equivalence-money-path-integrity,
  equivalence-ordering-terminal-determinism, equivalence-race-pairs, escalation-collision,
  forking-strategist, governance-decay, governance-decay-explicit, liquid-lending,
  replay-dedupe, same-block-ordering, spe-regression, spe-validation, timelock-regression,
  token-pathologies, withdrawal-adversarial, withdrawals.
- No `:protocol` key, generic content, stay in PRF: escalation-collision, liquid-lending
  (already in the list above; the check for a Sew-specific action found none).
- Candidate to move to Sew (`:protocol/sew`, Sew revision tag): `force-authorisation-custody-v1.edn`.
  It is referenced by `suites.clj` (`:suite/force-authorisation-custody-v1` and the
  `:suite/sew-force-authorisation-custody-v1` alias) and by the prf-core benchmark pack.
  Not yet moved. Blocked on the historical-identity decision for the benchmark pack
  (`evaluation/benchmarks/packs/prf-core/force-authorisation-custody-v1.edn`).
- `manifest.edn` is not a suite; it references `yield` only and stays in PRF.
- Consumers of the `data/fixtures/suites` directory
  (`benchmark/diagnostics.clj`, `benchmark/game_theory_validation.clj`,
  `hash/reference.clj`, `scripts/test.sh`, `scripts/scenarios/regenerate_goldens.clj`)
  reference the directory generically and stay in PRF.

## Scenario ownership survey (evaluation/scenarios/edn, 295 EDN files)

Decision from the user: migrate Sew-specific scenarios into Sew; no reverse PRF->Sew
dependency (including tests); classify all files by semantic ownership, not location
or filename.

Survey findings (not yet a classification):
- 295 EDN files (the brief said 310; the directory has 295 `.edn` files plus 2 READMEs
  outside that count; recount before the final inventory).
- 269 files contain Sew-style actions (`create_escrow`, `execute_resolution`,
  `raise_dispute`, `register_module`, `escalate`, `custom-resolver`, `disputeResolver`).
  Action vocabulary alone does NOT establish Sew ownership: generic PRF code also uses
  `create_escrow` (9 files under framework/src, including `resolver_sim/sew/*`
  namespaces: `phase_z_scenarios.clj`, `kernel_bridge.clj`). PRF therefore has its own
  Sew-protocol coupling beyond the suites, which must be classified too.
- 49 files reference yield vocabulary.
- Protocol identity is not stored in the scenario files; it comes from the suite that
  references the file (`sew-v1`, `yield-v1`, `research-v1`, `baseline`).

Next step: classify each file by the suite(s) that reference it and by its content, using
the suite membership in framework/src/resolver_sim/scenario/suites.clj as the primary
signal; record each file in MIGRATION_INVENTORY.md with the fields in the brief
(scenario id, original location, destination, original and destination hash, referencing
suites, expected outcome, validation status).
