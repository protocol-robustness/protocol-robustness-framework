# Closed-Form Validation: Partial-Fill, Pro-Rata, and Shortfalls

## Overview

The validation architecture cross-cuts four layers:

| Layer | What it validates | Game-theoretic? |
|-------|------------------|-----------------|
| **Closed-form checks** (`partial_fill.clj`) | Algebraic correctness of individual settlement decisions | Algebraic foundation |
| **Claims evaluators** (`pro_rata_claims.clj`) | Structural correctness of allocation evidence | No — but feeds mechanism map |
| **Yield invariants** (`invariants.clj`) | World-state consistency after shortfall events | No — necessary precondition |
| **Equilibrium validators** (`equilibrium.clj`) | Trace-level consistency with equilibrium properties | **Yes** — single-trace proxy |
| **Strategic claim validation** (`strategic_claim_validation.clj`) | Mechanism-level consistency across scenarios | **Yes** — crosses scenarios |

The relationship between layers:

```
[Partial-fill decision] ──→ [Closed-form checks (15)] ──→ per-decision pass/fail
       │
       ├──→ [Claims evaluator bridge] ──→ [Mechanism map] ──→ [Strategic claims]
       │
       └──→ [Yield position] ──→ [Yield invariants (9)] ──→ per-step pass/fail
                                      │
                                      └──→ [Equilibrium validators] ──→ trace-level proxy
```

---

## Layer 1: Closed-Form Checks (`yield_runtime_src/resolver_sim/yield/partial_fill.clj`)

### Entry Point

```clojure
(partial-fill-closed-form-checks decision)
```

Takes a settlement decision map (from `calculate-fulfillment`). Returns a vector of check results:

```clojure
[{:check/id :partial-fill/conservation
  :status :pass | :fail | :not-applicable
  :details {...}}
 ...]
```

### All 15 Check IDs

#### Algebraic Core

| Check ID | Logic | Mode-sensitive? |
|----------|-------|-----------------|
| `:partial-fill/conservation` | `total-requested = total-filled + total-deferred + total-haircut` | No |
| `:partial-fill/capacity-bound` | `total-filled <= available-liquidity` | No |
| `:partial-fill/per-claim-bound` | Every claim: `filled[i] <= requested[i]`, `deferred[i] <= requested[i]`, `haircut[i] <= requested[i]` | No |
| `:partial-fill/per-claim-conservation` | Per claim: `requested[i] = filled[i] + deferred[i] + haircut[i]` over union of all key sets | No |
| `:partial-fill/rounding-residual-bounded` | Policy-aware: `:floor-and-carry`/`:floor`/`:principal-protective-floor` → residual < max(1, count); `:largest-remainder` → residual = 0 | Policy-sensitive |

#### Consistency & Integrity

| Check ID | Logic | Mode-sensitive? |
|----------|-------|-----------------|
| `:partial-fill/claim-key-consistency` | No keys in `filled`/`deferred`/`haircut` that are not in `requested` | No |
| `:partial-fill/non-negative-amounts` | All amounts in all buckets >= 0 (covers `requested`, `filled`, `deferred`, `haircut`, `unrealized`) | No |
| `:partial-fill/settlement-mode-consistency` | `:full-fill` must have empty `deferred`/`haircut` and `filled = requested` | Yes |
| `:partial-fill/settlement-mode-valid` | `settlement-mode` must be `:full-fill` or `:partial-fill` | No |
| `:partial-fill/mode-valid` | Mode must be `:pro-rata`, `:principal-first`, or `:waterfall` | No |
| `:partial-fill/deferred-haircut-overlap` | No claim key appears in both `deferred` and `haircut` with positive amounts | No |
| `:partial-fill/evidence-self-consistency` | Evidence `:shortage`, `:fill-mode`, `:total-requested` match computed values (only when key present) | No |
| `:partial-fill/unrealized-bucket-valid` | All keys in `:unrealized` exist in `:requested` | No |
| `:partial-fill/decision-artifact-format` | `:decision/hash` matches `sha256:[0-9a-f]{64}`, `:decision/id` matches `partial-fill-[0-9a-f]{1,16}` | No |

#### Mode-Specific Priority

| Check ID | Logic | Mode-sensitive? |
|----------|-------|-----------------|
| `:partial-fill/pro-rata-cross-product` | **Game-theoretic invariant**: for all pairs i,j: `filled[i] × requested[j] = filled[j] × requested[i]` (proportional fairness) | `:pro-rata` only |
| `:partial-fill/principal-first-priority` | If principal is requested but not fully filled, all yield claims must have zero fill | `:principal-first` only |
| `:partial-fill/waterfall-priority` | For each pair (higher, lower) in fill-order: if higher has unmet requested amount, lower must have zero fill | `:waterfall` only |

### Batch Validation

```clojure
(validate-batch-decisions [decision1 decision2 ...])
;; Returns:
{:batch/valid? bool
 :batch/summary {:total-decisions n :passed-count n :failed-decisions [...]}
 :batch/checks [[decision check-results] ...]}
```

Runs `partial-fill-closed-form-checks` on every decision in a collection and aggregates.

### Artifact Hash Validation

```clojure
(validate-decision-artifact position decision)
;; Returns:
{:check/id :artifact/hash-integrity
 :status :pass | :fail | :not-applicable
 :details {...}}
```

Recomputes the content-addressed hash (via `decision-artifact`) and compares to `:decision/hash` embedded in the decision. Requires the original position map.

---

## Layer 2: Claims Evaluators (`yield_runtime_src/resolver_sim/yield/pro_rata_claims.clj`)

### Registered Evaluators

| Claim ID | What it validates |
|----------|-------------------|
| `:projection-deterministic` | Projection artifact hash is deterministic |
| `:projection-canonical-safe` | Only canonical hash-safe values |
| `:allocation-complete` | Every liable party gets a row; no extra rows |
| `:non-negative` | No negative values on paid/unmet/owed/etc. |
| `:conservation` | `total-requested = total-allocated + total-unmet + remainder` |
| `:rounding-bounded` | No allocation deviates from ideal share by > 1 unit |
| `:ordering-independent` | Allocation invariant under input permutation |
| `:pro-rata-fairness` | Cross-product equality `received[i] × owed[j] = received[j] × owed[i]` (Sew slash format) |
| `:partial-fill-fairness` | Same cross-product check, but reads from partial-fill decision artifacts (`:requested`/`:filled` maps) |

### Bridge Architecture

The `:partial-fill-fairness` evaluator adapts partial-fill decision maps into the claims engine's expected evidence format:

```
Decision artifact                 Claims-compatible content
┌──────────────────┐              ┌────────────────────────────┐
│ :requested {:a 40 │  ──adapt──→ │ :claims/direct-result      │
│            :b 60} │              │   {:allocations            │
│ :filled {:a 20   │              │     [{:id :a :paid 20 :owed 40}
│          :b 30}  │              │      {:id :b :paid 30 :owed 60}]}
└──────────────────┘              └────────────────────────────┘
```

This reuses the existing `pro-rata-fairness-violations` function, avoiding duplication.

### Usage

```clojure
(evaluate-claim :partial-fill-fairness
  {:evidence-nodes [{:result decision-map}]})
```

---

## Layer 3: Yield Invariants (`yield_runtime_src/resolver_sim/yield/invariants.clj`)

### All 9 Invariants

| ID | What it validates | Shortfall-specific? |
|----|-------------------|---------------------|
| `:yield/position-consistency` | Principal/shares/realized >= 0; unrealized >= 0 unless mtm | No |
| `:yield/exposure` | Held balances cover active position economic value | No |
| `:yield/shortfall-splits` | `fulfilled + deferred + haircut = basis-amount` when shortfall exists | **Yes** |
| `:yield/shortfall-detected` | Over-detection (basis <= position value) and under-detection (unwinding in shortfall mode must have shortfall) | **Yes** |
| `:yield/status-fsm` | Position status in `#{:active :unwinding :withdrawn}` | No |
| `:yield/realized-non-negative` | Realized-yield never negative | No |
| `:yield/partial-liquidity-principal` | Under partial-liquidity, principal kept intact | **Yes** |
| `:yield/value-conservation` | `deferred + haircut <= principal + max(0, unrealized)` | **Yes** |
| `:yield/deferred-reclaim` | Withdrawn positions: no shortfall, reclaimed >= 0 | **Yes** |

### Shortfall-Detected Invariant Details

Two-tier check added in Phase 3:

**Over-detection** — No position's `:shortfall :basis-amount` exceeds its total economic value:
```clojure
(and sf (pos? (:basis-amount sf 0))
     (> (long (:basis-amount sf 0)) total-value))
→ false (violation)
```

**Under-detection** — When a module/token is in `:shortfall` liquidity mode with `available-ratio < 1.0`, any position in `:unwinding` status must have `:shortfall` data:
```clojure
(and shortfall-mode?
     (#{:unwinding} status)
     (nil? sf))
→ false (violation)
```

---

## Layer 4: Equilibrium Validators (`framework/src/resolver_sim/scenario/equilibrium.clj`)

### Generic Mechanism Properties

| ID | Basis | What it checks |
|----|-------|----------------|
| `:incentive-compatibility` | `:single-trace-metric-proxy` | No attack succeeded, no funds lost |
| `:sybil-resistance` | `:single-trace-metric-proxy` | No identity attack succeeded |
| `:pro-rata-fairness` | `:single-trace-metric-proxy` | Shortfall conservation holds (basis = filled + deferred + haircut) |

### Pro-Rata Fairness Validator Details

```clojure
;; Metrics consumed:
;;   :total-shortfall-basis     — sum of all shortfall basis-amounts
;;   :total-shortfall-filled    — sum of all fulfilled-amounts
;;   :total-shortfall-deferred  — sum of all deferred-amounts
;;   :total-shortfall-haircut   — sum of all haircut-amounts

;; :inconclusive — no shortfall events (basis = 0)
;; :pass         — conservation holds (recovery = basis)
;; :fail         — conservation violated (imbalance detected)
```

This is a single-trace proxy (like all generic mechanism properties). Per-claimant proportional fairness is independently verified by `:partial-fill/pro-rata-cross-product` in the closed-form checks.

### Registration

```clojure
(def ^:private mechanism-validators
  {:incentive-compatibility   check-incentive-compatibility
   :sybil-resistance          check-sybil-resistance
   :pro-rata-fairness         check-pro-rata-fairness})
```

To add a new validator: write a function matching the signature `[projection] → result-map`, add to this map.

---

## Layer 5: Strategic Claim Validation (`framework/src/resolver_sim/benchmark/strategic_claim_validation.clj`)

### Catalog: 6 Claims

Only the flagship `:claim/pro-rata-shortfall-conservation` declares deviation
sets, so the strategic (deviation-resistance) properties run for that claim
alone. The other claims are scoped to their declared subject and must not fail
because the default claim has known strategic violations.

| Claim ID | Mechanism Levels | Match Dimensions | Benchmarked |
|----------|-----------------|------------------|-------------|
| `:claim/pro-rata-shortfall-conservation` | `[:allocation/partial-fill :allocation/shortfall]` | `#{:allocation/partial-fill :allocation/shortfall}` | Research validation; partial-fill level runs closed-form conservation checks. Declares `:deviation-set-ids #{:partial-fill/claimant-monotonicity :partial-fill/claimant-split-merge-sybil}`, so the five strategic properties run and the known split/merge/permute violations surface as `:property-violated` results (exit 1 / `:strategic-violated` by design). |
| `:claim/waterfall-fill-integrity` | `[:allocation/partial-fill]` | `#{:allocation/partial-fill}` | Research validation; runs waterfall-priority check |
| `:claim/partial-fill-rounding-integrity` | `[:allocation/partial-fill]` | `#{:allocation/partial-fill}` | Research validation; runs rounding-residual check. No deviation sets — scoped to rounding bounds only. |
| `:claim/mode-validity` | `[:allocation/partial-fill]` | `#{:allocation/partial-fill}` | Research validation; runs mode-validity checks |
| `:claim/shortfall-detection-validity` | `[:allocation/shortfall]` | `#{:allocation/shortfall}` | Research validation; invariant-backed only |
| `:claim/pro-rata-fairness-end-to-end` | `[:allocation/partial-fill]` | `#{:allocation/partial-fill}` | Research validation; runs cross-product check when a pro-rata decision artifact exists. No deviation sets — scoped to pro-rata fairness only. |

### Running a Validation

```bash
bb benchmark:game-theory --strategic \
  --claim-id claim/pro-rata-shortfall-conservation \
  --out ./prf-out/game-theory
```

The default claim (`:claim/pro-rata-shortfall-conservation`) declares deviation
sets, so `--strategic` with no `--claim-id` runs the five strategic properties
and reports the known split/merge/permute violations as `:property-violated`
results. This is **by design**: the command exits 1 because integer pro-rata
allocation is not exactly split/merge/permute invariant. On the current real
shortfall pack the partial-fill mechanism is not exercised (no decision
artifacts), so the upstream integrity gate blocks first and `:gates-summary` is
`:integrity-blocked` while the raw `:property-violated` results remain exposed;
when the mechanism is exercised and upstream gates pass, `:gates-summary` is
`:strategic-violated`. Claims without deviation sets (e.g. `--claim-id
claim/partial-fill-rounding-integrity`) exit 0 when their own evidence passes.

Or from Clojure:

```clojure
(require 'resolver-sim.benchmark.game-theory-validation :as gt)
(gt/run-strategic-claim-validation
  :claim-id :claim/shortfall-detection-validity
  :out-dir "./prf-out/game-theory")
```

### Artifact Output

Each claim produces two files:
```
prf-out/game-theory/<claim-name>/
  game-theoretic-validation-artifact.edn
  game-theoretic-validation-artifact.json
```

The artifact contains:
- Matched scenarios with evidence references
- Level verdicts (`:pass`, `:fail`, `:uncovered`)
- Coverage gaps with reasons (`:no-declared-scenarios-for-level`, `:declared-scenarios-failed-match-basis`)
- Strategic property results (`:strategic-property-results`, violations as
  `{:status :fail :reason :property-violated}`) plus `:strategic-deviation-scope`
  recording the requested `:deviation-set-ids`, resolved `:contract-ids`, and
  the unioned `:deviations` that were actually tested. Every declared
  `:deviation-set-ids` entry must resolve to a registered contract or the run
  fails closed.
- Gates (`:gates {:integrity :economic-model :strategic}`) and
  `:gates-summary` (`:integrity-blocked` / `:economic-model-blocked` /
  `:strategic-blocked` / `:economic-model-inconclusive` /
  `:strategic-inconclusive` / `:strategic-violated` / `:all-pass`). An artifact
  is `:summary :valid?` **only** when `:gates-summary` is `:all-pass` and no
  level failed or is uncovered — inconclusive gates never report valid.
- Summary with pass/fail/uncovered counts and strategic-property counts

For a partial-fill mechanism level, an absent decision artifact produces an
explicit `:no-partial-fill-decision-artifacts` coverage gap. It is not treated
as evidence that the named closed-form property passed.

---

## Normative Assurance Terminology

The validation architecture produces different kinds of evidence. Each has a
precise meaning and should not be conflated with another.

| Evidence kind | What it establishes | Produced by |
|--------------|---------------------|-------------|
| **Invariant evidence** | Algebraic correctness of a concrete settlement decision | Closed-form checks (`partial_fill.clj`) |
| **Independent derivability evidence** | Semantic reconstruction is independently derivable | Semantic reconstruction (future) |
| **Empirical evidence** | No counterexample found within a bounded state × policy enumeration | Strategic property validation (`strategic_partial_fill.clj`) |
| **Single-trace proxy** | Equilibrium property holds for a specific execution trace | Equilibrium validators (`equilibrium.clj`) |
| **Cross-scenario consistency** | Mechanism-level properties hold across matched scenario evidence | Strategic claim validation (`strategic_claim_validation.clj`) |

### What bounded deviation search does NOT establish

- **No counterexample is not a theorem.** A verified strategic property means
  no violation was found within the enumerated states and policies. It does not
  constitute an equilibrium proof or a general guarantee.
- **Diagnostic transformations are non-gating by default.** Only explicitly
  declared strategic properties enter the strategic gate. Transformation results
  are observations only — they surface known violations for audit but do not
  determine the gate verdict.
- **Equilibrium proof is not currently claimed.** The architecture does not
  produce or claim equilibrium proofs. Repeated-game analysis (e.g. grim-trigger
  deterrence) is catalogued but not wired to decision evidence.
- **Concurrency is separate state-transition assurance.** Concurrency safety
  (e.g. under parallel settlement) is a separate assurance layer, not covered by
  the current bounded enumeration.
- **Lineage is separate history-aware assurance.** Historical chain-state
  lineage and rollback resistance are separate concerns, not covered by the
  current per-decision validation.
- **Authenticity is separate authority/provenance assurance.** Authority and
  provenance verification (e.g. governed-key signatures, publisher statements)
  are separate layers that feed into but are not produced by the strategic
  validation.

### Evidence vocabulary on the V2 artifact

The V2 artifact attaches structured evidence metadata to each strategic property
result:

| Field | Values | Meaning |
|-------|--------|---------|
| `:evidence/kind` | `:bounded-deviation-search` | The evidence was produced by bounded enumeration |
| `:evaluation/status` | `:no-counterexample-found`, `:counterexample-found`, `:inconclusive` | Result of the bounded search |
| `:claim/status` | `:bounded-empirical-evidence`, `:counterexample-found`, `:unestablished`, `:inconclusive` | What the result establishes for the claim |
| `:property-role` | `:declared-property`, `:diagnostic-observation` | Whether the property entered the gate |

The `:evaluation/status` and `:claim/status` fields are independent:
- A diagnostic observation with `:evaluation/status :no-counterexample-found`
  has `:claim/status :unestablished` (not empirical evidence for any claim).
- A declared property with `:evaluation/status :no-counterexample-found` has
  `:claim/status :bounded-empirical-evidence` (empirical evidence for the
  declared claim within the bounded scope).

### Normative status vocabulary

The codebase uses two distinct status concepts that must not be confused:

**`:not-applicable`** — a closed-form check status. The check logically cannot
apply in the current context (e.g., `:partial-fill/principal-first-priority`
when the mode is `:pro-rata`). `:not-applicable` counts as a pass in gate
evaluation (`gate/pass-statuses`). It is NEVER a `:claim/status` or
`:evaluation/status` value.

**`:unestablished`** — a claim-level status for diagnostic observations. The
test ran and produced a result, but the result is not being used to establish
a claim. A diagnostic observation with `:evaluation/status
:no-counterexample-found` still has `:claim/status :unestablished` — the
search found no counterexample, but the result doesn't establish the claim
because it's a diagnostic observation, not a declared property.

**Diagnostic non-gating**: Diagnostic observations enter the strategic gate
and can cause gate violation (if they fail). However, they do NOT establish
claims — their `:claim/status` is always `:unestablished` regardless of
outcome. Only declared properties produce `:bounded-empirical-evidence` claim
status.

### V2 artifact closed shape

The V2 artifact is validated against a closed shape — unknown top-level keys are
rejected to prevent silent contract drift. The allowed keys are:

`:artifact/kind`, `:artifact/version`, `:claim/id`, `:claim/title`,
`:claim/description`, `:claim/interpretation`, `:claim/validation-classes`,
`:benchmark/id`, `:benchmark/scenario-suite`, `:benchmark/manifest-path`,
`:matched-scenarios`, `:level-verdicts`, `:coverage-gaps`,
`:strategic-property-results`, `:strategic-declared-property-results`,
`:strategic-model`, `:strategic-epistemic-scope`, `:strategic-deviation-scope`,
`:gates`, `:gates-summary`, `:summary`

---

## Redistribution Engine (`framework/src/resolver_sim/economics/payoffs.clj`)

### Iterative Capping

`allocate-pro-rata-with-redistribution` now performs multi-pass iterative redistribution (up to 10 passes), not single-pass:

```
Pass 0: allocate to all items → detect capped items → compute excess
Pass 1: allocate excess to uncapped items → detect newly-capped → compute excess
Pass 2: allocate remaining excess to still-uncapped items → ...
...until no new caps or iteration limit
```

Redistribution metadata uses structured `:passes` vector:
```clojure
:redistribution {:passes [{:pass 0 :capped-ids [...] :excess n}
                          {:pass 1 :capped-ids [...] :excess n}]
                 :total-passes n}
```

### Merge Helper

```clojure
(merge-into-base base-map additional-allocs)
```

Adds redistribution allocations to prior-pass allocations, summing `:allocated` for matching IDs.

---

## Scenario: Multi-Party Shortfall (Y06)

File: `scenarios/Y06_multi-party-pro-rata-shortfall.json`

Exercises pro-rata split between two competing claimants under shortfall:

| Agent | Deposit | Shortfall (60% ratio) |
|-------|---------|----------------------|
| Alice | 1000 USDC | Receives 600, defers 400 |
| Bob | 2000 USDC | Receives 1200, defers 800 |

Registered in `yield-provider-scenario-ids`. Replays with `:outcome :pass`.

---

## Integration Guide

### Adding a New Check to the Closed-Form Suite

1. Add computation binding in `partial-fill-closed-form-checks` `let` block
2. Add `(future (check-result :partial-fill/<check-id> ...))` 
3. Add to `mapv deref` vector
4. Update docstring
5. Add test with pass, fail, and (if applicable) not-applicable cases

### Adding a New Strategic Claim

1. Add entry to `strategic-claim-catalog` in `strategic_claim_validation.clj`
2. Choose a benchmark pack with declared scenarios
3. Set `:mechanism-levels` and `:match-dimensions` to overlap with pack's scenario dimensions
4. Set `:required-threat-tags` that appear in target scenarios

### Wiring a New Validator into Equilibrium

1. Add check function in `scenario/equilibrium.clj` (generic) or in the
   owning protocol package (for Sew, the external
   `Sew-Protocol/prf-sew-model-extensions` repository)
2. Register in `mechanism-validators` or `equilibrium-validators` map
3. Add test in `equilibrium_test.clj` using the `projection` helper

---

## Test Coverage

| Test file | Tests | Coverage |
|-----------|-------|----------|
| `partial_fill_test.clj` | 78 | All 15 closed-form checks + mode-specific + batch + artifact |
| `pro_rata_claims_test.clj` | 13 | 9 evaluators including bridge evaluator |
| `pro_rata_characterization_test.clj` | 39 | LRA allocator, redistribution, caps, conservation |
| `payoffs_test.clj` | 23 | Pro-rata allocation, iterative redistribution |
| `equilibrium_test.clj` | 72 | All mechanism properties + equilibrium concepts |
| `strategic_partial_fill_test.clj` | 15 | Epistemic scope, strategic model, diagnostic transforms, invariance checks |
| `strategic_property_results_test.clj` | 14 | Evidence contract (evidence/kind, evaluation/status, claim/status), adapter projections, gate compatibility |
| `game_theory_validation_test.clj` | 30 | Artifact emission, V2 contract, epistemic contract, catalog validation, result-projection consistency, JSON/EDN roundtrip |
| `gate_test.clj` | 14 | Strategic gate evaluation, contract provenance, scope recording |
| `fixtures/artifact_contracts.clj` | — | Reusable valid/invalid V2 artifact fixtures |
| `invariants_test.clj` | partial | Shortfall-splits, shortfall-detected (segmented from pre-existing ns issue) |

### Running strategic contract tests

```bash
bb test:strategic-contract
```

This runs the focused strategic partial-fill, adapter, game-theory validation,
and gate tests without the full unit suite.

---

## Key Files

| File | Purpose |
|------|---------|
| `yield_runtime_src/resolver_sim/yield/partial_fill.clj` | 15 closed-form checks, batch validation, artifact validation |
| `yield_runtime_src/resolver_sim/yield/pro_rata_claims.clj` | 9 claims evaluators including partial-fill bridge |
| `yield_runtime_src/resolver_sim/yield/invariants.clj` | 9 yield invariants including shortfall-detected |
| `yield_runtime_src/resolver_sim/yield/invariant_catalog.clj` | Invariant metadata registry |
| `framework/src/resolver_sim/economics/payoffs.clj` | Pro-rata host economics and payoff helpers; the portable allocator is pinned from `prf-pro-rata-allocation` |
| `yield_runtime_src/resolver_sim/yield/exact_math.clj` | Largest-remainder allocator primitive |
| `yield_runtime_src/resolver_sim/yield/strategic_partial_fill.clj` | Bounded strategic property enumeration and validation |
| `framework/src/resolver_sim/scenario/equilibrium.clj` | Equilibrium validators including pro-rata-fairness |
| `framework/src/resolver_sim/benchmark/strategic_property_results.clj` | Adapter: raw verdicts → structured evidence vocabulary → gate results |
| `framework/src/resolver_sim/benchmark/strategic_claim_validation.clj` | Strategic claim catalog, V2 artifact builder, closed-shape validation |
| `framework/src/resolver_sim/benchmark/game_theory_validation.clj` | Orchestration: equilibrium suites, held-custody, strategic claims |
| `framework/src/resolver_sim/validation/gate.clj` | Integrity, economic-model, and strategic gate evaluation |
| `evaluation/benchmarks/packs/prf-core/shortfall-allocation-v0.edn` | Benchmark pack for all strategic claims (4 scenarios) |
| `evaluation/benchmarks/mechanisms/shortfall-v1.edn` | Mechanism-to-claim mapping (pro-rata-fairness corrected) |
| `scenarios/Y06_multi-party-pro-rata-shortfall.json` | Multi-party shortfall scenario |
| `scenarios/edn/Y06_multi-party-pro-rata-shortfall.edn` | Multi-party shortfall scenario (EDN) |
