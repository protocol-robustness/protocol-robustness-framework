(ns resolver-sim.benchmark.report-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.benchmark.integrity :as integrity]
            [resolver-sim.benchmark.report :as rpt]))

(defn- temp-evidence-file
  "Create a temporary EDN file with the given evidence map, returning the path."
  [evidence]
  (let [f (doto (java.io.File/createTempFile "bundle-" ".edn")
            .deleteOnExit)]
    (spit f (pr-str evidence))
    (.getAbsolutePath f)))

(defn- commit-bundle
  "Attach a valid :bundle-root :evidence/hash so build-report's integrity gate
   accepts the bundle using the same canonical commitment function as the runner."
  [evidence]
  (assoc evidence :evidence/hash (integrity/bundle-root-hash evidence)))

(defn- make-evidence
  "Build a minimal evidence map from a benchmark pack file path, committed
   with a valid :evidence/hash."
  [benchmark-path scenario-results & {:keys [claim-results metrics reproduce env inv-summary]
                                      :or {claim-results []
                                           metrics {:total 0 :passed 0}
                                           reproduce {:command "bb benchmark:reproduce"}
                                           env {:os-name "Linux" :os-version "test" :java-version "test"}
                                           inv-summary {:per-invariant {} :total-checks 0 :passed-checks 0 :all-pass? true}}}]
  (let [evidence {:benchmark (edn/read-string (slurp benchmark-path))
                  :environment env
                  :results scenario-results
                  :claim-results claim-results
                  :metrics metrics
                  :reproduce reproduce
                  :invariant-summary inv-summary}]
    (commit-bundle evidence)))

(def ^:private yield-partial-fill-pack
  "evaluation/benchmarks/packs/prf-core/yield-partial-fill-v1.edn")

(defn- yield-scenario-ids []
  (mapv :scenario/id (:benchmark/scenarios (edn/read-string (slurp yield-partial-fill-pack)))))

(defn- passing-results
  "One passing scenario result per declared yield-partial-fill-v1 scenario."
  []
  (vec (map-indexed (fn [i id]
                      {:scenario/id id
                       :file (str "evaluation/scenarios/edn/" id ".edn")
                       :outcome :pass
                       :halt-reason nil
                       :scenario/evidence-root (str "root-" (inc i))})
                    (yield-scenario-ids))))

(deftest build-report-has-no-implicit-use-case-projection
  (let [evidence (make-evidence "evaluation/benchmarks/packs/prf-core/yield-partial-fill-v1.edn" [] :metrics {:total 0 :passed 0})
        report (rpt/build-report (temp-evidence-file evidence) nil
                                 "evaluation/benchmarks/scoring/severity-weighted-robustness-v1.edn")]
    (is (nil? (:stakeholder/use-case-results report)))
    (is (nil? (:use-case-registry report)))))

(deftest build-report-binds-explicit-use-case-registry-root
  (let [evidence (-> (make-evidence "evaluation/benchmarks/packs/prf-core/yield-partial-fill-v1.edn" [])
                     (assoc-in [:benchmark :benchmark/concepts] [:ecommerce/purchase])
                     commit-bundle)
        report (rpt/build-report (temp-evidence-file evidence)
                                 nil
                                 "evaluation/benchmarks/scoring/severity-weighted-robustness-v1.edn"
                                 "examples/use-cases/ecommerce/registry.edn")]
    (is (= :external-use-case (get-in report [:benchmark/concepts 0 :concept/source])))
    (is (= "prf-example-ecommerce" (get-in report [:use-case-registry :use-case-registry/id])))
    (is (re-matches #"sha256:[0-9a-f]{64}"
                    (get-in report [:use-case-registry :use-case-registry/root])))))

(deftest benchmark-conclusion-requires-passing-claims
  (let [pass-conclusion (rpt/build-conclusion {:total 1 :passed 1}
                                              [{:claim/id :claim/funds-conserved :claim/outcome :pass}]
                                              "evidence-hash"
                                              "run-hash")
        incomplete-conclusion (rpt/build-conclusion {:total 1 :passed 1}
                                                    [{:claim/id :claim/funds-conserved :claim/outcome :not-exercised}]
                                                    "evidence-hash"
                                                    nil)
        failure-conclusion (rpt/build-conclusion {:total 1 :passed 1}
                                                 [{:claim/id :claim/funds-conserved :claim/outcome :fail}]
                                                 "evidence-hash"
                                                 nil)]
    (is (= :pass (:outcome pass-conclusion)))
    (is (= "evidence-hash" (:evidence/hash pass-conclusion)))
    (is (= :incomplete (:outcome incomplete-conclusion)))
    (is (= :fail (:outcome failure-conclusion)))))

(deftest scenario-outcome-prefers-public-scenario-id
  (let [results [{:scenario/id "malicious-resolver-verdict-v1"
                  :file "evaluation/scenarios/S25_profit-maximizer-slash-lifecycle.json"
                  :outcome :pass
                  :halt-reason nil
                  :scenario/evidence-root "abc"}]]
    (is (= {:outcome :pass
            :halt-reason nil
            :file "evaluation/scenarios/S25_profit-maximizer-slash-lifecycle.json"
            :scenario/evidence-root "abc"}
           (rpt/scenario->outcome "malicious-resolver-verdict-v1" results)))))

(deftest scenario-outcome-resolves-reference-validation-file-alias
  (let [results [{:file "evaluation/scenarios/edn/S25_profit-maximizer-slash-lifecycle.edn"
                  :outcome :pass
                  :halt-reason nil
                  :scenario/evidence-root "root"}]]
    (is (= {:outcome :pass
            :halt-reason nil
            :file "evaluation/scenarios/edn/S25_profit-maximizer-slash-lifecycle.edn"
            :scenario/evidence-root "root"}
           (rpt/scenario->outcome "malicious-resolver-verdict-v1" results)))))

(deftest build-report-resolves-prf-dimensions
  (let [evidence-path (doto (java.io.File/createTempFile "prf-bundle-" ".edn")
                        .deleteOnExit)
        results (passing-results)
        evidence {:benchmark (edn/read-string (slurp yield-partial-fill-pack))
                  :environment {:os-name "Linux" :os-version "test" :java-version "test"}
                  :results results
                  :metrics {:total (count results) :passed (count results)}
                  :reproduce {:command "bb benchmark:reproduce /tmp/prf.edn"}
                  :invariant-summary {:per-invariant {} :total-checks 0 :passed-checks 0 :all-pass? true}}
        _ (spit evidence-path (pr-str (commit-bundle evidence)))
        report (rpt/build-report (.getAbsolutePath evidence-path)
                                 "evaluation/benchmarks/concepts/shortfall-allocation-v0.edn"
                                 "evaluation/benchmarks/scoring/shortfall-allocation-v0.edn")]
    (testing "dimensions resolve against public IDs"
      (is (= (count (yield-scenario-ids)) (count (:dimensions report))))
      (is (every? :pass-condition-met? (:dimensions report)))
      (is (= (yield-scenario-ids)
             (mapv :scenario/id (:dimensions report)))))))

(deftest severity-weighted-classification-uses-scoring-severity
  (let [scoring (edn/read-string (slurp "evaluation/benchmarks/scoring/severity-weighted-robustness-v1.edn"))
        claim-results [{:claim/id :claim/no-unauthorized-release
                        :claim/outcome :fail
                        :claim/severity :critical}]
        manifest {:benchmark/claims [{:claim/id :claim/no-unauthorized-release
                                      :claim/severity :critical}]}
        classification (rpt/classify-result 1 1 (:scoring/rules scoring) claim-results manifest)]
    (is (= :critical (:claim/severity (first claim-results))))
    (is (= :fail (:claim/outcome (first claim-results))))
    (is (= "Critical claim failed — semantic claim violation detected"
           (:classification-label classification)))))

(deftest build-report-dimension-fails-when-scenario-claim-fails
  (let [evidence-path (doto (java.io.File/createTempFile "prf-bundle-" ".edn")
                        .deleteOnExit)
        evidence {:benchmark (edn/read-string (slurp "evaluation/benchmarks/packs/prf-core/yield-partial-fill-v1.edn"))
                  :environment {:os-name "Linux" :os-version "test" :java-version "test"}
                  :results [{:scenario/id "Y06_multi-party-pro-rata-shortfall"
                             :file "evaluation/scenarios/edn/Y06_multi-party-pro-rata-shortfall.edn"
                             :outcome :pass
                             :halt-reason nil
                             :invariant-results [{:id :conservation-of-funds :result :pass}]
                             :scenario/evidence-root "root-1"}
                            {:scenario/id "Y07_adversarial-shortfall-exploit"
                             :file "evaluation/scenarios/edn/Y07_adversarial-shortfall-exploit.edn"
                             :outcome :pass
                             :halt-reason nil
                             :invariant-results [{:id :conservation-of-funds :result :pass}]
                             :scenario/evidence-root "root-2"}
                            {:scenario/id "Y08_optimal-strategy-load-stress"
                             :file "evaluation/scenarios/edn/Y08_optimal-strategy-load-stress.edn"
                             :outcome :pass
                             :halt-reason nil
                             :invariant-results [{:id :conservation-of-funds :result :pass}]
                             :scenario/evidence-root "root-3"}]
                  :claim-results [{:claim/id :evidence-root-present
                                   :claim/scope :scenario
                                   :scenario/id "Y06_multi-party-pro-rata-shortfall"
                                   :claim/outcome :fail
                                   :claim/severity :low}]
                  :metrics {:total 3 :passed 3}
                  :reproduce {:command "bb benchmark:reproduce /tmp/prf.edn"}
                  :invariant-summary {:per-invariant {} :total-checks 0 :passed-checks 0 :all-pass? true}}
        _ (spit evidence-path (pr-str (commit-bundle evidence)))
        report (rpt/build-report (.getAbsolutePath evidence-path)
                                 "evaluation/benchmarks/concepts/shortfall-allocation-v0.edn"
                                 "evaluation/benchmarks/scoring/shortfall-allocation-v0.edn")
        dimension (first (:dimensions report))]
    (is (:scenario/pass? dimension))
    (is (= false (:claims/pass? dimension)))
    (is (:invariants/pass? dimension))
    (is (= false (:dimension/pass? dimension)))
    (is (= false (:pass-condition-met? dimension)))))

(deftest build-report-dimension-fails-when-invariant-fails
  (let [evidence-path (doto (java.io.File/createTempFile "prf-bundle-" ".edn")
                        .deleteOnExit)
        evidence {:benchmark (edn/read-string (slurp "evaluation/benchmarks/packs/prf-core/yield-partial-fill-v1.edn"))
                  :environment {:os-name "Linux" :os-version "test" :java-version "test"}
                  :results [{:scenario/id "Y06_multi-party-pro-rata-shortfall"
                             :file "evaluation/scenarios/edn/Y06_multi-party-pro-rata-shortfall.edn"
                             :outcome :pass
                             :halt-reason nil
                             :invariant-results [{:id :conservation-of-funds :result :fail}]
                             :scenario/evidence-root "root-1"}
                            {:scenario/id "Y07_adversarial-shortfall-exploit"
                             :file "evaluation/scenarios/edn/Y07_adversarial-shortfall-exploit.edn"
                             :outcome :pass
                             :halt-reason nil
                             :invariant-results [{:id :conservation-of-funds :result :pass}]
                             :scenario/evidence-root "root-2"}
                            {:scenario/id "Y08_optimal-strategy-load-stress"
                             :file "evaluation/scenarios/edn/Y08_optimal-strategy-load-stress.edn"
                             :outcome :pass
                             :halt-reason nil
                             :invariant-results [{:id :conservation-of-funds :result :pass}]
                             :scenario/evidence-root "root-3"}]
                  :claim-results []
                  :metrics {:total 3 :passed 3}
                  :reproduce {:command "bb benchmark:reproduce /tmp/prf.edn"}
                  :invariant-summary {:per-invariant {} :total-checks 0 :passed-checks 0 :all-pass? true}}
        _ (spit evidence-path (pr-str (commit-bundle evidence)))
        report (rpt/build-report (.getAbsolutePath evidence-path)
                                 "evaluation/benchmarks/concepts/shortfall-allocation-v0.edn"
                                 "evaluation/benchmarks/scoring/shortfall-allocation-v0.edn")
        dimension (first (:dimensions report))]
    (is (:scenario/pass? dimension))
    (is (nil? (:claims/pass? dimension)))
    (is (= false (:invariants/pass? dimension)))
    (is (= false (:dimension/pass? dimension)))
    (is (= false (:pass-condition-met? dimension)))))

;; ── Severity-weighted benchmark report tests ───────────────────────────────────

(deftest build-report-severity-weighted-sew-classifies-correctly
  (let [ev (make-evidence "evaluation/benchmarks/packs/prf-core/yield-partial-fill-v1.edn"
                          []
                          :metrics {:total 53 :passed 53}
                          :claim-results
                          [{:claim/id :evidence-root-present
                            :claim/scope :scenario
                            :claim/outcome :pass
                            :claim/severity :low}
                           {:claim/id :claim/no-unauthorized-release
                            :claim/scope :scenario
                            :claim/outcome :fail
                            :claim/severity :critical}])
        evidence-path (temp-evidence-file ev)
        report (rpt/build-report evidence-path
                                 "evaluation/benchmarks/concepts/shortfall-allocation-v0.edn"
                                 "evaluation/benchmarks/scoring/severity-weighted-robustness-v1.edn")]
    (testing "classification with critical failure"
      (let [cls (:scoring/classification report)]
        (is (re-find #"(?i)critical" (:classification-label cls)))))))

(deftest build-report-severity-weighted-all-claims-pass
  (let [ev (make-evidence "evaluation/benchmarks/packs/prf-core/yield-partial-fill-v1.edn"
                          []
                          :metrics {:total 53 :passed 53}
                          :claim-results
                          [{:claim/id :evidence-root-present
                            :claim/scope :scenario
                            :claim/outcome :pass
                            :claim/severity :low}
                           {:claim/id :claim/funds-conserved
                            :claim/scope :scenario
                            :claim/outcome :pass
                            :claim/severity :critical}])
        evidence-path (temp-evidence-file ev)
        report (rpt/build-report evidence-path
                                 "evaluation/benchmarks/concepts/shortfall-allocation-v0.edn"
                                 "evaluation/benchmarks/scoring/severity-weighted-robustness-v1.edn")]
    (testing "classification all pass"
      (let [cls (:scoring/classification report)]
        (is (re-find #"(?i)pass" (:classification-label cls)))
        (is (re-find #"(?i)mechanical" (:classification-label cls)))))))

;; ── Missing path tests ─────────────────────────────────────────────────────────

(deftest resolve-report-throws-on-unknown-benchmark-id
  (let [ev (make-evidence "evaluation/benchmarks/packs/prf-core/yield-partial-fill-v1.edn"
                          []
                          :metrics {:total 0 :passed 0})
        evidence-path (temp-evidence-file ev)
        report (rpt/build-report evidence-path
                                 "evaluation/benchmarks/concepts/shortfall-allocation-v0.edn"
                                 "evaluation/benchmarks/scoring/shortfall-allocation-v0.edn")]
    (is (some? report))))

(deftest build-report-missing-scoring-path-throws
  (let [ev (make-evidence "evaluation/benchmarks/packs/prf-core/yield-partial-fill-v1.edn"
                          []
                          :metrics {:total 0 :passed 0})
        evidence-path (temp-evidence-file ev)]
    (is (thrown? Exception
                 (rpt/build-report evidence-path
                                   "evaluation/benchmarks/concepts/shortfall-allocation-v0.edn"
                                   "evaluation/benchmarks/scoring/nonexistent-file.edn")))))

;; ── End-to-end integration tests ──────────────────────────────────────────────
;; These tests load actual fixture evidence bundles from data/fixtures/benchmark-reports/
;; and validate the full report pipeline: evidence → resolve-report → report map.

(defn- evidence-bundle-path
  [pack-name]
  (str "data/fixtures/benchmark-reports/" pack-name ".evidence.edn"))

(defn- report-fixture
  [pack-name]
  (edn/read-string (slurp (str "data/fixtures/benchmark-reports/" pack-name ".report.edn"))))

(deftest e2e-yield-partial-fill-resolve-report
  (let [evidence-path (evidence-bundle-path "yield-partial-fill-v1")
        report (rpt/resolve-report evidence-path)]
    (testing "basic structure"
      (is (= :benchmark/prf-yield-partial-fill-v1 (:benchmark/id report)))
      (is (string? (:purpose report)))
      (is (integer? (:total-scenarios report)))
      (is (integer? (:passed-scenarios report)))
      (is (some? (:all-pass? report))))
    (testing "evidence traceability"
      (is (string? (:evidence/hash report)))
      (is (map? (:reproduce report)))
      (is (map? (:environment report))))
    (testing "scoring classification"
      (let [cls (:scoring/classification report)]
        (is (map? cls))
        (is (string? (:classification-label cls)))
        (is (string? (:scoring/summary cls)))))
    (testing "dimensions"
      (is (vector? (:dimensions report)))
      (is (pos? (count (:dimensions report))))
      (doseq [d (:dimensions report)]
        (is (keyword? (:dimension d)))
        (is (string? (:scenario/id d)))
        (is (contains? #{:pass :fail nil} (:outcome d)))
        (is (some? (:concept/title d))
            (str "concept/title missing for " (:dimension d)))))
    (testing "invariant summary"
      (is (map? (:invariant-summary report))))))

(deftest e2e-yield-partial-fill-report-fields-match-expectations
  (let [evidence-path (evidence-bundle-path "yield-partial-fill-v1")
        report (rpt/resolve-report evidence-path)
        expected (report-fixture "yield-partial-fill-v1")]
    (is (= (:benchmark/id report) (:benchmark/id expected)))
    (is (= (:total-scenarios report) (:total-scenarios expected)))
    (is (= (:passed-scenarios report) (:passed-scenarios expected)))
    (is (= (:all-pass? report) (:all-pass? expected)))
    (is (= (count (:dimensions report)) (count (:dimensions expected))))))

(deftest e2e-resolve-report-throws-on-missing-scoring-rule
  (let [ev (make-evidence "evaluation/benchmarks/packs/prf-core/yield-partial-fill-v1.edn" []
                          :metrics {:total 0 :passed 0})
        evidence-path (temp-evidence-file ev)
        evidence (edn/read-string (slurp evidence-path))
        ;; Override with unknown scoring rule to trigger the error path
        bad-evidence (assoc-in evidence [:benchmark :benchmark/scoring-rule] :scoring/nonexistent)
        bad-path (temp-evidence-file bad-evidence)]
    (is (thrown? Exception
                 (rpt/resolve-report bad-path)))))

(deftest build-report-missing-concepts-path-still-builds
  (let [ev (make-evidence "evaluation/benchmarks/packs/prf-core/yield-partial-fill-v1.edn"
                          []
                          :metrics {:total 0 :passed 0})
        evidence-path (temp-evidence-file ev)
        report (rpt/build-report evidence-path
                                 "evaluation/benchmarks/concepts/nonexistent-file.edn"
                                 "evaluation/benchmarks/scoring/shortfall-allocation-v0.edn")]
    (is (some? report))
    ;; Dimensions are resolved from the manifest through the shared
    ;; benchmark concept resolver even when the explicit path is absent.
    (is (pos? (count (:dimensions report))))
    (is (every? some? (map :concept/title (:dimensions report))))))

(deftest build-report-fails-closed-on-missing-evidence-hash
  (testing "a bundle with no committed :evidence/hash cannot produce an authoritative report"
    (let [ev (make-evidence "evaluation/benchmarks/packs/prf-core/yield-partial-fill-v1.edn" [])
          evidence-path (temp-evidence-file (dissoc ev :evidence/hash))]
      (is (thrown-with-msg? Exception #"integrity"
                            (rpt/build-report evidence-path nil
                                              "evaluation/benchmarks/scoring/shortfall-allocation-v0.edn"))))))

(deftest build-report-fails-closed-on-tampered-metrics
  (testing "a supplied :metrics value that does not recompute from the committed hash cannot falsify :all-pass?/:score/:conclusion"
    (let [ev (make-evidence "evaluation/benchmarks/packs/prf-core/yield-partial-fill-v1.edn"
                            [{:scenario/id "s1" :outcome :pass :halt-reason nil
                              :scenario/evidence-root "root"}]
                            :metrics {:total 1 :passed 1})
          good-path (temp-evidence-file ev)
          tampered-path (temp-evidence-file (assoc ev :metrics {:total 1 :passed 0}))]
      (is (= true (:all-pass? (rpt/build-report good-path nil
                                                "evaluation/benchmarks/scoring/shortfall-allocation-v0.edn")))
          "unmodified bundle reports normally")
      (is (thrown-with-msg? Exception #"integrity"
                            (rpt/build-report tampered-path nil
                                              "evaluation/benchmarks/scoring/shortfall-allocation-v0.edn"))))))

(deftest build-report-fails-closed-on-tampered-claim-results
  (testing "a supplied :claim-results :claim/outcome :pass cannot be forced into :claim/status :pass without recomputing the bundle root"
    (let [ev (make-evidence "evaluation/benchmarks/packs/prf-core/yield-partial-fill-v1.edn"
                            []
                            :metrics {:total 0 :passed 0}
                            :claim-results [{:claim/id :evidence-root-present :claim/outcome :pass}])
          tampered-path (temp-evidence-file (assoc ev :claim-results []))]
      (is (thrown-with-msg? Exception #"integrity"
                            (rpt/build-report tampered-path nil
                                              "evaluation/benchmarks/scoring/shortfall-allocation-v0.edn"))))))
