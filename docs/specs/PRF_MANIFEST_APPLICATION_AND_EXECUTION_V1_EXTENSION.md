PRF Manifest Application and Execution V1 — Multi-Actor Settlement Reference-Case Annex

Status: Non-normative reference-case proposal; not an additional implementation contract.
Parent: [PRF Manifest Application and Execution V1](PRF_MANIFEST_APPLICATION_AND_EXECUTION_V1.md).
Related execution contract: [PRF Execution Foundation V1](PRF_EXECUTION_FOUNDATION_V1.md).

This annex records settlement scenarios that can exercise the existing application, allocation, accounting, research-examination and execution-checkpoint machinery. It owns no application-instance schema, settlement lifecycle, allocator, rounding algorithm, examination runner, or checkpoint/recovery contract. The parent application specification owns domain progression and accounting; existing pro-rata contracts own allocation and rounding semantics; the execution foundation owns generic execution checkpoints and recovery. The cases below are illustrative requirements for future fixtures, not adopted schemas or evidence that the cases have been implemented.

Multi-actor settlement is a particularly useful reference application because a mathematically correct allocation does not necessarily produce fair settlement across multiple actors, transactions or recovery rounds.

Rounding provides an excellent example of why PRF needs executable examination, counterexamples and progression-level verification.
Use the cases to identify the application inputs and existing policy references a future fixture must bind. Do not add policy semantics here when they already belong to the allocation or application contracts.
1. Multi-actor settlement case
This case considers multiple contributing parties, beneficiaries, obligations and settlement rounds. It does not prescribe a new settlement contract.
Contributing actorsFunder A
40


Funder B
30




Settlement application
70 units
Allocation policy · Rounding · Restrictions · Authority

Alice
35
of 50 requested

Bob
21
of 30 requested

Carol
14
of 20 requested



Accounting and recovery
70 allocated · 30 unmet · Contribution provenance retained

Plain text: Two funders contribute 40 and 30 unrestricted units. The resulting pool of 70 is allocated across three eligible beneficiaries requesting 100 units, producing entitlements of 35, 21 and 14.

This pooling is permissible only when the applicable funding policy allows it.

The manifest should distinguish actor identity, economic ownership, funding responsibility, beneficiary identity, obligation identity and allocation-row identity. These are not necessarily the same.
2. Rounding as an explicit economic policy
The existing PRF portable allocation specification already requires explicit rounding, tie-breaking and redistribution policies.

There is also an existing allocation rounding test vector.

We should build on these rather than introduce another rounding implementation.

The missing emphasis is on how rounding behaves across settlement composition and progression.
Policy dimension	Required definition
Precision	Exact integer base units
Rounding	Floor, largest remainder or supported alternative
Tie-breaking	Canonical allocation-row identity
Residual	Retained, carried or otherwise explicitly disposed
Aggregation	Whether contributions and claims are combined before allocation
Rounding scope	Per row, beneficiary, obligation, batch or settlement round
Recovery	Independent rounding or cumulative entitlement policy
Restrictions	Which resources can satisfy which obligations

The last four dimensions are particularly important in multi-actor applications.
3. Illustrative examination cases (not executable fixtures)
The cases below give candidate inputs and expected calculations for future fixtures. No runnable rounding script is included in this repository, and these examples are not executions or qualification of PRF.
Examination 1 — Rounding and deterministic tie-breaking
Three actors have equal claims on 10 indivisible units.
Equal-weight settlement
Available units
10



Alice4
+1 remainder unit


Bob3
Base allocation

Carol3
Base allocation


Exact quota per actor	10/3
Floor allocation total	9
Remainder units	1
Final allocation total	10

Conservation satisfied

Illustrative largest-remainder policy. Equal remainders are resolved in fixed A, B, C identity order.
At 10 units, the result is Alice 4, Bob 3 and Carol 3.

Questions to examine:
- Does changing the input ordering change the allocation?
- Is the extra unit allocated according to the committed tie-break policy?
- Can a participant manipulate their allocation identity to gain priority?
- Can another implementation independently reproduce the rounding witness?
The candidate fixture should examine all six input permutations.
Examination 2 — Independent settlement versus pooled settlement
Three funders each contribute one indivisible unit. Three beneficiaries have equal weights.
Pool before allocation
One allocation of 3 unitsAlice

1



Bob

1



Carol

1





Allocate independently
Three allocations of 1 unitAlice

3



Bob

0



Carol

0







Total settled

3 units in both cases


Both results conserve resources. Both correctly apply their respective rounding policies. Yet their economic consequences are substantially different.
Actor	Pooled	Independently rounded
Alice	1	3
Bob	1	0
Carol	1	0

This demonstrates why conservation alone is insufficient to establish settlement fairness.

PRF should enable researchers to examine whether a mechanism is sensitive to funding fragmentation, batching or transaction timing.
Examination 3 — Participant and obligation splitting
Suppose three beneficiaries each have an aggregate weight of 2, and two indivisible units are available.

Alice divides her position into two allocation rows, each with weight 1.
Does splitting an obligation change the outcome?
Original
Three allocation rows
Alice
Weight 2
1

Bob
Weight 2
1

Carol
Weight 2
0



Alice splits
Four allocation rows
Alice 1
Weight 1
0

Alice 2
Weight 1
0

Bob
Weight 2
1

Carol
Weight 2
1




Alice's aggregate weight remains 2, but her realised allocation changes from 1 to 0.
This is not necessarily a defect. It depends on what the application promises.

The examination should determine whether the mechanism is intended to be fair at the level of:
- Individual allocation rows.
- Economic obligations.
- Beneficiaries.
- Beneficial owners.
- Independently controlled actors.
This also relates to researcher independence and incentive mechanisms. Multiple identities do not necessarily represent multiple independent economic interests.
Examination 4 — Additional resources reduce a previously calculated entitlement
This is a particularly valuable adversarial example.

Three beneficiaries have weights of 5, 3 and 1 respectively.

Using largest-remainder rounding:
Allocation monotonicity counterexample
Actor	4 available	5 available	Change
Alice	2	3	+1
Bob	1	2	+1
Carol	1	0	−1


Carol loses one unit
Despite total available resources increasing.


This is a known mathematical property of largest-remainder allocation, commonly called the Alabama paradox.

For protected settlement, the implication is significant.

Suppose Carol has already received her original allocation. Recalculating the entire distribution when new resources arrive would imply a negative incremental entitlement for Carol.

An application cannot simply assume that:
Recovery allocation =
  Allocation at new capacity
  - Allocation at previous capacity


That difference may contain negative amounts.

Previously realised payments must remain protected. Recovery must use an explicitly defined policy that respects irreversible economic consequences.

PRF should retain this as a canonical counterexample against any unsupported claim of resource monotonicity.
Examination 5 — Withdrawal ordering and rounding
Once entitlements have been calculated and activated, the beneficiary withdrawal order should not cause additional rounding.
Withdrawal order examination
Three beneficiaries · Six possible withdrawal ordersAlice → Bob → Carol

35 / 21 / 14

Alice → Carol → Bob

35 / 21 / 14

Bob → Alice → Carol

35 / 21 / 14

Bob → Carol → Alice

35 / 21 / 14

Carol → Alice → Bob

35 / 21 / 14

Carol → Bob → Alice

35 / 21 / 14


Final settlement

70 units

All six orders produced identical final payments in the educational execution model.
The production examination should additionally exercise failed transfers, retries, concurrent claims and actual contract-level duplicate-claim prevention.

Rounding should occur at the declared allocation boundary, not again whenever a beneficiary consumes an already established integer entitlement.
Examination 6 — Recovery rounding
After the original distribution, additional resources become available.
Actor	Original request	Initially paid	Recovery paid	Outstanding
Alice	50	35	5	10
Bob	30	21	3	6
Carol	20	14	2	4
Total	100	70	10	20

This example uses independent proportional allocation over the remaining eligible obligations, with ten additional unrestricted units.

Further examination variants should include restricted reserves, unequal priority, binding caps, repeated one-unit recoveries and different recovery funding sources.

4. Illustrative manifest references
A settlement manifest should reference the applicable, already-defined policy rather than independently implement rounding semantics. The following YAML is only an authoring sketch; it is not a PRF schema and does not authorize new fields or policies.

Illustrative authoring form:
manifest: prf/multi-actor-settlement
version: 1
profile: application

concepts:
  - conservation
  - pro-rata-fairness
  - settlement
  - partial-fill
  - shortfall
  - rounding
  - deferred-claim

actors:
  roles:
    - funder
    - beneficiary
    - settlement-authority
    - independent-researcher

settlement:
  asset-policy: single-asset-v1
  accounting-unit: integer-base-unit
  allocation-policy: weighted-pro-rata-v1

rounding:
  method: largest-remainder
  tie-break: canonical-row-id
  scope: settlement-batch

  residual-policy: unallocated
  funding-aggregation: pool-compatible-funds

  recovery-policy: parent-relative-outstanding-claims

examination:
  - conservation
  - rounding-correctness
  - input-order-independence
  - actor-splitting-sensitivity
  - funding-fragmentation-sensitivity
  - resource-monotonicity
  - withdrawal-order-independence
  - recovery-conservation


The sealed manifest must bind exact policy and definition roots. This YAML is an authoring view, not an adopted PRF schema.

Importantly, an examination does not have to conclude that every property holds.

A manifest could explicitly declare that resource monotonicity is not guaranteed by its selected allocation policy, while still requiring researchers to investigate and quantify that behaviour.
5. Mapping cases to existing examination machinery
These cases can be represented using existing research definitions, scenario execution, benchmark measures and comparison machinery. This section does not define a new examination artifact or execution capability.

An examination is a defined procedure for investigating a property, behaviour or claim against exact application definitions and circumstances.
Component	Responsibility
Examination definition	What is being investigated
Subject	Exact manifest, mechanism or application
Baseline	Reference behaviour
Variation	What changes between executions
Evaluator	How results are measured
Expected property	Requirement or research hypothesis
Counterexample	Concrete input demonstrating a failure
Evidence	Reproducible execution and calculation records
Conclusion	Scoped interpretation of the findings

Example examination definition
examination:
  id: settlement/resource-monotonicity
  subject: multi-actor-settlement
  baseline:
    available: 4
    weights: [5, 3, 1]

  variations:
    available: [4, 5, 6, 7, 8, 9]

  measure:
    id: beneficiary-allocation-change

  hypothesis:
    increasing-resources-never-reduces-allocation

  retain:
    - allocation-witness
    - baseline-result
    - candidate-result
    - counterexamples


A research examination of this kind must report the counterexample when it finds it, even though every underlying allocator execution is mathematically correct.

The fixture author must bind the exact application inputs, existing policy roots and selected measures using their owning contracts. No parallel examination engine is proposed.
6. Rounding examination coverage
ID	Examination	Required evaluation
MSR-01	Exact quota and remainder	Correct integer allocation
MSR-02	Equal remainder	Deterministic tie-breaking
MSR-03	Input permutation	Input-order independence
MSR-04	Funding fragmentation	Difference from pooled allocation
MSR-05	Claim splitting	Difference in beneficiary-level outcomes
MSR-06	Actor identity manipulation	Economic sensitivity
MSR-07	Increasing resources	Monotonicity counterexamples
MSR-08	Withdrawal ordering	Preservation of established entitlements
MSR-09	Repeated recovery	Cumulative rounding effects
MSR-10	Binding caps	Correct redistribution and residuals
MSR-11	Restricted funding	Preservation of resource restrictions
MSR-12	Failed transfer and retry	No duplicate realised effects
MSR-13	Different decimal precisions	Correct unit handling
MSR-14	Multiple assets	Separate accounting and conservation
MSR-15	Cross-implementation execution	Clojure, Rust and Solidity conformance
MSR-16	Independent witness verification	Reproducible rounding and settlement evidence

The six illustrative examinations above are not checked-in executable fixtures and do not establish implementation coverage. They identify candidate cases for a future fixture suite.
7. Optional presentation idea (out of scope)
The following laboratory sketch is a possible presentation of the reference cases. It is not a required PRF interface and does not add a user-facing execution contract.
Proposed PRF examination interfaceMulti-Actor Settlement Laboratory
Examine how different allocation, rounding and settlement policies affect economic outcomes.


Rounding and tie-breaking
Examine indivisible resources


Settlement fragmentation
Compare pooled and independent allocation


Actor splitting
Examine identity-dependent outcomes


Resource monotonicity
Discover mathematical counterexamples


Withdrawal progression
Examine ordering, failure and retry


Recovery accounting
Examine outstanding obligations


Every examination should expose its inputs, selected policy, exact results, witnesses and reproduction procedure.
The public laboratory would demonstrate that PRF is not merely a financial primitive library. It enables researchers to investigate the robustness and economic consequences of combining primitives.
8. Reference-fixture backlog
Work item	Scope
MSR-W01	Map each case to existing aggregation and rounding policy contracts
MSR-W02	Map actor, beneficiary, obligation and allocation-row identities to existing schemas
MSR-W03	Add executable examination fixtures using the existing allocator
MSR-W04	Add multi-round settlement and recovery examinations to the simulator
MSR-W05	Expose witnesses, counterexamples and comparison results
MSR-W06	Integrate examination results into manifest assurance and qualification

These are candidate fixture and verification tasks to attach to existing Manifest Application and Execution (MAE), Economic and Assurance Simulation (EAS), and pro-rata work. They do not create new implementation owners or subsystems. MSR-W01 and MSR-W02 map cases to existing allocation/application policy and identity contracts; MSR-W03–MSR-W06 exercise those contracts through existing entry points. The separate MSR-01–MSR-16 identifiers in Section 6 name examination cases, not implementation tasks.
9. Architectural boundary
This annex adds no architecture. It supplies candidate cases for examining conservation, ordering, fragmentation, identity, rounding and recovery under the contracts owned by the parent application specification, existing allocation specifications, and the execution foundation.
