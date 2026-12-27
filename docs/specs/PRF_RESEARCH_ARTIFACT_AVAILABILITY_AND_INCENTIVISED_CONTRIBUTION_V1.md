# PRF Research Artifact Availability and Incentivised Contribution V1

**Proposed implementation contract · 23 December 2026**

A researcher supplies an artifact against an open requirement. Another participant can retrieve it, verify it, combine it with prior work and explain exactly what changed. A funded application may recognise that contribution once, including when the evidence disproves its hypothesis.

**The minimum useful result** is a reproducible answer to four questions. Who could obtain the required evidence, and when? Which requirement did it satisfy? What changed in the research? Which reward, if any, can the application recognise?

## 1. One workflow

1. **Freeze the question.** The application pins a nonempty set of requirements, subject versions, verification and access policies, and optional funded opportunities before accepting contributions.
2. **Supply.** Build through the existing artifact owner, register by canonical root, and offer a resolvable location under the disclosure policy. A local directory and a second reader suffice. Return the root and any unmet dependencies.
3. **Observe.** The intended reader retrieves the artifact and required dependencies, checks their identities and records the outcome. Preserve failed attempts.
4. **Evaluate.** Recompute the same requirements before and after the supply. Combine verified comparisons, retain disagreements and list the remaining gaps. Report what the evidence establishes separately from completion.
5. **Recognise.** Where authorised, apply the frozen incentive policy to the verified change. Record a single obligation through the existing reward owner. Payment and finality belong to the application.

PRF owns reproducible checks and evidence formats. Applications select actual questions, observers, access rights, deadlines, independence rules, challenge handling and amounts. The host supplies transport, storage and credentials. Host settings cannot change a pinned decision.

## 2. Minimum data

Reuse owner artifacts by reference. Only add missing fields in a versioned projection. Each row describes required information, with no requirement for a separate store or schema per row.

| Record | Bindings |
|---|---|
| Requirement | Stable ID within the frozen question, subject and scope, exact artifact root or typed acceptance rule for new work, required dependencies, audience, time rule, verifier and policy roots |
| Supply | Requirement, contributor, artifact root, provenance or execution references, permitted locator and recorded time |
| Observation | Root, observer, audience, provider, observed time, admitted record time, result, dependency checks and evidence references |
| Assessment | Frozen inputs, effective time or window, evidence cutoff, considered and rejected sources with reasons, before and after status, comparison and completion references, remaining gaps |
| Optional recognition | Funding programme, tranche, slot, epoch, bound requirement and policy, beneficiary, qualifying contribution, assessment, amount, status and owner receipt |

Use admitted identities, observation times and provenance under the selected policy. Unverified assertions cannot establish independence or historical access. Restrict disclosure of sensitive locations and evidence to the authorised audience.

## 3. Idempotency

| Operation | Required behaviour |
|---|---|
| Register | Recompute the owner root. Atomically create if absent. Identical canonical content returns the existing root. Reject mismatched content or a false declared root. |
| Supply or observe | Replaying an identical event returns the existing event. Reusing its ID with changed contents fails. A new supplier, independent execution or later observation can add provenance without duplicating content. |
| Combine | Deduplicate underlying source and execution identities across overlapping inputs. Preserve all attribution paths. A copy never establishes another independent execution. |
| Recognise | Atomically bind one obligation to each authorised funding slot. Return the existing receipt on an exact retry. Reject a competing allocation and reference the existing receipt. |

Keep the proposition, shared result payload and signed execution records distinct. Two independent executions can produce identical values. A second submission of one execution adds no evidential weight. Use the owning canonicaliser and preserve existing roots. A changed artifact gets a new root. Replacement requires explicit scoped supersession.

## 4. Historical availability and satisfaction

Evaluate **at effective time T using evidence admitted by cutoff K**. For a window use half-open intervals [start, end) and a frozen set of required observation points or windows. Bind any freshness allowance in advance. A later observation cannot fill an earlier gap. Evidence admitted late about an earlier observation may support a new assessment at a later cutoff if authorised. Retain the original result.

A successful observation requires retrieval by the required audience, matching content and all required dependencies. A publisher's announcement proves only announcement. A denial concerns the tested audience and route. A timeout alone leaves availability unknown. Sampled success establishes only the declared sampling requirement. Access, possession, examination and use are separate facts.

| Assessment | Rule |
|---|---|
| Satisfied | Admitted evidence establishes every required check within scope, including any independence requirement. |
| Unmet | A required check demonstrably failed under the specified rule. |
| Unknown | Evidence, coverage, access history or required authority is insufficient. |
| Conflict | Admitted evidence supports incompatible outcomes for the same scoped check. |

For each check retain contrary evidence. For mandatory conjunctions report conflict first, then unmet, then unknown, otherwise satisfied. Reject malformed definitions and unsupported evaluators. Exclude invalid submissions with reasons. They cannot defeat valid evidence. An empty or skipped assessment cannot qualify.

Use existing research combination and completion (RCC) for supported research requirements. Evaluate access obligations alongside RCC unless a registered projection exists. Report RCC status and availability separately. Overall completion requires all mandatory checks satisfied. A verified counterexample can complete an investigation and refute its proposition.

## 5. Comparative combination

Use the same frozen requirements for both views. Hold time, cutoff and policy fixed when attributing the effect of a contribution. Compare the admitted evidence set with and without that contribution and its uniquely dependent outputs. Keep independently available support. Label changes caused by time or policy separately.

- Align subject and baseline versions, scenario, measure, units, method, execution class and time scope. Only declared comparison axes may differ. Retain incompatible rows with reasons. Missing values never become zero.
- Combine verified source projections. Preserve contrary findings, qualifications and original lineage. Reject unregistered nested inputs. Derive conclusions through the owning inference rule.
- Report newly satisfied, reopened and still unresolved requirements, plus any changed candidate eligibility. A candidate with an unknown mandatory check remains pending. Exclude it on a verified failure. Ranking requires a declared preference rule.

## 6. Incentives

Support one new contribution type, `:artifact-availability`, through a versioned reward policy. Use existing reproduction and adversarial-finding types when they describe the funded work. Keep legacy policy validation unchanged.

For the default one-off supply example, the opportunity must be open and funded before supply. Require an eligible contributor, a verified move from unsatisfied to satisfied attributable to the contribution, and any required independence, conflict and challenge checks. Reject self-created recovery gaps. A pending dispute holds only the affected open decision. Missing authority or funding leaves recognition unapproved. Research remains inspectable.

Use the DAG retention key **(programme, tranche, slot, epoch)**. Use one fixed epoch for one-off work. Bind the requirement and policy to the funded slot. A new submission, assessment or policy version cannot expand capacity. The application specifies the winner rule in advance. For the example use first eligible atomic commitment. Preserve other contributors' evidence.

The reward owner must commit slot consumption and obligation together within the authorised budget. A crash and retry cannot create a second liability. Independent nodes can replay eligibility. Only the designated funding authority can commit the slot. Without that authority, emit an assessment only. Later corrections append evidence and preserve final transfers.

Retention, recovery and downstream reuse earn nothing automatically. A separately funded retention programme may reuse the same observations under its own terms.

## 7. Five executable examples

Run `python3 prf_availability_examples.py` with Python 3.9 or later. The companion is a deterministic reference model using synthetic observations, integer units and local state. Each example raises an error on a failed expectation. It illustrates the decisions without acting as a PRF verifier or settlement service.

| ID | Experiment and expected result | Failure control |
|---|---|---|
| 01 · Missing piece | Five of six checks pass. A second reader retrieves the final reproduction and dependency. Coverage reaches 6/6. One funded slot is recognised. | Missing dependency leaves 5/6. Retry returns the same receipt. A competing claimant cannot consume the slot. |
| 02 · Disproved hypothesis | Allocate 63 units by largest remainder over 50/30/20. Splitting 50 into 25/25 moves Alice from 31 to 32 and Carol from 13 to 12. Both totals conserve 63. The investigation completes and the counterexample qualifies. | Aggregate economic buckets before rounding and the gain disappears. Conservation alone cannot certify split resistance. |
| 03 · Identical result | Alice and Bob independently produce 35/21/14. Carol mirrors Alice. One payload, three suppliers, two qualifying execution origins under the fixture policy. | Recombine overlapping sources. Carol adds no independent vote. A false root fails registration. |
| 04 · Appeal evidence | During [2,7) the challenger requires access on days 2 and 5. Day 5 denial becomes known on day 8. At cutoff 7 the check is unknown. At cutoff 8 it is unmet. Day 9 recovery restores current access. | Author access and later recovery cannot cure the historical gap. Under this fixture the pending bond stays held for review. |
| 05 · Candidate selection | A, B and C have maximum losses of 30%, 25% and 20%. Require split resistance, then minimise loss. C moves from pending to excluded on a counterexample. B remains preferred. | Reject an incompatible unit. A separate passing branch admits C and changes the preferred candidate. |

## 8. Delivery and acceptance

**First pass.** Pin the owner revisions. Reuse artifact builders, verification, investigation views and RCC. Add one workflow-scoped availability assessment callable from the researcher surface. Run examples 01, 03 and 04 with local files and two readers. Expose the same result as EDN and plain text.

**Second pass.** Add the comparative change report and optional reward adapter. Run all five through owner commands with persisted evidence. Verify in a fresh process, reverse input ordering, tamper with a dependency and race two writers against one funded slot. Restart after commit and retry. Require identical semantic results for equivalent inputs, explicit failures for invalid evidence, one obligation and no budget overrun.

Qualification requires the owner runs, exact input and output roots, command log, policy pins and failure controls. Report unsupported paths explicitly. The companion alone cannot qualify PRF. V1 needs no public index, new database, network protocol, general ranking engine or live payment integration.

### First-pass implementation record

Status: **implemented and unit-tested; not independently qualified.** `research availability` (`resolver-sim.research.availability`, `resolver-sim.commands.research/availability`) implements the assessment rules of section 4 for examples 01, 03 and 04 as Clojure tests with failure controls and mutation checks. Examples 02 and 05, the comparative change report beyond `compare-contribution`, the reward adapter and the second-pass acceptance runs were not part of the first pass; see the second-pass record below for what has since been implemented. Choices the specification leaves open:

- The cutoff K applies to **admitted** time; observer-declared time is not used for it (see `PRF_RESEARCHER_REPACKAGING_REPOSITORY_V1.md` 7.1.1).
- Required points are per requirement; a requirement with no point inside the effective scope is rejected (`:no-required-points`), never vacuously satisfied. A `{:time t}` scope therefore needs a required point equal to t.
- A supply counts only when both its requirement id and artifact root match; events admitted after K are reported as late, and invalid or out-of-scope events as excluded with reasons.
- Independence counts distinct admitted origins; copies from one origin add attribution, not weight.
- The assessment root binds the counted evidence and the policy, and is independent of input order.
- Input keywords must be valid EDN (`:r/req-1`, not `:r/1`).

### Second-pass implementation record

Status: **implemented and unit-tested; not independently qualified.**

- **Candidate selection (example 05).** `resolver-sim.research.availability-selection` classifies candidates `:eligible`, `:pending` or `:excluded` from per-check statuses, ranks only under a declared preference rule, rejects incompatible units and compares two selections. A verified failure (`:unmet`) of any mandatory check excludes the candidate even when another check is in conflict; a conflict or unknown check leaves it pending. The check-level conjunction order (conflict, unmet, unknown) in section 4 is unchanged. `research availability-select` exposes it as EDN and text (exit 0 with a preferred candidate, 1 without one, 2 for invalid input).
- **Recognition (section 6).** `resolver-sim.research.availability-recognition` and `research availability-recognise` apply the frozen reward policy through the existing reward owner (`researcher-reward`, contribution type `:artifact-availability`, additive). The slot commitment is a reward-owner record store: one file per slot key (programme, tranche, slot, epoch) created atomically under a file lock, holding the proposal and obligation together. It enforces a programme-and-tranche budget, binds requirement and policy to the slot, returns the same receipt on an exact retry, rejects a competing claimant with the existing receipt, and returns an assessment-only result without the designated funding authority. `verify-store` recomputes roots and budgets. **It moves no balance and defines no financial effect**; if a funded slot must change financial state, its effect contract must first be pinned in `economics/financial_effects`.
- **Example 02 (split resistance).** `resolver-sim.research.split-resistance` implements largest-remainder allocation, the split check (31/19/13 becomes 32/19/12 when the 50 is split 25/25) and the investigation status: a conserved but gaining split is refuted, and completion requires conservation and a protected allocation equal to the base. It is a pure module with no command. Existing RCC can express the same completion as an `:invariant-evaluated` requirement whose result is `:violated`, but that needs a full research definition, trust context and result-binding roots; **that wiring is not implemented**, so the counterexample does not yet complete an investigation through `research complete`.
- **Acceptance harness (`resolver-sim.research.availability-acceptance-test`).** Runs examples 01 to 05 through `research availability`, `availability-recognise`, `availability-select` and the split-resistance module with persisted files, and checks: fresh-process verification of the assessment root and of the slot store, reversed and shuffled input order giving identical roots, tampered dependency or requirement root never satisfied, a tampered slot file failing `verify-store`, a two-process race on one funded slot (20 rounds: exactly one commitment, one file, no budget overrun; an exact retry from the same contributor returns the same receipt), restart after commit and retry, and explicit exit codes with no slot file for invalid evidence. Removing the cross-process file lock makes the race test fail in most rounds, so the lock is observable. The run takes about 2.5 minutes because it starts roughly ten JVMs.
- **Not implemented:** an RCC-backed completion for example 02 and a command for it; the example 04 "bond held for review" outcome (the companion's bond state has no Clojure counterpart; only the availability outcomes are asserted); challenge handling beyond a pending-dispute hold; independent qualification of any of the above. The harness is unit-level evidence produced by the implementing team, not a qualification run under `docs/specs` qualification policy.

### Reuse boundaries

- [Researcher Repository V1](https://chatgpt.com/library?file_id=libfile_e2fad0760abc8191b3739b7fc19d5ba0&account_id=personal) supplies the local handoff and pinned verification model.
- [Network DAG Learning V2](https://chatgpt.com/library?file_id=libfile_aab9583b24e481919897a8d097246890&account_id=personal) owns the extended replication, retention and recovery examples.
- [Research Derivation and Economic Consequences V1](https://chatgpt.com/library?file_id=libfile_7c0b802b30248191b6f59973159dbb9a&account_id=personal) defines the boundary between evidence combination, inference, recognition and settlement.
