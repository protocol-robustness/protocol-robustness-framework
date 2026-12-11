(ns resolver-sim.economics.appeal-bond
  "Pure application-scoped appeal-bond lifecycle.

   The kernel derives deterministic transitions and effect intents. It trusts
   the application adapter to verify funding, outcome authority, beneficiary
   control, atomic persistence, and concurrency fences. A principal is opaque;
   anonymity does not waive the adapter's proof-of-control checks."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]))

(def schema "prf/application-appeal-bond.v1")
(def statuses #{:held :refunded :forfeited})
(def dispositions #{:refund :forfeit})
(def outcomes #{:successful :unsuccessful})
(def custody-bases #{:modeled :observed :authoritative})

(defn- root [domain artifact root-key]
  (ref/sha256-ref (canonical/domain-hash domain (dissoc artifact root-key))))

(defn bond-root [bond] (root "PRF_APPLICATION_APPEAL_BOND_V1" bond :bond/root))
(defn policy-root [policy] (root "PRF_APPLICATION_APPEAL_BOND_POLICY_V1" policy :policy/root))
(defn operation-root [operation]
  (root "PRF_APPEAL_BOND_OPERATION_V1" operation :operation/root))

(defn- principal? [x]
  (and (map? x)
       (contains? #{:opaque-id :pseudonym :commitment} (:principal/kind x))
       (string? (:principal/ref x))
       (not-empty (:principal/ref x))))

(defn build-policy
  "Freeze explicit application terms. Destinations are opaque application
   references; identity resolution is outside this kernel."
  [{:keys [application-root id asset amount fee refund-beneficiary
           forfeiture-destination authority-root]}]
  (let [p {:policy/schema "application-appeal-bond-policy.v1"
           :policy/id id :policy/application-root application-root
           :policy/asset asset :policy/amount amount :policy/fee fee
           :policy/refund-beneficiary refund-beneficiary
           :policy/forfeiture-destination forfeiture-destination
           :policy/authority-root authority-root
           :policy/outcomes {:successful :refund :unsuccessful :forfeit}}
        errs (cond-> []
               (not (ref/valid-sha256-ref? application-root)) (conj :invalid-application-root)
               (nil? id) (conj :missing-policy-id)
               (nil? asset) (conj :missing-asset)
               (not (and (integer? amount) (pos? amount))) (conj :invalid-amount)
               (not (and (integer? fee) (<= 0 fee amount))) (conj :invalid-fee)
               (not (principal? refund-beneficiary)) (conj :invalid-refund-beneficiary)
               (nil? forfeiture-destination) (conj :missing-forfeiture-destination)
               (not (ref/valid-sha256-ref? authority-root)) (conj :invalid-authority-root))]
    (if (seq errs)
      {:accepted? false :errors errs}
      {:accepted? true :policy (assoc p :policy/root (policy-root p))})))

(defn- valid-policy? [p]
  (and (map? p)
       (= "application-appeal-bond-policy.v1" (:policy/schema p))
       (ref/valid-sha256-ref? (:policy/root p))
       (= (:policy/root p) (policy-root p))
       (ref/valid-sha256-ref? (:policy/application-root p))
       (some? (:policy/id p))
       (some? (:policy/asset p))
       (and (integer? (:policy/amount p)) (pos? (:policy/amount p)))
       (and (integer? (:policy/fee p))
            (<= 0 (:policy/fee p) (:policy/amount p)))
       (principal? (:policy/refund-beneficiary p))
       (some? (:policy/forfeiture-destination p))
       (ref/valid-sha256-ref? (:policy/authority-root p))
       (= {:successful :refund :unsuccessful :forfeit} (:policy/outcomes p))))

(defn post
  "Derive a held bond only when explicit custody evidence is supplied. The
   adapter must independently verify it; `:custody/basis` labels modeled vs
   observed execution and does not itself prove external transfer."
  [{id :bond/id app-root :application/root challenge-root :challenge/root
    subject-root :subject/root challenger :challenger payer :payer funder :funder
    asset :asset gross-amount :gross-amount terms :policy custody :custody
    operation-id :operation/id}]
  (let [amount (:policy/amount terms)
        fee (:policy/fee terms)
        net (- amount fee)
        expected-context {:application/root app-root
                          :challenge/root challenge-root
                          :subject/root subject-root
                          :policy/root (:policy/root terms)}
        errs (cond-> []
               (not (string? id)) (conj :missing-bond-id)
               (not (every? ref/valid-sha256-ref? [app-root challenge-root subject-root]))
               (conj :invalid-challenge-binding)
               (not (and (principal? challenger) (principal? payer) (principal? funder)))
               (conj :invalid-principal)
               (not= app-root (:policy/application-root terms)) (conj :policy-application-mismatch)
               (not= asset (:policy/asset terms)) (conj :asset-mismatch)
               (not= amount gross-amount) (conj :gross-amount-mismatch)
               (not (valid-policy? terms)) (conj :invalid-or-misrooted-policy)
               (not (string? operation-id)) (conj :missing-operation-id)
               (not (contains? custody-bases (:custody/basis custody))) (conj :invalid-custody-basis)
               (not= expected-context (select-keys custody (keys expected-context)))
               (conj :custody-context-mismatch)
               (not= asset (:custody/asset custody)) (conj :custody-asset-mismatch)
               (not= net (:custody/amount custody)) (conj :custody-amount-mismatch)
               (not (ref/valid-sha256-ref? (:custody/proof-root custody)))
               (conj :missing-custody-proof-root)
               (not (ref/valid-sha256-ref? (:policy/root terms))) (conj :invalid-policy-root))]
    (if (seq errs)
      {:accepted? false :errors errs}
      (let [base {:bond/schema schema :bond/id id
                  :application/root app-root :challenge/root challenge-root
                  :subject/root subject-root :challenger challenger :payer payer :funder funder
                  :asset asset :gross-amount amount :fee fee :custodied-amount net
                  :remaining-custody net :policy terms :policy/root (:policy/root terms)
                  :custody/position-ref (or (:custody/position-ref custody)
                                            (str "appeal-bond:" id))
                  :custody/basis (:custody/basis custody)
                  :custody/proof-root (:custody/proof-root custody)
                  :bond/status :held :bond/operations [] :bond/history []}
            posting {:operation/id operation-id :operation/kind :post
                     :operation/input-root (operation-root
                                            {:operation/id operation-id
                                             :bond/id id :policy/root (:policy/root terms)
                                             :custody/proof-root (:custody/proof-root custody)})}
            next (-> base
                     (assoc :bond/operations [posting])
                     (update :bond/history conj {:event :posted :gross amount :fee fee
                                                 :held net :asset asset
                                                 :operation/id operation-id}))]
        {:accepted? true :bond (assoc next :bond/root (bond-root next))
         :effects [{:effect/type :custody/held-adjustment
                    :effect/action "add-held" :effect/asset asset
                    :effect/amount net :effect/position-ref (:custody/position-ref next)
                    :effect/owner (:principal/ref funder)
                    :effect/reason :appeal-bond-posted}]}))))

(defn inspect [bond]
  (select-keys bond [:bond/id :bond/root :application/root :challenge/root
                     :subject/root :challenger :payer :funder :asset :gross-amount
                     :fee :custodied-amount :remaining-custody :policy/root
                     :bond/status :custody/basis :custody/position-ref]))

(defn disposition
  "Consume an application-admitted outcome. The outcome admission receipt must
   bind all context and authority; adapters remain responsible for verifying
   the admission receipt and enforcing compare-and-swap on the predecessor."
  [bond {:keys [outcome] operation-id :operation/id}]
  (let [policy (:policy bond)
        outcome-binding (select-keys outcome [:application/root :challenge/root
                                              :subject/root :policy/root])
        expected-binding (select-keys bond [:application/root :challenge/root
                                            :subject/root :policy/root])
        outcome-kind (:outcome/kind outcome)
        decision (get-in policy [:policy/outcomes outcome-kind])
        destination (case decision
                      :refund (:policy/refund-beneficiary policy)
                      :forfeit (:policy/forfeiture-destination policy)
                      nil)
        errs (cond-> []
               (not= (:bond/root bond) (bond-root bond)) (conj :bond-root-mismatch)
               (not (valid-policy? policy)) (conj :invalid-or-misrooted-policy)
               (not= :held (:bond/status bond)) (conj :bond-not-held)
               (not (string? operation-id)) (conj :missing-operation-id)
               (not= expected-binding outcome-binding) (conj :outcome-binding-mismatch)
               (not (contains? outcomes outcome-kind)) (conj :unsupported-outcome)
               (not (ref/valid-sha256-ref? (:outcome/root outcome))) (conj :invalid-outcome-root)
               (not= :admitted (:outcome/admission-status outcome)) (conj :outcome-not-admitted)
               (not= (:policy/authority-root policy) (:outcome/authority-root outcome))
               (conj :outcome-authority-mismatch)
               (not (ref/valid-sha256-ref? (:outcome/admission-root outcome)))
               (conj :missing-admission-root)
               (nil? decision) (conj :outcome-has-no-disposition)
               (zero? (:remaining-custody bond)) (conj :no-custody-to-dispose))]
    (if (seq errs)
      {:accepted? false :errors errs :bond bond}
      (let [amount (:remaining-custody bond)
            terminal (if (= decision :refund) :refunded :forfeited)
            event {:event decision :amount amount :asset (:asset bond)
                   :destination destination :outcome/root (:outcome/root outcome)
                   :admission/root (:outcome/admission-root outcome)
                   :operation/id operation-id}
            next (-> bond
                     (assoc :bond/status terminal :remaining-custody 0)
                     (update :bond/history conj event)
                     (update :bond/operations conj
                             {:operation/id operation-id :operation/kind decision
                              :operation/input-root
                              (operation-root {:operation/id operation-id :bond/root (:bond/root bond)
                                               :outcome/root (:outcome/root outcome)
                                               :admission/root (:outcome/admission-root outcome)})}))
            effect {:effect/type :custody/held-adjustment
                    :effect/action (if (= decision :refund) "refund-held" "finalize-released")
                    :effect/asset (:asset bond) :effect/amount amount
                    :effect/position-ref (:custody/position-ref bond)
                    :effect/owner (if (= decision :refund)
                                    (:principal/ref destination) destination)
                    :effect/reason (if (= decision :refund)
                                     :appeal-bond-refunded :appeal-bond-forfeited)}]
        {:accepted? true :bond (assoc next :bond/root (bond-root next))
         :disposition decision :amount amount :destination destination
         :effects [effect]}))))

(defn conservation-errors [bond]
  (let [disposed (reduce + 0 (keep :amount (:bond/history bond)))
        held (:remaining-custody bond)
        gross (:gross-amount bond)
        fee (:fee bond)
        custodied (:custodied-amount bond)]
    (cond-> []
      (not= (:bond/root bond) (bond-root bond)) (conj :bond-root-mismatch)
      (not (valid-policy? (:policy bond))) (conj :invalid-or-misrooted-policy)
      (not= gross (+ fee custodied)) (conj :funding-not-conserved)
      (not= custodied (+ held disposed)) (conj :custody-not-conserved)
      (neg? held) (conj :negative-custody)
      (not (contains? statuses (:bond/status bond))) (conj :invalid-status)
      (and (contains? #{:refunded :forfeited} (:bond/status bond)) (pos? held))
      (conj :terminal-bond-retains-custody)
      (and (= :refunded (:bond/status bond)) (some #(= :forfeit (:event %)) (:bond/history bond)))
      (conj :terminal-dispositions-conflict))))
