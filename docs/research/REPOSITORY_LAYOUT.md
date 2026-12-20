# Repository map, layout and ownership

> **Path note (2026-12-20).** Paths in this document that are marked *pre-extraction path; not in this checkout* no longer exist here. Other paths may predate the repository split. Current layout: [`REPOSITORY_LAYOUT.md`](REPOSITORY_LAYOUT.md); current pins: [`EXTRACTED_REPOSITORIES.md`](EXTRACTED_REPOSITORIES.md); open gaps: [`DOCUMENTATION_GAP_REGISTER.md`](DOCUMENTATION_GAP_REGISTER.md).

This is the entry point for answering "where does this live?". It has two
parts: the **repository map** (which repository owns what) and the **in-tree
layout** (what each top-level directory of this checkout is for). Immutable
dependency pins are recorded in [`EXTRACTED_REPOSITORIES.md`](EXTRACTED_REPOSITORIES.md)
and [`PRO_RATA_REPOSITORY_OWNERSHIP.md`](PRO_RATA_REPOSITORY_OWNERSHIP.md);
this page does not duplicate revisions. Last reviewed: 2026-12-20.

## Repository map

All repositories are under the `protocol-robustness` GitHub organisation unless
stated. "Consumed as" says how this repository reaches the other one; a repo
marked **not consumed** has no pin in `deps.edn` or
`data/prf/external-repositories.json`.

| Repository | Owns | Consumed as | Status |
| --- | --- | --- | --- |
| **`protocol-robustness-framework`** (this repository) | Protocol-neutral kernel: deterministic replay, invariants and claims, canonical artifacts and authority, evidence and bundles, conformance, extension substrate and composition, yield runtime, PRF pro-rata integration, evaluation inputs. | n/a | Active integration repository. |
| [`prf-canonical`](https://github.com/protocol-robustness/prf-canonical) | Canonical value codec and domain-separated hashing (Clojure and Rust). | `deps.edn` `:deps` (`prf/canonical`). | Source-compatibility qualified; unpublished. |
| [`prf-pro-rata-allocation`](https://github.com/protocol-robustness/prf-pro-rata-allocation) | Portable allocation arithmetic, request/policy/result projections, frozen V1 allocation contract and fixtures. | `deps.edn` `:deps` (`prf/pro-rata-allocation`). | Source-qualified; release qualification partial. |
| [`prf-effect-transition-contract`](https://github.com/protocol-robustness/prf-effect-transition-contract) | Candidate owner of the canonical quantity-state, effect and transition contract split out of `pro-rata/portable-contract/`. | **Not consumed.** | Exploratory, unreviewed. |
| [`prf-coprocessor`](https://github.com/protocol-robustness/prf-coprocessor) | Rust allocation witness kernel, SP1 guests/hosts and proof tooling. | `data/prf/external-repositories.json`; `make setup-coprocessor`. | Extracted; release and SP1/Solidity proof qualification outstanding. |
| [`prf-extensions`](https://github.com/protocol-robustness/prf-extensions) | First-party extension packages (`force-authorisation`, `held-custody`, `repairability-report`), adapters, concept bundles. | `:with-concepts` pin (`concepts/`); packages through `:extension/*` aliases that use sibling-checkout paths, not immutable pins. | Incubating; not release-qualified. |
| [`prf-notebooks`](https://github.com/protocol-robustness/prf-notebooks) | Clerk notebook source, notebook authoring guides, notebook qualification records. | `:notebooks`, `:clerk`, `:build-clerk`, `:observability` aliases. | Presentation surface; not independent protocol evidence. |
| [`Sew-Protocol/prf-sew-model-extensions`](https://github.com/Sew-Protocol/prf-sew-model-extensions) | Sew model, runner, runtime, slashing/pro-rata economics, Sew qualification material (`qualification/`), and frozen copies of Sew docs removed from PRF (`migration/prf-docs/`). | `:with-sew` alias (five pinned packages). | Unpublished candidate packages. |
| [`prf-pro-rata-evm`](https://github.com/protocol-robustness/prf-pro-rata-evm) | Independent Solidity settlement implementation for pro-rata entitlement claims (deployment-scoped claim profile, unadopted). Owns its EVM verification tests; normative allocation semantics stay in `prf-pro-rata-allocation`. | **Not consumed** by a pin; does not import `prf-evm`. | Local implementation candidate; not released, deployed, or qualified. |
| [`prf-evm`](https://github.com/protocol-robustness/prf-evm) | Solidity genesis, governance-authorisation, configuration-transition, verifier-registry and proof-admission contracts, with Foundry conformance. | **Not consumed** by a pin; referenced by `docs/deployments/` and `docs/allocation-proofs/`. | Experimental / pre-production. |
| [`protocol-deployments`](https://github.com/protocol-robustness/protocol-deployments) | Deployment composition and governance/deployment configuration for PRF, Sew and shared infrastructure; consumes deployable packages from `prf-evm` and the Sew Solidity source repository; never compiles their source. | **Not consumed**; referenced by `docs/cli/` and `docs/deployments/`. | Independent; see `docs/architecture.md` *(pre-extraction path; not in this checkout)* in the `protocol-deployments` repository. |
| [`prf-site`](https://github.com/protocol-robustness/prf-site) | Public product/demo site. Holds published copies of some `examples/partial-fill/` evidence documents under `public/evidence/`. | **Not consumed.** | Standalone; edit PRF-owned Markdown here, not the site copies. |

The Sew Solidity contracts (`sew-protocol`) are a Sew-owned source repository
named by `protocol-deployments`; PRF does not depend on it directly.

### Where does X live?

| If you are looking for... | Go to |
| --- | --- |
| Deterministic replay, invariants, evidence, authority, conformance | this repository, `framework/src/` |
| Sew protocol model, runner, scenarios, Sew economics, Sew research and qualification | `prf-sew-model-extensions` (consume through `:with-sew`) |
| Force-authorisation, held-custody, repairability-report, concept bundles | `prf-extensions` |
| Notebooks and how to author them | `prf-notebooks` |
| Pro-rata allocation arithmetic and its frozen V1 contract | `prf-pro-rata-allocation` |
| PRF's pro-rata host integration, evidence, policy, EVM conformance inputs | this repository (`framework/src/resolver_sim/pro_rata/`, `pro-rata/`) |
| Canonical encodings, hashing, roots | `prf-canonical` |
| SP1 guests, Rust witness kernel, proof scripts | `prf-coprocessor` |
| Entitlement-table settlement contract (EVM candidate) | `prf-pro-rata-evm` |
| Solidity genesis, verifier-registry, proof-admission contracts | `prf-evm` |
| Deployment composition and per-environment configuration | `protocol-deployments` |
| Public website | `prf-site` |
| Historical docs for anything above that has moved | [`../archive/README.md`](../archive/README.md) |

### Documentation ownership

Each kind of document has one owner. A second copy in another repository is a
frozen snapshot and must say so in a banner. Before adding a document, check
this table and [`../archive/README.md`](../archive/README.md).

| Kind of document | Owner | Lives in this repository only when |
| --- | --- | --- |
| PRF framework architecture, invariants, replay, evidence, authority, conformance, operator guides | this repository | always |
| Extension API contract (`EXTENSION_CORE_API_V1.md`) | this repository | always; extensions cite it |
| Extension package status, package contracts, package-level specs | `prf-extensions` | never; PRF links to it |
| Held-custody and force-authorisation test environments and package specs | `prf-extensions` | never; archived copy only |
| Pro-rata allocation semantics, V1/V2 allocation contract, allocation fixtures | `prf-pro-rata-allocation` | the PRF integration and parity notes only |
| Canonical encoding and hash specs (`CANONICAL_HASH_SPEC_V1_*`) | `prf-canonical` | never; a duplicate copy is a known gap |
| Effect and transition contract | `prf-effect-transition-contract` (candidate) | the PRF bundle until the split is adopted |
| Sew model, runner, economics, qualification, and Sew research | `prf-sew-model-extensions` | archived PRF copies only |
| Notebook authoring guides and notebook qualification | `prf-notebooks` | the registry and host helpers only |
| Solidity contract documentation (genesis, verifier registry, proof admission) | `prf-evm` | PRF keeps only the concept-catalogue and verification-boundary notes in `contracts/` |
| Deployment composition, per-environment configuration, runbooks | `protocol-deployments` | PRF deployment notes that link it |
| Public website copy | `prf-site` | never; PRF evidence is republished there, not edited there |

### Relationship to `prf-evm`, `protocol-deployments` and `prf-site`

These three repositories are not pinned by `deps.edn`, so PRF documentation
refers to them by repository and revision, and never builds against them.

- **`prf-evm` to PRF.** `prf-evm` owns the Solidity sources. PRF's
  `docs/deployments/` and `docs/allocation-proofs/` describe the boundary and
  cite the contracts by repository name. PRF keeps no copy of the Solidity
  sources, only its conformance inputs under `pro-rata/evm-v2-conformance/`.
- **`protocol-deployments` to `prf-evm` and Sew.** `protocol-deployments`
  consumes deployable artifact packages from `prf-evm` and the Sew Solidity
  repository and never compiles them. PRF docs that describe deployment
  composition link to `protocol-deployments` rather than duplicating it.
- **`prf-site` to PRF.** `prf-site` republishes selected evidence documents
  from `examples/partial-fill/` under its `public/evidence/`. Those copies are
  published, not maintained. Edit the PRF source and re-publish; do not edit
  the site copy. Where the two have diverged, PRF is authoritative.

### Dependency direction

```text
prf-canonical  <-  prf-pro-rata-allocation  <-  PRF (this repository)  ->  prf-coprocessor (pinned, set up on demand)
                                                 ^  opt-in aliases
                                                 |-- prf-extensions        (:with-concepts, :extension/*)
                                                 |-- prf-sew-model-extensions (:with-sew)
                                                 `-- prf-notebooks         (:notebooks and related)
prf-evm  ->  protocol-deployments  (artifact packages; no PRF pin)
prf-pro-rata-evm  (standalone; owns EVM entitlement settlement; no PRF pin; does not import prf-evm)
prf-site                            (standalone; republishes selected PRF evidence)
```

PRF core must not depend on an extension, Sew, or notebook repository. The
default classpath is the framework only.

### Documentation that has moved

When a capability moves to another repository, its documentation moves with it
and PRF keeps at most a pointer. Superseded PRF copies live under
[`docs/archive/`](../archive/README.md), grouped by destination, with a banner
naming the owner. Do not use an archived document as evidence that a capability
still lives in this checkout.

Known layout gaps are listed in
[`../archive/README.md`](../archive/README.md#known-gaps).

## In-tree layout

## Main areas

| Path | Purpose |
| --- | --- |
| `framework/src/` | PRF framework, execution, evidence, research, and application integration. |
| `framework/packages/` | First-party package boundaries and package metadata. |
| `framework/resources/` and `framework/schemas/` | Canonical runtime resources and schema definitions. |
| `framework/test/` | Framework regression tests and fixtures. |
| `evaluation/scenarios/`, `evaluation/suites/`, and `evaluation/benchmarks/` | Inputs and workloads used to evaluate behavior. |
| `evaluation/conformance/` | Conformance profiles, vectors, corpora, and release evidence. |
| `evidence/` | Retained evidence and supporting material. |
| `protocols_src/` | Remaining protocol-integration support code and tests. The Sew model is external. |
| `yield_runtime_src/` | Portable yield runtime (registered protocol `yield-v1`). |
| `contracts/` | Solidity/EVM verification and concept-catalogue boundary in this repository; the Solidity packages themselves are in `prf-evm`. |
| `profiles/` and `schemas/` | Source-composition profiles and the top-level manifest/requirement schemas. |
| `tooling/` and `python/` | Development tooling, workspace overlays, and the Python simulation API. |
| `docs/archive/` | Superseded documents grouped by destination repository; historical only. |
| `data/prf/external-repositories.json` and `scripts/setup-prf-coprocessor.sh` | Pin and explicitly prepare the extracted Rust/SP1 proving repository. |
| `examples/` and `docs/` | Demonstrations, architecture, and operator guidance. |
| `etc/deployments/` | Deployment-specific configuration and retained release records. |
| `scripts/`, `bin/`, and `bb.edn` | Build, validation, CLI, and maintenance entry points. |

## Pro-rata package directories

Four related trees now share one parent and consistent `kebab-case` names:

| Path | Current role |
| --- | --- |
| `pro-rata/contract-source/` and `pro-rata/contract-tests/` | Independent Clojure reference implementation and its conformance suite. |
| `pro-rata/portable-contract/` | Historical mixed allocation/effect-transition contract bundle with a manifest-bound release root. |
| `pro-rata/evm-v2-conformance/` | EVM V2 conformance inputs and rejection vectors for the PRF/EVM assurance boundary. |

These paths are grouped for navigation; the contents still serve distinct
contracts and evidence roles. Keep the portable bundle's canonical bytes and
release root stable, and keep the linkage-only `framework/packages/pro-rata-allocation/`
directory separate from these four trees.

## Test keys and extensions

`framework/test/fixtures/signing-keys/` contains active test and local-demo signing
fixtures. The researcher key pair is read by protocol and benchmark tests and
by the ratification demo generator. The release-signing pair and policy files
are retained unchanged; no in-repository code refers to those specific files.
They should be removed only after their external/manual use has been ruled out.

More code should move into a separately packaged extension only when a
capability has a stable public boundary, clear source ownership, and a consumer
that can use it without reaching back into PRF internals. Splitting merely to
reduce root directory count would add package and compatibility work without
improving the boundary.

### Extension package boundary today

Force Authorisation, Held Custody, and Repairability Report are maintained as
packages in the sibling `prf-extensions` checkout under `packages/`. This
repository includes their source and test roots in opt-in development aliases;
package-specific qualification runs from each package directory. Their release
status and dependency qualification are recorded in each package manifest and
README.

**Preparing the sibling checkout.** The `:extension/*` aliases in `deps.edn`
(`:paths/held-custody`, `:paths/force-authorisation`, and their `-rt`
variants) resolve `../../prf-extensions/packages/...` relative to the PRF
checkout root. That is, `prf-extensions` must be cloned at the path two levels
above this checkout. Example for a checkout at `~/Code/protocol-robustness-framework`:
clone `prf-extensions` to `~/Code/prf-extensions`. These aliases use the working
tree of that clone, not an immutable pin. Record the `prf-extensions` revision
used for any evidence, because the alias does not record it. The `:with-concepts`
alias is different: it pins `prf-extensions` at a git revision and does not need
the sibling checkout.

Their supported core source boundaries are the general
`resolver-sim.extensions.api.v1` and portable pro-rata
`resolver-sim.extensions.api.pro-rata.v1` facades. Their exported functions
and compatibility rules are recorded in
[`EXTENSION_CORE_API_V1.md`](../architecture/EXTENSION_CORE_API_V1.md).
The recommended first extraction slice and its release gates are recorded in
[`PRF_CORE_EXTRACTION_READINESS.md`](PRF_CORE_EXTRACTION_READINESS.md).

The intended dependency direction is:

```text
extension package → explicitly supported PRF core contracts
protocol adapter  → extension/core contracts and protocol implementation
PRF core          ↛ extension package or protocol implementation
```

Extension source may use its own namespaces and the explicitly allowed core
contract namespaces. It must not import `protocols_src/` or a protocol adapter
unless the package is specifically the adapter. Avoid treating broad internal
namespaces such as `resolver-sim.assurance.*` as a stable package API without
an explicit API/compatibility policy. Runtime test paths should be opt-in,
separate from a package's production source paths.

The current production source imports PRF through this supported namespace:

| Package | Direct PRF namespace imports |
|---|---|
| `force-authorisation` | `resolver-sim.extensions.api.v1` |
| `held-custody` | `resolver-sim.extensions.api.v1` |
| `sew-pro-rata-economics` | `resolver-sim.extensions.api.pro-rata.v1` |

The versioned facades delegate to PRF assurance, configuration, artifact,
hash, sensitivity, registry, evidence, execution, and pro-rata implementations.
Those are implementation dependencies behind the facades, not additional
package-facing API imports.
The complete source closure and a clean-room qualification are recorded in
[`framework/packages/prf-extension-api-v1/DEPENDENCIES.edn`](../../framework/packages/prf-extension-api-v1/DEPENDENCIES.edn).
The facade and its compatibility rules are the API contract; the packages
still do not consume a separately published core artifact. Replacing
`:local/root` requires publishing and pinning the core artifact, then repeating
the package tests against that coordinate.

Qualification should run each package from its own `deps.edn`, with only its
runtime source path by default and tests selected through a test alias. Record
the exact local PRF revision used. This is a useful monorepo boundary check;
an independent-consumer claim additionally requires replacing the local root
with a released/pinned PRF artifact and building without repository-only paths.
