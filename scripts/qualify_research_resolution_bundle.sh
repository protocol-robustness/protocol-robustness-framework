#!/usr/bin/env bash
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
probe_dir=$(mktemp -d "${TMPDIR:-/tmp}/prf-research-resolution-bundle.XXXXXX")
trap 'rm -rf "$probe_dir"' EXIT
mkdir -p "$probe_dir/clj-config"
cd "$repo_root"

while IFS= read -r namespace; do
  relative_path=$(printf '%s' "$namespace" | tr '.' '/' | tr '-' '_').clj
  if [[ "$namespace" == prf.* ]]; then
    continue # resolved from the immutable prf/canonical Git dependency
  else
    source_path="framework/src/$relative_path"
  fi
  if [[ ! -f "$source_path" ]]; then
    printf 'missing declared research source: %s (%s)\n' \
      "$namespace" "$source_path" >&2
    exit 1
  fi
  mkdir -p "$probe_dir/src/$(dirname "$relative_path")"
  cp "$source_path" "$probe_dir/src/$relative_path"
done < <(CLJ_CONFIG="$probe_dir/clj-config" clojure -J-XX:-UsePerfData -M:test -e '
  (require (quote clojure.edn))
  (let [manifest (clojure.edn/read-string
                  (slurp "framework/packages/prf-research-contracts/DEPENDENCIES.edn"))]
    (doseq [namespace (:current-transitive-source-closure manifest)]
      (println namespace)))')

# The legacy ratification tests still assert that descriptive certificate
# consensus is not a substitute for the independent ratification quorum.
mkdir -p "$probe_dir/src/resolver_sim/benchmark/review"
cp framework/src/resolver_sim/benchmark/review/three_member_certificate.clj \
   "$probe_dir/src/resolver_sim/benchmark/review/three_member_certificate.clj"
cp framework/src/resolver_sim/benchmark/review/position_group.clj \
   "$probe_dir/src/resolver_sim/benchmark/review/position_group.clj"
cp framework/src/resolver_sim/benchmark/researcher_position.clj \
   "$probe_dir/src/resolver_sim/benchmark/researcher_position.clj"
cp framework/src/resolver_sim/benchmark/review_member_canonical_indices.clj \
   "$probe_dir/src/resolver_sim/benchmark/review_member_canonical_indices.clj"
# The ratification test reuses the subject-decisions test fixture, whose signer
# depends on these two implementation sources outside the production closure.
mkdir -p "$probe_dir/src/resolver_sim/resubmission"
cp framework/src/resolver_sim/resubmission/admission_authorization.clj \
   "$probe_dir/src/resolver_sim/resubmission/admission_authorization.clj"
cp framework/src/resolver_sim/signed_external_decision.clj \
   "$probe_dir/src/resolver_sim/signed_external_decision.clj"

mkdir -p "$probe_dir/resources/config" \
         "$probe_dir/test/resolver_sim/research" \
         "$probe_dir/test/resolver_sim/assurance" \
         "$probe_dir/test/fixtures" \
         "$probe_dir/schemas" \
         "$probe_dir/qualification"
cp scripts/qualify_research_resolution_bundle.sh \
   "$probe_dir/qualification/qualify_research_resolution_bundle.sh"
cp framework/packages/prf-research-contracts/DEPENDENCIES.edn \
   "$probe_dir/qualification/research-dependencies.edn"
cp config/defaults.edn "$probe_dir/resources/config/defaults.edn"
cp framework/test/resolver_sim/research/resolution_lifecycle_test.clj \
   "$probe_dir/test/resolver_sim/research/resolution_lifecycle_test.clj"
cp framework/test/resolver_sim/research/remediation_verification_test.clj \
   "$probe_dir/test/resolver_sim/research/remediation_verification_test.clj"
cp framework/test/resolver_sim/research/method_verification_test.clj \
   "$probe_dir/test/resolver_sim/research/method_verification_test.clj"
cp framework/test/resolver_sim/research/resolution_applicability_test.clj \
   "$probe_dir/test/resolver_sim/research/resolution_applicability_test.clj"
cp framework/test/resolver_sim/research/resolution_readback_v2_test.clj \
   "$probe_dir/test/resolver_sim/research/resolution_readback_v2_test.clj"
cp framework/test/resolver_sim/research/research_schema_contract_test.clj \
   "$probe_dir/test/resolver_sim/research/research_schema_contract_test.clj"
cp framework/test/resolver_sim/research/ratification_test.clj \
   "$probe_dir/test/resolver_sim/research/ratification_test.clj"
cp framework/test/resolver_sim/assurance/subject_decisions_test.clj \
   "$probe_dir/test/resolver_sim/assurance/subject_decisions_test.clj"
mkdir -p "$probe_dir/framework/test/fixtures" "$probe_dir/framework/schemas"
cp -R framework/test/fixtures/signing-keys "$probe_dir/framework/test/fixtures/signing-keys"
cp framework/schemas/prf-research-*.json "$probe_dir/framework/schemas/"
mkdir -p "$probe_dir/framework/test/forensic_python"
cp framework/test/forensic_python/test_rlc_canonical_vectors.py \
   "$probe_dir/framework/test/forensic_python/test_rlc_canonical_vectors.py"
cp framework/test/forensic_python/requirements.txt \
   "$probe_dir/qualification/python-requirements.txt"

content_hash=$(cd "$probe_dir" && find src resources test framework/schemas qualification -type f -print0 \
  | sort -z | xargs -0 sha256sum | sha256sum | awk '{print $1}')
printf 'research-resolution-bundle-content-set=sha256:%s\n' "$content_hash"

cd "$probe_dir"
CLJ_CONFIG="$probe_dir/clj-config" clojure -J-XX:-UsePerfData -Srepro -Sdeps '{:paths ["src" "test" "resources"]
 :deps {org.clojure/clojure {:mvn/version "1.12.0"}
        org.clojure/tools.logging {:mvn/version "1.2.4"}
        org.clojure/data.json {:mvn/version "2.4.0"}
        org.slf4j/slf4j-api {:mvn/version "1.7.36"}
        metosin/malli {:mvn/version "0.17.0"}
        buddy/buddy-core {:mvn/version "1.12.0-430"}
        prf/canonical {:git/url "https://github.com/protocol-robustness/prf-canonical.git"
                       :git/sha "5e2b520feca812b049ba397b7b3681963c66a48c"
                       :deps/root "clj"}}}' -M -e '
  (require (quote clojure.test)
           (quote resolver-sim.research.resolution-lifecycle-test)
           (quote resolver-sim.research.remediation-verification-test)
           (quote resolver-sim.research.method-verification-test)
           (quote resolver-sim.research.resolution-applicability-test)
           (quote resolver-sim.research.resolution-readback-v2-test)
           (quote resolver-sim.research.research-schema-contract-test)
           (quote resolver-sim.research.ratification-test))
  (let [result (clojure.test/run-tests
                (quote resolver-sim.research.resolution-lifecycle-test)
                (quote resolver-sim.research.remediation-verification-test)
                (quote resolver-sim.research.method-verification-test)
                (quote resolver-sim.research.resolution-applicability-test)
                (quote resolver-sim.research.resolution-readback-v2-test)
                (quote resolver-sim.research.research-schema-contract-test)
                (quote resolver-sim.research.ratification-test))]
    (when (pos? (+ (:fail result) (:error result)))
      (System/exit 1)))'

PYTEST_DISABLE_PLUGIN_AUTOLOAD=1 python -m pytest -q \
  framework/test/forensic_python/test_rlc_canonical_vectors.py
