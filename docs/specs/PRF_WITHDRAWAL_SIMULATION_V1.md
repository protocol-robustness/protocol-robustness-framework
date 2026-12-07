# PRF Withdrawal Simulation V1 — Use Case, Concepts and Adversarial Modelling

Status: Proposed bounded extension to [Economic and Assurance Simulation V1](PRF_ECONOMIC_AND_ASSURANCE_SIMULATION_EXTENSION_V1.md). Withdrawal is the primary economic reference use case; forensic investigation, bonded challenges, accounting acceptance and ratification compose around it. This extends, rather than replaces, EAS-001 and its assurance scenarios. No executable change or deployment is implied by this document.

## 1. Reuse and scope

Reuse the existing deterministic runner, application/capability bindings, concept registry, allocation/verifier, accounting, evidence DAG, comparison and outcome mechanisms. Refresh exact source and qualification pins before implementation (reviewed integration revision 12239ad7198dbcb9bcada8e31a0abf29f03f296a).

- [Partial-fill benchmark v1](../../benchmarks/packs/prf-core/yield-partial-fill-v1.edn): nine scenarios including zero liquidity, rounding, caps, redistribution and round-two lineage.
- [Strategic execution/replay](PARTIAL_FILL_STRATEGIC_REPLAY_V1.md) and [known counterexamples](../findings/partial-fill-strategic-validation-gaps.md): bounded, owner-relative split/permutation and recovery analysis, production allocation verification, explicit deposits and permissions.
- [Existing pro-rata use case](../../examples/use-cases/pro-rata-allocation/definitions/pro-rata_allocation.edn): reuse as allocation capability, not a synonym for withdrawal.
- [Retained accounting review V2](../../examples/partial-fill/accounting-review/evidence-v2/README.md) and [PRO-109 invariant investigation](https://linear.app/protocol-robustness-framework/issue/PRO-109): fixed-entitlement six orders, transfer-failure/retry and synthetic falsification.
- [Withdrawal suite](../../data/fixtures/suites/withdrawals.edn) and [adversarial suite](../../data/fixtures/suites/withdrawal-adversarial.edn): Sew-specific regression coverage, not proof of generic protected withdrawals.
- SIM-R05/06/07 and SIM-R09–13: consume existing generation, coverage, parity and comparison contracts; do not duplicate their implementation. Coordinate PRO-104 state-aware yield event generation and PRO-11/133/168 entitlement and authority work without blocking the initial local reference on their complete delivery.

## 2. Define withdrawal as the reference use case

A withdrawal is an application-scoped operation requesting release of value against an existing economic entitlement. It is not itself an allocation, an approval or a transfer. Define a single EDN withdrawal use case using the existing external registry/application conventions. Compose eligibility, starting basis validation, allocation (when needed), settlement, accounting, recovery (where the profile permits) and forensic/assurance capabilities. Bind actual capability descriptors and exact input/output/evidence roots; report unsupported mappings rather than asserting execution.

Participants: claimant/beneficiary, funding or liquidity provider, operator/settlement adapter (where applicable), independent verifier, researcher/challenger, independent reviewers. A caller is not necessarily the beneficiary; permissionless triggering does not imply permission to redirect payment. Establish each role and scope under the selected policy.

Minimum operation vocabulary (semantic names, not new APIs): request withdrawal; validate entitlement and starting statement; establish eligible set/cutoff and allocatable liquidity; determine full or partial allocation; authorise/execute withdrawal; reconcile transfer; retry failed transfer; validate recovery basis and progress residual claims if explicitly permitted; close; independently investigate and challenge. Model rejection, stale basis, failure and pending obligations as distinct from successful settlement.

Minimum concept mappings: existing conservation, solvency, shortfall, partial fill, pro-rata fairness, redistribution fairness, deferred claim, held custody, authority, liveness, finality, evidence and forensic confidence; include withdrawal, entitlement/ownership, settlement, accounting progression and recovery as existing concepts or minimal definitions only where absent. Relate each to concrete executable checks and outcomes. No new concept engine. Register one use case and reuse the pro-rata definition; don't turn every scenario into a new use case.

## 3. Baseline and protected variants

Compare equal-priority, fixed eligible participants and the same opening state, asset, requested amounts, budget, cutoff and external event schedule:

| Participant | Requested | Baseline FCFS (Alice, Bob, Carol) | Protected pro-rata |
|---|---:|---:|---:|
| Alice | 50 | 50 | 35 |
| Bob | 30 | 20 | 21 |
| Carol | 20 | 0 | 14 |
| Total | 100 | 70 | 70 |

Gross capital 80, allocatable 70, restricted reserve 10. Requests total 100, economic shortfall 30. In the protected fixed-entitlement reference, independently verify the 35/21/14 allocation, then settle in all six claim orders. The 10 restricted refund to Carol is a separate movement, never available to general claimants; reuse pinned historical/local evidence and clearly label synthetic FCFS and negative controls as such. Distinguish initial unmet requested amount from funded, unclaimed liability; the 30 is not automatically an enforceable residual entitlement. A separate rolling-recovery profile may preserve residual claims by explicit policy; use existing strategic execution/replay with once-only exogenous credits, not the fixed entitlement settlement contract. No silent migration between profiles.

At each transition reconcile opening cash + actual credits = payments + closing cash (including separately classified restricted movements), and per-owner funded entitlement = realised payments + outstanding funded claim, with cancellation/reclassification only if explicitly authorised. Validate before/after and recovery basis. No payment failure may consume entitlement. Report allocation, actual settlement and historical evidence separately.

## 4. Scenario matrix

Reuse existing case IDs and fixture material where possible; WD IDs below are coverage obligations, not required new files.

| ID | Scenario | Required observation |
|---|---|---|
| WD-01 | Sufficient liquidity | Full valid withdrawals, reconciled closure |
| WD-02 | Shortfall, six withdrawal orders | FCFS order-dependent winners/losers; fixed protected allocation/claims order-independent under exact policy |
| WD-03 | Zero liquidity | No payment, truthful unpaid/obligation status |
| WD-04 | Rounding, weighted/capped rows, excess liquidity | Exact policy/row verification, residual explicit |
| WD-05 | Duplicate, retry and overclaim | At most one economic effect; reject excess |
| WD-06 | Failed transfer then retry | No premature claim consumption; valid retry works |
| WD-07 | Wrong owner/recipient, unauthorised or stale request | Reject with no protected-state mutation |
| WD-08 | Restricted-capital misuse | Reject invalid candidate even if gross conservation passes |
| WD-09 | Request split/merge/permutation and identity manipulation | Compare owner-level outcomes; detect positive gain or report bounded no witness |
| WD-10 | Competing requests / stale liquidity basis | Fenced snapshot or explicit ordering; no double commitment |
| WD-11 | Recovery deposit and multiple rounds | Once-only credit; residual rights only in explicit recovery profile |
| WD-12 | Interrupted/replayed recovery, duplicate credit | Reconstruct validated predecessor; no reset or double-count |
| WD-13 | Operator unavailable, eligible withdrawal | Verify permissionless/manual exit within profile assumptions; unsupported liveness explicit |
| WD-14 | Missing/substituted evidence, false acceptance | Qualification blocked; evidence/authority binding checked |
| WD-15 | Synthetic fault, forensic bonded challenge | Detect earliest violating transition; independently reproduce; apply authorised bond disposition and corrected acceptance |

WD-15 composes existing EAS-001 and bond/ratification requirements, not a second research application. A synthetic mutant may consume a claim on failed transfer or use restricted 10; never modify the retained positive corpus. Qualification must distinguish a correctly detected modeled vulnerability from failure of the simulator.

## 5. Bounded adversarial modelling

Use current deterministic scenario generation, strategic execution/replay, invariant investigation and comparison tools. First run all six permutations for the three fixed claimants; compare baseline and candidate under identical exogenous schedules. Then bounded deviations: reorder, split/merge preserving owner and entitlement, duplicate/replay, stale or invalid authority, overclaim, transfer failure, conflicting recovery credits, withdrawal during liquidity shock, delayed or withheld operator action. Preserve request/weight/cap/priority/owner semantics for identity-preserving transformations; deliberate changes need explicit action permissions or negative-test classification. For ordering competition use explicit deterministic interleavings, not invented concurrency guarantees. No new general model checker, solver or simulation engine.

At minimum retain the existing largest-remainder split witness ([2,1], liquidity 2, split first request to [1,1,1], owner gain 1 under the documented policy). Do not infer that pro-rata alone prevents Sybil/split manipulation. Qualify any claim of resistance against the exact production allocator, membership/entitlement policy, canonical tie-break and bounded search. Use exact integer payoff deltas by owner, not row identities. Record baseline strategy, actor objective, assumptions/permissions, deviations, seeds, caps, case counts, explored vs declared coverage, earliest failing transition and minimal reproducible witness. No observed counterexample means only none found in the explored scope. Distinguish model, retained EVM trace and deployment-level evidence.

## 6. Outcome and concept reporting

For each run expose requested, eligible, allocated, actually paid, outstanding funded liability, unmet request and restricted cash per relevant participant/asset; available liquidity, recoveries, owner-level deltas, recovery ratios, max unilateral gain and order sensitivity; expected rejection reason, actual effects, invariant checks, unknowns and case coverage. Show baseline/candidate differences under exact comparable scope. Keep outcome definition, observed activity, established/evaluated outcome, authorised consequence, realised effect and simulation expectation distinct; an established challenge does not itself move funds. Use existing outcome and comparison artifacts; no new universal ontology.

Compose a readable reference walkthrough: withdrawal request → shortfall → allocation → claim order/failure/recovery → accounting progression → forensic finding → bonded challenge → independently established outcome → authorised/realised bond effect → corrected acceptance and ratification. An assurance decision never retroactively moves original withdrawal funds. Exact scoped validation failure or unresolved material challenge prevents qualified acceptance under the policy.

## 7. Work and exit

EAS-08 (new, 1–2 engineering days indicative): implement the defined withdrawal use case and bounded economic/adversarial corpus using existing capabilities; depends on EAS-01; feeds EAS-06. EAS-04 consumes retained fixture identities and supplies forensic/accounting evidence without building another allocator. EAS-06 composes withdrawal and assurance; EAS-07 qualifies WD-01–15 alongside EAS/AB/outcome scenarios, reusing existing tests and regression packs. Generic generator/report improvements remain in their existing SIM tasks, with related links rather than blanket blocking dependencies.

Exit: one registered withdrawal use case with actual capability and concept mappings, baseline versus protected comparison, six-order and explicit recovery profiles, bounded adversarial corpus with at least one independently reproduced negative witness, per-transition accounting and explicit observed coverage, full research/bond/ratification reference composition and fresh-process replay. No claims of universal fairness, liveness, deployment readiness or independently authorised payments. No broad refactoring, new chain deployment, new engine or new general language.
