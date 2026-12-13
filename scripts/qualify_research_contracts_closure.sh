#!/usr/bin/env bash
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
probe_dir=$(mktemp -d "${TMPDIR:-/tmp}/prf-research-contracts-closure.XXXXXX")
trap 'rm -rf "$probe_dir"' EXIT
cd "$repo_root"

while IFS= read -r namespace; do
  relative_path=$(printf '%s' "$namespace" | tr '.' '/' | tr '-' '_').clj
  if [[ "$namespace" == prf.* ]]; then
    continue # resolved from the immutable prf/canonical Git dependency
  else
    source_path="framework/src/$relative_path"
  fi
  if [[ ! -f "$source_path" ]]; then
    printf 'missing research dependency source: %s (%s)\n' \
      "$namespace" "$source_path" >&2
    exit 1
  fi
  mkdir -p "$probe_dir/src/$(dirname "$relative_path")"
  cp "$source_path" "$probe_dir/src/$relative_path"
done < <(clojure -M:test -e '
  (require (quote clojure.edn))
  (let [manifest (clojure.edn/read-string
                  (slurp "framework/packages/prf-research-contracts/DEPENDENCIES.edn"))]
    (doseq [namespace (:current-transitive-source-closure manifest)]
      (println namespace)))')

mkdir -p "$probe_dir/resources/config" \
         "$probe_dir/test/resolver_sim/research" \
         "$probe_dir/test/resolver_sim/benchmark"
cp config/defaults.edn "$probe_dir/resources/config/defaults.edn"
cp framework/test/resolver_sim/research/research_contract_api_test.clj \
   "$probe_dir/test/resolver_sim/research/research_contract_api_test.clj"
cp framework/test/resolver_sim/research/resolution_acceptance_context_test.clj \
   "$probe_dir/test/resolver_sim/research/resolution_acceptance_context_test.clj"
cp framework/test/resolver_sim/benchmark/research_claim_acceptance_test.clj \
   "$probe_dir/test/resolver_sim/benchmark/research_claim_acceptance_test.clj"
cp framework/test/resolver_sim/benchmark/research_claim_lifecycle_test.clj \
   "$probe_dir/test/resolver_sim/benchmark/research_claim_lifecycle_test.clj"

content_hash=$(cd "$probe_dir" && find src resources test -type f -print0 \
  | sort -z | xargs -0 sha256sum | sha256sum | awk '{print $1}')
printf 'isolated-source-content-set=sha256:%s\n' "$content_hash"

cd "$probe_dir"
clojure -Srepro -Sdeps '{:paths ["src" "test" "resources"]
 :deps {org.clojure/clojure {:mvn/version "1.12.0"}
        org.clojure/tools.logging {:mvn/version "1.2.4"}
        org.clojure/data.json {:mvn/version "2.4.0"}
        org.slf4j/slf4j-api {:mvn/version "1.7.36"}
        buddy/buddy-core {:mvn/version "1.12.0-430"}
        prf/canonical {:git/url "https://github.com/protocol-robustness/prf-canonical.git"
                       :git/sha "5e2b520feca812b049ba397b7b3681963c66a48c"
                       :deps/root "clj"}}}' -M -e '
  (require (quote clojure.test)
           (quote resolver-sim.research.api)
           (quote resolver-sim.research.research-contract-api-test)
           (quote resolver-sim.research.resolution-acceptance-context-test)
           (quote resolver-sim.benchmark.research-claim-acceptance-test)
           (quote resolver-sim.benchmark.research-claim-lifecycle-test))
  (let [result (clojure.test/run-tests
                (quote resolver-sim.research.research-contract-api-test)
                (quote resolver-sim.research.resolution-acceptance-context-test)
                (quote resolver-sim.benchmark.research-claim-acceptance-test)
                (quote resolver-sim.benchmark.research-claim-lifecycle-test))]
    (when (pos? (+ (:fail result) (:error result)))
      (System/exit 1)))'
