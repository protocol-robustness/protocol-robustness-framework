#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd -- "$(dirname -- "$0")/../../../../" && pwd)"
cd "$ROOT"

OUTPUT="${RCC05_OUTPUT_ROOT:-/tmp/eas08-rcc05-reference-run}"
if [[ -e "$OUTPUT" ]]; then
  echo "Output root already exists: $OUTPUT (choose a fresh RCC05_OUTPUT_ROOT)" >&2
  exit 2
fi
mkdir -p "$OUTPUT/logs"

BENCHMARK_RUN="${RCC05_BENCHMARK_RUN_ROOT:-$OUTPUT/benchmark}"
RECOVERY_RUN="${RCC05_RECOVERY_RUN_ROOT:-$OUTPUT/recovery}"
if [[ -n "${RCC05_BENCHMARK_RUN_ROOT:-}" ]]; then
  [[ -f "$BENCHMARK_RUN/completion.json" ]]
else
  bin/prf run-benchmark prf-core/researcher-withdrawal-challenge-v1 \
    --run-root "$BENCHMARK_RUN" >"$OUTPUT/logs/benchmark.log" 2>&1 || {
      tail -n 80 "$OUTPUT/logs/benchmark.log" >&2
      exit 1
    }
fi
bin/prf verify-benchmark --run-root "$BENCHMARK_RUN" \
  >"$OUTPUT/logs/verify-benchmark.log" 2>&1

# Run recovery through the ordinary scenario command and verify its persisted
# package independently. Replaying the same recovery ID must not credit cash
# or entitlements twice.
if [[ -n "${RCC05_RECOVERY_RUN_ROOT:-}" ]]; then
  [[ -f "$RECOVERY_RUN/completion.json" ]]
else
  bin/prf run-scenario \
    examples/researcher-incentive/eas-08/rcc/scenarios/partial-withdrawal-recovery.edn \
    --run-root "$RECOVERY_RUN" >"$OUTPUT/logs/recovery.log" 2>&1 || {
      tail -n 80 "$OUTPUT/logs/recovery.log" >&2
      exit 1
    }
fi
bin/prf verify-scenario --run-root "$RECOVERY_RUN" \
  >"$OUTPUT/logs/verify-recovery.log" 2>&1
RECOVERY_WORLD="$(find "$RECOVERY_RUN/scenarios" -path '*/state/world-final.json' -print -quit)"
[[ -f "$RECOVERY_WORLD" ]]
jq -e '.world["recovery-state"]["recovery-paid"] == 10
  and .world["recovery-state"]["recovery-unapplied"] == 0
  and .world["recovery-state"]["recovery-replayed?"] == true
  and .world["recovery-state"].credited == {"alice":5,"bob":3,"carol":2}
  and .world.settlement.cash == 80
  and .world.settlement.restricted == 10
  and .world["recovery-accounting"]["valid?"] == true' \
  "$RECOVERY_WORLD" >/dev/null

BENCHMARK_ROOT="sha256:$(jq -er '.bundle_root_hash' "$BENCHMARK_RUN/completion.json")"
RECOVERY_ROOT="sha256:$(jq -er '."bundle/root-hash"' \
  "$RECOVERY_RUN/manifest/run-package-index.json")"

# Freeze an eight-item question. The first seven are established by the
# verified EAS-08 benchmark package. The eighth names the independently
# verified recovery package and is absent from the 7/8 input.
RCC05_OUTPUT="$OUTPUT" RCC05_BENCHMARK_RUN="$BENCHMARK_RUN" \
  RCC05_RECOVERY_RUN="$RECOVERY_RUN" RCC05_BENCHMARK_ROOT="$BENCHMARK_ROOT" \
  RCC05_RECOVERY_ROOT="$RECOVERY_ROOT" \
  clojure -Srepro -M:with-sew -e '
    (require (quote clojure.java.io) (quote clojure.pprint)
             (quote resolver-sim.benchmark.research-definition)
             (quote resolver-sim.benchmark.research-combination))
    (let [out (System/getenv "RCC05_OUTPUT")
          benchmark-run (System/getenv "RCC05_BENCHMARK_RUN")
          recovery-run (System/getenv "RCC05_RECOVERY_RUN")
          benchmark-root (System/getenv "RCC05_BENCHMARK_ROOT")
          recovery-root (System/getenv "RCC05_RECOVERY_ROOT")
          registry-root "sha256:f6ecb13668f994d236ea9f2da0b41f386fda58524b5c42cb65c060b214da707b"
          verifiers (->> [{:id resolver-sim.benchmark.research-combination/source-verifier-id
                           :revision resolver-sim.benchmark.research-combination/source-verifier-revision}
                          {:id resolver-sim.benchmark.research-combination/scenario-source-verifier-id
                           :revision resolver-sim.benchmark.research-combination/scenario-source-verifier-revision}]
                         (sort-by (juxt (comp str :id) :revision)) vec)
          adapters (->> [{:id resolver-sim.benchmark.research-combination/source-adapter-id
                          :revision resolver-sim.benchmark.research-combination/source-adapter-revision
                          :implementation/root resolver-sim.benchmark.research-combination/benchmark-adapter-implementation-root}
                         {:id resolver-sim.benchmark.research-combination/scenario-source-adapter-id
                          :revision resolver-sim.benchmark.research-combination/scenario-source-adapter-revision
                          :implementation/root resolver-sim.benchmark.research-combination/scenario-source-adapter-implementation-root}]
                        (sort-by (juxt (comp str :id) :revision :implementation/root)) vec)
          requirements
          [{:requirement/id :scenario/complete-withdrawal-and-challenge
            :requirement/type :scenario-evaluated
            :scenario/id :scenario/eas-08-complete-withdrawal-and-challenge}
           {:requirement/id :scenario/six-withdrawal-orders
            :requirement/type :scenario-evaluated
            :scenario/id :scenario/rcc-protected-withdrawal-orders}
           {:requirement/id :invariant/conservation
            :requirement/type :invariant-holds
            :invariant/id :invariant/research-withdrawal-order-conservation}
           {:requirement/id :invariant/protected-order-fairness
            :requirement/type :invariant-holds
            :invariant/id :invariant/research-withdrawal-protected-order-invariance}
           {:requirement/id :invariant/fcfs-baseline-comparison
            :requirement/type :invariant-holds
            :invariant/id :invariant/research-withdrawal-baseline-order-sensitivity}
           {:requirement/id :invariant/negative-outcome-evaluated
            :requirement/type :invariant-evaluated
            :invariant/id :invariant/settlement-accounting-invalid}
           {:requirement/id :evidence/benchmark-package
            :requirement/type :evidence-verified :source/root benchmark-root}
           {:requirement/id :evidence/partial-recovery-package
            :requirement/type :evidence-verified :source/root recovery-root}]
          definition (resolver-sim.benchmark.research-definition/freeze-research
                      {:artifact/schema "research-source.v1"
                       :research/id :study/rcc-05-withdrawal-reference
                       :research/title "RCC-05 protected withdrawal and recovery"
                       :research/question
                       "Does bounded withdrawal conserve the pool, preserve protected allocation across every claim order, and record partial recovery idempotently?"
                       :research/vary {}
                       :research/measures
                       [{:measure/id :measure/withdrawal-evidence-count
                         :measure/kind :requirement-margin.v1
                         :measure/domain {:kind :integer :unit :evidence}
                         :measure/observation {:observation/id :withdrawal/verified-evidence-count}
                         :measure/requirement {:requirement/kind :constant :value 8 :unit :evidence}
                         :measure/satisfying-direction :at-least}]
                       :research/subject/root
                       (resolver-sim.benchmark.research-combination/protocol-subject-root "research-v1")
                       :research/subject-revision/root
                       (resolver-sim.benchmark.research-combination/protocol-revision-root
                        "research-withdrawal-adapter.v1")
                       :research/scope/root
                       (resolver-sim.benchmark.research-combination/benchmark-scope-root
                        :benchmark/researcher-withdrawal-challenge-v1)
                       :research/completion-requirements requirements})
          trust {:verifiers verifiers :adapters adapters :registry-roots [registry-root]}
          benchmark-source {:source/adapter
                            resolver-sim.benchmark.research-combination/source-adapter-id
                            :source/package-root benchmark-root :run-root benchmark-run}
          recovery-source {:source/adapter
                           resolver-sim.benchmark.research-combination/scenario-source-adapter-id
                           :source/package-root recovery-root :run-root recovery-run}
          partial {:research-definition definition :trust-context trust
                   :sources [benchmark-source]}
          complete (update partial :sources conj recovery-source)
          write (fn [name value]
                  (with-open [writer (clojure.java.io/writer (str out "/" name))]
                    (clojure.pprint/pprint value writer)))]
      (write "combine-7-of-8.edn" partial)
      (write "combine-8-of-8.edn" complete))'

bin/prf research combine --input "$OUTPUT/combine-7-of-8.edn" \
  --output "$OUTPUT/combination-7-of-8.edn" >"$OUTPUT/logs/combine-7-of-8.log" 2>&1
bin/prf research complete --input "$OUTPUT/combine-7-of-8.edn" \
  --output "$OUTPUT/completion-7-of-8.edn" >"$OUTPUT/logs/complete-7-of-8.log" 2>&1
bin/prf research combine --input "$OUTPUT/combine-8-of-8.edn" \
  --output "$OUTPUT/combination-8-of-8.edn" >"$OUTPUT/logs/combine-8-of-8.log" 2>&1
bin/prf research complete --input "$OUTPUT/combine-8-of-8.edn" \
  --output "$OUTPUT/completion-8-of-8.edn" >"$OUTPUT/logs/complete-8-of-8.log" 2>&1

RCC05_OUTPUT="$OUTPUT" clojure -Srepro -M:with-sew -e '
  (require (quote clojure.edn) (quote clojure.java.io) (quote clojure.pprint))
  (let [out (System/getenv "RCC05_OUTPUT")
        read (fn [name] (clojure.edn/read-string (slurp (str out "/" name))))
        partial-input (read "combine-7-of-8.edn")
        partial-combination (read "combination-7-of-8.edn")
        partial-completion (read "completion-7-of-8.edn")
        full-input (read "combine-8-of-8.edn")
        full-combination (read "combination-8-of-8.edn")
        full-completion (read "completion-8-of-8.edn")
        partial-requirements (into {} (map (juxt :id :requirement/status))
                                  (:requirements partial-completion))
        partial-invariants (mapcat :invariant-results
                                   (get-in partial-combination [:projection :sources]))
        invariant-result (fn [id]
                           (some #(when (= id (:invariant/id %)) %) partial-invariants))]
    (assert (= :incomplete (:status partial-completion)))
    (assert (= [:evidence/partial-recovery-package] (:outstanding partial-completion)))
    (assert (= 7 (count (filter #(= :satisfied (:requirement/status %))
                                (:requirements partial-completion)))))
    (doseq [id [:invariant/conservation
                :invariant/protected-order-fairness
                :invariant/fcfs-baseline-comparison]]
      (assert (= :satisfied (get partial-requirements id)))
      (assert (= :holds (:evaluation/outcome
                         (invariant-result
                          (case id
                            :invariant/conservation :invariant/research-withdrawal-order-conservation
                            :invariant/protected-order-fairness :invariant/research-withdrawal-protected-order-invariance
                            :invariant/fcfs-baseline-comparison :invariant/research-withdrawal-baseline-order-sensitivity))))))
    (assert (= :satisfied (get partial-requirements :invariant/negative-outcome-evaluated)))
    ;; Every execution reports this invariant; only the restricted-capital
    ;; negative control may violate it, and exactly one source must.
    (assert (= 1 (count (filter #(and (= :invariant/settlement-accounting-invalid
                                         (:invariant/id %))
                                      (= :violated (:evaluation/outcome %)))
                                partial-invariants))))
    (assert (every? #(= :holds (:evaluation/outcome %))
                    (filter #(and (= :invariant/settlement-accounting-invalid
                                     (:invariant/id %))
                                  (not= :violated (:evaluation/outcome %)))
                            partial-invariants)))
    (assert (= :complete (:status full-completion)))
    (assert (= :violations-found (:subject-assessment full-completion)))
    (doseq [[name value] [["verify-combination-7-of-8.edn"
                           (assoc partial-input :combination partial-combination)]
                          ["verify-completion-7-of-8.edn"
                           (assoc partial-input :combination partial-combination
                                  :completion partial-completion)]
                          ["verify-combination-8-of-8.edn"
                           (assoc full-input :combination full-combination)]
                          ["verify-completion-8-of-8.edn"
                           (assoc full-input :combination full-combination
                                  :completion full-completion)]]]
      (with-open [writer (clojure.java.io/writer (str out "/" name))]
        (clojure.pprint/pprint value writer))))'

for artifact in 7-of-8 8-of-8; do
  bin/prf research verify --input "$OUTPUT/verify-combination-$artifact.edn" \
    >"$OUTPUT/logs/verify-combination-$artifact.log" 2>&1
  bin/prf research verify --input "$OUTPUT/verify-completion-$artifact.edn" \
    >"$OUTPUT/logs/verify-completion-$artifact.log" 2>&1
done

printf 'RCC-05 reference workflow passed. Retained inputs, outputs, logs, and verified packages: %s\n' "$OUTPUT"
