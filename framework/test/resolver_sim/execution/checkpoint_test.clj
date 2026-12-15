(ns resolver-sim.execution.checkpoint-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.execution.api :as execution]))

(defn- root [character]
  (str "sha256:" (apply str (repeat 64 character))))

(def manifest-root (root "a"))
(def starting-basis-root (root "b"))
(def state-root (root "c"))
(def fence-root (root "d"))
(def dependency-root (root "e"))

(defn- checkpoint-binding
  ([] (checkpoint-binding manifest-root))
  ([bound-manifest-root]
   (execution/build-checkpoint-binding
    {:manifest-root bound-manifest-root
     :starting-basis-root starting-basis-root
     :state-root state-root
     :generation 1
     :fence-root fence-root
     :dependencies {:researcher-incentive/obligation dependency-root}})))

(deftest checkpoint-binding-is-canonical-and-tamper-evident
  (let [checkpoint-binding* (checkpoint-binding)
        changed (update checkpoint-binding* :checkpoint/generation inc)]
    (is (:valid? (execution/validate-checkpoint-binding checkpoint-binding*)))
    (is (= (sorted-map :researcher-incentive/obligation dependency-root)
           (:checkpoint/dependencies checkpoint-binding*)))
    (is (false? (:valid? (execution/validate-checkpoint-binding changed))))))

(deftest recovery-receipt-retains-work-authority-and-rejections
  (let [work-completed (root "f")
        work-conflicted (root "1")
        work-outstanding (root "2")
        result-completed (root "3")
        result-rejected (root "4")
        next-fence-root (root "5")
        inventory-root (root "6")
        receipt (execution/build-recovery-receipt
                 (root "7") (checkpoint-binding)
                 {:completed-results [{:execution/work-root work-completed
                                       :execution/result-root result-completed}]
                  :rejected-results [{:execution/work-root work-conflicted
                                      :execution/result-root result-rejected
                                      :recovery/rejection-reason :result-conflict}]
                  :outstanding-work-roots [work-outstanding]
                  :conflicting-work-roots [work-conflicted]
                  :reexecuted-work-roots [work-outstanding]
                  :recovery-generation 2
                  :recovery-fence-root next-fence-root
                  :result-inventory-root inventory-root})
        overlapping-body (update receipt :recovery/outstanding-work-roots
                                 conj work-completed)
        overlapping (assoc overlapping-body :execution/recovery-receipt-root
                           (execution/recovery-receipt-root overlapping-body))]
    (is (:valid? (execution/validate-recovery-receipt receipt)))
    (is (= :contested (:recovery/outcome receipt)))
    (is (= [work-outstanding] (:recovery/reexecuted-work-roots receipt)))
    (is (= inventory-root (:recovery/result-inventory-root receipt)))
    (is (false? (:valid? (execution/validate-recovery-receipt overlapping))))))

(deftest recovery-requires-frozen-semantics-and-monotonic-authority
  (let [checkpoint-binding* (checkpoint-binding)
        current {:manifest-root manifest-root
                 :starting-basis-root starting-basis-root
                 :state-root state-root
                 :generation 2
                 :fence-root (root "8")
                 :dependencies (:checkpoint/dependencies checkpoint-binding*)}]
    (is (execution/recovery-compatible? checkpoint-binding* current))
    (is (false? (execution/recovery-compatible?
                 checkpoint-binding* (assoc current :generation 0))))
    (is (false? (execution/recovery-compatible?
                 checkpoint-binding* (assoc current :generation 1))))
    (is (false? (execution/recovery-compatible?
                 checkpoint-binding* (assoc current :manifest-root (root "9")))))))

(deftest execution-comparison-preserves-conflicts-and-scope-mismatches
  (let [work-root (root "f")
        baseline {:execution/checkpoint-root (root "1")
                  :execution/checkpoint-binding (checkpoint-binding)
                  :execution/work-projection
                  [{:execution/work-root work-root
                    :execution/work-status :complete
                    :execution/result-root (root "2")}]}
        changed-result (-> baseline
                           (assoc :execution/checkpoint-root (root "3"))
                           (assoc-in [:execution/work-projection 0 :execution/result-root]
                                     (root "4")))
        changed-scope (-> baseline
                          (assoc :execution/checkpoint-root (root "5"))
                          (assoc :execution/checkpoint-binding (checkpoint-binding (root "6"))))
        same-root-substitution (assoc-in baseline
                                         [:execution/work-projection 0 :execution/result-root]
                                         (root "7"))]
    (testing "different results for the same compatible work remain a conflict"
      (is (= :conflicting
             (:comparison/outcome (execution/compare-executions baseline changed-result))))
      (is (= :comparable
             (:comparison/status (execution/compare-executions baseline changed-result)))))
    (testing "different manifests are reported as incompatible scope"
      (is (= :incompatible-scope
             (:comparison/outcome (execution/compare-executions baseline changed-scope)))))
    (testing "one checkpoint root cannot name two projections"
      (is (= :invalid
             (:comparison/outcome
              (execution/compare-executions baseline same-root-substitution)))))))
