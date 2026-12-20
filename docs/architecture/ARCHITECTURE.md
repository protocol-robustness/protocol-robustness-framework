# Protocol Robustness Framework — Architecture

> **Path note (2026-12-20).** Paths, commands and revisions in this document may predate the repository extraction. Treat cited paths as historical unless the text says otherwise. Current layout: [`../research/REPOSITORY_LAYOUT.md`](../research/REPOSITORY_LAYOUT.md); current pins: [`../research/EXTRACTED_REPOSITORIES.md`](../research/EXTRACTED_REPOSITORIES.md). Tracked in [`docs/research/DOCUMENTATION_GAP_REGISTER.md`](../research/DOCUMENTATION_GAP_REGISTER.md).

## What this is

A framework for adversarial testing and robustness analysis of decentralised
protocols — escrow, dispute resolution, coordination, multi-agent Ethereum
protocols. The framework is protocol-agnostic. Sew is the flagship external
protocol package; core also ships `yield-v1` and `dummy` adapters and supports
independently owned protocol and extension packages.

The framework operates at two levels:

1. **Deterministic replay** (`contract_model/`, `protocols/`) — step-by-step
   execution of protocol scenarios against adversarial strategies; invariants
   are checked at every transition; traces are recorded.

2. **Statistical simulation** (`sim/`, `stochastic/`) — probabilistic Monte
   Carlo phases that test incentive properties across parameter spaces.

---

## Two-engine design

See `docs/architecture/REPLAY_ENGINE_ARCHITECTURE.md` for the full architecture of
the deterministic replay and statistical simulation engines, their adapter interface
design, namespace boundaries, and dispatch flow.

## Temporal semantics contract (event-time vs valid-time vs record-time)

To avoid overloading one timestamp with multiple meanings, the framework uses
three distinct temporal notions:

- **event-time**
  - Scenario/replay logical time from events (`:time`) and world snapshots
    (`:block-time`).
  - This is protocol-simulation time used for transition semantics,
    invariant checks, deadlines, and ordering.

- **valid-time**
  - XTDB bitemporal truth time (`_valid_from`) used by
    `FOR VALID_TIME AS OF ...` queries.
  - In this repo, valid-time is derived from simulated block-time and represents
    when a persisted fact is considered true in simulated-chain time.

- **record/system-time**
  - Host ingestion/write clock time (when the row/doc was written in real life).
  - Useful for ops/debugging, but **not** used for protocol semantics.

### Policy

1. Protocol semantics and invariants must use **event-time** only.
2. Historical snapshot queries must use explicit **valid-time** (`*-at` APIs).
3. Reporting should expose whether a result used latest/mixed reads vs explicit
   valid-time snapshots.
4. Write paths that emit ordered temporal records should reject decreasing
   valid-time within a run.

```
┌─────────────────────────────────────────────────────────────────┐
│  Replay engine  (contract_model/replay.clj)                     │
│  Protocol-agnostic harness. Drives event sequences, collects    │
│  metrics, calls invariant checks. Knows nothing about escrow,   │
│  disputes, or bonds.                                            │
│                          │                                      │
│              SimulationAdapter interface                        │
│                          │                                      │
│        ┌─────────────────┴──────────────────┐                  │
│        │ Core adapters    │ External protocol packages           │
│        │ yield-v1, dummy  │ e.g. Sew via :with-sew               │
│        │                  │ Each supplies its own domain logic   │
│        │                  │ and registers through the protocol   │
│        │                  │ capability facade.                   │
│        └─────────────────────────────────────┘                  │
└─────────────────────────────────────────────────────────────────┘
                          │
              Statistical simulation layer
              (sim/*, stochastic/*, adversaries/*, ...)
```

---

## Adapter interfaces

The replay engine interacts with all protocols through three Clojure
`defprotocol` interfaces defined in
`framework/src/resolver_sim/protocols/protocol.clj`. The engine checks
`satisfies?` at runtime for the optional ones.

### 1. `SimulationAdapter` — mandatory

The minimal contract required for deterministic replay, invariant checking,
and trace generation.

| Method | Purpose |
|--------|---------|
| `protocol-id` | Stable string identifier (`"sew-v1"`, `"dummy"`) |
| `init-world` | Construct initial world-state from a scenario map |
| `build-execution-context` | Build the context passed opaquely to `dispatch-action` |
| `dispatch-action` | Apply one event to the world; returns `{:ok bool :world world' :error kw}` |
| `check-invariants-single` | Single-world invariant checks |
| `check-invariants-transition` | Cross-transition invariant checks |
| `world-snapshot` | Lean serializable world snapshot for trace output |
| `available-actions` | Valid action maps available to an actor in the current world |
| `resolve-id-alias` | Resolve string ID aliases in event params to entity IDs |
| `created-id` | Return the entity ID created by a `create-*` action, or nil |
| `open-entities` | Seq of entity IDs still unresolved at end of scenario |
| `project-state` | Execute a protocol-specific read-only state projection query |

### 2. `EconomicModel` — optional

Required for adversarial metrics and payoff analysis. The engine degrades
gracefully if this is absent.

| Method | Purpose |
|--------|---------|
| `adversarial-event?` | Classify an event as adversarial (affects attack-success/failure counters) |
| `classify-event` | Tag an event with metric labels |
| `metric-vocabulary` | Protocol-specific metric keyword set |
| `accum-protocol-metrics` | Update the metrics accumulator after each event |
| `summarise-batch` | Compute summary statistics over a batch of trial outcomes |
| `advisory` | Protocol-specific analysis (action suggestions, attack-surface signals) |

### 3. `AnalysisModule` — optional

Required for differential testing, formal projections, and mechanism
validation. Used in equilibrium-concept validation suites.

| Method | Purpose |
|--------|---------|
| `compute-projection` | `[projection hash]` for differential testing |
| `classify-transition` | Trace metadata for a completed transition |
| `trace-projection` | Terminal trace projection for a replay result |
| `io-projection` | Protocol I/O projection (e.g. `:funds-ledger-view` read-only accounting view) |
| `mechanism-property-validators` | Protocol-specific mechanism validators |
| `equilibrium-concept-validators` | Protocol-specific equilibrium validators |
| `reference-model` | Idealised reference model result for a scenario |

---

## How protocols plug in

Core defines protocol adapter contracts; it does not own a complete protocol
implementation. Sew is the flagship external protocol package, maintained in
`Sew-Protocol/prf-sew-model-extensions` and selected through `:with-sew`.

A protocol package supplies:

- a `SimulationAdapter` implementation (the mandatory replay contract);
- optional `EconomicModel` and `AnalysisModule` implementations;
- protocol-owned action dispatch, state transitions, invariants, and
  projections;
- optional package-owned bootstrap code that registers the adapter and any
  protocol capabilities.

The adapter must keep protocol semantics pure. It must not derive state
transitions from hidden filesystem, network, database, wall-clock, or
process-global state. Domain logic may live in the protocol package rather than
in this repository.

### Protocol registry

`framework/src/resolver_sim/protocols/registry.clj` maps core protocol IDs to
adapter instances. Optional protocols register through package-owned
bootstraps and the versioned
`resolver-sim.extensions.api.protocol.v1` capability facade. The replay engine
looks up adapters by ID at runtime.

Core IDs:

```clojure
{"yield-v1" resolver-sim.protocols.yield/protocol
 "dummy"    resolver-sim.protocols.dummy/protocol}
```

There is no default protocol. Generic entry points must receive a protocol ID
explicitly; the Sew package registers `sew-v1` when the `:with-sew` dependency
set is selected.

---

## Namespace map

The current source map is organized by ownership boundary rather than by a
single protocol's internals:

```text
framework/src/resolver_sim/
  contract_model/       deterministic replay harness (pure, protocol-agnostic)
  protocols/            adapter contracts and core adapters
    protocol.clj          SimulationAdapter, EconomicModel, AnalysisModule
    registry.clj          protocol-id -> lazily resolved adapter instance
    yield.clj             yield-v1 file-backed adapter
    dummy.clj             test adapter
    common/               shared actor-resolution helpers
    research/             research adapter/runner extensions
  extensions/           package manifests, capability registry, frozen
                        resolution, lockfiles, invocation envelopes,
                        and versioned API facades
  composition/          capability combination, compilation, plans,
                        execution, obligations, and comparability
  economics/            canonical payoff and economics calculations
  evidence/             evidence records, chains, attestations, registries
  assurance/            authority, admission, and verification boundaries
  pro_rata/             PRF host integration for portable allocation
  stochastic/ sim/      statistical and adversarial simulation
  db/                   XTDB persistence (imperative shell)
  io/                   file and artifact I/O (imperative shell)
  cli/ commands/        registry-backed CLI and command handlers
  server/               gRPC server and session management
  tools/                repository maintenance utilities

yield_runtime_src/
  resolver_sim/yield/   portable yield state, accounting, modules, risk,
                        and evidence runtime

protocols_src/
  resolver_sim/         remaining protocol-integration support code;
                        not the Sew behavioral model
```

Protocol-specific domain logic, including Sew's state machine, accounting,
resolution, scenarios, and tests, is owned by the external protocol packages.
See [`../SYSTEM_OVERVIEW.md`](../SYSTEM_OVERVIEW.md) and
[`../research/EXTRACTED_REPOSITORIES.md`](../research/EXTRACTED_REPOSITORIES.md)
for the current ownership and pins.

---

## Functional core / imperative shell boundary

```
FUNCTIONAL CORE (no I/O, testable without a live DB or filesystem)
  contract_model/*   protocols/*   stochastic/*   sim/*
  governance/*       adversaries/* oracle/*
  economics/*        canonical/*

IMPERATIVE SHELL (effectful)
  db/*       — XTDB reads/writes
  io/*       — filesystem reads/writes
  server/*   — gRPC session state
  core.clj   — CLI entry point
```

**Rule**: namespaces in the functional core must never import `db/*` or
`io/*`. Shell code flows inward; core code never reaches out.

---

## Layering rules

| Namespace | May import | Must NOT import |
|-----------|-----------|----------------|
| `protocols/protocol.clj` | nothing | everything else |
| `contract_model/*` | `protocols/protocol` | anything else |
| `protocols/dummy.clj` | `protocols/protocol` | everything else |
| external protocol adapters | `protocols/protocol`, `extensions.api.protocol.v1`, own package namespaces | core implementation namespaces outside versioned facades |
| `stochastic/*` | nothing outside `stochastic/` | everything else |
| `sim/*` | `contract_model/*`, `protocols/*`, `stochastic/*`, `governance/*`, `adversaries/*`, `oracle/*` | `db/*`, `io/*` |
| `governance/*`, `adversaries/*`, `oracle/*` | `stochastic/*` only | `db/*`, `io/*` |
| `db/*` | `contract_model/*`, protocol adapters | `sim/*` |
| `io/*` | `stochastic/*`, `sim/*` | `db/*` |
| `core.clj` | everything | — |

**Key invariant**: the functional core is fully testable without a running
XTDB instance or filesystem. `db/` and `io/` are the only namespaces with
side effects.

---

## Design principles

- **Functional core, imperative shell** — all protocol logic and simulation
  logic is pure. Only `db/` and `io/` have side effects.
- **Explicit RNG** — randomness is a parameter, never implicit. Same seed +
  params → identical output, byte-for-byte.
- **Pluggable adapters** — the replay engine knows only `SimulationAdapter`.
  Adding a new protocol means implementing the adapter interfaces and
  registering an id in `protocols/registry.clj`.
- **Reproducibility** — every run captures git SHA, seed, JVM version, and
  params in `metadata.edn`.

---

## Testing

**Canonical test runner**: `./scripts/test.sh [mode]`

| Mode | What runs |
|------|-----------|
| `all` (default) | PRF-owned unit, invariant, and fixture targets; Sew tests are excluded |
| `unit` | Clojure unit tests only |
| `invariants` | PRF-owned deterministic invariant target |
| `suites` | Fixture suites (all-invariants + equilibrium-validation) |

Unit test namespaces:
- `framework/test/resolver_sim/protocols/protocol_adapter_test.clj` — adapter interface parity
- `framework/test/resolver_sim/contract_model/` — replay kernel tests
- external Sew package test roots — state machine, invariants, lifecycle, and scenarios (selected with `:with-sew`)

Integration tests in `framework/test/resolver_sim/db/` require a live XTDB instance on localhost:5432.

---

## External integration boundary

Protocol adapters and optional integrations must keep their dependencies
explicit. A protocol package may depend on the versioned PRF extension
facades; core must not acquire a reverse dependency on that protocol
implementation. External persistence, evaluation, or notebook integrations
are optional unless the selected workflow declares them. The current
ownership and pin map is in
[`../research/EXTRACTED_REPOSITORIES.md`](../research/EXTRACTED_REPOSITORIES.md).

---

## XTDB persistence layer

Two tables, auto-created on first write:

| Table | Purpose |
|-------|---------|
| `sim_trial_results` | One row per simulation trial — adapter id, outcome, invariant results, params/metrics blobs |
| `sim_entity_events` | One row per entity state transition — protocol-agnostic event stream with valid-time semantics |

`_valid_from` = simulated block timestamp. Queries with
`FOR VALID_TIME AS OF` reproduce world state at any point in the simulated
chain timeline.

Pass `nil` as datasource to skip all writes — enables offline runs and unit
tests without a live XTDB instance.


---

## Appendix A: Namespace → Layer Map

> Merged from `docs/architecture/layers.md` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)*.

### Layer definitions

| Layer | Meaning |
|---|---|
| Framework Substrate | Reusable mechanics/infrastructure that remains protocol-agnostic (or adapter-pluggable). |
| Adapter Contract | Interface boundary and adapter wiring points. |
| Sew Protocol Model | Sew protocol model (primary validation target) and tightly coupled Sew-specific modules. |
| Research Track | Exploratory/phase-study modules and evidence-generation code not treated as stable framework API. |

> Rule of thumb: classification follows dominant intent, not every incidental use.

| Namespace / Path | Layer | Notes |
|---|---|---|
| `resolver-sim.contract-model.*` | Framework Substrate | Deterministic replay kernel, protocol-agnostic orchestration. |
| `resolver-sim.protocols.protocol` | Adapter Contract | Core protocol interface contracts. |
| `resolver-sim.protocols.registry` | Adapter Contract | Adapter registry/wiring boundary. |
| `resolver-sim.protocols.common.*` | Framework Substrate | Reusable adapter flow-control wrappers. |
| `resolver-sim.protocols.dummy` | Adapter Contract | Minimal reference for adapter conformance. |
| `resolver-sim.protocols.yield` | Adapter Contract | Core `yield-v1` adapter. |
| `resolver-sim.extensions.*` | Framework Substrate | Extension manifests, registry, resolution, lockfiles, and versioned facades. |
| `resolver-sim.composition.*` | Framework Substrate | Capability combination, compilation, plans, execution, and comparability. |
| `resolver-sim.protocols.sew` / `.sew.*` | External Sew package | Owned by `Sew-Protocol/prf-sew-model-extensions`; not part of core source. |
| `resolver-sim.scenario.*` | Framework Substrate | Scenario analysis/projection/evaluation substrate. |
| `resolver-sim.time.model` | Framework Substrate | Generic temporal model primitives. |
| `resolver-sim.time.deadlines` | Framework Substrate | Time/deadline mechanics usable across adapters. |
| `resolver-sim.time.invariants` | Framework Substrate | Temporal invariant scaffolding/helpers. |
| `resolver-sim.db.*` | Framework Substrate | Persistence shell and run/event storage infrastructure. |
| `resolver-sim.io.scenarios` | Framework Substrate | Scenario loading/validation substrate. |
| `resolver-sim.io.trace-score` | Framework Substrate | Generic scoring façade (delegates to protocol-specific providers). |
| `resolver-sim.server.*` | Framework Substrate | Session/server infrastructure with protocol pluggability. |
| `resolver-sim.generators.actions` | Framework Substrate | Generic generation orchestration façade. |
| `resolver-sim.generators.adversarial` | Framework Substrate | Generic adversarial generation façade. |
| `resolver-sim.generators.sew.*` | External Sew package | Sew-specific action/adversarial templates, owned externally. |
| `resolver-sim.economics.payoffs` | Framework Substrate | Generic basis-point/capacity accounting helpers; no pro-rata allocator. |
| `resolver-sim.pro-rata.{allocation,engine,redistribution,evaluation}` | Framework Substrate | Pro-rata semantic closure: canonical allocation, redistribution, and result/root projection; no protocol coupling. |
| `resolver-sim.yield.accounting` | Framework Substrate / yield runtime | Portable yield position and conservation model. |
| `resolver-sim.yield.registry` | Framework Substrate / yield runtime | Portable yield module registry and policy. |
| `resolver-sim.yield.modules.*` | Framework Substrate / yield runtime | Portable yield modules in `yield_runtime_src`. |
| `resolver-sim.sim.minimizer` | Framework Substrate | Protocol-agnostic minimization harness. |
| `resolver-sim.sew.phase-z-scenarios` | External Sew package | Phase Z scenario study module. |
| `resolver-sim.sim.adversarial.*` | Research Track | Exploratory adversarial studies. |
| `resolver-sim.sim.phase_*` | Research Track | Hypothesis/phase experiments unless explicitly promoted. |
| `resolver-sim.stochastic.*` | Research Track | Statistical/economic exploration models. |
| `resolver-sim.adversaries.*` | Research Track | Strategy-model exploration layer. |
| `resolver-sim.oracle.*` | Research Track | Detection-model research layer. |

**Promotion guidance:** Move a namespace from Research Track to Framework Substrate only when its semantics are adapter-agnostic, it has stable interfaces and tests, and its guarantees are documented here.

---

## Appendix B: Namespace Semantics (Conceptual vs Implementation)

> Merged from `docs/architecture/namespaces.md` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)*.

A recurring source of confusion:

- **Conceptual/public framing**: **Protocol Robustness Framework**
- **Implementation namespace root**: `resolver_sim` (Clojure ns: `resolver-sim.*`)

These are intentionally different concerns. The public conceptual system boundary is the **Protocol Robustness Framework**. The implementation is rooted at `framework/src/resolver_sim/*` as a **stable implementation namespace**, not the public conceptual boundary.

**One-line policy:**
> **Protocol Robustness Framework** (conceptual boundary), implemented under stable namespace root **`resolver_sim`**.

---

## Appendix C: Generalisation Matrix

> Merged from `docs/overview/GENERALISATION_MATRIX.md` *(pre-extraction path; not in this checkout)* *(pre-extraction path; not in this checkout)*.

| Area | Generalisation Level | Reusability | Sew-Specificness | Notes |
|---|---|---|---|---|
| Replay kernel (`contract_model/replay.clj`) | **High** | **High** | Low | Protocol-agnostic orchestration boundary is stable. |
| Protocol interface (`protocols/protocol.clj`) | **High** | **High** | Low | Tiered adapter contracts (Simulation/Economic/Analysis). |
| Shared action context (`protocols/common/action_context.clj`) | **High** | **High** | Low | Reusable flow-control wrappers; no domain error semantics. |
| Scenario analysis utilities (`scenario/*`) | **Medium-High** | **High** | Low-Medium | Generic over trace shape; domain meaning may be protocol-specific. |
| Fixtures + scenario DSL (`data/fixtures/*`) | **Medium** | **Medium-High** | Medium | Reusable structure, but many fixtures encode Sew domain behaviors. |
| Generic adapter façades (`generators/actions.clj`, `io/trace_score.clj`) | **Medium** | **Medium-High** | Medium | Stable façade, currently defaulting to Sew providers. |
| Use-of-funds output contract (`:funds-ledger-view`) | **High (contract), Medium (computation)** | **High** | Medium | Output contract is protocol-adaptable; current computation is Sew-specific. |
| Sew projection implementation (external package) | Low-Medium | Medium | **High** | Contains Sew semantics and funds/drift summaries; owned externally. |
| Sew protocol implementation (external package) | Low | Low-Medium | **Very High** | Domain state machine, accounting, resolution, invariants; owned externally. |
| Yield modules (`yield_runtime_src/resolver_sim/yield/modules/*`) | Low-Medium | Medium | Medium | Portable yield runtime; protocol integration is adapter-owned. |
| Server session layer (`server/session.clj`) | **Medium** | **Medium-High** | Medium | Generic session pattern with optional protocol projections. |
| Experimental simulation (`sim/adversarial/*`, exploratory `sim/*`) | Low | Low-Medium | High | Research-track; not treated as core reusable capability. |

**Quick readout:**
- Most generalised/reusable today: replay kernel + protocol contracts + shared action context.
- Best "reusable with adapter hooks" layer: scenario analysis + funds-ledger output contract.
- Most protocol-specific: external adapter packages and their domain modules.
