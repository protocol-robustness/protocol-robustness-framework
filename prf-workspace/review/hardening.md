# Production Hardening Review

Status: **Phase 0 in progress — check:load and check:defs still fail (P1-30, P1-31); Phase 1 not started**
Initial review: **2026-12-15**
Phase 0 update: **2026-12-16** — review corrections applied: known-gap test removed from the hardening lane; Postgres gate now fails closed; stale evidence references removed; `bb test:quick`, `bb test:evidence`, and `bb validate` pass. `check:load` and `check:defs` remain failing pending decisions P1-30/P1-31.
Remediation plan: [hardening-plan.md](hardening-plan.md)
Scope: repository-wide static review, with emphasis on externally reachable trust boundaries, value movement, signing/admission, persistence, and availability.

---

## 1. Executive summary

The codebase has extensive validation machinery and many well-designed canonical/verification primitives, but it is **not uniformly production-hardened**. The weakest areas are not the core allocation formula; they are the **authority, evidence-admission, signing, and daemon boundaries** where checks can be skipped, self-asserted, or made to fail open.

Current important observations:

1. **The initial classpath blocker is resolved.** The `deps.edn` conflict was resolved in the working copy, preserving both the `tooling`/`tooling/dev` roots and the `framework/packages/prf-execution` source root. `clojure -Spath` now succeeds. Several aggregate test tasks still have extraction-era dependency/test-harness failures; these are baseline blockers, not classpath failures.
2. Several security decisions **fail open on adversarial input**: signature presence treated as validity, unknown accountability violation types reaching slashing, missing publisher signatures still accepted, unregistered invariants passing, and missing statuses defaulting to `:passed`.
3. Several verification APIs verify a **self-consistent artifact** without binding it to an external trust anchor, current head, actual evidence, or a trusted key.
4. The custody daemon and research runner transport have **process-level exposure**: malformed input can terminate custody, reads are unbounded, request authentication is weak, and key disablement is not live.
5. Value-sensitive arithmetic has confirmed boundary defects: a broken `Long/MAX_VALUE` clamp, double-based settlement paths that can differ by base units above 2^53, and an award-comparison truncation that can accept an extra award.
6. Several availability controls do not bound the work they claim to bound: untimed `Future.get`, a fixed non-renewed 10-minute runner lease, unbounded daemon reads, and an admission capacity counter that never decreases.

**Recommended policy:** inspect all currently unknown areas, then raise every area to at least 80% confidence before polishing any area from 80% to 100%. A polished 95% module does not compensate for a 20% admission or signing boundary.

---

## 2. How to read and maintain this document

### Confidence scale

Confidence means **confidence that the area is production-hardened**, based on static inspection, fail-open behaviour, wiring (whether strong checks are actually used), and test coverage. It is a reviewer judgement, not a measured metric.

| Range | Meaning |
|---|---|
| 90–100% | Strong fail-closed design, adversarial tests, few known gaps. |
| 80–89% | Acceptable baseline; residual issues are bounded and understood. |
| 60–79% | Material gaps; needs targeted work before production reliance. |
| 40–59% | Serious gaps; likely exploitable or operationally unsafe in some configurations. |
| 0–39% | Not production-safe; fail-open, unauthenticated, or missing core controls. |
| — | Not yet assessed; do not assume safety from the absence of findings. |

### Investigation status

- **Reviewed** — code paths inspected with specific hardening checks.
- **Sampled** — cluster-level review; highest-risk paths inspected, not exhaustive.
- **Not started** — no meaningful inspection yet.
- **Blocked** — dynamic validation cannot currently run.
- **Confirmed** — the specific code path was re-read during the main review.
- **Reported** — found by a parallel reviewer; re-confirm immediately before remediation.

### Maintenance rules

- Update this map after every inspection or hardening change.
- A confidence increase should cite a test, probe, or specific code change.
- Do not raise an area above 80% while any other area is below 80% or still unknown.
- Treat test presence as supporting evidence only; several tests currently encode fail-open behaviour.
- Keep findings here until the regression test and fix are both present.

---

## 3. Hardening map

### 3.1 Build, test, and release infrastructure

| Area | Size / surface | Investigation | Confidence | Main reason |
|---|---|---|---:|---|
| `deps.edn`, classpath, `bb` test tasks | Build entry point | Reviewed | **60%** | Classpath conflict resolved; PRF-only framework tests run. Aggregate evidence/unit/invariant tasks still have extraction-era Sew/runner dependencies and stale check inventories. |
| `scripts/parallel_test_runner.clj` | PRF-only test runner | Reviewed | 75% | Optional Sew test script is no longer a hard dependency; framework-only lane passes. Full extraction cleanup remains. |
| `framework/src/resolver_sim/build/**` | Release attestation | Reviewed | 55% | Integrity checks exist; distribution selection is not signed/bound and source provenance is incomplete. |
| `scripts/**`, `bin/**`, `Makefile` | Release/signing helpers | Reviewed | 40% | Unsigned packet path, broken lab key encoding, stale targets/helpers. |
| `.github/workflows/**` | CI/CD supply chain | Reviewed | 35% | Unpinned actions/installers, broad token exposure, no release signing/attestation gate. |
| `release-metadata.edn` | Release metadata | Reviewed | 70% | Safe only when included in a verified signed payload. |
| `contracts/src/**` | Generated Solidity catalogue | Reviewed | 90% | Small, generated, no enforcement semantics. |
| `examples/assured-operations/src/**` | Prototype Solidity | Reviewed | 65% | Reasonable prototype guards; explicitly not production authorization semantics. |
| `examples/partial-fill/**`, other example tooling | Evidence/demo scripts | Not started | — | Security-sensitive evidence packaging not yet assessed. |
| `framework/packages/**` (including Rust) | Extracted packages | Not started | — | Cross-language/package conformance not assessed in this pass. |

### 3.2 Cryptography, canonical commitments, and signing

| Area | Size / surface | Investigation | Confidence | Main reason |
|---|---|---|---:|---|
| `hash/algorithm.clj` | Hash selection | Reviewed | 96% | Small and consistent; no weak algorithm found. |
| `hash/canonical.clj` | Core canonicalization | Reviewed | 70% | Keyword/string key collision and cross-projection inconsistencies can break commitment injectivity. |
| `hash/evm.clj`, `framing_view.clj`, `reference.clj`, `sequence.clj` | Hash helpers | Reviewed | 90% | Relatively small, coherent surfaces. |
| `hash/round_trip.clj` | Decode/re-encode contract | Reviewed | 80% | Documented byte re-check is not actually performed. |
| `conformance/crypto.clj` | Key/signature conformance | Reviewed | **55%** | Validity-window bypass and subject/domain replay binding gaps. |
| `evidence/finalization_signature.clj`, `finalization_signing.clj` | Signing envelopes/policy | Reviewed | **60%** | Subject metadata not signed, registry read TOCTOU, no expected-payload argument, duplicate key material can satisfy thresholds. |
| `evidence/attestation_signature.clj` | Attestation signatures | Reviewed | 75% | Better key-state handling; malformed/retired/revoked cases under-tested. |
| `evidence/chain.clj` signature paths | Registry/cursor verification | Reviewed | **35%** | Verification key path is derived from the artifact-controlled signer field. |
| `benchmark/signing.clj`, `scripts/sign_manifest.clj`, `scripts/verify_signature.clj` | Operator signing | Reviewed | **50%** | Unencrypted-key assumptions, development defaults, limited direct tests. |
| `forensic/signing.clj` | Forensic signing | Reviewed | **30%** | Missing key returns success-shaped nil signature; non-canonical nested signing input. |
| `benchmark/evidence_attestation.clj` | Evidence attestation loader | Reviewed | **60%** | Public loader uses `clojure.core/read-string` before integrity verification. |
| `benchmark/sharing.clj` verification path | Shared attestation verification | Reviewed | **35%** | Legacy verifier trusts attestation-selected public-key path and is the CLI-exposed path. |
| `signed_external_decision.clj` | External decisions | Reviewed | 85% | Comparatively coherent signature surface. |
| `run/release_attestation.clj` | Release authorization | Reviewed | 75% | Unique key IDs are enforced, but duplicate public keys are not. |

### 3.3 Evidence, admission, authority, and accountability

| Area | Size / surface | Investigation | Confidence | Main reason |
|---|---|---|---:|---|
| `evidence/attestor_accountability.clj` | Slashing/suspension | Reviewed | **5%** | Multiple required checks are constant-pass; unknown violation type can lead to slashing; finalization does not verify decision integrity. |
| `evidence_package/conformance/admission.clj` | Package admission | Reviewed | **15%** | Integrity means presence; unbound claims default to claimable. |
| `evidence/attestation_quorum.clj` | Quorum eligibility | Reviewed | **25%** | Signature check always returns eligible, including unsigned attestations. |
| `evidence/attestation.clj`, `attestation_bundle.clj`, `attestation_policy.clj` | Attestation verification | Reviewed | **30%** | No mandatory external bundle-root pin; resolver errors and missing checks can collapse to pass/warning. |
| `resubmission/acceptance_evaluation.clj`, `acceptance_authority_basis.clj`, `issuance.clj`, `verify.clj` | Resubmission trust boundary | Reviewed | **30%** | Registry bodies not bound to roots, publisher proof optional, self-rooted evaluations accepted by issuance. |
| `evidence/finalization.clj`, `reachability.clj`, `timestamping.clj` | Finalization/reachability | Reviewed | **45%** | Deep-DAG stack overflow, unbounded reads, replay and registry-check gaps. |
| `evidence/node.clj`, `chain.clj`, `registry_validation.clj`, `summary.clj` | Evidence registry/storage | Reviewed | **50%** | Skipped/unreadable registries can disappear in strict flows; signer key trust and error-swallowing issues. |
| `resubmission/admission*.clj`, receipt worker/store | Admission and receipts | Reviewed | **55%** | Authorization evidence not required by workflow; historical capacity cliff; unbounded coordination state. |
| `resubmission/link.clj`, `receipt.clj`, `disposition.clj`, `publisher_statement.clj` | Resubmission primitives | Reviewed | 75% | Comparatively constrained primitives. |
| `validation/**`, `verification/**` | Validation/gate/root checks | Reviewed | **65%** | Several strong checks, but status-less checks default to passed and malformed checks can be lost. |
| `assurance/held_*.clj`, `canonical_force_authorisation.clj`, `force_authorisation.clj` | Exceptional/held authority | Reviewed | **35%** | Caller-supplied self-rooted resolution treated as authoritative selection; required evidence checked only for presence. |
| `assurance/three_member_authority.clj`, `governed_authority_consumer.clj`, `witness_verifier.clj` | Authority helpers | Sampled | 60% | Some checks are structural; actual integration strength needs follow-up. |
| `allocation/native_evidence.clj`, `certificate.clj` | Proof/evidence classification | Reviewed | **35%** | Missing reference/evidence fields skip checks and can reach exact-match classification. |
| `allocation/activation.clj` | Activation receipts | Reviewed | **35%** | Receipt validity checks status/self-root, not the underlying proof. |
| `allocation/certified_cancellation.clj` | Certified cancellation | Reviewed | **35%** | Binding comparison starts from certificate-supplied fields; target independence is not established. |
| `allocation/roots.clj`, `proof_admission.clj`, `proof_artifact_verify.clj` | Allocation roots/proofs | Reviewed | 55% | Merkle leaf ambiguity and malformed-proof throw paths. |
| Other `allocation/**` | Selection/context/reconciliation | Sampled | 60% | Large surface; only high-risk paths reviewed. |
| `cancellation/**` | Cancellation statements | Reviewed | **30%** | Rootless statements can pass structural checks; production admission path is absent. |

### 3.4 Host, filesystem, network, database, and processes

| Area | Size / surface | Investigation | Confidence | Main reason |
|---|---|---|---:|---|
| `custody/daemon.clj` | UDS signing daemon | Reviewed | **20%** | Arbitrary-subject signing oracle, malformed-EDN exit, unbounded/blocking reads, stale disabled keys, weak socket/key permissions. |
| `custody/daemon_core.clj` | Pure custody decision logic | Reviewed | 95% | Small, closed, comparatively strong pure logic. |
| `custody/daemon_state.clj` | Custody state mirror | Reviewed | **50%** | Non-atomic successor write and non-atomic registry read-modify-write. |
| `custody/contract.clj`, `client.clj` | Custody wire contract | Reviewed | **50%** | K4 does not enforce the closed K3 shape; receipt checks and client reads are shallow/unbounded. |
| `monitoring/dashboard.clj` | HTTP/socket dashboard | Reviewed | **20%** | Unbounded thread-per-connection on shared pool; no timeouts/connection limits. |
| `server/session.clj` | Session state | Reviewed | **40%** | No identity, ownership, TTL, or capacity bound. |
| `publish/**`, `publish_client.clj` | Publication promotion | Reviewed | **55%** | Manifest paths can be absolute or contain `..`; promotion trusts caller-supplied request. |
| `db/**` | XTDB/Postgres access | Reviewed | **55%** | Latent SQL interpolation, TLS not enforced, pool misuse in publication command. |
| `tooling/dev/**` | Demo/provisioning tooling | Reviewed | 45% | Demo credentials, plaintext HTTP, no timeouts, broad exception swallowing. |
| `commands/**` | CLI command implementations | Sampled | 65% | Broad surface; predictable temp paths, env inheritance, partition-trace defects. |
| `io/**` | File/CAS/atomic helpers | Reviewed | 75% | Good design, but unbounded reads and some symlink-unaware paths. |
| `cli/dispatch.clj` | CLI dispatch | Reviewed | 80% | Safe argv-based dispatch; handler failures can be swallowed. |
| `network/**` | Checkpoint/witness networking | Reviewed | 80% | Strong semantic checks; unbounded lock-store reads and same-JVM lock edge case. |
| `config/**`, `settings/**` | Typed configuration | Reviewed | 85% | Constrained and mostly fail-closed; limited adversarial tests. |
| `deployment/**` | Source identity/confinement | Reviewed | 90% | Strong realpath/symlink/digest checks and targeted tests. |

### 3.5 State, execution, allocation, and economics

| Area | Size / surface | Investigation | Confidence | Main reason |
|---|---|---|---:|---|
| `yield/**` | ~14k LOC | Reviewed | **60%** | Overflow clamp defect, double settlement paths, schedule failures default to full liquidity. |
| `yield_runtime_src/**` | Duplicate of `yield/` | Reviewed | **60%** | Byte-identical today; duplicate-tree drift risk and no parity guard. |
| `economics/**` | ~11k LOC | Reviewed | **65%** | Slash-distribution comparison truncates; independent verifier misses row-level `unmet`; commitment projection collisions. |
| `pro_rata/**` | ~8k LOC | Reviewed | 80% | Strong invariant/test surface; malformed inputs can throw and some O(n²)/precision exposure remains. |
| `pro-rata/portable-contract/**` | Portable contract/vectors | Reviewed | 88% | Small, vector-backed surface. |
| `execution/**`, `execution/parallel.clj` | Parallel execution | Reviewed | **65%** | Untimed `Future.get` means quiescence does not bound hung work. |
| `resubmission/**` | ~6.5k LOC | Reviewed | **60%** | Strong concepts, but acceptance/issuance fail-open and lifetime capacity/state growth. |
| `scenario/**` | ~6.2k LOC | Reviewed | **70%** | Unregistered invariants can pass; nondeterministic provenance must stay outside commitments. |
| `stochastic/**` | Simulation/kernel bridge | Sampled | 74% | Parameter edge cases and double use in generated slash amounts. |
| `transaction/**`, `ordering/**`, `state.clj` | Transition primitives | Reviewed | 88% | Small, comparatively strong deterministic surfaces. |
| `sew/**` | Protocol bridge | Sampled | 76% | Needs deeper malformed-input review. |
| `sim/**` | Simulation runtime | Not started | — | Not covered by the state/economic review. |

### 3.6 Chain identity, genesis, and transition authority

| Area | Size / surface | Investigation | Confidence | Main reason |
|---|---|---|---:|---|
| `genesis.clj` | ~1.3k LOC | Reviewed | **65%** | Nil target roots pass; transition verifier-registry root not bound to new configuration. |
| `canonical_transition.clj` | Commit/replay receipts | Reviewed | **50%** | Receipt outcome/fence not fully compared; durable replay skips verification. |
| `configuration_head.clj` | Head activation | Reviewed | **45%** | No chain/protocol binding; activation authorization is entirely caller-asserted and currently unwired. |
| `authority_state.clj` | Authority state transitions | Reviewed | **60%** | Chain-instance scope not enforced by library verifier; set-target envelopes cannot validate. |
| `definitions/**` | Definition registries | Reviewed | **55%** | `definitions-hash` uses 32-bit non-canonical `hash`; configured load failures can silently fall through. |

### 3.7 Research, benchmark, distributed execution, and daemons

| Area | Size / surface | Investigation | Confidence | Main reason |
|---|---|---|---:|---|
| `research/*_cli.clj`, signing/attestation flows | Researcher signing | Reviewed | **25%** | Raw, unvalidated roots are signed; cross-protocol replay is possible. |
| `research/runner_transport/**` | Runner HTTP transport | Reviewed | **30%** | Cleartext/arbitrary bind, body-only replayable HMAC, pre-auth full-body reads, weak cancellation checks. |
| `research/execution_control.clj`, runner execution | Work execution | Reviewed | **35%** | Cancellation lacks authority/scope/epoch; concurrent duplicate delivery can execute twice. |
| `benchmark/runner.clj` | Distributed run driver | Reviewed | **30%** | Fixed 10-minute lease without renewal, no failure cleanup, hung tasks cannot be quiesced. |
| `benchmark/report_daemon.clj` | Report polling daemon | Reviewed | **50%** | Lost update on same-ID replacement; unbounded historical scan; weak supervision. |
| `benchmark/verify.clj` | Benchmark package verification | Reviewed | **45%** | Missing fields trigger legacy fail-open path; stripping one key bypasses content checks. |
| `research/ratification.clj`, `researcher_force_authorisation.clj` | Ratification/force policy | Reviewed | **50%** | Prior ratification not anchored; policy hash and keyword-keyed policy checks missing. |
| `benchmark/governed_authority_*.clj` (K3) | Governed signing authority | Sampled | 70% | Better fixed-digest design; direct callers default to stale-state acceptance. |
| `benchmark/evidence_attestation.clj`, `integrity.clj`, `verify.clj` ingestion | External evidence | Reviewed | **45%** | Reader-eval loader and legacy/shape-triggered fail-open paths. |
| `benchmark/distributed/local_coordinator.clj` | Local coordination | Reviewed | **55%** | Side effects inside `swap!` can return stale claim/refusal results. |
| `benchmark/distributed/coordination.clj`, `postgres_coordinator.clj` | Durable coordination | Reviewed | 78% | Reasonable CAS/lease design; retry jitter and natural lease-expiry recovery gaps. |
| `benchmark/distributed/execution_checkpoint.clj` | Checkpoint lineage | Reviewed | 70% | Strong checks but O(n²) reload/validation behaviour. |
| `resubmission/receipt_daemon.clj`, `receipt_worker.clj` | Receipt processing | Reviewed | 75% | Unbounded pending snapshot; daemon supervision gaps. |
| `sensitivity/sentinel.clj` | Pure sentinel checks | Reviewed | 95% | Small pure surface. |
| `sensitivity/sentinel_client.clj` | Sentinel subprocess | Reviewed | **55%** | Timeout starts after stdin write; worker/process reaping gaps. |
| `forensic/**` | Evidence packs/signing | Reviewed | **50%** | Copy/hash race, non-atomic outputs, missing signing keys yield success-shaped results. |

### 3.8 Areas not yet assessed

These areas must receive an initial review before the codebase can honestly be described as covered. `—` means **unknown**, not safe.

| Area | Approx. size | Investigation | Confidence | Initial focus when reviewed |
|---|---:|---|---:|---|
| `benchmark/**` non-distributed long tail | Part of ~35k LOC | Sampled only | — | Registry, claims, reproducibility, sharing, public-result admission. |
| `research/**` long tail | Part of ~26k LOC | Sampled only | — | Challenge/payout lifecycle, policy approval, HTTP clients, persistence. |
| `contract_model/**` | ~4.7k LOC | Not started | — | Replay/profile adapter trust and canonical model binding. |
| `composition/**` | ~4.3k LOC | Not started | — | Composition trust boundaries and malformed component handling. |
| `conformance/**` (non-crypto) | ~2.5k LOC | Not started | — | Cross-implementation mismatch handling. |
| `community/**` | ~1.8k LOC | Not started | — | Mailbox/attestation/graph trust. |
| `privacy/**` | ~1.2k LOC | Not started | — | Storage query access control and policy enforcement. |
| `extensions/**`, `protocols/**` | ~4.2k LOC | Not started | — | Extension loading and protocol adapter confinement. |
| `manifest/**`, `run/**`, `registry/**` | ~6.2k LOC | Not started | — | Publication, package index, registry roots. |
| `sim/**`, `risk/**`, `claims/**` | ~8.6k LOC | Not started | — | Simulation/claims input validation and invariant fail-open paths. |
| `notebook_support/**`, notebooks, examples | ~7.2k+ LOC | Not started | — | Whether demo/notebook code is imported into production trust decisions. |
| `framework/packages/**`, Rust code, protocols_src | Multiple packages | Not started | — | Cross-language vectors, dependency pins, unsafe code, package boundaries. |

---

## 4. Priority finding backlog

Severity reflects production impact, not ease of fix. “Confirmed” means the exact path was re-read in the main review; “Reported” means it came from a parallel static reviewer and should be re-confirmed before changing code.

### P0 — Blockers and trust-boundary failures

| ID | Severity | Area | Finding | Evidence |
|---|---|---|---|---|
| P0-01 | Blocker | Build | `deps.edn:49-59` contains `<<<<<<<`, `%%%%%%%`, `>>>>>>>` conflict markers. Classpath resolution fails; no JVM test baseline can be established. | **Confirmed** |
| P0-02 | Critical | Accountability | `attestor_accountability.clj:273-281,352-363,421-476`: several checks always pass; empty check set makes `all-passed?` true; unknown violation type defaults slashable and can suspend/slash. `finalize-accountability-decision` applies actions without verifying decision hash/status. | **Confirmed** |
| P0-03 | Critical | Resubmission | `acceptance_evaluation.clj:233-264,329-347,438-452`: resolved registry bodies need only be maps, not match their committed roots; publisher envelope/statement can be absent and still pass. | **Confirmed** for registry/publisher paths |
| P0-04 | Critical | Resubmission | `issuance.clj:184-188,242-289`: issuance checks only evaluation self-root, not accepted outcome, rebuilt evaluation, configuration, or authority binding. | Reported |
| P0-05 | Critical | Evidence package | `evidence_package/conformance/admission.clj:121-130,203-217`: integrity/authenticity are presence checks; missing `:claimable?` defaults true and rootless claims can be admitted. | Reported |
| P0-06 | Critical | Quorum | `attestation_quorum.clj:62-69,81-96`: `check-signature` always returns eligible; missing signing-key ID is also eligible. Unsigned attestations can count toward confirmed quorum. | **Confirmed** |
| P0-07 | Critical | Signing trust | `evidence/chain.clj:1140-1144,1180-1185`: verification key is derived from artifact-controlled `:signer`/`:cursor/signer`, so the signer chooses the trusted key. | **Confirmed** |
| P0-08 | Critical | Signing CLI | `benchmark/sharing.clj:214-230`, `benchmark/cli.clj:597-598`: CLI exposes legacy verifier using attestation-selected `:public-key-path`; self-signed attestation can verify successfully. | Reported |
| P0-09 | Critical | Signing oracle | `research/researcher_challenges_cli.clj:374-375`, `network/researcher_challenges.clj:167-176`, `benchmark/sharing.clj:191-205`: arbitrary action/evidence roots are signed without validating/recomputing them; payload conventions overlap payout/reviewer authorizations. | Reported |
| P0-10 | Critical | Custody | `custody/daemon.clj:59-104,177-196`: same-UID caller can obtain signatures for arbitrary `:subject/root`; no peer authentication or binding to an authorized decision. | **Confirmed** for request handling shape |
| P0-11 | Critical | Custody | `custody/daemon.clj:164-170,187-218`: malformed EDN escapes `serve!`; daemon loop exits. Reads have no timeout or size cap, allowing indefinite stall/memory growth. | **Confirmed** |
| P0-12 | High | Custody | `custody/daemon.clj:90-108`: `mark-disabled!` updates disk but running keyring is immutable; disabled keys remain usable until restart. Private keys are written with ambient permissions and unvalidated handle paths. | Reported |
| P0-13 | Critical | Allocation | `allocation/native_evidence.clj:84-114`: nil reference/evidence fields skip checks; omitted result root skips comparison, allowing incomplete evidence to be classified exact. `certificate.clj:107-129` can then mark proof valid. | **Confirmed** for nil-skip logic |
| P0-14 | Critical | Allocation | `allocation/activation.clj:81-118`: `valid-activated-receipt?` checks self-root/status only; it never verifies the kernel proof, so a fabricated passing proof yields a valid receipt. | **Confirmed** |
| P0-15 | Critical | Assurance | `assurance/held_admission.clj:207-241,278-313`: caller-supplied, merely self-rooted resolution is treated as authoritative selection; no configuration-head or committed selection check. | Reported |
| P0-16 | Critical | Allocation/cancellation | `allocation/certified_cancellation.clj:386-391,470-474`: expected binding is derived from the certificate's own copied binding, so target ID is not independently checked. | Reported |
| P0-17 | High | Benchmark verify | `benchmark/verify.clj:212-220`: a content registry missing any “complete” key is accepted as legacy; stripping one key bypasses content-root and artifact checks. | **Confirmed** |
| P0-18 | High | Research transport | `runner_transport/http.clj:19,32-47`, `handlers.clj`: body-only static HMAC with no nonce/timestamp/path; full body is read before auth; arbitrary bind without TLS/loopback enforcement; replayable requests. | **Confirmed** for HMAC/read order |
| P0-19 | High | Cancellation ingress | `runner_transport/handlers.clj:298-365`, `execution_control.clj:66-86`: HMAC-valid cancellation lacks signature, coordinator/assignment binding, scope and epoch; stale replay can replace newer state. | Reported |
| P0-20 | High | Baseline/test harness | **Partly resolved.** The evidence lane no longer requires the external runner registry: stale requires were removed and a test-only fixture (`resolver-sim.evidence.execution-modes-fixture`) registers the runner-contributed execution modes with core entry points. `bb test:quick` and `bb test:evidence` pass. Remaining: `bb test:unit`, `bb test:invariants`, `bb test:strategic-contract` load the external Sew runtime, which expects symbols removed from core (P1-31) and `resolver-sim.protocols.sew.accounting`; these need pin alignment. | **Confirmed**; partly fixed |

### P1 — Correctness, determinism, and availability defects

| ID | Severity | Area | Finding | Evidence |
|---|---|---|---|---|
| P1-01 | High | Yield arithmetic | `yield/exact_math.clj:129-137`: `quot` returns `clojure.lang.BigInt`, so `instance? java.math.BigInteger` is false and the clamp is skipped; values above `Long/MAX_VALUE` throw instead of clamping. | **Confirmed by isolated probe** |
| P1-02 | High | Yield accounting | `yield/accounting.clj:66,101-102,149-171`, `partial_fill.clj:956-980`, `liquid_lending.clj:564-568,2221-2222`: double conversion before floor can lose one base unit above 2^53 and diverge from exact/EVM arithmetic. | Confirmed by reviewer probe |
| P1-03 | High | Yield schedules | `yield/market_state.clj:41-46,55-61`: any schedule-lookup exception substitutes default APY, liquidity ratio `1.0`, or state `:normal`; malformed schedules fail toward full liquidity. | **Confirmed** |
| P1-04 | High | Slash distribution | `economics/slash_distribution.clj:1469-1482`: `(map vector stored indep)` truncates to the shorter sequence; an extra stored award can survive full recomputation if final allocations remain consistent. | **Confirmed** |
| P1-05 | High | Parallel execution | `execution/parallel.clj:32-40`, `pro_rata/engine.clj:96-104`: untimed `Future.get`; quiescence timeout starts only after gets return, so a hung worker is unbounded. | **Confirmed** |
| P1-06 | High | Benchmark runner | `benchmark/runner.clj:1185-1192,1230-1246`: every chunk gets a fixed 10-minute lease, never renewed; long runs fail and crashed workers block immediate resume. Failure paths leave claims leased. | Reported |
| P1-07 | High | Admission capacity | `resubmission/admission.clj:107-129,191-200,248-249`: all historical reservations count toward capacity and tombstones/indexes are retained; partition permanently rejects after 10,000 reservations. | Reported |
| P1-08 | High | Canonical commitment | `hash/canonical.clj:1297-1299`: keyword keys are stringified and merged without collision detection; `:a` and `"a"` can silently collapse with order-dependent survivor. | Reported |
| P1-09 | High | Canonical codec | `prf.canonical.codec` (dependency): keyword namespace/name encoding is non-injective for split-slash keywords; two distinct maps can have identical canonical bytes. Reproduced by reviewer. | Reported |
| P1-10 | High | Publication | `publish/manifest.clj:64-77`, `publish_client.clj:269-273,311-334`: manifest paths are not required to be relative/confined; `Path.resolve` allows absolute and `..` escape during promotion. | **Confirmed** |
| P1-11 | High | Research transport | `runner_transport/handlers.clj:208-220`, `execution.clj:181-230`: status check and execution are not claimed atomically; concurrent duplicate delivery can execute Anvil/accounting/proof work twice. | Reported |
| P1-12 | High | Ratification | `research/ratification.clj:487-500`: successor does not anchor supplied prior ratification root; self-consistent prior with omitted challenges can be substituted. | Reported |
| P1-13 | High | Force authorisation | `benchmark/researcher_force_authorisation.clj:816-852,991-993`: policy hash is not compared; keyword-keyed policies skip threshold checks; consumption/revocation default false. | Reported |
| P1-14 | Medium | Validation | `validation/suite_result.clj:46,83-86`: missing status defaults to `:passed`; unknown statuses can yield a passing suite. | **Confirmed** |
| P1-15 | Medium | Scenario expectations | `scenario/expectations.clj:113-124`: unregistered invariants are treated as satisfied and can pass with zero aggregate violations; existing test codifies this. | Reported |
| P1-16 | Medium | Attestation loading | `benchmark/evidence_attestation.clj:61`: unqualified `read-string` is `clojure.core/read-string`; reader-eval forms execute before integrity verification. | **Confirmed** |
| P1-17 | Medium | Conformance crypto | `conformance/crypto.clj:106-119,182-232`: prospective revocation bypasses validity windows; missing/unknown status becomes active; signed preimage does not bind subject/domain/trust root. | Reported |
| P1-18 | Medium | Finalization | `finalization_signing.clj:63-70,116-123,247-264`: registry hash-then-reread TOCTOU; any valid payload from an authorized key counts; duplicate key IDs/key material weaken thresholds. | Reported |
| P1-19 | Medium | DB | `db/store.clj:163-165,182-184`: direct SQL interpolation of limit and protocol ID. `db/xtdb.clj:29`, `db/pool.clj:67-73`: TLS is optional/default-disabled. `commands/publication.clj:93-111`: pool construction/close is miswired. | Reported |
| P1-20 | Medium | Custody state | `custody/daemon_state.clj:161-189`: successor operation is read/verify/write without atomic compare-and-swap; concurrent callers can both succeed and last writer wins. | Reported |
| P1-21 | Medium | Report daemon | `benchmark/report_daemon.clj:59-64,99-102,506-512`: replacement interaction can be dropped; historical `:interactions` map is never pruned. | Reported |
| P1-22 | Medium | Sentinel | `sensitivity/sentinel_client.clj:84-123`: timeout starts after stdin write, so blocked child can hang caller; drain futures/processes are not reliably reaped. | Reported |
| P1-23 | Medium | Evidence depth/size | `evidence/reachability.clj:133-143`, multiple `slurp` readers: non-tail recursive DAG walk can stack overflow; manifests/evidence files/DB state lack byte/depth/count limits. | Reported |
| P1-24 | Medium | Economics verification | `economics/verification.clj:234-253`: independent verifier does not compare per-row `:unmet` or detect duplicate rows collapsed by `into {}`. | Reported |
| P1-25 | Medium | Commitment projection | `yield/commitment_projection.clj:143-146`: recursive key projection rebuilds with `into {}` without collision detection; distinct keys can collapse. | Reported |
| P1-26 | Medium | K3 currentness | `benchmark/governed_authority_signing_request.clj:188`, `governed_authority_state.clj:511-542`: `state-current?` defaults to always true; direct callers can accept stale authority state. | Reported |
| P1-27 | Medium | Integrity check baselines | **Root causes narrowed.** `check:load` (PRF roots) fails for 4 namespaces that require `resolver-sim.io.scenario-runner`, which has no source in this tree (P1-30). `check:defs` reports 60 entries: 26 are defined in code under other files/namespaces (inventory stale), and 34 are absent from files that still exist (P1-31). Not re-baselined: regenerating the golden would hide real removals. The default roots also include `protocols_src`, which needs `:sew-host`. | **Confirmed** |
| P1-28 | Medium | Validation environment | `/home` is 100% full with about 26 MB free and falling, from activity outside this workspace. Workspace-generated output is about 4 MB. `bb validate` passed on 2026-12-16 after clearing regenerable caches. | **Confirmed** |
| P1-29 | Medium | Research epoch test | `coalitions-epochs-test` `replayed-coalition-payoff-is-bound-to-its-starting-checkpoint` fails (nil payoff, coalition status, workflow root). The failing deftest never calls `epochs/` (checked), so my `epochs.clj` conflict choice is not the cause. The finalization commit changed many files, so the pre-conflict baseline could not be isolated cleanly. Needs triage in replay/coalition code. | **Not reproduced (2026-12-19)**: `resolver-sim.research.coalitions-epochs-test` passes in agent-c and agent-a current working copies (6 tests, 53 assertions, 0 failures/errors). The earlier failure report may have come from an earlier conflict-resolution state; the root cause is unknown. Close only if the owner agrees; otherwise keep open as a regression watch. |
| P1-30 | High | Missing core component (extraction decision) | `resolver-sim.io.scenario-runner` was extracted to `prf-sew-runner` (`extensions/sew-runner/src`); it is absent from core trunk, the `:sew-host` core pin `72c4048`, and `main`. Workspace `agent-a` (change `pzyzkwrz`) has restored it as a working copy, not in core trunk. Owner of that restore reports: a core copy reaches into Sew via `requiring-resolve` and into evidence and forensic namespaces, so restoring it to core is not the fix. Decision needed: move the about 10 orphaned core call sites (`commands/scenario_orchestration`, `commands/invariants`, `commands/suite_list`, `validation/scenario_registry`, `minimal_runner`, `run/criteria`, `scripts/test.sh`, and others) to the extension, or remove them from core. No call sites changed yet. **Confirmed** (absence and history); owner decision pending. | **Confirmed**; decision owner: extraction owner, not this review
| P1-35 | Medium | Blocked by P1-30 (reported, unverified here) | Reported by agent-a: `research_withdrawal_test` shows 73 failures and 9 errors, versus a baseline of 59 failures and 9 errors. The 14-assertion gap is not yet explained (tracked as R04). Also: the `ordinary-scenario-command-*` tests exercise the command surface and stay failing; classified as blocked by the P1-30 extraction decision, not as reference defects. Not re-run in this review. | **Re-run 2026-12-19, not reproduced as stated**: `resolver-sim.protocols.research-withdrawal-test` in agent-c's working copy gives 13 tests, 101 passes, 59 failures, 9 errors (matches the 59/9 baseline). The same namespace in agent-a's working copy gives 15 tests, 152 passes, 22 failures, 9 errors. The two trees have different test files, so the 73-failure figure cannot be compared like-for-like and the 14-assertion gap is not explained by this run. Failing deftests: `registered-strict-suite-qualifies-…` and `ordinary-scenario-command-…`. The `ordinary-scenario-command-…` ones are the P1-30-blocked group; the `registered-strict-suite-…` ones are not yet attributed to P1-30. |
| P1-31 | High | Force-authorisation API removal (decision) | The finalization commit removed force-authorisation semantics from `composition/semantic.clj` (12 defs missing, including `force-authorisation-actions`) and reduced `extensions/force_authorisation.clj` to governed-authority helpers (14 defs missing). The defs are not in the sibling `prf-extensions` repo either (grep). The external Sew protocol model still calls `semantic/force-authorisation-actions`. Also missing: 5 in `contract-model/replay/execution` (`yield-accounting-delta`, `emit-yield-execution-node!`, ...), `assurance/subject-decisions/canonical-key`, `assurance/held-admission/semantic-operation-classes`, `benchmark/distributed/chunk-result/fields`. Intent unknown; restore or migrate consumers deliberately. Not re-baselined. | **Confirmed** removal; intent unknown |
| P1-32 | Medium | Core/extension coupling | Core evidence nodes (`evidence/node.clj`) reject execution ids unless an external runner registers them (`:execution/replay`, `:execution/diff`, `:execution/simulation`, `:execution/batch`, `:evidence/commitment-root`). Core cannot validate its own evidence without the extension. A test-only fixture now provides them. Production coupling remains; moving these into core changes the execution registry hash and canonical commitments, so it needs a compatibility decision. | **Confirmed** |
| P1-33 | High (fixed) | Postgres gate masking | `postgres_admission_store_test` and `postgres_chain_store_test` called `System/exit 0` when PostgreSQL was unreachable, so `bb test:integration:postgres` reported success without running. Now exit 1 unless `PRF_ALLOW_POSTGRES_SKIP=1`. The connectivity probe is separated from the test run, so test-side exceptions are no longer reported as skips. Verified: no DB gives exit 1; opt-out gives exit 0. | **Fixed; verified** |
| P1-34 (fixed) | Medium | Stale test references | `resolver-sim.evidence.qol-test` never existed here but was listed in `bb.edn` (`test:evidence`), `scripts/parallel_test_runner.clj`, and `scripts/test.sh` (two blocks); removed. `attestation-known-gaps-test` was removed from `test:hardening` because the test file forbids CI-gate inclusion without security review. Evidence `node-test`/`commitment-root-test` no longer require the external runner namespace. | **Fixed; `bb test:evidence` exit 0** |

### P2 — Hardening and operability backlog

These should be addressed after P0/P1 and after all unknown areas have an initial assessment:

- Enforce `0600`/`0700` for private-key material; remove passphrase-removal guidance; validate key handles against path traversal (`custody/daemon.clj`, `benchmark/signing.clj`, `evidence/finalization_signing.clj`).
- Bind threshold policies to distinct public keys, not only key IDs (`finalization_signing.clj:247-258`, `run/release_attestation.clj:34-43,117-121`).
- Require explicit production signing keys rather than `test_key` defaults (`scripts/sign_manifest.clj:29`, `bb.edn:940`).
- Replace predictable sibling temp files and global lock dirs with safe temp/atomic primitives (`commands/run_benchmark.clj`, `run_lifecycle.clj`, `scenario_registry.clj`).
- Use realpath/NOFOLLOW-style containment for run/scenario/IO paths rather than lexical `normalize/startsWith`.
- Stop library handlers from calling `System/exit` (`commands/scenario_run_search.clj:37-55`); allowlist subprocess environment (`commands/forensic.clj:51-53`).
- Bound session count/lifetime and associate sessions with an authenticated principal if the server is exposed (`server/session.clj`).
- Bound daemon accept loops, frame sizes, and thread pools; add supervision and graceful shutdown (`custody`, `monitoring/dashboard.clj`, research transport).
- Add jitter to bounded transaction retries (`postgres_*_store.clj`).
- Remove or document non-canonical/provenance fields so wall time, UUIDs, thread names, and elapsed time can never enter consensus commitments (`scenario/runner.clj`, `economics/revenue_report.clj`, `execution/finalization_lane.clj`).
- Add parity/golden checks for `yield_runtime_src` versus `framework/src/resolver_sim/yield`, and independently pin allocation Merkle leaf semantics (`allocation/roots.clj`).
- Distinguish warning/error/skip/pass explicitly in bundle, registry, summary, and attestation checks; avoid truthiness of non-boolean statuses such as `:policy-not-found` and `:error`.
- Reject trailing EDN forms where an artifact is hashed/verified, as `validation/runtime_report.clj` already does.
- Pin CI actions and installers by digest/SHA, avoid job-wide PAT exposure, wire attestation/signing into release workflows, and add Solidity/example-contract test jobs.
- Repair or remove stale scripts/targets (`Makefile` missing `contracts/allocation` and `trace-provenance`, `sign-forensic-runner`, lab key encoding).

---

## 5. Recommended inspection and hardening order

### Wave 0 — Make validation possible and freeze the baseline

1. Resolve the `deps.edn` conflict in the owning workspace/change, then establish a clean test/build baseline.
2. Record which source roots are intended (`:paths/src`, `:paths/dev`, package roots); the conflict currently changes the answer.
3. Re-run the narrowest relevant suites plus `bb validate`; capture results in this file.
4. Before fixing any P0/P1 item, re-confirm the exact path and add a regression/adversarial test that currently fails.

**Exit criterion:** the repository can load its intended source roots and run tests from a clean checkout.

### Wave 1 — Fail-closed trust boundaries (all areas below 40%)

Order within this wave should follow exploitability and external exposure:

1. Accountability/slashing, quorum, evidence-package admission.
2. Resubmission acceptance/issuance and publisher authority.
3. Signer-selected verification keys and CLI signing/verification paths.
4. Custody request authorization, malformed-frame handling, key lifecycle and permissions.
5. Allocation activation/native evidence/certified cancellation and held-admission selection.
6. Research signing oracles, runner transport authentication/cancellation/replay.

**Exit criterion:** every externally supplied artifact is bound to a trusted root/key/current state, and malformed/unknown/missing evidence is rejected rather than treated as pass/skip.

### Wave 2 — Value correctness and bounded operation (40–69%)

1. Fix exact arithmetic and schedule fail-open behaviour; add differential exact-vs-EVM tests above 2^53 and beyond int64.
2. Fix slash-award comparison and independent verification.
3. Make leases renewable/recoverable and make parallel execution genuinely timeout-bounded.
4. Make admission capacity/state lifecycle bounded and idempotent-replay-safe.
5. Add path confinement, DB parameterization/TLS policy, daemon supervision and request limits.
6. Complete initial inspection of all “Not started” areas; any newly discovered area below 80% jumps the queue.

**Exit criterion:** all assessed areas are ≥80%, and no unknown major area remains.

### Wave 3 — Raise the floor to 80% everywhere

- Convert warning/skip/error fall-throughs into explicit decisions.
- Add adversarial, malformed-input, concurrency, scale, and failure-injection tests.
- Ensure strong library checks are actually wired into CLI/production paths; remove or quarantine legacy fail-open APIs.
- Add CI supply-chain and release-provenance controls.

### Wave 4 — Only then polish 80% → 100%

Examples: stronger provenance guarantees, constant-time/nonce hardening where relevant, broader fuzz/property tests, documentation polish, performance work, and reduction of duplicate source trees.

---

## 6. Validation performed and current limitations

### Performed

- Static review of the areas listed as Reviewed/Sampled in the map.
- Direct code re-reads for the findings marked **Confirmed**.
- Isolated probes:
  - `quot` on BigIntegers returns `clojure.lang.BigInt`, so the `BigInteger` clamp branch is unreachable.
  - Reviewer probe showed double-based settlement can differ from exact arithmetic by one base unit above 2^53.
- Phase 0 baseline execution (results below).

### Phase 0 baseline results (2026-12-16)

| Gate | Result | Notes |
|---|---|---|
| `clojure -Spath` | **Pass** | Classpath now resolves after conflict resolution. |
| `bb test:framework:parallel` (via `test:quick`) | **Pass** | 109 tests, 397 assertions, 0 failures/errors. |
| `bb test:contracts` | **Pass** | PRF-owned cross-layer contract checks passed. |
| `bb test:yield` | **Pass** | 175 tests, 944 assertions, 0 failures/errors. |
| `bb test:semantic-admission` | **Pass** | 63 tests, 124 assertions, 0 failures/errors. |
| `bb test:evidence-known-gaps` | **Pass** | 5 tests, 13 assertions; still non-gating by design. |
| `bb test:hardening` | **Pass** | 284 tests, 984 assertions; known-gap characterisation test removed from the lane. |
| `bb validate` | **Pass** | 52/64 notebooks passed; 12 Sew-dependent notebooks skipped; 69 SPEDS tests / 282 assertions passed. |
| `bb test:integration:postgres` | **Fail (no DB)** | Now fails closed unless `PRF_ALLOW_POSTGRES_SKIP=1` (P1-33); opt-out exits 0. PostgreSQL is not running here, so DB-backed tests have not executed. |
| `bb test:quick` | **Pass** | Framework 109/397, evidence 356/929, contracts pass. |
| `bb test:evidence` | **Pass** | 356 tests, 929 assertions after removing stale requires and adding the test-only execution-mode fixture. |
| `bb test:unit` | **Fail** | External Sew `resolver-sim.protocols.sew` cannot resolve `semantic/force-authorisation-actions`. |
| `bb test:invariants` | **Fail** | Same external Sew/runner registry mismatch. |
| `bb test:strategic-contract` | **Fail** | Missing `resolver-sim.protocols.sew.accounting` on the local classpath. |
| `bb check:load` | **Fail** | PRF roots: 4 failures, all from missing `resolver-sim.io.scenario-runner` (P1-30). Default roots also include `protocols_src` (needs `:sew-host`). |
| `bb check:defs` | **Fail** | 60 missing: 26 stale inventory entries, 34 absent from present files (P1-31). Not re-baselined. |
| `bb test:forensic-validate` | **Fail** | Stale task: `framework/test/forensic_python/test_validate.py` does not exist. |
| `resolver-sim.research.coalitions-epochs-test` (direct) | **Fail** | 6 failures in the coalition replay test; see P1-29. Not caused by the epoch conflict-resolution path. |

Hardening-relevant namespaces were also run directly, all passing their current
behaviour: accountability (22/82), quorum (18/38), package admission (15/43),
resubmission acceptance (30/100), native evidence (10/40), activation (7/17),
held admission (4/15), suite result (4/19), exact math (16/66), parallel
execution (17/39), slash distribution (90/330), runner transport (24/125),
sharing (15/40), and custody daemon (12/30). These tests encode current
behaviour, including some fail-open behaviour; they are a regression baseline,
not evidence that the hardening findings are fixed.

### Not performed

- No fixes for the P0/P1 hardening findings themselves were made.
- `bb test:unit` and `bb test:invariants` remain blocked by external Sew pins (P0-20). Foundry and Rust suites were not run. PostgreSQL-backed tests were not executed (no database).
- No dynamic exploit PoCs were run against a live service, database, chain, or daemon; findings describe code-path risk and should be reproduced safely before remediation.
- Parallel-reviewer findings not marked Confirmed should be re-checked before being treated as implementation tasks.

### Known test-coverage themes

- Fail-open behaviour is sometimes encoded as expected behaviour (unsigned quorum, unresolved publisher envelope, unregistered invariant pass).
- Missing adversarial tests: signer-selected keys, stripped registry fields, unknown violation types, extra stored awards, stale/replayed transport requests, malformed EDN to custody, oversized/deep artifacts.
- Missing boundary tests: >2^53 arithmetic, >int64 quantization, nil roots, cross-chain/protocol replay, duplicate key material, lease expiry, hung first task, admission at lifetime capacity.
- Missing wiring tests: CLI versus trusted library verifier, disabled key without restart, DB publication partition path, publish traversal, custody K3 closed shape.
- No automated parity check prevents `yield_runtime_src` drifting from `framework/src/resolver_sim/yield`.

---

## 7. Review log

| Date | Scope | Result |
|---|---|---|
| 2026-12-15 | Initial repository-wide static inspection | Map created; build blocker found; P0/P1 backlog recorded; no code changed. |
| 2026-12-16 | Remediation planning | Added `hardening-plan.md` with phased workstreams, regression-test requirements, validation gates, and ownership/parallelization guidance. No code changed. |
| 2026-12-16 | Phase 0 baseline | Classpath conflict resolved; PRF-only parallel runner; `bb test:hardening` lane added. Initially recorded as complete. |
| 2026-12-16 | Phase 0 review | Phase 0 was not complete against its own acceptance criteria. Corrected status; found known-gap test in the lane, silent Postgres skip, stale qol references, and missing core namespace. |
| 2026-12-16 | Phase 0 remediation | Removed known-gap test from lane; Postgres fails closed; removed stale references; made evidence tests use a test-only execution-mode fixture. `bb test:quick`, `bb test:evidence`, `bb validate` pass. `check:load`/`check:defs` await decisions P1-30/P1-31. |
| 2026-12-19 | Handover from prior agent-c; P1-29, P1-35 re-run | P1-29 not reproduced (coalitions-epochs 6 tests / 53 assertions pass in agent-c and agent-a working copies). P1-35 not reproduced as stated; 59/9 in agent-c matches baseline; 73 not reproducible. No code changed. |
| 2026-12-19 | P1-30 classification; P1-31 history; P1-35 strict-suite cause | See sections below. No code changed. |
| | Next review | Re-confirm P0 items, unblock tests, inspect “Not started” areas, update confidence with evidence. |

### 2026-12-19 findings (P1-30, P1-31, P1-35, disk)

**P1-30 classification of orphaned core references to `resolver-sim.io.scenario-runner` / `io.diff-runner`** (grep of `framework/src`, `framework/test`, `scripts`, `tooling`, `bb.edn`):

| Call site | Form | Class | Recommended destination |
|---|---|---|---|
| `validation/scenario_registry.clj` (l.15 static, l.36 requiring-resolve) | Static require | Sew-specific | Move to extension (validation reads Sew invariant scenarios). |
| `commands/suite_list.clj` (l.3) | Static require | Sew-specific | Move to extension command. |
| `commands/invariants.clj` (l.5) | Static require | Sew-specific | Move to extension command. |
| `commands/scenario_compare.clj` (l.7, 142-143) | Static require (`diff-runner`) | Sew-specific | Move to extension command. |
| `commands/scenario_orchestration.clj` (l.84) | requiring-resolve | Sew-specific | Move to extension. |
| `minimal_runner.clj` (l.62, 104) | requiring-resolve; docstring says the runner is loaded lazily | Sew-specific entry point | Move to extension; core keeps `--help`/`--self-test` only if they do not need Sew. Needs a closer read before moving. |
| `definitions/passive_registries.clj` (l.894) | Registers `:orchestrator/run-and-report-v1` with `:entry 'resolver-sim.io.scenario-runner/run-and-report` | Reverse dependency (core declares an entry only Sew provides) | Remove from core; register from the extension. Likely a strict-validation source. Not verified. |
| `definitions/passive_registries.clj` (l.850) | Runner label description text | Documentation only | Update text when the call sites move. |
| `run/criteria.clj` (l.9), `validation/scenario_registry.clj` (l.9) | Docstrings | Documentation only | Update text. |
| `evidence/node.clj` (l.24), `evidence/execution_modes_fixture.clj`, `commitment_root_test.clj`, `node_test.clj` | `:runner :scenario-runner` keyword | Application-independent label | Keep. |
| `pro_rata/dependency_boundary_test.clj` (l.51-52) | Forbidden-namespace list for the pro-rata core closure | Guard, not a call site | Keep; it already asserts this boundary. |
| `scripts/test.sh` (l.609, 668) | `clojure -e` requires | Sew-specific test glue | Move with the commands they exercise. |
| `scripts/evidence/run_scenario.py` (l.45-47) | Runtime requiring-resolve | Sew-specific | Move with the extension runner. |
| `tooling/dev/scenarios.clj` (l.6, 60) | Static require (dev tool) | Sew-specific | Move with extension tooling. |
| `scripts/portability-smoke-test.sh` (l.51) | Jar grep, expects Sew paths absent or present | Guard | Keep. |

Recommended decision for P1-30: move the Sew-specific call sites to the extension and delete the core orchestrator registration (passive_registries l.894). Do not restore the namespace to core, because it reaches into Sew through `requiring-resolve`. This is an owner decision, so the classification is recorded here and nothing has changed in core.

**P1-31 `force-authorisation-actions` (history and owner):**
- Previous implementation (origin lineage, `258f65e9`, framework tree): `framework/src/resolver_sim/composition/semantic.clj` defines `force-authorisation-state-keys`, `force-authorisation-actions`, `force-authorisation-state-regions`, and `custody-execution-capability`. These feed the composition's action-module, binding, and region logic (lines 90–151, 626). `framework/test/resolver_sim/composition/semantic_test.clj` (lines 571–601) tests them, and `docs/specs/evidence/SEMANTIC_COMPOSITION_V1.md` documents the semantic composition.
- Removal: local commit `46fb48ed` ("feat(sew-extraction): root semantic operations in generic PRF resolution"). It has no body explaining the intent. In the agent-c tree the definitions and their tests are gone. The only remaining references are `scripts/checks/ns-defs.edn`, and the external Sew model still calls `semantic/force-authorisation-actions` (`resolver_sim/protocols/sew.clj`, pin `ea1b9f8`).
- Design evidence for the owner: the Sew model's own comment says class membership "is owned by the semantic-composition API ... Sew keeps no protocol-owned copy of the action set". That makes the semantic-composition capability in core the intended owner, which argues the removal is not intended. The commit title argues the opposite. The two signals conflict.
- Escalated as a semantic decision: either restore the four definitions and their tests in core (owner: semantic composition), or move them to a named extension and update the Sew pin. Adding a shim in core to satisfy the Sew call would be the wrong fix, and I have not done it.

**P1-35 registered-strict-suite (independent of P1-30):**
- In agent-c's working copy, `registered-strict-suite-qualifies-positive-and-intended-negative-controls` fails on assertions that read `:replay-result :world :research/challenge` (lines 198–218). Each reads `nil` where a status or disposition is expected, for example `:workflow/status`, `:bond/settlement`, and `:accounting`. The `:pass?` assertions still hold.
- That means the replay returns a result without the challenge world. It is not a comparator or expected-value mismatch.
- Not attributed to the extraction. The cause is in the replay path that produces the world, and I have not traced it. agent-a's tree shows the same class of failure (22 failures across 15 tests).

**Disk (99% used, 3.9 GB free at start):**
- Largest tool caches outside the repo: `~/.local/share/opencode` 9.5 GB, `~/.local/share/pnpm` 6.6 GB, `~/.local/share/kilo` 3.5 GB, `~/.cargo/registry` 4.2 GB, `~/.cache/uv` 0.9 GB, `~/.cache/prf` 0.6 GB (coprocessor checkout), `~/.cache/prf-notebooks` 0.5 GB, `~/.npm` 0.5 GB, `~/.m2` 0.6 GB, `~/.sdkman` 2.0 GB.
- Workspace build outputs are small: largest `agent-a/target` 129 MB, `integration/target` 126 MB, `agent-c-2/target` 72 MB.
- Not deleted. The package and tool caches are regenerable but are other tools' stores, so clearing them is a user decision. Recommended first candidates: `~/.local/share/pnpm` and `~/.cargo/registry`, about 10.8 GB together. `~/.cache/prf` must be kept unless the coprocessor is re-prepared (`make setup-coprocessor`). Nothing in the workspace was removed.

**P1-31 resolution (2026-12-19), decision taken: the Sew model owns its force-authorisation action set.**
- Scope verified with fixed-string matching. The Sew model (every cached revision, `prf-sew-protocol-model` `9a2ea5a`, `a96109c`, `ea1b9f8`, `ec84dc9`, `fd696ba`) calls exactly three composition symbols that current PRF no longer defines: `force-authorisation-actions`, `force-authorisation-state-regions`, and `custody-execution-capability`. Six other `semantic/` symbols it uses are defined in current PRF. My earlier list of seven missing symbols was a grep bug (unescaped `?`), not a real gap.
- Older prf-core revisions (`72c4048`, `85983ba`, `4c4b9ac`, `4b628c8`) define all three. Current PRF removed them in `46fb48ed` with no rationale in the commit message.
- Why Sew owns them: the names are Sew action names and Sew world-state regions. Nothing else in PRF uses them.
- **Sew-side change** (not applied to the external repo): `prf-workspace/review/patches/p131-sew-owned-vocabulary.patch` adds `resolver-sim.protocols.sew.force-authorisation-vocabulary` with the three definitions, and repoints the three references in `resolver_sim/protocols/sew.clj`. Verified: loading `resolver-sim.protocols.sew` against current PRF fails on the unpatched pin with `No such var: semantic/force-authorisation-actions`, and loads with the patch.
- **PRF-side change:** `scripts/checks/ns-defs.edn` re-baselined for the three names only (composition.semantic and extensions.force-authorisation). `check:defs` missing count goes from 60 to 56.
- No shim was added to PRF. PRF's composition still lacks force-authorisation module machinery.
- **Escalated, not decided:** `check:defs` still lists 12 composition-layer names (`action-modules-for`, `binding-force-authorisation-policy`, `canonical-force-authorisation-policy-root`, `force-authorisation-action-module`, `force-authorisation-invariant-module`, `force-authorisation-state-keys`, `force-authorisation-state-module`, `invariant-modules-for`, `state-modules-for`, and others) and 15 extension-package names. These are generic composition machinery or the extraction-owner's package moves, not Sew-owned vocabulary.
- **Sew-side change applied locally (2026-12-19):** the patch was applied to a new local jj change `zvmkpkom` (commit `e4d6f2f5`) on top of the pinned Sew commit `ea1b9f87` (`vtpyvrmk`, bookmark `agent-d-3-cancellation-model-20261208`). It lives in an isolated jj workspace, `/home/user/Code/.workspaces/agent-c/sew-p131`, and was not pushed. The default Sew workspace (`/home/user/Code/sew-model-extensions`, origin `Sew-Protocol/prf-sew-model-extensions`) has someone else's uncommitted edits under `extensions/sew-financial-lifecycle/`, and they were left untouched. Verified: `git apply -p1` on `packages/sew-protocol-model` applies cleanly; `resolver-sim.protocols.sew.force-authorisation-vocabulary` and `resolver-sim.protocols.sew` load with `clojure -Sdeps '{:paths ["src" "resources"]}'` and print `:LOADED-OK`.
- **Still outward-facing, not done:** pushing the Sew change to `Sew-Protocol/prf-sew-model-extensions`, and bumping the Sew pin in PRF `deps.edn` to the new commit. Both need confirmation.

**P1-35 investigation (2026-12-19), cause partly isolated, not fixed.**
- Reproduced on the agent-c working copy: `research_withdrawal_test` gives 59 failures and 9 errors, matching the baseline. The 9 errors are `FileNotFoundException` for `/tmp/eas-08-normal-command-*/completion.json`, which is a separate fixture-path problem.
- Root of the EAS-08 `complete-withdrawal` failures: `research-ratification-confirm` (trace step 8) rejects the prior ratification with `:prior-status :contested-unresolved`, where the scenario expects `:ratified`. Every later challenge step (9–11) then rejects with `previous-stage nil`, and the composition step (12) rejects. The `:research/challenge` key is therefore nil in the final world, which explains the failures at test lines 92–151 and 198–218.
- Why the prior ratification is contested: in `research/ratification.clj` (`reconstruct-ratification`, the `status` cond), `challenges-block?` is true and `challenge-review` returns one blocking root for the prior target. Successor evaluation also carries forward blocking roots from the prior ratification's challenge records (`challenge-review`, `carried-roots`).
- Uncommitted agent-c WIP in `research_withdrawal.clj` (`:relationships-complete? true`) is **not** the cause: the committed tree fails at the same step.
- Commit `ec45377b` (`fix(research): close subject-decision layering and independence gaps`) changed the independence and `relationships-complete?` paths in `ratification.clj` and `challenge_reference.clj`. It is the nearest suspect, but a clean bisect was not possible: reverting only the three files to the parent `d4208f46` breaks on an unrelated eligibility-API mismatch, so the pre-`ec45377b` pass/fail is still unknown.
- Next step: determine whether the scenario's prior ratification is meant to be blocked by the challenge it precedes (the expected-ratified contract), and check `ratification_test` against `ec45377b`. That is a semantic decision on ratification-blocking rules, so it is escalated rather than changed here.
- Scratch overlays used for this work are in `/tmp/p135/` (not committed).

**P1-35 repair (2026-12-19), supersedes the "next step" above.**
- Causal ordering established: the scenario declares `challenge-after-ratification? true` (challenge at T2, after confirmation at T1). The withdrawal flow passes that as `:prior-ratified?`, but `challenge/execute-reference` never read it, so the challenge dissent and its challenge record were always inside the prior ratification's input. The defect was incorrect challenge applicability (a later challenge retrospectively blocked an earlier confirmation), not future evidence leaking into a different input. Scenario declaration was consistent with the intended semantics.
- Second defect: `execute-reference` had no `:stop-after` stage support, although the withdrawal flow calls it with `:stop-after :prior-ratified | :admitted | :adjudicated` and reads staged keys. The parent commits do not have it either. Added as projections of the same computation (`:stage-views`); no new lifecycle abstraction.
- Third defect: the superseded disposition was validated against the challenged target, not the successor it names; validation now uses the successor for valid challenges (`:challenge-target-mismatch` was the error).
- Changes: `src/resolver_sim/research/challenge_reference.clj` only, plus `:accounting-review/root` passthrough and EAS-08 README paragraph on causal applicability.
- Invariant added: `:invalid-challenge-non-blocking?` in the workflow invariants (an unsustained challenge does not leave the prior `:contested-unresolved`).
- Regression coverage: new `test/resolver_sim/research/challenge_causal_ordering_test.clj`, 7 tests, 31 assertions, all passing. Covers: (1) ratification without applicable blocking challenge; (2) blocking challenge preceding confirmation; (3) challenge following valid confirmation; (4) successor carries an applicable sustained challenge as dissent; (5) historical prior remains valid after supersession; plus the invalid-challenge invariant and staged views.
- Replay of EAS-08 run scenario: all 13 steps now pass (previously rejected at step 8).
- Withdrawal namespace (final run, after the accounting-review passthrough): 56 failures and 9 errors (baseline 59 and 9). 13 tests, 169 assertions.
- Affected suites vs committed `challenge_reference.clj` baseline (ratification-artifact, ratification, ratification-demo-contract, resolution-lifecycle, policy-approval, resolution-acceptance-context, coalitions-epochs): no test that passed in the baseline fails now. Withdrawal assertions newly reached after step 8 now fail where the flow previously stopped early (not regressions).
- **Not fixed, remaining:**
  - Nine `ordinary-scenario-command-*` errors are not a fixture-path bug. `commands/scenario` execute phase requires `resolver_sim.io.scenario-runner`, which exists only in the external Sew runner. This is the P1-30 extraction blocker. Fixing it here would need a shim, which is out of scope.
  - Withdrawal output-shape gaps: no `:responsibility/consent` on the workflow, relationship records empty, no `:ratification/organisation-approval-counts` on the successor, `:accounting` shape differs from the test's expected keys, and the replay stored-vs-reproduction equality (line 150) differs.
  - Strict-suite assertions (lines 198–285) reach the post-admission stages and fail on the same shape gaps.
  - **Escalated semantic decision:** `challenge-review` in `ratification.clj` still marks an inapplicable challenge (`:challenge-context-mismatch`, `:unadmitted`) as `:blocking? true`. Under the causal rule, an inapplicable challenge is not "effective", so it arguably should not block. Left unchanged; needs a decision on blocking rules for unadmitted challenges.
  - Ratification-level invariant: the new invariant lives in the challenge reference workflow only. A ratification-level check for inapplicable challenges would follow from the escalated decision above.
- Not pushed or integrated.

**Challenge applicability decision and repair (2026-12-19).** Decision: unadmitted, invalid and verifiably context-mismatched challenges must not block ratification. A challenge blocks only if it is admitted, applicable to the target and policy it names, unresolved, and authorised to block.
- `research/ratification.clj` `challenge-review` now classifies each challenge: `inapplicable` (claims a different policy or target; not blocking), `defective` (claims this context but its content violates the binding; not blocking), `undetermined` (missing record, missing target or policy root, competing dispositions, or a disposition that does not validate; **blocking, fail closed**), `resolved` (not unresolved; not blocking), `pending` (no disposition; blocking only with `:policy/pending-challenge-hold?`).
- `build-policy` takes the optional `:pending-challenge-hold?`. It is written to the policy only when a caller passes it, so existing policy roots are unchanged. The reference's `:block-ratification` policy sets it, which is the explicit authorisation.
- Interpretation to confirm: an invalid disposition (adjudicator not independent, signature invalid) is classed as `undetermined`, not as a defect of the challenge. It stays blocking, so the failure is fail closed.
- Tests. Positive: undetermined (missing record) blocks; pending blocks under an explicit hold; the carried-forward unresolved challenge still blocks its successor. Negative: pending without a hold does not block; inapplicable (other policy root) does not block; defective (tampered binding) does not block. `ratification_test` 20 tests, 111 assertions, 0 failures. Two existing tests were updated to state the explicit hold, or the `:undetermined` status where the record is absent. Their intent is unchanged.
- Documentation: `docs/research/RESEARCH_RATIFICATION_CONTRACT_V1.md` now states the classification and the hold rule.
- **P1-35 output-shape reconciliation, against canonical owners:**
  - `:accounting`: flat EAS-08 contract keys (`:challenger/opening`, `:challenger/after-post`, `:challenger/closing`, `:reserve/closing`, `:bond/held`). Nothing in `src` read the nested form. **Fixed.**
  - `:ratification/organisation-approval-counts`: owned by `ratification.clj`. The reference ignored the quota and principal-organisation inputs that the withdrawal passed. They are now wired into the policy. **Fixed.**
  - `:accounting-review/root`: passed through. **Fixed.**
  - `:responsibility/consent`: owner is `resolver-sim.assurance.subject-decisions` (reconstruct, then `interactions/accepted-responsibility?`). The reference has no verifier or signature operations. **Not fixed; needs the reference to receive the responsibility verifier.**
  - `:relationship-records :successor` (3 relationships, supersession chain, `valid-until 900`): owner is `interactions/build-relationship`. The scenario's independence specs feed the same relationship basis as independence verdicts, so wiring them changes independence outcomes. That is a semantic decision and the brief forbids weakening independence. **Not fixed; escalated.**
- **Replay stored-versus-reproduced inequality (line 150): root cause found and fixed.** First divergent field: `:challenge/disposition` → `:signed-at`. The signer stamped the wall clock. The disposition, then the challenge root, then the composition roots all diverged. The reference is documented as deterministic, so it now uses a fixed `reference-signed-at` at all three signing sites. The semantic results of the stored and reproduced replays are now equal.
- **EAS-08 run scenario:** all 13 steps pass.
- **Verification results**
  - `research_withdrawal_test` alone: 13 tests, 169 assertions, **53 failures, 9 errors**. Baseline 59 and 9.
  - Causal ordering suite: 7 tests, 31 assertions, 0 failures. Ratification suite: 20 tests, 111 assertions, 0 failures.
  - Affected suites (ratification artifact, ratification, demo contract, resolution lifecycle, policy approval, acceptance context, coalitions epochs, causal ordering, withdrawal) against the committed `challenge_reference.clj` baseline: **no failure outside the withdrawal namespace that is not already in the baseline**. Total 89 tests, 830 pass, 53 fail, 9 error.
- **Failure classification (withdrawal namespace)**
  - **P1-30 dependent (31 failures, 9 errors):** `ordinary-scenario-command-*`. `commands/scenario` execute phase requires `resolver_sim.io.scenario-runner`, which exists only in the external Sew runner. Not worked around. No shim.
  - **Independent reference-semantics gaps (5 + 26 = 31 failures):**
    - `complete-withdrawal`: responsibility consent (3), relationship records (2).
    - `registered-strict-suite` (runs in-tree through `scenario.runner/run-collection`, not the blocked runner): held or inconclusive adjudication path (`:held` status, `:inconclusive`, `:bond/held` 100, `:bond/settlement :held`), forfeit `:complete` status, consent acceptance, quota-deficient successor (`:organisation/b` required 1, approved 0, `:contested-unresolved`), negative-control rejection steps (`negative-consent`, `stale-interaction`, `unknown-independence`) and `expected-error-analysis`.
- **Remaining blockers and escalations**
  - P1-30: the nine scenario-command errors and their 31 dependent failures.
  - Responsibility consent verifier wiring into the reference.
  - Relationship specs: whether scenario independence specs should feed eligibility relationships. This changes independence outcomes. Escalated.
  - Held and forfeit adjudication paths and rejection-step semantics for the negative controls. These are reference behaviour gaps, not shape.
- Nothing pushed or integrated. Changes are in agent-c's working copy. Phase 0 is not declared qualified.

**P1-35 approved-decisions pass (2026-12-19): status by item. Not complete; blocked on decisions noted below.**
- **2. Invalid adjudication: done.** `challenge-review` now filters dispositions by canonical validation before classification. Invalid dispositions are rejected transitions: they neither resolve, reopen nor block. One valid disposition applies its own status. No valid disposition with dispositions present is `:undetermined`, blocking (fail closed). Two or more valid dispositions are `:undetermined`, blocking. Pending (no dispositions) blocks only with the hold. Tests in `ratification_test` (24 tests, 121 assertions, 0 failures): invalid after valid rejection does not reopen or block; invalid after valid upheld keeps the valid block; invalid-only is undetermined and blocking; competing valid dispositions are undetermined and blocking. The forged-disposition helper changes the status, so it is invalid under canonical validation.
- **5. Deterministic replay: done.** The reference timestamp is documented as simulated signing time in `challenge_reference.clj`, not an authentic historical event. Existing logical clocks were not used; no new clock architecture introduced.
- **1. Independence: not completed. The reference still injects a verdict. Escalated.**
  - `challenge_reference.clj` `independence-check` still hard-codes an admitted `:independent` assessment and `:relationships-complete? true`. This is the injection the approved decision forbids. It is still present because removing it changes every successful reference path, and that needs a decision first.
  - Canonical facts established: `interactions/independence-result` establishes `:independent` only from an admitted assessment over a complete relationship set. Relationship records alone yield `:independence-unknown` (`:no-established-conflict`). `build-relationship` rejects `:verified` without determination and evidence roots. The EAS-08 specs supply neither.
  - Canonical caveat (not changed): `independence-result` treats any contextual record that names a `supersedes-root` as superseding, regardless of its authority. A declared (non-authoritative) record therefore removes a verified conflict. Flagged for a semantic decision.
  - Decision needed: what evidence establishes independence for the EAS-08 path. (a) a well-formed application-admitted assessment with a named admitting authority, (b) determination-backed relationship evidence, or (c) an explicit allow-unknown policy. Option (c) weakens independence and is not recommended.
- **3. Responsibility consent: not completed. Escalated.**
  - The recorded history is authentic. Its decision artifact root recomputes (`f71d…`), and its Ed25519 signature verifies under the scenario reviewer public key. That key is the fixture key `framework/test/fixtures/signing-keys/test-researcher-signing-key` (verified: a signature from that key verifies against the policy's reviewer PEM), and the reviewer id is `principal/d`.
  - The policy root reproduces exactly (`1f77…`) from the scenario policy via `subject-decisions/policy`.
  - The responsibility root reproduces exactly (`f707…`) via `interactions/build-responsibility`.
  - The history's subject root (`b400…`) does not reproduce. Seven body shapes across six schemas were checked, none matching. A canonical responsibility subject-artifact constructor is therefore missing, or the fixture was produced by a constructor that no longer exists. The verifier report for responsibilities is also not defined in canonical code.
  - Consequence: the reference does not verify consent (`:responsibility-consent` is ignored), so it does not gate admission. Negative-consent variants therefore cannot be rejected for the intended reason.
  - Decision needed: approve (a) defining the responsibility subject artifact and verifier as a reusable reference integration, and (b) regenerating the positive fixture's acceptance with the fixture reviewer key over that canonical subject, then verifying it through `subject-decisions/reconstruct`. Without (b) the positive path fails at admission.
- **4. Independent reference gaps: classified, not resolved.**
  - Responsibility consent (5 withdrawal assertions, strict-suite line 198): missing canonical capability (subject artifact and verifier) plus scenario expectation. Decision 3 above.
  - Relationship records (`complete-withdrawal` lines 117, 120): missing integration. The scenario specs are not built through `interactions/build-relationship`, and verified specs lack determination and evidence roots, which is a scenario data gap.
  - Held and forfeit paths (strict lines 202–221): the reference has no held or forfeit adjudication semantics (`:held` status, `:inconclusive` adjudication, `:bond/held` 100). Not yet investigated against the bond kernel. Classified as incorrect or incomplete reference implementation pending that investigation.
  - Negative-control rejection steps (strict lines 227–285): missing integration with consent and independence (`negative-consent`, `unknown-independence`) plus a reference that does not produce the scripted rejections at stale-interaction. Depends on decisions 1 and 3.
  - Quota-deficient diagnostic (`ordinary-scenario-*`, lines 499–507): P1-30 dependent (below).
- **6. Sew separation: classified.** P1-30 dependent: 9 errors and 31 failures in the `ordinary-scenario-command-*` tests. Evidence: `:scenario-phase-failed` with `Could not locate resolver_sim/io/scenario_runner`, reproduced in this session. No shim. The 26 strict-suite failures do not depend on this: they run in-tree through `scenario.runner/run-collection`.
- **Verification (current working copy)**
  - `ratification_test`: 24 tests, 121 assertions, 0 failures.
  - Causal ordering: 7 tests, 31 assertions, 0 failures.
  - Withdrawal namespace: 13 tests, 169 assertions, 53 failures, 9 errors (unchanged this pass).
  - Affected suites against committed baseline: 93 tests, 840 pass, 53 fail, 9 error. No failure outside the withdrawal namespace that is not in the baseline.
- **Acceptance (approved criteria) status**
  - Sew-independent withdrawal tests all pass: **not met** (53 failures, all Sew-independent except the 9 P1-30 errors and their dependent failures, which are classified separately).
  - Causal ordering tests pass: met.
  - Stored and reproduced semantic results equal: met.
  - Invalid challenges cannot improperly block: met for ratification tests.
  - Invalid dispositions cannot resolve or invalidate valid resolutions: met for ratification tests. The withdrawal adjudicate path already rejects invalid transitions.
  - Independence and consent evaluated through canonical mechanisms: **not met** (decisions 1 and 3).
  - No regression or weakening of strict qualification: met for the changes in this pass. Expected results changed earlier are explained causally in this log.
- Nothing pushed or integrated. Phase 0 is not declared qualified.

**Phase 0 status:** remains open. P1-30 is owner-blocked. P1-31 has a decided ownership model; its Sew-side change exists as a local commit but is not pushed or pinned. Parallel work may continue, but phase 0 must not be declared qualified while `bb test:unit` and `bb test:invariants` remain blocked.

**P1-35 implementation pass (2026-12-19, continued). Status: not qualified; EAS-08 main path blocked by scenario evidence.**

Counts (repo root, `-M:test`):
- Withdrawal, causal ordering, ratification, interactions, responsibility consent and strategy replay namespaces: 67 tests, 425 assertions, 38 failures, 9 errors.
- Extended suite (`/tmp/p136/suites-ext.clj`, 153 tests): 1464 assertions, 38 failures, 9 errors. All 38 failures and 9 errors are in `research_withdrawal_test`; no other namespace fails. The previous extended run was 54 failures and 9 errors.
- Strict suite (`registered-strict-suite-qualifies-positive-and-intended-negative-controls`) passes in full.

Defects found and fixed in this pass (first causal defect for each):
1. **Staged views lost to the closure check.** `challenge_reference/execute-reference` ran the complete workflow even for `:stop-after`, so an unclosed lifecycle threw "did not close" before the requested stage was returned. Fixed: staged views pass `:stage-only?` and skip the closure throw; the complete run still fails closed.
2. **NPE on unsettled bonds.** `final-bond-state` was taken from `bond-settlement`, which is nil unless the lifecycle is valid, so `(+ nil …)` in `:accounting-reconciles?` threw. Fixed: an unsettled bond stays in its posted state (`(or bond-settlement bond-post)`). This affected any invalid challenge, including unknown-independence and stale-interaction.
3. **Declared successor vote plan dropped.** The scenario's `:research/successor-vote-plan` was read into the world and passed in, but the reference hard-coded organisation approvals for principal/a and principal/b. Fixed: a non-empty plan builds the successor contributions; without one the default is unchanged, so the main scenario's commitments are not affected.
4. **Wrong-consent control no longer exercised a wrong consent.** After regeneration, `withdrawal-wrong-consent` carried a consent that was canonically valid for its own target, so admission accepted it. Fixed: its `:responsibility-consent` block is now the main scenario's consent, which is bound to a different activity root, and admission refuses it with `:responsibility-root-not-reproduced`.
5. **Admission refusals were untyped.** The admit gate's failure now reports `:consent-status` and `:consent-reason`. Missing consent → `:consent-not-supplied`; reused consent → `:responsibility-root-not-reproduced`; truncated history → `:acceptance-not-established`.

Changed contract (for review): four scenario `:expected-errors` declarations changed from the generic `:research-transition-rejected` (an accidental exception path) to typed codes. `withdrawal-missing-consent`, `withdrawal-wrong-consent` and `withdrawal-truncated-consent-history` now expect `:research-challenge-admission-failed` at seq 7; `withdrawal-stale-interaction` expects `:research-challenge-adjudication-invalid` at seq 4. The stale control's cause is not separately isolated from the independence state; treat its classification as provisional.

Changed commitments (regenerated canonically, not hand-edited):
- Consent policy root: `sha256:1f77…` → `sha256:bb609f3df85a74bbb4696dfb2d5ed503810beaf77c06d68a5abd7689631218ff` (versioned verifier method; validation root `sha256:99d986ca0b86e48b72e5a630a9bdae2f3a88c6e1ccbb9925498d97075682bc5d`).
- Responsibility root `sha256:3663043057fb8e6ac422fa14c11f1a95facaa1c5f72f1a4b2303cb8f0df5a6a2`; subject root `sha256:1993e693dcbf14e02d1a7abd1d7cf2bf02c9051ba96ff5018bd6e6eb3aa3115b`; history one entry, checkpoint sequence 1, as-of 1050.
- EAS-08 main and variants: `:independence-evidence-universe` added (as-of 1000, principal refs a–d) where a declared universe is claimed. EAS-09 `honest-challenge` and `spam-challenge`: empty universe, as-of nil, so independence is declared rather than injected.

Results by item:
- **Independence:** canonical assessment built by `build-independence-assessment`, admitted and verified by `assessment-verified?`. Admission and tamper tests pass (interactions_test 11 tests, 48 assertions, 0 failures). The EAS-08 main path is blocked at sequence 10 (adjudicate, `:adjudication-valid? false`). The verified common-control and financial-interest records between `principal/d` and `principal/a` lack determination roots and the only correction is declared, so the conflict stands. This is a scenario-evidence decision (see Open decisions).
- **Responsibility consent:** `responsibility_consent_test` (9 tests, 18 assertions, 0 failures) covers reproduction, positive admission, authentic signature over a different subject, reuse against another responsibility, truncated checkpoint, missing or empty consent, tampered policy root, wrong authority, and out-of-window as-of.
- **Supersession:** narrow repair (verified, same type, temporally applicable, explicitly linked). Declared corrections do not supersede a verified conflict. Wrong-type and out-of-window supersession retain the conflict.
- **Held and forfeit:** `challenge_causal_ordering_test` (9 tests, 42 assertions, 0 failures) covers inconclusive → held and unsustained → forfeit through the canonical kernel. The EAS-08 held variant settles `:held` with consent accepted.
- **Quota, accounting gate, unknown independence:** each reaches its intended stage and rejection (see defects 1–3).
- **Deterministic semantic replay:** `research_strategy_replay_test` passes after reconciling its accounting assertion to the flat shape used by the EAS-08 strict suite. This is a shape change, not a semantic one.

Open decisions (not made in this pass):
- EAS-08 main relationship evidence: (a) supply determination-backed evidence for the verified d–a records and a determination-backed correction; (b) reclassify the records by evidence; (c) choose a different adjudicator (requires consent regeneration). Confirmed by experiment: with a determination-backed correction the workflow settles `:complete` and consent is `:accepted`.
- Empty relationship-universe claims for EAS-09 `honest-challenge`, `spam-challenge` and the EAS-08 variants. Each is a declaration that no relationships exist for those principals; needs confirmation.
- The `:research-transition-rejected` → typed-code contract change above.

P1-30 (external, classified separately, not a P1-35 defect): the 9 `ordinary-scenario-command-*` errors and their 22 dependent withdrawal failures (7 quota-diagnostic, 15 accounting-command assertions) come from the missing `resolver_sim/io/scenario_runner`. No shim was added.

Not investigated in this pass: `spe_fork_event_id_test` load failure (baseline status unknown).

Docs changed: `examples/researcher-incentive/eas-08/README.md` (P1-35 status section rewritten to current results; the consent and independence descriptions were updated earlier) and `docs/research/RESEARCH_RATIFICATION_CONTRACT_V1.md` (new "Independence and responsibility consent" section). Checks: the README's variant outcomes were taken from the strict-suite run and the diagnostics; the contract section describes the code's enforced rules (`build-independence-assessment`, `assessment-verified?`, the supersession rule in `independence-result`, and the consent gate in `verify-consent`). No Nextra content edited. No push, no integration, no Phase 0 qualification declaration.

**P1-35 determination and isolation pass (2026-12-19, follow-up). Status: partially complete; steps 1–3 blocked on one semantic decision.**

Blocked (steps 1–3, EAS-08 main path). The verified records need a determination-backed basis, and the canonical mechanisms do not supply a non-party authority for it:
- `interactions/build-relationship` requires a `determination-root` and non-empty `evidence-roots` for any `:verified` record. The repository has no determination artifact for the d–a pair.
- The natural determination mechanism is a signed `subject-decision` chain, as used by responsibility consent. Its only researcher key (the test researcher signing key) is bound to `principal/d`, which is a party to the d–a relationship. Using it would make the adjudicator determine its own conflict.
- The `research-policy-approvers` member keys (member-a/b/c) have no principal binding and no determination policy in the repository.
- The only artifact that states organisation membership is the scenario's `principal-organisations` map, which is simulator knowledge. Using it as the evidence basis would turn simulator knowledge into researcher knowledge, which is what the approved brief forbids.
- The precise missing capability: an admitted, non-party determination authority for relationship records (a signing key bound to a principal who is not a party to the pair, plus a determination policy that names it), and a researcher-side evidence basis. Neither can be created from the repository without a decision. No determination root was attached and no correction was added.

Defects found and fixed in this pass:
1. **Stale-interaction control was not isolated.** `:initial-interaction-activity-root` was passed in but never consumed, so no stale check existed. Added `initial-interaction-current?` (nil, or equal to the challenged target's root), exposed as `:adjudication/initial-interaction-current?` and in the adjudicate trace extra. Its scenario also lacked an admitted independence assessment, so independence was unresolved for an unrelated reason. Added the assessment (same as the held and forfeit scenarios).
   Isolation evidence: with only `:initial-interaction-activity-root` removed, adjudication is valid (`stale-interaction-fails-only-because-the-interaction-is-stale`, passing). With it present, adjudication is invalid and the stale invariant is false.
2. **Empty universes had no evaluation point.** EAS-08 held, forfeit and stale, and EAS-09 honest and spam, declared `completeness/as-of nil`. Set `as-of 1000` and `independence-as-of 1000` (EAS-08 and EAS-09 use block time 1000 for the assessment; EAS-09 has no declared block time, so 1000 is an assumption to confirm). Basis text now starts `SYNTHETIC PREMISE (simulator, not researcher-attested)`. Held, forfeit, honest and spam settle as before; stale now fails only on its stale root.
3. **Quota rejection is not attributable to the quota.** The quota scenario carries the same three relationship records as the main path. With those records removed, adjudication is valid even though the successor is `:contested-unresolved` with organisation b at 0 of 1. The current `research-challenge-adjudication-invalid` expectation is therefore caused by the independence block. The expectation is recorded as unproven and must be revisited after the relationship decision. The quota deficiency reaches the successor ratification correctly.
4. **Unsettled bond is conserved and not reusable.** New test `unsettled-bond-stays-held-and-is-not-reusable-without-an-authorised-outcome`: an admitted, unsettled bond leaves 400 with the principal, and a settlement with an unadmitted outcome is rejected with `:outcome-not-admitted` and no balance change. New test `staged-projections-do-not-qualify-incomplete-lifecycles`: an adjudicated staged view has no `:workflow/status` and `:adjudication/valid? false`, and the complete run refuses to close ("did not close").

Empty-universe review (step 4), each classified:
- Synthetic complete empty premise, as-of 1000, admitted assessment: EAS-08 held, forfeit, stale-interaction; EAS-09 honest, spam. This is simulator knowledge labelled as premise, not researcher attestation.
- Declared, not empty: EAS-08 main, accounting-gate, quota-deficient (the same three records; blocked as above).
- Missing, fail closed: EAS-08 unknown-independence and the three consent controls (missing, wrong, truncated). The fail-closed result is intentional.
- No universe and no independence check reached: the remaining EAS-08 and EAS-09 scenario files that do not run an adjudication.

Changed scenario inputs (commitments): `withdrawal-challenge-held`, `withdrawal-challenge-forfeit`, `withdrawal-stale-interaction`, `eas-09/honest-challenge`, `eas-09/spam-challenge` changed universe as-of and basis text, and gained `:independence-as-of 1000` where absent; `withdrawal-stale-interaction` gained `:independence-assessment {:admission-status :admitted :result :independent}`. The resulting assessment and trace roots were not recorded as fixed values in this pass; they follow from the canonical builder.

Results (repo root):
- `challenge_causal_ordering_test`: 11 tests, 52 assertions, 0 failures, 0 errors (two new tests).
- `research_withdrawal_test`: 14 tests, 177 assertions, 38 failures, 9 errors. The strict suite (`registered-strict-suite-qualifies-positive-and-intended-negative-controls`) passes. Failures: 16 assertions in `complete-withdrawal-and-challenge-replay-is-persisted-and-reproducible` (EAS-08 main path, blocked by the relationship decision), and 22 P1-30 dependent assertions in the `ordinary-scenario-command-*` tests (7 quota, 15 accounting-evidence, each reported three times). The 9 errors are P1-30 (`resolver_sim/io/scenario_runner` absent).
- Extended suite (156 tests, 1479 assertions): 38 failures and 9 errors, all in `research_withdrawal_test`, matching the namespace counts above. No other namespace fails.

Not done in this pass (step 8 is partially complete): steps 1–3 (determination and correction) are blocked. Hardening is not qualified: P1-30 is external and the main path does not complete.

Docs changed: `examples/researcher-incentive/eas-08/README.md` (variant outcomes, quota attribution correction, universe classification). Checks: counts above are from the commands listed; the README's isolation claim matches the passing `stale-interaction-fails-only-because-the-interaction-is-stale` test. No push, no integration, no Phase 0 qualification.

Open decisions (for the user):
- Non-party determination authority for EAS-08: which principal and key may determine the d–a relationship, and whether a researcher-side evidence basis exists. If none exists, the only option is the synthetic premise, which must be labelled and cannot support qualification.
- Confirm that EAS-09 may use independence as-of 1000 (no declared block time).

**P1-35 determination and isolation pass (2026-12-20), approved decisions applied.**
- **Qualification scopes (recorded explicitly).** Supported: simulation qualification, deterministic replay, semantic conformance to `RESEARCH_RATIFICATION_CONTRACT_V1.md`, adversarial controls. Not supported: real-world independence or conflict findings, production determination authority, authenticity of external evidence. Synthetic evidence is admissible only within the first set and carries `:source` naming the simulator premise. No Phase 0 qualification is declared.
- **Determination authority.** `framework/src/resolver_sim/research/relationship_determination.clj` is new. Determinations are `subject-decision.v2` records under a scenario-scoped policy (`research/relationship-determination`). The reviewer is `principal/e`, a non-party determining authority, with its canonical PEM pinned by the policy root. The ratifier is the consent policy's independent ratifier and does not determine relationships. Reused: `subject-decisions`, responsibility-consent signature operations, proof-of-possession vocabulary. The typed rules (party, conflict, evidence identity, lifecycle, support, correction) live only in this namespace.
- **Main path now completes on determination-backed evidence.** `withdrawal-challenge-run.edn` (13 events, `:pass`, complete, consent accepted, composition valid). Relationship records come only from accepted determinations D1 (common control, as of 100, superseded), D2 (financial interest, as of 100, valid until 900), D3 (correction of D1, as of 900, valid from 900). Evidence E3 is derived from the scenario's internal organisation state; that state is used only to construct E3 and is not passed to the determination.
- **Decision (flag to owner): relationship scope is the original research subject root** for both prior and successor ratification. Earlier passes used target and successor roots. The relationship concerns the activity under review.
- **Quota (investigated separately from independence).** Adjudication is valid while the successor is contested. Closure is refused: settle at sequence 11 returns `:research-transition-rejected` ("did not close"). Isolated control `withdrawal-quota-deficient-ratification` and `unsatisfied-quota-blocks-closure-but-not-adjudication` (causal ordering). With the quota satisfied, the run completes as `:ratified-with-dissent`. Adjudication is not required to fail for an unmet quota.
- **Oracle output key changed.** `:oracle/challenge-valid?` is now the effective value applied (default true). The raw input is `:oracle/input-challenge-valid?`. Composition reads the effective value. The held test asserts the raw key; the strategy-replay test is unchanged and passes.
- **Historical correction.** The original D1 remains in the history. D3 is justified by evidence that D1 does not support, and it is later than D1. A later correction does not retroactively validate an earlier invalid action.
- **Regenerated commitments (canonical generator, `accept-determinations`).** Policy root `sha256:e18d969162e27252b6cc23c7ed92b217b209c512018635db8bc809117bb9a491`. History root `sha256:12c03f0d…`, sequence 3. D1 `sha256:a5873313…`, D2 `sha256:b0c02396…`, D3 `sha256:ed4110aa…`. Subject (activity) root `sha256:8bbcc1e2…`. The generator is scratch (`/tmp/p136/det/gen.clj`), not committed; the committed scenario and history are the source of truth. Regenerating requires the same inputs.
- **New committed test fixture.** `framework/test/fixtures/signing-keys/test-determination-signing-key(.pub)`: deterministic ed25519 test key, generated with `ssh-keygen -N ''`, synthetic, no real secret.
- **Verification (run from repo root).**
  - `relationship-determination-test`: 5 tests, 8 assertions, passing. Covers committed history acceptance and checkpoint reproduction; party determiner (`:determiner-is-relationship-party`); unauthorised signer (`:invalid-or-unauthorized-signature` for every subject); unjustified correction (`:correction-not-justified`); justified correction passes.
  - `research-withdrawal-test`: 14 tests, 181 assertions. Complete withdrawal and the registered strict suite pass. Remaining: 22 failures and 9 errors, all `ordinary-scenario-command-*` (see P1-30 below).
  - Neighbouring suites, all passing: causal ordering 12/58; responsibility consent 9/18; interactions 11/48; ratification 24/121; strategy replay 1/24.
  - Financial invariants: the main test asserts every invariant true and zero invariant violations.
- **P1-30 failures, reported separately.** 22 failures and 9 errors in the withdrawal namespace are the `ordinary-scenario-command-*` tests. They need `resolver_sim/io/scenario_runner`, which is absent from this repository (external Sew runner). No shim was added and no Sew reverse dependency was introduced.
- **Gaps, recorded.**
  - Temporal application at the scenario level (adjudication before and after 900) is not separately demonstrated. Record-level fields and supersession are checked. Open.
  - No canonical researcher-artifact availability mechanism exists beyond the proof-of-possession status vocabulary, which is reused. Missing canonical capability, recorded.
  - Subject-decision eligibility makes `sd` refuse ineligible subjects at append, so negative histories are crafted directly in the tests. Recorded as a capability constraint.
- **Not done.** No push, no integration, no commit. Working-copy changes only.

**P1-35 temporal determination applicability and reproducible fixtures (2026-12-20).**
- **Correction to the previous record.** The 2026-12-20 "determination and isolation pass" said the EAS-08 main path completes on determination-backed evidence. That was not established. Ratification evaluated independence under the challenged *target* root (`ratification.clj`, both `eligibility-basis` call sites), but the pass had re-scoped the relationship records to the original research *subject* root. `scoped-relationships` therefore dropped every record, the correction was never consulted, and adjudication was accepted at every `as-of`, including a point where D1 and D2 are in force. The main path passed because the conflicts were invisible, not because D3 removed them. The new temporal matrix found it (the 899 variant was accepted). The earlier counts for that pass stand as counts; the claim does not.
- **Fix, kept minimal.** An independence check may carry `:eligibility/scope-root`. Ratification evaluates the pair's relationships under it and binds the basis to the specific target (`:eligibility/target-root`, added to the basis only when a scope root is present, so every existing basis root is unchanged). The reference sets the scope root to the original subject root for the prior and the successor ratification, which is the confirmed scope decision, and builds each assessment under the same scope. The two inline basis requests in `ratification.clj` became one `eligibility-request`; `eligibility-evaluation-for` and `eligibility-basis-for` are public so the reference can read out the same evaluation ratification used. `interactions/eligibility-evaluation` returns `{:result :basis}`; `eligibility-basis` is a wrapper. The adjudicated stage view and the adjudication-rejection trace now expose `:adjudication/independence` (per pair: result status, reason and deciding relationship roots, plus the basis).
- **Second defect found on the way: determinations were not scope-bound.** `relationship-set` used an accepted determination for any activity, type or pair, and the determinations carried a constant activity root while the records carried the scenario's own. `det/binding-violation` (`:determination-activity-mismatch`, `:determination-type-mismatch`, `:determination-pair-mismatch`) is now applied, and a spec naming a determination that is not accepted is refused (`:determination-not-accepted`), never falling back to declared fields. Determinations are generated per scenario, bound to that scenario's own subject root.
- **New rule: `:correction-premature`.** A correction must be effective no earlier than it was determined (`valid-from >= as-of`). It is added to the pinned `validation-method`, so the validation root and therefore the policy root, history, checkpoint and `:determination-root` references changed. Determination subject roots changed only through the activity rebinding. Old policy `sha256:e18d9691…` and validation root `sha256:4ecce9a2…` are superseded; they were never committed.
- **Temporal outcome matrix** (expected values derived by an oracle from the determination bodies, then compared with the real replay; events unmoved, only the evaluation point differs):

  | As-of | In force | Independence (d, a) | Adjudication | Closure / settlement | Composition |
  | --- | --- | --- | --- | --- | --- |
  | 899 | D1, D2 | `:not-independent` `:verified-conflict` | refused `:research-challenge-adjudication-invalid` | successor `:contested-unresolved`; settle refused, "did not close" | refused `:research-composition-invalid` |
  | 900 | D3 (D1 superseded, D2 lapsed) | `:independent` via the scenario's admitted assessment | accepted | `:ratified-with-dissent`, settled, accounting `{500 400 500 0 0}` | valid |
  | 901 | as 900 | as 900 | accepted | as 900 | valid |

  Controls at 900, each refused for the remaining cause only: no correction (decided by D1), no expiry (decided by D2), correction named but absent (`:relationship-set-incomplete`), premature correction (rejected `:correction-premature`, set incomplete). Invariants hold in every event, zero violations. Registered as strict suite `:eas-08-determination-correction`; deliberately not added to `:suite/eas-08-withdrawal-challenge`, so the registered benchmark's planned executions are unchanged.
- **Historical replay.** A history replays only under its own checkpoint (full history under the seq-2 checkpoint, and the prefix under the seq-3 checkpoint, are both rejected). An assessment recorded over the first two determinations stops verifying against the set that includes the correction, so a verdict is not inherited; at 900 a stale assessment yields `:independence-unknown` and a fresh one is required.
- **Limitation, recorded.** Effective time (`valid-from`/`valid-until` against `as-of`) is modelled. Availability time is not: the history records sequence and checkpoint but no append time, and `published-at` is signer-asserted. No availability subsystem was added.
- **Fixture reproduction.** The scratch generator (lost with `/tmp`) is now `framework/test/resolver_sim/research/relationship_determination_fixture.clj`. `verify` and `regenerate` commands are documented in its docstring and in the EAS-08 README. The generator reproduced the previously committed evidence and determination bodies exactly before the rebinding. `verify` passes for six hand-authored blocks, seven generated variants and the main scenario's consent; `relationship_determination_fixture_test` runs it and asserts no fixture file changes.
- **Oracle key.** `challenge_causal_ordering_test` now covers absent, explicit false and explicit true for `:oracle/challenge-valid?` and `:oracle/input-challenge-valid?`. Consumers checked: composition challenge outcome and strategy replay read the effective key; `research_withdrawal.clj:409` reads the scenario's raw event param.
- **Results.** `relationship-determination-test` 11/38, fixture test 2/21, `research-correction-temporal-test` 8/217, `research-withdrawal-test` 14/181 (22 failures, 9 errors), causal ordering 13/69, consent 9/18, interactions 11/48, ratification 24/121, strategy replay 1/24, all passing except the withdrawal command tests. The extended suite (the 20-namespace list recovered from the session record) is 158 tests, 1469 assertions, 22 failures, 9 errors, against a previously measured 156/1479/38/9.
- **P1-30, classified against a comparable baseline.** The parent commit was exported read-only to a scratch directory (no VCS state touched) and the same namespaces were run there: withdrawal had 59 failures and 9 errors, of which 22 failures and 9 errors are `ordinary-scenario-command-*` with the same names and counts as now; the other 37 were P1-35 defects, now zero. Every remaining failure is in a command test that needs `resolver_sim/io/scenario_runner` (external Sew runner). No runner ownership change, no shim, no Sew change. `resolver-sim.scenario.spe-fork-event-id-test` fails to load in both trees (unrelated syntax error).
- **Not done.** The registered benchmark and the RCC qualification scripts were not re-run (they need the external runner). No push, no integration, no commit, no Phase 0 qualification.

**P1-35 closure record (2026-12-20). Status: implementation complete; qualification pending P1-30. Not qualified. Phase 0 remains open.**

- **Identity.** Isolated local change `kulnxmzwyort` (commit id at creation `43650bbb1951`; the change id is the stable reference), on parent `mwrxknskyxun` / `c366ef31a5d0` ("docs: finalize post-extraction docs and validation tooling"). Not pushed, not integrated. Unrelated working-copy changes (Sew patch, `scripts/*`, `ns-defs.edn`, resubmission and evidence tests, `protocols_src` adjudicator-independence, benchmark/checkpoint edits, `AGENTS.md`, `CHANGELOG.md`, `bb.edn`) are not in it. Inseparable dependency: this file links `hardening-plan.md`, so both are in the commit; this file also holds the earlier P1-30 and P1-31 notes.
- **Attributable reduction.** The withdrawal namespace on the parent had 59 failures and 9 errors; 37 failures were P1-35 defects (18 registered strict suite, 18 complete withdrawal, 1 `challenge-stage-rejects-changed-adjudication-inputs`). Now 0. The remaining 22 failures and 9 errors are `ordinary-scenario-command-*`, identical in names and counts to the parent (P1-30).
- **Temporal matrix, predicted from determination bodies and observed.** 899: D1 and D2 in force, `:not-independent`, adjudication refused, successor `:contested-unresolved`, settle and composition refused. 900 and 901: D3 in force, D1 superseded, D2 lapsed, `:independent`, adjudication accepted, `:ratified-with-dissent`, settlement succeeds, composition valid. Predictions and observations agree.
- **Negative controls at 900, all refused:** no-correction (decided by D1), no-expiry (decided by D2), missing-determination (`:relationship-set-incomplete`), premature-correction (`:correction-premature`).
- **Fixtures.** `clojure -M:test -m resolver-sim.research.relationship-determination-fixture verify` exits 0 (6 hand-authored blocks, 7 generated variants, main consent); `regenerate` reproduces the committed bytes.
- **Evidence correction (2026-12-20, P1-30 pass).** The nine-namespace isolated run recorded above was made against the export of commit `43650bbb1951`, before the documentation-only amendment that added this record produced `eeacf22d0162`. Neither is the final P1-35 revision: running P1-35 through the canonical runner exposed two P1-35 defects (see the P1-30 record below), so `kulnxmzwyort` was amended again (now `0a11e9040c0a`). The `43650bbb1951` run had no runner and is superseded for qualification by the P1-30 run. The stable reference remains change id `kulnxmzwyort`.
- **Isolated-revision verification (superseded, see above).** The commit tree was exported to a scratch directory with every unrelated change reverted or removed, and nine namespaces were run: determination, fixture, correction-temporal, causal-ordering, consent, interactions, ratification, strategy-replay, withdrawal. 93 tests, 737 assertions, 22 failures, 9 errors; all 31 are `ordinary-scenario-command-*` (P1-30), none other.
- **Outstanding baseline failures.** Only the P1-30 set above. `spe-fork-event-id-test` fails to load in parent and child (unrelated syntax error).
- **Qualification obligation (against P1-30).** When the canonical scenario runner is available, run on the exact combined revision (this change plus the runner): the `ordinary-scenario-command-*` tests, the full research-withdrawal namespace, the registered strict suite, the registered benchmark `prf-core/researcher-withdrawal-challenge-v1`, the applicable RCC qualification scripts (e.g. `qualify-rcc-05.sh`) and the extended regression suite. Record the combined revision and results here. No waiver, no substitute runner, no changed expected outcomes.
- **Limitations.** Simulation and semantic conformance scope only. `principal/e` is a deterministic test authority. Production independence is unestablished. External evidence authenticity is unestablished. Historical researcher artifact availability is unmodelled (history has no append time; `published-at` is signer-asserted). 900 and 901 independence rests on the scenario's admitted assessment. New namespaces are not yet in `scripts/checks/ns-defs.edn` (owned by the P1-31 re-baseline).

**P1-30 record (2026-12-20). Status: runner reconnected for verification; PRF change is a failure-cause fix only. Not qualified; Phase 0 remains open.**

- **Ownership.** No other workspace implements this capability in this tree. The runner's extraction is owned by the Sew side (`prf-sew-runner`, `extensions/sew-runner`; Sew workspaces `agent-d-3-sew-runner`, `prf-sew-runner-integration-20261129`). The working-copy files that appeared in `agent-c` (`benchmark/runner.clj`, `commands/*`, `network/*`, `replay/*`, `extensions/resolution.clj`, `pro_rata/application.clj`, `parallel_test_runner.clj`) are whitespace re-indentation by an unidentified formatter plus the P1-31/evidence work of other agents. None was touched, reverted or absorbed.
- **Causal diagnosis.** The runner was neither deleted nor missing. It was extracted to the external `prf-sew-runner` package, which the `:sew-host` alias (and `bin/prf`) puts on the classpath. Three separate effects had been conflated:
  1. Earlier P1-35 runs used `-M:test`, so `resolver-sim.io.scenario-runner` was not on the classpath. This is an invocation fact, not a defect. `check:load` under `-M:check` fails 12 namespaces for the same reason and passes 980/980 under `-M:check:sew-host`.
  2. Under `:sew-host` the pinned Sew model (`prf-sew-protocol-model` `ea1b9f87`) still cannot load against current PRF: `No such var: semantic/force-authorisation-actions` (P1-31). The runner's registry extension then fails validation (`:entry/unresolved-entry-point` for `resolver-sim.core.phases`, which cannot load for the same reason), and later calls to the runner entry saw `nil` (`Cannot invoke IFn.invoke ... null`). Resolved for verification with the unpushed local Sew change `zvmkpkom` (`e4d6f2f5`), applied through a `-Sdeps` alias override. No `deps.edn` edit, no shim in PRF.
  3. The earlier zero exit status with 22 failures and 9 errors was my ad hoc `clojure -e` invocation, which printed the `run-tests` map and never called `System/exit`. It is not a defect in the canonical runners. Negative control: `scripts.parallel-test-runner` on a deliberately failing namespace exits 1; the exit-on-failure path in `scripts/test.sh` is unchanged.
- **The earlier recommendation is superseded.** The 2026-12-19 classification recommended moving Sew-specific call sites to the extension and removing the core orchestrator registration. With the runner supplied by `:sew-host`, that move is not needed to reconnect execution and is left undone; nothing in core was relocated or duplicated. No substitute runner, no test-only path.
- **Implementation (isolated change `yltkuttnwykk`, commit `ff04e0aa5dc2`, on P1-35 `kulnxmzwyort`):** `commands/scenario_orchestration.clj` resolves the runner through one guarded function and fails the execute phase with `:scenario-runner/unavailable` naming `:sew-host` instead of a null invocation. The command status stays `:failed`. New negative control `resolver-sim.commands.scenario-runner-availability-test` (1 test, 3 assertions) asserts a missing runner fails the ordinary command and never reports a pass.
- **P1-35 defects exposed by the runner (fixed in `kulnxmzwyort`, not weakening):** (a) the `:admitted` and `:adjudicated` stage views omitted `:accounting-review/root` although the transitions retain it and the test binds it; added in `research/challenge_reference.clj`. (b) The ordinary-command tests held stale expectations: event indices and count for the quota-deficient scenario (adjudication is accepted with a contested successor and settlement is refused, as the registered strict suite already asserts), and the main-path relationship count (4 determination-backed records, not 3). Expected outcomes of the scenarios did not change.
- **Revision note.** The runs below were made on the export of `ff04e0aa5dc2`. Adding this record amended the change to a documentation-only successor (`yltkuttnwykk`; its commit id changes with each amendment); code and tests are identical. Stable reference: change id `yltkuttnwykk`.
- **Verification, isolated export of `ff04e0aa5dc2` (scratch git repository `/tmp/p130-verify`, commit `e9b2a9a`, tree equal to the jj commit; required because the benchmark preflight fails closed without VCS identity) with the local Sew override:**

| Check | Command (summary) | Result |
|---|---|---|
| `ordinary-scenario-command-*`, full withdrawal namespace, strict suite, nine P1-35 namespaces, new negative control | one `run-tests` over 10 namespaces, `-M:test:sew-host` + override | 94 tests, 835 assertions, 0 failures, 0 errors, exit 0 |
| `check:load` | `-M:check:sew-host` + override | 980/980 pass |
| Registered benchmark | `bin/prf run-benchmark prf-core/researcher-withdrawal-challenge-v1` then `verify-benchmark` | both exit 0; 13 executions; bundle root `9d413394efbca829557398358654c25a5ff517581c415ec0558393e96a0e133a` |
| Extended regression suite (20 namespaces) | as above | 164 tests, 1649 assertions, 2 failures, 1 error, all in `spe-fork-event-id-test` |
| `qualify-rcc-05.sh` | fresh output root | **fails** (exit 1): `(= :violated (:evaluation/outcome (invariant-result :invariant/settlement-accounting-invalid)))` |
| `qualify-reference.sh` | fresh output root | **fails**: "Scenario package does not match frozen research subject, revision, or scope" |
| Failed-execution negative control | failing namespace through `scripts.parallel-test-runner` | exit 1 |
| Missing-runner negative control | new test above | pass (command fails, never passes) |

- **Remaining failures, classified.** All three were reproduced unchanged on an export of the parent `c366ef31a5d0` run the same way, so none is caused by P1-35 or P1-30: (1) `spe-fork-event-id-test` (2 failures, 1 error; Sew trace metadata `transition-type` NPE and fork dedupe; it did not load at all without the runner); (2) `qualify-rcc-05.sh`: in the benchmark the negative control `withdrawal-negative-control.edn` halts with `:invariant-violation` after 2 events and its summary records `:invariant-results []`, so the combination has no `settlement-accounting-invalid` result; (3) `qualify-reference.sh`: the archived 2026-12-11 benchmark run does not match the current frozen research subject. Both RCC failures are mandatory checks and are **not waived**; they block qualification and need an owner. Not investigated further here.
- **Blockers that stay outward-facing.** Pushing the Sew-side P1-31 change and bumping the `prf-sew-*` pins in `deps.edn` (needs confirmation). Until then, the canonical runner loads only with the local override, and `bb check:load`/`check:defs` as registered (`-M:check`, no runner) still fail.
- **Handover to P1-31 (registration in `scripts/checks/ns-defs.edn`).** Three new P1-35 namespaces are not registered: `resolver-sim.research.relationship-determination`, `resolver-sim.research.responsibility-consent` (both `framework/src`) and `resolver-sim.research.relationship-determination-fixture` (`framework/test`). P1-31 owns the baseline; this pass did not edit it.
- **Qualification obligation, restated.** P1-35 stays "implementation complete, qualification pending P1-30": the combined revision (P1-35 `0a11e9040c0a` + P1-30 `ff04e0aa5dc2` + a pinned Sew with the P1-31 vocabulary) must pass the full list, including both RCC scripts. The local-override runs above are verification evidence, not qualification.
- **Documentation.** This file only. `docs/` and the EAS-08 README need no change: the behaviour they describe (runner via `:sew-host`) is unchanged, and the README's P1-35 verification table already marks the runner-dependent checks as pending. The README table lists 22 failures and 9 errors for the withdrawal namespace; that line is superseded by this record.

**P1-30 follow-up: outstanding checks (2026-12-20). RCC-05 resolved; two classified items remain.**

- **`qualify-rcc-05.sh` — resolved, two causes, neither in P1-35/P1-30 (the failure was identical on parent `c366ef31a5d0`).**
  1. `benchmark/runner.clj`: a replay halted by an invariant violation has no `:world`, so `post-invariants` never ran and the execution summary had `:invariant-results []`; the negative control's step failures (`:settlement-accounting-invalid`, `:settlement-transition-invalid`, both `:fail`) were lost. The invariants are now enumerated against `:last-valid-world` when `:world` is absent. Step failures still decide the result. The summary now shows both as `:fail`, which the combination records as `:violated`.
  2. `qualify-rcc-05.sh` took the *first* source's result for the invariant id. Once every execution reports it, that is a passing run. The assertion now requires exactly one source to violate `settlement-accounting-invalid` (the restricted-capital negative control) and every other source to hold it. This is stricter than the original; the expected outcome (a violated negative control) is unchanged.
  - Result: a from-scratch run of the script on the final code passes ("RCC-05 reference workflow passed"; see the commit list for the exact revision). Benchmark test namespaces (`runner`, `runner-artifact-manifest`, `research-runner-integration`, `research-conclusion`, `claims`, `certification-claims`, `research-combination`): 110 tests, 5 errors, 0 failures with the fix; the same 5 errors (`force_authorisation.clj:89` P1-31; `runner.clj` distribution preflight without VCS) occur on the parent, which additionally has one `test-repo-metadata` failure that is an export artefact.
  - The change touches `benchmark/runner.clj`, which carries unrelated whitespace-only hunks from another actor in the working copy. Only the functional hunk is in the commit; the whitespace hunks stay uncommitted.
- **`qualify-reference.sh` — not resolved; needs an owner decision.** Steps 1 to 3 (three yield-v1 scenario runs and their combination) work. The final step uses the static `rcc/reference/*.edn` inputs, frozen against the archived 2026-12-11 benchmark run; `research complete` reports every requirement `:unverified` and the status `:incomplete`, so the pinned `:research-completion/root` cannot reproduce. The archive and frozen roots predate many implementation changes and fail identically on the parent. Making it pass means re-freezing the reference from a new archived benchmark run and re-pinning `ARCHIVE_SHA256`, which changes a qualification baseline. That is a decision for the reference owner, not something to do here.
- **`spe-fork-event-id-test` — not resolved; Sew-owned.** 2 failures and 1 error: `trace_metadata/transition-type` NPE in the Sew model (`replace` on nil) and fork continuation reporting `:attempted-failed` instead of `:no-op-duplicate`. Both are inside the pinned Sew model and its replay of Sew actions, identical on the parent. Needs a change in the Sew repository.
- **Sew push and pin — not done.** Pushing the Sew-side P1-31 change and bumping the `prf-sew-*` pins is outward-facing and was not authorised. The local-override runs remain verification evidence only.
- **ns-defs registration** of the three P1-35 namespaces stays with P1-31.

**P1-30 / P1-31 pin bump (2026-12-20, authorised).** The Sew-side P1-31 change (`zvmkpkomlmmy`, commit `e4d6f2f5cc156a98477a96f56cea22f62219156c`) was pushed to `Sew-Protocol/prf-sew-model-extensions` as the new bookmark `p131-sew-owned-force-authorisation-vocabulary` (no existing bookmark moved, no pull request opened). `deps.edn` now pins `prf-sew-protocol-model` at that commit in both `:sew-host` and `:cli/sew`; `docs/research/EXTRACTED_REPOSITORIES.md` lists the new pin. The other Sew pins are unchanged. `bb check:load` now runs with `:check:sew-host`, because core commands and validation namespaces require the runner.
- **Verification against the real pin (no `-Sdeps` override):** the ten-namespace run (withdrawal namespace with `ordinary-scenario-command-*`, strict suite, nine P1-35 namespaces, runner-availability control): 94 tests, 835 assertions, 0 failures, 0 errors. `check:load`: 980/980 pass. `(require 'resolver-sim.core.phases)` loads from the fetched pin.
- **Still open:** the Sew change is on a feature bookmark, not merged to a Sew mainline. A Sew pull request and its review remain to be done by the Sew owner. `qualify-reference.sh` (frozen-reference re-freeze) and `spe-fork-event-id-test` (Sew model) are unchanged and still need an owner. `check:defs` still lists the P1-31 composition and extension names it did before (56 missing). Qualification stays pending: the pushed pin makes the runner reproducible, but the full list, including `qualify-reference.sh`, has not passed on a combined revision.

**P1-31 Sew merge preparation (2026-12-21). Status: branch rebased onto Sew `main`; not merged; pin points at the rebased commit.**

- **Why rebased.** The pushed commit `e4d6f2f5` was stacked on `ea1b9f87` (`agent-d-3-cancellation-model-20261208`), which is not on Sew `main`. A merge would have brought 11 files and 1,647 insertions of unreviewed cancellation work. That was not authorised, so nothing was merged.
- **Rebased change.** The vocabulary change was re-applied as a new commit on `main` (`78e5c48a8e7d`), touching only the two files that commit changed: the new `force_authorisation_vocabulary.clj` and the three references in `sew.clj`. Its commit is `9e07f12081cd3395191dc88981f01877a820f008`, pushed to the existing branch `p131-sew-owned-force-authorisation-vocabulary`. The earlier commit `e4d6f2f5` is no longer referenced.
- **Verification on the rebased commit.** Ten-namespace run (withdrawal namespace, strict suite, nine P1-35 namespaces, runner-availability control) with a local override of the Sew model: 94 tests, 835 assertions, 0 failures, 0 errors. The same run with the real pin in `deps.edn` (no override): 94 tests, 835 assertions, 0 failures, 0 errors. `check:load` with `:sew-host`: 983 of 983 pass. The previous 980 count is from before the rebase; the 3 added namespaces are in the P1-35 and P1-30 changes.
- **Other Sew pins are not on `main`.** `prf-sew-prf-runtime` (`e904825`), `prf-sew-runner` (`ad3ccee`) and the pro-rata packages (`e904825`) are commits on other Sew branches, not on `main`. They load and verify as pinned. Merging the vocabulary change does not change them, but they are a separate dependency to resolve before a PR can be called the canonical runner.
- **Still open:** Sew pull request and review by the Sew owner; the cancellation branch's own merge decision; the frozen reference re-freeze; `spe-fork-event-id-test`.
