Semantic Composition V1 — Specification
Status
Active — Phase 2A (authoritative constructor) + Phase 2C (benchmark integration).
The implementation contract below supersedes the fixed Sew module inventory
and capability-to-module derivation described in earlier revisions of this
document.

Purpose
This specification defines `semantic-composition.v1`: the canonical identity of a protocol's operational semantics, binding a frozen extension resolution to a set of operational module descriptors, capability identities, and policy roots. A semantic composition is the authoritative declaration of *which* semantics govern a run — not merely a label, but a content-addressed, tamper-evident commitment that propagates through evidence, finalization, and completion.

Design principles:
    • Composition identity is content-addressed: the root is `sha256(DOMAIN_TAG || canonical-bytes(projection))` where the projection excludes the root itself (self-hash field, never enters a preimage).
    • The composition root is committed upstream at three independent layers: (1) the scenario input in the committed `input_set` (covered by `input_set_root`), (2) the evidence bundle-root hash (via `:results` entries carrying `:semantic-composition-root`), and (3) the finalization `final_ref` projection. An attacker cannot substitute a different composition without breaking at least one of these independent commitments.
    • Legacy (non-authoritative) runs carry `semantic_composition_root = ""` (empty string). The empty string is a legitimate value when no composition is declared; it is distinct from a non-empty root.
    • Domain separation is enforced by the domain tag, NOT by prefix. The `SEMANTIC_COMPOSITION_V1` tag is registered in `resolver-sim.hash.canonical/domain-tags` and is NOT the same tag as CC3's `PRF_COMMAND_LINEAGE_*` tags (no aliasing).

1. Terminology

Semantic Composition
A map carrying the closed set of portable fields listed in §2. Its root is
self-hashed over the same fields except `:semantic-composition/root`.

Composition Root
A `sha256:`-prefixed reference (e.g. `"sha256:49be81da..."`) produced by `resolver-sim.composition.semantic/composition-root`. The reference format is `sha256:` + 64 lowercase hex digits.

Self-hash field
A field whose value is derived from the hash of the object *excluding* the field itself. `:semantic-composition/root` is the sole self-hash field in semantic-composition.v1. It is stripped from the projection before hashing (per `self-hash-keys` in `resolver-sim.hash.canonical`, canonical.clj:1290).

Domain Tag
The ASCII string `"SEMANTIC_COMPOSITION_V1"` (registered as `:semantic-composition-v1` in `domain-tags`, canonical.clj:334). The domain tag is UTF-8 encoded and prepended to canonical bytes before SHA-256.

Projection
The canonical composition body produced by
`resolver-sim.composition.semantic/portable-body`. The root is computed over
that body with `:semantic-composition/root` removed.

2. Schema

Every semantic-composition.v1 artifact MUST carry the following keys:

| Key | Type | Required | Description |
|-----|------|----------|-------------|
| `:semantic-composition/version` | integer | yes | MUST be `1` |
| `:semantic-composition/profile` | keyword | yes | Semantic profile |
| `:semantic-composition/requested-capabilities` | vector of capability keys | yes | Explicit requested capability keys `[kind id]` |
| `:semantic-composition/resolution-root` | string (sha256 ref) | yes | Root of the frozen extension resolution snapshot |
| `:semantic-composition/packages` | map | yes | Resolved package identities and roots |
| `:semantic-composition/capabilities` | map | yes | Capability keys to committed descriptor projections |
| `:semantic-composition/dependencies` | vector | yes | Resolved capability dependency edges |
| `:semantic-composition/selected-capabilities` | set | yes | Resolved capability keys `[kind id]` |
| `:semantic-composition/provider-package-roots` | set of strings | yes | Resolved provider package roots |
| `:semantic-composition/action-modules` | vector | yes | Flattened selected action members |
| `:semantic-composition/state-modules` | vector | yes | Flattened selected state-region members |
| `:semantic-composition/invariant-modules` | vector | yes | Flattened selected invariant members |
| `:semantic-composition/policy-bindings` | map | yes | Policy keys to resolved schema roots |
| `:semantic-composition/root` | string | yes | Recomputed by `verify-portable!` from the exact closed body |

No other keys are permitted in portable material. Unknown or missing keys are
rejected by `semantic/verify-portable!`. The in-memory result of
`compose-authoritative` also carries the resolver snapshot for admission use;
that runtime value is not part of the portable body. Admission requiring
extension declarations must receive that verified snapshot separately and
fails closed when it is unavailable.

3. Capability-Owned Semantic Declarations

Capability manifests may declare protocol-owned semantics using these optional
identity fields:

| Capability field | Shape | Meaning |
|------------------|-------|---------|
| `:semantic-operation-classes` | map of qualified operation keyword to class | Classifies an operation as `:ordinary`, `:force-authorisation-override`, or `:never-overrideable`. |
| `:semantic-composition/modules` | map with `:actions`, `:state-regions`, and/or `:invariants` | Declares the module members activated when the capability is selected. Members are keywords, strings, or non-empty vectors of those values. |
| `:semantic-composition/policy-schema-refs` | map of policy key to qualified schema id | Binds a policy key to a schema root resolved for the selected capability. |

These fields are part of the capability descriptor projection. Their exact
values therefore contribute to capability, package, and extension-resolution
identity. Resolution must include each declared schema root and a unique
provider package root. Core composition derives module members and policy
bindings only from the selected rooted resolution; it has no protocol-specific
module inventory.

The held-admission boundary retains only protocol-neutral exceptional override
operation identities. Other operation classes are accepted only when exactly
one selected capability declares them in a verified rooted resolution with
exactly one provider package root. Missing, conflicting, invalid, or unrooted
declarations classify as `:never-overrideable`.

The Sew force-authorisation action, state-region, invariant, and operation
identities are declared by the Sew-owned extension package. PRF core does not
define those identities.

4. Module Materialization

There is no separate module descriptor object in the current semantic
composition. The composer flattens members declared by selected capabilities
into distinct action, state-region, and invariant vectors. Module member
identities are opaque to PRF. `state-region-invalidation` applies the generic
check to region keys supplied by the owning extension.

5. Root Construction

```
portable-body(composition) :=
    resolver-sim.composition.semantic/portable-body(composition)
    ;; excludes runtime-only resolution snapshot

projection :=
    project-canonical-safe(dissoc portable-body :semantic-composition/root)

ROOT = sha256-ref(
    SHA256(
        UTF8("SEMANTIC_COMPOSITION_V1")
        ||
        canonical-bytes(projection)
    )
)
```

Where:
- `canonical-bytes` follows `resolver-sim.hash.canonical` type-tagging rules (§4.2 of CANONICAL_HASH_SPEC_V1): null=0x00, bool=0x01, int=0x02, string=0x03, list=0x04, map=0x05
- Maps are sorted by canonical key encoding (type precedence then lexicographic)
- Type tags are 1 byte; strings are `tag || 4-byte LE len || UTF-8 bytes`; ints are `tag || 8-byte BE signed`
- The root field itself is NOT part of the preimage

6. Validation Rules

A semantic-composition.v1 MUST satisfy:

    • `verify-portable!` (structural and identity): requires the exact portable key set and supported version, validates the closed material, then recomputes and checks `:semantic-composition/root`.
    • Module vectors MUST have distinct, valid member identities. The authoritative constructor derives them from selected capability declarations; portable validation checks their closed shape and the composition root.
    • `validate` checks the in-memory composition's module shape; authoritative construction derives that shape from resolution declarations.

Construction:
    • `compose-authoritative` (production): derives every field from a canonical extension resolution. Caller supplies profile, `extension-map`, `requested-capabilities`, and resolution opts (`:schemas`, `:runtime-profile`, `:sealed?`, `:effect-schemas`). Fails closed on any resolution failure.
    • `build` (legacy/fixture): manual constructor. It is not an authoritative production path.

7. Profile

The caller supplies a keyword profile to `compose-authoritative`. It is
committed into the portable body; the current constructor does not derive it
from capability profiles.

8. Policy Binding

Policy bindings are derived from selected capabilities' policy-schema references
and the matching resolved schema roots. Conflicting schema references or
unresolved roots invalidate composition. Domain policy validation remains the
owning extension's responsibility.

9. State-Region Invalidation

`state-region-invalidation` checks that a world-state map does not contain
extension-owned live state keys when the active composition does not select
them. The extension supplies the keys; core applies the generic check.

10. Benchmark Integration (Phase 2C)

10.1 Scenario Input Declaration

A benchmark scenario input MAY declare a semantic composition by carrying:

    ```edn
    {:scenario/id :s
     :semantic-composition
     {:schema "semantic-composition.v1"
      :semantic-composition/root "sha256:49be81daef2e3c1d6a3a6440671d7816d29b933934c527c53f83d93d5378ddd1"}
     :execution-mode :authoritative}
    ```

    • `:semantic-composition/root` references the composition root (§4).
    • `:execution-mode :authoritative` marks the run as composition-authoritative.
    • The scenario input is committed in the `input_set` (covered by `input_set_root`).

10.2 Evidence Propagation

Each evidence result entry carries `:semantic-composition-root` — the composition root string (or nil for legacy results without composition). The bundle-root commitment (`hashable-evidence`) covers `:results` entries (excluding `:scenario/artifacts` only), so `:semantic-composition-root` is part of the committed evidence hash. Stripping or substituting the root without re-stamping `:evidence/hash` fails the bundle-root verification.

10.3 Finalization

`finalization.json` carries `semantic_composition_root`:
    • Non-authoritative (legacy): `""` (empty string)
    • Authoritative: the composition root string

The finalization projection (`prf/benchmark-finalization/v1`) includes `semantic_composition_root`, which feeds the `final_ref` hash. A different composition root yields a different `final_ref`.

10.4 Completion

`completion.json` carries `semantic_composition_root` with the same value as finalization. The verifier checks finalization == completion consistency.

10.5 Verification Checks (Phase 2C)

The verifier (`resolver-sim.benchmark.verify`) performs these checks:

    • `semantic-composition-root`: finalization `semantic_composition_root` == completion `semantic_composition_root` AND present in finalization.
    • `authoritative-composition-presence`: when `input_set` declares authoritative, the finalization must carry a non-empty root AND evidence results must agree. (Anti-downgrade)
    • `composition-root-derivation`: when authoritative, the root derived from the committed scenario input MUST equal the root derived from evidence results. (Anti-substitution)

The independent authoritative discriminator is the `input_set` itself — scenario input snapshots are committed via `input_set_root`. An attacker cannot strip or substitute the composition root in evidence without also changing the committed scenario input, which would break the `input-set-root` check.

11. Root Comparison

Composition roots are `sha256:`-prefixed 64-hex-digit references. Comparison is exact string equality on the full reference form (including prefix). The CC3 composition root (`resolver-sim.composition.v1/composition-root`) is bare hex (no prefix) and is distinct from the Phase-2A root — the two systems are domain-separated by tag (`PRF_COMPOSITION_V1` vs `SEMANTIC_COMPOSITION_V1`) and MUST NOT be compared directly.

12. Legacy Compatibility

    • When no `:semantic-composition` is present in the scenario input, the run is non-authoritative: `input_set_declares-authoritative?` returns nil/false, `semantic_composition_root` is `""` everywhere, and all Phase 2C checks pass trivially.
    • The `:semantic-composition/root` key name in EDN (`.clj` maps) corresponds to the JSON field `semantic_composition_root` (underscore) in `finalization.json`/`completion.json`. Evidence results use the kebab-case `:semantic-composition-root` key.

13. Security Considerations

    • Root substitution: The `composition-root-derivation` check prevents substituting composition B while leaving the committed scenario at A. Even if an attacker rewrites evidence/finalization/completion to carry root B and recomputes `final_ref`, the committed scenario input (covered by `input-set-root`) still carries root A, so the derivation check fails.
    • Root stripping: The `authoritative-composition-presence` check prevents stripping `:semantic-composition-root` from evidence results to downgrade to legacy. Stripping changes the bundle-root hash (since results are part of `hashable-evidence`).
    • Cross-domain aliasing: The `SEMANTIC_COMPOSITION_V1` tag is distinct from `BENCHMARK_INPUT_SET_V1` and `PRF_COMPOSITION_V1` tags, preventing hash collisions across domains.
    • Profile mixing: Mixed capability profiles fail closed during construction; the composition builder throws rather than silently selecting a profile.
