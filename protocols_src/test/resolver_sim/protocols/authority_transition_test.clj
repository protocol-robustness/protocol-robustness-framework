(ns resolver-sim.protocols.authority-transition-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.protocols.adjudication-transition :as adjudication-transition]
            [resolver-sim.protocols.authority-transition :as sut]
            [resolver-sim.protocols.authority-transition-reference :as reference]
            [resolver-sim.research.interactions :as interactions]))

(defn- root [x] (str "sha256:" (hc/domain-hash :evidence-record {:x x})))
(defn- principal [ref] {:principal/kind :opaque-id :principal/ref ref})
(defn- subject-of [case] (get-in case [:transition :transition/subject-root]))
(defn- without-assessment-for
  "Drop the admitted assessment that covers the pair (successor, `ref`)."
  [case ref]
  (update case :assessments
          (fn [assessments]
            (vec (remove #(contains? (set (:assessment/principal-refs %)) ref) assessments)))))

(deftest reference-transition-is-accepted-for-every-kind
  (doseq [kind sut/transition-kinds]
    (testing (str kind)
      (let [result (sut/evaluate-authority-transition (reference/reference-case {:kind kind}))]
        (is (= :accepted (:decision result)))
        (is (:accepted? result))
        (is (empty? (:errors result)))
        (is (= #{:predecessor :parties :infrastructure} (set (keys (:dimensions result)))))
        (is (every? #(= :independent (:status %)) (vals (:dimensions result))))))))

(deftest missing-or-incomplete-evidence-is-undetermined-and-never-accepted
  (let [case (reference/reference-case)]
    (testing "no assessment for one dispute party"
      (let [result (sut/evaluate-authority-transition (without-assessment-for case "buyer"))]
        (is (= :undetermined (:decision result)))
        (is (not (:accepted? result)))
        (is (= :independence-unresolved (get-in result [:dimensions :parties :status])))
        (is (= :independent (get-in result [:dimensions :predecessor :status])))))
    (testing "no assessment for the predecessor"
      (is (= :undetermined
             (:decision (sut/evaluate-authority-transition
                         (without-assessment-for case "adjudicator-l0"))))))
    (testing "the relationship set is not declared complete"
      (is (= :undetermined
             (:decision (sut/evaluate-authority-transition
                         (assoc case :relationships-complete? false))))))
    (testing "a required dimension with no counterparties is not vacuously independent"
      (let [result (sut/evaluate-authority-transition (assoc case :parties []))]
        (is (= :undetermined (:decision result)))
        (is (= :no-counterparties-supplied (get-in result [:dimensions :parties :reason])))))
    (testing "no evidence at all"
      (is (= :undetermined
             (:decision (sut/evaluate-authority-transition (assoc case :assessments []))))))))

(deftest policy-decides-which-independence-is-mandatory
  (let [case (without-assessment-for (reference/reference-case) "sequencer-operator")
        narrowed {:policy/id :test/no-infrastructure
                  :policy/require-independence-from #{:predecessor :parties}}]
    (is (= :undetermined (:decision (sut/evaluate-authority-transition case)))
        "the default policy requires independence from infrastructure")
    (is (= :accepted (:decision (sut/evaluate-authority-transition (assoc case :policy narrowed))))
        "a policy that does not require it does not block on it")
    (is (not (contains? (:dimensions (sut/evaluate-authority-transition (assoc case :policy narrowed)))
                        :infrastructure)))))

(deftest a-verified-conflict-or-self-review-rejects-the-successor
  (let [case (reference/reference-case)
        subject (subject-of case)]
    (testing "a verified common-control relationship with the infrastructure"
      (let [conflict (interactions/build-relationship
                      {:type :common-control
                       :subjects [(principal "adjudicator-l1") (principal "sequencer-operator")]
                       :activity-root subject :provenance :adjudicated
                       :evidence-roots [(root :evidence)] :status :verified
                       :determination-root (root :determination)})
            result (sut/evaluate-authority-transition (assoc case :relationships [conflict]))]
        (is (= :rejected (:decision result)))
        (is (= :not-independent (get-in result [:dimensions :infrastructure :status])))
        (is (= :independent (get-in result [:dimensions :predecessor :status])))))
    (testing "a rejection outranks an undetermined dimension"
      (let [conflict (interactions/build-relationship
                      {:type :financial-interest
                       :subjects [(principal "adjudicator-l1") (principal "seller")]
                       :activity-root subject :provenance :adjudicated
                       :evidence-roots [(root :evidence)] :status :verified
                       :determination-root (root :determination)})]
        (is (= :rejected
               (:decision (sut/evaluate-authority-transition
                           (-> (without-assessment-for case "sequencer-operator")
                               (assoc :relationships [conflict]))))))))
    (testing "the successor is the same person as the predecessor under another adjudicator type"
      (let [self (reference/reference-case {:successor-principal "adjudicator-l0"
                                            :successor-type :panel})
            result (sut/evaluate-authority-transition self)]
        (is (not= (get-in self [:predecessor :adjudicator/root])
                  (get-in self [:successor :adjudicator/root])))
        (is (= :rejected (:decision result)))
        (is (= :self-review (get-in result [:dimensions :predecessor :pairs 0 :reason])))))
    (testing "the successor is one of the dispute parties"
      (let [result (sut/evaluate-authority-transition
                    (reference/reference-case {:successor-principal "buyer"}))]
        (is (= :rejected (:decision result)))
        (is (= :not-independent (get-in result [:dimensions :parties :status])))))))

(deftest inconsistent-ineligible-or-misdeclared-transitions-are-rejected
  (let [case (reference/reference-case)]
    (testing "an ineligible transition"
      (let [ineligible (-> (:eligibility case)
                           (dissoc :transition/eligibility-root)
                           (assoc :transition/eligibility :ineligible)
                           adjudication-transition/build-eligibility)
            result (sut/evaluate-authority-transition (assoc case :eligibility ineligible))]
        (is (= :rejected (:decision result)))
        (is (some #{:transition-ineligible} (:errors result)))))
    (testing "a kind that differs from the declared transition type"
      (let [result (sut/evaluate-authority-transition (assoc case :kind :escalation))]
        (is (= :rejected (:decision result)))
        (is (some #{:transition-kind-mismatch} (:errors result)))))
    (testing "an unknown kind"
      (let [result (sut/evaluate-authority-transition (assoc case :kind :unlisted))]
        (is (= :rejected (:decision result)))
        (is (some #{:unknown-transition-kind} (:errors result)))))
    (testing "a decision issued by a different adjudicator than the transition names"
      (let [tampered (assoc-in case [:decision :decision/adjudicator-root] (root :someone-else))
            result (sut/evaluate-authority-transition tampered)]
        (is (= :rejected (:decision result)))
        (is (seq (:errors result)))))
    (testing "identity artifacts that are not the ones the transition names"
      (let [result (sut/evaluate-authority-transition
                    (assoc case :successor (:predecessor case)))]
        (is (= :rejected (:decision result)))
        (is (some #{:successor-not-distinct :successor-identity-mismatch} (:errors result)))))))

(deftest a-policy-that-does-not-require-predecessor-independence-is-invalid
  (let [case (reference/reference-case)]
    (doseq [policy [{:policy/id :test/none :policy/require-independence-from #{}}
                    {:policy/id :test/parties-only :policy/require-independence-from #{:parties}}
                    {:policy/id :test/unknown-dimension
                     :policy/require-independence-from #{:predecessor :auditors}}
                    {:policy/require-independence-from #{:predecessor}}]]
      (let [result (sut/evaluate-authority-transition (assoc case :policy policy))]
        (is (= :rejected (:decision result)) (pr-str policy))
        (is (some #{:invalid-policy} (:errors result)) (pr-str policy))))))
