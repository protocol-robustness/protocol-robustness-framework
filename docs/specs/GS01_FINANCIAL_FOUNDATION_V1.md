# GS-01 — Shared financial state and the single commit path (first slice)

Status: first slice implemented and exercised in simulation. Not independently
qualified. GS-01 is **not complete**; section 6 lists what remains.

Modeled positions only. Nothing here asserts authoritative external custody or
production authority.

## 1. What was added

| Piece | Where |
|---|---|
| Shared state, effects, atomic application, invariants, exposure | `economics/financial_state.clj` (pure) |
| The single commit path, replay verification | `economics/financial_commit.clj` |
| Non-Sew reference application | `protocols/shared_funds.clj` (`shared-funds-v1`) |
| Tests | `economics/financial_state_test.clj`, `protocols/shared_funds_test.clj` |

The application runs through `scenario/simulate/simulate`. The generic replay
kernel is unchanged.

## 2. Reconciliation

| Existing capability | Decision |
|---|---|
| `canonical_transition.clj` (`commit!`, `verify-commit`, identity, receipts) | **Reused as the one commit path.** Every change commits through `commit!`: fenced by version and predecessor root, idempotent by operation and intent, producing a content-addressed transition and receipt. The ledger is a plain value (the store slot plus a replay log). Each commit wraps it in a transient in-memory store and reads it back, so it can live in a simulation world. No second commit mechanism was written. |
| Hash and domain-tag conventions (`hash.canonical`, `hash.reference`) | Reused. Roots are `sha256:` references over domain-separated canonical hashes. |
| Held-action vocabulary (`add-held` / `sub-held`) in `economics/effects.clj` | Concepts reused (hold, release, consume). The kernel's effect vocabulary is **not yet** the registered effect contracts, see section 6. |
| `economics/appeal_bond.clj`, `economics/staking_store.clj`, `bounty_payable_backing.clj` | **Not yet integrated.** Their lifecycle and conservation rules were read. See section 6. |

## 3. Distinctions kept (spec 7.2)

Available capital, reservations (capacity, no movement; exclusive or explicitly
shared), holds (capital moved out of available and restricted; partly or
wholly consumed or released), obligations (optionally backed by exactly one
reservation), and explicit external inflow, outflow, issuance and burn. Claims
and entitlements stay owned by the withdrawal and allocation code; GS-01 does
not duplicate them.

## 4. Behaviour pinned by tests

- **Atomic effects:** a vector of dependent effects applies all or nothing; the
  failing effect's index is reported; the predecessor is untouched.
- **Competing commitments:** a second exclusive reservation, a withdrawal, a
  move or a hold against capital already exclusively committed is rejected
  (`:insufficient-spendable`). A reservation that backs an obligation cannot be
  released or repurposed, and one reservation backs at most one obligation.
- **Shared backing:** allowed when explicit (`:exclusive? false`). Outstanding
  exposure and the shortfall are reported, not prohibited.
- **Idempotency:** an exact replay returns the original receipt and changes
  nothing. The same operation id with different effects is rejected
  (`:operation/intent-mismatch`). A stale fence is rejected.
- **Conservation:** available plus what remains in holds equals opening total
  plus inflow minus outflow plus issuance minus burn, over every mechanism and
  over a seeded random sequence of 400 effects.
- **Cross-mechanism defects:** two negative controls change committed state
  outside the commit path (a hold backed twice; a credit with no source). The
  run halts, conservation, hold reconciliation and `:commit-path-intact` fail,
  and the run is not qualified.
- **Verification:** `verify` replays the whole log from genesis and checks every
  transition and receipt through `verify-commit`. Altered state, effect,
  receipt or a dropped log entry fails.
- **Determinism:** same inputs give the same state roots and transitions.

Tests are mutation-checked: removing the exclusive-overcommit check fails 14
assertions, disabling the commit-path check fails 3, and double-counting held
capital in conservation fails 16.

## 5. Findings

1. **A run in which every action is rejected is not qualified.** No invariant
   check runs on a rejected step, so the declared checks are `:not-evaluated`.
   This is the existing fail-closed rule working as designed. A scenario that
   exercises a rejection also needs one accepted action before it.
2. **`economics/effects.clj` cannot be extended in place.** Its effect-contract
   roots are committed into resolution evidence, so adding contracts changes
   those roots. The kernel keeps its own effect vocabulary until the
   registered contracts are versioned for it.
3. **The commit path proves the committed state, not custody.** A derived
   effect is not evidence that capital moved. Only a committed transition is,
   and authority is modeled (a non-empty actor).

## 6. Staking and appeal bonds on the shared path (second slice)

`economics/mechanism_ledger.clj` commits `staking` and `appeal-bond` transitions
through the shared commit path. The kernels stay pure and own the semantics;
the bridge translates an accepted kernel result into shared-state effects and
commits them with the successor position in one atomic transition.

| Kernel custody action | Shared-state effect |
|---|---|
| `add-held` on post | `:hold` of the net amount from the funder's account (one hold per position or bond) |
| `add-held` on top-up | `:top-up-hold`, drawn from the funder's spendable capital |
| `finalize-released` (slash, forfeit) | `:consume-hold` into the policy destination account |
| `refund-held` (withdraw, refund) | `:consume-hold` into the beneficiary account |
| restrict, non-slash release | none: only the position changes |
| bond fee | `:move` to an explicit `:fee-account`; absent, the post is rejected (`:fee-account-required`) |

Two effects were added to the kernel: `:top-up-hold`, and `:mechanism-state`,
which stores a position with its root and is fenced on the predecessor root
(`:mechanism-root-mismatch`). A position therefore cannot advance without its
capital moving, capital cannot move without the position advancing, and a stale
writer is rejected. Account ids are the principals' `:principal/ref`; opaque
destinations are used as given.

Reconciliation invariants live with the mechanisms, not the generic kernel:
`:staking-reconciles` and `:bond-reconciles` (recorded root equals the
recomputed root, the kernel's conservation errors are empty, and the position's
remaining stake or custody equals the hold's remainder).

`transact` makes a creating operation replay-stable: whether it opens a hold or
tops one up depends on the prior value, not on the ledger, so an exact replay
produces the same intent root.

**Left alone on purpose.** `staking_store.clj` keeps its own store and its
`application-stake-transition-receipt.v1` receipts; pinned tests and evidence
depend on their shape. New applications that want shared capital use the
bridge. Moving the store itself would change those receipts and roots and needs
a separate decision.

Tests (`mechanism_ledger_test.clj`, 13 tests, 69 assertions) cover post, top-up,
restriction, slash, release, withdrawal, bond refund and forfeit, fee routing,
competing stake and bond over one account, atomic rejection, idempotent replay,
version and root fences, and out-of-band tampering. Mutation checks: removing
the root fence fails 4 assertions; dropping the hold reconciliation fails 2.

## 7. Not done (GS-01 remainder and later work)

| Item | Note |
|---|---|
| Register the kernel's effects as versioned effect contracts and map them to `custody-held-adjustment`, `balance-credit` and `obligation-create` | Needs a decision on versioning the committed effect-schema roots |
| Migrate `staking_store.clj` receipts onto this path | Deliberately kept separate (section 6) |
| Adapter actions and scenarios for stake and bond over shared accounts | The bridge is tested at the library level only |
| Protected-capital compatibility fixture (spec section 29) | Must use `framework/packages/capital-lifecycle`, not a competing lifecycle |
| Claims and entitlements over the shared state | Owned by the withdrawal and allocation code |
| GS-02 escrow and canonical cancellation, stablecoin prepayment reference | Depends on GS-01 |
| Decouple Sew assumptions in replay; extraction to `prf-simulator` | Blocked by evidence-chain and Sew couplings in `GS00_SIMULATOR_EXTRACTION_INVENTORY.md` |
| Key rotation; GS-00B kernel fee effect | Not started |
