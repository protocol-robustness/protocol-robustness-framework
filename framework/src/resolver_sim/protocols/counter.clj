(ns resolver-sim.protocols.counter
  "CounterProtocol — the smallest meaningful SimulationAdapter.

   A single non-negative integer counter. It exists to exercise the generic
   simulation path end to end (initialisation, dispatch, rejection, invariant
   evidence, action discovery, state projection) with one declared invariant.

   Actions (params):
   - \"increment\" {:by pos-int}
   - \"decrement\" {:by pos-int}; rejected when it would go below zero

   Declared invariant: :counter-non-negative.

   Layering: may import protocols/protocol and time/context only.
   Must NOT import contract_model/*, model/*, db/*, io/*."
  (:require [resolver-sim.protocols.protocol :as proto]
            [resolver-sim.time.context :as time-ctx]))

(def invariant-ids #{:counter-non-negative})

(defn- action-name [event]
  (let [action (:action event)]
    (if (keyword? action) (name action) (str action))))

(deftype CounterProtocol []
  proto/SimulationAdapter

  (protocol-id [_] "counter-v1")

  (init-world [_ scenario]
    (time-ctx/ensure-temporal-context
     {:block-time (get scenario :initial-block-time 1000)
      :counter (get-in scenario [:protocol-params :initial-count] 0)}))

  (build-execution-context [_ agents _protocol-params]
    {:agent-index (into {} (map (juxt :id identity) agents))})

  (dispatch-action [_ _context world event]
    (let [by (get-in event [:params :by])]
      (cond
        (not (contains? #{"increment" "decrement"} (action-name event)))
        {:ok false :error :unknown-counter-action
         :extra {:action (action-name event)}}

        (not (pos-int? by))
        {:ok false :error :invalid-counter-amount :extra {:by by}}

        (= "increment" (action-name event))
        {:ok true :world (update world :counter + by)}

        (> by (:counter world))
        {:ok false :error :counter-would-go-negative
         :extra {:counter (:counter world) :by by}}

        :else
        {:ok true :world (update world :counter - by)})))

  (check-invariants-single [_ world]
    (let [ok? (and (integer? (:counter world)) (not (neg? (:counter world))))]
      {:ok? ok?
       :checked #{:counter-non-negative}
       :violations (when-not ok? {:counter-non-negative {:holds? false
                                                         :counter (:counter world)}})}))

  (check-invariants-transition [_ _world-before _world-after]
    {:ok? true :violations nil})

  (world-snapshot [_ world]
    (let [tctx (time-ctx/temporal-context world)]
      {:block-time (:block-ts tctx)
       :time tctx
       :counter (:counter world)}))

  (available-actions [_ world _actor]
    (cond-> [{:action "increment" :params {:by 1}}]
      (pos? (:counter world)) (conj {:action "decrement" :params {:by 1}})))

  (resolve-id-alias [_ event _id-alias-map]
    {:ok true :event event :error nil})

  (created-id [_ _action _extra]
    nil)

  (open-entities [_ _world]
    [])

  (project-state [_ world query]
    (if (= :public-world query)
      {:counter (:counter world)}
      {:ok false :error :unsupported-projection}))

  proto/InvariantCatalog

  (invariant-ids [_] invariant-ids))

(def protocol
  "Ready-made CounterProtocol instance."
  (CounterProtocol.))
