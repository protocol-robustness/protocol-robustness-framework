# Solidity concept catalogue

`src/ConceptCatalogueV1.sol` is generated from the concept package pinned by
the PRF dependency and `framework/resources/prf/concept-catalogue-lock.edn`. Do not edit
the generated Solidity by hand.

The catalogue preserves the pinned legacy order. Concept IDs are SHA-256 of
the UTF-8 namespaced ID without its leading EDN colon. Each definition hash is
SHA-256 of the PRF canonical binary encoding of the source concept map; the
bundle loader's injected `:concept/owner` field is excluded. The catalogue root
is the package's existing SHA-256 content root. These values identify and bind
the catalogue data; they do not implement or enforce the concepts' semantics.

Regenerate and check the output from the repository root:

```sh
bb concepts:solidity:generate
bb concepts:solidity:check
clojure -M:test:with-concepts -e "(require 'scripts.generate-concept-catalogue-solidity-test)(let [r (clojure.test/run-tests 'scripts.generate-concept-catalogue-solidity-test)] (System/exit (+ (:fail r) (:error r))))"
forge test --root contracts
forge build --root contracts --sizes
```

The Foundry project pins Solidity 0.8.33, enables optimization, and uses the
same optimizer and IR settings as the existing assured-operations contracts.
