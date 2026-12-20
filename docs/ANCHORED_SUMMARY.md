# Anchored Summary

> **Path note (2026-12-20).** Paths in this document that are marked *pre-extraction path; not in this checkout* no longer exist here. Other paths may predate the repository split. Current layout: [`research/REPOSITORY_LAYOUT.md`](research/REPOSITORY_LAYOUT.md); current pins: [`research/EXTRACTED_REPOSITORIES.md`](research/EXTRACTED_REPOSITORIES.md); open gaps: [`research/DOCUMENTATION_GAP_REGISTER.md`](research/DOCUMENTATION_GAP_REGISTER.md).

**Status: Superseded session note.**

This file previously contained a running “anchored summary” for Sew dispute
resolution work (Sessions 5–6), including fixes to
`protocols_src/resolver_sim/protocols/sew/resolution.clj` *(pre-extraction path; not in this checkout)* and the DR-A–DR-M
adversarial scenario families.

That implementation and those scenarios are no longer owned by this
repository. The Sew model, runner, research scenarios, and associated tests now
live in the Sew-owned repositories and are consumed here only through the
opt-in `:with-sew` dependency set. The original session note is preserved for
provenance at
[`archive/SEW_ANCHORED_SUMMARY_SESSIONS_5_6.md`](archive/SEW_ANCHORED_SUMMARY_SESSIONS_5_6.md).

For current documentation, start with:

- [`SYSTEM_OVERVIEW.md`](SYSTEM_OVERVIEW.md) — core, extensions, and external
  repository ownership;
- [`scenarios.md`](scenarios.md) — current scenario and evaluation layout;
- [`security-model.md`](security-model.md) — framework security boundaries;
- [`research/EXTRACTED_REPOSITORIES.md`](research/EXTRACTED_REPOSITORIES.md) —
  immutable ownership and source pins.

Do not use the archived note for current paths, commands, test counts, or
protocol behavior.
