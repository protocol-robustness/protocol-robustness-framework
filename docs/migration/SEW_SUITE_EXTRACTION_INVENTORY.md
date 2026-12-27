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
- (Superseded by the final inventory below: the correct tracked count is 310 `.edn` files.)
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


## Scenario ownership inventory (final, supersedes the heuristic survey above)

Scope: every tracked `.edn` under `evaluation/scenarios` and every `resolver_sim/sew` namespace.
Inventory only; no file has been moved. Base: `sew-suite-extraction-inventory` and published
`integration-dev` tip `52e3f9ea` (PR #38, the generator nil-default fix).

Files: `docs/migration/scenario-ownership.tsv` (310 rows) and
`docs/migration/sew-namespace-disposition.tsv` (9 rows).

### Count reconciliation
310 tracked `.edn` = 295 top-level scenarios + 13 in subdirectories (`appeal-primitive/` 6,
`yield/` 7) + 2 indexes (`catalog.edn`, `appeal-primitive/manifest.edn`). So 308 scenarios
plus 2 index files. The earlier 295 covered only the top level. The 2 indexes are counted so
that every tracked file is represented exactly once.

### Method
1. All 310 files parsed as EDN (0 errors) with `clojure.edn`; features extracted per file.
2. References resolved across `suites.clj`, suite manifests, benchmark packs, tests, scripts,
   source, fixtures, goldens and docs (substring match on file and scenario id) plus Sew-repo
   references and whether Sew already defines the scenario in `invariant_scenarios`.
3. Review in six family batches by delegated reviewers, one outcome per file. Action
   vocabulary, name, suite and provenance were treated as supporting evidence only.
4. Coordinator verification: 36 rows read or executed by the coordinator (14 read, 22 executed).
   All 22 PRF-owned yield scenarios plus `S107` were replayed under yield-v1 on a classpath with no
   Sew entries (the 14 declared files pass 14/14; see the baseline-defect note for `yield/Y03`-`Y05`).
   Of the 24 rows the reviewers marked medium confidence, 14 were re-read, 2 executed (`S107`, `Y08`),
   and 8 were accepted on the reviewer's recorded conflicting evidence (`catalog.edn`, `DR-FA-001/002`,
   `DR-PR-002`, `S-DR-043`, `S-DR-105/106`, `S-DR-109`). One reviewer decision was overturned (`S116`).
   A stricter independent check ran for PRF tests that reference a plain-`move` scenario.
5. Checked reconciliation (all pass): no duplicate paths; rows equal the tracked set exactly;
   owner and disposition totals reconcile; every row has evidence and a reason; no low-confidence
   rows; every Sew-defined scenario is owned by `sew`; no declared `yield-v1` scenario is owned by
   `sew`; `replacement_required` is set only on move-and-replace rows and each names a PRF consumer;
   orphan status is a separate column recomputed from PRF references.

### Totals
| final_owner | n | disposition |
|---|---|---|
| prf | 23 | retain 23 |
| sew | 287 | move 222, move-and-replace-generic-fixture 62, preserve-pending-retirement-review 3 |
| unresolved | 0 | |

PRF's 23 are: the 14 top-level `Y01`-`Y14` (declare `yield-v1`; all 14 pass standalone), the 7
`yield/Y01`-`Y07`, `S107_isolated-shortfall` (executed, passes under yield replay) and `catalog.edn`
(an index; its 6 `sew-v1` entries must be regenerated after the move).

Orphan status (PRF references are docs-only or none): 45, all `sew`. 76 rows are already defined
as Clojure maps in Sew's `invariant_scenarios`, so the PRF EDN is a generated export and a move is
duplicate resolution. 62 rows need a generic PRF replacement before moving; their consumers are named in
`replacement_required`. 18 more are referenced by PRF registries, packs or exports that only need
re-pointing (`prf_coupling`), and 57 are referenced in PRF source only by the unused `dispute_coverage.clj` catalogue.

### Exceptions and decisions needing the owner
- **Security flag:** `S99_sensitivity-demo.edn` is tracked in PRF and carries `:sensitivity/private`,
  `:risk-severity critical` and `:contains-live-vulnerability`. Needs a security review before any
  move or publication. Not analysed.
- **Pre-existing PRF failure (not caused by this work):** `resolver-sim.yield.invariants-test/
  y03-replay-passes-invariant-expectations` (`invariants_test.clj:81`) fails on published
  `integration-dev` `52e3f9ea` as well as on this branch. `replay-yield-scenario` returns `:fail` for
  `yield/Y03`, `Y04` and `Y05`; `liquid-lending-v1` expects `pass`. Ownership is unaffected (prf).
- **Case-collision hazard:** 12 pairs of tracked files differ only in letter case
  (for example `DR-N-001-...` and `dr-n-001-...`) with different content. Both members of every pair
  are `sew`, so the move removes the hazard from PRF, but Sew must not land both on a
  case-insensitive filesystem without renaming one.
- **Identity effects of a physical move:** `config/paths`, `hash/reference`, `forensic/source_hash`,
  `vcs/input-hash` and `all_manifest_smoke_test` read or hash `evaluation/scenarios`, and
  `appeal-primitive/manifest.edn` pins a root (CHANGELOG.md, docs/archive). A move changes input and
  source hashes and that manifest root; document these as legitimate identity changes.
- **Medium-confidence semantic calls (owner `sew`, conflicting evidence recorded in the row):**
  `DR-FA-001/002` (CHANGELOG says the force-authorisation benchmark moved to PRF core, but the suite
  and implementation are `sew-v1`), `DR-PR-002`, `S-DR-043`, `S-DR-105/106` (PRF also has pro-rata
  characterisation tests), `S-DR-109` (orphan, in no suite), `Y08` (PRF; the claim it supports is not
  what it tests), and the two indexes.
- **Preserved pending retirement review (3):** `S12_governance-snapshot-isolation` (same ids as `S12a`
  and `S12b` but not equal content), `S34_pending-settlement-races-fraud-slash` (event-identical twin of
  the Sew-defined `S34_profit-maximizer-...`; referenced by a golden and fixtures, so reconcile those
  first), `debug-sweep`.

### resolver_sim/sew namespaces
See `sew-namespace-disposition.tsv`. `adversarial_search`, `kernel_bridge`, `phase_z_scenarios` and
`io/phase_z_persist` are byte-identical to Sew's copies under `packages/sew-protocol-model`
(application implementation, owner sew). `phase_z_scenarios_test` differs: PRF's is newer
(wraps the scenario with `operation-resolution/selected-scenario`) and must be reconciled into Sew
before PRF's copy is retired, or coverage is lost. `sim/multi_epoch.clj` is generic PRF but hard-requires
`kernel-bridge`; it needs a validation function injected through params (explicit passing). The
`deps.edn :with-sew` alias is a related reverse dependency, outside this scope.

### Integration status (as of this inventory)
Only `generator-missing-traces-nil-default` is merged into `integration-dev` (PR #38). The suite
composition and explicit-lookup changes, `vcs-dirty-tristate` and this inventory are not.
