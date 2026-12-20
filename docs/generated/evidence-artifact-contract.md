# Evidence Artifact Contract (Generated)

> **Path note (2026-12-20).** Paths in this document that are marked *pre-extraction path; not in this checkout* no longer exist here. Other paths may predate the repository split. Current layout: [`../research/REPOSITORY_LAYOUT.md`](../research/REPOSITORY_LAYOUT.md); current pins: [`../research/EXTRACTED_REPOSITORIES.md`](../research/EXTRACTED_REPOSITORIES.md); open gaps: [`../research/DOCUMENTATION_GAP_REGISTER.md`](../research/DOCUMENTATION_GAP_REGISTER.md).

Source of truth: current emitted artifacts under `results/test-artifacts`, CDRS schemas under `schemas/`, and semantic registry hash.

Definitions hash: `743884729`

## Canonical Artifact Set

- `results/test-artifacts/test-summary.json`
- `results/test-artifacts/coverage.json` *(pre-extraction path; not in this checkout)*
- `results/test-artifacts/findings.json` *(pre-extraction path; not in this checkout)*
- `results/test-artifacts/issues.json` *(pre-extraction path; not in this checkout)*

## Required Provenance Fields (run-level)

- `run_id` / `run.id`
- `git_sha` where available
- `definitions/hash` or derived semantic hash alignment
- generation timestamp

## Top-level Contract: test-summary.json

| Key |
|---|
| `created_at` |
| `failure_count` |
| `mode` |
| `overall_status` |
| `run_id` |
| `schema_version` |
| `target_count` |
| `target_index` |
| `targets` |

## Top-level Contract: coverage.json

| Key |
|---|
| `by-purpose` |
| `by-threat-tag` |
| `canonical-transitions` |
| `enriched-version` |
| `guard-by-purpose-hit-freq` |
| `guard-by-threat-tag-hit-freq` |
| `guard-hit-freq` |
| `scanned-dir` |
| `scenarios` |
| `schema-versions` |
| `threat-tag-freq` |
| `total` |
| `transition-by-purpose-hit-freq` |
| `transition-by-threat-tag-hit-freq` |
| `transition-hit-freq` |
| `transition-outcome-freq` |
| `unclassified-count` |
| `unhit-transitions` |

## Top-level Contract: findings.json

| Key |
|---|
| _missing_ |

## Top-level Contract: issues.json

| Key |
|---|
| _missing_ |

## CDRS Trace/Event Required Fields

### cdrs-trace-v0.2 required

- `cdrs_version
- `schema_version
- `scenario_id
- `trace_kind
- `steps

### cdrs-event-v0.2 required

- `cdrs_version
- `event_type
- `step_type
- `context_id
- `actor
- `timestamp
- `state_bucket

## Validation Notes

- Contract is additive: unknown fields may exist, but listed top-level keys are expected for current generated artifacts.
- CI drift checks enforce this document is regenerated whenever artifact structures change.
- External verifiers should check run id, git sha, and definitions hash coherence before trusting claims.
