(ns resolver-sim.economics.staking
  "Pure application-scoped stake lifecycle.

   A position backs continuing responsibilities. Application adapters verify
   funding, responsibility acceptance, outcome authority and external custody;
   execution adapters enforce the predecessor fence and atomically apply the
   returned effects."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]))

(def schema "prf/application-stake-position.v1")
(def status-values #{:active :closed})
(def restriction-statuses #{:active :settled})
(def custody-bases #{:modeled :observed :authoritative})
(def dispositions #{:release :slash})
(def slash-sources #{:restricted-only :restricted-then-available})

(defn- root [domain artifact root-key]
  (ref/sha256-ref (canonical/domain-hash domain (dissoc artifact root-key))))

(defn position-root [position]
  (root "PRF_APPLICATION_STAKE_POSITION_V1" position :position/root))
(defn policy-root [policy]
  (root "PRF_APPLICATION_STAKE_POLICY_V1" policy :policy/root))
(defn operation-root [operation]
  (root "PRF_APPLICATION_STAKE_OPERATION_V1" operation :operation/root))

(defn- principal? [principal]
  (and (map? principal)
       (contains? #{:opaque-id :pseudonym :commitment} (:principal/kind principal))
       (string? (:principal/ref principal))
       (not-empty (:principal/ref principal))))

(defn build-policy
  "Freeze application terms. Outcome keys and their release/slash mapping are
   application-defined; destinations remain opaque to the kernel."
  [{:keys [application-root id asset authority-root withdrawal-beneficiary
           slash-destination outcome-dispositions slash-source]}]
  (let [policy {:policy/schema "application-staking-policy.v1"
                :policy/id id :policy/application-root application-root
                :policy/asset asset :policy/authority-root authority-root
                :policy/withdrawal-beneficiary withdrawal-beneficiary
                :policy/slash-destination slash-destination
                :policy/slash-source (or slash-source :restricted-only)
                :policy/outcomes outcome-dispositions}
        errs (cond-> []
               (not (ref/valid-sha256-ref? application-root))
               (conj :invalid-application-root)
               (nil? id) (conj :missing-policy-id)
               (not (keyword? asset)) (conj :invalid-asset)
               (not (ref/valid-sha256-ref? authority-root))
               (conj :invalid-authority-root)
               (not (principal? withdrawal-beneficiary))
               (conj :invalid-withdrawal-beneficiary)
               (nil? slash-destination) (conj :missing-slash-destination)
               (not (contains? slash-sources (or slash-source :restricted-only)))
               (conj :invalid-slash-source)
               (not (and (map? outcome-dispositions)
                         (seq outcome-dispositions)
                         (every? keyword? (keys outcome-dispositions))
                         (every? dispositions (vals outcome-dispositions))))
               (conj :invalid-outcome-dispositions))]
    (if (seq errs)
      {:accepted? false :errors errs}
      {:accepted? true :policy (assoc policy :policy/root (policy-root policy))})))

(defn- valid-policy? [policy]
  (and (map? policy)
       (= "application-staking-policy.v1" (:policy/schema policy))
       (ref/valid-sha256-ref? (:policy/root policy))
       (= (:policy/root policy) (policy-root policy))
       (ref/valid-sha256-ref? (:policy/application-root policy))
       (some? (:policy/id policy))
       (keyword? (:policy/asset policy))
       (ref/valid-sha256-ref? (:policy/authority-root policy))
       (principal? (:policy/withdrawal-beneficiary policy))
       (some? (:policy/slash-destination policy))
       (contains? slash-sources (:policy/slash-source policy))
       (and (map? (:policy/outcomes policy))
            (seq (:policy/outcomes policy))
            (every? keyword? (keys (:policy/outcomes policy)))
            (every? dispositions (vals (:policy/outcomes policy))))))

(defn- valid-amount? [amount]
  (and (integer? amount) (not (neg? amount))))

(defn- operation-errors [position operation-id]
  (cond-> []
    (not (string? operation-id)) (conj :missing-operation-id)
    (some #(= operation-id (:operation/id %)) (:position/operations position))
    (conj :operation-id-reused)))

(defn- valid-position? [position]
  (and (map? position)
       (= schema (:position/schema position))
       (ref/valid-sha256-ref? (:position/root position))
       (= (:position/root position) (position-root position))
       (valid-policy? (:policy position))
       (= (:policy/root position) (get-in position [:policy :policy/root]))
       (= (:application/root position) (get-in position [:policy :policy/application-root]))
       (= (:asset position) (get-in position [:policy :policy/asset]))
       (string? (:position/id position))
       (ref/valid-sha256-ref? (:application/root position))
       (principal? (:principal position))
       (principal? (:funder position))
       (contains? custody-bases (:custody/basis position))
       (ref/valid-sha256-ref? (:custody/proof-root position))
       (string? (:custody/position-ref position))
       (map? (:position/restrictions position))
       (vector? (:position/operations position))
       (vector? (:position/history position))
       (every? #(and (string? (:operation/id %))
                     (ref/valid-sha256-ref? (:operation/input-root %))
                     (map? (:operation/inputs %))
                     (= (:operation/input-root %)
                        (operation-root
                         (assoc (:operation/inputs %)
                                :operation/id (:operation/id %)
                                :operation/kind (:operation/kind %)))))
               (:position/operations position))
       (= (count (:position/operations position))
          (count (distinct (map :operation/id (:position/operations position)))))
       (every? valid-amount? (map position [:stake/amount :stake/available
                                            :stake/funded-total :stake/withdrawn-total
                                            :stake/slashed-total]))
       (if (= :closed (:position/status position))
         (zero? (:stake/amount position))
         (pos? (:stake/amount position)))
       (contains? status-values (:position/status position))))

(defn- history-errors [position]
  (let [history (:position/history position)
        operations (:position/operations position)
        event-kinds #{:stake-posted :stake-topped-up :stake-restricted
                      :stake-released :stake-slashed :stake-withdrawn}
        amount-fields {:stake-posted [:amount]
                       :stake-topped-up [:amount]
                       :stake-restricted [:amount]
                       :stake-released [:amount :unlocked]
                       :stake-slashed [:amount :unlocked
                                       :restricted-slashed :available-slashed]
                       :stake-withdrawn [:amount]}
        well-shaped? (and (seq history)
                          (every? (fn [event]
                                    (and (map? event)
                                         (contains? event-kinds (:event event))
                                         (every? (fn [field]
                                                   (valid-amount? (get event field)))
                                                 (get amount-fields (:event event)))
                                         (if (= :stake-released (:event event))
                                           (and (zero? (:amount event))
                                                (pos? (:unlocked event)))
                                           (and (pos? (:amount event))
                                                (if (= :stake-slashed (:event event))
                                                  (= (:amount event)
                                                     (+ (:restricted-slashed event)
                                                        (:available-slashed event)))
                                                  true)))))
                                  history))]
    (if-not well-shaped?
      [:invalid-transition-history]
      (let [posts (filter #(= :stake-posted (:event %)) history)
            funded (reduce + 0 (map :amount
                                    (filter #(contains? #{:stake-posted :stake-topped-up}
                                                        (:event %)) history)))
            withdrawn (reduce + 0 (map :amount
                                       (filter #(= :stake-withdrawn (:event %)) history)))
            slashed (reduce + 0 (map :amount
                                     (filter #(= :stake-slashed (:event %)) history)))
            restriction-events (filter #(= :stake-restricted (:event %)) history)
            terminal-events (filter #(contains? #{:stake-released :stake-slashed}
                                                (:event %)) history)
            restriction-ids (map :restriction/id restriction-events)
            terminal-ids (map :restriction/id terminal-events)
            restrictions (:position/restrictions position)
            operation-event? (fn [operation event]
                               (let [inputs (:operation/inputs operation)
                                     kind (:operation/kind operation)]
                                 (and (= (:event event)
                                         (case kind
                                           :post :stake-posted
                                           :fund :stake-topped-up
                                           :restrict :stake-restricted
                                           :release :stake-released
                                           :slash :stake-slashed
                                           :withdraw :stake-withdrawn
                                           nil))
                                      (= (:operation/id operation)
                                         (:operation/id event))
                                      (case kind
                                        :post (and (= (:amount inputs) (:amount event))
                                                   (= (:custody/proof-root inputs)
                                                      (:custody/proof-root event)))
                                        :fund (and (= (:amount inputs) (:amount event))
                                                   (= (:funder inputs) (:funder event))
                                                   (= (:custody/proof-root inputs)
                                                      (:custody/proof-root event)))
                                        :restrict (and (= (:amount inputs) (:amount event))
                                                       (= (:restriction/id inputs)
                                                          (:restriction/id event))
                                                       (= (:responsibility/root inputs)
                                                          (:responsibility/root event))
                                                       (= (:admission/root inputs)
                                                          (:admission/root event)))
                                        (:release :slash)
                                        (and (= (:slash-amount inputs) (:amount event))
                                             (= (:restriction/id inputs)
                                                (:restriction/id event))
                                             (= (:outcome/root inputs) (:outcome/root event))
                                             (= (:admission/root inputs) (:admission/root event)))
                                        :withdraw (= (:amount inputs) (:amount event))
                                        false))))
            per-restriction-errors
            (keep (fn [[restriction-id restriction]]
                    (let [admission (first (filter #(= restriction-id
                                                       (:restriction/id %))
                                                   restriction-events))
                          terminal (filter #(= restriction-id
                                               (:restriction/id %)) terminal-events)]
                      (when-not (and admission
                                     (= (:restriction/original restriction)
                                        (:amount admission))
                                     (= (:responsibility/root restriction)
                                        (:responsibility/root admission))
                                     (if (= :settled (:restriction/status restriction))
                                       (and (= 1 (count terminal))
                                            (= (:restriction/slashed restriction)
                                               (:restricted-slashed (first terminal)))
                                            (= (:restriction/released restriction)
                                               (:unlocked (first terminal)))
                                            (= (:restriction/outcome-root restriction)
                                               (:outcome/root (first terminal)))
                                            (= (:restriction/admission-root restriction)
                                               (:admission/root (first terminal))))
                                       (and (= :active (:restriction/status restriction))
                                            (empty? terminal))))
                        :restriction-history-mismatch)))
                  restrictions)]
        (cond-> []
          (not= 1 (count posts)) (conj :stake-post-count-mismatch)
          (not= :stake-posted (:event (first history)))
          (conj :stake-post-not-first)
          (not= funded (:stake/funded-total position))
          (conj :funding-history-not-conserved)
          (not= withdrawn (:stake/withdrawn-total position))
          (conj :withdrawal-history-not-conserved)
          (not= slashed (:stake/slashed-total position))
          (conj :slash-history-not-conserved)
          (not= (set restriction-ids) (set (keys restrictions)))
          (conj :restriction-history-set-mismatch)
          (not= (count restriction-ids) (count (distinct restriction-ids)))
          (conj :duplicate-restriction-history)
          (not= (count terminal-ids) (count (distinct terminal-ids)))
          (conj :duplicate-restriction-settlement)
          (not= (count history) (count operations))
          (conj :operation-history-count-mismatch)
          (not (every? true? (map operation-event? operations history)))
          (conj :operation-history-input-mismatch)
          (seq per-restriction-errors) (into per-restriction-errors))))))

(defn- position-errors [position]
  (let [valid? (valid-position? position)]
    (cond-> []
      (not valid?) (conj :position-root-or-policy-invalid)
      (and valid? (not= (:position/root position) (position-root position)))
      (conj :position-root-mismatch)
      (and valid?
           (not= (:stake/amount position)
                 (+ (:stake/available position)
                    (reduce + 0 (map :restriction/remaining
                                     (filter #(= :active (:restriction/status %))
                                             (vals (:position/restrictions position))))))))
      (conj :stake-allocation-not-conserved)
      (and valid?
           (not= (:stake/funded-total position)
                 (+ (:stake/amount position) (:stake/withdrawn-total position)
                    (:stake/slashed-total position))))
      (conj :stake-history-not-conserved)
      valid? (into (history-errors position)))))

(defn- append-operation [position operation-id kind input]
  (let [op {:operation/id operation-id :operation/kind kind
            :operation/inputs input
            :operation/input-root (operation-root
                                   (assoc input :operation/id operation-id
                                          :operation/kind kind))}]
    (update position :position/operations conj op)))

(defn- custody-effect [position action amount owner reason operation-id
                       predecessor-root successor-root evidence-root]
  {:effect/type :custody/held-adjustment
   :effect/contract :prf.effect/custody-held-adjustment.v2
   :effect/action action
   :effect/account :application-stake
   :effect/amount amount
   :effect/token (:asset position)
   :effect/position-ref (:custody/position-ref position)
   :effect/position-id (:position/id position)
   :effect/policy-root (:policy/root position)
   :effect/operation-id operation-id
   :effect/predecessor-root predecessor-root
   :effect/successor-root successor-root
   :effect/evidence-root evidence-root
   :owner/address owner
   :held/kind reason})

(defn fund
  "Add stake to an active position after explicit custody evidence. This is a
   top-up, not a new position or a change to its frozen policy."
  [position {amount :amount funder :funder operation-id :operation/id
             custody :custody}]
  (let [context {:application/root (:application/root position)
                 :position/id (:position/id position)
                 :policy/root (:policy/root position)}
        errs (into (position-errors position)
                   (operation-errors position operation-id))
        errs (cond-> errs
               (not= :active (:position/status position)) (conj :position-not-active)
               (not (and (integer? amount) (pos? amount))) (conj :invalid-amount)
               (not (principal? funder)) (conj :invalid-funder)
               (not (contains? custody-bases (:custody/basis custody)))
               (conj :invalid-custody-basis)
               (not= context (select-keys custody (keys context)))
               (conj :custody-context-mismatch)
               (not= (:asset position) (:custody/asset custody))
               (conj :custody-asset-mismatch)
               (not= (:custody/position-ref position)
                     (:custody/position-ref custody))
               (conj :custody-position-mismatch)
               (not= amount (:custody/amount custody)) (conj :custody-amount-mismatch)
               (not (ref/valid-sha256-ref? (:custody/proof-root custody)))
               (conj :missing-custody-proof-root))]
    (if (seq errs)
      {:accepted? false :errors errs :position position}
      (let [next (-> position
                     (update :stake/amount + amount)
                     (update :stake/available + amount)
                     (update :stake/funded-total + amount)
                     (append-operation operation-id :fund
                                       {:position/root (:position/root position)
                                        :funder (:principal/ref funder)
                                        :amount amount
                                        :custody/proof-root (:custody/proof-root custody)})
                     (update :position/history conj
                             {:event :stake-topped-up :operation/id operation-id
                              :amount amount
                              :funder (:principal/ref funder)
                              :custody/proof-root (:custody/proof-root custody)}))
            next (assoc next :position/root (position-root next))]
        {:accepted? true :position next
         :effects [(custody-effect next "add-held" amount
                                   (:principal/ref funder) :application-stake-topped-up
                                   operation-id (:position/root position)
                                   (:position/root next) (:custody/proof-root custody))]}))))

(defn post
  "Create a position only with explicit funding/custody evidence. The proof is
   a bound input for the adapter to independently verify, not proof by itself."
  [{position-id :position/id app-root :application/root
    principal :principal funder :funder asset :asset amount :amount policy :policy
    operation-id :operation/id custody :custody}]
  (let [context {:application/root app-root :position/id position-id
                 :policy/root (:policy/root policy)}
        errs (cond-> []
               (not (string? position-id)) (conj :missing-position-id)
               (not (and (ref/valid-sha256-ref? app-root) (principal? principal)
                         (principal? funder))) (conj :invalid-principal-or-application)
               (not (valid-policy? policy)) (conj :invalid-or-misrooted-policy)
               (not= app-root (:policy/application-root policy)) (conj :policy-application-mismatch)
               (not= asset (:policy/asset policy)) (conj :asset-mismatch)
               (not (and (integer? amount) (pos? amount))) (conj :invalid-amount)
               (not (string? operation-id)) (conj :missing-operation-id)
               (not (contains? custody-bases (:custody/basis custody)))
               (conj :invalid-custody-basis)
               (not= context (select-keys custody (keys context)))
               (conj :custody-context-mismatch)
               (not= asset (:custody/asset custody)) (conj :custody-asset-mismatch)
               (not= amount (:custody/amount custody)) (conj :custody-amount-mismatch)
               (not (ref/valid-sha256-ref? (:custody/proof-root custody)))
               (conj :missing-custody-proof-root))]
    (if (seq errs)
      {:accepted? false :errors errs}
      (let [base {:position/schema schema :position/id position-id :application/root app-root
                  :principal principal :funder funder :asset asset
                  :policy policy :policy/root (:policy/root policy)
                  :position/status :active :stake/amount amount
                  :stake/available amount :stake/funded-total amount
                  :stake/withdrawn-total 0 :stake/slashed-total 0
                  :position/restrictions {}
                  :custody/position-ref (or (:custody/position-ref custody)
                                            (str "stake:" position-id))
                  :custody/basis (:custody/basis custody)
                  :custody/proof-root (:custody/proof-root custody)
                  :position/operations [] :position/history []}
            position (-> base
                         (append-operation operation-id :post
                                           {:policy/root (:policy/root policy)
                                            :custody/proof-root (:custody/proof-root custody)
                                            :amount amount})
                         (update :position/history conj
                                 {:event :stake-posted :operation/id operation-id
                                  :amount amount
                                  :custody/proof-root (:custody/proof-root custody)}))
            position (assoc position :position/root (position-root position))]
        {:accepted? true :position position
         :effects [(custody-effect position "add-held" amount
                                   (:principal/ref funder) :application-stake-posted
                                   operation-id nil (:position/root position)
                                   (:custody/proof-root custody))]}))))

(defn restrict
  "Reserve available stake against an accepted continuing responsibility."
  [position {restriction-id :restriction/id responsibility :responsibility
             amount :amount admission :admission operation-id :operation/id}]
  (let [errs (into (position-errors position)
                   (operation-errors position operation-id))
        errs (cond-> errs
               (not= :active (:position/status position)) (conj :position-not-active)
               (not (string? restriction-id)) (conj :missing-restriction-id)
               (contains? (:position/restrictions position) restriction-id) (conj :restriction-id-exists)
               (not (and (integer? amount) (pos? amount))) (conj :invalid-restriction-amount)
               (> amount (:stake/available position)) (conj :insufficient-available-stake)
               (not (and (map? responsibility)
                         (ref/valid-sha256-ref? (:responsibility/root responsibility))
                         (= :admitted (:responsibility/admission-status admission))
                         (ref/valid-sha256-ref? (:responsibility/admission-root admission))
                         (= (:application/root position) (:application/root admission))
                         (= (:position/id position) (:position/id admission))
                         (= (:policy/root position) (:policy/root admission))
                         (= (:responsibility/root responsibility)
                            (:responsibility/root admission))
                         (= amount (:restriction/amount admission))
                         (= (:principal/ref (:principal position))
                            (:principal/ref admission))
                         (= (get-in position [:policy :policy/authority-root])
                            (:authority/root admission))))
               (conj :responsibility-not-admitted-for-position))]
    (if (seq errs)
      {:accepted? false :errors errs :position position}
      (let [restriction {:restriction/id restriction-id
                         :responsibility/root (:responsibility/root responsibility)
                         :restriction/original amount :restriction/remaining amount
                         :restriction/status :active
                         :responsibility/admission-root (:responsibility/admission-root admission)}
            next (-> position
                     (update :stake/available - amount)
                     (assoc-in [:position/restrictions restriction-id] restriction)
                     (append-operation operation-id :restrict
                                       {:position/root (:position/root position)
                                        :restriction/id restriction-id
                                        :responsibility/root (:responsibility/root responsibility)
                                        :amount amount
                                        :admission/root (:responsibility/admission-root admission)})
                     (update :position/history conj
                             {:event :stake-restricted :operation/id operation-id
                              :restriction/id restriction-id :amount amount
                              :responsibility/root (:responsibility/root responsibility)
                              :admission/root (:responsibility/admission-root admission)}))
            next (assoc next :position/root (position-root next))]
        {:accepted? true :position next :effects []}))))

(defn settle-restriction
  "Release or slash a restriction using an application-admitted outcome. The
   outcome supplies an exact slash amount; the application defines its meaning."
  [position {restriction-id :restriction/id outcome :outcome operation-id :operation/id}]
  (let [restriction (get-in position [:position/restrictions restriction-id])
        policy (:policy position)
        decision (get-in policy [:policy/outcomes (:outcome/kind outcome)])
        binding {:application/root (:application/root position)
                 :position/id (:position/id position)
                 :policy/root (:policy/root position)
                 :restriction/id restriction-id
                 :responsibility/root (:responsibility/root restriction)}
        outcome-binding (select-keys outcome (keys binding))
        slash-amount (:outcome/slash-amount outcome)
        errs (into (position-errors position)
                   (operation-errors position operation-id))
        errs (cond-> errs
               (not= :active (:position/status position)) (conj :position-not-active)
               (nil? restriction) (conj :unknown-restriction)
               (not= :active (:restriction/status restriction)) (conj :restriction-not-active)
               (not= binding outcome-binding) (conj :outcome-binding-mismatch)
               (not (contains? dispositions decision)) (conj :unsupported-outcome)
               (not (ref/valid-sha256-ref? (:outcome/root outcome))) (conj :invalid-outcome-root)
               (not= :admitted (:outcome/admission-status outcome)) (conj :outcome-not-admitted)
               (not= (get-in policy [:policy/authority-root]) (:outcome/authority-root outcome))
               (conj :outcome-authority-mismatch)
               (not (ref/valid-sha256-ref? (:outcome/admission-root outcome)))
               (conj :missing-admission-root)
               (and (= :release decision) (not (or (nil? slash-amount) (zero? slash-amount))))
               (conj :release-outcome-has-slash-amount)
               (and (= :slash decision)
                    (not (and (integer? slash-amount) (pos? slash-amount)
                              (integer? (:restriction/remaining restriction))
                              (if (= :restricted-then-available
                                     (:policy/slash-source policy))
                                (and (integer? (:stake/available position))
                                     (<= slash-amount
                                         (+ (:restriction/remaining restriction)
                                            (:stake/available position))))
                                (<= slash-amount (:restriction/remaining restriction))))))
               (conj :invalid-slash-amount))]
    (if (seq errs)
      {:accepted? false :errors errs :position position}
      (let [slashed (if (= :slash decision) slash-amount 0)
            restricted-slashed (min slashed (:restriction/remaining restriction))
            available-slashed (- slashed restricted-slashed)
            unlocked (- (:restriction/remaining restriction) restricted-slashed)
            settled (assoc restriction :restriction/remaining 0
                           :restriction/status :settled
                           :restriction/slashed restricted-slashed
                           :restriction/released unlocked
                           :restriction/outcome-root (:outcome/root outcome)
                           :restriction/admission-root (:outcome/admission-root outcome))
            next (-> position
                     (update :stake/amount - slashed)
                     (update :stake/available + (- unlocked available-slashed))
                     (update :stake/slashed-total + slashed)
                     (assoc :position/status (if (= slashed (:stake/amount position))
                                               :closed :active))
                     (assoc-in [:position/restrictions restriction-id] settled)
                     (append-operation operation-id decision
                                       {:position/root (:position/root position)
                                        :restriction/id restriction-id
                                        :outcome/root (:outcome/root outcome)
                                        :admission/root (:outcome/admission-root outcome)
                                        :slash-amount slashed})
                     (update :position/history conj
                             {:event (if (= :slash decision) :stake-slashed :stake-released)
                              :operation/id operation-id
                              :restriction/id restriction-id :amount slashed :unlocked unlocked
                              :restricted-slashed restricted-slashed
                              :available-slashed available-slashed
                              :outcome/root (:outcome/root outcome)
                              :admission/root (:outcome/admission-root outcome)}))
            next (assoc next :position/root (position-root next))
            effects (if (pos? slashed)
                      [(custody-effect next "finalize-released" slashed
                                       (:policy/slash-destination policy)
                                       :application-stake-slashed operation-id
                                       (:position/root position) (:position/root next)
                                       (:outcome/admission-root outcome))]
                      [])]
        {:accepted? true :position next :disposition decision
         :slashed-amount slashed :restricted-slashed-amount restricted-slashed
         :available-slashed-amount available-slashed
         :unlocked-amount unlocked :effects effects}))))

(defn withdraw
  "Withdraw unencumbered stake to the policy-bound beneficiary."
  [position {amount :amount operation-id :operation/id}]
  (let [errs (into (position-errors position)
                   (operation-errors position operation-id))
        errs (cond-> errs
               (not= :active (:position/status position)) (conj :position-not-active)
               (not (and (integer? amount) (pos? amount))) (conj :invalid-withdrawal-amount)
               (> amount (:stake/available position)) (conj :insufficient-available-stake))]
    (if (seq errs)
      {:accepted? false :errors errs :position position}
      (let [remaining (- (:stake/amount position) amount)
            next (-> position
                     (update :stake/amount - amount)
                     (update :stake/available - amount)
                     (update :stake/withdrawn-total + amount)
                     (assoc :position/status (if (zero? remaining) :closed :active))
                     (append-operation operation-id :withdraw
                                       {:position/root (:position/root position)
                                        :amount amount})
                     (update :position/history conj
                             {:event :stake-withdrawn :operation/id operation-id
                              :amount amount}))
            next (assoc next :position/root (position-root next))]
        {:accepted? true :position next
         :effects [(custody-effect next "refund-held" amount
                                   (get-in position [:policy :policy/withdrawal-beneficiary
                                                     :principal/ref])
                                   :application-stake-withdrawn operation-id
                                   (:position/root position) (:position/root next) nil)]}))))

(defn conservation-errors [position]
  (let [errors (position-errors position)
        restrictions (seq (:position/restrictions position))]
    (into errors
          (keep (fn [[id restriction]]
                  (let [original (:restriction/original restriction)
                        remaining (:restriction/remaining restriction)
                        slashed (get restriction :restriction/slashed 0)
                        released (get restriction :restriction/released 0)]
                    (when-not (and (= id (:restriction/id restriction))
                                   (string? id)
                                   (ref/valid-sha256-ref? (:responsibility/root restriction))
                                   (ref/valid-sha256-ref? (:responsibility/admission-root restriction))
                                   (contains? restriction-statuses (:restriction/status restriction))
                                   (valid-amount? original)
                                   (valid-amount? remaining)
                                   (valid-amount? slashed)
                                   (valid-amount? released)
                                   (<= remaining original)
                                   (if (= :active (:restriction/status restriction))
                                     (and (pos? remaining) (= original remaining)
                                          (zero? slashed) (zero? released))
                                     (and (zero? remaining)
                                          (= original (+ slashed released))
                                          (ref/valid-sha256-ref? (:restriction/outcome-root restriction))
                                          (ref/valid-sha256-ref? (:restriction/admission-root restriction)))))
                      :invalid-restriction)))
                restrictions))))
