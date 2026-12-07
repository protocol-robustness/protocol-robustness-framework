#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$repo_root"

clojure -Srepro -M:test -e "(require 'clojure.test 'resolver-sim.extensions.package-boundary-test) (let [r (clojure.test/run-tests 'resolver-sim.extensions.package-boundary-test)] (when (pos? (+ (:fail r) (:error r))) (System/exit 1)))"

(cd ../../prf-extensions/packages/force-authorisation && clojure -Srepro -M:test)

(cd ../../prf-extensions/packages/held-custody && clojure -Srepro -M:test)

(cd ../../prf-extensions/packages/repairability-report && clojure -Srepro -M:test)

bash scripts/qualify_extension_core_api_v1.sh
