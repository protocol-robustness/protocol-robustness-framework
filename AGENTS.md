# Documentation maintenance

Documentation is part of implementation, not a subsequent activity.

Before completing a task:

- Identify existing documentation affected by the change.
- Update authoritative Markdown in the repository that owns the behavior.
- Verify documented commands, interfaces, and examples against the implementation.
- Correct obsolete descriptions, links, and repository references.
- Distinguish proposed, implemented, exercised, and independently qualified
  capabilities.
- Preserve historical normative specifications and identify superseding
  versions.
- Consider documentation impacts in other repositories.
- Record unresolved documentation gaps.

A change is not complete when its implementation materially contradicts current
authoritative documentation. If no documentation change is needed, briefly
explain why in the completion report.

Do not create a new specification or duplicate existing documentation when an
amendment is sufficient. Public documentation is generated from selected,
repository-owned Markdown; do not edit generated Nextra content directly.

## Moved and archived documentation

When a subject moves to another repository, its document moves with it or is
archived under `docs/archive/` with a banner naming the owning repository and
the original path. Archive only when no live code, script, or configuration in
this repository consumes the document; grep non-Markdown files for the basename
first. Record each move in `docs/archive/README.md`, and record any document
that is kept although its subject moved in
`docs/research/DOCUMENTATION_GAP_REGISTER.md`.

`bb validate` runs `bb docs:links` first (`scripts/check_doc_links.py`), so a dead link
fails the validation pipeline. Run `bb docs:links` after changing Markdown. It must
report zero dead links outside the known-gap register. A new dead link is a
regression; fix it or record it in the register, and keep the `KNOWN_GAPS`
allowlist in `scripts/check_doc_links.py` in step with the register.

## Documentation impact triggers

Consider updating the relevant guide or reference when a change affects a
public interface, CLI command, REST endpoint, manifest schema, economic policy,
invariant, repository ownership, dependency, execution behavior, simulation
capability, acceptance status, or security/authority boundary. Consider
cross-repository links and source ownership as well as local files.

## Completion report

State which documentation changed and how documented commands or examples were
checked. Identify any remaining gap. If documentation did not need an update,
give a brief reason.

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
