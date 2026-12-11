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

### 16. Research acceptance and
