(ns resolver-sim.research.execution-manifest-checkpoint-coverage-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.protocols.dummy :as dummy]
            [resolver-sim.research.execution-manifest :as manifest]))

(defn- root [character]
  (str "sha256:" (apply str (repeat 64 character))))

(defn- checkpoint-manifest [required-boundaries]
  (manifest/build-manifest
   {:research-definition/root (root "a")
    :derived {:case-axis/root (root "b")
              :measure-axis/root (root "c")}
    :research-definition {:research/cases
                          [{:case/id :case/one :case/parameters {}}]}}
   {:policy-subject-roots [(root "d")]
    :case-workloads {:case/one {:workload/root (root "e")
                                :expected/root (root "f")}}
    :repeats [{:execution/repeat-id 0
               :execution/fixture-id :fixture/checkpoint-coverage}]
    :checkpoint/required-boundaries required-boundaries}))

(deftest frozen-manifest-requirements-detect-selective-checkpoint-publication
  (let [required-boundary {:event/seq 0 :event/action "required-choice"}
        execution-manifest (checkpoint-manifest [required-boundary])
        scenario {:scenario-id "manifest-checkpoint-coverage"
                  :schema-version "1.0"
                  :initial-block-time 1000
                  :agents [{:id "a" :address "0xA"}]
                  :events [{:seq 0 :time 1000 :agent "a" :action "required-choice"
                            :params {}}
                           {:seq 1 :time 1001 :agent "a" :action "published-choice"
                            :params {}}]}
        replay-result
        (replay/replay-with-protocol
         dummy/protocol scenario
         {:flags (merge (manifest/replay-checkpoint-flags execution-manifest)
                        {:world-checkpoint-policy :decision-nodes-only
                         :world-checkpoint-actions ["published-choice"]})})
        coverage (manifest/validate-replay-checkpoint-coverage
                  execution-manifest replay-result)
        complete-result
        (replay/replay-with-protocol
         dummy/protocol scenario
         {:flags (manifest/replay-checkpoint-flags execution-manifest)})
        complete-coverage (manifest/validate-replay-checkpoint-coverage
                           execution-manifest complete-result)
        simple-result
        (replay/replay-with-protocol
         dummy/protocol scenario
         {:profile :replay/simple
          :flags (manifest/replay-checkpoint-flags execution-manifest)})
        simple-coverage (manifest/validate-replay-checkpoint-coverage
                         execution-manifest simple-result)]
    (is (:valid? (manifest/validate-manifest execution-manifest)))
    (is (= :pass (:outcome replay-result)))
    (is (some #{:research-execution-manifest/required-checkpoint-omitted}
              (:errors coverage)))
    (is (= [required-boundary] (:missing-boundaries coverage)))
    (is (:valid? complete-coverage))
    (is (= [required-boundary]
           (get-in simple-result [:checkpoint/coverage :missing-boundaries])))
    (is (not (:valid? simple-coverage)))))
