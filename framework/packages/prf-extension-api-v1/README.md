# PRF extension API v1 package candidate

This candidate records the source boundary consumed by the
`force-authorisation` and `held-custody` packages. It
contains three versioned facades and the shared adapter interface: the general extension API at
`src/resolver_sim/extensions/api/v1.clj`, the portable pro-rata API at
`src/resolver_sim/extensions/api/pro_rata/v1.clj`, and the narrow protocol
capability registry API at `src/resolver_sim/extensions/api/protocol/v1.clj`.
The common protocol interfaces live at `src/resolver_sim/protocols/protocol.clj`.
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

The qualification and `scripts/test_extension_packages.sh` resolve the sibling
`prf-extensions` repository from a clean `git archive` snapshot of its
committed `HEAD` by default. This prevents another agent's uncommitted sibling
work from changing the result. Set `PRF_EXTENSIONS_REF` to qualify another
committed revision or `PRF_EXTENSIONS_ROOT` to select a different clone.

This qualifies the current source closure only. There is no published
`org.protocol-robustness/prf-core` artifact or immutable package coordinate.
The source review passed, but the GitHub publisher rejected the write required
to create a fetchable public revision because MCP approval is unavailable; no
public revision was created.
The force-authorisation and held-custody manifests use a local-root PRF
dependency. The candidate is not independently consumable until an API-bearing
core revision is made fetchable and consumers pass against that pinned revision.
