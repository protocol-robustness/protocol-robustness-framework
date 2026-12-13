# EAS-11 ratification policy reference replays

Archive SHA-256: `4142435229393942ced0c849efbd8fe5224f7d55ba4637a0be1e49f19624991f`

These are ordinary single-scenario `bin/prf run-scenario` bundles. They exercise two policy variants through the registered `research-v1` scenario adapter and its existing ratification validator. Both completed with scenario outcome `pass`; neither is a qualification run or an incentive-effect estimate.

| Variant | Run ID | Package index SHA-256 | Transition evidence hash | Recorded result |
|---|---|---|---|---|
| Independent approvals required | `run-20261213T184258Z-4bb374f4-d83` | `sha256:8b07827cc8ed6aa2cf3e6cbbec0e9a26db72f67477a39607efcb2a17b0edf040` | `5aac9d852e02dbfbd3798a3fa1703f032b2f167bfb5f7a6dd626a3e5c33a8009` | Prior challenge round remains contested; successor ratification records independent approvals; all eight lifecycle invariants are true. |
| Allow ratification while a challenge is pending | `run-20261213T184330Z-2c041248-60b` | `sha256:4150d31ef4257e0c762dd57e3144ee9658d92653a6a6bb0aa9c7f72d4c0a3a6a` | `3499a531e7460e227264ef3789dfab5021544f7e89411b8692dbfdb662e2cda1` | Prior round is `ratified-with-dissent` while the challenge is pending; later disposition and successor ratification are persisted; all eight lifecycle invariants are true. |

## Reproduction

The run package indexes contain absolute paths. Extract the archive under `/tmp` so those recorded paths resolve:

```sh
tar -xzf run-bundles.tar.gz -C /tmp
bin/prf verify-scenario --run-root /tmp/eas11-independent-ratification-final
bin/prf verify-scenario --run-root /tmp/eas11-allow-pending-ratification-final
```

The archive was compared against both source bundle trees with `tar -d`; no file differences were reported. These local synthetic references do not close EAS-11's reward-eligibility variant, paired multi-seed policy matrix, or full metric suite.
