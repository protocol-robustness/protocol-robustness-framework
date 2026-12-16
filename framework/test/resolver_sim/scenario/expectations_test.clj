(ns resolver-sim.scenario.expectations-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.scenario.expectations :as expectations]
            [resolver-sim.yield.invariants :as yield-inv]))

;; Unit tests for evaluate-invariants fail-closed logic (GS-00A)
;; These tests use synthetic result maps with no replay needed.

(deftest test-empty-named-invariants
  (testing "Empty invariants list returns success"
    (let [result {:metrics {:invariant-violations 0 :invariant-results {}}}
          r (expectations/evaluate-invariants result [])]
      (is (= true (:ok? r)))
      (is (= [] (:violations r))))))

(deftest test-invariant-present-in-results-map-fail
  (testing "Named invariant present in per-invariant map as :fail → precise fail"
    (let [result {:metrics {:invariant-violations 1
                            :invariant-results {:conservation-of-funds :fail}}}
          r (expectations/evaluate-invariants result [:conservation-of-funds])]
      (is (= false (:ok? r)))
      (is (= 1 (count (:violations r))))
      (is (= :conservation-of-funds (get-in (:violations r) [0 :invariant])))
      (is (= "per-invariant result: fail" (get-in (:violations r) [0 :note]))))))

(deftest test-invariant-present-in-results-map-pass
  (testing "Named invariant present in per-invariant map as :pass → passes (defect-6 fix)"
    (let [result {:metrics {:invariant-violations 0
                            :invariant-results {:conservation-of-funds :pass}}}
          r (expectations/evaluate-invariants result [:conservation-of-funds])]
      (is (= true (:ok? r)))
      (is (= [] (:violations r))))))

;; GS-00A defect 2/3: invariant NOT in map, agg=0, not a yield invariant
;; → must NOT pass; must report :not-evaluated. Corrected from old behaviour
;; that treated this as a pass (the old test-invariant-not-in-map-violations-zero
;; pinned the defect and is replaced by this corrected version).
(deftest test-invariant-not-in-map-violations-zero-is-not-evaluated
  (testing "Named NOT in map, :invariant-violations=0, not yield → :not-evaluated (fail-closed, GS-00A)"
    (let [result {:metrics {:invariant-violations 0
                            :invariant-results {}}}
          r (expectations/evaluate-invariants result [:conservation-of-funds])]
      (is (= false (:ok? r)))
      (is (= 1 (count (:violations r))))
      (is (= :conservation-of-funds (get-in (:violations r) [0 :invariant])))
      (is (= :not-evaluated (get-in (:violations r) [0 :status])))
      (is (clojure.string/includes? (get-in (:violations r) [0 :note])
                                    "not evaluated")))))

(deftest test-invariant-not-in-map-violations-gt-zero-is-not-evaluated
  (testing "Named NOT in map, :invariant-violations > 0 → :not-evaluated (fail-closed path)"
    (let [result {:metrics {:invariant-violations 2
                            :invariant-results {:solvency :fail}}}
          r (expectations/evaluate-invariants result [:conservation-of-funds])]
      (is (= false (:ok? r)))
      (is (= 1 (count (:violations r))))
      (is (= :conservation-of-funds (get-in (:violations r) [0 :invariant])))
      (is (= :not-evaluated (get-in (:violations r) [0 :status])))
      (is (clojure.string/includes? (get-in (:violations r) [0 :note])
                                    "not evaluated")))))

(deftest test-multiple-invariants-one-failing-explicit-one-not-evaluated
  (testing "One invariant fails (in map), other not in map → both fail: :failed + :not-evaluated"
    (let [result {:metrics {:invariant-violations 1
                            :invariant-results {:conservation-of-funds :fail}}}
          r (expectations/evaluate-invariants result [:conservation-of-funds :solvency])]
      (is (= false (:ok? r)))
      ;; conservation-of-funds in map → precise :failed
      ;; solvency NOT in map → :not-evaluated
      (is (= 2 (count (:violations r))))
      (let [cof (some #(when (= :conservation-of-funds (:invariant %)) %) (:violations r))
            sol (some #(when (= :solvency (:invariant %)) %) (:violations r))]
        (is (= :failed (:status cof)))
        (is (= :not-evaluated (:status sol)))))))

(deftest test-multiple-invariants-both-in-map-fail
  (testing "Multiple invariants both in the fail map → both fail"
    (let [result {:metrics {:invariant-violations 2
                            :invariant-results {:conservation-of-funds :fail
                                                :solvency :fail}}}
          r (expectations/evaluate-invariants result [:conservation-of-funds :solvency])]
      (is (= false (:ok? r)))
      (is (= 2 (count (:violations r)))))))

(deftest test-multiple-invariants-one-pass-one-fail-explicit
  (testing "conservation-of-funds :fail in map → fails; solvency not in map → :not-evaluated"
    (let [result {:metrics {:invariant-violations 1
                            :invariant-results {:conservation-of-funds :fail}}}
          r (expectations/evaluate-invariants result [:conservation-of-funds :solvency])]
      (is (= false (:ok? r)))
      (is (= 2 (count (:violations r)))))))

(deftest test-string-invariant-name-converted-to-keyword
  (testing "String invariant names are converted to keywords"
    (let [result {:metrics {:invariant-violations 1
                            :invariant-results {:conservation-of-funds :fail}}}
          r (expectations/evaluate-invariants result ["conservation-of-funds"])]
      (is (= false (:ok? r)))
      (is (= :conservation-of-funds (get-in (:violations r) [0 :invariant]))))))

;; GS-00A defect 3: invariants NOT in map (even multiple), agg=0 → all :not-evaluated (fail-closed)
;; Corrected from old test-invariant-pass-when-violations-zero which pinned the wrong behaviour.
(deftest test-invariants-not-in-map-all-not-evaluated
  (testing "All named invariants absent from map, agg=0 → all :not-evaluated (fail-closed, GS-00A)"
    (let [result {:metrics {:invariant-violations 0
                            :invariant-results {}}}
          r (expectations/evaluate-invariants result [:conservation-of-funds :solvency :time-lock-integrity])]
      (is (= false (:ok? r)))
      (is (= 3 (count (:violations r))))
      (is (every? #(= :not-evaluated (:status %)) (:violations r))))))

(deftest test-invariants-all-pass-in-map-qualify
  (testing "All named invariants in map as :pass → qualifies (defect-6 fix path)"
    (let [result {:metrics {:invariant-violations 0
                            :invariant-results {:conservation-of-funds :pass
                                                :solvency :pass
                                                :time-lock-integrity :pass}}}
          r (expectations/evaluate-invariants result [:conservation-of-funds :solvency :time-lock-integrity])]
      (is (= true (:ok? r)))
      (is (= [] (:violations r))))))

(deftest test-invariant-mixed-pass-fail-in-map
  (testing "Mixed :pass/:fail in map → only fails reported"
    (let [result {:metrics {:invariant-violations 1
                            :invariant-results {:conservation-of-funds :pass
                                                :solvency :fail}}}
          r (expectations/evaluate-invariants result [:conservation-of-funds :solvency])]
      (is (= false (:ok? r)))
      (is (= 1 (count (:violations r))))
      (is (= :solvency (get-in (:violations r) [0 :invariant]))))))

;; ---------------------------------------------------------------------------
;; Unit tests for evaluate-expectations summary accounting.
;; The summary must be derived from evaluated results, never from declarations.
;; ---------------------------------------------------------------------------

(defn- result-with-metrics
  ([metrics] (result-with-metrics metrics nil))
  ([metrics world]
   {:outcome :pass
    :metrics metrics
    :trace (cond-> [] world (conj {:seq 0 :world world}))}))

(deftest test-expectation-summary-all-pass
  (testing "Every declared metric evaluated and passing is counted"
    (let [r (expectations/evaluate-expectations
             (result-with-metrics {:yield/positions-count 2 :yield/total-principal 3000})
             {:metrics [{:name "yield/positions-count" :value 2}
                        {:name "yield/total-principal" :value 3000}]})]
      (is (= true (:ok? r)))
      (is (= [] (:violations r)))
      (is (= {:expectations/total 2
              :expectations/passed 2
              :expectations/failed 0
              :expectations/not-evaluated 0}
             (:summary r))))))

(deftest test-expectation-summary-failure-counted
  (testing "A failing metric is counted as failed, others pass"
    (let [r (expectations/evaluate-expectations
             (result-with-metrics {:yield/positions-count 2 :yield/total-principal 999})
             {:metrics [{:name "yield/positions-count" :value 2}
                        {:name "yield/total-principal" :value 3000}]})]
      (is (= false (:ok? r)))
      (is (= 1 (count (:violations r))))
      (is (= :metric-violation (get-in (:violations r) [0 :type])))
      (is (= {:expectations/total 2
              :expectations/passed 1
              :expectations/failed 1
              :expectations/not-evaluated 0}
             (:summary r))))))

(deftest test-expectation-summary-missing-metric-not-evaluated
  (testing "Declared metric absent from result metrics is fail-closed and counted as not-evaluated"
    (let [r (expectations/evaluate-expectations
             (result-with-metrics {:yield/positions-count 2})
             {:metrics [{:name "yield/positions-count" :value 2}
                        {:name "yield/focus-principal" :value 1000}]})]
      (is (= false (:ok? r)))
      (is (= 1 (count (:violations r))))
      (is (= :metric-not-evaluated (get-in (:violations r) [0 :type])))
      (is (= "yield/focus-principal" (get-in (:violations r) [0 :name])))
      (is (= {:expectations/total 2
              :expectations/passed 1
              :expectations/failed 0
              :expectations/not-evaluated 1}
             (:summary r))))))

(deftest test-expectation-summary-no-expectations-block
  (testing "No expectations block produces an empty summary rather than an invented count"
    (let [r (expectations/evaluate-expectations
             (result-with-metrics {:yield/positions-count 2})
             nil)]
      (is (= true (:ok? r)))
      (is (= [] (:violations r)))
      (is (= {:expectations/total 0
              :expectations/passed 0
              :expectations/failed 0
              :expectations/not-evaluated 0}
             (:summary r))))))

;; ---------------------------------------------------------------------------
;; GS-00A: invariant-check status vocabulary
;; ---------------------------------------------------------------------------

(deftest test-statuses-are-reported-per-invariant
  (let [result {:metrics {:invariant-violations 1
                          :invariant-results {:a :pass :b :fail}}}
        r (expectations/evaluate-invariants result [:a :b :c])]
    (is (= {:a :passed :b :failed :c :not-evaluated} (:statuses r)))))

(deftest test-unrecognised-identity-is-unknown
  (testing "blank / nil identities are :unknown, never a vacuous pass"
    (doseq [bad [nil "" "  "]]
      (let [r (expectations/evaluate-invariants
               {:metrics {:invariant-violations 0 :invariant-results {}}} [bad])]
        (is (= false (:ok? r)))
        (is (= :unknown (get-in r [:violations 0 :status])))))))

(deftest test-name-outside-declared-checked-ids-is-unknown
  (testing "when the run reports which ids the adapter checked, a name outside that set is :unknown"
    (let [result {:invariant-status {:checked-ids #{:solvency}}
                  :metrics {:invariant-violations 0
                            :invariant-results {:solvency :pass}}}
          r (expectations/evaluate-invariants result [:solvency :solvnecy])]
      (is (= false (:ok? r)))
      (is (= {:solvency :passed :solvnecy :unknown} (:statuses r)))
      (is (= 1 (count (:violations r)))))))

(deftest test-inconclusive-and-evaluation-error-do-not-qualify
  (let [result {:metrics {:invariant-results {:a :inconclusive :b :evaluation-error}}}
        r (expectations/evaluate-invariants result [:a :b])]
    (is (= false (:ok? r)))
    (is (= {:a :inconclusive :b :evaluation-error} (:statuses r)))))

(deftest test-not-applicable-qualifies-only-where-requirement-permits
  (let [result {:metrics {:invariant-results {:a :not-applicable}}}]
    (testing "plain requirement: not-applicable does not qualify"
      (let [r (expectations/evaluate-invariants result [:a])]
        (is (= false (:ok? r)))
        (is (= :not-applicable (get-in r [:violations 0 :status])))))
    (testing "requirement that permits it: qualifies, status still reported"
      (let [r (expectations/evaluate-invariants
               result [{:invariant :a :permit-not-applicable? true}])]
        (is (= true (:ok? r)))
        (is (= {:a :not-applicable} (:statuses r)))))))

(deftest test-registered-yield-invariant-check-error-is-evaluation-error
  (let [inv-id (first (yield-inv/registered-ids))
        result {:metrics {:invariant-results {}}
                :trace [{:seq 0 :world {:yield/positions {}}}]}]
    (with-redefs [yield-inv/holds? (fn [_ _] (throw (ex-info "boom" {})))]
      (let [r (expectations/evaluate-invariants result [inv-id])]
        (is (= false (:ok? r)))
        (is (= :evaluation-error (get-in r [:violations 0 :status])))))))

(deftest test-empty-trace-does-not-establish-registered-invariant
  (let [inv-id (first (yield-inv/registered-ids))
        r (expectations/evaluate-invariants
           {:metrics {:invariant-results {}} :trace []} [inv-id])]
    (is (= false (:ok? r)))
    (is (= :not-evaluated (get-in r [:violations 0 :status])))))

(deftest test-summary-accounts-unevaluated-invariants-separately
  (let [r (expectations/evaluate-expectations
           {:metrics {:invariant-results {:a :pass :b :fail}}
            :trace []}
           {:invariants [:a :b :c]})]
    (is (= false (:ok? r)))
    (is (= {:expectations/total 3
            :expectations/passed 1
            :expectations/failed 1
            :expectations/not-evaluated 1}
           (:summary r)))))
