# PRO-109 partial-fill invariant case

This fixed case re-evaluates the retained Foundry observations for the
three-claim partial-fill fixture. It is deliberately case-specific; it adds no
invariant language, source authority, or protocol behavior.

The bound fixture model is 100 requested (Alice 50, Bob 30, Carol 20), 80
deposited, 70 allocated (35/21/14), with 10 separately restricted for Carol's
post-closure refund. Model and predicate definitions have separate canonical
roots in the verifier result.

Run the offline verifier in a fresh process from the PRF repository root:

```sh
bb research:pro109:verify
```

The verifier checks the pinned evidence manifest and every listed file digest,
the separately pinned Solidity test body, source revision and test digest. It
then re-parses transition observations from `qualification.log`; the persisted
`qualification-result.json` is checked against those recomputed transitions.
For the failed transfer, the pinned fixture retains immediate economic
snapshots before and after the rejected call, together with the attempted
claim, amount, reason, and execution identity. The verifier checks that this
identity matches the following retry sequence and independently compares the
retained balances, claim totals, liability, and consumed-claim state. It does
not use the log's `stateUnchanged` field or infer the failure-boundary state
from successful claims in other executions. The full EVM digest remains a
source-emitted consistency field and is not recomputed by the verifier. The
output is a read-only `prf.investigation-view.v1` projection.

The enumerated corpus contains all six withdrawal orders (`ABC`, `ACB`, `BAC`,
`BCA`, `CAB`, `CBA`) and the controlled failed-A / B-C-A retry. For each claim
transition the evaluator checks beneficiary balances, allocator custody,
restricted reserve and `paid + remaining funded liability = 70`. It checks the
separate 10-unit reserve refund and confirms that claim transfers match the
observed order. The initial 80-unit deposit reconciles as 70 available plus 10
restricted.

The report also contains a minimal synthetic mutant witness: after a failed
35-unit Alice transfer, the mutant consumes Alice's claim and lowers remaining
liability to 35 while paid remains zero. The funded-liability predicate then
totals 35 instead of 70. This is an evaluator falsification of the synthetic
mutant, not an observed contract failure.

## Qualification limits

- Status is `supported-on-enumerated-corpus`, not a universal proof.
- The counterexample is synthetic; it does not establish a production defect.
- The retained run is a local Foundry test on chain ID 31337. Its call history
  is not a set of separately mined receipts.
- Failed-transfer verification compares the funded economic projection from
  immediate same-invocation boundary snapshots. It does not independently
  recalculate the Solidity `_digest()` over non-economic controller fields.
- Local digest consistency does not authenticate the source or run externally.
- No public-chain state, finality, claimant ownership, or absence of external
  side effects is established.
- The exact independent review required by PRO-109 remains a separate
  acceptance step.

Retained source facts are in `evidence/manifest.json`. The manifest digest is
anchored in the case adapter; the Solidity body has a separate source digest
because it was not a member of the original output manifest. The raw
qualification log and machine-readable result remain unmodified from the
retained `prf-evm` package.
