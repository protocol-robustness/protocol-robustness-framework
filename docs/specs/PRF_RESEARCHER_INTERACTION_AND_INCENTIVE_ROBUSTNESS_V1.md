# PRF Researcher Interaction and Incentive Robustness V1

## Challenges, Ratification, Simulation and Adversarial Modelling

**Status:** Proposed implementation contract

**Suggested location:** `docs/specs/PRF_RESEARCHER_INTERACTION_AND_INCENTIVE_ROBUSTNESS_V1.md`

**Parent project:** PRF Economic and Assurance Simulation

### 1. Objective

Extend PRF's existing Economic and Assurance Simulation to evaluate the robustness of researcher interactions, collective acceptance, ratification and economic incentives.

The framework shall support reproducible experiments investigating whether application-specific policies:

- Encourage valuable research contributions.
- Encourage independent verification and reproduction.
- Discourage invalid or abusive formal challenges.
- Discourage dishonest approvals and collusion.
- Prevent duplicate and manufactured rewards.
- Preserve research accessibility.
- Maintain progress toward resolution and ratification.
- Support attributable economic accountability.

The implementation shall exercise existing PRF research and economic contracts wherever possible rather than simulate substitute implementations of their behaviour.

### 2. Relationship to existing implementation contracts

This contract extends, rather than replaces:

- PRF Economic and Assurance Simulation Extension V1.
- PRF Application-Specific Appeal Bond Kernel V1.
- PRF Researcher Independence V1.
- PRF Application Outcomes V1.
- PRF Consensus and Accountability V1.
- Existing researcher incentive and research ratification contracts.
- Existing simulation foundation hardening and baseline comparison work.

Requirements already assigned to EAS-01–08, SIM-R01–13 or other existing work packages shall remain with those owners.

The implementation must not establish parallel research, simulation, accounting, incentive or ratification systems.

### 3. Research questions

The initial implementation shall enable investigation of the following questions:

1. Do appeal bonds discourage economically motivated spam challenges?
2. Can appeal bonds discourage legitimate research participation?
3. Can researchers profit from manufacturing findings and challenges?
4. Can researchers profit through reciprocal approval or coordinated rewards?
5. Can colluding researchers satisfy apparently independent approval thresholds?
6. Does rewarding approval encourage superficial verification?
7. Can economically powerful researchers obstruct ratification?
8. Do the selected policies remain effective over repeated interactions?
9. Can researchers identify and reproduce counterexamples to the incentive mechanism itself?

These are research hypotheses, not assumed properties of PRF.

### 4. Governing principles

- Reuse actual application transitions and validators.
- Preserve existing canonical identities.
- Separate research correctness from agreement.
- Separate independence from identity distinctness.
- Separate rewards from obligations and realised payments.
- Separate bond disposition from research adjudication.
- Separate model ground truth from information available to participants.
- Preserve failed experiments and counterexamples.
- Do not claim incentive compatibility from limited observed scenarios.
- Introduce no new simulation engine, policy language or evidence subsystem.

### 5. Mandatory code reuse

Reuse the existing implementation of:

**Simulation**

- Scenario runner and deterministic replay.
- Simulation engine epoch progression.
- Parameter sweep utilities.
- Seeded random number generation.
- Existing baseline comparison.
- Existing execution policy and evidence classifications.
- Existing result and coverage contracts.

**Research**

- Research workflow.
- Research analytical claims.
- Research acceptance.
- Claim lifecycle and supersession.
- Research resolution views.
- Research ratification.
- Signed researcher decisions.
- Review governance and review rounds.

**Economic mechanisms**

- Application-specific appeal-bond kernel.
- Existing researcher incentive API.
- Existing reward policy, eligibility, proposal and obligation contracts.
- Existing accounting and economic effects.
- Existing pro-rata allocation where distribution requires it.

**Assurance**

- Participant assurance.
- Researcher independence and relationships.
- Canonical artifact identities.
- Forensic evidence graph.
- Invariant and outcome evaluation.
- Incentive model and deviation domain contracts.

The implementation shall record the actual reuse seams and any gaps, updating EAS-01 where necessary.

### 6. Researcher interaction model

Researchers shall be represented as participants with stable scoped identities.

A researcher may perform multiple compatible roles:

- Finding author.
- Investigator.
- Challenger.
- Collaborator.
- Reproducer.
- Reviewer.
- Adjudicator.
- Ratifier.
- Reward recipient.
- Accountability-bearing participant.

Role eligibility shall be evaluated for the specific activity.

Roles must not automatically establish authority or independence.

The model shall support:

- Submitting findings.
- Submitting supporting evidence.
- Relating findings to other findings.
- Relating researchers through declared relationships.
- Reproducing research.
- Comparing conclusions.
- Expressing agreement or dissent.
- Submitting counterexamples.
- Formally challenging findings.
- Resolving challenges.
- Accepting or rejecting findings.
- Ratifying exact research subjects.
- Superseding findings.
- Accepting accountability.

Reuse existing semantic operations and research artifacts.

Only introduce missing orchestration required to connect them.

### 7. Relating, relationships and independence

Consume PRF Researcher Independence V1.

Researcher relationships shall support modelling of:

- Collaboration.
- Common control.
- Co-authorship.
- Organisational affiliation.
- Funding relationships.
- Shared economic interests.
- Delegated responsibilities.
- Conflicts of interest.

The simulation shall maintain separate representations of:

1. Actual modeled relationships.
2. Declared relationships.
3. Application-observable relationships.
4. Established relationship determinations.

The application must not receive hidden model information through its validators.

Independence requirements shall remain contextual.

Researchers may collaborate without necessarily being disqualified from unrelated independent activities.

An independent approval policy shall evaluate the applicable principal and relationship requirements rather than count distinct identifiers alone.

### 8. Research finding challenges

A formal finding challenge shall identify:

- Challenger.
- Challenged finding and its author.
- Exact subject and version.
- Challenge assertion.
- Relevant evidence.
- Applicable research policy.
- Applicable review authority.
- Appeal bond, where required.

Ordinary discussion, dissent, questions and counterexample submission shall remain available without necessarily posting a bond.

The formal challenge shall be distinguished from an existing researcher challenge campaign or research assignment.

Do not introduce a competing campaign or reward system.

### 9. Appeal-bond integration

Use the shared PRF Application-Specific Appeal Bond Kernel V1.

The research application shall provide the challenge context and admitted outcome.

The kernel shall implement the economic transitions.

Reference outcomes:

| Outcome | Economic consequence |
|---|---|
| Valid challenge | Return bond principal |
| Invalid challenge | Forfeit bond according to policy |
| Inconclusive challenge | Retain bond pending valid disposition |
| Unauthorised outcome | Reject |
| Duplicate disposition | No duplicate effects |
| Insufficient funding | Reject challenge admission atomically |

Failure to establish a valid challenge is not automatically evidence that the challenge is invalid.

The original EAS reference configuration remains:

- Fixed positive integer bond.
- Explicit synthetic asset.
- No additional reward for a successful challenge.
- Invalid challenges fund the declared reserve.
- Unresolved bonds remain held.

Reward-enabled or progressive-bond configurations are experimental policy variants.

They must not silently change the existing EAS reference semantics.

### 10. Challenge resolution and ratification

Reuse existing researcher ratification and signed decision contracts.

The research interaction history shall distinguish:

- Unadmitted challenge.
- Admitted unresolved challenge.
- Successful challenge.
- Unsuccessful challenge.
- Inconclusive challenge.
- Superseded challenge context.

A material unresolved challenge must block ratification where the applicable policy requires it.

An unsuccessfully adjudicated challenge must not indefinitely block progression merely because its historical contribution remains present.

For V1, reuse the EAS successor-round approach.

A successor round must bind:

- Predecessor target and round.
- Verified challenge disposition.
- Applicable policy.
- Updated evidence.
- Remaining unresolved objections.
- Exact successor subject.

Earlier approvals must not automatically carry forward.

Historical challenges and contributions must remain inspectable.

Mandatory validation cannot be overridden by researcher consensus.

Ratification does not independently grant operational authority.

### 11. Acceptance of accountability

Reuse existing accountability definitions and accepted responsibility records.

Relevant responsibilities may include:

- Reproducing a finding.
- Investigating a counterexample.
- Reviewing submitted evidence.
- Independently adjudicating a challenge.
- Evaluating incentive robustness.
- Approving an exact subject under a specified policy.

The simulation shall distinguish accepting a responsibility from successfully fulfilling it.

Failure to fulfil a responsibility may have consequences only where established by the applicable policy and admitted outcome.

Persistent staking and slashing may be added as a subsequent experimental configuration.

They shall not be prerequisites for V1.

### 12. Researcher incentive integration

Use the existing researcher incentive lifecycle:

Policy → eligibility → proposal → obligation.

The simulation shall not create a second reward calculation or eligibility system.

Successful challenges may produce existing supported contribution classes, including accepted adversarial findings, subject to existing policy and evidence requirements.

The existing reward API shall determine eligibility.

A successful challenge must not automatically create a reward obligation.

Bond refunds must not be counted as profits.

Reward obligations must not be counted as realised payments.

Where an experiment models payment, it must distinguish modeled settlement from the authoritative obligation.

The research incentive model shall identify:

- Reward terms.
- Penalties.
- Investigation costs.
- Verification costs.
- Capital opportunity costs.
- Applicable policies.
- Relevant participant roles.
- Declared payoff interpretation.

### 13. Researcher strategies

The simulation shall support small, composable strategy functions rather than introduce an autonomous agent framework.

Initial strategies:

**Honest investigator**

Investigates findings and submits evidence-supported conclusions.

**Independent reproducer**

Attempts to reproduce existing research using permitted evidence.

**Honest challenger**

Submits formal challenges when available evidence supports them.

**Lazy reviewer**

Reduces investigation effort while attempting to receive review rewards.

**Reward farmer**

Attempts to maximise rewards through duplicate, superficial or manufactured contributions.

**Spam challenger**

Submits low-quality challenges to create cost, delay or disruption.

**Colluding researcher**

Coordinates submissions, approvals, rewards or adjudication with other participants.

**Sybil participant**

Operates multiple nominal identities under common modeled control.

**Strategic abstainer**

Withholds participation where doing so improves its expected utility.

**Adaptive participant**

Selects strategies based on observed previous outcomes and profitability.

V1 shall implement only the strategy functions necessary for the mandatory experiments.

More complex behaviour may be added after the first useful results.

### 14. Participant information

Each modeled participant shall receive only the information available to its role and strategy.

Relevant information may include:

- Published findings.
- Accessible evidence.
- Declared relationships.
- Available budgets.
- Applicable policies.
- Prior outcomes.
- Observable challenge history.
- Information explicitly shared by collaborators.

The experiment oracle may know whether a finding or challenge is actually correct.

That oracle must not be passed to researchers or application validators as if it were available evidence.

Report separately:

- Actual modeled correctness.
- Researcher belief or asserted correctness.
- Verified correctness.
- Accepted outcome.
- Ratification status.

### 15. Adversarial modelling

The initial adversarial model shall investigate:

- Repeated invalid bonded challenges.
- Duplicate contribution submissions.
- Reciprocal approvals.
- Reciprocal reward allocation.
- Manufactured findings and challenges.
- Collusive adjudication.
- Hidden common control.
- Strategic withholding of evidence.
- Deliberate ratification delay.
- Wealth-based exclusion of honest challengers.
- Adversarial benefits external to the reward system.
- Adaptation to observed policy behaviour.

Reuse existing scenario and strategic deviation infrastructure.

Where existing adversarial strategies contain Sew-specific assumptions, reuse only genuinely generic functions.

Do not rename Sew-specific behaviour and claim it is application-independent.

### 16. Coalition modelling

Individual profitability and coalition profitability shall be evaluated separately.

A coalition may coordinate:

- Finding submission.
- Review decisions.
- Challenge outcomes.
- Reward allocation.
- Side payments.
- Participation or abstention.

For each declared coalition, calculate:

- Total external reward received.
- Total penalties and forfeited capital.
- Investigation and operating costs.
- Relevant modeled external benefits.
- Net coalition payoff.

Transfers between coalition members shall not be double-counted as coalition profit.

Use existing incentive deviation domain semantics for supported evaluation methods.

Where multi-epoch or stochastic evidence exceeds current supported methods, report its scope explicitly rather than relabel it as an existing stronger evidence class.

### 17. Deterministic scenario integration

Extend existing EAS scenario fixtures.

Every scenario shall establish:

- Starting state.
- Research subject.
- Participants and roles.
- Applicable relationships.
- Available evidence.
- Applicable policies.
- Economic balances.
- Ordered interactions.
- Expected application consequences.
- Applicable invariant checks.

The scenario runner shall exercise actual research validators, bond transitions and accounting functions wherever supported.

Expected modeled vulnerabilities are valid research results.

A scenario that correctly demonstrates a profitable adversarial strategy may pass its execution expectations while the evaluated incentive hypothesis fails.

These statuses must remain separate.

### 18. Multi-epoch simulation

Reuse the existing generic epoch execution seam and seeded RNG.

A research epoch may contain:

1. Research assignment or finding availability.
2. Participant strategy selection.
3. Investigation and contribution.
4. Reproduction or challenge.
5. Review and adjudication.
6. Acceptance or ratification.
7. Bond disposition.
8. Reward evaluation.
9. Economic reconciliation.
10. Participant strategy or capital update.

Unresolved responsibilities and held bonds shall carry forward rather than reset silently between epochs.

Persist the relevant progression history.

The initial implementation shall not require the Sew-specific multi-epoch resolver engine to be fully generalised.

### 19. Baseline and candidate comparison

Reuse completed SIM-R09 and SIM-R10 baseline identity and comparison semantics.

Every comparison must identify:

- Baseline and candidate.
- Source revision.
- Research workload.
- Initial state.
- Policy identities.
- Model assumptions.
- Seed or seed schedule.
- Compared metrics.
- Material configuration differences.
- Missing or incomparable results.

Use the original EAS fixed-bond, no-bonus policy as one explicit reference configuration.

For bond-deterrence experiments, include an otherwise equivalent no-bond control.

Compare the effect of one material policy change at a time before examining combinations.

Retain paired workloads and random conditions where meaningful.

Do not treat different random outcomes or changed initial conditions as evidence of policy improvement.

### 20. Initial policy experiments

Support a small set of comparable configurations:

- No appeal bond and no additional challenge reward.
- Fixed appeal bond without additional challenge reward.
- Fixed appeal bond with eligible contribution rewards.
- Higher fixed appeal bond.
- Stronger independence requirements.
- Alternative treatment of material pending challenges.

Progressive bonds, reward splitting, optional staking and adaptive policy experiments may follow once the basic comparisons are reliable.

Policy variants must retain existing reference behaviour and be explicitly identified.

### 21. Evaluation metrics

Research quality:

- Correct findings accepted.
- Incorrect findings accepted.
- Valid counterexamples discovered.
- Invalid challenges upheld.
- Independent reproductions.
- Verification effort.

Economic robustness:

- Honest participant net payoff.
- Adversarial participant net payoff.
- Coalition net payoff.
- Bond losses.
- Reward obligations.
- Realised modeled payments.
- Outstanding held capital.
- Reward budget consumption.

Participation:

- Honest researcher participation.
- Researchers excluded by insufficient capital.
- Independent eligible participation.
- Concentration of rewards.
- Strategy distribution.

Liveness:

- Time or epochs to acceptance.
- Time or epochs to ratification.
- Challenge resolution duration.
- Unresolved challenge count.
- Unfulfilled responsibilities.
- Delay attributable to adversarial behaviour.

Use existing accounting and result projections where applicable.

Missing observations must remain missing, not become zero-valued measurements.

### 22. Invariants and hypotheses

Mandatory invariants shall reuse the existing EAI-01–18 requirements.

Additional checks are required only where the existing invariant catalogue does not cover a new semantic obligation.

Relevant checks include:

- Bond conservation.
- Terminal disposition exclusivity.
- Non-negative capital.
- Correct operation identity.
- Exact finding and challenge binding.
- No duplicate rewards.
- Valid independence and role eligibility.
- Preservation of unresolved objections.
- Historical decision preservation.
- Separation of research and protocol capital.
- Accounting reconciliation.
- Deterministic execution.

Empirical hypotheses include:

- Honest research is economically attractive.
- Spam challenges are economically unattractive.
- Reward farming is economically unattractive.
- Collusion does not provide a material advantage.
- Legitimate challenges remain accessible.
- Ratification progresses sufficiently quickly.

Do not treat a failed economic hypothesis as a software invariant failure.

Do not weaken an invariant to accommodate an undesirable experimental outcome.

### 23. Concepts, use cases and manifests

Register or extend the existing researcher interaction use case using the current use-case registry.

Use actual concept and capability identities.

Relevant concepts:

- Research.
- Relating.
- Relationship.
- Collaboration.
- Independence.
- Challenge.
- Appeal bond.
- Outcome.
- Disposition.
- Incentive.
- Accountability.
- Acceptance.
- Consensus.
- Ratification.
- Evidence.
- Counterexample.

Use existing application composition and manifest contracts.

The application declaration shall identify the relevant roles, capabilities, policies, requirements, outcomes and evidence.

A declared concept or capability does not establish that it has been implemented, executed or verified.

### 24. Reference application

The primary reference shall extend the existing EAS-001 forensic investigation of protected pro-rata accounting.

Researchers shall investigate alternative accounting conclusions, reproduce evidence and formally challenge an incorrect candidate.

The shared appeal-bond kernel shall govern the challenger's capital.

The existing review and ratification contracts shall govern acceptance.

The existing incentive API shall determine reward eligibility where enabled.

The simulation shall compare normal behaviour against strategic attempts to manipulate the same research workflow.

Do not construct another unrelated economic reference application for V1.

### 25. Evidence and forensic reporting

Retain sufficient evidence to reconstruct:

- Initial economic and researcher state.
- Finding and subject identities.
- Applicable policies and relationship basis.
- Participant strategies.
- Interaction history.
- Challenge and adjudication history.
- Bond and reward accounting.
- Acceptance and ratification decisions.
- Final state.
- Applicable invariants.
- Experiment results.
- Material counterexamples.

Reuse the existing evidence graph and reporting infrastructure.

Distinguish modeled, observed, derived, validated and verified material.

Sensitive relationship and strategy information shall follow existing disclosure controls.

Retain controlled ground truth separately from participant-visible evidence.

### 26. Source organisation

Keep authoritative application logic under its existing research and economic mechanism owners.

Suggested additions:

    simulation/
      src/
        resolver_sim/
          models/
            research/

    evaluation/
      scenarios/
        research/
      suites/
        research-incentives-v1/

    examples/
      research/
        incentive-robustness/

Simulation source shall contain model-specific state, strategy functions and experiment orchestration.

Evaluation shall contain workload definitions and expectations.

Do not duplicate canonical research implementations within either directory.

Concrete source locations must follow the current repository structure and existing EAS execution boundary.

### 27. Preparatory refactoring

Required preparation is limited to:

1. Verify current EAS and SIM-R implementation availability.
2. Establish shared appeal-bond kernel consumption.
3. Reuse contextual researcher independence evaluation.
4. Reuse EAS challenge closure and successor-round integration.
5. Establish a thin adapter from research interactions to the generic simulation engine.
6. Ensure existing outcome and evidence classifications remain accurate.

Do not require:

- General-purpose escrow extraction.
- Full staking and slashing implementation.
- Complete Sew simulation refactoring.
- An independently published simulation package.
- A new research identity service.

### 28. Acceptance criteria

V1 is complete when:

1. Existing EAS reference scenarios remain functional.
2. Researcher simulations consume actual reusable economic and research mechanisms.
3. Successful and unsuccessful bonded challenges reconcile correctly.
4. Independent acceptance and ratification are exercised.
5. Collusion, hidden common control and reward farming are represented.
6. Both honest and adversarial researcher payoffs are measurable.
7. Coalition profits exclude internal-transfer double counting.
8. Baseline and candidate policies can be compared reproducibly.
9. Invariants and empirical hypotheses have separate results.
10. Negative scenarios demonstrate identifiable weaknesses.
11. Existing evidence and forensic infrastructure explains material outcomes.
12. Repeated canonical inputs produce reproducible semantic results.
13. Researcher participation and economic accessibility are evaluated.
14. Existing contracts and canonical identities remain intact.
15. Simulation limitations and unsupported claims are explicit.

### 29. Explicit exclusions

V1 shall not include:

- Real researcher payments.
- Production identity or independence qualification.
- A new research discussion platform.
- Autonomous AI researchers.
- A general-purpose economic agent framework.
- A new consensus protocol.
- Universal reputation or scoring.
- New smart-contract deployments.
- Comprehensive game-theoretic proofs.
- A new scenario runner.
- A new benchmark or evidence registry.

### 30. Definition of success

A researcher can select an existing research workload, specify a participant and incentive configuration, simulate its behaviour, introduce strategic adversaries, compare the results against an explicit baseline and investigate counterexamples through existing PRF evidence and forensic capabilities.

PRF thereby provides a reproducible environment for researching the robustness of economically accountable researcher collaboration.
