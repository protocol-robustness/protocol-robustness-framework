# EAS-11 no-bond challenge lifecycle references

This archive retains two ordinary bin/prf run-scenario executions of EAS-11 no-bond scenarios. Both completed with outcome pass as single-scenario runs. These are local synthetic reference replays, not a paired sweep or qualification result.

The successful-challenge run records bond policy-status not-required, amount 0, no bond settlement, unchanged challenger funds of 500 opening / 500 after the challenge / 500 closing, and zero reserve. The rejected-challenge run records the rejected disposition with the same no-bond policy-status, no settlement, unchanged balances, and zero reserve. Both final worlds have six applicable lifecycle invariants true, including bond-not-required?. Bond-posted, bond-settled, and bond-disposition invariants are absent because no bond exists under this policy.

Successful-challenge run ID: run-20261213T165110Z-9098be72-eb4

Successful bundle semantic root: c1b88b550874d0865b67c1118e56a27f4b46b571aa767984135f929fb44b2930

Successful package index SHA-256: 30af349e03c2df490c318e8f2e8b532812e4b822c2354e4f5dde78397add09b0

Successful final world SHA-256: 9a2ebe82721989ad73f3e485213b3bdcf84be095a69e4bb07b0e24b9a13456b4

Rejected-challenge run ID: run-20261213T165344Z-aa9d7a04-147

Rejected bundle semantic root: bcddfacae84050d5d12f29bda5e93ef003820b6926a86ebab3f8b79cdd797824

Rejected package index SHA-256: b6c458b9daafad0a717cb46fcd466cc73642c70e868c59c4fdd5938506ff9ffd

Rejected final world SHA-256: 04eb4df40d8350292845ffdf28669b2c7b12ebcb32634b7f0add05cd6ebf4742

Archive SHA-256: 0cca7e119bf118351f5619abe7a8d588b6bdbec58bb62ab9d9baaacd38b049dc

Extract under /tmp to restore /tmp/eas11-no-bond-success-final2-2026-12-13 and /tmp/eas11-no-bond-rejected-final3-2026-12-13. The retained forensic evidence includes absolute paths to those roots. Canonical integrity is unsigned and does not establish operator identity, runtime isolation, source/dependency closure, or qualification.

These references exercise both successful and rejected challenge outcomes without a bond. The paired multi-seed policy sweep, reward-eligibility comparison, stronger-independence comparison, and pending-challenge comparison remain incomplete.
