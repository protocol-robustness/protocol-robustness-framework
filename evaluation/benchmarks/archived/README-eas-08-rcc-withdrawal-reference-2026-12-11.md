# EAS-08 RCC withdrawal reference evidence

Historical archive. The current scope-bound scenario packages and regenerated
research artifacts are retained in
[`eas-08-rcc-withdrawal-reference-scope-bound-2026-12-12.tar.gz`](eas-08-rcc-withdrawal-reference-scope-bound-2026-12-12.tar.gz)
with verification notes in the dated archived README.

This archive retains two normal `yield-v1` single-scenario bundles for the same
two deposits and 60% shared-liquidity condition. The FCFS fixture uses
`yield_withdraw_many`; the comparator fixture uses `yield_withdraw_shared` with
`pro-rata`. Both enter through `bin/prf run-scenario` and pass
`bin/prf verify-scenario`.

Archive SHA-256:

```text
89fcc565405d4a8880e9cf6f35d12ee3ffe96e58da51f8d8f9da35ab159cd9c8
```

Extract to the paths below because run-package manifests and provenance records
include absolute paths from the original run:

```sh
tar -xzf evaluation/benchmarks/archived/eas-08-rcc-withdrawal-reference-2026-12-11.tar.gz -C /tmp
bin/prf verify-scenario --run-root /tmp/rcc-withdrawal-fcfs-v8
bin/prf verify-scenario --run-root /tmp/rcc-withdrawal-prorata-v1
```

The FCFS ledger records a 1,200-unit pool, Alice filled for 1,000, Bob filled
for 200 and deferred for 800. The pro-rata decision records 600 filled and 400
deferred for each owner. Both bundles report a passing `yield-v1` scenario and
persist terminal state, accounting evidence and decision projections.

This is a local synthetic execution comparison, not a rooted RCC differential
or a production qualification. The existing independent semantic admission
path reconstructs the rowless waterfall decision, while the withdrawal-ledger
invariant checks aggregate FCFS pool conservation and row totals. Both bundles
establish unsigned pre-assurance canonical integrity only.

## Research combination and completion

The scenario packages and combination roots described in this section are
historical. These packages predate the committed scope field and cannot be
combined under the current adapter. The current inputs and outputs were
regenerated from scope-bound packages and are retained in
[`eas-08-rcc-withdrawal-reference-scope-bound-2026-12-12.tar.gz`](eas-08-rcc-withdrawal-reference-scope-bound-2026-12-12.tar.gz);
see [`README-eas-08-rcc-withdrawal-scope-bound-2026-12-12.md`](README-eas-08-rcc-withdrawal-scope-bound-2026-12-12.md)
for current roots and reproduction commands. Neither set of artifacts proves
protocol source/dependency closure or qualifies production behavior.
