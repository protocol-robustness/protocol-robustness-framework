(ns resolver-sim.scenario.yield-expectations-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.io.scenarios :as scenario-io]
            [resolver-sim.scenario.normalize :as normalize]
            [resolver-sim.scenario.yield-scenario-lint :as lint]))

;; PRF-owned yield-v1 scenario with a configured negative-yield failure mode
;; and yield-stress assertions. It is not tagged in the file, so the tag is
;; overlaid below; without the overlay the lint is vacuous.
(def ^:private negative-yield-scenarios
  ["evaluation/scenarios/edn/yield/Y02_negative-yield-mtm.edn"])

(defn- load-normalized [path]
  (-> path scenario-io/load-scenario-file normalize/normalize-scenario))

(defn- tagged [scenario]
  (assoc scenario :threat-tags ["negative-yield"]))

(defn- issue-types [scenario]
  (set (map :type (lint/lint-negative-yield-scenario scenario))))

(deftest negative-yield-scenario-structure
  (doseq [path negative-yield-scenarios]
    (testing path
      (let [scenario (tagged (load-normalized path))
            issues (lint/lint-negative-yield-scenario scenario)]
        (is (lint/negative-yield-tagged? scenario) "overlay must make the lint non-vacuous")
        (is (empty? issues)
            (str "lint for " path ": " (pr-str issues)))))))

(deftest negative-yield-lint-negative-controls
  (let [scenario (tagged (load-normalized (first negative-yield-scenarios)))]
    (testing "removing the set-yield-risk event drops the failure-mode config"
      (is (= #{:missing-negative-yield-config}
             (issue-types (update scenario :events
                                  (fn [evs] (vec (remove #(= "set-yield-risk" (name (:action %))) evs))))))))
    (testing "removing the stress assertions is flagged"
      (is (= #{:missing-yield-stress-assertion}
             (issue-types (update scenario :expectations dissoc :step-terminal :metrics)))))))
