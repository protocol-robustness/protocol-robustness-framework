# RCC-05 EAS-08 withdrawal reference

Historical archive. The current scope-bound rerun is retained in
[`eas-08-rcc-05-withdrawal-reference-scope-bound-2026-12-12.tar.gz`](eas-08-rcc-05-withdrawal-reference-scope-bound-2026-12-12.tar.gz)
with its verification notes in
[`README-eas-08-rcc-05-scope-bound-2026-12-12.md`](README-eas-08-rcc-05-scope-bound-2026-12-12.md).

Both archives predate implementation-root v2. Their scenario and benchmark
packages can still be checked with the package verifiers, but their research
contexts use symbolic implementation roots and are not current source-closure
evidence. Current `research verify` intentionally rejects those old trust
contexts. Rebuilding and requalifying the research artifacts under the current
source/dependency identity remains pending.

This is retained local synthetic evidence for the RCC-05 workflow. The archive
contains the canonical EAS-08 benchmark package, the separately verified
partial-recovery scenario package, and the inputs, outputs, logs, and
independent verification contexts for 7/8 and 8/8 research completion.

## Identity and verification

- Archive: [`eas-08-rcc-05-withdrawal-reference-2026-12-12.tar.gz`](eas-08-rcc-05-withdrawal-reference-2026-12-12.tar.gz)
- Archive SHA-256: `ce8be335e20080ff4cc77a3664b8c2326dfafcdeb19a1185e3a358ec6c17bce7`.
- Benchmark package root: `sha256:159cc71805d436de9652a78be5ac0600a654eeefcb85b6834ce57edb9d7e6623`.
- Recovery scenario package root: `sha256:b654269cd52e75150e555e636bfe6b21da0782cbb398ec0dabe3a408c0e2cf1f`.
- Frozen RCC-05 research definition root: `sha256:a835588540c8de52e226d49dac025648ff02e0c5810cc781609ce1124aeb5461`.
- The benchmark contains 14 passed executions across 13 unique scenarios. Its
  conclusion is `fail` because the registered restricted-capital negative
  control deliberately violates accounting invariants.
- The protected-order execution records all six permutations and passes
  `research-withdrawal-final-state`, order conservation, protected
  order-invariance, and FCFS baseline order-sensitivity invariants.
- Partial combination root: `sha256:83c1c52a92ce40bf452b40b96496e8040f2308e48ed3022cf5e33f618037c336`.
- Partial completion root: `sha256:68134f3e2ba47d3f3ce1cff3fe0830d93b0076c0e96be2c24f788d9b53f89ecc`;
  status `incomplete`, with only `:evidence/partial-recovery-package`
  outstanding.
- Complete combination root: `sha256:cd7d6ad943c8d7824cd3376477e2b58dcede48280e680aec58d07cadb29839fe`.
- Complete completion root: `sha256:455a21253d1f96eb4a45732c50c08ba3e1f9e0e8947711947d5a6470c96c876a`;
  status `complete`, subject assessment `:violations-found`.
- At archive creation, both combinations and completions were independently
  reproduced by `bin/prf research verify`; benchmark and recovery packages
  passed their normal package verifiers. Current source-closure verification
  rejects the archived symbolic trust pins, as described above.

The recovery world records a 10 unit recovery allocated as Alice 5, Bob 3,
Carol 2. Replaying the same recovery ID leaves the total credit at 10. Closing
available cash is 80, restricted capital remains 10, and the recovery
accounting check holds.

## Reproduction

Extract under `/tmp`; the package indices bind these absolute run roots:

```sh
sha256sum evaluation/benchmarks/archived/eas-08-rcc-05-withdrawal-reference-2026-12-12.tar.gz
tar -xzf evaluation/benchmarks/archived/eas-08-rcc-05-withdrawal-reference-2026-12-12.tar.gz -C /tmp
bin/prf verify-benchmark --run-root /tmp/eas08-rcc05-final-benchmark
bin/prf verify-scenario --run-root /tmp/eas08-rcc05-fifth-pass/recovery
```

To execute a fresh workflow through the ordinary CLI entry points, run
[`qualify-rcc-05.sh`](../../../examples/researcher-incentive/eas-08/rcc/qualify-rcc-05.sh).
It preserves its generated run roots, contexts, outputs, and logs under
`/tmp/eas08-rcc05-reference-run` by default. Set `RCC05_OUTPUT_ROOT` to choose
a fresh output root.

These artifacts establish only the registered, bounded, synthetic reference
scope. The all-order baseline comparison and protected allocation run through
the same research protocol and committed case; they do not establish
independence between separately deployed implementations or movement of real
funds. Production qualification and unresolved SIM-R01/02/04/08/09/10 criteria
remain open as documented in
[`PRF_EAS_ACCEPTANCE_RECONCILIATION_V1.md`](../../../docs/specs/PRF_EAS_ACCEPTANCE_RECONCILIATION_V1.md).
