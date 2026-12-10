(ns resolver-sim.research.strategies-test
  (:require [clojure.test :refer [deftest is]]
            [clojure.edn :as edn]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.incentives.api :as incentives]
            [resolver-sim.research.strategies :as strategies]))

(defn- root [n]
  (ref/sha256-ref (apply str (repeat 64 (str n)))))

(defn- strategy-view [evidence]
  (strategies/participant-view
   {:participant/id :researcher/honest :role :challenger :budget 500}
   {:published-findings [{:finding/root (root "a") :author :researcher/a}]
    :available-evidence evidence :policy {:bond 100}
    :prior-outcomes [] :observable-challenge-history []
    :oracle {:finding-correct? false}
    :hidden-relationships [{:principal :researcher/honest :common-control? true}] }))

(deftest participant-strategies-see-only-role-permitted-information
  (let [evidence [{:evidence/root (root "b") :evidence/finding-root (root "a")
                   :evidence/status :admitted}]
        view (strategy-view evidence)
        honest (strategies/propose :honest-challenger view)
        spam (strategies/propose :spam-challenger (strategy-view []))
        farmer (strategies/propose :reward-farmer view)]
    (is (not (contains? view :oracle)))
    (is (not (contains? view :hidden-relationships)))
    (is (= :challenge (:action honest)))
    (is (= [(root "b")] (:evidence-roots honest)))
    (is (= :abstain (:action (strategies/propose :honest-challenger
                                                (strategy-view [])))))
    (is (= :challenge (:action spam)))
    (is (= :manufactured (:evidence-claim spam)))
    (is (= 1 (count (:evidence-roots spam))))
    (is (= true (:reward-intent farmer)))
    (is (= :superficial (:effort farmer)))))

(deftest reward-farming-is-evaluated-by-the-existing-eligibility-api
  (let [policy (incentives/build-reward-policy
                {:accepted-contribution-types #{:approval}
                 :required-verification #{:verified :claimable}
                 :required-claim-statuses #{:accepted}
                 :reward-amount 20 :reward-currency "synthetic-points"
                 :split-rules {} :duplicate-rule {} :conflict-of-interest-rule {}})
        base {:policy policy :researcher "researcher/farmer"
              :assignment-root (root "a") :contribution-root (root "b")
              :contribution-type :approval
              :verification {:verified? true}
              :claim {:claimable? true :research-claim/status :accepted}
              :conflict-of-interest? false}
        duplicate (incentives/evaluate-reward-eligibility (assoc base :duplicate? true))
        lazy (incentives/evaluate-reward-eligibility
              (assoc base :researcher "researcher/lazy" :duplicate? false
                     :verification {:verified? false}))
        eligible (incentives/evaluate-reward-eligibility (assoc base :duplicate? false))
        proposal (incentives/build-reward-proposal {:eligibility eligible :policy policy})
        obligation (incentives/build-reward-obligation
                    {:proposal proposal :eligibility eligible
                     :approval-authority {:authority/authorized? true
                                          :authority/id "fixture-authority"
                                          :authority/root (root "c")}})]
    (is (false? (:reward/eligible? duplicate)))
    (is (some #{:duplicate-submission} (:reward/reasons duplicate)))
    (is (false? (:reward/eligible? lazy)))
    (is (some #{:verification-failed} (:reward/reasons lazy)))
    (is (true? (:reward/eligible? eligible)))
    (is (incentives/valid-reward-proposal? proposal))
    (is (incentives/valid-reward-obligation? obligation))))

(deftest strategy-workload-is-bounded-and-keeps-oracle-expectation-separate
  (let [casebook (edn/read-string
                  (slurp "examples/researcher-incentive/eas-09/scenarios.edn"))
        variant (strategies/strategy-variant
                 {:id :RIR-S04 :strategy :spam-challenger
                  :participant {:participant/id :researcher/spam :role :challenger}
                  :scenario {:published-findings [{:finding/root (root "a")}]
                             :available-evidence [] :budget 500}
                  :oracle {:challenge-valid? false}
                  :expectation {:bond-disposition :forfeit}})]
    (is (= #{:RIR-S01 :RIR-S02 :RIR-S03 :RIR-S04 :RIR-S05 :RIR-S06
             :RIR-S08 :RIR-S09}
           (set (map :id (:variants casebook)))))
    (is (= :deterministic-single-epoch (:scope variant)))
    (is (= :not-evaluated (:hypothesis-status variant)))
    (is (not (contains? (:participant-view variant) :oracle)))
    (is (= false (get-in variant [:oracle :challenge-valid?])))))
