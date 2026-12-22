(ns resolver-sim.researcher.evidence
  "Run summaries, artifact roots and replay for researcher artifacts.

   A researcher artifact binds a scenario to the summary of one simulation
   run. The summary is the only thing this namespace records: execution
   status, qualification status and checks, persistence and attestation. It
   is derived from `resolver-sim.scenario.simulate/simulate` and never
   re-implements it.

   Roots:
     scenario root  = domain-hash \"PRF_RESEARCHER_SCENARIO_V1\" of the scenario
     summary root   = domain-hash \"PRF_RESEARCHER_RUN_SUMMARY_V1\" of the summary
     artifact root  = domain-hash \"PRF_RESEARCHER_ARTIFACT_V1\"
                      of {:scenario scenario-root :summary summary-root}

   Replay (`replay`) re-runs the scenario through the adapter named by the
   artifact and returns a fresh summary. Determinism is inherited from
   `simulate`: the same adapter and scenario give the same summary."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.scenario.simulate :as simulate]))

(defn run-summary
  "Summarise a `simulate` result: what happened, what was qualified, and the
   evidence the run carries. Only these fields are hashed."
  [sim-result]
  {:execution-status (get-in sim-result [:execution :status])
   :qualification (get-in sim-result [:qualification :status])
   :checks (get-in sim-result [:qualification :checks])
   :persistence (get-in sim-result [:execution :evidence :persistence])
   :attestation (get-in sim-result [:execution :evidence :attestation])})

(defn summary-root [summary]
  (canonical/domain-hash "PRF_RESEARCHER_RUN_SUMMARY_V1" summary))

(defn scenario-root [scenario]
  (canonical/domain-hash "PRF_RESEARCHER_SCENARIO_V1" scenario))

(defn artifact-root
  "Root of an artifact given its scenario root and its run summary."
  [scenario-root summary]
  (canonical/domain-hash "PRF_RESEARCHER_ARTIFACT_V1"
                         {:scenario scenario-root
                          :summary (summary-root summary)}))

(defn replay
  "Re-run the artifact's scenario through the adapter named by
   :artifact/adapter-id (looked up in `adapters`) and return the fresh run
   summary. Returns nil when the adapter is not registered."
  [artifact adapters]
  (when-let [adapter (get adapters (:artifact/adapter-id artifact))]
    (run-summary (simulate/simulate adapter (:artifact/scenario artifact)))))
