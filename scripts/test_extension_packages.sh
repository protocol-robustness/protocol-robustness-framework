#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$repo_root"

clojure -Srepro -M:test -e "(require 'clojure.test 'resolver-sim.extensions.package-boundary-test) (let [r (clojure.test/run-tests 'resolver-sim.extensions.package-boundary-test)] (when (pos? (+ (:fail r) (:error r))) (System/exit 1)))"

# Resolve the pinned Sew model checkout from the root test classpath. The PRF
# runtime sources and tests live in the external package. Its in-tree-test alias
# adds the local yield fixture and economics package needed by the test runner.
model_src="$(clojure -Srepro -Spath -M:test | tr ':' '\n' | awk '/\/packages\/sew-protocol-model\/src$/ && !found { print; found = 1 }')"
if [[ -z "$model_src" ]]; then
  echo "could not resolve the pinned Sew model package from the root test classpath" >&2
  exit 1
fi
model_root="${model_src%/src}"
if [[ ! -f "$model_root/deps.edn" ]]; then
  echo "resolved Sew model package has no deps.edn: $model_root" >&2
  exit 1
fi
(cd "$model_root" && clojure -Srepro -M:sew-pro-rata-economics:in-tree-test -m resolver-sim.protocols.sew.package-test-runner)

yield_classpath="$(cd extensions/sew-yield-integration && clojure -Srepro -Spath -M:test)"
yield_src="$(printf '%s' "$yield_classpath" | tr ':' '\n' | awk '/\/extensions\/sew-yield-integration\/src$/ && !found { print; found = 1 }')"
if [[ -z "$yield_src" ]]; then
  echo "could not resolve the pinned Sew yield integration package" >&2
  exit 1
fi
(cd "${yield_src%/src}" && clojure -Srepro -M:test)

(cd extensions/sew-core-profile-adapter && clojure -Srepro -M:test -e "(require 'clojure.test 'prf.extensions.sew-core-profile-adapter.adapter-test) (let [r (clojure.test/run-tests 'prf.extensions.sew-core-profile-adapter.adapter-test)] (when (pos? (+ (:fail r) (:error r))) (System/exit 1)))")

(cd extensions/force-authorisation && clojure -Srepro -M:test -e "(require 'clojure.test 'prf.extensions.force-authorisation.manifest-test 'prf.extensions.force-authorisation.scope-verification-test) (let [r (clojure.test/run-tests 'prf.extensions.force-authorisation.manifest-test 'prf.extensions.force-authorisation.scope-verification-test)] (when (pos? (+ (:fail r) (:error r))) (System/exit 1)))")

(cd extensions/held-custody && clojure -Srepro -M:test -e "(require 'clojure.test 'prf.extensions.held-custody.authoritative-gate-test 'prf.extensions.held-custody.authorisation-classification-test 'prf.extensions.held-custody.core-seam-test 'prf.extensions.held-custody.golden-vectors-test 'prf.extensions.held-custody.historical-read-conformance-test 'prf.extensions.held-custody.legacy-add-held-test 'prf.extensions.held-custody.manifest-test 'prf.extensions.held-custody.mutation-test 'prf.extensions.held-custody.semantic-admission-test 'prf.extensions.held-custody.aggregate-test) (let [r (apply clojure.test/run-tests ['prf.extensions.held-custody.authoritative-gate-test 'prf.extensions.held-custody.authorisation-classification-test 'prf.extensions.held-custody.core-seam-test 'prf.extensions.held-custody.golden-vectors-test 'prf.extensions.held-custody.historical-read-conformance-test 'prf.extensions.held-custody.legacy-add-held-test 'prf.extensions.held-custody.manifest-test 'prf.extensions.held-custody.mutation-test 'prf.extensions.held-custody.semantic-admission-test 'prf.extensions.held-custody.aggregate-test])] (when (pos? (+ (:fail r) (:error r))) (System/exit 1)))")

(cd extensions/repairability-report && clojure -Srepro -M:test -e "(require 'clojure.test 'prf.extensions.repairability-report.report-test) (let [r (clojure.test/run-tests 'prf.extensions.repairability-report.report-test)] (when (pos? (+ (:fail r) (:error r))) (System/exit 1)))")

bash scripts/qualify_extension_core_api_v1.sh
