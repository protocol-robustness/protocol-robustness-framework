(ns resolver-sim.economics.staking-reference-apps
  "Reference profiles that compose application-specific responsibility and
   evidence rules with the shared staking kernel. These constructors derive
   commitments from adapter-verified evidence; they do not authenticate it."
  (:require [resolver-sim.economics.staking :as kernel]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]))

(def profiles
  {:code-stability
   {:application/kind :application/code-stability
    :policy/id :code-stability-stake-v1
    :obligations #{:reproducible-build :critical-fix-response
                   :no-unauthorised-breaking-change}
    :outcomes {:stable :release :material-breach :slash}
    :evidence {:stable #{:reviewed-source-root :build-reproduction-root}
               :material-breach #{:change-review-root :impact-assessment-root}}
    :purpose "Stake against accepted code maintenance and change-control duties."}

   :dag-availability
   {:application/kind :application/dag-availability
    :policy/id :dag-availability-stake-v1
    :obligations #{:content-retrievable :proof-available :retention-period-met}
    :outcomes {:available :release :unavailable :slash}
    :evidence {:available #{:retrieval-receipt-root :proof-verification-root}
               :unavailable #{:availability-challenge-root :failed-retrieval-root}}
    :purpose "Stake against accepted artifact and proof availability duties."}})

(defn- rooted [domain artifact root-key]
  (ref/sha256-ref (canonical/domain-hash domain (dissoc artifact root-key))))

(defn profile [profile-id]
  (get profiles profile-id))

(defn build-policy
  "Build a frozen policy for one reference application. Asset, authority,
   beneficiary and slash destination remain parameters of the deployment."
  [profile-id {:keys [application-root asset authority-root
                      withdrawal-beneficiary slash-destination slash-source]}]
  (if-let [profile (profile profile-id)]
    (kernel/build-policy
     {:application-root application-root :id (:policy/id profile)
      :asset asset :authority-root authority-root
      :withdrawal-beneficiary withdrawal-beneficiary
      :slash-destination slash-destination
      :slash-source slash-source
      :outcome-dispositions (:outcomes profile)})
    {:accepted? false :errors [:unknown-staking-profile]}))

(defn build-responsibility
  "Commit a profile-specific continuing duty. Stake amount is intentionally
   selected by application policy and remains outside the duty identity."
  [profile-id {:keys [application-root policy-root principal subject-root
                      obligations scope validity-root]}]
  (if-let [profile (profile profile-id)]
    (let [responsibility {:responsibility/schema "reference-staking-duty.v1"
                          :responsibility/profile profile-id
                          :responsibility/application-kind (:application/kind profile)
                          :application/root application-root
                          :policy/root policy-root
                          :principal principal :subject/root subject-root
                          :responsibility/obligations (vec (sort (distinct obligations)))
                          :responsibility/scope scope
                          :responsibility/validity-root validity-root}
          invalid (cond-> []
                    (not (ref/valid-sha256-ref? application-root))
                    (conj :invalid-application-root)
                    (not (ref/valid-sha256-ref? policy-root)) (conj :invalid-policy-root)
                    (not (and (map? principal)
                              (contains? #{:opaque-id :pseudonym :commitment}
                                         (:principal/kind principal))
                              (string? (:principal/ref principal))
                              (seq (:principal/ref principal))))
                    (conj :invalid-principal)
                    (not (ref/valid-sha256-ref? subject-root)) (conj :invalid-subject-root)
                    (not (and (vector? (:responsibility/obligations responsibility))
                              (seq (:responsibility/obligations responsibility))
                              (every? (:obligations profile)
                                      (:responsibility/obligations responsibility))))
                    (conj :unsupported-obligation)
                    (not (and (string? scope) (seq scope))) (conj :invalid-scope)
                    (not (ref/valid-sha256-ref? validity-root)) (conj :invalid-validity-root))]
      (if (seq invalid)
        {:accepted? false :errors invalid}
        {:accepted? true
         :responsibility (assoc responsibility :responsibility/root
                                (rooted "PRF_REFERENCE_STAKING_DUTY_V1"
                                        responsibility :responsibility/root))}))
    {:accepted? false :errors [:unknown-staking-profile]}))

(defn admit-responsibility
  "Project an externally verified responsibility-admission proof into the
   generic kernel's admission shape. The caller supplies the verification root
   only after authenticating the application authority and accepted duty."
  [profile-id position responsibility
   {:keys [restriction-id amount verification-root authority-root]}]
  (let [profile (profile profile-id)
        admission {:responsibility/admission-status :admitted
                   :application/root (:application/root position)
                   :position/id (:position/id position)
                   :policy/root (:policy/root position)
                   :responsibility/root (:responsibility/root responsibility)
                   :restriction/amount amount
                   :principal/ref (get-in responsibility [:principal :principal/ref])
                   :authority/root authority-root
                   :responsibility/verification-root verification-root
                   :restriction/id restriction-id
                   :position/predecessor-root (:position/root position)}
        valid? (and profile
                    (= profile-id (:responsibility/profile responsibility))
                    (= (:application/kind profile)
                       (:responsibility/application-kind responsibility))
                    (= (:policy/id profile) (get-in position [:policy :policy/id]))
                    (= (:application/root position) (:application/root responsibility))
                    (= (:policy/root position) (:policy/root responsibility))
                    (= (:responsibility/root responsibility)
                       (rooted "PRF_REFERENCE_STAKING_DUTY_V1"
                               responsibility :responsibility/root))
                    (and (vector? (:responsibility/obligations responsibility))
                         (seq (:responsibility/obligations responsibility))
                         (every? (:obligations profile)
                                 (:responsibility/obligations responsibility)))
                    (ref/valid-sha256-ref? (:subject/root responsibility))
                    (ref/valid-sha256-ref?
                     (:responsibility/validity-root responsibility))
                    (and (map? (:principal responsibility))
                         (= (:principal/ref (:principal position))
                            (get-in responsibility [:principal :principal/ref])))
                    (= (get-in position [:policy :policy/authority-root]) authority-root)
                    (ref/valid-sha256-ref? verification-root))
        admission (assoc admission :responsibility/admission-root
                         (rooted "PRF_REFERENCE_STAKING_DUTY_ADMISSION_V1"
                                 admission :responsibility/admission-root))]
    (if-not valid?
      {:accepted? false :errors [:responsibility-admission-binding-invalid]}
      {:accepted? true
       :admission admission
       :restriction-request {:restriction/id restriction-id
                             :responsibility {:responsibility/root
                                              (:responsibility/root responsibility)}
                             :amount amount}})))

(defn outcome-evidence
  "Build the profile-specific outcome admitted to settle a restriction. The
   evidence values and authority result must already have been authenticated by
   the application adapter. Missing evidence fails closed."
  [profile-id position restriction responsibility
   {:keys [outcome-kind evidence-roots verification-root authority-root slash-amount]}]
  (let [profile (profile profile-id)
        required (get-in profile [:evidence outcome-kind])
        evidence-roots (or evidence-roots {})
        policy (:policy position)
        locked (get-in position [:position/restrictions restriction])
        remaining (:restriction/remaining locked)
        slash-limit (if (= :restricted-then-available
                           (:policy/slash-source policy))
                      (when (and (integer? remaining)
                                 (integer? (:stake/available position)))
                        (+ remaining (:stake/available position)))
                      remaining)
        slash? (= :slash (get-in profile [:outcomes outcome-kind]))
        outcome-base {:application/root (:application/root position)
                      :position/id (:position/id position)
                      :policy/root (:policy/root position)
                      :restriction/id restriction
                      :responsibility/root (:responsibility/root responsibility)
                      :outcome/kind outcome-kind
                      :outcome/evidence-roots evidence-roots
                      :outcome/slash-amount (if slash? slash-amount 0)}
        outcome-root (when (and profile required)
                       (rooted "PRF_REFERENCE_STAKING_OUTCOME_V1"
                               outcome-base :outcome/root))
        outcome-admission {:outcome/root outcome-root
                           :outcome/verification-root verification-root
                           :outcome/authority-root (:policy/authority-root policy)}
        admission-root (when outcome-root
                         (rooted "PRF_REFERENCE_STAKING_OUTCOME_ADMISSION_V1"
                                 outcome-admission :outcome/admission-root))
        valid? (and profile required
                    (= profile-id (:responsibility/profile responsibility))
                    (= (:policy/id profile) (:policy/id policy))
                    (= (:position/root position) (kernel/position-root position))
                    (= (:policy/root position) (kernel/policy-root policy))
                    (= (:responsibility/root responsibility)
                       (rooted "PRF_REFERENCE_STAKING_DUTY_V1"
                               responsibility :responsibility/root))
                    (= (:application/root position)
                       (:application/root responsibility))
                    (= (:policy/root position) (:policy/root responsibility))
                    (= (:responsibility/root responsibility)
                       (:responsibility/root locked))
                    (= :active (:restriction/status locked))
                    (= (:policy/authority-root policy) authority-root)
                    (every? (fn [evidence-type]
                              (ref/valid-sha256-ref? (get evidence-roots evidence-type)))
                            required)
                    (ref/valid-sha256-ref? verification-root)
                    (if slash?
                      (and (integer? slash-amount) (pos? slash-amount)
                           (integer? slash-limit) (<= slash-amount slash-limit))
                      (or (nil? slash-amount) (zero? slash-amount))))]
    (if-not valid?
      {:accepted? false :errors [:outcome-evidence-or-slash-amount-invalid]}
      {:accepted? true
       :outcome (merge outcome-base outcome-admission
                       {:outcome/admission-root admission-root
                        :outcome/admission-status :admitted})})))

(defn restrict [position {:keys [responsibility admission-request operation-id]}]
  (let [{:keys [accepted? errors admission restriction-request]}
        (admit-responsibility (:responsibility/profile responsibility)
                              position responsibility admission-request)]
    (if-not accepted?
      {:accepted? false :errors errors :position position}
      (kernel/restrict position
                       (assoc restriction-request :admission admission
                              :operation/id operation-id)))))

(defn settle [profile-id position restriction responsibility
              {:keys [outcome-request operation-id]}]
  (let [{:keys [accepted? errors outcome]}
        (outcome-evidence profile-id position restriction responsibility outcome-request)]
    (if-not accepted?
      {:accepted? false :errors errors :position position}
      (kernel/settle-restriction position
                                 {:restriction/id restriction :outcome outcome
                                  :operation/id operation-id}))))
