# Sew-aware helper scripts: review

Audit of helper scripts in `scripts/`, `tooling/`, `bb.edn` tasks and `.github/workflows`
that reference Sew namespaces, paths, the `sew-v1` id, the Sew runner jar, or the Sew
package resources. Decisions: **REMOVE** (dead and Sew-only, no caller), **RELOCATE**
(Sew-only logic that should move to the Sew repository; kept here because a live
reference exists), or **KEEP** (justified in place).

Verification: every row was checked by `git grep` for the file's basename and its
namespace or command form across the tree (excluding `docs/archive` and `CHANGELOG.md`).
Only executable references count as callers; a doc mention is recorded but does not keep a
dead script alive.

## Removed in this change

| Script | Sew coupling | Callers found | Decision |
|---|---|---|---|
| `scripts/dual_process_soak.sh` | runs `scripts.run-sew-tests` and Sew alias tests | none | REMOVE |
| `scripts/soak_compare.clj` | compares `run-sew-tests` result files | only `dual_process_soak.sh` | REMOVE |
| `scripts/verify_context_isolation.clj` | requires `scripts.run-sew-tests` (absent from PRF) | none | REMOVE |
| `scripts/forensic-run.sh` | uses the `:runner/sew` alias (absent from `deps.edn`) and suite `sew-reference-v1` | none | REMOVE |

## Remaining Sew-aware helpers

| Script | Sew coupling | Callers found | Decision and justification |
|---|---|---|---|
| `scripts/trace-solidity-verify`, `scripts/trace-solidity-sync.py` | Sew Solidity repo trace provenance; optional `requiring-resolve` of `resolver-sim.protocols.sew.io.trace-export` (inside a shell-run Clojure expression) | `docs/review/EF_REVIEW_GUIDE.md`, `docs/migration/review-package.md`, `reconcile.py` manifest | KEEP. Part of the EF review evidence path. Relocate the trace-export hook to Sew when that path is moved. |
| `scripts/audit_parallel_safety.clj`, `scripts/parallel_audit.clj`, `scripts/parallel_test_runner.clj` | Sew test lanes built on `scripts.run-sew-tests` and Sew scenario namespaces | `bb audit:parallel`, `scripts/test.sh` | KEEP. Live gate. The Sew lane definitions reference a namespace absent from PRF; relocate those lanes to Sew. |
| `scripts/test_run_root_staging.clj` | PRF-owned `PARALLEL_TEST_RUN_ROOT` staging checks (`scripts.parallel-test-runner`, collector). Its former `scripts.run-sew-tests` section is retired | `bb test:staging` | KEEP. Repaired in place: the dead Sew-runner section is removed; no Sew runner is referenced. Not moved here. |
| `scripts/notebook_inspect.clj` | Sew namespace alias map | `bb notebook-inspect` | RELOCATE candidate. Live task; the map is inspection-only. |
| `scripts/scenarios/probe-negative-yield.clj` | requires `resolver-sim.protocols.sew` | `docs/migration/review-package.md` only | RELOCATE. Sew-only probe; kept because the review package cites it. |
| `scripts/scenarios/run_invariants.clj` | requires the Sew invariant runner | `docs/migration/review-package.md` only | RELOCATE. Sew-only; kept because the review package cites it. |
| `scripts/scenarios/regenerate_goldens.clj` | looks up the `sew-v1` protocol from the registry and fails explicitly when absent | `bb regenerate-goldens` | KEEP. Live task that already fails closed without the application. |
| `scripts/scenarios/check_direct_writes.clj` | Sew accounting and registry symbols in the write-gate allowlist | `bb check:direct-writes`, `framework/test/.../check_direct_writes_test.clj` | KEEP. Live gate; the Sew symbols are data that could move with the Sew package. |
| `scripts/scenarios/layering_lint.clj` | forbids the `resolver-sim.protocols.sew.` prefix | `docs/migration/review-package.md` | KEEP. Boundary guard that enforces PRF does not depend on Sew. |
| `scripts/scenarios/generate_missing_traces.clj`, `scripts/scenarios/generate_state_machine_docs.clj` | load `sew/scenarios/catalog.edn` from the Sew package | `docs/migration/scenario-ownership.tsv` | KEEP. Handle both PRF and Sew catalogs; relocate the Sew half when the catalog moves. |
| `scripts/search_docs_sentinel/generate_missing_goldens.clj` | Sew replay | `docs/migration/consumer-coverage-mapping.tsv` | RELOCATE candidate. Golden generation for Sew scenarios. |
| `scripts/hash-parity-test.sh` | requires `resolver-sim.protocols.sew` (absent from PRF) | `docs/migration/extraction-status.md` | RELOCATE. Cannot run in PRF alone; kept because the extraction status cites it as a parity gate. |
| `scripts/sign-forensic-runner.sh`, `scripts/sign-forensic-runner.clj` | signs the `prf-runner-sew` jar; `.sh` hard-codes a personal workspace path | `docs/migration/extraction-status.md` | RELOCATE. Sew runner signing; the hard-coded path must be fixed or the script moved. |
| `scripts/conformance/conformance.sh`, `scripts/prf-runner/run-prf.sh` | default jar `target/prf-runner-sew-0.1.0-uber.jar`, which no `bb` task builds (only the `prf` and `prf-runnable` variants exist) | `.github/workflows/conformance.yml` | KEEP, flagged. The workflow comment says the Sew runner is a Sew CI concern. Residual risk: stale default jar. |
| `scripts/verify-ef-review-packet.sh` | checks `variant == "sew"` in the packet distribution | `docs/migration/extraction-status.md`, consumer coverage map | KEEP. EF review path; repaired under the extraction-remaining work. |
| `scripts/gen_release.clj`, `scripts/gen_fixtures.clj` | `sew-trace-equivalence` profile; `:protocol/sew` benchmark fixture | `framework/test/resolver_sim/conformance/release_test.clj` (gen_release); docs (gen_fixtures) | KEEP. The release test depends on `gen_release`. |
| `scripts/validate/validate_claim_registry.py` | loads the Sew runner extension's claim registry via Clojure | `scripts/test.sh` | KEEP. Live gate; relocate the Sew claims loader with Sew. |
| `scripts/reconcile.py` | Sew-repo receipts and the `sew-trace-equivalence` profile | `framework/src/resolver_sim/trace/conformance/reconcile_runner.clj`, `etc/trace-solidity-manifest.edn` | KEEP. Live conformance path. |
| `scripts/evidence/extract_scenario_artifacts.py` | generic Sew claimables keyed by workflow and recipient | `framework/test/resolver_sim/commands/scenario_extraction_parity_test.clj`, `scripts/evidence/consolidate_artifacts.py` | KEEP. Live, and covered by the extraction parity test. |
| `scripts/evidence/stamp_scenario_author.py` | none (stamps local traces and scenarios; the Sew part was already moved out) | none | KEEP, flagged. Zero callers, but not Sew-only, so not removed. Owner to decide. |
| `scripts/assurance-lab/create-active-policy.sh` | writes a `:sew` signer stanza in a generic trust policy template | none | KEEP, flagged. Zero callers, but generic operator tooling, not Sew-only. Owner to decide. |
| `scripts/assurance/verify_checkpoint.clj` | Sew checkpoint EDN ids | `bb.edn`, `docs/specs/PRF_EXECUTION_FOUNDATION_V1.md` | KEEP. Live verification of committed checkpoints. |
| `scripts/benchmark-clean-checkout.sh` | default benchmark `sew/sew-yield-shortfall-v1` | `evaluation/benchmarks/README.md` | KEEP. Parameterised by `$1`; relocate the default with Sew. |
| `scripts/portability-smoke-test.sh` | greps the uberjar for the `protocols/sew` package path | `.github/workflows/uberjar-build.yml`, `default_attestation.clj` | KEEP. Boundary check that Sew is absent from the PRF jar. |
| `tooling/dev/scenarios.clj` | `requiring-resolve` of Sew invariant scenarios and Sew replay | `tooling/dev/user.clj` | KEEP. REPL helper; the Sew lookups are lazy. Relocate `sew-replay-fn` with Sew. |
| `tooling/dev/pro_rata.clj` | `explain-sew-slash-allocation` requires Sew economics | `tooling/dev/REPL_GUIDE.md`, deployment baselines | KEEP. Historical path documented as such; relocate with Sew. |
| `tooling/dev/resolver_sim/db/explorer_seed.clj` | requires `resolver-sim.protocols.sew` | `bb explorer:seed`, `docs/notebooks/README.md` | KEEP. Approved explorer surface; needs `PRF_APPLICATION_ALIAS`. |

## Not classified individually

Files with only incidental Sew mentions (comments, sample ids, or example payloads, with no
executable Sew reference) are not listed: for example `scripts/forensic/*.py` (protocol
examples), `scripts/monte_carlo.sh`, `scripts/run_legacy_monte_carlo.sh`, `scripts/gen_*`
text, and the `scripts/check_doc_links.py` cross-repo link list.

## Findings

- No `:with-sew` alias exists in `bb.edn` or `deps.edn`, so that candidate is stale.
- `protocols_src/` has no `resolver_sim/protocols/sew` directory. Every script that requires a
  Sew namespace therefore cannot run in PRF alone; they can run only in a Sew checkout.
- The Sew-runner jar (`prf-runner-sew`) is not built by any `bb` task in this repository.
