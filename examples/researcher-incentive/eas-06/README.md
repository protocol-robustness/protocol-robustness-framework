# EAS-06 composition reference

The shared explicit registry at
`examples/researcher-accountability-registry.edn` points to the existing
pro-rata definition, EAS-08 withdrawal use case, and this accountable-withdrawal
composition. The registered application binds the actual pro-rata invocation's
input, output, evidence roots, descriptor, sequence position and continuity.
The application assertion itself does not confer authority.

`framework/src/resolver_sim/research/composition.clj` checks an ordered chain of
outputs created by the owning EAS modules. The registered EAS-08 replay now
executes this composition as its final event, using the allocation,
independent reproduction, settlement, accounting check, challenge disposition,
and successor ratification produced by earlier events. It rejects root
discontinuity, historical economic-root changes, an unreturned valid bond,
missing accounting acceptance, and unresolved successor ratification. It only
reports simulation and evidence continuity; it does not execute payment or
establish external trust.

`concept-bindings.edn` reports the actual maturity of each mapped concept.
Implemented and simulated transitions are distinct from independently pinned
validation and formal ratification. Evidence availability/readability remain
partial; general operator liveness and deployment finality remain unsupported.

The CA-06 companion fixture records explicit consent, contextual reviewer
exclusions, an unknown-independence reviewer who does not count, fulfilled,
breached and unresolved responsibility outcomes, and separately authorized
consequences. Accountability derives no payment, penalty or reputation effect.

WD-15 uses the same research interaction, bonded-challenge, accounting
acceptance and ratification modules. The economic withdrawal record remains
unchanged; the corrected acceptance applies to a successor research subject.
The reference replay validates the five-phase EAS-06 chain from actual module
outputs instead of synthetic phase fixtures. Its fixture signing timestamp is
explicit and stable, allowing independent replay to reproduce and compare the
exact composition evidence root. This timestamp is synthetic and does not
establish a production signing time or authority.
