# General Simulation: completion evidence

Evidence is recorded separately for three claims. One does not imply another.
Dated 2026-12-19. Everything here is local and unpushed; nothing has been
independently qualified.

## 1. Functional GS-01 (shared financial state)

Status: **implemented and exercised, not independently qualified.**

| Capability | Evidence |
|---|---|
| Shared state, atomic effects, one commit path with fences, idempotency, replay verification | `financial_state_test`, `shared_funds_test`; spec `GS01_FINANCIAL_FOUNDATION_V1.md` sections 1-5 |
| Staking and appeal bonds on the shared path; kernels unchanged | `mechanism_ledger_test` (13 tests, 69 assertions); `staking_test`, `staking_store_test`, `appeal_bond_test` unchanged and passing |
| Executable scenario through `scenario.simulate`: open 100, stake 60, bond 30, reject bond 20, refund, withdraw, reconcile, replay | `examples/shared-capital/stake-and-appeal-bond.edn`; `shared_capital_test` (strict qualification, negative controls, determinism, replay tamper detection) |
| Protected-capital compatibility fixture over the unchanged `prf-capital-lifecycle` kernel | `examples/shared-capital/protected-capital-fixture.edn`; `protected_capital_test`; candidate only |
| Versioned effect contracts, financial profile, golden vectors, compatibility with existing roots | `financial_effects_test`; existing five `economics.effects` roots pinned and unchanged |
| Mutation checks | root fence removed (4 failures); hold reconciliation dropped (2); no-op refund (25); halted run qualifies (1); cancel moves no capital (10); release frees no capacity (4); see spec sections 6-9 |
| Repository validation | `bb validate`: only `test:notebooks` 47/56 fails, identical to baseline; lint 0 errors, 156 warnings (baseline) |
| Regression comparison against the pinned integration-dev baseline | 152 test namespaces compared. No regression from this work. See "Regression comparison" below. |

Not done: adapters from the financial effects to the existing custody and
obligation contracts; claims and entitlements; GS-02; migration of
`staking_store` receipts (deferred by decision); depositor consent, bucket
projection, proofs and deployment conformance for the protected pro-rata
protocol; checkpoint and recovery of outstanding commitments.

### Regression comparison

Baseline `891aa68a` (integration-dev) against this stack, same test namespaces
(every test namespace that requires a changed source namespace, is itself
changed, or lives in the scenario, protocols, research, stake, cancellation,
contract-model or economics test directories; 152).

- Namespaces whose results differ are improvements or new tests (new
  namespaces cannot load at baseline), except one.
- `research_withdrawal_test`: 59 failures and 9 errors at baseline; 22 failures
  and 9 errors now. The remainder need `resolver_sim/io/scenario_runner.clj`,
  which is absent at baseline too.
- **`yield/invariants_test`: 1 failure at baseline, 10 after GS-00 remediation
  (`zzmptqok`), 1 after repair.** The 9 added failures were one cause: the legacy
  yield replay loop recorded no per-invariant result, so the transition invariant
  `:yield/index-monotone` was `:not-evaluated` under strict qualification. Repaired
  without relaxing strictness: the yield adapter's transition check now reports
  the ids it evaluated (`:checked`), and `replay.yield/run-yield-loop` derives
  per-invariant results through `execution/with-derived-invariant-results`, the
  same derivation as the generic loop. A recorded failure is never overwritten
  (tests: `transition-invariant-is-reported-as-checked-and-a-regression-still-fails`,
  `derived-invariant-results-never-overwrite-a-recorded-failure`). The remaining
  failure (`y03-replay-passes-invariant-expectations`) is the baseline one and is a
  scenario expectation mismatch, not an invariant: terminal position status
  `:active` against expected `:unwinding`, `:yield/position-deferred` 0 against
  5500, and the metric `:yield/loss-reason` absent. It is open and unrelated to
  invariant evaluation. Yield-referencing namespaces (12) show no other change
  against the same run without the repair.

## 2. Simulator decoupling (logical)

Status: **started.** Physical extraction is not started.

| Item | Evidence |
|---|---|
| Inventory reconciled against current code | `GS00_SIMULATOR_EXTRACTION_INVENTORY.md` R1-R7 (edge status and classification read from source) |
| Minimal standalone classpath check | `scripts/simulator/standalone_classpath_check.clj` (run), 38 violations before and 0 after (commitment-layer namespaces allowlisted: chain-registry, config, capture, confidence) |
| Ratchet | `standalone_classpath_ratchet_test` pins the ceiling at 0 |
| Moved behind lazy resolution | yield invariants (`scenario.expectations`), yield metrics (`replay.analysis`), risk-event scope (`replay.run-scope`), commitment registry separated from signing and timestamping (inventory R9), evidence persistence opt-in via `:evidence-persistence` with `simulate` defaulting to unattested in-memory commitments (R10) |

Open: Sew temporal rules and checkpoint
policy, state descriptors, expectation path aliases, fault-injection hook. The
mandatory evidence requirements and fail-closed verification are untouched;
each later step must keep them (see R4 in the inventory).

## 3. Physical extraction of `prf-simulator`

Status: **not started, by decision.** Deferred until independent execution and
compatibility are demonstrated. Namespaces are retained. No second simulation
interface, registry, replay engine or financial ledger exists. The parked
runner commit `pzyzkwrz` is untouched and the monolithic scenario runner is not
restored into core.
