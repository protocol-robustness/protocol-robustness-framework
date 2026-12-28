(ns resolver-sim.benchmark.claims-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.benchmark.claims :as claims]))

;; The deterministic-replay-v1 manifest is Sew-owned; this is the claim
;; declaration it carries (the claims below are generic benchmark evaluators).
(def deterministic-replay-manifest
  {:benchmark/claims [{:claim/id :claim/replay-identical-results :claim/role :primary}
                      {:claim/id :claim/hash-consistency-across-runs :claim/role :primary}
                      {:claim/id :claim/no-nondeterminism :claim/role :supporting}]})

(deftest benchmark-claim-provenance-is-explicit
  (testing "unmapped benchmark claims do not imply passive-registry provenance"
    (is (= {:claim/definition-source :benchmark-catalogue-only
            :claim/registry-version 1
            :claim/evidence-binding :benchmark-result}
           (claims/claim-provenance :claim/replay-identical-results))))
  (testing "matching passive definitions carry their canonical identity"
    (let [provenance (with-redefs [resolver-sim.claims.engine/claim-definition
                                   (fn [_] {:canonical-hash "definition-hash"
                                            :concept-hash "concept-hash"})]
                       (claims/claim-provenance :claim/example))]
      (is (= :passive-registry (:claim/definition-source provenance)))
      (is (= "definition-hash" (:claim/definition-hash provenance)))
      (is (= "concept-hash" (:claim/concept-hash provenance))))))

(deftest prf-replay-claims-have-registered-evaluators
  (testing "all declared PRF replay claims resolve to benchmark evaluators"
    (doseq [claim-id [:claim/replay-identical-results
                      :claim/hash-consistency-across-runs
                      :claim/no-nondeterminism]]
      (is (= :benchmark (:scope (claims/evaluator-resolver claim-id)))
          (str "missing benchmark evaluator for " claim-id)))))

(deftest prf-replay-claims-pass-for-consistent-results
  (let [results [{:scenario/id "scenario-a"
                  :simulator/scenario-path "evaluation/scenarios/a.edn"
                  :benchmark/run-index 0
                  :benchmark/run-count 2
                  :outcome :pass
                  :halt-reason nil
                  :invariant-results [{:id :inv/a :result :pass}]
                  :scenario/evidence-root (apply str (repeat 64 "a"))}
                 {:scenario/id "scenario-a"
                  :simulator/scenario-path "evaluation/scenarios/a.edn"
                  :benchmark/run-index 1
                  :benchmark/run-count 2
                  :outcome :pass
                  :halt-reason nil
                  :invariant-results [{:id :inv/a :result :pass}]
                  :scenario/evidence-root (apply str (repeat 64 "a"))}
                 {:scenario/id "scenario-b"
                  :simulator/scenario-path "evaluation/scenarios/b.edn"
                  :benchmark/run-index 0
                  :benchmark/run-count 2
                  :outcome :fail
                  :halt-reason :halted
                  :invariant-results [{:id :inv/b :result :fail}]
                  :scenario/evidence-root (apply str (repeat 64 "b"))}
                 {:scenario/id "scenario-b"
                  :simulator/scenario-path "evaluation/scenarios/b.edn"
                  :benchmark/run-index 1
                  :benchmark/run-count 2
                  :outcome :fail
                  :halt-reason :halted
                  :invariant-results [{:id :inv/b :result :fail}]
                  :scenario/evidence-root (apply str (repeat 64 "b"))}]
        claim-results (claims/evaluate-manifest-claims deterministic-replay-manifest results)]
    (testing "all three replay claims pass when duplicate scenario entries agree"
      (is (= {:claim/replay-identical-results :pass
              :claim/hash-consistency-across-runs :pass
              :claim/no-nondeterminism :pass}
             (into {}
                   (map (juxt :claim/id :claim/outcome))
                   claim-results))))))

(deftest prf-replay-claims-fail-for-conflicting-results
  (let [results [{:scenario/id "scenario-a"
                  :simulator/scenario-path "evaluation/scenarios/a.edn"
                  :benchmark/run-index 0
                  :benchmark/run-count 2
                  :outcome :pass
                  :halt-reason nil
                  :invariant-results [{:id :inv/a :result :pass}]
                  :scenario/evidence-root (apply str (repeat 64 "a"))}
                 {:scenario/id "scenario-a"
                  :simulator/scenario-path "evaluation/scenarios/a.edn"
                  :benchmark/run-index 1
                  :benchmark/run-count 2
                  :outcome :fail
                  :halt-reason :halted
                  :invariant-results [{:id :inv/a :result :fail}]
                  :scenario/evidence-root (apply str (repeat 64 "b"))}]
        claim-results (claims/evaluate-manifest-claims deterministic-replay-manifest results)
        by-id (into {} (map (juxt :claim/id identity)) claim-results)]
    (testing "conflicting duplicate scenario entries fail the replay claims"
      (is (= :fail (get-in by-id [:claim/replay-identical-results :claim/outcome])))
      (is (= :fail (get-in by-id [:claim/hash-consistency-across-runs :claim/outcome])))
      (is (= :fail (get-in by-id [:claim/no-nondeterminism :claim/outcome])))
      (is (= [:replay-results-mismatch]
             (:claim/evidence (get by-id :claim/replay-identical-results))))
      (is (= [:evidence-root-mismatch]
             (:claim/evidence (get by-id :claim/hash-consistency-across-runs))))
      (is (= [:nondeterministic-replay]
             (:claim/evidence (get by-id :claim/no-nondeterminism)))))))

(deftest prf-replay-claims-fail-for-incomplete-run-pairing
  (let [results [{:scenario/id "scenario-a"
                  :simulator/scenario-path "evaluation/scenarios/a.edn"
                  :benchmark/run-index 0
                  :benchmark/run-count 2
                  :outcome :pass
                  :halt-reason nil
                  :invariant-results [{:id :inv/a :result :pass}]
                  :scenario/evidence-root (apply str (repeat 64 "a"))}]
        claim-results (claims/evaluate-manifest-claims deterministic-replay-manifest results)
        by-id (into {} (map (juxt :claim/id identity)) claim-results)]
    (testing "single-run evidence is not enough for replay claims"
      (is (= :fail (get-in by-id [:claim/replay-identical-results :claim/outcome])))
      (is (= :fail (get-in by-id [:claim/hash-consistency-across-runs :claim/outcome])))
      (is (= :fail (get-in by-id [:claim/no-nondeterminism :claim/outcome])))
      (is (= [:insufficient-replay-runs]
             (:claim/evidence (get by-id :claim/replay-identical-results)))))))

(def partial-fill-manifest
  {:benchmark/claims [{:claim/id :claim/partial-fill-decision-integrity}
                      {:claim/id :claim/cap-adherence}]})

(def valid-partial-fill-decision
  {:decision/id "partial-fill-0123456789abcdef"
   :decision/hash "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
   :requested {:principal 100}
   :filled {:principal 60}
   :deferred {:principal 40}
   :haircut {}
   :unrealized {}
   :settlement-mode :partial-fill
   :policy {:mode :waterfall
            :rounding-policy :floor-and-carry
            :fill-order [:principal]}
   :evidence {:available-liquidity 60
              :shortage 40
              :total-requested 100
              :fill-mode :waterfall}})

(def force-authorisation-manifest
  {:benchmark/claims [{:claim/id :force-authorisation-exact-scope-single-use}
                      {:claim/id :held-custody-position-isolation}
                      {:claim/id :forensic-authorisation-custody-linkage}]})

(deftest bounded-custody-claims-are-not-exercised-without-mechanism-state
  (let [outcomes (into {}
                       (map (juxt :claim/id :claim/outcome))
                       (claims/evaluate-manifest-claims force-authorisation-manifest [{}]))]
    (is (= {:force-authorisation-exact-scope-single-use :not-exercised
            :held-custody-position-isolation :not-exercised
            :forensic-authorisation-custody-linkage :not-exercised}
           outcomes))))

(deftest bounded-custody-claims-pass-with-required-invariants
  (let [invariant-ids [:force-authorisations-lifecycle-consistent
                       :held-adjustments-reconstruct-total-held
                       :held-custody-closed-form
                       :held-partitions-non-negative
                       :terminal-workflow-custody-closed
                       :held-artifacts-derived-from-adjustments]
        result {:world {:force-authorisations {"fa-0" {:authorization/id "fa-0"}}
                        :force-authorisations/consumed {"fa-0" {:consumed? true}}
                        :held-adjustments [{:held-adjustment/id "held-adjustment-0"}]}
                :invariant-results (mapv (fn [id] {:id id :result :pass}) invariant-ids)}
        outcomes (into {}
                       (map (juxt :claim/id :claim/outcome))
                       (claims/evaluate-manifest-claims force-authorisation-manifest [result]))]
    (is (= {:force-authorisation-exact-scope-single-use :pass
            :held-custody-position-isolation :pass
            :forensic-authorisation-custody-linkage :pass}
           outcomes))))

(deftest partial-fill-claims-run-closed-form-checks
  (let [results [{:partial-fill-decisions [valid-partial-fill-decision]}]
        outcomes (into {}
                       (map (juxt :claim/id :claim/outcome))
                       (claims/evaluate-manifest-claims partial-fill-manifest results))]
    (is (= {:claim/partial-fill-decision-integrity :pass
            :claim/cap-adherence :pass}
           outcomes))))

(deftest partial-fill-claims-require-an-emitted-decision
  (let [outcomes (into {}
                       (map (juxt :claim/id :claim/outcome))
                       (claims/evaluate-manifest-claims partial-fill-manifest [{}]))]
    (is (= {:claim/partial-fill-decision-integrity :not-exercised
            :claim/cap-adherence :not-exercised}
           outcomes))))

(def ^:private stub-evaluators
  {:claim/reversal-reviewer-due-process
   {:scope :benchmark
    :check (fn [ctx]
             {:holds? (= 2 (count (:benchmark/results ctx)))
              :violations [{:type :stub-violation}]})}})

(deftest application-evaluators-are-passed-explicitly
  (testing "PRF carries no evaluator for application-evaluated claims"
    (doseq [claim-id claims/application-evaluated-claims]
      (is (nil? (claims/evaluator-resolver claim-id))
          (str claim-id " must not be registered inside PRF"))))
  (testing "an explicitly supplied evaluator is resolved and used"
    (is (= :benchmark
           (:scope (claims/evaluator-resolver :claim/reversal-reviewer-due-process
                                              stub-evaluators))))
    (let [result (claims/evaluate-claim :claim/reversal-reviewer-due-process
                                        {:benchmark/results [{} {}]}
                                        :low
                                        stub-evaluators)]
      (is (= :pass (:claim/outcome result))))
    (let [manifest {:benchmark/claims [{:claim/id :claim/reversal-reviewer-due-process}]}
          results (claims/evaluate-manifest-claims manifest [{} {} {}]
                                                   {:evaluators stub-evaluators})]
      (is (= :fail (:claim/outcome (first results))))
      (is (= [:stub-violation] (:claim/evidence (first results)))))))

(deftest missing-application-evaluator-fails-explicitly
  (testing "negative control: no supplied evaluator throws instead of :not-implemented"
    (let [e (is (thrown? clojure.lang.ExceptionInfo
                         (claims/evaluate-claim :claim/reversal-reviewer-due-process
                                                {:benchmark/results [{}]})))]
      (is (= :benchmark.claims/missing-evaluator (:reason (ex-data e)))))
    (let [manifest {:benchmark/claims [{:claim/id :claim/appeal-decision-rationality}]}
          e (try (claims/evaluate-manifest-claims manifest [{}])
                 nil
                 (catch clojure.lang.ExceptionInfo e e))]
      (is (some? e))
      (is (= :benchmark.claims/missing-evaluator (:reason (ex-data e))))
      (is (= :claim/appeal-decision-rationality (:claim/id (ex-data e))))))
  (testing "an unrelated unknown claim keeps reporting :not-implemented"
    (is (= :not-implemented
           (:claim/outcome (claims/evaluate-claim :claim/unknown-example {}))))))

(deftest application-evaluators-are-validated
  (testing "an application evaluator may not shadow a PRF built-in"
    (let [e (try (claims/validate-evaluators!
                  {:claim/replay-identical-results
                   {:scope :benchmark :check (fn [_] {:holds? true})}})
                 nil
                 (catch clojure.lang.ExceptionInfo e e))]
      (is (= :benchmark.claims/evaluator-collision (:reason (ex-data e))))))
  (testing "malformed evaluator entries are rejected"
    (is (thrown? clojure.lang.ExceptionInfo
                 (claims/validate-evaluators! {:claim/x {:scope :bogus :check identity}})))
    (is (thrown? clojure.lang.ExceptionInfo
                 (claims/validate-evaluators! {:claim/x {:scope :benchmark}})))
    (is (thrown? clojure.lang.ExceptionInfo
                 (claims/validate-evaluators! [:not-a-map])))))

(deftest runner-threads-explicit-evaluators-and-fails-closed
  (let [evaluate (deref (requiring-resolve 'resolver-sim.benchmark.runner/evaluate-claims-coordinator-owned))
        manifest {:benchmark/claims [{:claim/id :claim/reversal-reviewer-due-process}]}]
    (testing "a supplied evaluator is used by the runner's claim evaluation"
      (let [results (evaluate manifest [{} {}] stub-evaluators)]
        (is (= [:claim/reversal-reviewer-due-process] (mapv :claim/id results)))
        (is (= [:pass] (mapv :claim/outcome results)))))
    (testing "negative control: without the evaluator the runner records a failed evaluation"
      (let [results (evaluate manifest [{} {}])]
        (is (= [:failed] (mapv :claim/evaluation-status results)))
        (is (re-find #"No evaluator supplied" (:claim/evaluation-error (first results))))))))
