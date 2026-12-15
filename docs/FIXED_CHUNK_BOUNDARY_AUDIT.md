# Fixed-chunk boundary audit

**Status:** Point-in-time boundary audit for the benchmark execution and
remote-worker material-distribution seam. The semantic boundaries remain
relevant; it does not claim that a remote transport or placement engine has
been selected or implemented.

## Boundary status

The local runner path is:

```text
derive fixed chunks -> register -> claim -> authorize closed execution
-> shared bounded scheduler -> descriptor-order normalization
-> benchmark-detached-chunk-result.v2 -> verified completion
-> terminalize -> reconcile/reduce/publish
```

The existing PostgreSQL `FixedChunkCoordinator` can now serve this path. On a
retry, the runner resolves accepted chunks, verifies their retained result data,
claims only the exact outstanding chunk IDs, and combines recovered rows with
new rows in frozen plan order. The in-memory coordinator remains available for
single-process runs. This wiring has not yet been demonstrated across an actual
process interruption.

When configured with a checkpoint directory, the PostgreSQL coordinator also
retains linked checkpoint snapshots after successful state transitions. A
locked per-run head points to the latest immutable checkpoint; each successor's
recovery receipt and checkpoint are persisted before the head advances. The
head is a locator only, and the checkpoint loader verifies the full lineage.

The `run-benchmark` and `parallel-benchmark-run` CLI commands can construct
this adapter with `--coordinator postgres`, `DATABASE_URL`, a shared result
store and checkpoint directory, worker ID, and an explicit sensitivity level.
This exposes the existing wiring through normal command dispatch; it does not
demonstrate interruption/restart, stale-worker rejection across live processes,
or resumable canonical `--run-root` publication.

Canonical benchmark roots now also expose `--resume-run-root`. It checks the
persisted run identity and sensitivity profile, requires immutable execution
inputs and an exact frozen-plan match, and reclaims only OS locks whose prior
process is no longer alive. This path is implemented but has not yet been
exercised through an actual interrupted-process recovery.

## Cross-process field classification

### Fixed chunk descriptor

Semantic/content-addressed:

- `:chunk/id`
- `:run-plan/root`
- `:execution-plan/root`
- `:chunk/expected-input-root`
- `:chunk/expected-work-root`
- `:chunk/expected-sensitivity-root`
- ordered `:chunk/execution-ids`
- `:chunk/work-items` (closed plan-entry data; must remain canonical data only)

No functions, atoms, futures, executors, or whole unrestricted plan are present in the derived descriptor.

### Claim

Semantic fields are copied from the registered descriptor. Operational fields are:

- `:run-id`
- `:lease/token`
- `:lease/expires-at`
- `:fence`

The claim map is data-only. The local coordinator's atom-backed state is not part of the claim and must not cross a process boundary.

### Closed execution input

The intended cross-process representation is the resolved ordered execution-entry vector. It must contain canonical descriptors, execution IDs, ordinals, and rooted input material references/identities. It must not contain callbacks, atoms, executor/future objects, or unrestricted plan state.

Current local execution additionally resolves filesystem-backed sources and protocol adapters. Those are local-only implementation details and identify the remaining remote material-distribution seam.

### Detached result

`benchmark-detached-chunk-result.v2` is data-only and content-addressed:

- chunk, run-plan, execution-plan, input, work, and sensitivity roots;
- exact ordered execution IDs;
- aligned staged artifact-manifest roots;
- aligned roots for canonical projections of each complete execution result row;
- derived `:chunk/result-root`;
- derived detached-result root.

The v1 shape remains readable for existing callers, but retained benchmark
results without execution-row roots cannot be reused by the checkpoint recovery
adapter.

Lease, fence, worker, thread, JVM, completion timing, and retry identity are excluded.

### Completion request/result

Completion requests contain run/chunk identity, lease token, fence, and detached result. Tokens/fences are operational; the detached manifest is semantic. Completion results contain outcome/reason/root data only. No local mutable coordinator state or executor object is exposed. The PostgreSQL adapter binds registration to the expected sensitivity, executable distribution, and exact ordered execution IDs; leases and monotonic fences remain coordinator authority.

Recovery currently expects staged artifact directories to remain in the same
output-derived staging location. Before claiming new work, the runner re-hashes
those directories against each retained artifact manifest and stops if they
are missing or changed. The detached result store retains row data and roots,
not a portable copy of every staged file.

## Remaining remote material boundary

Before a remote worker can execute, a future implementation must distribute and independently verify:

```text
claimed chunk
  + immutable executable distribution identity
  + exact protocol/source provenance
  + exact resolved input material
  -> remote execute-chunk!
```

The executable distribution identity must remain distinct from Git/jj source provenance. Sensitivity remains precommitted input to claim/placement authorization; requester preference cannot widen it. At-least-once physical execution is compatible with semantic result identity because completion is fenced and idempotent.

No transport, placement engine, container/runtime choice, telemetry, or incentive mechanism is selected by this audit.
