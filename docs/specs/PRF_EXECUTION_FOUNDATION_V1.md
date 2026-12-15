PRF Execution Foundation V1 — Strategic Checkpoints and Recovery

Document status: The opening sections record design rationale. The section titled “Checkpoint, Recovery and Progression Amendment” is the target implementation contract; its requirements remain open until demonstrated by its acceptance criteria.

1. Existing PRF capabilities to reuse
I checked the newer integration-dev revision 1b78c9a1.

There is already considerable machinery supporting this.
Existing capability	Relationship to checkpoints
Subgame counterfactual analysis	Explore alternative continuations from a decision point
Equilibrium evaluation	Evaluate mechanism properties and equilibrium claims
Incentive deviation domain	Identify baseline strategies, participants and deviations
Incentive model	Establish applicable economic incentives
Stochastic equilibrium	Examine population behaviour and repeated-game incentives
Strategic property results	Report bounded deviation resistance and counterexamples
Subgame-perfect equilibrium regression fixtures	Existing qualification basis
Subgame counterfactual notebook workbench	Existing presentation foundation

The important opportunity is connecting these capabilities explicitly to checkpoint-bound execution and progression.
2. Checkpoints as strategic examination boundaries
A checkpoint should enable researchers to ask:
Given everything that has happened up to this point, what advantage can a participant obtain by behaving differently?

Illustrative counterfactual examination from an identical checkpoint.
Plain-text equivalent:
Checkpoint C0
  -> Honest strategy: utility 100
  -> Adversarial strategy A: utility 140
  -> Adversarial strategy B: utility 70

Maximum observed adversarial advantage: 40
Profitable unilateral deviation found.
Candidate equilibrium falsified under the model.


This is particularly valuable because all three continuations can execute in parallel.
3. Adversarial advantage
For participant \(i\), starting from checkpoint \(C\):
\[
A_i(C,d)=U_i(C,d)-U_i(C,b)
\]

Where:
Term	Meaning
\(C\)	Common starting checkpoint
\(d\)	Alternative or deviating strategy
\(b\)	Declared baseline strategy
\(U_i\)	Participant's applicable utility
\(A_i\)	Advantage obtained through deviation

Utility should account for applicable rewards, costs, penalties, opportunity costs, risks and future consequences.

For stochastic scenarios, compare expected utility under the declared probability model rather than a single favourable outcome.
Interactive example — challenging a research finding
Illustrative appeal-bond incentive modelReward for successful challenge

200 USDC



Bond forfeited on unsuccessful challenge

100 USDC



Probability of successful challenge

20%



Cost of submitting challenge

10 USDC




Expected advantage over not challenging-50.00 USDC
Challenging is economically unattractive under these assumptions.
Break-even success probability: 36.7%
At the default values, the expected advantage is −50 USDC. The break-even probability of success is approximately 36.7%.

The model assumes the bond is returned on success, forfeited on failure and that not challenging has zero incremental utility.

This illustrates the type of examination PRF should support at a strategic checkpoint. It is not a complete model of researcher behaviour or challenge equilibrium.
4. Equilibrium from checkpoints
Checkpoints are particularly relevant to subgame-perfect equilibrium (SPE).

A mechanism might appear incentive-compatible at its initial state but create profitable deviations later in its progression.
Equilibrium or property	Checkpoint application
Nash equilibrium	Examine unilateral deviations from a candidate strategy profile
Subgame-perfect equilibrium	Examine equilibrium across every applicable subgame, including off-path states
Bayesian Nash equilibrium	Examine deviations under private information and participant beliefs
Dominant-strategy incentive compatibility	Examine whether the intended strategy remains optimal across other participants' strategies
Coalition resistance	Examine coordinated deviations
Repeated-game equilibrium	Examine future rewards, reputation and credible punishments
Individual rationality	Examine whether participation is preferable to non-participation
Evolutionary stability	Examine whether alternative strategies can invade a participant population
Bounded regret	Measure the maximum observed benefit of changing strategy

A checkpoint is not automatically a valid subgame. In games with imperfect information, the applicable information sets must be respected.
Equilibrium across progression
Illustrative progression: a mechanism may be vulnerable at an intermediate state even when its initial incentives appear sound.
This matters considerably for partial-fill withdrawals, research incentives, staking, appeal bonds and distributed execution.
5. What adversarial advantages should be examined?
Adversarial advantage is broader than immediate financial profit.
Advantage	Example
Financial	Extracting more capital than entitled
Temporal	Obtaining earlier access to funds
Ordering	Benefiting from withdrawal or execution order
Informational	Exploiting knowledge unavailable to other participants
Optionality	Choosing whether to commit after observing an outcome
Computational	Avoiding costs while claiming execution rewards
Strategic	Manipulating another participant's future choices
Governance	Increasing influence over acceptance decisions
Reputational	Damaging a competing researcher
Availability	Withholding required evidence
Recovery	Exploiting retry or checkpoint restoration semantics
Settlement	Receiving duplicate payments
Coalition	Coordinating strategies across participants
External	Benefiting from economic positions outside PRF

Not all advantages are necessarily violations. The applicable policy determines which advantages are legitimate and which constitute undesirable deviations.
6. Adversarial advantages specific to checkpoints
The checkpoint mechanism itself should be subject to adversarial modelling.
Attack scenario	Potential advantage
Selectively publishing checkpoints	Conceal adverse outcomes
Withholding a completed result	Extract additional compensation
Replaying completed work	Claim repeated rewards
Submitting conflicting successors	Influence authoritative progression
Exploiting stale checkpoints	Obtain outdated economic entitlements
Selectively abandoning branches	Present artificially favourable results
Manipulating checkpoint timing	Gain an ordering advantage
Accessing privileged checkpoint state	Exploit information asymmetry
Colluding during certification	Obtain unjustified acceptance
Recovering after settlement	Attempt duplicate payment
Publishing only successful simulations	Misrepresent mechanism robustness
Generating excessive checkpoints	Increase other participants' costs

In particular, the researcher should not be able to select only checkpoints that support their hypothesis and present the findings as an exhaustive equilibrium examination.

The research execution manifest should establish the declared examination domain, including required checkpoints, deviations and coverage.
7. Manifest integration
I would extend the checkpoint policy to reference existing strategic analysis definitions.

Illustrative EDN:
{:checkpoint-policy/id :strategic-examination-v1

 :checkpoint/boundaries
 [:before-funding
  :before-withdrawal
  :after-partial-fill
  :before-recovery]

 :strategic-analysis
 {:baseline/ref :honest-strategy-v1

  :incentive-model/root "sha256:..."

  :deviation-domain/root "sha256:..."

  :utility-model/root "sha256:..."

  :information-model/root "sha256:..."

  :analysis
  [:adversarial-advantage
   :unilateral-deviation
   :coalition-deviation
   :bounded-regret
   :subgame-perfect-equilibrium]

  :execution/strategy :parallel

  :evidence/coverage :declared-domain

  :advantage/tolerance 0}}


The implementation should reuse existing incentive models, deviation domains and equilibrium definitions rather than create duplicates of them.

The checkpoint binds the strategic starting state. The research manifest binds how that state must be examined.
8. Composition with the concepts catalogue
These concepts should be explicitly related.
1

Checkpoint
Defines the state from which examination begins.


2

Information set
Defines what a participant can distinguish or know.


3

Strategy
Defines participant behaviour across applicable states.


4

Deviation
Defines alternative behaviour.


5

Outcome
Defines the consequences of behaviour.


6

Utility
Defines participant preferences over outcomes.


7

Advantage
Measures utility improvement relative to a baseline.


8

Equilibrium
Establishes the applicable conditions under which deviations are not profitable.


Plain-text equivalent: Checkpoint → information set → strategy → deviation → outcome → utility → advantage → equilibrium examination.

This is where the concepts catalogue becomes particularly powerful. Applications can declare the strategic and economic properties they intend to satisfy, with PRF supplying executable examination.
9. Equilibrium evidence strength
The current PRF equilibrium implementation already explicitly distinguishes single-trace proxies from stronger evidence.

That distinction must be retained.
Evidence	Permitted conclusion
Single successful trace	No violation observed in that trace
Multiple counterfactual branches	Comparative evidence
Bounded deviation search	No profitable deviation found within the examined domain
Profitable counterexample	Applicable equilibrium claim falsified
Exhaustive finite-game examination	Equilibrium established within the defined game, if all required conditions hold
Stochastic simulations	Empirical evidence under stated assumptions
Mathematical proof	Property established under the proof's assumptions

A certified checkpoint does not prove equilibrium.

Similarly, finding no profitable deviation among ten strategies does not establish that no profitable strategy exists.

The distinction between maximum observed advantage and maximum possible advantage is essential.
10. Minimal amendment to include now
Strategic Checkpoints, Adversarial Advantage and Equilibrium
The execution foundation shall support strategic examination from identifiable checkpoints using existing PRF simulation, counterfactual, incentive and equilibrium machinery.

A strategic checkpoint shall establish the applicable starting state and references to the participant, strategy, information, incentive and utility definitions required for examination.

A research execution manifest may define alternative continuations from a common checkpoint, including baseline strategies, unilateral deviations, coalition deviations and adversarial strategies.

Compatible alternative continuations shall be independently executable in parallel.

The resulting evidence shall support comparison of outcomes, participant utility, adversarial advantage, bounded regret and applicable equilibrium properties.

Checkpoint-bound examination shall preserve the declared information sets, feasible actions, execution constraints and applicable continuation semantics.

Where subgame-perfect equilibrium is claimed, the examination shall distinguish observed decision points from the complete set of relevant subgames, including off-path states.

The examination shall bind its evaluated checkpoint set, deviation domain, utility model, assumptions and coverage. Missing coverage must remain explicit.

Execution recovery, checkpoint publication, evidence availability, certification and economic settlement shall themselves be eligible subjects of adversarial examination.

No profitable deviation observed within a bounded examination must not be represented as unrestricted equilibrium proof.

Existing subgame counterfactual analysis, incentive models, deviation domains, equilibrium evaluators and strategic property result contracts shall be reused.

No new equilibrium engine or mandatory strategic fields in operational recovery checkpoints are required.




11. Additional qualification scenarios
ID	Scenario	Required examination
CP-S25	Baseline and adversarial branches	Common starting-state equivalence
CP-S26	Profitable unilateral deviation	Advantage correctly identified
CP-S27	Profitable coalition deviation	Coalition utility and individual consequences
CP-S28	Profitable deviation at an intermediate checkpoint	Initial-state analysis does not conceal later vulnerability
CP-S29	Off-path strategic checkpoint	Subgame coverage limitation exposed
CP-S30	Selective checkpoint publication	Required examination omission detected
CP-S31	Retry-based reward exploitation	Duplicate economic advantage prevented
CP-S32	Information asymmetry	Participant observations and beliefs respected
CP-S33	Repeated-game strategy	Future incentives and punishment credibility examined
CP-S34	Valid negative research finding	Incentives do not penalise an honest adverse conclusion
CP-S35	Insufficient deviation coverage	Equilibrium claim remains bounded or inconclusive
CP-S36	Parallel versus sequential strategic examination	Equivalent comparative results

I would add these to EXE-09 and reuse existing strategic qualification suites wherever possible.

Strategic checkpoint implementation status: focused local composition now forks baseline and adversarial continuations from the same retained Sew world checkpoint, evaluates the existing SPE counterfactual over the resumed continuation, roots the incentive model and observed-single-trace deviation domain to that checkpoint, and compares sequential branch results with concurrently replayed branches. The S65 Sew instance finds no profitable deviation in its bounded domain, roots its counterfactual analysis at an intermediate checkpoint, reports generated/evaluated/inconclusive/off-checkability off-path counts, and remains explicitly inconclusive when decision coverage is removed. A separate DR-D-001 reversal-slashing replay now exercises CP-S26 from the retained world immediately before the L0 resolution: the SPE evaluator identifies 2,500 units of resolver regret, and a continuation replaying the available refund action from the same checkpoint yields terminal utility 10,000 versus 7,500 for the observed release path. The incentive model and deviation domain are rooted to that operational checkpoint. A separate `research-v1` replay binds EAS-10 coalition payoff and each member's payoff to its retained initial checkpoint and recomputes the accounting. Rooting the declared coalition attack to that checkpoint yields coalition payoff 100 and individual payoffs 105 for the author and -5 for the reviewer; compared with the conflict-aware replay payoff of -30, the declared coalition has 130 units of modeled uplift. The same replay keeps common-control evidence out of participant views while exposing it to the evaluator. The research epoch reference binds the existing grim-trigger evaluator and researcher reward policy to its declared starting-state root: a verified adverse finding remains eligible for the same reward as a favorable contribution, and punishment credibility remains an explicit assumption. At the EAS-10 checkpoint, retrying reward evaluation, proposal construction and obligation construction reproduces the same reward key and artifact roots. This demonstrates deterministic idempotency for the same checkpoint-bound contribution. The researcher-challenge recovery lifecycle also rejects a second recorded-paid action for the same obligation after generic recovery closes, returning `:payout-already-recorded-paid`; this is a same-history guard and does not authenticate the external payment assertion or prevent independent cross-history issuance. These are bounded synthetic engineering compositions, not strategic qualification. The frozen research manifest commits required checkpoint boundaries as event-sequence/action pairs; the manifest adapter supplies these as the default replay capture selector, while the normal replay entry point reports missing evidenced boundaries even if a caller overrides that selector or chooses a profile that omits checkpoints. Manifest coverage validation detects selective publication. This closes the local CP-S30 implementation example; broader adversarial qualification remains pending. CP-S25–36 remain an EXE-09 qualification plan, and no unrestricted equilibrium claim is made.

Focused strategic checkpoint composition (2026-12-15): The Sew reference namespace passed (6 tests, 70 assertions). It covers two distinct continuations from a retained intermediate world, concurrent/sequential replay equivalence, CP-S29 off-path count and limitation evidence, bounded S65 counterfactual evidence, and a CP-S26 DR-D-001 reversal-slashing counterexample rooted to the retained checkpoint before L0 resolution. The profitable refund alternative was replayed through the normal continuation path from that checkpoint and produced terminal utility 10,000 versus 7,500 for the observed release decision; the evaluator reported 2,500 regret. The checkpoint-bound evaluator also remains explicitly inconclusive when decision coverage is removed. The coalition/epoch namespace passed (6 tests, 53 assertions): the EAS-10 replay binds coalition and member payoff accounting to its retained initial checkpoint, exposes a 130-unit modeled coalition uplift with member payoffs of 105 and -5, verifies participant views omit hidden-control data while the evaluator sees the relationship status, and retrying reward evaluation/proposal/obligation construction at that checkpoint reproduces one reward key and stable roots. The existing research epoch runner plus grim-trigger evaluator exercise a five-epoch cooperation/deviation/punishment history with credibility exposed as an assumption. A checkpoint-rooted researcher-reward comparison leaves a verified adverse finding eligible for the same reward as a favorable contribution. These tests are local synthetic engineering evidence, not qualification; stable artifact identity does not prove cross-history issuance or payment idempotency. CP-S30's manifest-declared omission detection is covered by the manifest-to-replay regression described below. Other CP-S25–36 rows still require the planned broader qualification.

Focused replay checkpoint-coverage regression (2026-12-15): The replay checkpoint namespace passed (7 tests, 23 assertions). A frozen execution manifest declares a specific event-sequence/action boundary; the standard replay call selectively retains a different event, and manifest coverage validation reports the omitted boundary. A second replay that captures and evidences the declared boundary validates successfully. The declaration also remains visible under the simple replay profile, which omits checkpoints. The manifest-to-replay composition test passed (1 test, 7 assertions). These are local synthetic engineering evidence and close the CP-S30 implementation example, not strategic qualification.
12. Where this becomes especially compelling for PRF
Application	Key strategic question
Pro-rata	Can a participant improve their allocation by splitting or manipulating requests?
Partial-fill	Can a participant benefit from withdrawal ordering?
Appeal bonds	Is malicious challenging economically attractive?
Research ratification	Can researchers profit through collusion or dishonest findings?
Staking	Is misconduct more profitable than honest participation?
Parallel execution	Can workers benefit from withholding results or manipulating retries?
Network checkpoints	Can witnesses benefit from equivocation?
Economic receipts	Can participants profit from selective publication or false attribution?
Economic recipes	Can participants exploit intermediate economic states?
Settlement	Can recovery create duplicate economic benefits?

PRF Execution Foundation V1 — Checkpoint, Recovery and Progression Amendment
Parent specification: PRF_EXECUTION_FOUNDATION_V1.md
Proposed amendment: PRF_EXECUTION_FOUNDATION_V1_CHECKPOINT_AMENDMENT.md
Target package: packages/prf-execution
Status: Target implementation contract; implementation and focused local engineering evidence are present in the working tree. The package is unpublished, and mandatory execution qualification remains open.
Scope: Checkpoint semantics, recovery, progression, evidence, manifest integration and economic continuity.
Implementation status: The acceptance checklist at Section 23 records 21 of 22 requirements checked. The only unchecked requirement is mandatory execution recovery qualification, which remains deferred. Focused local recovery evidence is recorded below; it does not establish production qualification. The strategic CP-S25–36 rows in §11 are a separate additional qualification plan and remain outside the 22-item amendment checklist.

Implementation increment (2026-12-13): `resolver-sim.execution.api` now exposes the existing generic binding and recovery-receipt functions through the planned `prf-execution` in-tree package candidate. `framework/packages/prf-execution/DEPENDENCIES.edn` and the module-boundary registry identify its contracts, owner, and canonical dependency. The package remains in-tree only; its implementation source closure is not extracted or independently qualified.

Implementation increment (2026-12-14): EXE-10 records the static require closure and ownership split for `prf-execution`. At this point, the in-tree facade still delegated to the host-owned checkpoint contract and compatibility hash facade; the remaining package work is tracked in the later extraction increment below.

Implementation increment (2026-12-14): The `prf-execution` facade and generic checkpoint contract now live under `framework/packages/prf-execution/clj/src`, with a package-local dependency manifest pinning `prf-canonical` to immutable Git revision `5e2b520feca812b049ba397b7b3681963c66a48c`. The contract now depends directly on the canonical hash and reference APIs rather than host compatibility namespaces. This also fixes both execution domain hashes to use explicit canonical string tags; the former keyword tags were absent from the host domain registry and could throw when binding or recovery-receipt construction ran. The static source closure no longer requires unrelated or host-owned framework namespaces. Package-local namespace loading and a synthetic in-memory binding/receipt construction smoke passed. Focused public-contract tests cover binding tamper detection, recovery inventory and authority semantics, and execution comparison conflicts and scope. A research consumer child-JVM scenario now retains one executed cell, checkpoints the remaining work, carries a manifest-bound contribution reference through recovery, rejects a substituted semantic dependency, resumes through `resume-persisted!` in a fresh JVM, reloads persisted receipt and checkpoint lineage, and compares the recovered result set with uninterrupted execution. The fresh-JVM research scenarios have since passed focused local tests; they are not qualification evidence. The package remains unpublished, and economic continuity and runtime qualification remain open.

Implementation increment (2026-12-13): The research parallel executor now converts an `:on-entry` evidence-emission exception into an explicit failed work entry with an `:required-evidence-emission` failure kind. Persisted resume includes those failures in its incomplete-work result and refuses a closing checkpoint if any work failed, even if a result was retained before the callback raised. Diagnostic exception text remains runtime-only and is not treated as rooted evidence.

Implementation increment (2026-12-13): Filesystem result writes now take the cross-process store lock even during initial bootstrap. Before any fence exists, bootstrap writes remain available; after a durable authority is established, a handle without a matching claimed tuple is rejected instead of bypassing fencing.

Implementation increment (2026-12-13): Recovery basis validation is shared by the direct recovery and persisted-resume paths. Manifest identity, starting state, semantic dependencies and checkpoint evidence are checked before the resume path advances local authority, preventing an incompatible request from fencing out the prior worker before rejection.

Implementation increment (2026-12-13): The existing researcher-reward module can now bind a valid obligation root, stable reward key, contribution, assignment, policy, proposal and eligibility roots into generic execution-manifest evidence. This preserves the selected obligation identity across recovery. The repository has no researcher-reward payment lifecycle to verify, and the adapter neither issues obligations nor proves settlement or prevents an independent duplicate issuance.

Implementation increment (2026-12-14): Researcher reward eligibility, proposal and obligation validation now require complete researcher and entitlement fields and recompute the stable reward key from the artifact's researcher, assignment, contribution, contribution type and policy. Eligibility evaluation rejects malformed or incorrectly rooted policies, empty researcher identities, and malformed entitlement amounts/currencies; obligation construction and validation require a nonempty approval-authority ID. A self-rooted artifact can no longer substitute an unrelated valid-looking key or malformed amount/currency before checkpoint evidence is bound. This validates identity consistency; it does not add an issuance registry, prevent independent duplicate issuance, or prove payment.

Implementation increment (2026-12-13): The existing researcher-challenges network module can bind an accepted obligation, its configuration and network roots, the replay-derived history checkpoint, and the obligation's recorded payout-history projection into the same generic manifest fields. Its empty payout-record set remains explicitly insufficient to establish that no external payment occurred; recorded status and transaction references are preserved without implying chain authentication. Within one replayed researcher-challenge history, an accepted contribution key is reserved and a second eligible review for that contribution is rejected, so replay cannot derive a second obligation from that same contribution. This is a scoped history invariant; it does not prevent independent issuance outside that history or authenticate recorded payment.

Implementation increment (2026-12-13): The benchmark adapter now captures a single-statement snapshot from the existing PostgreSQL fixed-chunk coordinator. It roots the frozen run and chunk set, stores per-chunk status and accepted result references, maps the vector of per-chunk monotonic fences to generic checkpoint generation and fence-root fields, and supports immutable persistence plus independent reload and root validation through the shared atomic-file writer. It derives the shared recovery receipt from accepted and outstanding chunk states, persists/loads that receipt by content root, compares two validated checkpoints against their frozen work set while reporting work and authority changes, and links successor checkpoints to a persisted predecessor and exact current result inventory. The `capture-successor`/`persist-successor!` path captures one coordinator snapshot and retains the receipt before the successor so lineage can be independently reloaded and checked. The verified completion adapter retains a canonical detached chunk manifest in the existing immutable result store before asking the PostgreSQL coordinator to accept it under its lease/fence; checkpoint examination can reload the store entry and validate the result store's sensitivity binding plus the detached manifest's self-root and frozen run/input/work bindings. The PostgreSQL coordinator is wired through the benchmark runner lifecycle: restart re-registers the frozen chunk set, reloads and verifies accepted completions, claims and dispatches outstanding chunks, verifies fenced completions, and returns rows to the runner's ordered reduction, closure, claim evaluation and canonical artifact publication. The coordinator itself does not own reduction or publication. At this implementation increment, process-interruption behavior was source-only; focused fresh-JVM PostgreSQL integration coverage was added in subsequent increments below.

Implementation increment (2026-12-14): The existing `FixedChunkCoordinator` protocol now has a PostgreSQL implementation that composes the durable coordinator with the existing immutable detached-result store. The ordinary `run-benchmark`/bounded-runner path accepts this coordinator through its existing `benchmark/coordinator` option. That option, the run ID, and sensitivity root now pass through the shared `run-and-report` API and `run-root` orchestration. The output-only `run-and-report` path can be invoked again with the same run ID, result store and staging path; the canonical `run-root` lifecycle rejects completed roots and now supports `--resume-run-root` for incomplete runs whose persisted run ID, type, sensitivity profile and immutable execution inputs match; quiescence-unknown roots and legacy unverifiable lock markers fail closed. The default durable run ID is derived from benchmark ID, frozen run-plan root and chunk-set root, avoiding collisions between different work sets while allowing exact retries. Before scheduling, the runner resolves every completed chunk through the adapter, checks the stored manifest, execution IDs, artifact-manifest roots, row-level execution-result roots and sensitivity provenance against the checkpoint and frozen work set, then claims only outstanding chunks by their exact IDs. New detached chunk results use schema v2, which binds canonical projections of complete execution rows while excluding operational filesystem paths. The runner persists the execution rows with the detached manifest, completes under the current database lease/fence, and returns recovered plus new results in frozen plan order. When given a checkpoint directory, the coordinator retains snapshots after registration, accepted chunk completion/resolution and terminalization. A cross-process file lock serializes each run's checkpoint head; snapshots advance through the existing recovery-receipt and successor APIs, persisting the receipt before the linked checkpoint and atomically updating the head only after both are durable. The head is only a locator; every load revalidates the rooted checkpoint lineage. Migration 0009 binds sensitivity, executable-distribution and exact execution-ID descriptors into immutable chunk registration so the resumed run cannot silently alter worker authorization. This is implementation wiring only: no database-backed interrupted-process run, stale-worker race, benchmark reduction/publication, or qualification was run for this increment.

Implementation increment (2026-12-14): The normal `run-benchmark` and `parallel-benchmark-run` CLI entry points can now construct the existing PostgreSQL coordinator with `--coordinator postgres`, `DATABASE_URL`, a shared detached-result directory, a checkpoint directory, worker ID and explicit sensitivity level. The command uses the existing bounded DB pool and closes it after the run. The same stable benchmark run ID can be supplied with `--benchmark-run-id`; otherwise the frozen-plan-derived ID is used. A focused fresh-JVM test now exercises `--resume-run-root` through the public `run-benchmark` command and verifies staging reconstruction and package output.

Implementation increment (2026-12-14): Benchmark checkpoint successor validation now rejects rollback or replacement of any previously completed chunk result, preserves failed chunk dispositions, and prevents an `:execution-complete` or `:failed` run checkpoint from reopening or changing terminal state. This closes a hole in the existing generic checkpoint-linking path where monotonically increasing fences alone could have allowed the accepted result inventory to shrink.

Implementation increment (2026-12-14): The existing bounty settlement verifier now has an execution-manifest binding that replays the retained payout and chain-observation evidence before committing the settled payable as the starting basis. Its evidence references bind the payable before and after settlement, backing, payout evidence, chain observation and settlement root. This supports independent re-verification when those verifier inputs and trust policies are retained; it does not issue researcher-reward obligations, prevent duplicate researcher-reward issuance, or strengthen the underlying payout/observer trust. No recovery or settlement qualification was run for this composition seam.

Implementation increment (2026-12-14): The existing researcher-challenge ERC-20 transfer verifier can now compose its recomputed transfer report with the challenge module's replay-derived obligation and payout-history checkpoint bindings. The execution manifest therefore commits the exact history starting basis, obligation, recorded payout history and verified transfer projection. Verification reruns the existing RPC transfer check from retained inputs; it does not add a payment ledger or prove chain consensus. Researcher-reward recovery and payout issuance remain unqualified.

Implementation increment (2026-12-14): The existing offline network checkpoint verifier can now produce execution-manifest bindings after replaying the transition from its trusted predecessor and policy/membership context. The binding commits the canonical checkpoint and state roots, accepted-event manifest, governing and resulting authority roots, and an explicit local-versus-certified verification projection. A certificate is recorded only when the existing certificate verifier succeeds. This retains the network module's no-global-latestness boundary; no cross-process network recovery was exercised.

Implementation increment (2026-12-14): The ordinary simulation replay path now supports caller-declared decision action boundaries for `:decision-nodes-only`, while retaining the existing default boundaries for legacy callers. It uses the strict retention-policy entry point, which rejects unknown policy values and malformed action lists. The `:replay/simple` profile continues to prohibit caller overrides to checkpoint I/O and selection.

Implementation increment (2026-12-14): Sequential and deterministic-batch replay now use strict capture for immutable pre-event world checkpoints. A different checkpoint at an occupied event sequence leaves the original in place and retains both roots and the full conflicting candidate in diagnostics plus a conflict-marked checkpoint-log entry. Identical repeated captures are idempotent, and conflicting candidates are not emitted as ordinary strategic checkpoint evidence. The separate `:states` post-event projection retains its existing update behavior because its initial first-event entry is intentionally replaced by the resulting state.

Implementation increment (2026-12-14): Replay flags now include `:require-checkpoint-evidence?`. When enabled, the normal sequential and deterministic-batch paths reject configurations that suppress checkpoint evidence, fail explicitly if a selected boundary lacks a nonconflicting checkpoint or its evidence cannot register, and record the emitted evidence root against that event's pre-event checkpoint log entry. Optional evidence remains best-effort. The `:replay/simple` profile disallows this override.

Implementation increment (2026-12-14): Full `:world-checkpoints` are now captured during replay only when selected by `:retain-all` or by the configured decision action set for `:decision-nodes-only`; `:omit` performs no full-world checkpoint capture. The existing per-event `:states` output remains intact. Sequential and deterministic-batch paths share this selection logic, and the final strict policy application still validates the declared policy.

Implementation increment (2026-12-14): Canonical benchmark roots now accept `--resume-run-root` only when the persisted lifecycle record identifies the same incomplete benchmark run and sensitivity profile. An OS-managed process lock distinguishes an abandoned process lock from a live invocation; legacy lock markers and `:quiescence-unknown` roots fail closed. Benchmark definition and claim registry snapshots are retained before execution, frozen EDN inputs cannot be replaced, the research pack is restored from its retained copy when omitted, and the lifecycle-state execution-basis record binds the benchmark, manifest/application binding, sensitivity root, research-pack root, coordinator configuration and chunk size; a second binding records the derived coordinator run ID, frozen execution-plan root and chunk-set root so changed executable descriptors cannot silently open a second execution under the same package root. The existing execution-plan writer continues to require an exact frozen-plan match. A focused PostgreSQL integration test now interrupts and resumes the canonical-root lifecycle across JVMs through the public command handler, reconstructs deleted staging from retained results, verifies the package, and compares it with an uninterrupted run. This is local synthetic engineering evidence, not qualification.

Implementation note (2026-12-13): The research execution path now has an initial local recovery implementation over the existing frozen execution manifest and result store. Checkpoint projections and recovery inventory snapshots now derive from one atomic result-store state view. Filesystem recovery receipts bind an opaque result-inventory root; the research consumer stores it as a content-addressed snapshot of result roots used for that projection. Independent verification reloads and validates that exact inventory, so later result additions do not change reproduction; legacy or in-memory receipts without a persisted inventory do not provide that guarantee. Research manifests can optionally commit a starting-basis root and sorted checkpoint evidence references. `resolver-sim.execution.checkpoint` owns the generic rooted binding for manifest, starting basis, optional reached application-state root, generation, fencing identity, semantic dependencies and predecessor, and defines rooted recovery receipts; it binds an application root opaquely and requires the caller to match it during recovery, without reinterpreting it or authorizing application progression. `resolver-sim.research.result-store/filesystem-store` revalidates retained result roots on open and detects multiple valid results for one cell; `resolver-sim.research.execution-checkpoint` captures a rooted work projection, including result roots rejected for a cell-binding mismatch or a genuine result conflict, persists/loads checkpoints and recovery receipts immutably, examines predecessor lineage, compares compatible checkpoints, validates the binding during recovery, and can resume outstanding cells through the existing research parallel executor. Recovery receipts identify rejected result roots and reasons so independent examination does not depend on transient logs. The filesystem result store maintains a monotonic generation/fence record; it can issue the next local recovery fence atomically, and each protected result write rechecks the active authority under a cross-process file lock. The create, recover and resume CLI paths can claim local recovery authority without caller-invented generation and fence values; explicit authority tuples remain available for coordinator integrations. This local fence is not a distributed coordinator lease. Every successor checkpoint must bind a persisted recovery receipt linked to its exact predecessor and predecessor binding. The receipt must also repeat the predecessor manifest root and semantic dependencies, and its retained result inventory and work statuses must exactly match the successor projection. Its generation and fence must match that receipt; authority may remain unchanged, while any authority advance must be established by the receipt. Successor persistence and lineage loading also enforce monotonic work-evidence progression: prior rejected roots and manifest-bound rooted failure receipts remain explicit, completed results cannot disappear or be replaced silently, and any unavailable or conflicting result is represented in the successor projection and receipt. Recovery, resume, and recovery-receipt reproduction validate the complete predecessor chain before using the checkpoint. Successor checkpoints without a receipt are invalid. Resume persists each completed result through the existing result store as its executor entry finishes; the persisted resume path also retains rooted distributed failure receipts incrementally, so results and receipts completed before an interruption remain available even if no successor checkpoint was written. The `execution checkpoint create|verify|compare`, `execution recover`, `execution recovery verify`, and `execution resume` CLI paths expose that research profile through normal command dispatch. The create, verify, compare, recover, recovery-verify and resume commands return structured failure reports with stable reason codes and evidence data when required artifacts are invalid or unavailable. Resume reports an incomplete outcome when execution fails or work remains unresolved, while contested recovery and unpublishable closing checkpoints return the persisted recovery-evidence reference. Recovery admits monotonic results written after the last checkpoint while rejecting loss or silent replacement of previously completed or rejected evidence. This is implementation progress, not qualification. Mandatory execution qualification remains unchecked. Focused fresh-JVM recovery now covers canonical `--run-root` resumption and the V2 pro-rata receipt binding through interrupted research execution; these are local synthetic scenarios, not qualification.

Implementation increment (2026-12-14): Local recovery authority issuance now accepts a minimum generation and allocates at least one generation beyond the referenced checkpoint, even when the local fence file is missing or the store was restored from retained results. This avoids issuing an equal-generation fence that cannot be compatible with the checkpoint's existing authority. The lower-level one-argument claim remains available for initial checkpoint creation.

Known gaps after this increment: The CLI can construct the existing PostgreSQL coordinator from DATABASE_URL and explicit shared result/checkpoint directories, worker identity, lease and sensitivity configuration. The ordinary coordinated runner now retains each execution's staged-file bytes with the detached result rows in a versioned, self-rooted `benchmark-staged-artifact-bundle.v1`, bound to the rooted artifact manifest; on restart it reconstructs a missing staging directory in a temporary sibling and atomically installs it only after the existing artifact-manifest verifier matches. Existing directories are still re-hashed before reuse. The independent execution-checkpoint verifier also validates the bundle schema, self-root and decoded file bytes against the artifact manifest before accepting retained results. Legacy retained results without a bundle fail closed when their staging directory is absent. Coordinated `run-benchmark` interruption and recovery has been demonstrated in a focused fresh-JVM PostgreSQL integration scenario, including runner reduction and published artifact byte equivalence. Canonical `--run-root` fresh-process recovery is now also demonstrated through the public command handler with staging loss, result reconstruction, package verification and comparison to uninterrupted execution. Benchmark reduction and canonical publication remain owned by the existing runner lifecycle after coordinator recovery; the coordinator adapter does not perform either operation. The filesystem research result store now rejects a stale writer in a focused two-JVM test. A focused two-JVM PostgreSQL coordinator test now keeps an old worker alive through lease expiry and replacement; its late completion is rejected as stale. Lower-level capture and resume APIs still accept explicit authority tuples. Existing rooted distributed failure receipts can be carried, but unrooted runtime diagnostics are not persisted as checkpoint evidence. If replacement output differs, recovery persists a contested recovery receipt binding both the prior and replacement roots, and persisted resume stops before successor checkpoint publication, returning the recovery receipt reference through the CLI; no separate distributed failure receipt is emitted for this local evidence contradiction. Checkpoint closure does not authorize application progression. The protected pro-rata adapter in `resolver-sim.pro-rata.application` derives execution-manifest evidence references from validated V1 applied-effect receipts or V2 receipts whose compilation binding, canonical transition and retained-body resolver validate; it binds the resulting state as the manifest starting basis and checks that references and basis are committed. A focused separate-JVM research recovery scenario now carries a V2 receipt with its retained semantic bodies and revalidates the manifest binding in both producer and recovery processes. This is synthetic composition evidence, not application qualification. The bounty settlement adapter in `resolver-sim.economics.with-bounty.obligation-settlement` can bind an already verified settlement and settled payable to a manifest, but does not close researcher-reward issuance or establish qualified recovery of either application obligations or settlement. Researcher-challenge transfer bindings replay the existing RPC verifier and history adapter, but do not make the RPC endpoint a consensus proof. Researcher-challenge composition is now exercised through local persisted generic recovery: a focused scenario binds replayed history, accepted obligation and payout status into a research manifest, resumes retained work, and revalidates the binding. Fresh-JVM recovery reloads the challenge history and checkpoint from the durable content-addressed store before resuming generic work. Certified network checkpoint binding and generic recovery are now exercised in a fresh JVM: the child resolves durable checkpoint evidence, reconstructs the verifier context, checks the manifest binding and resumes generic work. This is synthetic adapter coverage; production source/dependency closure and network qualification remain open. Simulation decision-boundary selection and state recovery are now available, including persisted event-result projections and a generic recovery receipt. Focused tests cover persisted continuation, independent receipt reproduction, and fresh-JVM resume plus recovery verification through the public command handlers. Live competing-worker behavior and qualification remain open. Package extraction readiness remains open. Do not claim full economic continuity or EXE-07 acceptance from these APIs alone.

Implementation increment (2026-12-14): Simulation replay now captures full pre-event `:world-checkpoints` only at the configured strategic decision boundaries when policy is `:decision-nodes-only`; `:retain-all` and `:omit` capture accordingly. The legacy post-event `:states` projection remains available at every event. Sequential and deterministic-batch replay share the boundary predicate and required-evidence registration path, so required evidence is attached to the matching pre-event world entry. This reduces intermediate world retention without changing `:states`; it does not implement simulation recovery or close the simulation qualification criteria.

Implementation increment (2026-12-14): Ordinary replay now resolves its compatibility defaults from the selected protocol. Sew retains `:sew-integrated` metrics and the legacy Sew decision-action set; yield-v1 retains its existing `:yield-provider` metrics. Other protocols use protocol-neutral metric accumulation and an empty default decision-action set, so applications must declare their strategic boundaries to retain decision-only checkpoints. Explicit metric profiles and decision-action declarations still take precedence. This keeps the shared replay kernel from silently applying Sew metric projections or dispute-action names to other applications. These source changes have not been qualified.

Implementation increment (2026-12-14): The shared replay execution loop no longer detects Yield action names or reads Yield-specific world fields to emit accounting evidence. It asks the existing protocol capability registry for optional `:replay/execution-node` evidence; Yield and the legacy Sew adapter explicitly register the compatible accounting projection through their replay extensions. The trace carries that adapter's domain extension and a generic execution-node hash. Protocol-less flag resolution now uses protocol-neutral metrics and no decision-action boundaries; explicit `sew-v1` replay still resolves its legacy profile. This removes the hidden application assumptions from the common execution loop while retaining the existing adapter-owned evidence behavior. Source loading and focused simulation compatibility regressions passed (151 tests, 552 assertions); strategic equilibrium examination and production qualification remain open, as listed below.

Implementation increment (2026-12-14): `contract-model.replay.checkpoints` composes an adapter's serializable world projection with the existing generic execution-checkpoint binding, exposed through the public replay namespace. The rooted artifact commits both the projected state and complete operational EDN world, manifest and starting basis, generation/fence/predecessor, symbolic protocol identity, and a root over the replay continuation context (agents, protocol parameters, scenario ID, remaining events, prior trace, metrics and options). `simulation-resume-inputs-root` exposes that continuation commitment so an existing frozen manifest can pin it; the initial root remains stable across successors while each checkpoint independently commits its current continuation. The artifact persists and loads through the existing durable content-addressed store; load requires the store's durability seal and a caller-selected adapter to confirm that the operational world reproduces the committed projection. `resume-from-execution-world-checkpoint` requires the caller's trusted checkpoint and manifest roots, expected semantic dependencies, validated persisted lineage and coordinator-supplied authority before delegating to the existing `resume-from-snapshot` transition loop, using only the retained continuation. Successor persistence requires a durable predecessor and checks stable execution scope, monotonic authority, exact remaining-event suffix, prior-trace preservation, and event/trace alignment; lineage loading rejects cycles and invalid links. The caller still must establish that the dependency roots are committed by the frozen execution manifest; this adapter does not issue recovery authority. Executable source closure and fresh-process recovery qualification also remain open. Empty-metric resume now initializes from the selected replay metric profile.

Implementation increment (2026-12-14): The existing content-addressed EDN store now uses a registered `#prf/instant` tag for reversible `java.time.Instant` values, preserving nanosecond precision while continuing to reject other unsupported runtime values. Its normal resolve path reads that tag back as `Instant`, allowing temporal context in simulation world states and snapshots to cross the existing durable CAS boundary without lossy conversion. Focused tests cover canonical round-trip, CAS persistence, simulation checkpoint continuation and receipt reproduction through the replay API, and simulation comparison reporting an incompatible manifest scope; these tests have since passed. At this increment simulation recovery was demonstrated through local API calls, but not across a process interruption; a later focused fresh-JVM command scenario is recorded below. Production qualification remains open.

Implementation increment (2026-12-14): Before simulation checkpoint resume, the public replay path now re-executes the consumed event prefix from the first checkpoint in its validated persisted lineage using the selected protocol adapter. It permits continuation only when the independently reproduced operational world root, evidence-bearing trace and metrics equal the retained checkpoint. Examination regenerates evidence in memory so transition identities can be compared; it does not publish or authorize domain state. This detects rooted but semantically fabricated intermediate state, while leaving initial-state authority to the caller's committed starting basis. The local persisted recovery scenario passed at this increment; fresh-JVM simulation resume and recovery verification were subsequently exercised as recorded below. Qualification remains open.

Implementation increment (2026-12-14): The simulation resume path now writes each reproduced and resumed event/trace pair as a self-rooted result projection to the existing CAS, builds the existing generic execution recovery receipt from completed and outstanding event roots, and requires durable installation before reporting recovery success. `load-simulation-recovery-receipt` independently validates the receipt and resolves each retained event result; `load-simulation-event-result` exposes individual projections. `reproduce-simulation-recovery-receipt` checks the stored work inventory against the original event set, replays the completed event prefix from the initial lineage state, and compares every resulting trace entry with its retained projection. The receipt uses caller-provided checkpoint authority and does not itself authorize progression or prove final application acceptance. The local replay-API scenario exercised receipt persistence and independent reproduction at this increment; fresh-process recovery was subsequently exercised as recorded below. Qualification remains open.

Implementation increment (2026-12-14): The existing `execution checkpoint verify`, `execution resume` and `execution recovery verify` command handlers now dispatch explicitly to the simulation profile when selected. The command path resolves the registered protocol, reloads the persisted checkpoint lineage from the CAS, validates the frozen research execution manifest's continuation, semantic-dependency and starting-basis bindings, and persists/reproduces recovery evidence through the public replay APIs. Research remains the default profile. At this increment command registry and source loading had been checked, but no simulation recovery command or process-interruption workflow had been run; a later focused fresh-JVM scenario is recorded below.

Implementation increment (2026-12-14): Simulation recovery verification can now discover the latest receipt through the checkpoint-scoped head and infer its generation and fence; explicit receipt roots and expected authority values remain supported. The simulation `execution recover` path independently reproduces the checkpoint and any retained head receipt without advancing authority; `execution resume` remains the path that claims a new local fence and continues work. The registry makes receipt root and authority options optional to support latest-receipt verification; research verification still requires its explicit receipt and authority inputs in its command handler. At this increment namespace loading and command registry validation had passed, but interrupted-process recovery and independent CLI reproduction had not been run; a later focused fresh-JVM scenario is recorded below.

Implementation increment (2026-12-14): Simulation checkpoint comparison now uses the existing generic execution comparator. The simulation adapter projects each raw continuation event to a work root and each independently replayed trace entry to the same result root used by recovery receipts; both persisted lineages and both checkpoint states must validate and reproduce before comparison. `execution checkpoint compare --checkpoint-profile simulation --protocol ...` exposes it through normal command dispatch and reports scope incompatibility, divergent outcomes, work progress and authority changes without claiming application acceptance. Namespace loading and command-registry validation passed; no comparison workflow or qualification was run.

Implementation increment (2026-12-14): The ordinary `execution checkpoint create` command now also supports `--checkpoint-profile simulation`. It reads an exact EDN input map containing `:world`, `:agents`, `:protocol-params`, `:scenario-id`, `:events`, `:trace`, `:metrics` and `:options`; resolves the registered protocol; checks the full continuation and dependency roots against the frozen manifest; claims the existing local filesystem fence; and persists through the existing durable content-addressed store. This provides a normal CLI entry point for the simulation profile. The supplied operational world is still trusted only through the caller's committed starting-basis root and adapter projection; CLI creation does not independently derive that world. Namespace loading and command-registry validation passed; no checkpoint-create or recovery workflow was run.

Implementation increment (2026-12-14): Simulation-profile `execution resume` now validates the selected checkpoint against the frozen manifest, reloads its lineage, and independently reproduces its retained state before claiming the existing filesystem result-store fence. When generation and fence are omitted, it requires a generation newer than the checkpoint; explicit authority tuples use the same persisted monotonic fence check. The CLI rechecks its claimed tuple before reporting the resume result, so a competing newer local claim prevents stale completion from being reported as successful. This is local fencing over the existing store and does not provide a distributed coordinator lease. The source path has only been namespace-loaded; no concurrent resume or process-interruption workflow was run.

Implementation increment (2026-12-14): The replay loop accepts an optional runtime progress sink after each finalized sequential or deterministic-batch event; ordinary replay leaves it unset. Simulation checkpoint resume first persists a baseline recovery receipt for the checkpoint's consumed prefix, then persists a new immutable receipt and atomically advances a checkpoint-scoped head after every further event. Each receipt inventories only newly persisted results plus the already rooted prefix, so retained event-result writes do not grow quadratically with replay length. The head is a locator, not authority: loading it revalidates the receipt and every referenced CAS result. Updates fail closed on malformed heads, generation rollback, same-generation fence substitution, removed completed work, or changed result roots. Resume independently reproduces any existing head receipt before claiming a newer local fence, and simulation recovery verification can resolve the latest receipt by omitting `--recovery-receipt-root` or passing `latest`. Event and trace projections are linked by sequence while the raw input event remains the work identity, allowing adapter alias resolution to change effective trace fields without changing the committed input. At this implementation increment the source had only been namespace-loaded and command-registry validated. A subsequent focused test covers fresh-JVM resume and independent CLI recovery verification; monotonic competing-worker behavior and qualification remain open.

Implementation increment (2026-12-14): The generic `resolver-sim.execution.api/compare-executions` compares normalized work, scope, authority and state projections while leaving persisted lineage validation to each checkpoint owner. Research and benchmark checkpoint adapters now use it; their persisted comparison entry points validate both predecessor chains before classifying `:identical`, `:valid-successor`, `:compatible-branch`, `:incompatible-scope`, `:conflicting` or `:incomplete-evidence`. Their rooted reports retain full baseline and candidate lineage references, their relation, shared checkpoint roots, conflicting work and outstanding-work fields. `bin/prf execution checkpoint compare` dispatches explicitly to the `research` or `benchmark` artifact profile through `--checkpoint-profile` (research remains the compatibility default). The in-memory comparison forms cannot establish persisted lineage and report `:incomplete-evidence` for lineage-dependent comparisons. This source behavior has not been qualified.

Implementation increment (2026-12-14): Generic recovery receipts can now retain sorted `:recovery/reexecuted-work-roots`. Research resume records the cells actually dispatched through the existing executor; benchmark recovery records chunks newly completed since its predecessor snapshot. The field is optional for backward compatibility and is included in the receipt root when populated. A benchmark lease attempt that produced no completed chunk is not mislabeled as executed work. This source behavior has not been qualified.

Implementation increment (2026-12-14): Researcher-challenge payout replay now treats a recorded-paid assertion as terminal for that obligation within the replayed history. Later payout actions cannot replace it with pending or failed status, preserving the historical settlement assertion through checkpoint binding and recovery. This remains scoped to one replayed history: payout assertions are not chain-authenticated, and independent histories do not share a payment ledger.

Implementation increment (2026-12-14): Generic checkpoint comparison now validates the shape of a consumer-verified lineage claim against the checkpoint binding. A verified vector must contain unique roots, end at the compared checkpoint, and include its declared immediate predecessor; a root checkpoint cannot claim undeclared ancestors. This catches structurally false lineage claims before comparison, while independent persistence and receipt validation remain the checkpoint owner's responsibility. Namespace loading passed; no tests or qualification were run.

Implementation increment (2026-12-14): Checkpoint CLI failure reports now always include a stable operation-level fallback reason when an exception has no domain reason, while preserving structured exception data where available. This makes storage and unexpected runtime failures machine-readable without obscuring more specific validation failures. The command namespace was loaded; no tests or qualification were run.

Implementation increment (2026-12-14): The checkpoint comparison CLI now marks a report valid when comparison completed with a defined outcome, including incompatible scope, conflict, and incomplete evidence. Invalid input remains an invalid report. This keeps report validity separate from whether the checkpoints are comparable and preserves the spec's outcome vocabulary.

Implementation increment (2026-12-14): `execution checkpoint verify --checkpoint-profile benchmark` now loads and validates the benchmark checkpoint's complete persisted predecessor lineage through the existing benchmark adapter. The structured result reports the verified benchmark root, run ID and lineage roots. This validates checkpoint identity and lineage; independent detached-result verification remains the responsibility of the benchmark retained-result verifier.

Implementation increment (2026-12-14): Benchmark checkpoint lineage loading now recomputes each successor recovery receipt from its exact predecessor and successor projections and compares the complete rooted receipt, including completed, outstanding and reexecuted work, rather than checking only its authority and inventory roots. `execution recovery verify --checkpoint-profile benchmark` exposes this reproduction through the ordinary CLI and additionally reloads detached results against the supplied frozen fixed-chunk set. This verifies retained bytes and checkpoint bindings; it does not run benchmark reduction or canonical publication.

Implementation increment (2026-12-14): The existing researcher pro-rata projection now rejects multiple obligations with the same stable reward key, even if approval metadata gives them distinct obligation roots. This prevents one projection from allocating twice for the same policy-scoped contribution. It does not provide cross-history issuance idempotency or payment deduplication; those economic integrations remain open.

Implementation increment (2026-12-15): A focused simulation checkpoint test now persists an initial checkpoint and a partial successor, then resumes the remaining event through the public simulation `execution resume` handler in a fresh JVM. A second JVM invokes `execution recovery verify` against the persisted receipt and reproduces it independently. The resumed final world root matches an uninterrupted replay. The focused simulation checkpoint namespace passed (2 tests, 18 assertions). This is local synthetic engineering evidence; live competing-worker behavior and mandatory qualification remain open.

Implementation increment (2026-12-15): The simulation checkpoint regression now creates two branch-specific manifests and event continuations from the same initial world-state root. Each branch resumes independently, persists its own recovery receipt, and reproduces that receipt; the branch input and manifest roots remain distinct while both execution bindings retain the shared starting basis. This is local synthetic CP-S14 coverage, not strategic-equilibrium qualification.

Implementation increment (2026-12-15): Runtime-rich simulation world roots now project Instants and IEEE floating-point values into typed canonical data, and identify registered module operations by the existing module ID and operation key. Anonymous runtime functions without a stable declared identity fail closed. A focused Sew scenario composes a retained world checkpoint with the existing incentive model, deviation domain and SPE counterfactual evaluator, then independently reproduces the rooted checkpoint-bound summary. The focused test passed (1 test, 11 assertions). This is symbolic local evidence, not executable source/dependency closure or strategic qualification. Six existing subgame-counterfactual test placeholders for bounded alternatives, subgame classification, epsilon/failure outcomes and profitable-deviation witnesses were replaced with concrete assertions; that focused namespace passed (21 tests, 93 assertions).

Implementation increment (2026-12-15): A barrier-controlled two-JVM regression now exercises the existing filesystem research result-store fence. The stale writer claims the current authority and pauses; another process advances the durable generation; the stale writer then submits its retained result and receives `:stale-execution-authority`, with no result persisted. The focused test covers local stale submission across JVMs. The separate PostgreSQL worker-process test for CP-S10 and active-lease snapshot test for CP-S11 are recorded below.

Implementation increment (2026-12-15): A barrier-controlled PostgreSQL integration test starts a stale worker in a separate JVM, expires its lease, claims the chunk under a new worker and fence, and accepts the replacement result. The original process then submits its completion and receives `:stale-fence`; the accepted replacement result remains the coordinator value. This exercises live old-worker rejection across a process boundary in the existing PostgreSQL coordinator and does not run benchmark qualification.

Implementation increment (2026-12-15): PostgreSQL coordinator checkpoint capture now has a focused integration regression with one chunk leased and still active while the checkpoint is taken. The resulting snapshot retains that chunk as `:leased`, records no result for it, and derives both chunks as outstanding in the recovery receipt. The test uses the existing coordinator and checkpoint adapter; it does not exercise concurrent database mutation during the single-statement snapshot. The live stale-worker test pauses an old worker JVM through lease expiry and replacement, then confirms the late completion is rejected while the replacement result remains accepted. The focused PostgreSQL coordinator and result-store namespaces passed together (14 tests, 86 assertions) against a temporary PostgreSQL 16 instance.

Implementation increment (2026-12-15): A focused network checkpoint test now verifies certified checkpoint state and authority evidence bound into a generic research manifest, persists checkpoint evidence in the existing content-addressed store, retains partial generic work, and resumes to a closing checkpoint in a fresh JVM. The child reconstructs the event verifier context, resolves and verifies the certified checkpoint, checks the manifest binding, and resumes the generic work; the parent reloads the resulting checkpoint lineage and independently verifies the retained evidence. Focused verification passed (1 test, 11 assertions). The binding path exposed the missing canonical domain tag `NETWORK_CHECKPOINT_EXECUTION_BINDING_V1`, now registered. This is synthetic adapter coverage; production source/dependency closure and network qualification remain open.

Implementation increment (2026-12-15): Researcher-challenge recovery composition now has a focused persisted workflow through existing entry points. The test creates a signed researcher history through enrollment, claim, submission and accepted review; records a paid payout assertion; verifies a history extension from an earlier checkpoint; binds the resulting history and obligation through `execution-checkpoint-bindings`; builds and validates the ordinary research execution manifest; durably retains the challenge configuration, history and history checkpoint in the existing content-addressed store; retains partial generic work; and resumes to a closing checkpoint through `resume-persisted!` in a fresh JVM. The child process reloads and revalidates the challenge evidence before recovery, then reports the verified application binding. The parent independently reloads the generic checkpoint lineage and challenge evidence and confirms the payout remains a single recorded-paid assertion. The existing V2 pro-rata fresh-JVM recovery regression also passed after extending the shared child process (1 test, 23 assertions). This exposed that the payout-history hash domain was absent from the canonical domain registry; `RESEARCHER_CHALLENGE_PAYOUT_HISTORY_V1` is now registered. Focused verification passed (1 test, 30 assertions), including a retry after generic checkpoint recovery that is rejected as `:payout-already-recorded-paid`. This is synthetic checkpoint composition, not qualification; independent external payment verification remains open.

Authority boundary: This amendment owns generic execution checkpoint and recovery mechanics: work/result retention, outstanding-work reconstruction, fencing, resume and execution evidence. It does not define application-instance identity, domain-specific starting or realised statements, accounting policy, economic closure, or research acceptance. Those remain owned by PRF Manifest Application and Execution V1 and the relevant domain contracts. An execution checkpoint may bind an application state root; it must not replace or reinterpret that state.
Approach
- Reuse existing checkpoint, coordination, evidence and authoritative progression mechanisms.
- Establish the minimum shared checkpoint contract while preserving domain-specific semantics.
- Enable recoverable parallel execution without compromising determinism, authority or economic conservation.

1. Purpose
This amendment extends PRF Execution Foundation V1 to establish checkpoints as explicit boundaries within execution, progression, recovery and forensic examination.

Checkpoints enable PRF to establish:
- Which state execution started from.
- Which work has been performed.
- Which work remains outstanding.
- Which results can be reused.
- Which state has been reached.
- Which evidence supports that state.
- Which authorities have accepted that state.
- Which economic obligations remain outstanding.
A checkpoint must make its guarantees explicit.

Capturing a state does not necessarily establish its validity, availability, acceptance, recoverability or authority.
1.1 Starting statement
Given a frozen manifest, an identified starting state and applicable checkpoint policies, PRF shall support execution and progression through identifiable, examinable checkpoint boundaries.

1.2 Recovery starting statement
Given a previously established checkpoint and its required evidence, PRF shall reconstruct the applicable execution state, establish which work remains valid, determine outstanding work and resume under a valid execution authority without duplicating accepted results or economic consequences.

1.3 Completion statement
Checkpoint-bound execution is complete when the required work has been accounted for, the resulting state has been validated, contributing execution has closed and the applicable completion evidence has been produced.

Application-level semantic progression is specified by the application contract. This amendment concerns the recoverability and evidence of execution work that supports that progression; it does not prescribe the application's economic or research state transitions.


2. Architectural position
Use-case / Programme / Research definition
Purpose, concepts, policies and required work

Execution manifest
Frozen work set and checkpoint policy

Starting checkpoint
Identified and validated starting basis

PRF Execution
Work A
Results and evidence

Work B
Results and evidence

Work C
Results and evidence



Progress checkpoint
Completed work · outstanding work · recovery basis

Closing checkpoint
Validated result set and closure evidence


Assurance Core
ExaminationAcceptanceRatificationCertification

Economic Core
ObligationsAccountingAllocationSettlement



Network checkpoint
Optional certification of accepted evidence state

Plain-text equivalent:
Definition
  -> Execution manifest
  -> Starting checkpoint
  -> Parallel execution
  -> Progress checkpoints
  -> Closing checkpoint
  -> Assurance and/or economic consequences
  -> Optional network checkpoint certification


This represents composable boundaries, not a mandatory linear lifecycle for every application.

3. Checkpoint concepts
3.1 Definition
A checkpoint is an identifiable commitment to an established state, execution basis or evidence collection at a defined boundary.

Its meaning is determined by its applicable profile, underlying definition, evidence and authority.
3.2 Checkpoint profiles
Profile	Meaning
Snapshot checkpoint	Captured application or simulation state
Starting checkpoint	Established initial execution basis
Progress checkpoint	Intermediate execution or programme state
Recovery checkpoint	State from which qualified execution may resume
Decision checkpoint	State from which alternative actions may be examined
Closing checkpoint	Established completion or termination boundary
Assurance checkpoint	Frozen examination basis
Authoritative checkpoint	State established under application authority
Certified checkpoint	State endorsed under an applicable certification policy
Settlement checkpoint	Economic state supported by settlement evidence

These are semantic profiles, not a requirement to implement ten artifact schemas.

Existing artifacts may satisfy multiple profiles when the required properties are independently established.
3.3 Checkpoint properties
A checkpoint definition may require the following properties.
Property	Required meaning
Identifiable	Canonical identity can be established
Reconstructible	Required state can be reconstructed from evidence
Available	Required underlying artifacts can be retrieved
Continuous	Applicable predecessor relationship validates
Comparable	Differences can be examined against another compatible checkpoint
Recoverable	Execution can resume under qualified conditions
Validated	Applicable invariants and predicates have been evaluated
Authoritative	State is established under applicable authority
Certified	Applicable endorsement policy is satisfied
Current observed	Freshness is established relative to configured sources
Economically reconciled	Applicable balances, obligations and payments reconcile

These properties should be integrated with the existing PRF normative concepts foundation.

No property may be inferred solely from the artifact being named a checkpoint.

4. Existing implementation and ownership
The amendment shall reuse the existing checkpoint families reviewed at integration-dev revision dfb2ec695.
Existing implementation	Treatment
contract_model/replay/checkpoints.clj	Retain simulation capture and branching semantics
network/checkpoint.clj	Retain network certification and observation semantics
resubmission/authoritative_checkpoint.clj	Retain authoritative state progression semantics
scripts/assurance/verify_checkpoint.clj	Preserve historical assurance verification
benchmark/distributed/local_coordinator.clj	Reuse coordination, leases and fencing
benchmark/distributed/result_store.clj	Examine for retained execution results
benchmark/distributed/chunk_result.clj	Reuse detached result identity and verification
execution/finalization_lane.clj	Reuse execution closure and finalization
research/execution_manifest.clj	Reuse frozen research work definitions
research/execution_cell_runner.clj	Reuse canonical research results

4.1 Package ownership
Responsibility	Owner
Generic checkpoint references	Shared artifact contracts
Execution recovery checkpoints	prf-execution
Simulation world checkpoints	Simulation
Strategic decision checkpoints	Simulation and adversarial modelling
Assurance checkpoints	Assurance Core
Research acceptance checkpoints	Research and ratification
Authoritative state checkpoints	Application transition foundation
Network certification	Network
Settlement checkpoints	Economic Core

A new standalone prf-checkpoints package is not required.

The execution package shall expose only the checkpoint capabilities necessary for execution and recovery.

5. Manifest integration
5.1 Principle
A manifest defines required work and applicable policies.

A checkpoint establishes state reached relative to those requirements.

A checkpoint must not silently modify the manifest from which it was derived.
5.2 Checkpoint policy
An application, programme or research definition may specify an applicable checkpoint policy.

The policy may establish:
Policy element	Purpose
Starting checkpoint requirement	Required initial state
Capture conditions	When checkpoints must be established
Required properties	Validation, recoverability or authority requirements
Retention	Which checkpoint artifacts must be preserved
Evidence requirements	Required supporting artifacts
Recovery policy	Conditions under which execution may resume
Comparison policy	Compatible checkpoint examination
Certification policy	Optional authority endorsements

Illustrative definition:
{:checkpoint-policy/id :protected-pro-rata-v1

 :checkpoint/starting-required? true

 :checkpoint/required-boundaries
 [:allocation-computed
  :proof-verified
  :admission-completed
  :before-activation
  :after-activation
  :execution-closed]

 :checkpoint/required-properties
 [:identifiable
  :reconstructible
  :validated]

 :checkpoint/recovery-policy
 :reuse-verified-results

 :checkpoint/retention
 :required-evidence}


The representation is illustrative. Existing definition and policy contracts shall be reused.
5.3 Semantic versus operational checkpoints
Semantic checkpoint	Operational checkpoint
Required by an application or research definition	Required for runtime recovery
May affect programme progression	Does not change programme meaning
May require domain-specific validation	Requires execution-state validation
May require independent acceptance	Normally does not require ratification
May bind an authoritative state transition	Must not independently authorise one

For example, a checkpoint required before activating protected pro-rata entitlements is semantic.

Saving completed benchmark results every 100 work units is operational.

Changing operational checkpoint frequency must not change canonical work identities or deterministic results.
5.4 Starting checkpoint binding
Where execution requires an existing state, the manifest must bind its applicable starting checkpoint or state root.

If the starting checkpoint changes, a new execution basis must be established.

The research execution manifest may also bind an optional, sorted map of checkpoint evidence identifiers to canonical roots. Checkpoint capture must carry each declared identifier and root in its semantic dependency binding. The manifest and checkpoint bind these references generically; the owning application or evidence adapter remains responsible for validating the referenced artifact contents and semantics.

Historical execution evidence must retain its original starting basis.

6. Minimal execution checkpoint contract
The execution foundation shall establish the minimum information required to recover and examine a partially completed execution.
6.1 Required semantics
Element	Responsibility
Checkpoint identity	Canonical identification
Execution scope	Identifies the logical execution
Manifest root	Binds required work
Starting basis	Identifies original execution state
Predecessor	Identifies checkpoint lineage where applicable
Execution generation	Identifies applicable coordination authority
Completed results	Identifies retained qualifying work
Outstanding work	Identifies remaining required work
Failure evidence	Identifies unsuccessful work
Dependency basis	Establishes applicable input continuity
Closure status	Distinguishes open and closed execution

Illustrative artifact:
{:artifact/schema "execution-checkpoint.v1"

 :execution/id "research-run-001"

 :execution-manifest/root "sha256:..."

 :execution/starting-basis-root "sha256:..."

 :checkpoint/sequence 3

 :checkpoint/previous-root "sha256:..."

 :execution/generation 2

 :execution/completed-result-set-root "sha256:..."

 :execution/outstanding-work-set-root "sha256:..."

 :execution/failure-evidence-root "sha256:..."

 :execution/dependency-basis-root "sha256:..."

 :execution/closure-status :open

 :checkpoint/root "sha256:..."}


6.2 Avoid duplicate state
The implementation shall first establish whether the existing manifest, coordinator, detached result and result-store artifacts can supply this projection.

A new authoritative execution database or duplicate work ledger must not be introduced merely to represent checkpoints.

Outstanding work should normally be derived from the frozen required work set and validated completed results.

If materialized, the outstanding work set must be independently checked against that derivation.
6.3 Durable recovery
A checkpoint advertised as recoverable must not depend on the continued existence of the original JVM process.

Required artifacts must be persisted through existing storage mechanisms or a minimal compatible local persistence adapter.

A checkpoint containing references to unavailable result artifacts cannot establish recoverability solely through its root.

7. Checkpoint-bound progression
7.1 Progression semantics
Progression establishes movement from one qualified state to another.

A successor checkpoint must bind:
- Its applicable predecessor or starting basis.
- The operation or work that produced the successor.
- The resulting state.
- Applicable validation evidence.
- Applicable authority evidence.
- Any outstanding conditions.
7.2 Reaching versus reached
The amendment shall preserve the distinction between a process attempting to reach a state and the state having been established.
Status	Meaning
Reaching	Required progression work remains underway
Candidate reached	A proposed resulting state has been produced
Validated	Applicable predicates establish that the candidate satisfies the required conditions
Authoritatively reached	Applicable authority has established the resulting state
Closed	No further contributing work may modify the established execution set

These are conceptual distinctions and should be mapped onto existing PRF progression, resolution and closure definitions.

No new universal progression state machine is required.
7.3 Branching and authoritative progression
Multiple computational candidates may coexist without establishing multiple authoritative successors.
Plain-text equivalent: Starting checkpoint → parallel candidate states → validation and policy-authorised selection → authoritative successor checkpoint.

Simulation and research branches may coexist.

Authoritative application transitions must obey their applicable fencing, continuity and mutation rules.

8. Recovery
8.1 Recovery procedure
The execution foundation shall support the following minimum recovery procedure.
Stage	Required behaviour
Resolve	Retrieve checkpoint and required artifacts
Validate	Recompute identities and verify applicable checkpoint properties
Reconstruct	Reconstruct the required execution work set
Examine	Validate retained results against their original work
Reconcile	Derive completed and outstanding work
Fence	Establish valid recovery coordination authority
Resume	Execute remaining eligible work
Collect	Combine retained and newly produced results
Close	Validate coverage and establish closure
Record	Produce recovery and completion evidence

8.2 Recovery outcomes
Outcome	Meaning
Recoverable	Required evidence supports qualified resumption
Partially recoverable	Some work must be recomputed
Dependency unavailable	Required evidence or inputs cannot be resolved
Incompatible	Manifest, inputs or semantic basis do not match
Conflicting	Incompatible retained results or checkpoint histories exist
Already closed	Execution cannot be reopened under its existing generation
Invalid	Checkpoint integrity or applicable validation fails

Recovery must not assume that every stored result is reusable.
8.3 Generation and fencing
Recovery must establish valid attempt or coordination authority before accepting new results.

Where old workers may remain active, the new recovery authority must prevent stale submissions from committing.

Existing lease and fencing mechanisms shall be reused.

Incrementing a generation in an artifact without enforcing it at the actual completion boundary is insufficient.
8.4 Recovery and identity
The following distinction is mandatory.
Identity	Recovery behaviour
Manifest	Preserved
Required work	Preserved
Valid retained result	Preserved
Execution attempt	May change
Coordination authority	May change
Runtime observations	May change
Execution checkpoint	New successor
Economic contribution	Preserved according to applicable entitlement identity
Existing obligation	Preserved
Existing settlement	Preserved

A semantic dependency change may require a new manifest rather than resumption of the original execution.
8.5 Recovery example
Checkpoint recovery
Required work units
1,000



Results retained at interruption
65%



Retained results failing revalidation
10%








Validated reusable results

585


Retained but rejected results

65


Previously unfinished work

350


Work reused585

Work requiring execution415



At the default values, 1,000 work units are required, 650 results were retained, and 65 retained results fail revalidation.

Recovery therefore reuses 585 results and executes the remaining 415.

9. Checkpoints and parallel execution
9.1 Required capabilities
Checkpoint-bound parallel execution shall support:
Capability	Requirement
Common starting state	Independent work can reference the same starting checkpoint
Parallel branches	Alternative states can be examined independently
Intermediate capture	Valid completed work can be retained
Canonical collection	Completion order does not change semantic result identity
Partial recovery	Unfinished work can be resumed
Speculation	Candidate work remains distinct from committed work
Branch comparison	Compatible outcomes can be examined
Closure	Contributing work is sealed before authoritative finalization

9.2 Checkpoint consistency
Checkpoint capture must establish a consistent view of the retained completion set.

A checkpoint must not combine incompatible observations of coordinator state.

For V1, a safe checkpoint boundary may be established using existing coordination mechanisms or a quiescent collection boundary.

A new distributed snapshot algorithm is not required.
9.3 In-flight work
Work that is still executing at the checkpoint boundary must not be recorded as completed.

It may be recorded as an outstanding or observed attempt, but resumption must independently establish whether a valid result subsequently became available.
9.4 Determinism
For deterministic workloads:
Uninterrupted execution

    must produce an equivalent canonical result set to

Checkpointed execution
  + interruption
  + qualified recovery
  + completion


Operational recovery artifacts may differ.

Semantic result identities must remain equivalent where inputs and applicable execution semantics are unchanged.

10. Simulation checkpoints
Existing simulation checkpoint mechanisms shall be preserved.

The amendment introduces three narrowly scoped improvements.
Improvement	Requirement
Configurable decision boundaries	Strategic checkpoint selection can be supplied by an applicable use-case or research definition
Capture efficiency	Avoid retaining unnecessary full-world snapshots where compatible with existing replay requirements
Required evidence enforcement	Failure to produce mandatory checkpoint evidence must not be silently treated as qualified completion

10.1 Existing behaviour
The existing replay implementation captures pre-event worlds and supports retention policies including :retain-all, :decision-nodes-only and :omit.

These policies must remain compatible with existing consumers.

Qualified replay entry points must accept an explicit vector or set of decision action names for `:decision-nodes-only`; when omitted, legacy action names remain the compatibility default. The strict entry point rejects unknown retention policies and malformed decision-boundary declarations.

Unknown checkpoint policy values should be explicitly rejected in new qualified interfaces rather than silently interpreted.
10.2 Conflict preservation
An incompatible checkpoint for an already occupied event or sequence must not silently replace the original.

Depending on the profile, it must be rejected or retained as explicitly conflicting evidence.

Identical repeated capture may be treated idempotently.
10.3 Use-case-defined decision boundaries
Use case	Relevant checkpoint boundaries
Protected pro-rata	Funding, activation, withdrawal and recovery
Cancellation	Request, authorization, execution and resulting state
Appeal bond	Challenge, escalation, resolution and disposition
Researcher interaction	Submission, challenge, examination and ratification
Staking	Commitment, exposure, slashing and withdrawal
Forensics	Observed divergence, reconstructed state and finding

The simulation foundation must not require all applications to use Sew-specific dispute action names to define strategic checkpoints.

11. Evidence and receipts
11.1 Distinct responsibilities
Artifact	Responsibility
Checkpoint	Identifies state at a boundary
Execution receipt	Establishes evidence of performed execution
Recovery receipt	Establishes evidence of resumed execution
Validation result	Establishes evaluated predicates
Acceptance decision	Establishes application or research acceptance
Certificate	Establishes applicable endorsements
Settlement receipt	Establishes economic discharge evidence

These responsibilities may be represented through existing artifact compositions.

They must not be collapsed into a single ambiguous verified or complete status.
11.2 Recovery evidence
Recovery evidence must enable independent examination of:
- Which checkpoint was selected.
- Which manifest was recovered.
- Which retained results were verified.
- Which results were rejected or unavailable.
- Which work remained outstanding.
- Which new execution authority applied.
- Which work was executed again.
- Which resulting checkpoint was reached.
- Whether final coverage and closure requirements were satisfied.
11.3 Evidence lineage
Checkpoint references shall be compatible with the existing evidence DAG and artifact registry.

Historical evidence must not be rewritten when a checkpoint is superseded.

A successor checkpoint may establish a different state, but the previous checkpoint and its applicable evidence remain independently examinable.

12. Checkpoint comparison and forensics
Checkpoint comparison should become a reusable examination capability.
12.1 Required comparison dimensions
Dimension	Examination
Identity	Are the checkpoints identical?
Scope	Do they refer to compatible definitions and manifests?
Lineage	Does one validly descend from the other?
State	Which state elements changed?
Work	Which work was added, completed or remained outstanding?
Results	Which results changed or conflicted?
Dependencies	Which inputs, policies or executables changed?
Authority	Which authority context changed?
Accounting	Which assets, balances or liabilities changed?
Evidence	Which supporting artifacts were added or became unavailable?

The generic execution package owns work, execution and recovery comparison.

Domain-specific state and accounting comparison shall remain the responsibility of applicable adapters.
12.2 Comparison outcomes
:identical
:valid-successor
:compatible-branch
:incompatible-scope
:conflicting
:incomplete-evidence
:invalid


A larger sequence number must not independently establish valid succession.
12.3 Baseline comparison
A checkpoint may serve as an explicitly selected research baseline.

Researchers should be able to compare alternative execution outcomes against the same checkpoint without changing the original baseline.

This supports controlled comparative examination, counterexamples, adversarial modelling and forensic reconstruction.

13. Checkpoints and network certification
The existing Network Checkpoint Protocol V1 remains authoritative for network checkpoint semantics.

The execution foundation shall not create a replacement certification protocol.
13.1 Composition
Execution receipt


Research acceptance


Settlement evidence




Applicable evidence admission
Domain-specific verification and authority

Accepted evidence DAG


Network checkpoint candidate


Policy-certified checkpoint
Applicable membership and endorsement policy

Plain-text equivalent: Domain evidence → applicable admission → accepted evidence DAG → network checkpoint candidate → policy-certified checkpoint.
13.2 Authority limitations
Network certification must not substitute for:
Required authority	Cannot be replaced by
Research ratification	Generic checkpoint certification
Proof verification	Checkpoint endorsement
Capital movement authorization	Network checkpoint
Application transition validation	DAG inclusion
Researcher independence	Multiple checkpoint signatures
Settlement verification	Checkpoint inclusion
Availability	Content-addressed identity

13.3 Currentness
Where an application requires a recently observed certified network head, it may reference the existing network checkpoint observation mechanisms.

Freshness, source independence and conflict handling remain governed by the Network Checkpoint Protocol.

V1 execution recovery must not require live network certification.

14. Incentives and economic continuity
14.1 Principle
Checkpoints preserve economic continuity; they do not create economic authority.

An execution checkpoint may reference existing contribution, acceptance, obligation or settlement artifacts.

It must not independently:
- Create a reward entitlement.
- Authorize funding.
- Authorize payment.
- Distribute a bond.
- Modify an obligation.
- Declare a payment settled.
14.2 Economic progression
C0

Starting economic basis
Applicable funding, incentive policy and existing obligations.


C1

Execution contributions
Attributed work and qualifying results.


C2

Acceptance
Applicable accepted contribution or research finding.


C3

Obligations
Recognised liabilities under the incentive policy.


C4

Allocation
Authorised distribution and outstanding shortfall.


C5

Settlement
Verified payment and reconciled remaining liability.


Plain-text equivalent: Economic starting basis → contributions → acceptance → obligations → allocation → settlement.

These are possible economic checkpoint boundaries, not mandatory new lifecycle stages.
14.3 Contribution identity across recovery
A recovered execution attempt must not independently generate a second entitlement for the same accepted contribution.

The applicable incentive policy must distinguish:
Event	Economic significance
First qualifying contribution	Potential entitlement
Retried execution attempt	Not automatically a new entitlement
Replayed receipt	No additional entitlement
Reconstructed accepted result	Existing entitlement preserved
Independently contracted examination	May establish a separate entitlement
Newly authorised challenge	May establish a separate bond or reward lifecycle

The execution attempt identifier alone is insufficient as an economic entitlement identifier.
14.4 Settlement recovery
Recovery after a possible payment must establish the authoritative status of the obligation and any external payment before attempting settlement again.

If payment status is unknown, the result must remain unresolved.

Local checkpoint absence is not evidence that an external payment did not occur.
14.5 Subsequent challenges
A later challenge to an accepted contribution must not rewrite earlier checkpoint or settlement history.

Where an accepted challenge creates economic consequences, those consequences must be represented through separately authorised obligations, adjustments, bond dispositions or recovery operations.
14.6 Accounting invariants
The existing accounting foundation must establish applicable conservation across checkpoint boundaries.

For an existing obligation:
\[
L_{\mathrm{before}}
=
P_{\mathrm{settled}}
+
L_{\mathrm{remaining}}
+
A_{\mathrm{authorised}}
\]

Where:
Term	Meaning
\(L_{\mathrm{before}}\)	Liability before settlement
\(P_{\mathrm{settled}}\)	Verified settled amount
\(L_{\mathrm{remaining}}\)	Remaining outstanding liability
\(A_{\mathrm{authorised}}\)	Applicable authorised net liability reduction excluding payment

The equation must be adapted to the authoritative accounting profile where new liabilities or upward adjustments occur.

Checkpoint recovery must not silently discard outstanding obligations.

15. Protected pro-rata reference progression
Protected pro-rata shall provide the first economic reference for checkpoint composition.
Boundary	Required commitment
Starting statement	Initial state, requests, available capital and policy
Allocation computation	Allocator inputs, outputs and calculation identity
Proof generation	Exact proof artifact and statement binding
Verification	Applicable verification evidence
Admission	Authoritative admission decision
Funding	Applicable authorization and observed funding
Activation	Activated entitlement state
Withdrawal	Updated claim and accounting state
Recovery	Outstanding work, entitlements and liabilities
Closure	Applicable terminal state and supporting evidence

Starting statement
Checkpoint P0

Simulation and research
Parallel comparative and adversarial branches

Allocation computation
Canonical allocation result



Proof · Verification · Admission
Separately established evidence boundaries

Pre-activation checkpoint
Validated and authorised activation basis

Authoritative activation
Application mutation boundary

Withdrawal progression
Claims · recovery · accounting · settlement

Closing checkpoint


Plain-text equivalent: Starting statement → simulation and allocation → proof → verification → admission → qualified pre-activation basis → authoritative activation → withdrawal progression → closure.

These are conceptual dependencies. The existing protected pro-rata funding and activation ordering remains authoritative.
15.1 Important boundary
A checkpoint taken after successful allocation computation does not establish cryptographic proof verification.

A checkpoint taken after proof verification does not establish application admission.

A checkpoint taken after admission does not establish successful activation.

A checkpoint taken after activation does not establish completed withdrawals.

Each checkpoint must accurately represent which conditions have actually been satisfied.

16. Research and adversarial modelling reference
The existing research execution manifest shall be the primary computational reference.

Qualification must demonstrate:
Scenario	Required result
Common research starting checkpoint	Reproducible starting basis
Multiple policy branches	Independently comparable results
Parallel execution interruption	Retained results preserved
Execution recovery	Remaining work correctly derived
Alternative strategic actions	Branch-specific results
Repeated researcher examination	Distinct attribution where supported
Conflicting conclusions	Evidence preserved for resolution
Ratification	Separate applicable acceptance decision
Incentive evaluation	No duplicate entitlement across recovery

Researchers must be able to distinguish alternative simulated outcomes from conflicting authoritative decisions.

17. Public API
The execution foundation should expose a narrow checkpoint interface.
;; Construct or project an execution checkpoint.
(build-checkpoint execution-state)

;; Validate structure, identity and applicable properties.
(validate-checkpoint checkpoint context)

;; Establish required recovery conditions.
(recovery-basis checkpoint manifest evidence)

;; Determine validated completed and outstanding work.
(reconcile-execution checkpoint manifest evidence)

;; Resume execution under qualified coordination authority.
(resume-execution! recovery-basis options)

;; Compare compatible checkpoint projections.
(compare-checkpoints left right context)

;; Examine checkpoint lineage.
(verify-checkpoint-lineage checkpoint predecessors)

;; Construct applicable recovery evidence.
(build-recovery-receipt recovery-result)


These names describe capabilities, not mandatory new functions.
17.1 Interface constraints
The implementation must preserve explicit storage and authority boundaries.

A generic checkpoint verifier must not imply that domain-specific predicates, authoritative transitions or economic settlement have been verified unless the corresponding verifier was actually invoked.
17.2 Command surface
Subject to examination of existing commands, the intended researcher-facing capabilities are:
bin/prf checkpoint inspect
bin/prf checkpoint verify
bin/prf checkpoint compare
bin/prf checkpoint lineage
bin/prf checkpoint reconstruct


Execution-specific capabilities:
bin/prf execution checkpoint create
bin/prf execution checkpoint verify
bin/prf execution checkpoint compare
bin/prf execution recover
bin/prf execution recovery verify
bin/prf execution resume


Command implementation should follow existing PRF conventions and reuse current artifact-specific verifiers.

A generic command must dispatch by an explicitly supported artifact profile rather than applying an inappropriate verifier.

The existing `execution checkpoint verify`, `execution checkpoint compare`, `execution recover`, `execution resume` and `execution recovery verify` commands support `--checkpoint-profile simulation`. They use `--protocol` to select the registered adapter and `--checkpoint-dir` as the shared content-addressed store for checkpoints, event results, recovery receipts and the mutable head locator. The frozen execution manifest must commit `:simulation/initial-resume-inputs-root` and `:simulation/execution-dependencies-root` in `:checkpoint/evidence-roots`, and must contain `:checkpoint/starting-basis-root`. The dependencies EDN supplied to the commands must include the selected protocol root and initial continuation root, and its sorted map root must match the manifest binding. Simulation checkpoint comparison also requires `--protocol`; it reproduces both persisted checkpoint lineages before classifying their generic work projections. Simulation `recover` requires `--protocol`, replays checkpoint and retained receipt evidence, and does not advance authority. Simulation `resume` can claim the next local filesystem-store fence when generation and fence are omitted; recovery verification can infer both from the selected receipt, and can use the checkpoint's latest receipt head by omitting `--recovery-receipt-root` or passing `latest`. Explicit authority tuples remain available to coordinator integrations. The head locator does not replace a distributed coordinator lease.

18. Checkpoint invariants
ID	Invariant
CP-I01	Checkpoint identity is canonically reproducible.
CP-I02	A checkpoint binds its applicable execution or state scope.
CP-I03	Required manifest identity remains unchanged during ordinary recovery.
CP-I04	Required work cannot silently disappear between checkpoints.
CP-I05	Retained results are independently revalidated before reuse.
CP-I06	Completed and outstanding work reconcile against the required work set.
CP-I07	In-flight work cannot be represented as verified completion.
CP-I08	Missing evidence cannot establish recoverability.
CP-I09	Stale execution authority cannot commit recovered work.
CP-I10	Incompatible semantic dependencies prevent ordinary recovery.
CP-I11	Conflicting checkpoint evidence cannot be silently overwritten.
CP-I12	Checkpoint sequence alone does not establish valid progression.
CP-I13	Operational checkpoint frequency does not alter semantic work identity.
CP-I14	Qualified recovery preserves deterministic result equivalence.
CP-I15	Closed execution cannot be silently reopened.
CP-I16	Checkpoint capture does not establish application authority.
CP-I17	Checkpoint certification does not establish domain acceptance.
CP-I18	Recovery does not duplicate economic entitlements.
CP-I19	Recovery does not duplicate settled payments.
CP-I20	Outstanding liabilities remain represented across recovery.
CP-I21	Historical evidence remains independently examinable.
CP-I22	Checkpoint guarantees are reported according to established evidence.


19. Required qualification scenarios
These scenarios extend the existing Execution Foundation qualification suite.
ID	Scenario	Expected behaviour
CP-S01	Interrupted parallel execution	Valid completed work retained
CP-S02	Recovery in a fresh JVM process	Qualified execution resumes
CP-S03	Missing retained result artifact	Result recomputed or recovery blocked
CP-S04	Corrupted retained result	Result rejected
CP-S05	Different manifest supplied during recovery	Recovery rejected
CP-S06	Semantic dependency changed	Incompatible recovery rejected
CP-S07	Operational concurrency changed	Canonical results preserved
CP-S08	Duplicate retained result	Idempotent handling
CP-S09	Conflicting retained result	Conflict retained and reported
CP-S10	Old worker submits after recovery	Stale completion rejected
CP-S11	Checkpoint captured with active workers	Consistent completion basis preserved
CP-S12	Required work omitted	Successful closure prevented
CP-S13	Recovery attempted after closure	Reopening rejected
CP-S14	Multiple simulation branches	Common starting basis preserved
CP-S15	Custom strategic checkpoint policy	Use-case-specific boundaries respected
CP-S16	Mandatory checkpoint evidence emission fails	Qualified completion prevented
CP-S17	Incompatible checkpoints compared	Incompatible scope reported; invalid input rejected
CP-S18	Conflicting certified network checkpoints	Conflict retained, no implicit fork choice
CP-S19	Repeated reward evaluation after recovery	No duplicate obligation
CP-S20	Payment occurred before interruption	No duplicate payment
CP-S21	Payment status unavailable	Settlement remains unresolved
CP-S22	Pro-rata shortfall recovery	Remaining liabilities preserved
CP-S23	Research acceptance subsequently challenged	Historical evidence preserved
CP-S24	Uninterrupted versus recovered execution	Equivalent canonical result set

19.1 Qualification priorities
Scope	Scenarios
Mandatory execution recovery	CP-S01–13, CP-S24
Simulation and forensic integration	CP-S14–17
Network certification	CP-S18, reusing existing network qualification
Economic and assurance integration	CP-S19–23

The existing simulation, researcher incentive and economic assurance work should be reused.

These scenarios do not require a separate checkpoint simulation framework.

20. Amendments to existing implementation tasks
No separate Linear project is required.

The existing EXE-01–10 work packages shall be extended as follows.
Task	Amendment
EXE-01	Include checkpoint ownership, recovery mechanisms and persistence inventory
EXE-02	Ensure consistent parallel completion boundaries
EXE-03	Define checkpoint properties, manifest bindings and recovery contracts
EXE-04	Expose minimal checkpoint interfaces through prf-execution
EXE-05	Implement qualified recovery using existing coordination and result mechanisms
EXE-06	Establish checkpoint lineage, recovery evidence and contribution continuity
EXE-07	Preserve obligation and settlement identity across recovery
EXE-08	Qualify research, benchmark and protected pro-rata checkpoint composition
EXE-09	Add checkpoint adversarial and recovery qualification scenarios
EXE-10	Examine checkpoint dependencies as part of package extraction readiness

20.1 Additional implementation requirements
EXE-01 — Inventory

Establish whether current result-store and detached-result mechanisms already provide durable recovery capabilities sufficient for V1.

Do not implement a new checkpoint state model before this examination.

EXE-03 — Contracts

Define the minimum checkpoint and recovery projection. Preserve existing simulation, authoritative and network checkpoint identities.

EXE-05 — Recovery

Demonstrate actual interruption and resumption across separate JVM processes.

An in-memory reconstruction test alone does not qualify durable recovery.

EXE-06 — Evidence

Enable independent reconstruction of retained, rejected and recomputed work.

EXE-07 — Economic continuity

Demonstrate that recovery preserves existing entitlement and obligation identities. Where settlement integration is not qualified, explicitly retain that limitation.

21. Implementation progression
Inventory existing checkpoint and recovery mechanisms
EXE-01

Shared contracts and package boundary
EXE-02–04

Checkpoint-bound execution and recovery
EXE-05 · First substantive recovery milestone

Evidence and forensics
EXE-06Lineage and examination

Economic continuity
EXE-07Entitlements and settlement



Reference consumers and qualification
EXE-08–09

Plain-text equivalent: Inventory → shared contracts → package boundary → durable checkpoint recovery → forensic and economic integration → reference qualification.

The initial package refactor need not wait for full checkpoint, network and economic integration.

22. Explicitly excluded
Exclusion	Rationale
Universal checkpoint schema	Existing profiles make different guarantees
Standalone checkpoint package	Common implementation boundary not yet established
New distributed snapshot protocol	Local consistent capture is sufficient for V1
New workflow engine	Existing programme and coordination machinery
New consensus protocol	Existing network checkpoint protocol
Mandatory blockchain anchoring	Storage and authority independence
Mandatory network certification	Local execution must remain independently usable
Automatic fork choice	Requires explicit applicable authority
Automatic payment upon checkpoint	Violates economic authority boundaries
New settlement implementation	Reuse existing Economic Core capabilities
Mandatory checkpoint at every event	Excessive storage and execution overhead
Retroactive rewriting of existing roots	Historical integrity must be preserved


23. Acceptance criteria
Checkpoint amendment acceptance
21 of 22 requirements checked
Reset

The first four checked items record the inventory in §4, ownership table in
§4.1, rooted manifest references in
`framework/src/resolver_sim/research/execution_manifest.clj` and their
checkpoint binding, and explicit disclosure of unsupported downstream
capabilities. Two further source checks record preservation of the existing
network, simulation and benchmark checkpoint identities, and the separation
between network checkpoint certification and research/domain acceptance. The
four Evidence and Progression checks record source-level lineage loading and
validation, structured CLI failure reports, generic execution comparison
through the research, benchmark and simulation adapters, and the separation
between checkpoint closure and application progression. Six recovery checks
are now backed by focused local tests: consistent capture and resumed
simulation through the normal replay API, retained-result validation and
outstanding-work reconstruction, fresh-JVM research recovery, stale authority
rejection, and equivalence with uninterrupted sequential and thread-pool runs.
The separate-JVM research scenario also carries and checks a contribution root
from frozen manifest evidence through the recovered checkpoint and receipt.
These synthetic tests are engineering evidence, not production qualification.
Focused economic integration tests also cover duplicate obligation and
reservation rejection, stable reward-key duplication, preservation of verified
paid amounts and settlement-batch roots through bounty shortfall recovery, and
rejection of a later payout status that would overwrite a recorded-paid
assertion. The focused economics, reward and researcher-challenge namespaces
passed (42 tests, 337 assertions). These guarantees are scoped to the supplied
allocation/replay history; no cross-history issuance registry or authenticated
external payment ledger is established. Focused replay compatibility regressions then passed with the pinned Sew runtime enabled (151 tests, 552 assertions), covering existing replay, batch, Yield, Sew and researcher-strategy behavior after the protocol-neutral checkpoint-policy fix. This is regression evidence, not qualification. The research, coordinated benchmark-runner, V1 and V2 pro-rata manifest consumers, and canonical `--run-root` CLI now have focused synthetic recovery coverage. Mandatory qualification remains open.

Economic checkpoint scenarios CP-S19–21 now have a focused composition through
the fresh-JVM researcher-challenge recovery path. It replays the same accepted
history twice, carries a recorded-paid assertion across interruption, and
preserves a second accepted obligation with no payment assertion as unresolved.
The subsequent challenge also leaves both obligations and the payment record
intact. CP-S22 now composes the existing bounty shortfall allocator with
generic checkpoint capture and recovery: the manifest binds the retained
allocation and obligation-set roots, then independent shortfall replay checks
that liability amounts, funded-unpaid amounts and obligation records persist.
This is focused in-process synthetic evidence. No shared authenticated payment
ledger or cross-history issuance registry is established, and payment records
remain external assertions. These are disclosed integration limits, not
qualification claims.

The research checkpoint test source also covers a deleted retained result:
recovery records the prior result as unavailable, reconstructs the cell as
outstanding, and routes recomputation through the normal research executor.
The fresh-JVM scenario now uses a producer JVM to execute and persist the
initial cell, waits for that process to exit, then starts a separate recovery
JVM against the retained files. It checks idempotent duplicate retention and
then compares recovery against uninterrupted execution. It also covers
rejecting a substituted manifest and semantic dependencies, and compares the
recovered result set against both sequential and thread-pool uninterrupted
execution. It also covers stale result-store authority rejection during
persisted resume. Separate cases reject malformed retained result bytes before
resumed work can proceed and check that the closing successor cannot be
reopened. A separate case rejects closing while manifest work remains
outstanding. A stale writer is expected to be unable to persist after
authority advances. Focused execution passed for the research checkpoint
namespace (5 tests, 31 assertions); this does not constitute qualification.

The protected pro-rata reference consumer has focused coverage for binding
rooted applied-effect receipts to the execution manifest's starting state and
evidence roots, including rejection of state or evidence substitution. Its V2
receipt and retained compilation bodies are now carried through the separate
producer and recovery JVMs, and each process verifies the manifest binding
before its checkpoint operation. Economic continuity remains unproven.

The PostgreSQL benchmark coordinator captures a partial run through its normal
coordinator view, persists and reloads the checkpoint, reconstructs completed
and outstanding chunk work, then captures a successor and reloads the
independently verifiable lineage. The ordinary benchmark runner also has a
fresh-JVM interruption scenario using the real PostgreSQL coordinator, dummy
protocol, result store, and persisted checkpoint path. It deletes the worker's
staging tree, expires the abandoned lease, resumes through `run-benchmark`,
reconstructs staged artifacts from the retained result bundle, and compares
the reduced result projection and published artifact bytes against an
uninterrupted run. This exposed and fixed both a staged artifact root adapter
mismatch and a checkpoint chunk-set field mismatch. The focused PostgreSQL
coordination namespace passed (9 tests, 53 assertions) against a temporary
local PostgreSQL 16 instance. This synthetic scenario is engineering evidence,
not benchmark qualification; production qualification and economic continuity
remain open.

Focused verification update (2026-12-14): The content-addressed-store,
simulation replay-checkpoint, research execution-checkpoint, protected pro-rata
application-checkpoint, and PostgreSQL benchmark coordination namespaces passed
together: 34 tests and 428 assertions. This includes simulation continuation,
persisted recovery-receipt reproduction and incompatible-scope comparison,
separate-JVM research resumption and equivalence checks, applied-effect receipt
binding and contribution-root continuity, and benchmark
coordinator capture/persistence/successor recovery. The
run did not execute qualification or the full suite. Full benchmark runner
interruption/reduction equivalence is now covered by the focused scenario above;
production qualification and economic continuity remain open.

Focused verification update (2026-12-15): The research checkpoint namespace
passed (6 tests, 38 assertions), including V2 pro-rata receipt verification in
both producer and recovery JVMs and stale filesystem result submission from a
separate JVM. The simulation checkpoint namespace passed (3 tests, 23
assertions), exercising two branch continuations from one shared starting basis,
public resume and recovery-verification handlers in separate JVMs, and matching
the resumed world root to uninterrupted replay. The
PostgreSQL coordinator and result-store namespaces passed together (14 tests,
86 assertions), including an active-lease checkpoint snapshot and a live stale
worker process rejected after lease replacement. Together with the earlier
canonical `--run-root` recovery test, these are focused synthetic engineering
evidence. Mandatory qualification and broader economic continuity remain open.

Focused CP-S16 coverage (2026-12-15): A focused replay test forces checkpoint
evidence registration to return no receipt while required evidence is enabled.
The replay raises `:required-checkpoint-evidence-failed`, preventing a
successful completion. This verifies the evidence-emission failure path in
addition to the existing missing-boundary/policy-disabled case. This is local
synthetic engineering evidence and does not constitute qualification.

Focused CP-S23 composition coverage (2026-12-15): The researcher-challenge
recovery scenario now extends the signed history with a review withdrawal
after the separate-JVM execution recovery closes. It verifies that the
previously persisted challenge configuration, accepted history and checkpoint
remain reproducible, and that the later challenge preserves the historical
acceptance, obligation and recorded-paid assertion. The accepted checkpoint
remains a snapshot of its original history; the subsequent challenge is an
append-only domain transition, not a reopening or rewrite of that closed
execution. This is local synthetic engineering evidence, not qualification or
independent external payment verification.

Focused CP-S22 composition coverage (2026-12-15): The bounty shortfall test
binds a recovered shortfall allocation and its obligation set into a normal
research execution manifest, captures and recovers through the existing
research checkpoint API, then replays the shortfall allocation and compares
liability totals, funded-unpaid amounts and obligation records. The focused
test passed (1 test, 10 assertions). It does not establish production
qualification or authenticated payment verification.

Focused economic checkpoint verification (2026-12-15): The CP-S22 shortfall
composition and the fresh-JVM CP-S19–21/23 researcher-challenge scenario passed
together (2 tests, 38 assertions). This remains synthetic engineering evidence;
mandatory execution qualification stays open.


Checkpoint foundation
[x] Existing checkpoint families inventoried
[x] Ownership and profile distinctions documented
[x] Manifest checkpoint references supported
[x] Existing canonical identities preserved


Recovery
[x] Consistent checkpoint capture demonstrated
[x] Retained results independently revalidated
[x] Outstanding work correctly reconstructed
[x] Fresh-process recovery demonstrated
[x] Stale authority rejected
[x] Recovered and uninterrupted results equivalent


Evidence and progression
[x] Checkpoint lineage independently examinable
[x] Required evidence failures explicitly reported
[x] Checkpoint comparison supported for execution scope
[x] Execution closure and authoritative progression remain distinct


Economic and assurance boundaries
[x] Contribution identity preserved across recovery
[x] Duplicate obligations prevented by applicable economic integration
[x] Existing settlement status preserved
[x] Network certification does not imply domain acceptance


Qualification
[ ] Mandatory execution recovery scenarios pass
[x] Existing simulation behaviour preserved
[x] Reference consumers demonstrated
[x] Unsupported downstream capabilities explicitly documented

 Copy acceptance criteria
A checkpoint artifact, package API or passing serialization test alone is insufficient to establish qualified recovery.

Execution recovery must be demonstrated through actual retained results, interruption, revalidation and successful resumption.

24. Estimated additional implementation effort
Work	Estimated additional effort
Checkpoint inventory and ownership	0.5 day
Manifest and checkpoint contracts	0.5–1 day
Durable execution recovery	1–3 days
Evidence, lineage and comparison	1–2 days
Simulation checkpoint improvements	0.5–1 day
Economic continuity integration	1–2 days
Qualification	1–2 days
Total	5.5–11.5 engineering days

This is the estimated additional effort before accounting for overlap with existing EXE-01–10 tasks.

The principal uncertainty is whether existing result stores and coordination mechanisms already support sufficient durable recovery.

I would prioritise the inventory, checkpoint contracts and actual recovery implementation before expanding checkpoint command coverage or network integration.

25. Engineering agent starting statement
Implement the PRF Execution Foundation V1 — Checkpoint, Recovery and Progression Amendment as an extension of the existing EXE-01–10 work packages.

Begin by examining the existing simulation replay, network certification, authoritative resubmission, historical assurance, execution coordination and result-store mechanisms.

Preserve their respective identities, ownership and semantics.

Establish a minimal execution checkpoint and recovery contract bound to the existing frozen manifest, retained results, required work, semantic dependencies and coordination authority.

Reuse existing detached results, result stores, leases, fencing, validation, evidence registration and finalization mechanisms wherever possible.

Do not introduce a universal checkpoint schema, a separate checkpoint package, a new scheduler, a new consensus protocol or a duplicate authoritative execution state model.

Support configurable use-case checkpoint boundaries while distinguishing semantic progression checkpoints from operational recovery checkpoints.

Demonstrate actual interrupted execution and qualified resumption in a separate JVM process. Revalidate retained results, derive outstanding work, reject stale authority and establish equivalent canonical results to uninterrupted execution.

Preserve the distinction between checkpoint capture, validation, reaching, authoritative progression, acceptance, certification, economic obligation and settlement.

Ensure recovery does not duplicate contribution entitlements, economic obligations or settled payments. Where downstream integration is not qualified, explicitly report that limitation.

Use the existing research execution manifest as the first computational reference and protected pro-rata as the first economic progression reference.

Do not claim durable recovery or economic continuity based solely on artifact construction, API presence or in-memory tests.





26. Architectural outcome
The combined Execution Foundation and this amendment establish the following reusable PRF composition.
Foundation	Establishes
Concepts	Meaning and required properties
Definitions	Applicable semantics
Manifests	Required work and policies
Starting statements	Initial execution and economic basis
Execution	Performed computation
Checkpoints	Established intermediate states
Progression	Movement between states
Recovery	Qualified continuation
Receipts	Evidence of performed operations
Forensics	Examination and reconstruction
Consensus	Applicable collective decisions
Ratification	Independent acceptance
Incentives	Economic consequences
Settlement	Authorised discharge of obligations
Closure	Established completion boundary

The important architectural outcome is that PRF can support manifest-defined work that is independently executable, interruptible, recoverable, examinable, verifiable and economically accountable.

This provides a meaningful foundation for the eventual PRF network while retaining immediate usefulness for local research, simulation and protected pro-rata programmes.
Assumptions
- This amendment extends the existing Execution Foundation specification rather than replacing it.
- Existing checkpoint implementations remain authoritative within their respective domains.
- Durable local recovery is required; live distributed recovery is deferred.
- No new mandatory on-chain components are required.
- The contract began from the previously inspected repository revision; the implementation note above records subsequent source changes and limitations.
- Linear tasks have not been modified.
