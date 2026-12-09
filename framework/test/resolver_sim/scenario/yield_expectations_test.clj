(ns resolver-sim.scenario.yield-expectations-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.io.scenarios :as scenario-io]
            [resolver-sim.scenario.normalize :as normalize]
            [resolver-sim.scenario.yield-scenario-lint :as lint]))

(def ^:private negative-yield-scenarios
  ["evaluation/scenarios/edn/S108_negative-yield-mild.edn"
   "evaluation/scenarios/edn/S103_negative-yield-shortfall-cascade.edn"
   "evaluation/scenarios/edn/S78_yield-negative-yield-release-path.edn"
   "evaluation/scenarios/edn/S79_yield-negative-yield-dispute-refund-path.edn"
   "evaluation/scenarios/edn/S109_negative-yield-severe-repair.edn"])

(defn- load-normalized [path]
  (-> path scenario-io/load-scenario-file normalize/normalize-scenario))

(deftest negative-yield-scenario-structure
  (doseq [path negative-yield-scenarios]
    (testing path
      (let [scenario (load-normalized path)
            issues (lint/lint-negative-yield-scenario scenario)]
        (is (empty? issues)
            (str "lint for " path ": " (pr-str issues)))))))
