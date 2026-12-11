# Archived Benchmark Material

Material from earlier benchmark experiments, consolidated here for
reference without polluting the canonical `benchmarks/` tree.

**This directory is excluded from the canonical benchmark registry.** Tools
that validate, list, or resolve the benchmark registry (`registry.edn`,
`BENCHMARKS.edn`) must not descend into `archived/`.

## Contents

| Item                          | Classification     | Notes                        |
|-------------------------------|--------------------|------------------------------|
| `dispute-liveness.edn` | legacy prototype | Retained as historical source; its former Sew pack destination is no longer registered. |
| `eas-08-reference-run-2026-12-11/` | local synthetic reference evidence | Retained canonical benchmark package for `prf-core/researcher-withdrawal-challenge-v1`; see its README for roots, verification, and scope limits. |

## Policy

To archive material:
1. Place under `archived/<descriptive-name>/`.
2. Include a brief README explaining origin and migration path.
3. Reference a replacement only when an equivalent current manifest exists; otherwise state that no replacement is registered.
4. Add an exclusion note to `benchmarks/README.md` if adding a new directory.
