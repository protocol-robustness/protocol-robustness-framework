# Research combination and completion reference

See the [researcher guide](../../../../docs/research/RESEARCH_COMBINATION_AND_COMPLETION.md)
for the operation model and supported requirement types.

This reference drives the existing `research combine`, `research complete`,
and `research verify` CLI entry points against the archived, independently
verified EAS-08 benchmark package. It does not use EAS-specific test helpers to
construct combination or completion results.

## Prepare the package

The benchmark archive and its SHA-256, semantic root, invariant outcomes, and
verification notes are recorded in
[`evaluation/benchmarks/archived/eas-08-rcc-invariant-run-2026-12-11/README.md`](../../../../evaluation/benchmarks/archived/eas-08-rcc-invariant-run-2026-12-11/README.md).
Extract it to the path committed by the input files:

```sh
mkdir -p /tmp/eas08-rcc-invariant-run-final
tar -xzf evaluation/benchmarks/archived/eas-08-rcc-invariant-run-2026-12-11/benchmark-run.tar.gz \
  -C /tmp/eas08-rcc-invariant-run-final
```

The package index contains absolute paths, so this reference uses that exact
extraction path. The archive README gives the expected archive checksum and
semantic bundle root.

## Run through the public CLI

From the repository root:

```sh
bin/prf research combine \
  --input examples/researcher-incentive/eas-08/rcc/reference/combine-partial-input.edn \
  --output /tmp/rcc-combination-partial.edn

bin/prf research complete \
  --input examples/researcher-incentive/eas-08/rcc/reference/complete-partial-input.edn \
  --output /tmp/rcc-completion-partial.edn

bin/prf research combine \
  --input examples/researcher-incentive/eas-08/rcc/reference/combine-complete-input.edn \
  --output /tmp/rcc-combination-complete.edn

bin/prf research complete \
  --input examples/researcher-incentive/eas-08/rcc/reference/combine-complete-input.edn \
  --output /tmp/rcc-completion-complete.edn

bin/prf research verify \
  --input examples/researcher-incentive/eas-08/rcc/reference/verify-combination-input.edn

bin/prf research verify \
  --input examples/researcher-incentive/eas-08/rcc/reference/verify-completion-input.edn
```

The partial input selects one execution from the committed plan. Completion
must report `:incomplete` and outstanding scenario requirements. The full input
selects all twelve executions; it produces twelve source rows for eleven
unique scenarios. The frozen definition requires all eleven scenario
evaluations, evaluation of the final-state invariant and two negative-control
invariants, and verification of the first execution. Completion reports
`:complete` with subject assessment `:violations-found`, because the
restricted-capital control records two invariant violations. The archived
package verifier runs during combination and independent verification
recomputes the combination or completion from the same package inputs and
trust context.

The output files under `reference/` are retained expected artifacts and inputs.
The `/tmp` output files above are disposable reproductions. Completion does not
ratify the research, qualify a protocol for production, or establish invariant
satisfaction when no verified invariant rows exist.

The retained [`progress-comparison-input.edn`](reference/progress-comparison-input.edn)
and [`progress-comparison.edn`](reference/progress-comparison.edn) reproduce a
partial-to-full comparison through `research diff`. It independently verifies
both sides, then reports eleven added execution sources, the negative-control
scenario and its two invariant violations, changed coverage, and resolved
outstanding requirements. The report is rooted and `research verify`
independently reproduces it. The qualification script tampers a disposable copy
of the benchmark package to confirm `research combine`, `research complete`,
and `research verify` retain each execution-root reference as `:invalid`
without granting completion credit. It also includes the rooted differential
as a source through `research combine`, then verifies the resulting combination
through `research verify`.

Run the qualification script to exercise the public commands plus
duplicate-source, caller-flag, mismatched-package-root, nested-overlap in both
source orders, progress-comparison, tampered-package, and counterexample-
omission cases. The last case removes verified `:violated` rows, recomputes the
combination root, and confirms that `research verify` rejects the edited
projection against the independently rederived package results. Set
`RCC_OUTPUT_ROOT` to retain generated packages, inputs, and outputs:

```sh
RCC_OUTPUT_ROOT=/tmp/rcc-eas08-qualification-scope-bound \
  bash examples/researcher-incentive/eas-08/rcc/qualify-reference.sh
```

The same qualification freezes an additional `:comparison-verified`
requirement, recomputes partial and full combinations through the normal
`research combine` command, derives a rooted differential through
`research diff`, then confirms
`research complete` credits that comparison root. It also adds an explicit
`:invariant-holds` requirement for the persisted final-state invariant and
independently verifies that completion. These are local synthetic reference
results; the comparison is partial-to-full progress and is not the requested
protected-versus-FCFS baseline study.

## Current scope and gaps

The registered adapter resolves benchmark run packages and derives scenario
results through the existing benchmark package verifier. It also normalizes
the framework runner's explicit `:invariant-results` from each execution
summary. Eleven executions evaluate the research protocol's final-state
invariant; the deliberate restricted-capital control persists two failed
invariant results. The rooted analysis-comparison API can be included as a
comparison input and independently rederived through `research combine`; it
checks RCC definition, subject, revision and scope bindings, but does not verify
source-analysis provenance. The qualification script also supplies the rooted
partial-to-full differential as a comparison input, and confirms that the
existing `:comparison-verified` requirement machinery can credit it. The
retained full-completion example itself has no comparison requirement. The invariant-evaluation
requirements are credited from verified execution summaries; they require
evaluation, not that the invariant holds. The standard retained full-completion
artifact does not include an invariant-holds requirement; the qualification
script separately proves one against the passing persisted rows.

## RCC-05 withdrawal and partial-recovery workflow

Run [`qualify-rcc-05.sh`](qualify-rcc-05.sh) for the protected withdrawal
reference. It runs the registered EAS-08 benchmark through
`bin/prf run-benchmark`, runs the recovery scenario through
`bin/prf run-scenario`, verifies both packages, and uses normal
`research combine`, `research complete`, and `research verify` commands. The
retained archive and exact roots are documented in
[`README-eas-08-rcc-05-withdrawal-reference-2026-12-12.md`](../../../../evaluation/benchmarks/archived/README-eas-08-rcc-05-withdrawal-reference-2026-12-12.md).

The benchmark result contains all six FCFS/protected order rows and passing
native invariant results for pool conservation, protected order independence,
and FCFS order sensitivity. The separately persisted recovery scenario records
10 recovered units, allocated Alice 5, Bob 3 and Carol 2, and proves the same
recovery ID does not credit the pool twice. Completion moves from 7/8 with only
the recovery package outstanding to 8/8 after adding that verified scenario
package. The complete research outcome is `:violations-found` because the
EAS-08 package retains its deliberate negative control.

This comparison is bounded to one research protocol and one committed case.
FCFS and protected allocations are separate policy records in the persisted
comparison, and the runner verifies their six-order behavior. It does not
establish independent implementations, a cross-revision `research diff`, or
real-funds movement. Source/dependency closure and other open RCC/SIM
acceptance items remain open.

The ordinary `yield-v1` scenario entry point also exercises the existing
FCFS batch-withdrawal and pro-rata shared-withdrawal operations against identical
two-owner deposits and 60% liquidity. The retained source fixtures are in
[`scenarios/`](scenarios/), and their verified bundles are archived in
[`EAS-08 RCC scope-bound withdrawal reference evidence`](../../../../evaluation/benchmarks/archived/README-eas-08-rcc-withdrawal-scope-bound-2026-12-12.md).
The FCFS ledger records 1,000 filled for Alice, 200 filled for Bob and 800
deferred; pro-rata records 600 filled and 400 deferred per owner. This is
reproducible scenario evidence, not a rooted research differential. The
existing independent semantic admission path now reconstructs rowless
waterfall decisions as well as pro-rata decisions; the withdrawal-ledger
invariant checks the coordinated FCFS pool and row totals.

The ordinary `research combine` and `research complete` commands also accept
these single-scenario run packages through the existing scenario verifier and
run-package index. The qualification builds one frozen study from the two
scenario IDs, combines both verified bundles, completes both scenario
requirements, and independently reproduces the persisted combination and
completion through `research verify`. The source adapter binds the protocol
revision declared by the registered extension and includes the package root
in its method binding. Each scenario input also commits its `:research/scope/root`,
which the adapter checks against the frozen definition before accepting the
package. Current RCC verifier roots bind the source implementation and resolved
dependencies used for rederivation, but they do not attest that the original
benchmark run invoked that code. Archived RCC inputs created with the earlier
symbolic implementation roots are historical and must be regenerated under
the current implementation-root contract before their research artifacts can
be independently reproduced against it.

The persisted combination input, combination, completion and independent
verification inputs are in [`reference/`](reference/). They now bind the
scope-bound packages retained in
[`eas-08-rcc-withdrawal-reference-scope-bound-2026-12-12.tar.gz`](../../../../evaluation/benchmarks/archived/eas-08-rcc-withdrawal-reference-scope-bound-2026-12-12.tar.gz).
The prior 2026-12-11 scenario bundles predate the committed scope field and
remain historical evidence for the earlier adapter behavior.

This is a local synthetic reference run. It does not close the EAS acceptance
gaps or establish execution-time protocol attestation, production behavior, or
the broader SIM-R04 acceptance criteria recorded in the EAS reconciliation.
