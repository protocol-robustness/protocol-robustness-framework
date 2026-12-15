# PRF Application-Specific Staking Kernel V1

## Purpose

Provide a deterministic economic kernel for capital committed against an
ongoing application-scoped responsibility. A stake position can be restricted
for one or more admitted responsibilities, partially slashed after an admitted
breach outcome, and withdrawn when no longer restricted.

This is distinct from an appeal bond, which backs one challenge and is disposed
when that challenge concludes.

## Kernel boundary

The kernel owns canonical position and policy identity, exact integer amounts,
available and restricted balances, deterministic transition derivation,
conservation checks, and custody effect intentions.

The application owns responsibility meaning, eligibility, performance criteria,
outcome semantics, slash amount policy, appeal and expiry rules, and beneficiary
selection. The application adapter supplies an admitted responsibility or
outcome receipt bound to the position, application, policy and operation.

The execution adapter verifies funding, authority, custody, predecessor state,
and compare-and-swap fencing; applies effects atomically with the transition;
and persists a replayable receipt. This pure kernel does not claim that an
effect intent proves a transfer or that an admitted outcome is authentic.

## V1 artifacts and transitions

- Policy: application root, policy ID, asset, authority root, withdrawal
  beneficiary, slash destination, and outcome-to-disposition mapping.
- Position: position ID, application, principal, funder, asset, frozen policy,
  total committed amount, available amount, restrictions, cumulative slashed
  amount, custody position and operation history.
- Each operation retains its canonical input projection and input root; each
  history event names the operation that produced it. A verifier recomputes
  operation roots and checks them against the ordered event history.
- Restriction: unique ID, accepted responsibility root, original and remaining
  amount, admitted acceptance evidence, and lifecycle status.
- Operations: post, top up, restrict, settle restriction, and withdraw.

`settle-restriction` consumes an application-admitted outcome. A release outcome
unlocks the restriction. A slash outcome removes the exact slash amount included
in that admitted outcome and emits a slash effect to the policy destination.
The kernel does not decide whether a responsibility was breached. A policy
freezes its slash source: `:restricted-only` (the default) limits a slash to
the cited restriction; `:restricted-then-available` may consume the cited
restriction and then unencumbered stake. It never consumes stake restricted
for another responsibility. This mode is explicit and included in the policy
root.

## Invariants

For every valid position:

```text
committed amount = available amount + sum(remaining restrictions)
committed amount + withdrawn amount + slashed amount = total funded amount
```

All amounts are non-negative integers. Restrictions cannot exceed available
stake. Withdrawal cannot exceed available stake. Under `:restricted-only`,
slash cannot exceed the remaining amount of the cited restriction. Under
`:restricted-then-available`, the admitted slash may also consume unencumbered
stake, but cannot exceed the cited restriction plus available stake. Closed or malformed positions cannot
authorize further transitions. Every transition binds the exact predecessor
root, policy root, operation ID and application evidence.

## Explicit V1 exclusions

No token issuance, price oracle, delegation, yield, restaking, dynamic collateral
valuation, or new smart contracts. The kernel supports one identified asset per
position; cross-asset positions require separate positions. Authority
authentication, restart durability, and atomic settlement against external
custody remain production adapter responsibilities. The reference store below
fences one in-memory position and its committed effect-intent log.

The reference `staking-store` implements those execution mechanics for a single
position in memory: it compares the exact predecessor, validates the derived
successor and effect intents, and publishes the position, effect log, ordering
record and replay receipt through one compare-and-set. Its receipt contains the
before/after store projections so a verifier can recompute both state roots.
This demonstrates serialization and same-process replay behavior only. It is
not restart-durable, does not authenticate authority or custody, and does not
make an external token transfer atomic. A production adapter must persist the
same fence, outcome and receipt together and use custody that enforces its own
conditions.

## Current consumers and planned integrations

- Researcher accountability has an adapter that restricts stake only after
  responsibility acceptance is verified by the subject-decisions subsystem.
  Settlement still requires an application-admitted outcome.
- Code stability and DAG availability are reference profiles over the same
  position and restriction transitions, with distinct duties and evidence.
- Sew resolver staking has a candidate adapter in the separate Sew model
  workspace. Deposits, withdrawals, slashes and configured workflow assignment
  locks/releases route through this kernel while Sew retains eligibility,
  valuation, capacity, timeout and slash-amount policy. The Sew candidate pins
  this kernel by its immutable public PRF commit and is available on the
  `sew-staking-kernel-candidate-20261214` review branch.

## Sew resolver-staking crosswalk

The current Sew implementation provides concrete source semantics for the
first adapter:

| Sew operation or rule | Shared kernel mapping | Sew-owned rule |
|---|---|---|
| Resolver bonds in stable and SEW assets | One or more funded stake positions | Token valuation, SEW haircut and proportional multi-asset slash calculation |
| Assignment locks a required amount | Restrict stake for the admitted dispute assignment | Resolver selection, tier minimum and assignment authority |
| Resolution finalization or escalation unlocks stake | Settle the restriction with a release outcome | Which resolver/workflow restriction is eligible to unlock |
| Slashing module reduces a resolver bond | Settle a restriction with a slash outcome and exact authorised amount | Slash eligibility, amount, distribution, burn and vindication restoration |
| Maximum escrow per resolver | Application-level eligibility query over stake positions | Effective-bond valuation, multiplier and per-case cap |
| Delegated coverage, unbond delay, governance freeze | Outside this kernel's V1 transitions | Remain in the Sew staking profile until separately generalized |

The Solidity assignment path currently invokes `getMaxEscrowPerCase` before
recording a resolver assignment. That guard and the corresponding capacity
calculation belong to the Sew profile; the generic kernel only accounts for
committed, available, restricted, withdrawn and slashed amounts. A Sew adapter
must preserve multi-asset conservation and must not equate the kernel's
single-asset position amount with Sew's effective USD bond value.

The Sew candidate adapter now records a workflow-scoped kernel restriction
when `:resolver-minimum-stake` is configured, then releases or transfers that
restriction on finalization, resolver rotation and dispute escalation. It
reconciles those restrictions with the existing aggregate `:resolver-stakes`
projection. This is model-level integration evidence: its generated authority
and custody roots do not authenticate external decisions or prove on-chain
custody. A focused code-stability example posts 1,000 synthetic asset units,
restricts 200 against an accepted service duty, and releases the restriction
when a stable outcome is admitted. These are integer model units, not a USD
denomination. The candidate passes the clean consumer contract suite (58 tests,
140 assertions), the full Sew package suite (739 tests, 2,485 assertions), and
the focused staking/lifecycle suite (111 tests, 353 assertions). The PRF kernel
and store tests pass 15 tests and 153 assertions. The Sew changes remain a
review candidate and have not been merged to Sew `main`.

The simulator's aggregate slash path may exceed an assignment's locked amount.
An adapter may select `:restricted-then-available` when Sew semantics authorize
that spillover. The kernel records restricted and unencumbered portions
separately, rejects amounts exceeding both, and protects stake reserved for
other responsibilities. The Solidity module's asset mix, valuation, delegation
coverage and slash distribution remain Sew-owned.

## Reference application profiles

The PRF reference profiles demonstrate distinct application terms over the
same kernel:

| Profile | Accepted duties | Release outcome | Slash outcome | Required evidence examples |
|---|---|---|---|---|
| Code stability | Reproducible builds, critical-fix response, controlled breaking changes | `:stable` | `:material-breach` | Reviewed source and reproducible build; or change review and impact assessment |
| DAG availability | Content retrieval, proof availability, retention period | `:available` | `:unavailable` | Retrieval receipt and proof verification; or availability challenge and failed retrieval |

These are simulation/reference profiles. Their evidence constructors commit
roots supplied by the application adapter; they do not authenticate signatures,
measure production uptime, or publish a service-level guarantee.
