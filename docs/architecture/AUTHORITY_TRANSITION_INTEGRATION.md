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
against `9e07f120` ("feat(sew): own force-authorisation vocabulary in Sew
model", rebased onto Sew `main`; previously `e4d6f2f5`) and tested in an isolated clone. It is a single commit touching three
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
4. **The held-custody failures are a pin/contract mismatch, not a bug in the
   patch.** Diagnosed 2026-12-21:
   - The model's own `deps.edn` pins `prf-core` `72c4048f` (2026-11-23). Its
     `held_admission.clj` classifies the Sew operation ids (`:sew/escrow-principal-deposited`,
     `:sew/appeal-bond-posted`, ... as `:ordinary`) inside core.
   - PRF HEAD removed that table (extraction: "Domain operation classes are
     contributed by selected capabilities and read from their rooted resolution
     declarations"). `semantic-operation-class` now answers `:never-overrideable`
     for any id not declared by a capability in a verified `:extension-resolution`.
   - The model calls `admit-and-add-held!` with only `{:operation-id ...}`
     (`sew/lifecycle.clj`, `held_mutation_admission.clj`) and declares no
     `:semantic-operation-classes` anywhere, so against PRF HEAD every ordinary
     held credit is rejected before mutation: `create-escrow` throws
     `held-custody mutation admission rejected before mutation`
     (`:classification :never-overrideable`, `:reason nil`,
     `:blocking-reasons [:operation-not-overrideable]`). Result against PRF
     HEAD: 14 failures and 112 errors, with and without this patch.
   - Against the model's own pin the same suites (`actions`, `cooldown-authorization`,
     `properties`, `lifecycle`, `authority`) give 137 tests, 9 failures, 15 errors
     at `9e07f120` (unrelated, pre-existing: test.check properties and two
     lifecycle cases). They do not hit custody admission.
   - **Coupling.** This patch needs PRF modules that `72c4048f` does not have
     (`adjudication-transition`, `authority-transition`, `signed-authority-transition`,
     four hash domains), and `protocols_src` is not on prf-core's paths. Under
     the model's own pin the patched `sew.clj` fails to load
     (`Could not locate resolver_sim/protocols/adjudication_transition`). Any
     `prf-core` revision that contains them also contains the classification
     removal, so adopting the patch forces the model to supply its operation
     classes through a capability and pass `:extension-resolution` to admission.
     That is a separate Sew-owned change, and the real blocker.
   - Options for the owner: (a) do the capability declaration first, then bump
     the pin; (b) land the generic modules at a PRF revision that still carries
     the core table (a backport); (c) keep the producer behind the new pin on a
     branch. The new tests build the world by hand and pass under a local
     `prf-core` override (8 tests, 26 assertions on `9e07f120`).
   - The base revision moved: `e4d6f2f5` is superseded by `9e07f120`, the same
     vocabulary change rebased onto Sew `main` and now pinned in this repository.
     The patch is regenerated against `9e07f120` (the earlier patch did not
     apply; `git am --3way` resolved it).
5. Escalation to level 2 (`externalResolver`, the Kleros proxy) is treated like
   any successor; an operator may want a policy that exempts it.

## What is enforced where

| Layer | Enforced | Not enforced |
|---|---|---|
| PRF modules | transition consistency, distinct predecessor/successor, pairwise independence over complete evidence, signed determination binding, receipt | selection of successors, publication, authority over time |
| Sew model (patch, unmerged) | successor must pass the signed gate before `escalate-dispute` proceeds; receipt recorded | off by default; unmerged; simulator only |
| Sew Solidity | nothing today. A distinctness floor is drafted (unapplied) | independence evidence is not consulted on-chain |
| Outstanding | on-chain verification of the signed determination (signature/threshold/proof), policy registry on-chain, applying the Solidity patch | |

### Update 2026-12-22: base the producer on the extraction branch

`docs/proposals/SEW_MODEL_ESCALATION_INDEPENDENCE.patch` is now regenerated
against `b945e67` on `codex/sew-p1-extraction-20261215` (model owner's
checkout `sew-model-extensions`), applied with `git am --3way`. That branch,
unlike `9e07f120`, carries the `:operation-resolution` wiring PRF HEAD reads
(`held_admission.clj:279-282` treats it as an alias of `:extension-resolution`),
and `live_registry.clj` (`0fd9b3f0`, an earlier commit, requires it without
containing it). Not confirmed: whether `b945e67` is pushed.

Against PRF HEAD (local override, `protocols_src` on the path), five existing
suites, with and without the patch: 14 failures, 77 errors, same failing set;
the 8 new tests pass. Of the 77 errors, 65 are
`held-custody mutation admission rejected before mutation` and 12 are
`requires the yield integration`. The custody errors come from tests that build
worlds with `t/empty-world`, which carries no `:semantic-composition`, so no
rooted operation resolution reaches admission; worlds built through the
test-support fixture (`test-support.operation-resolution`) are admitted. The
12 yield errors need the yield extension on the test alias. Neither involves
the patch. The earlier 112-error figure belongs to the `9e07f120` lineage,
which lacks the wiring altogether.

### Status of `:with-sew` (checked 2026-12-23)

`:with-sew` is still the launch profile for anything that needs the Sew model or
runner: the `bb explorer:*` tasks, `build:sew`, `check:load`, the parallel test
scripts, `scripts/run_suite.clj` and the trace/fuzz tooling all use it;
`:cli/sew` is a smaller alias for the CLI only. It adds `:paths/protocols`
(so `protocols_src` is on the classpath) and pins the Sew packages:
`prf-sew-protocol-model` `9e07f120` (rebased onto Sew `main`, no PR merged),
`prf-sew-runner` `ad3ccee7`, `prf-sew-prf-runtime` and the pro-rata packages
`e904825a` (commits on other Sew branches). Verified on the classpath: under
`:with-sew`, `held_admission.clj` and `signed_authority_transition.clj` resolve
from the working tree, so the Sew packages run against current PRF source.

Consequences:
- The `:override-deps` entry for `prf-core` `72c4048f` governs only the
  transitive jar closure. The in-tree PRF source shadows it, so it does not
  make `:with-sew` run against that revision.
- The pinned model `9e07f120` lacks the `:operation-resolution` wiring PRF HEAD
  needs (it exists on `codex/sew-p1-extraction-20261215`), so held-custody
  admission rejects any `create-escrow` that carries no rooted operation
  resolution. Scenario runs that provide a semantic composition are
  unaffected; the hardening record's ten-namespace run (0 failures) does not
  exercise the bare-world path.
- The producer in this document is not on the `:with-sew` classpath: it is an
  unmerged patch, and `escalation_independence.clj` does not resolve there.
- Qualification stays pending (hardening record P1-30/P1-31): the pinned
  packages are not all on Sew `main`, and the combined revision has not passed
  the full list.
