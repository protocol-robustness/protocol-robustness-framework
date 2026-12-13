# RCC-05 scope-bound withdrawal reference (historical trust pins)

This archive retains a fresh RCC-05 qualification after scenario packages were
bound to the frozen research scope. It includes the EAS-08 benchmark package,
the scope-bound partial-recovery scenario package, all 7/8 and 8/8 combination
and completion inputs and outputs, logs, and independent verification inputs.

Archive SHA-256:

```text
1b4c620e4bed56f2c15f88af9250433e349045698dae587ec3ecf04f1885c4f8
```

Package roots:

- Benchmark: `sha256:679fc3a30b5aebf5c9ad25b85b4169fac0dc936f2cae496ffb5b7908eea14f17`
- Recovery scenario: `sha256:a7295579fcc4c5b004c200e95ce8d0e44294de9780b5b66a4db8279aa2633825`
- Research definition: `sha256:0dd1a6d7b958ceab684346d4406e65f3bcf1833a45cbc19ea4b86e35fe79d6f3`
- 7/8 combination: `sha256:f77e32d3e9947a5bff923a2014f27e7faab4a4abc99c78819105534b429ac27d`
- 7/8 completion: `sha256:d2a042d5bacf6d4ae9817a4840afac817044c0a0a7e5fa692f4a2be87557bd42`
- 8/8 combination: `sha256:028eb9fdb12ba6033c096dc82cea8eb30bb88f0c0ab85e58a9d36033d861c30a`
- 8/8 completion: `sha256:e5a689f9ae84b6412502b59c21d2b654c73608117ec52135e7dfcaae86a3ac6b`

The recovery input snapshot commits
`sha256:6c727e9e3f88a29a5cad195fb11079b3e2fd2ae5238ef4fc863a7270b798cd97`,
the same scope root as the frozen definition. The benchmark has 14 passed
executions across 13 unique scenarios; its overall conclusion is `fail` because
the restricted-capital negative control deliberately violates accounting
invariants. Completion moves from 7/8 with only the recovery package
outstanding to 8/8, with subject assessment `:violations-found`.

This archive predates implementation-root v2. Its benchmark and scenario
packages remain package artifacts, but its research trust contexts contain the
older symbolic implementation roots. Current `research verify` rederives the
implementation root from the source and dependency closure and therefore will
reject those historical trust contexts. The archived combinations and
completions are not current source-closure evidence.

Extract to `/tmp` to restore the absolute paths recorded in package manifests,
then verify the benchmark and scenario packages:

```sh
tar -xzf evaluation/benchmarks/archived/eas-08-rcc-05-withdrawal-reference-scope-bound-2026-12-12.tar.gz -C /tmp
bin/prf verify-benchmark --run-root /tmp/eas08-rcc05-reference-run-scope-20261212/benchmark
bin/prf verify-scenario --run-root /tmp/eas08-rcc05-reference-run-scope-20261212/recovery
```

The ordinary workflow can be regenerated with
`RCC05_OUTPUT_ROOT=/tmp/<fresh-root> bash examples/researcher-incentive/eas-08/rcc/qualify-rcc-05.sh`.
This is local synthetic evidence, not production qualification. The scope root
is a committed declaration and does not establish that it semantically covers
the research question. A fresh RCC-05 run and retained archive using
implementation-root v2 remain pending; no qualification was run for that
change.
