# EAS-08 RCC invariant reference package

This retained local package was produced by the registered
`prf-core/researcher-withdrawal-challenge-v1` benchmark using the ordinary
`bin/prf run-benchmark` entry point after connecting the research protocol's
existing single-state invariant check to the benchmark runner capability.

## Identity and verification

- Semantic bundle root: `f6ecb13668f994d236ea9f2da0b41f386fda58524b5c42cb65c060b214da707b`.
- Archive SHA-256: `b53ab6cdd74453b2729608866256a894fc77be7f7a28769d61cd7a5b7a7cd271`.
- Benchmark outcome: `:passed`; the 12 registered executions are retained.
- Final-state invariant: 11 executions report
  `:invariant/research-withdrawal-final-state :pass`.
- The deliberate restricted-capital negative control reports the two observed
  violations `:settlement-accounting-invalid` and
  `:settlement-transition-invalid` as `:fail` in its execution summary.
- `bin/prf verify-benchmark` passes for the completed package.

The package has `completion.json :semantic_status "fail"` because the
restricted-capital negative control deliberately violates those invariants.
This is retained evidence of an evaluated counterexample, not an all-checks-pass
or production qualification claim.

To reproduce package verification, extract to the absolute root used by its
package index:

```sh
mkdir -p /tmp/eas08-rcc-invariant-run-final
tar -xzf evaluation/benchmarks/archived/eas-08-rcc-invariant-run-2026-12-11/benchmark-run.tar.gz \
  -C /tmp/eas08-rcc-invariant-run-final
bin/prf verify-benchmark --run-root /tmp/eas08-rcc-invariant-run-final
```

This is local synthetic evidence. It does not close SIM-R04 source/dependency
closure or establish production deployment, identity, or real-funds behavior.
