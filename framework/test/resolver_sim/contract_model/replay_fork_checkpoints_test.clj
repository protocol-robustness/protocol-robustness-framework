(ns resolver-sim.contract-model.replay-fork-checkpoints-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.protocols.sew :as sew]
            [resolver-sim.protocols.dummy :as dummy]
            [resolver-sim.evidence.chain :as chain]
            [resolver-sim.io.scenarios :as scen-io]))

(deftest world-checkpoints-include-replay-complete-state
  (let [scenario (scen-io/load-scenario-file "evaluation/scenarios/edn/S64_replay-event-id-dedupe.edn")
        result   (replay/replay-with-protocol sew/protocol scenario
                                              {:flags {:world-checkpoint-policy :retain-all}})
        cp       (get-in result [:world-checkpoints 3])]
    (is (= :pass (:outcome result)))
    (is (map? cp))
    (is (contains? cp :pending-settlements))
    (is (contains? cp :module-snapshots))
    (is (true? (get-in cp [:pending-settlements 0 :exists])))))

(deftest default-checkpoint-policy-retains-decision-nodes-only
  (let [scenario (scen-io/load-scenario-file "evaluation/scenarios/edn/S64_replay-event-id-dedupe.edn")
        result   (replay/replay-with-protocol sew/protocol scenario)
        cps      (:world-checkpoints result)]
    (is (= :pass (:outcome result)))
    (is (= #{1 2 3} (set (keys cps))))
    (is (not (contains? cps 0)))
    (is (not (contains? cps 4)))
    (is (not (contains? cps 5)))))

(deftest trace-entry->replay-event-strips-trace-metadata
  (let [entry {:seq 3 :time 1120 :agent "buyer" :action "challenge_resolution"
               :params {:workflow-id 0 :event-id "evt-1"}
               :world {:block-time 1120}
               :result :ok
               :error nil}
        event  (replay/trace-entry->replay-event entry)]
    (is (= {:seq 3 :time 1120 :agent "buyer" :action "challenge_resolution"
            :params {:workflow-id 0 :event-id "evt-1"}}
           event))
    (is (not (contains? event :world)))
    (is (not (contains? event :result)))))

(deftest custom-decision-action-policy-retains-only-declared-boundaries
  (let [scenario {:scenario-id "custom-checkpoint-policy"
                  :schema-version "1.0"
                  :initial-block-time 1000
                  :agents [{:id "a" :address "0xA"}]
                  :events [{:seq 0 :time 1000 :agent "a" :action "ordinary"
                            :params {}}
                           {:seq 1 :time 1001 :agent "a" :action "strategic-choice"
                            :params {}}
                           {:seq 2 :time 1002 :agent "a" :action "ordinary"
                            :params {}}]}
        result (replay/replay-with-protocol
                dummy/protocol scenario
                {:flags {:world-checkpoint-policy :decision-nodes-only
                         :world-checkpoint-actions ["strategic-choice"]}})]
    (is (= :pass (:outcome result)))
    (is (= [1] (vec (sort (keys (:world-checkpoints result))))))))

(deftest declared-checkpoint-coverage-detects-selective-publication
  (let [scenario {:scenario-id "selective-checkpoint-publication"
                  :schema-version "1.0"
                  :initial-block-time 1000
                  :agents [{:id "a" :address "0xA"}]
                  :events [{:seq 0 :time 1000 :agent "a" :action "required-choice"
                            :params {}}
                           {:seq 1 :time 1001 :agent "a" :action "published-choice"
                            :params {}}]}
        result (replay/replay-with-protocol
                dummy/protocol scenario
                {:flags {:world-checkpoint-policy :decision-nodes-only
                         :world-checkpoint-actions ["published-choice"]
                         :required-world-checkpoint-boundaries
                         [{:event/seq 0 :event/action "required-choice"}]}})]
    (is (= :pass (:outcome result)))
    (is (= [1] (vec (sort (keys (:world-checkpoints result))))))
    (is (= {:required-boundaries [{:event/seq 0 :event/action "required-choice"}]
            :evidenced-boundaries []
            :missing-boundaries [{:event/seq 0 :event/action "required-choice"}]
            :complete? false}
           (:checkpoint/coverage result)))))

(deftest mandatory-checkpoint-evidence-prevents-completion-when-boundary-missing
  (let [scenario {:scenario-id "missing-required-checkpoint-evidence"
                  :schema-version "1.0"
                  :initial-block-time 1000
                  :agents [{:id "a" :address "0xA"}]
                  :events [{:seq 0 :time 1000 :agent "a" :action "strategic-choice"
                            :params {}}]}
        result (replay/replay-with-protocol
                dummy/protocol scenario
                {:flags {:world-checkpoint-policy :omit
                         :world-checkpoint-actions ["strategic-choice"]
                         :require-checkpoint-evidence? true}})]
    (is (= :invalid (:outcome result)))
    (is (= :required-checkpoint-evidence-disabled-by-policy
           (:halt-reason result)))
    (is (empty? (:trace result)))))

(deftest mandatory-checkpoint-evidence-registration-failure-prevents-completion
  (let [scenario {:scenario-id "failed-required-checkpoint-evidence"
                  :schema-version "1.0"
                  :initial-block-time 1000
                  :agents [{:id "a" :address "0xA"}]
                  :events [{:seq 0 :time 1000 :agent "a" :action "strategic-choice"
                            :params {}}]}
        error (try
                (with-redefs [chain/register-evidence! (fn [_] nil)]
                  (replay/replay-with-protocol
                   dummy/protocol scenario
                   {:flags {:world-checkpoint-policy :retain-all
                            :world-checkpoint-actions ["strategic-choice"]
                            :require-checkpoint-evidence? true}}))
                nil
                (catch clojure.lang.ExceptionInfo error error))]
    (is (instance? clojure.lang.ExceptionInfo error))
    (is (= :required-checkpoint-evidence-failed (:reason (ex-data error))))))
