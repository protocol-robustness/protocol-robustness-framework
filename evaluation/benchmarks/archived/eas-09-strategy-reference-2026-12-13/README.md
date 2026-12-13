# EAS-09 bounded challenge strategy replays

This archive retains two ordinary `bin/prf run-scenario` executions for the registered EAS-09 inputs. Each was a single-scenario non-canonical run with outcome `pass`; these are local synthetic reference replays, not qualification evidence or a paired policy experiment.

The honest challenge run records completion, refund, challenger balances 500 opening / 400 after posting / 500 closing, and all eight lifecycle invariants true. The spam challenge run records completion, rejection, forfeiture, challenger balances 500 / 400 / 400, and all eight lifecycle invariants true. The scenario verdicts are framework workflow outcomes; they do not mean the participant's claim was upheld in both cases.

Honest run ID: `run-20261213T161547Z-205bc41b-d97`

Honest package index SHA-256: `c026e017ce6f1c2d0c33e447648706ed9ffda1394f85085e722cb92282473a61`

Honest final world SHA-256: `37c6f56b508dcab03ee4d238924ffce50f3edc509d9ac4f68944fe8ac8621f6d`

Spam run ID: `run-20261213T161622Z-3ad8a43a-f5a`

Spam package index SHA-256: `b18fcba9648b44fdb4f169f5ae002c43569986490ebcf2c9cfaf8b05bbf29582`

Spam final world SHA-256: `4d8cab93ce538af63eb2b5171f72350f95169b1284ccfc1782b5d5bb9ef6238c`

Research comparison of honest versus spam: `incomparable-scope`, because the verdict-policy hashes differ; semantic outcomes agree, observation is withheld, and the hypothesis verdict is `not-evaluated`. The retained submissions include both scenario IDs. This is the existing `compare-runs --mode research` result, not the EAS-12 incentive-report artifact.

Comparison JSON SHA-256: `f6fceb229155a00c1a9b1bce1b96fe1972b3cc2dc27cd48373eaeecc3cff07f4`

Archive SHA-256: `4632b350ab68e758d2cdd286b0b9154fad5d4555084bd4e4616f747160e74033`

Extract under `/tmp` to restore the recorded paths `/tmp/eas09-honest-reference-2026-12-13`, `/tmp/eas09-spam-reference-2026-12-13`, and `/tmp/eas12-eas09-pair-comparison`. Their forensic evidence contains absolute run-root paths. The evidence is unsigned and does not establish operator identity, runtime isolation, or source/dependency closure.

These two cases preserve bounded counterexamples only. They do not execute the complete EAS-09 strategy set or prove general incentive properties.
