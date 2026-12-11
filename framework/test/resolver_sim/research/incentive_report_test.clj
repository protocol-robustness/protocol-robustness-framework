(ns resolver-sim.research.incentive-report-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.benchmark.outcome-manifest :as outcome]
            [resolver-sim.research.incentive-report :as report]))

(defn- root [domain value]
  (ref/sha256-ref (canonical/domain-hash domain value)))

(defn- outcome-manifest [variation bond-root baseline]
  (outcome/build-manifest
   {:benchmark/content-root (root :research-benchmark-model :executed-content)
    :benchmark/model-root (root :research-benchmark-model :model)
    :benchmark/evaluation-policy-root (root :research-benchmark-model :evaluation)
    :execution/status :completed
    :execution/parameter-domain-root (root :research-benchmark-model :domain)
    :execution/sampling-policy-root (root :research-benchmark-model :sampling)
    :execution/generated-case-set-root (root :research-benchmark-model :cases)
    :execution/baseline baseline
    :execution/variation-roots {:policy/reward (root :research-benchmark-model :reward)
                                :policy/bond bond-root}}))

(deftest report-preserves-controlled-comparison-and-unknown-metrics
  (let [baseline-ref {:baseline/id :research/fixed-bond-no-bonus
                      :baseline/version 1 :baseline/type :baseline/policy
                      :baseline/root (root :research-benchmark-model :baseline)
                      :baseline/rationale "Original EAS fixed bond, no bonus policy"
                      :baseline/objective "Measure challenge deterrence and access"
                      :baseline/fixed-variables
                      {:policy/reward (root :research-benchmark-model :reward)}
                      :baseline/changed-variables [:policy/bond]
                      :baseline/measures [:measure/honest-payoff :measure/spam-rate]
                      :baseline/comparison-policy :comparison/controlled-variation}
        baseline (outcome-manifest :no-bond (root :research-benchmark-model :no-bond) baseline-ref)
        candidate (outcome-manifest :fixed-bond (root :research-benchmark-model :fixed-bond)
                                    baseline-ref)
        scope {:research-definition/root (root :research-definition :eas)
               :subject-roots [(root :research-definition :workload)]
               :case-axis/root (root :research-definition :cases)
               :measure-axis/root (root :research-definition :measures)
               :researcher-axis/root (root :research-definition :researchers)}
        left (merge scope {:research-analysis/root (root :research-analysis-comparison-v1 :baseline)
                           :analysis/coordinates {:measure/honest-payoff 12
                                                  :measure/spam-rate :missing}})
        right (merge scope {:research-analysis/root (root :research-analysis-comparison-v1 :candidate)
                            :analysis/coordinates {:measure/honest-payoff 9
                                                   :measure/spam-rate :missing}})
        result (report/build-report
                {:baseline baseline :candidate candidate
                 :baseline-analysis left :candidate-analysis right
                 :provenance {:source-revision "test-revision"
                              :workload-root (root :research-definition :workload)
                              :initial-state-root (root :research-definition :initial-state)
                              :policy-roots [(root :research-definition :policy-a)
                                             (root :research-definition :policy-b)]
                              :assumptions {:economics :synthetic}
                              :seed-schedule [7 19]
                              :measures [:measure/honest-payoff :measure/spam-rate
                                         :measure/coalition-payoff]}})]
    (is (= :controlled-variation (:comparison/scope result)))
    (is (= :different (get-in result [:comparison/metrics 0 :comparison/status])))
    (is (= :missing (get-in result [:comparison/metrics 1 :comparison/status])))
    (is (= :missing (get-in result [:comparison/metrics 2 :comparison/status])))
    (is (= :not-evaluated (:comparison/hypothesis-result result)))
    (is (ref/valid-sha256-ref? (:report/root result)))
    (is (= 1 (count (:comparison/observed-differences result))))
    (testing "the observed metric difference does not qualify the hypothesis"
      (is (not= :supported (:comparison/hypothesis-result result))))))
