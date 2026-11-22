(ns resolver-sim.benchmark.execution-identity
  "Stable identity for benchmark-contained executions."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.io.input-source :as input-source]
            [resolver-sim.hash.reference :as hash-ref]))

(def execution-profile "deterministic-replay.v1")

(defn descriptor
  ([scenario-source scenario repetition-index]
   (descriptor scenario-source scenario repetition-index (:protocol scenario) {}))
  ([scenario-source scenario repetition-index protocol identity-config]
   (when-not (and (string? protocol) (map? identity-config))
     (throw (ex-info "Execution identity requires an explicit protocol descriptor"
                     {:reason :missing-execution-protocol-descriptor
                      :protocol protocol})))
   {:execution/version 1
    :scenario/id (or (:scenario/id scenario) (:scenario-id scenario)
                     (:id scenario) (:input/display-name scenario-source))
    :input/content-hash (hash-ref/sha256-ref (input-source/sha256 scenario-source))
    :parameter-set-hash (hash-ref/sha256-ref (canonical/domain-hash
                                              "BENCHMARK_EXECUTION_PARAMETERS_V1"
                                              (or (:params scenario) {})))
    :protocol-config-hash (hash-ref/sha256-ref (canonical/domain-hash
                                                "BENCHMARK_EXECUTION_PROTOCOL_CONFIG_V1"
                                                {:protocol protocol
                                                 :flags identity-config}))
    :seed (:seed scenario)
    :repetition-index repetition-index
    :execution-profile execution-profile}))

(defn execution-id [descriptor]
  (hash-ref/sha256-ref (canonical/domain-hash
                        "BENCHMARK_EXECUTION_DESCRIPTOR_V1"
                        descriptor)))

(defn directory-name [ordinal descriptor]
  (let [hash (hash-ref/parse-sha256-ref (execution-id descriptor))]
    (format "exec-%04d-%s" ordinal (subs hash 0 16))))
