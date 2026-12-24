# benchmark-data

Resource-only package exposing PRF's `evaluation/` and `data/` directories on a
consumer's classpath without a PRF checkout in the working directory.

```clojure
org.protocol-robustness/benchmark-data
{:git/url "https://github.com/protocol-robustness/protocol-robustness-framework.git"
 :git/sha "<pinned-commit>"
 :deps/root "packages/benchmark-data"}
```

Load with `(clojure.java.io/resource "benchmarks/packs/prf-core/deterministic-replay-v1.edn")`.
Ownership: generic benchmark packs, scenarios and reference parameters are PRF's;
application-specific economics and expected outcomes belong to the application.
