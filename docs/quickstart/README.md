# Quick start: Protocol Robustness Framework

This guide covers the current Clojure and Babashka workflow for the PRF core
repository. Application-specific workflows belong in their owning repositories.

## Requirements

- JDK 21
- Clojure CLI
- Babashka (`bb`)

Check that the tools are available from the repository root:

```bash
java -version
clojure -Sdescribe
bb --version
```

Some optional workflows use Python 3, Docker Compose, or Foundry; their
individual guides identify those requirements.

## First checks

Run the fast development validation gate:

```bash
bb test:fast
```

Run the full repository validation gate when making a broader change:

```bash
bb test
```

The direct runner equivalents are `./scripts/test.sh fast` and
`./scripts/test.sh all`. See [Running tests](../testing/RUNNING_TESTS.md) for
the exact targets, scope, and produced artifacts.

## Explore the CLI

List the commands registered by the current checkout:

```bash
bin/prf help
```

The CLI is built from the source in this repository. See the
[CLI and usage reference](../reference/usage.md) before relying on a command's
side effects or output paths.

## Develop and reproduce

Inspect the current scenario layout and registry commands:

```bash
bb scenario:list
bb suite:list
```

- Use the [REPL guide](../../tooling/dev/REPL_GUIDE.md) for interactive
  development.
- Use [test guidance](../testing/RUNNING_TESTS.md) to choose a focused target
  before the full gate.
- Use the [examples index](../../examples/README.md) for runnable examples and
  their maturity limits.
- Use [generated-document guidance](../reference/GENERATED_DOCUMENTS.md)
  before regenerating checked-in documentation.

## Reporting results

Describe the exact command, source revision, inputs, and outputs used. Separate
what is implemented from what was exercised and what has been independently
qualified. A passing local test or reproducible run supports only the behavior
and scope that it actually covers.

## Troubleshooting

- If `bb` is unavailable, install Babashka or use the documented direct
  `clojure` or `scripts/test.sh` equivalent.
- If a helper command fails, check the prerequisites listed by that command's
  reference page.
- Treat files under `results/` as local generated output unless a workflow
  explicitly identifies them as review evidence.
