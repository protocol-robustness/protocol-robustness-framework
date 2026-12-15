# Reusable Components Guide

This repository is the **Protocol Robustness Framework**. It exposes reusable
components that protocol teams can adapt with low coupling. Sew is the flagship
external protocol implementation; the reusable contracts remain
protocol-agnostic.

## 1) Protocol adapter contract

File: `framework/src/resolver_sim/protocols/protocol.clj`

- Defines `SimulationAdapter`, `EconomicModel`, and `AnalysisModule`.
- Establishes the boundary between protocol-specific logic and replay harness.
- Requires deterministic, pure behavior for replayed transitions.

Practical value:
- keeps replay flow protocol-agnostic,
- allows new adapters without rewriting scenario replay,
- makes invariants/metrics lifecycle explicit.

## 1.1) Shared action-context wrappers (new)

Files:
- `framework/src/resolver_sim/protocols/common/action_context.clj`
- the external Sew adapter's action-context facade (selected through
  `:with-sew`)

Reusable control-flow wrappers:
- `with-resolved-actor`
- `with-resolved-actor-and-check`
- `with-role-actor`

Error-boundary contract:
- common wrappers are orchestration-only,
- they do not translate/normalize error maps,
- resolver/check/role failures are returned unchanged,
- protocol modules own domain error semantics.

Practical value:
- consistent precondition flow across protocols,
- lower handler duplication,
- clearer separation between flow-control and domain decisions.

## 2) Deterministic replay harness

File: `framework/src/resolver_sim/contract_model/replay.clj`

- Validates scenario structure.
- Replays events in deterministic order.
- Runs invariant checks and expectation/theory evaluation integration points.
- Produces trace and metric outputs suitable for regression and analysis.

Practical value:
- reproducible debugging,
- consistent pass/fail semantics,
- supports adapter-driven protocol experiments.

## 3) Fixture toolkit

Directory: `data/fixtures/`

- Composable fixture units (`protocol/`, `states/`, `actors/`, `authority/`,
  `tokens/`, `traces/`, `thresholds/`, `suites/`).
- Deterministic scenario suites for regression and adversarial checks.

Practical value:
- faster test authoring,
- reproducible scenario sharing,
- easier cross-team validation workflows.

## 4) Scenario evaluation utilities

Directory: `framework/src/resolver_sim/scenario/`

- `expectations.clj`: execution-level checks.
- `theory.clj`: claim falsification semantics.
- `projection.clj`, `coverage.clj`, `equilibrium.clj`: supporting evaluators.

Practical value:
- structured analysis layer independent from one protocol file,
- clearer separation between simulation execution and claim interpretation.

## 5) Generator extension contract (new)

Files:
- `framework/src/resolver_sim/generators/actions.clj` (protocol-agnostic orchestration)
- protocol-specific candidate templates in the owning protocol package

Pattern:
- `generators/actions.clj` should only orchestrate:
  - select protocol-specific candidate template provider,
  - validate candidates through `protocol/dispatch-action`.
- Protocol-specific action vocab and world-shape assumptions must live under
  protocol-scoped generator namespaces (e.g. `generators/sew/*`).

Why this matters:
- keeps generic generator code free of protocol storage/action coupling,
- makes onboarding for new protocol adapters explicit,
- avoids hidden Sew assumptions in framework-level modules.

## 6) Optional read-only funds-ledger projection contract (new)

Purpose:
- provide a protocol-consumer-friendly **use-of-funds** view,
- expose explicit conservation verdict and drift,
- keep analysis/reporting read-only and deterministic.

Current implementation status:
- contract shape is reusable,
- the external Sew adapter implements the `:funds-ledger-view` target in its
  protocol package,
- core defines the reusable `AnalysisModule/io-projection` contract in
  `framework/src/resolver_sim/protocols/protocol.clj`; no shared computation
  module is implied.

Recommended cross-protocol output shape (optional AnalysisModule target):

```clj
{:as-of-block-time ...
 :by-token {token {:held ...
                   :released ...
                   :refunded ...
                   :withdrawn ...
                   :bond-posted ...
                   :bond-slashed ...}}
 :global {:claimable-total ...
          :bond-locked-total ...
          :bond-fees-total ...
          :bond-distribution-total ...
          :retained-slash-reserves ...}
 :conservation {:holds? ...
                :drift-total ...
                :drift-by-token {...}
                :violations [...]}}
```

Boundary rules:
- this projection is **read-only** (must not mutate world/session state),
- protocol-specific accounting semantics remain protocol-scoped,
- only the output contract should be treated as reusable framework guidance.

## Suggested onboarding path for new developers

1. `framework/src/resolver_sim/protocols/protocol.clj`
2. `framework/src/resolver_sim/protocols/dummy.clj`
3. `framework/src/resolver_sim/protocols/common/action_context.clj`
4. `framework/src/resolver_sim/contract_model/replay.clj`
5. `framework/src/resolver_sim/scenario/expectations.clj`
6. the external Sew adapter package (`Sew-Protocol/prf-sew-model-extensions`)
   as a complete protocol implementation example

Architecture boundary references:
- `docs/architecture/ADAPTER_AUTHORING_GUIDE.md`
- `docs/architecture/ARCHITECTURE.md` ("Stable Framework vs Reference Implementation vs Research")

## Scope note

These components are reusable, but this repository does **not** claim universal
or complete coverage across all protocol designs.
