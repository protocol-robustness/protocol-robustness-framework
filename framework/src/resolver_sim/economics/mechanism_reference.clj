(ns resolver-sim.economics.mechanism-reference
  "Modeled reference inputs for the staking and appeal-bond kernels.

   The kernels demand policies, roots, custody evidence and admitted outcomes.
   A simulation scenario should say only \"alice stakes 60\", so this namespace
   derives the rest deterministically from the simple scenario parameters.

   EVERYTHING HERE IS MODELED. Custody proofs, admissions and authority roots
   are hashes of the scenario parameters. They prove nothing about external
   custody or real authorisation, and the kernels' own validation is unchanged.
   The reference policy is fee-free. Outcomes take their admission status from
   the scenario, so a negative control can present an unadmitted outcome."
  (:require [resolver-sim.economics.appeal-bond :as bond]
            [resolver-sim.economics.staking :as staking]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]))

(defn- root [domain value]
  (ref/sha256-ref (canonical/domain-hash domain value)))

(def application-root (root "PRF_SHARED_CAPITAL_REFERENCE_APP_V1" {:application "shared-capital"}))
(def authority-root (root "PRF_SHARED_CAPITAL_REFERENCE_AUTHORITY_V1" {:basis :modeled}))
(def asset :SYNTH)

(defn principal [account] {:principal/kind :opaque-id :principal/ref account})

(defn- proof [& parts] (root "PRF_SHARED_CAPITAL_REFERENCE_PROOF_V1" (vec parts)))

;; --- staking ---------------------------------------------------------------

(defn stake-policy [{:keys [account slash-destination]}]
  (let [{:keys [accepted? policy errors]}
        (staking/build-policy
         {:application-root application-root :id :reference-stake-v1 :asset asset
          :authority-root authority-root
          :withdrawal-beneficiary (principal account)
          :slash-destination slash-destination
          :outcome-dispositions {:fulfilled :release :breached :slash}})]
    (when-not accepted? (throw (ex-info "invalid reference stake policy"
                                        {:error :invalid-reference-policy :errors errors})))
    policy))

(defn stake-post-args [{:keys [id account amount slash-destination operation-id]}]
  (let [policy (stake-policy {:account account
                              :slash-destination (or slash-destination "slash-reserve")})]
    {:position/id id :application/root application-root
     :principal (principal account) :funder (principal account) :asset asset
     :amount amount :policy policy :operation/id operation-id
     :custody {:custody/basis :modeled :application/root application-root
               :position/id id :policy/root (:policy/root policy)
               :custody/asset asset :custody/amount amount
               :custody/proof-root (proof :stake id operation-id amount)
               :custody/position-ref (str "custody:stake:" id)}}))

(defn stake-fund-args [position {:keys [account amount operation-id]}]
  {:amount amount :funder (principal account) :operation/id operation-id
   :custody {:custody/basis :modeled :application/root application-root
             :position/id (:position/id position) :policy/root (:policy/root position)
             :custody/position-ref (:custody/position-ref position)
             :custody/asset asset :custody/amount amount
             :custody/proof-root (proof :stake-fund (:position/id position) operation-id amount)}})

(defn- responsibility-root [position restriction-id]
  (proof :responsibility (:position/id position) restriction-id))

(defn stake-restrict-args [position {:keys [restriction-id amount operation-id]}]
  (let [r (responsibility-root position restriction-id)
        admission-root (proof :responsibility-admission (:position/id position) restriction-id amount)]
    {:restriction/id restriction-id :responsibility {:responsibility/root r}
     :amount amount :operation/id operation-id
     :admission {:responsibility/admission-status :admitted
                 :responsibility/admission-root admission-root
                 :application/root application-root :position/id (:position/id position)
                 :policy/root (:policy/root position) :responsibility/root r
                 :restriction/amount amount
                 :principal/ref (get-in position [:principal :principal/ref])
                 :authority/root authority-root}}))

(defn stake-settle-args [position {:keys [restriction-id outcome slash-amount operation-id
                                          admission-status]}]
  (let [id (:position/id position)]
    {:restriction/id restriction-id :operation/id operation-id
     :outcome (cond-> {:application/root application-root :position/id id
                       :policy/root (:policy/root position)
                       :restriction/id restriction-id
                       :responsibility/root (responsibility-root position restriction-id)
                       :outcome/kind outcome
                       :outcome/root (proof :outcome id restriction-id outcome)
                       :outcome/admission-status (or admission-status :admitted)
                       :outcome/authority-root authority-root
                       :outcome/admission-root (proof :outcome-admission id restriction-id outcome)}
                (some? slash-amount) (assoc :outcome/slash-amount slash-amount))}))

;; --- appeal bond (fee-free reference policy) ------------------------------

(defn bond-policy [{:keys [amount beneficiary forfeiture-destination]}]
  (let [{:keys [accepted? policy errors]}
        (bond/build-policy
         {:application-root application-root :id :reference-bond-v1 :asset asset
          :amount amount :fee 0 :refund-beneficiary (principal beneficiary)
          :forfeiture-destination forfeiture-destination :authority-root authority-root})]
    (when-not accepted? (throw (ex-info "invalid reference bond policy"
                                        {:error :invalid-reference-policy :errors errors})))
    policy))

(defn bond-post-args [{:keys [id account amount beneficiary forfeiture-destination
                              operation-id]}]
  (let [policy (bond-policy {:amount amount :beneficiary (or beneficiary account)
                             :forfeiture-destination (or forfeiture-destination "forfeit-reserve")})
        challenge (proof :challenge id)
        subject (proof :subject id)]
    {:bond/id id :application/root application-root :challenge/root challenge
     :subject/root subject :challenger (principal account) :payer (principal account)
     :funder (principal account) :asset asset :gross-amount amount :policy policy
     :operation/id operation-id
     :custody {:custody/basis :modeled :application/root application-root
               :challenge/root challenge :subject/root subject
               :policy/root (:policy/root policy) :custody/asset asset
               :custody/amount amount
               :custody/proof-root (proof :bond id operation-id amount)
               :custody/position-ref (str "custody:bond:" id)}}))

(defn bond-dispose-args [b {:keys [outcome admission-status operation-id]}]
  {:operation/id operation-id
   :outcome {:application/root (:application/root b) :challenge/root (:challenge/root b)
             :subject/root (:subject/root b) :policy/root (:policy/root b)
             :outcome/kind outcome
             :outcome/root (proof :bond-outcome (:bond/id b) outcome)
             :outcome/admission-status (or admission-status :admitted)
             :outcome/authority-root (get-in b [:policy :policy/authority-root])
             :outcome/admission-root (proof :bond-outcome-admission (:bond/id b) outcome)}})
