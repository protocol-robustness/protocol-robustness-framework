# EAS-11 paired policy sweep plan

`policy-sweep-plan.edn` pins the original fixed-100/no-bonus policy, paired
workload and initial-state roots, seed schedule, one-variable comparisons and
metrics. It includes the no-bond control and separates obligations from
realized payments.

`resolver-sim.research.epochs/run-policy-sweep` executes one paired change at a
time through the existing parameter-sweep and seeded epoch APIs. Repeat it for
each declared seed and retain each returned history through the caller's
existing persistence callback.

The plan is not yet executed as an end-to-end EAS experiment. The no-bond
control needs an admitted policy path that does not invoke the positive-bond
kernel. No policy outcome or incentive effect is asserted here.
