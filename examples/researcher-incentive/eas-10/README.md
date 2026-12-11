# EAS-10 coalition reference case

`coalition-case.edn` declares a bounded reciprocal-review witness with hidden
common control, balanced peer transfers, and separate reward obligation,
realized reward, bond refund, forfeiture, held capital, costs and modeled net
payoff. Participant-visible relationship data is separate from evaluator
ground truth.

The executable projections are in `resolver-sim.research.coalitions`. They
reuse the existing contextual independence and researcher payoff functions,
and use the existing incentive deviation-domain contract only when workload
and incentive-model roots are supplied. A known verified conflict returns
`:not-independent`; withholding the relationship returns
`:independence-unknown`, never `:independent`. The coalition total excludes
internal transfers and does not count refunds or obligations as profit.

This is a declared single-trace accounting witness. It does not yet execute
reciprocal approval, adjudication and reward proposals through a complete
scenario replay, and it does not discover concealed relationships.
