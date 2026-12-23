# Host-supplied capabilities

PRF does not know which protocol implementation, scenario runner or invariant
registry it is composed with. A host supplies them; PRF consumes them through
`resolver-sim.capability`.

## Supplying capabilities

1. **Explicitly**, as a map passed to `capability` / `require-capability`
   (library use, tests, comparative runs with more than one implementation in a
   process).
2. **Through the classpath**, as `prf/host.edn` resources: an EDN map of
   capability key to fully qualified symbol. All such resources are merged; the
   first on the classpath wins on a conflict. Symbols resolve lazily, at use.

Protocol adapters are not capabilities: a host passes a
`proto/SimulationAdapter` instance directly to `replay/replay-events`, and a
`:replay-fn` to `scenario.runner/run-scenario`.

## Keys

| Key | Used by |
|---|---|
| `:scenario/run-and-report` | `minimal_runner`, canonical scenario execution |
| `:scenario/suite-summaries` | suite listing |
| `:invariant/run-registry-suite` | `run-invariants` |
| `:invariant/validate-all-scenarios!`, `:invariant/scenario-type-registry` | scenario-registry validation |

## When a capability is absent

Only the command that needs it fails, with
`{:error/category :missing-capability :capability k :command c}` (scenario
execution also carries the legacy `:code :scenario-runner/unavailable`). Evidence
verification, artifact inspection and replay of a host-supplied adapter are
unaffected.

## Migration

- Launches that include the Sew runner (`:sew-host`, `bin/prf`) need no change:
  the Sew runner package (`prf-sew-model-extensions`, `extensions/sew-runner`)
  now ships `resources/prf/host.edn`, and PRF carries no host file of its own.
  `:sew-host` (formerly `:with-sew`) is now only a dependency list of Sew packages.
- A new host adds its own `prf/host.edn` to its classpath (or passes a map). It
  must not require PRF to name its namespaces.
- `scripts/checks/sew-reverse-deps.edn` lists the remaining PRF source
  references to Sew namespaces. It can only shrink (see
  `framework/test/resolver_sim/architecture/sew_reverse_dependency_test.clj`).
- `framework/test/resolver_sim/protocols/counter_fixture.clj` is the synthetic,
  Sew-free protocol that proves generic replay needs no Sew code.
