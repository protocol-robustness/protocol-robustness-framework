(ns resolver-sim.scenario.prf-reference-runner-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.yield.invariants :as yield-invariants]
            [scripts.run-prf-reference-scenarios :as sut]))

(def scenario-ids
  ["Y01_vault-shared-liquidity"
   "Y05_auto-generated-shortfall"
   "Y07_adversarial-shortfall-exploit"
   "Y10_shared-pool-largest-remainder-pro-rata"])

(def manifest
  {:suite/id "prf-reference-v1"
   :scenarios (mapv (fn [scenario-id]
                      {:simulator/scenario-path (str "scenarios/edn/" scenario-id ".edn")
                       :invariant-ids ["yield-position-consistency"]
                       :invariants-passed 1})
                    scenario-ids)})

(defn- entry [scenario-id]
  {:scenario-id scenario-id
   :outcome :pass
   :pass? true
   :checks {:expectations {:ok? true
                           :summary {:expectations/total 1
                                     :expectations/passed 1
                                     :expectations/failed 0
                                     :expectations/not-evaluated 0}}}
   :replay-result {:scenario-id scenario-id :world {}}})

(defn- complete-summary [entries]
  {:total 4 :passed 4 :failed 0 :ok? true :results entries})

(deftest exact-scenario-coverage-is-required
  (is (thrown? clojure.lang.ExceptionInfo
               (sut/assert-qualified! manifest
                                      (complete-summary (mapv entry (butlast scenario-ids)))))))

(deftest yield-reference-suite-requires-thirteen-scenarios
  (is (thrown? clojure.lang.ExceptionInfo
               (sut/assert-qualified! (assoc manifest :suite/id "yield-reference-v1")
                                      (complete-summary (mapv entry scenario-ids))))))

(deftest successful-expectations-are-required
  (let [entries (mapv entry scenario-ids)
        failing (assoc-in entries [0 :checks :expectations :summary :expectations/passed] 0)]
    (is (thrown? clojure.lang.ExceptionInfo
                 (sut/assert-qualified! manifest (complete-summary failing))))))

(deftest failed-invariants-are-rejected
  (with-redefs [yield-invariants/run-invariants
                (fn [_ _] {:yield/position-consistency
                           {:holds? false :violations [:synthetic-failure]}})]
    (is (thrown? clojure.lang.ExceptionInfo
                 (sut/assert-qualified! manifest
                                        (complete-summary (mapv entry scenario-ids)))))))
