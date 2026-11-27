# Developer, Researcher & Integration Forensics V1 — Qualification Snapshot

**Snapshot date:** 17 November 2026  
**Scope:** Current PRF investigation-view, DX inspection, SPEDS freshness, and second-domain implementation increment.  
**Meaning:** This records evidence for the current increment; it is not a V1 release qualification.

## Evidence from this increment

| Area | State | Evidence and boundary |
|---|---|---|
| SPEDS artifact paths and validation | Focused pass | SPEDS findings/issues retain separate registered paths. Invalid parent bundles and nested evidence references are rejected before the atomic writer is called. Covered by `findings-comparator-test` and `test:speds`. |
| SPEDS cache freshness | Implemented and committed | Findings identity binds source content, comparator settings, confidence policy, definitions, profile, and producer. The issue-gallery path regenerates on schema or identity mismatch. Commit `10dfb89a` contains the fix and freshness tests. |
| Read-only investigation projection | Focused pass | `investigation-view-test` covers rooted subjects/findings, graph composition, evidence gaps, trust labels, state/publication references, and that projection validity is not evidence qualification. |
| Rejected attempt without accepted frame | Focused pass | `projection-preserves-rejected-attempt-and-missing-evidence-without-authority` and the pro-rata mismatch case retain a rejected attempt with no accepted-frame root. No state-after or publication claim is inferred. |
| Pro-rata integration mismatch | Focused synthetic pass | `pro-rata-policy-mismatch-stays-at-the-integration-boundary` uses the existing invocation/publication binding validator. Substituting the policy root makes the domain binding invalid; the investigation reports an integration failure, failed check, unresolved correspondence, and unobserved state correspondence. This is local fixture evidence, not an external deployment qualification. |
| Research claim projection | Focused pass for the shortfall pilot | `shortfall-pilot-claim-projects-through-generic-investigation-view` verifies the existing research-analysis context, fresh reconstruction of the pinned shortfall inputs, and tamper rejection. The fixed partial-fill invariant case is qualified separately below. |
| PRO-109 partial-fill invariant case | Immediate failed-transfer witness qualified; independent review pending | `examples/partial-fill/pro109/` retains the pinned six-order run, failed-transfer/retry run, source body, manifest and machine-readable outputs. `research:pro109:verify` re-parses 21 transition snapshots and requires a same-invocation before/action/after record bound to the retry execution identity. It independently compares the retained economic fields and consumed-claim state; it does not read `stateUnchanged` or reverse claims across executions. It also checks funded liability and custody/refund invariants, evaluates the synthetic liability-consumption mutant, and projects through `prf.investigation-view.v1`. Evidence is local and bounded; source/run authenticity and production correctness are not established. |
| Second domain | Focused pass | `dispute-review-adapter-test` projects the existing dispute-review package through the same view, exercises the registered `dx inspect --review` path, and reports changed pinned source bytes as failed. It does not authenticate external sources. |
| Causal claims and correspondence | Focused pass with deliberate qualification boundary | Tests require validator scope for verified causes/correspondence. The projection retains an asserted cause as a candidate pending domain validation; it does not infer earliest divergence from event order. |
| Pinned source handling | Focused pass | DX tests exercise pinned-file digests and the dispute-review adapter rejects changed bytes. Size and path confinement limits are implemented in `commands/dx.clj`; broad platform/security qualification remains open. |
| CLI and SPEDS semantics | Focused pass, navigation follow-up | CLI and SPEDS consume the same projection result; tests cover the read-only command and renderer. Broader Assurance Explorer/Clerk navigation remains PRO-121's scope. |
| Comparison view | Not demonstrated | The current DX projection does not provide the V1 comparison output for baseline/candidate identities, comparability, changed dimensions, and evidence-backed differences. No generic comparison engine was added. |

## Checks run

| Check | Result |
|---|---|
| `bb test:speds` | Pass: 70 tests, 283 assertions, 0 failures/errors. |
| Investigation-view, dispute-review-adapter, and shortfall-pilot tests | Pass: 30 tests, 221 assertions, 0 failures/errors. |
| PRO-109 partial-fill verifier tests | Pass: 2 tests, 27 assertions, 0 failures/errors. A fresh JVM verified the regenerated manifest and same-invocation failed-transfer witness. |
| PRF `research:pro109:verify` | Pass: the equivalent `clojure -M -m` invocation and focused tests ran in fresh JVMs against the final pinned bundle. The `bb` wrapper passed before the final source-commit re-pin; after the runtime reset, its ClojureTools install was unavailable. |
| PRO-109 Foundry qualification | Pass under the pinned Foundry 1.5.1 commit `b0a9dd9`: focused stage 11 tests and full stage 23 tests, 0 failures. The failed-transfer record contains immediate snapshots with matching execution identity and matching economic fields. |
| Targeted `clj-kondo` over changed Clojure source/tests | Pass: 0 errors, 0 warnings. |
| `bb fmt:check` | Pass: all source files formatted correctly. |
| `bb notebook:check` | Pass: notebook namespaces loaded and shape checks passed. |
| `bb backstop:fast` | Pass: command registry, ownership, format check, and repository lint completed. Repository lint reported 0 errors and 111 warnings. |
| `bb validate` | Lint and notebook-support stages passed; lint reported 0 errors and 111 repository warnings. The process produced no terminal result during `all-notebooks` and ended without a live process, so this combined gate remains unverified. The separate `bb notebook:check` had passed in the earlier qualification run. |

## Remaining qualification work

1. Diagnose or document the `bb validate` all-notebooks stall; do not count the combined gate as passing. Its focused notebook check and backstop passed independently.
2. Obtain the independent PRO-109 review of the bounded partial-fill invariant pilot and its witness. Local fresh-process verification is implemented; reviewer acceptance remains open.
3. Add or point to acceptance evidence for comparison compatibility and output, plus any uncovered mandatory negative cases (notably cross-subject/application substitutions and concurrent diagnostic publication if a publication writer is introduced).
4. Hand the shared status semantics and SPEDS-renderer integration point to PRO-121 for Assurance Explorer/Clerk navigation. This increment does not implement or close PRO-121.
5. Keep PRO-34/35/36 execution, case-history, and independent-admission ownership unchanged. The DX command remains offline and read-only.

## Current qualification decision

The current increment has passing focused tests, formatting, and targeted lint. It demonstrates rejected-operation inspection, one synthetic pro-rata integration mismatch, research-claim projection for the shortfall pilot, the bounded PRO-109 partial-fill case, and a second-domain dispute-review path. The PRO-109 independent review, comparison qualification, full validation/backstop results, and PRO-121 presentation integration remain outstanding or externally owned. V1 exit criteria are **not yet met**.
