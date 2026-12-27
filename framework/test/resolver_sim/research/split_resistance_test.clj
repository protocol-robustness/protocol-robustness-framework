(ns resolver-sim.research.split-resistance-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.research.split-resistance :as split]))

;; ---------------------------------------------------------------------------
;; Fixtures

(def ^:private example-input
  {:total 63 :weights [50 30 20] :split {:index 0 :parts [25 25]}})

(defn- check-of [input] (split/split-resistance-check input))

(defn- invalid? [result]
  (and (false? (:ok? result)) (seq (:errors result))))

(defn- hex-root? [x]
  (boolean (and (string? x) (re-matches #"[0-9a-f]{64}" x))))

;; ---------------------------------------------------------------------------
;; allocate

(deftest allocate-largest-remainder-test
  (testing "example 02 base and split allocations"
    (is (= {:ok? true :shares [31 19 13]} (split/allocate 63 [50 30 20])))
    (is (= {:ok? true :shares [16 16 19 12]} (split/allocate 63 [25 25 30 20]))))
  (testing "ties in the remainder go to the lower index"
    (is (= {:ok? true :shares [1 0]} (split/allocate 1 [1 1])))
    (is (= {:ok? true :shares [1 1 0]} (split/allocate 2 [1 1 1]))))
  (testing "exactly the leftover units are distributed"
    (is (= {:ok? true :shares [4 3 3]} (split/allocate 10 [1 1 1])))
    (is (= 63 (reduce + (:shares (split/allocate 63 [50 30 20]))))))
  (testing "zero weights are allowed when the sum is positive"
    (is (= {:ok? true :shares [3 0]} (split/allocate 3 [5 0])))))

(deftest allocate-rejects-invalid-input-test
  (testing "non-positive or non-integer total"
    (is (invalid? (split/allocate 0 [1 1])))
    (is (invalid? (split/allocate -5 [1 1])))
    (is (invalid? (split/allocate 63.0 [50 30 20])))
    (is (invalid? (split/allocate nil [50 30 20]))))
  (testing "empty, negative, zero-sum, non-integer and non-sequential weights"
    (is (= [:weights/empty] (:errors (split/allocate 63 []))))
    (is (invalid? (split/allocate 63 [50 -1 20])))
    (is (invalid? (split/allocate 63 [0 0])))
    (is (invalid? (split/allocate 63 [50.0 30 20])))
    (is (invalid? (split/allocate 63 :weights)))
    (is (invalid? (split/allocate 63 nil)))))

;; ---------------------------------------------------------------------------
;; Example 02

(deftest example-02-disproved-hypothesis-test
  (let [r (check-of example-input)]
    (is (true? (:ok? r)))
    (is (= [31 19 13] (:base r)))
    (is (= [16 16 19 12] (:split-shares r)))
    (is (= [32 19 12] (:merged r)) "Alice 31 -> 32, Carol 13 -> 12")
    (is (= [31 19 13] (:protected r)))
    (is (true? (:protected-equals-base? r)))
    (is (true? (:conserved? r)))
    (is (= 63 (reduce + (:base r)) (reduce + (:merged r)) (reduce + (:protected r))))
    (is (= {:identity 0 :base 31 :merged 32 :gain 1} (:counterexample r)))
    (is (= [{:identity 2 :base 13 :merged 12 :delta -1}] (:unsplit-shifts r)))
    (is (false? (:resistant? r)))
    (is (hex-root? (:finding/root r)))
    (is (= {:complete? true :hypothesis :refuted} (split/investigation-status r)))))

(deftest failure-control-aggregation-before-rounding-test
  (testing "protected allocation aggregates the split before rounding and matches base"
    (let [r (check-of example-input)]
      (is (true? (:protected-equals-base? r)))
      (is (not= (:merged r) (:base r)) "the naive split is not equal to base")
      (is (some? (:counterexample r)))))
  (testing "the protected allocation has no gain for the split identity"
    (let [r (check-of example-input)]
      (is (<= (get-in r [:protected 0]) (get-in r [:base 0]))))))

(deftest conserved-gaining-split-is-still-refuted-test
  (let [r (check-of example-input)]
    (is (true? (:conserved? r)))
    (is (= :refuted (:hypothesis (split/investigation-status r))))))

;; ---------------------------------------------------------------------------
;; No gain

(deftest no-gain-case-is-supported-test
  (testing "zero remainders: splitting the 50 identity moves nobody"
    (let [r (check-of {:total 60 :weights [50 30 20] :split {:index 0 :parts [25 25]}})]
      (is (= [30 18 12] (:base r)))
      (is (= (:base r) (:merged r)))
      (is (nil? (:counterexample r)))
      (is (= [] (:unsplit-shifts r)))
      (is (true? (:resistant? r)))
      (is (= {:complete? true :hypothesis :supported}
             (split/investigation-status r))))))

(deftest split-of-the-20-is-refuted-test
  (testing "the brief's 'split of the 20' example does not give supported at total 63"
    (let [r (check-of {:total 63 :weights [50 30 20] :split {:index 2 :parts [10 10]}})]
      (is (= [31 19 13] (:base r)))
      (is (= [32 19 12] (:merged r)))
      (is (= {:identity 0 :base 31 :merged 32 :gain 1} (:counterexample r)))
      (is (= :refuted (:hypothesis (split/investigation-status r)))))))

;; ---------------------------------------------------------------------------
;; Invalid splits and weights

(deftest invalid-split-and-weight-test
  (testing "parts must sum to the original weight"
    (let [r (check-of {:total 63 :weights [50 30 20] :split {:index 0 :parts [25 20]}})]
      (is (= {:ok? false :errors [:split/parts-sum-mismatch]} r))
      (is (= {:complete? false :hypothesis :inconclusive}
             (split/investigation-status r)))))
  (testing "zero weight is rejected"
    (is (= [:weights/zero]
           (:errors (check-of {:total 63 :weights [50 0 20]
                               :split {:index 2 :parts [10 10]}})))))
  (testing "zero or negative part, too few parts, bad index"
    (is (= [:split/non-positive-part]
           (:errors (check-of {:total 63 :weights [50 30 20]
                               :split {:index 0 :parts [0 50]}}))))
    (is (= [:split/too-few-parts]
           (:errors (check-of {:total 63 :weights [50 30 20]
                               :split {:index 0 :parts [50]}}))))
    (is (= [:split/index-out-of-range]
           (:errors (check-of {:total 63 :weights [50 30 20]
                               :split {:index 3 :parts [10 10]}})))))
  (testing "non-integer weight, part or total"
    (is (invalid? (check-of {:total 63 :weights [50.0 30 20]
                             :split {:index 0 :parts [25 25]}})))
    (is (invalid? (check-of {:total 63 :weights [50 30 20]
                             :split {:index 0 :parts [25.0 25]}})))
    (is (invalid? (check-of {:total 63.0 :weights [50 30 20]
                             :split {:index 0 :parts [25 25]}}))))
  (testing "non-map input does not throw"
    (is (invalid? (check-of nil)))
    (is (invalid? (check-of [:total 63])))))

;; ---------------------------------------------------------------------------
;; Conservation and status gates

(deftest non-conserving-allocation-is-never-complete-test
  (let [real @#'split/largest-remainder
        r (with-redefs-fn
            {#'split/largest-remainder
             (fn [total ws]
               (if (= 4 (count ws))
                 (vec (repeat (count ws) 0))
                 (real total ws)))}
            #(check-of example-input))]
    (is (false? (:conserved? r)))
    (is (false? (:resistant? r)) "merged zeros differ from base, no gain")
    (is (= {:complete? false :hypothesis :inconclusive}
           (split/investigation-status r)))))

(deftest investigation-status-gates-test
  (let [r (check-of example-input)]
    (is (= {:complete? false :hypothesis :refuted}
           (split/investigation-status (assoc r :conserved? false)))
        "a counterexample still refutes, but a non-conserving result is not complete")
    (is (= {:complete? false :hypothesis :inconclusive}
           (split/investigation-status (assoc r :protected-equals-base? false
                                              :counterexample nil))))
    (is (= {:complete? false :hypothesis :inconclusive}
           (split/investigation-status {:ok? false :errors [:x]})))
    (is (= {:complete? true :hypothesis :supported}
           (split/investigation-status
            (check-of {:total 60 :weights [50 30 20] :split {:index 0 :parts [25 25]}}))))))

;; ---------------------------------------------------------------------------
;; Root and determinism

(deftest finding-root-determinism-test
  (let [r1 (check-of example-input)
        r2 (check-of example-input)]
    (is (= (:finding/root r1) (:finding/root r2)))
    (is (hex-root? (:finding/root r1))))
  (testing "root does not depend on key order or list versus vector"
    (let [reversed (into {} (reverse (seq example-input)))
          listed (assoc example-input :weights (list 50 30 20))]
      (is (= (:finding/root (check-of example-input))
             (:finding/root (check-of reversed))
             (:finding/root (check-of listed))))))
  (testing "evaluation order does not change results"
    (let [a (check-of example-input)
          _ (split/allocate 63 [50 30 20])
          _ (check-of {:total 60 :weights [50 30 20] :split {:index 0 :parts [25 25]}})
          b (check-of example-input)]
      (is (= a b))))
  (testing "root changes when an input changes"
    (let [root (:finding/root (check-of example-input))]
      (is (not= root (:finding/root (check-of (assoc example-input :total 64)))))
      (is (not= root (:finding/root
                      (check-of (assoc-in example-input [:split :parts] [24 26])))))
      (is (not= root (:finding/root
                      (check-of (assoc example-input :weights [51 30 20]
                                       :split {:index 0 :parts [26 25]})))))))
  (testing "root is absent from the body it commits to"
    (let [r (check-of example-input)]
      (is (contains? r :finding/root))
      (is (not= r (dissoc r :finding/root))))))
