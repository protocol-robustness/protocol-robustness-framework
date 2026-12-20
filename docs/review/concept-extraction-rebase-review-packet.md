# PRF concept extraction rebase review packet

> **Path note (2026-12-20).** Paths in this document that are marked *pre-extraction path; not in this checkout* no longer exist here. Other paths may predate the repository split. Current layout: [`../research/REPOSITORY_LAYOUT.md`](../research/REPOSITORY_LAYOUT.md); current pins: [`../research/EXTRACTED_REPOSITORIES.md`](../research/EXTRACTED_REPOSITORIES.md); open gaps: [`../research/DOCUMENTATION_GAP_REGISTER.md`](../research/DOCUMENTATION_GAP_REGISTER.md).

**Status:** evidence handoff for source integration. Independent review approved implementation candidate `fa7fc26e…` for source integration only. This packet is not a staging-admission record.

## Candidate identity and scope

- Repository: `protocol-robustness/protocol-robustness-framework`
- Issue: PRO-159, concept-bundle / registry extraction
- Integration base at replay: Jujutsu commit `12239ad7198dbcb9bcada8e31a0abf29f03f296a`
- Replayed implementation stack: `cd5476fc28b29b354829c14fd9dbf2e8c14df7b5` (extraction) followed by `fa7fc26e4e6c096e2a5ca0b9cd1a653a49ebce7b` (follow-up)
- Implementation candidate: Jujutsu commit `fa7fc26e4e6c096e2a5ca0b9cd1a653a49ebce7b`
- Local candidate bookmark: `agent-c-2-concepts-refresh-20261202`
- Staging preparation: the single-revision candidate was first built on `a492d31468047d806d136ed821bba939f48c7f56` (after queue item 187), then rebased without conflicts onto the newer `agent-c-staging` commit `f3eff9c518c4981fc54a3c31c1e9977a7e08f8af` (after the Sew test cleanup landed). The current single-revision candidate is one commit above `f3eff9c5`; its patch remains the concept extraction and review packet. The final local candidate commit is reported in the staging handoff and JJQ item.
- The configured JJQ preflight found formatting differences in `framework/src/resolver_sim/concepts/registry.clj`; these were corrected with the repository formatter. The changes are indentation-only.
- Candidate was produced by selectively duplicating only the concept extraction and its follow-up. The prior candidate and previous workspace state were preserved under backup bookmarks. The overlap in `scripts/build.clj` was resolved by retaining both the Sew source-packaging helper and concept-corpus packaging functions. This work did not move staging or integration.
- The implementation removes legacy `data/concepts` *(pre-extraction path; not in this checkout)*, `data/concept-mappings` *(pre-extraction path; not in this checkout)*, and `data/concept-bundles` *(pre-extraction path; not in this checkout)* paths from PRF and loads the extracted package. The follow-up updates stale documentation paths and removes dead code / fixes the missing test namespace require.

## Dependency and provenance

- PRF pins `protocol-robustness/prf-extensions` commit `0078ab6c8e4b07d281629ce78a20a76fa8624bd4` in `deps.edn` and `framework/resources/prf/concept-catalogue-lock.edn`.
- Extension PR #1 merged to `main` at `754c1705c79e77800f0d31bb5c75d03a4306f7f9`; its second parent is pinned commit `0078ab6c…`, so the pin is reachable from main.
- The legacy-order snapshot cites PRF integration commit `84ca777e0fca16030c40f158cf593b2a45184c73`. The historical catalogue root is `sha256:5dee6023ad4c3820391603e2f427b5a275f2114c3c0b78cf169b5fcef7a63cec`; the lock marks historical-root equivalence false.
- The 50 concept IDs were extracted in order from `data/concepts/registry.edn` *(pre-extraction path; not in this checkout)* at that source commit. Their LF-joined sequence digest is `231e482d0bc38656751da4008ac82cf9c26a34c7a82499989e5c2c2c49f9bd33`, matching the extension validator's fixed expected digest.
- The extracted catalogue contains 3 bundles and 50 concepts at root `sha256:96b8e0d5d7a7dc71ad83100481475b7caadc5291fec274fc751dc6efc6b9ed10`.

## Qualification status

**Full aggregate qualification passed on the candidate combined with staging `a492d314` before Sew cleanup item 188 landed.** That exact source tree included the final `cljfmt` correction and passed all recorded phases. The candidate was subsequently rebased without conflicts onto the newer staging tip `f3eff9c5`; code in the concept patch did not change. The report below is historical evidence for the earlier combined tree, not a full qualification of the current post-item-188 combination.

- Earlier aggregate report: `target/validation/20261203T173321.851Z-9d47b30e-3d6d-4662-8033-4b09cb322c8d/validation-report.edn` — passed lint (0 errors, 108 warnings), notebook support, all notebooks (56/56), and SPEDS (69 tests / 282 assertions).
- Earlier notebook report: `target/notebook-validation/1796319316761-2888095.json` — passed, 56/56, 0 failures; includes `notebooks.xtdb-temporal-explorer`.
- `bb concepts:validate` passed for the source patch (3 bundles, 50 resources, 5 known-gap issues, no errors).
- Focused concept registry suites passed for the source patch (11 tests / 65 assertions, 0 failures/errors).
- `clojure -M:fmt/check` passed after the formatter correction.
- A new aggregate run on the post-item-188 combined tree was interrupted before completion: report `target/validation/20261203T175248.546Z-68a61493-78c9-4ffc-a447-b622c1cab845/validation-report.edn`; notebook report `target/notebook-validation/1796320550077-2957556.json` shows 18 passes and one exit 143 before interruption. This is not a pass. No current-tree aggregate result is claimed.
- The aggregate run required a local disposable XTDB service for notebook qualification. XTDB temporal explorer passed against it. No changes to tracked source were made to support the service.

The code difference from reviewed source candidate `fa7fc26e…` is formatting-only. The candidate was rebased onto the current staging history after that review; the post-item-188 combined tree has not yet passed full validation. Post-admission combined-tree qualification remains required.

This establishes technical qualification evidence for source integration only. It is not independent review or staging admission. Predecessor reports below remain historical context and are not the basis for this result.

- On predecessor implementation commit `368751fc90d6b5c757ee79ea7c5eda25e7aa3f93` (based on integration `9c964eb5…`), `bb concepts:validate` passed (3 bundles / 50 resources), focused tests passed (16 / 78), and SPEDS passed (66 / 265).
- The predecessor's aggregate `bb validate` passed lint (0 errors, 110 warnings), notebook support, and SPEDS, but failed all-notebooks: 55/56 passed; `notebooks.xtdb-temporal-explorer` failed because socket creation was denied. A targeted run outside the sandbox reached XTDB but received `Connection refused`.
- Predecessor reports: `target/validation/20261127T131517.598Z-63d68162-485f-4916-b4af-0bbac1c366ae/validation-report.edn` and `target/notebook-validation/1795785383342-248.json`. These reports do not qualify the refreshed candidate.

## Earlier independent findings carried forward

- Prior independent review verified the historical source binding, order digest, semantic extraction of all 50 concepts (apart from the added `:concept/status`), and byte-identical mapping files. The reviewer reported the focused concept tests and validator passing on the predecessor candidate.
- Prior independent review covered an earlier candidate. It does not approve or qualify this replay.

## Lifecycle and limits

- This packet describes source integration qualification only. The extension API package remains unreleased and unqualified; package release, publication, and consumer migration are not authorized here.
- No remote publication, staging admission, aggregate integration review, integration preflight, or promotion has occurred. The `agent-c-staging` bookmark advanced independently when JJQ items 187 and the Sew test cleanup landed; this work did not move it or `integration`.
- Independent review approved the source implementation for source integration only. It does not approve package release, publication, consumer migration, or integration promotion.

## Requested review

The independent review of implementation candidate `fa7fc26e…` and its Sew build-script overlap resolution found no blockers and approved source integration only. The current one-revision queue candidate preserves that source patch, rebased onto the latest staging tip and formatted by `cljfmt`.

## Next gates

1. JJQ item 188 is queued for the current single-revision candidate; wait for the staging queue worker's verdict.
2. After staging admission, qualify the exact combined staging tree, complete aggregate integration review, and run integration preflight before any conditional promotion.
