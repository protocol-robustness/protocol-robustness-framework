(ns resolver-sim.sim.determinism-test
  "Proves that replay is idempotent for the same trace across consecutive runs.

   A determinism failure here means the replay engine has a non-deterministic
   code path (e.g. unordered map iteration, mutable state, time-dependent logic).
   All golden reports depend on this property holding.

   The Sew all-invariants suite determinism check lives in the Sew integration
   tests."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.evidence.chain :as chain]
            [resolver-sim.io.scenarios :as sc]
            [resolver-sim.protocols.yield :as yield]
            [resolver-sim.scenario.normalize :as norm]))

(deftest replay-idempotent-same-trace-works
  (testing "replay-idempotent-same-trace? confirms determinism for a single scenario"
    (binding [chain/*allow-dirty* true]
      (let [scenario (-> "evaluation/scenarios/edn/Y06_multi-party-pro-rata-shortfall.edn"
                         sc/load-scenario-file
                         norm/normalize-scenario)
            result (replay/replay-idempotent-same-trace? yield/protocol scenario)]
        (is (true? (:idempotent? result))
            (str "Scenario replays are not idempotent — replay engine has a non-deterministic code path"))
        (is (= (:outcome (:first result)) (:outcome (:second result)))
            "Outcomes match")
        (is (= (:halt-reason (:first result)) (:halt-reason (:second result)))
            "Halt reasons match")
        (is (= (:events-processed (:first result)) (:events-processed (:second result)))
            "Events processed counts match")
        (is (pos? (:events-processed (:first result)))
            "Replay processed events (non-vacuous idempotence check)")))))
