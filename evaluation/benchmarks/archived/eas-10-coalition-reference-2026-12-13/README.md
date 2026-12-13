# EAS-10 coalition replay evidence

This archive retains one ordinary `bin/prf run-scenario` execution of
`examples/researcher-incentive/eas-10/coalition-case.edn`. The CLI marked it
non-canonical because it is a single-scenario run. It is local synthetic
reference evidence, not a benchmark-suite run or qualification result.

The recorded run passed with six processed transitions. The final world records
two reciprocal approval proposals, two reward-farming attempts rejected for
verified conflict, a 20-unit transfer with zero coalition transfer net, zero
reward obligations, a −30 synthetic-unit coalition payoff, and all seven
coalition invariants true. The public view reports `:not-independent` when the
verified relationship is supplied and `:independence-unknown` when it is
withheld from the validator view.

Run identity:

- Run ID: `run-20261213T021844Z-f674780e-f06`
- Semantic bundle root: `1eefdd3a5f56dc41d71e80594a063c73c48d551dbac1606ac8c66f38c6040bf0`
- Package hash: `6d1bdc1f76ec7a70e3628494af22282656c3580c1261b149201afd5671b4cde2`
- Archive SHA-256: `c9532438c8bea6a5bfe5eb8f611c5d5df037ee6d53dc9a315e2934f80bca1800`

The original command was:

```sh
bin/prf run-scenario examples/researcher-incentive/eas-10/coalition-case.edn \
  --run-root /tmp/eas10-coalition-run-20261213-final \
  --sensitivity-profile internal
```

Extract the archive at `/tmp` to restore that run-root path and its relative
artifact layout. The run records unsigned canonical content integrity; this
does not establish operator identity, runtime isolation, or qualification.
