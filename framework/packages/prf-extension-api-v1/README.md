# PRF extension API v1 package candidate

> **Path note (2026-12-20).** Paths, commands and revisions in this document may predate the repository extraction. Treat cited paths as historical unless the text says otherwise. Current layout: [`../../../docs/research/REPOSITORY_LAYOUT.md`](../../../docs/research/REPOSITORY_LAYOUT.md); current pins: [`../../../docs/research/EXTRACTED_REPOSITORIES.md`](../../../docs/research/EXTRACTED_REPOSITORIES.md). Tracked in [`docs/research/DOCUMENTATION_GAP_REGISTER.md`](../../../docs/research/DOCUMENTATION_GAP_REGISTER.md).

This candidate records the source boundary consumed by the
`force-authorisation` and `held-custody` packages. It
contains three versioned facades and the shared adapter interface: the general extension API at
`framework/src/resolver_sim/extensions/api/v1.clj`, the portable pro-rata API at
`framework/src/resolver_sim/extensions/api/pro_rata/v1.clj`, and the narrow protocol
capability registry API at `framework/src/resolver_sim/extensions/api/protocol/v1.clj`.
The common protocol interfaces live at `framework/src/resolver_sim/protocols/protocol.clj`.
Neither implementation is copied or forked into this directory.

Status: in-tree source candidate. The dependency manifest pins the external
canonical-codec and pro-rata allocation sources, records the complete PRF
source closure, and includes the data JSON, SLF4J, and Buddy dependencies
needed by registry and evidence startup. The clean-room qualification script
stages that closure, excludes unrelated repository source paths and protocol
code, and runs the isolated consumer contract plus the force-authorisation and
held-custody package suites.

```sh
bash scripts/qualify_extension_core_api_v1.sh
```

This qualifies the current source closure only. There is no published
`org.protocol-robustness/prf-core` artifact or immutable package coordinate.
The source review passed, but the GitHub publisher rejected the write required
to create a fetchable public revision because MCP approval is unavailable; no
public revision was created.
The force-authorisation and held-custody manifests use a local-root PRF
dependency. The candidate is not independently consumable until an API-bearing
core revision is made fetchable and consumers pass against that pinned revision.
