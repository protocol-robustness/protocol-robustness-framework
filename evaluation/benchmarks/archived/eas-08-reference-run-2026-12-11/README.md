# EAS-08 canonical benchmark reference run

This is the retained canonical run package for the registered
`prf-core/researcher-withdrawal-challenge-v1` benchmark, executed through
`bin/prf run-benchmark` on 2026-12-11. It contains the completion record,
execution plan and index, all execution evidence, benchmark evidence, package
registry, and finalization artifacts.

## Identity and verification

- Benchmark outcome: 12 of 12 executions passed across 11 unique scenarios.
- Semantic bundle root: `eb0f8ccf75dad2e32830e845e4d30df8723fd273a2d026fc5a6db018a71a8134`.
- Completion final reference: `sha256:7e45f4a9705a3d59587071dbb49a5e66e5aa5cc527e87ffcc930908260309312`.
- Archive SHA-256: `24e09a5fa3d75f085164db5ba65c08f34a9599687247c42330706234eb7ee437`.
- Verification: `bin/prf verify-benchmark` passed; `bin/prf benchmark validate --json` reported zero errors.

To inspect or verify the package, extract `benchmark-run.tar.gz` into a clean
`/tmp` directory. The recorded execution index contains absolute artifact paths
under `/tmp/eas08-current-generic-runner-retry`; therefore, for the existing
index paths to resolve, extract the archive under `/tmp` with that exact root
name, then run:

```bash
bin/prf verify-benchmark --run-root /tmp/eas08-current-generic-runner-retry
```

This is a local synthetic reference package, not admitted production evidence.
The package does not close the source/dependency closure limitation recorded
under SIM-R04, nor does it establish production identity, real funds, or
deployment behavior.
