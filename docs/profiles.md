# Constrained Composition Profiles

**Status:** Canonical profile model for the current source tree. The former
Sew profile catalogue (`sew-protocol-model`, `sew-kernel`,
`sew-core-extension`, and related views) is archived at
[`archive/SEW_PROFILES.md`](archive/SEW_PROFILES.md). Sew source composition is
now owned by the external Sew packages.

## What a profile is

A profile is an authoritative declaration of a supported source composition.
It resolves to one generated, constrained source view. It is **not** an
additive `deps.edn` alias, a package release, or a deployment manifest.

Profiles answer:

> Which repository-owned source and material belongs to this named
> composition, and which protocol/runtime capabilities are intentionally
> absent?

External package selection is a separate concern handled by dependency
aliases and package manifests.

## Commands

```sh
bb profile:describe pro-rata
bb profile:view pro-rata-bounty
bb profile:check pro-rata
bb profile:check pro-rata-claimant-options
bb profile:diff pro-rata pro-rata-claimant-options
```

`profile:view` writes `.profile-view/<name>/`, which is generated and ignored.
It contains:

- file-level Clojure symlinks for the transitive `resolver-sim.*` dependency
  closure of component entry namespaces;
- explicitly declared non-Clojure material such as configuration, test
  vectors, fixtures, and (where selected) Rust crates;
- a generated `deps.edn` whose paths contain only the view's `src`,
  `protocols_src`, and `resources` roots;
- `PROFILE.edn`, recording the resolved profile, components, source closure,
  and runtime profile when selected;
- `runtime-options.edn`, when a runtime profile is selected.

The individual-file links preserve namespace paths without linking an ancestor
such as `framework/src/resolver_sim`, which would expose unselected features.
Edit a linked file normally: it updates the authoritative checkout.

## Source profiles versus runnable artifacts

The strict `framework` source profile is the architectural ownership boundary;
it is not the dependency closure of a runnable CLI distribution. Packaging is
intentionally separate:

| Artifact | Role |
|---|---|
| `target/prf.jar` | Non-runnable framework library built from the strict `framework` view. It has no `Main-Class` contract. |
| `target/prf-runnable.jar` | Runnable PRF CLI distribution with the CLI bootstrapper and packaged resources. |
| `prf-runner-sew-<version>-uber.jar` | Sew-enabled runnable distribution. Built and released by the Sew repository, not by this repository (`bb build:sew` was removed). |

Runnable artifacts may intentionally be supersets of a source ownership
profile. Source ownership remains authoritative; executable packaging must not
broaden the strict framework boundary merely to preserve a historical JAR
name. Framework-library loading and runnable-CLI execution are separate
acceptance claims.

Build entry points are documented in
[`reference/build.md`](reference/build.md):

```sh
clojure -T:build uberjar :variant prf
clojure -T:build uberjar :variant prf-runnable
bb build:sew
```

## Current profiles

| Profile | Status | Composition |
|---|---|---|
| `framework` | supported | Portable canonical/framework base only |
| `runner` | supported | Framework plus runnable application/runner assembly |
| `yield-runtime` | candidate | Framework plus portable yield state, accounting, modules, risk, and evidence runtime |
| `pro-rata` | supported | Framework plus portable pro-rata semantics |
| `pro-rata-bounty` | supported | Pro-rata plus semantic bounty |
| `pro-rata-claimant-options` | supported | Pro-rata plus runtime-only claimant execution controls |
| `pro-rata-full` | supported | Pro-rata, bounty, claimant runtime controls, and pro-rata verifier |

`runner` owns runnable/application assembly such as scenario execution, replay,
server/session integration, and CLI runners. It is intentionally not part of the
minimal `framework` profile.

`yield-runtime` owns the separate `yield_runtime_src` source root and declares
its framework and pro-rata dependencies explicitly.

Sew profiles are no longer defined in this repository. The external Sew
packages own their model/runner/economics compositions and are selected through
`:with-sew`, not through a PRF `profiles/sew-*.edn` descriptor.

## Runtime capabilities are not source components

`claimant-options` is an implemented runtime abstraction in
`resolver-sim.execution.context`, not a source/package component. Its profile
spells the existing runtime contract directly:

```clojure
{:execution/claimant-parallelism 4
 :execution/claimant-parallel-threshold 1
 :execution/quiescence-timeout-seconds 30}
```

These options affect claimant-local execution and are intentionally separate
from semantic claimant inputs. `pro-rata-claimant-options` therefore has the
same Clojure source closure as `pro-rata`; it changes runtime metadata, not
source visibility or semantic implementation composition.

`pro-rata-full` declares all three profile planes:

```text
semantic:  ideal-pro-rata + bounty
runtime:   claimant-options
assurance: pro-rata-verifier
```

Runtime-only features should be added under `:profile/runtime` rather than as
source components. The settings must use the existing
`resolver-sim.execution.context` vocabulary and concrete values, not
unresolved `:default` markers.

## Adding a component

Add a component to `profiles/components.edn` with its plane, direct component
requirements, entry namespaces, and any non-Clojure material paths. Then add a
small profile descriptor under `profiles/`. The generator follows Clojure
requires from those entry namespaces; it does not infer resources, fixtures,
Rust crates, scripts, or other material. Declare those explicitly.

The profile report describes repository-owned composition:

- `owned` means namespaces explicitly owned by selected components;
- `transitive` means namespaces/files reached through selected entry
  namespaces and declared material;
- protocol inclusion is represented by selected protocol components, not by
  the Solidity shadow-coverage option `:include-protocols?`;
- caller-supplied extensions or examples must be declared by a future explicit
  extension/material mechanism rather than being misreported as framework
  ownership.

`include-protocols?` belongs to Solidity shadow coverage and is outside
profile closure/view/report semantics.

For an editor/LSP profile workspace, open `.profile-view/<profile>/` and exclude
the checkout's broad `framework/src/` and `protocols_src/` roots from indexing
so the same source is not indexed twice through real and symlinked paths.

## Related documents

- [`SYSTEM_OVERVIEW.md`](SYSTEM_OVERVIEW.md) — core, extension, and external repository map
- [`architecture/EXTENSION_CORE_API_V1.md`](architecture/EXTENSION_CORE_API_V1.md) — versioned extension source boundary
- [`architecture/ADR-0005-framework-extension-packages.md`](architecture/ADR-0005-framework-extension-packages.md) — package/capability model
- [`research/EXTRACTED_REPOSITORIES.md`](research/EXTRACTED_REPOSITORIES.md) — ownership and immutable pins
- [`reference/build.md`](reference/build.md) — build variants and invocation
