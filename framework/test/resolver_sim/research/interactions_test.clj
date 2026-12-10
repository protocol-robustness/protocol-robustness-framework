(ns resolver-sim.research.interactions-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.research.interactions :as interactions]))

(defn root [n]
  (ref/sha256-ref (apply str (repeat 64 (str n)))))

(defn principal [id]
  {:principal/kind :opaque-id :principal/ref id})

(deftest independence-is-contextual-and-self-review-fails-closed
  (let [activity (root "a")
        a (principal "researcher-a")
        b (principal "researcher-b")
        policy (root "b")]
    (testing "missing relationship evidence is not independence"
      (is (= {:status :independence-unknown
              :reason :no-applicable-relationship-record
              :relationship-roots []}
             (interactions/independence-result
              {:activity-root activity :researcher a :reviewer b :relationships []}))))
    (testing "the same principal cannot review their own work, even with an admitted assessment"
      (is (= :self-review
             (:reason (interactions/independence-result
                       {:activity-root activity :researcher a :reviewer a
                        :relationships []
                        :eligibility-assessment
                        {:assessment/activity-root activity
                         :assessment/principal-refs ["researcher-a" "researcher-a"]
                         :assessment/root (root "c")
                         :assessment/admission-status :admitted
                         :assessment/result :independent}})))))
    (testing "eligibility basis is rooted and policy scoped"
      (let [request {:activity-root activity :researcher a :reviewer b
                     :relationships [] :policy-root policy}
            basis (interactions/eligibility-basis request)]
        (is (ref/valid-sha256-ref? (:eligibility/root basis)))
        (is (= :independence-unknown (:eligibility/result basis)))
        (is (not= (:eligibility/root basis)
                  (:eligibility/root
                   (interactions/eligibility-basis (assoc request :policy-root (root "d"))))))))))

(deftest relationships-reject-self-links-and-canonicalize-symmetric-authorship
  (let [activity (root "a")
        a (principal "researcher-a")
        b (principal "researcher-b")
        base {:type :authorship :activity-root activity :provenance :declared
              :evidence-roots [] :status :declared}]
    (is (= (interactions/build-relationship (assoc base :subjects [a b]))
           (interactions/build-relationship (assoc base :subjects [b a]))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (interactions/build-relationship (assoc base :subjects [a a]))))))

(deftest responsibility-needs-an-exact-explicit-subject-acceptance
  (let [activity (root "a")
        policy (root "b")
        actor (principal "researcher-a")
        responsibility (interactions/build-responsibility
                        {:activity-root activity :policy-root policy
                         :principal actor :role :reviewer :scope "round/one"
                         :obligations [:disclose-conflicts :respond-to-challenges]
                         :valid-from 10 :valid-until 20})
        accepted {:subject/root (:responsibility/root responsibility)
                  :decision :accept :policy/root policy
                  :authority/id "researcher-a"
                  :verification/root (root "c")}
        state {:decisions {(:responsibility/root responsibility) accepted}}]
    (is (interactions/accepted-responsibility? state responsibility))
    (is (not (interactions/accepted-responsibility?
              state (assoc responsibility :responsibility/scope "round/two"))))
    (is (not (interactions/accepted-responsibility?
              {:decisions {(:responsibility/root responsibility)
                           (assoc accepted :decision :ratify)}}
              responsibility)))))

(deftest accountability-outcomes-remain-evidence-bound-and-have-no-implicit-consequences
  (let [activity (root "a") policy (root "b")
        actor (principal "researcher-a")
        responsibility (interactions/build-responsibility
                        {:activity-root activity :policy-root policy :principal actor
                         :role :researcher :scope "finding/one"
                         :obligations [:reproduce :disclose-conflicts]})
        accepted {:subject/root (:responsibility/root responsibility)
                  :decision :accept :policy/root policy :authority/id "researcher-a"
                  :verification/root (root "c")}
        state {:decisions {(:responsibility/root responsibility) accepted}}
        fulfilled [{:evidence/obligation :reproduce :evidence/status :admitted
                    :evidence/conclusion :fulfilled :evidence/root (root "d")}
                   {:evidence/obligation :disclose-conflicts :evidence/status :admitted
                    :evidence/conclusion :fulfilled :evidence/root (root "e")}]
        breached (assoc-in fulfilled [1 :evidence/conclusion] :breached)
        unknown (assoc-in fulfilled [1 :evidence/status] :unreadable)
        results (mapv #(interactions/accountability-outcome responsibility state %)
                      [fulfilled breached unknown])]
    (is (= [:fulfilled :breached :unresolved] (mapv :outcome results)))
    (is (every? #(= :not-applied (get-in % [:consequence :status])) results))
    (is (every? #(true? (get-in % [:consequence :requires-separate-authorization?])) results))
    (is (= :unresolved
           (:outcome (interactions/accountability-outcome
                      responsibility {:decisions {}} fulfilled))))))
