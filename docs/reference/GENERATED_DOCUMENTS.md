# Generated Documentation

Some repository documents are derived from executable definitions. Do not hand-edit a generated document unless its generator explicitly supports it.

## Generated surfaces

| Output | Source of truth | Regenerate | Verify only |
|---|---|---|---|
| `docs/protocols/sew/STATE_MACHINE_GENERATED.md` | Sew state-machine definitions | `make state-machine-docs-generate` | `make state-machine-docs-check` |
| `docs/protocols/sew/TRANSITION_COVERAGE_GENERATED.md` | Sew state-machine definitions and `evaluation/scenarios/edn/*.edn` coverage | `make state-machine-docs-generate` | `make state-machine-docs-check` |
| Core generated docs | Their registered core-doc sources | `make core-generated-docs-generate` | `make core-generated-docs-check` |
| Semantic registry output (`docs/overview/SEMANTIC_VOCAB.md`, `docs/overview/SEMANTIC_REGISTRY.edn`) | `framework/src/resolver_sim/definitions/registry.clj` | `make semantic-registry-generate` | `make semantic-registry-check` |

The former generated Sew S01–S23 table in `docs/scenarios.md` was retired
when the Sew runner moved to its owning repository. The historical table is
preserved at `docs/archive/SEW_SCENARIO_INDEX.md`. The old generator remains a
Sew-specific maintenance tool and requires the Sew dependency context:

```bash
clojure -M:with-sew:generate-scenario-docs
```

`docs/scenarios.md` is now hand-maintained navigation for PRF-owned evaluation
inputs and is not a generated Sew coverage report.

## Full checks

```bash
# Framework-only generated-doc checks (includes concept EDN validation)
make docs-as-code-check-framework

# Sew generated-doc checks
make docs-as-code-check-sew

# All registered generated-doc checks
make docs-as-code-check
```

## Contribution rules

1. Edit the source definition, not a generated output.
2. Run the relevant generator.
3. Review and commit the changed generated output when it is tracked in the repository.
4. Run the corresponding `*-check` target before submitting a change.
5. Do not commit local run output under `results/` unless a workflow explicitly asks for a curated artifact.

Golden reports and trace fixtures are related generated test data, not general documentation. Use `bb regenerate-goldens`, `bb fixtures:sync`, or `bb fixtures:generate-traces` only when the behavioral change is intended; review those diffs as carefully as source changes.
