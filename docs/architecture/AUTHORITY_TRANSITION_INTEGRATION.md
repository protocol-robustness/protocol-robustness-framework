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
git worktree with a dangling gitdir, so no revision is recorded; line numbers
below refer to the files as read.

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
