<!-- public-claims: registry -->
# Protocol Robustness Framework (PRF)

<p align="center">
  <a href="https://github.com/protocol-robustness/protocol-robustness-framework/actions/workflows/uberjar-build.yml"><img alt="PRF Core" src="https://img.shields.io/github/checks-status/protocol-robustness/protocol-robustness-framework/main?label=PRF%20Core"></a>
  <a href="https://github.com/protocol-robustness/protocol-robustness-framework/actions/workflows/conformance.yml"><img alt="Conformance" src="https://img.shields.io/github/checks-status/protocol-robustness/protocol-robustness-framework/main?label=Conformance"></a>
  <a href="https://github.com/protocol-robustness/protocol-robustness-framework/actions/workflows/reference-validation-v1.yml"><img alt="Reference" src="https://img.shields.io/github/checks-status/protocol-robustness/protocol-robustness-framework/main?label=Reference"></a>
</p>

>⚠️ **Research Preview - Active Development**
>
>PRF is experimental software under active development. Its results are limited to the models, assumptions and properties examined. Do not rely on PRF alone to establish protocol safety, authorise production deployments or make decisions involving real assets.


PRF is an open-source framework for investigating how protocols behave when people compete for scarce resources, act strategically or disagree about an outcome. Researchers can reproduce a result, compare explanations and challenge a finding. Protocol developers can use the same evidence to define which decisions their applications will accept.

[Quickstart](docs/quickstart/README.md) · [Researcher commands](docs/research/RESEARCHER_COMMANDS.md) · [Withdrawal study](examples/researcher-incentive/eas-08/rcc/README.md) · [Repository map](docs/research/REPOSITORY_LAYOUT.md)

## Can a study be complete and still find violations?

Yes. In the [protected withdrawal reference](examples/researcher-incentive/eas-08/rcc/README.md), a researcher asks whether the available evidence covers a predefined set of scenarios and checks. Selecting one execution leaves required scenarios outstanding. Combining all twelve executions covers eleven distinct scenarios and satisfies the study’s requirements.

The [recorded result](examples/researcher-incentive/eas-08/rcc/reference/verify-completion-input.edn) contains both findings.

```clojure
:status             :complete
:subject-assessment :violations-found
```

The restricted-capital control records two invariant violations. The study required researchers to evaluate those checks, including negative controls designed to expose failures. Reporting the violations is part of completing the work.

That distinction matters when someone asks whether a protocol is safe to use. **Did we examine everything we agreed to examine?** and **Did the protocol satisfy the properties we checked?** are separate questions. An independent reviewer can inspect the requirements and recompute both answers.

## Try PRF locally

Install **JDK 21**, the **Clojure CLI** and **Babashka**. From the repository root, explore the available commands and scenarios.

```sh
bin/prf help
bb scenario:list
bb suite:list
```

### Inspect a financial decision

```sh
bin/prf protocol finality inspect --input examples/commands/finality-inspect.edn
```

Open the [input snapshot](examples/commands/finality-inspect.edn) alongside the result. The synthetic Sew escrow is marked `:released`. Look at `:finality` to see how PRF classifies the financial workflow. A reviewer can verify that classification even when an appeal or recovery condition still leaves finality pending.

The [protocol command guide](docs/cli/protocol-commands.md) explains how to verify the result and which conditions the evaluator considers. The example uses local data and makes no claim about a live chain.

### Reproduce a research finding

Follow the [withdrawal study instructions](examples/researcher-incentive/eas-08/rcc/README.md) to check and extract the archived benchmark at the path required by its index. Then run the partial and full examples. Look for three operations.

| Operation | Question it answers |
| --- | --- |
| `bin/prf research combine` | Which executions contribute evidence to this study? |
| `bin/prf research complete` | Which requirements are satisfied, and what remains outstanding? |
| `bin/prf research verify` | Can a reviewer recompute the recorded result from the same inputs and trust assumptions? |

Try predicting which requirements will remain open when you select just one execution. Then compare your prediction with the partial result. Counting executions alone would miss that two executions cover the same scenario.

## Design a study of your own

Suppose three people request **100 USDC** from a vault with **70 USDC** available. Does the order in which their requests arrive change how much each person receives?

Start by fixing the eligible requests at a common cutoff. Compare two policies over those same requests. The first pays in arrival order until the vault runs out. The second divides the available amount in proportion to each request.

| Participant | Requested | Alice → Bob → Carol | Carol → Bob → Alice | Pro rata, either order |
| --- | ---: | ---: | ---: | ---: |
| Alice | 50 | 50 | 20 | 35 |
| Bob | 30 | 20 | 30 | 21 |
| Carol | 20 | 0 | 20 | 14 |
| **Total USDC** | **100** | **70** | **70** | **70** |

Every column of payouts conserves capital. Yet Alice receives 30 USDC less when she moves from first to last under the first policy. An invariant that checks only the total would miss that difference.

This is an illustrative calculation. To turn it into a reproducible study, specify the smallest payment unit, rounding rule, caps and treatment of unpaid balances. Then divide the work.

1. **Test ordering.** Run all six permutations of the three requests. Compare payouts by beneficiary, preserving the same eligibility cutoff and available balance.
2. **Challenge the rule.** Reduce liquidity by one base unit. Who receives the indivisible remainder? Can a tie-break based on arrival order change the outcome?
3. **Examine the evidence.** Check whether the runs used the same policy and inputs except for the intended changes. Record missing cases and counterexamples alongside the findings.
4. **Scope the conclusion.** State which orderings and amounts were examined. A claim about these three requests leaves open what happens when someone splits a request or changes eligibility.

The [researcher command guide](docs/research/RESEARCHER_COMMANDS.md) covers questions, evidence inspection, conclusion verification, challenges and review. Evidence inspection reports `:loaded-not-verified`. Use the verifier for the relevant artifact before relying on it.

## From an allocation to a withdrawal

The **Provably Fair Pro-Rata** reference application connects an economic calculation to a decision that an application may enforce. Each stage answers a different question.

| Stage | What a reviewer checks |
| --- | --- |
| Identify the application | Which version, allocation policy, eligible requests and available balance governed this decision? |
| Reconstruct the allocation | Can another implementation derive the same amounts, including rounding and redistribution? |
| Verify the evidence | Which properties did the evaluator or proof actually check? |
| Check authority | Who approved this transition, and does that approval still apply to the current state? |
| Establish finality | Which conditions remain open, and which result has become authoritative? |

Here, **provably fair** has a narrow meaning. A reviewer can check an allocation against the committed inputs and stated rules within the supported verification profile. Choosing a fair policy, establishing that every eligible request was included and ruling out strategic manipulation each require additional evidence.

A research conclusion carries no automatic permission to move funds. The application defines how it admits evidence and authorises execution. Later research can challenge the reasoning behind a settled outcome without reopening the settlement.

## Scope and maturity

PRF is research and engineering software. This repository contains the core framework, command-line tools, evaluations and reference workflows. Protocol integrations, allocation implementations and EVM components also live in [separate repositories with pinned revisions](docs/research/EXTRACTED_REPOSITORIES.md).

- **Simulation.** Use deterministic replay to examine sequences of actions and invariant outcomes. The simplified Monte Carlo mode estimates payoffs and omits step-by-step replay checks.
- **Research.** The archived withdrawal study demonstrates combination, completion and verification for a specific workload. Researcher independence, review authority and ratification require their own evidence.
- **Execution.** Proof and EVM checks apply to specific implementations and configurations. Passing a local example establishes no production deployment or release qualification.

Protocol authors supply the state model, economic rules, authority, admission policy and operational assumptions. See [adopter responsibilities](docs/architecture/ADOPTER_RESPONSIBILITIES.md) and the [assurance claim template](docs/assurance/CLAIM_TEMPLATE.md) before making a public claim.

## Security and assurance limitations

PRF is developed to support the examination of protocol behaviour and the independent verification of specific claims.

The framework itself, its implementations, dependencies and integrations may contain defects. Models may be incomplete, assumptions may be incorrect and verification procedures may fail to identify relevant behaviour.

Successful execution, invariant satisfaction, reproducibility, independent agreement, research ratification and cryptographic proof verification each establish different properties within their documented scope.

None individually establishes the overall security, economic soundness or production suitability of a protocol.

Responsibility for selecting appropriate models, evaluating assumptions, reviewing implementations and determining suitability for deployment remains with the adopting party.

## Contribute

A useful first contribution is a counterexample. Identify the claim, pin the revision and inputs, describe the smallest sequence that changes the outcome, and include the expected and observed results. Explain which assumption the example tests so another researcher can reproduce it.

See [Contributing](CONTRIBUTING.md), the [quickstart and test commands](docs/quickstart/README.md) and the [documentation index](docs/README.md).

## License

[Apache License 2.0](LICENSE)
