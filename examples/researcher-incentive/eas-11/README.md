# EAS-11 paired policy sweep plan

`policy-sweep-plan.edn` pins the original fixed-100/no-bonus policy, paired workload and initial-state roots, seed schedule, one-variable comparisons and metrics. It includes the no-bond control and separates obligations from realized payments.

`resolver-sim.research.epochs/run-policy-sweep` executes one paired change at a time through the existing parameter-sweep and seeded epoch APIs. Repeat it for each declared seed and retain each returned history through the caller's existing persistence callback.

The registered `higher-bond-challenge.edn` case exercises the existing `research-v1` scenario path with an explicit 200-unit bond. The research bond adapter accepts positive policy amounts and delegates custody and disposition to the shared appeal-bond kernel; the default remains 100. The persisted single-scenario replay passed, refunded the 200-unit bond, reconciled challenger balances as 500/300/500, recorded `protocol_id: research-v1`, and kept all eight lifecycle invariants true. The public verdict records the semantic outcome directly without a protocol-specific mapping.

The run is retained in [the EAS-11 archive](../../../evaluation/benchmarks/archived/eas-11-higher-bond-reference-2026-12-13/README.md), including the archive SHA-256 and extraction path needed to review path-bound evidence.

This is one policy point, not the planned paired EAS-11 sweep. The no-bond control still lacks explicit no-bond lifecycle semantics. The reward-eligibility, stronger-independence, and pending-challenge comparisons have not been executed as paired multi-seed experiments. No policy effect or incentive hypothesis is asserted.
