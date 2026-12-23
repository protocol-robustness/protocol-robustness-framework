(ns resolver-sim.protocols.counter-fixture
  "Test-only synthetic protocol: a counter with increment, decrement and a
   guard that rejects a decrement below zero. It has no economics. Its only
   purpose is to show that PRF's generic replay, invariant and trace machinery
   runs a protocol supplied by the host, with no Sew code on the classpath."
  (:require [resolver-sim.protocols.protocol :as proto]
            [resolver-sim.time.context :as time-ctx]))

(deftype CounterProtocol []
  proto/SimulationAdapter

  (protocol-id [_] "counter-fixture")

  (init-world [_ scenario]
    (assoc (time-ctx/ensure-temporal-context
            {:block-time (get scenario :initial-block-time 1000)})
           :count 0))

  (build-execution-context [_ agents _protocol-params]
    {:agent-index (into {} (map (juxt :id identity) agents))})

  (dispatch-action [_ _context world event]
    (case (:action event)
      "increment" {:ok true :world (update world :count inc)}
      "decrement" (if (pos? (:count world))
                    {:ok true :world (update world :count dec)}
                    {:ok false :error :below-zero :world world})
      ;; Deliberately bypasses the guard so the invariant can be exercised.
      "unsafe-decrement" {:ok true :world (update world :count dec)}
      {:ok false :error :unknown-action :world world}))

  (check-invariants-single [_ world]
    (if (neg? (:count world))
      {:ok? false :violations {:count-non-negative (:count world)}}
      {:ok? true :violations nil}))

  (check-invariants-transition [_ _before _after]
    {:ok? true :violations nil})

  (world-snapshot [_ world]
    {:count (:count world) :block-time (:block-time world)})

  (available-actions [_ _world _actor]
    [{:action "increment" :params {}} {:action "decrement" :params {}}])

  (open-entities [_ _world] [])

  (resolve-id-alias [_ event _id-alias-map] {:ok true :event event})

  (created-id [_ _action _extra] nil)

  (project-state [_ world _query] {:count (:count world)})

  proto/EconomicModel

  (adversarial-event? [_ _event _agent] false)
  (classify-event [_ _event _result-kw _error-kw] #{})
  (metric-vocabulary [_] #{})
  (accum-protocol-metrics [_ metrics _ _ _ _ _ _] metrics)
  (summarise-batch [_ outcomes] {:n (count outcomes)})
  (advisory [_ _world _request-type _context] {:not-supported true}))

(def protocol (->CounterProtocol))

(defn scenario
  "A scenario made of `actions`, one event per action, one agent."
  [id actions]
  {:scenario-id id
   :schema-version "1.0"
   :initial-block-time 1000
   :agents [{:id "a" :address "0xA"}]
   :events (vec (map-indexed (fn [i action]
                               {:seq i :time (+ 1000 i) :agent "a" :action action :params {}})
                             actions))})
