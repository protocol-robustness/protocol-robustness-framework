(ns resolver-sim.validation.gate-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.validation.gate :as gate]))

(defn pinned-profile []
  (let [profile {:profile/id :test/v1
                 :integrity-check-ids #{:conservation}
                 :economic-check-ids #{:budget-balance}
                 :strategic-property-ids #{:split-invariance}}]
    (assoc profile :profile/root (gate/validation-profile-root profile))))

(deftest integrity-gate-passes-with-clean-checks
  (let [result (gate/evaluate-integrity-gate
                [{:check/id :conservation :status :pass
                  :validation-class :validation.class/algebraic-integrity}
                 {:check/id :non-negative :status :pass
                  :validation-class :validation.class/algebraic-integrity}]
                :witnesses [{:exercised-fill? true}])]
    (is (= :pass (:verdict result)))
    (is (= 2 (:checks-executed result)))
    (is (nil? (:blocked-reason result)))))

(deftest integrity-gate-blocks-on-failure
  (let [result (gate/evaluate-integrity-gate
                [{:check/id :conservation :status :fail
                  :validation-class :validation.class/algebraic-integrity
                  :details {:imbalance 20}}]
                :witnesses [{:exercised-fill? true}])]
    (is (= :blocked (:verdict result)))
    (is (some? (:blocked-reason result)))))

(deftest integrity-gate-blocks-on-missing-witnesses
  (let [result (gate/evaluate-integrity-gate
                [{:check/id :conservation :status :pass
                  :validation-class :validation.class/algebraic-integrity}]
                :witnesses []
                :required-mechanisms #{:pro-rata})]
    (is (= :blocked (:verdict result)))
    (is (some? (:blocked-reason result)))))

(deftest integrity-gate-blocks-vacuous-unknown-and-uncovered-profile-checks
  (let [empty-result (gate/evaluate-integrity-gate [])
        unknown-result (gate/evaluate-integrity-gate
                        [{:check/id :c :status :mystery
                          :validation-class :validation.class/algebraic-integrity}]
                        :witnesses [{:exercised-fill? true}])
        missing-result (gate/evaluate-integrity-gate
                        [{:check/id :c :status :pass
                          :validation-class :validation.class/algebraic-integrity}]
                        :witnesses [{:exercised-fill? true}]
                        :required-check-ids #{:c :missing})]
    (is (= :blocked (:verdict empty-result)))
    (is (= :blocked (:verdict unknown-result)))
    (is (= :blocked (:verdict missing-result)))))

(deftest not-applicable-checks-require-pinned-policy
  (let [base [{:check/id :c :validation-class :validation.class/algebraic-integrity
               :status :not-applicable}]
        witness [{:exercised-fill? true}]
        rejected (gate/evaluate-integrity-gate base :witnesses witness)
        accepted (gate/evaluate-integrity-gate
                  [(assoc (first base) :not-applicable-policy
                          {:policy/id :policy/scoped
                           :policy/root (str "sha256:" (apply str (repeat 64 "1")))})]
                  :witnesses witness)]
    (is (= :blocked (:verdict rejected)))
    (is (= :pass (:verdict accepted)))))

(deftest economic-gate-blocks-empty-or-unknown-applicable-checks
  (let [empty-result (gate/evaluate-economic-model-gate {:verdict :pass} [])
        unknown-result (gate/evaluate-economic-model-gate
                        {:verdict :pass}
                        [{:check/id :payoff :status :unknown
                          :validation-class :validation.class/payoff-property}])]
    (is (= :blocked (:verdict empty-result)))
    (is (= :blocked (:verdict unknown-result)))))

(deftest economic-model-gate-blocks-when-integrity-blocked
  (let [integrity {:gate :integrity :verdict :blocked :blocked-reason "test"}
        result (gate/evaluate-economic-model-gate
                integrity
                [{:check/id :budget-balance :status :pass
                  :validation-class :validation.class/payoff-property}])]
    (is (= :blocked (:verdict result)))
    (is (some? (:blocked-reason result)))))

(deftest economic-model-gate-blocks-inconclusive-upstream-results
  (is (= :blocked
         (:verdict (gate/evaluate-economic-model-gate
                    {:verdict :inconclusive}
                    [{:check/id :budget-balance :status :pass
                      :validation-class :validation.class/payoff-property}])))))

(deftest economic-model-gate-passes-with-clean-checks
  (let [integrity {:gate :integrity :verdict :pass}
        result (gate/evaluate-economic-model-gate
                integrity
                [{:check/id :budget-balance :status :pass
                  :validation-class :validation.class/payoff-property}
                 {:check/id :pro-rata-cross-product :status :pass
                  :validation-class :validation.class/allocation-property}])]
    (is (= :pass (:verdict result)))
    (is (= 2 (:checks-executed result)))))

(deftest economic-model-gate-blocks-on-failure
  (let [integrity {:gate :integrity :verdict :pass}
        result (gate/evaluate-economic-model-gate
                integrity
                [{:check/id :budget-balance :status :fail
                  :validation-class :validation.class/payoff-property
                  :details {:imbalance 10}}])]
    (is (= :blocked (:verdict result)))))

(deftest strategic-gate-passes-with-clean-deviations
  (let [economic {:gate :economic-model :verdict :pass}
        result (gate/evaluate-strategic-gate
                economic
                [{:property :split-invariance :verdict :verified}
                 {:property :merge-invariance :verdict :verified}]
                [])]
    (is (= :verified (:verdict result)))
    (is (= 2 (count (:properties result))))))

(deftest strategic-gate-violates-on-deviation-failure
  (let [economic {:gate :economic-model :verdict :pass}
        result (gate/evaluate-strategic-gate
                economic
                [{:property :split-invariance :verdict :violated}]
                [])]
    (is (= :violated (:verdict result)))))

(deftest strategic-gate-blocks-when-economic-blocked
  (let [economic {:gate :economic-model :verdict :blocked :blocked-reason "test"}
        result (gate/evaluate-strategic-gate economic [] [])]
    (is (= :blocked (:verdict result)))))

(deftest strategic-gate-does-not-pass-empty-or-inconclusive-results
  (is (= :inconclusive
         (:verdict (gate/evaluate-strategic-gate {:verdict :pass} [] []))))
  (is (= :inconclusive
         (:verdict (gate/evaluate-strategic-gate
                    {:verdict :pass}
                    [{:property :deviation :verdict :inconclusive}]
                    []))))
  (is (= :verified
         (:verdict (gate/evaluate-strategic-gate
                    {:verdict :pass} [] []
                    :required-properties #{:profile/scoped}
                    :not-applicable-policy {:policy/id "policy-v1"
                                            :policy/root (str "sha256:" (apply str (repeat 64 "1")))}))))
  (is (= :inconclusive
         (:verdict (gate/evaluate-strategic-gate
                    {:verdict :pass} [] []
                    :required-properties #{:profile/scoped})))))

(deftest strategic-gate-exposes-resolved-contract-ids
  (let [economic {:gate :economic-model :verdict :pass}
        multi (gate/evaluate-strategic-gate
               economic
               [{:property :split-invariance :verdict :verified}]
               []
               :contract-ids [:partial-fill/claimant-monotonicity
                              :partial-fill/claimant-split-merge-sybil])
        single (gate/evaluate-strategic-gate
                economic
                [{:property :split-invariance :verdict :verified}]
                []
                :contract-id :partial-fill/claimant-split-merge-sybil)]
    (is (= :partial-fill/claimant-monotonicity (:contract-id multi)))
    (is (= [:partial-fill/claimant-monotonicity
            :partial-fill/claimant-split-merge-sybil]
           (:contract-ids multi)))
    (is (= :partial-fill/claimant-split-merge-sybil (:contract-id single)))
    (is (= [:partial-fill/claimant-split-merge-sybil] (:contract-ids single)))))

(deftest strategic-gate-rejects-contract-provenance-disagreement
  (is (thrown? clojure.lang.ExceptionInfo
               (gate/evaluate-strategic-gate
                {:gate :economic-model :verdict :pass}
                []
                []
                :contract-id :partial-fill/claimant-split-merge-sybil
                :contract-ids [:partial-fill/claimant-monotonicity]))))

(deftest combined-gates-all-pass
  (let [result (gate/evaluate-gates
                [{:check/id :conservation :status :pass
                  :validation-class :validation.class/algebraic-integrity}]
                [{:check/id :budget-balance :status :pass
                  :validation-class :validation.class/payoff-property}]
                [{:property :split-invariance :verdict :verified}]
                []
                :witnesses [{:exercised-fill? true}]
                :profile (pinned-profile))]
    (is (= :verified (:overall-verdict result)))))

(deftest combined-gates-blocked-on-integrity-failure
  (let [result (gate/evaluate-gates
                [{:check/id :conservation :status :fail
                  :validation-class :validation.class/algebraic-integrity
                  :details {:imbalance 20}}]
                [{:check/id :budget-balance :status :pass
                  :validation-class :validation.class/payoff-property}]
                [{:property :split-invariance :verdict :verified}]
                []
                :witnesses [{:exercised-fill? true}]
                :profile (pinned-profile))]
    (is (= :blocked (:overall-verdict result)))
    (is (= :blocked (:verdict (first (:gates result)))))
    (is (= :blocked (:verdict (second (:gates result)))))
    (is (= :blocked (:verdict (nth (:gates result) 2))))))

(deftest combined-gates-reject-unpinned-profile
  (let [unbound (gate/evaluate-gates [] [] [] [] :witnesses [] :profile {})
        pinned (pinned-profile)
        substituted (gate/evaluate-gates [] [] [] [] :witnesses []
                                         :profile (update pinned :integrity-check-ids conj :substituted))]
    (is (= :blocked (:overall-verdict unbound)))
    (is (seq (:profile-errors unbound)))
    (is (= :blocked (:overall-verdict substituted)))
    (is (some #{:profile-root-invalid} (:profile-errors substituted)))))
