(ns resolver-sim.protocols.shared-funds
  "SharedFundsProtocol — a non-Sew reference application over the shared
   financial state (GS-01).

   Several mechanisms (reservation, hold, obligation, plain movement, external
   flows) act on the same modeled positions. Every action derives effects and
   commits them through the single commit path in `economics.financial-commit`.
   The scenario supplies opening accounts in [:protocol-params :accounts].

   Actions (params). Optional :operation-id defaults to the event sequence; a
   repeated id with identical params is an idempotent replay.
   - \"deposit\" / \"withdraw\" / \"issue\" / \"burn\" {:account :amount}
   - \"transfer\" {:from :to :amount}
   - \"reserve\" {:id :account :amount :purpose :exclusive?}  (exclusive by default)
   - \"release-reservation\" {:id}
   - \"hold\" {:id :account :amount :purpose :from-reservation}
   - \"consume-hold\" {:id :amount :to}   \"release-hold\" {:id}
   - \"establish-obligation\" {:id :debtor :creditor :amount :backing}
   - \"discharge-obligation\" {:id :amount}
   - \"atomic\" {:steps [{:action .. :params ..} ..]}  all steps or none

   NEGATIVE CONTROLS (not capabilities). They change committed state outside
   the commit path to show the invariants detect a cross-mechanism defect:
   - \"defect-duplicate-backing\" {:hold :amount}   backs a hold twice
   - \"defect-silent-credit\" {:account :amount}    credits with no source

   Declared invariants: the financial-state invariants plus :commit-path-intact.

   Layering: may import economics.financial-* , protocols/protocol and
   time/context only. Must NOT import contract_model/*, model/*, db/*, io/*."
  (:require [resolver-sim.economics.financial-commit :as fc]
            [resolver-sim.economics.financial-state :as fs]
            [resolver-sim.protocols.protocol :as proto]
            [resolver-sim.time.context :as time-ctx]))

(def invariant-ids (conj fs/invariant-ids :commit-path-intact))

(defn- action-name [event]
  (let [action (:action event)]
    (if (keyword? action) (name action) (str action))))

(defn- one-effect [action {:keys [account amount from to id purpose exclusive?
                                  from-reservation debtor creditor backing]}]
  (case action
    "deposit" {:effect/type :inflow :account account :amount amount}
    "withdraw" {:effect/type :outflow :account account :amount amount}
    "issue" {:effect/type :issue :account account :amount amount}
    "burn" {:effect/type :burn :account account :amount amount}
    "transfer" {:effect/type :move :from from :to to :amount amount}
    "reserve" (cond-> {:effect/type :reserve :id id :account account :amount amount
                       :purpose purpose}
                (some? exclusive?) (assoc :exclusive? exclusive?))
    "release-reservation" {:effect/type :release-reservation :id id}
    "hold" (cond-> {:effect/type :hold :id id :account account :amount amount
                    :purpose purpose}
             from-reservation (assoc :from-reservation from-reservation))
    "consume-hold" {:effect/type :consume-hold :id id :amount amount :to to}
    "release-hold" {:effect/type :release-hold :id id}
    "establish-obligation" (cond-> {:effect/type :establish-obligation :id id
                                    :debtor debtor :creditor creditor :amount amount}
                             backing (assoc :backing backing))
    "discharge-obligation" {:effect/type :discharge-obligation :id id :amount amount}
    nil))

(defn- effects-for [action params]
  (if (= "atomic" action)
    (let [effects (mapv (fn [{:keys [action params]}] (one-effect action params))
                        (:steps params))]
      (when (and (seq effects) (every? some? effects)) effects))
    (when-let [effect (one-effect action params)] [effect])))

(defn- defect [world action {:keys [account amount hold]}]
  (case action
    "defect-duplicate-backing"
    {:ok true :world (update-in world [:ledger :state :holds hold :remaining] + amount)}
    "defect-silent-credit"
    {:ok true :world (update-in world [:ledger :state :available account] + amount)}))

(deftype SharedFundsProtocol []
  proto/SimulationAdapter

  (protocol-id [_] "shared-funds-v1")

  (init-world [_ scenario]
    (time-ctx/ensure-temporal-context
     {:block-time (get scenario :initial-block-time 1000)
      :ledger (fc/new-ledger
               (fs/genesis {:asset (get-in scenario [:protocol-params :asset])
                            :accounts (get-in scenario [:protocol-params :accounts] {})}))}))

  (build-execution-context [_ agents _protocol-params]
    {:agent-index (into {} (map (juxt :id identity) agents))})

  (dispatch-action [_ _context world event]
    (let [action (action-name event)
          params (:params event)]
      (if (contains? #{"defect-duplicate-backing" "defect-silent-credit"} action)
        (defect world action params)
        (if-let [effects (effects-for action params)]
          (let [result (fc/commit (:ledger world)
                                  {:operation-id (or (:operation-id params) (str "seq-" (:seq event)))
                                   :actor (str (:agent event))
                                   :effects effects})]
            (if (= :rejected (:status result))
              {:ok false :error (:error result)
               :extra (cond-> {:detail (:detail result)}
                        (some? (:index result)) (assoc :effect-index (:index result)))}
              {:ok true :world (assoc world :ledger (:ledger result))
               :extra {:commit-status (:status result)}}))
          {:ok false :error :unknown-shared-funds-action :extra {:action action}}))))

  (check-invariants-single [_ world]
    (let [ledger (:ledger world)
          status (assoc (fs/invariant-status (:state ledger))
                        :commit-path-intact (fc/intact? ledger))
          failed (remove val status)]
      {:ok? (empty? failed)
       :checked (set (keys status))
       :violations (when (seq failed)
                     (into {} (map (fn [[id _]] [id {:holds? false}]) failed)))}))

  (check-invariants-transition [_ before after]
    (let [ok? (<= (get-in before [:ledger :version]) (get-in after [:ledger :version]))]
      {:ok? ok? :violations (when-not ok? {:ledger-version-regressed {:holds? false}})}))

  (world-snapshot [_ world]
    (let [tctx (time-ctx/temporal-context world)
          ledger (:ledger world)]
      {:block-time (:block-ts tctx)
       :time tctx
       :state (:state ledger)
       :version (:version ledger)
       :state-root (:state-root ledger)}))

  (available-actions [_ world _actor]
    (let [state (get-in world [:ledger :state])]
      (vec (for [[account balance] (sort (:available state))
                 :when (pos? balance)]
             {:action "withdraw" :params {:account account :amount 1}}))))

  (resolve-id-alias [_ event _id-alias-map]
    {:ok true :event event :error nil})

  (created-id [_ _action _extra]
    nil)

  (open-entities [_ _world]
    [])

  (project-state [_ world query]
    (if (= :public-world query)
      (let [state (get-in world [:ledger :state])]
        {:available (:available state)
         :reservations (:reservations state)
         :holds (:holds state)
         :obligations (:obligations state)
         :external (:external state)
         :exposure (fs/exposure state)
         :version (get-in world [:ledger :version])
         :state-root (get-in world [:ledger :state-root])})
      {:ok false :error :unsupported-projection}))

  proto/InvariantCatalog

  (invariant-ids [_] invariant-ids))

(def protocol
  "Ready-made SharedFundsProtocol instance."
  (SharedFundsProtocol.))
