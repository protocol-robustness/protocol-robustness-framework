# Framework Boundaries

This document is the canonical boundary guide for contributors.

For the adopter-owned definitions required to turn these reusable mechanisms
into protocol assurance, see `ADOPTER_RESPONSIBILITIES.md`, `SUCCESSOR_RULES.md`,
and `ADMISSION_INTEGRATION.md`.

Terminology used throughout:

- **framework substrate** — protocol-agnostic replay and adapter infrastructure
- **adapter** — a protocol-specific implementation of the framework interfaces
- **protocol package** — an in-repository adapter or an externally owned
  extension supplying a protocol model and adapter
- **primary protocol model** — an adopter-owned validation target; Sew is the
  flagship external example, not source owned by this repository
- **research track** — domain contracts, application adapters, and exploratory studies; the directory name does not assign one maturity level

## 1) What is reusable today (framework substrate)

Reusable today:

- deterministic replay orchestration (`contract_model/*`)
- adapter contracts (`protocols/protocol.clj`)
- shared adapter flow-control wrappers (`protocols/common/*`)
- scenario-analysis substrate (`scenario/*`, core reporting plumbing)
- accounting-evidence output contracts (including `:funds-ledger-view` contract shape)

These should remain protocol-agnostic and adapter-oriented.

## 2) What is protocol-specific (protocol packages)

Protocol semantics are owned by the adapter/protocol package, not by the
framework substrate. Sew is the flagship example and is maintained in
`Sew-Protocol/prf-sew-model-extensions`; select it with `:with-sew`. Its
state machine, accounting, resolution, scenarios, and tests are no longer
source directories in this repository.

Protocol-specific material includes:

- the protocol state machine and transition rules;
- domain accounting, authority, resolver, bond, and settlement semantics;
- protocol-specific invariants, projections, and scenarios;
- optional analysis, economics, and research modules.

Protocol semantics are not assumed to be universal. Keep them behind the
adapter and capability contracts.

## 3) What an adapter must implement

At minimum, implement the required simulation adapter contract methods in
`framework/src/resolver_sim/protocols/protocol.clj`:

- protocol id
- world initialization
- execution-context construction
- action dispatch
- single-step and transition invariants
- world snapshot projection for replay
- id resolution helpers

## 4) What an adapter may optionally implement

Optional extensions:

- economic model hooks
- analysis/projection module hooks
- adapter-specific reports
- `:funds-ledger-view` producer

## 5) `:funds-ledger-view` guarantees

` :funds-ledger-view` is an adapter-facing accounting evidence contract.

### Framework-defined guarantees

- stable output contract shape
- explicit conservation verdict (`holds?`)
- explicit drift summary (`drift-total`, `drift-by-token`)
- read-only semantics (projection only; no state mutation)

### Adapter-defined semantics

- exact meaning of each bucket in that protocol world
- mapping from protocol world model into buckets
- protocol-specific liability/claimability interpretation

### Required fields (contract level)

- `:as-of-block-time`
- `:by-token`
- `:global`
- `:conservation`

### Typical buckets (adapter-mapped)

- deposited
- locked
- claimable
- released
- fees
- bonds
- slashed
- externalized
- drift

These labels are an adapter-facing accounting vocabulary; they do **not** imply
identical economic meaning across protocols.

## 6) What the framework deliberately does not generalize (yet)

Do not prematurely generalize:

- claimability calculation
- bond exposure calculation
- escrow solvency semantics
- protocol liability semantics
- payout/dispute economic interpretation

## 7) Research track boundary

Research-track modules are valuable but not part of stable framework API claims.

Typical locations:

- exploratory `sim/*`
- `sim/adversarial/*`
- `research/sew/*`

## 8) Priority policy

Current priority is **Scope 1 + carefully bounded Scope 2**:

1. Stabilize and document framework boundaries.
2. Keep the Sew adapter explicit as the primary protocol model and main adapter example.
3. Promote `:funds-ledger-view` as documented adapter-facing capability.
4. Extract only post-projection reconciliation utilities.

Delay full multi-protocol provider extraction until a second real adapter or
clear contributor demand exists.

---

## Research vs Stable Boundary

> Merged from `docs/architecture/RESEARCH_BOUNDARY.md`.

### Stable framework (reusable public-good substrate)

Includes deterministic replay infrastructure, adapter contracts, shared orchestration helpers, protocol-agnostic reporting/reconciliation mechanics, and shell wiring.

Typical namespaces: `contract_model/*`, `protocols/protocol.clj`, `protocols/common/*`, reusable portions of `scenario/*`, `time/*`, `db/*`, `io/*`, `server/*`.

### Reference implementation (Sew)

Includes the complete Sew adapter and semantics.

Typical namespaces: `protocols/sew/*`, Sew-backed providers under `generators/sew/*`, `io/sew/*`, Sew-integrated yield/accounting modules.

### Research domain contracts and exploratory studies

The `research/` source directory contains more than one maturity class. Keep
contract-like domain logic distinct from exploratory analysis when reviewing,
releasing, and making claims about its outputs.

The current in-tree domain-contract subset includes
`research/interactions.clj`, `research/ratification.clj`,
`research/appeal_bond.clj`, and `research/policy_approval.clj`. These have
invariant-focused tests and are candidates for stable semantic contracts; they
remain in-tree and are not thereby independently released or production
qualified. `assurance/subject_decisions.clj` is a domain-neutral acceptance
substrate and accepts signature operations as an injected capability.

Exploratory studies include phase studies, hypothesis sweeps, and adversarial
exploration, such as `research/distributed_*.clj`,
`research/parallel_*.clj`, and `research/accounting_*_comparison.clj`. Their
results support bounded research claims, not framework API or protocol
guarantees. Other `research/` namespaces require individual classification;
neither directory placement nor a passing unit test promotes them automatically.

### Claiming guidance

- For **framework** claims, cite only stable framework modules.
- For **protocol-semantic** claims, cite Sew reference modules.
- For **exploratory** claims, mark results as research/evidence, not framework API.
- For research-domain contracts, cite the exact invariant and qualified source
  revision; do not imply that the whole `research/` directory has the same
  stability or evidentiary status.

### CDRS theory “claim” vs protocol “claimable”

CDRS `:theory` uses **claim** for a falsifiable hypothesis (`:claim-id`, optional `:claim` text).
Protocol replay uses **claimable** for withdrawal rights and **`*-boundary` invariants**
(principal/yield/fee/bond caps). Those accounting checks are unrelated to theory
falsification unless explicitly wired into `:falsifies-if` or expectations.

See `docs/CDRS-v1.1-THEORY-SCHEMA.md` — **Claim boundaries**.

### Accounting-specific boundary

Safe to generalize: reconciliation mechanics, aggregation mechanics, drift/conservation reporting contracts.

Do not prematurely generalize: escrow/dispute/claimability semantics, resolver/bond semantics, payout economics, protocol-specific solvency meaning.
