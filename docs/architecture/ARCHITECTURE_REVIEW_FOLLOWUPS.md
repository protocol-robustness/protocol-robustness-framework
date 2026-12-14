# Architecture Review Follow-ups — Consolidation Plan

**Status:** proposed
**Date:** 2026-12-15
**Source:** architecture review of `research/interactions.clj`,
`assurance/subject_decisions.clj`, the researcher-independence fixture, and the
notebook modernisation spec.

## 0. Important context: most concerns are already in flight

`CHANGELOG.md` (first `## Unreleased` block) already declares the target
contract for four of the five concerns, and the working copy was observed
transitioning to it during review:

| Concern | Target contract | Current state |
|---|---|---|
| 1. `assurance` depends on `benchmark`/`evidence` signing | Caller-injected `signature-operations` (`:canonical-public-key`, `:build-envelope`, `:verify-envelope`) | Implemented in `subject_decisions.clj`; callers/tests being migrated |
| 3. Supersession over incomplete relationship sets | Explicit `:relationships-complete?` required; eligibility basis bumped to `researcher-eligibility-basis.v2` | Implemented in `interactions.clj`; callers/tests being migrated |
| 4. Root-relative fixture slurp | Classpath `io/resource` | Implemented in `interactions_test.clj` (`"."` is on the classpath) |
| 5. `:allow-unknown` eligibility label | `:provisionally-eligible` plus required rooted policy citation; `classify-independence` returns a classification map | Implemented in `interactions.clj`; tests being migrated |
| 2. `research/` mixes production-grade and exploratory modules | *(none)* | **Not addressed — WP5 below** |

Therefore this plan is **finish + verify + document**, not a redesign. Do not
create a second changelog entry for the same observable changes; amend the
existing one only if the landed API differs from its wording.

### Coordination gate (applies to every work package)

These files are hot across a shared jj repository/workspaces. Before editing,
run `jj --no-pager status` / `jj --no-pager log`, identify the owning
workspace, and state the files you intend to touch. Do not edit a hot file
while another workspace is mid-change; do not use `jj undo`, `jj op restore`,
`jj op abandon`, or operation-level rollback. Prefer landing docs/test-only
follow-ups in a separate change.

Hot files:

- `framework/src/resolver_sim/assurance/subject_decisions.clj`
- `framework/src/resolver_sim/research/interactions.clj`
- `framework/src/resolver_sim/research/ratification.clj`
- `framework/src/resolver_sim/research/coalitions.clj`
- `framework/src/resolver_sim/accounting/partial_fill_review.clj`
- the matching test namespaces and `examples/researcher-incentive/eas-02/`

---

## WP1 — Finish the `subject-decisions` dependency inversion

**Goal:** `assurance.subject_decisions` depends only on stable hashing
primitives; signing remains a caller-supplied capability.

**Remaining work**

1. Audit every caller for the new arities (`signature-operations` is now the
   first argument to `policy`, `validate-policy!`, `initial-state`,
   `sign-decision`, `reconstruct`, `append`, and `reconstruct-at`):
   - `accounting/partial_fill_review.clj`
   - `research/ratification.clj` (already passes `signature-operations`)
   - `research/interactions.clj` tests and any helper that constructs policies
   - `framework/test/resolver_sim/assurance/subject_decisions_test.clj`,
     `accounting/partial_fill_review_test.clj`,
     `research/ratification_test.clj`, `research/interactions_test.clj`
   - the accounting-review generator and the pinned reachability notebook
     caller named in the changelog entry.
2. Strengthen `signature-implementation-is-injected` in
   `subject_decisions_test.clj`: currently it only rejects the `signing` and
   `signatures` aliases. Assert instead that **no** alias resolves into
   `resolver-sim.benchmark.*` or `resolver-sim.evidence.*`.
3. Decide and record the composition root: each caller builds its
   `signature-operations` map from its existing signing implementation. Do
   **not** relocate `resolver-sim.benchmark.signing` in this work package —
   ~22 namespaces depend on it and a rename is a separate, larger decision.
   The injection seam is the architectural fix; the namespace name is a
   cosmetic follow-up.

**Acceptance**

- `subject_decisions.clj` requires only `hash.canonical` and `hash.reference`.
- Grep finds no `resolver-sim.benchmark` / `resolver-sim.evidence` require in
  `assurance/subject_decisions.clj`.
- Targeted tests pass; `bb validate` passes.

---

## WP2 — Complete the relationship-completeness migration

**Goal:** every producer of an `independence-result` or `eligibility-basis`
makes an explicit, boolean completeness assertion, and the masking semantics
are understood at each consumer.

**Remaining work**

1. Update callers that still omit `:relationships-complete?`:
   - `interactions_test.clj` older test at the `eligibility-basis` call
     (`:policy-root` scoping test) — pass `true` so it still exercises policy
     scoping; `eligibility-basis` now rejects non-boolean values.
   - `research/ratification.clj` calls at the two `eligibility-basis` sites —
     they already pass `:eligibility/relationships-complete?`; verify the
     upstream `check` objects always populate it, otherwise validation now
     throws.
   - `research/coalitions.clj` — verify its public function documents and
     forwards the flag, and its callers pass a real assertion rather than
     defaulting to `false`.
   - `benchmark/review_governance.clj` — it receives `independence` as an
     injected function; trace its callers and verify the implementation they
     supply decides the completeness question.
2. Review the cond ordering in `independence-result`: an incomplete set is
   reported as `:independence-unresolved` **before** verified conflicts are
   considered. This is fail-closed for reviewer eligibility (`:unresolved`
   never qualifies), but it means a verified conflict is masked as unresolved
   when completeness is not asserted. Confirm this is the intended contract,
   keep the characterization test that pins it, and ensure downstream reason
   handling (`ratification`, `coalitions`, `review_governance`) treats
   `:relationship-set-incomplete` as unresolved rather than as a conflict.
3. Confirm no persisted or golden artifact references
   `researcher-eligibility-basis.v1` (grep currently finds only the v2
   constructor). If a spec is later found to pin v1, update it with the
   versioned shape.
4. Decide whether `relationships-complete?` should be required (not defaulted)
   in the `independence-result` public API, or whether callers may treat the
   result as an explicit incomplete assertion only. Current behavior (nil ⇒
   unresolved) is fail-closed; document it in the function docstring as an
   intentional default, not an oversight.

**Acceptance**

- Grep shows every `independence-result` and `eligibility-basis` caller passes
  an explicit boolean.
- `interactions`, `ratification`, `coalitions_epochs`, and review-governance
  targeted tests pass; `bb test:unit` passes.
- No golden eligibility roots updated.

---

## WP3 — Consolidate the provisional classification contract

**Goal:** make the new `classify-independence` return shape safe for all
consumers.

**Remaining work**

1. Audit for callers expecting a bare keyword (repo grep currently finds only
   `interactions.clj` and its tests; check externally pinned notebooks before
   assuming there are no others).
2. Ensure the `:independence-unknown` + `:allow-unknown` path always carries
   `:policy/root` and throws without a valid root; the existing test covers
   this, and it must remain in the suite.
3. Check `PRF_RESEARCHER_INDEPENDENCE_V1.md` and the EAS reconciliation spec for
   wording that assumes `:eligible-with-unknown-independence` or a keyword
   result from `classify-independence`; update if present (current grep finds
   none, but these are the specs of record).
4. Keep `eligible-reviewer?` conservative: only `:independent` qualifies.

**Acceptance**

- Targeted tests pass; notebook validation via `bb validate` shows no new
  notebook failures.

---

## WP4 — Confirm the classpath fixture pattern

**Goal:** make the EAS-02 fixture test independent of the process working
directory.

**Remaining work**

1. Verify `interactions_test.clj` requires `clojure.java.io` and uses
   `(io/resource "examples/...")`; this works because the root `"."` is on the
   classpath in `deps.edn`.
2. Run the namespace from a non-repository working directory (or via the
   targeted test task) to prove the resource resolves.
3. Do not convert unrelated legacy root-relative slurps
   (`shortfall_pilot_test`, `coalitions_epochs_test`) in this change unless
   they are shown to be failing; note them as optional cleanup.

**Acceptance**

- `independence-relationship-fixture-exercises-admitted-status-semantics`
  passes independently of CWD.

---

## WP5 — Define the research-track maturity boundary (net-new work)

**Goal:** make the actual maturity of `research/` legible so that stable
research contracts are not under-claimed and exploratory modules are not
over-claimed.

**Work**

1. Extend `docs/research/RESEARCH_MODULE_BOUNDARIES.md` with a maturity table.
   Suggested initial classification (to confirm, not to move code):

   | Tier | Examples | Claim allowed |
   |---|---|---|
   | Stable-contract candidates (research-owned, protocol-grade) | `interactions`, `ratification`, `appeal_bond`, `policy_approval`, `coalitions` | Behavior/tests; cite the owning spec; not yet a frozen public API |
   | Execution/transport research | `runner_transport*`, `execution_*`, `parallel_*`, `distributed_*`, `scheduler_harness` | Research evidence only; existing extraction gate applies |
   | Exploratory/comparative | `accounting_*_comparison`, `native_accounting_*`, `*_sp1_host`, etc. | Exploratory; no stable API claim |

2. State a promotion gate for the first tier, aligned with the existing
   "Repository extraction gate" section:
   - spec of record and named test namespace;
   - no upward dependency on `benchmark/` or other exploratory namespaces for
     the contract surface (`interactions` should qualify after WP1);
   - explicit completeness/authority inputs and versioned artifact shapes;
   - no extraction or broad namespace moves until a second independent
     consumer exists.
3. For `interactions` specifically, name
   `docs/specs/PRF_RESEARCHER_INDEPENDENCE_V1.md` as the behavioral spec of
   record and note that `benchmark/review_governance` consumes its semantics
   through an injected function. Cross-reference this from
   `docs/architecture/framework-boundaries.md` so the research-track section
   no longer reads as if all of `research/` is disposable exploration.
4. Defer a `:stability/*` manifest entry until WP2/WP3 are landed. If added
   then, use a new entry with level `:recently-stabilized` covering
   `research/interactions.clj` and its spec, and update the manifest hash
   using the project task rather than hand-editing.

**Acceptance**

- `RESEARCH_MODULE_BOUNDARIES.md` and `framework-boundaries.md` agree on the
  tiers and on the no-extraction decision.
- No source files move; no `STABILITY_MANIFEST.edn` churn unless deliberately
  separately approved.

---

## Recommended sequence

1. **Now / parallel-safe:** WP5 documentation (no code edits), and WP0
   coordination of the in-flight code changes.
2. **After the in-flight subject-decisions/interactions changes land:** WP1,
   WP2, WP3, WP4 as one validation cycle; they share callers and tests.
3. **After WP2/WP3 stabilize:** decide whether to add the
   `:recently-stabilized` manifest entry.

## Validation and reporting

- Targeted test namespaces for each WP first (`interactions`, `ratification`,
  `coalitions_epochs`, `partial_fill_review`, `subject_decisions`).
- `bb test:unit` for the shared contract changes.
- `bb validate` after Clojure edits.
- `bb backstop` before reporting completion.
- Completion report must list files changed, Clojure tools used, REPL
  evaluations, tests run, failures/skips, and remaining uncertainty.

## Out of scope

- Relocating `resolver-sim.benchmark.signing` to a neutral namespace (possible
  later; do not bundle it with the injection fix).
- Extracting a `prf-research` repository or moving research namespaces.
- Changing canonical/hash commitments beyond the already-declared
  `researcher-eligibility-basis.v2` bump.
- Fixing unrelated pre-existing lint warnings or the `research/epochs.clj`
  lint error.