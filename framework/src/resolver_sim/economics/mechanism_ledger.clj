(ns resolver-sim.economics.mechanism-ledger
  "Bridge that commits staking and appeal-bond transitions through the shared
   financial commit path (GS-01, option 1).

   The kernels (`staking`, `appeal-bond`) stay pure and own the semantics: they
   decide whether an operation is admissible and derive the successor position.
   This namespace translates an accepted kernel result into shared-state
   effects and commits them with the successor position in ONE atomic
   transition, so a position can never advance without its capital moving, nor
   capital move without the position advancing. The mechanism state is fenced on
   its predecessor root.

   Capital mapping (one hold per position or bond):
     add-held (post)      -> hold from the funder's account
     add-held (top-up)    -> top-up of that hold from the funder's account
     finalize-released    -> consume the hold into the slash/forfeit account
     refund-held          -> consume the hold into the beneficiary account
     restrict/release     -> no capital movement (state change only)

   An account id is the principal's `:principal/ref`; an opaque destination is
   used as the account id as given. The existing `staking-store` keeps its own
   store and receipts and is untouched; applications that want shared capital
   use this path."
  (:require [resolver-sim.economics.appeal-bond :as bond]
            [resolver-sim.economics.financial-commit :as commit]
            [resolver-sim.economics.staking :as staking]
            [clojure.string :as str]))

(defn- account-of [x]
  (if (map? x) (:principal/ref x) x))

(defn- mech-key [mechanism id] (str (name mechanism) ":" id))

(defn- hold-id [mechanism id] (str (name mechanism) "-hold:" id))

(defn mechanism-value
  "The committed kernel value (position or bond) for `mechanism` and `id`."
  [ledger mechanism id]
  (get-in ledger [:state :mechanisms (mech-key mechanism id) :value]))

(defn- id-of [mechanism value]
  (case mechanism :staking (:position/id value) :bond (:bond/id value)))

(defn- root-of [mechanism value]
  (case mechanism :staking (:position/root value) :bond (:bond/root value)))

(defn- translate-effect
  "One kernel custody effect -> shared effects. `hold-exists?` distinguishes a
   first funding from a top-up."
  [mechanism id hold-exists? {action :effect/action amount :effect/amount
                              address :owner/address owner :effect/owner :as effect}
   {:keys [purpose]}]
  (let [hid (hold-id mechanism id)
        owner (or address owner)]
    (case action
      "add-held" (if hold-exists?
                   [{:effect/type :top-up-hold :id hid :amount amount :from owner}]
                   [{:effect/type :hold :id hid :account owner :amount amount
                     :purpose (or purpose [mechanism id])}])
      "finalize-released" [{:effect/type :consume-hold :id hid :amount amount :to (account-of owner)}]
      "refund-held" [{:effect/type :consume-hold :id hid :amount amount :to (account-of owner)}]
      (throw (ex-info "unmapped custody action" {:error :unmapped-custody-action
                                                 :action action :effect effect})))))

(defn translate
  "Shared effects for an accepted kernel result. Returns a vector, or
   {:error kw} when the result cannot be mapped."
  [mechanism prior result opts]
  (let [value (case mechanism :staking (:position result) :bond (:bond result))
        id (id-of mechanism value)
        ;; A creating operation always opens the hold; every later one tops
        ;; it up. Deriving this from `prior` (not from the ledger) keeps the
        ;; effects, and so the intent root, stable under exact replay.
        exists? (some? prior)
        fee (when (= :bond mechanism) (get-in value [:fee]))]
    (cond
      (and (= :bond mechanism) (nil? prior) (pos? (or fee 0)) (nil? (:fee-account opts)))
      {:error :fee-account-required}

      :else
      (try
        (let [fee-effects (if (and (= :bond mechanism) (nil? prior) (pos? (or fee 0)))
                            [{:effect/type :move :from (account-of (:funder value))
                              :to (:fee-account opts) :amount fee}]
                            [])
              custody (into [] (mapcat #(translate-effect mechanism id exists? % opts))
                            (:effects result))]
          (into [] cat [fee-effects custody
                        [{:effect/type :mechanism-state :mechanism mechanism :id id
                          :expected-root (some-> prior (->> (root-of mechanism)))
                          :root (root-of mechanism value) :value value}]]))
        (catch clojure.lang.ExceptionInfo e
          {:error (:error (ex-data e) :translation-failed)})))))

(defn transact
  "Run `kernel-fn` for `mechanism` and commit the result with its capital
   movement atomically. For a creating operation (`:post`) pass `:id nil` and
   the kernel receives `args` alone; otherwise it receives the committed prior
   value and `args`. Returns a commit result; a kernel rejection, a mapping
   failure or a shared-state rejection leaves the ledger unchanged."
  [ledger mechanism kernel-fn id args {:keys [operation-id actor expected-version] :as opts}]
  (let [prior (when id (mechanism-value ledger mechanism id))]
    (if (and id (nil? prior))
      {:status :rejected :ledger ledger :error :unknown-mechanism-state}
      (let [result (if id (kernel-fn prior args) (kernel-fn args))]
        (if-not (:accepted? result)
          {:status :rejected :ledger ledger :error :kernel-rejected
           :errors (:errors result)}
          (let [effects (translate mechanism prior result opts)]
            (if (map? effects)
              (assoc effects :status :rejected :ledger ledger)
              (assoc (commit/commit ledger {:operation-id operation-id :actor actor
                                            :expected-version expected-version
                                            :effects effects})
                     :kernel result))))))))

;; Convenience wrappers
(defn stake-post [l args opts] (transact l :staking staking/post nil args opts))
(defn stake-fund [l id args opts] (transact l :staking staking/fund id args opts))
(defn stake-restrict [l id args opts] (transact l :staking staking/restrict id args opts))
(defn stake-settle [l id args opts] (transact l :staking staking/settle-restriction id args opts))
(defn stake-withdraw [l id args opts] (transact l :staking staking/withdraw id args opts))
(defn bond-post [l args opts] (transact l :bond bond/post nil args opts))
(defn bond-dispose [l id args opts] (transact l :bond bond/disposition id args opts))

;; ---------------------------------------------------------------------------
;; Reconciliation
;; ---------------------------------------------------------------------------

(defn invariant-status
  "{invariant-id holds?} for the mechanism state held in the shared state.
   Every id is evaluated on every call."
  [state]
  (let [kinds (group-by (fn [[k _]] (first (str/split k #":" 2)))
                        (:mechanisms state))
        entries-of (fn [prefix] (map val (get kinds prefix)))
        hold-of (fn [mechanism id] (get-in state [:holds (hold-id mechanism id)]))]
    {:staking-reconciles
     (every? (fn [{:keys [root value]}]
               (and (= root (staking/position-root value) (:position/root value))
                    (empty? (staking/conservation-errors value))
                    (= (:stake/amount value)
                       (:remaining (hold-of :staking (:position/id value))))))
             (entries-of "staking"))
     :bond-reconciles
     (every? (fn [{:keys [root value]}]
               (and (= root (bond/bond-root value) (:bond/root value))
                    (empty? (bond/conservation-errors value))
                    (= (:remaining-custody value)
                       (:remaining (hold-of :bond (:bond/id value))))))
             (entries-of "bond"))}))
