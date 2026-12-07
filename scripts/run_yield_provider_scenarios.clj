(ns scripts.run-yield-provider-scenarios
  "Run the PRF-owned standalone yield provider scenario suite."
  (:require [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.io.scenarios :as scenario-io]
            [resolver-sim.scenario.normalize :as normalize]
            [resolver-sim.scenario.report :as report]
            [resolver-sim.scenario.runner :as runner]
            [resolver-sim.scenario.suites :as suites]))

(def suite-id :yield-provider-scenarios)

(defn- scenario-entry [path]
  (let [scenario (-> path scenario-io/load-scenario-file normalize/normalize-scenario)]
    {:name (:scenario-id scenario)
     :scenario scenario
     :source :registry}))

(defn -main [& _]
  (let [paths (suites/suite-paths suite-id)
        entries (mapv scenario-entry paths)
        summary (runner/run-collection
                 {:entries entries
                  :replay-fn replay/replay-yield-scenario}
                 {:suite-id suite-id})
        exit-code (report/print-report
                   summary
                   {:title "Yield provider scenarios"})]
    (System/exit exit-code)))
