# Self-explanatory notebook demonstrations

> **Archived — moved to `prf-notebooks`.** Notebook authoring guidance is owned by the [`prf-notebooks`](https://github.com/protocol-robustness/prf-notebooks) repository (`docs/notebooks/SELF_EXPLANATORY_DEMOS.md`), which holds the maintained copy. This PRF copy is a historical snapshot. Original location: `docs/notebooks/SELF_EXPLANATORY_DEMOS.md`. See [`archive/README.md`](../../README.md).

A notebook can explain a concrete use case without making that use case part of
the framework. This distinction is especially important for the `not admitted`
material: admission and verification are reusable framework capabilities, while
the domain record, its interpretation, and the response to rejection belong to
the adopter.

## Ownership boundary

| Concern | Owner |
| --- | --- |
| Constructing and verifying evidence commitments | Framework |
| Admission boundary, configured chain, and consecutive composition validation | Framework |
| Selecting a corpus, ledger shape, amount, mutation, and domain interpretation | Notebook/adopter |
| Authorization policy, reservations, consumption/finalization, accounting, cancellation/dispute handling, and pro-rata decisions | Notebook/adopter |
| Workflow-specific follow-up after rejection | Notebook/adopter |

The framework therefore exposes generic primitives rather than prescribing a
particular operational workflow.

This ownership boundary applies across PRF: adopters also provide successor
rules, admission criteria, economic equations, game-theoretic models, and the
scope of any high-assurance claim. See
`docs/architecture/ADOPTER_RESPONSIBILITIES.md`.

## Notebook-only amount example

`notebooks/demo_not_admitted.clj` is a user-supplied, notebook-only example. It
creates a small local application record, projects it into verifier-facing
evidence input, changes one submitted amount, and reruns the real verifier. The
failed integrity check demonstrates the narrow property: changing committed
evidence is detectable.

It does **not** define a canonical framework ledger, admission product, CLI
command, public product demonstration, or recovery procedure. An adopter chooses
what the amount means, which evidence is relevant, and what to do when their
policy rejects it.

Run notebook validation with:

```sh
bb test:notebooks
```

## Generic admission boundaries

`notebooks/not_admitted.clj` presents the higher-level framework boundaries:
scoped authority, an unconfigured-chain fail-closed gate, and consecutive
composition. It deliberately does not prescribe a reservation,
accounting, cancellation, dispute, or allocation workflow.

For the protocol-owned definitions required to make this an authoritative
admission path, see `docs/architecture/ADMISSION_INTEGRATION.md`.

The clean-room corpus material remains separately illustrated by
`notebooks/clean_room_not_admitted.clj`; corpus selection and its rationale are
also adopter concerns.

## Framework demo retained separately

`bb demo:reorder-chain` remains an executable framework demonstration of a
generic ordering property: the same evidence in a different committed order is
not equivalent. Its assertion suite is included in:

```sh
bb demo:test
```

That CLI demo is separate from the notebook-only amount example. Keeping the two
surfaces distinct prevents the example ledger from being mistaken for framework
policy.
