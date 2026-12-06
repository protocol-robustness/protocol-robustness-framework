# PRF Researcher Independence V1

## Relating, Relationships, Independent Participation and Accountability

**Status:** Proposed implementation contract

**Suggested location:** `docs/specs/PRF_RESEARCHER_INDEPENDENCE_V1.md`

### 1. Objective

Establish a minimal, reusable foundation for defining, recording and evaluating researcher relationships and contextual independence.

The implementation shall enable applications to distinguish independent participation from collaboration, common control, conflicting economic interests and unresolved independence.

Initial consumers:

- Research acceptance and ratification.
- Researcher finding challenges.
- Application-specific appeal bonds.
- Researcher reward eligibility.
- Acceptance of accountability.
- Researcher incentive simulation and adversarial modelling.

The implementation shall reuse the existing PRF participant assurance and review governance contracts.

### 2. Definitions

**Relating**

The act of establishing, declaring, observing or referencing a relationship between identified subjects.

Relating may occur through an interaction, a signed declaration, an observed dependency or an accepted determination.

**Relationship**

An identified association between two or more subjects, with defined semantics, scope, provenance and applicable evidence.

**Researcher relationship**

A relationship involving researchers, their principals, organisations, contributions, economic interests or research responsibilities.

**Independence**

A contextual property describing whether participants satisfy the applicable independence requirements for a specified activity.

Independence is not synonymous with anonymity, identity distinctness, disagreement or absence of known relationships.

**Independent participation**

Participation that satisfies the applicable independence policy and other eligibility requirements for a specified role and activity.

**Conflict of interest**

A relationship or interest that may compromise, or is prohibited from influencing, the performance of a specified responsibility under the applicable policy.

**Collaboration**

Researchers working together toward a shared objective. Collaboration is not inherently prohibited and does not automatically imply a conflict of interest.

### 3. Implementation principles

- Reuse existing concept and relationship conventions.
- Preserve existing participant assurance semantics.
- Preserve existing governed independence outcomes.
- Distinguish facts, declarations, observations and determinations.
- Evaluate independence within an explicit scope.
- Do not infer real-world independence from distinct keys or participant identities.
- Do not infer independence from missing relationship records.
- Do not prohibit collaboration generally.
- Keep relationship information and sensitive supporting evidence subject to existing disclosure policies.
- Introduce no general-purpose social graph or identity service.

### 4. Existing implementation reuse

The following remain authoritative:

- Participant assurance for distinctness and reproduction provenance.
- Review governance for governed principals, independence groups and review constitution.
- Review rounds for participation context.
- Ratification for contribution evaluation.
- Research acceptance for claim decisions.
- Research incentives for reward eligibility and obligations.
- Existing canonical hashing and evidence references.

V1 shall introduce only the missing relationship representation and contextual evaluation functionality.

Existing canonical identities and historical artifacts must remain unchanged.

### 5. Relationship subjects

Relationship subjects may include:

- Researcher identity.
- Governed principal.
- Organisation or independently referenced entity.
- Research finding.
- Research assignment.
- Research contribution.
- Economic interest.
- Application-specific responsibility.

Use existing subject identities and canonical references.

Do not introduce a competing researcher identity namespace or identity registry.

Anonymous and pseudonymous researchers must remain supported where permitted by application policy.

### 6. Relationship types

The initial vocabulary shall support a small set of semantically distinct relationships.

Identity and control:

- Same principal.
- Common control.
- Organisational affiliation.

Research activity:

- Collaboration.
- Co-authorship.
- Contribution to.
- Reproduction of.
- Challenge of.
- Approval of.

Economic interests:

- Funding.
- Shared economic interest.
- Economic dependency.

Responsibility:

- Delegation.
- Acceptance of accountability.
- Adjudication responsibility.

The implementation should reference existing normative concept identities where available.

New concepts shall be introduced only where necessary, with explicit definitions and relevant invariants.

### 7. Relationship semantics

Each relationship type must identify:

- Permitted subject types.
- Whether it is directional or symmetric.
- Applicable scope.
- What evidence can establish it.
- Whether it has a validity period.
- Relevant application consequences, where determined by policy.

For example:

Common control is symmetric for independence evaluation.

Funding is directional: one participant funds another.

Challenging a finding is directional: a researcher challenges an identified finding.

Collaboration does not automatically establish common control.

Relationships must not be transitively inferred unless the applicable relationship definition explicitly permits it.

### 8. Relating operations

V1 must support the ability to:

- Declare a relationship.
- Attach supporting evidence.
- Validate a relationship declaration.
- Record an established or disputed relationship determination.
- Reference an existing relationship.
- Supersede or expire a relationship record.
- Evaluate a relevant set of relationships against an independence policy.

A relationship declaration is not automatically an accepted relationship fact.

A participant must not be able to disqualify another researcher merely by declaring an unsupported relationship.

Relationship changes are append-only or represented through explicit successor records.

### 9. Minimum relationship representation

The representation shall identify:

- Relationship type or definition reference.
- Subject references.
- Application or activity scope, where applicable.
- Provenance.
- Supporting evidence references.
- Declaration or determination status.
- Applicable temporal scope.
- Canonical identity.

Avoid introducing an unrestricted graph schema.

A small typed relationship record is sufficient for V1.

### 10. Relationship assurance

The implementation must distinguish:

- Declared relationship.
- Observed relationship.
- Verified relationship.
- Disputed relationship.
- Unresolved relationship.

An observation or declaration must not be upgraded to verified solely because it is signed or content-addressed.

A verified relationship requires the applicable trusted verification or determination process.

Existing participant assurance declarations shall retain their current meanings.

### 11. Independence dimensions

Evaluate applicable independence dimensions separately.

These may include:

- Participant reference distinctness.
- Governed principal distinctness.
- Control independence.
- Organisational independence.
- Economic independence.
- Research contribution independence.
- Implementation artifact distinctness.
- Operator independence.

Not all dimensions are required for every activity.

A researcher may be organisationally related to another researcher while independently reproducing the same experiment.

The implementation must preserve that distinction.

### 12. Contextual independence policy

An application shall identify the independence requirements for a particular role and activity.

Examples:

- Independent reproduction.
- Research finding approval.
- Ratification.
- Challenge adjudication.
- Reward approval.
- Acceptance of accountability.

A policy shall identify:

- Applicable activity.
- Relevant participant roles.
- Required independence dimensions.
- Prohibited relationships.
- Evidence requirements.
- Treatment of unresolved relationships.
- Applicable governance and authority.
- Policy identity and version.

Use existing review governance policy structures wherever sufficient.

Do not introduce a new policy language.

### 13. Independence outcomes

Reuse the existing outcomes:

- Independent.
- Not independent.
- Independence unresolved.

An independence determination must bind the exact:

- Participant or principal references.
- Activity and role context.
- Independence policy.
- Governance snapshot.
- Relationship and evidence basis.

The result establishes independence only within that context and under that policy.

Missing or insufficient evidence shall not be interpreted as independence.

An unresolved result is not a finding of misconduct.

### 14. Independent sets of researchers

Applications must be able to require a minimum number of independently eligible researchers.

A minimum of three independent researchers is the initial reference policy for research ratification requiring collective approval.

The minimum is policy-specific rather than hardcoded into the generic relationship representation.

Three signatures, accounts or researcher references do not necessarily establish three independent researchers.

Where pairwise independence is required, evaluate all required pairs.

The existing governed review constitution evaluator shall be reused for its supported three-member profile.

Broader threshold profiles may reuse the pairwise independence predicate without changing the existing profile's semantics.

### 15. Researcher interaction

Researchers may:

- Collaborate.
- Reproduce findings.
- Challenge findings.
- Approve findings.
- Express dissent.
- Accept accountability.
- Declare or dispute relevant relationships.

These interactions shall preserve attribution and evidence using existing PRF contracts.

An interaction may establish a provenance relationship without establishing organisational or economic independence.

Ordinary agreement or disagreement shall not automatically be interpreted as evidence of independence or collusion.

### 16. Research acceptance an




UPDATE:

# **PRF Researcher Independence V1 — Enhanced**

### **Independence Policy, Relationships and Independent Research Ratification**

I would strengthen `PRF_RESEARCHER_INDEPENDENCE_V1.md` by making **Independence** a reusable normative concept, **Independence Policy** an independently identifiable definition, and **Independent Research Ratification** an executable reference use-case.

This should support not only researcher ratification, but independent verification, reproduction, challenges, resolution, accountability and researcher incentives.

### **Approach**

- Define independence relative to an activity, subject, relationship and applicable policy.
- Integrate independence evaluation directly into existing researcher ratification.
- Provide executable examinations of collaboration, conflicts, common control and false independence.

## **1. Important gaps in the existing implementation**

I inspected the PRF research implementation at revision `dfb2ec69`.

| Existing component                                                                                                                                                                                                     | Current capability                                                  | Gap                                                              |
| ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------- | ---------------------------------------------------------------- |
| [Participant assurance](https://github.com/protocol-robustness/protocol-robustness-framework/blob/dfb2ec695b893e46c0edf9607f53319630c9d0de/src/resolver_sim/research/participant_assurance.clj?utm_source=chatgpt.com) | Distinguishes participant references and implementation artifacts   | Real-world independence remains unestablished                    |
| [Review governance](https://github.com/protocol-robustness/protocol-robustness-framework/blob/dfb2ec695b893e46c0edf9607f53319630c9d0de/src/resolver_sim/benchmark/review_governance.clj?utm_source=chatgpt.com)        | Independence groups, principal identities and basis references      | Limited contextual relationship evaluation                       |
| [Research ratification](https://github.com/protocol-robustness/protocol-robustness-framework/blob/dfb2ec695b893e46c0edf9607f53319630c9d0de/src/resolver_sim/research/ratification.clj?utm_source=chatgpt.com)          | Eligible principals, signed contributions and acceptance thresholds | Policy does not explicitly bind a contextual independence policy |

The existing participant-assurance implementation correctly distinguishes declared assertions from established facts. This must be preserved.

However, the existing review-governance independence predicate principally compares independence groups and checks the presence of basis roots. The presence of a well-formed root is not, by itself, verification of the evidence behind it.

The enhancement should connect these existing components rather than create a separate independence engine.

## **2. Architectural structure**

**Relating**

How actors interact

**Relationships**

Established connections and dependencies

**Independence**

Reusable normative concept

## **Independence Policy**

Permitted relationships · Prohibited conflicts · Evidence requirements · Scope

**Independence evaluation**

Independent · Not independent · Unresolved

Independent reproduction

Independent research ratification

Independent challenge resolution

Independent qualification

Plain text:

```
Relating + Relationships
  -> Independence concept
     -> Independence policy
        -> Independence evaluation
           -> Independent reproduction
           -> Independent research ratification
           -> Independent challenge resolution
           -> Independent qualification
```

The independence policy becomes a reusable dependency of each application manifest.

# **3. Independence as a normative concept**

**Concept:** `:research/independence`

Independence is the property of an actor, activity or contribution being sufficiently free from specified relationships, influence, control or dependencies to satisfy an applicable independence policy.

Independence is not an intrinsic, permanent property of a researcher.

A researcher may be independent when examining one application but not independent when examining another.

## **3.1 Types of independence**

| Concept                     | Meaning                                                         |
| --------------------------- | --------------------------------------------------------------- |
| Principal independence      | Different independently controlled principals                   |
| Organisational independence | Absence of prohibited common organisational control             |
| Financial independence      | Absence of disqualifying economic interests                     |
| Research independence       | Absence of prohibited involvement in the finding being examined |
| Methodological independence | Independently developed or selected examination methods         |
| Implementation independence | Absence of prohibited shared implementation dependencies        |
| Execution independence      | Independent execution and reproduction                          |
| Decision independence       | Absence of prohibited influence over decisions                  |
| Resolution independence     | Absence of conflicts when resolving challenges                  |
| Evidence independence       | Evidence is not merely duplicated from a common source          |

These dimensions must remain distinguishable.

For example, two independent researchers can use the same implementation to reproduce a result. That can establish independent execution, but not independent implementation conformance.

Similarly, two independently developed implementations may have been executed by the same researcher. That establishes something different again.

## **3.2 Independence evaluation**

Conceptually:

```
(independence
  subject
  activity
  participants
  independence-policy
  relationship-evidence)
```

The result must reuse the existing status vocabulary.

| Result                     | Meaning                                                    |
| -------------------------- | ---------------------------------------------------------- |
| `:independent`             | Independence established under the exact applicable policy |
| `:not-independent`         | A disqualifying relationship or condition is established   |
| `:independence-unresolved` | Insufficient or conflicting evidence                       |

An absence of disclosed conflicts must not automatically establish independence.

# **4. Independence Policy V1**

The independence policy should be a separately publishable, versioned and ratifiable PRF definition.

Different organisations may adopt different independence policies without modifying PRF Core.

## **4.1 Example policy**

The following is a proposed human-readable authoring representation.

```
independence-policy:
  id: prf/independent-research
  version: 1

  applies-to:
    - research-reproduction
    - research-qualification
    - research-ratification
    - challenge-resolution

  require:
    - authenticated-principal
    - verified-membership
    - relationship-disclosure
    - established-independence-basis

  prohibit:
    - self-review
    - duplicate-principal
    - common-control
    - direct-material-financial-conflict
    - authorship-of-reviewed-finding
    - outcome-contingent-influence

  permit:
    - unrelated-previous-collaboration
    - disclosed-public-research-funding
    - shared-public-research-materials
    - use-of-common-portable-specification

  unresolved:
    treatment: ineligible-for-independent-quorum

  evidence:
    authenticated: required
    scope-binding: required
    cutoff-binding: required

  challenges:
    permitted: true
    material-unresolved-conflict: blocks-acceptance
```

The canonical representation must commit the policy's exact semantics, authority and version.

## **4.2 Independence and acceptance policies**

These should remain separate definitions.

| Independence policy                         | Acceptance policy                                     |
| ------------------------------------------- | ----------------------------------------------------- |
| Determines who qualifies as independent     | Determines how many qualifying approvals are required |
| Defines prohibited relationships            | Defines treatment of dissent                          |
| Establishes evidence requirements           | Defines challenge and closure requirements            |
| Evaluates independence of a selected cohort | Determines whether consensus has been reached         |

For example:

```
acceptance-policy:
  minimum-independent-approvals: 3
  independence-policy-root: sha256:INDEPENDENCE_POLICY

  dissent:
    permitted: true
    retain: true

  challenges:
    unresolved-material-challenges: prohibited
```

An organisation could increase its required approval threshold from three to five without redefining independence.

It could also strengthen its independence policy while retaining the same approval threshold.

Both changes produce new committed acceptance contexts.

# **5. Relating and relationships**

Relationships should be treated as explicit, independently examinable inputs rather than permanent labels attached to researchers.

## **5.1 Relationship types**

| Relationship                  | Example                                               |
| ----------------------------- | ----------------------------------------------------- |
| `:authored`                   | Researcher authored a finding                         |
| `:implemented`                | Researcher implemented the candidate                  |
| `:collaborates-with`          | Researchers collaborate on a defined activity         |
| `:employed-by`                | Researcher works for an organisation                  |
| `:controlled-by`              | Principal is controlled by another principal          |
| `:funded-by`                  | Research activity receives funding                    |
| `:financial-interest-in`      | Researcher has an economic interest                   |
| `:depends-on`                 | Evidence or implementation relies on another artifact |
| `:reviews`                    | Researcher evaluates a finding                        |
| `:challenges`                 | Researcher challenges another contribution            |
| `:resolves`                   | Researcher resolves a challenge                       |
| `:accepts-accountability-for` | Researcher accepts responsibility for a decision      |

Relationship assertions require evidence and applicable authority. A relationship being declared does not establish that it is true.

## **5.2 Contextual relationships**

```
relationship:
  subject: researcher/alice
  relation: collaborates-with
  object: researcher/bob

  scope:
    research-subject: sha256:SUBJECT
    activity: allocation-verification

  evidence-root: sha256:EVIDENCE
  assertion-authority-root: sha256:AUTHORITY
  observation-cutoff-root: sha256:CUTOFF
```

The same relationship may be permitted in one activity and prohibited in another.

## **5.3 Collaboration should not automatically disqualify independence**

**Alice**

Previous collaboration

**Bob**

**Permitted**

Previous collaboration on unrelated research

**Disqualified**

Joint authorship of the finding being independently reviewed

Plain text: Alice and Bob may collaborate on one project while remaining eligible to conduct independent research on an unrelated subject, provided the applicable policy and other independence requirements are satisfied.

PRF should encourage successful collaboration without allowing collaboration to masquerade as independent corroboration.

# **6. Independent Research Ratification**

**Use-case:** `:research/independent-research-ratification`

This should become a foundational PRF reference use-case alongside Establish Consensus, Protected Withdrawal and Is Available.

## **6.1 Required roles**

| Role                   | Responsibility                                 |
| ---------------------- | ---------------------------------------------- |
| Research author        | Produces the original finding                  |
| Independent researcher | Examines the finding                           |
| Independent reproducer | Reproduces the relevant result                 |
| Challenger             | Submits counterarguments or counterexamples    |
| Independent resolver   | Evaluates disputed findings                    |
| Ratifier               | Makes an authenticated acceptance decision     |
| Policy authority       | Establishes applicable acceptance requirements |
| Membership authority   | Establishes eligible principals                |

These are activity-relative roles.

A researcher may act as an author in one investigation and an independent reviewer in another.

## **6.2 Ratification lifecycle**

1

**Define research subject**

Exact claim, candidate, evidence and method

2

**Establish policy**

Independence, membership and acceptance requirements

3

**Constitute independent review cohort**

Evaluate eligibility, relationships and conflicts

4

**Conduct research**

Reproduction, examination and counterexamples

5

**Submit authenticated decisions**

Approvals, dissent and challenges

6

**Resolve material challenges**

Independent disposition and remediation

7

**Re-evaluate independence**

Confirm applicable eligibility and evidence

8

**Establish consensus**

Count qualifying independent approvals

9

**Ratify**

Produce independently verifiable acceptance

10

**Reassess applicability**

Handle subsequent discoveries and changes

The review cohort and applicable relationship evidence must be frozen at a defined cutoff. Changes to the cohort require an explicitly governed successor constitution or review round.

This prevents the ratification producer from retrospectively selecting a convenient subset of reviewers to obtain a passing result.

## **6.3 Ratification conditions**

Independent research ratification requires all mandatory conditions of the adopted policy.

\\[ R = E \land I \land Q \land C \land A \\]

Where:

| Symbol  | Condition                                             |
| ------- | ----------------------------------------------------- |
| \\(E\\) | Authenticated, eligible contributions                 |
| \\(I\\) | Independence established under the applicable policy  |
| \\(Q\\) | Required independent approval threshold               |
| \\(C\\) | Required challenge dispositions established           |
| \\(A\\) | All other mandatory acceptance requirements satisfied |

Scientific correctness and methodological verification remain independently examinable propositions. Ratification does not turn a false conclusion into a true one.

# **7. Executable examination — Independent ratification**

Consider a research finding relating to multi-actor settlement and rounding.

Three independent researchers are required to approve the finding.

The following interactive example demonstrates how different relationships and evidence conditions affect ratification.

## **Independent research ratification laboratory**

Illustrative policy evaluator · Three approvals submitted · Three independent approvals required

Alice authored the finding being reviewed

Alice and Bob share prohibited common control

Bob is an additional identity of Alice

Carol's independence evidence is unresolved

Alice and Bob previously collaborated on unrelated research

A material challenge remains unresolved

Submitted approvals

# **3**

Illustrative independent count

# **3 / 3**

**Alice**

Eligible

**Bob**

Eligible

**Carol**

Eligible

## **Ratification permitted**

All modelled mandatory conditions satisfied.

Reset examinationThis educational model assumes all unaffected evidence is valid. It is not the actual PRF ratification evaluator. Production evaluation must reject or reconstitute a conflicting cohort according to policy.

This is a useful public demonstration because it makes the difference between three signatures and three independent approvals immediately understandable.

# **8. Independent research ratification manifest**

The enhanced researcher-independence specification should include a complete manifest reference example.

```
manifest: prf/independent-research-ratification
version: 1
profile: research

concepts:
  - relating
  - relationship
  - independence
  - independent-researcher
  - independent-reproduction
  - accountability
  - consensus
  - ratification

use-cases:
  - establish-independence
  - independently-examine
  - establish-consensus
  - independent-research-ratification

policies:
  independence: research-independence-v1
  membership: researcher-membership-v1
  acceptance: research-acceptance-v1
  challenges: research-challenge-v1
  appeal-bond: researcher-appeal-bond-v1

capabilities:
  - verify-principal-identity
  - evaluate-relationships
  - evaluate-independence
  - verify-research-evidence
  - reproduce-research
  - evaluate-contributions
  - resolve-challenges
  - evaluate-consensus
  - derive-ratification

invariants:
  - no-duplicate-principal-counting
  - no-prohibited-self-review
  - established-independence-required
  - exact-research-subject-binding
  - independent-approval-threshold
  - preserve-dissent
  - challenge-completeness
  - accountable-decisions

examinations:
  - independence-examination
  - collaboration-examination
  - common-control-examination
  - financial-conflict-examination
  - independent-reproduction-examination
  - adversarial-ratification-examination
```

The sealed EDN manifest must bind exact definition, policy, capability and examination roots rather than rely on these symbolic names.

# **9. Independence evaluation evidence**

One important addition is a reusable independence assessment, produced by the existing independence evaluator or a narrow extension of it.

Illustrative representation:

```
independence-assessment:
  policy-root: sha256:POLICY
  subject-root: sha256:SUBJECT
  activity: research-ratification
  review-round-root: sha256:ROUND

  governance-root: sha256:GOVERNANCE
  relationship-evidence-root: sha256:RELATIONSHIPS
  evidence-cutoff-root: sha256:CUTOFF

  participants:
    - alice
    - bob
    - carol

  evaluations:
    - pair: [alice, bob]
      status: independent

    - pair: [alice, carol]
      status: independent

    - pair: [bob, carol]
      status: independent

  result: independent
```

In addition to pairwise evaluation, the assessment must establish each participant's independence relative to the research subject, the author, relevant financial interests and any other actors specified by policy.

Pairwise independence alone is insufficient.

For three researchers, the three pairwise relationships and all applicable subject-relative conflicts must be evaluated.

## **9.1 Ratification binding**

The canonical ratification context must commit to:

| Identity                       | Purpose                              |
| ------------------------------ | ------------------------------------ |
| Research subject root          | Exact proposition or candidate       |
| Research evidence root         | Material being examined              |
| Review round root              | Exact contribution scope             |
| Independence policy root       | Applicable independence semantics    |
| Independence assessment root   | Verified contextual independence     |
| Governance and membership root | Eligible principals and key bindings |
| Acceptance policy root         | Required consensus                   |
| Challenge disposition root     | Required resolution of objections    |
| Contribution roots             | Authenticated researcher decisions   |

Reuse `researcher-decision.v2` and the existing ratification implementation.

If the current ratification policy schema cannot bind these requirements safely, introduce a narrow versioned policy extension or authenticated adoption artifact. Existing historical `research-ratification.v1` commitments must not be reinterpreted.

# **10. Independence of research methods and implementations**

This deserves particular attention for PRF's technical research.

For example, three researchers examine the multi-actor settlement rounding counterexample.

| Researcher | Method                                   | Evidence established                                 |
| ---------- | ---------------------------------------- | ---------------------------------------------------- |
| Alice      | Existing Clojure allocator               | Reference execution                                  |
| Bob        | Independently reruns Clojure allocator   | Independent execution, subject to actor independence |
| Carol      | Independently implemented Rust allocator | Potential independent implementation conformance     |
| David      | Examines Solidity execution              | Contract-level behaviour, within the observed scope  |

The independence policy should specify which types of corroboration are required.

```
reproduction-policy:
  minimum-independent-researchers: 3

  implementation:
    minimum-independent-implementations: 2
    common-normative-specification: permitted
    shared-allocation-implementation: prohibited

  require:
    - exact-input-binding
    - implementation-provenance
    - retained-execution-evidence
    - reproducible-results
```

This complements the existing PRF independent-implementation approach: Clojure and Rust implementations can share the normative portable contract without sharing the implementation being examined.

### **AI-assisted research**

AI-assisted researchers and agents should disclose relevant common dependencies, including shared operators, models, generated implementations and evidence sources.

Three AI agents operated by one principal must not automatically qualify as three independent researchers.

Multiple agent executions may nevertheless provide useful execution diversity and counterexample discovery.

# **11. Independence, appeal bonds and incentives**

The application-specific appeal bond provides a mechanism for challenging independence claims as well as scientific findings.

A researcher could challenge whether another researcher:

- Has an undisclosed material conflict.
- Is controlled by another ratifier.
- Has falsely claimed independent reproduction.
- Has copied an implementation presented as independent.
- Has misrepresented the provenance of evidence.

**Independence assertion**

Researcher is eligible for independent ratification

**Bonded challenge**

Authenticated counterclaim and supporting evidence

**Independent resolution**

Upheld

Reassess independence and acceptance

Inconclusive

Apply unresolved-evidence policy

Dismissed

Apply applicable disposition policy

Plain text: Independence assertion → Bonded challenge → Independent resolution → Upheld, inconclusive or dismissed → Applicable independence and economic consequences.

Bond disposition must remain governed by the application-specific appeal-bond policy. An unsuccessful but reasonable challenge should not automatically be treated as malicious, and inconclusive evidence should not automatically result in slashing.

A bounded bond requirement, appropriate exceptions and independent adjudication should prevent the mechanism from becoming a barrier to legitimate reporting of conflicts.

## **11.1 Researcher incentives**

PRF should explicitly examine independence between researchers and the sources of their economic rewards.

| Incentive                            | Independence consideration                                 |
| ------------------------------------ | ---------------------------------------------------------- |
| Fixed research payment               | May be permitted when disclosed                            |
| Payment for valid counterexamples    | Potentially aligned with rigorous research                 |
| Payment only for positive approval   | Creates outcome-contingent conflict                        |
| Shared researcher reward pool        | Examine collusion and reciprocal approval                  |
| Appeal-bond rewards                  | Examine challenge farming                                  |
| Payment controlled by reviewed party | Examine influence over decisions                           |
| Pro-rata research rewards            | Examine participant splitting and duplicated contributions |

The Economic and Assurance Simulator should investigate these behaviours.

# **12. Executable independence examinations**

The following fixtures should be included in the existing research and simulation infrastructure.

| ID     | Examination                                                  | Expected result under reference policy                           |
| ------ | ------------------------------------------------------------ | ---------------------------------------------------------------- |
| RI-E01 | Three authenticated independent researchers                  | Eligible cohort                                                  |
| RI-E02 | Three keys controlled by one researcher                      | Insufficient independence                                        |
| RI-E03 | Researchers under prohibited common control                  | Cannot count as independently constituted cohort                 |
| RI-E04 | Researcher reviews their own implementation                  | Disqualified for that independent-review activity                |
| RI-E05 | Joint authors independently review their own finding         | Disqualified                                                     |
| RI-E06 | Previous unrelated collaboration                             | Permitted if other requirements hold                             |
| RI-E07 | Disclosed fixed research grant                               | Evaluate funding policy                                          |
| RI-E08 | Payment contingent on approval                               | Disqualified under reference policy                              |
| RI-E09 | Unknown independence evidence                                | Independence unresolved                                          |
| RI-E10 | Conflicting relationship assertions                          | Unresolved or disqualified according to verified evidence        |
| RI-E11 | Duplicate reproduction artifacts                             | No additional independent execution established                  |
| RI-E12 | Separate researchers use same implementation                 | Execution independence distinct from implementation independence |
| RI-E13 | Independent Clojure and Rust implementations                 | Evaluate independent implementation provenance                   |
| RI-E14 | Multiple AI agents under one operator                        | No additional independent principals established                 |
| RI-E15 | Material challenge to reviewer independence                  | Acceptance blocked pending disposition                           |
| RI-E16 | Researcher changes organisation                              | Reassess current applicability                                   |
| RI-E17 | Independence policy changes after ratification               | Historical ratification retained; successor assessment required  |
| RI-E18 | Same evidence accepted under two different policies          | Separate policy-relative outcomes                                |
| RI-E19 | Reciprocal approval arrangement                              | Evaluate collusion and prohibited influence                      |
| RI-E20 | Researcher fragments identities to increase pro-rata rewards | Reject or constrain under principal and reward policy            |

### **Example examination fixture**

```
examination:
  id: research/common-control

  subject: independent-research-ratification

  baseline:
    researchers: [alice, bob, carol]
    independent-approvals: 3

  variation:
    relationship:
      subject: alice
      relation: common-control
      object: bob

  expected:
    cohort-independence: not-independent
    ratification-permitted: false
```

The actual executable examination must derive the result from the policy, authenticated relationships, contributions and governance artifacts.

It must not simply compare against a fixture containing a prewritten success flag.

These examinations should use the same benchmark, simulation and counterexample infrastructure as the multi-actor settlement rounding examples.

# **13. Additional normative concepts**

I would review the existing 50-concept catalogue for the following concepts before adding any new definitions.

| Candidate concept        | Purpose                                                            |
| ------------------------ | ------------------------------------------------------------------ |
| Relating                 | Contextual interaction                                             |
| Relationship             | Established association                                            |
| Independence             | Policy-relative freedom from prohibited dependencies               |
| Independent researcher   | Researcher satisfying contextual independence                      |
| Independent examination  | Examination performed independently                                |
| Independent reproduction | Reproduction satisfying its applicable independence policy         |
| Independent consensus    | Agreement among independently eligible principals                  |
| Independent resolution   | Resolution under conflict restrictions                             |
| Independent ratification | Acceptance under independence requirements                         |
| Successful collaboration | Collaboration satisfying defined outcome requirements              |
| Successful challenge     | Challenge establishing its proposition under applicable evaluation |
| Conflict of interest     | Relationship potentially compromising independence                 |
| Accountability           | Attributable acceptance of responsibility                          |
| Corroboration            | Supporting evidence without necessarily establishing proof         |

Only genuinely missing concepts should be added to a successor catalogue.

The existing generated `ConceptCatalogueV1.sol` must not be modified in place in a way that changes its historical commitment.

# **14. Implementation work**

I would extend the existing researcher independence work rather than establish another project.

| ID    | Deliverable                                                         |
| ----- | ------------------------------------------------------------------- |
| RI-01 | Freeze Independence and Relationship normative definitions          |
| RI-02 | Define the versioned independence-policy contract                   |
| RI-03 | Extend existing governance and participant-assurance evaluation     |
| RI-04 | Bind contextual independence into existing research ratification    |
| RI-05 | Define Independent Research Ratification as a use-case and manifest |
| RI-06 | Add executable independence examinations and counterexamples        |
| RI-07 | Integrate appeal-bond challenges and researcher incentives          |
| RI-08 | Independently qualify the reference application                     |

### **Existing Linear work to reuse**

| Task                                                                                                      | Required enhancement                                  |
| --------------------------------------------------------------------------------------------------------- | ----------------------------------------------------- |
| [EAS-02 — PRO-262](https://linear.app/protocol-robustness-framework/issue/PRO-262?utm_source=chatgpt.com) | Relationship and independence policy evaluation       |
| [EAS-05 — PRO-265](https://linear.app/protocol-robustness-framework/issue/PRO-265?utm_source=chatgpt.com) | Enforce independent ratification requirements         |
| [EAS-07 — PRO-267](https://linear.app/protocol-robustness-framework/issue/PRO-267?utm_source=chatgpt.com) | Executable examinations and adversarial qualification |
| [NCF-07 — PRO-245](https://linear.app/protocol-robustness-framework/issue/PRO-245?utm_source=chatgpt.com) | Independent organisational policy ratification        |
| [RLC-06 — PRO-222](https://linear.app/protocol-robustness-framework/issue/PRO-222?utm_source=chatgpt.com) | Independence-aware resolution closure                 |
| [RLC-07 — PRO-223](https://linear.app/protocol-robustness-framework/issue/PRO-223?utm_source=chatgpt.com) | Current independence and applicability reassessment   |

Do not duplicate these tasks. Extend their implementation and acceptance criteria where necessary.

# **15. Architectural significance**

The enhanced architecture provides a reusable accountability foundation.

**Independent actors**

Identity, relationships and conflicts

**Independent activities**

Research, examination and reproduction

**Independent decisions**

Approval, dissent and challenges

**Independent consensus**

Agreement under a defined policy

**Independent ratification**

Verifiable acceptance

**Accountability**

Responsibility, incentives and enforceable consequences

Plain text: Independent actors → Independent activities → Independent decisions → Independent consensus → Independent ratification → Accountability.

**The compelling opportunity is to make the independence of research itself subject to research.**

PRF would enable researchers to examine not only whether a financial mechanism works, but whether the processes used to investigate, challenge, reproduce and ultimately accept that mechanism are robust.

## **Assumptions and limitations**

- The minimum of three independent approvals is a reference application policy, not a universal PRF requirement.
- Existing governance, participant assurance and ratification components remain authoritative.
- I inspected the relevant source implementations but could not retrieve `PRF_RESEARCHER_INDEPENDENCE_V1.md` at the inspected revision. This is a proposed enhancement grounded in the earlier specification and current accessible implementation.
- The interactive examination is educational; actual PRF examinations have not been implemented or executed in this response.
- No repository or Linear changes have been made.






Minor refinements before implementation
I would make three adjustments to the enhanced independence specification:
- Independence must be reusable beyond researchers, including independent verification, resolution, auditing and regulatory assurance.
- Independence policy must be independently publishable, ratifiable and composable through PRF manifests.
- Independence must be executable and examinable, with explicit counterexamples, relationship evidence and independently reproducible evaluations.


