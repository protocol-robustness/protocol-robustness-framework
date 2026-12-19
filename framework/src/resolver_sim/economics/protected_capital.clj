(ns resolver-sim.economics.protected-capital
  "Protected-capital compatibility fixture (GS-01, spec section 29).

   The lifecycle itself is NOT implemented here. Every transition is decided by
   `prf.capital-lifecycle.transition/transition` (the in-tree
   `prf-capital-lifecycle` package), unchanged. This namespace only composes
   that kernel with the shared financial state: the lifecycle state is committed
   as a mechanism state, together with the capital movement it implies, in one
   atomic, root-fenced transition. A rejected lifecycle transition commits
   nothing.

   Mapping of lifecycle commands to financial effects (one reservation and one
   hold per operation, owned by the contributor's account):

     reserve    -> exclusive reservation (capacity committed; no capital moves)
     release /
     expire     -> release the reservation
     fund       -> hold drawn from the reservation (capital leaves available)
     activate   -> none (lifecycle state only)
     cancel     -> release the hold: exact capital returns to the contributor
     withdraw   -> consume the hold into the entitlement beneficiary
     close      -> none (the kernel requires zero outstanding liability)

   `activate` and `cancel` are mutually exclusive because the kernel makes them
   so; this namespace adds no rule. Custody outcomes the kernel requires
   (`custody-received`, `custody-sent`, `custody-refunded`) are derived from the
   same amounts as the effects, so a scenario can corrupt one to show the
   kernel refuses it.

   Everything is MODELED: authorisation and admission are scenario inputs, not
   proofs. This is a candidate fixture, not a protocol profile or a production
   qualification."
  (:require [prf.capital-lifecycle.transition :as lifecycle]
            [resolver-sim.economics.financial-commit :as commit]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]))

(def asset-ref {:fixture-ref "asset-synth"})

(defn- mech-key [op] (str "capital-lifecycle:" op))
(defn- reservation-id [op] (str "capital-reservation:" op))
(defn- hold-id [op] (str "capital-hold:" op))

(defn- value-root [value]
  (ref/sha256-ref (canonical/domain-hash "PRF_CAPITAL_LIFECYCLE_FIXTURE_STATE_V1" value)))

(defn lifecycle-value
  "The committed `{:lifecycle state :contributor account :root r}` for `op`, or
   nil."
  [ledger op]
  (when-let [{:keys [root value]} (get-in ledger [:state :mechanisms (mech-key op)])]
    (assoc value :root root)))

(defn- command [type {:keys [id admitted? authorized?] :as params} value]
  (let [funded (:funded-amount (:lifecycle value))
        op id]
    (case type
      :reserve {:type "reserve" :operation-id op :amount (:amount params)
                :expires-at (:expires-at params) :now (:now params)
                :authorized? (not (false? authorized?)) :asset-ref asset-ref}
      :release {:type "release" :operation-id op :authorized? (not (false? authorized?))}
      :expire {:type "expire" :operation-id op :now (:now params)}
      :fund {:type "fund" :operation-id op :amount (:amount params)
             :now (:now params)
             :custody-received (get params :custody-received (:amount params))}
      :activate {:type "activate" :operation-id op :admitted? (not (false? admitted?))
                 :basis {:basis-ref {:fixture-ref (str "basis:" op)} :operation-ref op
                         :asset-ref asset-ref :total (or (:total params) funded)
                         :member-count (:members params)}}
      :cancel {:type "cancel" :operation-id op :authorized? (not (false? authorized?))
               :custody-refunded (get params :custody-refunded funded)}
      :withdraw {:type "withdraw" :operation-id op :entitlement-id (:entitlement-id params)
                 :amount (:amount params) :admitted? (not (false? admitted?))
                 :custody-sent (get params :custody-sent (:amount params))}
      :close {:type "close" :operation-id op})))

(defn- effects-for [type params value]
  (let [op (:id params)
        contributor (or (:contributor value) (:account params))]
    (case type
      :reserve [{:effect/type :reserve :id (reservation-id op) :account contributor
                 :amount (:amount params) :purpose [:capital-lifecycle op]}]
      (:release :expire) [{:effect/type :release-reservation :id (reservation-id op)}]
      :fund [{:effect/type :hold :id (hold-id op) :account contributor
              :amount (:amount params) :from-reservation (reservation-id op)}]
      :cancel [{:effect/type :release-hold :id (hold-id op)}]
      :withdraw [{:effect/type :consume-hold :id (hold-id op) :amount (:amount params)
                  :to (:to params)}]
      [])))

(defn- normalise
  "Lifecycle amounts are arbitrary precision; the fixture stores plain integers
   (equal under `=`, and accepted by the kernel on the next transition)."
  [state]
  (reduce (fn [s k] (update s k #(if (integer? %) (long %) %))) state
          [:reserved-amount :funded-amount :liability-total :liability-remaining]))

(defn transact
  "Apply lifecycle command `type` (one of :reserve :release :expire :fund
   :activate :cancel :withdraw :close) for operation `(:id params)` and commit
   its capital effects with the successor lifecycle state atomically.
   `opts` is {:operation-id :actor :expected-version}. A lifecycle rejection
   returns {:status :rejected :error :lifecycle/<reason> :reason r}
   with the kernel's own reason string."
  [ledger type params {:keys [operation-id actor expected-version]}]
  (let [op (:id params)
        prior (lifecycle-value ledger op)
        creating? (= :reserve type)]
    (cond
      (and (not creating?) (nil? prior))
      {:status :rejected :ledger ledger :error :unknown-lifecycle-operation}

      (and creating? prior)
      {:status :rejected :ledger ledger :error :lifecycle/operation-not-new
       :reason "operation-not-new"}

      :else
      (let [result (lifecycle/transition (:lifecycle prior) (command type params prior))]
        (if-not (:accepted? result)
          {:status :rejected :ledger ledger :error (keyword "lifecycle" (:reason result))
           :reason (:reason result)}
          (let [next-value {:lifecycle (normalise (:state result))
                            :contributor (or (:contributor prior) (:account params))}
                effects (conj (effects-for type params prior)
                              {:effect/type :mechanism-state :mechanism :capital-lifecycle
                               :id op :expected-root (:root prior)
                               :root (value-root next-value) :value next-value})]
            (commit/commit ledger {:operation-id operation-id :actor actor
                                   :expected-version expected-version
                                   :effects (vec effects)})))))))

(defn invariant-status
  "{:capital-lifecycle-reconciles holds?}: each operation's recorded root is the
   recomputed root, and its financial position matches its lifecycle status."
  [state]
  (let [entries (filter (fn [[k _]] (.startsWith ^String k "capital-lifecycle:")) (:mechanisms state))
        position-ok?
        (fn [op {:keys [lifecycle]}]
          (let [reservation (get-in state [:reservations (reservation-id op)])
                hold (get-in state [:holds (hold-id op)])
                status (:status lifecycle)]
            (case status
              "reserved" (and (= :active (:status reservation)) (nil? hold)
                              (= (:reserved-amount lifecycle) (:remaining reservation)))
              ("released" "expired") (and (= :released (:status reservation)) (nil? hold))
              "funded" (and (= :held (:status hold))
                            (= (:funded-amount lifecycle) (:remaining hold)))
              "activated" (and (contains? #{:held :consumed} (:status hold))
                               (= (:liability-remaining lifecycle) (:remaining hold)))
              "cancelled-refunded" (and (= :released (:status hold)) (zero? (:remaining hold)))
              "closed" (and (zero? (:remaining hold)) (zero? (:liability-remaining lifecycle)))
              false)))]
    {:capital-lifecycle-reconciles
     (every? (fn [[k {:keys [root value]}]]
               (let [op (subs k (count "capital-lifecycle:"))]
                 (and (= root (value-root value))
                      (position-ok? op value))))
             entries)}))
