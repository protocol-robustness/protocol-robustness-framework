# PRF Research Derivation and Economic Consequences V1 — Therefore, Combination, Support, Supersession, Consensus, Receipts and Settlement

**Implementation contract · 18 December 2026 · Proposed V1 · THR-01–10**

Decision B is fixed. Consensus is a specialised derivation that produces a reusable, scoped proposition. Other choices below are recommended V1 defaults. This document defines implementation and acceptance work. No production qualification, release, approval or money movement follows from its publication.

## 1. Outcome and delivery strategy

A researcher can take a verified combination, explain exactly why a bounded conclusion follows, compare it under a second policy, and identify which obligations and observed effects depend on it. Another researcher can reproduce the result from pinned artifacts without the author's workspace or a running database.

**First delivery:** derive and verify a bounded finding from the existing withdrawal research package. **Joint reference:** challenge an incorrect proposed allocation, replace it before activation, examine the bond refund and a separate reward, and reconcile beneficiary receipts. **V1 exit:** replay that history after a scoped change without duplicating support, authority or payment.

Each iteration below delivers a usable result. Each row requires positive and negative tests, a command transcript, a retained input/output example and an owner verification result. Record blocked cases explicitly. A later iteration may use labelled synthetic inputs while an upstream case is blocked, but cannot claim that upstream gate passed.

| Phase and iteration | Depends on | Deliverable | Exit test |
|---|---|---|---|
| 0 · THR-01 Reconcile | Pinned checkout | Map public commands, owners, schemas, roots, fixtures and existing failures. Run the unchanged RCC reference and current withdrawal qualification separately. | Report exact revisions, commands, environment, exit codes and first failure. Establish legacy golden roots. |
| 1 · THR-02 First derivation | 01 | Bind a verified RCC input to one registered bounded finding. Expose conclude and verification through the existing research surface. | A fresh process reproduces the finding. Replacing the output proposition or its scope fails. Existing roots remain identical. |
| 1 · THR-03 Compose | 02 | Accept a single finding, verified combination, completion or prior conclusion by reference. Add typed operators, direct counterexample and comparative rules. | Partial evidence can refute a bounded universal. Full coverage with violations cannot imply general effectiveness. Nested duplication adds no weight. |
| 2 · THR-04 Support and time | 03 | Derive supplied, support, opposition, scoped supersession and applicability. Expose historical and current views. | Replace one finding, preserve an unrelated finding and replay the old view byte-for-byte for canonical results. |
| 2 · THR-05 Consensus | 04 | Verify a group witness, membership, positions, independence and objection context. Evaluate two policies over one collection. | Permutations agree. Shared control, missing history, equivocation and an applicable objection receive the specified outcomes. |
| 3 · THR-06 Economic consequence | 03, 04 | Derive an entitlement and expected allocation from a qualified claim. Add scoped consumption and funding checks. | Two receipts for one event yield one benefit. A separately authorised benefit remains possible. No state change during derivation. |
| 3 · THR-07 Settlement | 06 | Reconcile observed effects, partial discharge, residuals and closure. | A wrong recipient, duplicate effect, incomplete execution or missing finality cannot yield verified closure. |
| 4 · THR-08 Protected withdrawal | 05, 07 | Assess competing proposals, approvals, activation and beneficiary claims using the owner adapters. | The defective proposal fails despite conservation. Its approval cannot activate the replacement. Replayed withdrawals yield zero additional discharge. |
| 4 · THR-09 Appeal bond | 08 | Add the appeal to the same case. Reconcile held, refunded and redistributed amounts, plus separate researcher funding. | Successful, unsuccessful, unresolved and reversed branches conserve assets. A protected-pot debit for a reward is rejected. |
| 5 · THR-10 Reassessment and portability | 09 | Recompute affected dependencies, supply an external adapter example, package replay and publish the researcher walkthrough locally. | Independent replay matches. Changed assumptions affect only reachable conclusions. A new provider requires no evaluator change. |

**Sequencing.** Deliver 01–03 first. After 04, consensus and economic work can progress independently using frozen interfaces. Integrate at 08. Use one development lane if working solo. No repository extraction, new workflow service or mandatory reasoning library is required.

## 2. Source baseline and ownership

Source inspection at [integration-dev revision 258f65e9](https://github.com/protocol-robustness/protocol-robustness-framework/tree/258f65e9c8fc37c3bfb9c8f1a1c5b22dbf0f84b7) anchors these choices. Re-pin the working revision at THR-01. The links point to the inspected snapshot.

| Owner | Reuse and boundary |
|---|---|
| [Canonical conclusions](https://github.com/protocol-robustness/protocol-robustness-framework/blob/258f65e9c8fc37c3bfb9c8f1a1c5b22dbf0f84b7/framework/src/resolver_sim/benchmark/research_conclusion.clj) | Preserve established premises, inference marker, result, qualifications, falsifiers, theorem support and legacy hash. Use build, support verification and qualification. A declared status alone carries no method assurance. |
| [Research API](https://github.com/protocol-robustness/protocol-robustness-framework/blob/258f65e9c8fc37c3bfb9c8f1a1c5b22dbf0f84b7/framework/src/resolver_sim/research/api.clj) and [researcher UX](https://github.com/protocol-robustness/protocol-robustness-framework/blob/258f65e9c8fc37c3bfb9c8f1a1c5b22dbf0f84b7/framework/src/resolver_sim/commands/researcher_ux.clj) | Reuse analytical claim derivation, conclusion qualification, claim lifecycle, resolution verification receipts, applicability and independence-aware acceptance where their contracts match. Preserve existing verification and inspection paths. |
| [RCC contract](https://github.com/protocol-robustness/protocol-robustness-framework/blob/258f65e9c8fc37c3bfb9c8f1a1c5b22dbf0f84b7/docs/specs/PRF_RESEARCH_COMBINATION_AND_COMPLETION_V1.md) and [reference](https://github.com/protocol-robustness/protocol-robustness-framework/blob/258f65e9c8fc37c3bfb9c8f1a1c5b22dbf0f84b7/examples/researcher-incentive/eas-08/rcc/README.md) | RCC owns combining, verified projections, coverage, conflict retention and completion against frozen requirements. Keep its closed vocabulary. Do not insert arbitrary logical expressions into RCC. |
| [Withdrawal adapter](https://github.com/protocol-robustness/protocol-robustness-framework/blob/258f65e9c8fc37c3bfb9c8f1a1c5b22dbf0f84b7/framework/src/resolver_sim/protocols/research_withdrawal.clj) | Reuse scenario state, independent allocation and invariant observations. Refer to verified persisted output. Keep simulator, contract execution, proof and deployment scopes distinct. |
| [Research appeal adapter](https://github.com/protocol-robustness/protocol-robustness-framework/blob/258f65e9c8fc37c3bfb9c8f1a1c5b22dbf0f84b7/framework/src/resolver_sim/research/appeal_bond.clj) and [economic kernel](https://github.com/protocol-robustness/protocol-robustness-framework/blob/258f65e9c8fc37c3bfb9c8f1a1c5b22dbf0f84b7/framework/src/resolver_sim/economics/appeal_bond.clj) | Adapter owns admission and application context. Kernel owns pure transitions, disposition, conservation and effect intents. Funding verification, outcome authority, control and atomic persistence remain application responsibilities. |
| [Bounty settlement](https://github.com/protocol-robustness/protocol-robustness-framework/blob/258f65e9c8fc37c3bfb9c8f1a1c5b22dbf0f84b7/framework/src/resolver_sim/economics/with_bounty/obligation_settlement.clj) | Reuse where the payable type matches. Its observer signature authenticates parsed facts under policy. Record independent finality evidence separately. Do not coerce arbitrary withdrawals into bounty payables. |

The workspace records case inputs, parameters, revisions, commands, artifacts and logs. Semantic checks stay in owner libraries. A successful workspace step is execution evidence only. Preserve the reported RCC-05 failure as an open baseline issue until independently reproduced or resolved. Archived reference success and current qualification are different claims.

## 3. Researcher operations

1. **Inspect and verify** the supplied source references under a pinned trust context. Preserve rejected and unresolved references with reasons.
2. **Compare** compatible scope, assumptions, definition, method and subject revision. Use existing diff for supported artifacts. Quantitative dominance requires an explicit criterion and comparability witness.
3. **Combine** compatible results with original lineage, contrary evidence and falsifiers intact. Deduplicate by source identity and apply independence policy to shared origins.
4. **Complete** against the frozen research definition. Keep completion, subject assessment and verification separate. A complete investigation may establish a defect.
5. **Conclude** by applying a registered rule to exactly the premises it requires. A single independently verified counterexample may suffice. A verified conclusion may become a premise in another derivation.
6. **Verify and explain** by independently reconstructing the conclusion and returning used, excluded, missing and opposing inputs with reasons. Reassess against a new context by issuing another linked result.

Existing reference entry points include `bin/prf research combine`, `complete`, `diff` and `verify`. Proposed minimum addition follows the existing input convention.

```sh
bin/prf research conclude --input derivation-request.edn --output derivation.edn
bin/prf research verify --input verify-derivation-input.edn
```

The verification input identifies the output plus independently selected trust policy and resolver pins. The producer cannot install its own verifier through the request. Reuse an equivalent registered verb if found in 01. Return explanation and reassessment through existing inspection and comparison where possible. No new verb per domain. Hierarchical combination of derived results requires a registered, versioned RCC projection. Until supported, compose qualified references directly through conclude and reject unsupported RCC inputs.

## 4. Derivation and identity contract

Keep the existing conclusion unchanged. First reuse the method evidence mechanism. If it cannot bind the required data, add one versioned companion record. The following EDN shows logical fields, with symbolic references standing for immutable resolved references. It is a proposed mapping, not a runnable legacy input.

```clojure
{:schema :prf/research-derivation-v1
 :subject :proposal/p1
 :scope :snapshot/s1
 :assumptions [:assumption/one-asset]
 :premises {:allocation :verified/a1
            :requests :verified/requests-s1}
 :rule :rule/proportionality-v1
 :policy :policy/pro-rata-v1
 :context :context/as-of-t1
 :result [:violates-proportionality :proposal/p1 :snapshot/s1]
 :witness :comparison/expected-vs-observed
 :conclusion-ref :conclusion/c1}
```

The request may specify a target, but the rule computes the result and checks any requested target. A true premise must never license a caller-chosen conclusion. The method evidence commits to the inference inputs and output statement. Build the conclusion, then bind its root in the outer record. Avoid circular hashes by excluding the outer record from its own dependencies.

| Identity | Commit to |
|---|---|
| Statement | Versioned predicate definition, typed arguments, subject revision, semantic scope, relevant assumptions and any policy defining the meaning. Exclude authorship and presentation. |
| Derivation | Statement, role-bound premise identities, rule semantics, policy, assumptions, context snapshots and witness. Sort only declared unordered collections. |
| Examination | Method and verifier implementations, execution class, researcher, evidence and lineage. Preserve trust pins and assurance limits. |
| Economic event | Application, authoritative source event, operation or round, asset and effect identity. Distinguish event, claim, beneficiary, economic bucket, receipt and obligation. |

Use owner canonical encodings and domain-separated digests. Preserve existing IDs. Different syntax needs a verified equivalence bridge before pooling. Comparable results need not be equivalent. Record both the rule version and the verifier identity. Preserve reproducible roots separately from run timestamps, paths and diagnostics.

**Verification algorithm.** Resolve exact bytes, check types and roots, reject cyclic derivation dependencies, qualify premises with their owners, check scope and admissibility, replay the registered rule and compare the resulting statement, qualifications, witnesses and dependency set. Reject missing mandatory bindings, substituted policies, overreach, unsupported operators and forged summaries. Independently validate negative results too. A successful verification of an unknown result leaves it unknown.

## 5. Logical semantics and evidence

Use data-only EDN, existing schema validation and small deterministic Clojure functions. Resolve providers by trusted, versioned registration. No eval, dynamic code from artifacts or implicit database reads. A provider declares its types, admissible evidence, semantic version, verifier, execution class, deterministic inputs and output bounds.

**Keep independent dimensions.** Execution may complete or fail. Verification may accept, reject or lack a required verifier. Logical assessment is true, false, unknown or conflict. Applicability is separately scoped. Preserve the owner's declared research status and qualifications. Never infer success from process exit, missing errors or an empty invariant report.

**V1 truth rules.** For an atom, independently qualified support and opposition sufficient under the named rule yield true for support only, false for opposition only, conflict for both and unknown for neither. Preserve lesser evidence in the explanation. Negation swaps true and false and preserves the other two. For conjunction and disjunction, any conflicting operand yields conflict under the conservative V1 policy. Otherwise conjunction is false if any operand is false, true if all are true and unknown otherwise. Disjunction is true if any is true, false if all are false and unknown otherwise. Define material implication as disjunction of negated antecedent and consequent. Only a registered inference may derive a new statement. Reject empty connective lists and type errors.

**Quantification.** Bind the domain definition, membership root, time, completeness proof and deduplication key. Apply the same conservative conflict rule to relevant members. A verified witness establishes exists. A counterexample refutes forall. Opposite results require complete coverage with no relevant unknowns. For at-least k, require positive k and k distinct qualifying witnesses. Refute only if the verified upper bound is below k. Otherwise return unknown. A certified empty domain makes exists false and forall vacuously true with an explicit marker. Require non-empty membership and coverage separately for assurance, consensus and economic rules. Unknown history never establishes non-exposure. Reject unsupported providers as execution errors. Preserve unavailable evidence as an explicit unresolved requirement where the owner permits it.

### Supplied, supported and superseded

| Relation | Evidence and effect |
|---|---|
| Supplied | An input manifest records who provided which reference to which examination and when. Preserve unresolved references. Distinguish available, possessed, accessed, used and verified. |
| Supported | A verified assessment links a source to a specific proposition under a method and scope. Preserve opposition separately. Capability support by an adapter is a different typed relation. |
| Superseded | A verified successor replaces an identified predecessor for a stated purpose and effective interval under an applicable replacement rule and authority. A later timestamp alone has no effect. |

Retain historical input sets unchanged. Bind both effective time and the evidence cutoff for each view. Replaying what was known then differs from reconsidering that time using later evidence. Keep unavailability distinct from evidence of absence. Require explicit, independently verified supersession for economic applicability. Reject cycles. Competing successors without a precedence rule leave the affected scope contested. Partial replacement affects only the covered proposition and downstream dependencies. Preserve other valid support paths. Recompute reachable dependants and compare against full replay. Never erase historical transfers or reactivate an obsolete approval.

## 6. Consensus as a derivation

Derive “policy K was satisfied for statement P in context S” from qualified positions. P, the consensus assessment, collective ratification, decision finality and execution permission each have distinct identities. Consensus on premises does not propagate automatically to a derived result. A derivation itself may be the subject of an explicit proposition.

**Reference policies.** K1 requires three eligible, distinct, independently controlled supporters with verified conclusions on exactly P and no unresolved material objection in a verified complete objection window. K2 adds three distinct verified methodology families. Both are fixture policies. Supply the eligible roster, policy roots, signed or explicitly synthetic positions, group witness, historical availability and independence assessments, objections and cutoff. Verify the witness directly. Group search is optional.

With three independent supporters using two methods, K1 passes and K2 fails if the roster is closed and fully assessed. Missing method history leaves K2 unknown. A fourth dissenting position remains visible. Apply the named objection rule. Count duplicate positions once, reject equivocation as qualifying support pending resolution and check shared control across nested groups. Reordering equivalent inputs preserves identity. An incomplete objection index blocks a no-objection claim. Preserve the difference between independent discovery, reproduction and review.

## 7. Economic consequences and settlement

The shorthand **claim-id successful therefore allocate** expands by claim type and policy. Use typed references throughout.

| Successful subject | Permitted conclusion under an applicable rule |
|---|---|
| Research contribution | Recognition or reward entitlement under the programme |
| Economic claim | Admission to an allocation set, subject to amount, priority, cap and funding policy |
| Appeal | Disposition of a particular round's bond and any separately funded incentive |
| Beneficiary withdrawal | Discharge of an existing entitlement to the extent of verified actual effects |

A successful command or authentic receipt alone satisfies none of these rules. Every economic rule binds application, claim kind, decision version, eligible beneficiary, programme, policy, funding source, asset, amount in integer base units, limits, effective context, and authority prerequisites where applicable. A fixed award may establish an unconditional obligation with an unfunded remainder. A contingent award records the condition and recognises only the amount authorised by its terms. Missing terms block inference.

**Boundary.** Derive expected obligations and effects without mutation. The application separately authorises, reserves and executes against fresh state. Recheck the exact proposal, authority, funding and consumption keys atomically at commit. Concurrent retries must produce at most one realised effect. PRF can also examine an external recipe that computed its own distribution. In that mode never feed PRF's expected distribution into the external calculation.

**Receipt handling.** Reuse owner records for funding, entitlement, allocation, execution, settlement, examination and closure. Bind issuer, source event, cause, effect index, asset identity, amount, payer, recipient, observation context and evidence. Check authenticity, effect correctness, attribution and finality separately. An invocation, NFT, signature or successful transaction alone cannot prove discharge. Keep reverted attempts as evidence with zero discharge. Evidence may be reused for research.

**Consumption.** For a one-time benefit derive a stable key from the underlying qualifying event, programme and benefit instance. Record the applicable policy separately. Reissuing a receipt, changing a policy version or rerunning a derivation must not reset the key. A separate programme requires its own eligibility and backing. Instalments consume distinct source effects against the same obligation. Across all obligations the sum attributed to an effect cannot exceed its verified amount. Ambiguous batch attribution remains unresolved. An executor must reconcile an uncertain prior execution before retry.

**Accounting tests per asset and custody boundary**

- Opening custody plus verified inflows equals closing custody plus verified outflows, with fees, refunds and other movements individually attributed. Reservations restrict availability and do not themselves count as outflows.
- Remaining obligation equals recognised amount minus verified, distinct, attributable discharges and authorised reductions. Report excess separately and fail exactness. Never hide it by clamping to zero.
- Preserve requested, entitled, allocated, transferred, discharged and outstanding values separately. Compare actual effects against expected effects in both directions to detect extra writes or unexpected recipients.
- A replenishable allocation uses the owner’s cumulative target less prior allocations over the same immutable request set. For claims 5/3/2 and the reference rounding rule, 3 available yields 1/1/1, cumulative 6 yields 3/2/1, and the second delta is 2/1/0. Replay yields zero. A negative delta requires explicit adjustment policy. Never apply this rule to rewrite an activated protected allocation.
- Check transfer, realisation, obligation discharge, required finality, economic closure and independent verification separately. Closure requires every in-scope obligation and residual accounted for under policy. An incomplete effect set cannot establish closure.

## 8. Joint executable reference

Use a single deterministic synthetic case with individually replayable branches. Pin the asset and use the displayed amounts as whole USDC converted to integer units. Freeze requests, economic buckets, claim identities and a protected funding source of 70. Add separate custody of 6 for a third-party-funded appeal bond and 2 for a researcher reward. No custody position may be assigned twice.

| Beneficiary | Request | Proposed P1 | Correct P2 | First observed discharge | Remaining activated |
|---|---:|---:|---:|---:|---:|
| Alice | 50 | 40 | 35 | 35 | 0 |
| Bob | 30 | 20 | 21 | 21 | 0 |
| Carol | 20 | 10 | 14 | 0 | 14 |
| Total | 100 | 70 | 70 | 56 | 14 |

1. **Compare and combine.** A observes P1 conserves 70. B proves the proportionality violation. C reproduces P2. These findings coexist. No three-person consensus follows because the statements differ. Add the separate K1/K2 witness set for the exact P1 defect proposition.
2. **Challenge before activation.** Verify appealability, window, round identity, funding, custody and authority. A qualified material defect plus the applicable challenge policy establishes a valid challenge. Block activation of P1. Missing authority leaves the disposition pending.
3. **Resolve and account.** In the successful fixture, return 6 to the distinct bond funder and recognise a 2 reward to the qualifying researcher from the incentive pot. Verify those two discharges independently. Protected capital remains 70. In the unsuccessful branch route 6 to the fixture policy recipient and pay no reward. In the unresolved branch keep 6 held and pay neither. These are mutually exclusive branches from the same checkpoint.
4. **Replace.** Adopt P2 through the owner's replacement or cancellation and reproposal path. Bind the exact allocation, fresh authority approval and depositor consent, expiry, verification, dependency applicability and exact funding. P1 approval cannot carry over. Test cancellation/expiry unlock before activation. Preserve post-activation restrictions.
5. **Withdraw.** Under the fixture's permissionless claim path, the caller cannot redirect proceeds. Verify recipient, amount, claim identity, prior consumption and state delta. After 56 is paid, 14 remains due to Carol. Her final receipt discharges 14. Original unmet demand remains 30. The fixture grants rights only to activated amounts. A second policy may recognise the 30 as a separate liability.
6. **Reassess.** Introduce later evidence of shared control in K1. Preserve the earlier as-known result. Recompute affected consensus and dependent decisions. Independent arithmetic remains valid. Preserve actual payments and activated rights. A recovery obligation requires a separately authorised recovery rule. Test both no-recovery and compensating-obligation policies.

**Ordering.** Apply the application's actual finality requirements. Where terminal bond disposition is a condition of finality, satisfy it first. A hold, accounting credit, claimable amount and paid transfer must remain distinguishable. Keep each new appeal ordinal linked to its predecessor.

## 9. Qualification and handoff

| Suite | Required positive and adverse evidence |
|---|---|
| THR-Q1 Legacy and composition | Preserve legacy hashes. Archived RCC partial is incomplete. Full reference has 12 source rows, 11 scenarios and two negative-control violations. Derive detection within that control only. Reject fabricated coverage and incompatible comparison. |
| THR-Q2 Logic and identity | Exhaustive four-state unary and binary vectors, incomplete and empty domains, duplicate witnesses, scope substitution, cyclic premises, unknown method, untrusted verifier and altered witness. |
| THR-Q3 Temporal and collective | Nested duplicates, contested evidence, partial supersession, conflicting successors, changed availability, shared failure domain, changed roster, two policies and permutation invariance. |
| THR-Q4 Economic | Duplicate or reissued receipts, concurrent consumption, replay after uncertain execution, wrong asset or recipient, missing or extra effects, invalid finality, partial fill, rounding and double use of backing. |
| THR-Q5 Joint case | All branches in §8 including a protected-pot debit attempt, stale approval, post-activation challenge, round replay and a bond funder different from the appellant. |
| THR-Q6 Independent replay | Rebuild from immutable portable inputs in a clean process. Change one dependency, compare incremental and full recomputation, verify that historical roots and unaffected statements remain stable. Demonstrate an external evidence adapter using the same rules. |

Package a manifest with exact owner revisions, dependency pins, rule and verifier roots, schemas, source references, expected results, execution classes, logs, unresolved gaps and reproduction commands. Include an explanation showing which evidence was supplied, used, opposed, superseded or excluded, what would change the result and which economic obligations remain open. Use relative portable paths or an explicit resolver map for legacy absolute paths. Do not modify pinned evidence to make it load.

**Acceptance levels.** Mark each iteration implemented, independently replayed or blocked with evidence. Report synthetic, locally executed, externally observed and production-qualified scopes separately. Fresh-process replay alone does not establish researcher independence. No acceptance credit for skipped mandatory checks. Existing qualification failures remain visible even if the new component passes. V1 reference acceptance requires all six suites in their declared scope and the integrated owner path. Production authorisation is outside this contract.

**Deferred.** General theorem proving, automated group discovery, new consensus networks, new custody contracts, live asset movement, blanket historical revision resolution and a new database are outside V1. Add a capability only through typed schema, pinned semantics, owner verifier, positive and adverse vectors, explicit trust limits and a compatibility decision. Keep discovery optional and verification independently runnable.

