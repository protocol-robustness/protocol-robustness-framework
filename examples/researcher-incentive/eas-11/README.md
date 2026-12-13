# EAS-11 paired policy sweep plan

`policy-sweep-plan.edn` pins the original fixed-100/no-bonus policy, paired workload and initial-state roots, seed schedule, one-variable comparisons and metrics. It includes the no-bond control and separates obligations from realized payments.

`resolver-sim.research.epochs/run-policy-sweep` executes one paired change at a time through the existing parameter-sweep and seeded epoch APIs. Repeat it for each declared seed and retain each returned history through the caller's existing persistence callback.

The registered `higher-bond-challenge.edn` case exercises the existing `research-v1` scenario path with an explicit 200-unit bond. The research bond adapter accepts positive policy amounts and delegates custody and disposition to the shared appeal-bond kernel; the default remains 100. The persisted single-scenario replay passed, refunded the 200-unit bond, reconciled challenger balances as 500/300/500, recorded `protocol_id: research-v1`, and kept all eight lifecycle invariants true. The public verdict records the semantic outcome directly without a protocol-specific mapping.

The run is retained in [the EAS-11 archive](../../../evaluation/benchmarks/archived/eas-11-higher-bond-reference-2026-12-13/README.md), including the archive SHA-256 and extraction path needed to review path-bound evidence.

The higher-bond and no-bond cases are separate reference points, not the planned paired EAS-11 sweep. The no-bond case now has explicit not-required status, no settlement, unchanged challenger balance, and persisted lifecycle invariants. The no-bond successful and rejected paths are both retained, but they are not paired multi-seed experiments. The reward-eligibility, stronger-independence, pending-challenge, and complete policy-sweep comparisons remain unexecuted. No policy effect or incentive hypothesis is asserted.


The no-bond lifecycle runs are retained in the [EAS-11 no-bond archive](../../../evaluation/benchmarks/archived/eas-11-no-bond-reference-2026-12-13/README.md).
