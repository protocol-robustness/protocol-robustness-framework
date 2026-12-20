# Security Model

**Status:** Canonical framework-level security model. The former Sew-specific
simulator threat model is preserved at
[`archive/SEW_SECURITY_MODEL.md`](archive/SEW_SECURITY_MODEL.md).

## 1. Security objective

PRF's security objective is not "the protocol is secure" in the abstract. It is
narrower:

> Given an explicit protocol model, extension set, authority context, and
> execution inputs, can the permitted behaviors be explored and can an
> independent party verify which result was produced and why it was admitted?

The framework targets **emergent failures**: failures that arise from the
interaction of individually valid operations across actors, time, ordering,
concurrency, and economic incentives. These are the failures that per-function
unit tests and static checks often miss.

## 2. What the model covers

| Class | Examples |
|---|---|
| Liveness | Capacity exhaustion, rational withdrawal, queue starvation, expiry before resolution |
| Economic | Fee amplification, free-option griefing, cartel behavior, incorrect incentive thresholds |
| Governance/authority | Mid-flight authority rotation, stale grants, authorization rebound to the wrong state or target |
| State and ordering | Same-block races, reorg/idempotence, double finalization, status desynchronization |
| Extension and supply chain | Wrong provider, incompatible capability, unpinned dependency, substituted implementation |
| Evidence and provenance | Output-hash-only claims, missing inputs, signature/integrity confusion, replayed or transplanted evidence |

The framework does not assume these classes are exhaustive. A protocol threat
model must add its own domain-specific failure modes.

## 3. Trust boundaries

### 3.1 Protocol adapter boundary

The protocol adapter is trusted to define protocol semantics correctly and
deterministically. The framework cannot prove that the adapter matches the
intended protocol or a deployed contract.

Adapter code must not make protocol meaning depend on hidden filesystem,
network, database, wall-clock, or process-global state. External protocol
packages are selected explicitly through dependency aliases; the default
framework classpath must not silently acquire them.

### 3.2 Extension package boundary

Extension packages are executable code, not data-only plugins. In the current
in-process model, a Clojure extension has the JVM process's privileges. The
extension system provides:

- explicit package and capability identity;
- versioned public source facades;
- declared dependencies and immutable source pins where qualified;
- frozen capability resolution and collision detection;
- content-addressed descriptors and plans.

It does **not** provide sandboxing, process isolation, or protection from a
malicious extension that has already been allowed to execute. Capability
contracts and conformance tests contain known failure modes; they do not prove
arbitrary-code safety. Treat installing an extension as a code-trust decision.

### 3.3 Authority boundary

Artifact integrity, authentication, and authorization are separate:

- content addressing establishes that bytes match a commitment;
- signatures and provenance can establish who produced or reviewed an artifact
  under a declared identity policy;
- authority establishes whether a specific operation is permitted for the exact
  state, target, transition, and context.

A valid signature is not authorization. A successful simulation is not a live
grant. Force-authorisation and held-custody packages remain simulation-only
unless a separately qualified authority and deployment path establishes live
execution rights.

### 3.4 Evidence boundary

Evidence must bind enough context to prevent substitution and replay:

- application and protocol identity;
- exact inputs, policy, and extension/package/resolution roots;
- semantic predecessor and successor state where applicable;
- execution and result roots;
- verification profile and verifier identity.

Evidence verification establishes internal consistency and, where implemented,
independent semantic reconstruction. It does not establish that the model was
complete or that the asserted off-chain facts were true.

### 3.5 External repository boundary

Extracted repositories are pinned by immutable revision. A pin establishes
source identity, not endorsement, release qualification, or security audit.
The owning repository's manifest, qualification evidence, and status determine
what may be claimed.

## 4. Adversary model

The framework considers, within each declared profile:

- participants attempting unauthorized or economically advantageous sequences;
- actors controlling multiple identities or escalation levels;
- stale or reordered operations across time and block boundaries;
- governance actors using valid authority in harmful sequences;
- extensions that are missing, incompatible, substituted, or malicious within
  the limits of the in-process execution model;
- producers that omit evidence, relabel claims, or reuse valid artifacts in the
  wrong context.

Network-level adversaries, consensus attacks, oracle manipulation, MEV
infrastructure, and deployed-contract exploit paths require additional models
and evidence unless explicitly included by a profile.

## 5. What is not tested by default

Unless a scenario, benchmark, or conformance profile explicitly includes it,
a PRF run does not establish:

- Solidity/EVM equivalence or bytecode correctness;
- reentrancy, storage-layout, or compiler-level safety;
- production key management, operational security, or deployment integrity;
- economic behavior outside the modelled strategies and parameters;
- universal fairness, collusion resistance, or incentive compatibility;
- security of an external extension's implementation beyond its declared
  tests and qualification;
- process isolation or containment of malicious extension code.

## 6. What a passing run means

A passing run means the selected claims held for the selected inputs and
profile. It is a bounded result.

For a stronger claim, an adopter must:

1. define the protocol state, successor, admission, and authority rules;
2. declare the assets, actors, threat model, and economic assumptions;
3. select the applicable extension and verification profiles;
4. provide positive, negative, adversarial, and sensitivity evidence;
5. bind the result to the exact source, dependency, and execution identities;
6. obtain independent review or verification where the claim requires it.

See [`architecture/ADOPTER_RESPONSIBILITIES.md`](architecture/ADOPTER_RESPONSIBILITIES.md)
for the adopter contract.

## 7. Extension-specific security expectations

Executable extensions should satisfy the qualification gates in
[`extensions/extension-repo-separation.md`](extensions/extension-repo-separation.md):

- clean-consumer dependency resolution;
- public-API-only imports;
- positive, negative, and malformed-provider composition tests;
- explicit failure behavior for missing or incompatible dependencies;
- authority and economic-safety checks where custody or privileged effects are
  involved;
- retained source, dependency, test, and qualification identities.

These gates support a scoped qualification claim. They are not a security
audit and do not establish live authority.

## 8. Related documents

- [`SYSTEM_OVERVIEW.md`](SYSTEM_OVERVIEW.md) — extension and ownership map
- [`ROBUSTNESS_FRAMEWORK.md`](ROBUSTNESS_FRAMEWORK.md) — validation and evidence model
- [`research/FORCE_AUTHORISATION_AND_CUSTODY_THREAT_MODEL.md`](research/FORCE_AUTHORISATION_AND_CUSTODY_THREAT_MODEL.md) — force-authorisation and custody threat model
- [`architecture/ADR-0005-framework-extension-packages.md`](architecture/ADR-0005-framework-extension-packages.md) — package, resolution, and assurance model
- [`forensic/TRUST_MODEL.md`](forensic/TRUST_MODEL.md) — enforced versus recorded controls
- [`requirements/sybil-mitigation-roadmap.md`](archive/sew/requirements/sybil-mitigation-roadmap.md) — Sybil-specific requirements
