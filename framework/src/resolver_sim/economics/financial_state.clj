(ns resolver-sim.economics.financial-state
  "Shared modeled financial state and atomic effect application (GS-01).

   One state holds the positions that several mechanisms act on, so they cannot
   keep incompatible balance projections or silently assign the same capital
   twice. The concepts stay distinct (spec 7.2) and are never collapsed into
   one balance:

     available      capital in an account
     reservation    capacity committed to a purpose; no capital moves
                    (exclusive, or explicitly shared)
     hold           capital moved out of available and under a restriction;
                    partly or wholly consumed or released
     obligation     an amount owed, optionally backed by one reservation
     external       explicit inflow, outflow, issuance and burn

   Effects are plain data. `apply-effects` applies a vector of effects against
   one predecessor state atomically: the first failure rejects them all and the
   predecessor is unchanged. A derived effect is not evidence that capital
   moved; only a committed transition is (see `financial-commit`). The state is
   a modeled position, not authoritative external custody.

   Pure: no I/O, no clock. Amounts are integers in one declared asset."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]))

(def schema "prf/financial-state.v1")

(def effect-types
  #{:inflow :outflow :issue :burn :move
    :reserve :release-reservation
    :hold :top-up-hold :consume-hold :release-hold
    :establish-obligation :discharge-obligation
    :mechanism-state})

(defn- fail [error data]
  (throw (ex-info (name error) (assoc data :error error))))

(defn genesis
  "Opening state. `accounts` maps an account id to a nonnegative integer."
  [{:keys [asset accounts]}]
  (when-not (and (map? accounts) (every? nat-int? (vals accounts)))
    (fail :invalid-genesis {:accounts accounts}))
  {:state/schema schema
   :asset (or asset :synthetic-unit)
   :available accounts
   :reservations {} :holds {} :obligations {} :mechanisms {}
   :external {:inflow 0 :outflow 0 :issued 0 :burned 0}
   :opening-total (reduce + 0 (vals accounts))})

;; ---------------------------------------------------------------------------
;; Derived positions
;; ---------------------------------------------------------------------------

(defn- active-reservations [state account]
  (filter #(and (= account (:account %)) (= :active (:status %)))
          (vals (:reservations state))))

(defn exclusive-reserved
  "Capacity exclusively committed against `account`."
  [state account]
  (reduce + 0 (map :remaining (filter :exclusive? (active-reservations state account)))))

(defn shared-reserved [state account]
  (reduce + 0 (map :remaining (remove :exclusive? (active-reservations state account)))))

(defn spendable
  "Available capital not exclusively committed to another purpose."
  [state account]
  (- (get-in state [:available account] 0) (exclusive-reserved state account)))

(defn total-capital
  "Capital in the state: available plus what remains in holds."
  [state]
  (+ (reduce + 0 (vals (:available state)))
     (reduce + 0 (map :remaining (vals (:holds state))))))

(defn expected-total [{:keys [opening-total external]}]
  (+ opening-total (:inflow external) (- (:outflow external))
     (:issued external) (- (:burned external))))

;; ---------------------------------------------------------------------------
;; Effects
;; ---------------------------------------------------------------------------

(defn- amount! [effect]
  (let [amount (:amount effect)]
    (when-not (pos-int? amount) (fail :invalid-amount {:amount amount}))
    amount))

(defn- account! [state account]
  (when-not (contains? (:available state) account)
    (fail :unknown-account {:account account}))
  account)

(defn- fresh-id! [state collection id]
  (when (or (nil? id) (contains? (get state collection) id))
    (fail :invalid-or-duplicate-id {:id id :collection collection}))
  id)

(defn- debit! [state account amount]
  (when (> amount (spendable state account))
    (fail :insufficient-spendable {:account account :amount amount
                                   :spendable (spendable state account)}))
  (update-in state [:available account] - amount))

(defn- credit [state account amount] (update-in state [:available account] + amount))

(defn- apply-effect [state effect]
  (let [type (:effect/type effect)]
    (case type
      :inflow (let [a (amount! effect)]
                (-> state (credit (account! state (:account effect)) a)
                    (update-in [:external :inflow] + a)))
      :issue (let [a (amount! effect)]
               (-> state (credit (account! state (:account effect)) a)
                   (update-in [:external :issued] + a)))
      :outflow (let [a (amount! effect)]
                 (-> state (debit! (account! state (:account effect)) a)
                     (update-in [:external :outflow] + a)))
      :burn (let [a (amount! effect)]
              (-> state (debit! (account! state (:account effect)) a)
                  (update-in [:external :burned] + a)))
      :move (let [a (amount! effect)
                  from (account! state (:from effect))
                  to (account! state (:to effect))]
              (when (= from to) (fail :self-movement {:account from}))
              (-> state (debit! from a) (credit to a)))

      :reserve
      (let [a (amount! effect)
            account (account! state (:account effect))
            id (fresh-id! state :reservations (:id effect))
            exclusive? (not (false? (:exclusive? effect)))]
        (when (and exclusive? (> a (spendable state account)))
          (fail :insufficient-spendable {:account account :amount a
                                         :spendable (spendable state account)}))
        (assoc-in state [:reservations id]
                  {:account account :amount a :remaining a :purpose (:purpose effect)
                   :exclusive? exclusive? :status :active :backs nil}))

      :release-reservation
      (let [id (:id effect)
            reservation (get-in state [:reservations id])]
        (when-not (= :active (:status reservation))
          (fail :reservation-not-active {:id id}))
        (when (:backs reservation)
          (fail :reservation-backs-obligation {:id id :obligation (:backs reservation)}))
        (update-in state [:reservations id] assoc :remaining 0 :status :released))

      :hold
      (let [a (amount! effect)
            account (account! state (:account effect))
            id (fresh-id! state :holds (:id effect))
            source (:from-reservation effect)
            reservation (when source (get-in state [:reservations source]))]
        (when source
          (when-not (and reservation (= :active (:status reservation))
                         (= account (:account reservation)))
            (fail :invalid-source-reservation {:reservation source}))
          (when (:backs reservation)
            (fail :reservation-backs-obligation {:id source}))
          (when (> a (:remaining reservation))
            (fail :exceeds-reservation {:reservation source :amount a
                                        :remaining (:remaining reservation)})))
        (when (> a (get-in state [:available account]))
          (fail :insufficient-available {:account account :amount a}))
        (when (and (not source) (> a (spendable state account)))
          (fail :insufficient-spendable {:account account :amount a
                                         :spendable (spendable state account)}))
        (cond-> (-> state
                    (update-in [:available account] - a)
                    (assoc-in [:holds id] {:account account :amount a :remaining a
                                           :consumed 0 :released 0
                                           :purpose (:purpose effect) :status :held}))
          source (update-in [:reservations source]
                            (fn [r] (let [left (- (:remaining r) a)]
                                      (assoc r :remaining left
                                             :status (if (zero? left) :consumed :active)))))))

      :top-up-hold
      (let [a (amount! effect)
            id (:id effect)
            hold (get-in state [:holds id])
            from (account! state (:from effect))]
        (when-not (= :held (:status hold)) (fail :hold-not-held {:id id}))
        (-> state
            (debit! from a)
            (update-in [:holds id] (fn [h] (-> h (update :amount + a) (update :remaining + a))))))

      :mechanism-state
      (let [k (str (when (keyword? (:mechanism effect)) (name (:mechanism effect)))
                   ":" (:id effect))
            current (get-in state [:mechanisms k])]
        (when-not (and (keyword? (:mechanism effect)) (some? (:id effect))
                       (map? (:value effect)) (string? (:root effect)))
          (fail :invalid-mechanism-state {:key k}))
        (when-not (= (:expected-root effect) (:root current))
          (fail :mechanism-root-mismatch {:key k :expected (:expected-root effect)
                                          :actual (:root current)}))
        (assoc-in state [:mechanisms k] {:root (:root effect) :value (:value effect)}))

      :consume-hold
      (let [a (amount! effect)
            id (:id effect)
            hold (get-in state [:holds id])
            to (account! state (:to effect))]
        (when-not (= :held (:status hold)) (fail :hold-not-held {:id id}))
        (when (> a (:remaining hold))
          (fail :exceeds-hold {:id id :amount a :remaining (:remaining hold)}))
        (-> state
            (update-in [:holds id]
                       (fn [h] (let [left (- (:remaining h) a)]
                                 (assoc h :remaining left :consumed (+ (:consumed h) a)
                                        :status (if (zero? left) :consumed :held)))))
            (credit to a)))

      :release-hold
      (let [id (:id effect)
            hold (get-in state [:holds id])]
        (when-not (= :held (:status hold)) (fail :hold-not-held {:id id}))
        (-> state
            (credit (:account hold) (:remaining hold))
            (update-in [:holds id] assoc :remaining 0
                       :released (+ (:released hold) (:remaining hold))
                       :status :released)))

      :establish-obligation
      (let [a (amount! effect)
            debtor (account! state (:debtor effect))
            creditor (account! state (:creditor effect))
            id (fresh-id! state :obligations (:id effect))
            backing (:backing effect)
            reservation (when backing (get-in state [:reservations backing]))]
        (when (= debtor creditor) (fail :self-obligation {:account debtor}))
        (when backing
          (when-not (and reservation (= :active (:status reservation))
                         (:exclusive? reservation) (= debtor (:account reservation)))
            (fail :invalid-backing {:reservation backing}))
          (when (:backs reservation)
            (fail :backing-already-assigned {:reservation backing
                                             :obligation (:backs reservation)}))
          (when (> a (:remaining reservation))
            (fail :backing-insufficient {:reservation backing :amount a
                                         :remaining (:remaining reservation)})))
        (cond-> (assoc-in state [:obligations id]
                          {:debtor debtor :creditor creditor :amount a :discharged 0
                           :status :outstanding :backing backing})
          backing (assoc-in [:reservations backing :backs] id)))

      :discharge-obligation
      (let [a (amount! effect)
            id (:id effect)
            obligation (get-in state [:obligations id])
            {:keys [debtor creditor backing]} obligation
            owed (when obligation (- (:amount obligation) (:discharged obligation)))]
        (when-not (= :outstanding (:status obligation)) (fail :obligation-not-outstanding {:id id}))
        (when (> a owed) (fail :exceeds-obligation {:id id :amount a :owed owed}))
        (let [paid (if backing
                     (do (when (> a (get-in state [:reservations backing :remaining]))
                           (fail :backing-insufficient {:reservation backing :amount a}))
                         (when (> a (get-in state [:available debtor]))
                           (fail :insufficient-available {:account debtor :amount a}))
                         (-> state
                             (update-in [:available debtor] - a)
                             (update-in [:reservations backing :remaining] - a)))
                     (debit! state debtor a))
              discharged (+ (:discharged obligation) a)]
          (-> paid
              (credit creditor a)
              (update-in [:obligations id] assoc :discharged discharged
                         :status (if (= discharged (:amount obligation))
                                   :discharged :outstanding)))))

      (fail :unknown-effect {:effect/type type}))))

(defn apply-effects
  "Apply `effects` in order against `state`, all or nothing. Returns
   {:ok? true :state s'} or {:ok? false :error kw :index i :detail {...}}; a
   rejection leaves the predecessor unchanged."
  [state effects]
  (if-not (and (vector? effects) (seq effects))
    {:ok? false :error :no-effects :index nil :detail {}}
    (try
      {:ok? true
       :state (reduce (fn [s [i effect]]
                        (try (apply-effect s effect)
                             (catch clojure.lang.ExceptionInfo e
                               (throw (ex-info "rejected" (assoc (ex-data e) :index i))))))
                      state (map-indexed vector effects))}
      (catch clojure.lang.ExceptionInfo e
        (let [data (ex-data e)]
          {:ok? false :error (or (:error data) :effect-rejected)
           :index (:index data) :detail (dissoc data :error :index)})))))

;; ---------------------------------------------------------------------------
;; Invariants and exposure
;; ---------------------------------------------------------------------------

(def invariant-ids
  #{:financial-conservation :no-negative-positions :exclusive-capital-not-overcommitted
    :holds-reconcile :obligations-reconcile})

(defn invariant-status
  "{invariant-id holds?}. Every id is evaluated on every call."
  [state]
  (let [reservations (vals (:reservations state))
        holds (vals (:holds state))]
    {:financial-conservation (= (total-capital state) (expected-total state))
     :no-negative-positions
     (and (every? nat-int? (vals (:available state)))
          (every? #(and (nat-int? (:remaining %)) (nat-int? (:amount %))) reservations)
          (every? #(and (nat-int? (:remaining %)) (nat-int? (:consumed %))
                        (nat-int? (:released %))) holds)
          (every? nat-int? (vals (:external state))))
     :exclusive-capital-not-overcommitted
     (every? #(<= (exclusive-reserved state %) (get-in state [:available %]))
             (keys (:available state)))
     :holds-reconcile
     (every? #(= (:amount %) (+ (:remaining %) (:consumed %) (:released %))) holds)
     :obligations-reconcile
     (every? (fn [[id o]]
               (and (<= (:discharged o) (:amount o))
                    (= (:status o) (if (= (:discharged o) (:amount o))
                                     :discharged :outstanding))
                    (or (nil? (:backing o))
                        (= id (:backs (get-in state [:reservations (:backing o)]))))))
             (:obligations state))}))

(defn exposure
  "Outstanding exposure and shortfall, reported rather than prohibited where
   shared backing is explicitly allowed."
  [state]
  {:accounts
   (into (sorted-map)
         (map (fn [account]
                (let [available (get-in state [:available account])
                      exclusive (exclusive-reserved state account)
                      shared (shared-reserved state account)]
                  [account {:available available :exclusively-reserved exclusive
                            :shared-reserved shared
                            :spendable (- available exclusive)
                            :shared-shortfall (max 0 (- (+ exclusive shared) available))}]))
              (keys (:available state))))
   :obligations
   (let [open (filter #(= :outstanding (:status %)) (vals (:obligations state)))
         owed #(- (:amount %) (:discharged %))]
     {:outstanding (reduce + 0 (map owed open))
      :backed (reduce + 0 (map owed (filter :backing open)))
      :unbacked (reduce + 0 (map owed (remove :backing open)))})})

;; ---------------------------------------------------------------------------
;; Roots
;; ---------------------------------------------------------------------------

(defn state-root [state]
  (ref/sha256-ref (canonical/domain-hash "PRF_FINANCIAL_STATE_V1" state)))

(defn effects-root [effects]
  (ref/sha256-ref (canonical/domain-hash "PRF_FINANCIAL_EFFECTS_V1" {:effects effects})))
