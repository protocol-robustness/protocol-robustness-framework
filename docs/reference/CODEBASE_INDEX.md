# Codebase Index and Stability Assessment

**Status:** Current navigation for the post-extraction source tree. The
2026-06-06 pre-extraction index is preserved at
[`../archive/CODEBASE_INDEX_PRE_EXTRACTION.md`](../archive/CODEBASE_INDEX_PRE_EXTRACTION.md).

## What this repository is

PRF is an extensible, protocol-agnostic adversarial testing and robustness
framework. It contains deterministic replay, statistical simulation, canonical
evidence, authority, and verification machinery. Protocol implementations and
optional capabilities are supplied by core adapters, in-tree package
boundaries, first-party extensions, or external repositories.

Start with [`../SYSTEM_OVERVIEW.md`](../SYSTEM_OVERVIEW.md) for the
extension model and [`../research/EXTRACTED_REPOSITORIES.md`](../research/EXTRACTED_REPOSITORIES.md)
for ownership and pins.

## Source index

| Path | Role |
|---|---|
| `framework/src/resolver_sim/` | Core Clojure implementation |
| `framework/src/resolver_sim/contract_model/` | Deterministic replay harness |
| `framework/src/resolver_sim/protocols/` | Adapter contracts, registry, and core `yield-v1` / `dummy` adapters |
| `framework/src/resolver_sim/extensions/` | Extension manifests, capability registry, resolution, lockfiles, and versioned facades |
| `framework/src/resolver_sim/composition/` | Combination compiler, plans, execution, obligations, and comparability |
| `framework/src/resolver_sim/economics/` | Economics calculations and effect contracts |
| `framework/src/resolver_sim/evidence/` | Evidence records, chains, attestations, and registries |
| `framework/src/resolver_sim/assurance/` | Authority, admission, and verification boundaries |
| `framework/src/resolver_sim/pro_rata/` | PRF host integration for the portable allocator |
| `framework/src/resolver_sim/sim/`, `stochastic/`, `adversaries/` | Statistical and adversarial simulation |
| `framework/src/resolver_sim/db/`, `io/` | Imperative persistence and file/artifact shell |
| `framework/src/resolver_sim/cli/`, `commands/` | Registry-backed CLI and command handlers |
| `yield_runtime_src/` | Portable yield runtime |
| `pro-rata/` | Independent contract reference, frozen bundles, and EVM conformance material |
| `evaluation/` | Scenarios, suites, benchmarks, and conformance inputs |
| `evidence/` | Retained evidence and challenge material |
| `contracts/` | Solidity/EVM verification and admission boundary |
| `framework/packages/` | In-tree package boundaries and migration pointers |
| `protocols_src/` | Remaining protocol-integration support; not the Sew model |
| `tooling/`, `scripts/`, `bb.edn` | Development tooling, validation, packaging, and local services |

External protocol and extension source is not indexed here. Use the owning
repository and the immutable pin record.

## Test index

| Path | Role |
|---|---|
| `framework/test/` | PRF-owned unit and integration tests |
| `pro-rata/contract-tests/` | Independent allocation contract conformance suite |
| `evaluation/conformance/` | Conformance profiles, vectors, corpora, and release evidence |
| `framework/test/forensic_python/` | Python forensic and verification tests |
| External Sew package test roots | Sew state machine, invariants, lifecycle, and scenarios, selected through `:with-sew` |
| Sibling `prf-extensions` package test roots | Extension package and consumer tests |

## Stability guidance

Stable and experimental surfaces are tracked in
[`../STABILITY.md`](../STABILITY.md) and
[`../STABILITY_MANIFEST.edn`](../STABILITY_MANIFEST.edn). The stability
manifest is the executable source of truth; run `bb stability:check` rather
than relying on this narrative.

For extension compatibility, the authoritative surfaces are the versioned
facades:

- `resolver-sim.extensions.api.v1`
- `resolver-sim.extensions.api.pro-rata.v1`
- `resolver-sim.extensions.api.protocol.v1`
- `resolver-sim.protocols.protocol`

## Related documentation

- [`../SYSTEM_OVERVIEW.md`](../SYSTEM_OVERVIEW.md) — core/extension map
- [`../architecture/ARCHITECTURE.md`](../architecture/ARCHITECTURE.md) — layering and adapter contracts
- [`../architecture/SYSTEM_CONTEXT_AND_RUNTIME_TOPOLOGY.md`](../architecture/SYSTEM_CONTEXT_AND_RUNTIME_TOPOLOGY.md) — runtime surfaces
- [`../reference/build.md`](../reference/build.md) — build variants
- [`../reference/REGISTRIES.md`](../reference/REGISTRIES.md) — operational registries
- [`../testing/RUNNING_TESTS.md`](../testing/RUNNING_TESTS.md) — validation entry points
