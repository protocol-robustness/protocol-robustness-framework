# Invariant Parity: Sew Protocol

> **Path note (2026-12-20).** Paths in this document that are marked *pre-extraction path; not in this checkout* no longer exist here. Other paths may predate the repository split. Current layout: [`../research/REPOSITORY_LAYOUT.md`](../research/REPOSITORY_LAYOUT.md); current pins: [`../research/EXTRACTED_REPOSITORIES.md`](../research/EXTRACTED_REPOSITORIES.md); open gaps: [`../research/DOCUMENTATION_GAP_REGISTER.md`](../research/DOCUMENTATION_GAP_REGISTER.md).

This document maps the Clojure-based simulation invariants (defined in `src/resolver_sim/protocols/sew/invariants.clj` *(pre-extraction path; not in this checkout)*) to their equivalent testing implementations in Foundry.

For Reference Validation v1 **evidence** invariant IDs (claim layer), see
`docs/protocol/evidence-invariant-mapping.md` *(pre-extraction path; not in this checkout)*.

| Simulation Invariant ID | Foundry/Solidity Test Equivalent | Status |
| :--- | :--- | :--- |
| `:solvency` | `test_SolvencyMaintainsEscrowBalance` | Validated |
| `:conservation-of-funds` | `test_ConservationOfFunds` | Validated |
| `:cancellation-mutex` | `test_cancellation_mutex_terminal_states` | Validated |
| `:persisted-escrow-state-valid` | — | Pending |
| `:escrow-state-in-graph` | — | Pending |
| `:escrow-dispute-metadata-consistent` | — | Pending |
| `:module-snapshot-immutable` | — | Pending |
| `:fees-non-negative` | `test_ProtocolFeesNonNegative` | Validated |
| `:held-non-negative` | `test_EscrowHoldingsPositive` | Validated |
| `:yield-position-consistency`| `test_YieldPositionConsistency` | Pending |
| `:yield-exposure` | `test_YieldExposureBounds` | Pending |

*Status key: `Validated` (verified against on-chain impl), `Pending` (needs Foundry test implementation).*
