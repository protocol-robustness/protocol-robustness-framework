# EAS-11 higher-bond reference replay

This archive retains one ordinary `bin/prf run-scenario` execution of `examples/researcher-incentive/eas-11/higher-bond-challenge.edn`. The command completed with outcome `pass` as a single-scenario run. This is local synthetic reference evidence, not a paired sweep or qualification result.

The persisted final world records a 200-unit bond, successful challenge adjudication, refund, challenger balances of 500 opening / 300 after posting / 500 closing, and all eight challenge lifecycle invariants true. `manifest/verdict-policy.json` records `research-v1` and a semantic outcome of `pass`; its verdict contains only the semantic outcome, with no protocol-specific mapping.

Run ID: `run-20261213T151838Z-0b339b4e-235`

Bundle semantic root: `a73b3028c35cb111900f3733b7b269a0db85d0ec707d282302973665bd4f665f`

Run package index SHA-256: `823d2488810c774c3b71cca1f09e0fcbf3aac157b6b6ec65def2c47f005c81e1`

Final world SHA-256: `f9ea48b490d3a253e5424b34d8929944fa09b36d56668f01ef12de8bd82b6b2b`

Archive SHA-256: `7590fdb8b6d393544b00c3a025b215f72a4d7ec73f390225d36f494b6100fddd`

Extract the archive under `/tmp` so the run directory is `/tmp/eas11-high-bond-reference-final-clean`. The retained evidence includes absolute paths to that run root. The bundle's canonical integrity is unsigned and does not establish operator identity, runtime isolation, source/dependency closure, or qualification.

This run exercises one policy point only. A separate zero-bond lifecycle reference is retained in the EAS-11 no-bond archive. The no-bond archive now includes successful and rejected challenge outcomes, but not a paired multi-seed comparison. The paired multi-seed sweep, reward-eligibility comparison, stronger-independence comparison, and pending-challenge comparison remain incomplete. No policy effect or incentive hypothesis is asserted.
