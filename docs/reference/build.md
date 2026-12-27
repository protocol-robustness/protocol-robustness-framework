# Build reference

> **Path note (2026-12-20).** Paths in this document that are marked *pre-extraction path; not in this checkout* no longer exist here. Other paths may predate the repository split. Current layout: [`../research/REPOSITORY_LAYOUT.md`](../research/REPOSITORY_LAYOUT.md); current pins: [`../research/EXTRACTED_REPOSITORIES.md`](../research/EXTRACTED_REPOSITORIES.md); open gaps: [`../research/DOCUMENTATION_GAP_REGISTER.md`](../research/DOCUMENTATION_GAP_REGISTER.md).

## JAR Variants

| JAR | Contents | Entry point | Use case |
|-----|----------|-------------|---------|
| `prf.jar` | Strict framework library from the `framework` profile view | None (non-runnable) | Consume PRF as a library |
| `prf-runnable.jar` | Framework, CLI bootstrapper, and packaged resources | `resolver-sim.cli-bootstrap` / `resolver-sim.cli.main` | Run the PRF CLI without Sew |
| `prf-runner-sew-<version>-uber.jar` | Framework, externally sourced Sew implementation, supported corpus, benchmarks, suites, and CLI | `resolver-sim.cli.main` | Sew scenario and benchmark execution |

## Building

```bash
bb build:prf
bb build:prf-runnable
bb build:sew
# or: bb build
```

Outputs are `target/prf.jar`, `target/prf-runnable.jar`, and
`target/prf-runner-sew-<version>-uber.jar`.

`prf.jar` is a library and must not be invoked with `java -jar`. The runnable
variants carry the CLI `Main-Class` contract. The Sew variant resolves its
protocol implementation from the immutable `:with-sew` dependency set rather
than from an in-repository `protocols_src/resolver_sim/protocols/sew` *(pre-extraction path; not in this checkout)* tree.

## Portable Usage

The full `prf-runner-sew` JAR includes the supported Sew corpus as classpath
resources. It runs from any directory and does **not** require:
- A git repository
- Source code checkout
- Scenario/benchmark/concept files on the filesystem

```bash
# List available packaged benchmarks (works anywhere)
java -jar prf-runner-sew-0.1.0-uber.jar benchmark list

# Run a packaged benchmark into an exact fresh bundle root
java -jar prf-runner-sew-0.1.0-uber.jar \
  run-benchmark force-authorisation-custody-v1 \
  --run-root ./runs/benchmark

# Run an external scenario input into an exact fresh bundle root
java -jar prf-runner-sew-0.1.0-uber.jar \
  run-scenario /absolute/path/scenario.edn \
  --run-root ./runs/scenario
```

### External/experimental concepts and packs

Use explicit external inputs where supported, always with a distinct
`--run-root`. Do not use the legacy `--output` export path as a bundle root.

## Resource path scheme

Classpath resource paths used for JAR portability:

- `resource:evaluation/benchmarks/registry.edn` — benchmark pack registry
- `resource:evaluation/benchmarks/scoring/*.edn` — scoring rule definitions
- `resource:evaluation/benchmarks/concepts/*.edn` — benchmark-local concepts
- `resource:concepts/registry.edn` — pinned concept bundle registry
- `resource:concepts/definitions/*.edn` — concept definitions from the pinned package
- `resource:concepts/mappings/*.edn` — shared and protocol-specific concept mappings
- `resource:evaluation/suites/prf-reference-v1/manifest.edn` — PRF reference suite (the Sew-owned `reference-validation-v1` lives in the Sew repository)
- `resource:config/evidence.json` — evidence chain configuration

The scenario directory `*scenario-dir*` defaults to `evaluation/scenarios/edn` (bare
filesystem path). The `evaluation/scenarios/` directory is included in `:paths` and in
the JAR build (`scripts/build.clj`), so the same set of files serves both
development and packaged use — no separate `resources/scenarios/` *(pre-extraction path; not in this checkout)* copy
is needed.

External paths use `file:` prefix or bare filesystem paths. The resolution
order for bare paths is: filesystem first, classpath second.

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Success |
| 1 | Generic error or benchmark failure |
| 2 | Unknown benchmark ID |
| 3 | Missing concept reference |
| 4 | Missing scenario file |
| 5 | Invalid parameters |
| 6 | Duplicate conflicting registries |
