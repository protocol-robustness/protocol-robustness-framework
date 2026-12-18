(ns resolver-sim.protocols.transfer
  "TransferProtocol — a minimal ledger with exact conservation.

   Integer balances per account. A transfer moves value between two existing
   accounts; it never creates or destroys value. The scenario supplies the
   opening balances in [:protocol-params :balances].

   Actions (params):
   - \"transfer\" {:from acct :to acct :amount pos-int}
   - \"credit-without-debit\" {:to acct :amount pos-int}
     NEGATIVE CONTROL. It deliberately breaks conservation so that a run can
     demonstrate the invariant detects a violation. It is not a protocol
     capability.

   Declared invariants:
   - :conservation          total of all balances equals the opening total
   - :non-negative-balances no account is below zero

   Layering: may import protocols/protocol and time/context only.
   Must NOT import contract_model/*, model/*, db/*, io/*."
  (:require [resolver-sim.protocols.protocol :as proto]
            [resolver-sim.time.context :as time-ctx]))

(def invariant-ids #{:conservation :non-negative-balances})

(defn- action-name [event]
  (let [action (:action event)]
    (if (keyword? action) (name action) (str action))))

(defn- total [balances]
  (reduce + 0 (vals balances)))

(defn- transfer [world {:keys [from to amount]}]
  (let [balances (:balances world)]
    (cond
      (not (and (contains? balances from) (contains? balances to)))
      {:ok false :error :unknown-account :extra {:from from :to to}}

      (= from to)
      {:ok false :error :self-transfer :extra {:account from}}

      (not (pos-int? amount))
      {:ok false :error :invalid-transfer-amount :extra {:amount amount}}

      (> amount (get balances from))
      {:ok false :error :insufficient-balance
       :extra {:from from :available (get balances from) :amount amount}}

      :else
      {:ok true
       :world (-> world
                  (update-in [:balances from] - amount)
                  (update-in [:balances to] + amount))})))

(defn- credit-without-debit [world {:keys [to amount]}]
  (if (and (contains? (:balances world) to) (pos-int? amount))
    {:ok true :world (update-in world [:balances to] + amount)}
    {:ok false :error :invalid-negative-control :extra {:to to :amount amount}}))

(deftype TransferProtocol []
  proto/SimulationAdapter

  (protocol-id [_] "transfer-v1")

  (init-world [_ scenario]
    (let [balances (get-in scenario [:protocol-params :balances] {})]
      (time-ctx/ensure-temporal-context
       {:block-time (get scenario :initial-block-time 1000)
        :balances balances
        :opening-total (total balances)})))

  (build-execution-context [_ agents _protocol-params]
    {:agent-index (into {} (map (juxt :id identity) agents))})

  (dispatch-action [_ _context world event]
    (case (action-name event)
      "transfer" (transfer world (:params event))
      "credit-without-debit" (credit-without-debit world (:params event))
      {:ok false :error :unknown-transfer-action
       :extra {:action (action-name event)}}))

  (check-invariants-single [_ world]
    (let [conserved? (= (:opening-total world) (total (:balances world)))
          non-negative? (every? #(and (integer? %) (not (neg? %)))
                                (vals (:balances world)))
          violations (cond-> {}
                       (not conserved?)
                       (assoc :conservation {:holds? false
                                             :expected (:opening-total world)
                                             :actual (total (:balances world))})
                       (not non-negative?)
                       (assoc :non-negative-balances {:holds? false}))]
      {:ok? (empty? violations)
       :checked #{:conservation :non-negative-balances}
       :violations (when (seq violations) violations)}))

  (check-invariants-transition [_ _world-before _world-after]
    {:ok? true :violations nil})

  (world-snapshot [_ world]
    (let [tctx (time-ctx/temporal-context world)]
      {:block-time (:block-ts tctx)
       :time tctx
       :balances (:balances world)
       :opening-total (:opening-total world)}))

  (available-actions [_ world _actor]
    (vec (for [[from balance] (sort (:balances world))
               :when (pos? balance)
               [to _] (sort (:balances world))
               :when (not= from to)]
           {:action "transfer" :params {:from from :to to :amount 1}})))

  (resolve-id-alias [_ event _id-alias-map]
    {:ok true :event event :error nil})

  (created-id [_ _action _extra]
    nil)

  (open-entities [_ _world]
    [])

  (project-state [_ world query]
    (if (= :public-world query)
      {:balances (:balances world) :total (total (:balances world))}
      {:ok false :error :unsupported-projection}))

  proto/InvariantCatalog

  (invariant-ids [_] invariant-ids))

(def protocol
  "Ready-made TransferProtocol instance."
  (TransferProtocol.))
