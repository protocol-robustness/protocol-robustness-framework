(ns resolver-sim.generators.scenario
  "Protocol-neutral scenario composition for deterministic generator output."
  (:require [resolver-sim.generators.stateful :as stateful]
            [resolver-sim.protocols.protocol :as proto]))

(defn build-scenario
  "Build a deterministic replay-compatible scenario map."
  [{:keys [seed max-steps initial-block-time profile protocol agents protocol-params]
    :or {seed 42 max-steps 4 initial-block-time 1000 profile :phase1-lifecycle}}]
  (when-not protocol
    (throw (ex-info "Generated scenarios require an explicit protocol adapter"
                    {:reason :generator/missing-protocol})))
  (when-not (vector? agents)
    (throw (ex-info "Generated scenarios require an explicit agent roster"
                    {:reason :generator/missing-agents})))
  (when-not (map? protocol-params)
    (throw (ex-info "Generated scenarios require explicit protocol parameters"
                    {:reason :generator/missing-protocol-params})))
  (let [context (proto/build-execution-context protocol agents protocol-params)
        world0  (proto/init-world protocol {:initial-block-time initial-block-time})
        {:keys [events]} (stateful/generate-event-sequence
                          {:seed seed
                           :max-steps max-steps
                           :profile profile
                           :protocol protocol
                           :context context
                           :world0 world0
                           :initial-time initial-block-time})]
    {:scenario-id        (str "generated-" seed)
     :schema-version     "1.0"
     :seed               seed
     :generator-profile  profile
     :agents             agents
     :protocol-params    protocol-params
     :initial-block-time initial-block-time
     :events             events}))
