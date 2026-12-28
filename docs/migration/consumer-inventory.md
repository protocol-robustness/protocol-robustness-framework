# Consumer inventory: replay and CLI interface changes

Scope: the interface changes made while removing lazy Sew loading from PRF
(`docs/migration/extraction-status.md`, step 6) and the removal of Sew-owned
benchmark packs. Searched at PRF `rb3/review` (candidate 6 plus the boundary commit) and Sew
`rb3/review` (`sew-deletion-green-6` plus the boundary commit), covering `framework/`,
`scripts/`, `bb.edn`, `deps.edn`, `.github/workflows/`, `docs/`, Sew `extensions/`,
`packages/`, `scripts/` and `.github/workflows/`. Old behaviour is the
`integration-dev` baseline (`aa44b051`).

"Published" means a contract an outside caller can reach without editing PRF: the CLI
command and benchmark ids, the `cli.dispatch/run` entry point and the documented
`bb` tasks. Clojure vars are consumed by Sew as a git dependency pinned by SHA, so a
var-level change reaches Sew only when it repins.

## Table

| Symbol / contract | Old behaviour | New behaviour | Consumers found | Migrated? | Evidence |
|---|---|---|---|---|---|
| `cli.dispatch/run` | `[args]`; handlers see no host data | `[args]` unchanged; `[args host-opts]` adds `:host/opts` to the handler options | PRF: `cli.main` (1-arg), about 40 PRF test calls (1-arg), `commands.backstop`/`registry_validate` (dispatch-command, unchanged). Sew: `protocols.sew.host/run-cli` (2-arg), `protocol_commands_test` (18 calls, 1-arg, no sew-v1 scenario run) | yes (Sew host entry uses 2-arg; 1-arg callers unaffected) | `git diff aa44b051 HEAD -- framework/src/resolver_sim/cli/dispatch.clj`; Sew `scenario_cli_parity_test` |
| `commands.scenario/run-argv` | `[args]` | `[args]` unchanged; `[args host-opts]`; `host-opts` merged into the run context. A `sew-v1` replay with no builder now throws | PRF: `verify_test`, `research_withdrawal_test` (1-arg, non-sew protocols); `scenario/run` (reads `:host/opts`). Sew: `protocols.sew.host/run-scenario-main` | yes | `scenario_cli_parity_test` runs both legs through `protocols.sew.host` |
| `commands.scenario/run-main!` | did not exist (`-main` called `System/exit` itself) | new `[args host-opts]`; prints, returns the result, does not exit. `-main` still exits and passes no host options | Sew `protocols.sew.host` | yes | `protocols.sew.host/-main` |
| `commands.scenario/-main` (`bb run:scenario`, `bb.edn:50`) | ran any scenario; sew-v1 claimable classification loaded Sew lazily | PRF alone runs generic protocols; a `sew-v1` scenario needs Sew's `-m resolver-sim.protocols.sew.host run-scenario-only` | `bb.edn` task `run:scenario` (PRF holds no sew-v1 scenarios); `commands.scenario-run-search` subprocess (scans only PRF `evaluation/scenarios`, which holds no sew-v1 scenario) | yes for known callers | PRF scenarios replay generically (`application_boundary_test`); Sew entry in `host.clj` |
| `commands.witness-build/load-adapter` | `[protocol-id]`; `:protocol/sew` resolved `protocols.sew.procedure-evidence` lazily | `[protocol-id adapters]`; ex-info naming `:evidence-adapters` when absent | PRF: `witness_build` (internal), tests `witness_integration_test`, `witness_build_host_adapters_test`. Sew: none (the namespace `procedure-evidence` exists in neither repository) | yes | PRF unit lane |
| `commands.witness-build/canonical-witness-verification` | `[run-root]` | `[run-root evidence-adapters]` | PRF: `run_benchmark.clj:437` (passes `(:evidence-adapters context)`), `complete_but_unassured_test:231`, `witness_build_host_adapters_test`. Sew: none | yes | PRF unit lane, `bb test:framework` |
| `commands.scenario-extraction/claimable-classification` | `[replay run-id]`; `sew-v1` loaded `protocols.sew.claimable-classification` lazily | `[replay run-id]` kept; `[replay run-id claimable-fns]`; `sew-v1` with no builder throws `:missing-option`; a non-function entry throws `:incompatible-option` | PRF: `scenario-extraction` (reads `:claimable-classification-fns` from the run context), `scenario_extraction_host_fns_test`. Sew: `host/host-opts` supplies the builder | yes | `scenario_extraction_parity_test` (unit lane), Sew `sew-host-boundary-test` |
| `validation.scenario-registry/validate-all!` | invariant registry discovered by `requiring-resolve` when Sew was on the classpath | `[suite-registry {:invariant-registry ..}]`; without it the invariants are reported `:unavailable`, reason `:no-invariant-registry-supplied` | PRF: `-main` (`bb scenario-registry:validate`, no host option; PRF alone had no Sew before either). Sew: `scenario_registry_test` (passes Sew's registry) | yes | Sew `scenario_registry_test` (524-test Sew run) |
| `execution.child/execute!` | `sew-v1` post-check loaded `protocols.sew.invariants/check-all` lazily | optional `:post-replay-checks`; `sew-v1` world without an entry throws | no production caller in either repository; PRF `child_test` only | n/a (no caller) | `execution.child-test` |
| `time.invariants/no-action-after-finality?` | `:terminal-states` defaulted to Sew's set when Sew was on the classpath | `:terminal-states` required (a set); ex-info otherwise | Sew `protocols/sew/invariants.clj:2766` already passes `:terminal-states t/terminal-states`; PRF `time/model_test` | yes (Sew already supplied it) | `time.model-test` |
| `contract_model/replay` `sew-dispatch-action`, `sew-check-invariants-single`, `sew-check-invariants-transition`, 2-arg `build-context` | looked up `"sew-v1"`; with no adapter failed with `IllegalArgumentException: No implementation of method ... for class nil` | same lookup; absent adapter now throws ex-info `:missing-capability "sew-v1"` with `:known-protocols` | Sew `sew-runner/test/.../replay_bridge_test.clj` (works, Sew registers the adapter), Sew `sew-host-boundary-test`. PRF: none | yes (no caller changes needed) | PRF `application-boundary-test`, Sew `sew-runner` bridge tests |
| CLI / catalogue ids `prf-core/prf-deterministic-replay-v1`, `prf-core/force-authorisation-custody-v1` (and `prf/deterministic-replay-v1`) | resolved from PRF's `prf-core` pack | removed from PRF; the manifests live in Sew's pack registry (`packages/sew-protocol-model/resources/benchmarks/packs/sew/`) with unchanged benchmark ids | Sew `extensions/sew-runner/scripts/ef-review-acceptance.sh:81` and `build-ef-review-packet.sh:142` (`run-benchmark prf-core/force-authorisation-custody-v1`, and `cli.main` without host options). PRF: docs and fixtures only (`evaluation/benchmarks/README.md`, `BENCHMARKS.edn` describe the removal; `data/claims/force_authorisation_claims.edn` `:validated-by` paths are stale) | **no** (see below) | `rg` over both trees, list below |

## Unmigrated callers

1. Sew `extensions/sew-runner/scripts/ef-review-acceptance.sh` and
   `build-ef-review-packet.sh` run `java -jar <prf-runner-sew-*.jar> -m resolver-sim.cli.main ...`
   including `run-benchmark prf-core/force-authorisation-custody-v1`. They are not runnable in
   the Sew repository today: they expect `$PROJECT_DIR/evaluation/benchmarks/...`,
   `scenarios/edn`, `target/prf-runner-sew-0.1.0-uber.jar` and `bb build:sew`, none of
   which exist in Sew (there is no `bb.edn`, and no Sew workflow calls them). They need
   a Sew runner jar build (tracked qualification work) before they can be migrated: the
   main class becomes `resolver-sim.protocols.sew.host` and the benchmark argument becomes the
   manifest path in Sew's pack directory. They were left unchanged because they generate the signed EF
   review packet and their commands are part of the recorded packet layout.
2. PRF `data/claims/force_authorisation_claims.edn` `:validated-by` still names
   `benchmarks/packs/sew/force-authorisation-custody-v1.edn` and `scripts/gen_fixtures.clj`
   still writes the `:benchmark/force-authorisation-custody-v1` fixture. Data and fixtures
   only; no loader reads the pack path (the fixtures are self-contained).
3. `bb scenario-registry:validate` (PRF `-main`) takes no host option, so it never reports Sew's
   invariant registry. PRF alone never did; Sew validates through its own test.

## Did a published contract change incompatibly?

- **CLI ids: yes.** `prf-core/prf-deterministic-replay-v1`, `prf-core/force-authorisation-custody-v1`,
  `prf/deterministic-replay-v1`, `prf/evidence-integrity-v1` and `prf/force-authorisation-custody-v1`
  no longer resolve in PRF. Recorded in `CHANGELOG.md` (Unreleased, "Sew-workload benchmark
  manifests moved to Sew"). PRF carries no version for the CLI id catalogue beyond the
  release version; the break takes effect with the next PRF release and the changelog entry is the
  version note. `release-metadata.edn` (`0.1.0`, EF review packet) is historical and was not edited.
- **`cli.dispatch/run`: no for existing arities.** `[args]` is unchanged; `[args host-opts]` is
  additive. A `sew-v1` request through the 1-arg form now fails with a named ex-info instead of
  loading Sew implicitly. That is an intended behaviour change, recorded in `CHANGELOG.md`.
- **Clojure vars (`load-adapter`, `canonical-witness-verification`, `no-action-after-finality?`,
  `validate-all!` registry discovery):** incompatible for any caller that relied on the implicit Sew
  default. The only consumer is Sew, which pins PRF by SHA and already supplies the options.
  All recorded in `CHANGELOG.md` (Unreleased, "Sew-specific hooks are explicit host options").

Two further observable changes in the boundary commit are recorded in the same changelog:
the deprecated `sew-*` replay bridges now throw `:missing-capability`, and a
non-function `:claimable-classification-fns` entry is rejected with `:incompatible-option`.

## Replay equivalence (baseline versus candidate)

Method: eight `sew-v1` scenarios were replayed with `replay/replay-with-protocol` against the
Sew adapter in two environments, and the result map was reduced to canonical SHA-256 hashes
(maps and sets sorted, object identity and anonymous-function class numbering removed).

- Baseline: `/tmp/prf-baseline-int` (`integration-dev` `aa44b051`), `clojure -M:with-sew:test`,
  scenario files from `evaluation/scenarios/edn`, operation selection from
  `contract-model.sew-operation-resolution/selected-scenario`.
- Candidate: Sew `rb3/review`, `extensions/sew-integration-tests` classpath with `prf-core` and
  `benchmark-data` overridden to this PRF working tree, scenario files from
  `extensions/sew-reference-validation/resources/scenarios/edn`, operation selection from
  Sew's `test-support.operation-resolution/selected-scenario`, Sew host options available.
- The scenario files are byte-identical between the two trees (`cmp`). Each result was replayed twice
  per environment and was deterministic.

Result: all eight are equal on outcome, halt reason, events processed and the trace, world and
metrics hashes.

| Scenario | Outcome | Halt | Events | Trace hash | World hash | Metrics hash |
|---|---|---|---|---|---|---|
| S01_baseline-happy-path | :pass | nil | 2 | `e601607b7c30a4b3` | `4d761a932843c33e` | `5ef7e2a5995bb4e6` |
| S02_dr3-dispute-release | :pass | nil | 3 | `331d46ead3ca9cc2` | `b2f975e0b00f165e` | `0b903023554b2c19` |
| S03_dr3-dispute-refund | :pass | nil | 3 | `47f309704ea52675` | `5c1a8b0074742ff3` | `0b903023554b2c19` |
| S04_dispute-timeout-autocancel | :fail | :open-entities-at-end | 4 | `f0c29b7500e4d173` | `5da3a4c7f1179442` | `35c4c3305f4bb4e7` |
| S05_pending-settlement-execute | :fail | :expected-error-mismatch | 5 | `9df63a5f02c34c99` | `d5752f142eecb9ba` | `69838cd5ed46068b` |
| S65_spe-fork-event-id-inheritance | :pass | nil | 4 | `93237e4b548617c7` | `44397f9fde840540` | `dece9de90745ae19` |
| DR-A-001-capacity-exhaustion-grief | :fail | :expected-error-mismatch | 9 | `2ed8ce1394beb1bc` | `e84293387a735730` | `1ea98e4c3cf37e85` |
| S19_dr3-kleros-escalation-rejected-l0-resolves | :fail | :open-entities-at-end | 5 | `90b7db4a5323ea12` | `5da3a4c7f1179442` | `597e1ed1d9515081` |

Notes: `S04`, `S05`, `S19` and `DR-A-001` report `:fail` in both environments in this harness (they
declare expectations or open-entity allowances that the bare `replay-with-protocol` call does
not apply); equality, not pass/fail, is the point. `DR-FA-001/002` could not be compared: with the bare harness the baseline's
`force-authorisation/install` throws before replay, so they are not in the table and remain
covered only by the Sew integration run. The CLI path (`cli.dispatch/run` with
`host-opts`) is covered separately by Sew `scenario_cli_parity_test`, which compares the
`bb`-path and JAR-dispatch bundles.
