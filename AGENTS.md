# Engineering Mandates

## Clojure Structural Editing Workflow
All automated edits and manual changes MUST adhere to the following post-edit structural validation pipeline. This is a mandatory workflow for Gemini, Kilo, and human contributors using Copilot.

### The Pipeline
Every code change must conclude with the execution of the `bb validate` task:
1. **Format:** `bb fmt` (Corrects structure, implicitly validates balanced forms).
2. **Lint:** `bb lint` (Detects syntax corruption, unmatched delimiters, malformed forms).
3. **Smoke Test:** Run the relevant unit test suite (e.g., `bb test:sew`, `bb test:yield`) if modifying core protocol or invariant logic.

### Agent & Tool Configuration
- **Gemini (This Agent):** 
  - Must use `bb validate` after every structural edit. If `bb lint` fails, the agent MUST treat it as a critical error, diagnose the structural corruption, and apply a fix before attempting further operations.
  - **Mandatory Tool Usage:** When the `clojure-mcp` tools are available, the agent MUST prioritize AST-based tools (`clojure_edit_*`) over generic text-based `replace` operations for all Clojure source code modifications. Generic `replace` should ONLY be used if no suitable AST-aware tool exists for the specific structural operation.
- **Kilo:** Ensure all Kilo-orchestrated tasks trigger `bb validate` following any code-generating action.
- **Copilot/IDE:** Configure your local environment to run `clj-kondo` and `cljfmt` on save. If using Parinfer, ensure it is configured to run automatically to keep parenthetical structure balanced during typing.

## Clojure REPL Evaluation

The command `clj-nrepl-eval` is installed on your path for evaluating Clojure code via nREPL.

**Discover nREPL servers:**

`clj-nrepl-eval --discover-ports`

**Evaluate code:**

`clj-nrepl-eval -p <port> "<clojure-code>"`

**With timeout (milliseconds):**

`clj-nrepl-eval -p <port> --timeout 5000 "<clojure-code>"`

The REPL session persists between evaluations - namespaces and state are maintained.
Always use `:reload` when requiring namespaces to pick up changes.
