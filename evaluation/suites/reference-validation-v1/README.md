# Reference Validation Suite v1

> **Path note (2026-12-20).** Paths in this document that are marked *pre-extraction path; not in this checkout* no longer exist here. Other paths may predate the repository split. Current layout: [`../../../docs/research/REPOSITORY_LAYOUT.md`](../../../docs/research/REPOSITORY_LAYOUT.md); current pins: [`../../../docs/research/EXTRACTED_REPOSITORIES.md`](../../../docs/research/EXTRACTED_REPOSITORIES.md); open gaps: [`../../../docs/research/DOCUMENTATION_GAP_REGISTER.md`](../../../docs/research/DOCUMENTATION_GAP_REGISTER.md).

Reference Validation Suite v1 is currently a **deterministic public evidence harness**.

## Status

Public candidate, **v1.3 simulator-backed**.

## Evidence classification

- All 8 scenarios are simulator-backed (replay + trace export + evidence invariant verification)
- Evidence invariant IDs map to simulator canonical IDs in `framework/src/resolver_sim/sim/reference_validation_evidence.clj` *(pre-extraction path; not in this checkout)*
- Claim-to-invariant mapping: see `manifest.edn`

Rows are produced only by `resolver-sim.sim.reference-validation` (see `manifest.edn`).

## Commands

```bash
make reference-validation-v1          # write actual/
make verify-reference-validation-v1   # compare actual/ vs expected/
clojure -M:reference-validation --refresh-expected   # refresh pinned hashes after intentional output changes
./scripts/test.sh reference-validation
```

