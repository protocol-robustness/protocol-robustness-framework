#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd "$(dirname "$0")" && pwd)"
repo_root="$(cd "$script_dir/.." && pwd)"
cd "$repo_root"

# Resolve the sibling extension repository from committed source by default.
# A shared checkout may contain another agent's uncommitted work; that must not
# silently become the qualification input. Set PRF_EXTENSIONS_REF to select a
# different committed revision or PRF_EXTENSIONS_ROOT to select another clone.
if [[ -z "${PRF_EXTENSIONS_SNAPSHOT:-}" ]]; then
  PRF_EXTENSIONS_SNAPSHOT="$(bash scripts/extension_source_snapshot.sh)"
  cleanup_snapshot=1
  trap 'rm -rf "$PRF_EXTENSIONS_SNAPSHOT"' EXIT
fi
export PRF_EXTENSIONS_SNAPSHOT

clojure -Srepro -M:test -e "(require 'clojure.test 'resolver-sim.extensions.package-boundary-test) (let [r (clojure.test/run-tests 'resolver-sim.extensions.package-boundary-test)] (when (pos? (+ (:fail r) (:error r))) (System/exit 1)))"

(cd "$PRF_EXTENSIONS_SNAPSHOT/packages/force-authorisation" && clojure -Srepro -M:test)

(cd "$PRF_EXTENSIONS_SNAPSHOT/packages/held-custody" && clojure -Srepro -M:test)

(cd "$PRF_EXTENSIONS_SNAPSHOT/packages/repairability-report" && clojure -Srepro -M:test)

bash scripts/qualify_extension_core_api_v1.sh
