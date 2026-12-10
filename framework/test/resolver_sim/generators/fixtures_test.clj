(ns resolver-sim.generators.fixtures-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.generators.fixtures :as gf]
            [resolver-sim.protocols.sew :as sew]))

(def ^:private sew-agents
  [{:id "buyer" :strategy "honest" :address "0xBuyer"}
   {:id "seller" :strategy "honest" :address "0xSeller"}
   {:id "resolver" :role "resolver" :address "0xResolver"}])
(def ^:private sew-protocol-params
  {:resolver-fee-bps 50 :appeal-window-duration 60 :max-dispute-duration 3600
   :appeal-bond-protocol-fee-bps 0})

(deftest promote-batch-dry-run-returns-files-without-writing
  (let [res (gf/promote-batch! {:start-seed 1 :n 3 :max-steps 6 :profile :timeout-boundary :dry-run? true :protocol sew/protocol
                                :agents sew-agents :protocol-params sew-protocol-params})]
    (is (true? (:dry-run? res)))
    (is (integer? (:written res)))
    (is (vector? (:files res)))))
