(ns resolver-sim.protocols.research-withdrawal
  "Application-specific adapter for the generic PRF replay kernel.

   Every mutation enters through SimulationAdapter/dispatch-action; the normal
   replay engine owns event ordering, trace capture, and invariant checks."
  (:require [resolver-sim.protocols.protocol :as proto]
            [resolver-sim.research.challenge-reference :as challenge]
            [resolver-sim.research.withdrawal :as withdrawal]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]))

(defn- root [value]
  (ref/sha256-ref (canonical/domain-hash :research-ratification-v1
                                        {:reference/domain :eas-withdrawal-operation
                                         :reference/value value})))

(defn independent-allocation
  "Reproduce largest-remainder funding through integer quotient/remainder
   arithmetic, independently of the exact-math allocator used by the model."
  [{:keys [available claims]}]
  (let [denominator (reduce + (map :requested claims))
        bases (mapv (fn [index claim]
                      (let [numerator (* available (:requested claim))]
                        {:index index :owner (:owner claim)
                         :funded (quot numerator denominator)
                         :remainder (rem numerator denominator)}))
                    (range) claims)
        units-left (- available (reduce + 0 (map :funded bases)))
        extras (set (map :index
                         (take units-left (sort-by (juxt (comp - :remainder) :index) bases))))]
    {:rows (into {} (map (fn [{:keys [index owner funded]}]
                           [owner (+ funded (if (extras index) 1 0))]) bases))
     :available available :requested denominator}))

(defn- invariant-result [world]
  (let [case (:research/case world)
        allocation (:research/allocation world)
        reproduction (:research/reproduction world)
        settlement (:research/settlement world)
        challenge (:research/challenge world)
        paid-total (reduce + 0 (vals (:paid settlement {})))
        funded-total (reduce + 0 (map :funded-entitlement (vals (:rows settlement {}))))
        outstanding-total (- funded-total paid-total)
        errors (cond-> []
                 (and allocation
                      (not= (:available case) (:liability allocation)))
                 (conj :allocation-does-not-use-available-pool)
                 (and allocation
                      (not= (:restricted case) (:restricted-cash allocation)))
                 (conj :allocation-changed-restricted-capital)
                 (and allocation reproduction
                      (not= (into {} (map (fn [[owner row]]
                                            [owner (:funded-entitlement row)])
                                          (:rows allocation)))
                            (:rows reproduction)))
                 (conj :independent-reproduction-mismatch)
                 (and settlement
                      (not= (:cash settlement) (- (:available case) paid-total)))
                 (conj :settlement-available-cash-mismatch)
                 (and settlement
                      (neg? outstanding-total))
                 (conj :settlement-outstanding-liability-mismatch)
                 (and settlement
                      (some (fn [[owner row]]
                              (or (> (get-in settlement [:paid owner] 0)
                                     (:funded-entitlement row))
                                  (not= (:unmet-request row)
                                        (- (:requested row) (:funded-entitlement row)))))
                            (:rows settlement)))
                 (conj :settlement-exceeds-fixed-entitlement)
                 (and allocation (= paid-total funded-total)
                      (not= 30 (get-in allocation [:unmet-request])))
                 (conj :unmet-request-accounting-mismatch)
                 (and settlement
                      (not (:valid? (withdrawal/accounting-check
                                     {:opening-available (:available case)
                                      :opening-restricted (:restricted case) :credits 0
                                      :payments (reduce + 0 (vals (:paid settlement)))
                                      :closing-available (:cash settlement)
                                      :closing-restricted (:restricted settlement)}))))
                 (conj :settlement-accounting-invalid)
                 (and challenge
                      (not (every? true? (vals (:invariants challenge)))))
                 (conj :research-challenge-lifecycle-invariant-failed))]
    {:ok? (empty? errors)
     :violations (when (seq errors)
                   (into {} (map (fn [error] [error {:holds? false}]) errors)))}))

(deftype ResearchWithdrawalProtocol []
  proto/SimulationAdapter
  (protocol-id [_] "research-v1")
  (init-world [_ scenario]
    {:block-time (get scenario :initial-block-time 1000)
     :params {:scenario-id (:scenario-id scenario)}
     :research/case (or (get-in scenario [:protocol-params :research-case])
                        withdrawal/reference-case)
     :research/transitions []})
  (build-execution-context [_ agents protocol-params]
    {:agent-index (into {} (map (juxt :id identity) agents))
     :protocol-params protocol-params})
  (dispatch-action [_ _ world event]
    (let [action (if (keyword? (:action event)) (name (:action event)) (str (:action event)))
          params (:params event)
          record-transition (fn [next kind evidence]
                              (update next :research/transitions conj
                                      {:seq (:seq event) :kind kind :evidence evidence}))]
      (try
        (case action
          "research-withdrawal-allocate"
          (let [allocation (withdrawal/protected-allocation (:research/case world))
                operation-root (root {:scenario (get-in world [:params :scenario-id])
                                      :allocation allocation})
                settlement (withdrawal/settlement-state
                            {:cash (:available (:research/case world))
                             :restricted (:restricted (:research/case world))
                             :rows (:rows allocation) :operation-root operation-root})
                next (assoc world :research/allocation allocation
                                  :research/operation-root operation-root
                                  :research/settlement settlement)]
            {:ok true :world (record-transition next :withdrawal/allocated allocation)})

          "research-withdrawal-reproduce"
          (let [reproduction (independent-allocation (:research/case world))
                next (assoc world :research/reproduction reproduction)]
            {:ok true :world (record-transition next :withdrawal/independently-reproduced
                                                reproduction)})

          "research-withdrawal-settle"
          (let [owner (:owner params)
                amount (:amount params)
                result (withdrawal/settle
                        (:research/settlement world)
                        {:id (:operation-id params) :owner owner :recipient (:recipient params)
                         :amount amount :basis-root (:research/operation-root world)
                         :authorized? (:authorized? params)
                         :transfer-result (:transfer-result params)})]
            (if (#{:paid :replayed} (:status result))
              (let [next (assoc world :research/settlement (:state result))]
                {:ok true :world (record-transition next :withdrawal/settled result)})
              {:ok false :error (:reason result) :extra result}))

          "research-withdrawal-corrupt-restricted"
          (let [delta (or (:delta params) -1)
                settlement (:research/settlement world)]
            (if (and settlement (integer? delta) (not (zero? delta)))
              (let [next (update-in world [:research/settlement :restricted] + delta)]
                {:ok true :world (record-transition next :negative-control/restricted-capital
                                                    {:delta delta})})
              {:ok false :error :negative-control-requires-settlement
               :extra {:settlement-present? (some? settlement) :delta delta}}))

          "research-challenge-lifecycle"
          (let [workflow (challenge/execute-reference
                          {:subject-root (root {:scenario (get-in world [:params :scenario-id])
                                                :withdrawal (:research/allocation world)})
                           :evidence-root (root {:allocation (:research/allocation world)
                                                 :reproduction (:research/reproduction world)})
                           :strategy (:strategy params)
                           :challenge-valid? (:oracle/challenge-valid? params)
                           :payoff-costs (:payoff-costs params)})
                next (assoc world :research/challenge workflow)]
            {:ok true :world (record-transition next :research/challenge-closed
                                                (select-keys workflow
                                                             [:root :accounting :invariants
                                                              :strategy/id :strategy/payoff]))})

          {:ok false :error :unknown-research-action :extra {:action action}})
        (catch Exception e
          {:ok false :error :research-transition-rejected
           :extra {:message (.getMessage e)}}))))
  (check-invariants-single [_ world] (invariant-result world))
  (check-invariants-transition [_ before after]
    (let [before-settlement (:research/settlement before)
          after-settlement (:research/settlement after)
          nondecreasing (every? (fn [[owner paid]]
                                  (>= (get-in after-settlement [:paid owner] 0) paid))
                                (:paid before-settlement {}))
          restricted-stable (or (nil? before-settlement)
                                (= (:restricted before-settlement)
                                   (:restricted after-settlement)))
          valid? (and nondecreasing restricted-stable)]
      {:ok? valid? :violations (when-not valid? {:settlement-transition-invalid
                                                 {:holds? false}})}))
  (world-snapshot [_ world]
    (dissoc world :params))
  (available-actions [_ _world _actor] [])
  (resolve-id-alias [_ event _aliases] {:ok true :event event})
  (created-id [_ _action _extra] nil)
  (open-entities [_ _world] [])
  (project-state [_ world query] (get-in world query)))

(def protocol (ResearchWithdrawalProtocol.))
