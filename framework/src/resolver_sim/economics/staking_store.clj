(ns resolver-sim.economics.staking-store
  "In-memory fenced executor for application stake transitions.

   The store CAS-commits a verified kernel successor, its effect intents and a
   replayable receipt together. It demonstrates execution semantics for tests
   and reference applications; it is not a restart-durable custody backend."
  (:require [resolver-sim.economics.effects :as effects]
            [resolver-sim.economics.staking :as staking]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.transaction.ordering :as ordering]
            [resolver-sim.transaction.protocol :as transaction]))

(def receipt-schema "application-stake-transition-receipt.v1")

(defn- domain-root [domain value]
  (ref/sha256-ref (canonical/domain-hash domain value)))

(defn- state-projection [state]
  (select-keys state [:staking/position :staking/effects :staking/commit-index]))

(defn state-root
  "Root of the execution state. Receipt records and ordering self-hashes are
   excluded to avoid a hash cycle; the committed position, effect log and
   commit index are included."
  [state]
  (domain-root "PRF_APPLICATION_STAKING_STORE_STATE_V1"
               (state-projection state)))

(defn effects-root [effect-list]
  (domain-root "PRF_APPLICATION_STAKING_EFFECTS_V1" effect-list))

(defn receipt-root [receipt]
  (domain-root "PRF_APPLICATION_STAKE_TRANSITION_RECEIPT_V1"
               (dissoc receipt :receipt/root)))

(defn valid-receipt? [receipt]
  (try
    (let [tx (:receipt/transaction-ordering receipt)
          committed-position (:receipt/position receipt)
          committed-effects (:receipt/effects receipt)
          before (:receipt/store-state-before receipt)
          after (:receipt/store-state-after receipt)
          committed-operation (peek (:position/operations committed-position))]
      (and (= receipt-schema (:receipt/schema receipt))
           (map? before) (map? after) (map? committed-position)
           (map? (:staking/position before))
           (integer? (:staking/commit-index before))
           (integer? (:staking/commit-index after))
           (integer? (:receipt/commit-index receipt))
           (vector? (:staking/effects before))
           (vector? (:staking/effects after))
           (vector? committed-effects)
           (string? (:operation/id receipt))
           (ref/valid-sha256-ref? (:operation/input-root receipt))
           (ref/valid-sha256-ref? (:position/predecessor-root receipt))
           (ref/valid-sha256-ref? (:position/successor-root receipt))
           (= (:position/successor-root receipt)
              (staking/position-root committed-position))
           (= (:position/predecessor-root receipt)
              (staking/position-root (:staking/position before)))
           (empty? (staking/conservation-errors (:staking/position before)))
           (empty? (staking/conservation-errors committed-position))
           (= (:operation/id receipt) (:operation/id committed-operation))
           (= (:operation/input-root receipt) (:operation/input-root committed-operation))
           (= (:receipt/operation-kind receipt) (:operation/kind committed-operation))
           (= (:receipt/terminal-outcome-root receipt)
              (get-in committed-operation [:operation/inputs :outcome/root]))
           (= (:receipt/disposition receipt)
              (when (:receipt/terminal-outcome-root receipt)
                (:operation/kind committed-operation)))
           (= (:receipt/position-status receipt) (:position/status committed-position))
           (= (:store/predecessor-root receipt) (state-root before))
           (= (:store/successor-root receipt) (state-root after))
           (= committed-position (:staking/position after))
           (= (:receipt/commit-index receipt) (:staking/commit-index after))
           (= (inc (:staking/commit-index before)) (:staking/commit-index after))
           (= (:staking/effects after)
              (into (:staking/effects before) committed-effects))
           (= (:effects/root receipt) (effects-root committed-effects))
           (:valid? (effects/validate-effects committed-effects))
           (:valid? (ordering/verify-ordering tx))
           (= :prf.application-staking/transition (:transaction/action tx))
           (= :application-stake-position (:transaction/scope tx))
           (= {:position/root (:position/predecessor-root receipt)}
              (:transaction/expected tx))
           (= {:position/root (:position/predecessor-root receipt)}
              (:transaction/observed tx))
           (= (:operation/input-root receipt) (:transaction/input-root tx))
           (= (:receipt/commit-index receipt) (:transaction/commit-index tx))
           (= [:application-stake (:application/root committed-position)
               (:position/id committed-position)]
              (:transaction/conflict-key tx))
           (= (:store/predecessor-root receipt) (:transaction/state-before-root tx))
           (= (:store/successor-root receipt) (:transaction/state-after-root tx))
           (= (:effects/root receipt) (:transaction/effects-root tx))
           (= (:receipt/previous-transaction-hash receipt)
              (:transaction/previous-transaction-hash tx))
           (ref/valid-sha256-ref? (:receipt/root receipt))
           (= (:receipt/root receipt) (receipt-root receipt))))
    (catch Exception _ false)))

(defn- transition-errors [position command result]
  (if-not (:accepted? result)
    [:kernel-transition-rejected]
    (let [next-position (:position result)]
      (if-not (and (map? next-position)
                   (vector? (:position/operations next-position)))
        [:invalid-successor-shape]
        (let [op (peek (:position/operations next-position))
              before-root (staking/position-root position)
              after-root (staking/position-root next-position)
              effect-list (or (:effects result) [])]
          (cond-> []
            (not= (:operation/id command) (:operation/id op))
            (conj :operation-id-mismatch)
            (not= (:operation/input-root command) (:operation/input-root op))
            (conj :operation-input-root-mismatch)
            (seq (staking/conservation-errors next-position))
            (conj :successor-position-invalid)
            (not (vector? effect-list)) (conj :effects-not-a-vector)
            (not (and (vector? effect-list)
                      (:valid? (effects/validate-effects effect-list))))
            (conj :invalid-effects)
            (some (fn [effect]
                    (or (not= (:operation/id command) (:effect/operation-id effect))
                        (not= before-root (:effect/predecessor-root effect))
                        (not= after-root (:effect/successor-root effect))))
                  effect-list)
            (conj :effect-transition-binding-mismatch)))))))

(defn- reject [reason & [details]]
  (cond-> {:status :rejected :reason reason}
    details (assoc :details details)))

(defn- derive-commit [state command]
  (let [operation-id (:operation/id command)
        input-root (:operation/input-root command)
        existing (get-in state [:staking/receipts operation-id])
        position (:staking/position state)
        before-root (staking/position-root position)]
    (cond
      existing
      (if (= input-root (:operation/input-root existing))
        {:status :idempotent-replay
         :receipt existing
         :position (:receipt/position existing)
         :effects (:receipt/effects existing)}
        (reject :operation-id-conflict))

      (not (ref/valid-sha256-ref? input-root))
      (reject :invalid-operation-input-root)

      (not= before-root (:position/predecessor-root command))
      (reject :stale-predecessor
              {:expected (:position/predecessor-root command)
               :observed before-root})

      :else
      (let [result (try
                     ((:transition-fn command) position)
                     (catch Exception _ nil))
            errors (transition-errors position command result)]
        (if (seq errors)
          (reject (first errors) {:errors errors})
          (let [successor (:position result)
                effect-list (or (:effects result) [])
                commit-index (inc (:staking/commit-index state))
                next-state (-> state
                               (assoc :staking/position successor
                                      :staking/commit-index commit-index)
                               (update :staking/effects into effect-list))
                base {:receipt/schema receipt-schema
                      :operation/id operation-id
                      :operation/input-root input-root
                      :position/predecessor-root before-root
                      :position/successor-root (staking/position-root successor)
                      :store/predecessor-root (state-root state)
                      :store/successor-root (state-root next-state)
                      :receipt/store-state-before (state-projection state)
                      :receipt/store-state-after (state-projection next-state)
                      :effects/root (effects-root effect-list)
                      :receipt/previous-transaction-hash
                      (:staking/last-transaction-hash state)
                      :receipt/commit-index commit-index
                      :receipt/operation-kind
                      (:operation/kind (peek (:position/operations successor)))
                      :receipt/terminal-outcome-root
                      (get-in (peek (:position/operations successor))
                              [:operation/inputs :outcome/root])
                      :receipt/disposition (:disposition result)
                      :receipt/position-status (:position/status successor)
                      :receipt/position successor
                      :receipt/effects effect-list}
                ordering-input {:transaction-ordering/schema
                                ordering/ordering-v2-schema
                                :transaction/action :prf.application-staking/transition
                                :transaction/scope :application-stake-position
                                :transaction/conflict-key
                                [:application-stake
                                 (:application/root position)
                                 (:position/id position)]
                                :transaction/input-root input-root
                                :transaction/expected
                                {:position/root before-root}
                                :transaction/observed
                                {:position/root before-root}}]
            {:status :committed
             :state next-state
             :position successor
             :receipt/base base
             :ordering-input ordering-input
             :effects effect-list}))))))

(deftype StakingStore [state-atom]
  transaction/TransactionStore
  (transact! [this conflict-key expected-version transition-fn]
    (let [expected-key [:application-stake
                        (:application/root (:staking/position @state-atom))
                        (:position/id (:staking/position @state-atom))]]
      (if (and (some? conflict-key) (not= conflict-key expected-key))
        (reject :conflict-key-mismatch)
        (loop []
          (let [current @state-atom
                version (:staking/store-version current)]
            (if (and (some? expected-version) (not= expected-version version))
              {:status :contention :reason :version-mismatch
               :expected-version expected-version :observed-version version}
              (let [result (transition-fn current)]
                (if-not (= :committed (:status result))
                  result
                  (let [base-state (:state result)
                        tx (ordering/transaction-ordering
                            (merge (:ordering-input result)
                                   {:transaction/commit-index
                                    (:staking/commit-index base-state)
                                    :transaction/previous-transaction-hash
                                    (:staking/last-transaction-hash current)
                                    :transaction/state-before-root (state-root current)
                                    :transaction/state-after-root (state-root base-state)
                                    :transaction/effects-root
                                    (effects-root (:effects result))}))
                        operation-id (get-in result [:receipt/base :operation/id])
                        receipt (-> (:receipt/base result)
                                    (assoc :receipt/transaction-ordering tx)
                                    (assoc :receipt/root
                                           (receipt-root
                                            (assoc (:receipt/base result)
                                                   :receipt/transaction-ordering tx))))
                        next-state (-> base-state
                                       (assoc-in [:staking/receipts operation-id] receipt)
                                       (assoc :staking/store-version (inc version)
                                              :staking/last-transaction-hash
                                              (:transaction-ordering/hash tx)))]
                    (if (compare-and-set! state-atom current next-state)
                      (assoc result :receipt receipt
                             :transaction-ordering tx
                             :state next-state)
                      (recur)))))))))))
  (transact! [this conflict-key transition-fn]
    (transaction/transact! this conflict-key nil transition-fn)))

(defn new-store
  "Create a single-position in-memory store from a valid kernel position.
   External custody and durable persistence remain backend responsibilities."
  [position]
  (let [errors (staking/conservation-errors position)]
    (when (seq errors)
      (throw (ex-info "Cannot initialize staking store from an invalid position"
                      {:errors errors})))
    (StakingStore.
     (atom {:staking/position position
            :staking/store-version 0
            :staking/commit-index 0
            :staking/last-transaction-hash nil
            :staking/effects []
            :staking/receipts {}}))))

(defn current-position [store]
  (:staking/position @(.state-atom store)))

(defn store-version [store]
  (:staking/store-version @(.state-atom store)))

(defn last-transaction-hash [store]
  (:staking/last-transaction-hash @(.state-atom store)))

(defn committed-effects [store]
  (:staking/effects @(.state-atom store)))

(defn receipt [store operation-id]
  (get-in @(.state-atom store) [:staking/receipts operation-id]))

(defn- replay-result [receipt]
  {:status :idempotent-replay :receipt receipt
   :position (:receipt/position receipt)
   :effects (:receipt/effects receipt)})

(defn execute!
  "Apply a pure kernel transition against the exact current predecessor.

   The command carries the kernel operation input root so the store can bind
   idempotency and the transaction ordering to the exact transition request.
   Position, effect intents and replay receipt publish in one CAS."
  [store {operation-id :operation/id
          input-root :operation/input-root
          predecessor-root :position/predecessor-root
          expected-store-version :expected-store-version
          transition-fn :transition-fn}]
  (let [position (current-position store)
        existing (receipt store operation-id)
        command {:operation/id operation-id
                 :operation/input-root input-root
                 :position/predecessor-root predecessor-root
                 :transition-fn transition-fn}
        conflict-key [:application-stake
                      (:application/root position)
                      (:position/id position)]]
    (if-not (and (string? operation-id)
                 (ref/valid-sha256-ref? input-root)
                 (ref/valid-sha256-ref? predecessor-root)
                 (fn? transition-fn))
      (reject :invalid-command)
      (cond
        (and existing (= input-root (:operation/input-root existing)))
        (replay-result existing)

        existing (reject :operation-id-conflict)

        :else
        (let [result (transaction/transact!
                      store conflict-key expected-store-version
                      #(derive-commit % command))
              committed-retry (when (= :contention (:status result))
                                (receipt store operation-id))]
          (cond
            (and committed-retry
                 (= input-root (:operation/input-root committed-retry)))
            (replay-result committed-retry)

            committed-retry (reject :operation-id-conflict)

            :else result))))))
