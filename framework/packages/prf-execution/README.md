# PRF Execution

This directory contains the in-tree `prf-execution` source package. Its public
facade is `resolver-sim.execution.api`; checkpoint artifact semantics are in
`resolver-sim.execution.checkpoint`.

The package remains an in-tree candidate and has not been independently
qualified or released. Its local `clj/deps.edn` pins `prf-canonical` by Git
revision, and its source closure no longer depends on host-owned compatibility
hash namespaces. The generic contract binds execution identity, starting basis,
opaque consumer state, semantic dependencies, lineage and recovery evidence. It
compares normalized work projections while leaving persisted lineage
validation to the consumer that owns those checkpoints. It does not own domain
state, coordinator leases, research acceptance, application progression, or
economic settlement.

## Extraction audit

The static namespace require graph is package-local plus the pinned canonical
API: the public facade requires `resolver-sim.execution.checkpoint`; the
contract requires `prf.canonical.hash`, `prf.canonical.reference`, and
`clojure.set`; canonical hashing transitively requires `prf.canonical.codec`.
It has no static dependency on unrelated framework packages or
host-owned compatibility namespaces. The complete graph and ownership split
are recorded in `DEPENDENCIES.edn`.

The source closure can now be resolved independently from this package
directory using the immutable canonical Git revision. The remaining EXE-10
work is to publish and qualify a `prf-execution` artifact; the in-tree package
is not yet a released dependency.

Recovery receipts can include the sorted `:recovery/reexecuted-work-roots`
reported by the applicable executor or coordinator. This optional field is
backward compatible; the execution layer checks that each reference belongs to
the receipt's declared work set, while the consumer establishes the execution
evidence that supports the declaration.

`compare-executions` accepts each consumer projection as a map containing
`:execution/checkpoint-root`, `:execution/checkpoint-binding`, and a sorted
`:execution/work-projection` vector. Each work entry contains a rooted work
identity, one of `:complete`, `:outstanding` or `:conflicting`, and a rooted
result identity when complete. Consumers may supply ordered
`:execution/lineage-roots` with `:execution/lineage-verified? true` only after
validating every persisted predecessor and recovery receipt. The result
distinguishes identity, succession, branching, scope mismatch, conflicts and
incomplete lineage evidence.
