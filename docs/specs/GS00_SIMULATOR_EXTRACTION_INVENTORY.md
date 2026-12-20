# GS-00 Simulator Extraction Inventory

**Status:** Read-only pre-extraction analysis (GS-00). No files modified.  
**Date:** 2026-12-16  
**Scope:** `framework/src/resolver_sim` (authoritative source tree as loaded by `deps.edn`)

---

## Summary

The candidate core spans **14 namespaces** at layer 0 (protocols, state, replay engine subsystem, scenario runner). The full transitive closure reaches approximately **110 resolver-sim namespaces** across five dependency layers, plus external packages `prf.canonical` (~5 ns) and `prf.pro-rata.*` (~10 ns).

**Blocking edges:** 14 distinct file:line edges where the candidate core directly imports or semantically embeds a forbidden domain. The evidence chain system (`resolver-sim.evidence.*`) is the most pervasive blocker, deeply wired into `replay.clj`, `replay/execution.clj`, and `replay/checkpoints.clj`. Sew-specific action names are hardcoded in four files (`temporal.clj`, `checkpoints.clj`, `analysis.clj`, `execution.clj`). `state.clj` embeds a Sew-keyed model catalogue.

**Feasibility verdict:** Physical extraction is **not feasible in GS-00** without preparatory rewrites. The evidence chain, Sew semantic coupling, and yield-specific modules are load-time hard requirements, not soft or optional code paths. A viable extraction requires (1) factoring evidence I/O to optional injectable callbacks, (2) externalizing Sew-keyed action tables from `temporal.clj` and `checkpoints.clj` to the Sew adapter, (3) splitting the Sew-specific catalogue out of `state.clj`, and (4) moving `replay/yield.clj` to the yield extension package. The spec mandates deferral; extraction should proceed in GS-01 after these shims are established.

---

## Candidate Core Inventory

| Namespace | File | Direct resolver-sim deps | Forbidden edges | Verdict |
|-----------|------|--------------------------|-----------------|---------|
| `protocols.protocol` | `protocols/protocol.clj` | none | none | ✅ Clean |
| `state` | `state.clj` | `accounting.held-ledger-index`, `assurance.custody`, `time.context` | Sew-keyed catalogue (data literals) | ❌ Sew content |
| `contract-model.replay` | `contract_model/replay.clj` | 23 (see below) | `evidence.config`, `evidence.capture`, `evidence.chain`, `evidence.timestamping` | ❌ Evidence |
| `contract-model.replay.temporal` | `contract_model/replay/temporal.clj` | `time.context`, `protocols.protocol` | Sew action names in data literal | ❌ Sew coupling |
| `contract-model.replay.flags` | `contract_model/replay/flags.clj` | none | none | ✅ Clean |
| `contract-model.replay.frames` | `contract_model/replay/frames.clj` | `hash.canonical` | none | ✅ Clean |
| `contract-model.replay.metrics` | `contract_model/replay/metrics.clj` | `protocols.protocol`, `scenario.theory` | none | ✅ Clean |
| `contract-model.replay.analysis` | `contract_model/replay/analysis.clj` | 8 (see below) | `execute_resolution` string literal; `scenario.yield-metrics`, `scenario.yield-provider-metrics` (yield-specific) | ⚠️ Sew name + yield |
| `contract-model.replay.validation` | `contract_model/replay/validation.clj` | `scenario.schema-profile`, `replay.metrics` | none | ✅ Clean |
| `contract-model.replay.execution` | `contract_model/replay/execution.clj` | 17 (see below) | `evidence.chain`, `evidence.node`, `evidence.capture`, `execute_resolution` string literal | ❌ Evidence + Sew |
| `contract-model.replay.checkpoints` | `contract_model/replay/checkpoints.clj` | 8 (see below) | `evidence.chain`; Sew actions in `strategic-checkpoint-actions` | ❌ Evidence + Sew |
| `contract-model.replay.profile-adapter` | `contract_model/replay/profile_adapter.clj` | `protocols.protocol` | none | ✅ Clean |
| `contract-model.replay.yield` | `contract_model/replay/yield.clj` | 9 (see below) | `protocols.yield` (yield-domain module in generic core) | ⚠️ Yield coupling |
| `scenario.runner` | `scenario/runner.clj` | 11 (see below) | none (all deps are clean infrastructure) | ✅ Clean |

---

## Blocking Edges

### Evidence Domain (`resolver-sim.evidence.*`)

| File | Line | Requires | Why it blocks |
|------|------|----------|---------------|
| `contract_model/replay.clj` | 15 | `resolver-sim.evidence.config` | Evidence chain config: not needed in a pure simulation kernel |
| `contract_model/replay.clj` | 16 | `resolver-sim.evidence.capture` | Evidence field builder: operational concern, not simulation logic |
| `contract_model/replay.clj` | 33 | `resolver-sim.evidence.chain` | Content-addressed evidence chain (buddy/Ed25519 signing transitive) |
| `contract_model/replay.clj` | 34 | `resolver-sim.evidence.timestamping` | RFC 3161 TSA + BouncyCastle: heavy crypto dep irrelevant to simulation |
| `contract_model/replay/checkpoints.clj` | 10 | `resolver-sim.evidence.chain` | Checkpoint persistence requires evidence chain |
| `contract_model/replay/execution.clj` | 11 | `resolver-sim.evidence.chain` | Per-step evidence emission |
| `contract_model/replay/execution.clj` | 12 | `resolver-sim.evidence.node` | DAG node emission at every transition |
| `contract_model/replay/execution.clj` | 13 | `resolver-sim.evidence.capture` | Evidence field capture at every step |

**Note:** `evidence.chain` transitively requires `benchmark.signing` → `buddy.core.dsa`/`buddy.core.keys` and `vcs` → `forensic.source-hash`. The evidence chain is not an optional/injectable component in the current code; its functions are called inline in `run-simulation-loop` and `process-step`.

### Sew Domain (semantic coupling, no import)

| File | Line | Content | Why it blocks |
|------|------|---------|---------------|
| `contract_model/replay/temporal.clj` | 67–87 | `deadline-action-config` map keyed on `"submit_evidence"`, `"execute_pending_settlement"`, `"escalate_dispute"`, `"challenge_resolution"`, `"execute_fraud_slash"`, `"execute_fraud_group_slash"` | Sew action names hardcoded in generic temporal-rule engine |
| `contract_model/replay/checkpoints.clj` | 1011 | `strategic-checkpoint-actions` set: `#{"raise_dispute" "escalate_dispute" "execute_resolution"}` | Sew action names determine checkpoint retention policy |
| `contract_model/replay/analysis.clj` | 101 | `(= "execute_resolution" (:action %))` | Sew action name in generic result finalization |
| `contract_model/replay/execution.clj` | 81 | `(= "execute_resolution" (:action event))` | Sew action name in generic step processor |
| `state.clj` | 16–123 | `sew-custody-paths`, `:sew/runtime`, `:sew/financial-lifecycle`, `:sew/terminal-custody-snapshot`, `:sew/evm-comparison` model descriptors | Sew-keyed state model catalogue embedded in protocol-neutral module |
| `state.clj` | 242 | `(if (and (= model-id :sew/runtime) (seq (:held-adjustments value))) ...)` | `state-assurance` function hard-checks for Sew runtime model |

### Yield Protocol (module coupling in generic core)

| File | Line | Requires | Why it blocks |
|------|------|----------|---------------|
| `contract_model/replay/yield.clj` | 17 | `resolver-sim.protocols.yield` | Yield-specific adapter in the generic replay module |
| `contract_model/replay/analysis.clj` | 12–13 | `resolver-sim.scenario.yield-metrics`, `resolver-sim.scenario.yield-provider-metrics` | Yield-specific metric computation in generic result finalization |

### Note on `db.*` / `gRPC` / `clerk` / `sp1`

None of the 14 candidate core files directly import `next.jdbc`, `io.grpc`, `nextjournal.clerk`, `scicloj.tablecloth`, `cartesi`, or SP1 namespaces. These forbidden domains exist elsewhere in the tree (`db/temporal.clj`, `server/`, `cartesi/handler.clj`, `notebook_support/`, `pro_rata/postgres_publication_store.clj`) but are not in the core's transitive closure. The `:recorder` callback in `temporal.clj` is injected by the caller (db.temporal), not imported — that is an already-extracted boundary.

---

## Dependency Closure

### Layer 0 — Candidate core (14 ns)
```
protocols.protocol, state,
contract-model.replay, replay.temporal, replay.flags, replay.frames,
replay.metrics, replay.analysis, replay.validation, replay.execution,
replay.checkpoints, replay.profile-adapter, replay.yield,
scenario.runner
```

### Layer 1 — Direct deps (38 unique ns)
```
time.context, hash.canonical, hash.reference, logging,
protocols.registry, protocols.yield,
evidence.config, evidence.capture, evidence.chain, evidence.timestamping, evidence.node,
execution.api [prf-execution pkg], execution.checkpoint [prf-execution pkg],
io.atomic-file, io.content-addressed-store, io.edn, io.event-evidence,
io.reasoning-capsule, io.reasoning-registry,
util.attribution, util.evidence, util.thread-quiescence,
yield.risk-monitor,
definitions.registry,
scenario.expectations, scenario.theory, scenario.theory-result,
scenario.yield-metrics, scenario.yield-provider-metrics,
scenario.schema-profile, scenario.outcome-semantics, scenario.summary, scenario.normalize,
execution.parallel, execution.context, execution.budget,
accounting.held-ledger-index, assurance.custody
```

### Layer 2 — Transitive deps (23 unique new ns)
```
benchmark.signing, benchmark.integrity, forensic.source-hash,
config.paths, config.hardening, config.defaults, vcs,
evidence.reachability, evidence.confidence,
util.attribution.context, util.attribution.schema,
util.attribution.validation, util.attribution.logging, util.evidence.schema,
yield.invariants, yield.market-state,
scenario.equilibrium, scenario.equilibrium-result,
scenario.theory-eval, scenario.theory-validation,
assurance.parameter-attribution, accounting.held-position-policy,
pro-rata.engine
```

### Layer 3 — Transitive deps (14 unique new ns)
```
hash.sequence, validation.validator-descriptor, validation.strategic-registry,
validation.classes, yield.risk, yield.invariant-catalog, yield.partial-fill,
yield.pro-rata-propagation-policy, pro-rata.allocation, time.deadlines,
yield.schedule, execution.realization, execution.finalization-lane, pro-rata.progress
```

### Layer 4 — Transitive deps (16 unique new ns)
```
pro-rata.evidence, pro-rata.redistribution,
yield.ops, yield.module, yield.protocols, yield.invariants-transition,
yield.transition-basis, yield.registry, yield.expectations, yield.evidence,
yield.modules.fixed, yield.modules.none, yield.modules.adversarial,
yield.modules.liquid-lending, yield.commitment-projection,
yield.pro-rata-propagation-policy [consolidate from L3]
```

### Layer 5+ — Further transitive deps (estimated 5+ ns)
```
yield.model, yield.token, yield.accounting, yield.exact-math,
yield.position, yield.accrual, yield.modules.* sub-deps
(inferred — not fully traced; none hit forbidden domains)
```

**Total closure estimate: ~110 resolver-sim namespaces** (layers 0–5), plus:
- `prf.canonical.*` (~5 ns via hash.canonical, execution.checkpoint)
- `prf.pro-rata.*` (~10 ns via pro-rata.allocation, engine)

**Closure size count is INFERRED for layers 4–5; layers 0–3 are verified by grep.**

---

## Cycles

### Confirmed: none in the core itself
Verified via grep: no cycle exists among the 14 candidate core namespaces. `replay.clj` does not require `scenario.runner`; `scenario.runner` does not require `contract-model.replay`; `replay.metrics` does not require `replay.execution`.

### Confirmed: `scenario.subgame-counterfactual` → `contract-model.replay` → (no back-edge)
`resolver-sim.scenario.subgame-counterfactual` requires `resolver-sim.contract-model.replay` (line 26), but `contract-model.replay` does NOT require `subgame-counterfactual`. This is a valid one-way consumer relationship, not a cycle.

### Confirmed: `scenario.schema-profile` mentions replay only in a doc-string comment
`schema_profile.clj` has a docstring reference to `contract-model.replay.validation/validate-scenario` (line 50) but does **not** require it. No cycle.

### Potential structural concern (inferred, not verified by full graph traversal)
`replay/analysis.clj` → `scenario.yield-metrics` → `yield.market-state` → `yield.schedule` → (yield subtree). The yield subtree is entirely downstream of core. If a Sew extension reuses `replay/analysis.clj` and that module uses yield-metric code paths, the yield invariant chain loads unconditionally. This is not a cycle but it is a **load-time coupling** even when the Sew adapter is active.

---

## Stable Public Interface

### `protocols/protocol.clj` — All protocols are stable (no implementation, pure interface)

| Protocol | Function | Arity |
|----------|----------|-------|
| `SimulationAdapter` | `protocol-id` | `[adapter]` |
| | `init-world` | `[adapter scenario]` |
| | `build-execution-context` | `[adapter agents protocol-params]` |
| | `dispatch-action` | `[adapter context world event]` |
| | `check-invariants-single` | `[adapter world]` |
| | `check-invariants-transition` | `[adapter world-before world-after]` |
| | `world-snapshot` | `[adapter world]` |
| | `available-actions` | `[adapter world actor]` |
| | `resolve-id-alias` | `[adapter event id-alias-map]` |
| | `created-id` | `[adapter action extra]` |
| | `open-entities` | `[adapter world]` |
| | `project-state` | `[adapter world query]` |
| `TransitionAssurance` | `transition-basis` | `[adapter world-before world-after event]` |
| | `check-transition-assurance` | `[adapter world-before world-after event basis]` |
| `TemporalDeadlines` | `deadline-for` | `[model world deadline-kind subject context]` |
| `EconomicModel` | `adversarial-event?` | `[model event agent]` |
| | `classify-event` | `[model event result-kw error-kw]` |
| | `metric-vocabulary` | `[model]` |
| | `accum-protocol-metrics` | `[model metrics event-tags event accepted? attack? world-before world-after]` |
| | `summarise-batch` | `[model outcomes]` |
| | `advisory` | `[model world request-type context]` |
| `AnalysisModule` | `compute-projection` | `[module world]` |
| | `classify-transition` | `[module action result-kw]` |
| | `trace-projection` | `[module result]` |
| | `io-projection` | `[module data target-type]` |
| | `mechanism-property-validators` | `[module]` |
| | `equilibrium-concept-validators` | `[module]` |
| | `reference-model` | `[module scenario]` |
| `BatchConflictModel` | `event-conflict-domains` | `[model world event agent-index]` |
| `ValidatorDescriptorCatalog` | `validator-descriptors` | `[module]` |

### `contract-model.replay` — Public entry points

| Function | Arities | Notes |
|----------|---------|-------|
| `validate-agents` | `[agents]` | Delegates to `replay.validation/validate-agents` |
| `validate-scenario` | `[scenario]` `[scenario effective-metrics]` `[scenario effective-metrics opts]` | |
| `replay-events` | `[protocol scenario]` `[protocol scenario replay-opts]` | Main replay loop |
| `replay-with-protocol` | `[protocol scenario]` `[protocol scenario replay-opts]` | |
| `simple-replay` | `[protocol scenario]` `[protocol scenario replay-opts]` | Library-style entry point |
| `replay-yield-scenario` | `[scenario]` `[protocol scenario]` | Yield-specific wrapper |
| `prepare-simple-scenario` | `[scenario]` | |
| `normalize-simple-result` | `[result]` `[result opts]` | |
| `finalize-scenario-result` | `[scenario result]` `[scenario result flags]` | Delegates to analysis |
| `resume-from-snapshot` | `[...]` | Recovery entry point |
| `resume-from-execution-world-checkpoint` | `[...]` | Checkpoint-based recovery |
| `reproduce-execution-world-checkpoint` | `[...]` | Deterministic reproduction |
| `compare-simulation-checkpoints` | `[...]` | |
| `reproduce-simulation-recovery-receipt` | `[...]` | |
| `replay-idempotent-same-trace?` | `[scenario protocol opts1 opts2]` | Idempotency check |
| `result->json-str` | `[result]` | |
| `sew-dispatch-action` | `[context world event]` | **Deprecated Sew bridge** |
| `sew-check-invariants-single` | `[world]` | **Deprecated Sew bridge** |
| `sew-check-invariants-transition` | `[world-before world-after]` | **Deprecated Sew bridge** |

### `scenario/runner.clj` — Public entry points

| Function | Arities | Notes |
|----------|---------|-------|
| `run-scenario` | `[scenario opts]` | `opts` requires `:replay-fn` |
| `run-collection` | `[collection opts]` | `opts` forwarded to build-entry-result |
| `build-entry-result` | `[entry-map opts]` | |
| `runner-opts-for-scenario` | `[scenario opts]` | |
| `finalize-fixture-entry` | `[entry opts]` | |
| `scenario-pass?` | `[entry opts]` | |
| `with-attribute` | `[result key value]` | Annotation helper |
| Dynamic vars: `*log-level*`, `*current-scenario*`, `*progress-callback*` | — | Inspectability bindings |

### `state.clj` — Public entry points

| Function | Arities | Notes |
|----------|---------|-------|
| `catalogue` | `[]` | Returns all model descriptors (Sew-keyed) |
| `model-descriptor` | `[model-id]` | Lookup by model-id |
| `describe-state` | `[value]` `[value context]` | |
| `inspect-state` | `[value]` `[value context]` | |
| `state-assurance` | `[value]` `[value context]` | Runs only for `:sew/runtime` model |
| `state-summary` | `[value]` `[value context]` | |
| `diff-state` | `[before after]` `[before after context]` | |
| `explain-path` | `[value path]` `[value path context]` | |
| `explain-transition` | `[{:keys [before after event context]}]` | |
| `state-time` | `[value context]` | |
| `state-region` | `[descriptor path]` | |
| `transition-lineage` | `[trace]` | |
| `representation-lineage` | `[value context]` | |

---

## Application-Owned Code in Core

These are capabilities that belong to a specific application (Sew, yield) but currently live inside the generic simulator core:

| File | Lines | Content | Should move to |
|------|-------|---------|----------------|
| `state.clj` | 16–18 | `sew-custody-paths` — Sew-specific state paths | `protocols/sew/` or Sew extension package |
| `state.clj` | 21–60 | `:sew/runtime` model descriptor with 7 regions | Sew extension package |
| `state.clj` | 72–81 | `:sew/financial-lifecycle` descriptor | Sew extension package |
| `state.clj` | 82–96 | `:assurance/held-ledger-reconstruction` descriptor | Sew/assurance extension |
| `state.clj` | 97–103 | `:sew/terminal-custody-snapshot` descriptor | Sew extension package |
| `state.clj` | 104–110 | `:sew/evm-comparison` descriptor | Sew extension package |
| `state.clj` | 111–117 | `:lab/solvency-fixture` descriptor | Research/lab extension |
| `state.clj` | 118–124 | `:sim/adversarial-ring` descriptor | Research extension |
| `state.clj` | 130–143 | `recognisable-model` — recognises Sew/lab models | Generic; dispatch on registered models would be cleaner |
| `state.clj` | 242–259 | `state-assurance` — calls Sew-specific `custody/replay-held-adjustment-state` and `held-index/reconcile?` | Sew extension assurance |
| `contract_model/replay/temporal.clj` | 66–87 | `deadline-action-config` — 6 Sew action names as config keys | Sew adapter or protocol extension point |
| `contract_model/replay/checkpoints.clj` | 1009–1011 | `strategic-checkpoint-actions` — 3 Sew action names | Sew adapter |
| `contract_model/replay/analysis.clj` | 101–102 | `resolution-reverted-on-failure?` checks for `"execute_resolution"` | Sew adapter or protocol hook |
| `contract_model/replay/execution.clj` | 76–87 | `experimental-fault-result` checks for `"execute_resolution"` | Sew adapter or protocol hook |
| `contract_model/replay/analysis.clj` | 12–13 | `:require [scenario.yield-metrics …yield-provider-metrics]` | Yield extension package |
| `contract_model/replay/yield.clj` | whole file | Yield-specific scenario replay variant (`:require protocols.yield`) | Yield extension package |
| `scenario/expectations.clj` | 13 | `:require [resolver-sim.yield.invariants]` | Yield extension (generic expectations should not know yield invariants) |
| `scenario/expectations.clj` | 55–58 | `normalize-path-segment` special-cases `"sew/escrow/N"` path strings | Sew extension |
| `scenario/expectations.clj` | 60–68 | Maps `:yield-positions`, `:yield-indices`, `:yield-held` path aliases | Yield extension |

---

## Optional Capability Attachment Points

| Capability | Current location | Attachment mechanism | Note |
|------------|-----------------|----------------------|------|
| Economic / adversarial metrics | `replay/metrics.clj` via `EconomicModel` protocol | `satisfies?` check at runtime — already pluggable | Clean |
| Analysis module (projections, validators) | `replay/analysis.clj` via `AnalysisModule` protocol | `protocol-registry/get-capability :replay/finalize-result` | Clean |
| Temporal deadline enforcement | `replay/temporal.clj` via `TemporalDeadlines` protocol | `satisfies?` check; deadline-action-config is the coupling point | Needs: externalize Sew action table |
| Batch conflict classification | `replay/execution.clj` via `BatchConflictModel` protocol | `satisfies?` check | Clean |
| Validator descriptor catalog | `protocols/protocol.clj` `ValidatorDescriptorCatalog` | `satisfies?` check | Clean |
| Checkpoint persistence | `replay/checkpoints.clj` | Hardwired evidence chain + file I/O | Needs: injectable I/O backend |
| Evidence chain (signing, TSA) | `replay.clj`, `replay/execution.clj` | Hardwired | Needs: optional injectable evidence sink |
| Temporal evidence DB recording | `replay/temporal.clj` `:recorder` callback | Already injected by caller | Clean — already extracted |
| SPE / subgame counterfactual | `scenario/subgame_counterfactual.clj` | Calls `replay/replay-events` externally | Consumer, not in core |
| Yield-specific replay | `replay/yield.clj` | Hardwired via `protocols.yield` import | Move to yield extension |
| Strategic / assurance report | `sim/`, `benchmark/`, `server/` | External consumers of `replay-events` | Already external |

---

## Consumer Compatibility List

External consumers of `contract-model.replay` (17 namespaces, by impact):

| Namespace | Category | Uses |
|-----------|----------|------|
| `sim.dispatcher` | Sim orchestration | `replay-events`, `simple-replay` |
| `sim.multi-epoch` | Stochastic sim | `replay-events`, `replay-with-protocol` |
| `sim.minimizer` | Counterexample minimizer | `replay-events` |
| `benchmark.runner` | Benchmark harness | `replay-events`, `resume-from-execution-world-checkpoint` |
| `sew.kernel-bridge` | Sew-specific | `replay-events` with sew-v1 protocol |
| `sew.phase-z-scenarios` | Sew-specific | `replay-events` |
| `execution.child` | Child execution | `replay-with-protocol`, checkpoint functions |
| `commands.execution-checkpoint` | CLI | Checkpoint/recovery functions |
| `server.session` | Server mode | `replay-events`, `simple-replay` |
| `protocols.yield.runner-extension` | Yield extension | `replay-events` |
| `generators.equilibrium` | Generator | `simple-replay` |
| `definitions.solidity-shadow-registry` | Definitions | References `replay-with-protocol` indirectly |
| `cartesi.handler` | Cartesi coprocessor | `replay-events` |
| `notebook-support.yield-scenarios` | Notebook/Clerk | `replay-yield-scenario`, `simple-replay` |
| `notebook-support.subgame-counterfactual-workbench` | Notebook/Clerk | `replay-events` |
| `scenario.subgame-counterfactual` | SPE evaluator | `replay-events` |
| `scenario.schema-profile` | Schema utils | Comment reference only (no actual require) |

External consumers of `scenario.runner` (5 namespaces): `benchmark.runner`, `notebook-support.yield-scenarios`, `protocols.research-withdrawal` (test), `protocols.research-strategy-replay` (test), `scenario.strict-qualification` (test).

External consumers of `state` (1 namespace): `state.workbench` (test only).

External consumers of `protocols.protocol` (44 namespaces): spread across sim, protocols, scenario, sew, yield, benchmark, assurance subtrees.

---

## Ordered Shim / Rewrite Plan

Ordered by impact (most blocking to least):

| Priority | File | Change required | Impact |
|----------|------|-----------------|--------|
| 1 | `contract_model/replay/execution.clj` | Extract evidence I/O (`evidence.chain`, `evidence.node`, `evidence.capture`) to injectable sink interface (protocol or callback map) | Removes 3 blocking evidence imports; enables core to load without evidence chain |
| 2 | `contract_model/replay.clj` | Extract `evidence.config`, `evidence.capture`, `evidence.chain`, `evidence.timestamping` to optional injectable evidence sink | Removes 4 blocking evidence imports from replay entry point |
| 3 | `contract_model/replay/checkpoints.clj` | Extract `evidence.chain` to injectable I/O backend; externalize `strategic-checkpoint-actions` to protocol-provided config | Removes 1 evidence import + Sew action coupling |
| 4 | `contract_model/replay/temporal.clj` | Replace `deadline-action-config` hardcoded map with an extension point (e.g. `TemporalDeadlines` context-provided rule list, or protocol-registered action table) | Removes Sew action names from generic temporal engine |
| 5 | `state.clj` | Move Sew-specific catalogue entries (`sew-custody-paths`, `:sew/runtime`, `:sew/financial-lifecycle`, `:sew/terminal-custody-snapshot`, `:sew/evm-comparison`, `state-assurance` Sew branch) to `protocols/sew/state_descriptors.clj` or Sew extension; convert catalogue to a registry with `register-model!` | Removes Sew content from generic state inspection module |
| 6 | `contract_model/replay/analysis.clj` | Remove `scenario.yield-metrics` and `scenario.yield-provider-metrics` from core; move `merge-metrics-for-profile` yield branches to yield extension via protocol hook | Removes yield coupling from generic result finalization |
| 7 | `contract_model/replay/analysis.clj` | Replace `(= "execute_resolution" (:action %))` with a protocol-provided predicate (e.g. `EconomicModel/resolution-action?`) | Removes last Sew action name from analysis |
| 8 | `contract_model/replay/execution.clj` | Replace `(= "execute_resolution" (:action event))` check with same protocol hook as #7 | Removes last Sew action name from execution |
| 9 | `contract_model/replay/yield.clj` | Move this file to `protocols/yield/runner_extension.clj` or yield package (it already has a `protocols.yield.runner-extension` consuming it) | Removes yield-specific replay from core |
| 10 | `scenario/expectations.clj` | Externalize `"sew/escrow/N"` path string parsing and yield path aliases to protocol-provided path normalizers | Removes Sew and yield path knowledge from generic expectations evaluator |
| 11 | `execution.context` | Extract `pro-rata.engine` require to lazy load or optional injection; `pro-rata.engine` pulls in `prf.pro-rata.kernel` (git dep, not in core) | Optional: reduces non-obvious transitive dep |
| 12 | `accounting.held-ledger-index` | Already clean; malli dep is acceptable for a simulator package | Low priority shim |

---

## Smoke-Test Proposal

**Goal:** Load a minimal set of namespaces and run a non-Sew counter or transfer example with no Sew, research, manifest, DB, gRPC, Clerk, or SP1 on the classpath.

**Minimum namespaces required (after shims from plan above):**

```
resolver-sim.protocols.protocol        ;; adapter interfaces
resolver-sim.protocols.dummy           ;; concrete no-op adapter
resolver-sim.contract-model.replay.flags
resolver-sim.contract-model.replay.metrics
resolver-sim.contract-model.replay.validation
resolver-sim.contract-model.replay.temporal  ;; after Sew action externalization
resolver-sim.contract-model.replay.frames
resolver-sim.contract-model.replay.analysis  ;; after yield-metrics extraction
resolver-sim.contract-model.replay.execution ;; after evidence extraction
resolver-sim.contract-model.replay.checkpoints ;; after evidence extraction
resolver-sim.contract-model.replay.profile-adapter
resolver-sim.contract-model.replay           ;; after evidence extraction
resolver-sim.scenario.runner
```

Supporting (clean) namespaces that must also load:
```
resolver-sim.time.context
resolver-sim.hash.canonical
resolver-sim.hash.reference
resolver-sim.hash.algorithm
resolver-sim.logging
resolver-sim.protocols.registry
resolver-sim.scenario.theory
resolver-sim.scenario.theory-eval
resolver-sim.scenario.theory-validation
resolver-sim.scenario.theory-result
resolver-sim.scenario.equilibrium
resolver-sim.scenario.equilibrium-result
resolver-sim.scenario.expectations      ;; after yield/sew path extraction
resolver-sim.scenario.schema-profile
resolver-sim.scenario.outcome-semantics
resolver-sim.scenario.normalize
resolver-sim.scenario.summary
resolver-sim.definitions.registry
resolver-sim.evidence.confidence        ;; small dep: hash.canonical + hash.reference + hash.sequence only
resolver-sim.io.reasoning-registry
resolver-sim.io.reasoning-capsule
resolver-sim.util.attribution           ;; + sub-namespaces
resolver-sim.util.thread-quiescence
resolver-sim.execution.budget
resolver-sim.execution.parallel
resolver-sim.execution.context          ;; would need pro-rata.engine extracted or shimmed
```

**Test scenario (counter example):**
```clojure
{:schema-version "1.0"
 :scenario-id    "smoke-counter-001"
 :agents         [{:id "a" :address "0x1" :role :participant}]
 :initial-block-time 1000
 :events         [{:seq 0 :agent "a" :action "increment" :time 1001 :params {:by 1}}]
 :expected-outcomes [{:seq 0 :action "increment" :expect "ok"}]}
```

Run with `resolver-sim.protocols.dummy/protocol` as the adapter.

**Verdict (INFERRED — not verified by running the code):**

The smoke test currently DOES NOT load without the evidence chain, Sew action coupling, and yield-metrics being present. After the 11 shims above are applied, the smoke test SHOULD load. The two remaining load-time risks are:

1. `execution.context` requires `pro-rata.engine` unconditionally. Even if no pro-rata logic runs, the namespace loads and requires `prf.pro-rata.kernel` (git dep). This would need to be extracted before the smoke test can run on a minimal classpath.

2. `scenario.expectations` requires `yield.invariants` (line 13), which pulls in the full yield invariant chain including `pro-rata.allocation`. This coupling would need to be extracted (#10 in plan).

---

## Verified vs Inferred

| Claim | Status |
|-------|--------|
| Core file ns forms and direct `:require` lists | ✅ **Verified** by `read_file` and `grep` on each file |
| Blocking edge file:line citations | ✅ **Verified** by `grep` |
| Layer 1 (38 direct deps) | ✅ **Verified** by grep across all 14 core files |
| Layer 2 (23 ns) | ✅ **Verified** by read_file on each layer-1 ns |
| Layer 3 (14 ns) | ✅ **Verified** by read_file or grep on key layer-2 ns |
| Layer 4 (16 ns) | ⚠️ **Partially verified** — module sub-deps read but not all fully traced |
| Layer 5+ subtree | 🔵 **Inferred** — yield module sub-deps not fully read; assessed as staying within yield domain |
| Total closure ~110 ns | 🔵 **Inferred** count; layers 0–3 are 89 counted, layers 4–5 add ~20 |
| No db/gRPC/clerk/sp1 in core closure | ✅ **Verified** — `grep -rl` across all relevant subtrees confirmed no imports |
| No cycle in core | ✅ **Verified** by bidirectional grep |
| `schema_profile` reference is doc comment only | ✅ **Verified** by reading file |
| `execution.context → pro-rata.engine` load path | ✅ **Verified** |
| Smoke test load failure (before shims) | 🔵 **Inferred** — test not run |
| Smoke test load success (after shims) | 🔵 **Inferred** — test not run |

---

## Commands Used

```bash
# Project structure
find framework/src/resolver_sim -maxdepth 1 -name "*.clj" | sort
find framework/src/resolver_sim/{contract_model,scenario,protocols,evidence,execution,hash,io,util} -name "*.clj" | sort

# NS form and require extraction from core files
grep -n "^(ns\|  (:require" framework/src/resolver_sim/contract_model/replay.clj
grep "^\s*\[resolver-sim\." framework/src/resolver_sim/contract_model/replay.clj
# (repeated for each of the 14 core files)

# Blocking edge search
grep -rn "resolver-sim\.db\.\|resolver-sim\.research\.\|resolver-sim\.manifest\." \
  framework/src/resolver_sim/contract_model/ framework/src/resolver_sim/scenario/runner.clj framework/src/resolver_sim/state.clj

grep -rn "create_escrow\|raise_dispute\|execute_resolution\|submit_evidence\|execute_fraud_slash\|register_stake\|execute_pending_settlement\|escalate_dispute\|challenge_resolution" \
  framework/src/resolver_sim/contract_model/ framework/src/resolver_sim/scenario/runner.clj framework/src/resolver_sim/state.clj

grep -rn "nextjournal.clerk\|scicloj.tablecloth\|sp1\|cartesi" \
  framework/src/resolver_sim/{pro_rata,yield,scenario,contract_model,evidence,execution,hash,util}/

# Consumer count
grep -rl "resolver-sim.contract-model.replay\b" framework/src/resolver_sim/ | grep -v "contract_model"
grep -rl "resolver-sim\.scenario\.runner\b" framework/ --include="*.clj"
grep -rl "resolver-sim\.state\b" framework/ --include="*.clj"
grep -rl "resolver-sim\.protocols\.protocol\b" framework/ --include="*.clj" | wc -l

# Cycle detection
grep -rl "resolver-sim.contract-model.replay" framework/src/resolver_sim/scenario/ --include="*.clj"
grep -rl "resolver-sim.scenario.runner" framework/src/resolver_sim/contract_model/ --include="*.clj"

# Layer 2+ tracing
grep "(:require" framework/src/resolver_sim/evidence/chain.clj
grep "(:require" framework/src/resolver_sim/execution/context.clj
grep "(:require" framework/src/resolver_sim/scenario/theory.clj
grep "(:require" framework/src/resolver_sim/scenario/expectations.clj
# etc.

# DB/forbidden check in pro-rata and yield subtrees
grep -rl "next.jdbc\|grpc\|clerk\|tablecloth" framework/src/resolver_sim/pro_rata/ framework/src/resolver_sim/yield/

# Public function signatures
grep -n "^(defn " framework/src/resolver_sim/contract_model/replay.clj
grep -n "^(defn\|^(defmulti" framework/src/resolver_sim/scenario/runner.clj

# File counts
find framework/src/resolver_sim/contract_model -name "*.clj" | wc -l
find framework/test -name "*.clj" | wc -l
```

---

## Reconciliation 2026-12-19

**Scope:** logical decoupling evidence only. No source file under `framework/src` was changed and no namespace was renamed or moved. Verification legend: **[RUN]** = established by executing code; **[READ]** = established by reading source at the cited line.

### R1. Candidate-core changes since 2026-12-16

* `scenario.simulate` (`scenario/simulate.clj`) is new. It requires only `contract-model.replay`, `protocols.protocol`, `scenario.expectations` (lines 21-23) and adds no evidence/Sew edge of its own. All of its coupling is inherited from `replay` and `expectations`. [READ, RUN]
* `canonical-transition` requires only `hash.canonical` and `hash.reference` (lines 11-12). Clean. [READ]
* `protocols.counter` and `protocols.transfer` require only `protocols.protocol` and `time.context`. Clean. [READ]
* `protocols.protocol` has gained `InvariantCatalog` (`invariant-ids`, line 229); `scenario.simulate/declared-checks` uses it. [READ]
* `state.clj`, `scenario.runner`, `replay.metrics`, `replay.validation`, `replay.frames`, `replay.profile-adapter` ns forms are unchanged. [READ]

### R2. Blocking edge re-verification

| # | Edge (2026-12-16 location) | Current location | Status |
|---|---|---|---|
| 1 | `replay.clj:15` require `evidence.config` | `replay.clj:15` (use at 555-560) | unchanged |
| 2 | `replay.clj:16` require `evidence.capture` | `replay.clj:16` (use 400-402) | unchanged |
| 3 | `replay.clj:33` require `evidence.chain` | `replay.clj:33` (use 532-533, 580, 586) | unchanged |
| 4 | `replay.clj:34` require `evidence.timestamping` | `replay.clj:34` (use 570) | unchanged |
| 5 | `checkpoints.clj:10` require `evidence.chain` | `checkpoints.clj:10`, single use at 1124 | unchanged |
| 6 | `execution.clj:11` require `evidence.chain` | `execution.clj:12` | moved (+1) |
| 7 | `execution.clj:12` require `evidence.node` | `execution.clj:13` | moved (+1) |
| 8 | `execution.clj:13` require `evidence.capture` | `execution.clj:14` | moved (+1) |
| 9 | `temporal.clj:67-87` Sew action keys in `deadline-action-config` | `temporal.clj:66-87` (use at 103) | unchanged |
| 10 | `checkpoints.clj:1011` `strategic-checkpoint-actions` | `checkpoints.clj:1009-1011`, used 1023, 1028 | unchanged |
| 11 | `analysis.clj:101` `"execute_resolution"` | `analysis.clj:101` | unchanged |
| 12 | `execution.clj:81` `"execute_resolution"` | `execution.clj:82` (`experimental-fault-result`, 76-88) | moved (+1) |
| 13 | `state.clj:16-123` Sew-keyed descriptors | `state.clj:16-123`; recogniser 130-143 | unchanged |
| 14 | `state.clj:242` `:sew/runtime` in `state-assurance` | `state.clj:242` | unchanged |
| 15 | `yield.clj:17` require `protocols.yield` | `yield.clj:17` | unchanged |
| 16 | `analysis.clj:12-13` yield-metrics, yield-provider-metrics | `analysis.clj:12-13` (use 75-78) | unchanged |
| 17 | `expectations.clj:13` require `yield.invariants` | `expectations.clj:13` (use 127-168) | unchanged |
| 18 | `expectations.clj:55-69` `sew/escrow/N`, yield path aliases | same range | unchanged |
| N1 | (not listed) `execution.clj:15` require `io.event-evidence`, `:17` `util.evidence`, `:21` `yield.risk-monitor` | `execution.clj:15,17,21` | **new** to inventory |
| N2 | (not listed) `replay.clj:32` require `yield.risk-monitor`; `risk/with-fresh-risk-context` at 473, 534, 796, 994 | `replay.clj:32` | **new** to inventory |
| N3 | (listed as clean) `flags.clj:133-146` hardcodes `"sew-v1"`/`"yield-v1"` for `:metrics-profile` and the `:world-checkpoint-actions` default | `flags.clj:134-135,142,146` | **new** (flags was recorded clean) |
| N4 | (listed as clean) `profile_adapter.clj:222` `defmethod simple-execution-plan [:simple "yield-v1"]` | `profile_adapter.clj:222-234` | **new** |
| N5 | `replay.clj:59-79` deprecated `sew-*` bridges via `preg/get-protocol "sew-v1"` | `replay.clj:59,67,73,79` | known, still present |
| N6 | `replay.clj:385, 600-601` `requiring-resolve` of `replay.yield` | lazy, no load-time edge | **removed as load edge** (yield.clj is no longer required by replay.clj) |
| N7 | `definitions.registry` -> `evidence.confidence` | via `definitions.registry` (RUN path) | **new** (reached through `analysis -> definitions.registry`) |
| N8 | `scenario.runner` requires `io.reasoning-registry`, `io.reasoning-capsule` (lines 28-29) | same | previously "clean"; fails the `io.*` allowlist |

No edge from the listed set was removed outright. The only structural change is that `replay.clj` reaches yield code lazily for `replay-yield-scenario` (N6), but `yield.risk-monitor`, `yield.invariants` and `scenario.yield-metrics` still load eagerly (see R5).

### R3. Application-specific content in the generic core, and available extension points

| Category | Content (file:line) | Existing extension interface | Verdict |
|---|---|---|---|
| Temporal rules | `temporal.clj:66-87` six Sew action names with deadline kinds, boundaries, error keywords, `:sew/appeal-window-open` rule id | `TemporalDeadlines/deadline-for` (`protocol.clj:77-80`) already supplies deadlines per kind. `effective-temporal-rules` (`temporal.clj:128-134`) already merges `:temporal-rules` from context | Existing hook suffices for rules; the **action->kind table** needs one new optional hook (for example a `deadline-action-config` entry supplied through the context or a registry capability). Move the table to `protocols/sew`, leave the generic rule reading it from context |
| Checkpoint policy | `checkpoints.clj:1009-1028` `strategic-checkpoint-actions`; `flags.clj:139-147` defaults to `[]` for non-Sew protocol ids and to the Sew set only when `:world-checkpoint-actions` is nil for `sew-v1` | `:world-checkpoint-actions` replay flag already overrides per scenario/opts | Existing hook; Sew should pass its set through opts/profile. Needs no new interface, only moving the literal and the `"sew-v1"` test out of `flags.clj` |
| State descriptors | `state.clj:16-123` (Sew, assurance, lab, sim descriptors), `130-143` recogniser, `242-259` Sew-only assurance branch | None. `state.clj` has a closed catalogue | **New optional hook**: `register-model!` (data registry owned by `state`) or a protocol-level descriptor provider. State is a pure-data module, so the smallest change is a registry atom with the generic descriptors left in place |
| Expectation parsing | `expectations.clj:55-69` `sew/escrow/N` and `:yield-*` path aliases; `:13` and `127-168` yield invariant evaluation | `InvariantCatalog` and `check-invariants-*` exist for invariants; none for path normalisation | Invariants: use adapter `InvariantCatalog` for yield too. Paths: **new optional hook** (path-alias map supplied by the adapter or registry) |
| Metrics | `analysis.clj:12-13,70-78` yield merge by `:metrics-profile`; `analysis.clj:98-107` `resolution_reverted_on_failure` metrics keyed on `"execute_resolution"`; `flags.clj:134-135` profile defaulting | `EconomicModel` (`metric-vocabulary`, `accum-protocol-metrics`, `summarise-batch`), `AnalysisModule` via `protocol-registry/get-capability :replay/finalize-result` | Existing hooks cover yield merge (route through the `AnalysisModule` capability). The `execute_resolution` metrics need an `EconomicModel`-style hook (the inventory proposed `resolution-action?`); keep the metric key names unchanged for compatibility |
| Fault injection | `execution.clj:76-88` `experimental-fault-result` reads `[:scenario :fault-injection]`, fixed to kind `:distribution-dependency-failure` and action `"execute_resolution"` | None. It runs ahead of `dispatch-action` | **New optional hook**: let the adapter (or a context-supplied function) answer "inject a fault for this event". The generic part is the `:seq` match and the result shape; the kind and action name belong to the adapter |
| Yield replay | `replay/yield.clj` whole file; `profile_adapter.clj:222-234` | `simple-execution-plan` is an open multimethod keyed on protocol id | Already extensible by dispatch value; the yield `defmethod` can be defined from the yield package. `replay.yield` is already lazily resolved from `replay.clj` |
| Risk monitor | `replay.clj:32,473,534,796,994`; `execution.clj:21,1057` | none | `risk/with-fresh-risk-context` and `risk/events` are yield-owned but used around every run. Needs a no-op default context; see step 5 below |

### R4. Deterministic facts versus persistence, evidence and attestation

| Concern | Where | Class |
|---|---|---|
| World state roots, `world-state-root`, simulation protocol/dependency/resume-input roots (`checkpoints.clj`, re-exported `replay.clj:107-163`) | commitment | Deterministic fact. Stays in core |
| Trace, receipts, rejected entries, invariant statuses, halt reasons, outcome (`execution.clj`, `replay-events` at `replay.clj:340-520`) | execution | Deterministic fact. Stays in core |
| Checkpoint log construction and collision detection (`checkpoints.clj` to about 1000) | commitment | Deterministic fact |
| Checkpoint retention policy (`apply-checkpoint-policy-*`, 1030-1090) | policy | Deterministic; its action list is application policy (R3) |
| `proto/world-snapshot` + `hc/project-committable-content` (`execution.clj:143-155`) | commitment projection | Deterministic fact (pure hashing) |
| `content-store/put-if-absent!`, `atomic-file/write-text!` (`checkpoints.clj:357,567,668,824`) | persistence | Optional sink |
| `chain/register-evidence!` in the transition path (`execution.clj:169`) | evidence DAG | Optional sink with mandatory mode (see R4a) |
| `ev/emit-evidence!` (`execution.clj:128`), `evcapture/capture-event-evidence!` (`:143`) | evidence capture | Optional sink |
| `evidence-node/emit-execution-node!` (`execution.clj:25`, best-effort, logs on failure) | evidence DAG | Optional sink |
| `emit-invariant-attestation!` (`execution.clj:197-222`), invariant-failure (`:250`), projection evidence (`:278`) | evidence DAG | Optional sink; the **hashes** (`hc/hash-with-intent`) are deterministic and remain computable without a sink |
| `emit-checkpoint-evidence!` (`checkpoints.clj:1124`) | evidence DAG | Mandatory when `:require-checkpoint-evidence?`; see R4a |
| `chain/finalize-and-attest!` with `:private-key-path`, `:tsa-url` (`replay.clj:563-584`) | signing, timestamping, attestation | Optional sink |
| `chain/register-scenario-snapshot!` (`replay.clj:586`), theory diagnostics file write (`replay.clj:555-561`) | persistence | Optional sink |
| `chain/with-fresh-registry`, `with-fresh-chain-cursor` (`replay.clj:532-533`) | evidence DAG scope | Belongs with the sink |

#### R4a. Injectable sink design and what stays mandatory [READ, design only]

* The seam already exists: `replay-events` is documented as free of chain I/O and signing, and `replay-with-protocol` layers `chain`, `ts`, `evcfg` and risk monitoring around it (`replay.clj:523-590`). The remaining load-time edges come from the per-step calls inside `execution.clj` and the single call in `checkpoints.clj:1124`, plus the eager requires in `replay.clj`.
* Make the three per-step call families go through one optional sink map in the execution context (for example `:evidence-sink {:register! :capture! :emit-node! :checkpoint!}`), resolved with `requiring-resolve` or injected by `replay-with-protocol`. Defaults are chosen by the entry point, not by the kernel: `replay-with-protocol` installs the evidence-chain sink; `simple-replay`/library use installs none.
* **Must remain mandatory, with fail-closed behaviour preserved:**
  1. A run whose flags request evidence (`:evidence-mode` is `:all` or `:essential` **and** the entry point is `replay-with-protocol`, or `:require-checkpoint-evidence?` is true) with no sink installed must throw rather than skip. Today `emit-checkpoint-evidence!` already throws `:required-checkpoint-evidence-failed` when `required?`; keep exactly that, treating a missing sink the same as a failed registration (`checkpoints.clj:1126-1130` checks the returned hash equals the evidence hash).
  2. The registered-hash equality check on checkpoint evidence stays in core; only the registration function is injected.
  3. `:required-world-checkpoint-boundaries` and the `::invalid-required-checkpoint-boundaries` pre-check in `replay-events` stay in core and unchanged.
  4. `scenario.simulate` qualification keeps requiring positive evidence for each declared check (`replay-qualification` `:qualifies?`); a run executed with no sink is exploratory at most, never qualified when evidence is required.
  5. Verification (`chain/finalize-and-attest!` and downstream hash verification) stays fail-closed: an absent signing key or failed attestation must continue to fail the full path rather than degrade to unsigned success. Only the choice to run that path moves to the caller.
  6. Best-effort emissions (transition evidence, invariant attestation, node emission) remain best-effort as today; making them injectable must not turn a logged failure into silent success or the reverse.
* The invariant-attestation, invariant-failure, projection and checkpoint evidence **hash computations** use `hc/hash-with-intent` only; they can stay in core as pure builders so deterministic commitments are available with or without a sink.

### R5. Classpath check [RUN]

Script: `scripts/simulator/standalone_classpath_check.clj`. Run: `clojure -M:test scripts/simulator/standalone_classpath_check.clj` (reports and exits 0) or with `--strict` (exits 1 while violations exist; `SIM_STRICT=1` also works with `-i`). Roots: `scenario.simulate`, `protocols.counter`, `protocols.transfer`. Wall time about 14 s. Exit codes observed: plain run 0, `--strict` run 1.

```
loaded: 91 resolver-sim namespaces, 36 external namespaces
:violation-count 38
:violations-by-category {:benchmark 2, :evidence 7, :io 4, :yield 14, :crypto 11}
```

First-cut edges (each violation's shortest require path is in the script output):

* `contract-model.replay` directly loads `evidence.capture`, `evidence.chain`, `evidence.config`, `evidence.timestamping`, `yield.risk-monitor`.
* `contract-model.replay.execution` loads `evidence.node`, `io.event-evidence`; `replay.checkpoints` loads `io.atomic-file`, `io.content-addressed-store`.
* `evidence.chain` -> `benchmark.signing` -> `buddy.core.*` (11 external crypto namespaces); `evidence.node` -> `benchmark.integrity`, `evidence.reachability`, `io.edn`.
* `replay.analysis` loads `scenario.yield-metrics` and `scenario.yield-provider-metrics`; `scenario.expectations` loads `yield.invariants` which brings 8 more `yield.*` namespaces.
* `definitions.registry` loads `evidence.confidence`.
* Not flagged by the allowlist but present: `pro-rata.*` (via `execution.context`), `economics.progress`, `pro-rata-contract.*`, `execution.api`, `execution.checkpoint`.

Observations: the graph is fully loadable today with counter and transfer, so the inventory's "smoke test does not load" claim is now corrected: the minimal path **loads and works**, it simply drags the evidence, yield and crypto subtrees in. `scenario.runner` is not in this closure.

### R6. Ordered logical-decoupling steps

Each step is one namespace-level, behaviour-preserving change; the guard is the ratchet script plus the named test. Steps 1-2 are the cheapest and reduce the violation count most.

1. `scenario/expectations.clj`: replace the eager `yield.invariants` require with a lazy `requiring-resolve` inside `yield-invariant-registered?`/`holds?` (or an adapter `InvariantCatalog` lookup). Expected effect: removes about 12 `yield.*` violations from the simulate closure. Guard: `bb test:sew`-class expectation tests for yield invariants plus `--strict` count drop.
2. `contract_model/replay/analysis.clj`: lazy-resolve `scenario.yield-metrics`/`yield-provider-metrics` inside `merge-metrics-for-profile` (only the yield branches), or move behind the `AnalysisModule` capability. Guard: existing yield replay and metrics tests; golden-vector on a counter/transfer run (unchanged result).
3. `contract_model/replay.clj` and `replay/execution.clj`: make `yield.risk-monitor` a lazy/no-op default (risk context only when `:yield-v1`), keeping `risk/events` behaviour for yield. Guard: yield risk-monitor tests, `--strict` count.
4. `replay/execution.clj`: introduce the optional `:evidence-sink` from R4a, default preserved, behind `requiring-resolve`. Guard: existing evidence-mode tests (`:all`, `:essential`, `:none`) and a new test asserting a missing sink with required evidence fails closed.
5. `replay/checkpoints.clj`: inject `chain/register-evidence!` and the content-store/atomic-file backends; keep `emit-checkpoint-evidence!` required-mode semantics. Guard: checkpoint evidence and recovery receipt tests.
6. `contract_model/replay.clj`: move `chain`, `ts`, `evcfg`, `evcapture` requires into `replay-with-protocol` via lazy resolution (kernel `replay-events` untouched). Guard: `replay-with-protocol` signing/attestation tests; strict classpath check should now report only `definitions.registry` and the remaining yield-free items.
7. `definitions/registry.clj`: lazy-load `evidence.confidence`. Guard: definitions registry tests.
8. `replay/temporal.clj` + `replay/flags.clj`: move the deadline action table and the `"sew-v1"` checkpoint/metrics defaults into the Sew adapter, supplied via context `:temporal-rules`/`:world-checkpoint-actions`. Guard: temporal rule tests and Sew replay golden traces (must be byte-identical).
9. `replay/execution.clj` and `replay/analysis.clj`: replace both `"execute_resolution"` literals with an adapter hook (fault injection and `resolution_reverted_on_failure`). Guard: fault-injection and metrics tests; metric keys unchanged.
10. `state.clj`: registry for model descriptors with the Sew entries registered from `protocols/sew`. Guard: `state.workbench` tests.
11. `scenario/expectations.clj`: path-alias hook for `sew/escrow/N` and `:yield-*`. Guard: expectation path tests.
12. `scenario/runner.clj`: lazy or optional `io.reasoning-*`; `execution.context`: lazy `pro-rata.engine`. Guard: runner tests.

When the strict check reports zero for the six categories (after steps 1-7), flip the script into CI as the ratchet, then continue with 8-12 for application semantics.

### R7. Verification summary

| Claim | Status |
|---|---|
| Edge locations in R2 (requires, literals, descriptor ranges) | READ at current line numbers |
| `simulate`, `counter`, `transfer` load together; closure sizes and violation list in R5 | RUN |
| `--strict` exits 1 and plain mode exits 0 | RUN |
| Transitive path for each violation | RUN (breadth-first over ns-form symbols; approximate for macro-generated requires) |
| Extension interface assessments (R3), sink design (R4a), step ordering (R6) | READ / design; no step executed or tested |

### R8. Progress on the decoupling order (2026-12-19)

Steps 1 and 2 are done; the others are not started.

| Step | Status | Evidence |
|---|---|---|
| 1. `scenario.expectations` loads `yield.invariants` lazily, and only for ids in the `yield` namespace | Done | violations 38 to 25 with step 2 (measured together); yield invariants test unchanged (51 pass, 10 fail, same as before the change) |
| 2. `contract-model.replay.analysis` resolves yield metrics on demand | Done | see step 1; scenario, contract-model, yield, protocols and economics namespaces rerun with identical results |
| 3. Replay resolves the risk monitor through `contract-model.replay.run-scope` | Done | violations 25 to 24 (yield now 0). The scope is a no-op when the monitor is not loaded and loads it first when a run forbids short circuits, so `:fail-on-short-circuits` cannot pass because the domain was absent. `run_scope_test`; the 70 affected namespaces rerun with identical results |
| 4-12 | Not started | See R7 |

The ceiling is pinned at 25 in `framework/test/resolver_sim/simulator/standalone_classpath_ratchet_test.clj` (opt-in; starts a JVM). Lower it as each step lands.

**Finding.** `yield/invariants-test` regressed from 1 failure to 10 at the GS-00 foundation remediation commit (`zzmptqok`), not at the decoupling steps: the yield replay path records no per-invariant results, so `:yield/index-monotone` reports `:not-evaluated` under strict qualification. Strictness was not relaxed here. The repair is for the yield replay path to record per-invariant evidence.

### R9. Evidence commitments separated from signing (2026-12-20)

`evidence/chain.clj` mixed the in-memory commitment registry with signing,
timestamping and forensic finalisation. The registry, chain cursor, link hashing,
`register-evidence!`, `inject-chain-fields`, `index-artifact-entry`,
`register-additional-artifact!` and `compute-file-sha256` now live in
`resolver-sim.evidence.chain-registry`, which requires only evidence.config,
hash.canonical and logging. `evidence.chain` keeps a delegate for every
previously public name, so no external caller changed. `replay.clj`,
`replay/execution.clj`, `replay/checkpoints.clj`, `evidence/node.clj` and
`io/event_evidence.clj` use the registry; `replay-with-protocol` resolves
`finalize-and-attest!`, the signing key and password, the TSA url and
`*allow-dirty*` on demand through `requiring-resolve`, with no catch, so the
signed, attested path stays mandatory where it is requested and fails loudly if
its support cannot load.

Result: the standalone closure no longer contains evidence.chain,
evidence.timestamping, benchmark.signing or any buddy namespace. Violations 24
to 9 (the checker now treats `evidence.chain-registry` and `evidence.config` as
commitment-layer namespaces). Test results unchanged on the 82-namespace
harness (1097 tests, 3401 pass, 3 fail, 13 error before and after; the failures
and load errors are pre-existing); `evidence.chain-test` 64 tests, 199
assertions pass.

Remaining (persistence and DAG, the next cut): evidence.node (+reachability,
benchmark.integrity, io.edn) via `replay.execution`; io.event-evidence via
`replay.execution`; io.atomic-file and io.content-addressed-store via
`replay.checkpoints`; evidence.capture directly from `replay`; evidence.confidence
via `definitions.registry`. These need an evidence sink so a commitments-only
run does not write nodes, event files or checkpoints, and the sink must label
such a run as unattested.

### R10. Evidence persistence made opt-in; standalone closure at zero (2026-12-20)

New replay flag `:evidence-persistence` (`:persisted`, the default and unchanged
behavior, or `:memory`).

- `:persisted` resolves the persistence code on demand: the event-evidence file
  capture (`io.event-evidence`), node persistence (`evidence.node`) and
  checkpoint storage (`io.atomic-file`, `io.content-addressed-store`).
- `:memory` derives and registers the same commitments in the in-memory
  registry (`evidence.capture/commit-event-evidence!`: the same evidence build,
  chain link and registration, no file writes) and loads no persistence code.
  Registered commitments are identical across the two modes (tested). Node
  emission is skipped, so the execution-node hash in trace extensions is nil in
  `:memory`.
- Fail closed: `:memory` with `:require-checkpoint-evidence?` throws
  `:evidence-persistence-required-by-policy`; an unknown value throws
  `:invalid-evidence-persistence`. Known gap: checkpoint persistence for a
  caller that passes a store still persists; there is no further policy check
  beyond the flag.
- `scenario.simulate` defaults to `:memory` and reports
  `[:execution :evidence] = {:persistence :memory :attestation :unattested}`.
  Qualification is unchanged by the mode. An attested record comes only from
  `replay-with-protocol`, which still resolves signing, timestamping and
  attestation on demand and fails loudly if they cannot load. This is the
  distinction between commitments-only and attested runs.

Standalone closure (`standalone_classpath_check.clj`): 0 violations, from 38.
Allowlisted as commitment-layer namespaces (they derive and register
commitments only; no persistence, signing or timestamping): `evidence.chain-registry`,
`evidence.config`, `evidence.capture`, `evidence.confidence`. The ratchet
ceiling is 0.
