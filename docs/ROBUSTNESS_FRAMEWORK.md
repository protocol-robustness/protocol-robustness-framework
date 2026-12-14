# Protocol Robustness Framework

**Adversarial validation, deterministic replay, statistical simulation, and
independently checkable evidence — for protocols supplied by this repository or
by extensions.**

**Status:** Canonical framework overview. The former Sew/Kleros-specific
workbench description is preserved at
[`archive/SEW_ROBUSTNESS_FRAMEWORK.md`](archive/SEW_ROBUSTNESS_FRAMEWORK.md).

---

## 1. Purpose

The robustness framework is protocol-agnostic. It asks whether a protocol still
behaves acceptably when participants act concurrently, strategically, or
adversarially, and whether an independent reviewer can reconstruct why the
resulting state was allowed.

It does this through four connected mechanisms:

1. deterministic replay of explicit event sequences;
2. invariant, claim, property, and strategic evaluation;
3. statistical and adversarial exploration over parameter and strategy spaces;
4. canonical artifacts and evidence that let another party replay or challenge
   the result.

A protocol is supplied through the `SimulationAdapter` contract. Its economic
model, analysis module, scenarios, invariants, and domain evidence may be
provided by core, by a protocol package, or by an opt-in extension. The
framework does not require all protocol source to live in this checkout.

See [`SYSTEM_OVERVIEW.md`](SYSTEM_OVERVIEW.md) for the core/extension boundary.

---

## 2. Two execution engines

PRF has two distinct engines. They answer different questions and their outputs
must not be conflated.

### 2.1 Deterministic replay — the proof engine

Deterministic replay drives a protocol world through an explicit, timed event
sequence. After each accepted transition it evaluates the selected invariant
surface and records a canonical trace and projection.

Its purpose is exact, reproducible evidence:

- the same committed inputs and protocol package produce the same semantic
  result;
- an unexpected transition or invariant violation is attributable to a step;
- traces can be minimized, compared, replayed, and checked by independent
  implementations;
- output roots can be bound to the exact protocol, application, authority, and
  execution context.

The replay engine is an open-world harness: protocol-specific action dispatch,
state transitions, checks, and projections are injected through the adapter.
It does not itself define escrow, lending, allocation, or governance semantics.

See [`architecture/REPLAY_ENGINE_ARCHITECTURE.md`](architecture/REPLAY_ENGINE_ARCHITECTURE.md)
for the engine design.

### 2.2 Statistical simulation — the economic pressure test

Monte Carlo and parameter-sweep execution explore distributions of outcomes
over stochastic environments, agent strategies, and parameter configurations.
Their output is aggregate evidence rather than a single canonical step trace.

Use this engine to answer questions such as:

- how often a failure mode occurs under a declared model;
- whether a parameter region changes liveness or solvency outcomes;
- which adversarial strategies produce profitable or harmful states;
- whether a claimed bound is sensitive to the model's assumptions.

Statistical results are only as strong as their model, sampling strategy,
parameter ranges, and declared threat envelope. They are directional evidence
about the modelled system, not proof about all possible behavior.

---

## 3. What is checked

### Transition and state invariants

A protocol or domain extension supplies invariants over world state and
transitions. Typical classes include:

- conservation and solvency;
- state-machine legality and terminal-state safety;
- authorization and authority continuity;
- accounting identity and bucket conservation;
- temporal and deadline constraints;
- concurrency and idempotence;
- domain-specific rules such as allocation, yield, or custody constraints.

Invariant identity and meaning should be stable within a declared profile.
Passing an invariant set does not imply that all desirable properties were
modelled.

### Claims and strategic properties

Claims are registered, named assertions evaluated against execution or
research evidence. They may assert a replay result, a bounded negative result,
a strategic property, or a narrower model-specific proposition.

Strategic checks are bounded claims under an explicit actor, strategy, payoff,
and information model. They do not establish incentive compatibility,
equilibrium, collusion resistance, or fairness beyond that model.

### Evidence and reconstruction

High-assurance paths bind results to:

- canonical input and policy roots;
- application and capability identity;
- the exact extension/package/resolution roots where applicable;
- execution and result roots;
- authority and state-continuity context;
- invariant and claim outcomes.

Independent reconstruction recomputes semantic results from committed inputs
rather than only comparing output hashes. See the evidence and attestation
specifications under [`specs/`](specs/) and the research evidence pack under
[`evidence/`](evidence/).

---

## 4. Extension boundaries in robustness work

The robustness framework is itself an extension host. Different contributions
have different contracts:

| Contribution | Extension surface | Owner |
|---|---|---|
| Protocol state machine and actions | `resolver-sim.protocols.protocol` adapter | Protocol package |
| Protocol invariants and projections | Adapter/check callbacks and optional capability registrations | Protocol package |
| Economic model / analysis | Optional `EconomicModel` and `AnalysisModule` capabilities | Protocol or domain package |
| Scenario and suite material | `evaluation/scenarios`, `evaluation/suites`, or package-provided material | PRF or extension package |
| Benchmark definitions and packs | Benchmark registry and benchmark-pack capabilities | PRF or research extension |
| Adversary models and generators | Strategy/generator contracts and deterministic seeds | PRF or research extension |
| Allocation/evidence/evaluation logic | `resolver-sim.extensions.api.pro-rata.v1` where applicable | Portable allocation package + PRF host |
| Independent verifier | Separate verifier capability and verification profile | Independent verifier package |
| Report section | Proposed report capability surface | Report extension |

An extension must declare what it owns and what it proves. Installing an
extension does not promote it to core, make its claims true, or give it
authority over custody or settlement.

---

## 5. Where scenarios and evidence live

The current source layout is:

| Path | Role |
|---|---|
| `evaluation/scenarios/` | Versioned PRF scenario inputs, including EDN and allocation scenarios |
| `evaluation/suites/` | Suite definitions such as reference-validation and domain suites |
| `evaluation/benchmarks/` | Benchmark registry, definitions, packs, runners, scoring, and conformance inputs |
| `evaluation/conformance/` | Conformance profiles, vectors, corpora, and release evidence |
| `data/` | Parameters, fixtures, registries, and other versioned input data |
| `evidence/` | Retained evidence, challenges, and promotion records |
| `results/` | Generated local output; not source |
| External protocol packages | Protocol-owned scenarios, tests, and summaries selected by dependency aliases |

Sew-specific scenario definitions and summaries are owned by the Sew packages.
They are available only when the corresponding `:with-sew` dependencies are
selected. Their absence from the default tree is intentional.

---

## 6. Running robustness validation

Use the narrowest relevant gate first, then broaden.

```sh
# Fast framework/evidence/contract confidence
bb test:quick

# Framework unit tests
bb test:framework

# All PRF-owned unit targets (Sew tests are not included)
bb test:unit

# Yield-specific tests and scenarios
bb test:yield
bb test:yield-scenarios

# Structural and registered edit-loop gates
bb validate
bb backstop:fast

# Full review gate; includes concept resolution
bb backstop

# External Sew tests and Sew-enabled packaging
clojure -M:with-sew ...
bb build:sew
```

The canonical broader test matrix and entry points are documented in
[`testing/RUNNING_TESTS.md`](testing/RUNNING_TESTS.md). Extension package tests
and clean-consumer checks are separate; run
`bash scripts/test_extension_packages.sh` for the extension boundary and
source-closure qualification.

---

## 7. Evidence strength and limits

A passing robustness run establishes only the claims bound to its exact:

- protocol and application identity;
- model, scenario corpus, and parameter ranges;
- extension/package/resolution roots;
- evaluator, invariants, and claims;
- authority and execution context;
- verification profile.

It does **not** establish, without additional evidence:

- correctness of the implementation in a different environment;
- universal fairness, incentive compatibility, or equilibrium properties;
- resistance to unmodelled coalitions, strategies, or network conditions;
- EVM/Solidity equivalence unless the corresponding cross-implementation
  profile passed;
- proof validity unless the proof/verifier boundary passed;
- production deployment safety or live authority;
- economic safety beyond the declared valuation, risk, and corpus assumptions.

The previous Sew-specific “known gaps” list is historical. Current capability
and evidence scope is tracked in
[`overview/CAPABILITY_STATUS.md`](overview/CAPABILITY_STATUS.md) and the
applicable evidence package.

---

## 8. Related documents

- [`SYSTEM_OVERVIEW.md`](SYSTEM_OVERVIEW.md) — core and extension map
- [`architecture/ARCHITECTURE.md`](architecture/ARCHITECTURE.md) — layering and adapter contracts
- [`architecture/ADOPTER_RESPONSIBILITIES.md`](architecture/ADOPTER_RESPONSIBILITIES.md) — what protocol authors must supply
- [`architecture/REPLAY_ENGINE_ARCHITECTURE.md`](architecture/REPLAY_ENGINE_ARCHITECTURE.md) — deterministic and statistical engines
- [`testing/RUNNING_TESTS.md`](testing/RUNNING_TESTS.md) — canonical validation commands
- [`scenarios.md`](scenarios.md) — scenario and evaluation layout
- [`overview/CAPABILITY_STATUS.md`](overview/CAPABILITY_STATUS.md) — capability and limitation matrix
- [`evidence/RESEARCHER_EVIDENCE_PACK.md`](evidence/RESEARCHER_EVIDENCE_PACK.md) — external reproduction path
