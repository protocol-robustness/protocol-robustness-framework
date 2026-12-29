# Extracted repository ownership and pins

Repository ownership follows artifact function. Pins identify exact source; a
pin does not imply package publication, release qualification, or proof-system
qualification.

This page records **pins only**. For the full repository map (including
repositories PRF does not pin, such as `prf-evm`, `protocol-deployments` and
`prf-site`), see [`REPOSITORY_LAYOUT.md`](REPOSITORY_LAYOUT.md). Pins were
checked against `deps.edn` and `data/prf/external-repositories.json` on
2026-12-23.

| Repository | PRF integration pin | Role and qualification |
|---|---|---|
| [`prf-canonical`](https://github.com/protocol-robustness/prf-canonical) | `deps.edn`: `5e2b520feca812b049ba397b7b3681963c66a48c` | Shared canonical encodings and roots; source-compatibility qualified. |
| [`prf-pro-rata-allocation`](https://github.com/protocol-robustness/prf-pro-rata-allocation) | `deps.edn`: `cf38de1ea4ef03654ee3de8bead56c32ef078b10` | Portable allocation API and semantics; additive deployment-scoped claim profile remains unadopted; release qualification remains partial. |
| [`prf-effect-transition-contract`](https://github.com/protocol-robustness/prf-effect-transition-contract) | **No PRF consumer pin**; exploratory remote `main`: `123836c296943665c08d8dc8341ec7f220750086` (`cfa399…` is a separate exploratory branch) | Effect-transition candidate. It is not an active PRF dependency, remains unreviewed, and is not release-qualified. |
| [`prf-coprocessor`](https://github.com/protocol-robustness/prf-coprocessor) | `data/prf/external-repositories.json`: `80b8247146f828ee108d0d5f93368c6aa905c793` | Rust witness kernel, SP1 guests/hosts and proof scripts. Source extracted; release and SP1/Solidity proof qualification remain unqualified. |
| [`prf-extensions`](https://github.com/protocol-robustness/prf-extensions) | `:with-concepts`: `0078ab6c8e4b07d281629ce78a20a76fa8624bd4` (`concepts`) | First-party concept bundles and incubating force-authorisation, held-custody, and repairability-report packages. Package source is not release-qualified; the extension packages are consumed through local development aliases, not immutable PRF pins. |
| [`prf-notebooks`](https://github.com/protocol-robustness/prf-notebooks) | `:notebooks`, `:clerk`, `:build-clerk`, `:observability`: `528a6b36051583f42f1184d015fc2298ec9ecf5c` (branch `forensic-source-paths-main` (`b762a4d` plus one commit making `pro_rata_allocation_result` resolve forensic sources classpath-relative; forensic hashing preserved; host `deps.edn` is still read from the working directory; the notebooks `main` already contains the rest)) | Clerk notebook source; presentation surface, not independent protocol evidence. The pin sits on a non-main branch: if the branch is deleted or rewritten the pin breaks. The one commit should be merged into `prf-notebooks` `main` (owner decision), after which the pin can move to that merge sha. Notebook authoring guides are maintained there; PRF keeps archived snapshots under `docs/archive/notebooks/`. |
| [`Sew-Protocol/prf-sew-model-extensions`](https://github.com/Sew-Protocol/prf-sew-model-extensions) | See the `:with-sew` package pins below | External Sew model, runner, runtime, and economic extensions. Package and domain-reference suites are maintained there; PRF also owns consumer integration tests. |

### `:with-sew` package pins

| Package coordinate | Revision |
|---|---|
| `org.protocol-robustness/prf-sew-prf-runtime` | `e904825af68dd4893fde223cbc542132ff5f3b88` |
| `org.protocol-robustness/prf-sew-protocol-model` | `e086a4251f728e6a701d080d236ede7a3bcbcc89` |
| `org.protocol-robustness/prf-sew-runner` | `ad3ccee77d22a0d5bc8311ab7983f879b44cad8c` |
| `org.protocol-robustness/prf-sew-pro-rata-slashing` | `e904825af68dd4893fde223cbc542132ff5f3b88` |
| `org.protocol-robustness/prf-sew-pro-rata-economics` | `e904825af68dd4893fde223cbc542132ff5f3b88` |
| `org.protocol-robustness/prf-core` override | `4c4b9ac4b3bbbac3e44a47cb4df7d5197bee7dc3` |

The Sew protocol-model pin adds rooted operation-resolution binding to held
admission. The PRF integration tests now provide that binding explicitly for
escrow and resolution replay scenarios. The model package's declared core pin
is overridden by the `:with-sew` compatibility pin above. `bb test:unit` and
`./scripts/test.sh sew` validate the PRF integration and pinned model consumer
contract against this combined dependency set; the external package-wide suite
is maintained separately in `sew-model-extensions`.

The coprocessor consumes `prf-canonical` at
`5e2b520feca812b049ba397b7b3681963c66a48c` and
`prf-pro-rata-allocation` at `48e0b362748cd39d09994a8aa1496c668199aa74`.
That allocator pin is distinct from PRF's Clojure allocator pin above: PRF's
pin exposes the frozen allocation fixtures as classpath resources, while the
coprocessor pin contains the same allocation implementation and fixtures in
its source/test layout. Do not describe the revision sets as aligned without
rechecking their trees and cross-repository conformance.

## Local checkout

`make setup-coprocessor` explicitly creates or validates the pinned checkout
under `${XDG_CACHE_HOME:-~/.cache}/prf/coprocessor/<revision>`. It does not
modify an existing PRF checkout. Evaluation and resolver code only validate an
already prepared checkout; they do not perform Git or network operations.
`PRF_COPROCESSOR_ROOT` may select a clean checkout at the exact pin.

The source snapshot provenance and its golden vector identity are recorded in
[`prf-coprocessor/PROVENANCE.md`](https://github.com/protocol-robustness/prf-coprocessor/blob/80b8247146f828ee108d0d5f93368c6aa905c793/PROVENANCE.md).
