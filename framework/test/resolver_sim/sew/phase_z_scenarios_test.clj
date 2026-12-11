(ns resolver-sim.sew.phase-z-scenarios-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.protocols.sew :as sew]
            [resolver-sim.sew.phase-z-scenarios :as z]))

(deftest phase-z-5-cascade-liveness-auto-cancels-all-three
  (testing "auto_cancel_disputed eligibility is per-workflow timestamp"
    (let [{:keys [result scored-result] :as run}
          (z/run-and-score sew/protocol z/scenario-z5-cascade-liveness)
          r result
          results (mapv (juxt :seq :action :result :error) (:trace r))]
      (is (= z/scenario-z5-cascade-liveness (:scenario run)))
      (is (map? scored-result))
      (is (= :pass (:outcome r)) (pr-str results))
      (is (every? (fn [e] (not= :dispute-timeout-not-exceeded (:error e))) (:trace r))
          "No workflow should revert due to timeout not exceeded"))))

