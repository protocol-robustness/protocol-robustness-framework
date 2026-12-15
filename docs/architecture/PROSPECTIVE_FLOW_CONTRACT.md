# Prospective Cancellation — Shared Transition Contract

Status: reference implementation in progress. The shared boundary supports an
in-memory store and a deployment-keyed filesystem store with process locks,
atomic replacement, file and directory fsync, and restart recovery. Production
world-store integration and external-chain atomicity are not implemented.
Implementation:
`framework/src/resolver_sim/canonical_transition.clj` (canonical identity,
fence/commit/replay/receipt boundary, independent receipt reconstruction,
in-memory reference store, and durable filesystem store),
the external Sew package's `resolver-sim.cancellation.prospective` namespace
(signed party intent and permit, ordinary SEW lifecycle adapter), and
`framework/src/resolver_sim/allocation/certified_cancellation.clj` (signed 2-of-3
certified allocation decision, pre-randomness cancellation, and a competing
allocation-progress transition through the same world slot). Both adapters
support a shared deployment world store when given the same store and key.
They remain reference adapters: the filesystem store recovers committed state
and receipts after process restart, but does not replace the application's
authoritative world store or guarantee atomicity with external chain effects.
Normative roots: none

Blocked by:

1. integration of this boundary with the authoritative production world store
   and atomic effect publication;
2. validation that a supplied deployment root is the active deployment's
   authoritative identity;
3. integration with the primary SEW and allocation orchestrators.

The GAP-F choice stands decided: additive prospective path; retrospective
artifacts untouched.

## Shared transition boundary and V1 scope

The reusable contract is operation-specific authority followed by one shared
fenced transition, committed state/effects, and a verifiable receipt. The
boundary binds deployment, stable resource contention key, operation/replay
identity, profile root, authority root, predecessor root, fence version,
successor root, and effects root. It serializes every profile against the
deployment's shared world slot; a profile cannot obtain a separate lock by
changing its lifecycle version.

The first two consumers are ordinary sender/recipient SEW cancellation and
certified pre-randomness allocation cancellation. Ordinary cancellation uses
the existing SEW lifecycle operations and can record agreement without ending
escrow. Certified cancellation requires its own signed 2-of-3 panel certificate
and is open only in `:allocation-committed`; allocation progress uses the same
resource fence, and `:randomness-requested` closes cancellation. Disputed
escrow timeout, force-authorisation cancellation, protected-capital
cancellation, reservation expiry, and command-lineage termination remain
separate profiles or compositions. They do not inherit either authority rule.

The memory reference store commits state and effects in one atom update. The
filesystem store serializes processes with an OS file lock and publishes the
complete state and receipt journal through one atomic replacement; exact
replay works after reopening. Neither adapter commits effects to an external
chain. The application's production store must implement the same
compare-and-transition contract and ensure chain effects are enforced by the
executing contract. Independent verifiers
must reconstruct the successor and effects roots from the authoritative
predecessor, profile derivation, and authority evidence.

## 0. Reuse decisions per primitive

| Primitive | Decision | Notes |
| --- | --- | --- |
| Party-command structure & identity | ADAPT | Intent generalizes the envelope under NEW domain tag `SEW_PARTY_CANCELLATION_INTENT_V1`. |
| signed-external-decision | REUSE verbatim | `sign-envelope`/`verify-envelope`, trust-policy keys/roles/statuses. |
| Stable contention key | SHARE | Deployment root plus target id; lifecycle profile and version are policy identity, never separate locks. |
| Cancellation window & lifecycle-head | REUSE + REGISTER PROFILE | Ordinary SEW, probabilistic-allocation, and disputed-timeout profiles are implemented; timeout remains a separate authority profile. |
| Authority-policy & key identities | REUSE | Rooted `sew-party-cancellation-policy.v1`; ed25519 roles. |
| Refund / terminal-effect builders | REUSE kinds, DEFER kernel | Single kernel call site stays M6. |
| Receipt primitives | ADAPT pattern later | `applied-effect-receipt.v1` recompute-valid pattern; CC3 idempotency model. |
| Authorization slot on applied statement | DO NOT CHANGE TYPE IN V1 | Slot is ADDRESSED BY AN ANTECEDENT ROOT and its resolved artifact carries the retro-attesting command — exact projection pinned in §3. |

## 1. Artifact A — `party-cancellation-intent`

Signed envelope, NEW domain tag `SEW_PARTY_CANCELLATION_INTENT_V1`; closed
top-level envelope; unknown keys rejected; tagged bindings, never nil.

### Signer consent scope

The signature commits EXACTLY: state-before snapshot root; lifecycle head +
profile/version; related-claims scope IF bound (tagged); claimant option IF
bound (tagged); `:protocol/id`; intended effect class (recomputed
deterministically at issuance from bound roots — never invented). Validity is
lifecycle-sequence bounds only; no wall-clock field is signed or consulted
(§6). Nothing issued later may widen this scope.

### Binding representation and POLICY VALIDATION

Optional scopes use tagged closed values:

```clojure
{:binding/status :not-applicable}
{:binding/status :bound :binding/root "sha256:…"}
```

Field-absent and nil are both refused. **`:not-applicable` is not a bypass**:
permit issuance MUST verify against the rooted policy for THIS operation and
escrow state that each optional scope may lawfully be unbound. Policy declares
required/optional scopes per operation kind; a `:not-applicable` on a
policy-required scope fails issuance with `:permit/scope-not-permitted`.
Syntactic explicitness never substitutes for scope authority.

### Binding table (deployment-identity corrected)

| # | Required binding | Intent field | Status |
| --- | --- | --- | --- |
| 1 | Chain/protocol + DEPLOYMENT identity | `:protocol/id` is necessary but NOT sufficient — see blocker below | open blocker |
| 2 | Escrow identity | `:target {:kind :sew/escrow :id :workflow/id}` — workflow ids are plain strings today (`sew_escrow_snapshot.clj`); they commit no deployment identity | field exists; strength pending #1 |
| 3–12 | party/principal · action · state-before root · lifecycle head+version+window assertion · conflict key · policy root · tagged scopes · nonce/event-id + replay rule | as specified in Signer consent scope and prior revision | unchanged |

**Deployment-identity blocker.** Two deployments running the same protocol,
with identical workflow identifiers and equivalent policy, would produce
byte-identical intents under `:protocol/id` alone — cross-deployment replay of
a signed intent is therefore NOT yet excluded. The intent must additionally
bind either `{:protocol-genesis/root … :chain-instance-genesis/root …}` or an
existing deployment root that provably commits both (none exists in this
layer; resubmission's derived `chain/id` is family-local and does not
qualify). Acceptance test once bound: same protocol + same workflow id + same
party + same policy on DIFFERENT deployments ⇒ different signed-intent roots,
and permit transplantation between them rejected by the serialization seam.
Until then `:protocol/id` must not be described as sufficient.

## 2. Artifact B — `prospective-permit`

Fields: `:permit/schema` · `:intent/root` · verified `:principal` ·
`:window/state :open` + profile id/version ·
`:fence {:snapshot-root :lifecycle-head-root :expected-version}` ·
`:conflict/key` · `:effects/intent-kind` · `:policy/root` ·
`:issuer {:role :key-id}` · `:issuer-config/root` · `:lifecycle-bounds` ·
`:permit/root`. Domain tag at implementation:
`SEW_PARTY_CANCELLATION_PERMIT_V1`.

## 3. Artifact dependency DAG (blocking correction #1)

### 3.1 The authorization slot: LOOKUP ADDRESS + preconditions commitment — not an authorization-material commitment

The apparent cycle `statement root → command root → statement root` does not
exist because the authorization slot is **addressed by an antecedent root**
and the retro-attestation lives in the ARTIFACT FOUND AT THAT ADDRESS:

```
plan(snapshot, policy, principal)
  → preconditions/root  P                       (antecedent)
statement S commits :authorization/root = P     (ordinary_admission_test.clj:27)
R = H(S)                                        ; final statement root
command C = H({schema, :cancel, principal, R})  (party_command.clj:11-13;
                                                 ordinary_admission_test.clj:31-40)
resolver maps address P → artifact {:artifact/root P :party-command C}
                                                (ordinary_admission_test.clj:43)
admission resolves :authorization roots, pulls :party-command from the
artifact at that address, verify-command(C) asserts C.subject-root == R
                                                (admission.clj:108-115)
```

Dependency order: `P ← plan`; `R ← {…, P}`; `C ← R`. Acyclic. The command is
a RETROSPECTIVE attestation of the finished statement; it is never an input
to computing that statement's root.

**Commitment semantics of P — the five required answers:**

1. **Exact canonical projection of P:** the preconditions map
   `{preconditions/schema, workflow/id, party, principal,
   preconditions/errors}` rooted under `SEW_PARTY_CANCELLATION_PRECONDITIONS_V1`
   (`party_preconditions.clj:14-19`). Nothing else.
2. **Is C part of that projection?** NO. Changing, substituting, or removing
   the command does NOT change P, and therefore does NOT change R.
3. **What does the admission result bind?** `:authority {stage, command-root
   (= the SLOT address P), verified?, principal, reason}` inside the hashed
   admission base (`admission.clj:110-115`, `admission-root :15`). It commits
   the verification OUTCOME and bound principal — but records only the slot
   ADDRESS as `:command-root`; it does NOT record the command's own root C or
   the signing key-id.
4. **Missing / substituted / wrong-principal commands:** fail closed —
   unresolvable slot ⇒ `verified? false` ⇒ blocking `:authority/forbidden`;
   wrong principal ⇒ `:key-principal-mismatch`; bad shape/signature ⇒ typed
   reasons from `verify-command`.
5. **Two different valid commands at the same P:** produce the SAME operation
   root AND indistinguishable admission results whenever both keys map to the
   same principal. This is currently INTENTIONAL in effect (trusted-key-set
   membership is what matters; key rotation among trusted keys is invisible),
   and it is exactly why this field must be documented as an INDIRECTION +
   PRECONDITIONS COMMITMENT — never described as a cryptographic commitment
   to authorization material. Key-level attestation exists only inside the
   command envelope itself and in any evidence bundle that separately captures
   it.

Consequently the V2 arrangement is not merely acyclic but semantically
cleaner: `signed intent → permit → transition → applied statement binding
:prospective-permit/root (a DIRECT commitment) → separately rooted
retrospective authorization/evidence`. V2 must not replicate the
address-not-commitment pattern for the permit slot.

### 3.2 Full DAG table

| Artifact | Constructed when | Roots it commits | Root that signs/verifies it |
| --- | --- | --- | --- |
| Party intent | Before permit | snapshot (state-before), lifecycle head+profile-version, scoped binding roots, action, protocol id, effect class | Party signature (ed25519, intent domain) |
| Permit | Before transition | intent root, fence {snapshot, head, expected-version}, conflict key, policy root, issuer config root, lifecycle bounds | Permit issuer (`:cancellation-permit-issuer`) |
| Transition record | At commit | permit root, state-before/effects/state-after roots, fence actually used | Transition authority via the §4 CAS seam (fence ownership) |
| Applied statement V2 | After commit | transition record root, command slot (antecedent-addressed, §3.1), prospective-permit root | Retrospective verification (`admission/admit` future branch) + V2 party command |
| Party command | Exact existing position: after the final statement root exists | Exact existing subject root: the complete applied-statement root (`operation/root`) | Party signature over `{schema, action, principal, statement-root}` (existing domain) |
| Receipt | After commit | transition/statement root (+ terminal outcome) | Receipt issuer (pattern: `applied-effect-receipt.v1`) |

### 3.3 Proofs required by review

* **No content-addressing cycle:** statement roots depend only on antecedents
  (preconditions/policy/snapshot/permit — all computed earlier); commands and
  receipts depend on finished roots. No artifact's root is an input to its own
  preimage.
* **No premature `:applied`:** `:execution :status :applied` exists only on
  statements constructed AFTER the fenced transition commits (V1 rule,
  `operation.clj:30`, unchanged).
* **No retrospective-only dependency:** the prospective transition depends on
  permit + fence + transition authority ONLY. The V2 party command and receipt
  are post-commit attestations; absence of the V2 command cannot retroactively
  invalidate an already-committed transition UNLESS a future protocol rule
  explicitly makes command possession part of commit validity — that would be
  a deliberate, versioned decision, not a default.
* **V1 meanings unchanged:** V1 statements keep command-in-artifact-at-
  antecedent-address semantics; `statement_boundary`'s envelope is untouched.

## 4. Reservation machine and cross-surface atomicity (corrections #2, #3)

Single serialization seam owns each conflict key; BOTH surfaces route every
mutation through it. **Invariant: no Surface A or Surface B state mutation may
commit unless that mutation owns the current conflict-key fence issued by the
seam.** Sharing the key value alone guards nothing; a post-transition
registration of results is insufficient — reservation, lifecycle head/version,
transition publication, and terminal outcome must bind atomically (one
transaction, one CAS state, or a store-issued fence mandatory at commit).

**Implementation status:** the reference adapters serialize transitions
through `canonical-transition` when they share a deployment-keyed world store.
The filesystem store durably publishes state, transition, and receipt records.
SEW now has explicit `apply-action` routes named
`execute-party-cancellation` and `execute-disputed-timeout-cancellation`; they
require `:execution-mode :authoritative` and a trusted
`:cancellation/execution` context containing the active deployment root, shared
store, and profile trust configuration. A replay caller supplies that context
through the trusted `:cancellation/execution` replay option; scenario files
cannot set it. `prospective/durable-execution-context` pins the supplied active
deployment root and initializes the deployment-keyed store from the runner's
genesis world. The runner limits such a run to one serial scenario and permits
only the two fenced cancellation actions; scenario bindings are rejected
because they would mutate the canonical head outside the store. The routes
compare the supplied world with the current store head before execution and
return the committed transition and receipt. Replay-local clock and step
advances are reconciled to the canonical store head; economic-state changes
outside that head are rejected. The timeout profile still requires its signed
block-time observation to match protocol time already committed in that head.
Legacy cancellation actions fail closed in authoritative mode. External
effects remain subject to enforcement by the executing contract.

Reservation transitions (atomic over `(conflict-key → slot)`):

```text
empty                          → ISSUE live permit
live, fence current            → same event+same intent  → EXACT REPLAY (return P)
                                 same event+different intent → :permit/event-intent-mismatch
                                 different event            → :permit/conflict-key-live
live, FENCE MISMATCH (stale)   → atomically mark :invalidated/stale
                                 respond :permit/invalidated-stale to the attempt
                                 exact replay of the stale permit returns the SAME
                                   invalidated verdict (stable, auditable)
                                 new intents may reserve only AFTER current window
                                   eligibility is rechecked (classify-lifecycle-window
                                   :open at the CURRENT head)
terminal                       → idempotent acknowledgement only
```

Staleness therefore cannot permanently lock a conflict key: invalidation is
part of the same atomic step that detects it, and re-reservation requires a
fresh signature plus a live-window recheck. Cross-reference: Surface A
certified decisions participate through the same seam so precedence and
fencing have one authority.

## 5. Issuer role and configuration

Unchanged from prior revision: party signer role `:protocol-party-cancellation`;
issuer role `:cancellation-permit-issuer`; rooted
`party-cancellation-permit-config.v1` rides on every permit; trust-policy
statuses re-checked at use time.

## 6. Authoritative time — wall-clock explicitly non-authoritative

Because the lifecycle sequence is the only time source:

* Wall-clock timestamps are DIAGNOSTIC METADATA ONLY.
* They are EXCLUDED from canonical permit identity (outside every rooted
  projection).
* Changing, adding, or omitting them cannot alter issuance validity, transition
  validity, or replay outcomes.
* ALL validity decisions derive from the rooted lifecycle head, window profile
  version, and fence.
* If any wall-clock field were ever acceptance-relevant, it would have to
  become authoritative and committed (inside the signed projection). An
  unsigned-but-acceptance-relevant field is forbidden — that is precisely the
  downgrade shape this contract exists to prevent.

## 7. Resubmission genesis V2 — confirmation (no dependency introduced)

Cancellation binds protocol identity directly (`:protocol/id`) and escrow
identity via target/workflow ids; configuration and policy identity flow
through the rooted policy/window artifacts above. No resubmission-specific
`:chain/id` is introduced: that identity is derived from family-id +
configuration inside the resubmission family (`resubmission/genesis.clj:189`)
and cancellation does not operate on that family. Genesis-V2 stays unmerged
here and unneeded here.

## 8. Non-goals

Retrospective V1 artifacts remain byte-stable; CC3 retains
cancel-and-terminate exclusively. This prospective path does not define a
universal cancellation artifact or merge timeout, force-authorisation,
reservation-abort, or protected-capital authority rules.

## 9. Remaining open items

1. Make every competing SEW and allocation mutation participate in the same
   authoritative store orchestration, including permit reservation and durable
   recovery; the explicit cancellation routes alone do not fence unrelated
   lifecycle actions.
2. Supply the active deployment root and version source from trusted runtime
   configuration at intent/certificate issuance, rather than accepting them
   from caller-selected context.
3. Enforce external effects at the executing contract. The local filesystem
   store cannot atomically commit chain effects.
4. Qualify cross-profile races including timeout, exact replay, stale permits,
   irreversible cutpoints, crash recovery, and independent receipt
   reconstruction.
