# `bb check:defs` baseline failures (pre-existing)

Recorded while adding authority-transition work. Not caused by it, and
`scripts/checks/ns-defs.edn` is deliberately left to the extraction owner.

**Observation.** On a clean checkout of committed code (no working-copy edits),
`bb check:defs` reports 60 `MISSING` entries. A working copy with extraction
edits reports 56. None are in the `adjudication-transition`,
`adjudicator-independence`, `authority-transition`,
`signed-authority-transition` or reference namespaces.

**Cause.** The golden was last updated at `a590e24f`; the committed
sew-extraction commit `46fb48ed` removed or moved the definitions afterwards.
The golden is stale relative to committed code.

**Where.**

| Namespace | MISSING |
|---|---|
| `contract-model.replay` | 25 |
| `extensions.force-authorisation` | 15 |
| `composition.semantic` | 12 |
| `contract-model.replay.execution` | 5 |
| `benchmark.distributed.chunk-result` | 1 |
| `assurance.subject-decisions` | 1 |
| `assurance.held-admission` | 1 |

**Not done on purpose.** The golden was not regenerated. The new namespaces
`authority-transition`, `authority-transition-reference`,
`adjudicator-independence` and (new) `signed-authority-transition` are recorded
in the golden only for the first three (`2cae1b65`); `signed-authority-transition`
is not, and will show as unrecorded until the extraction owner regenerates.

**Related, outside this repository.** Against current PRF HEAD the Sew model
(`prf-sew-model-extensions` at `e4d6f2f5`) fails in `create-escrow` with
`held-custody mutation admission rejected before mutation`; see
`docs/architecture/AUTHORITY_TRANSITION_INTEGRATION.md`.
