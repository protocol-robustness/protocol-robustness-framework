# System Overview

**Status:** Canonical entry point for understanding what PRF is, what lives in
this repository, and how functionality is extended or consumed from elsewhere.
Last reviewed: 2026-12-15.

## One-sentence model

PRF is an extensible assurance kernel: this repository owns deterministic
execution, evidence, authority, and verification contracts, while protocols,
economic mechanisms, and optional capabilities are increasingly supplied as
separately owned extensions pinned by immutable source revisions.

Extraction does not mean removal of a capability. It means the capability now
has a narrower, explicit boundary. A caller must opt into that boundary
through a dependency alias, profile, or package manifest rather than assuming
that all source is present in this checkout.

## The repository in one picture

```text
                         immutable, pinned source dependencies
  ┌──────────────────────┬───────────────────────┬─────────────────────────┐
  │ prf-canonical        │ prf-pro-rata-allocation│ prf-notebooks           │
  │ prf-coprocessor      │ Sew-Protocol/          │ prf-extensions          │
  │ (external repos)     │   prf-sew-model-       │ (first-party packages   │
  │                      │   extensions           │  and concept bundles)   │
  └──────────┬───────────┴───────────┬───────────┴────────────┬────────────┘
             │                       │                        │
             ▼                       ▼                        ▼
┌────────────────────────────────────────────────────────────────────────────┐
│ protocol-robustness-framework — this repository                            │
│                                                                            │
│  framework/src         core Clojure implementation                         │
│    execution, replay, invariants, canonical artifacts, evidence,           │
│    authority, finalization, risk, conformance, verification                │
│    extension manifests, capability registry, frozen resolution             │
│    composition compiler and comparability                                  │
│    protocols.protocol + protocols.registry (adapter/capability contracts)  │
│    extensions.api.v1 + extensions.api.pro-rata.v1                          │
│    extensions.api.protocol.v1                                              │
│                                                                            │
│  yield_runtime_src     portable yield runtime                              │
│  pro-rata/             independent contract reference, frozen bundles,     │
│                        EVM conformance material                            │
│  evaluation/           scenarios, suites, benchmarks, conformance inputs   │
│  evidence/             retained evidence and challenge material            │
│  contracts/            Solidity/EVM verification and admission boundary    │
│  framework/packages/   in-tree package boundaries and migration pointers   │
│  tooling/ scripts/ bb.edn   validation, packaging, local services          │
└───────────────────────────────┬────────────────────────────────────────────┘
                                │
          opt-in aliases, profiles, and package manifests select extensions
                                │
        ┌───────────────────────┼───────────────────────────┐
        ▼                       ▼                           ▼
  prf-extensions          Sew protocol packages      independently owned
  force-authorisation     model / runner / runtime    protocols, adapters,
  held-custody            pro-rata slashing           verifiers, benchmark
  repairability-report    economics                   packs, reports
  concept bundles         selected by :with-sew
  selected by :extension/* aliases
```

The default classpath is intentionally the framework. It is not a complete
protocol distribution. Optional dependencies must be selected explicitly.

## What core owns

Core owns the protocol-neutral machinery needed to make execution and its
results independently checkable:

- deterministic replay and execution scheduling;
- invariant, claim, property, and strategic evaluation;
- canonical content-addressed artifacts and semantic identity;
- authority binding, transition authorization, and fenced finalization;
- evidence chains, bundles, provenance, and independent reconstruction;
- cross-implementation conformance and proof/verifier boundaries;
- extension package identity, capability resolution, and composition;
- protocol adapter and optional-capability contracts.

Core does not own a complete protocol policy, a protocol's economic semantics,
or an assurance case. Adopters supply those. See
[`architecture/ADOPTER_RESPONSIBILITIES.md`](architecture/ADOPTER_RESPONSIBILITIES.md).

## Extensibility is the architecture

There are several extension surfaces. They are related but deliberately not
interchangeable: a protocol adapter, an executable package, a declarative
concept bundle, and a source-composition profile solve different problems.

### 1. Protocol adapters and optional protocol capabilities

The primary protocol extension contract is
`resolver-sim.protocols.protocol`. A protocol supplies world construction,
action dispatch, invariant checks, projections, and optional capabilities such
as an economic model or analysis module. Protocol registration and capability
lookup live in `resolver-sim.protocols.registry`.

Protocol packages should use the narrow versioned facade
`resolver-sim.extensions.api.protocol.v1` to register and resolve optional
capabilities:

```clojure
(require '[resolver-sim.extensions.api.protocol.v1 :as protocol-ext])

(protocol-ext/register-capability-provider! protocol-id group bootstrap-fn)
(protocol-ext/register-capability! protocol-id capability-id value)
(protocol-ext/get-capability protocol-id capability-id)
```

This keeps the protocol registry profile-aware and avoids loading unrelated
evidence, authorization, or allocation implementation namespaces. The
registered protocol IDs in core are `yield-v1` and `dummy`; Sew registers
`sew-v1` through its optional bootstrap.

### 2. Versioned source APIs for extension packages

Executable extension source must depend on a versioned facade rather than on
arbitrary internal namespaces:

| Facade | Intended consumers | Scope |
|---|---|---|
| `resolver-sim.extensions.api.v1` | General packages such as force-authorisation and held-custody | Scoped authorization, artifact envelopes, hashing, configuration-head and sensitivity helpers |
| `resolver-sim.extensions.api.pro-rata.v1` | Portable pro-rata allocation and evidence/evaluation adapters | `allocate`, mechanism evidence, evidence references, projection artifacts, projection evaluation |
| `resolver-sim.extensions.api.protocol.v1` | Protocol packages and runner extensions | Protocol capability registration and lookup |
| `resolver-sim.protocols.protocol` | Protocol adapters | The common adapter interfaces and protocol-neutral contracts |

Compatibility is part of the contract: additive behavior-preserving changes
may stay in v1; changes to argument order, result shape, hashing, validation
policy, or failure behavior require a new versioned namespace. Extension
source must not bypass the facade by importing implementation namespaces.

The in-tree source boundary is documented in
[`architecture/EXTENSION_CORE_API_V1.md`](architecture/EXTENSION_CORE_API_V1.md)
and `framework/packages/prf-extension-api-v1/`. Its manifest records an
isolated source-closure qualification. This is a source qualification record,
**not** a published `prf-core` Maven/Clojars artifact. Re-run the qualification
against the exact consumer pins before relying on it in a new checkout; local
sibling extension sources may be ahead of or behind this core revision.
Consumers must use an explicit local or pinned source dependency and must not
claim an immutable artifact release that does not exist.

### 3. Extension packages, capabilities, and frozen resolution

The generic extension substrate lives in `resolver-sim.extensions.*`:

- `manifest` validates package and capability descriptors;
- `registry` tracks discovered packages and capabilities before resolution;
- `resolution` produces the frozen transitive dependency/resolution record;
- `lockfile` records reproducible dependency selection;
- `execution` and `envelope` define invocation and result boundaries;
- `core` declares the virtual `:prf/core-economics` package so built-in
  economics capabilities have the same shape as external ones.

A capability is identified by **kind + namespaced ID**, not by a bare method
keyword. Descriptors commit entrypoints, schemas, composition contracts, and
dependencies. Resolution fails closed on missing dependencies, cycles,
ambiguous providers, incompatible contracts, and unsealed dependencies in a
sealed run.

Built-in economics methods (`:prf/rate-of-gross`, `:prf/resolved-amount`,
`:prf/weighted`, `:prf/weighted-deduction`) are registered as capabilities of
the virtual core package. This lets evidence identify the implementation that
ran without treating built-ins and external extensions as different evidence
species.

See
[`architecture/ADR-0005-framework-extension-packages.md`](architecture/ADR-0005-framework-extension-packages.md)
for the full contract, including the distinction between declared,
implemented, tested, qualified, deployed, and authorized states.

### 4. Typed composition and comparability

`resolver-sim.composition.*` adds a second, narrower extension surface for
composing capabilities safely:

```text
capability descriptors
  -> requested combination
  -> deterministic compilation
  -> content-addressed compiled plan
  -> execution against the plan
  -> execution evidence
  -> comparability evaluation
```

A combination is only a request. Execution consumes a compiled plan. The v1
compiler accepts strict sequential pipelines and rejects unresolved
capabilities, contract mismatches, undeclared dependencies, cycles, illegal
terminal placement, effect conflicts, and unsupported adapters. Composition
contracts and plans are content-addressed, so a changed descriptor invalidates
the old plan.

Composition does not imply comparability, and comparability does not imply
substitutability. Comparability is derived from committed contracts and plans;
it is not a self-asserted property of an extension.

### 5. Declarative concept bundles

Concept bundles are versioned, declarative vocabulary and mapping assets. They
are not executable extension packages and do not alter protocol behavior by
being loaded.

The canonical first-party bundles are maintained in `prf-extensions/concepts`.
PRF resolves them through the `:with-concepts` alias at an immutable revision:

```sh
clojure -M:with-concepts ...
bb concepts:validate
bb concepts:solidity:check
```

Bundle resolution is explicit and deterministic. Bundle identity and roots
are recorded, collisions are rejected, and historical evidence retains the
meaning of the bundle root under which it was produced. A newer bundle must
not silently reinterpret old evidence.

The repository split and qualification rules are specified in
[`extensions/extension-repo-separation.md`](extensions/extension-repo-separation.md)
(ADR-0006). The migration status is recorded in
[`research/PRF_EXTENSIONS_REPOSITORY_PLAN.md`](research/PRF_EXTENSIONS_REPOSITORY_PLAN.md).

### 6. Source-composition profiles

Profiles select a constrained source view. They are not deployable artifacts
and are not a substitute for package dependency management.

| Profile | Composition |
|---|---|
| `framework` | Portable canonical/framework base only |
| `runner` | Framework plus runnable application/runner assembly |
| `yield-runtime` | Framework plus the portable yield runtime (candidate) |
| `pro-rata` | Framework plus portable pro-rata semantics |
| `pro-rata-bounty` | Pro-rata plus the semantic bounty extension |
| `pro-rata-claimant-options` | Pro-rata plus concrete claimant runtime options |
| `pro-rata-full` | Pro-rata, bounty, claimant runtime options, and verifier |

Use `bb profile:describe <name>`, `bb profile:check <name>`, and
`bb profile:diff <left> <right>`. The generated `.profile-view/` directory is
ignored. Profile ownership and component declarations live in
`profiles/components.edn`; the detailed model is in
[`profiles.md`](profiles.md).

Sew profiles are no longer defined in this repository. Sew source composition
is owned by the external Sew packages selected through `:with-sew`.

## What moved out, and where it lives now

| Capability | Current home | How PRF consumes it | Qualification boundary |
|---|---|---|---|
| Canonical codecs and generic hashing | `prf-canonical` | `prf/canonical` at `5e2b520feca812b049ba397b7b3681963c66a48c` | Source-compatibility qualified; not a claim about all downstream packages |
| Portable pro-rata allocator | `prf-pro-rata-allocation` | `prf/pro-rata-allocation` at `cf38de1ea4ef03654ee3de8bead56c32ef078b10` | Source pin; release and proof qualification remain partial |
| Sew protocol model, runner, runtime, economics | `Sew-Protocol/prf-sew-model-extensions` and related Sew repositories | Opt-in `:with-sew`; `bb build:sew` | Separate repository ownership; source pins only |
| Force-authorisation | `prf-extensions/packages/force-authorisation` | Local development aliases `:extension/force-authorisation` and `-rt`; package manifests | Incubating source extraction; not independently released or authority-qualified |
| Held-custody | `prf-extensions/packages/held-custody` | Local development aliases `:extension/held-custody` and `-rt`; package manifests | Incubating source extraction; not qualified for live custody |
| Repairability report | `prf-extensions/packages/repairability-report` | Host extension registry opt-in | Experimental, read-only, unverified-input report candidate |
| Concept bundles | `prf-extensions/concepts` | `:with-concepts` at `0078ab6c8e4b07d281629ce78a20a76fa8624bd4` | Declarative bundles; not executable authority |
| Rust witness kernel and SP1 proof scripts | `prf-coprocessor` | `data/prf/external-repositories.json` and `make setup-coprocessor` | Extracted, unqualified; release and proof qualification not established |
| Clerk notebooks | `prf-notebooks` | `:notebooks`, `:clerk`, `:build-clerk`, `:observability` | Presentation surface, not protocol evidence by itself |
| Effect-transition candidate | `prf-effect-transition-contract` | No active PRF dependency | Exploratory remote; unreviewed and release-unqualified |

The immutable ownership and pin record is
[`research/EXTRACTED_REPOSITORIES.md`](research/EXTRACTED_REPOSITORIES.md).
Treat it, `deps.edn`, and `data/prf/external-repositories.json` as authoritative
over prose when checking a revision.

## What remains in-tree as a package boundary

Not every package boundary has become an external repository. The following
remain in `framework/packages/` as explicit in-tree candidates or migration
pointers:

| Path | Role | Status |
|---|---|---|
| `accounting-reductions/` | Closed V1 integer sum-by-category reduction package | In-tree source package; isolated qualification, not published |
| `capital-lifecycle/` | Integration copy of the capital-lifecycle transition kernel (Clojure, Rust, shared vectors) | In-tree integration copy; no PRF runtime consumes it as a package |
| `prf-extension-api-v1/` | Dependency manifest and source-closure qualification for the versioned facades | In-tree source candidate; no published core artifact |
| `prf-incentives/` | Public API and dependency manifest for incentive evaluation | In-tree source candidate; not independently buildable or released |
| `prf-research-contracts/` | Public API and dependency manifest for research contracts | In-tree source candidate; not independently buildable or released |
| `pro-rata-allocation/` | Migration pointer to the external allocator | No duplicate implementation |

A directory becoming a package boundary is not itself a release claim. The
package README and manifest define its status.

## Working with extensions

```sh
# Framework-only confidence (default classpath)
bb test:quick
bb backstop:fast

# Select external concept bundles
clojure -M:with-concepts ...
bb concepts:validate

# Select the external Sew protocol implementation and tests
clojure -M:with-sew ...
bb build:sew

# Develop against the sibling first-party extension checkout.
# Qualification uses a clean archive of its committed HEAD by default;
# set PRF_EXTENSIONS_REF to select another committed revision.
clojure -M:extension/held-custody ...
clojure -M:extension/force-authorisation ...
bash scripts/test_extension_packages.sh

# Inspect or validate a source-composition profile
bb profile:describe framework
bb profile:check pro-rata

# Exercise the extracted notebooks
clojure -M:notebooks ...
```

The `:extension/*` aliases use the sibling `../../prf-extensions` working tree
for interactive development. The qualification script instead archives that
repository's committed `HEAD` by default, so uncommitted sibling work cannot
silently change the test input. Set `PRF_EXTENSIONS_REF` to select another
committed revision or `PRF_EXTENSIONS_ROOT` to select another clone. They are
development conveniences, not evidence of an independent consumer.
Independent qualification must resolve immutable package dependencies without
repository-local paths.

Sew tests are owned by the Sew repositories. The root `bb test`/`bb backstop`
path is PRF-owned validation and does not replace the Sew suite.

## Claim discipline

For any extracted component, keep these statements separate:

1. **Source exists** — the code is in an owning repository.
2. **Source is pinned** — a consumer resolves an exact immutable revision.
3. **Package is implemented** — the declared executable behavior exists.
4. **Package is tested** — its own suite passed in the declared environment.
5. **Package is qualified** — the required independent consumer, dependency,
   composition, and evidence gates passed for the exact artifact.
6. **Package is deployed or authorized** — a specific environment and authority
   grant are evidenced.

A Git SHA is source identity, not a release artifact. A green local test is not
independent qualification. A successful simulation is not live authority over
custody or settlement. The overview intentionally reports the weakest accurate
status rather than a headline "done".

## Where to go next

| Question | Document |
|---|---|
| How do I run the project? | [`quickstart/README.md`](quickstart/README.md) |
| What are the adapter/framework boundaries? | [`architecture/framework-boundaries.md`](architecture/framework-boundaries.md), [`architecture/ADOPTER_RESPONSIBILITIES.md`](architecture/ADOPTER_RESPONSIBILITIES.md) |
| What is the deeper technical architecture? | [`architecture/ARCHITECTURE.md`](architecture/ARCHITECTURE.md), [`architecture/SYSTEM_CONTEXT_AND_RUNTIME_TOPOLOGY.md`](architecture/SYSTEM_CONTEXT_AND_RUNTIME_TOPOLOGY.md) |
| How do I write a protocol adapter? | [`architecture/ADAPTER_AUTHORING_GUIDE.md`](architecture/ADAPTER_AUTHORING_GUIDE.md) |
| What is the extension API and compatibility policy? | [`architecture/EXTENSION_CORE_API_V1.md`](architecture/EXTENSION_CORE_API_V1.md) |
| What is the extension package and capability model? | [`architecture/ADR-0005-framework-extension-packages.md`](architecture/ADR-0005-framework-extension-packages.md) |
| Why one shared extension repository with independent packages? | [`extensions/extension-repo-separation.md`](extensions/extension-repo-separation.md) |
| Which repositories own which source? | [`research/EXTRACTED_REPOSITORIES.md`](research/EXTRACTED_REPOSITORIES.md), [`research/REPOSITORY_LAYOUT.md`](research/REPOSITORY_LAYOUT.md) |
| What is the extraction readiness and migration plan? | [`research/PRF_CORE_EXTRACTION_READINESS.md`](research/PRF_CORE_EXTRACTION_READINESS.md), [`research/PRF_EXTENSIONS_REPOSITORY_PLAN.md`](research/PRF_EXTENSIONS_REPOSITORY_PLAN.md) |
| What is the current profile model? | [`profiles.md`](profiles.md) |
| How are scenarios and evaluation inputs organized? | [`scenarios.md`](scenarios.md), `evaluation/` |
| How do I validate a change? | [`testing/RUNNING_TESTS.md`](testing/RUNNING_TESTS.md), `bb validate`, `bb backstop` |
