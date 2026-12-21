# Documentation archive

Documents here are **historical**. They are retained for provenance and for the
reasoning behind past decisions, not as current specification, command
reference, or qualification evidence. Each archived document carries a banner
naming its original location and, where one exists, the repository that now
owns the subject. Paths, commands and revisions inside archived documents
describe the former monorepo and have not been refreshed.

For where things live today, use the repository map in
[`../research/REPOSITORY_LAYOUT.md`](../research/REPOSITORY_LAYOUT.md) and the
pins in [`../research/EXTRACTED_REPOSITORIES.md`](../research/EXTRACTED_REPOSITORIES.md).

## Pre-extraction PRF documents

| Document | Former role |
|---|---|
| [`ARCHITECTURE_PRE_EXTRACTION.md`](ARCHITECTURE_PRE_EXTRACTION.md) | Architecture and in-repo Sew namespace map |
| [`CODEBASE_INDEX_PRE_EXTRACTION.md`](CODEBASE_INDEX_PRE_EXTRACTION.md) | Codebase index and stability assessment |
| [`PROTOCOL_SOURCE_EXTRACTION.md`](PROTOCOL_SOURCE_EXTRACTION.md) | Design record for the protocol source extraction (since implemented) |
| [`SEW_ROBUSTNESS_FRAMEWORK.md`](SEW_ROBUSTNESS_FRAMEWORK.md) | Sew/Kleros workbench and scenario counts |
| [`SEW_SCENARIO_INDEX.md`](SEW_SCENARIO_INDEX.md) | S01-S23 index and F1-F12 narratives |
| [`SEW_SECURITY_MODEL.md`](SEW_SECURITY_MODEL.md) | Sew-specific simulator threat model |
| [`SEW_PROFILES.md`](SEW_PROFILES.md) | `sew-protocol-model`, `sew-kernel` and related profiles |
| [`SEW_ANCHORED_SUMMARY_SESSIONS_5_6.md`](SEW_ANCHORED_SUMMARY_SESSIONS_5_6.md) | Sew session log |

## Moved to Sew-owned repositories (`sew/`)

Owner: [`Sew-Protocol/prf-sew-model-extensions`](https://github.com/Sew-Protocol/prf-sew-model-extensions).
Frozen copies of these documents (byte-identical before the archive banner was
added, except the two `SEW_NEXT_*` documents and the `appeal-bond-assurance`
README, which differ or are absent there) are also held in that repository under
`migration/prf-docs/docs/`.
Paths below are relative to `sew/`, which mirrors the former `docs/` tree.

| Archived path | Subject |
|---|---|
| `architecture/appeal-bond-assurance/` (7 documents) | Appeal-bond assurance layers, Sew Next qualification and deployment composition, profile decisions |
| `specs/PRF_APPLICATION_SPECIFIC_APPEAL_BOND_KERNEL_V1.md` | Proposed Sew appeal-bond kernel contract |
| `findings/PRO-49-adjudication-basis-authority-review.md` | Sew adjudication basis and authority review |
| `findings/insurance-and-coverage-structure.md` | Sew slash coverage and insurance structure |
| `framework/patch-fraud-slash-accounting.md` | Patch plan against the former in-repo Sew `resolution.clj` |
| `remediation/PHASE_C_E_F_M_AUDIT.md` | Audit of whether sub-phases exercise the Sew kernel |
| `requirements/sybil-mitigation-roadmap.md` | Sew Sybil-ring mitigation requirements |
| `research/DISPUTE_RESOLUTION_COVERAGE.md`, `research/DISPUTE_STATE_MODULE_COVERAGE.md` | Sew dispute-resolution coverage reviews |
| `testing/SOLIDITY_VERSION_TRACKING.md` | Sew simulator to `sew-protocol` Solidity revision tracking |
| `prompts/create-dispute-resolution-scenarios.md` | Agent prompt for Sew dispute-resolution scenarios |
| `allocation-proofs/baseline-sew-property-test-failures.md` | Pre-existing Sew property-test failures (moved 2026-12-20) |
| `findings/S-DR-073-resolver-capacity-liveness.md` | Sew resolver-capacity liveness gap (moved 2026-12-20) |
| `architecture/SEW_STANDALONE_BOUNDARY_AUDIT.md` | Sew standalone boundary audit (moved 2026-12-20) |
| `conceptual/settlement-lifecycle.md` | Settlement and dispute lifecycle, PRF/Sew design note (moved 2026-12-20) |
| `research/CANCELLATION_RESEARCH_LOG.md` | Sew cancellation research session log (moved 2026-12-20) |
| `architecture/sew-bounty-escrow-route-v1.md` | Sew bounty escrow-to-workflow route (moved 2026-12-20) |
| `visual/RESEARCH_CARD_SYSTEM.md` | Sew research-card design concept |

## Moved to `prf-notebooks` (`notebooks/`)

Owner: [`prf-notebooks`](https://github.com/protocol-robustness/prf-notebooks)
(`docs/notebooks/`), which holds the maintained copies of
`NOTEBOOK_STYLE.md`, `SELF_EXPLANATORY_DEMOS.md`, `SCREENSHOT_EXPORT.md`,
`static-building.md` and `notebook-patterns.md`. PRF retains only
[`../notebooks/README.md`](../notebooks/README.md).

## Belongs to `prf-extensions` (`extensions/`)

| Archived document | Owner |
|---|---|
| [`extensions/HELD_CUSTODY_TEST_ENVIRONMENT.md`](extensions/HELD_CUSTODY_TEST_ENVIRONMENT.md) | Relocated to `prf-extensions` `packages/held-custody/docs/TEST_ENVIRONMENT.md` on 2026-12-20 |

## Known gaps

These documents were reviewed on 2026-12-20 and **kept** in the live tree
because live PRF code or tooling still consumes them, even though the subject is
wholly or partly Sew-related. Each should be re-homed or refreshed when the
named consumer moves.

- `docs/review/EQUIVALENCE_ATTESTATION.md`, `docs/review/TRACE_EQUIVALENCE_UPGRADEABILITY.md`,
  `docs/conformance/G10B_ADOPTION.md`, `docs/framework/SOLIDITY_EQUIVALENCE_CORE_V1.md`,
  `docs/framework/invariant-parity.md`: the Sew trace-equivalence qualification
  moved to `prf-sew-model-extensions/qualification/sew-trace-equivalence/`, but
  `etc/generate-equivalence-attestation.py`, `etc/solidity-invariant-profile.edn`,
  `etc/trace-solidity-manifest.edn`, `scripts/trace-solidity-*`, and
  `evaluation/conformance/reviewer-package/` remain here. Many paths cited in
  these documents (for example `suites/sew-domain-reference-v1/expected/...`,
  `test/foundry/traces/...`) no longer resolve in this checkout.
- `docs/cancellation/CANCELLATION_ARTIFACT_MAP.md`, `docs/research/CANCELLATION_*.md`,
  `docs/testing/CANCELLATION_GAME_THEORY_GAP_CHECKLIST.md`: the Sew cancellation
  model moved out, but `framework/src/resolver_sim/cancellation/` still cites the
  artifact map.
- `docs/testing/IDEMPOTENCE_CHECKLIST.md`: still named by
  `scripts/search_docs_sentinel/queries.edn`; it also cites Sew-era paths.
- Large unrefreshed sets still carry former-monorepo paths without a banner,
  notably `docs/review/`, `docs/forensic/`, `docs/remediation/`, `docs/proposals/`
  and parts of `docs/conceptual/` and `docs/research/`. `docs/README.md` states
  the path-note rule that applies to them.
- `docs/allocation-proofs/` and `docs/architecture/PROTECTED_CAPITAL_PRO_RATA_V2_SEMANTICS.md`
  overlap with documents in `prf-pro-rata-allocation` (the latter is a near-identical
  copy); the normative owner of each has not been decided.
- `docs/specs/evidence/CANONICAL_HASH_SPEC_V1_BINARY_ENCODING_ABI.md` is byte-identical
  to copies in `prf-canonical` and `prf-pro-rata-allocation`; `prf-canonical` is the
  natural owner.
- Several first-party extension planning documents
  (`docs/extensions/extension-repo-separation.md`,
  `docs/research/PRF_EXTENSIONS_REPOSITORY_PLAN.md`) predate `prf-extensions`'
  own `docs/EXTRACTION_STATUS.md` and contain stale local paths and revisions.
