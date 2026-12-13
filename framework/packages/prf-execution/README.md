# PRF Execution

This directory records the planned `prf-execution` package boundary. Its
in-tree public facade is `resolver-sim.execution.api`; checkpoint artifact
semantics remain in `resolver-sim.execution.checkpoint`.

The package is an in-tree source candidate only. Its implementation still
depends on core canonical hashing and has not been extracted, independently
qualified, or released. The generic contract binds execution identity,
starting basis, opaque consumer state, semantic dependencies, lineage and
recovery evidence. It compares normalized work projections while leaving
persisted lineage validation to the consumer that owns those checkpoints. It
does not own domain state, coordinator leases, research acceptance, application
progression, or economic settlement.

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
