PRF Research Combination and Completion V1
Composition, Coverage, Provenance and Closure
Proposed location: docs/specs/PRF_RESEARCH_COMBINATION_AND_COMPLETION_V1.md

Contract status: Frozen contract for RCC-02 through RCC-07
Implementation status: Partial; see §19.4 for verified support and open acceptance gaps.
Reference use case: Protected pro-rata withdrawal research
Scope: Minimal library implementation, canonical artifacts, researcher CLI and end-to-end qualification. This document freezes semantics; it does not claim those operations are implemented.
Approach
- Extend the existing research verification, differential analysis and outcome closure machinery.
- Introduce two deterministic operations: combine and complete, with independently verifiable outputs.
- Demonstrate the complete workflow using protected pro-rata withdrawal research, including contradictory findings, incomplete coverage and adversarial scenarios.
1. Starting statement
PRF supports defining, executing, verifying, reproducing and comparing research.

However, researchers must also be able to combine independently produced results and establish whether the requirements of a research question or use-case manifest have been satisfied.

V1 shall enable researchers to:
1. Combine compatible research artifacts without losing their individual provenance.
2. Preserve differences, disagreements and counterexamples.
3. Evaluate combined research against explicitly defined completion requirements.
4. Identify missing evidence, scenarios, verification or other prerequisites.
5. Produce independently verifiable combination and completion artifacts.
6. Use those artifacts as inputs to subsequent research, review and ratification.
Research must be composable without becoming less trustworthy through composition.
2. Existing implementation and reuse
I checked the relevant documentation and source files on the PRF integration-dev branch.

There is already a useful implementation foundation. The audit below names the callable contract and its boundary; it does not claim any item already implements research combination or completion.

| Existing component | Source and callable contract | Reuse in RCC | Boundary |
|---|---|---|---|
| Research definition | `framework/src/resolver_sim/benchmark/research_definition.clj`; `freeze-research`, `requirement-margin`, `evaluate-requirement` | Frozen definition root and existing exact-integer margin measure | Measure observation meaning is resolver-owned; no general scenario or invariant extraction |
| Research execution | `framework/src/resolver_sim/benchmark/research_workflow.clj`; `verify`, `reproduce`, `differential` | Verify existing execution contexts, preserve differential results, and rederive rooted cumulative progress or baseline/protected reports; the differential adapter lets a rooted report serve as `:comparison-verified` evidence | Progress reports require exact bindings; baseline/protected reports allow definitions differing only by target revision and mark changed methods not comparable |
| Analysis closure | `framework/src/resolver_sim/benchmark/research_analysis_closure.clj`; `verify-closure` | Validate incentive-analysis command/model/domain/assignment/outcome closure | Domain-specific; evidence class is derived from the deviation-domain declaration, not proof of kernel invocation |
| Outcome manifest | `framework/src/resolver_sim/benchmark/outcome_manifest.clj`; `validate-manifest`, `outcome-complete-for-command?`, `exact-claim-scope?`, compatibility helpers | Retain requested-output completeness and compatible outcome scope checks | Closes command outputs; it is not research-question requirement completion |
| Rooted analysis comparison | `framework/src/resolver_sim/benchmark/research_analysis_comparison.clj`; `compare-analyses`, `verify-comparison` | Reuse rooted coordinate comparison and independently rederive its projection | RCC source adaptation checks definition, subject, revision and scope bindings; it does not verify source-analysis provenance |
| Rooted analysis composition | `framework/src/resolver_sim/benchmark/research_analysis_composition.clj`; `compose-analyses` | Reuse exact integer operators and preserve no-claim-promotion boundary | Numeric coordinate composition only; not `research-combination.v1` |
| Benchmark manifest | `framework/src/resolver_sim/benchmark/manifest.clj`; `build-manifest`, `validate-manifest`, research binding and all-of policy | Reuse frozen definition binding and existing `:research-requirements` measure selection | Does not define the new completion artifact or a generic typed requirement evaluator |
| Artifact resolution | `framework/src/resolver_sim/io/content_addressed_store.clj`; `resolve-artifact`, `verify-stored-artifact` | Resolve canonical bytes by content root before type-specific verification | Resolution is not semantic verification; caller supplies type-specific verifier and dependency closure |
| Command registry and adapters | `framework/resources/prf/commands/registry.edn`, `framework/src/resolver_sim/commands/research.clj`, `framework/src/resolver_sim/cli/dispatch.clj` | Extend existing `research` command family in RCC-04 | RCC adds `research combine` and `research complete` and extends `research verify`; registered sources support benchmark run packages and independently verified nested combinations |
| EAS local composition and replay | `framework/src/resolver_sim/research/composition.clj`, `framework/src/resolver_sim/protocols/research_withdrawal.clj`, and `examples/researcher-incentive/eas-08/` | Reference evidence for withdrawal lifecycle and challenge-related source artifacts | Protected withdrawal lifecycle composition is application-specific and cannot stand in for generic research combination |

`evaluation/scenarios/` is the current scenario tree. EAS-08 withdrawal research inputs are under `examples/researcher-incentive/eas-08/`; the local EAS benchmark archive and its limits are documented at `evaluation/benchmarks/archived/eas-08-rcc-invariant-run-2026-12-11/README.md`. These are existing inputs, not a generic researcher fixture adapter.

Relevant repository sources:
- Research command workflow
- Research workflow implementation
- Outcome manifest implementation
- Research analysis closure
There is an important distinction between what PRF already supports and what this specification introduces:
Existing completeness	Proposed research completeness
Are the outputs requested by this command present?	Have the requirements of this research question been satisfied?
Primarily concerns one execution	May involve multiple executions and researchers
Verifies artifact closure	Evaluates semantic requirement coverage
Bound to a command	Bound to a research definition and completion policy

The existing closure mechanism must remain intact. Research-level completeness should build upon it, not replace it.
3. Architectural boundary
The operations compare, combine and complete shall remain independent but composable.
Illustrative workflow. Comparison is optional unless required by the completion policy.
Plain-text equivalent:
Research definition / manifest
    ├── Research A → Verify
    ├── Research B → Verify
    └── Research C → Verify

Compare (where required)
    ↓
Combine
    ↓
Complete ← Frozen requirements
    ├── Incomplete → Further research
    └── Complete → Review / Ratification


3.1 Minimal implementation
V1 shall introduce only the following new semantic artifact types:
Artifact	Purpose
research-combination.v1	Commits the composition of research results
research-completion.v1	Commits an assessment against defined requirements

Completion requirements should be represented within the existing research definition or manifest where practical.

No new standalone policy engine, researcher registry, workflow orchestration service or general-purpose composition language is required.
3.2 Semantic operations
Operation	Meaning
compare	Establish differences between compatible or explicitly comparable subjects
combine	Construct a composite representation of research
complete	Evaluate satisfaction of defined research requirements
verify	Independently establish artifact validity
ratify	Establish collective acceptance under an applicable policy

Combination does not establish consensus. Completion does not establish ratification.
4. Research definition and completion requirements
Every completion assessment must be relative to an identifiable research definition.

The definition must bind the subject, research question, scope and mandatory requirements. Any change to these semantics must change its canonical root. RCC-02/03 shall extend `research-definition.v1` freezing additively: when the source supplies `:research/completion-requirements`, the frozen definition preserves the validated, canonically sorted vector under the same key and includes it in the definition root; when absent, existing definitions and their roots remain unchanged. Current `freeze-research` omits this field, so this is an explicit small RCC implementation change, not existing behavior.

Illustrative manifest fragment:
{:research/id :protected-withdrawal-research

 :research/question
 "Does protected pro-rata withdrawal preserve
  conservation and fair allocation under shortfall,
  withdrawal races and partial recovery?"

 :research/subject/root "<subject-root>"
 :research/subject-revision/root "<protocol-revision-root>"
 :research/scope/root "<scope-root>"

 :use-case :protected-pro-rata-withdrawal

 :research/completion-requirements
 [{:requirement/id :normal-withdrawal
   :requirement/type :scenario-evaluated
   :scenario/id :scenario/normal-withdrawal}

  {:requirement/id :shortfall
   :requirement/type :scenario-evaluated
   :scenario/id :scenario/shortfall}

  {:requirement/id :withdrawal-race
   :requirement/type :scenario-evaluated
   :scenario/id :scenario/withdrawal-race}

  {:requirement/id :partial-recovery
   :requirement/type :scenario-evaluated
   :scenario/id :scenario/partial-recovery}

  {:requirement/id :conservation
   :requirement/type :invariant-evaluated
   :invariant/id :invariant/conservation}

  {:requirement/id :allocation-fairness
   :requirement/type :invariant-evaluated
   :invariant/id :invariant/allocation-fairness}

  {:requirement/id :baseline
   :requirement/type :comparison-verified
   :comparison/id :comparison/baseline}

  {:requirement/id :evidence
   :requirement/type :evidence-verified
   :source/root "<execution-root>"}]}


The existing manifest representation should be reused rather than creating a parallel manifest format merely to match this example.

For V1, a requirement shall have an identifier, a supported requirement type and any necessary scope or parameter constraints.

Unsupported requirements must fail closed. Arbitrary executable policy expressions are outside scope.

The exact closed requirement vocabulary and the normalized projection fields used by those types are frozen in §19. The illustrative withdrawal requirements above are not automatically supported merely because they appear in this document; an adapter must produce the required normalized record under the bound trust context.
5. combine — Research combination
5.1 Definition
Combine is the deterministic composition of research artifacts into a canonical representation that preserves their findings, evidence, coverage, compatibility and provenance.
5.2 CLI
bin/prf research combine \
  --input combination-context.edn \
  --output combined.edn


5.3 Inputs
{:schema-version "research-combination-input.v1"

 :research-definition-root "<definition-root>"

 :trust-context {:verifiers [{:id :verifier/example :revision "v1"}]
                 :adapters [{:id :adapter/example :revision "v1"
                             :implementation/root "sha256:<root>"}]
                 :registry-roots ["sha256:<root>"]}

 :sources
 [{:artifact/root "<execution-a-root>"}
  {:artifact/root "<execution-b-root>"}
  {:artifact/root "<execution-c-root>"}]

 :comparison-roots
 ["<baseline-comparison-root>"]

 ;; Offline inputs resolve each comparison root to concrete inputs.
 :comparison-inputs
 [{:comparison/id :comparison/baseline
   :comparison/root "<baseline-comparison-root>"
   :left <rooted-analysis>
   :right <rooted-analysis>
   :research-analysis-comparison <rooted-comparison>}]}


The CLI must be able to resolve the concrete source artifacts, their verification inputs and associated comparison artifacts through existing artifact-resolution mechanisms. Offline `:comparison-inputs` are rederived by the existing analysis-comparison verifier. Both analyses must bind the frozen definition, subject, revision and scope. Their normalized source rows preserve verified, invalid and unavailable status; a root declaration alone contributes no evidence.

A root alone, a supplied verification label or a caller-provided :verified? true is insufficient.

For offline operation, the input context may supply the corresponding concrete artifacts directly.
5.4 Outputs
Illustrative combination artifact:
{:schema-version "research-combination.v1"

 :research-definition-root "<definition-root>"
 :subject-root "<protocol-revision-root>"

 :source-roots
 ["<execution-a-root>"
  "<execution-b-root>"
  "<execution-c-root>"]

 :findings
 [{:id :conservation
   :outcome :holds
   :source-roots ["<execution-a-root>"]}

  {:id :allocation-fairness
   :outcome :holds
   :source-roots ["<execution-b-root>"]}

  {:id :partial-recovery
   :outcome :violated
   :source-roots ["<execution-c-root>"]}]

 :coverage
 {:scenarios
  [:normal-withdrawal
   :shortfall
   :withdrawal-race
   :partial-recovery]

  :invariants
  [:conservation
   :allocation-fairness]}

 :comparison-roots
 ["<baseline-comparison-root>"]

 :conflicts []

 :root "<derived-combination-root>"}

This is an explanatory shape only, not a valid v1 artifact: it omits the frozen binding fields and normalized records in §19. In particular, caller-authored `:findings` and `:coverage` are never accepted as evidence.


All semantic fields must be derived from resolved artifacts using supported adapters and existing verification logic. Researchers cannot simply declare coverage or findings and have them accepted as verified.
5.5 Combination rules
Rule	Required behaviour
Subject binding	Every source must relate to the expected subject and research definition
Compatibility	Different execution scopes may be combined when they satisfy the research scope
Revision binding	Results from different protocol revisions must not be silently merged
Deduplication	Repeated artifact references do not increase coverage or evidential weight
Provenance	Findings retain their originating artifacts
Verification	Combination cannot elevate the trust status of a source
Conflict preservation	Contradictory findings under equivalent conditions remain visible
Counterexamples	Verified counterexamples cannot be silently omitted
Determinism	Identical semantic inputs produce identical roots

Different outcomes under different scenarios are not necessarily contradictory. A normal withdrawal succeeding while a shortfall withdrawal fails may be the expected result.

Conflicts must be determined relative to equivalent subjects, conditions, claims and applicable methods.
5.6 Combining combinations
An existing research-combination.v1 artifact may be used as a source for another combination.
combine(A, B) → AB

combine(AB, C) → ABC


The implementation must resolve the underlying leaf sources, reject circular or invalid references and deduplicate overlapping sources.
combine(A, B, A) ≡ combine(A, B)

combine(AB, BC) ≡ combine(A, B, C)


These equivalences apply to the normalized research content, coverage and findings. The final artifact roots may differ where the artifacts commit different composition histories.

This allows hierarchical research without introducing a general-purpose graph engine. Reuse existing content-addressed artifact traversal where available.
6. complete — Research completion
6.1 Definition
Complete evaluates whether a specified body of research satisfies the mandatory requirements of an exact research definition.

It is an assessment operation, not an instruction to perform outstanding research or force a task into a terminal state.
6.2 CLI
# Evaluate without persisting an artifact
bin/prf research complete \
  --input completion-context.edn \
  --check

# Evaluate and persist an artifact
bin/prf research complete \
  --input completion-context.edn \
  --output completion.edn


Both modes must use the same evaluation function.
6.3 Inputs
{:schema-version "research-completion-input.v1"

 :research-definition-root "<definition-root>"

 :combination-root "<combined-research-root>"

 :trust-context {:verifiers [{:id :verifier/example :revision "v1"}]
                 :adapters [{:id :adapter/example :revision "v1"
                             :implementation/root "sha256:<root>"}]
                 :registry-roots ["sha256:<root>"]}}


A single supported execution may also be evaluated without requiring a separate combination artifact, using the same internal normalized research representation.

Completion must resolve the frozen research definition and verify the combination and its underlying evidence. It must not trust a supplied coverage summary.
6.4 Outputs
{:schema-version "research-completion.v1"

 :research-definition-root "<definition-root>"

 :combination-root "<combined-research-root>"

 :status :complete

 :requirements
 [{:id :normal-withdrawal
   :requirement/status :satisfied
   :evidence-roots ["<execution-a-root>"]}

  {:id :shortfall
   :requirement/status :satisfied
   :evidence-roots ["<execution-b-root>"]}

  {:id :withdrawal-race
   :requirement/status :satisfied
   :evidence-roots ["<execution-b-root>"]}

  {:id :partial-recovery
   :requirement/status :satisfied
   :evidence-roots ["<execution-c-root>"]}]

 :outstanding []

 :subject-assessment :violations-found

 :root "<derived-completion-root>"}


The fragment is abbreviated and is not a valid persisted artifact: its `:complete` status cannot be derived from only four listed requirements while the definition declares eight. A persisted completion must contain exactly one ordered result for every declared requirement, and its status is recomputed from those results.
6.5 Completion statuses
Status	Meaning
:complete	All mandatory research requirements satisfied
:incomplete	One or more mandatory requirements are missing, invalid, unverified, contested or unsatisfied

An incomplete assessment is a valid research result and may be persisted. Invalid top-level inputs, unsupported semantics, or malformed/root-mismatched artifacts produce explicit errors and no completion artifact. A well-formed source whose verifier ran and rejected its evidence is represented as requirement status `:invalid`; evidence for which the required verifier or trust context is unavailable is `:unverified`.

Each requirement must report one of:
Requirement status	Meaning
:satisfied	Required evidence or evaluation established
:missing	Required evidence or evaluation absent
:unverified	Evidence present but required verification unavailable
:contested	An unresolved conflict prevents satisfaction under the definition
:unsatisfied	Verified evidence establishes that the required predicate is false
:invalid	A required verifier ran and rejected a well-formed evidence record

6.6 Separate completion from research outcome
The following distinctions are mandatory.
Research completeness	Subject assessment
Complete	No violations found within tested scope
Complete	Violations found
Complete	Inconclusive, where the definition permits
Incomplete	No violations found so far
Incomplete	Violations already found

A requirement to evaluate conservation is satisfied when conservation has been correctly evaluated, even if the invariant is violated.

A requirement to establish that conservation holds is not satisfied by such a result.

Research completion and protocol qualification must not be conflated.
7. First reference use case — Protected pro-rata withdrawals
7.1 Research question
Does a protected pro-rata withdrawal mechanism distribute insufficient funds fairly, independently of withdrawal ordering, while preserving accounting invariants and correctly handling subsequent recovery?

7.2 Starting statement
The reference fixture uses the established shortfall example with three participants.
Total requested100

Available funds70

Shortfall30




Allocated

Unmet request

Alice

35 / 50 units

35

15



Bob

21 / 30 units

21

9



Carol

14 / 20 units

14

6



Expected initial allocation: 70% of each participant's request under the reference pro-rata policy.
Plain-text starting statement:
Participant	Requested	Allocation	Unmet
Alice	50	35	15
Bob	30	21	9
Carol	20	14	6
Total	100	70	30

The recovery scenario shall additionally exercise the existing 10-unit restricted reserve and subsequent restricted refund example. Restricted funds must be accounted for separately from freely distributable funds.
7.3 Research decomposition
The research shall be divided into three complementary investigations.

Research A — Allocation and accounting

Normal withdrawal, shortfall, allocation arithmetic, conservation and unmet obligations.
Expected allocation: 35 / 21 / 14



Research B — Withdrawal races

All six withdrawal order permutations, baseline comparison, adversarial ordering and allocation fairness.
Expected: identical final entitlements across permitted orderings



Research C — Recovery and progression

Partial recovery, restricted reserves, failed transfers, retries and accounting progression.
Expected: conservation, correct fund restrictions and no double recovery


The three investigations may be performed by separate researchers. However, independent participation must not be inferred from the number of executions or artifacts.
7.4 Baseline comparison
The reference research shall compare protected allocation with an explicitly defined unprotected first-come-first-served baseline.

Assuming Alice, Bob and Carol withdraw in that order, with 70 available units:
Allocation by withdrawal mechanism

Unprotected baseline

Protected pro-rata

Alice


50



35


Bob


20



21


Carol


0



14


Both mechanisms distribute 70 units. Only the protected allocation in this example gives every participant an equal proportion of their request.
Participant	Baseline	Protected	Difference
Alice	50	35	−15
Bob	20	21	+1
Carol	0	14	+14

The baseline and protected executions must remain separately identifiable. A combination shall preserve the comparison relationship rather than treating both as executions of the same mechanism.

These are expected reference values, not newly executed simulator results.
8. End-to-end researcher workflow
Stage 1 — Execute and verify
Reuse the existing commands.
bin/prf research run \
  --input allocation-context.edn \
  --output allocation-execution.edn

bin/prf research run \
  --input withdrawal-race-context.edn \
  --output withdrawal-race-execution.edn

bin/prf research run \
  --input recovery-context.edn \
  --output recovery-execution.edn

bin/prf research verify --input allocation-verification.edn

bin/prf research verify --input race-verification.edn

bin/prf research verify --input recovery-verification.edn


If the current runner does not support these economic execution contexts directly, the fixture should use existing deterministic economic simulator outputs through a narrowly scoped adapter. Extending the entire research runner is not a V1 prerequisite.
Stage 2 — Compare
bin/prf research compare \
  --input baseline-comparison.edn


The existing differential analysis result must be preserved and made available as a verifiable combination input. Use existing persistence facilities; add a narrow output option only if required.
Stage 3 — Combine two investigations
bin/prf research combine \
  --input allocation-and-race.edn \
  --output combined-v1.edn


Stage 4 — Check completion
bin/prf research complete \
  --input completion-v1.edn \
  --check


Protected withdrawal research

Incomplete

Illustrative CLI assessment7/8
requirements satisfied


Normal withdrawal

Shortfall allocation

Withdrawal race

Conservation evaluated

Allocation fairness evaluated

Baseline comparison

Evidence verification for supplied results

Partial recovery research

Missing

Plain-text output:
Research: protected-withdrawal-research
Status: INCOMPLETE
Requirements: 7/8 satisfied
Outstanding: partial-recovery


Stage 5 — Combine additional research
bin/prf research combine \
  --input combined-and-recovery.edn \
  --output combined-v2.edn


This combines the previous combination with the recovery investigation, without modifying or deleting the earlier combination.
Stage 6 — Establish completion
bin/prf research complete \
  --input completion-v2.edn \
  --output completion.edn


Protected withdrawal research

Complete

Illustrative final assessment8/8
requirements satisfied


Research completeness

Complete

Subject assessment

No violations in tested scope

Ratification

Not performed

Mainnet readiness

Not established


Plain-text output:
Research: protected-withdrawal-research
Status: COMPLETE
Requirements: 8/8 satisfied
Subject assessment: NO VIOLATIONS IN TESTED SCOPE
Ratification: NOT PERFORMED
Mainnet readiness: NOT ESTABLISHED


Stage 7 — Independent verification
Extend the existing research verification dispatch to accept both new artifact types.
bin/prf research verify \
  --input combination-verification.edn

bin/prf research verify \
  --input completion-verification.edn


Verification must resolve the original inputs, re-evaluate the operations and compare the derived canonical roots with the supplied artifact roots.

No separate verification engine is required.
9. Research progression
A researcher must be able to compare successive bodies of research.
Combination V1
    Coverage: 7/8
    Status: Incomplete
        ↓
    Add recovery research
        ↓
Combination V2
    Coverage: 8/8
    Status: Complete
        ↓
    Add verified counterexample
        ↓
Combination V3
    Coverage: 8/8
    Status: Complete or Incomplete,
            depending on completion requirements
    Subject: Violations found


V1 should support comparing two combination artifacts through a narrow extension of the existing differential analysis machinery.

The comparison shall identify added sources, new findings, changed coverage, newly discovered violations and changes in outstanding requirements.

Previous combinations and completion artifacts remain immutable historical records. A later counterexample does not rewrite an earlier artifact; it changes what the newer body of research establishes.

This does not require introducing a global mutable research state or a supersession service.
10. Mandatory invariants
ID	Invariant
RCC-I01	Conservation of evidence: Every derived finding must retain its source evidence references.
RCC-I02	No trust escalation: Composition cannot increase the verification strength of unsupported evidence.
RCC-I03	No duplicate weighting: Duplicate sources cannot increase requirement coverage or independent participation counts.
RCC-I04	Determinism: Identical canonical semantic inputs produce identical artifact roots.
RCC-I05	Conflict preservation: Contradictory findings within equivalent scopes cannot be silently discarded.
RCC-I06	Subject binding: Findings remain bound to their actual protocol revision and research scope.
RCC-I07	Completion soundness: Complete implies every mandatory requirement is satisfied.
RCC-I08	Policy binding: Completion remains bound to the exact research definition evaluated.
RCC-I09	Historical immutability: New research does not alter earlier artifacts.
RCC-I10	Authority separation: Neither combination nor completion grants approval, ratification or operational authority.
RCC-I11	Verification reproducibility: A third party can independently derive the same semantic result from the same inputs and trust context.
RCC-I12	Counterexample preservation: Verified violations within the supplied research body remain visible in combination and completion outputs.

The framework cannot establish that a researcher has disclosed every piece of evidence that exists. It can establish completeness only relative to the committed research scope, requirements and resolved evidence.
11. Qualification and adversarial scenarios
The following shall form the minimum deterministic test suite.
ID	Scenario	Expected result
RCC-S01	Combine valid complementary research	Valid combination
RCC-S02	Change source ordering	Identical normalized result and canonical root
RCC-S03	Duplicate an execution	No additional coverage
RCC-S04	Combine overlapping combinations	Leaf sources deduplicated
RCC-S05	Supply tampered source artifact	Rejected
RCC-S06	Supply unverifiable evidence	Explicitly unverified; no verified coverage credit
RCC-S07	Combine incompatible protocol revisions as one subject	Rejected
RCC-S08	Combine explicitly related baseline and protected results	Separate identities preserved
RCC-S09	Combine contradictory findings	Conflict preserved
RCC-S10	Omit recovery scenario	Incomplete
RCC-S11	Add valid recovery evidence	Complete
RCC-S12	Detect an invariant violation	Research may complete with negative subject assessment
RCC-S13	Change completion requirements	Different definition and assessment roots
RCC-S14	Supply a fabricated verification flag	No trust escalation
RCC-S15	Introduce a new counterexample	New assessment; historical artifacts unchanged
RCC-S16	Present completion as operational approval	No authority granted
RCC-S17	Independently recompute combination and completion	Identical roots
RCC-S18	Supply unsupported requirement type	Invalid; fails closed

These should initially be ordinary deterministic fixtures and tests using the existing simulator and artifact infrastructure. No separate research simulation framework is necessary.
12. Minimal implementation surface
Proposed library functions:
;; Research combination

(combine-research context)

(verify-combination context)


;; Research completion

(evaluate-completion context)

(verify-completion context)


The existing verification and differential analysis functions should dispatch to the new artifact-specific operations where applicable.
Proposed file layout
framework/src/resolver_sim/benchmark/
  research_combination.clj
  research_completion.clj

framework/test/resolver_sim/benchmark/
  research_combination_test.clj
  research_completion_test.clj

docs/specs/
  PRF_RESEARCH_COMBINATION_AND_COMPLETION_V1.md

docs/research/
  RESEARCH_COMBINATION_AND_COMPLETION.md


The engineer should confirm the appropriate namespace ownership against the current repository structure before introducing these files.

Additionally, extend the existing command registry, CLI dispatch, artifact schema registry and reference-fixture locations.
CLI additions
Command	Change
research combine	New command
research complete	New command
research verify	Extend supported artifact types
research compare	Extend to combined research artifacts
research inspect	Extend only if required for useful human-readable inspection

Only two new top-level commands are necessary.
13. Integration with broader PRF concepts
The implementation should establish clear extension points without making unfinished capabilities prerequisites.
Capability	Future integration
Use-case manifests	Define research scope and completion requirements
Normative concepts	Define combination and completion semantics
Researcher relationships	Identify relevant relationships between contributors
Researcher independence	Evaluate independent contribution requirements
Application-specific appeal bonds	Challenge findings within combined research
Application outcomes	Represent challenge and resolution outcomes
Research ratification	Accept or reject completed research
Forensics	Trace findings to their underlying evidence
PRF Language	Express composition and completion declaratively
Economic and assurance simulation	Evaluate researcher incentives and adversarial behaviour

For example, a future research definition could require three independent researchers, no unresolved blocking challenges, accepted accountability and specified adversarial scenario coverage.

Until supported independence, challenge and accountability evaluators exist, these requirement types must not be reported as satisfied.
14. Explicitly out of scope
V1 shall not introduce a general-purpose workflow engine, on-chain completion registry, smart contracts, financial incentives, automatic ratification, new researcher identity system, arbitrary artifact merging, automated research execution to fill missing requirements, or general logical synthesis of conclusions from arbitrary claims.

The first iteration is concerned with deterministic evidence composition and research requirement evaluation.
15. Implementation tasks
Implementation dependency map

7 tasks

Task	Deliverable	Dependencies	Estimate
RCC-01	Audit existing reuse boundaries and freeze schemas	None	0.5 day
RCC-02	Implement combination and combination verification	RCC-01	1–1.5 days
RCC-03	Implement completion evaluation and verification	RCC-01	1 day
RCC-04	CLI, registry and verification dispatch	RCC-02, 03	0.5–1 day
RCC-05	Protected withdrawal reference workflow and comparison	RCC-04	1 day
RCC-06	Adversarial scenarios and invariant qualification	RCC-05	1 day
RCC-07	Researcher guide and worked examples	RCC-06	0.5 day

Plain-text dependency sequence:
RCC-01
  ├── RCC-02
  └── RCC-03
        ↓
RCC-04 (requires RCC-02 and RCC-03)
        ↓
RCC-05
        ↓
RCC-06
        ↓
RCC-07


Minimal command milestone2–3 days

Full V1 engineering effort5.5–6.5 days


Indicative engineering estimates, assuming reuse of existing fixtures, artifact resolution and verification machinery. Excludes extended repository promotion and independent review delays.
16. Preparatory refactoring
Based on the repository components inspected, I would not require a substantial refactor before beginning.

RCC-01 should establish whether a small shared research projection is necessary:
Existing execution artifacts
Existing verification results
Existing differential analysis
              ↓
Normalized research projection
              ↓
       Combine / Complete


The normalized projection should contain only what these operations require: research subject, scope, source identity, findings, verification evidence, scenario coverage and invariant evaluations.

This would avoid duplicating interpretation logic between combination, completion and comparison.

If the existing semantic projection in research-workflow.clj can be extended safely, reuse it. If it is too narrowly coupled to differential analysis, extract the smallest common projection function.

Do not redesign the research execution lifecycle or migrate existing research-command artifacts.
17. Definition of done
V1 acceptance checklist

12/12 acceptance items implemented and locally verified.


[x] Both new CLI commands are registered and documented.
[x] Combination and completion artifacts use canonical serialization and hashing.
[x] Existing research verification and comparison remain compatible.
[x] Duplicate evidence and overlapping combinations do not inflate coverage.
[x] Contradictory findings and counterexamples remain visible.
[x] Protected withdrawal research executes or consumes qualified existing simulator outputs.
[x] The reference workflow progresses from incomplete to complete.
[x] An unsafe protocol result can be represented as completed research with violations.
[x] All 12 invariants and 18 qualification scenarios are covered by focused tests and the registered normal-entrypoint reference workflows.
[x] A third party can independently verify both artifact types.
[x] No new operational authority or ratification is introduced.
[x] Existing research commands and focused closure/comparison tests continue to pass.

Coverage note: RCC-S09 uses deterministic normalized-finding fixtures to
exercise the conflict projection and completion status. The reference also
proves that repeated verified packages with equal findings share bindings and
do not create false conflicts. A different-outcome conflict from independently
verified packages remains a stronger, unqualified integration case; the local
deterministic suite does not manufacture one by altering verified evidence.
 Copy acceptance checklist
18. Architectural recommendation
The greatest value of combine and complete is establishing two PRF operations that enable cumulative, independently verifiable research.
Concept	Economic application	Assurance application
Combine	Compose allocation and accounting results	Compose research and forensic findings
Complete	Establish satisfaction of settlement requirements	Establish satisfaction of research requirements
Compare	Compare mechanisms and economic outcomes	Compare evidence, findings and coverage
Progress	Track economic lifecycle changes	Track research development
Verify	Verify economic statements	Verify research statements

These concepts should ultimately be applicable across PRF, but their first implementation should remain narrowly scoped to researcher workflows.

That provides a practical foundation for the researcher interaction, independence, appeal-bond, consensus and accountability work without prematurely generalising the implementation.

19. Frozen V1 contract (RCC-01)
19.1 Binding and normalized research projection

Every persisted artifact has exactly one research-definition root, subject root, subject-revision root, scope root and trust-context root. These are canonical `sha256:` references resolved from concrete artifacts, not display labels. The frozen research definition commits its question, requirement list, target subject/revision and scope. RCC preserves `:research/subject/root`, `:research/subject-revision/root`, and `:research/scope/root` when provided, and requires these for combination/completion; absent fields in legacy definitions remain absent and do not change their roots. Completion requirement maps use `:requirement/id` and `:requirement/type`, with the type-specific fields listed below. The trust context is a concrete input map, not a third new artifact type: v1 accepts exactly `{:verifiers [{:id qualified-keyword :revision non-empty-string} ...], :adapters [{:id qualified-keyword :revision non-empty-string :implementation/root sha256-ref} ...], :registry-roots [sha256-ref ...]}` with sorted, unique, non-empty vectors. Its root is `sha256-ref(domain-hash "prf:research-trust-context.v1:" trust-context-map)`. The verifier and adapter identities must resolve at the pinned revisions. Their `:implementation/root` is derived from the current executable implementation closure: packaged runs bind runner JAR bytes; loose-source runs bind `yield_runtime_src`, `framework/src`, `protocols_src`, `pro-rata/contract-source`, `framework/resources`, `deps.edn`, and resolved dependency JAR bytes. Evidence verification recomputes this root and marks mismatches `:unverified`; caller-supplied labels cannot replace it. This binds the verifier used for current rederivation, but does not prove the submitted benchmark originally invoked that code or make historical source/JAR bytes downloadable. A missing or unresolved context makes affected evidence `:unverified`; a caller-supplied trust label is not a substitute. This map is an explicit verification input, not an additional qualification layer. The registered comparison source pins are `:prf/research-analysis-comparison-verifier` revision `"research-analysis-comparison.v1"` and `:prf/research-analysis-comparison` revision `"research-analysis-comparison-source.v1"`; the adapter pin also binds its declared implementation root.

Single-scenario run packages use verifier pin `:prf/scenario-package-verifier` revision `"scenario-verification.v1"` and adapter pin `:prf/scenario-run-package` revision `"scenario-run-package.v1"`. The adapter calls the existing scenario verifier, reads the validated run-package index, and derives its one scenario result from the committed input snapshot and runner finalization. Its implementation root binds the current executable closure used for rederivation; it does not prove that the original scenario execution used that closure. The adapter accepts only `:single-scenario` packages.

The normalized source row is closed to this shape (no arbitrary extension keys in v1):

```clojure
{:source/root "sha256:<root>"
 :source/container-root "sha256:<container-root>"
 :source/schema "<resolved artifact schema>"
 :source/verification :verified ; :invalid | :unverified
 :source/applicability :current ; :historical
 :research-definition/root "sha256:<root>"
 :subject/root "sha256:<root>"
 :subject/revision-root "sha256:<root>"
 :scope/root "sha256:<root>"
 :trust-context/root "sha256:<root>"
 :scenario-results [{:scenario/id :scenario/example
                     :conditions/root "sha256:<root>"
                     :claim/root "sha256:<root>"
                     :method/root "sha256:<root>"
                     :result-binding/root "sha256:<derived-root>"
                     :evaluation/status :evaluated
                     :evaluation/outcome :holds ; :violated | :inconclusive
                     :evidence-roots ["sha256:<root>"]}]
 :invariant-results [{:invariant/id :invariant/example
                      :conditions/root "sha256:<root>"
                      :claim/root "sha256:<root>"
                      :method/root "sha256:<root>"
                      :result-binding/root "sha256:<derived-root>"
                      :evaluation/status :evaluated
                      :evaluation/outcome :holds ; :violated | :inconclusive
                      :evidence-roots ["sha256:<root>"]}]
 :comparison-roots ["sha256:<root>"]}
```

Only named, registered adapters may produce a normalized row. The adapter must call the source artifact's existing validator/verifier and identify the verifier and revision in the resolved trust-context. A claimed `:source/verification` in input data is ignored and recomputed. Unrecognized artifact schemas have no adapter and cannot contribute evidence. A scenario-run package must commit `:research/scope/root` in its input snapshot, and that root must equal the frozen definition's scope root; a missing or different scope fails closed. This binds the package to the declared research scope, but does not establish that the scope declaration semantically describes the research question. `:evaluation/status :evaluated` is distinct from the outcome `:holds`, `:violated` or `:inconclusive`; a verified result with any supported outcome satisfies an `:invariant-evaluated` requirement, but never an `:invariant-holds` requirement.

Rows are sorted by source-root string; references within each row are sorted and unique. Trust-context verifier maps use the total key `[(str (:id verifier)) (:revision verifier)]`; adapter maps use `[(str (:id adapter)) (:revision adapter) (:implementation/root adapter)]`; registry roots sort lexicographically by string. Each context vector is unique by its stated sort key, so an adapter revision may have multiple explicit implementation-root pins without ambiguity. Scenario and invariant records use `[(str result-id) (:result-binding/root result)]`. Within each source row, `(result-id, result-binding/root)` must be unique for each result kind; duplicates are rejected. This permits a repeated scenario or invariant ID only when it names a distinct binding, with deterministic ordering. Evidence roots are sorted lexicographically and unique. Duplicate source roots are collapsed before projection. Exact binding mismatches for definition, subject, scope or trust context reject combination. A revision mismatch is retained only as `:historical` context and never credits a current-revision requirement. To evaluate historical research, freeze a definition whose target revision is that historical revision. Revision drift is not inferred to be compatible.

Each scenario and invariant result commits `:conditions/root`, `:claim/root`, and `:method/root`. These roots are derived by the adapter from the resolved execution's concrete condition definition and parameters, assertion identity, and evaluation method/implementation; they are not caller-provided labels. The adapter computes `:result-binding/root` as follows, where `:binding/kind` is `:scenario` or `:invariant` and `:result/id` is the corresponding qualified ID:

```clojure
(hash-ref/sha256-ref
  (hc/domain-hash "prf:research-result-binding.v1:"
    {:binding/kind kind
     :research-definition/root (:research-definition/root source-row)
     :subject/root (:subject/root source-row)
     :subject/revision-root (:subject/revision-root source-row)
     :scope/root (:scope/root source-row)
     :trust-context/root (:trust-context/root source-row)
     :result/id result-id
     :conditions/root conditions-root
     :claim/root claim-root
     :method/root method-root}))
```

The verifier recomputes this root and checks each input root against the resolved adapter output. A missing condition, claim or method binding makes the result unverified; it cannot participate in conflict detection or satisfy an evaluated/holds requirement. Two results conflict only when their `:result-binding/root` values are equal and their verified outcomes differ. Thus scope, subject/revision, condition, claim, method and trust context must all match exactly. V1 does not infer compatibility between different method roots; that would require a later explicit compatibility contract.

The minimal projection contains only the exact bindings above, normalized source rows, sorted unique comparison roots and deterministic conflict records. It excludes paths, timestamps, CLI arguments, runtime metadata and caller summaries. A conflict record has exactly `{:kind :scenario | :invariant, :id qualified-keyword, :result-binding/root sha256-ref, :outcomes [{:outcome :holds | :violated | :inconclusive, :source-roots [sha256-ref ...]} ...]}`. Conflict records sort by `[(str (:kind conflict)) (str (:id conflict)) (:result-binding/root conflict)]`; outcomes sort by `(str (:outcome outcome))`, and source roots sort lexicographically, all unique. V1 does not infer conflicts across non-equivalent bindings.

19.2 Supported requirement types

Each requirement map has `:requirement/id` (a unique qualified keyword), `:requirement/type`, and the type-specific fields below. Unknown keys are rejected so a later version cannot silently change a v1 predicate.

| Type | Required fields | Satisfied predicate | Other deterministic results |
|---|---|---|---|
| `:scenario-evaluated` | `:scenario/id` | At least one current, verified normalized result with a valid result-binding root contains that exact scenario ID with `:evaluation/status :evaluated` | No record → `:missing`; invalid source → `:invalid`; absent verifier/context/binding → `:unverified`; conflicting outcomes remain visible in the combination |
| `:invariant-evaluated` | `:invariant/id` | At least one current, verified result with a valid result-binding root contains that exact invariant ID with evaluation status `:evaluated`, regardless of outcome or disagreement | Verified `:violated`/`:inconclusive` still means evaluated; outcomes remain visible in combination and subject assessment |
| `:invariant-holds` | `:invariant/id` | Current, verified, bound records for that invariant exist, are evaluated, and all have outcome `:holds`; any verified contrary outcome yields `:unsatisfied` | Conflicting equal-binding outcomes yield `:contested`; no record → `:missing` |
| `:comparison-verified` | `:comparison/id` | The unique concrete comparison input with that identifier resolves, passes its registered verifier and binds the definition, subject revision and scope required by the definition | Missing input → `:missing`; failed verifier → `:invalid`; unavailable verifier/context → `:unverified`. The resolved comparison root is retained as evidence. |
| `:evidence-verified` | `:source/root` | The exact source resolves and passes its registered verifier under the frozen trust context and exact current bindings | Missing root → `:missing`; failed verifier → `:invalid`; unavailable verifier/context → `:unverified` |

This is the entire v1 requirement vocabulary. The existing `:requirement-margin.v1` is a frozen research-definition measure evaluator, not an additional completion requirement type: its observation semantics are resolver-owned and are not uniformly available in the normalized projection. RCC-02/03 may bridge it only through an existing named adapter whose observation is resolved and verified; without that interface it is unsupported for completion and cannot be marked satisfied. Researcher independence, challenge disposition, ratification and authority are explicitly unsupported.

`:comparison-verified` names the comparison by a stable `:comparison/id` in the frozen definition. The concrete artifact root is resolved from the matching unique comparison input and retained in completion evidence. Embedding the artifact root in the frozen definition would create a self-reference because the comparison itself binds the definition root.

Status precedence is deterministic: for a requirement, use `:satisfied` only if its predicate succeeds; otherwise `:contested` for verified equal-scope disagreement, `:invalid` if a required verifier rejected an input, `:unverified` if verification cannot be established, `:unsatisfied` if verified evidence disproves the predicate, and `:missing` if no applicable evidence exists. No evidence status is promoted by composition. The completion status is `:complete` iff every required item is `:satisfied`, else `:incomplete`. Subject assessment is independently derived: any applicable verified violation means `:violations-found`; `:no-violations-found-in-tested-scope` requires every mandatory invariant to be evaluated and all current applicable outcomes to be `:holds`; all other cases are `:inconclusive`. It is not part of requirement status.

19.3 Canonical roots and deterministic schema vectors

The persisted combination key set is exactly `:artifact/schema`, `:research-definition/root`, `:subject/root`, `:subject/revision-root`, `:scope/root`, `:trust-context/root`, `:source-roots`, `:comparison-roots`, `:projection`, and `:research-combination/root`. `:projection` is exactly `{:sources [...], :conflicts [...]}`. Every normalized source row includes `:source/container-root`, the root of the persisted package containing the source artifact. The persisted completion key set is exactly `:artifact/schema`, the same five binding roots, `:research-combination/root`, `:status`, `:requirements`, `:outstanding`, `:subject-assessment`, and `:research-completion/root`. Each completion requirement result is exactly `{:id ..., :requirement/status ..., :evidence-roots [...]}`; `:outstanding` is the sorted vector of unsatisfied requirement IDs. A malformed or extra-key artifact is rejected.

The root fields are excluded, and only the root fields are excluded, from each self-root projection. All fields shown in §§19.1–19.2 are included. Hashing is:

```clojure
(hash-ref/sha256-ref
  (hc/domain-hash "prf:research-combination.v1:" (dissoc artifact :research-combination/root)))

(hash-ref/sha256-ref
  (hc/domain-hash "prf:research-completion.v1:" (dissoc artifact :research-completion/root)))
```

Use `resolver-sim.hash.canonical/domain-hash` and `resolver-sim.hash.reference/sha256-ref`; do not hash printed EDN, paths, or runtime timestamps. Before hashing, canonicalize vectors by the ordering rules above. A verifier validates all bindings and source rows, recomputes the semantic projection and root, and compares the entire derived artifact to the supplied artifact.

The following schema vectors use synthetic roots ending in `0001` through `0009`; these are deliberately shape/hash vectors, not evidence and not a qualification run. The combination body is the exact Clojure map below (EDN map key order is immaterial):

```clojure
{:artifact/schema "research-combination.v1"
 :research-definition/root "sha256:0000000000000000000000000000000000000000000000000000000000000001"
 :subject/root "sha256:0000000000000000000000000000000000000000000000000000000000000002"
 :subject/revision-root "sha256:0000000000000000000000000000000000000000000000000000000000000003"
 :scope/root "sha256:0000000000000000000000000000000000000000000000000000000000000004"
 :trust-context/root "sha256:0000000000000000000000000000000000000000000000000000000000000005"
 :source-roots ["sha256:0000000000000000000000000000000000000000000000000000000000000006"]
 :comparison-roots []
 :projection
 {:sources
  [{:source/root "sha256:0000000000000000000000000000000000000000000000000000000000000006"
    :source/container-root "sha256:0000000000000000000000000000000000000000000000000000000000000009"
    :source/schema "scenario-evidence.v1"
    :source/verification :verified
    :source/applicability :current
    :research-definition/root "sha256:0000000000000000000000000000000000000000000000000000000000000001"
    :subject/root "sha256:0000000000000000000000000000000000000000000000000000000000000002"
    :subject/revision-root "sha256:0000000000000000000000000000000000000000000000000000000000000003"
    :scope/root "sha256:0000000000000000000000000000000000000000000000000000000000000004"
    :trust-context/root "sha256:0000000000000000000000000000000000000000000000000000000000000005"
    :scenario-results
    [{:scenario/id :scenario/shortfall
      :conditions/root "sha256:0000000000000000000000000000000000000000000000000000000000000007"
      :claim/root "sha256:0000000000000000000000000000000000000000000000000000000000000008"
      :method/root "sha256:0000000000000000000000000000000000000000000000000000000000000009"
      :result-binding/root "sha256:ca72a69b3553a34b4357b359e644e49de2f40a39d9020d585805cc532a941ae0"
      :evaluation/status :evaluated
      :evaluation/outcome :holds
      :evidence-roots ["sha256:0000000000000000000000000000000000000000000000000000000000000006"]}]
    :invariant-results
    [{:invariant/id :invariant/conservation
      :conditions/root "sha256:0000000000000000000000000000000000000000000000000000000000000007"
      :claim/root "sha256:0000000000000000000000000000000000000000000000000000000000000008"
      :method/root "sha256:0000000000000000000000000000000000000000000000000000000000000009"
      :result-binding/root "sha256:c30cf0296d62521f35a3973a4df56ea4c4fefad26d8b6499ac6290f89aab66a1"
      :evaluation/status :evaluated
      :evaluation/outcome :holds
      :evidence-roots ["sha256:0000000000000000000000000000000000000000000000000000000000000006"]}]
    :comparison-roots []}]
  :conflicts []}}
```

Its root is `sha256:f652bce51276239cb3a8d8db54e4997c9bcb812ad4222b3bc4a8e7d4e3ecb0d8`. Given that combination root, this completion body:

```clojure
{:artifact/schema "research-completion.v1"
 :research-definition/root "sha256:0000000000000000000000000000000000000000000000000000000000000001"
 :research-combination/root "sha256:f652bce51276239cb3a8d8db54e4997c9bcb812ad4222b3bc4a8e7d4e3ecb0d8"
 :subject/root "sha256:0000000000000000000000000000000000000000000000000000000000000002"
 :subject/revision-root "sha256:0000000000000000000000000000000000000000000000000000000000000003"
 :scope/root "sha256:0000000000000000000000000000000000000000000000000000000000000004"
 :trust-context/root "sha256:0000000000000000000000000000000000000000000000000000000000000005"
 :status :complete
 :requirements [{:id :scenario/shortfall
                 :requirement/status :satisfied
                 :evidence-roots ["sha256:0000000000000000000000000000000000000000000000000000000000000006"]}]
 :outstanding []
 :subject-assessment :violations-found}
```

has root `sha256:758bdf6e6ffd96a22eee06f20aec3390fcf0164eee1a1bdae8b586cbf49952bf`. These vectors lock byte-level hash semantics for their exact maps; they do not assert that the synthetic source roots resolve or that the example requirement is bound to a real definition.

19.4 Reference reuse and known gaps

The withdrawal-facing source corpus remains EAS-08-owned: `examples/researcher-incentive/eas-08/withdrawal-challenge-run.edn` plus sibling withdrawal variants and `framework/src/resolver_sim/protocols/research_withdrawal.clj`. RCC consumes their persisted, verified output only through a registered adapter; it does not duplicate withdrawal simulation, accounting, challenge resolution or ratification. EAS-01–07 remain local engineering evidence, not acceptance closure. In particular, EAS-04 replay equality/Foundry/proof scope, EAS-06 production signer/time, and EAS-07 matrices/fresh-process/pins remain limitations per `docs/specs/PRF_EAS_ACCEPTANCE_RECONCILIATION_V1.md`. EAS-08 owns the withdrawal corpus and its local synthetic runner evidence.

The following implementation evidence has been checked against the current source tree:

| RCC area | Implemented and verified | Remaining acceptance gap |
|---|---|---|
| RCC-01 | Reuse boundaries, closed schemas, condition/claim/method conflict bindings, deterministic record order, and synthetic hash vectors are specified; tests read the documented maps and recompute both roots. | Trust-context pins still select verifier and adapter identities from the local symbolic registry; there is no common resolver that loads arbitrary historical revisions. The implementation root now binds the current executable implementation closure, but does not prove which code originally produced a submitted run. |
| RCC-02 | `research-combination.v1` recomputes benchmark rows with the existing package verifier, verifies ordinary single-scenario run packages with the existing scenario verifier and package index, resolves nested combinations from concrete leaf inputs, and rederives rooted analysis-comparison and research-differential inputs with their existing verifiers. Overlapping leaf sources collapse deterministically. Failed source verification is persisted as `:invalid` per readable source-root reference; unavailable verifier/context is `:unverified`. Core and extension protocols expose registered revision identities; scenario method bindings include that revision and runner-finalization implementation hash, while package roots remain evidence references. | Other historical and source schemas remain unsupported. The current adapter implementation root binds source code, resources, the dependency descriptor and resolved dependency JARs for loose-source runs, or the runner JAR bytes for packaged runs. It identifies the current verifier closure, but does not attest that a benchmark execution invoked that closure. Integrity verification is not protocol qualification. |
| RCC-03 | `research-completion.v1` evaluates scenario coverage, invariant evaluation, source verification and comparison-ID resolution against a recomputed combination. Comparison requirements distinguish verified, invalid, unavailable and missing inputs and retain the resolved comparison root as evidence, including for rooted differentials. Rejected and unverified benchmark evidence remain distinct from missing evidence. Contested invariant evidence is limited to opposite outcomes with the same complete result-binding root. | Source-analysis provenance for offline analysis comparisons is not independently resolved or validated by this dispatch. |
| RCC-04 | Registry and normal CLI entry points accept benchmark and single-scenario run packages, analysis comparisons and rooted differentials through `research combine`; completion/combo verification dispatch and comparison rederivations have tests. The EAS-08 qualification combines and independently verifies its rooted differential and its two ordinary withdrawal scenario packages through normal `research combine`, `research complete` and `research verify`. | Analysis-comparison verification establishes projection reproduction only; source analyses are not independently resolved or validated by this dispatch. |
| RCC-05 | `research diff` roots reports and compares independently verified combinations whose frozen definitions differ only by target revision. Results align by kind, identifier, conditions and claim; changed method roots are explicitly `:not-comparable`, never promoted to conflicts or new violations. A verified rooted differential can satisfy a `:comparison-verified` requirement. The `qualify-rcc-05.sh` workflow uses the normal benchmark/scenario/research commands and verifiers. Its retained 14-execution EAS-08 package records all six FCFS/protected claim orders, with passing protocol-native conservation, protected order-invariance and baseline order-sensitivity invariants. A separately verified recovery scenario records 10 units credited once (Alice 5, Bob 3, Carol 2). The frozen completion moves from 7/8, with only the recovery evidence outstanding, to 8/8; the final subject assessment remains `:violations-found` because the registered negative control is retained. | The retained research outputs use the prior symbolic implementation roots and are historical under implementation-root v2; a fresh run and independently verified research artifacts are still required. The baseline and protected rows use separate policy identities under the same protocol implementation and committed case; this does not establish independent implementations or a cross-revision `research diff`. No real-funds behavior is established. Production qualification and the documented SIM-R acceptance gaps remain open. |
| RCC-06 | `qualify-reference.sh` uses public CLI commands for partial/full coverage, progress comparison and its independent reproduction, invariant assessment, duplicate-source and caller-flag handling, package-root and incompatible-revision rejection, nested overlapping inputs in both orders, tampered-package classification, differential-as-source verification, comparison-requirement completion, invariant-holds completion, and counterexample immutability. The counterexample case removes every verified `:violated` scenario/invariant row, recomputes the combination root, then confirms ordinary `research verify` rejects the artifact by rederiving from source packages. Tampered packages retain per-execution `:invalid` status for exact evidence requirements. Normal `research complete` tests reject rooted comparisons with incompatible subject, revision or scope. Unit tests cover cross-revision report derivation, non-comparable method changes, report-root reproduction, invalid package execution-root retention, unsupported requirements, trust-context duplicate roots, equal-binding conflict provenance, seed-schedule condition separation and evidence-status distinctions. The normal-entrypoint workflow combines two separate, verified executions of the same FCFS input and asserts equal condition/claim/method/binding roots, distinct package evidence roots, equal outcomes and no false conflict. Completion tests ensure equal-binding contradictory scenario and invariant results are `:contested`, while non-equivalent outcomes are not reported as conflicts. | A differing-outcome conflict from distinct verified packages remains unqualified; the deterministic reference cannot create a valid contradiction without genuinely divergent observations under the same bound conditions and method. |
| RCC-07 | The researcher guide documents rooted differential verification and the baseline/protected comparison boundary. The EAS-08 reference retains a rooted partial/full report, verifies it, and accepts it through normal `research combine`; a frozen comparison requirement is then completed and independently verified through normal CLI commands. The RCC-05 guide and archive document the 7/8→8/8 withdrawal/recovery workflow, package roots, verification commands, and scope limits. A separate `:invariant-holds` requirement is satisfied and its combination/completion are independently verified from persisted passing final-state results. The public qualification workflow runs from repository commands and validates repeated-run comparability from persisted packages. | Onboarding has not been reported by an independent fresh researcher. The bounded baseline/protected comparison is not a separately implemented or cross-revision analysis. A differing-outcome conflict from distinct verified packages remains undemonstrated. |

These gaps are not permission to reduce the v1 contract. The EAS-08 records establish a reproducible local scenario-coverage example only; they do not establish all RCC acceptance criteria, protocol qualification, or SIM-R04 source/dependency closure. No new execution engine, command registry, artifact resolver, or ratification implementation is needed to close them; use the existing benchmark verifier and rooted analysis machinery, extending them with explicit verification and projections where the contract requires.
