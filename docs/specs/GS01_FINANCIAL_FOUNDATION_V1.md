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

## 7. Executable scenario: stake and appeal bond over one account

`shared-funds-v1` now exposes the bridge as actions, so the composition runs
through the existing `scenario.simulate` interface with no second ledger,
registry or replay engine: `stake-post`, `stake-fund`, `stake-restrict`,
`stake-settle`, `stake-withdraw`, `bond-post`, `bond-dispose`. The kernels'
policies, custody proofs and admissions are derived by
`economics/mechanism_reference.clj` from simple scenario parameters. They are
**modeled**: hashes of the parameters that prove nothing about custody or
authority. The reference policy is fee-free, and outcome admission status comes
from the scenario so a negative control can present an unadmitted outcome.

`examples/shared-capital/stake-and-appeal-bond.edn`: alice opens with 100,
stakes 60 (40 available), posts a bond of 30 (10 available), a further bond of
20 is rejected with `:insufficient-available` and commits nothing, the bond is
refunded (40), and the stake is withdrawn (100). The scenario requires
`:financial-conservation :no-negative-positions :holds-reconcile
:staking-reconciles :bond-reconciles :commit-path-intact
:ledger-replay-verifies` and pins four commits.

New adapter invariants: `:staking-reconciles`, `:bond-reconciles`, and
`:ledger-replay-verifies` (an independent replay of the whole log from genesis,
checking every transition and receipt). Negative controls in
`shared_capital_test.clj`: an unexpected rejection, a misspelled required
invariant, a withdrawal while restricted, an unadmitted bond outcome, two
injected defects (`defect-stake-inflate`, `defect-stake-hold-drain`), and
tampering with the log or the state. Mutation checks: a no-op refund fails 25
assertions; letting a halted run qualify fails 1.

**Finding (fixed).** `scenario.simulate` reported `:qualified` for a run that
halted when its checks passed (for example a failed terminal expectation),
adding `:execution-halted` only as a reason. A halted run now never qualifies.
Terminal expectations are evaluated against the adapter's `world-snapshot`, and
their path segments are keywordized, so a string account id cannot be addressed;
the scenario pins `[:version]` and the test asserts balances directly.

## 8. Versioned effect contracts and the financial profile

`economics/financial_effects.clj` registers an immutable contract for every
financial effect type (`:prf.financial-effect/<type>.v1`, fourteen in all). A
contract fixes required and optional fields, their types and a semantics id;
its schema root is the hash of that definition. The roots are bound into one
versioned financial profile (`:prf.financial-profile.v1`), and the profile root
is the `:profile-root` of every committed transition.

- **Existing roots are preserved.** `economics/effects.clj` and its five
  committed `effect-schema-roots` are untouched; the new contracts use their own
  id namespace and the tests pin the old roots as golden vectors.
  `corresponding-existing-contracts` records which existing contract each
  effect corresponds to (for example `:hold` and `custody-held-adjustment.v2`
  `"add-held"`). It is a mapping for adapters, not a reinterpretation.
- **Published contracts never change.** `pinned-roots` holds the committed root of
  every contract. `registry-errors` reports a changed, removed or unpinned
  contract, so redefining a published id fails; the fix is a new `.v2` id.
- **Fail closed.** The commit path stamps an effect that omits its contract and
  rejects one that names a different or unknown contract, or has a missing,
  mistyped or unknown field, as `:effect-contract-invalid`, before anything is
  applied. Contracts are committed with the effects, and `verify` fails a log
  entry whose contract was stripped or swapped.
- **Compatibility and golden vectors** are in `financial_effects_test.clj`: the
  fourteen schema roots, the profile root, the five existing roots, redefinition
  detection (type change, semantics change, new unpinned id, removed id), and
  stamping idempotence (the unversioned and explicit forms are one intent).

Not yet bridged: adapters from these effects to the existing
`custody-held-adjustment` and `obligation-create` contracts (the mapping above is
documentation). GS-02 must add any new persistent effect as a new pinned
contract here before use.

## 9. Protected-capital compatibility fixture (candidate)

Required by General Simulation V1 section 29. `economics/protected_capital.clj`
composes the **unchanged** `prf.capital-lifecycle.transition` kernel (the
in-tree `framework/packages/capital-lifecycle`, now a local dependency in
`deps.edn`) with the shared financial state. No lifecycle, allocation or
entitlement rule is reimplemented: the kernel decides every transition, and a
kernel rejection commits nothing and surfaces the kernel's own reason as
`:lifecycle/<reason>`.

| Lifecycle command | Financial effect |
|---|---|
| `reserve` | exclusive reservation on the contributor's account (no capital moves) |
| `release`, `expire` | release the reservation |
| `fund` | hold drawn from the reservation (capital leaves available) |
| `activate` | none (lifecycle state only) |
| `cancel` | release the hold; the exact capital returns to the contributor |
| `withdraw` | consume the hold into the entitlement beneficiary |
| `close` | none; the kernel requires zero outstanding liability |

The lifecycle state is committed as a mechanism state with its capital movement
in one transition. `:capital-lifecycle-reconciles` checks the recorded root and
that each status matches its reservation or hold (for example `activated`:
hold remaining equals liability remaining). Custody outcomes the kernel
requires are derived from the same amounts as the effects, so a scenario can
corrupt one and the kernel refuses it.

`examples/shared-capital/protected-capital-fixture.edn` demonstrates: two
independently owned contributions (alice 100, bob 60); a partial commitment
(alice commits 60 of 100); movement of uncommitted capital (alice moves 40 to
bob while 60 is reserved; a further 10 is refused as not spendable); mutually
exclusive activation and cancellation (op-a activates and then cannot cancel;
op-b cancels and then cannot activate); terminal recovery (op-b refunds exactly
40); two entitlements paid and the operation closed; and a reconciled outcome
(alice 0, bob 100, carol 35, dave 25, total 160). Tests:
`protected_capital_test.clj` (kernel refusals commit nothing, with the kernel's
reason pinned for each: custody delta, unadmitted basis, wrong funding amount,
liability exceeded, liability outstanding, duplicate entitlement; the
committed lifecycle equals a direct replay of the kernel; tampering with the
hold or the lifecycle is detected). Mutation checks: making `cancel` move no
capital fails 10 assertions; making `release`/`expire` free no capacity fails 4.

**Not covered** (subsequent work per section 29): depositor-consent semantics,
bucket projection, proof-specific integration, deployment conformance,
checkpoint and recovery of outstanding commitments, and bounded-liveness
analysis. This fixture is a candidate and establishes no semantic adoption or
production qualification. Authorisation and admission are modeled inputs.

## 10. Not done (GS-01 remainder and later work)

| Item | Note |
|---|---|
| Adapters from the financial effects to the existing `custody-held-adjustment`, `balance-credit` and `obligation-create` contracts | The correspondence is documented (section 8); no adapter yet |
| Migrate `staking_store.clj` receipts onto this path | Deliberately kept separate (section 6) |
| Claims and entitlements over the shared state | Owned by the withdrawal and allocation code |
| GS-02 escrow and canonical cancellation, stablecoin prepayment reference | Depends on GS-01 |
| Decouple Sew assumptions in replay; extraction to `prf-simulator` | Blocked by evidence-chain and Sew couplings in `GS00_SIMULATOR_EXTRACTION_INVENTORY.md` |
| Key rotation; GS-00B kernel fee effect | Not started |
