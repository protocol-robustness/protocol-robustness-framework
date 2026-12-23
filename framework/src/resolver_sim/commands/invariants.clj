(ns resolver-sim.commands.invariants
  "Run the full protocol invariant suite.
   Invoked by `prf.jar run-invariants`."

  (:require [resolver-sim.capability :as cap]))

(defn run
  "Run the full invariant registry suite for the given protocol.
   Options:
     :protocol  — explicit protocol id
     :json?     — when true, output as JSON"
  [{:keys [protocol json?]}]
  (when-not (and (string? protocol) (not-empty protocol))
    (throw (ex-info "run-invariants requires an explicit --protocol ID"
                    {:reason :invariants/protocol-required})))
  (let [runner-opts (cond-> {:protocol protocol}
                      json? (assoc :report-format :json))]
    (println "WARNING: run-invariants is a legacy/internal suite runner.")
    (println "It does not yet produce a canonical --run-root bundle; use run-scenario --run-root for canonical scenario evidence.")
    (println "Running invariant suite...")
    (println (str "  protocol: " protocol))
    (flush)
    ((cap/require-capability :invariant/run-registry-suite :command/run-invariants)
     runner-opts)))
