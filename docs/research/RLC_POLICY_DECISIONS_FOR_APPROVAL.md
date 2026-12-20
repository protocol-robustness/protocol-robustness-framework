# Research resolution policy decisions for approval

> **Path note (2026-12-20).** Paths in this document that are marked *pre-extraction path; not in this checkout* no longer exist here. Other paths may predate the repository split. Current layout: [`REPOSITORY_LAYOUT.md`](REPOSITORY_LAYOUT.md); current pins: [`EXTRACTED_REPOSITORIES.md`](EXTRACTED_REPOSITORIES.md); open gaps: [`DOCUMENTATION_GAP_REGISTER.md`](DOCUMENTATION_GAP_REGISTER.md).

**Status:** The user approved these as implementation defaults. They remain proposed for policy-owner review; user approval does not establish domain-owner authority or activate any artifact.

This note records the PRO-217 authority/source-consumer map and the policy decisions required to move PRO-217–226 beyond research-only evidence. Policy owners must bind approved values into versioned policy roots before any resulting artifact is described as authoritative.

## Authority matrix — PRO-217 / RLC-01

The implementation uses separately bound roots where the current verifier has an authority-bearing operation. A root binding proves which snapshot the artifact references; it does not prove the snapshot's owner has authority unless that owner-to-root relationship is itself authenticated.

| Authority domain | Current binding and enforcement | Boundary / decision still required |
|---|---|---|
| Intake source | Each required source policy binds source ID, genesis, cutoff sequence/root, scope rule, key identities and key validity; replay verifies event signatures and predecessor continuity. | Source owner, covered system, full intake universe, and authority to attest a cutoff are external. No registry discovers omitted sources or omitted competing branches. |
| Disposition | Resolution policy pins a separate disposition-authority root. Signatures bind policy, completeness, challenge, status, sequence, reason, evidence and predecessor; verifier checks role, allowed status, scope and key validity. | Domain owners must approve reviewer roles, quorum, status permissions and claimant-withdrawal policy. Distinct key identities alone do not establish distinct people. |
| Remediation | Each replay artifact binds method, implementation, fixtures, evidence and verifier roots; closure replays it through a caller-pinned verifier registry. | This establishes a reproduced effect under the selected verifier, not authority to accept the correction or a governed remediation-review snapshot. The policy owner must define that authority and how its root is authenticated before remediation is authoritative. |
| Accepted risk / exception | Resolution policy pins an exception-authority root; exception signatures are challenge-scoped, sequence-bounded and checked at the configured threshold, separate from disposition review. | The 2-of-3 threshold is an implementation default only. Owners must approve exceptionable risk classes, prohibited classes, principal independence rules, expiry and the authority snapshot. |
| Ratification | Resolution policy pins the existing `research-ratification-policy.v1` root; closure reconstructs the existing ratification artifact from contributions and qualified key bindings. | Membership and key-to-principal identity remain external trust inputs; ratification does not authorize dispositions, exceptions, remediation or publication. Preserve existing V1 semantics. |
| Publication / activation | No publication authority snapshot or publication operation exists in this RLC candidate. Closure/readback artifacts explicitly carry no operational authority. | An authorized publisher, publication key set, deployment target, activation evidence and revocation path must be specified before any artifact is published or activated. A closure root is not publication authority. |

**No implicit role inheritance:** intake control does not confer disposition authority; disposition review does not confer exception, remediation-acceptance or publication authority; ratification does not confer any of those roles. The remediation-review and publication domains are intentionally marked unselected and blocked pending their owners' policy decisions, rather than assigned a default authority.

## Existing source and consumer map — PRO-217 / RLC-01

| Existing artifact/source | Current consumers observed in this repository | Valid RLC reuse and boundary |
|---|---|---|
| `research-ratification.v1` (`framework/src/resolver_sim/research/ratification.clj`) | Policy approval (`research/policy_approval.clj`), HTTP ratification (`research/ratification_http.clj`), benchmark artifact reconstruction (`benchmark/research_ratification_artifact.clj`), and the RLC closure verifier. Sew-runner tests also exercise the ratification primitive. | RLC may reconstruct and bind the existing policy root and exact ratification artifact. It remains a research quorum, not disposition, exception, remediation or publication authority. Preserve V1 roots and semantics. |
| Researcher challenge history (`network/researcher_challenges.clj`) | Shortfall pilot adapter, challenge CLIs, payout policy, payee, transfer and payout approval, devnet/demo and publication workflows. | It is a researcher-network/task/reward history. It is not declared as a complete objection register by its implementation or consumers. It can enter RLC only if the responsible source owner explicitly selects it, defines the covered event universe, and signs a cutoff. |
| Forensic evidence graph (`evidence/forensic_graph.clj` *(pre-extraction path; not in this checkout)*) | Graph producer/investigation, researcher challenge and shortfall adapters, and multiple research evidence and accounting modules. | RLC can bind evidence roots and validate graph structure. Graph integrity alone does not establish source completeness, reviewer authority, independent reproduction or publication authority. |
| Network checkpoint/certificate (`network/checkpoint.clj`) | Dependency assurance (`research/dependency_assurance.clj`) and checkpoint observation/certification paths. | Can support verification of a policy-pinned checkpoint or observed head. It does not by itself establish the RLC intake cutoff, global latestness, a Sew ruling, settlement, or publication authorization. |
| Read-only resolution view V1 (`research/resolution_view.clj`) | Shortfall pilot projection and researcher UX command. | Preserve its byte and semantic contract. RLC readback uses a separate V2 schema and must not reinterpret V1 as a closure certificate. |

This is a source-level repository consumer inventory, not evidence that these consumers' deployed configurations or external source owners have been authenticated. The authoritative RLC intake-source list remains unresolved; task/reward history and checkpoint history are not adopted by implication.

## 1. Challenge intake universe and cutoff — PRO-219 / RLC-03

**Recommendation:** Name every authoritative intake source, its owner, coverage, accepted event types, and trusted genesis/checkpoint explicitly. The source owner publishes a signed cutoff sequence and root. A missing source, invalid signature, incomplete prefix, conflicting branch, or equivocation report makes completeness `not-established`. Do not infer that the researcher task/reward log is the objection register.

**Approval needed:** Which sources and owners define the complete challenge universe for the target, and who is authorized to attest each cutoff?

## 2. Branch and supersession semantics — PRO-219 / RLC-03

**Recommendation:** V1 accepts one canonical linear prefix per source. Any competing branch or same-sequence conflicting record blocks completeness; it is not resolved by choosing the longest or most recently received branch. A supersession must be an explicit signed intake event linking one included challenge to one successor later in the same source prefix, with no cross-source ordering assumptions, forks, merges, or cycles. The disposition of the predecessor must be `superseded` and bind that exact successor.

**Approval needed:** Accept strict single-chain fail-closed behavior for V1, with branch selection and reconciliation deferred to a later version?

## 3. Disposition authority and claimant withdrawal — PRO-220 / RLC-04

**Recommendation:** Pin the reviewer authority set separately from the policy. Reviewers may issue only explicitly allowed dispositions. A claimant may withdraw only their own scoped challenge; withdrawal is an appended signed disposition, never deletion. Every included challenge needs exactly one terminal disposition at the trusted manifest root.

**Approval needed:** Confirm reviewer roles/thresholds and whether claimant withdrawal is permitted under the target's challenge policy.

## 4. Key rotation and revocation — PRO-220 / RLC-04

**Recommendation:** Give each key an explicit validity interval in source, disposition, or exception-authority sequence space. The candidate now treats revocation as effective from the pinned sequence boundary forward. If compromise may predate the declared boundary, remove that key from the trusted snapshot and re-attest affected records under a new key; do not silently reinterpret old signatures.

**Approval needed:** Approve sequence-bounded revocation and the fail-closed treatment of retroactive compromise claims, or provide the required alternate rule.

## 5. Exceptions, remediation, and historical closure — PRO-222 / RLC-06

**Recommendation:** No “resolved” label, ratification, reviewer signature, or force-authorisation alone closes an upheld/partially-upheld challenge. In the current RLC disposition vocabulary, `:resolved` is not a permitted status and is rejected even when the record is correctly signed; callers must use a policy-defined disposition and satisfy the separate closure gates. Closure requires independently verified remediation evidence, or a separate authorized exception that names the exact challenge and disposition, impact, affected scope, evidence, limitations, review condition, authority, and expiry. When that exception is valid and every other closure gate passes, the derived status is `closed-with-accepted-exceptions`; this explicitly records accepted residual risk and is distinct from remediation or a `:resolved` disposition. The candidate now has a positive fixture that derives and independently reconstructs this status while keeping operational authority false. Domain-owner approval and independent qualification remain outstanding. Funding, implementation, and settlement claims remain distinct evidence dimensions.

This `:resolved` rule concerns RLC dispositions only. Sew's `EscrowState :resolved` is a separate terminal label with multiple path semantics. At the pinned model revision, `state_machine/transition-to-resolved` allows only `:disputed → :resolved` and checks `terminal-transfer-done?`, an internal accounting predicate; the model graph has no `:pending → :resolved` edge and no `acceptSplit` equivalent. The pinned `types.clj` graph comment mentions the missing pending edge, while `state_machine.clj`'s namespace comment associates Solidity `transitionToResolved()` with `BaseEscrow.acceptSplit`. The Solidity path reviewed in `DISPUTE_STATE_MODULE_COVERAGE.md` accepts both `:pending` and `:disputed`, records an agreed split and pull-only claimable credits, and does not itself transfer the tokens; that source has not been tied to an authoritative revision. Separately, the main authenticated-ruling execution records `:resolved-by` metadata and finalizes to `:released` or `:refunded`, while deriving `:dispute-resolution/closure` only after authentication, finality, and a successful terminal transition. Do not infer chain finality from the model predicate or infer claimed transfers from split credits. None of these Sew states or artifacts is an RLC disposition or a research historical-closure certificate.

**Recommendation for threshold:** 2-of-3 distinct exception-authority principals, each scoped to the named challenge and disjoint from the disposition reviewer; the exception expires at the earlier of its explicit sequence cutoff or its named review condition.

**Approval needed:** Are bounded exceptions permitted to satisfy historical closure, and do you approve the recommended 2-of-3 threshold? Identify any classes of residual risk that cannot be excepted.

**Implementation limit:** the research candidate now encodes a 2-of-3 threshold over distinct, separately pinned, challenge-scoped principals. It still does not claim that domain owners approved exceptions or that this authority set is activated. Independent qualification and owner approval remain required.

## 6. Independent qualification — PRO-225 / RLC-09

**Recommendation:** Keep implementation authorship separate from acceptance. Require a second implementation or independent verifier to reconstruct golden vectors and adversarial cases from a clean source bundle; record reviewer identity, source roots, commands, and disagreements. A clean JVM or isolated package run by the implementation author is reproducibility evidence only.

**Approval needed:** Name the independent reviewer/implementation owner and approve the qualification evidence format before treating RLC-09 as complete.

## Current implementation boundary

The current verifier intentionally does not encode these recommendations as authority. It accepts explicit trusted roots as inputs and supports a single linear source prefix. It can derive blocked reports and, when all supplied evidence gates pass, a non-operational `closed` or `closed-with-accepted-exceptions` report. The latter path is a research implementation result, not an authoritative closure certificate. Approval must result in versioned, independently pinned policy artifacts; verbal approval alone does not authorize activation.
