(ns resolver-sim.benchmark.execution-identity
  "Stable identity for benchmark-contained executions."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.io.input-source :as input-source]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.protocols.registry :as protocols]))

(def execution-profile "deterministic-replay.v1")

(defn- domain-ref [domain value]
  (hash-ref/sha256-ref (canonical/domain-hash
                        domain (canonical/project-committable-content value))))

(defn- resolved-flags [scenario protocol]
  (let [flags (or (get-in scenario [:options :flags])
                  (get-in scenario [:flags])
                  {})
        minimal? (or (:minimal (get-in scenario [:options]))
                     (= :minimal (get-in scenario [:options :profile])))
        evaluate-theory? (if (some? (:evaluate-theory? flags))
                           (boolean (:evaluate-theory? flags))
                           (and (not minimal?) (boolean (:theory scenario))))]
    (cond-> (assoc flags
                   :evaluate-theory? evaluate-theory?
                   :strict-qualification? true)
      (= protocol "yield-v1")
      (merge {:yield-dt-validation? true
              :metrics-profile :yield-provider}))))

(defn- required-checks [scenario]
  ;; Commit the checks actually declared by the scenario. Qualification
  ;; semantics stay with the existing scenario runner.
  (select-keys scenario [:checks :expectations :theory :expected-outcome
                         :expected-halt-reason :expected-fail?]))

(defn descriptor [scenario-source scenario repetition-index]
  (let [protocol (:protocol scenario)
        _ (when-not (and (string? protocol) (not-empty protocol))
            (throw (ex-info "Benchmark execution identity requires an explicit protocol"
                            {:reason :benchmark/missing-execution-protocol
                             :scenario-id (or (:scenario/id scenario)
                                              (:scenario-id scenario)
                                              (:id scenario))})))]
    (cond-> {:execution/version 4
             :protocol/id protocol
             :scenario/id (or (:scenario/id scenario) (:scenario-id scenario)
                              (:id scenario) (:input/display-name scenario-source))
             :input/content-hash (hash-ref/sha256-ref (input-source/sha256 scenario-source))
             :scenario/model-root (domain-ref "BENCHMARK_EXECUTION_MODEL_V1"
                                              (select-keys scenario [:params :model :model-params
                                                                     :protocol-params :yield-config
                                                                     :model-ground-truth :model-assumptions]))
             :parameter-set-hash (domain-ref "BENCHMARK_EXECUTION_PARAMETERS_V1"
                                             (or (:params scenario) {}))
             :resolved-flags (resolved-flags scenario protocol)
             :resolved-flags-hash (domain-ref "BENCHMARK_EXECUTION_FLAGS_V1"
                                              (resolved-flags scenario protocol))
             :required-checks (required-checks scenario)
             :required-checks-hash (domain-ref "BENCHMARK_EXECUTION_REQUIRED_CHECKS_V1"
                                               (required-checks scenario))
             :protocol-config-hash (domain-ref "BENCHMARK_EXECUTION_PROTOCOL_CONFIG_V1"
                                               {:protocol protocol
                                                :protocol-version (or (:protocol-version scenario) 1)
                                                :flags (resolved-flags scenario protocol)})
     ;; Revision comes from the resolved protocol registration, never from
     ;; caller-authored scenario metadata. Missing metadata remains explicit.
             :protocol/revision (or (protocols/protocol-revision protocol) :unspecified)
             :seed (:seed scenario)
             :seed-schedule {:seed (:seed scenario)
                             :repetition-index repetition-index}
             :repetition-index repetition-index
             :execution-profile execution-profile}
      (some? (:benchmark/evidence-class scenario))
      (assoc :benchmark/evidence-class (:benchmark/evidence-class scenario)))))

(defn execution-id [descriptor]
  (hash-ref/sha256-ref (canonical/domain-hash
                        :benchmark-execution-descriptor-v4
                        (canonical/project-committable-content descriptor))))

(defn directory-name [ordinal descriptor]
  (let [hash (hash-ref/parse-sha256-ref (execution-id descriptor))]
    (format "exec-%04d-%s" ordinal (subs hash 0 16))))
