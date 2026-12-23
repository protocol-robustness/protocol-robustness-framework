(ns resolver-sim.sew.phase-z-scenarios-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.contract-model.sew-operation-resolution :as operation-resolution]
            [resolver-sim.protocols.sew :as sew]
            [resolver-sim.sew.phase-z-scenarios :as z]))

(deftest phase-z-5-cascade-liveness-auto-cancels-all-three
  (testing "auto_cancel_disputed eligibility is per-workflow timestamp"
    (let [scenario (operation-resolution/selected-scenario z/scenario-z5-cascade-liveness)
          {:keys [result scored-result] :as run}
          (z/run-and-score sew/protocol scenario)
          r result
          results (mapv (juxt :seq :action :result :error) (:trace r))]
      (is (= scenario (:scenario run)))
      (is (map? scored-result))
      (is (= :pass (:outcome r)) (pr-str results))
      (is (every? (fn [e] (not= :dispute-timeout-not-exceeded (:error e))) (:trace r))
          "No workflow should revert due to timeout not exceeded"))))

