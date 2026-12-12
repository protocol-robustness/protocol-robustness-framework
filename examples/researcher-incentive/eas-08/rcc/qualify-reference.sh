#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd -- "$(dirname -- "$0")/../../../../" && pwd)"
cd "$ROOT"

REFERENCE="examples/researcher-incentive/eas-08/rcc/reference"
RUN_ROOT="/tmp/eas08-rcc-invariant-run-final"
ARCHIVE="evaluation/benchmarks/archived/eas-08-rcc-invariant-run-2026-12-11/benchmark-run.tar.gz"
ARCHIVE_SHA256="b53ab6cdd74453b2729608866256a894fc77be7f7a28769d61cd7a5b7a7cd271"
if [[ -n "${RCC_OUTPUT_ROOT:-}" ]]; then
  OUTPUT="$RCC_OUTPUT_ROOT"
  if [[ -e "$OUTPUT" ]]; then
    echo "Output root already exists: $OUTPUT (choose a fresh RCC_OUTPUT_ROOT)" >&2
    exit 2
  fi
  mkdir -p "$OUTPUT"
else
  OUTPUT="$(mktemp -d /tmp/rcc-eas08-qualification.XXXXXX)"
  trap 'rm -rf "$OUTPUT"' EXIT
fi
mkdir -p "$OUTPUT/logs"

printf '%s  %s\n' "$ARCHIVE_SHA256" "$ARCHIVE" | sha256sum --check --status

if [[ ! -f "$RUN_ROOT/completion.json" ]]; then
  mkdir -p "$RUN_ROOT"
  tar -xzf "$ARCHIVE" -C "$RUN_ROOT"
fi

bin/prf verify-benchmark --run-root "$RUN_ROOT" >/dev/null

# Exercise the same yield-v1 entry point for the FCFS and pro-rata cases, then
# independently verify both canonical scenario bundles and their accounting.
FCFS_RUN_ROOT="${RCC_FCFS_RUN_ROOT:-$OUTPUT/fcfs-withdrawal}"
FCFS_REPEAT_RUN_ROOT="${RCC_FCFS_REPEAT_RUN_ROOT:-$OUTPUT/fcfs-withdrawal-repeat}"
PRO_RATA_RUN_ROOT="${RCC_PRO_RATA_RUN_ROOT:-$OUTPUT/pro-rata-withdrawal}"
if [[ -n "${RCC_FCFS_RUN_ROOT:-}" ]]; then
  [[ -f "$FCFS_RUN_ROOT/completion.json" ]]
else
  bin/prf run-scenario examples/researcher-incentive/eas-08/rcc/scenarios/fcfs-withdrawal.edn \
    --run-root "$FCFS_RUN_ROOT" >/dev/null 2>&1
fi
bin/prf verify-scenario --run-root "$FCFS_RUN_ROOT" >/dev/null 2>&1
if [[ -n "${RCC_FCFS_REPEAT_RUN_ROOT:-}" ]]; then
  [[ -f "$FCFS_REPEAT_RUN_ROOT/completion.json" ]]
else
  bin/prf run-scenario examples/researcher-incentive/eas-08/rcc/scenarios/fcfs-withdrawal.edn \
    --run-root "$FCFS_REPEAT_RUN_ROOT" >/dev/null 2>&1
fi
bin/prf verify-scenario --run-root "$FCFS_REPEAT_RUN_ROOT" >/dev/null 2>&1
if [[ -n "${RCC_PRO_RATA_RUN_ROOT:-}" ]]; then
  [[ -f "$PRO_RATA_RUN_ROOT/completion.json" ]]
else
  bin/prf run-scenario examples/researcher-incentive/eas-08/rcc/scenarios/pro-rata-withdrawal.edn \
    --run-root "$PRO_RATA_RUN_ROOT" >/dev/null 2>&1
fi
bin/prf verify-scenario --run-root "$PRO_RATA_RUN_ROOT" >/dev/null 2>&1
FCFS_WORLD="$(find "$FCFS_RUN_ROOT/scenarios" -path '*/state/world-final.json' -print -quit)"
PRO_RATA_WORLD="$(find "$PRO_RATA_RUN_ROOT/scenarios" -path '*/state/world-final.json' -print -quit)"
[[ -f "$FCFS_WORLD" && -f "$PRO_RATA_WORLD" ]]
jq -e '.world["yield-positions"] as $positions
  | ($positions.alice.status == "withdrawn")
    and ($positions.bob.status == "withdrawn")
    and ($positions.alice.shortfall == null)
    and ($positions.bob.shortfall == null)
    and (($positions.alice.principal + $positions.bob.principal) == 2000)' \
  "$FCFS_WORLD" >/dev/null
jq -e '.world["yield-positions"] as $positions
  | (all(["alice", "bob"][]; $positions[.].status == "withdrawn"))
    and (all(["alice", "bob"][]; $positions[.].shortfall == null))
    and (["alice", "bob"] | map($positions[.].principal) | add == 2000)' \
  "$PRO_RATA_WORLD" >/dev/null

# Reproduce the protected allocation and its FCFS baseline across every claim
# ordering through the normal research-v1 scenario runner and package verifier.
ORDER_RUN_ROOT="${RCC_ORDER_RUN_ROOT:-$OUTPUT/protected-withdrawal-orders}"
if [[ -n "${RCC_ORDER_RUN_ROOT:-}" ]]; then
  [[ -f "$ORDER_RUN_ROOT/completion.json" ]]
else
  bin/prf run-scenario \
    examples/researcher-incentive/eas-08/rcc/scenarios/protected-withdrawal-orders.edn \
    --run-root "$ORDER_RUN_ROOT" >/dev/null 2>&1
fi
bin/prf verify-scenario --run-root "$ORDER_RUN_ROOT" >/dev/null 2>&1
ORDER_WORLD="$(find "$ORDER_RUN_ROOT/scenarios" -path '*/state/world-final.json' -print -quit)"
[[ -f "$ORDER_WORLD" ]]
jq -e '.world["order-comparison"] as $orders
  | ($orders | length == 6)
    and (([$orders[].order | tojson] | unique | length) == 6)
    and (all($orders[]; .protected.rows.alice.paid == 35
                         and .protected.rows.bob.paid == 21
                         and .protected.rows.carol.paid == 14
                         and .protected.liability == 70
                         and .protected["restricted-cash"] == 10
                         and .protected["unmet-request"] == 30))
    and (any($orders[]; .order == ["alice", "bob", "carol"]
                       and .baseline.rows.alice.paid == 50
                       and .baseline.rows.bob.paid == 20
                       and .baseline.rows.carol.paid == 0))
    and (.world["order-comparison-root"] | test("^sha256:[0-9a-f]{64}$"))' \
  "$ORDER_WORLD" >/dev/null

# Admit the verified comparison scenario and its evidence through ordinary
# research combination, completion, and independent verification entry points.
ORDER_PACKAGE_ROOT="sha256:$(jq -er '."bundle/root-hash"' \
  "$ORDER_RUN_ROOT/manifest/run-package-index.json")"
RCC_OUTPUT="$OUTPUT" RCC_ORDER_ROOT="$ORDER_RUN_ROOT" \
  RCC_ORDER_PACKAGE_ROOT="$ORDER_PACKAGE_ROOT" \
  clojure -Srepro -M:with-sew -e '
    (require (quote clojure.pprint) (quote clojure.java.io)
             (quote resolver-sim.benchmark.research-definition)
             (quote resolver-sim.benchmark.research-combination)
             (quote resolver-sim.protocols.registry))
    (let [out (System/getenv "RCC_OUTPUT")
          package-root (System/getenv "RCC_ORDER_PACKAGE_ROOT")
          definition (resolver-sim.benchmark.research-definition/freeze-research
                      {:artifact/schema "research-source.v1"
                       :research/id :study/rcc-05-withdrawal-orders
                       :research/title "RCC-05 protected withdrawal order comparison"
                       :research/question "Does protected allocation preserve funded entitlements across all claim orders?"
                       :research/vary {}
                       :research/measures
                       [{:measure/id :measure/order-permutation-count
                         :measure/kind :requirement-margin.v1
                         :measure/domain {:kind :integer :unit :permutation}
                         :measure/observation {:observation/id :withdrawal/order-permutation-count}
                         :measure/requirement {:requirement/kind :constant :value 6 :unit :permutation}
                         :measure/satisfying-direction :at-least}]
                       :research/subject/root
                       (resolver-sim.benchmark.research-combination/protocol-subject-root "research-v1")
                       :research/subject-revision/root
                       (resolver-sim.benchmark.research-combination/protocol-revision-root
                        (resolver-sim.protocols.registry/protocol-revision "research-v1"))
                       :research/scope/root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
                       :research/completion-requirements
                       [{:requirement/id :scenario/order-comparison
                         :requirement/type :scenario-evaluated
                         :scenario/id :scenario/rcc-protected-withdrawal-orders}
                        {:requirement/id :evidence/order-comparison-package
                         :requirement/type :evidence-verified
                         :source/root package-root}]})
          context {:research-definition definition
                   :trust-context
                   {:verifiers [{:id :prf/scenario-package-verifier
                                 :revision "scenario-verification.v1"}]
                    :adapters [{:id :prf/scenario-run-package
                                :revision "scenario-run-package.v1"
                                :implementation/root
                                resolver-sim.benchmark.research-combination/scenario-source-adapter-implementation-root}]
                    :registry-roots ["sha256:f6ecb13668f994d236ea9f2da0b41f386fda58524b5c42cb65c060b214da707b"]}
                   :sources [{:source/adapter :prf/scenario-run-package
                              :source/package-root package-root
                              :run-root (System/getenv "RCC_ORDER_ROOT")}]}
          write (fn [name value]
                  (with-open [writer (clojure.java.io/writer (str out "/" name))]
                    (clojure.pprint/pprint value writer)))]
      (write "orders-combine-input.edn" context))'
bin/prf research combine --input "$OUTPUT/orders-combine-input.edn" \
  --output "$OUTPUT/orders-combination.edn"
bin/prf research complete --input "$OUTPUT/orders-combine-input.edn" \
  --output "$OUTPUT/orders-completion.edn"
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '
    (require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io))
    (let [out (System/getenv "RCC_OUTPUT")
          input (clojure.edn/read-string (slurp (str out "/orders-combine-input.edn")))
          combination (clojure.edn/read-string (slurp (str out "/orders-combination.edn")))
          completion (clojure.edn/read-string (slurp (str out "/orders-completion.edn")))
          scenario-result (some #(some (fn [row]
                                         (when (= :scenario/rcc-protected-withdrawal-orders
                                                  (:scenario/id row)) row))
                                       (:scenario-results %))
                                (get-in combination [:projection :sources]))
          evidence-requirement (some #(when (= :evidence/order-comparison-package (:id %)) %)
                                     (:requirements completion))]
      (assert (= :complete (:status completion)))
      (assert (= :holds (:evaluation/outcome scenario-result)))
      (assert (= :satisfied (:requirement/status evidence-requirement)))
      (with-open [writer (clojure.java.io/writer (str out "/orders-verify-combination-input.edn"))]
        (clojure.pprint/pprint (assoc input :combination combination) writer))
      (with-open [writer (clojure.java.io/writer (str out "/orders-verify-completion-input.edn"))]
        (clojure.pprint/pprint (assoc input :combination combination :completion completion) writer)))'
bin/prf research verify --input "$OUTPUT/orders-verify-combination-input.edn" >/dev/null
bin/prf research verify --input "$OUTPUT/orders-verify-completion-input.edn" >/dev/null

# Feed the ordinarily verified scenario bundles through the same generic
# research-combine and research-complete entry points used by benchmark runs.
FCFS_PACKAGE_ROOT="sha256:$(jq -er '."bundle/root-hash"' "$FCFS_RUN_ROOT/manifest/run-package-index.json")"
FCFS_REPEAT_PACKAGE_ROOT="sha256:$(jq -er '."bundle/root-hash"' "$FCFS_REPEAT_RUN_ROOT/manifest/run-package-index.json")"
PRO_RATA_PACKAGE_ROOT="sha256:$(jq -er '."bundle/root-hash"' "$PRO_RATA_RUN_ROOT/manifest/run-package-index.json")"
RCC_OUTPUT="$OUTPUT" RCC_REFERENCE="$REFERENCE" \
  RCC_FCFS_PACKAGE_ROOT="$FCFS_PACKAGE_ROOT" \
  RCC_FCFS_REPEAT_PACKAGE_ROOT="$FCFS_REPEAT_PACKAGE_ROOT" \
  RCC_PRO_RATA_PACKAGE_ROOT="$PRO_RATA_PACKAGE_ROOT" \
  RCC_FCFS_RUN_ROOT="$FCFS_RUN_ROOT" RCC_FCFS_REPEAT_RUN_ROOT="$FCFS_REPEAT_RUN_ROOT" \
  RCC_PRO_RATA_RUN_ROOT="$PRO_RATA_RUN_ROOT" \
  clojure -Srepro -M:with-sew -e '
    (require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io)
             (quote resolver-sim.benchmark.research-definition)
             (quote resolver-sim.benchmark.research-combination)
             (quote resolver-sim.protocols.registry))
    (let [root (System/getenv "RCC_OUTPUT")
          reference (clojure.edn/read-string
                     (slurp (str (System/getenv "RCC_REFERENCE")
                                 "/combine-complete-input.edn")))
          trust (:trust-context reference)
          verifier {:id resolver-sim.benchmark.research-combination/scenario-source-verifier-id
                    :revision resolver-sim.benchmark.research-combination/scenario-source-verifier-revision}
          adapter {:id resolver-sim.benchmark.research-combination/scenario-source-adapter-id
                   :revision resolver-sim.benchmark.research-combination/scenario-source-adapter-revision
                   :implementation/root resolver-sim.benchmark.research-combination/scenario-source-adapter-implementation-root}
          trust (-> trust
                    (update :verifiers conj verifier)
                    (update :verifiers #(vec (sort-by (juxt (comp str :id) :revision) %)))
                    (update :adapters conj adapter)
                    (update :adapters #(vec (sort-by (juxt (comp str :id) :revision :implementation/root) %))))
          source {:artifact/schema resolver-sim.benchmark.research-definition/source-schema
                  :research/id :study/eas08-withdrawal-scenario-runs
                  :research/title "EAS-08 withdrawal scenario run comparison inputs"
                  :research/question "What do the verified withdrawal scenario bundles record under their committed inputs?"
                  :research/vary {}
                  :research/measures
                  [{:measure/id :measure/scenario-run-count
                    :measure/kind :requirement-margin.v1
                    :measure/domain {:kind :integer :unit :scenario-run}
                    :measure/observation {:observation/id :withdrawal/verified-scenario-run-count}
                    :measure/requirement {:requirement/kind :constant :value 3 :unit :scenario-run}
                    :measure/satisfying-direction :at-least}]
                  :research/subject/root (resolver-sim.benchmark.research-combination/protocol-subject-root "yield-v1")
                  :research/subject-revision/root
                  (resolver-sim.benchmark.research-combination/protocol-revision-root
                   (resolver-sim.protocols.registry/protocol-revision "yield-v1"))
                  :research/scope/root (resolver-sim.benchmark.research-combination/benchmark-scope-root :scope/eas08-withdrawal)}
          requirements [{:requirement/id :scenario/fcfs-withdrawal
                         :requirement/type :scenario-evaluated
                         :scenario/id :scenario/rcc-fcfs-withdrawal}
                        {:requirement/id :scenario/pro-rata-withdrawal
                         :requirement/type :scenario-evaluated
                         :scenario/id :scenario/rcc-pro-rata-withdrawal}]
          frozen (resolver-sim.benchmark.research-definition/freeze-research
                  (assoc source :research/completion-requirements requirements))
          sources [{:source/adapter resolver-sim.benchmark.research-combination/scenario-source-adapter-id
                    :source/package-root (System/getenv "RCC_FCFS_PACKAGE_ROOT")
                    :run-root (System/getenv "RCC_FCFS_RUN_ROOT")}
                   {:source/adapter resolver-sim.benchmark.research-combination/scenario-source-adapter-id
                    :source/package-root (System/getenv "RCC_FCFS_REPEAT_PACKAGE_ROOT")
                    :run-root (System/getenv "RCC_FCFS_REPEAT_RUN_ROOT")}
                   {:source/adapter resolver-sim.benchmark.research-combination/scenario-source-adapter-id
                    :source/package-root (System/getenv "RCC_PRO_RATA_PACKAGE_ROOT")
                    :run-root (System/getenv "RCC_PRO_RATA_RUN_ROOT")}]
          input {:research-definition frozen :trust-context trust :sources sources}]
      (with-open [writer (clojure.java.io/writer (str root "/scenario-run-combine-input.edn"))]
        (clojure.pprint/pprint input writer)))'
bin/prf research combine --input "$OUTPUT/scenario-run-combine-input.edn" \
  --output "$OUTPUT/scenario-run-combination.edn"
bin/prf research complete --input "$OUTPUT/scenario-run-combine-input.edn" \
  --output "$OUTPUT/scenario-run-completion.edn"
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io)) (let [root (System/getenv "RCC_OUTPUT") input (clojure.edn/read-string (slurp (str root "/scenario-run-combine-input.edn"))) combination (clojure.edn/read-string (slurp (str root "/scenario-run-combination.edn"))) completion (clojure.edn/read-string (slurp (str root "/scenario-run-completion.edn"))) rows (get-in combination [:projection :sources]) results (mapcat :scenario-results rows) fcfs (filter #(= :scenario/rcc-fcfs-withdrawal (:scenario/id %)) results) [first-fcfs second-fcfs] fcfs] (assert (= :complete (:status completion))) (assert (= 3 (count rows))) (assert (every? #(= :verified (:source/verification %)) rows)) (assert (= #{:scenario/rcc-fcfs-withdrawal :scenario/rcc-pro-rata-withdrawal} (set (map :scenario/id results)))) (assert (= 2 (count fcfs))) (assert (= (select-keys first-fcfs [:conditions/root :claim/root :method/root :result-binding/root :evaluation/outcome]) (select-keys second-fcfs [:conditions/root :claim/root :method/root :result-binding/root :evaluation/outcome]))) (assert (= 3 (count (distinct (map :source/root rows))))) (assert (empty? (:conflicts combination))) (with-open [writer (clojure.java.io/writer (str root "/verify-scenario-run-combination-input.edn"))] (clojure.pprint/pprint (assoc input :combination combination) writer)) (with-open [writer (clojure.java.io/writer (str root "/verify-scenario-run-completion-input.edn"))] (clojure.pprint/pprint (assoc input :combination combination :completion completion) writer)))'
bin/prf research verify --input "$OUTPUT/verify-scenario-run-combination-input.edn" >/dev/null
bin/prf research verify --input "$OUTPUT/verify-scenario-run-completion-input.edn" >/dev/null

# A correctly re-rooted definition for another protocol revision must still be
# rejected against these verified run packages through the public combine CLI.
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '
    (require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io)
             (quote resolver-sim.benchmark.research-definition)
             (quote resolver-sim.benchmark.research-combination))
    (let [root (System/getenv "RCC_OUTPUT")
          input (clojure.edn/read-string
                 (slurp (str root "/scenario-run-combine-input.edn")))
          frozen (:research-definition input)
          body (assoc (:research-definition frozen)
                      :research/subject-revision/root
                      (resolver-sim.benchmark.research-combination/protocol-revision-root
                       "yield-v0"))
          frozen (assoc frozen
                        :research-definition body
                        :research-definition/root
                        (resolver-sim.benchmark.research-definition/definition-root body))]
      (with-open [writer (clojure.java.io/writer
                          (str root "/scenario-run-incompatible-revision-input.edn"))]
        (clojure.pprint/pprint (assoc input :research-definition frozen) writer)))'
if bin/prf research combine \
  --input "$OUTPUT/scenario-run-incompatible-revision-input.edn" \
  --output "$OUTPUT/scenario-run-incompatible-revision-combination.edn"; then
  echo "incompatible protocol revision was accepted" >&2
  exit 1
fi

# A valid package for the same protocol revision cannot be reassigned to a
# different frozen research scope.
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '
    (require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io)
             (quote resolver-sim.benchmark.research-definition))
    (let [root (System/getenv "RCC_OUTPUT")
          input (clojure.edn/read-string
                 (slurp (str root "/scenario-run-combine-input.edn")))
          frozen (:research-definition input)
          body (assoc (:research-definition frozen)
                      :research/scope/root
                      "sha256:ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff")
          frozen (assoc frozen
                        :research-definition body
                        :research-definition/root
                        (resolver-sim.benchmark.research-definition/definition-root body))]
      (with-open [writer (clojure.java.io/writer
                          (str root "/scenario-run-incompatible-scope-input.edn"))]
        (clojure.pprint/pprint (assoc input :research-definition frozen) writer)))'
if bin/prf research combine \
  --input "$OUTPUT/scenario-run-incompatible-scope-input.edn" \
  --output "$OUTPUT/scenario-run-incompatible-scope-combination.edn"; then
  echo "scenario package with a different scope was accepted" >&2
  exit 1
fi

bin/prf research combine --input "$REFERENCE/combine-partial-input.edn" \
  --output "$OUTPUT/combination-partial.edn"
bin/prf research complete --input "$REFERENCE/complete-partial-input.edn" \
  --output "$OUTPUT/completion-partial.edn"
bin/prf research combine --input "$REFERENCE/combine-complete-input.edn" \
  --output "$OUTPUT/combination-complete.edn"
bin/prf research complete --input "$REFERENCE/combine-complete-input.edn" \
  --output "$OUTPUT/completion-complete.edn"

RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn)) (let [p (clojure.edn/read-string (slurp (str (System/getenv "RCC_OUTPUT") "/completion-partial.edn"))) c (clojure.edn/read-string (slurp (str (System/getenv "RCC_OUTPUT") "/completion-complete.edn"))) expected (clojure.edn/read-string (slurp "examples/researcher-incentive/eas-08/rcc/reference/completion-complete.edn"))] (assert (= :incomplete (:status p))) (assert (seq (:outstanding p))) (assert (= :complete (:status c))) (assert (= :violations-found (:subject-assessment c))) (assert (= (:research-completion/root expected) (:research-completion/root c))))'

# Evaluate an explicit invariant-holds requirement over the persisted passing
# final-state results, through the same package and completion commands.
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io) (quote resolver-sim.benchmark.research-definition)) (let [root (System/getenv "RCC_OUTPUT") input (clojure.edn/read-string (slurp "examples/researcher-incentive/eas-08/rcc/reference/combine-complete-input.edn")) frozen (:research-definition input) body (:research-definition frozen) requirement {:requirement/id :invariant/final-state-holds :requirement/type :invariant-holds :invariant/id :invariant/research-withdrawal-final-state} requirements (->> (conj (:research/completion-requirements body) requirement) (sort-by (comp str :requirement/id)) vec) body (assoc body :research/completion-requirements requirements) frozen (assoc frozen :research-definition body :research-definition/root (resolver-sim.benchmark.research-definition/definition-root body)) input (assoc input :research-definition frozen)] (with-open [writer (clojure.java.io/writer (str root "/invariant-holds-input.edn"))] (clojure.pprint/pprint input writer)))'
bin/prf research combine --input "$OUTPUT/invariant-holds-input.edn" \
  --output "$OUTPUT/invariant-holds-combination.edn"
bin/prf research complete --input "$OUTPUT/invariant-holds-input.edn" \
  --output "$OUTPUT/invariant-holds-completion.edn"
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io)) (let [root (System/getenv "RCC_OUTPUT") input (clojure.edn/read-string (slurp (str root "/invariant-holds-input.edn"))) combination (clojure.edn/read-string (slurp (str root "/invariant-holds-combination.edn"))) completion (clojure.edn/read-string (slurp (str root "/invariant-holds-completion.edn"))) requirement (some #(when (= :invariant/final-state-holds (:id %)) %) (:requirements completion))] (assert (= :complete (:status completion))) (assert (= :satisfied (:requirement/status requirement))) (with-open [writer (clojure.java.io/writer (str root "/verify-invariant-holds-combination.edn"))] (clojure.pprint/pprint (assoc input :combination combination) writer)) (with-open [writer (clojure.java.io/writer (str root "/verify-invariant-holds-completion.edn"))] (clojure.pprint/pprint (assoc input :combination combination :completion completion) writer)))'
bin/prf research verify --input "$OUTPUT/verify-invariant-holds-combination.edn" >/dev/null
bin/prf research verify --input "$OUTPUT/verify-invariant-holds-completion.edn" >/dev/null

bin/prf research verify --input "$REFERENCE/verify-combination-input.edn" >/dev/null
bin/prf research verify --input "$REFERENCE/verify-completion-input.edn" >/dev/null

# A self-consistent root does not make an edited projection authoritative.
# Remove verified counterexamples, recompute the forged artifact root, then
# require the public verifier to rederive and reject the omission.
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io) (quote resolver-sim.benchmark.research-combination)) (let [reference "examples/researcher-incentive/eas-08/rcc/reference/verify-combination-input.edn" output (str (System/getenv "RCC_OUTPUT") "/verify-omitted-counterexamples-input.edn") input (clojure.edn/read-string (slurp reference)) combination (:combination input) sources (get-in combination [:projection :sources]) violated? (fn [row] (= :violated (:evaluation/outcome row))) forged (update-in combination [:projection :sources] (fn [rows] (mapv (fn [source] (let [without-scenarios (update source :scenario-results #(filterv (complement violated?) %))] (update without-scenarios :invariant-results #(filterv (complement violated?) %)))) rows))) forged (assoc forged :research-combination/root (resolver-sim.benchmark.research-combination/combination-root forged))] (assert (some (fn [source] (some violated? (concat (:scenario-results source) (:invariant-results source)))) sources)) (with-open [writer (clojure.java.io/writer output)] (clojure.pprint/pprint (assoc input :combination forged) writer)))'
if bin/prf research verify --input "$OUTPUT/verify-omitted-counterexamples-input.edn" >/dev/null; then
  echo "re-rooted combination with omitted counterexamples was accepted" >&2
  exit 1
fi

 # Compare the retained one-execution and full bodies. The input and expected
 # report are checked in so another reviewer can reproduce the exact report.
bin/prf research diff --input "$REFERENCE/progress-comparison-input.edn" \
  --output "$OUTPUT/progress-comparison.edn"
RCC_OUTPUT="$OUTPUT" RCC_REFERENCE="$REFERENCE" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn)) (let [r (System/getenv "RCC_OUTPUT") reference (System/getenv "RCC_REFERENCE") comparison (clojure.edn/read-string (slurp (str r "/progress-comparison.edn"))) expected (clojure.edn/read-string (slurp (str reference "/progress-comparison.edn")))] (assert (= expected comparison)) (assert (:comparison/verified? comparison)) (assert (= :research-combination-progress.v1 (:comparison/policy comparison))) (assert (= 11 (count (:sources/added comparison)))) (assert (= 3 (count (:violations/new comparison)))) (assert (seq (:coverage/changed comparison))) (assert (empty? (:outstanding/added comparison))) (assert (seq (:outstanding/resolved comparison))))'

RCC_OUTPUT="$OUTPUT" RCC_REFERENCE="$REFERENCE" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io)) (let [root (System/getenv "RCC_OUTPUT") input (clojure.edn/read-string (slurp (str (System/getenv "RCC_REFERENCE") "/progress-comparison-input.edn"))) comparison (clojure.edn/read-string (slurp (str (System/getenv "RCC_REFERENCE") "/progress-comparison.edn")))] (with-open [w (clojure.java.io/writer (str root "/verify-progress-comparison-input.edn"))] (clojure.pprint/pprint (assoc input :research-differential comparison) w)))'
bin/prf research verify --input "$OUTPUT/verify-progress-comparison-input.edn" >/dev/null

# Admit the rooted differential through the ordinary combine/verify paths.
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io) (quote resolver-sim.benchmark.research-combination)) (let [root (System/getenv "RCC_OUTPUT") combine (clojure.edn/read-string (slurp "examples/researcher-incentive/eas-08/rcc/reference/combine-complete-input.edn")) differential-input (clojure.edn/read-string (slurp "examples/researcher-incentive/eas-08/rcc/reference/progress-comparison-input.edn")) differential (clojure.edn/read-string (slurp (str root "/progress-comparison.edn"))) trust (:trust-context combine) trust (-> trust (update :verifiers conj {:id resolver-sim.benchmark.research-combination/differential-source-verifier-id :revision resolver-sim.benchmark.research-combination/differential-source-verifier-revision}) (update :adapters conj {:id resolver-sim.benchmark.research-combination/differential-source-adapter-id :revision resolver-sim.benchmark.research-combination/differential-source-adapter-revision :implementation/root resolver-sim.benchmark.research-combination/differential-source-adapter-implementation-root})) comparison {:comparison/id :comparison/eas-08-progress :comparison/root (:research-differential/root differential) :left (:left differential-input) :right (:right differential-input) :research-differential differential} input (-> combine (assoc :trust-context trust) (assoc :comparison-inputs [comparison]))] (with-open [writer (clojure.java.io/writer (str root "/combine-differential-input.edn"))] (clojure.pprint/pprint input writer)))'
bin/prf research combine --input "$OUTPUT/combine-differential-input.edn" \
  --output "$OUTPUT/combination-with-differential.edn"
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io)) (let [root (System/getenv "RCC_OUTPUT") input (clojure.edn/read-string (slurp (str root "/combine-differential-input.edn"))) combination (clojure.edn/read-string (slurp (str root "/combination-with-differential.edn"))) verify-input (assoc input :combination combination) row (some #(when (= "research-differential.v1" (:source/schema %)) %) (get-in combination [:projection :sources]))] (assert (= :verified (:source/verification row))) (assert (= [(:comparison/root (first (:comparison-inputs input)))] (:comparison-roots row))) (with-open [writer (clojure.java.io/writer (str root "/verify-combination-with-differential-input.edn"))] (clojure.pprint/pprint verify-input writer)))'
bin/prf research verify --input "$OUTPUT/verify-combination-with-differential-input.edn" >/dev/null

# Recompute both progress sides under a definition that requires the rooted
# differential, then prove the normal completion command credits its root.
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io) (quote resolver-sim.benchmark.research-definition)) (let [root (System/getenv "RCC_OUTPUT") progress (clojure.edn/read-string (slurp "examples/researcher-incentive/eas-08/rcc/reference/progress-comparison-input.edn")) requirement {:requirement/id :comparison/progress :requirement/type :comparison-verified :comparison/id :comparison/eas-08-progress} freeze (fn [side] (let [frozen (:research-definition side) body (:research-definition frozen) requirements (->> (conj (:research/completion-requirements body) requirement) (sort-by (comp str :requirement/id)) vec) body (assoc body :research/completion-requirements requirements)] (-> side (assoc :research-definition (assoc frozen :research-definition body :research-definition/root (resolver-sim.benchmark.research-definition/definition-root body))) (dissoc :research-combination :research-completion))))] (doseq [[name side] [["progress-left-input.edn" (:left progress)] ["progress-right-input.edn" (:right progress)]]] (with-open [writer (clojure.java.io/writer (str root "/" name))] (clojure.pprint/pprint (freeze side) writer))))'
bin/prf research combine --input "$OUTPUT/progress-left-input.edn" \
  --output "$OUTPUT/progress-left-combination.edn"
bin/prf research complete --input "$OUTPUT/progress-left-input.edn" \
  --output "$OUTPUT/progress-left-completion.edn"
bin/prf research combine --input "$OUTPUT/progress-right-input.edn" \
  --output "$OUTPUT/progress-right-combination.edn"
bin/prf research complete --input "$OUTPUT/progress-right-input.edn" \
  --output "$OUTPUT/progress-right-completion.edn"
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io)) (let [root (System/getenv "RCC_OUTPUT") read (fn [name] (clojure.edn/read-string (slurp (str root "/" name)))) side (fn [input-name combination-name completion-name] (assoc (read input-name) :research-combination (read combination-name) :research-completion (read completion-name))) input {:left (side "progress-left-input.edn" "progress-left-combination.edn" "progress-left-completion.edn") :right (side "progress-right-input.edn" "progress-right-combination.edn" "progress-right-completion.edn")}] (with-open [writer (clojure.java.io/writer (str root "/progress-comparison-with-requirement-input.edn"))] (clojure.pprint/pprint input writer)))'
bin/prf research diff \
  --input "$OUTPUT/progress-comparison-with-requirement-input.edn" \
  --output "$OUTPUT/progress-comparison-with-requirement.edn"
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io) (quote resolver-sim.benchmark.research-combination)) (let [root (System/getenv "RCC_OUTPUT") right (clojure.edn/read-string (slurp (str root "/progress-right-input.edn"))) diff-input (clojure.edn/read-string (slurp (str root "/progress-comparison-with-requirement-input.edn"))) differential (clojure.edn/read-string (slurp (str root "/progress-comparison-with-requirement.edn"))) trust (:trust-context right) trust (-> trust (update :verifiers conj {:id resolver-sim.benchmark.research-combination/differential-source-verifier-id :revision resolver-sim.benchmark.research-combination/differential-source-verifier-revision}) (update :adapters conj {:id resolver-sim.benchmark.research-combination/differential-source-adapter-id :revision resolver-sim.benchmark.research-combination/differential-source-adapter-revision :implementation/root resolver-sim.benchmark.research-combination/differential-source-adapter-implementation-root})) comparison {:comparison/id :comparison/eas-08-progress :comparison/root (:research-differential/root differential) :left (:left diff-input) :right (:right diff-input) :research-differential differential} input (-> right (assoc :trust-context trust) (assoc :comparison-inputs [comparison]))] (with-open [writer (clojure.java.io/writer (str root "/progress-comparison-complete-input.edn"))] (clojure.pprint/pprint input writer)))'
bin/prf research combine --input "$OUTPUT/progress-comparison-complete-input.edn" \
  --output "$OUTPUT/progress-comparison-combination.edn"
bin/prf research complete --input "$OUTPUT/progress-comparison-complete-input.edn" \
  --output "$OUTPUT/progress-comparison-completion.edn"
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io)) (let [root (System/getenv "RCC_OUTPUT") input (clojure.edn/read-string (slurp (str root "/progress-comparison-complete-input.edn"))) combination (clojure.edn/read-string (slurp (str root "/progress-comparison-combination.edn"))) completion (clojure.edn/read-string (slurp (str root "/progress-comparison-completion.edn"))) requirement (some #(when (= :comparison/progress (:id %)) %) (:requirements completion))] (assert (= :complete (:status completion))) (assert (= :satisfied (:requirement/status requirement))) (assert (= [(:comparison/root (first (:comparison-inputs input)))] (:evidence-roots requirement))) (with-open [writer (clojure.java.io/writer (str root "/verify-progress-comparison-combination.edn"))] (clojure.pprint/pprint (assoc input :combination combination) writer)) (with-open [writer (clojure.java.io/writer (str root "/verify-progress-comparison-completion.edn"))] (clojure.pprint/pprint (assoc input :combination combination :completion completion) writer)))'
bin/prf research verify --input "$OUTPUT/verify-progress-comparison-combination.edn" >/dev/null
bin/prf research verify --input "$OUTPUT/verify-progress-comparison-completion.edn" >/dev/null

RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io)) (let [input (clojure.edn/read-string (slurp "examples/researcher-incentive/eas-08/rcc/reference/combine-complete-input.edn")) source (first (:sources input)) duplicate (-> input (update :sources conj (assoc source :caller/verified? true)))] (with-open [w (clojure.java.io/writer (str (System/getenv "RCC_OUTPUT") "/duplicate-input.edn"))] (clojure.pprint/pprint duplicate w)) (let [bad (assoc-in input [:sources 0 :source/package-root] "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")] (with-open [w (clojure.java.io/writer (str (System/getenv "RCC_OUTPUT") "/bad-root-input.edn"))] (clojure.pprint/pprint bad w))))'

bin/prf research combine --input "$OUTPUT/duplicate-input.edn" \
  --output "$OUTPUT/combination-duplicate.edn"
if bin/prf research combine --input "$OUTPUT/bad-root-input.edn" \
  --output "$OUTPUT/combination-bad-root.edn"; then
  echo "tampered package root was accepted" >&2
  exit 1
fi

RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn)) (let [full (clojure.edn/read-string (slurp (str (System/getenv "RCC_OUTPUT") "/combination-complete.edn"))) duplicate (clojure.edn/read-string (slurp (str (System/getenv "RCC_OUTPUT") "/combination-duplicate.edn")))] (assert (= (:research-combination/root full) (:research-combination/root duplicate))) (assert (= 12 (count (get-in duplicate [:projection :sources])))))'

# Build a nested partial combination under trust pins for the existing
# combination verifier, then overlap it with the full benchmark package.
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io) (quote resolver-sim.benchmark.research-combination)) (let [root (System/getenv "RCC_OUTPUT") read (fn [path] (clojure.edn/read-string (slurp path))) base (read "examples/researcher-incentive/eas-08/rcc/reference/combine-partial-input.edn") context (:trust-context base) verifiers (->> (conj (:verifiers context) {:id :prf/research-combination-verifier :revision "research-combination.v1"}) (sort-by (juxt (comp str :id) :revision)) vec) adapters (->> (conj (:adapters context) {:id :prf/research-combination :revision "research-combination-source.v1" :implementation/root resolver-sim.benchmark.research-combination/combination-source-adapter-implementation-root}) (sort-by (juxt (comp str :id) :revision :implementation/root)) vec) extended (assoc context :verifiers verifiers :adapters adapters) child-input (assoc base :trust-context extended)] (with-open [w (clojure.java.io/writer (str root "/nested-child-input.edn"))] (clojure.pprint/pprint child-input w)))'
bin/prf research combine --input "$OUTPUT/nested-child-input.edn" \
  --output "$OUTPUT/nested-child-combination.edn"
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io)) (let [root (System/getenv "RCC_OUTPUT") read (fn [path] (clojure.edn/read-string (slurp path))) partial (read "examples/researcher-incentive/eas-08/rcc/reference/combine-partial-input.edn") child-input (read (str root "/nested-child-input.edn")) child (read (str root "/nested-child-combination.edn")) full (assoc (read "examples/researcher-incentive/eas-08/rcc/reference/combine-complete-input.edn") :trust-context (:trust-context child-input)) leaf-inputs (:sources child-input) nested {:source/adapter :prf/research-combination :source/package-root (:research-combination/root child) :research-combination child :source/inputs leaf-inputs} full-source (first (:sources full)) forward (assoc full :sources [nested full-source]) reversed (assoc full :sources [full-source nested])] (doseq [[filename value] [["nested-overlap-input.edn" forward] ["nested-overlap-reversed-input.edn" reversed]]] (with-open [w (clojure.java.io/writer (str root "/" filename))] (clojure.pprint/pprint value w))))'
bin/prf research combine --input "$OUTPUT/nested-overlap-input.edn" \
  --output "$OUTPUT/nested-overlap-combination.edn"
bin/prf research combine --input "$OUTPUT/nested-overlap-reversed-input.edn" \
  --output "$OUTPUT/nested-overlap-reversed-combination.edn"
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint) (quote clojure.java.io)) (let [root (System/getenv "RCC_OUTPUT") read (fn [path] (clojure.edn/read-string (slurp (str root "/" path)))) combo (read "nested-overlap-combination.edn") reversed (read "nested-overlap-reversed-combination.edn") input (read "nested-overlap-input.edn")] (assert (= combo reversed)) (assert (= 12 (count (:source-roots combo)))) (assert (= 12 (count (distinct (:source-roots combo))))) (with-open [w (clojure.java.io/writer (str root "/verify-nested-overlap-input.edn"))] (clojure.pprint/pprint (assoc input :combination combo) w)))'
bin/prf research verify --input "$OUTPUT/verify-nested-overlap-input.edn" >/dev/null

# Re-root a disposable package copy, alter one persisted execution result, and
# exercise the ordinary combine/complete/verify commands against the rejected
# source. The invalid row must remain explicit and earn no requirement credit.
TAMPER_ROOT="$OUTPUT/tampered-run"
cp -a "$RUN_ROOT" "$TAMPER_ROOT"
sed -i "s|$RUN_ROOT|$TAMPER_ROOT|g" "$TAMPER_ROOT/benchmark/index.edn"
TAMPER_SUMMARY="$(find "$TAMPER_ROOT/benchmark/executions" -name execution-summary.edn -print | sort | head -n 1)"
sed -i '0,/:outcome :pass/s//:outcome :fail/' "$TAMPER_SUMMARY"
sed "s|$RUN_ROOT|$TAMPER_ROOT|g" \
  "$REFERENCE/combine-complete-input.edn" > "$OUTPUT/tampered-input.edn"

bin/prf research combine --input "$OUTPUT/tampered-input.edn" \
  --output "$OUTPUT/combination-invalid.edn"
bin/prf research complete --input "$OUTPUT/tampered-input.edn" \
  --output "$OUTPUT/completion-invalid.edn"
RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn)) (let [root (System/getenv "RCC_OUTPUT") combo (clojure.edn/read-string (slurp (str root "/combination-invalid.edn"))) completion (clojure.edn/read-string (slurp (str root "/completion-invalid.edn"))) rows (get-in combo [:projection :sources]) evidence-status (:requirement/status (some #(when (= :evidence/first-execution (:id %)) %) (:requirements completion)))] (assert (= 12 (count rows))) (assert (every? #{:invalid} (map :source/verification rows))) (assert (= :incomplete (:status completion))) (assert (= :invalid evidence-status)))'

RCC_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '(require (quote clojure.edn) (quote clojure.pprint)) (let [root (System/getenv "RCC_OUTPUT") input (clojure.edn/read-string (slurp (str root "/tampered-input.edn"))) combo (clojure.edn/read-string (slurp (str root "/combination-invalid.edn"))) completion (clojure.edn/read-string (slurp (str root "/completion-invalid.edn")))] (doseq [[file artifact key] [["verify-invalid-combination-input.edn" combo :combination] ["verify-invalid-completion-input.edn" completion :completion]]] (with-open [w (clojure.java.io/writer (str root "/" file))] (clojure.pprint/pprint (assoc input key artifact) w))))'
bin/prf research verify --input "$OUTPUT/verify-invalid-combination-input.edn" >/dev/null
bin/prf research verify --input "$OUTPUT/verify-invalid-completion-input.edn" >/dev/null

echo "EAS-08 RCC normal-entrypoint qualification passed. Retained outputs: $OUTPUT"
