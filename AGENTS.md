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
