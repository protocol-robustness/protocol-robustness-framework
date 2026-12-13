# EAS-09 bounded researcher strategies

`scenarios.edn` defines the deterministic RIR-S01–06 strategy set and records
RIR-S08/09 as bounded follow-on cases owned by EAS-10/EAS-12. Strategy
proposals receive a participant projection that excludes oracle labels and
hidden relationship data.

The registered `eas-09-researcher-strategies` suite replays
[honest-challenge.edn](honest-challenge.edn) and
[spam-challenge.edn](spam-challenge.edn) through the generic `research-v1`
adapter. Both run through the shared challenge, signed adjudication,
ratification, and appeal-bond transitions. Under the fixed 100-unit bond and
zero bonus, the honest evidence-backed challenge is upheld and refunded; the
manufactured-evidence challenge is rejected and forfeited to the research
reserve. The modelled payoffs are −17 and −104 units respectively, with bond
principal and reserve accounting reconciled in each trace.
The existing adapter `:strategic-payoff-view` projects each completed result's
net payoff with its replay actor and strategy identity; it does not infer
payoffs from generic replay metrics or include incomplete/invalid workflows. The
retained normal-CLI packages persist bond accounting and invariants, but not that
net-payoff projection, so the −17/−104 figures are not execution evidence in
those archives.

The reward-farming proposal continues to use the existing reward eligibility,
proposal, and obligation APIs; a reward obligation is not a payment. RIR-S01–06
remain bounded strategy fixtures, while only the honest and spam challenge
strategies currently execute the shared lifecycle inside one replay action.
These cases show the stated synthetic assumptions and do not establish that
honest participation is profitable or every spam strategy is unprofitable.

The ordinary CLI runs of the honest and spam cases are retained in the [EAS-09 replay archive](../../../evaluation/benchmarks/archived/eas-09-strategy-reference-2026-12-13/README.md). The archive records the workflow outcomes, bond accounting, invariant results, hashes, and path requirements; it remains bounded synthetic evidence.
