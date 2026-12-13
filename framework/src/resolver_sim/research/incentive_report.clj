(ns resolver-sim.research.incentive-report
  "Readable, rooted comparison assembly over existing benchmark outcome and
   analysis artifacts. This module does not create a second reporter or
   qualify incentive hypotheses."
  (:require [resolver-sim.benchmark.outcome-manifest :as outcome]
            [resolver-sim.benchmark.research-analysis-comparison :as analysis]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]))

(def schema "research-incentive-comparison-report.v1")

(defn- root? [value] (ref/valid-sha256-ref? value))

(defn build-report
  "Assemble a reproducible baseline/candidate report from existing rooted
   outcomes and coordinate analyses.

  Required provenance identifies the source revision, shared workload and
  initial state, both policy roots, assumptions, seed schedule and measures.
  Missing or incomparable measures remain explicit in the analysis output.
  An observed difference is not promoted into a hypothesis verdict."
  [{:keys [model baseline candidate baseline-analysis candidate-analysis provenance
           hypothesis-result]}]
  (let [{:keys [source-revision workload-root initial-state-root policy-roots
                policy-variable sampling-policy-root assumptions seed-schedule measures]} provenance
        metadata-valid? (and (string? source-revision) (seq source-revision)
                             (root? workload-root) (root? initial-state-root)
                             (= 2 (count policy-roots))
                             (every? root? policy-roots)
                             (map? assumptions) (vector? seed-schedule)
                             (seq seed-schedule) (every? integer? seed-schedule)
                             (vector? measures) (seq measures)
                             (every? keyword? measures)
                             (= (count measures) (count (distinct measures))))]
    (when-not (and (outcome/manifest-valid? baseline)
                   (outcome/manifest-valid? candidate)
                   metadata-valid?)
      (throw (ex-info "Research incentive comparison is missing valid rooted inputs"
                      {:baseline-valid? (outcome/manifest-valid? baseline)
                       :candidate-valid? (outcome/manifest-valid? candidate)
                       :provenance-valid? metadata-valid?})))
    (let [baseline-model-check (when model
                                 (outcome/validate-manifest-against-model baseline model))
          candidate-model-check (when model
                                  (outcome/validate-manifest-against-model candidate model))
          variation-policies [(get-in baseline [:execution/variation-roots policy-variable])
                               (get-in candidate [:execution/variation-roots policy-variable])]
          provenance-bindings
          {:baseline-model-valid? (true? (:valid? baseline-model-check))
           :candidate-model-valid? (true? (:valid? candidate-model-check))
           :shared-workload? (and (= workload-root (:benchmark/content-root baseline))
                                  (= workload-root (:benchmark/content-root candidate)))
           :shared-initial-state? (and (root? (:execution/model-instance-root baseline))
                                       (= initial-state-root
                                          (:execution/model-instance-root baseline))
                                       (= initial-state-root
                                          (:execution/model-instance-root candidate)))
           :policy-roots-match? (and (keyword? policy-variable)
                                     (= (vec policy-roots) variation-policies)
                                     (every? root? variation-policies))
           :sampling-policy-match? (and (root? sampling-policy-root)
                                        (= sampling-policy-root
                                           (:execution/sampling-policy-root baseline))
                                        (= sampling-policy-root
                                           (:execution/sampling-policy-root candidate)))}
          provenance-bound? (every? true? (vals provenance-bindings))
          scope (outcome/classify-outcome-compatibility baseline candidate)
          metric-comparison (analysis/compare-analyses baseline-analysis candidate-analysis)
          computed (into {} (map (juxt :coordinate identity)
                                 (:comparison/output metric-comparison)))
          metric-rows (mapv (fn [measure]
                              (or (get computed measure)
                                  {:coordinate measure :left/value :missing
                                   :right/value :missing :comparison/status :missing}))
                            measures)
          body {:report/schema schema
                :report/status (if provenance-bound? :outcomes-bound :incomplete)
                :comparison/scope scope
                :comparison/provenance-bindings provenance-bindings
                :comparison/baseline {:outcome-root (:benchmark-outcome/hash baseline)
                                      :analysis-root (:research-analysis/root baseline-analysis)}
                :comparison/candidate {:outcome-root (:benchmark-outcome/hash candidate)
                                       :analysis-root (:research-analysis/root candidate-analysis)}
                :comparison/provenance
                {:source-revision source-revision :workload-root workload-root
                 :initial-state-root initial-state-root :policy-roots (vec policy-roots)
                 :assumptions assumptions :seed-schedule seed-schedule :measures measures}
                :comparison/metrics metric-rows
                :comparison/observed-differences
                (vec (filter #(= :different (:comparison/status %)) metric-rows))
                :comparison/hypothesis-result (or hypothesis-result :not-evaluated)
                :report/limitations
                (cond-> [:bounded-workload :modeled-economics
                         :no-external-identity-qualification
                         :no-universal-incentive-compatibility-claim
                         :analysis-roots-not-recomputed-by-this-reporter
                         :source-revision-is-caller-declared
                         :seed-schedule-is-not-reconstructed-from-sampling-policy]
                  (not provenance-bound?) (conj :provenance-not-fully-bound-to-outcomes))}]
      (assoc body :report/root
             (ref/sha256-ref
              (canonical/domain-hash :research-analysis-comparison-v1 body))))))

