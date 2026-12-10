# EAS-08 withdrawal reference

`examples/researcher-accountability-registry.edn` explicitly registers the
pro-rata reference, the withdrawal use case and the accountable-withdrawal
composition. The withdrawal concept reuses the pro-rata allocation capability
and binds its supported sequence step to that capability. It identifies unsupported
settlement and operator-liveness mappings instead of implying execution.

`cases.edn` records WD-01–15 coverage status. The deterministic model in
`framework/src/resolver_sim/research/withdrawal.clj` compares equal requests
and opening capital under all six claimant orders. The FCFS baseline is
synthetic. Protected 35/21/14 allocation is computed with the existing exact
largest-remainder primitive. Retained local evidence remains independently
pinned in EAS-04 and is never relabelled as synthetic or deployed evidence.

The model preserves the distinction between 30 units of initially unmet
requests and funded outstanding liability. Fixed entitlements never grow
during recovery. Rolling residual recovery requires an explicit profile,
recovery ID, and once-only credit. WD-13 remains unsupported. WD-15's bonded
challenge and ratification composition is owned by EAS-06.

The bounded split witness reproduces the documented largest-remainder gain:
with weights `[2,1]` and capacity `2`, the first owner receives `1`; splitting
that owner's request into `[1,1,1]` gives the same owner `2`, a one-unit gain.
This is an exact witness for this policy and ordering, not a universal Sybil
resistance conclusion. The model has no chain, payment adapter, concurrency or
operator-liveness guarantee.

The registered `eas-08-withdrawal-challenge` suite includes
[withdrawal-challenge-run.edn](withdrawal-challenge-run.edn) and the deliberate
[restricted-capital negative control](withdrawal-negative-control.edn). The
generic replay integration test calls the registered `research-v1` adapter
through `replay-with-protocol`, writes a full serialized replay result and a
standard evidence registry, verifies the registry hash and all six transitions,
then independently replays the semantic result. A strict suite-runner check
requires the positive workflow to pass and the negative control to halt on its
expected invariant violation. Run the replay test with:

```sh
clojure -M:with-sew:test -e '(require (quote clojure.test) (quote resolver-sim.protocols.research-withdrawal-test)) (clojure.test/run-tests (quote resolver-sim.protocols.research-withdrawal-test))'
```

The saved evidence is local synthetic fixture evidence. The outer scenario
runner's durable diagnostic projection remains intentionally narrower than the
full replay result, and its structured canonical suite publisher does not yet
support this research suite.

Separate JVM invocations with distinct run IDs reproduced the same semantic
root for the completed scenario:
`sha256:332a8c9bf3bf84018df2d0dcf2a526d8b63d3c683a218d6af768c5b6d8ab1733`.
