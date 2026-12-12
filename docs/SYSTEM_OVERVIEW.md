# PRF system overview

The Protocol Robustness Framework (PRF) is a toolkit for defining, executing,
and independently examining protocol behavior. It provides reusable execution,
evidence, evaluation, and verification mechanisms. Each application remains
responsible for its own protocol semantics, policies, and assurance claims.

## What PRF provides

- Deterministic scenario execution and reproducible run artifacts.
- Invariant and claim evaluation over declared protocol behavior.
- Canonical, content-addressed evidence and portable verification inputs.
- Research and benchmark workflows for bounded adversarial questions.
- Framework interfaces that let application-owned models supply protocol
  behavior without making that behavior universal PRF policy.

These mechanisms support evidence; they do not by themselves prove that a
protocol is secure, fair, incentive-compatible, or production-ready. A claim
must name its scope, assumptions, executable evidence, and verification status.

## A typical assurance path

```text
application semantics + scenario or request
                 │
                 ▼
        deterministic execution
                 │
                 ├── run artifacts and evidence
                 ├── invariant and claim evaluation
                 └── reproducible benchmark output
                            │
                            ▼
             independent reconstruction
             or profile-specific verification
```

Not every application or run uses every stage. Reports should state which
stages ran and which remain proposed, implemented, exercised, or independently
qualified.

## Repository boundaries

This repository owns the reusable PRF framework and its core developer
tooling. Protocol applications and extracted capabilities are maintained in
their owning repositories; the repository map and pinned source revisions are
recorded in [Extracted repository ownership](research/EXTRACTED_REPOSITORIES.md).
Application-specific policies must not be presented as generic PRF guarantees.

## Getting started

Use the [quick start](quickstart/README.md) to install the required tools, run
the framework validation gate, and locate the CLI and test references. The
[documentation index](README.md) links to architecture, testing, evidence, and
reference material.
