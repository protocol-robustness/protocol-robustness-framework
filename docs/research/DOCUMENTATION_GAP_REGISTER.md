# Documentation gap register

> **Path note (2026-12-20).** Paths in this document that are marked *pre-extraction path; not in this checkout* no longer exist here. Other paths may predate the repository split. Current layout: [`REPOSITORY_LAYOUT.md`](REPOSITORY_LAYOUT.md); current pins: [`EXTRACTED_REPOSITORIES.md`](EXTRACTED_REPOSITORIES.md); open gaps: [`DOCUMENTATION_GAP_REGISTER.md`](DOCUMENTATION_GAP_REGISTER.md).

Status: living register, opened 2026-12-20. Each row is a documentation gap
that is known and deliberately deferred. Remove a row when its fix lands.
Rows listed in the `KNOWN_GAPS` allowlist in
[`scripts/check_doc_links.py`](../../scripts/check_doc_links.py) must match
this register; the checker fails on any other dead link in current docs.

## Dead links in current documentation

| Document | Dead target | Why it is deferred | Resolution owner |
| --- | --- | --- | --- |
| `docs/architecture/RESERVATION_GAP_AUDIT.md` | `/home/user/Code/prf-evm/src/...` (7 line-anchored links) and `/tmp/prf-reservation-*` | Absolute local paths from an audit run. Should cite `prf-evm` by repository and revision, not by checkout. | PRF architecture; re-cite against `prf-evm` |
| `docs/architecture/SEW_PROTOCOL_MODEL_CROSSWALK.md` | `../../../sew-protocol/contracts/...` | Sew Solidity source is owned by the Sew repository. Re-point to that repository. | Sew repository |
| `docs/evidence/detailed/F3, F7, F10 *.md` | `results/evidence/f*-run.json` | Raw run outputs are not retained in this checkout. Either retain or cite the retained bundle. | Evidence |
| `evaluation/benchmarks/packs/sew/REVERSAL_SLASHING_REVIEW.md` | `src/resolver_sim/` *(pre-extraction path; not in this checkout)*..., `protocols_src/...` | Sew implementation moved to `prf-sew-model-extensions`. | Sew repository |
| `framework/test/integration/cartesi/README_CARTESI.md` | `../README.md`, `REPO_ORGANIZATION_PLAN.md` | Target plan document does not exist in the tree. | Cartesi integration owner |

## Documents that describe moved or superseded subjects but are still live

| Document | Gap | Resolution |
| --- | --- | --- |
| `docs/review/EQUIVALENCE_ATTESTATION.md`, `docs/review/TRACE_EQUIVALENCE_UPGRADEABILITY.md`, `docs/conformance/G10B_ADOPTION.md`, `docs/framework/SOLIDITY_EQUIVALENCE_CORE_V1.md`, `docs/framework/invariant-parity.md` | Trace-equivalence qualification moved to `prf-sew-model-extensions/qualification/sew-trace-equivalence/`; the generator and manifests remain here. | Decide owner of the generator; then archive or re-home with it. |
| `docs/cancellation/*`, `docs/research/CANCELLATION_*.md`, `docs/testing/CANCELLATION_GAME_THEORY_GAP_CHECKLIST.md` | Cancellation model moved; `framework/src/resolver_sim/cancellation/statement_boundary.clj` still cites the artifact map. | Move the citing code comment to the Sew repository or keep the map with a banner. |
| `docs/testing/IDEMPOTENCE_CHECKLIST.md` | Named by `scripts/search_docs_sentinel/queries.edn`. Cites Sew-era paths. | Refresh paths, or change the sentinel query. |
| `docs/allocation-proofs/*` and `docs/architecture/PROTECTED_CAPITAL_PRO_RATA_V2_SEMANTICS.md` | Overlap with `prf-pro-rata-allocation`, which holds a near-identical copy of the V2 semantics document. | Owner decision needed (see below). |
| `docs/specs/evidence/CANONICAL_HASH_SPEC_V1_BINARY_ENCODING_ABI.md` | Byte-identical in `prf-canonical` and `prf-pro-rata-allocation`. | Proposed owner: `prf-canonical`. Owner decision needed. |
| `docs/extensions/extension-repo-separation.md`, `docs/research/PRF_EXTENSIONS_REPOSITORY_PLAN.md` | Carry pre-extraction revisions. Now bannered; not yet re-derived from `prf-extensions/docs/EXTRACTION_STATUS.md`. | Refresh revisions from that file. |
| `docs/research/PRF_CORE_EXTRACTION_READINESS.md` | Dated status section added 2026-12-20; gate list is still the pre-extraction plan. | Re-check gates once a `prf-core` artifact or owner approval exists. |
| Documenting how `:extension/*` aliases find the sibling `prf-extensions` checkout | Done 2026-12-20 in `REPOSITORY_LAYOUT.md`. | Removed from this list. |
| Cross-repository ownership table and `prf-evm` / `protocol-deployments` / `prf-site` relationship note | Done 2026-12-20 in `REPOSITORY_LAYOUT.md`. | Removed from this list. |
| `docs/notebooks/README.md` | Authoring guides moved to `prf-notebooks`; PRF keeps the registry and host helpers. | Done for pin and pointer; confirm registry in `data/notebooks.edn` matches the pinned revision. |
| `docs/extensions/` ADR-0006 number | `extension-repo-separation.md` is titled ADR-0006, which collides with `ADR-0006-with-bounty-composition.md`. | Renumber the extension decision record (for example ADR-0007) after owner agrees. |
| Stale-path triage (completed 2026-12-20) | Every current document was scanned. Each dead backticked path is either repointed (suffix-matched) or marked *pre-extraction path; not in this checkout*, and every affected document has a path-note banner. Four Sew-owned documents were archived under `docs/archive/sew/`. Remaining known gaps are the dead links listed above. | Re-run `bb docs:links` after any change. |
| Triage content review (completed 2026-12-21) | `docs/START_HERE.md` status claims were checked against `docs/research/REPOSITORY_LAYOUT.md` and `docs/overview/CAPABILITY_STATUS.md`; `prf-extensions` wording aligned to "incubating and not release-qualified". All 24 files under `docs/archive/sew/` were checked: no non-Markdown file in the repository references them, so the archive rule holds. Reading-path links are covered by the link gate. | Re-check START_HERE status claims when CAPABILITY_STATUS or REPOSITORY_LAYOUT changes. |
| (superseded) Path-note banner set (30 documents, 2026-12-20) | Two Sew documents were archived (`archive/sew/`). `docs/findings/APPEAL_EV_CALIBRATION.md` stays, because `evaluation/scenarios/edn/S-DR-098` *(pre-extraction path; not in this checkout)* and `S-DR-099` cite it. The other 27 are PRF-owned, so they were refreshed rather than archived. Each dead path was repointed to a file that exists at the same relative path, or marked *pre-extraction path; not in this checkout*. Several 'pre-extraction' references are still in the text as historical citations. | None for now. Revisit when a referenced file is restored or moved. |

## Owner decisions

Resolved 2026-12-20 with user approval:

1. `PROTECTED_CAPITAL_PRO_RATA_V2_SEMANTICS.md`: PRF is the normative owner, because the canonical-artifact registry binds it by path. `prf-pro-rata-allocation` owns allocation arithmetic and holds a stale copy. Both copies carry an ownership banner. Moving the file would break the registry, so it stays in place.
2. `CANONICAL_HASH_SPEC_V1_BINARY_ENCODING_ABI.md`: `prf-canonical` is the owner, as the registry names it. The PRF copy is byte-identical and carries a banner.
3. Trace-equivalence generator and manifests: stay in PRF (`etc/`, `scripts/`, `evaluation/conformance/`), where the live tooling is. Confirmed by the user.
4. `docs/allocation-proofs/` stays in PRF; it is PRF's pro-rata evidence and cites PRF artifacts.

## Missing documents (to create)

| Document | Home | Note |
| --- | --- | --- |
| Held-custody test environment | `prf-extensions/packages/held-custody/` | Archived copy exists in `docs/archive/extensions/`. |
| Pointer from `prf-extensions` to `EXTENSION_CORE_API_V1.md` | `prf-extensions/docs/` | Not yet written in that repository. |

## Merged-in provenance references

`docs/architecture/ARCHITECTURE.md` cites `docs/architecture/layers.md` *(pre-extraction path; not in this checkout)*,
`namespaces.md` and `docs/overview/GENERALISATION_MATRIX.md` *(pre-extraction path; not in this checkout)* as merged sources.
Those files no longer exist; the merged content remains in the same document.
Treat the citations as provenance only. Owner: PRF architecture.
