# Authority transition: successor independence

Status: the generic evaluator and a reference transition exist. **No protocol
produces authority transitions through them yet**, and no smart contract
enforces them. Both integrations are outstanding.

## Capability ownership

| Capability | Owner |
| --- | --- |
| Independence assessment | PRF independence module (`research/interactions`) |
| Successor eligibility | PRF authority-transition module |
| Escalation semantics | Individual protocol |
| On-chain enforcement | Individual smart contracts |
| Namespace baseline (`scripts/checks/ns-defs.edn`) | Extraction owner |

## What exists

| Namespace | Role |
| --- | --- |
| `resolver-sim.protocols.adjudicator-independence` | Pairwise independence of a successor against the predecessor and any related principals |
| `resolver-sim.protocols.authority-transition` | Accept, reject or leave undetermined a proposed transition |
| `resolver-sim.protocols.authority-transition-reference` | Executable reference case; a fixture, not a producer |

`evaluate-authority-transition` covers four kinds: `:escalation`, `:appeal`,
`:replacement` and `:conflict-reassignment`. The declared kind must equal the
eligibility artifact's `:transition/type`.

It requires, in order: consistent and eligible transition artifacts; a declared
kind that matches them; and independence of the successor from the predecessor
and, where the governing policy requires it, from the dispute parties and the
applicable infrastructure. The policy always requires the predecessor.

Decisions are `:accepted`, `:rejected` and `:undetermined`.

- Missing, unresolved or incomplete independence evidence is `:undetermined`
  and is never accepted. A required dimension with no counterparties is
  undetermined, not vacuously independent.
- A verified conflict, self-review or structural defect is `:rejected`, and a
  rejection outranks an undetermined dimension.

It is not an authority management subsystem. It selects no successor, publishes
no transition and tracks no authority over time.

## Outstanding: protocol integration

No code in this repository produces `build-authority-transition` artifacts. A
protocol that does must supply, per transition: the five transition artifacts,
the two adjudicator identities, the dispute parties, the applicable
infrastructure principals, and admitted independence assessments over a complete
relationship set, then act only on `:decision :accepted`.

## Outstanding: Sew `escalate_dispute`

Semantics established from the Sew contracts in the sibling checkout
`/home/user/Code/sew-protocol/contracts` (the current layout; the older
`.workspaces/sew-appeal-pending` has no `ops/DisputeOps.sol`). That checkout is a
git worktree with a dangling gitdir, so it records no revision. Line numbers
below refer to the files as read.

### Source revision of the Sew contracts

The tree is **not** any single commit. Identity, as established on 2026-12-21:

- Closest commit: `hardhat-deploy-hybrid` `5facd96d98ba2ea5dab125384d5c537bd4685dbd`
  ("upgrade solidity from 0.8.33 to 0.8.37"). `contracts/ops/DisputeOps.sol`
  (git blob `cddd344aa57471b8cde975a9e75f6c8061aba09b`) is byte-identical to it.
- The tree has 143 files; that commit has 141 under `contracts/`. Two files
  exist only in the tree (`arbitration/IKlerosArbitrableProxy.sol`,
  `modules/decentralized-resolution-module/IKlerosHandoffResolutionModule.sol`)
  and eight differ from the commit: `arbitration/KlerosArbitrableProxy.sol`,
  `arbitration/mocks/MockKlerosArbitrator.sol`, `core/BaseEscrow.sol`,
  `governance/EmergencyRecoveryProposal.sol`, `modules/AaveYieldModule.sol`,
  `modules/decentralized-resolution-module/DRMStorageBase.sol`,
  `modules/decentralized-resolution-module/DecentralizedResolutionModule.sol`,
  `ops/GuardianOps.sol`. It is therefore uncommitted work on top of `5facd96d`.
- Content identity (the only exact one): `sha256` over
  `find . -type f | LC_ALL=C sort | xargs sha256sum` run in `contracts/` =
  `c9fed48510a41b96be822f86f71f2334cb57975dca6b9dcb58960ca16e27c679`;
  `ops/DisputeOps.sol` sha256 `266e1dbf0cfd1319a4706072bcaff42fd2693bb3d9cc0374cc5c634ed3ca109d`.
- `docs/proposals/SEW_DISPUTE_OPS_SUCCESSOR_FLOOR.patch` touches only
  `DisputeOps.sol`, so it applies to that blob regardless of the other files
  (`patch --dry-run` against the tree applies cleanly). The unversioned tree was
  not modified.

### Foundry verification of the floor patch (isolated copy)

Full `forge test`, solc 0.8.37, copies of the tree at baseline and with the
patch: baseline 152 suites, 1548 passed, 23 failed, 14 skipped; patched 153
suites, 1553 passed, 23 failed, 14 skipped. The 23 failures are the same set in
both: `vm.writeJson` cannot open `out/receipts/` in the copies (environment).
The 5 additional passes are the new floor tests; the 3 rejection tests fail
without the patch.

1. `BaseEscrow.escalateDispute` (`core/BaseEscrow.sol`) delegates to
   `_appealDispute`, which requires `operator == funder == caller`.
2. `DisputeOps.computeEscalation` (`ops/DisputeOps.sol:154`) requires the caller
   to be the escrow sender or recipient, the escrow to be `DISPUTED`, and only
   the participant who disagrees with the appealed decision to appeal (sender
   for `RELEASE`, recipient for `CANCEL`). It requires `quote.appealable` and
   `quote.successorResolver != address(0)`. Nothing else is checked about the
   successor.
3. The successor is chosen in the resolution module, not in the escrow:
   `DecentralizedResolutionModule._quoteAppealTransition`
   (`modules/decentralized-resolution-module/DecentralizedResolutionModule.sol:473`).
   Round 1 takes `_selectResolverForWorkflow(..., useSenior=true)`; round 2 takes
   the configured `externalResolver` (the Kleros proxy).
4. `_selectResolverWithConfig` picks from `approvedSeniorResolvers` using a
   blockhash-derived offset and filters on assignment weight, quality (when
   configured), activity and capacity. It does not compare the candidate with the
   predecessor resolver, the escrow parties or any infrastructure.
5. `BaseEscrow._appealDispute` binds the executed result to the quote
   (`EscalationResultMismatch`). The `APPEAL_TRANSITION_V1` root commits the
   request, quote, levels, resolvers, bond figures and appeal policy root. It
   commits no independence determination.

Finding: I found no on-chain check that the successor differs from the
predecessor resolver or from either escrow participant, and none of independence
from infrastructure. I searched the contracts for participant/resolver equality
guards and found none. I did not examine how resolvers are approved.

What enforcement would require. Only the evidence-free floor is drafted, as an
unapplied patch; nothing is applied to the contracts:

- **Locus.** Successor selection is in the resolution module quote, so a rule
  there prevents a bad successor being chosen; `computeEscalation` can only
  reject after selection.
- **On-chain floor (drafted, unapplied).** Successor not equal to the predecessor
  resolver and not an escrow participant is checkable without evidence.
  `docs/proposals/SEW_DISPUTE_OPS_SUCCESSOR_FLOOR.patch` implements it in
  `DisputeOps.computeEscalation` with five Foundry tests. Verified on a
  throwaway copy of the contracts: the three rejection tests fail without the
  change and pass with it, seven existing escalation-related suites (169 tests)
  give identical results before and after, and `patch -p1 --dry-run` applies it
  cleanly to the current tree. It was not applied, since that tree is not a
  usable repository, and it changes contract behaviour, so it needs the Sew
  owners' decision. It enforces only this floor, not independence from
  relationships or infrastructure.
- **Evidence.** Relationship and infrastructure independence cannot be evaluated
  on-chain. Enforcing it needs a commitment to an admitted assessment per
  (workflow, successor) whose format the contract owners must define.
- **Simulator.** Calling the evaluator from the Sew Clojure model is simulator
  enforcement only and must not be described as on-chain enforcement. The model's
  `escalate-dispute` action (`apply-action "escalate-dispute"` in
  `protocols/sew.clj`) takes its successor from a frozen resolver ladder
  (`sew-snapshot/resolver-ladder-successor`) and rejects a mismatching callback
  with `:escalation-successor-mismatch`; that is where an evaluator call would
  attach. The model is not part of this repository: the local `sew-p131`
  directory has no tracked files, and `deps.edn` pins the model from the external
  `prf-sew-model-extensions` repository. The change therefore belongs in that
  repository, followed by a pin bump here. I found no source of admitted
  resolver-independence assessments in the model (searched for
  `build-independence-assessment` and `independence-result`; the only matches are
  unrelated financial concentration code). Without one, an evaluator call always
  returns `:undetermined`, so the simulator would also need an assessment source.

Solidity changes and Sew-specific integration, once decided, should be committed
separately from this generic capability.

## Signed independence evidence

`signed-authority-transition` lets a verifier that cannot recompute pairwise
assessments rely on one signed statement. A policy-named assessment authority
signs a *determination* binding the transition root, subject, predecessor and
successor adjudicator roots, party and infrastructure refs, the policy root,
the assessment roots (existing `build-independence-assessment` artifacts), the
relationship (evidence) roots and the authority root. Signatures use
`finalization-signature/build-envelope*` under their own payload type; no new
identity registry, evidence framework or signature convention was added.

- `verify-attestations` is a multimethod on `:policy/attestation-scheme`. It
  receives the whole envelope vector, so threshold multisignature ratification
  and proof schemes are additional methods, not interface changes. Only
  `:ed25519-threshold` exists.
- No signed determination: `:undetermined`. Forged signature, unauthorised or
  revoked signer, a replayed determination, an omitted relationship, or edited
  content: `:rejected`.
- An accepted transition returns `:receipt` (`prf/authority-transition-receipt.v1`);
  `verify-receipt` recomputes it from the transition, determination and policy.

## Sew model producer (patch, not merged)

Sew dispute escalation is the first producer. The Sew model lives in
`Sew-Protocol/prf-sew-model-extensions`, which this workspace cannot write to,
so the work is `docs/proposals/SEW_MODEL_ESCALATION_INDEPENDENCE.patch`, made
against `e4d6f2f5` ("feat(sew): own force-authorisation vocabulary in Sew
model") and tested in an isolated clone. It is a single commit touching three
files under `packages/sew-protocol-model`:

- `src/resolver_sim/protocols/sew/escalation_independence.clj` (new):
  `escalation-request` builds the five transition artifacts and both identities
  from world state (predecessor = the transfer's current `:dispute-resolver`,
  parties = sender and recipient, subject root from workflow id and parties);
  `gate` runs the signed evaluator; `record-receipt` stores the receipt.
- `src/resolver_sim/protocols/sew.clj`: the `escalate-dispute` action and the
  context map. Integration point is `authoritative-escalation-fn`: after the
  frozen ladder / callback selects the successor, and before
  `res/escalate-dispute` proceeds, the successor must pass `gate`. Context key
  `:authority-transition` comes from protocol param `:authority-transition`
  (`{:policy ... :infrastructure [...]}`); absent means unchanged behaviour.
  Evidence is read from event params `:independence-evidence`.
- `test/.../escalation_independence_test.clj` (new, 8 tests, 26 assertions).

An accepted escalation links assessment and transition by canonical roots and
stores its receipt at `[:authority-transition-receipts workflow-id level]` and
in `:extra :independence-receipt`. A refused one returns
`:escalation-independence-rejected` or `:escalation-independence-undetermined`
with `:independence {:errors :dimensions}`.

### Brief for the model repository owner

1. Push the PRF commits and bump the `prf-core` pin in
   `packages/sew-protocol-model/deps.edn` (currently `72c4048f`, which has
   neither the new domain tags nor these namespaces).
2. `protocols_src` is not on prf-core's root `:paths`
   (`deps.edn` aliases `:paths/protocols*` add it). Either move
   `adjudication-transition`, `adjudicator-identity`, `authority-transition`,
   `adjudicator-independence` and `signed-authority-transition` into a path the
   dependency exposes, or have the model add that path.
3. Apply the patch; decide where `:authority-transition` is configured.
4. Known baseline problem, independent of this patch: against current PRF
   HEAD the model's existing suites fail in `create-escrow` with
   `held-custody mutation admission rejected before mutation`
   (`:sew/escrow-principal-deposited`, `:operation-not-overrideable`). A run of
   `actions`, `cooldown-authorization`, `properties`, `lifecycle` and `authority`
   tests gives 14 failures and 112 errors both with and without the patch
   (identical failing sets). Exact rejection:
   `:classification :never-overrideable`, `:operation-id
   :sew/escrow-principal-deposited`, `:reason nil`, `:blocking-reasons
   [:operation-not-overrideable]`, thrown from
   `held_mutation_admission/apply-accounting-and-publish!`. Cause not
   confirmed: the model at `e4d6f2f5` owns its force-authorisation vocabulary
   while the tests run against PRF HEAD, which suggests the model's pinned
   `prf-core` and this PRF revision disagree about who classifies
   `:sew/escrow-principal-deposited`; the owner should confirm by running the
   suite at the pin the model actually ships with (2 errors there, unrelated). The new tests build the world by hand so they do
   not depend on custody admission.
5. Escalation to level 2 (`externalResolver`, the Kleros proxy) is treated like
   any successor; an operator may want a policy that exempts it.

## What is enforced where

| Layer | Enforced | Not enforced |
|---|---|---|
| PRF modules | transition consistency, distinct predecessor/successor, pairwise independence over complete evidence, signed determination binding, receipt | selection of successors, publication, authority over time |
| Sew model (patch, unmerged) | successor must pass the signed gate before `escalate-dispute` proceeds; receipt recorded | off by default; unmerged; simulator only |
| Sew Solidity | nothing today. A distinctness floor is drafted (unapplied) | independence evidence is not consulted on-chain |
| Outstanding | on-chain verification of the signed determination (signature/threshold/proof), policy registry on-chain, applying the Solidity patch | |
