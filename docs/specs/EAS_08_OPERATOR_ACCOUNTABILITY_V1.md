# EAS-08 — Minimal operator accountability and disposition (V1)

Status: implemented and exercised in simulation. Not independently qualified.
A stored determination is evidence of a simulated evaluation. It asserts no
independent adjudication and no production authority.

## 1. Decision

Withdrawal completion, operator availability, operator accountability and
economic disposition are independent dimensions. A successful owner
self-service fallback demonstrates withdrawal liveness under the declared
assumptions. It is not an input to the accountability evaluator, so it can
neither establish operator performance nor excuse operator failure.

## 2. Components

| Piece | Where |
|---|---|
| Evaluator, artifacts, verification | `research/operator_accountability.clj` (pure, no I/O) |
| Actions, invariants, public state | `protocols/research_withdrawal.clj` |
| Scenarios | `examples/researcher-incentive/eas-08/withdrawal-operator-*.edn` |
| Suite | `:eas-08-operator-accountability` |
| Tests | `research/operator_accountability_test.clj` |

Application semantics live in the research namespace and the research adapter.
The generic replay kernel and the simulate wrapper are unchanged.

## 3. Policy (`[:protocol-params :operator-accountability-policy]`)

Every key is required. An absent rule is never defaulted into a verdict.

| Key | Meaning |
|---|---|
| `:operator` | Operator identity (agent id) the obligation binds |
| `:obligation` | Declared obligation (keyword) |
| `:deadline` | Service deadline |
| `:breach-rule` | `:missed-deadline` is the only supported rule |
| `:recognised-exceptions` | Exception kinds the policy recognises |
| `:disposition-by-outcome` | Maps each of the four outcomes to `:none`, `:record-only` or `:pending` |

When an `:operator-liveness-policy` is also declared its deadline must equal
the accountability deadline. A mismatch rejects the disposition.

## 4. Actions

| Action | Effect |
|---|---|
| `research-operator-service-observe` | Operator reports `:served` at the event time |
| `research-operator-exception-admit` | Admits an exception claim: kind, window, evidence root |
| `research-operator-disposition` | Evaluates, binds and records the determination and its disposition |

Evidence closes at the determination: later observations or claims are
rejected (`:research-operator-determination-final`). A second disposition is
rejected (`:research-operator-disposition-already-recorded`) and changes
nothing. The existing `research-withdrawal-operator-timeout` action is
untouched. Its `:research/operator-service` record is read as the `:unavailable`
observation when the disposition is recorded.

## 5. Evaluation (first match wins)

| Condition | Outcome | Reason |
|---|---|---|
| served at or before the deadline | fulfilled | `:served-within-deadline` |
| no observed miss | undetermined | `:no-service-evidence` |
| an applicable recognised exception | excused | `:recognised-exception-applies` |
| a recognised exception without readable evidence | undetermined | `:exception-evidence-insufficient` |
| otherwise | breach-established | `:deadline-missed-without-exception` |

A miss is an `:unavailable` observation at or after the deadline, or a
`:served` observation after it. An exception applies when it names this
operator, its kind is recognised, its window covers the deadline and its
evidence root is a valid sha256 reference. A recognised kind or window that does
not apply is ignored. A claim that applies except for missing evidence leaves
the outcome undetermined.

## 6. Binding and verification

The determination is a canonical artifact (`operator-accountability-determination.v1`).
Its root commits to the operator, obligation, deadline, policy root, outcome,
reason, the sorted roots of every observation and exception claim, the
evaluation time, and the flags `:independent-adjudication? false` and
`:production-authority? false`. The disposition
(`operator-disposition.v1`) commits to the determination root and the policy
root, and always carries `:economic-effect? false`.

`verify` re-derives both artifacts from the stored policy and evidence and
compares them with what was stored. Altered policy, observation, claim, root,
outcome or disposition fails. It runs on every step as the invariants
`:operator-determination-bound` and `:operator-disposition-consistent`. Both are
reported as checked only once a determination exists. A scenario that requires
them and never determines accountability is `:not-evaluated` and does not
qualify. A transition that replaces a recorded determination is a violation
(`:operator-determination-immutable`).

## 7. Exposure

The determination, disposition, policy root and evidence are in the world, in
transition evidence (`:operator/disposition-recorded`) and in the public
projection under `:research/operator-accountability`. Worlds without a
determination are unchanged, so the six-event scenario and every other existing
scenario replay as before.

## 8. Not included

No slashing, compensation, staking, bond settlement or ledger. No general
operator framework or inference engine. The disposition records a status only.

## 9. Semantic findings

1. **`interactions/accountability-outcome` was not reused.** It requires an
   accepted responsibility with a signed decision history, takes a pre-set
   `:evidence/conclusion` rather than applying a rule, and has no excused
   state. The new evaluator keeps its vocabulary where it fits (fulfilled,
   breached → breach-established, unresolved → undetermined) and its rule that no
   consequence follows from the outcome. A later iteration could bind the
   determination to a signed responsibility consent. That needs the operator's
   key and a decision on who may sign.
2. **Unavailability is not independently evidenced.** The existing timeout
   transition stores no evidence root, and the preserved scenario has none. The
   determination is therefore as strong as that record. Alternative: extend the
   timeout action to take an observation root. That changes the preserved
   scenario's parameters.
3. **Service is operator-reported.** `:fulfilled` rests on the operator's own
   `research-operator-service-observe`. Alternative: require attestation by an
   owner or an independent observer.
4. **The deadline is declared twice** (liveness and accountability policies).
   Equality is enforced rather than merging the policies, to leave the existing
   policy shape alone.
5. **CLI sealing is unverified.** The `ordinary-scenario-command-*` tests fail at
   baseline because `resolver_sim/io/scenario_runner.clj` is missing, so the new
   scenarios are verified through replay and the strict collection runner only.
