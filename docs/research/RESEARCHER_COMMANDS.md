# Researcher command guide

This page is the command index for researcher-facing PRF workflows. Commands
read EDN inputs unless noted. Use the command-specific `--help` output for
complete option syntax. The detailed workflow links below explain artifact
schemas, trust inputs, and limitations.

## Research questions and evidence

```sh
bin/prf research question list --input questions.edn
bin/prf research question show question/example --input questions.edn
bin/prf research evidence inspect --input evidence.edn
```

The question catalog is a vector of research-definition maps or a map containing
`:questions` or `:research/questions`. Entries should include `:research/id`,
title, question, and any frozen definition root. Evidence inspection reports
`:loaded-not-verified`; it does not verify the evidence. Use an artifact-specific
verifier where available.

## Conclusions, resolutions, and review

```sh
bin/prf research conclusion verify --input conclusion-check.edn
bin/prf research resolution show --input resolution-view.edn
bin/prf research review status --input approval-check.edn
bin/prf research policy approval prepare --input approval-basis.edn
bin/prf research policy approval sign --input prepared-request.edn \
  --researcher-id member-a --key member-a.key
bin/prf research policy approval verify --input approval-check.edn
```

Conclusion input contains `:conclusion` and may contain `:theorems` as a
root-to-artifact map or vector. The bounded integer-sum verifier also requires
`:method-evidence` and `:trusted-method-verifier-root`; other methods remain
unverified unless a supported verifier is added. Resolution input is a
`research-resolution-view.v1` artifact.

Review status and approval verification inputs contain `:approval` and
`:trusted-authority-root`. Approval preparation also takes `:policy`,
`:review-governance`, `:review-round`, and `:governance-policy-id`. It prints
signing requests; it does not sign or approve them. `approval sign` signs one
request with the supplied local key and emits a signed decision. Collect the
required decisions and build the receipt through the policy approval API before
verification. Signing a decision does not itself create an approval receipt or
authorize an operation.

## Research execution and artifacts

```sh
bin/prf research create --input command-spec.edn --output command.edn
bin/prf research assign --input assignment-spec.edn --output assignment.edn
bin/prf research run --input execution-context.edn --output execution.edn
bin/prf research submit --input submission.edn
bin/prf research verify --input verification-context.edn
bin/prf research availability --input availability.edn [--output out.edn] [--format edn|text]
bin/prf research availability-recognise --input recognition.edn --store slot-dir [--output out.edn]
bin/prf research availability-select --input candidates.edn [--output out.edn] [--format edn|text]
bin/prf research reproduce --input reproduction.edn
bin/prf research diff --input comparison.edn
bin/prf research compare --input comparison.edn
bin/prf research inspect --input execution-context.edn
bin/prf research reward-check --input reward-check.edn
bin/prf research reward-propose --input reward-proposal.edn
bin/prf research reward-approve --input reward-approval.edn
bin/prf research export --input evidence.edn --output crate-dir --format ro-crate
```

`create`, `assign`, and `run` require `--output`; the other commands shown here
take `--input`. `research compare` is an alias for the differential analysis
also exposed as `research diff`. `submit` admits a research execution artifact.
The reward commands check eligibility, create a proposal, and create an
obligation, respectively. Reward approval does not authorize or record payment.
`research availability` (first pass of
`docs/specs/PRF_RESEARCH_ARTIFACT_AVAILABILITY_AND_INCENTIVISED_CONTRIBUTION_V1.md`;
status: implemented and unit-tested, not independently qualified) reads a
`research-availability-input.v1` file and prints a rooted
`research-availability-assessment.v1`: per-requirement and overall
satisfied/unmet/unknown/conflict at an effective time or half-open window using
only evidence admitted by the cutoff, with late and excluded evidence retained
and RCC status reported separately. It exits 0 only when satisfied (and RCC
complete when supplied), 1 for a valid unsatisfied assessment (still written),
2 for invalid input. It performs no reward or payment action; reward
recognition and comparative reporting for the other examples are later passes.
`research availability-recognise` evaluates one contributor's verified
satisfaction change against a frozen `:artifact-availability` reward policy and
commits at most one obligation per funded slot in the `--store` directory
(implemented and unit-tested, not independently qualified). It exits 0 when the
slot is committed or an exact retry returns the existing receipt, 1 when the
contribution is ineligible, held, rejected, or only assessable without the
designated funding authority, and 2 for invalid input. It records an obligation
only; it moves no funds and does not approve payment.
`research availability-select` (example 05 of the availability specification;
status: implemented and unit-tested, not independently qualified) reads a
`research-candidate-selection-input.v1` file, classifies each candidate from its
mandatory checks as eligible, pending or excluded, and prints a rooted
`research-candidate-selection.v1` with the preferred candidate under the
declared `:preference` (`{:minimise :value}` or `{:maximise :value}`). Pending and
excluded candidates are never preferred, and incompatible units are rejected.
It exits 0 when a preferred candidate exists, 1 for a valid selection with no
preferred candidate (no preference declared or no eligible candidate; still
written), and 2 for unreadable or invalid input or an unknown `--format`. It
records nothing and performs no reward or payment action.
`research export` packages the selected file and RO-Crate metadata; it does not
verify the artifact or discover related evidence automatically.

The separate `researcher` review commands sign a decision or check
force-authorisation usability:

```sh
bin/prf researcher approve --input decision-context.edn --member-key 1 --key member.key
bin/prf researcher disagree --input decision-context.edn --member-key 1 \
  --key member.key --dissent-reason "reason"
bin/prf researcher check --input authorisation-check.edn
```

For the content-addressed `research-command.v2` lifecycle, incentive-analysis
artifacts, assignment binding, closure verification, and the current runner
boundary, see [Research command and incentive-analysis artifacts](RESEARCH_COMMAND_WORKFLOW.md).

## Researcher challenges

The challenge commands operate on the challenge configuration and signed
history. The common participation sequence is:

```sh
bin/prf researcher challenge list --config configuration.edn --history history.edn
bin/prf researcher challenge show --config configuration.edn \
  --challenge-root sha256:CHALLENGE_ROOT --history history.edn
bin/prf researcher challenge key-check --config configuration.edn \
  --public-key researcher.pub --key researcher-private.pem
bin/prf researcher challenge enroll --config configuration.edn \
  --history history.edn --public-key researcher.pub --key researcher-private.pem
bin/prf researcher challenge claim --config configuration.edn \
  --history history.edn --challenge-root sha256:CHALLENGE_ROOT \
  --public-key researcher.pub --key researcher-private.pem
bin/prf researcher challenge submit --config configuration.edn \
  --history history.edn --challenge-root sha256:CHALLENGE_ROOT \
  --public-key researcher.pub --research-input research-verification-input.edn \
  --key researcher-private.pem
bin/prf researcher challenge status --config configuration.edn \
  --history history.edn --public-key researcher.pub
```

`submit` also accepts `--evidence-context`; use `--task-claim-root` when more
than one open claim matches. `history-check` verifies a received history against
a prior trusted checkpoint:

```sh
bin/prf researcher challenge history-check --config configuration.edn \
  --history received-history.edn --checkpoint prior-trusted-checkpoint.edn
```

The [Researcher Challenges V0 guide](RESEARCHER_CHALLENGES_V0.md) documents
inputs, checkpoint handling, outputs, and the offline participation workflow.
The [local devnet guide](RESEARCHER_CHALLENGES_DEVNET.md) covers the loopback
development API and its qualification limits. Challenge submission is a signed
history action; it is distinct from `research submit` and does not itself mean
review or reward authorization has occurred.

## Privacy commands

The privacy commands are available through the unified CLI:

```sh
clojure -Srepro -M:cli privacy policy inspect --input policy.edn
clojure -Srepro -M:cli privacy policy resolve --input policy-resolution.edn
clojure -Srepro -M:cli privacy evaluate --input evaluation.edn
clojure -Srepro -M:cli privacy stage-output --input evaluation.edn
clojure -Srepro -M:cli privacy verify --input receipt.edn
clojure -Srepro -M:cli privacy query-event --input event-query.edn
clojure -Srepro -M:cli privacy query-wallet --input wallet-query.edn
```

The [stablecoin privacy CLI example](../../examples/use-cases/stablecoin-privacy/README.md)
shows how to generate synthetic inputs and run evaluation, verification, and
queries. These commands operate on supplied inputs and signed snapshots; they
do not connect to a live store or authorize a real operation. See the
[privacy query input contract](../proposals/STABLECOIN_PRIVACY_QUERIES.md) for
the trust inputs and limits of each query.

## Canonical artifact composition

There is no researcher command literally named `combine`. The general
canonical-artifact CLI has one supported semantic composition profile:

```sh
bb canonical-artifacts:compose realized-allocation-statement.v1 \
  --input realized-allocation-input.edn --output realized-allocation-statement.edn
```

This constructs a `realized-allocation-statement.v1`; it is not a generic
command for combining arbitrary research artifacts. See the
[canonical-artifact command documentation](../architecture/canonical-artifacts/README.md)
and the [semantic composition specification](../specs/evidence/SEMANTIC_COMPOSITION_V1.md)
for related composition contracts.
