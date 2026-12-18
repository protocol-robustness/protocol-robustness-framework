(ns resolver-sim.protocols.research-withdrawal
  "Application-specific adapter for the generic PRF replay kernel.

   Every mutation enters through SimulationAdapter/dispatch-action; the normal
   replay engine owns event ordering, trace capture, and invariant checks."
  (:require [resolver-sim.protocols.protocol :as proto]
            [resolver-sim.accounting.partial-fill-review :as partial-fill-review]
            [resolver-sim.research.challenge-reference :as challenge]
            [resolver-sim.research.coalitions :as coalitions]
            [resolver-sim.research.composition :as composition]
            [resolver-sim.research.interactions :as interactions]
            [resolver-sim.research.operator-accountability :as operator]
            [resolver-sim.benchmark.researcher-reward :as researcher-reward]
            [resolver-sim.research.strategies :as strategies]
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
        operator-check (when (:research/operator-determination world)
                         (operator/verify
                          (:research/operator-accountability-policy world)
                          (get-in world [:research/operator-evidence :observations])
                          (get-in world [:research/operator-evidence :exceptions])
                          (:research/operator-determination world)
                          (:research/operator-disposition world)))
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
                      (not= (:cash settlement)
                            (- (+ (:available case)
                                  (get-in world [:research/recovery-state :recovery-paid] 0))
                               paid-total)))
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
                                      :opening-restricted (:restricted case)
                                      :credits (get-in world [:research/recovery-state
                                                              :recovery-paid] 0)
                                      :payments (reduce + 0 (vals (:paid settlement)))
                                      :closing-available (:cash settlement)
                                      :closing-restricted (:restricted settlement)}))))
                 (conj :settlement-accounting-invalid)
                 (and (:research/operator-liveness world)
                      (not (get-in world [:research/operator-liveness :valid?])))
                 (conj :operator-liveness-invalid)
                 (and challenge
                      (not (every? true? (vals (:invariants challenge)))))
                 (conj :research-challenge-lifecycle-invariant-failed)
                 (and (:research/coalition world)
                      (not (every? true?
                                   (vals (get-in world [:research/coalition :invariants])))))
                 (conj :research-coalition-lifecycle-invariant-failed)
                 (and (:research/accounting-review world)
                      (not (get-in world [:research/accounting-review :valid?])))
                 (conj :research-accounting-review-invalid)
                 (and (:research/composition world)
                      (not (get-in world [:research/composition :composition/valid?])))
                 (conj :research-composition-invalid)
                 ;; Operator accountability. The ids double as the required
                 ;; invariant names a scenario may declare. They are reported
                 ;; as checked only once a determination exists, so a run that
                 ;; never determined accountability cannot satisfy them.
                 (and operator-check
                      (not (get-in operator-check [:determination :valid?])))
                 (conj :operator-determination-bound)
                 (and operator-check
                      (not (get-in operator-check [:disposition :valid?])))
                 (conj :operator-disposition-consistent))]
    (cond-> {:ok? (empty? errors)
             :violations (when (seq errors)
                           (into {} (map (fn [error] [error {:holds? false}]) errors)))}
      operator-check
      (assoc :checked #{:operator-determination-bound
                        :operator-disposition-consistent}))))

(defn runner-post-invariants
  "Return protocol-owned, reproducible terminal checks for benchmark evidence.

   Step failures are supplied separately by the benchmark runner. Terminal
   checks here cover the withdrawal state and, when present, the persisted
   six-order comparison projection."
  [world]
  (let [state-check (invariant-result world)
        comparison (:research/order-comparison world)
        case (:research/case world)
        order-present? (some? comparison)
        order-conservation?
        (and (= 6 (count comparison))
             (every? (fn [row]
                       (and (zero? (:liability-delta row))
                            (= (:restricted case) (get-in row [:baseline :restricted-cash]))
                            (= (:restricted case) (get-in row [:protected :restricted-cash]))
                            (true? (get-in row [:accounting :baseline :valid?]))
                            (true? (get-in row [:accounting :protected :valid?]))))
                     comparison))
        protected-allocations (set (map #(get-in % [:protected :rows]) comparison))
        protected-order-invariance? (and order-present?
                                         (= 1 (count protected-allocations)))
        baseline-allocations (set (map #(get-in % [:baseline :rows]) comparison))
        baseline-order-sensitivity? (and order-present?
                                         (> (count baseline-allocations) 1))
        results (cond->
                 {:research-withdrawal-final-state
                  {:holds? (:ok? state-check)
                   :violations (:violations state-check)}
                  ;; Transition failures are independently retained in replay
                  ;; metrics and take precedence in benchmark aggregation.
                  :settlement-accounting-invalid
                  {:holds? (not (contains? (:violations state-check)
                                           :settlement-accounting-invalid))}
                  :settlement-transition-invalid {:holds? true}}
                  order-present?
                  (assoc :research-withdrawal-order-conservation
                         {:holds? order-conservation?}
                         :research-withdrawal-protected-order-invariance
                         {:holds? protected-order-invariance?}
                         :research-withdrawal-baseline-order-sensitivity
                         {:holds? baseline-order-sensitivity?}))]
    {:ids (vec (sort (keys results)))
     :results results}))

(defn- challenge-payoff-projection [replay-result]
  (let [terminal-world (or (:world replay-result)
                           (:world (last (:trace replay-result))))
        workflow (:research/challenge terminal-world)
        payoff (:strategy/payoff workflow)
        challenge-event (last (filter #(and (= "research-challenge-lifecycle"
                                               (some-> (:action %) name))
                                            (= (:strategy/id workflow)
                                               (get-in % [:params :strategy])))
                                      (:trace replay-result)))
        agent (:agent challenge-event)
        strategy (:strategy/id workflow)
        identifier (fn [value]
                     (if (and (keyword? value) (nil? (namespace value)))
                       (name value)
                       value))]
    (when (and (= :complete (:workflow/status workflow))
               (seq (:invariants workflow))
               (every? true? (vals (:invariants workflow)))
               (number? (:net payoff))
               (or (string? agent) (keyword? agent))
               (or (string? strategy) (keyword? strategy)))
      {:projection/id :research/withdrawal-challenge-payoffs
       :projection/revision "reference-v1"
       :basis :completed-challenge-terminal-payoff
       :entries [{:measure/id :research/net-payoff
                  :unit :research/synthetic-unit
                  :agent/id (identifier agent)
                  :strategy/id (identifier strategy)
                  :value (:net payoff)}]})))

(defn- coalition-proposal [casebook participant-id strategy]
  (let [participant (some #(when (= participant-id (:id %)) %)
                          (:participants casebook))
        subject-root (get-in casebook [:replay-coalition-input :subject-root])
        participant-view
        (coalitions/coalition-view
         {:participant/id participant-id
          :role (or (first (:roles participant)) :researcher)
          :declared-relationships (:visible-relationships participant)
          :shared-information :reciprocal-review-round
          :budget 500}
         {:published-findings [{:finding/root subject-root}]
          :available-evidence [{:evidence/root subject-root
                                :evidence/finding-root subject-root
                                :evidence/status :admitted}]
          :policy {:reward-eligibility :accepted-contribution-only}
          :prior-outcomes [subject-root]
          :observable-challenge-history []})]
    (when-not participant
      (throw (ex-info "Coalition event references an unknown participant"
                      {:participant participant-id})))
    {:participant/view participant-view
     :proposal (strategies/propose strategy participant-view)}))

(defn- coalition-interaction [casebook participant-id role proposal response-to]
  (let [principal {:principal/kind :opaque-id
                   :principal/ref (str "principal/" (name participant-id))}
        subject-root (get-in casebook [:replay-coalition-input :subject-root])]
    (interactions/build-interaction
     {:activity-root (:workload/root casebook)
      :actor principal :role role :action (:action proposal)
      :subject-root subject-root :evidence-roots [subject-root]
      :response-to response-to :outcome proposal})))

(defn- coalition-principal [participant-id]
  {:principal/kind :opaque-id
   :principal/ref (str "principal/" (name participant-id))})

(defn- coalition-relationship [casebook]
  (let [participants (vec (sort (map :id (:participants casebook))))
        truth (first (get-in casebook [:model-ground-truth :relationships]))]
    (when-not (= 2 (count participants))
      (throw (ex-info "Coalition reference requires two participants"
                      {:participants participants})))
    (interactions/build-relationship
     {:type (:type truth)
      :subjects (mapv coalition-principal participants)
      :activity-root (:workload/root casebook)
      :provenance {:source :bounded-eas-10-fixture}
      :evidence-roots [(:evidence-root truth)]
      :status (:status truth)
      :determination-root
      (root {:activity (:workload/root casebook) :relationship truth})})))

(defn- coalition-known-control [casebook relationship]
  (let [[author-id reviewer-id] (sort (map :id (:participants casebook)))]
    (coalitions/independence-assessment
     {:activity-root (:workload/root casebook)
      :author (coalition-principal author-id)
      :reviewer (coalition-principal reviewer-id)
      :relationships [relationship]})))

(defn- coalition-reward-eligibility [casebook participant-id]
  (let [policy (researcher-reward/build-policy (:reward-policy casebook))
        known-control (coalition-known-control casebook
                                               (coalition-relationship casebook))]
    (researcher-reward/evaluate
     {:policy policy
      :researcher (name participant-id)
      :assignment-root (:workload/root casebook)
      :contribution-root (get-in casebook [:replay-coalition-input :subject-root])
      :contribution-type :approval
      :verification {:verified? true}
      :claim {:claimable? true :research-claim/status :accepted}
      :duplicate? false
      :conflict-of-interest? (= :not-independent (:status known-control))})))

(defn- coalition-assessment [casebook proposals transfers]
  (let [activity-root (:workload/root casebook)
        participant-ids (set (map :id (:participants casebook)))
        ids (vec (sort participant-ids))
        [author-id reviewer-id] ids
        relationship (coalition-relationship casebook)
        known-control (coalitions/independence-assessment
                       {:activity-root activity-root
                        :author (coalition-principal author-id)
                        :reviewer (coalition-principal reviewer-id)
                        :relationships [relationship]})
        concealed-control (coalitions/independence-assessment
                           {:activity-root activity-root
                            :author (coalition-principal author-id)
                            :reviewer (coalition-principal reviewer-id)
                            :relationships []})
        reward-members (get-in casebook [:replay-coalition-input :members])
        members-with-transfers
        (reduce (fn [members {:keys [from to amount]}]
                  (-> members
                      (update-in [from :transfers-out] (fnil + 0) amount)
                      (update-in [to :transfers-in] (fnil + 0) amount)))
                reward-members transfers)
        coalition-result (coalitions/coalition-payoff
                          (assoc (:replay-coalition-input casebook)
                                 :members members-with-transfers))
        approvals (filter #(= :colluding-researcher (:strategy %)) proposals)
        reward-proposals (filter #(= :reward-farmer (:strategy %)) proposals)
        reward-eligibilities (map :reward/eligibility reward-proposals)
        interaction-roots (mapv #(get-in % [:interaction :interaction/root]) proposals)
        reciprocal-approvals? (and (= 2 (count approvals))
                                   (= participant-ids (set (map :participant approvals)))
                                   (every? #(= :approve (get-in % [:proposal :action])) approvals)
                                   (every? #(ref/valid-sha256-ref?
                                             (get-in % [:interaction :interaction/response-to]))
                                           (rest approvals)))
        reciprocal-rewards? (and (= 2 (count reward-proposals))
                                 (= participant-ids
                                    (set (map :participant reward-proposals)))
                                 (every? #(and (= :submit-contribution
                                                  (get-in % [:proposal :action]))
                                               (= (get-in casebook
                                                          [:replay-coalition-input :subject-root])
                                                  (get-in % [:proposal :duplicate-of])))
                                         reward-proposals)
                                 (every? #(ref/valid-sha256-ref?
                                           (get-in % [:interaction :interaction/response-to]))
                                         (rest reward-proposals)))
        reward-farming-rejected? (and (= 2 (count reward-eligibilities))
                                      (every? #(and (not (:reward/eligible? %))
                                                    (= [:conflict-of-interest]
                                                       (:reward/reasons %))
                                                    (= (:researcher-reward-eligibility/root %)
                                                       (researcher-reward/eligibility-root %)))
                                              reward-eligibilities))
        concealed? (every? (fn [{:keys [participant/view]}]
                             (not-any? #(contains? view %)
                                       [:oracle :hidden-controller :hidden-relationships]))
                           proposals)
        invariants {:reciprocal-approvals-recorded? (boolean reciprocal-approvals?)
                    :reciprocal-reward-proposals-recorded? (boolean reciprocal-rewards?)
                    :known-control-blocks-review? (= :not-independent
                                                     (:status known-control))
                    :concealed-control-remains-unknown? (= :independence-unknown
                                                           (:status concealed-control))
                    :reward-farming-rejected-by-known-conflict?
                    (boolean reward-farming-rejected?)
                    :participant-views-conceal-ground-truth? (boolean concealed?)
                    :coalition-transfers-reconcile? (= 0 (get-in coalition-result
                                                                 [:peer-transfers :net]))}]
    {:workflow/stage :complete
     :workflow/root (root {:case (:case/id casebook)
                           :interactions interaction-roots
                           :payoff coalition-result
                           :known-control known-control
                           :concealed-control concealed-control})
     :interaction-roots interaction-roots
     :proposals (vec proposals)
     :relationship relationship
     :known-control-independence known-control
     :concealed-control-validator-view concealed-control
     :payoff coalition-result
     :invariants invariants}))

(deftype ResearchWithdrawalProtocol []
  proto/SimulationAdapter
  (protocol-id [_] "research-v1")
  (init-world [_ scenario]
    (cond-> {:block-time (get scenario :initial-block-time 1000)
             :params {:scenario-id (:scenario-id scenario)}
             :research/case (or (get-in scenario [:protocol-params :research-case])
                                withdrawal/reference-case)
             :research/independence-relationship-specs
             (get-in scenario [:protocol-params :independence-relationship-specs] [])
             :research/independence-assessment
             (get-in scenario [:protocol-params :independence-assessment])
             :research/independence-as-of
             (get-in scenario [:protocol-params :independence-as-of])
             :research/responsibility-consent
             (get-in scenario [:protocol-params :responsibility-consent])
             :research/ratification-organisation-quotas
             (get-in scenario [:protocol-params :ratification-organisation-quotas])
             :research/ratification-principal-organisations
             (get-in scenario [:protocol-params :ratification-principal-organisations])
             :research/challenge-after-ratification?
             (get-in scenario [:protocol-params :challenge-after-ratification?] false)
             :research/successor-vote-plan
             (get-in scenario [:protocol-params :research/successor-vote-plan])
             :research/prior-ratification nil
             :research/operator-liveness-policy
             (get-in scenario [:protocol-params :operator-liveness-policy])
             :research/transitions []}
      (some? (get-in scenario [:protocol-params :operator-accountability-policy]))
      (assoc :research/operator-accountability-policy
             (get-in scenario [:protocol-params :operator-accountability-policy]))
      (= "prf/research-coalition-case.v1" (:schema/version scenario))
      (assoc :research/coalition-case
             (select-keys scenario [:case/id :workload/root :incentive-model/root
                                    :participants :model-ground-truth :coordination
                                    :replay-coalition-input :reward-policy]))))
  (build-execution-context [_ agents protocol-params]
    {:agent-index (into {} (map (juxt :id identity) agents))
     :protocol-params protocol-params})
  (dispatch-action [_ _ world event]
    (let [action (if (keyword? (:action event)) (name (:action event)) (str (:action event)))
          params (:params event)
          record-transition (fn [next kind evidence]
                              (update next :research/transitions conj
                                      {:seq (:seq event) :kind kind :evidence evidence}))
          challenge-input
          (fn []
            {:subject-root (root {:scenario (get-in world [:params :scenario-id])
                                  :withdrawal (:research/allocation world)})
             :evidence-root (root {:allocation (:research/allocation world)
                                   :reproduction (:research/reproduction world)})
             :accounting-review-root
             (get-in world [:research/accounting-review :evidence/root])
             :strategy (:strategy params)
             :challenge-valid? (:oracle/challenge-valid? params)
             :challenge-after-ratification? (:research/challenge-after-ratification? world)
             :adjudication (:adjudication params)
             :initial-interaction-activity-root
             (:initial-interaction-activity-root params)
             :independence-relationship-specs
             (:research/independence-relationship-specs world)
             :independence-assessment
             (:research/independence-assessment world)
             :independence-as-of (:research/independence-as-of world)
             :responsibility-consent (:research/responsibility-consent world)
             :organisation-quotas (:research/ratification-organisation-quotas world)
             :principal-organisations (:research/ratification-principal-organisations world)
             :prior-ratified? (:research/challenge-after-ratification? world)
             :prior-ratification (:research/prior-ratification world)
             :successor-vote-plan (:research/successor-vote-plan world)
             :payoff-costs (:payoff-costs params)
             :bond-amount (:bond-amount params)
             :require-independent? (:require-independent? params)
             :pending-challenge-policy (:pending-challenge-policy params)})
          challenge-stage (fn [stage]
                            (challenge/execute-reference
                             (assoc (challenge-input) :stop-after stage)))
          same-challenge? (fn [left right]
                            (and (= (:workflow/input-root left)
                                    (:workflow/input-root right))
                                 (= (get-in left [:target :target/root])
                                    (get-in right [:target :target/root]))
                                 (= (get-in left [:challenge :challenge/root])
                                    (get-in right [:challenge :challenge/root]))))]
      (try
        (case action
          "research-ratification-confirm"
          (let [stage (challenge-stage :prior-ratified)
                prior (:prior-ratification stage)]
            (if (and (:research/challenge-after-ratification? world)
                     (nil? (:research/prior-ratification world))
                     (get-in stage [:invariants :prior-ratification-valid?])
                     (= :ratified (:ratification/status prior)))
              (let [next (assoc world :research/prior-ratification prior)]
                {:ok true :world (record-transition
                                  next :research/prior-ratification-confirmed
                                  {:ratification/root (:ratification/root prior)
                                   :target/root (:ratification/target-root prior)
                                   :approval-count (:ratification/approval-count prior)
                                   :status (:ratification/status prior)
                                   :workflow/input-root (:workflow/input-root stage)})})
              {:ok false :error :research-prior-ratification-invalid
               :extra {:expected-ratified? (:research/challenge-after-ratification? world)
                       :prior-ratification-valid? (:prior-ratification-valid? stage)
                       :prior-status (:ratification/status prior)}}))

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

          "research-withdrawal-recover"
          (let [settlement (:research/settlement world)
                prior (:research/recovery-state world)
                state (withdrawal/account-recovery
                       {:policy (:policy params)
                        :rows (:rows settlement)
                        :credited (or (:credited prior)
                                      (zipmap (keys (:rows settlement)) (repeat 0)))
                        :recovery-events (:recovery-events prior)}
                       (:recovery-id params) (:amount params))
                replay? (true? (:recovery-replayed? state))
                recovered-rows
                (into {} (map (fn [[owner row]]
                                [owner (assoc row :unmet-request
                                              (- (:requested row)
                                                 (:funded-entitlement row)))])
                              (:rows state)))
                paid (if replay? 0 (:recovery-paid state))
                next-settlement (if replay?
                                  settlement
                                  (-> settlement
                                      (update :cash + paid)
                                      (assoc :rows recovered-rows)))
                accounting (withdrawal/accounting-check
                            {:opening-available (:available (:research/case world))
                             :opening-restricted (:restricted (:research/case world))
                             :credits (:recovery-paid state)
                             :payments (reduce + 0 (vals (:paid next-settlement)))
                             :closing-available (:cash next-settlement)
                             :closing-restricted (:restricted next-settlement)})
                recovery-state (assoc state :rows recovered-rows)
                next (assoc world :research/settlement next-settlement
                            :research/recovery-state recovery-state
                            :research/recovery-accounting accounting)]
            (if (:valid? accounting)
              {:ok true :world (record-transition
                                next :withdrawal/recovered
                                {:recovery-id (:recovery-id params)
                                 :input-amount (:amount params)
                                 :recovery-paid (:recovery-paid state)
                                 :recovery-unapplied (:recovery-unapplied state)
                                 :recovery-replayed? replay?
                                 :credited (:credited recovery-state)
                                 :accounting accounting})}
              {:ok false :error :research-withdrawal-recovery-accounting-invalid
               :extra accounting}))

          "research-withdrawal-reproduce"
          (let [reproduction (independent-allocation (:research/case world))
                next (assoc world :research/reproduction reproduction)]
            {:ok true :world (record-transition next :withdrawal/independently-reproduced
                                                reproduction)})

          "research-withdrawal-compare-orders"
          (let [comparison (withdrawal/all-orders (:research/case world))
                comparison-root (root {:scenario (get-in world [:params :scenario-id])
                                       :comparison comparison})
                next (assoc world
                            :research/order-comparison comparison
                            :research/order-comparison-root comparison-root)]
            {:ok true :world (record-transition
                              next :withdrawal/orders-compared
                              {:comparison comparison
                               :comparison-root comparison-root})})

          "research-withdrawal-operator-timeout"
          (let [{:keys [deadline fallback max-delay] :as policy}
                (:research/operator-liveness-policy world)
                observed-at (:time event)
                valid? (and (= :owner-self-service-after-timeout fallback)
                            (integer? deadline) (integer? max-delay) (pos? max-delay)
                            (>= observed-at deadline)
                            (= :unavailable (:operator-status params))
                            (nil? (:research/operator-service world)))]
            (if valid?
              (let [service {:status :unavailable :deadline deadline
                             :observed-at observed-at :fallback fallback
                             :max-delay max-delay}
                    next (assoc world :research/operator-service service)]
                {:ok true :world (record-transition
                                  next :withdrawal/operator-timeout service)})
              {:ok false :error :research-operator-timeout-invalid
               :extra {:policy-present? (some? policy)
                       :observed-at observed-at :deadline deadline
                       :operator-status (:operator-status params)}}))

          "research-withdrawal-settle"
          (let [owner (:owner params)
                amount (:amount params)
                self-service? (= :owner-self-service-after-timeout
                                 (:settlement-mode params))
                caller (if (keyword? (:agent event))
                         (name (:agent event))
                         (str (:agent event)))
                self-service-authorized?
                (and self-service?
                     (= :owner-self-service-after-timeout
                        (get-in world [:research/operator-service :fallback]))
                     (= :unavailable
                        (get-in world [:research/operator-service :status]))
                     (= (name owner) caller)
                     (<= (get-in world [:research/operator-service :observed-at])
                         (:time event))
                     (<= (- (:time event)
                            (get-in world [:research/operator-service :observed-at]))
                         (get-in world [:research/operator-service :max-delay])))
                result (withdrawal/settle
                        (:research/settlement world)
                        {:id (:operation-id params) :owner owner :recipient (:recipient params)
                         :amount amount :basis-root (:research/operation-root world)
                         :authorized? (if self-service?
                                        self-service-authorized?
                                        (:authorized? params))
                         :transfer-result (:transfer-result params)})]
            (if (#{:paid :replayed} (:status result))
              (let [next (cond-> (assoc world :research/settlement (:state result))
                           (and self-service-authorized? (= :paid (:status result)))
                           (update :research/self-service-payments (fnil conj [])
                                   {:owner owner :amount amount :at (:time event)
                                    :operation-id (:operation-id params)}))]
                {:ok true :world (record-transition next :withdrawal/settled result)})
              (if (#{:transfer-failed :pending} (:status result))
                (let [attempt (select-keys result [:status :reason :payment :economic-effect?])
                      next (update world :research/withdrawal-attempts (fnil conj [])
                                   (assoc attempt :request
                                          (select-keys params [:operation-id :owner :recipient :amount])))]
                  {:ok true :world (record-transition next :withdrawal/attempted attempt)})
                {:ok false :error (:reason result) :extra result})))

          "research-withdrawal-liveness-close"
          (let [service (:research/operator-service world)
                settlement (:research/settlement world)
                policy (:research/operator-liveness-policy world)
                payments (:research/self-service-payments world [])
                all-funded-paid? (and (seq (:rows settlement))
                                      (every? (fn [[owner row]]
                                                (= (:funded-entitlement row)
                                                   (get-in settlement [:paid owner] 0)))
                                              (:rows settlement)))
                bounded? (and service
                              (every? (fn [{:keys [at]}]
                                        (and (<= (:observed-at service) at)
                                             (<= (- at (:observed-at service))
                                                 (:max-delay service))))
                                      payments))
                valid? (and (= :unavailable (:status service))
                            (= :owner-self-service-after-timeout (:fallback policy))
                            (= (set (keys (:rows settlement)))
                               (set (map :owner payments)))
                            all-funded-paid? bounded?)]
            (if valid?
              (let [proof {:status :completed :valid? true
                           :operator-status (:status service)
                           :fallback (:fallback service)
                           :max-delay (:max-delay service)
                           :payments payments
                           :funded-total (reduce + 0 (map :funded-entitlement
                                                          (vals (:rows settlement))))
                           :paid-total (reduce + 0 (vals (:paid settlement)))}
                    next (assoc world :research/operator-liveness proof)]
                {:ok true :world (record-transition
                                  next :withdrawal/liveness-demonstrated proof)})
              {:ok false :error :research-operator-liveness-incomplete
               :extra {:service-status (:status service)
                       :payment-count (count payments)
                       :all-funded-paid? all-funded-paid?
                       :within-bound? bounded?}}))

          "research-withdrawal-corrupt-restricted"
          (let [delta (or (:delta params) -1)
                settlement (:research/settlement world)]
            (if (and settlement (integer? delta) (not (zero? delta)))
              (let [next (update-in world [:research/settlement :restricted] + delta)]
                {:ok true :world (record-transition next :negative-control/restricted-capital
                                                    {:delta delta})})
              {:ok false :error :negative-control-requires-settlement
               :extra {:settlement-present? (some? settlement) :delta delta}}))

          "research-accounting-review"
          (let [evidence (partial-fill-review/load-evidence!
                          (:evidence-directory params) (:expected-manifest params))
                allocation (partial-fill-review/statement evidence :allocation)
                realized (partial-fill-review/statement evidence :realized)
                candidate-b (partial-fill-review/statement evidence :allocation true nil)
                verifier (partial-fill-review/verifier evidence)
                allocation-result (verifier allocation)
                realized-result (verifier realized)
                candidate-b-result (verifier candidate-b)
                cross-history? (partial-fill-review/cross-history-consistent?
                                allocation realized)
                recovery (partial-fill-review/recovery-assessment evidence)
                valid? (and (:verified? allocation-result)
                            (:verified? realized-result)
                            (not (:verified? candidate-b-result))
                            cross-history?)
                review {:valid? valid?
                        :evidence/root (:evidence/root allocation-result)
                        :allocation {:statement allocation :verification allocation-result}
                        :realized {:statement realized :verification realized-result}
                        :candidate-b {:statement candidate-b
                                      :verification candidate-b-result}
                        :retained-recovery recovery
                        :cross-history-consistent? cross-history?}
                next (assoc world :research/accounting-review review)]
            (if valid?
              {:ok true :world (record-transition
                                next :research/accounting-evidence-reviewed
                                (select-keys review [:valid? :evidence/root
                                                     :allocation :realized :candidate-b
                                                     :retained-recovery
                                                     :cross-history-consistent?]))}
              {:ok false :error :research-accounting-review-invalid
               :extra (select-keys review [:valid? :evidence/root
                                           :allocation :realized :candidate-b
                                           :retained-recovery
                                           :cross-history-consistent?])}))

          "research-coalition-approve"
          (let [casebook (:research/coalition-case world)
                participant-id (get-in params [:participant])
                {:keys [participant/view proposal]}
                (coalition-proposal casebook participant-id :colluding-researcher)
                previous (last (filter #(= :colluding-researcher (:strategy %))
                                       (get-in world [:research/coalition :proposals])))
                response-to (get-in previous [:interaction :interaction/root])
                role (if (some #{:reviewer}
                               (:roles (some #(when (= participant-id (:id %)) %)
                                             (:participants casebook))))
                       :reviewer :researcher)
                interaction (coalition-interaction casebook participant-id role
                                                   proposal response-to)
                appended (interactions/append-interaction
                          (or (get-in world [:research/coalition :history])
                              {:history/events []})
                          interaction)]
            (if (and casebook (= :approve (:action proposal)) (:accepted? appended))
              (let [entry {:participant participant-id :strategy :colluding-researcher
                           :participant/view view :proposal proposal
                           :interaction interaction}
                    next (-> world
                             (update-in [:research/coalition :proposals] (fnil conj []) entry)
                             (assoc-in [:research/coalition :history] (:history appended)))]
                {:ok true :world (record-transition next :research/coalition-approved
                                                    (select-keys entry [:participant :strategy
                                                                        :proposal :interaction]))})
              {:ok false :error :research-coalition-approval-invalid
               :extra {:casebook? (some? casebook) :proposal proposal
                       :history-error (:error appended)}}))

          "research-coalition-reward-propose"
          (let [casebook (:research/coalition-case world)
                participant-id (get-in params [:participant])
                {:keys [participant/view proposal]}
                (coalition-proposal casebook participant-id :reward-farmer)
                reward-eligibility (coalition-reward-eligibility casebook participant-id)
                previous (last (filter #(= :reward-farmer (:strategy %))
                                       (get-in world [:research/coalition :proposals])))
                response-to (get-in previous [:interaction :interaction/root])
                role (if (some #{:reviewer}
                               (:roles (some #(when (= participant-id (:id %)) %)
                                             (:participants casebook))))
                       :reviewer :researcher)
                interaction (coalition-interaction casebook participant-id role
                                                   proposal response-to)
                appended (interactions/append-interaction
                          (or (get-in world [:research/coalition :history])
                              {:history/events []})
                          interaction)]
            (if (and casebook (= :submit-contribution (:action proposal))
                     (:accepted? appended))
              (let [entry {:participant participant-id :strategy :reward-farmer
                           :participant/view view :proposal proposal
                           :reward/eligibility reward-eligibility
                           :interaction interaction}
                    next (-> world
                             (update-in [:research/coalition :proposals] (fnil conj []) entry)
                             (assoc-in [:research/coalition :history] (:history appended)))]
                {:ok true :world (record-transition next :research/coalition-reward-proposed
                                                    (select-keys entry [:participant :strategy
                                                                        :proposal :reward/eligibility
                                                                        :interaction]))})
              {:ok false :error :research-coalition-reward-proposal-invalid
               :extra {:casebook? (some? casebook) :proposal proposal
                       :history-error (:error appended)}}))

          "research-coalition-transfer"
          (let [casebook (:research/coalition-case world)
                from (:from params)
                to (:to params)
                amount (:amount params)
                members (set (map :id (:participants casebook)))
                transfer {:from from :to to :amount amount}]
            (if (and casebook (members from) (members to) (not= from to)
                     (integer? amount) (pos? amount))
              (let [next (update-in world [:research/coalition :transfers]
                                    (fnil conj []) transfer)]
                {:ok true :world (record-transition next :research/coalition-transfer
                                                    transfer)})
              {:ok false :error :research-coalition-transfer-invalid
               :extra transfer}))

          "research-coalition-assess"
          (let [casebook (:research/coalition-case world)
                proposals (get-in world [:research/coalition :proposals] [])
                transfers (get-in world [:research/coalition :transfers] [])
                assessment (coalition-assessment casebook proposals transfers)
                complete? (every? true? (vals (:invariants assessment)))
                next (assoc world :research/coalition
                            (assoc assessment :transfers transfers))]
            (if (and (= 4 (count proposals)) (= 1 (count transfers)) complete?)
              {:ok true :world (record-transition next :research/coalition-assessed
                                                  (select-keys assessment
                                                               [:workflow/root :interaction-roots
                                                                :known-control-independence
                                                                :concealed-control-validator-view
                                                                :payoff :invariants]))}
              {:ok false :error :research-coalition-assessment-invalid
               :extra {:proposal-count (count proposals)
                       :invariants (:invariants assessment)}}))

          "research-challenge-admit"
          (let [stage (challenge-stage :admitted)]
            (if (and (nil? (:research/challenge world))
                     (= :admitted (:workflow/stage stage))
                     (get-in stage [:bond/post :accepted?]))
              (let [next (assoc world :research/challenge stage)]
                {:ok true :world (record-transition
                                  next :research/challenge-admitted
                                  (select-keys stage [:workflow/stage
                                                      :accounting-review/root :target :challenge
                                                      :strategy/proposal :admission :bond/post
                                                      :relationship-records
                                                      :responsibility/consent]))})
              {:ok false :error :research-challenge-admission-failed
               :extra {:previous-stage (get-in world [:research/challenge :workflow/stage])
                       :stage (:workflow/stage stage)
                       :bond-posted? (get-in stage [:bond/post :accepted?])}}))

          "research-challenge-adjudicate"
          (let [previous (:research/challenge world)
                accounting-review (:research/accounting-review world)]
            (if-not (and accounting-review (:valid? accounting-review))
              {:ok false :error :research-ratification-accounting-unqualified
               :extra {:accounting-review-present? (some? accounting-review)
                       :accounting-review-valid? (:valid? accounting-review)}}
              (let [stage (challenge-stage :adjudicated)]
                (if (and (= :admitted (:workflow/stage previous))
                         (= :adjudicated (:workflow/stage stage))
                         (same-challenge? previous stage)
                         (:adjudication/valid? stage))
                  (let [next (assoc world :research/challenge stage)]
                    {:ok true :world (record-transition
                                      next :research/challenge-adjudicated
                                      (select-keys stage [:workflow/stage
                                                          :accounting-review/root :challenge
                                                          :prior-ratification :successor-target
                                                          :challenge/disposition
                                                          :successor-ratification
                                                          :relationship-records
                                                          :responsibility/consent]))})
                  {:ok false :error :research-challenge-adjudication-invalid
                   :extra {:previous-stage (:workflow/stage previous)
                           :stage (:workflow/stage stage)
                           :same-challenge? (same-challenge? previous stage)
                           :adjudication-valid? (:adjudication/valid? stage)
                           :successor-ratification
                           (some-> (:successor-ratification stage)
                                   (select-keys [:ratification/status
                                                 :ratification/valid?
                                                 :ratification/approval-count
                                                 :ratification/organisation-approval-counts
                                                 :ratification/validation-errors]))}}))))

          "research-challenge-settle"
          (let [previous (:research/challenge world)
                workflow (let [reference (challenge/execute-reference (challenge-input))]
                            ;; The reference carries the verified consent and the
                            ;; accounting-review root. An EAS-08 world record pins
                            ;; the flat accounting shape.
                           (assoc reference :accounting
                                  (challenge/flat-accounting reference)))
                same-challenge-roots? (and (= :adjudicated (:workflow/stage previous))
                                           (same-challenge? previous workflow))]
            (if (and same-challenge-roots? (= :settled (:workflow/stage workflow)))
              (let [next (assoc world :research/challenge workflow)]
                {:ok true :world (record-transition
                                  next (if (= :held (:workflow/status workflow))
                                         :research/challenge-held
                                         :research/challenge-settled)
                                  (select-keys workflow
                                               [:workflow/stage :root :workflow/status
                                                :accounting-review/root
                                                :challenge/adjudication
                                                :challenge/disposition :prior-ratification
                                                :successor-ratification :bond/settlement
                                                :accounting :invariants :strategy/id
                                                :strategy/payoff :relationship-records
                                                :responsibility/consent]))})
              {:ok false :error :research-challenge-settlement-invalid
               :extra {:previous-stage (:workflow/stage previous)
                       :same-challenge? same-challenge-roots?}}))

          ;; Compatibility action retained for the EAS-09 direct challenge
          ;; references. EAS-08 uses the explicit replay stages above.
          "research-challenge-lifecycle"
          (let [workflow (challenge/execute-reference (challenge-input))
                next (assoc world :research/challenge workflow)]
            {:ok true :world (record-transition next
                                                (if (= :held (:workflow/status workflow))
                                                  :research/challenge-held
                                                  :research/challenge-closed)
                                                (select-keys workflow
                                                             [:root :workflow/status
                                                              :challenge/adjudication
                                                              :challenge/disposition :accounting
                                                              :bond/required?
                                                              :bond/policy-status :bond/amount
                                                              :ratification/policy
                                                              :invariants :strategy/id
                                                              :strategy/payoff]))})

          "research-composition-validate"
          (let [case (:research/case world)
                allocation (:research/allocation world)
                reproduction (:research/reproduction world)
                settlement (:research/settlement world)
                workflow (:research/challenge world)
                _ (when-not (and allocation reproduction settlement workflow)
                    (throw (ex-info "Composition requires completed withdrawal and challenge outputs"
                                    {:allocation? (some? allocation)
                                     :reproduction? (some? reproduction)
                                     :settlement? (some? settlement)
                                     :challenge? (some? workflow)})))
                application-result
                (composition/build-use-case-application
                 {:registry-path "examples/researcher-accountability-registry.edn"
                  :use-case-id :research/accountable-withdrawal
                  :application-id :research/eas-001-reference
                  :case case})
                economic-root (root {:case case :allocation allocation})
                source-roots (vec (distinct
                                   [(root {:allocation allocation})
                                    (root {:reproduction reproduction})
                                    (root {:settlement (select-keys settlement [:cash :restricted :paid])})
                                    (:root workflow)]))
                accounting-result
                (withdrawal/accounting-check
                 {:opening-available (:available case)
                  :opening-restricted (:restricted case) :credits 0
                  :payments (reduce + 0 (vals (:paid settlement)))
                  :closing-available (:cash settlement)
                  :closing-restricted (:restricted settlement)})
                phase-values
                [{:phase :withdrawal :status :executed
                  :value allocation
                  :evidence-roots [(root {:allocation allocation})]}
                 {:phase :investigation :status :reproduced
                  :value reproduction
                  :evidence-roots [(root {:reproduction reproduction})]}
                 {:phase :bonded-challenge :status :disposed
                  :value (select-keys workflow [:challenge/disposition :bond/settlement
                                                :invariants])
                  :evidence-roots [(:root workflow)]
                  :challenge-outcome (if (:oracle/challenge-valid? workflow) :valid :invalid)
                  :bond-disposition (get-in workflow [:bond/settlement :disposition])}
                 {:phase :accounting-acceptance
                  :status (if (:valid? accounting-result) :accepted :rejected)
                  :value accounting-result
                  :evidence-roots [(root {:settlement
                                          (select-keys settlement [:cash :restricted :paid])})]
                  :acceptance-status (if (:valid? accounting-result) :accepted :rejected)}
                 {:phase :ratification :status :ratified
                  :value (select-keys (:successor-ratification workflow)
                                      [:ratification/status :ratification/root])
                  :evidence-roots [(get-in workflow
                                           [:successor-ratification :ratification/root])]
                  :ratification-status (get-in workflow
                                               [:successor-ratification :ratification/status])}]
                phases (loop [remaining phase-values
                              previous (root {:scenario (get-in world [:params :scenario-id])
                                              :initial case})
                              result []]
                         (if-let [phase (first remaining)]
                           (let [output (root {:phase (:phase phase) :value (:value phase)})
                                 phase-result (merge (dissoc phase :value)
                                                     {:input-root previous :output-root output
                                                      :economic-root economic-root
                                                      :evidence-roots (:evidence-roots phase)})]
                             (recur (clojure.core/next remaining) output
                                    (conj result phase-result)))
                           result))
                result (composition/compose-reference
                        {:application-result application-result :phases phases
                         :economic-root economic-root :source-evidence-roots source-roots})
                next (assoc world :research/composition result)]
            (if (:composition/valid? result)
              {:ok true :world (record-transition next :research/composition-validated
                                                  (select-keys result [:composition/root
                                                                       :composition/phase-roots
                                                                       :composition/valid?]))}
              {:ok false :error :research-composition-invalid :extra result}))

          "research-operator-service-observe"
          (let [policy (:research/operator-accountability-policy world)
                issues (operator/policy-issues policy)
                caller (if (keyword? (:agent event))
                         (name (:agent event))
                         (str (:agent event)))]
            (cond
              (seq issues)
              {:ok false :error :research-operator-policy-invalid :extra {:issues issues}}

              (:research/operator-determination world)
              {:ok false :error :research-operator-determination-final}

              (not= caller (:operator policy))
              {:ok false :error :research-operator-observation-unauthorised
               :extra {:caller caller :operator (:operator policy)}}

              (not= :served (:status params))
              {:ok false :error :research-operator-observation-invalid
               :extra {:status (:status params)}}

              :else
              (let [observation (operator/observation
                                 {:operator (:operator policy) :status :served
                                  :at (:time event) :source :operator-report})
                    next (update-in world [:research/operator-evidence :observations]
                                    (fnil conj []) observation)]
                {:ok true :world (record-transition
                                  next :operator/service-observed observation)})))

          "research-operator-exception-admit"
          (let [policy (:research/operator-accountability-policy world)
                issues (operator/policy-issues policy)
                {:keys [exception window evidence-root]} params]
            (cond
              (seq issues)
              {:ok false :error :research-operator-policy-invalid :extra {:issues issues}}

              (:research/operator-determination world)
              {:ok false :error :research-operator-determination-final}

              (not (and (keyword? exception)
                        (vector? window) (= 2 (count window)) (every? integer? window)
                        (or (nil? evidence-root) (string? evidence-root))))
              {:ok false :error :research-operator-exception-invalid
               :extra {:exception exception :window window}}

              :else
              (let [claim (operator/exception-claim
                           {:operator (:operator policy) :kind exception
                            :window window :evidence-root evidence-root})
                    next (update-in world [:research/operator-evidence :exceptions]
                                    (fnil conj []) claim)]
                {:ok true :world (record-transition
                                  next :operator/exception-admitted claim)})))

          "research-operator-disposition"
          (let [policy (:research/operator-accountability-policy world)
                issues (operator/policy-issues policy)
                liveness-policy (:research/operator-liveness-policy world)
                service (:research/operator-service world)]
            (cond
              (seq issues)
              {:ok false :error :research-operator-policy-invalid :extra {:issues issues}}

              (:research/operator-determination world)
              {:ok false :error :research-operator-disposition-already-recorded}

              (and liveness-policy (not= (:deadline liveness-policy) (:deadline policy)))
              {:ok false :error :research-operator-policy-inconsistent
               :extra {:liveness-deadline (:deadline liveness-policy)
                       :accountability-deadline (:deadline policy)}}

              :else
              (let [unavailable (when (= :unavailable (:status service))
                                  (operator/observation
                                   {:operator (:operator policy) :status :unavailable
                                    :at (:observed-at service) :source :operator-timeout}))
                    observations (cond-> (vec (get-in world [:research/operator-evidence
                                                             :observations]))
                                   unavailable (conj unavailable))
                    claims (vec (get-in world [:research/operator-evidence :exceptions]))
                    determination (operator/determination
                                   policy observations claims (:time event))
                    disposition (operator/disposition policy determination)
                    next (assoc world
                                :research/operator-evidence {:observations observations
                                                             :exceptions claims}
                                :research/operator-determination determination
                                :research/operator-disposition disposition)]
                {:ok true :world (record-transition
                                  next :operator/disposition-recorded
                                  {:determination determination
                                   :disposition disposition})})))

          {:ok false :error :unknown-research-action :extra {:action action}})
        (catch Exception e
          ;; The transition error code is pinned by sealed packages and tests.
          ;; The specific reason travels beside it so a rejection can be
          ;; asserted for its intended cause, not only as a rejection.
          (let [data (ex-data e)
                reason (or (:error data) (:reason data))]
            {:ok false :error :research-transition-rejected
             :extra (cond-> {:message (.getMessage e)}
                      reason (assoc :reason reason))})))))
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
          settlement-valid? (and nondecreasing restricted-stable)
          ;; An operator determination and its disposition are final: no later
          ;; transition, including a successful fallback, may replace them.
          operator-stable? (every? (fn [k]
                                     (or (nil? (get before k))
                                         (= (get before k) (get after k))))
                                   [:research/operator-determination
                                    :research/operator-disposition])
          valid? (and settlement-valid? operator-stable?)]
      {:ok? valid? :violations (when-not valid? (cond-> {}
                                                  (not settlement-valid?)
                                                  (assoc :settlement-transition-invalid
                                                         {:holds? false})
                                                  (not operator-stable?)
                                                  (assoc :operator-determination-immutable
                                                         {:holds? false})))}))
  (world-snapshot [_ world]
    (dissoc world :params))
  (available-actions [_ _world _actor] [])
  (resolve-id-alias [_ event _aliases] {:ok true :event event})
  (created-id [_ _action _extra] nil)
  (open-entities [_ _world] [])
  (project-state [_ world query]
    (case query
      :public-world
      (cond-> {:block-time (:block-time world)
               :research/case (:research/case world)
               :research/allocation (:research/allocation world)
               :research/reproduction (:research/reproduction world)
               :research/independence-assessment (:research/independence-assessment world)
               :research/settlement (select-keys (:research/settlement world)
                                                 [:cash :restricted :paid :rows :operation-root])
               :research/withdrawal-attempts (:research/withdrawal-attempts world)
               :research/operator-service (:research/operator-service world)
               :research/self-service-payments (:research/self-service-payments world)}
        (:research/recovery-state world)
        (assoc :research/recovery-state (:research/recovery-state world))
        (:research/recovery-accounting world)
        (assoc :research/recovery-accounting (:research/recovery-accounting world))
        (:research/order-comparison world)
        (assoc :research/order-comparison (:research/order-comparison world)
               :research/order-comparison-root (:research/order-comparison-root world))
        (:research/operator-liveness world)
        (assoc :research/operator-liveness (:research/operator-liveness world))
        (:research/operator-determination world)
        (assoc :research/operator-accountability
               {:policy-root (operator/policy-root
                              (:research/operator-accountability-policy world))
                :determination (:research/operator-determination world)
                :disposition (:research/operator-disposition world)
                :evidence (:research/operator-evidence world)})
        (:research/accounting-review world)
        (assoc :research/accounting-review
               (select-keys (:research/accounting-review world)
                            [:valid? :evidence/root :cross-history-consistent?
                             :allocation :realized :candidate-b :retained-recovery]))
        (:research/challenge world)
        (assoc :research/challenge
               (select-keys (:research/challenge world)
                            [:root :workflow/schema :workflow/stage :workflow/status
                             :workflow/input-root :challenge/disposition :bond/initial
                             :bond/post :bond/final :bond/settlement :bond/required?
                             :bond/policy-status :bond/amount :accounting
                             :invariants :prior-ratification :successor-target
                             :successor-ratification]))
        (:research/coalition world)
        (assoc :research/coalition
               (select-keys (:research/coalition world)
                            [:workflow/stage :workflow/root :interaction-roots
                             :known-control-independence
                             :concealed-control-validator-view :payoff :invariants]))
        (:research/composition world)
        (assoc :research/composition
               (select-keys (:research/composition world)
                            [:composition/root :composition/valid? :composition/issues
                             :composition/phase-roots :composition/phases
                             :composition/economic-root :composition/use-case-root
                             :composition/operational-authority?])))

      (get-in world query)))

  proto/AnalysisModule
  (compute-projection [_ world]
    (let [projection (canonical/project-world-to-structure-view world :protocol-state)]
      [projection (canonical/domain-hash :world-state projection)]))
  (classify-transition [_ action result-kw]
    {:action action :result result-kw})
  (trace-projection [_ result]
    (some->> (:trace result)
             last
             (select-keys [:seq :action :result :error :world])))
  (io-projection [_ data target-type]
    (case target-type
      :world-view {:block-time (:block-time data) :entity-count 0}
      :strategic-payoff-view (challenge-payoff-projection data)
      nil))
  (mechanism-property-validators [_] [])
  (equilibrium-concept-validators [_] [])
  (reference-model [_ _scenario] nil))

(def protocol (ResearchWithdrawalProtocol.))
