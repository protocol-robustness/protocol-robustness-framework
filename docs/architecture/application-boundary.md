# Application boundary contract

PRF is a generic framework; applications (today, Sew) are separate repositories
that depend on PRF, never the reverse. The boundary is explicit and small. This
note states what must hold in three configurations. It is not a plugin
architecture, and none is planned until a second application shows a concrete
need.

## Mechanism

The application supplies, as explicit arguments, everything PRF needs from it.
PRF never discovers it by name, from a global registry or from a sibling
checkout:

| Capability | Host-supplied option |
|------------|----------------------|
| Suite definitions | a registry map passed to `scenario.suites/compose-suite-registry` and the suite lookups |
| Terminal entity states | `:terminal-states` (`time.invariants/no-action-after-finality?`) |
| Child post-replay invariants | `:post-replay-checks` (`execution.child/execute!`) |
| Invariant registry | `:invariant-registry` (`validation.scenario-registry/validate-all!`) |
| Witness evidence adapters | `:evidence-adapters` (`commands.witness-build`) |
| Claimable classification | `:claimable-classification-fns` (run context; `cli.dispatch/run` `host-opts`) |
| Protocol adapter | registered by the application's own extension namespace; looked up by id |
| Application capabilities | `:capabilities`, a set of capability ids such as `"sew-v1"` (`cli.dispatch/run` `host-opts`). The CLI gates `sew-v1` commands on this declaration only; PRF does not probe the classpath for an application resource. Validated: `:capabilities` must be nil (none) or a set, vector or list of strings; anything else throws `ex-info` with `:reason :invalid-capabilities` and the offending `:value`. Inheritance: a `run` whose host options have no `:capabilities` key inherits the currently bound set, so a nested `run` does not clear an outer declaration; an explicit `#{}` clears it; a top-level bare `run` sees `#{}`. The binding does not propagate to threads a handler spawns; capture it with `bound-fn` if a spawned thread must see it |

## The three configurations

| # | Configuration | Contract | Executable check |
|---|---------------|----------|------------------|
| 1 | PRF alone | Generic functionality runs with no application on the classpath: a `yield-v1` replay, suite resolution with the generic registry, benchmark validation. `sew-v1` is not a known protocol. | PRF `resolver-sim.boundary.application-boundary-test` (unit lane) |
| 2 | PRF with Sew | With Sew on the classpath and Sew's host options supplied (including `:capabilities #{"sew-v1"}`), the `sew-v1` adapter is discovered, Sew's suites resolve from Sew's registry, a `sew-v1` scenario replays and host options supply the classification. | Sew `extensions/sew-integration-tests` `resolver-sim.boundary.sew-host-boundary-test` |
| 3 | PRF with an unavailable or incompatible application | Requesting a Sew capability the host has not declared (no `:capabilities`, or a different one) is rejected: sew-gated CLI commands exit 2 with `Command unavailable: ... requires the application capability "sew-v1", which the host has not declared` and list the declared capabilities. Requesting it without it, or with an incompatible host map, throws `ex-info` naming the capability: `:missing-capability "sew-v1"` (replay bridges), `:missing-option <key>` (host options), `:incompatible-option <key>` (a non-function builder), `Unknown suite` with `:known` (suites). It does not fail later on a nil adapter. | PRF `resolver-sim.boundary.application-boundary-test` |

## Rules for a new application integration

- Add the capability as an explicit option or an argument, with an `ex-info`
  that names it when it is absent.
- Declare the capability in `:capabilities` for CLI gating. Capabilities are
  never discovered from the classpath, and `dispatch-command` called outside
  `cli.dispatch/run` sees no declared capabilities (the var root is `#{}`).
- Do not add a `requiring-resolve` of an application namespace to PRF.
- Extend the boundary test (configuration 1 and 3 in PRF, configuration 2 in the
  application) when a new host option is added.

Known residual coupling, tracked in `docs/migration/extraction-status.md`: the
host capability descriptor `prf/host.edn` and `resolver-sim.capability`, command
handlers resolved by `cli.dispatch`, and the deprecated `sew-*` bridges in
`contract_model/replay`, which still name `"sew-v1"` but now fail with a named
capability error when it is absent.
