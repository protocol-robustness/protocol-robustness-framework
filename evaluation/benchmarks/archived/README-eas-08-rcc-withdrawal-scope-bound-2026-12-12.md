# EAS-08 RCC scope-bound scenario reference

This archive retains the fresh full `qualify-reference.sh` run against the
scope-bound scenario fixtures. It includes the FCFS, repeated FCFS, pro-rata,
and protected-order packages; generated RCC inputs and outputs; and the
qualification evidence for normal combine, complete, verify, mismatch,
comparison, nested-overlap, invalid-source, and counterexample-omission cases.

Archive SHA-256:

```text
afb0707618fe6b66f078f2307679d2742f3f050d1023e4b60c521ce6a9f0185c
```

The three scenario-run source rows bind frozen definition
`sha256:26297bdec8f962092a269fa116cf4bba3c54a6d9c0cf606e1ebdea05148ec20f`
to scope
`sha256:bc27b1227e83d53736df394a72b0a1e5600fc83c85d8b360a0a8295f5c7d2eac`.
Completion is `:complete` with root
`sha256:a55f4ad7122635d748593c9063ea61424e55fca28555fec3857bf254316a67ae`.
The repeated FCFS execution remains a distinct evidence package with equivalent
scenario conditions, claim, method, result binding and outcome. The separate
protected-order package commits the research scope used by its own definition.

Package roots:

- FCFS: `sha256:a3323ec938b5337543a3ee6d0b31fcc4274734eb0a60cd6ae0388c17186c68ae`
- Repeated FCFS: `sha256:c7510da8d9a7d7a5a3594f01b20318d725b0915792073eb09bcebfc3ee771f84`
- Pro-rata: `sha256:a649a8b0a4ed77795a240821768d26513bb3c6783559b39e12211bc563f45a4f`
- Protected-order: `sha256:efb62959de5a7cc8685bd1ec1e28978c445014d5c32a298ffb8b231d8fe1caca`
- Scenario-run combination: `sha256:9c2d0780ef4094ac2841b1035e70e1e708e86441899483d81a679b704703870a`

Extract under `/tmp` to restore the absolute package paths, then verify the
four source packages and independently reproduce the retained combination and
completion:

```sh
tar -xzf evaluation/benchmarks/archived/eas-08-rcc-withdrawal-reference-scope-bound-2026-12-12.tar.gz -C /tmp
for run in fcfs-withdrawal fcfs-withdrawal-repeat pro-rata-withdrawal protected-withdrawal-orders; do
  bin/prf verify-scenario --run-root "/tmp/rcc-eas08-qualification-scope-20261212/$run"
done
bin/prf research verify --input /tmp/rcc-eas08-qualification-scope-20261212/verify-scenario-run-combination-input.edn
bin/prf research verify --input /tmp/rcc-eas08-qualification-scope-20261212/verify-scenario-run-completion-input.edn
```

Regenerate the qualification at a new path with
`RCC_OUTPUT_ROOT=/tmp/<fresh-root> bash examples/researcher-incentive/eas-08/rcc/qualify-reference.sh`.
These local synthetic runs bind package contents to a declared scope, but do
not prove the scope declaration's semantic meaning, implementation source or
dependency closure, or production qualification.
