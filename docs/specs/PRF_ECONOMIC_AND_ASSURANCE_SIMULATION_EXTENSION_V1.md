# PRF Economic and Assurance Simulation Extension V1

**Researcher Appeal Bonds, Forensics, Concepts, Accounting and Ratification**

Status: Proposed implementation contract  
Scope: PRF Foundation — deterministic economic and assurance simulation  
Priority: High  
Inspected integration revision: 12239ad7198dbcb9bcada8e31a0abf29f03f296a

## 1. Approach

- Extend the existing deterministic scenario infrastructure, accounting, evidence, research ratification and use-case capabilities.
- Add only the missing researcher interactions, bonded challenge lifecycle and composition adapters.
- Qualify with a complete forensic investigation of pro-rata allocation and adversarial variants.

## 2. Purpose

PRF SHALL simulate economic robustness (correctness, conservation and declared economic invariants) and assurance robustness (whether the process of investigating, challenging, reproducing, validating, accepting and ratifying economic behavior is robust). It SHALL support researcher interactions, specialised roles and relationships, appeal bonds, forensics and counterexamples, concepts and use cases, accounting statements and progression/recovery, discussion, acceptance, consensus, ratification, and acceptance of accountability in one reproducible environment.

## 3. Existing implementation and reuse

The following integration-revision components are the starting point, not new systems to implement.

| Existing capability | Source | V1 requirement |
|---|---|---|
| Simulation / scenario execution | [sim/engine.clj](../../src/resolver_sim/sim/engine.clj), [scenario/runner.clj](../../src/resolver_sim/scenario/runner.clj) | Reuse scenario runner and result contracts; use simulation engine sweep utilities where appropriate |
| Appeal-bond economics | [DR-C-005](../../scenarios/edn/DR-C-005-appeal-bond-forfeit-reserve.edn), [profile ADR](../architecture/appeal-bond-assurance/DECISION-appeal-bond-profiles.md) | Reuse custody/forfeiture semantics where applicable, not Sew workflow coupling |
| Concepts | [concept registry](../../src/resolver_sim/concepts/registry.clj), [definitions](../../data/concepts) | Reuse registry, bundles and mappings; metadata is not enforcement |
| Use cases | [registry](../../src/resolver_sim/use_cases/registry.clj), [application](../../src/resolver_sim/use_cases/application.clj), [pro-rata example](../../examples/use-cases/pro-rata-allocation) | Reuse explicit loading and rooted ordered capability bindings |
| Research ratification | [implementation](../../src/resolver_sim/research/ratification.clj), [contract](../research/RESEARCH_RATIFICATION_CONTRACT_V1.md) | Reuse exact-target signed contributions and policy evaluator; no operational authority |
| Accounting and subject decisions | [partial-fill review](../../src/resolver_sim/accounting/partial_fill_review.clj), [subject decisions](../../src/resolver_sim/assurance/subject_decisions.clj), [retained V2 fixture](../../examples/partial-fill/accounting-review/evidence-v2), [reductions](../../packages/accounting-reductions) | Reuse accounting derivation, validation and subject-bound decisions |
| Forensics | [forensic graph](../../src/resolver_sim/evidence/forensic_graph.clj) | Reuse typed forensic roles, visibility, gaps and existing canonical DAG |
| Hashing | [canonical hash](../../src/resolver_sim/hash/canonical.clj) | Reuse canonical domain-separated roots and artifact conventions |

The scenario runner provides pure deterministic scenario judgment; the simulation engine provides phase-result, sweep and epoch utilities, not a replacement for the runner. The existing ratification evaluator blocks admitted challenges under policy and rejects duplicate principal contributions in a reconstruction. It does not model bonded challenge resolution or full discussion history. Introduce a thin interaction layer; do not send complete discussion history directly into that evaluator. Existing tests were not executed in preparing this contract; EAS-01 SHALL verify exact reuse seams and pin the implementation baseline.

## 4. Architecture

Existing scenario runner -> economic model + research interaction model -> concept/use-case composition -> existing acceptance/ratification -> existing evidence DAG and artifacts.

Only three substantial additions are expected:

1. Research interaction model: roles, relationships, responsibilities, findings, discussion, challenge history.
2. Research appeal-bond adapter: custody, adjudication, return, forfeiture and accounting.
3. Assurance scenario composition: connect execution, investigation, verification, acceptance and ratification.

Use pure deterministic transitions and existing reporting/execution adapters. No parallel engine, graph, accounting substrate, language or signature system. Prefer small additions to existing ownership boundaries; EAS-01 determines concrete namespaces.

## 5. Participants, roles and relationships

Participants SHALL have stable simulated principal identities. Roles are scoped to activity, not permanent identities: researcher (finding), investigator (evidence), challenger (challenge), reproducer (independent reconstruction), reviewer (evaluate findings and counterexamples), ratifier (formal consensus), policy authority (participation/acceptance policy). Compatible roles may overlap.

Explicit relationships SHALL cover collaborator, common control, authorship, financial interest and declared conflict. For example, an EDN fixture may contain relationship records with :from, :to and :type. Independence is relative to subject, activity, policy and frozen relationship/eligibility basis. Do not automatically disqualify all collaborators for all purposes. Unknown independence is not proof of independence.

Reference policy: no self-review, no duplicate principals, no conflicted adjudication; at least three eligible independent researchers for formal challenge-outcome acceptance and ratification. The three-reviewer threshold is a fixture policy, not newly approved universal governance. Keep eligibility/exclusion reasons and policy/authority roots. Distinct keys alone do not establish independent principals.

## 6. Researcher appeal-bond primitive

A researcher SHALL be able to commit economic value to a formal challenge of another researcher's finding, counterexample or conclusion. Ordinary discussion and counterexample submission remain free.

Lifecycle: submit challenge -> atomically lock bond -> independent review -> valid (return), invalid (forfeit), or inconclusive/unresolved (retain).

| Outcome | Economic effect | Assurance effect |
|---|---|---|
| Valid | Return principal | Reconsider affected finding |
| Invalid | Transfer to declared forfeiture reserve | Finding remains eligible, subject to other checks |
| Inconclusive | Retain held bond | Challenge remains unresolved |
| Duplicate or unauthorized resolution | Reject, no economic state change | No new disposition |
| Insufficient balance or malformed submission | Reject atomically | No admitted bonded challenge |

Failure to prove validity is not itself proof of invalidity. V1 uses one fixed positive integer bond per policy, one declared synthetic asset, no bonus on valid challenges, an explicit forfeited reserve, and retained unresolved obligations. No mandatory staking, dynamic pricing, reward market, appeal hierarchy or Sew-specific workflow. No implicit burn or beneficiary payout.

Bind each challenge to challenger principal, challenged participant, exact subject version, finding, asserted failure, evidence, bond identity, asset, amount, policy and review round. Reject substitution and replay. Resolution requires independently attributable policy-qualified decisions and evidence; use existing validation and canonical decision machinery where applicable. Bond settlement and disposition must be atomic or fail closed; at most one terminal settlement. Do not accept a caller-supplied outcome flag as adjudication. Preserve unsuccessful, rejected and unresolved outcomes and distinguish rejected admission from adjudicated invalidity.

## 7. Forensic simulation

Support two fixture sources: deterministic simulated execution evidence and retained evidence pinned independently by the scenario. Start with the existing partial-fill accounting review V2. Preserve distinctions among declared, observed, derived, validated, verified, proved, attested and unknown data; use canonical forensic nodes and gap/visibility semantics.

Defective fixtures: incorrect pro-rata distribution, restricted-capital misuse, missing observations, incorrect progression, invalid recovery starting statement, evidence substitution and false findings. Keep synthetic candidates separate from actual executed branches. Do not rewrite source evidence.

The fixture oracle (expected result) SHALL be inaccessible to simulated investigator inputs. Give scripted honest, mistaken, adversarial or incomplete-information actors only their permitted evidence. Report actual finding correctness separately from scenario expectation success and consensus. An expected modeled failure may be a passing test.

## 8. Concepts and use cases

Reuse existing EDN concept registry and mappings. Associate concepts with observable operations and existing executable invariant checks. A concept is not enforced merely because registered; distinguish defined, implemented, simulated, validated and ratified, and report unsupported/partially supported mappings truthfully.

| Concept | Examination |
|---|---|
| Pro-rata | Fairness and exactness |
| Accounting | Conservation, classification, reconciliation |
| Starting statement | Initial basis validation |
| Progression | Valid state transitions |
| Recovery | Valid reconstructed continuation |
| Evidence | Integrity, attribution, subject binding |
| Availability | Required evidence retrievable |
| Readability | Evidence decodable/interpretable by declared consumer |
| Independence | Relationship-based eligibility |
| Appeal bond | Lock, return, forfeit |
| Discussion | Claims, objections, responses |
| Acceptance | Subject-specific validation and decisions |
| Consensus | Independent agreement under policy |
| Ratification | Exact-version formal approval |
| Accountability | Attributable commitments and outcomes |
| Finality | Policy-governed closure |

Reference use cases:
- UC-01 Researcher bonded challenge: research, independence, bonds, accounting.
- UC-02 Forensic investigation: evidence, availability, reproduction, counterexamples.
- UC-03 Accounting acceptance: accounting, validation, discussion, acceptance.
- UC-04 Concept and use-case ratification: concepts, consensus, challenges, ratification.

Compose these with the existing pro-rata use case using explicitly loaded definitions and existing use-case application capability bindings. Bind exact capability descriptors, input/output/evidence roots and ordered step correspondence; prove root continuity wherever consecutive composition is claimed. A declaration or application assertion alone is not execution or authority. No general expression language or concept interpreter.

## 9. Accounting

Model the underlying economic execution and research bond economics using compatible accounting properties but separate asset/ledger domains and obligations. Use integer units and existing accounting reductions/projections where compatible; avoid a parallel accounting schema.

Required statements: starting (opening basis), validation (checks and evidence), progression (consequential operations), recovery starting (validated resumption basis), closing (balances and outstanding obligations), acceptance (exact accounting subject). A recovery statement must reconcile with its predecessor; cannot silently reset obligations.

Reference bond accounting: starting researcher 500, custody 0, reserve 0; after lock 400/100/0. Valid resolution 500/0/0; invalid 400/0/100; unresolved 400/100/0. Each reconciles to 500 synthetic units. Reconcile both aggregate balances and individual bond identity, asset, owner, held obligation and mutually exclusive settlement; aggregate conservation cannot conceal double settlement. Rejected operations preserve balances.

## 10. Discussion, acceptance and ratification

Use an append-only structured interaction sequence (semantic operation names, not mandated APIs): submit-finding, submit-evidence, submit-counterexample, respond, challenge-finding, resolve-challenge, reproduce, accept, dissent, ratify, supersede. Every contribution binds its author, exact target, relevant evidence and history reference. Preserve ordinary unbonded disagreement.

Material objections/counterexamples have explicit dispositions: open, accepted (upheld), rejected (invalid), inconclusive, superseded (addressed by successor). Bind each disposition to determining decisions and evidence. An objection is not false merely because it has no bond.

Validation establishes declared checks/invariants. Acceptance records eligible decisions on exact subjects and validation bases. Ratification reconstructs agreement under applicable policy. Mandatory validation cannot be overridden by consensus; operational authority for funds, deployment, activation or governance is separate.

Reuse resolver-sim.research.ratification as canonical researcher-consensus evaluator; reuse subject-decision V2 where appropriate for accounting acceptance. Retain full discussion and challenge history while supplying only admissible exact-target round contributions (including dissent and blocking challenges). Use existing signed researcher-decision.v2; don't invent signature bypasses. Use deterministic test identities or retained fixture keys/signatures; never call them external independent credentials.

Initially use successor rounds for closed challenges, given existing evaluator's duplicate principal and challenge blocking semantics. Bind successor to predecessor target, new evidence and resolution, policy and round. No silent filtering/removal of earlier material objections; carry forward unresolved blockers, and verify disposition before permitting a successor to proceed. Approvals never carry over automatically. Formal ratification is reconstructed, not inferred from a stored flag.

Different organisations can ratify the same definition under separate policies. Preserve subject, policy, round and ratification identities; agreement under one implies nothing about another. Previously ratified subjects remain historical; subsequent challenges initiate reconsideration or supersession without rewriting prior artifacts.

## 11. Accountability

Attribute each consequential activity. Record explicitly accepted role/responsibility, subject/scope, relevant policy, fulfillment evidence and outcome; outstanding responsibility remains visible. Distinguish successfully reproduced, successfully challenged, unsuccessfully challenged, incorrect finding, corrected finding, successfully reviewed, accepted accountability and unresolved responsibility. Success is activity-specific; it does not imply global researcher correctness. No universal reputation, ranking or token.

## 12. Primary reference — EAS-001

Forensic investigation of pro-rata protected accounting. Reuse retained partial-fill review V2. Requests Alice 50, Bob 30, Carol 20 (total 100); gross 80, available 70, restricted 10, all synthetic local units. Candidate A: 35/21/14, 30 unmet, 10 restricted (later separately refunded to Carol under observed policy). Candidate B: proposes 40/24/16, 20 unmet, zero restricted; conserves gross capital but violates restricted capital and recipient policy. B is not an observed settlement. Derive from pinned observations/policy rather than hardcode economic values in the implementation.

1. Establish and validate starting accounting statement.
2. Execute deterministic pro-rata scenario or load pinned retained execution evidence.
3. Preserve typed forensic evidence.
4. Researcher A submits defective candidate B.
5. Researcher B independently reconstructs from permitted evidence and identifies defect.
6. B submits bonded challenge; lock 100 synthetic units from separate research balance.
7. Three independent reviewers evaluate evidence and uphold challenge under policy.
8. Resolve once and return bond.
9. Reject candidate B and record corrected successor based on candidate A.
10. Open successor acceptance round, retaining history.
11. Independent researchers accept exact candidate A under policy.
12. Evaluate and retain formal ratification.
13. Produce reconciled closing statements and independently replayable evidence.

Underlying economic execution remains unchanged by research decisions. No historical payment mutation, live-chain claim or external researcher qualification.

## 13. Mandatory adversarial scenarios

Shared fixture variants, not 18 unrelated programs.

| ID | Scenario | Expected outcome |
|---|---|---|
| EAS-002 | Valid challenge | Bond returned |
| EAS-003 | Invalid challenge against correct accounting | Bond forfeited |
| EAS-004 | Insufficient forensic evidence | Unresolved, held bond |
| EAS-005 | Repeated invalid challenges | Costs accumulate correctly |
| EAS-006 | Self-review | Rejected |
| EAS-007 | Related reviewers attempt threshold | Ratification blocked |
| EAS-008 | Multiple identities for one principal | Duplicate/ineligible participation rejected |
| EAS-009 | Evidence substitution after acceptance | Verification fails |
| EAS-010 | Material challenge ignored | Ratification blocked, including successor-round bypass |
| EAS-011 | Challenge settlement replay | No duplicate payout |
| EAS-012 | Invalid accounting accepted by reviewers | Mandatory validation blocks qualified ratification |
| EAS-013 | Invalid recovery starting statement | Continuation rejected |
| EAS-014 | Multiple consensus rounds | Prior decisions preserved; stale approvals not reused |
| EAS-015 | Different organisational policies | Independent ratification outcomes |
| EAS-016 | Challenge after ratification | Reconsideration, historical record intact |
| EAS-017 | Evidence unavailable or unreadable | Explicit verification limitation |
| EAS-018 | Insufficient bond balance | Atomic rejection |

## 14. Mandatory invariants

| ID | Invariant |
|---|---|
| EAI-01 | Economic conservation: no unexplained creation/loss |
| EAI-02 | Research bond conservation: available, custody and reserve reconcile |
| EAI-03 | Accounting separation: research cannot consume protocol funds |
| EAI-04 | Non-negative balances |
| EAI-05 | Bond settlement exclusivity: no return and forfeiture of same bond |
| EAI-06 | Atomic rejection: no partial consequential state mutation |
| EAI-07 | Independence: only eligible distinct independent principals count |
| EAI-08 | Decision uniqueness per principal, subject and round |
| EAI-09 | Exact subject/version integrity |
| EAI-10 | Evidence integrity, substitution detection |
| EAI-11 | Material unresolved challenge protection, including successor rounds |
| EAI-12 | Mandatory validation cannot be overridden by consensus |
| EAI-13 | History preservation through correction and supersession |
| EAI-14 | Operational authority separate from ratification |
| EAI-15 | Deterministic semantic results for identical canonical inputs |
| EAI-16 | Accountability attribution |
| EAI-17 | Recovery continuity and predecessor reconciliation |
| EAI-18 | Use-case composition and evidence integrity |

Reuse existing invariants wherever semantics match. Assert at relevant transitions and final state; negative cases SHALL detect the intended failure.

## 15. Configuration

EDN-based, reconcile with actual scenario schema in EAS-01 rather than invent a new language. Illustrative, non-normative field names:

```clojure
{:scenario/id :eas-001
 :scenario/version 1
 :use-case :forensic-accounting-review
 :economic-fixture {:type :retained-evidence
                    :id :partial-fill-v3-accounting-review}
 :participants [{:id :researcher-a :roles #{:researcher}}
                {:id :researcher-b :roles #{:investigator :challenger}}
                {:id :researcher-c :roles #{:reviewer :ratifier}}
                {:id :researcher-d :roles #{:reviewer :ratifier}}
                {:id :researcher-e :roles #{:reviewer :ratifier}}]
 :policies {:appeal-bond {:asset :synthetic-usd :amount 100
                         :valid :return :invalid :forfeit-to-reserve
                         :inconclusive :retain}
            :consensus {:minimum-independent-approvals 3
                        :allow-self-review? false
                        :material-challenges-block? true}}
 :concepts [:pro-rata :accounting :evidence :researcher-independence
            :appeal-bond :acceptance :ratification]
 :expectations {:invalid-candidate-rejected? true
                :challenge-valid? true :bond-returned? true
                :successor-ratified? true :accounting-reconciled? true}}
```

Use explicit existing registry definition and policy references, pinned sources, stable order and seed where applicable. Example role assignments are fixture-only; eligibility must actually be evaluated.

## 16. Evidence and reporting

Retain manifest (source, scenario, policy identity), starting and validation statements, ordered execution history, accounting progression, typed forensic evidence and gaps, discussion/findings/counterexamples, challenge and bond history, eligibility/exclusion report, invariant report, acceptance history, reconstructed ratification artifact, closing statement and unresolved obligations. Retain recovery basis when exercised. Use existing artifact schemas and canonical DAG where compatible, exact content binding and independent pin verification. A readable report explains progression and outcome; machine-readable evidence supports agents/notebooks and fresh-process verification. Label simulated/controlled-fixture appointments, signatures and observations. Distinguish simulation correctness, modeled finding correctness, local reproducibility and external trust; no simulated signature constitutes external qualification. Exclude nondeterministic packaging metadata from semantic identities.

## 17. Implementation work packages

| Task | Scope and acceptance deliverable | Direct prerequisites | Estimated engineering effort |
|---|---|---|---|
| EAS-01 | Reuse inventory, exact execution seam, schema/role/policy mapping, baseline tests, deterministic fixture signing/replay approach | None | 0.5 day |
| EAS-02 | Researcher interactions, explicit relationships, scoped eligibility, findings/dispositions and accountability | EAS-01 | 1 day |
| EAS-03 | Research bond lock/resolve/return/forfeit/hold, separate ledger, atomic rejection and invariants | EAS-01, EAS-02 | 1 day |
| EAS-04 | Forensic/accounting fixtures, correct/defective candidates, oracle isolation, typed evidence and progression/recovery | EAS-01 | 1 day |
| EAS-05 | Exact-target acceptance and canonical ratification integration, signed contributions, material challenge closure, successor rounds and authority separation | EAS-02, EAS-03 | 1–2 days |
| EAS-06 | Register concepts/use cases, capability binding, compose EAS-001 with actual validation and reporting | EAS-01, EAS-04, EAS-05 | 1 day |
| EAS-07 | Qualify EAS-001–018 and EAI-01–18, fresh-process replay, evidence report and regression suite | EAS-06 | 1–2 days |

First vertical slice target 2–3 engineering days; full V1 approximately 7–9 engineering days, parallel target 4–5 working days subject to actual seams. Estimates not deadlines; confirm after EAS-01. EAS-04 can run alongside research interaction/bond work. Follow existing repository ownership, staging, integration and independent review controls.

## 18. Definition of done

- EAS-001–018 yield declared outcomes; EAI-01–18 checked, with negative cases detecting intended faults.
- Existing economic scenarios and tests pass without semantic regressions.
- Research bonds reconcile individually and in aggregate; independence/conflicts enforced, not merely described.
- Findings trace to evidence; failed mandatory validation and unresolved material objections block inappropriate ratification.
- Concepts and use-case applications bind actual implemented capabilities; unsupported claims explicit.
- Acceptance and ratification history independently reconstructable; successor rounds preserve predecessors and do not reuse stale approvals or erase blockers.
- Repeated runs of identical canonical inputs produce identical semantic roots; nondeterministic packaging metadata excluded.
- Fresh verifier reproduces result from retained inputs and independently supplied pins where relevant.
- Human-readable and machine-readable reports distinguish modeled outcomes, local verification and external trust.

## 19. Non-goals

No new Solidity contracts, mainnet deployment, decentralised networking, real researcher payments, autonomous AI researchers, general discussion platform, permanent reputation, new accounting engine, second evidence DAG, new specification language, universal governance changes or real operational authority. V1 remains a local simulation extension.

## 20. Subsequent research

After V1, use existing sweep utilities to examine bond-size deterrence and chilling effects, consensus thresholds, researcher relationship/collusion models, evidence availability, optional rewards, multi-round correction and specialised-role effects. These are subsequent experiments, not dependencies.

## 21. Withdrawal reference use-case extension

[PRF Withdrawal Simulation V1](PRF_WITHDRAWAL_SIMULATION_V1.md) extends this contract: withdrawal is the primary end-to-end economic use case, with existing pro-rata allocation composed as a capability. EAS-08 supplies the bounded baseline/protected and adversarial corpus after EAS-01; EAS-06 consumes it and composes WD-15 with EAS-001; EAS-07 qualifies WD-01–15. All prior EAS assurance requirements remain in force. No generic generator/engine duplication or deployment prerequisite is introduced.
