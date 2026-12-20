# Reproducibility Notes

> **Path note (2026-12-20).** Paths in this document that are marked *pre-extraction path; not in this checkout* no longer exist here. Other paths may predate the repository split. Current layout: [`../../../../docs/research/REPOSITORY_LAYOUT.md`](../../../../docs/research/REPOSITORY_LAYOUT.md); current pins: [`../../../../docs/research/EXTRACTED_REPOSITORIES.md`](../../../../docs/research/EXTRACTED_REPOSITORIES.md); open gaps: [`../../../../docs/research/DOCUMENTATION_GAP_REGISTER.md`](../../../../docs/research/DOCUMENTATION_GAP_REGISTER.md).

- Inputs are pinned via `SUITE.yaml`, `VERSION`, `LOCKFILE.md`, and `configs/*.edn`.
- `scripts/run.sh` *(pre-extraction path; not in this checkout)* emits canonical compact JSON without wall-clock fields.
- Expected outputs are committed under `expected/` with SHA-256 files.
- `scripts/verify.sh` *(pre-extraction path; not in this checkout)* checks presence, byte-equality, and hash equality.
- Runtime assumptions target Linux + Java 21 + Clojure 1.12 + Python 3.11.

## Verifying Evidence Integrity
This suite uses the Framework Artifact Registry (v1.1). To independently verify the evidence bundle:

1. Ensure the bundle is in `results/actual/` *(pre-extraction path; not in this checkout)*.
2. Use the verifier script:
   ```bash
   python3 scripts/verify_evidence_bundle.py --bundle-dir results/actual/ --public-key keys/reference-suite-signer.pub
   ```
3. See `keys/README.md` for trust model details and identity attestation.
