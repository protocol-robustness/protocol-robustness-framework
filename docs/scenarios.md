# Scenarios and Evaluation Inputs

> **Path note (2026-12-20).** Paths in this document that are marked *pre-extraction path; not in this checkout* no longer exist here. Other paths may predate the repository split. Current layout: [`research/REPOSITORY_LAYOUT.md`](research/REPOSITORY_LAYOUT.md); current pins: [`research/EXTRACTED_REPOSITORIES.md`](research/EXTRACTED_REPOSITORIES.md); open gaps: [`research/DOCUMENTATION_GAP_REGISTER.md`](research/DOCUMENTATION_GAP_REGISTER.md).

**Status:** Canonical navigation for PRF-owned scenarios, suites, benchmarks,
and their evidence classification. The former Sew S01–S23 index and F1–F12
failure-mode narratives are archived at
[`archive/SEW_SCENARIO_INDEX.md`](archive/SEW_SCENARIO_INDEX.md).

## Scenario ownership

A scenario is executable evidence only in the context of the protocol package
that interprets it. PRF therefore distinguishes repository-owned evaluation
inputs from protocol-owned scenario packages:

| Source | Location | Selected by |
|---|---|---|
| PRF deterministic and allocation scenarios | `evaluation/scenarios/` | Default source/test paths |
| PRF suites | `evaluation/suites/` | Default source/test paths and suite registry |
| PRF benchmarks and conformance corpora | `evaluation/benchmarks/`, `evaluation/conformance/` | Benchmark/conformance workflows |
| Sew protocol scenarios and summaries | `Sew-Protocol/prf-sew-model-extensions` | Opt-in `:with-sew` dependencies |
| Other protocol scenarios | Their owning repository | Their package manifest or dependency alias |

The `scenarios/` path at the repository root is a compatibility symlink to
`evaluation/scenarios/`. Protocol-specific source no longer lives under
`protocols_src/resolver_sim/protocols/sew/` *(pre-extraction path; not in this checkout)*; that source was extracted.

Do not infer that a scenario file is runnable merely because it is present.
Resolve the applicable protocol, suite, benchmark, and verification profile
first.

---

## Evidence classification

Scenarios mature along three independent dimensions:

| Dimension | Scope | Values |
|---|---|---|
| **Execution backing** | How was the trace generated? | `pinned-derivation`, `simulator-backed-single-path`, `simulator-backed-parameter-sweep` |
| **Model depth** | Adversarial coverage | `single-path`, `branch-covered`, `counterfactual`, `adversarial-sweep` |
| **Claim confidence** | Strength of the evidence | `provisional`, `medium`, `high` |

Promotion rules:

1. Move from `pinned-derivation` to `simulator-backed` only when the simulator
   executes the scenario and validation verifies the trace identity.
2. Reach `high` confidence only with adequate branch coverage, adversarial
   variants (including should-fail cases), and sensitivity analysis.
3. Give every passing scenario at least one should-fail/reject variant where a
   meaningful rejection boundary exists.

A scenario's classification is evidence about that scenario and its profile.
It is not a blanket assurance statement about the protocol.

---

## Current suites and discovery

Suite and scenario inventories are machine-readable. Use the registry-backed
commands instead of relying on a hand-maintained count:

```sh
bb scenario:list
bb scenario:list --search <text>
bb suite:list
bb benchmark:list
```

Current suite material under `evaluation/suites/` includes reference-validation
and domain-specific suites. Some suites are PRF-owned; others require optional
protocol or extension dependencies. Inspect the suite definition and its
profile before running it.

Useful validation entry points:

```sh
# PRF-owned tests; does not replace external protocol suites
bb test:quick

# Run a suite through the CLI where registered
bin/prf --help

# Sew-aware scenario work requires the external Sew dependencies
clojure -M:with-sew ...
```

For the full test matrix, see
[`testing/RUNNING_TESTS.md`](testing/RUNNING_TESTS.md). For suite and scenario
registration, see [`reference/REGISTRIES.md`](reference/REGISTRIES.md).

---

## Historical generated tables

The old `docs/scenarios.md` contained a generated Sew S01–S23 table and the
F1–F12 “Ethereum failure modes” narrative. Those artifacts describe the
former in-repo Sew suite and are preserved at
[`archive/SEW_SCENARIO_INDEX.md`](archive/SEW_SCENARIO_INDEX.md).

The retained `bb docs:scenarios` task targets the old Sew summary namespaces
(`resolver-sim.protocols.sew.invariant-scenarios*`). It is not a general PRF
scenario-index generator. Run it only from the Sew-aware dependency context
that provides those namespaces:

```sh
clojure -M:with-sew:generate-scenario-docs
```

Do not use that generated output as a current statement of PRF-owned scenario
coverage.

---

## Required integrity checks

Scenario and conformance work should preserve these checks:

- `reference-suite-integrity-v1` — metadata consistency, trace identities,
  artifact sources, and confidence levels;
- `contract-sim-parity-v1` — simulator/contract parity on the declared
  transition surface;
- `economic-assumption-sensitivity-v1` — stress over pessimistic parameter
  ranges;
- negative and mutation cases for the applicable rejection boundary.

Where Solidity equivalence is claimed, run the corresponding EVM conformance
profile as well. A simulator-only pass is not an EVM-equivalence claim.

---

## Related documents

- [`SYSTEM_OVERVIEW.md`](SYSTEM_OVERVIEW.md) — core/extension map
- [`ROBUSTNESS_FRAMEWORK.md`](ROBUSTNESS_FRAMEWORK.md) — replay, simulation, and evidence
- [`reference/GENERATED_DOCUMENTS.md`](reference/GENERATED_DOCUMENTS.md) — generated-document workflow
- [`reference/REGISTRIES.md`](reference/REGISTRIES.md) — scenario, suite, and benchmark registries
- [`testing/RUNNING_TESTS.md`](testing/RUNNING_TESTS.md) — validation entry points
- [`overview/CAPABILITY_STATUS.md`](overview/CAPABILITY_STATUS.md) — current capability and limitation matrix
