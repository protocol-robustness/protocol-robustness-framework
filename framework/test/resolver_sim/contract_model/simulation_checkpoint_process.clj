(ns resolver-sim.contract-model.simulation-checkpoint-process
  "Fresh JVM harness for the public simulation checkpoint command handlers."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [resolver-sim.commands.execution-checkpoint :as commands]))

(defn -main [configuration-path summary-path]
  (let [{:keys [operation] :as configuration}
        (edn/read-string (slurp configuration-path))
        command (case operation
                  :resume commands/resume
                  :verify-recovery commands/verify-recovery
                  (throw (ex-info "Unsupported simulation checkpoint operation"
                                  {:operation operation})))
        options (-> configuration
                    (dissoc :operation)
                    (assoc :checkpoint-profile "simulation" :json? false))
        [result output] (binding [*out* (java.io.StringWriter.)]
                          (let [result (command options)]
                            [result (str *out*)]))
        report (some (fn [line]
                       (try
                         (let [value (edn/read-string line)]
                           (when (and (map? value) (contains? value :valid?)) value))
                         (catch Exception _ nil)))
                     (reverse (str/split-lines output)))]
    (when-not report
      (throw (ex-info "Simulation command did not emit a structured report"
                      {:output output :result result})))
    (spit summary-path (pr-str (assoc report :command/exit-code (:exit-code result))))))
