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
| `eas-09-strategy-reference-2026-12-13/` | local synthetic reference evidence | Ordinary CLI runs of bounded honest and spam challenge scenarios; see the archive README for run identities, hashes, and limits. |
| `eas-10-coalition-reference-2026-12-13/` | local synthetic reference evidence | Ordinary CLI coalition replay; see the archive README for run identity, hashes, and limits. |
| `eas-11-higher-bond-reference-2026-12-13/` | local synthetic reference evidence | Ordinary CLI 200-unit challenge replay; see the archive README for run identity, hashes, and limits. |
| `eas-11-no-bond-reference-2026-12-13/` | local synthetic reference evidence | Ordinary CLI zero-bond lifecycle with explicit no-bond state, unchanged balances, and persisted invariants. |
| `eas-11-invalid-bond-rejection-2026-12-13/` | local synthetic negative control | Sealed ordinary-CLI package whose single invalid transition is rejected and leaves state unchanged; the scenario outcome is pass, not semantic failure. |
| `eas-08-reference-run-2026-12-11/` | local synthetic reference evidence | Retained canonical benchmark package for `prf-core/researcher-withdrawal-challenge-v1`; see its README for roots, verification, and scope limits. |
| `eas-08-rcc-withdrawal-reference-scope-bound-2026-12-12.tar.gz` | local synthetic reference evidence | Fresh scope-bound FCFS/pro-rata packages and regenerated RCC scenario-run inputs and outputs; see `README-eas-08-rcc-withdrawal-scope-bound-2026-12-12.md`. |
| `eas-08-rcc-05-withdrawal-reference-scope-bound-2026-12-12.tar.gz` | local synthetic reference evidence | Fresh RCC-05 benchmark and scope-bound recovery workflow; see `README-eas-08-rcc-05-scope-bound-2026-12-12.md`. |

## Policy

To archive material:
1. Place under `archived/<descriptive-name>/`.
2. Include a brief README explaining origin and migration path.
3. Reference a replacement only when an equivalent current manifest exists; otherwise state that no replacement is registered.
4. Add an exclusion note to `benchmarks/README.md` if adding a new directory.
