# Tooling and operations

This area contains PRF's development, build, and local-operation support.

- `config/` holds local service and monitoring configuration. Semantic defaults,
  evidence policies, publisher policy, ownership rules, and trust material stay
  with their owning areas under the repository's `config/` tree.
- `workspaces/` contains optional Clojure CLI overlays for isolated development
  classpaths.

The main `scripts/` directory remains at the repository root for now. Its paths
are used broadly by build aliases, CI, examples, and docs, so it needs a
separate path migration.
