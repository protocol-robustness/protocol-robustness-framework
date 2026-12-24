(ns resolver-sim.commands.scenario-compare
  (:require [clojure.data.json :as json]
            [clojure.java.io :as io]
            [resolver-sim.commands.scenario-run :as scenario-run]
            [resolver-sim.commands.scenario-orchestration :as orchestration]
            [resolver-sim.io.diff :as diff]
            [resolver-sim.io.diff-runner :as diff-runner]
            [resolver-sim.config.paths :as paths]))

(defn- run-and-capture
  "Run a single scenario and return {:replay-path str :run/root str :exit-code int}."
  [scenario-ref run-root]
  (io/make-parents (str run-root "/.keep"))
  (let [parsed (scenario-run/parse-request [scenario-ref "--run-root" run-root])]
    (if-not (:ok? parsed)
      (throw (ex-info (str "Cannot parse scenario: " scenario-ref)
                      {:scenario scenario-ref :errors (:errors parsed)}))
      (let [context (scenario-run/build-run-context (:request parsed) {:project-root "."})
            result (orchestration/run-scenario! context)
            replay-file (str (:replay/file context))]
        (println (str "  " scenario-ref " -> " (:run/root result)
                      " (" (name (:command/status result))
                      "/" (name (:scenario/outcome result)) ")"))
        {:replay-path (when (.exists (io/file replay-file)) replay-file)
         :run/root (:run/root result)
         :command/status (:command/status result)
         :scenario/outcome (:scenario/outcome result)
         :exit-code (:exit-code result)}))))

(defn comparison-result
  "Separate completed semantic differences from failed executions. Research
   mode reports observations without claiming a hypothesis verdict; regression
   mode keeps drift as a failing result."
  [mode status-a status-b outcome-a outcome-b trace-a trace-b divergence]
  (let [completed? (and (= :completed status-a) (= :completed status-b))
        complete-traces? (and (seq trace-a) (seq trace-b))
        equal? (and (not divergence) (= outcome-a outcome-b))]
    (cond
      (not completed?) {:status :execution-failed :execution/status :failed
                        :comparability :not-comparable :hypothesis/verdict :not-evaluated
                        :exit-code 1}
      (not complete-traces?) {:status :incomplete-trace :execution/status :completed
                              :comparability :not-comparable :hypothesis/verdict :not-evaluated
                              :exit-code 1}
      (= mode :research) {:status (if equal? :equal :completed-difference)
                          :execution/status :completed :comparability :comparable
                          :observed/equal? equal? :hypothesis/verdict :not-provided
                          :exit-code 0}
      :else {:status (if equal? :equal :regression-detected)
             :execution/status :completed :comparability :comparable
             :observed/equal? equal?
             :hypothesis/verdict (if equal? :supported :rejected)
             :exit-code (if equal? 0 1)})))

(defn- emit-json! [stdout value]
  (binding [*out* stdout]
    (println (json/write-str value
                             :indent true
                             ;; Keep namespaces: :execution/status and :status must not
                             ;; collapse into one "status" key.
                             :key-fn (fn [k] (if (keyword? k) (subs (str k) 1) (str k)))))))

(defn compare-scenarios
  [{:keys [out json? cmd/args comparison-mode mode]}]
  (let [stdout *out*]
    (binding [*out* (if json? *err* *out*)]
      (let [[scenario-a scenario-b] args]
        (cond
          (or (nil? scenario-a) (nil? scenario-b))
          (do (if json?
                (emit-json! stdout {:schema-version "scenario-trace-comparison.v1"
                                    :status "error" :error "Two scenario references required"
                                    :execution/status :unavailable
                                    :comparability :not-comparable
                                    :observed/equal? nil
                                    :hypothesis/verdict :not-evaluated})
                (println "Usage: bin/prf scenario compare REF-A REF-B [--out DIR]"))
              {:exit-code 2 :message "Two scenario references required"})

          (= scenario-a scenario-b)
          (do (if json?
                (emit-json! stdout {:schema-version "scenario-trace-comparison.v1"
                                    :status "error" :error "Scenario references must differ"
                                    :execution/status :unavailable
                                    :comparability :not-comparable
                                    :observed/equal? nil
                                    :hypothesis/verdict :not-evaluated})
                (println "Error: scenario references must differ"))
              {:exit-code 2 :message "Identical scenarios"})

          :else
          (let [base-dir (or out (paths/trace-compare-dir))
                run-a-dir (str base-dir "/scenario-a")
                run-b-dir (str base-dir "/scenario-b")]
            (println (str "Comparing:\n  A: " scenario-a "\n  B: " scenario-b "\n"))
            (try
              (let [mode (or comparison-mode
                             (when mode (keyword mode))
                             :regression)
                    _ (when-not (#{:regression :research} mode)
                        (throw (ex-info "Comparison mode must be :regression or :research"
                                        {:comparison/mode mode})))
                    result-a (run-and-capture scenario-a run-a-dir)
                    result-b (run-and-capture scenario-b run-b-dir)
                    status-a (:command/status result-a)
                    status-b (:command/status result-b)]
                (println)
                (cond
                  (or (not= :completed status-a) (not= :completed status-b))
                  (let [judgement (comparison-result mode status-a status-b
                                                     (:scenario/outcome result-a)
                                                     (:scenario/outcome result-b)
                                                     nil nil nil)]
                    (println "Cannot compare - one or both scenarios failed:")
                    (println (str "  " scenario-a ": " status-a))
                    (println (str "  " scenario-b ": " status-b))
                    (when json?
                      (emit-json! stdout (merge
                                          {:schema-version "scenario-trace-comparison.v1"
                                           :run-a run-a-dir :run-b run-b-dir
                                           :execution-a status-a :execution-b status-b
                                           :semantic-outcome-a (:scenario/outcome result-a)
                                           :semantic-outcome-b (:scenario/outcome result-b)}
                                          (-> judgement
                                              (update :status name)))))
                    {:exit-code (:exit-code judgement) :message "Scenario execution failed"})

                  (or (nil? (:replay-path result-a)) (nil? (:replay-path result-b)))
                  (let [judgement (comparison-result mode status-a status-b
                                                     (:scenario/outcome result-a)
                                                     (:scenario/outcome result-b)
                                                     nil nil nil)]
                    (println "Cannot compare - replay output not found for one or both scenarios")
                    (when json?
                      (emit-json! stdout (merge
                                          {:schema-version "scenario-trace-comparison.v1"
                                           :run-a run-a-dir :run-b run-b-dir
                                           :execution-a status-a :execution-b status-b
                                           :semantic-outcome-a (:scenario/outcome result-a)
                                           :semantic-outcome-b (:scenario/outcome result-b)}
                                          (-> judgement
                                              (update :status name)))))
                    {:exit-code (:exit-code judgement) :message "Replay output missing"})

                  :else
                  (let [trace-a (diff-runner/trace-from-replay-json (:replay-path result-a))
                        trace-b (diff-runner/trace-from-replay-json (:replay-path result-b))
                        divergence (diff/diff-traces trace-a trace-b)
                        judgement (comparison-result mode status-a status-b
                                                     (:scenario/outcome result-a)
                                                     (:scenario/outcome result-b)
                                                     trace-a trace-b divergence)]
                    (if json?
                      (emit-json! stdout {:schema-version "scenario-trace-comparison.v1"
                                          :status (name (:status judgement))
                                          :divergence? (some? divergence)
                                          :divergence divergence
                                          :execution/status (:execution/status judgement)
                                          :comparability (:comparability judgement)
                                          :observed/equal? (:observed/equal? judgement)
                                          :hypothesis/verdict (:hypothesis/verdict judgement)
                                          :semantic-outcome-a (:scenario/outcome result-a)
                                          :semantic-outcome-b (:scenario/outcome result-b)
                                          :run-a run-a-dir
                                          :run-b run-b-dir})
                      (diff/print-diff-report divergence))
                    (if (zero? (:exit-code judgement))
                      {:exit-code 0 :message (if divergence "Research difference observed" "Traces match")}
                      (if divergence
                        {:exit-code 1 :message "Traces diverged"}
                        {:exit-code 1 :message "Trace comparison incomplete"})))))
              (catch Exception e
                (println "Comparison failed:" (.getMessage e))
                (when json?
                  (emit-json! stdout {:schema-version "scenario-trace-comparison.v1"
                                      :status "error" :error (.getMessage e)
                                      :execution/status :unavailable
                                      :comparability :not-comparable
                                      :observed/equal? nil
                                      :hypothesis/verdict :not-evaluated}))
                {:exit-code 1 :message (.getMessage e)}))))))))
