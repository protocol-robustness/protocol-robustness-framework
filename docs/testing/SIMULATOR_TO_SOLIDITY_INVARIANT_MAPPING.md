# Simulator → Solidity Invariant Mapping

> **Path note (2026-12-20).** Paths in this document that are marked *pre-extraction path; not in this checkout* no longer exist here. Other paths may predate the repository split. Current layout: [`../research/REPOSITORY_LAYOUT.md`](../research/REPOSITORY_LAYOUT.md); current pins: [`../research/EXTRACTED_REPOSITORIES.md`](../research/EXTRACTED_REPOSITORIES.md); open gaps: [`../research/DOCUMENTATION_GAP_REGISTER.md`](../research/DOCUMENTATION_GAP_REGISTER.md).

> **Ownership note.** The Sew simulator implementation and its invariant source
> now live in `Sew-Protocol/prf-sew-model-extensions`. The mapping below is a
> retained protocol reference; update it in the Sew-owned repository when the
> canonical invariant or Solidity coverage changes.

This table maps canonical Sew simulator invariants (external
`resolver-sim.protocols.sew.invariants`) to current Solidity enforcement/tests.

> Maintenance note: update this file whenever a new canonical invariant is added or Solidity coverage changes.

## Version provenance

This mapping applies to a specific sew-protocol revision. Because the contract surface evolved (stable baseline → minor fixes → appeal-primitive), invariants/traces are tied to the Solidity revision they were validated against.

| Solidity revision (tag) | sew-protocol branch | Notes |
|---|---|---|
| `solidity-stable-2026-10` | `main` | The older, more thoroughly tested contract baseline. Most model testing has run against this. |
| `appeal-primitive-v1-2026-10` | `appeal-primitive` | Current default branch. Same overall architecture; contract additions and some function/event renames. |

- Trace fixtures carry `sew_protocol_revision` / `sew_protocol_branch` (stamped by `scripts/trace-solidity-sync.py`; verified by `scripts/trace-solidity-verify`).
- When updating this mapping or regenerating traces, stamp the target sew-protocol revision and record it here.

## Core mapping

| Canonical invariant ID (simulator) | Solidity equivalent/assertion | Current coverage |
|---|---|---|
| `:solvency` | Vault balance must cover principal + fees (`EscrowVaultAnalytics.getAccountingBreakdown`) | `test/foundry/invariants/StateInvariants.t.sol` *(pre-extraction path; not in this checkout)* → `invariant_solvency` + `test/foundry/halmos/HalmosEscrowProperties.t.sol` *(pre-extraction path; not in this checkout)* → `check_solvency_after_create` |
| `:terminal-states-unchanged` | Released/refunded/resolved escrows are absorbing | `StateInvariants.t.sol` → `invariant_terminal_states_absorbing`; Halmos mirror: `check_released_state_absorbing` |
| `:fees-monotone` / `:fees-non-negative` | Fees do not decrease between non-withdraw actions; never negative | `StateInvariants.t.sol` → `invariant_fees_monotone`; Halmos mirror: `check_fees_monotone_after_create` |
| `:pending-settlement-consistent` | Pending settlement only coexists with `DISPUTED` | `StateInvariants.t.sol` → `invariant_pending_settlement_consistency`; Halmos mirror: `check_pending_settlement_consistent_after_resolution` |
| `:single-resolution-payout-consistent` | Single-sided payout semantics on terminal escrows | `StateInvariants.t.sol` → `invariant_single_sided_claimable_terminal`; Halmos mirror: `check_single_sided_claimable_after_release_execution` |
| `:no-double-finalize` | Contract state machine disallows second terminalization path | Covered structurally by `EscrowStateMachine` and resolver/appeal flow tests (`test/foundry/core/EscrowStateMachine.t.sol` *(pre-extraction path; not in this checkout)*, `test/foundry/core/AppealWindowEnforcement.t.sol` *(pre-extraction path; not in this checkout)*) |
| `:time-no-action-after-finality` | Attempts to mutate terminal escrows fail | Covered via state-machine and edge-case suites in `test/foundry/core/*` plus invariant absorbing checks |
| `:appeal-window` guards | `executePendingSettlement` must fail pre-deadline | `ResolverInvariants.t.sol` → `invariant_appeal_window_enforced`; Halmos mirror: `check_appeal_window_enforced` |

## Known non-1:1 areas (still requiring parity work)

1. Some simulator invariants are system/accounting-level (e.g. cross-world conservation, simulation-only ledger summaries) and do not have a single on-chain mirror assertion.
2. Alias/canonical-ID replay invariants are implemented in simulator replay/canonicalization layers; Solidity equivalent is covered indirectly by strict `workflowId` bounds/state-machine tests rather than alias map assertions.
3. Full proof-style parity matrix (every canonical ID → explicit on-chain test ID) is still partial and should be extended incrementally as each invariant gets a dedicated Solidity assertion.

## Halmos profile note

- `foundry.toml` now sets `[profile.halmos].via_ir = false` (required for Halmos 0.3.x compatibility).

