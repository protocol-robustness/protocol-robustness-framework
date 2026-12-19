(ns resolver-sim.contract-model.replay.run-scope-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.contract-model.replay.run-scope :as scope]
            [resolver-sim.protocols.counter :as counter]
            [resolver-sim.scenario.simulate :as simulate]))

(deftest a-scope-with-forbidden-short-circuits-loads-the-monitor-and-is-empty
  (is (= [] (scope/call-with-run-scope #{:recoverable-liquidity-cap}
                                       (fn [] (scope/risk-events)))))
  (is (some? (find-ns 'resolver-sim.yield.risk-monitor))
      "a run that forbids short circuits cannot pass because the monitor was not loaded"))

(deftest a-scope-without-forbidden-short-circuits-returns-the-body-value
  (is (= :value (scope/call-with-run-scope nil (fn [] :value))))
  (is (= :value (scope/with-run-scope #{} :value))))

(deftest a-run-forbidding-short-circuits-still-replays-a-non-yield-protocol
  (let [result (simulate/simulate
                counter/protocol
                {:scenario-id "scope-counter" :schema-version "1.0" :initial-block-time 1000
                 :agents [{:id "a" :address "0xA"}]
                 :protocol-params {}
                 :events [{:seq 0 :time 1000 :agent "a" :action "increment" :params {:by 1}}]}
                {:flags {:fail-on-short-circuits #{:recoverable-liquidity-cap}}})]
    (is (= :completed (get-in result [:execution :status])))))
