.PHONY: reference-validation-v1
reference-validation-v1:
	./suites/reference-validation-v1/scripts/run.sh

.PHONY: speds-check
speds-check:
	clojure -M:notebooks:check -m scripts.scenarios.speds-consistency-check

.PHONY: speds-issues
speds-issues:
	clojure scripts/scenarios/speds_generate_issues.clj

.PHONY: speds-comparator-shadow
speds-comparator-shadow:
	clojure -M:speds-comparator-shadow

# Generates both findings and issues (the script calls save-findings! + save-issues!).
# Renamed to speds-findings for backward compat with speds-artifacts.
.PHONY: speds-findings
speds-findings:
	clojure scripts/scenarios/speds_generate_issues.clj

.PHONY: speds-artifacts
speds-artifacts:
	$(MAKE) speds-findings
	$(MAKE) speds-issues
	$(MAKE) speds-check

.PHONY: semantic-registry-generate
semantic-registry-generate:
	clojure -M:test -m resolver-sim.tools.generate-semantic-vocab

.PHONY: semantic-registry-check
semantic-registry-check:
	clojure -M:test -m resolver-sim.tools.generate-semantic-vocab --check

.PHONY: semantic-phase3-check
semantic-phase3-check:
	$(MAKE) semantic-registry-check
	clojure -M:test -e "(require 'resolver-sim.notebooks.speds.findings-comparator-test 'resolver-sim.notebooks.speds.issues-shadow-report-test 'resolver-sim.notebooks.speds.core-test 'resolver-sim.evidence.semantic-facts-test 'resolver-sim.definitions.registry-test) (clojure.test/run-tests 'resolver-sim.notebooks.speds.findings-comparator-test 'resolver-sim.notebooks.speds.issues-shadow-report-test 'resolver-sim.notebooks.speds.core-test 'resolver-sim.evidence.semantic-facts-test 'resolver-sim.definitions.registry-test)" 2>&1

.PHONY: state-machine-docs-generate
state-machine-docs-generate:
	clojure scripts/scenarios/generate_state_machine_docs.clj --protocol sew

.PHONY: state-machine-docs-check
state-machine-docs-check:
	clojure scripts/scenarios/generate_state_machine_docs.clj --protocol sew --check

.PHONY: protocol-sew-docs-generate
protocol-sew-docs-generate:
	clojure scripts/scenarios/generate_state_machine_docs.clj --protocol sew

.PHONY: protocol-sew-docs-check
protocol-sew-docs-check:
	clojure scripts/scenarios/generate_state_machine_docs.clj --protocol sew --check

.PHONY: concepts-check
concepts-check:
	clojure scripts/concepts_validate.clj

.PHONY: docs-as-code-check
docs-as-code-check:
	$(MAKE) concepts-check
	$(MAKE) semantic-registry-check
	$(MAKE) core-generated-docs-check
	$(MAKE) state-machine-docs-check

.PHONY: core-generated-docs-generate
core-generated-docs-generate:
	clojure scripts/scenarios/generate_core_docs.clj

.PHONY: core-generated-docs-check
core-generated-docs-check:
	clojure scripts/scenarios/generate_core_docs.clj --check

.PHONY: docs-as-code-check-framework
docs-as-code-check-framework:
	$(MAKE) concepts-check
	$(MAKE) semantic-registry-check
	$(MAKE) core-generated-docs-check

.PHONY: docs-as-code-check-sew
docs-as-code-check-sew:
	$(MAKE) semantic-registry-check
	$(MAKE) protocol-sew-docs-check

.PHONY: verify-reference-validation-v1
verify-reference-validation-v1:
	./suites/reference-validation-v1/scripts/verify.sh

.PHONY: trace-provenance
trace-provenance:
	python3 scripts/trace-solidity-verify --sew-repo "$${SEW_SOLIDITY_PATH:-../sew-protocol}"

.PHONY: clean-reference-validation-v1
clean-reference-validation-v1:
	./suites/reference-validation-v1/scripts/clean.sh

.PHONY: report-reference-validation-v1
report-reference-validation-v1:
	./suites/reference-validation-v1/scripts/generate-report.sh

.PHONY: reference-validation-v1-check
reference-validation-v1-check:
	$(MAKE) clean-reference-validation-v1
	$(MAKE) reference-validation-v1
	$(MAKE) verify-reference-validation-v1
	$(MAKE) report-reference-validation-v1

.PHONY: refresh-reference-validation-v1
refresh-reference-validation-v1:
	clojure -M:reference-validation --refresh-expected

.PHONY: sew-domain-reference-v1
sew-domain-reference-v1:
	@test -n "$(SEW_MODEL_EXTENSIONS_ROOT)" || { echo 'Set SEW_MODEL_EXTENSIONS_ROOT to a checkout of Sew-Protocol/prf-sew-model-extensions.' >&2; exit 2; }
	cd "$(SEW_MODEL_EXTENSIONS_ROOT)" && qualification/sew-domain-reference-v1/scripts/run.sh

.PHONY: verify-sew-domain-reference-v1
verify-sew-domain-reference-v1:
	@test -n "$(SEW_MODEL_EXTENSIONS_ROOT)" || { echo 'Set SEW_MODEL_EXTENSIONS_ROOT to a checkout of Sew-Protocol/prf-sew-model-extensions.' >&2; exit 2; }
	cd "$(SEW_MODEL_EXTENSIONS_ROOT)" && qualification/sew-domain-reference-v1/scripts/verify.sh

.PHONY: clean-sew-domain-reference-v1
clean-sew-domain-reference-v1:
	@test -n "$(SEW_MODEL_EXTENSIONS_ROOT)" || { echo 'Set SEW_MODEL_EXTENSIONS_ROOT to a checkout of Sew-Protocol/prf-sew-model-extensions.' >&2; exit 2; }
	cd "$(SEW_MODEL_EXTENSIONS_ROOT)" && qualification/sew-domain-reference-v1/scripts/clean.sh

.PHONY: report-sew-domain-reference-v1
report-sew-domain-reference-v1:
	@test -n "$(SEW_MODEL_EXTENSIONS_ROOT)" || { echo 'Set SEW_MODEL_EXTENSIONS_ROOT to a checkout of Sew-Protocol/prf-sew-model-extensions.' >&2; exit 2; }
	cd "$(SEW_MODEL_EXTENSIONS_ROOT)" && qualification/sew-domain-reference-v1/scripts/generate-report.sh

.PHONY: sew-domain-reference-v1-check
sew-domain-reference-v1-check:
	$(MAKE) clean-sew-domain-reference-v1 SEW_MODEL_EXTENSIONS_ROOT="$(SEW_MODEL_EXTENSIONS_ROOT)"
	$(MAKE) sew-domain-reference-v1 SEW_MODEL_EXTENSIONS_ROOT="$(SEW_MODEL_EXTENSIONS_ROOT)"
	$(MAKE) verify-sew-domain-reference-v1 SEW_MODEL_EXTENSIONS_ROOT="$(SEW_MODEL_EXTENSIONS_ROOT)"
	$(MAKE) report-sew-domain-reference-v1 SEW_MODEL_EXTENSIONS_ROOT="$(SEW_MODEL_EXTENSIONS_ROOT)"

.PHONY: refresh-sew-domain-reference-v1
refresh-sew-domain-reference-v1:
	@test -n "$(SEW_MODEL_EXTENSIONS_ROOT)" || { echo 'Set SEW_MODEL_EXTENSIONS_ROOT to a checkout of Sew-Protocol/prf-sew-model-extensions.' >&2; exit 2; }
	cd "$(SEW_MODEL_EXTENSIONS_ROOT)" && qualification/sew-domain-reference-v1/scripts/run.sh --refresh-expected

.PHONY: yield-reference-v1
yield-reference-v1:
	./suites/yield-reference-v1/scripts/run.sh

.PHONY: verify-yield-reference-v1
verify-yield-reference-v1:
	./suites/yield-reference-v1/scripts/verify.sh

.PHONY: clean-yield-reference-v1
clean-yield-reference-v1:
	./suites/yield-reference-v1/scripts/clean.sh

.PHONY: report-yield-reference-v1
report-yield-reference-v1:
	./suites/yield-reference-v1/scripts/generate-report.sh

.PHONY: yield-reference-v1-check
yield-reference-v1-check:
	$(MAKE) clean-yield-reference-v1
	$(MAKE) yield-reference-v1
	$(MAKE) verify-yield-reference-v1
	$(MAKE) report-yield-reference-v1

.PHONY: refresh-yield-reference-v1
refresh-yield-reference-v1:
	clojure -M:reference-validation --suite-root suites/yield-reference-v1 --protocol yield --refresh-expected

# ---------------------------------------------------------------------------
# XTDB
# ---------------------------------------------------------------------------

.PHONY: xtdb
xtdb:
	docker compose -f config/docker-compose.yaml up -d xtdb

.PHONY: xtdb-stop
xtdb-stop:
	docker compose -f config/docker-compose.yaml stop xtdb

.PHONY: xtdb-down
xtdb-down:
	docker compose -f config/docker-compose.yaml down xtdb

.PHONY: xtdb-logs
xtdb-logs:
	docker compose -f config/docker-compose.yaml logs xtdb

.PHONY: postgres
postgres:
	docker compose -f config/docker-compose.yaml up -d postgres

.PHONY: postgres-stop
postgres-stop:
	docker compose -f config/docker-compose.yaml stop postgres

.PHONY: postgres-down
postgres-down:
	docker compose -f config/docker-compose.yaml down postgres

.PHONY: postgres-logs
postgres-logs:
	docker compose -f config/docker-compose.yaml logs -f postgres

.PHONY: postgres-ps
postgres-ps:
	docker compose -f config/docker-compose.yaml ps postgres

.PHONY: postgres-reset
postgres-reset:
	docker compose -f config/docker-compose.yaml down -v postgres && docker compose -f config/docker-compose.yaml up -d postgres

.PHONY: postgres-migrate
postgres-migrate:
	DATABASE_URL="$${DATABASE_URL:-jdbc:postgresql://localhost:5433/postgres?user=postgres&password=postgres}" \
		clojure -M -m resolver-sim.db.migrate

.PHONY: test-integration-postgres
test-integration-postgres:
	clojure -M:test -e "(require 'resolver-sim.resubmission.postgres-admission-store-test) (clojure.test/run-tests 'resolver-sim.resubmission.postgres-admission-store-test)"

.PHONY: test-integration-postgres-concurrency
test-integration-postgres-concurrency:
	clojure -M:test -e "(require 'resolver-sim.resubmission.postgres-admission-concurrency-test) (clojure.test/run-tests 'resolver-sim.resubmission.postgres-admission-concurrency-test)"

.PHONY: test-integration-postgres-all
test-integration-postgres-all:
	clojure -M:test -e "(require 'resolver-sim.resubmission.postgres-admission-store-test 'resolver-sim.resubmission.postgres-admission-concurrency-test) (clojure.test/run-tests 'resolver-sim.resubmission.postgres-admission-store-test 'resolver-sim.resubmission.postgres-admission-concurrency-test)"

.PHONY: db-setup
db-setup: xtdb
	bb db:setup

# ---------------------------------------------------------------------------
# Sew test runners (quick wins — single JVM, noop evidence capture)
# ---------------------------------------------------------------------------

SEW_NS := resolver-sim.protocols.sew
SEW_UNIT_NS := \
	resolver-sim.protocols.sew.accounting-test \
	resolver-sim.protocols.sew.alias-test \
	resolver-sim.protocols.sew.authority-test \
	resolver-sim.protocols.sew.claimable-classification-test \
	resolver-sim.protocols.sew.diff-test \
	resolver-sim.protocols.sew.dispute-capacity-test \
	resolver-sim.protocols.sew.economics-test \
	resolver-sim.protocols.sew.force-authorisation-test \
	resolver-sim.protocols.sew.forking-strategist-expectations-test \
	resolver-sim.protocols.sew.funds-ledger-projection-test \
	resolver-sim.protocols.sew.governance-gates-test \
	resolver-sim.protocols.sew.governance-identity-test \
	resolver-sim.protocols.sew.governance-authorization-test \
	resolver-sim.protocols.sew.governance-test \
	resolver-sim.protocols.sew.idempotence-checklist-test \
	resolver-sim.protocols.sew.lifecycle-test \
	resolver-sim.protocols.sew.phase-k-test \
	resolver-sim.protocols.sew.phase-m-test \
	resolver-sim.protocols.sew.properties-test \
	resolver-sim.protocols.sew.registry-immutability-test \
	resolver-sim.protocols.sew.related-claims-test \
	resolver-sim.protocols.sew.research-resolution-test \
	resolver-sim.protocols.sew.resolution-test \
	resolver-sim.protocols.sew.resolver-yield-accrual-test \
	resolver-sim.protocols.sew.snapshot-boundary-test \
	resolver-sim.protocols.sew.snapshot-test \
	resolver-sim.protocols.sew.state-machine-test \
	resolver-sim.protocols.sew.temporal-boundary-test \
	resolver-sim.protocols.sew.temporal-generator-test \
	resolver-sim.protocols.sew.trace-export-idempotency-test \
	resolver-sim.protocols.sew.yield.failure-test \
	resolver-sim.protocols.sew.yield.finalize-parity-test \
	resolver-sim.protocols.sew.yield.policy-test \
	resolver-sim.protocols.sew.yield-reorg-race-test \
	resolver-sim.protocols.sew.yield-solvency-test \
	resolver-sim.assurance.force-authorisation-portability-test \
	resolver-sim.benchmark.game-theory-validation-test \
	resolver-sim.benchmark.sew-pre-application-test \
	resolver-sim.protocols.sew.slashing-test \
	resolver-sim.protocols.sew.evidence.slashing-test

# AOT is not viable for this codebase (filesystem path-length limits on
# deeply nested closures, and a missing SimulationAdapter dependency).
# The speed wins come from single-JVM batching + noop evidence capture
# + RAM-backed temp dir (/dev/shm) for evidence artifact I/O.
# See https://clojure.org/guides/tools_build#_aot_compilation for details.

.PHONY: ramdisk
ramdisk:
	@echo "Testing /dev/shm (RAM-backed tmpfs) availability:"
	@ls -la /dev/shm | head -2

.PHONY: cache
cache:
	@echo "=== Pre-computing classpath cache ==="
	clojure -P -M:test:with-sew -e "(println :cached)"

.PHONY: test-sew
test-sew: | cache
	clojure -M:test:with-sew -m scripts.run-sew-tests unit

.PHONY: test-sew-scenario
test-sew-scenario: | cache
	clojure -M:test:with-sew -m scripts.run-sew-tests scenario

.PHONY: test-sew-all
test-sew-all: | cache
	clojure -M:test:with-sew -m scripts.run-sew-tests all

.PHONY: test-sew-parallel
test-sew-parallel: | cache
	clojure -M:test:with-sew -m scripts.parallel-test-runner --noop-capture $(SEW_UNIT_NS)

.PHONY: test-sew-quick
test-sew-quick:
	@echo "=== Fast path: skip cache, noop capture, single JVM ==="
	clojure -M:test:with-sew -m scripts.run-sew-tests unit

.PHONY: test-dr
test-dr:
	@echo "=== Dispute-resolution coverage (RAM-backed evidence) ==="
	clojure -M:test:with-sew -e "\
	  (require '[resolver-sim.test-util :as tu]) \
	  (require 'resolver-sim.protocols.sew.dispute-resolution-coverage-test) \
	  (tu/with-temp-evidence \
	    (fn [] (clojure.test/run-tests 'resolver-sim.protocols.sew.dispute-resolution-coverage-test)))"

# Run the GitHub Actions workflows locally with act (`gh act`) before pushing.
# Add -j <job> or -W <workflow.yml> to run a subset. See bin/ci --help.
.PHONY: ci
ci:
	./bin/ci

# ── Allocation coprocessor ──
# The independent Rust kernel + SP1 guest/prover live in the pinned
# prf-coprocessor repository. Solidity verification and PRF conformance remain
# in their owning repositories. The gate remains
#   PRF reference result == native Rust result,
# with SP1 proof generation and on-chain verification as the next phase.
# See docs/allocation-proofs/.

.PHONY: setup-coprocessor allocation-rust-test
setup-coprocessor:
	./scripts/setup-prf-coprocessor.sh

allocation-rust-test:
	PRF_COPROCESSOR_ROOT="$$(./scripts/resolve-prf-coprocessor.sh)" && cd "$$PRF_COPROCESSOR_ROOT" && cargo fmt --check && cargo test --locked

.PHONY: allocation-rust-clippy
allocation-rust-clippy:
	PRF_COPROCESSOR_ROOT="$$(./scripts/resolve-prf-coprocessor.sh)" && cd "$$PRF_COPROCESSOR_ROOT" && cargo clippy --locked --all-targets --all-features -- -D warnings

.PHONY: allocation-guest
allocation-guest:
	PRF_COPROCESSOR_ROOT="$$(./scripts/resolve-prf-coprocessor.sh)" && cd "$$PRF_COPROCESSOR_ROOT" && cargo build --locked --release -p allocation-sp1-program

.PHONY: allocation-realized-guest
allocation-realized-guest:
	PRF_COPROCESSOR_ROOT="$$(./scripts/resolve-prf-coprocessor.sh)" && cd "$$PRF_COPROCESSOR_ROOT" && cargo build --locked --release -p realized-statement-sp1-program

.PHONY: allocation-contracts
allocation-contracts:
	cd contracts/allocation && forge build --quiet && forge test

.PHONY: allocation-conformance
allocation-conformance:
	./scripts/conformance/conformance.sh

.PHONY: allocation-realized-conformance
allocation-realized-conformance:
	PRF_COPROCESSOR_ROOT="$$(./scripts/resolve-prf-coprocessor.sh)" && cd "$$PRF_COPROCESSOR_ROOT" && cargo build --locked --release -p allocation-kernel --bin realized-statement-kernel
	./scripts/conformance/realized-statement-conformance.sh

.PHONY: allocation-realized-proof
allocation-realized-proof:
	sh ./scripts/prove-realized-statement.sh

.PHONY: allocation-realized-proof-artifact-verify
allocation-realized-proof-artifact-verify:
	clojure -M -m resolver-sim.allocation.proof-artifact-verify results/allocation/a-vs-b-plus-c/realized-statement/sp1-proof-artifact.json

.PHONY: allocation-realized-proof-sdk-verify
allocation-realized-proof-sdk-verify:
	PRF_COPROCESSOR_ROOT="$$(./scripts/resolve-prf-coprocessor.sh)" && cd "$$PRF_COPROCESSOR_ROOT" && SP1_PROVER=cpu cargo run --locked --release -p allocation-sp1-script --bin realized-statement-verify -- --artifact "$(CURDIR)/results/allocation/a-vs-b-plus-c/realized-statement/sp1-proof-artifact.json"

.PHONY: allocation-test
allocation-test: allocation-rust-test allocation-rust-clippy allocation-guest allocation-realized-guest allocation-contracts allocation-conformance allocation-realized-conformance
