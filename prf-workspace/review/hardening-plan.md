# Hardening Remediation Plan

Companion to [hardening.md](hardening.md). Finding IDs (`P0-*`, `P1-*`, `P2-*`) refer to that document.

Status: **plan only — no remediation has started**
Created: **2026-12-15**

---

## 1. Objective and constraints

### Objective

Bring every assessed part of the codebase to at least **80% production-hardening confidence**, with the weakest trust boundaries fixed first. Do not polish an area already above 80% while a lower-confidence or unassessed area remains.

### Non-goals for the first remediation cycle

- Do not redesign protocols or introduce new artifact schemas unless a fix cannot be made safely within the existing contract.
- Do not make canonical-byte changes casually. Any canonical/commitment change needs an explicit compatibility and migration decision because it changes roots and historical verification.
- Do not add new convenience APIs that bypass the hardened path.
- Do not treat a passing happy-path suite as evidence that a finding is closed.

### Working rules

1. **Reproduce first.** For every finding, re-confirm the path and add a failing regression test before changing behaviour. Findings marked Reported in `hardening.md` require this re-confirmation.
2. **Fail closed.** Missing, malformed, unknown, stale, or unavailable security inputs must produce an explicit rejection/error, not `:passed`, `:verified`, `:active`, `nil`, or a success-shaped map.
3. **Test the wiring, not just the helper.** A strong library verifier is insufficient if the CLI, daemon, or production caller uses a legacy/weak path.
4. **Use small, disjoint changes.** Prefer separate workstreams and commits. Avoid broad rewrites and concurrent edits to shared registries, fixtures, or canonical code.
5. **Run the project gates.** After Clojure edits: `bb fmt`, `bb lint`, narrow tests, then `bb validate`. Before completion: `bb backstop` (or `bb backstop:fast` during the loop). Use Clojure-aware edit tooling.
6. **Update the evidence.** Update `hardening.md` only after the fix and regression test are both present. Record the command/result that justifies any confidence increase.
7. **Update the changelog when the contract changes.** Acceptance rules, public function behaviour, schemas, canonical commitments, CLI behaviour, configuration, and persisted formats are externally meaningful. Internal-only refactors are not.
8. **Convert known-gap tests, do not preserve them.** `bb test:evidence-known-gaps` is deliberately non-gating. Each fixed gap must move its assertion into a normal gating suite and remove/convert the insecure assertion.

### Rough sizing

Sizes are planning estimates, not commitments: **S** = up to half a day, **M** = 1–2 days, **L** = 3–5 days, excluding review and integration delays.

---

## 2. Phase 0 — Restore a trustworthy baseline

**Goal:** make test results meaningful before any remediation.

### H0.1 Resolve the classpath conflict (P0-01)

- **Scope:** `deps.edn:49-59`.
- Resolve the conflict in the owning workspace/change. Preserve the intended source-root set explicitly: `framework/src`, `framework/packages/prf-execution/clj/src`, `yield_runtime_src`, `tooling`, `tooling/dev`, and test roots as appropriate.
- Do not use `jj undo`, `jj op restore`, or operation-level rollback. Use normal conflict resolution with explicit change IDs.
- This is a build-interface change; document the resolved source-root decision.

**Acceptance criteria**

- `clojure -Spath` (or the project-equivalent classpath command) succeeds.
- `bb check:load` and `bb check:defs` pass.
- `bb test:quick` executes tests rather than failing during classpath construction.

### H0.2 Establish the baseline matrix

Run from a clean, conflict-free checkout and record results in `hardening.md`:

| Gate | Purpose |
|---|---|
| `bb test:quick` | Framework/evidence/contracts smoke baseline. |
| `bb test:unit` | Full unit baseline; classify pre-existing failures. |
| `bb test:yield` | Yield baseline before arithmetic changes. |
| `bb test:invariants` | Deterministic invariant baseline. |
| `bb test:integration:postgres` | Resubmission/admission persistence baseline. |
| Relevant force-authorisation Clojure namespaces directly; `bb test:forensic-validate` for the Python lifecycle validator | Force-authorisation lifecycle baseline. Note: `bb test:force-authorisation` does not exist; `bb test:forensic-validate` currently points at a missing test file. |
| `bb test:evidence-known-gaps` | Inventory of currently codified insecure behaviour. |
| `bb validate` | Structural/lint/notebook/SPEDS gate. |
| `bb backstop` | Full review gate once unit baselines are clean. |

Also record Foundry and Rust test entry points for `examples/assured-operations`, `contracts`, and `framework/packages/**`; these are not yet part of the normal gate and need a baseline before being changed.

### H0.3 Add a hardening test lane (after H0.1)

- Add a single non-gating hardening test entry point that runs the new adversarial tests for the workstreams below.
- Once each workstream is stable, promote its tests into the normal unit/CI gate rather than leaving a permanent parallel security-only suite.
- If adding a public `bb` task or changing CI behaviour, update `CHANGELOG.md`.

**Phase 0 exit criterion:** every subsequent failure can be attributed to a change rather than an already-broken workspace.

**Phase 0 status (2026-12-16, after review): IN PROGRESS. Not closed.**

- H0.1 classpath conflict: **done**. `clojure -Spath` resolves.
- H0.2 baseline: `bb test:quick`, `bb test:evidence`, `bb test:hardening`, `bb test:yield`, `bb test:contracts`, `bb test:semantic-admission`, and `bb validate` pass. `bb test:integration:postgres` now fails closed without a database (opt-out: `PRF_ALLOW_POSTGRES_SKIP=1`). `bb test:unit` and `bb test:invariants` remain blocked by external Sew pins (P0-20).
- H0.2 acceptance **not met**: `bb check:load` and `bb check:defs` still fail. Their causes need decisions, not golden regeneration: P1-30 (missing `resolver-sim.io.scenario-runner` referenced by core) and P1-31 (force-authorisation definitions removed in the finalization commit, intent unknown).
- H0.3 hardening test lane: **done**. `bb test:hardening` runs 284 PRF-only tests. The known-gap characterisation test was removed from the lane because its file forbids CI-gate inclusion without security review.

Phase 0 closes when P1-30 and P1-31 are decided and `check:load`/`check:defs` pass, or when the decision is recorded that they are out of scope for Phase 0.

---

## 3. Phase 1 — Fix fail-open trust boundaries

This phase addresses all P0 items and the P1 items that directly undermine admission, signing, or authority. Workstreams have disjoint primary write sets and can run in parallel after Phase 0.

### WS1 — Accountability, quorum, and evidence-package admission

**Findings:** P0-02, P0-05, P0-06; related P2 status/truthiness cleanup.
**Primary files:**

- `framework/src/resolver_sim/evidence/attestor_accountability.clj`
- `framework/src/resolver_sim/evidence/attestation_quorum.clj`
- `framework/src/resolver_sim/evidence_package/conformance/admission.clj`
- matching tests under `framework/test/resolver_sim/...`

**Changes**

1. Replace constant-pass accountability checks with real verification or remove them from the required-check vocabulary. A required check that cannot be performed must fail.
2. Reject unknown violation types. Never derive `:suspend-and-slash` from an empty/unknown check set. Bind the decision to the case, policy, registry snapshot, and decision hash; finalization must verify that binding.
3. Require real signature verification for signed quorum attestations. Unsigned attestations must be ineligible where a signature is required; a missing signing-key ID must not be treated as eligible.
4. Require package claims to be bound to the package root and to an explicit claimable status. Integrity and authenticity must verify hashes/receipts, not presence.
5. Replace truthiness checks with explicit `true?`/`false?` semantics for security statuses.

**Regression tests**

- Unknown violation type, empty required checks, missing attestations, false/no-op check results, and tampered decision hash all reject/exonerate rather than slash.
- Unsigned attestation cannot contribute to quorum; unknown signer key cannot contribute; invalid signature is ineligible.
- Rootless claim, missing `:claimable?`, borrowed receipt from another package root, and empty integrity string all reject.
- Convert any relevant known-gap characterisation tests into gating rejection tests.

**Validation:** narrow namespaces plus `bb test:evidence`, `bb test:unit`, `bb validate`.
**Size:** M–L. **Target confidence:** accountability 5% → ≥80%; quorum 25% → ≥80%; package admission 15% → ≥80%.

---

### WS2 — Resubmission authority, publisher proof, and issuance

**Findings:** P0-03, P0-04; P1-07; admission portions of P1-18.
**Primary files:**

- `framework/src/resolver_sim/resubmission/acceptance_authority_basis.clj`
- `acceptance_evaluation.clj`
- `issuance.clj`
- `verify.clj`
- `admission.clj`, `admission_workflow.clj`, `admission_authorization.clj`
- `postgres_admission_store.clj`, `receipt_daemon.clj`, `postgres_chain_store.clj`
- matching resubmission tests

**Changes**

1. Resolve registry bodies by root **and** recompute/verify their self-root and schema before using entries. Never accept a resolver body on the basis of `map?` alone.
2. Require publisher statement or envelope for publisher-bound acceptance; verify the signature with trusted key material and bind the envelope to the exact results/bundle roots.
3. Make V2 issuance require an accepted, authority-validated evaluation bound to configuration/authority roots, not merely a self-consistent evaluation hash.
4. Require cutpoint validity to be explicitly true; do not accept missing values.
5. Require and verify authorization evidence during admission finalization. The workflow must not rely solely on a caller-supplied `verify-signature!` result.
6. Redesign admission capacity accounting so terminal reservations do not permanently consume capacity; bound or compact idempotency/candidate/finalization indexes while preserving replay protection.
7. Bound pending-obligation discovery in SQL/storage; apply `:batch-size` before materializing the full snapshot.

**Regression tests**

- Substitute a resolver body under a genuine root → reject.
- Omit publisher envelope/statement → reject; envelope for another root → reject.
- Submit rejected, fabricated, or wrong-configuration self-rooted evaluation → issuance rejects.
- Missing cutpoint validity → reject.
- Finalize with missing/tampered authorization evidence → reject.
- Reserve/complete/replay beyond the historical limit without permanent lockout; idempotent replay remains safe.
- Large pending set with small batch size does not materialize the full set (use a counting store/fake).

**Validation:** resubmission tests, `bb test:integration:postgres`, `bb test:unit`, `bb validate`.
**Size:** L. **Target confidence:** resubmission acceptance/issuance 30% → ≥80%; admission 55% → ≥80%.

---

### WS3 — Signing, verification keys, envelopes, and evidence loading

**Findings:** P0-07, P0-08, P0-09, P0-17; P1-16, P1-17, P1-18; related P2 signing items.
**Primary files:**

- `framework/src/resolver_sim/evidence/chain.clj`
- `benchmark/sharing.clj`, `benchmark/cli.clj`, `benchmark/verify.clj`
- `benchmark/evidence_attestation.clj`
- `research/researcher_challenges_cli.clj`, `network/researcher_challenges.clj`
- `evidence/finalization_signature.clj`, `evidence/finalization_signing.clj`
- `conformance/crypto.clj`
- `forensic/signing.clj`, `benchmark/signing.clj`, `scripts/sign_manifest.clj`
- matching tests

**Changes**

1. Remove artifact-selected verification keys. Resolve keys from trusted configuration/registry by signer identity, and verify that the signer is authorized for the artifact type.
2. Expose only the trusted-key verification path in the CLI. The legacy one-arity verifier must be removed, made private, or explicitly marked non-production and unreachable from production commands.
3. Make signing commands validate/recompute the semantic root being signed. Add domain separation to the generic signing helper; prevent cross-protocol reuse between evidence, action, payout, and payee payloads.
4. Replace `clojure.core/read-string` with `clojure.edn/read-string` (or the canonical safe reader) before any integrity check. Reject trailing forms where relevant.
5. Make benchmark verification select legacy behavior by explicit schema/version, never by missing fields. Add adversarial key-stripping tests.
6. Bind signed envelopes to the complete expected payload and subject metadata, not only payload type/hash. Require expected-payload/root arguments at verification call sites; reject malformed envelopes without throwing.
7. Enforce key status and validity windows in conformance crypto, including unknown/missing status and prospective revocation. Bind subject/domain/trust-policy roots to the signed preimage.
8. Eliminate hash-then-reread TOCTOU: read once, hash the bytes read, parse those same bytes.
9. Enforce distinct public keys for threshold policies; fail signing when a requested key is unavailable rather than returning a success-shaped nil.
10. Require explicit production key selection; remove development defaults and passphrase-removal guidance.

**Regression tests**

- Artifact names attacker key → reject; signer not authorized → reject.
- Self-signed attestation via CLI → non-zero/failure; attestation verified against wrong evidence root → reject.
- Signing command refuses malformed/unrecognized root; signature from one domain cannot verify in another.
- Reader-eval payload does not execute and is rejected; trailing EDN is rejected where forbidden.
- Removing one registry key does not downgrade verification.
- Envelope subject mutation, wrong payload schema, wrong expected payload, malformed fields, and duplicate public keys under different IDs all reject.
- Unknown key status, expired/not-yet-valid key, and revoked-but-prospective cases are handled correctly.
- Missing requested signing key produces an error, not a nil signature.

**Validation:** evidence/hash/benchmark/conformance/research signing tests, `bb test:quick`, `bb test:unit`, `bb validate`.
**Size:** L. **Target confidence:** all WS3 areas to ≥80%, with no production path selecting its own trust anchor.

---

### WS4 — Custody daemon and custody state

**Findings:** P0-10, P0-11, P0-12; P1-20; custody P2 items.
**Primary files:**

- `framework/src/resolver_sim/custody/daemon.clj`
- `daemon_state.clj`, `daemon_core.clj`, `contract.clj`, `client.clj`
- `framework/test/resolver_sim/custody/daemon_test.clj` and related tests

**Changes**

1. Authenticate the local peer and authorize each signing request against an actual authorized decision/subject root. A well-shaped K3 request must not be sufficient by itself.
2. Enforce the exact closed K3 request shape in the K4 pre-sign gate, including extra-field rejection.
3. Make the UDS loop robust: catch malformed EDN, return a refusal, and continue serving. Add frame-size limits, socket/read timeouts, and a bounded accept/concurrency model.
4. Restrict socket and keystore permissions (`0700` directory, `0600` key files), validate handles, and use safe file creation. Never log key material.
5. Make disablement effective immediately: reload or atomically swap the keyring, and ensure in-flight signing observes the new state.
6. Make registry updates atomic (single writer/CAS or atomic file replacement) and successor-head updates atomic compare-and-swap.
7. Bound the client frame reader and remove any production use of success-shaped nil signatures.

**Regression tests**

- Arbitrary subject root without authorization proof → refuse.
- Extra fields in K3 request → refuse before signing.
- Malformed EDN → refusal response and daemon remains alive.
- Oversized frame and slow/stalled client are bounded and do not block all service.
- Disabled key cannot sign without restart.
- Key/socket permission checks on supported platforms; `../` handle cannot escape keystore.
- Concurrent successor submissions: exactly one succeeds for a given predecessor; registry updates do not lose writes.

**Validation:** custody tests (add network-path tests, not only pure core tests), `bb test:unit`, `bb validate`.
**Size:** L. **Target confidence:** daemon 20% → ≥80%; daemon state 50% → ≥80%; contract/client 50% → ≥80%.

---

### WS5 — Allocation, assurance, and cancellation binding

**Findings:** P0-13, P0-14, P0-15, P0-16; P1-25; P1-26 where related.
**Primary files:**

- `framework/src/resolver_sim/allocation/native_evidence.clj`, `certificate.clj`
- `allocation/activation.clj`, `certified_cancellation.clj`
- `allocation/roots.clj`, `proof_admission.clj`, `proof_artifact_verify.clj`
- `assurance/held_admission.clj`, `held_override_selection.clj`
- `assurance/canonical_force_authorisation.clj`, `force_authorisation.clj`
- `cancellation/**`
- matching tests

**Changes**

1. Make native-evidence classification require all reference fields and the evidence result root. Missing security-relevant inputs must be malformed/rejected, not skipped.
2. Make activation receipt verification verify the underlying kernel/proof or require a trusted verifier result bound to the exact proof, policy, and result roots. A self-built `{:result/status :passing}` must not authorize.
3. Derive certified-cancellation expected bindings from the independent round/target context, never from the certificate's own copied binding.
4. Require held admission to verify an authoritative selection/current head. A self-rooted caller resolution is not enough; enforce the selected package root and schema roots.
5. Require deterministic-operation evidence values to be explicitly true/passing; `some?` or false-valued maps must not satisfy checks.
6. Pin the Merkle leaf/domain-separation semantics and add independent golden vectors. Validate proof artifact shape before decoding so malformed input returns invalid rather than throwing.
7. Require operation/statement roots where the cancellation contract claims them; reject rootless statements.
8. Add collision detection to commitment/key projections.

**Regression tests**

- Omit each native-evidence reference field/result root individually → exact-match classification is impossible.
- Fabricate passing proof map → activation receipt invalid.
- Certificate target X used for round Y → cancellation rejects.
- Self-rooted held resolution not present in configuration head → admission rejects; same package ID with different manifest → reject.
- False-valued evidence and empty/windowless assertions reject.
- Golden Merkle vectors independently match documented leaf semantics; malformed proof returns invalid without exception.
- Distinct keys that normalize/project to the same value are rejected, not collapsed.

**Validation:** allocation, assurance, cancellation tests; relevant force-authorisation Clojure tests directly (or `bb test:unit` after P0-20); `bb test:semantic-admission`; `bb test:unit`; `bb validate`.
**Size:** L. **Target confidence:** allocation 35–40% → ≥80%; assurance 35% → ≥80%; cancellation 30% → ≥80%.

---

### WS6 — Research runner transport and ratification

**Findings:** P0-18, P0-19; P1-11, P1-12, P1-13, P1-26.
**Primary files:**

- `framework/src/resolver_sim/research/runner_transport/**`
- `research/execution_control.clj`
- `research/ratification.clj`
- `benchmark/researcher_force_authorisation.clj`
- `benchmark/governed_authority_signing_request.clj`, `governed_authority_state.clj`
- matching research/benchmark tests

**Changes**

1. Require authenticated transport posture: loopback-only by default or TLS with explicit configuration; require adequate secret strength.
2. Authenticate method/path/body plus nonce/timestamp or a replay cache. Enforce a body-size limit **before** reading the full body and before expensive parsing.
3. Bind cancellation to signer authority, coordinator/assignment, scope, job, and monotonic epoch. Reject stale/replayed cancellations.
4. Claim work atomically before execution so duplicate delivery cannot execute side effects twice. If exactly-once cannot be guaranteed, document and enforce the narrower at-least-once/idempotency contract.
5. Bind successor ratification to the exact prior ratification root and carry forward its challenges; reject substituted self-consistent priors.
6. Bind force-authorisation policy resolution to `:policy/hash` and support all documented key representations (keyword and string), without silently skipping checks.
7. Make consumption/revocation checks mandatory by default, or fail closed when no checker is supplied. Make K3 currentness require an explicit current-head check; the default must not be “always current”.

**Regression tests**

- Captured request replay, wrong path/method, stale timestamp, and oversized pre-auth body are rejected.
- Non-loopback bind without explicit secure configuration fails.
- Cancellation from wrong coordinator, wrong scope, stale epoch, or replayed nonce is rejected.
- Concurrent duplicate delivery executes side effects once (or is explicitly deduplicated).
- Prior ratification with omitted challenges cannot be substituted.
- Keyword-keyed policy receives the same threshold checks as string-keyed policy; wrong policy hash rejects.
- Missing revocation/consumption checker or stale K3 state rejects by default.

**Validation:** `runner_transport_test.clj`, ratification/force-authorisation tests, relevant force-authorisation Clojure tests directly (or `bb test:unit` after P0-20), `bb test:unit`, `bb validate`.
**Size:** L. **Target confidence:** runner transport 30–35% → ≥80%; ratification/force policy 50–55% → ≥80%; K3 70% → ≥80%.

---

## 4. Phase 2 — Correctness, determinism, and bounded operation

### WS7 — Canonical and commitment correctness

**Findings:** P1-08, P1-09; `hash/round_trip`, definitions-hash and genesis/transition issues from the map.
**Primary files:**

- `framework/src/resolver_sim/hash/canonical.clj`, `round_trip.clj`
- `genesis.clj`, `canonical_transition.clj`, `configuration_head.clj`, `authority_state.clj`
- `definitions/registry.clj`
- canonical test suites and cross-language vectors

**Changes**

1. Resolve the key-collision design before changing code: choose an injective key encoding or reject ambiguous maps. Do not silently choose a survivor.
2. Unify set/map projection ordering across all canonical APIs. Remove locale-sensitive formatting and exactness-losing float/ratio formatting.
3. Reject oversized/negative uint256 values rather than truncating.
4. Make round-trip verification actually re-encode and compare bytes.
5. Require target roots, bind transition verifier-registry roots to the new configuration, and bind configuration heads to chain/protocol/target.
6. Bind authority-state envelopes to chain-instance scope and fix set-target validation; verify receipt outcome/fence and run verification during replay.
7. Replace non-canonical 32-bit `definitions-hash` with a proper domain-separated canonical hash or explicitly demote it from identity use.
8. Decide compatibility: version the affected canonical/schema artifacts or provide an explicit migration/re-verification path. Update `CHANGELOG.md` and frozen vectors only after the semantics are understood.

**Regression tests**

- Mixed `:a`/`"a"` keys and split-slash keyword collisions reject or encode injectively.
- Cross-projection ordering, locale, large-ratio, uint256 boundary, and round-trip disagreement tests.
- Nil target root, transition/config verifier-root mismatch, cross-chain/protocol transition, re-rooted receipt with altered outcome/fence all reject.
- Golden cross-language vectors are regenerated/verified only after the canonical decision is approved.

**Validation:** hash/canonical/conformance/genesis tests, `bb test:contracts`, `bb test:semantic-admission`, `bb validate`; run Rust/cross-language vector checks if canonical output changes.
**Size:** L. **Target confidence:** canonical 70% → ≥85%; genesis/transition/head/authority state 45–65% → ≥80%.

---

### WS8 — Yield arithmetic and schedule failure behaviour

**Findings:** P1-01, P1-02, P1-03; duplicate-tree P2 item.
**Primary files:**

- `framework/src/resolver_sim/yield/exact_math.clj`
- `yield/accounting.clj`, `partial_fill.clj`, `modules/liquid_lending.clj`
- `yield/market_state.clj`, `ops.clj`
- `yield_runtime_src/**`
- yield tests and cross-implementation vectors

**Changes**

1. Fix the BigInteger/BigInt type mismatch in `quantize-base-units`; test negative, zero, exact `Long/MAX_VALUE`, and above-int64 inputs.
2. Replace double-based settlement arithmetic with exact integer/rational paths. Explicitly specify rounding direction at each settlement boundary.
3. Change schedule lookup failures from permissive defaults to explicit failure/halted state. A malformed schedule must not produce full liquidity or `:normal` operation.
4. Make missing/unavailable module operations fail explicitly rather than appending a skippable no-op when correctness depends on execution.
5. Add a parity check between `yield_runtime_src` and `framework/src/resolver_sim/yield`, or remove the duplicate tree in favour of one source root.
6. Bound or review partial-fill future creation; use the owned/bounded executor model rather than unbounded cached-thread futures.

**Regression tests**

- Quantization clamps above `Long/MAX_VALUE` and never throws for documented inputs.
- Differential exact-vs-EVM/reference tests above 2^53 and at rounding boundaries; expected rounding direction is asserted.
- Malformed/missing rate, index, liquidity, and module-state schedules halt or reject rather than defaulting to full liquidity.
- Missing module cannot be silently skipped in a settlement path.
- Duplicate trees cannot drift (CI/task comparison).
- Concurrent partial-fill validation has bounded thread/resource usage.

**Validation:** `bb test:yield`, `bb test:yield-scenarios`, `bb test:strategic-contract`, `bb test:invariants`, `bb backstop`, `bb validate`.
**Size:** L. **Target confidence:** yield 60% → ≥85%; runtime duplicate parity established.

---

### WS9 — Economic verification and distribution integrity

**Findings:** P1-04, P1-24, P1-25.
**Primary files:**

- `framework/src/resolver_sim/economics/slash_distribution.clj`
- `economics/verification.clj`
- `yield/commitment_projection.clj`
- economics tests

**Changes**

1. Compare stored and recomputed awards by exact ID set/count and content, not positional `map vector` truncation. Reject extra or missing awards.
2. Extend independent verification to every per-row field, including `:unmet`, and reject duplicate rows rather than letting `into {}` collapse them.
3. Add collision detection to recursive commitment projections.
4. Ensure no economic report identity includes random/time-varying values in a consensus or verification root.

**Regression tests**

- Extra stored award with preserved final allocations → reject.
- Duplicate award IDs, altered per-row `:unmet`, missing row, and reordered rows → reject/accept only according to explicit canonical semantics.
- Two distinct keys that project identically → reject.
- Same economic inputs produce the same committed root across runs.

**Validation:** economics tests, `bb test:framework`, `bb test:unit`, `bb validate`.
**Size:** M. **Target confidence:** economics 65–68% → ≥85%.

---

### WS10 — Bounded execution, runner leases, and daemon supervision

**Findings:** P1-05, P1-06, P1-21, P1-22; P1-23; related P2 daemon items.
**Primary files:**

- `framework/src/resolver_sim/execution/parallel.clj`, `pro_rata/engine.clj`, `economics/payoffs.clj`
- `benchmark/runner.clj`, `distributed/**`, `report_daemon.clj`
- `resubmission/receipt_daemon.clj`
- `sensitivity/sentinel_client.clj`
- `monitoring/dashboard.clj`

**Changes**

1. Use timed `Future.get`/deadlines so quiescence begins when the deadline expires, not after blocked workers return. Ensure hung tasks are cancelled and executors are released.
2. Add lease renewal/heartbeat for long-running chunks, or size leases to a bounded plan with explicit renewal failures. Clean up claims on every failure path and make retry idempotent.
3. Remove side effects from inside `swap!`; compute claims/refusals from the new state returned by the CAS.
4. Fix report-daemon enqueue/scan races, prune completed historical interactions, and supervise daemon threads so unexpected throwables are reported and stop state is truthful.
5. Start the sentinel timeout before stdin writes, bound concurrent invocations, and confirm child reaping/future completion.
6. Add connection limits, socket timeouts, tracked client futures, and bounded accept-failure handling to the monitoring dashboard.
7. Bound evidence/manifest/lock-store reads by byte size, depth, and object count.

**Regression tests**

- First/all workers hang → bounded failure within configured timeout, executor terminated.
- Run beyond lease interval renews and completes; simulated worker crash can resume after bounded recovery.
- Concurrent local-coordinator calls never return phantom claims/refusals.
- Enqueue-versus-scan replacement is not silently dropped; completed interactions do not cause unbounded scans.
- Child that stops reading stdin times out and is reaped; daemon thread failure is visible.
- Idle/oversized connections do not exhaust the shared future pool; deep DAG returns a clean rejection rather than stack overflow.

**Validation:** execution/benchmark/resubmission/sensitivity tests, `bb test:integration:postgres`, `bb test:unit`, `bb validate`, plus focused concurrency/stress runs.
**Size:** L. **Target confidence:** runner 30% → ≥80%; report daemon 50% → ≥80%; parallel execution 65–72% → ≥85%; sentinel client 55% → ≥80%.

---

### WS11 — Host, publish, DB, and local-resource hardening

**Findings:** P1-10, P1-19; P1-23; P2 filesystem/process items.
**Primary files:**

- `framework/src/resolver_sim/publish/manifest.clj`, `publish_client.clj`
- `db/store.clj`, `db/xtdb.clj`, `db/pool.clj`, `commands/publication.clj`
- `server/session.clj`
- `io/**`, `commands/**`, `tooling/dev/**`

**Changes**

1. Require manifest paths to be relative, normalized, and confined to stage/target. Reject absolute paths, `..`, symlink escapes, and duplicate normalized paths. Re-verify promoted content against the certificate/request.
2. Parameterize SQL values; define and test a production TLS policy for JDBC/XTDB. Fix `commands/publication.clj` pool construction and closing.
3. Add session TTL, capacity limits, and caller/ownership binding if the server is exposed; otherwise make the local-only boundary explicit.
4. Replace predictable temp files/global lock dirs with safe temp creation and symlink-aware atomic operations. Use realpath/NOFOLLOW containment for run/scenario paths.
5. Remove `System/exit` from library handlers; allowlist subprocess environment variables.
6. Bound generic file/CAS/checkpoint reads; stop swallowing exceptions that make destructive operations or DB failures look successful.
7. Keep demo credentials/HTTP strictly in clearly marked disposable tooling; add timeouts and failure propagation.

**Regression tests**

- Absolute path, `..`, symlink, duplicate path, and request/manifest mismatch are rejected before any write.
- SQL injection strings are treated as data; production config rejects non-TLS DB settings where required.
- Publication partition trace constructs and closes the correct pool.
- Session expiry/capacity/ownership tests.
- Library handler returns an error map instead of exiting the JVM.
- Delete/reset failures are reported, not silently ignored.

**Validation:** publish/db/io/cli/server tests, `bb test:integration:postgres`, `bb test:unit`, `bb validate`.
**Size:** M–L. **Target confidence:** publish 55–60% → ≥80%; DB 55% → ≥80%; server 40% → ≥80%; commands 65% → ≥80%.

---

### WS12 — Fail-open validation primitives

**Findings:** P1-14, P1-15; related P2 status handling.
**Primary files:**

- `framework/src/resolver_sim/validation/suite_result.clj`
- `scenario/expectations.clj`
- `yield/invariants.clj`
- `evidence/attestation_bundle.clj`, `registry_validation.clj`, `summary.clj`, `attestation_policy.clj`

**Changes**

1. Require every check to carry an explicit recognized status; unknown/missing status must fail.
2. Unregistered invariants must fail as unknown, not count as satisfied. Expected-failure lists must not turn an unknown invariant into `:holds? true`.
3. Make bundle check aggregation distinguish pass/fail/warning/error/skip; errors and object/hash mismatches must not fall through to pass.
4. Make missing/unreadable registries visible and failing in strict mode. Summary parse failures must be reported, not dropped.
5. Return explicit status keywords and require callers to compare them; never rely on truthiness of `:policy-not-found`, `:error`, or `:skipped`.

**Regression tests**

- Status-less check, unknown status, unregistered invariant, and unknown expected-failure ID all fail.
- Missing object, hash mismatch, resolver error, unreadable registry, and malformed evidence file all produce a failing/visible result.
- Strict mode cannot pass with skipped consistency checks.

**Validation:** validation/scenario/evidence tests, `bb test:quick`, `bb test:unit`, `bb validate`.
**Size:** M. **Target confidence:** validation 65% → ≥85%; scenario 70% → ≥85%; evidence registry/bundle areas 30–50% → ≥80%.

---

## 5. Phase 3 — Inspect the unknown areas

**Goal:** remove all `—` entries from the hardening map before spending effort on 80→100 polish.

Run focused static reviews and record findings in `hardening.md`:

| Order | Area | Reason |
|---:|---|---|
| 1 | `contract_model/**`, `composition/**` | Replay/model/component trust can affect admission and verification. |
| 2 | `conformance/**` non-crypto, `framework/packages/**`, Rust code | Cross-implementation and supply-chain boundaries. |
| 3 | `manifest/**`, `run/**`, `registry/**`, `community/**` | Publication/registry/mailbox trust. |
| 4 | `privacy/**`, `extensions/**`, `protocols/**` | Access policy and extension/protocol confinement. |
| 5 | `sim/**`, `risk/**`, `claims/**` | Simulation/claim input and invariant fail-open behaviour. |
| 6 | `notebook_support/**`, notebooks, `examples/**`, tooling | Determine whether demo code feeds production trust decisions. |

For each area, produce:

- entry points and trust boundaries;
- fail-open/default/error behaviour;
- input/resource bounds;
- wiring versus test-only paths;
- confidence percentage and P0/P1/P2 findings;
- the narrow test command that would guard it.

**Scheduling rule:** any newly discovered area below 80% is inserted into Phase 1 or 2 according to exploitability, ahead of all 80→100 work.

---

## 6. Phase 4 — Release/supply-chain hardening and 80→100 polish

### WS13 — Build and CI provenance

**Scope:** `build/**`, `.github/workflows/**`, `scripts/**`, `Makefile`, `release-metadata.edn`, Solidity examples/tests, plus the extraction-era aggregate test/check blockers P0-20 and P1-27.

- Pin GitHub Actions and installer downloads to immutable commits/digests; verify checksums.
- Scope tokens to the minimum required steps; pin external checkouts to commits.
- Resolve the P0-20 aggregate test/runtime mismatch: either align the external Sew/protocol-model pins with the local `resolver-sim.composition.semantic` API or remove the stale runner-registry dependency from PRF-only evidence tests. Do not hide the failure by deleting meaningful tests.
- Resolve P1-27: make `check:load` use the correct source/dependency roots and re-baseline `check:defs` only after confirming which missing definitions are intentional extraction moves.
- Wire signed attestation/provenance into the release workflow; verify before upload/publish.
- Bind the signed distribution/variant to the caller-selected distribution and bundle variant; include source/definition inputs in provenance.
- Repair lab key encoding, stale Makefile targets, unsigned packet verification, and misleading signing scripts.
- Add Foundry tests for the example contracts and decide which prototype authorization semantics are production-intended. If `Treasury.sol` amount flexibility is intentional, document it prominently; otherwise bind amount into the signed authorization.
- Add fuzz/invariant tests for the Solidity examples and high-s/malformed-signature/cross-chain replay cases.

**Validation:** workflow dry-runs where safe, release dry-run in a disposable environment, Foundry suite, `bb test:unit`, `bb validate`, `bb backstop`.
**Size:** M–L. **Target confidence:** CI 35% → ≥80%; scripts 40% → ≥80%; build 55% → ≥80%.

### 80→100 polish (only after the floor is reached)

- Expand fuzz/property/model-based tests around canonical encoding, transport replay, allocation, and settlement.
- Reduce duplicate source trees and remove/quarantine legacy insecure APIs rather than leaving them callable.
- Improve operational metrics, structured audit logs without secrets, and failure diagnostics.
- Add performance work only with correctness baselines in place.
- Re-run the full map and justify every confidence increase with a named test or review artifact.

---

## 7. Sequencing and parallel execution

### Critical path

`H0.1 → H0.2 → WS1/WS2/WS3/WS4 (parallel) → WS5/WS6 → Phase 2 workstreams → Phase 3 unknown inspection → Phase 4`

WS7 canonical work should start its **design/compatibility decision** early because other workstreams may depend on root semantics, but implementation should land in small, coordinated changes after the P0 trust boundaries are stable.

### Safe parallel lanes

| Lane | Workstreams | Coordination needed |
|---|---|---|
| A | WS1 accountability/quorum/package | None with B/C except shared test utilities. |
| B | WS2 resubmission | Coordinate with WS3 on publisher/key verification helpers. |
| C | WS3 signing/envelopes/loading | Coordinate with WS7 on canonical/domain changes. |
| D | WS4 custody | Coordinate with WS3 on signing helpers and WS6 on authority binding. |
| E | WS5 allocation/assurance | Coordinate with WS7 on roots/Merkle and WS12 on fail-open status semantics. |
| F | WS6 research transport/ratification | Coordinate with WS3/WS4 on signing and authority. |
| G | WS8/WS9 yield/economics | Coordinate on commitment projections and shared yield runtime. |
| H | WS10 execution/daemons | Coordinate with WS2 on receipt daemon and WS6 on runner transport. |
| I | WS11 host/DB/publish | Mostly independent; coordinate DB integration test fixtures. |
| J | WS12 validation primitives | Land early if possible; other lanes must update tests that relied on fail-open statuses. |

Before parallel work, each agent must state its intended files. Avoid simultaneous edits to shared canonical registries, invariant registries, evidence registries, common test fixtures, and demo notebooks.

---

## 8. Definition of done

### Per finding

- [ ] Finding re-confirmed and, where useful, reproduced.
- [ ] Regression test fails on the old behaviour and passes on the new behaviour.
- [ ] Fix addresses the root cause and fails closed for missing/malformed/unknown inputs.
- [ ] Production/CLI path is wired to the hardened check; legacy bypass is removed or unreachable.
- [ ] Narrow tests pass, followed by `bb fmt`, `bb lint`, `bb validate`, and the relevant broader suite.
- [ ] `hardening.md` updated with the evidence and new confidence.
- [ ] `CHANGELOG.md` updated if an interface/contract/CLI/schema/canonical/persisted behaviour changed.

### Per phase

- [ ] Phase 0: classpath, baseline, and PRF-only hardening lane are in place. Not closed: `check:load` and `check:defs` fail (P1-30, P1-31).
- [ ] Phase 1: every P0 has a regression test and closed production path; no P0 remains accepted as “expected behaviour”.
- [ ] Phase 2: every P1 has a fix or an explicitly accepted, documented risk with owner and expiry.
- [ ] Phase 3: no major area remains `—` in `hardening.md`.
- [ ] Phase 4: all areas ≥80%; only then schedule 80→100 improvements.

### Final release gate

Run and record:

```text
bb test:quick
bb test:hardening
bb test:unit
bb test:yield
bb test:invariants
bb test:integration:postgres
bb test:semantic-admission
bb validate
bb backstop
```

Also run the Foundry suite, Rust/cross-language vectors, notebook checks, and release/provenance dry-run when those surfaces change. The force-authorisation Python task is `bb test:forensic-validate` (currently stale: its test file is absent); Clojure force-authorisation tests run through the relevant namespaces or `bb test:unit` once P0-20 is resolved.

---

## 9. Decisions needed before implementation

1. **Legacy acceptance:** which currently accepted unsigned/legacy artifacts are intentionally supported? Each needs an explicit versioned compatibility path rather than a fail-open default.
2. **Trusted key source:** what is the authoritative key registry for chain signatures, shared attestations, publisher statements, and runner transport? The answer must not be the artifact itself.
3. **Custody authorization model:** what proof authorizes a subject root, and is the daemon intended for multi-process/same-UID production use or only a controlled demo?
4. **Transport exposure:** is research runner transport ever non-loopback? If yes, TLS/certificate/secret-rotation requirements must be specified.
5. **Canonical compatibility:** are root-changing canonical fixes allowed to create new schema/commitment versions, and how will historical artifacts be re-verified?
6. **Admission lifecycle:** what retention/compaction policy preserves replay protection while allowing indefinite new reservations?
7. **Production scope:** which example Solidity/tooling paths are production-intended versus explicitly demo-only? Demo-only code should be clearly isolated and excluded from production claims.
8. **Test gate ownership:** which new adversarial tests become mandatory CI gates, and which external suites (Foundry/Rust/Postgres) must be added to CI first?

---

## 10. Tracking table

Update this table as work lands, and mirror confidence changes into `hardening.md`.

| Workstream | Findings | Owner/agent | Status | Regression tests | Gates passed | Confidence evidence |
|---|---|---|---|---|---|---|
| H0 baseline | P0-01, P0-20, P1-27, P1-28, P1-29, P1-30, P1-31, P1-33 | Unassigned | **In progress** | `bb test:hardening` 284/984; `test:quick`, `test:evidence` pass | `bb validate` pass | Blocked on decisions P1-30 and P1-31 for check:load and check:defs. |
| WS1 trust decisions | P0-02/05/06 | Unassigned | Not started | Not started | Not run | Pending. |
| WS2 resubmission | P0-03/04, P1-07 | Unassigned | Not started | Not started | Not run | Pending. |
| WS3 signing/loading | P0-07/08/09/17, P1-16/17/18 | Unassigned | Not started | Not started | Not run | Pending. |
| WS4 custody | P0-10/11/12, P1-20 | Unassigned | Not started | Not started | Not run | Pending. |
| WS5 allocation/assurance | P0-13/14/15/16, P1-25/26 | Unassigned | Not started | Not started | Not run | Pending. |
| WS6 research transport | P0-18/19, P1-11/12/13/26 | Unassigned | Not started | Not started | Not run | Pending. |
| WS7 canonical/commitments | P1-08/09 | Unassigned | Not started | Not started | Not run | Pending. |
| WS8 yield | P1-01/02/03 | Unassigned | Not started | Not started | Not run | Pending. |
| WS9 economics | P1-04/24/25 | Unassigned | Not started | Not started | Not run | Pending. |
| WS10 execution/daemons | P1-05/06/21/22/23 | Unassigned | Not started | Not started | Not run | Pending. |
| WS11 host/DB/publish | P1-10/19/23 | Unassigned | Not started | Not started | Not run | Pending. |
| WS12 validation primitives | P1-14/15 | Unassigned | Not started | Not started | Not run | Pending. |
| Phase 3 unknown areas | New findings TBD | Unassigned | Not started | N/A | N/A | Pending. |
| WS13 build/CI/release | Build/CI findings | Unassigned | Not started | Not started | Not run | Pending. |
