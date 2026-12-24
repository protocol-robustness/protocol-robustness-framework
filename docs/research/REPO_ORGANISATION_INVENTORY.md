# PRF top-level organisation: inventory and proposed migration map

Status: proposal only. No directory was moved. Facts below were read from the
Step 5 branch (`sew-extraction-step5`) tracked file list and a read-only look at
the agent working tree; items marked *unverified* need inspection before moving.

## Tracked file counts by top-level path (Step 5 branch)

| Path | Tracked files | Note |
|---|---:|---|
| framework/ | 1858 | main source, tests, resources, packages |
| evaluation/ | 651 | scenarios, benchmark packs, conformance vectors, suites |
| examples/ | 624 | |
| data/ | 550 | params, fixtures, golden, claims, sequences |
| docs/ | 457 | |
| scripts/ | 204 | |
| etc/ | 145 | miscellaneous (deployment baselines, ...) |
| evidence/ | 44 | retained evidence |
| yield_runtime_src/ | 36 | second source root |
| pro-rata/ | 32 | |
| tooling/ | 16 | |
| protocols_src/ | 10 | third source root, mostly tests after extraction |
| config/, profiles/ | 9, 8 | overlapping configuration |
| contracts/, schemas/, public/, prf-workspace/ | 4, 2, 2, 2 | |
| packages/ | 4 | now includes `benchmark-data` (resource-only) |

## Facts that affect any move

- `deps.edn` `:paths` include `"."`; this hides undeclared resource dependencies
  (it is what let Sew tests read `evaluation/` and `data/` by relative path).
- `packages/benchmark-data` exposes `evaluation/` and `data/` through symlinks;
  a move of either directory must update those symlinks.
- Root `scenarios` is a symlink to `evaluation/scenarios`; `AGENTS.md` is a
  symlink to `.ai/AGENTS.md` in the working tree.
- `data/fixtures/traces/*.trace.json` are untracked generated files that the
  `:sew-reference-v1` suite in `framework/src/resolver_sim/scenario/suites.clj`
  lists. That suite (and the other `sew-*` suites there) is Sew content in PRF.
- `etc/deployments` baseline JSONs reference a Sew namespace path as frozen
  historical artifacts; do not rewrite them.
- `prf-workspace/` (2 tracked files) and `sew-p131/` (present in the agent
  working tree, not tracked in this branch) *unverified*: inspect for
  uncommitted work, worktrees and symlinks before any removal.
- `results/` and `target/` are generated and ignored.
- CI (`.github/`, 8 files), `bb.edn` tasks and `scripts/` embed many of these
  paths *unverified*: grep each before moving.
- Preserve historical evidence, qualification records and content-addressed
  artifacts (`evidence/`, `data/golden`, `etc/deployments`): their identity
  depends on path or content and they are not build output.

## Proposed passes (do not combine with extraction commits)

1. Finish the Sew extraction (in progress; see `known-gaps.edn` in the Sew repo).
2. Low-risk consolidation: `profiles/` into `config/`, `scripts/` into
   `tooling/scripts/`, `results/` into `target/results/`, classify `etc/`.
3. One core source tree and one core test tree (`framework/*`, `protocols_src/`,
   `yield_runtime_src/` into `src/`, `test/`, `packages/*`), explicit packages.
4. Remove `"."` from `:paths`; each component declares its source and resource
   roots; clean-checkout tests pass with no implicit repository-root reads.

## Ownership map (proposal)

| Current | Proposed | Action |
|---|---|---|
| framework/{src,test,resources,packages} | src/, test/, resources/, packages/ | consolidate |
| protocols_src/ | packages/host/ | separate generic host code |
| yield_runtime_src/ | packages/yield-runtime/ | package |
| pro-rata/ | packages/pro-rata/ | reconcile with extracted repos |
| evaluation/, data/ | packages/benchmark-data/ (+ tooling/evaluation/) | separate inputs from execution; classify Sew-owned data first |
| schemas/, public/ | resources/ | consolidate / classify |
| scripts/, profiles/ | tooling/scripts/, config/profiles/ | consolidate |
| etc/ | config/ or tooling/ | eliminate as a category |
| contracts/ | owning package or EVM repo | classify |
| evidence/ | package, fixtures or external store | classify by retention |
| prf-workspace/, sew-p131/ | external workspace | investigate, then remove when safe |
