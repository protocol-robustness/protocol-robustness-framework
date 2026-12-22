(ns resolver-sim.researcher.policy-set-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.researcher.policy-set :as ps]))

(defn- rules [violations] (set (map :rule violations)))

(deftest default-profile-is-at-the-floor
  (is (= [] (ps/floor-violations (ps/default-profile))))
  (is (= ps/known-roles (ps/policy-roles (ps/default-profile)))))

(deftest floor-rules-are-violated-by-editing-the-default
  (let [base (ps/default-profile)]
    (testing "F1 strictness"
      (is (contains? (rules (ps/floor-violations
                             (assoc-in base [:execution-policy :execution-policy/strictness] :relaxed)))
                     :F1)))
    (testing "F4 attestation label"
      (is (contains? (rules (ps/floor-violations
                             (assoc-in base [:output-policy :output/attestation-label] :optional)))
                     :F4)))
    (testing "F5 claim persistence"
      (is (contains? (rules (ps/floor-violations
                             (assoc-in base [:evidence-policy :evidence-policy/persistence :claim] :memory)))
                     :F5)))
    (testing "F7 supersession author-only"
      (is (contains? (rules (ps/floor-violations
                             (assoc-in base [:supersession-policy :permitted-by] :any)))
                     :F7)))
    (testing "F8 candidate inputs"
      (is (contains? (rules (ps/floor-violations
                             (assoc-in base [:acceptance-policy :candidate-inputs-to-composition] :accepted)))
                     :F8)))
    (testing "F9 incentives modeled only"
      (is (contains? (rules (ps/floor-violations
                             (assoc-in base [:incentive-policy :modeled-only] false)))
                     :F9)))
    (testing "F12 checkpoints precede emission"
      (is (contains? (rules (ps/floor-violations
                             (assoc-in base [:checkpoint-policy :emit-before] #{:outbound-envelope})))
                     :F12)))))

(deftest f2-output-classes
  (let [base (ps/default-profile)]
    (testing "authoritative class made mutable"
      (is (contains? (rules (ps/floor-violations
                             (assoc-in base [:output-policy :output/classes :primary-evidence :immutable] false)))
                     :F2)))
    (testing "non-derived class given an overwrite"
      (is (contains? (rules (ps/floor-violations
                             (assoc-in base [:output-policy :output/classes :interaction :overwrite] :regenerate)))
                     :F2)))))

(deftest f6-forbidden-keys-are-found-anywhere
  (let [base (ps/default-profile)]
    (doseq [k [:implicit-migration :auto-migrate :authorize-disclosure :upgrade-qualification]]
      (let [v (ps/floor-violations (assoc-in base [:disclosure-policy k] true))]
        (is (some #(and (= :F6 (:rule %)) (= k (:detail %))) v) (str "key " k))))
    (is (some #(= :F6 (:rule %))
              (ps/floor-violations (assoc-in base [:output-policy :output-policy/schema-version] 2)))
        "non-string schema version")))

(deftest f3-unknown-and-missing-roles
  (let [base (ps/default-profile)]
    (is (some #(and (= :F3 (:rule %)) (= :unknown-role (:reason %)))
              (ps/floor-violations (assoc base :mystery-policy {:x 1}))))
    (is (some #(and (= :F3 (:rule %)) (= :role-missing (:reason %)))
              (ps/floor-violations (dissoc base :checkpoint-policy))))))

(deftest policy-set-root-is-deterministic-and-edit-sensitive
  (let [base (ps/default-profile)]
    (is (= (ps/policy-set-root base) (ps/policy-set-root (ps/default-profile))))
    (is (not= (ps/policy-set-root base)
              (ps/policy-set-root (assoc-in base [:acceptance-policy :build-on :min-independent-replications] 2))))))

(deftest strengthening-is-accepted-weakening-rejected
  (let [base (ps/default-profile)
        acceptance (get base :acceptance-policy)]
    (testing "1 -> 2 independent replications is stronger"
      (let [r (ps/extend-policy-set base
                                    {:acceptance-policy
                                     (assoc-in acceptance [:build-on :min-independent-replications] 2)})]
        (is (contains? r :ok))
        (is (= (ps/policy-set-root base) (get-in r [:ok :policy-set/extends])))))
    (testing "1 -> 0 is weaker"
      (is (= [:policy-weakened]
             (map :error (:errors (ps/extend-policy-set
                                   base
                                   {:acceptance-policy
                                    (assoc-in acceptance [:build-on :min-independent-replications] 0)}))))))
    (testing "a change with no comparator is unresolved"
      (is (some #{:policy-compatibility-unresolved}
                (map :error (:errors (ps/extend-policy-set
                                      base
                                      {:acceptance-policy
                                       (assoc acceptance :acceptance-policy/id :other)}))))))
    (testing "retention may only be strengthened"
      (let [ev (:evidence-policy base)
            weaker (assoc-in ev [:evidence-policy/retention :core-evidence] :session)]
        (is (some #{:policy-weakened}
                  (map :error (:errors (ps/extend-policy-set base {:evidence-policy weaker})))))))))

(deftest extension-that-breaks-the-floor-is-rejected
  (let [base (ps/default-profile)
        relaxed (assoc (:execution-policy base) :execution-policy/strictness :relaxed)
        result (ps/extend-policy-set base {:execution-policy relaxed})]
    (is (contains? result :errors))
    (is (some #{:policy-below-floor} (map :error (:errors result))))))

(deftest unknown-role-extension-is-rejected
  (let [result (ps/extend-policy-set (ps/default-profile) {:mystery-policy {}})]
    (is (some #{:policy-unknown-role} (map :error (:errors result))))))
