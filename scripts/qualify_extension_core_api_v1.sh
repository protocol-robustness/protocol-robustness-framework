#!/usr/bin/env bash
set -euo pipefail

repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
probe_dir=$(mktemp -d "${TMPDIR:-/tmp}/prf-extension-api-v1.XXXXXX")
trap 'rm -rf "$probe_dir"' EXIT
cd "$repo_root"

# Use the committed extension source snapshot supplied by the caller, or create
# one. This keeps uncommitted sibling work out of the qualification closure.
if [[ -z "${PRF_EXTENSIONS_SNAPSHOT:-}" ]]; then
  PRF_EXTENSIONS_SNAPSHOT="$(bash scripts/extension_source_snapshot.sh)"
  export PRF_EXTENSIONS_SNAPSHOT
  trap 'rm -rf "$probe_dir" "$PRF_EXTENSIONS_SNAPSHOT"' EXIT
fi

manifest="framework/packages/prf-extension-api-v1/DEPENDENCIES.edn"
actual_closure=$(clojure -M:check -e '
  (require (quote clojure.java.io)
           (quote clojure.string)
           (quote clojure.tools.namespace.find)
           (quote clojure.tools.namespace.parse))
  (let [extension-root (System/getenv "PRF_EXTENSIONS_SNAPSHOT")
        dirs ["framework/src"
              (str extension-root "/packages/force-authorisation/src")
              (str extension-root "/packages/held-custody/src")
              (str extension-root "/packages/force-authorisation/test")
              (str extension-root "/packages/held-custody/test")
              "framework/test"]
        forms (mapcat #(clojure.tools.namespace.find/find-ns-decls-in-dir
                        (clojure.java.io/file %)) dirs)
        deps (into {} (map (fn [form]
                             [(clojure.tools.namespace.parse/name-from-ns-decl form)
                              (clojure.tools.namespace.parse/deps-from-ns-decl form)])
                           forms))
        roots (concat [(symbol "resolver-sim.extensions.api.v1")
                       (symbol "resolver-sim.extensions.api.protocol.v1")
                       (symbol "resolver-sim.protocols.protocol")
                       (symbol "resolver-sim.extensions.api.pro-rata.v1")
                       (symbol "prf.extensions.api.protocol-interface-v1-test")
                       (symbol "prf.extensions.api.protocol-v1-test")
                       (symbol "prf.extensions.api.pro-rata-v1-test")]
                      (clojure.tools.namespace.find/find-namespaces-in-dir
                       (clojure.java.io/file (str extension-root "/packages/force-authorisation/test")))
                      (clojure.tools.namespace.find/find-namespaces-in-dir
                       (clojure.java.io/file (str extension-root "/packages/held-custody/test"))))
        closure (loop [todo roots seen #{}]
                  (if-let [n (first todo)]
                    (if (contains? seen n)
                      (recur (rest todo) seen)
                      (recur (concat (get deps n []) (rest todo)) (conj seen n)))
                    seen))]
    (doseq [n (sort (filter #(and (symbol? %)
                                  (clojure.string/starts-with? (str %) "resolver-sim."))
                            closure))]
      (println n)))')
expected_closure=$(clojure -M -e "(require 'clojure.edn) (doseq [n (sort (:source-closure (clojure.edn/read-string (slurp \"$manifest\"))))] (println n))")
if [[ "$actual_closure" != "$expected_closure" ]]; then
  echo "Extension API source closure drifted from $manifest" >&2
  diff -u <(printf '%s\n' "$expected_closure") <(printf '%s\n' "$actual_closure") || true
  exit 1
fi

while IFS= read -r namespace; do
  relative_path=$(printf '%s' "$namespace" | tr '.' '/' | tr '-' '_').clj
  source_path="framework/src/$relative_path"
  if [[ ! -f "$source_path" ]]; then
    printf 'missing extension API source dependency: %s (%s)\n' \
      "$namespace" "$source_path" >&2
    exit 1
  fi
  mkdir -p "$probe_dir/src/$(dirname "$relative_path")"
  cp "$source_path" "$probe_dir/src/$relative_path"
done <<< "$actual_closure"

mkdir -p "$probe_dir/resources/config" "$probe_dir/config" \
         "$probe_dir/extensions/force-authorisation" \
         "$probe_dir/extensions/held-custody"
cp config/defaults.edn "$probe_dir/resources/config/defaults.edn"
cp config/evidence.json "$probe_dir/config/evidence.json"
cp -R "$PRF_EXTENSIONS_SNAPSHOT/packages/force-authorisation/src" "$probe_dir/extensions/force-authorisation/"
cp -R "$PRF_EXTENSIONS_SNAPSHOT/packages/force-authorisation/test" "$probe_dir/extensions/force-authorisation/"
cp -R "$PRF_EXTENSIONS_SNAPSHOT/packages/held-custody/src" "$probe_dir/extensions/held-custody/"
cp -R "$PRF_EXTENSIONS_SNAPSHOT/packages/held-custody/test" "$probe_dir/extensions/held-custody/"
mkdir -p "$probe_dir/test/prf/extensions/api"
cp framework/test/prf/extensions/api/protocol_v1_test.clj "$probe_dir/test/prf/extensions/api/"
cp framework/test/prf/extensions/api/protocol_interface_v1_test.clj "$probe_dir/test/prf/extensions/api/"
cp framework/test/prf/extensions/api/pro_rata_v1_test.clj "$probe_dir/test/prf/extensions/api/"

source_root=$(cd "$probe_dir" && find src resources extensions config test -type f -print0 \
  | sort -z | xargs -0 sha256sum | sha256sum | awk '{print $1}')
printf 'isolated-source-closure=sha256:%s\n' "$source_root"

cd "$probe_dir"
clojure -Srepro -Sdeps '{:paths ["src" "resources"
                                   "extensions/force-authorisation/src"
                                   "extensions/force-authorisation/test"
                                   "extensions/held-custody/src"
                                   "extensions/held-custody/test"
                                   "test"]
 :deps {org.clojure/clojure {:mvn/version "1.12.0"}
        org.clojure/data.json {:mvn/version "2.4.0"}
        org.slf4j/slf4j-api {:mvn/version "1.7.36"}
        org.slf4j/slf4j-simple {:mvn/version "1.7.36"}
        buddy/buddy-core {:mvn/version "1.12.0-430"}
        org.clojure/test.check {:mvn/version "1.1.1"}
        prf/canonical {:git/url "https://github.com/protocol-robustness/prf-canonical.git"
                       :git/sha "5e2b520feca812b049ba397b7b3681963c66a48c"
                       :deps/root "clj"}
        prf/pro-rata-allocation {:git/url "https://github.com/protocol-robustness/prf-pro-rata-allocation.git"
                                 :git/sha "cf38de1ea4ef03654ee3de8bead56c32ef078b10"
                                 :deps/root "clj"}}}' -M -e '
  (require (quote clojure.test)
           (quote prf.extensions.api.protocol-interface-v1-test)
           (quote prf.extensions.api.protocol-v1-test)
           (quote prf.extensions.api.pro-rata-v1-test)
           (quote prf.extensions.force-authorisation.manifest-test)
           (quote prf.extensions.force-authorisation.scope-verification-test)
           (quote prf.extensions.held-custody.authoritative-gate-test)
           (quote prf.extensions.held-custody.authorisation-classification-test)
           (quote prf.extensions.held-custody.core-seam-test)
           (quote prf.extensions.held-custody.golden-vectors-test)
           (quote prf.extensions.held-custody.historical-read-conformance-test)
           (quote prf.extensions.held-custody.legacy-add-held-test)
           (quote prf.extensions.held-custody.manifest-test)
           (quote prf.extensions.held-custody.mutation-test)
           (quote prf.extensions.held-custody.semantic-admission-test)
           (quote prf.extensions.held-custody.aggregate-test))
  (let [result (clojure.test/run-tests
                (quote prf.extensions.api.protocol-interface-v1-test)
                (quote prf.extensions.api.protocol-v1-test)
                (quote prf.extensions.api.pro-rata-v1-test)
                (quote prf.extensions.force-authorisation.manifest-test)
                (quote prf.extensions.force-authorisation.scope-verification-test)
                (quote prf.extensions.held-custody.authoritative-gate-test)
                (quote prf.extensions.held-custody.authorisation-classification-test)
                (quote prf.extensions.held-custody.core-seam-test)
                (quote prf.extensions.held-custody.golden-vectors-test)
                (quote prf.extensions.held-custody.historical-read-conformance-test)
                (quote prf.extensions.held-custody.legacy-add-held-test)
                (quote prf.extensions.held-custody.manifest-test)
                (quote prf.extensions.held-custody.mutation-test)
                (quote prf.extensions.held-custody.semantic-admission-test)
                (quote prf.extensions.held-custody.aggregate-test))]
    (when (pos? (+ (:fail result) (:error result)))
      (System/exit 1)))'
