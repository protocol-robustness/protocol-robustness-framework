# Start here

This page is the shortest accurate description of the Protocol Robustness
Framework (PRF) and where to read next. It makes claims only as strong as the
linked documents support. Where a capability is partial, experimental or not
yet released, this page says so.

## What PRF is

PRF is a protocol-agnostic kernel for checking that a protocol behaves
correctly. It provides deterministic execution and replay, invariant and claim
evaluation, content-addressed artifacts, authority-bound state transitions, and
evidence that an independent party can re-check.

PRF is **not** a complete protocol policy or assurance case. A protocol author
must supply its state, admission, economic, authority and operational
definitions. See [ADOPTER_RESPONSIBILITIES](architecture/ADOPTER_RESPONSIBILITIES.md).

## What PRF is not

- Not a deployed system or a production service.
- Not a finished protocol. Protocol models and integrations live in their own
  repositories (see below).
- Not an independent proof of safety. A passing scenario or benchmark shows
  only its declared workload and claims.

## Core ideas

| Term | Meaning | Read |
| --- | --- | --- |
| Deterministic replay | The same inputs always produce the same execution and the same hashes. | [ARCHITECTURE](architecture/ARCHITECTURE.md) |
| Invariant and claim | A checkable property of a run, and a stated result about it. | [CLAIM_TEMPLATE](assurance/CLAIM_TEMPLATE.md) |
| Canonical artifact | A content-addressed record whose identity is its hash. | [canonical-artifacts](architecture/canonical-artifacts/README.md) |
| Evidence | Retained records that let a third party re-derive a result. | [RESEARCHER_EVIDENCE_PACK](evidence/RESEARCHER_EVIDENCE_PACK.md) |
| Extension | An optional package that adds a capability through a versioned API. | [EXTENSION_CORE_API_V1](architecture/EXTENSION_CORE_API_V1.md) |
| Adapter | The contract a protocol implements to plug into the kernel. | [ADAPTER_AUTHORING_GUIDE](architecture/ADAPTER_AUTHORING_GUIDE.md) |

Full definitions are in [GLOSSARY](conceptual/GLOSSARY.md).

## Where the code lives

PRF is spread across several repositories. Ownership and pinned revisions are
in the [repository map](research/REPOSITORY_LAYOUT.md). In short:

- **This repository:** the kernel (`framework/src/`), its tests, evaluation
  inputs, and the documentation.
- **`prf-extensions`:** optional extension packages.
- **`prf-pro-rata-allocation`, `prf-canonical`:** the allocation arithmetic and
  the canonical encoding that the kernel depends on.
- **`prf-notebooks`:** interactive notebooks.
- **`prf-evm`, `prf-pro-rata-evm`, `protocol-deployments`:** Solidity contracts,
  EVM settlement and deployment composition. Not pinned by this repository.
- **Sew repositories:** the Sew protocol model and its qualification material.

## Status: what is real and what is not yet

Capability status is recorded in
[CAPABILITY_STATUS](overview/CAPABILITY_STATUS.md). Treat these as unproven
until that page and the linked evidence say otherwise:

- Packages under `prf-extensions` are **incubating and not release-qualified**
  (see the [repository map](research/REPOSITORY_LAYOUT.md)).
- `prf-evm` and `prf-pro-rata-evm` are **experimental** or **local candidates**.
- The Sew model is an **implemented protocol model** with partial EVM parity.

## Reading paths by role

| If you are... | Read first | Then |
| --- | --- | --- |
| A reviewer checking a claim | [RESEARCHER_EVIDENCE_PACK](evidence/RESEARCHER_EVIDENCE_PACK.md) | [CLAIM_TEMPLATE](assurance/CLAIM_TEMPLATE.md), [security-model](security-model.md) |
| Integrating a protocol | [ADOPTER_RESPONSIBILITIES](architecture/ADOPTER_RESPONSIBILITIES.md) | [ADAPTER_AUTHORING_GUIDE](architecture/ADAPTER_AUTHORING_GUIDE.md), [ARCHITECTURE](architecture/ARCHITECTURE.md) |
| Writing an extension | [EXTENSION_CORE_API_V1](architecture/EXTENSION_CORE_API_V1.md) | [ADR-0005](architecture/ADR-0005-framework-extension-packages.md), [REPOSITORY_LAYOUT](research/REPOSITORY_LAYOUT.md) |
| Running the code | [quickstart](quickstart/README.md) | [RUNNING_TESTS](testing/RUNNING_TESTS.md), [usage](reference/usage.md) |
| Studying scenarios | [scenarios](scenarios.md) | [CAPABILITY_STATUS](overview/CAPABILITY_STATUS.md) |
| Tracking stability | [STABILITY](STABILITY.md) | [SYSTEM_OVERVIEW](SYSTEM_OVERVIEW.md) |

For the full index, see [docs/README](README.md). Documents under `docs/archive/`
are historical and must not be used as current specification.

## Before you rely on anything here

- Check the status line at the top of the document you are reading.
- Check whether a cited path still exists. Many older documents predate the
  repository split; see the path note at the top of each.
- Pinned revisions are recorded in
  [EXTRACTED_REPOSITORIES](research/EXTRACTED_REPOSITORIES.md), not repeated
  in prose.
