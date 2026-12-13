# EAS-10 coalition reference case

`coalition-case.edn` is also a normal `research-v1` scenario. Its replay records
two reciprocal approval proposals, two reward-farming submissions, a 20-unit
peer transfer, and a final assessment as six ordered transitions. The
participant strategy views omit hidden-control and oracle data.

The replay uses `research.interactions` to append rooted interaction records,
the existing researcher-reward eligibility API to reject both reward attempts
for the verified conflict, and `research.coalitions` to evaluate independence
and reconcile peer transfers. The known verified relationship returns
`:not-independent`; omitting it from the validator view returns
`:independence-unknown`, never `:independent`. No reward obligation or payment
is created. The replay-derived coalition net is −30 synthetic units after
15 investigation cost, 5 operating cost, and 10 bond forfeiture; the internal
20-unit transfer cancels from coalition net.

The pre-existing `:coalition-input` remains a separate declared payoff
accounting example for the focused coalition function. It is not used to derive
the replay payoff. This bounded witness does not reconstruct signed
ratification because the verified conflict blocks review, execute a reward
payment, or discover concealed relationships. It makes no universal
coalition-resistance claim.
