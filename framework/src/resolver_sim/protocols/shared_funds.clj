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

   Mechanism actions (staking and appeal bonds over the same accounts). The
   kernels keep their semantics; `economics.mechanism-ledger` commits the
   position and the capital movement as one transition, and
   `economics.mechanism-reference` derives MODELED policies, custody proofs and
   admissions from these simple parameters (fee-free reference policy).
   - \"stake-post\" {:id :account :amount :slash-destination}
   - \"stake-fund\" {:id :account :amount}
   - \"stake-restrict\" {:id :restriction-id :amount}
   - \"stake-settle\" {:id :restriction-id :outcome :fulfilled|:breached
                       :slash-amount :admission-status}
   - \"stake-withdraw\" {:id :amount}
   - \"bond-post\" {:id :account :amount :beneficiary :forfeiture-destination}
   - \"bond-dispose\" {:id :outcome :successful|:unsuccessful :admission-status}

   Protected-capital fixture actions (candidate; lifecycle semantics are the
   unchanged `prf.capital-lifecycle` kernel, composed by
   `economics.protected-capital`). {:id operation-id}:
   - \"capital-reserve\" {:id :account :amount :expires-at :now}
   - \"capital-fund\" {:id :amount :now :custody-received}
   - \"capital-activate\" {:id :members :admitted? :total}
   - \"capital-cancel\" {:id :custody-refunded}
   - \"capital-withdraw\" {:id :entitlement-id :amount :to :admitted? :custody-sent}
   - \"capital-close\" / \"capital-release\" {:id}  \"capital-expire\" {:id :now}

   NEGATIVE CONTROLS (not capabilities). They change committed state outside
   the commit path to show the invariants detect a cross-mechanism defect:
   - \"defect-duplicate-backing\" {:hold :amount}   backs a hold twice
   - \"defect-silent-credit\" {:account :amount}    credits with no source
   - \"defect-stake-inflate\" {:id :amount}         raises a stake position with no capital
   - \"defect-stake-hold-drain\" {:id :amount}      drains a stake's hold behind its position

   Declared invariants: the financial-state invariants, the mechanism
   reconciliations (:staking-reconciles, :bond-reconciles), :commit-path-intact
   and :ledger-replay-verifies (independent replay of the whole log).

   Layering: may import economics.financial-* , protocols/protocol and
   time/context only. Must NOT import contract_model/*, model/*, db/*, io/*."
  (:require [resolver-sim.economics.financial-commit :as fc]
            [resolver-sim.economics.financial-state :as fs]
            [resolver-sim.economics.mechanism-ledger :as ml]
            [resolver-sim.economics.mechanism-reference :as ref-inputs]
            [resolver-sim.economics.protected-capital :as capital]
            [resolver-sim.protocols.protocol :as proto]
            [resolver-sim.time.context :as time-ctx]))

(def invariant-ids
  (into fs/invariant-ids [:staking-reconciles :bond-reconciles :capital-lifecycle-reconciles
                          :commit-path-intact :ledger-replay-verifies]))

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
    "reserve" (cond-> {:effect/type :reserve :id id :account account :amount amount}
                (some? purpose) (assoc :purpose purpose)
                (some? exclusive?) (assoc :exclusive? exclusive?))
    "release-reservation" {:effect/type :release-reservation :id id}
    "hold" (cond-> {:effect/type :hold :id id :account account :amount amount}
             (some? purpose) (assoc :purpose purpose)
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

(defn- defect [world action {:keys [account amount hold id]}]
  (case action
    "defect-duplicate-backing"
    {:ok true :world (update-in world [:ledger :state :holds hold :remaining] + amount)}
    "defect-silent-credit"
    {:ok true :world (update-in world [:ledger :state :available account] + amount)}
    "defect-stake-inflate"
    {:ok true :world (update-in world [:ledger :state :mechanisms (str "staking:" id)
                                       :value :stake/amount] + amount)}
    "defect-stake-hold-drain"
    {:ok true :world (update-in world [:ledger :state :holds (str "staking-hold:" id) :remaining]
                                - amount)}))

(def ^:private mechanism-actions
  #{"stake-post" "stake-fund" "stake-restrict" "stake-settle" "stake-withdraw"
    "bond-post" "bond-dispose"})

(def ^:private capital-actions
  {"capital-reserve" :reserve "capital-fund" :fund "capital-activate" :activate
   "capital-cancel" :cancel "capital-withdraw" :withdraw "capital-close" :close
   "capital-release" :release "capital-expire" :expire})

(defn- run-mechanism [ledger action params opts]
  (let [{:keys [id]} params
        position #(ml/mechanism-value ledger :staking id)
        held-bond #(ml/mechanism-value ledger :bond id)
        op (:operation-id opts)
        params (assoc params :operation-id op)
        missing {:status :rejected :ledger ledger :error :unknown-mechanism-state}]
    (case action
      "stake-post" (ml/stake-post ledger (ref-inputs/stake-post-args params) opts)
      "stake-fund" (if-let [p (position)]
                     (ml/stake-fund ledger id (ref-inputs/stake-fund-args p params) opts)
                     missing)
      "stake-restrict" (if-let [p (position)]
                         (ml/stake-restrict ledger id (ref-inputs/stake-restrict-args p params) opts)
                         missing)
      "stake-settle" (if-let [p (position)]
                       (ml/stake-settle ledger id (ref-inputs/stake-settle-args p params) opts)
                       missing)
      "stake-withdraw" (ml/stake-withdraw ledger id {:amount (:amount params) :operation/id op} opts)
      "bond-post" (ml/bond-post ledger (ref-inputs/bond-post-args params) opts)
      "bond-dispose" (if-let [b (held-bond)]
                       (ml/bond-dispose ledger id (ref-inputs/bond-dispose-args b params) opts)
                       missing))))

(defn- commit-result->step [world result]
  (if (= :rejected (:status result))
    {:ok false :error (:error result)
     :extra (cond-> {:detail (or (:detail result) (:errors result) (:reason result))}
              (some? (:index result)) (assoc :effect-index (:index result)))}
    {:ok true :world (assoc world :ledger (:ledger result))
     :extra {:commit-status (:status result)}}))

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
      (cond
        (contains? #{"defect-duplicate-backing" "defect-silent-credit"
                     "defect-stake-inflate" "defect-stake-hold-drain"} action)
        (defect world action params)

        (contains? capital-actions action)
        (commit-result->step
         world (capital/transact (:ledger world) (get capital-actions action) params
                                 {:operation-id (or (:operation-id params) (str "seq-" (:seq event)))
                                  :actor (str (:agent event))}))

        (contains? mechanism-actions action)
        (commit-result->step
         world (run-mechanism (:ledger world) action params
                              {:operation-id (or (:operation-id params) (str "seq-" (:seq event)))
                               :actor (str (:agent event))
                               :fee-account (:fee-account params)}))

        :else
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
          status (-> (fs/invariant-status (:state ledger))
                     (into (ml/invariant-status (:state ledger)))
                     (into (capital/invariant-status (:state ledger)))
                     (assoc :commit-path-intact (fc/intact? ledger)
                            :ledger-replay-verifies (:valid? (fc/verify ledger))))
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
