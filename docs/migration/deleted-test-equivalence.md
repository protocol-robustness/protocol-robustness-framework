# Deleted PRF tests: coverage equivalence with their Sew twins

Scope: the 19 PRF test files deleted in two commits of candidate 6, taken from the rebased history:

- `6ce592ed` `refactor(tests): delete unused PRF test copies identical to their Sew twins` (14 files: 13
  test namespaces and one support namespace).
- `81f0889c` `refactor(tests): delete PRF test copies superseded by Sew twins (wiring-only diffs)` (5 files; the
  commit that was `ef636935` before the rebase).

Method: for each file the deleted PRF version (`git show <commit>^:<path>`) was compared byte for byte
and by `deftest` name with the Sew twin at Sew `rb3/review`
(`sew-deletion-green-6` plus the boundary commit). Execution was checked by running the twins:
`extensions/sew-integration-tests` with `clojure -M:test <17 namespaces>` gave
**233 tests, 0 failures, 0 errors, 1 known-gap test excluded**; `extensions/sew-reference-validation`
with `clojure -M:test` gave 45 tests, 821 assertions, 0 failures, exit 0 (includes the replay-temporal
twin). Test names below are the names of the Clojure vars; counts of `deftest` forms differ from
the counts of interned vars where a name is defined twice (the later definition shadows the earlier
one, identically in the PRF copy and the twin) or a form sits in a `comment` block.

## Summary

| Result | Files |
|---|---|
| Byte-identical to the Sew twin, twin executed in the Sew integration run | 13 (plus 1 support namespace without tests) |
| Differs from the twin (assertion-level diff below), twin executed | 5 |
| Twin excluded as a known gap or not discovered | 1 deftest: `runner-test/test-repo-metadata` (uncovered in both repos pending `vcs-dirty-tristate`, see Gaps) |

## Gaps and flags (read first)

1. **`resolver-sim.benchmark.runner-test/test-repo-metadata` is uncovered pending `vcs-dirty-tristate`.**
   The PRF copy asserted that `repo/metadata` returns a boolean `:dirty?`. The Sew twin has the same
   deftest but it is listed in Sew `known-gaps.edn` (category `prf-defect`: `vcs/dirty?` returns
   `nil`, not `false`, on a clean working copy) and is excluded from the Sew run. A PRF copy was
   restored and run on a detached clean worktree of the rebased branch: it fails
   (`(boolean? nil)`), and it passes only in a dirty working copy. It is therefore **not** restored
   in PRF. Nothing runs it until the separate bookmark `vcs-dirty-tristate` (not merged here) lands;
   the Sew known-gap entry stays and should be removed together with that fix.
2. **`runner-test` was not wiring-only; resolved in rb3.** The generic part now runs in PRF and the
   Sew twin's changes were reviewed one by one:
   - PRF `framework/test/resolver_sim/benchmark/runner_test.clj` (restored, 31 tests / 115 assertions,
     passes without Sew, gated in `bb test:framework`) contains every deftest of the deleted file
     that does not need Sew packs, suites or the Sew replay, with the original text unchanged
     (only unused `:require`s and the helpers used solely by removed tests were dropped).
     Not carried to PRF because they need Sew: `test-pack-manifest-loading`, `test-benchmark-run-basic`,
     `test-benchmark-run-new-format`, `test-evidence-shape`, `test-suite-resolution`,
     `test-suite-resolution-in-adapter`, `registered-suite-supplies-an-explicit-execution-protocol`
     (all fail in PRF alone: Sew packs/suites absent) and
     `test-deterministic-replay-benchmark-produces-claim-results` (stubs `sew/replay-with-sew-protocol`).
     These stay in the Sew twin. `test-repo-metadata` see 1.
   - Sew twin assertion decisions:
     - `(= :file (:input/type %))` relaxed to `#{:file :classpath}`: **justified by the registry
       change** (Sew scenarios resolve as classpath resources of `sew-reference-validation`;
       verified: the strict assertion fails with `:type :classpath`). Tightened in the twin to
       exactly `:classpath`, which is stricter than the relaxed form.
     - Parallel-failure synchronisation (`CountDownLatch`): **not justified by the registry
       change**; the original un-latched version passes 6/6 repeats in PRF and 3/3 in the Sew twin.
       Original text restored in the twin.
     - Suite-count assertions widened (`:suite/sew-dispute-safety-v1` 65, `:suite/sew-yield-safety-v1`
       15, `:suite/prf-replay-v1` 65, extra `reference-validation-v1` row 3): additions that follow the
       explicit Sew registry; the original 65-count assertion is retained. Kept.
     - Registry/adapter arguments, `sew-packs/path`, `evaluation` resource path, and `Y06` to `S03`
       scenario-id strings in synthetic temp files: wiring only. Kept.
3. **`replay-temporal-test`:** in the deftest `temporal-outcome-is-kernel-not-finalized` the twin adds
   `:expected-errors [{:seq 3 :action "execute_pending_settlement" :error :appeal-window-not-expired}]` to the
   scenario input (twin comment: the rejection "is by design; declare it so the kernel outcome is :pass
   and only the expectations layer fails"). The three `is` assertions
   (`:fail`, `:expectation-mismatch`, `[:pass]` captured) are identical to the deleted PRF copy, but the
   PRF copy passed them without that declaration. That is an input change, not a wiring change,
   and suggests the kernel's handling of an undeclared rejected step differs from when the PRF copy
   was written. It needs a reviewer decision that the modified scenario still pins the same temporal
   boundary property. The other deftests differ only in `support/selected`/`support/replay-selected`
   (explicit Sew operation selection).
4. **`certification-claims-test` / `certification-verification-test`:** the stubs became more
   permissive (`(fn [_scenario _opts])` to `(fn [& _])`, `(fn [_world])` to `(fn [& _])`) and the
   twin passes extra runner options (`:scenario-output-dir`, `:benchmark/executable-artifact-root`).
   No `is` assertion changed.
5. **Shadowed deftests (pre-existing, identical in the PRF copy):** `theory-test/test-before-trace-scope`
   and `runner-test/test-hash-stability` are each defined twice; the first definition never runs.
   Not changed here.
6. `scenario-cli-parity-test`: the PRF copy ran `bb run:scenario` and the JAR path into two run
   roots; the twin runs both legs through Sew's host entry (`protocols.sew.host`) into one run root
   (claim ids are content-addressed over the run root path) and adds `(is (some? bb-contract))` and
   `(is (some? jar-contract))`. The contract comparison assertions are unchanged.
   **Weaker in one respect:** the Sew twin no longer launches the `bb run:scenario` task (it runs
   `clojure.main` against `protocols.sew.host`), and the scenario changed from
   `S-DR-084-evidence-after-settlement-rejected` to `Y01_vault-shared-liquidity` (the S-DR scenarios
   are Sew-owned). The bb task wiring is therefore not covered by any test. A PRF-side replacement
   was investigated and not added: at the baseline (`aa44b051`) `bb run:scenario` already fails in
   PRF's own tree for both `S-DR-084` and `Y01` (`resolver_sim/io/scenario_runner` is not on the bb
   classpath), so such a test would fail on baseline and on this candidate alike. Classification:
   existing-baseline; recorded as a proposed exception, pending an owner decision on whether PRF's
   `run:scenario` task should be repaired separately.
7. Discovery: every twin namespace is listed in `extensions/sew-integration-tests/moved-namespaces.txt`
   (the runner's discovery list) except `replay-temporal-test`, which is run by
   `extensions/sew-reference-validation`'s own runner
   (`reference_validation_test_runner.clj`, which `scripts/test.sh` calls in Sew). Sew
   `scripts/test.sh` is the only place both run together; Sew CI (`.github/workflows/test.yml`)
   runs it. No other twin is excluded.

## Per file


### `resolver-sim.benchmark.research-observation-test` (`framework/test/resolver_sim/benchmark/research_observation_test.clj`, commit `6ce592ed`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/benchmark/research_observation_test.clj` (`resolver-sim.benchmark.research-observation-test`), byte-identical (SHA-256 prefix `173965d78d4c`).
- Discovery/execution: executed: Sew integration run, 6 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (6) versus twin (6): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `force-authorisation-scope-is-derived-from-the-executed-adjustment`, `forged-researcher-identity-with-another-governed-key-is-rejected`, `observation-aggregation-distinguishes-disagreement-from-different-subjects`, `same-execution-and-analysis-support-genuine-disagreement`, `two-governed-researchers-attest-to-the-exact-force-authorised-artifact`, `xtdb-observation-basis-commits-query-and-authoritative-cutpoint`.

### `resolver-sim.contract-model.replay.analysis-test` (`framework/test/resolver_sim/contract_model/replay/analysis_test.clj`, commit `6ce592ed`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/contract_model/replay/analysis_test.clj` (`resolver-sim.contract-model.replay.analysis-test`), byte-identical (SHA-256 prefix `3006438aa04c`).
- Discovery/execution: executed: Sew integration run, 3 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (3) versus twin (3): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `earliest-coexistence-point-yields-distinct-round-bonds`, `multiple-repeated-bond-groups-fails-closed`, `no-repeated-bond-group-fails-closed`.

### `resolver-sim.contract-model.replay-validation-test` (`framework/test/resolver_sim/contract_model/replay_validation_test.clj`, commit `6ce592ed`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/contract_model/replay_validation_test.clj` (`resolver-sim.contract-model.replay-validation-test`), byte-identical (SHA-256 prefix `4b1703571a6a`).
- Discovery/execution: executed: Sew integration run, 8 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (8) versus twin (8): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `accepts-mixed-number-and-instant-event-times`, `allows-population-metric-when-scope-declared`, `detects-regression-across-mixed-event-time-types`, `rejects-malformed-event-time-type`, `rejects-population-metric-in-trace-theory`, `rejects-unknown-theory-metric`, `requires-scenario-author-in-v1-1`, `strict-missing-telemetry-semantics`.

### `resolver-sim.db.telemetry-test` (`framework/test/resolver_sim/db/telemetry_test.clj`, commit `6ce592ed`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/db/telemetry_test.clj` (`resolver-sim.db.telemetry-test`), byte-identical (SHA-256 prefix `67da55338400`).
- Discovery/execution: executed: Sew integration run, 7 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (7) versus twin (7): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `dummy-summarise-batch-shape`, `test-event-records-shape`, `test-outcome-record-divergence-fields`, `test-outcome-record-field-mapping`, `test-record-trial-nil-ds`, `test-store-nil-ds-reads`, `test-summarise-batch`.

### `resolver-sim.db.temporal-test` (`framework/test/resolver_sim/db/temporal_test.clj`, commit `6ce592ed`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/db/temporal_test.clj` (`resolver-sim.db.temporal-test`), byte-identical (SHA-256 prefix `623b478b4be3`).
- Discovery/execution: executed: Sew integration run, 4 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (4) versus twin (4): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `build-records-shape`, `record-temporal-run-nil-ds`, `record-temporal-run-rejects-decreasing-valid-time`, `summary-helpers`.

### `resolver-sim.evidence.phase3-test` (`framework/test/resolver_sim/evidence/phase3_test.clj`, commit `6ce592ed`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/evidence/phase3_test.clj` (`resolver-sim.evidence.phase3-test`), byte-identical (SHA-256 prefix `a85a769851df`).
- Discovery/execution: executed: Sew integration run, 15 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (15) versus twin (15): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `test-cap-field-adds-qualified-keyword`, `test-cap-field-omits-nil`, `test-cap-field-rejects-unqualified-keyword`, `test-cap-fields-adds-multiple`, `test-capture-with-prebuilt-evidence`, `test-deterministic-evidence-hash-chain`, `test-deterministic-hash-differs-for-different-inputs`, `test-deterministic-hash-with-intent`, `test-evidence-base-creates-minimal-record`, `test-evidence-completeness-validates-fraud-slash-chain`, `test-finalize-evidence-adds-hash`, `test-fraud-slash-evidence-builder-flow`, `test-hash-changes-when-fields-change`, `test-require-fields-passes-for-complete-core`, `test-require-fields-throws-for-incomplete-core`.

### `resolver-sim.evidence.staged-capture-test` (`framework/test/resolver_sim/evidence/staged_capture_test.clj`, commit `6ce592ed`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/evidence/staged_capture_test.clj` (`resolver-sim.evidence.staged-capture-test`), byte-identical (SHA-256 prefix `3a37f709ecac`).
- Discovery/execution: executed: Sew integration run, 4 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (4) versus twin (4): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `public-sew-actions-can-use-an-isolated-staging-backend`, `sealed-capture-is-immutable-and-content-addressed`, `staged-preparation-matches-normal-capture-before-chain-injection`, `staged-root-commits-record-order-and-persists-unlinked`.

### `resolver-sim.logging-test` (`framework/test/resolver_sim/logging_test.clj`, commit `6ce592ed`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/logging_test.clj` (`resolver-sim.logging-test`), byte-identical (SHA-256 prefix `f3e83d34efd7`).
- Discovery/execution: executed: Sew integration run, 5 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (5) versus twin (5): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `context-merging-works`, `logging-does-not-alter-replay-output`, `logging-never-throws`, `missing-logger-is-safe`, `with-timing-emits-duration`.

### `resolver-sim.scenario.equilibrium-test` (`framework/test/resolver_sim/scenario/equilibrium_test.clj`, commit `6ce592ed`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/scenario/equilibrium_test.clj` (`resolver-sim.scenario.equilibrium-test`), byte-identical (SHA-256 prefix `b2ab1e780af3`).
- Discovery/execution: executed: Sew integration run, 85 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (88) versus twin (88): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `anonymous-research-verification-does-not-require-attestation`, `declared-execution-horizon-gates-single-trace-dispatch`, `single-trace-descriptor-passes-through-to-validator`, `test-backward-induction-evaluation-mode-in-output`, `test-backward-induction-mode-vs-forward-single-node`, `test-backward-induction-terminal-deviation-uses-pre-wealth`, `test-backward-induction-two-node-pass`, `test-bne-always-inconclusive`, `test-bounded-nash-diagnostic-is-nash-label-only`, `test-bounded-public-state-epsilon-spe-fail-deviation`, `test-bounded-public-state-epsilon-spe-inconclusive-no-proper-subgames`, `test-bounded-public-state-epsilon-spe-pass`, `test-budget-balance-fail`, `test-budget-balance-not-applicable-non-terminal`, `test-budget-balance-not-applicable-open-disputes`, `test-budget-balance-pass`, `test-cancellation-dominance-fail`, `test-cancellation-dominance-inconclusive-no-cancel-nodes`, `test-cancellation-dominance-pass`, `test-claim-tier-deviation-bundle-gating`, `test-collusion-resistance-fail`, `test-collusion-resistance-inconclusive`, `test-collusion-resistance-pass`, `test-dominant-strategy-fail-attack-success`, `test-dominant-strategy-fail-invariant-violation`, `test-dominant-strategy-inconclusive-no-attacks`, `test-dominant-strategy-pass`, `test-empirical-strategy-dominance-is-dominant-label-only`, `test-evaluate-equilibrium-all-pass`, `test-evaluate-equilibrium-fail-propagates`, `test-evaluate-equilibrium-includes-provenance`, `test-evaluate-equilibrium-strict-attestation-gating`, `test-evaluate-equilibrium-strict-valid-time-gating`, `test-evaluate-equilibrium-trust-mode-integration-matrix`, `test-expected-future-earnings-model`, `test-force-refund-path-integrity-fail`, `test-force-refund-path-integrity-pass`, `test-incentive-compat-claim-tier-does-not-gate-payoff-property`, `test-incentive-compat-fail-attack-success`, `test-incentive-compat-fail-funds-lost`, `test-incentive-compat-fail-offending-metrics-present`, `test-incentive-compat-inconclusive-no-adversarial`, `test-incentive-compat-observed-includes-incentive-margin`, `test-incentive-compat-pass-adversarial-rejected`, `test-individual-rationality-fail-funds-lost`, `test-individual-rationality-fail-negative-payoff`, `test-individual-rationality-inconclusive`, `test-individual-rationality-pass-with-ledger`, `test-individual-rationality-threads-definition-root`, `test-nash-fail-attack-success`, `test-nash-inconclusive-no-attacks`, `test-nash-pass`, `test-pending-lifecycle-integrity`, `test-pro-rata-fairness-fail-imbalance`, `test-pro-rata-fairness-inconclusive-no-shortfall`, `test-pro-rata-fairness-pass-conservation-holds`, `test-profile-matrix-all-pass`, `test-profile-matrix-conservative-also-fails`, `test-profile-matrix-min-profile-required-identification`, `test-profile-matrix-runner-basic`, `test-profile-matrix-validator-dispatches`, `test-profile-matrix-validator-no-profiles-inconclusive`, `test-redistribution-fairness-fail-iteration-limit`, `test-redistribution-fairness-fail-negative-allocations`, `test-redistribution-fairness-inconclusive-no-redistribution`, `test-redistribution-fairness-pass-clean`, `test-reputation-concept-dispatches`, `test-reputation-min-required-penalty-emitted`, `test-reputation-no-double-counting-stake-loss`, `test-reputation-no-slash-equals-terminal-realized`, `test-reputation-slash-detected-penalty-applied`, `test-reputation-stake-withdrawal-not-slash`, `test-reputation-wrong-actor-not-penalized`, `test-reputation-zero-penalty-matches-terminal-realized`, `test-resolve-utility-profile-keyword`, `test-resolve-utility-profile-map-passthrough`, `test-resolve-utility-profile-nil-returns-nil`, `test-resolve-utility-profile-unknown-throws`, `test-spe-config-threading-from-theory`, `test-spe-counterexamples-on-fail`, `test-spe-observed-includes-phase-f-g-h-i-j-l-fields`, `test-spe-proof-sketch-emitted`, `test-spe-proof-sketch-method-section-and-memoization-line`, `test-spe-result-vocab-pass`, `test-stake-flow-conservation`, `test-subgame-perfect-equilibrium`, `test-trace-conditioned-epsilon-spe-is-spe-label-only`, `test-unknown-property-inconclusive`.

### `resolver-sim.scenario.projection-test` (`framework/test/resolver_sim/scenario/projection_test.clj`, commit `6ce592ed`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/scenario/projection_test.clj` (`resolver-sim.scenario.projection-test`), byte-identical (SHA-256 prefix `2077d57133c8`).
- Discovery/execution: executed: Sew integration run, 11 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (11) versus twin (11): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `test-negative-payoff-count-ignores-nil-replay-metric`, `test-negative-payoff-count-ignores-replay-metric-override`, `test-trace-end-projection-coalition-net-profit`, `test-trace-end-projection-escalation-summary`, `test-trace-end-projection-includes-financial-loss`, `test-trace-end-projection-includes-yield-routing-topology`, `test-trace-end-projection-money-movement-summary`, `test-trace-end-projection-multi-token`, `test-trace-end-projection-open-dispute`, `test-trace-end-projection-payoff-ledger-v1`, `test-trace-end-projection-terminal-world`.

### `resolver-sim.scenario.theory-test` (`framework/test/resolver_sim/scenario/theory_test.clj`, commit `6ce592ed`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/scenario/theory_test.clj` (`resolver-sim.scenario.theory-test`), byte-identical (SHA-256 prefix `3c5cf0d5ae56`).
- Discovery/execution: executed: Sew integration run, 10 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (11) versus twin (11): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `test-after-trace-scope`, `test-after-trace-scope-correction`, `test-before-trace-scope`, `test-before-trace-scope-correction`, `test-metric-key-multi-segment`, `test-state-predicate-missing-query`, `test-suite-theory-engine`, `test-three-way-model`, `test-try-number-decimal`, `test-try-number-error-handling`.

### `resolver-sim.state.workbench-test` (`framework/test/resolver_sim/state/workbench_test.clj`, commit `6ce592ed`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/state/workbench_test.clj` (`resolver-sim.state.workbench-test`), byte-identical (SHA-256 prefix `bc04610e1386`).
- Discovery/execution: executed: Sew integration run, 4 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (4) versus twin (4): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `classification-preserves-state-model-boundaries`, `custody-authority-and-independent-assurance`, `semantic-diff-is-append-aware-and-region-aware`, `transition-lineage-keeps-time-and-representations-separate`.

### `resolver-sim.stochastic.oracle-fixture-exhaustion-test` (`framework/test/resolver_sim/stochastic/oracle_fixture_exhaustion_test.clj`, commit `6ce592ed`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/stochastic/oracle_fixture_exhaustion_test.clj` (`resolver-sim.stochastic.oracle-fixture-exhaustion-test`), byte-identical (SHA-256 prefix `d04a08748dbd`).
- Discovery/execution: executed: Sew integration run, 5 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (5) versus twin (5): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `collect-warnings-repeat-last-evidence-quality`, `fixed-roll-cycle-exhaustion-test`, `fixed-roll-repeat-last-exhaustion-test`, `mc-trial-surfaces-exhaustion-warnings`, `replay-ignores-oracle-fixture-exhaustion-test`.

### `resolver-sim.testing.scenario-builder` (`framework/test/resolver_sim/testing/scenario_builder.clj`, commit `6ce592ed`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/testing/scenario_builder.clj` (`resolver-sim.testing.scenario-builder`), byte-identical (SHA-256 prefix `c81dd6a14f9a`).
- Discovery/execution: support namespace with no `deftest`; loaded by twins that require it.
- deftests in the deleted PRF file (0) versus twin (0): missing in twin: none; added in twin: none.

### `resolver-sim.benchmark.certification-claims-test` (`framework/test/resolver_sim/benchmark/certification_claims_test.clj`, commit `81f0889c`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/benchmark/certification_claims_test.clj` (`resolver-sim.benchmark.certification-claims-test`), **differs** (14 diff lines).
- Discovery/execution: executed: Sew integration run, 9 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (9) versus twin (9): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `certification-commits-claim-fields`, `changing-a-claim-outcome-changes-the-certification`, `changing-the-required-claim-set-changes-the-certification`, `empty-claim-selection-is-fail-closed`, `extra-unexpected-claim-changes-the-certification`, `identical-claims-produce-identical-certification`, `missing-required-claim-changes-the-certification`, `run-benchmark-binds-claims-into-certification`, `scenario-scoped-claim-mutation-changes-the-certification`.

Differing lines (`-` PRF deleted version, `+` Sew twin):

```diff
+            [resolver-sim.test-support.sew-packs :as sew-packs]
+            [resolver-sim.protocols.sew.suites :as sew-suites]
-                  sew/replay-with-sew-protocol (fn [_scenario _opts]
+                  sew/replay-with-sew-protocol (fn [& _]
-                  sew-inv/check-all (fn [_world] {:results {}})]
-      (let [evidence (runner/run-benchmark "evaluation/benchmarks/packs/prf-core/deterministic-replay-v1.edn")
+                  sew-inv/check-all (fn [& _] {:results {}})]
+      (let [evidence (runner/run-benchmark (sew-packs/path "deterministic-replay-v1.edn")
+                                             (sew-suites/adapter)
+                                             {:scenario-output-dir (str (java.nio.file.Files/createTempDirectory "cert-bench-" (make-array java.nio.file.attribute.FileAttribute 0)))
+                                              :benchmark/executable-artifact-root
+                                              "sha256:2222222222222222222222222222222222222222222222222222222222222222"})
```

### `resolver-sim.benchmark.certification-verification-test` (`framework/test/resolver_sim/benchmark/certification_verification_test.clj`, commit `81f0889c`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/benchmark/certification_verification_test.clj` (`resolver-sim.benchmark.certification-verification-test`), **differs** (14 diff lines).
- Discovery/execution: executed: Sew integration run, 17 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (17) versus twin (17): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `all-invariants-pass-tampering-fails-verification`, `claim-outcome-policy-is-committed-not-implicit`, `duplicate-permitted-required-claim-outcomes-remain-valid`, `duplicate-required-claim-with-failing-outcome-fails-closure`, `extra-unexpected-claim-fails-verification`, `fg-certification-hash-tampering-fails-verification`, `invariant-summary-tampering-fails-verification`, `missing-evidence-hash-fails-closed`, `rebinding-a-different-certification-fails-closed`, `removing-a-required-claim-fails-verification`, `required-claim-with-nil-outcome-fails-closure`, `run-benchmark-bundle-is-verifiable`, `scenario-count-tampering-fails-verification`, `tampering-a-claim-outcome-fails-verification`, `verification-is-deterministic`, `verifies-a-committed-bundle`, `verify-fail-closed-gate-throws`.

Differing lines (`-` PRF deleted version, `+` Sew twin):

```diff
+            [resolver-sim.test-support.sew-packs :as sew-packs]
+            [resolver-sim.protocols.sew.suites :as sew-suites]
-                  sew/replay-with-sew-protocol (fn [_scenario _opts]
+                  sew/replay-with-sew-protocol (fn [& _]
-                  sew-inv/check-all (fn [_world] {:results {}})]
-      (let [evidence (runner/run-benchmark "evaluation/benchmarks/packs/prf-core/deterministic-replay-v1.edn")
+                  sew-inv/check-all (fn [& _] {:results {}})]
+      (let [evidence (runner/run-benchmark (sew-packs/path "deterministic-replay-v1.edn")
+                                             (sew-suites/adapter)
+                                             {:scenario-output-dir (str (java.nio.file.Files/createTempDirectory "cert-bench-" (make-array java.nio.file.attribute.FileAttribute 0)))
+                                              :benchmark/executable-artifact-root
+                                              "sha256:2222222222222222222222222222222222222222222222222222222222222222"})
```

### `resolver-sim.benchmark.runner-test` (`framework/test/resolver_sim/benchmark/runner_test.clj`, commit `81f0889c`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/benchmark/runner_test.clj` (`resolver-sim.benchmark.runner-test`), **differs** (79 diff lines).
- Discovery/execution: executed: Sew integration run, 40 test vars, **1 excluded as known gap** (test-repo-metadata), 0 failures. After rb3 the 31 generic tests also run in PRF alone (see Gaps item 2); the diff below is the original deletion diff, and the `:file`/`:classpath` and `CountDownLatch` hunks have been resolved as described there.
- deftests in the deleted PRF file (41) versus twin (41): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `artifact-manifest-collision-semantics`, `canonical-benchmark-run-rejects-an-unclassified-manifest`, `canonical-workers-never-fall-back-to-the-mutable-protocol-registry`, `claim-evaluation-failure-is-structured-fail-closed`, `claim-evaluation-success-passthrough`, `claim-registry-input-returns-nil-when-file-unreadable`, `execution-plan-chunking-is-deterministic-and-non-semantic`, `execution-plan-reconciliation-rejects-divergent-results`, `execution-plan-reconciliation-restores-frozen-order`, `executor-bounded-parallelism-with-real-overlap`, `executor-completion-order-never-becomes-canonical-order`, `executor-parallelism-and-chunking-yield-identical-canonical-results`, `executor-quiescence-failure-prevents-normal-success`, `executor-serial-mode-never-exceeds-one-in-flight`, `executor-worker-failure-cancels-outstanding-and-quiesces`, `frozen-plan-inputs-are-immutable-worker-sources`, `lane-incompatible-exclusive-protocols-never-overlap`, `lane-safe-executions-overlap-despite-exclusive-present`, `normalize-runtime-values-preserves-noncanonical-map-keys-canonically`, `protocol-runner-capability-requires-its-post-invariant-capability`, `publication-move-failure-is-not-completed`, `publication-rehashes-canonical-destinations`, `registered-suite-supplies-an-explicit-execution-protocol`, `run-manifest-retains-execution-and-persisted-evidence-roots`, `scenario-output-packages-are-isolated-per-execution`, `staged-divergence-fails-before-publication`, `test-attestation`, `test-benchmark-run-basic`, `test-benchmark-run-new-format`, `test-deterministic-replay-benchmark-produces-claim-results`, `test-evidence-shape`, `test-hash-stability`, `test-hashing-determinism`, `test-malformed-manifest`, `test-pack-manifest-loading`, `test-repo-metadata`, `test-share-summary`, `test-share-summary-rejects-scenario-only-active-readiness`, `test-suite-resolution`, `test-suite-resolution-in-adapter`.

Differing lines (`-` PRF deleted version, `+` Sew twin):

```diff
-  (:require [clojure.test :refer [deftest is testing]]
+  (:require [resolver-sim.test-support.sew-packs :as sew-packs]
+            [clojure.test :refer [deftest is testing]]
+            [resolver-sim.protocols.sew.suites :as sew-suites]
-        scenario-file (java.io.File. root "Y06_multi-party-pro-rata-shortfall.edn")
+        scenario-file (java.io.File. root "S03_dr3-dispute-refund.edn")
-                "{:scenario-id \"Y06\" :protocol \"sew-v1\" :model-params {:rate 0.1}}")
+                "{:scenario-id \"S03\" :protocol \"sew-v1\" :model-params {:rate 0.1}}")
-        _ (spit missing-protocol-file "{:scenario-id \"Y06\"}")
+        _ (spit missing-protocol-file "{:scenario-id \"S03\"}")
-        descriptor (execution-identity/descriptor source {:scenario-id "Y06" :protocol "sew-v1"} 0)
+        descriptor (execution-identity/descriptor source {:scenario-id "S03" :protocol "sew-v1"} 0)
-                           (execution-identity/descriptor source {:scenario-id "Y06"} 0)
+                           (execution-identity/descriptor source {:scenario-id "S03"} 0)
-        (let [base {:scenario-id "Y06" :protocol "sew-v1" :seed 7
+        (let [base {:scenario-id "S03" :protocol "sew-v1" :seed 7
-            plan (runner/build-execution-plan manifest [source])
+            plan (runner/build-execution-plan manifest [source] (sew-suites/registry))
-                          [source])
+                          [source] (sew-suites/registry))
-    (is (= 65 (count (suites/suite-paths :suite/prf-replay-v1)))
+    (is (= 65 (count (suites/suite-paths (sew-suites/registry) :suite/sew-dispute-safety-v1)))
+        ":suite/sew-dispute-safety-v1 should resolve to 65 dispute-resolution scenarios")
+    (is (= 15 (count (suites/suite-paths (sew-suites/registry) :suite/sew-yield-safety-v1)))
+        ":suite/sew-yield-safety-v1 should resolve to 15 yield scenarios")
+    (is (= 65 (count (suites/suite-paths (sew-suites/registry) :suite/prf-replay-v1)))
-    (is (nil? (suites/suite-paths :suite/non-existent))
+    (is (nil? (suites/suite-paths (sew-suites/registry) :suite/non-existent))
-            [["evaluation/benchmarks/packs/prf-core/deterministic-replay-v1.edn"
-              :suite/prf-replay-v1 65]]]
+            [[(sew-packs/path "deterministic-replay-v1.edn")
+              :suite/prf-replay-v1 65]
+             [(.getPath (io/file "../../packages/sew-protocol-model/resources/benchmarks/packs/sew/protocol-robustness-v0.edn"))
+              :suite/reference-validation-v1 3]]]
-            paths (suites/suite-paths suite-kw)]
+            paths (suites/suite-paths (sew-suites/registry) suite-kw)]
-      (let [manifest-path "evaluation/benchmarks/packs/prf-core/force-authorisation-custody-v1.edn"
-            evidence (runner/run-benchmark manifest-path runner/default-adapter
+      (let [manifest-path (sew-packs/path "force-authorisation-custody-v1.edn")
+            evidence (runner/run-benchmark manifest-path (sew-suites/adapter)
-      (let [manifest-path "evaluation/benchmarks/packs/prf-core/force-authorisation-custody-v1.edn"
-            evidence (runner/run-benchmark manifest-path runner/default-adapter
+      (let [manifest-path (sew-packs/path "force-authorisation-custody-v1.edn")
+            evidence (runner/run-benchmark manifest-path (sew-suites/adapter)
-    (let [manifest (edn/read-string (slurp "evaluation/benchmarks/packs/prf-core/force-authorisation-custody-v1.edn"))
-          adapter runner/default-adapter
+    (let [manifest (edn/read-string (slurp (sew-packs/path "force-authorisation-custody-v1.edn")))
+          adapter (sew-suites/adapter)
-      (is (every? #(= :file (:input/type %)) scenarios)
-          "All scenarios should be file-backed input sources")))
+      (is (every? #(#{:file :classpath} (:input/type %)) scenarios)
+          "All scenarios should be file- or classpath-backed input sources")))
-    (let [old-manifest {:scenario-suites ["evaluation"]}
-          adapter runner/default-adapter
+    (let [old-manifest {:scenario-suites [(.getPath (io/file (.toURI (io/resource "evaluation"))))]}
+          adapter (sew-suites/adapter)
-                      "evaluation/benchmarks/packs/prf-core/force-authorisation-custody-v1.edn"
-                      runner/default-adapter
+                      (sew-packs/path "force-authorisation-custody-v1.edn")
+                      (sew-suites/adapter)
-                        "evaluation/benchmarks/packs/prf-core/deterministic-replay-v1.edn"
-                        runner/default-adapter
+                        (sew-packs/path "deterministic-replay-v1.edn")
+                        (sew-suites/adapter)
+          ;; Deterministic synchronisation: the failing execution throws only
+          ;; once the other parallel workers are in flight (bounded wait), and
+          ;; the other workers stay blocked until the test releases them, so
+          ;; the worker pool is saturated when the failure happens.
+          in-flight (java.util.concurrent.CountDownLatch. 3)
-                        (when (= ordinal 1)
-                          (throw (ex-info "boom" {:ordinal ordinal})))
-                        (deref gate 10000 nil)
+                        (if (= ordinal 1)
+                          (do (.await in-flight 10 java.util.concurrent.TimeUnit/SECONDS)
+                              (throw (ex-info "boom" {:ordinal ordinal})))
+                          (do (.countDown in-flight)
+                              (deref gate 10000 nil)))
```

### `resolver-sim.commands.scenario-cli-parity-test` (`framework/test/resolver_sim/commands/scenario_cli_parity_test.clj`, commit `81f0889c`)

- Twin: `extensions/sew-integration-tests/test/resolver_sim/commands/scenario_cli_parity_test.clj` (`resolver-sim.commands.scenario-cli-parity-test`), **differs** (46 diff lines).
- Discovery/execution: executed: Sew integration run, 1 test vars, none excluded, 0 failures.
- deftests in the deleted PRF file (1) versus twin (1): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `bb-and-jar-dispatch-produce-equivalent-completed-bundles`.

Differing lines (`-` PRF deleted version, `+` Sew twin):

```diff
-  "End-to-end parity contract for the public BB and JAR-dispatch scenario paths."
+  "End-to-end parity contract for the public command path (the one `bb
+   run:scenario` launches) and the JAR-dispatch path. Moved from PRF: running a
+   scenario needs an application scenario runner, which Sew supplies, so both
+   legs run on this extension's classpath."
-            [clojure.test :refer [deftest is]]))
+            [clojure.test :refer [deftest is]]
+            [resolver-sim.test-support.prf-data :as prf-data]))
-(def ^:private scenario "evaluation/scenarios/edn/Y01_vault-shared-liquidity.edn")
+(def ^:private scenario (prf-data/path "evaluation/scenarios/edn/Y01_vault-shared-liquidity.edn"))
+
+(def ^:private java-cmd
+  (str (System/getProperty "java.home") "/bin/java"))
+
+(def ^:private classpath (System/getProperty "java.class.path"))
+
+(defn- clojure-main [& args]
+  (apply shell/sh java-cmd "-cp" classpath "clojure.main" args))
-  (let [bb-root (temp-root "scenario-bb-")
-        jar-root (temp-root "scenario-jar-")
-        jar-expression (str "(require (quote resolver-sim.cli.dispatch)) "
-                            "(System/exit (resolver-sim.cli.dispatch/run "
-                            "[\"run-scenario\" \"" scenario "\" \"--run-root\" \"" jar-root "\"]))")]
+  ;; Both legs write to the same run-root path, one after the other. Claim and
+  ;; evidence artifact ids are content-addressed over content that embeds the
+  ;; run-root path, so equivalent runs only produce identical ids at one path.
+  (let [root (temp-root "scenario-parity-")
+        jar-expression (str "(require (quote resolver-sim.protocols.sew.host)) "
+                            "(System/exit (resolver-sim.protocols.sew.host/run-cli "
+                            "[\"run-scenario\" \"" scenario "\" \"--run-root\" \"" root "\"]))")]
-      (let [bb-result (shell/sh "bb" "run:scenario" scenario "--run-root" bb-root)
-            jar-result (shell/sh "clojure" "-M" "-e" jar-expression)
-            bb-contract (bundle-contract bb-root)
-            jar-contract (bundle-contract jar-root)]
+      (let [bb-result (clojure-main "-m" "resolver-sim.protocols.sew.host" "run-scenario-only" scenario "--run-root" root)
+            bb-contract (when (.isFile (io/file root "completion.json")) (bundle-contract root))
+            _ (delete-tree! root)
+            jar-result (clojure-main "-e" jar-expression)
+            jar-contract (when (.isFile (io/file root "completion.json")) (bundle-contract root))]
+        (is (some? bb-contract))
+        (is (some? jar-contract))
-        (delete-tree! bb-root)
-        (delete-tree! jar-root)))))
+        (delete-tree! root)))))
```

### `resolver-sim.contract-model.replay-temporal-test` (`framework/test/resolver_sim/contract_model/replay_temporal_test.clj`, commit `81f0889c`)

- Twin: `extensions/sew-reference-validation/test/resolver_sim/protocols/sew/replay_temporal_test.clj` (`resolver-sim.protocols.sew.replay-temporal-test`), **differs** (37 diff lines).
- Discovery/execution: executed: `extensions/sew-reference-validation` `clojure -M:test` (45 tests total, 0 failures).
- deftests in the deleted PRF file (17) versus twin (17): missing in twin: none; added in twin: none.
- Name-for-name mapping (PRF deftest = Sew twin deftest): `advance-world-time-helper`, `advance-world-time-rejects-regression`, `clock-guard-rejects-when-temporal-disabled`, `epoch-second-rejects-unsupported-type`, `instant-deadline-policy`, `sew-appeal-window-rule-triggers-via-replay`, `temporal-final-outcome-expected-error-mismatch-persists-fail`, `temporal-final-outcome-expected-error-satisfied-persists-pass`, `temporal-final-outcome-nominal-pass-persists-pass`, `temporal-final-outcome-ordinary-failure-persists-fail`, `temporal-outcome-is-kernel-not-finalized`, `temporal-rule-context-extension`, `temporal-rule-instant-support`, `temporal-rule-invalid-time-rejected`, `temporal-rule-metadata-propagates-to-trace-artifact`, `temporal-rule-regression-rejected`, `time-evidence-schema-version-reflects-terminal-context`.

Differing lines (`-` PRF deleted version, `+` Sew twin):

```diff
-(ns resolver-sim.contract-model.replay-temporal-test
+(ns resolver-sim.protocols.sew.replay-temporal-test
-            [resolver-sim.time.context :as time-ctx]
-            [resolver-sim.protocols.sew.io.trace-export :as trace-export]))
+            [resolver-sim.protocols.sew.io.trace-export :as trace-export]
+            [resolver-sim.protocols.sew.replay-support :as support]
+            [resolver-sim.time.context :as time-ctx]))
-                     (proto/init-world sew/protocol scenario)
+                     (proto/init-world sew/protocol (support/selected scenario))
-                     (proto/init-world sew/protocol scenario)
+                     (proto/init-world sew/protocol (support/selected scenario))
-                     (proto/init-world sew/protocol scenario)
+                     (proto/init-world sew/protocol (support/selected scenario))
-                     (proto/init-world sew/protocol scenario)
+                     (proto/init-world sew/protocol (support/selected scenario))
-                     (proto/init-world sew/protocol scenario)
+                     (proto/init-world sew/protocol (support/selected scenario))
-          result      (sew/replay-with-sew-protocol scenario)
+          result      (support/replay-selected scenario)
-          at-deadline (sew/replay-with-sew-protocol
+          at-deadline (support/replay-selected
-          result  (sew/replay-with-sew-protocol scenario)
+          result  (support/replay-selected scenario)
-          result   (replay/replay-events sew/protocol scenario
+          result   (replay/replay-events sew/protocol (support/selected scenario)
-          result   (replay/replay-events sew/protocol scenario
+          result   (replay/replay-events sew/protocol (support/selected scenario)
-          result   (replay/replay-events sew/protocol scenario
+          result   (replay/replay-events sew/protocol (support/selected scenario)
+          ;; The appeal-window rejection at seq 3 is by design; declare it so the
+          ;; kernel outcome is :pass and only the expectations layer fails.
+                          :expected-errors [{:seq 3 :action "execute_pending_settlement"
+                                             :error :appeal-window-not-expired}]
-          result (replay/replay-events sew/protocol scenario
+          result (replay/replay-events sew/protocol (support/selected scenario)
```
