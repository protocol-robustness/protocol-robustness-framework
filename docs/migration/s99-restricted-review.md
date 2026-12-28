# S99 restricted-review hold

Status: S99 stays in PRF pending a restricted security review. This note
records the dependency only. It deliberately contains no S99 scenario content,
parameters, findings or summaries, and nothing under this heading should be
copied from or into the scenario.

## Decision

- The S99 scenario is not part of the Sew extraction and is not copied to the
  Sew repository (the Sew checkout contains no S99 file).
- It is retained in PRF unchanged until the restricted review concludes.
- Moving or deleting it, and any change to the files below that touches it,
  needs the review's outcome first.

## Where PRF refers to S99 (by path only)

Located with a filename-only search; none of these files were read for this
note beyond confirming the reference exists.

| Kind | Path |
|------|------|
| Scenario file | `evaluation/scenarios/edn/S99_sensitivity-demo.edn` |
| Source | `framework/src/resolver_sim/notebook_support/speds/var.clj` |
| Tests | `framework/test/resolver_sim/sensitivity/sentinel_test.clj`, `framework/test/resolver_sim/sensitivity/report_test.clj`, `framework/test/resolver_sim/scenario/report_test.clj`, `framework/test/resolver_sim/notebooks/speds/core_test.clj` |
| Generated doc | `docs/protocols/sew/TRANSITION_COVERAGE_GENERATED.md` |

## What the hold blocks

- Removing `evaluation/scenarios/edn/S99_sensitivity-demo.edn` from PRF.
- Removing the four test files above, or the S99 reference in `var.clj`, as
  part of the remaining Sew-coupling removal.
- Regenerating `TRANSITION_COVERAGE_GENERATED.md` from Sew-side data.

## Exit criteria

1. The restricted security review records an outcome.
2. The owner decides: stay in PRF as a generic fixture (with any Sew-protocol
   dependency removed), move to Sew, or be retired.
3. The references in the table are updated in the same change.
