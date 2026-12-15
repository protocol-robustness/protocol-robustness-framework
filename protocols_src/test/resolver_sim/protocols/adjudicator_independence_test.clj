(ns resolver-sim.protocols.adjudicator-independence-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.protocols.adjudication-transition :as transition]
            [resolver-sim.protocols.adjudicator-identity :as identity]
            [resolver-sim.protocols.adjudicator-independence :as sut]
            [resolver-sim.research.interactions :as interactions]))

(defn- root [x] (str "sha256:" (hc/domain-hash :evidence-record {:x x})))
(defn- principal [ref] {:principal/kind :opaque-id :principal/ref ref})
(defn- adjudicator [type principal-ref]
  (identity/build-adjudicator-identity {:adjudicator/type type
                                        :adjudicator/principal principal-ref
                                        :protocol-instance/root (root :protocol)}))

(defn- transition-for [predecessor successor]
  (transition/build-authority-transition
   {:transition/subject-root (root :subject)
    :transition/predecessor-adjudicator-root (:adjudicator/root predecessor)
    :transition/successor-adjudicator-root (:adjudicator/root successor)}))

(defn- admitted-assessment [activity a b relationships]
  (interactions/build-independence-assessment
   {:activity-root activity :researcher a :reviewer b
    :relationships relationships :as-of nil
    :completeness {:completeness/basis "test scoped relationship universe"
                   :completeness/as-of nil
                   :completeness/principal-refs [(:principal/ref a) (:principal/ref b)]}
    :responsibility-root nil :policy-root (root :policy) :authority-root (root :authority)
    :admission-status :admitted :result :independent}))

(defn- request [predecessor successor extra]
  (merge {:transition (transition-for predecessor successor)
          :predecessor predecessor :successor successor
          :related-principals [] :relationships [] :relationships-complete? true
          :assessments []}
         extra))

(deftest successor-must-be-independent-of-predecessor-and-related-parties
  (let [activity (root :subject)
        l0 (adjudicator :resolver "resolver-l0")
        l1 (adjudicator :resolver "resolver-l1")
        appellant (principal "appellant")
        successor (principal "resolver-l1")
        assessments [(admitted-assessment activity successor (principal "resolver-l0") [])
                     (admitted-assessment activity successor appellant [])]]
    (testing "an admitted assessment for every pair establishes independence"
      (let [result (sut/evaluate-successor-independence
                    (request l0 l1 {:related-principals [appellant] :assessments assessments}))]
        (is (:valid? result))
        (is (= :independent (:status result)))
        (is (= 2 (count (:pairs result))))))
    (testing "absence of evidence is not independence"
      (let [result (sut/evaluate-successor-independence (request l0 l1 {}))]
        (is (not (:valid? result)))
        (is (= :independence-unresolved (:status result)))
        (is (= :independence-unknown (-> result :pairs first :status)))))
    (testing "one missing pair assessment leaves the whole set unresolved"
      (let [result (sut/evaluate-successor-independence
                    (request l0 l1 {:related-principals [appellant]
                                    :assessments (take 1 assessments)}))]
        (is (not (:valid? result)))
        (is (= :independence-unresolved (:status result)))))
    (testing "an incomplete relationship set cannot establish independence"
      (is (not (:valid? (sut/evaluate-successor-independence
                         (request l0 l1 {:assessments (take 1 assessments)
                                         :relationships-complete? false}))))))))

(deftest same-principal-under-a-different-adjudicator-root-is-self-review
  (let [l0 (adjudicator :resolver "resolver-l0")
        l1-same-person (adjudicator :panel "resolver-l0")
        result (sut/evaluate-successor-independence (request l0 l1-same-person {}))]
    (is (not= (:adjudicator/root l0) (:adjudicator/root l1-same-person)))
    (is (= :not-independent (:status result)))
    (is (= :self-review (-> result :pairs first :reason)))
    (is (not (:valid? result)))))

(deftest verified-conflict-or-appellant-identity-defeats-independence
  (let [activity (root :subject)
        l0 (adjudicator :resolver "resolver-l0")
        l1 (adjudicator :resolver "resolver-l1")
        successor (principal "resolver-l1")
        appellant (principal "appellant")
        conflict (interactions/build-relationship
                  {:type :common-control :subjects [successor appellant]
                   :activity-root activity :provenance :adjudicated
                   :evidence-roots [(root :evidence)] :status :verified
                   :determination-root (root :determination)})
        base-assessments [(admitted-assessment activity successor (principal "resolver-l0") [])]]
    (testing "a verified relationship with the appellant is disqualifying"
      (let [result (sut/evaluate-successor-independence
                    (request l0 l1 {:related-principals [appellant]
                                    :relationships [conflict]
                                    :assessments base-assessments}))]
        (is (= :not-independent (:status result)))
        (is (= :verified-conflict
               (->> result :pairs (filter #(= "appellant" (:counterparty %))) first :reason)))))
    (testing "the successor being the appellant is self-review"
      (let [result (sut/evaluate-successor-independence
                    (request l0 l1 {:related-principals [successor]
                                    :assessments base-assessments}))]
        (is (= :not-independent (:status result)))))))

(deftest identity-artifacts-must-match-the-transition
  (let [l0 (adjudicator :resolver "resolver-l0")
        l1 (adjudicator :resolver "resolver-l1")
        other (adjudicator :resolver "resolver-other")
        result (sut/evaluate-successor-independence
                (assoc (request l0 l1 {}) :successor other))]
    (is (not (:valid? result)))
    (is (some #{:successor-identity-mismatch} (:errors result)))
    (is (empty? (:pairs result)))
    (is (some #{:invalid-successor-identity}
              (:errors (sut/evaluate-successor-independence
                        (assoc (request l0 l1 {}) :successor (assoc l1 :adjudicator/principal "forged"))))))))
