# Framework-only workspace

This Clojure CLI overlay resolves the repository root as a local dependency and
uses its declared source paths and pinned dependencies. It intentionally does
not add `protocols_src`, so it can be used to inspect the framework classpath
without the protocol-specific source tree.

Run commands from this directory, for example:

```sh
clojure -Srepro -Spath
```
