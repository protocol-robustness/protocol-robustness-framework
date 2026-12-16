(ns resolver-sim.research.appeal-bond
  "Research finding-challenge adapter over the shared appeal-bond kernel.

   This layer owns challenge admission and synthetic researcher accounting;
   economic transitions remain in resolver-sim.economics.appeal-bond. Outcome
   admission is supplied by the later research challenge-closure interface."
  (:require [resolver-sim.economics.appeal-bond :as kernel]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]))

(def reference-bond 100)
(def research-reserve :reserve/research-challenges)

(defn- state-root [state]
  (ref/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_APPEAL_BOND_STATE_V1"
                          (dissoc state :state/root))))

(defn initial-state [accounts]
  (let [state {:state/schema "research-appeal-bond-state.v1"
               :accounts accounts
               :reserve {}
               :bonds {}
               :operations {}}
        invalid (for [[principal assets] accounts
                      [asset amount] assets
                      :when (not (and (string? principal) (some? asset)
                                      (integer? amount) (<= 0 amount)))]
                  [principal asset amount])]
    (if (seq invalid)
      {:accepted? false :errors [:invalid-opening-balance] :invalid invalid}
      {:accepted? true :state (assoc state :state/root (state-root state))})))

(defn- operation-result [state operation-id input-root]
  (when-let [prior (get-in state [:operations operation-id])]
    (if (= input-root (:operation/input-root prior))
      {:accepted? true :idempotent? true :state state :effects []}
      {:accepted? false :errors [:operation-id-conflict] :state state :effects []})))

(defn post-challenge
  "Atomically derive a formal finding-challenge bond under the admitted policy.
   `:admission` is the application's already admitted challenge record; this
   adapter does not itself establish identity or challenge eligibility."
  [state {:keys [bond-id application-root challenge-root subject-root challenger
                 payer funder asset policy operation-id admission custody]}]
  (let [input {:bond/id bond-id :application/root application-root
               :challenge/root challenge-root :subject/root subject-root
               :challenger challenger :payer payer :funder funder :asset asset
               :policy/root (:policy/root policy) :operation/id operation-id
               :admission/root (:admission/root admission)}
        input-root (ref/sha256-ref
                    (canonical/domain-hash "PRF_RESEARCH_CHALLENGE_BOND_POST_V1" input))
        prior (operation-result state operation-id input-root)
        available (get-in state [:accounts (:principal/ref payer) asset] 0)
        amount (:policy/amount policy)
        fee    (:policy/fee policy)
        admitted? (and (= :admitted (:admission/status admission))
                       (= application-root (:application/root admission))
                       (= challenge-root (:challenge/root admission))
                       (= subject-root (:subject/root admission))
                       (ref/valid-sha256-ref? (:admission/root admission)))
        posted (when (and (nil? prior) admitted? (integer? amount) (pos? amount)
                          (integer? available) (<= amount available))
                 (kernel/post {:bond/id bond-id :application/root application-root
                               :challenge/root challenge-root :subject/root subject-root
                               :challenger challenger :payer payer :funder funder
                               :asset asset :gross-amount amount :policy policy
                               :operation/id operation-id :custody custody}))]
    (cond
      prior prior
      (not admitted?) {:accepted? false :errors [:challenge-not-admitted]
                       :state state :effects []}
      (not (and (integer? amount) (pos? amount)))
      {:accepted? false :errors [:invalid-policy-bond-amount]
       :state state :effects []}
      (not= research-reserve (:policy/forfeiture-destination policy))
      {:accepted? false :errors [:research-reserve-required]
       :state state :effects []}
      (and (integer? fee) (pos? fee))
      {:accepted? false :errors [:fee-disposition-undefined]
       :state state :effects []}
      (< available amount) {:accepted? false :errors [:insufficient-balance]
                            :state state :effects []}
      (not (:accepted? posted)) {:accepted? false :errors (:errors posted)
                                 :state state :effects []}
      :else
      (let [bond (:bond posted)
            op {:operation/input-root input-root :operation/kind :post
                :bond/root (:bond/root bond)}
            next (-> state
                     (assoc-in [:accounts (:principal/ref payer) asset]
                               (- available amount))
                     (update-in [:bonds bond-id] (constantly bond))
                     (assoc-in [:operations operation-id] op))
            next (assoc next :state/root (state-root next))]
        {:accepted? true :state next :bond bond
         :effects (:effects posted)}))))

(defn settle-challenge
  "Dispose a held research challenge bond from an application-admitted
   successful or unsuccessful challenge result. Inconclusive results preserve
   the held obligation and cannot be converted into an implicit forfeiture."
  [state {:keys [bond-id outcome operation-id]}]
  (let [bond (get-in state [:bonds bond-id])
        input {:bond/root (:bond/root bond) :outcome outcome
               :operation/id operation-id}
        input-root (ref/sha256-ref
                    (canonical/domain-hash "PRF_RESEARCH_CHALLENGE_BOND_SETTLE_V1" input))
        prior (operation-result state operation-id input-root)]
    (cond
      prior prior
      (nil? bond) {:accepted? false :errors [:unknown-bond] :state state :effects []}
      (not= (select-keys bond [:application/root :challenge/root :subject/root :policy/root])
            (select-keys outcome [:application/root :challenge/root :subject/root :policy/root]))
      {:accepted? false :errors [:outcome-binding-mismatch] :state state :effects []}
      (not= :admitted (:outcome/admission-status outcome))
      {:accepted? false :errors [:outcome-not-admitted] :state state :effects []}
      (not= (get-in bond [:policy :policy/authority-root]) (:outcome/authority-root outcome))
      {:accepted? false :errors [:outcome-authority-mismatch] :state state :effects []}
      (not (and (ref/valid-sha256-ref? (:outcome/root outcome))
                (ref/valid-sha256-ref? (:outcome/admission-root outcome))))
      {:accepted? false :errors [:invalid-outcome-admission] :state state :effects []}
      (contains? #{:inconclusive :unresolved} (:outcome/kind outcome))
      (let [next (assoc-in state [:operations operation-id]
                           {:operation/input-root input-root
                            :operation/kind :unresolved
                            :bond/root (:bond/root bond)})
            next (assoc next :state/root (state-root next))]
        {:accepted? true :state next :bond bond :disposition :held :effects []})
      :else
      (let [result (kernel/disposition bond {:outcome outcome :operation/id operation-id})]
        (if-not (:accepted? result)
          {:accepted? false :errors (:errors result) :state state :effects []}
          (let [terminal (:bond result)
                amount (:amount result)
                destination (:destination result)
                refund? (= :refund (:disposition result))
                next (cond-> (assoc-in state [:bonds bond-id] terminal)
                       refund? (update-in [:accounts (:principal/ref destination) (:asset bond)]
                                          (fnil + 0) amount)
                       (not refund?) (update-in [:reserve (:asset bond)] (fnil + 0) amount))
                next (assoc-in next [:operations operation-id]
                               {:operation/input-root input-root
                                :operation/kind (:disposition result)
                                :bond/root (:bond/root terminal)})
                next (assoc next :state/root (state-root next))]
            {:accepted? true :state next :bond terminal
             :disposition (:disposition result) :effects (:effects result)}))))))
