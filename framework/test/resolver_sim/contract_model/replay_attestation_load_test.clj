(ns resolver-sim.contract-model.replay-attestation-load-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.protocols.counter :as counter]))

(def ^:private replay-source-path
  "framework/src/resolver_sim/contract_model/replay.clj")

(def ^:private counter-scenario
  {:scenario-id "replay-attestation-load"
   :schema-version "1.0"
   :initial-block-time 1000
   :agents [{:id "a" :address "0xA"}]
   :events [{:seq 0 :time 1000 :agent "a" :action "increment" :params {:by 1}}]})

(deftest replay-with-protocol-runs-without-loading-attestation-at-require-time
  (testing "replay-with-protocol returns a result map when finalization is skipped"
    (let [result (replay/replay-with-protocol counter/protocol counter-scenario
                                              {:skip-finalize true})]
      (is (map? result))
      (is (= :pass (:outcome result))))))

(deftest attestation-entry-points-resolve-on-demand
  (testing "the attestation path resolves lazily and fails loudly on demand"
    (is (fn? @(requiring-resolve 'resolver-sim.evidence.chain/finalize-and-attest!)))
    (is (some? (requiring-resolve 'resolver-sim.evidence.timestamping/*tsa-url*)))))

(deftest replay-source-has-no-eager-chain-require
  (testing "replay.clj no longer requires the chain or timestamping namespaces at load"
    (let [src (slurp replay-source-path)]
      (is (not (str/includes? src "[resolver-sim.evidence.chain :as chain]")))
      (is (not (str/includes? src "[resolver-sim.evidence.timestamping :as ts]"))))))
