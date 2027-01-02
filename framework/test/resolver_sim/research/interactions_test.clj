(ns resolver-sim.research.interactions-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.assurance.subject-decisions :as subject-decisions]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.research.interactions :as interactions])
  (:import [java.security KeyPairGenerator]
           [java.util Base64]))

(defn keypair [] (.generateKeyPair (KeyPairGenerator/getInstance "Ed25519")))
(defn public-pem [pair]
  (str "-----BEGIN PUBLIC KEY-----\n"
       (.encodeToString (Base64/getEncoder) (.getEncoded (.getPublic pair)))
       "\n-----END PUBLIC KEY-----\n"))

(defn root [n]
  (ref/sha256-ref (apply str (repeat 64 (str n)))))

(defn principal [id]
  {:principal/kind :opaque-id :principal/ref id})

(deftest independence-is-contextual-and-self-review-fails-closed
  (let [activity (root "a")
        a (principal "researcher-a")
        b (principal "researcher-b")
        policy (root "b")]
    (testing "incomplete relationship evidence is unresolved"
      (is (= :unresolved
             (:independence/result
              (interactions/independence-result
               {:activity-root activity :researcher a :reviewer b :relationships []})))))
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

(deftest canonical-independence-qualification-matrix
  (let [activity (root "a") policy (root "b") a (principal "a") b (principal "b")
        record (fn [type status & kvs]
                 (interactions/build-relationship
                  (merge {:type type :status status :subjects [a b]
                          :activity-root activity :provenance :test
                          :evidence-roots [(root "c")]
                          :determination-root (when (= :verified status) (root "d"))}
                         (apply hash-map kvs))))
        request {:activity-root activity :researcher a :reviewer b :policy-root policy}
        evaluate (fn [records complete? & [extra]]
                   (interactions/independence-evaluation
                    (merge request {:relationships records
                                    :relationships-complete? complete?} extra)))
        conflict (record :common-control :verified)
        declared (record :common-control :declared)
        unverified-correction (record :common-control :declared
                                      :supersedes-root (:relationship/root conflict))
        uncertain-correction (record :common-control :unresolved
                                     :supersedes-root (:relationship/root conflict))
        correction (record :common-control :verified
                           :determination-root (root "e")
                           :supersedes-root (:relationship/root conflict))]
    ;; IND-01, IND-02
    (is (= :independent (:independence/result (evaluate [] true))))
    (is (= :unresolved (:independence/result (evaluate [] false))))
    ;; IND-03, IND-04: a decisive conflict survives an incomplete universe.
    (is (= :not-independent (:independence/result (evaluate [conflict] true))))
    (is (= :not-independent (:independence/result (evaluate [conflict] false))))
    ;; IND-05: an unresolved explicit correction can invalidate the conflict.
    (is (= :unresolved
           (:independence/result (evaluate [conflict uncertain-correction] false))))
    ;; A correction that is future-effective or names a different relationship
    ;; type cannot make the current verified conflict uncertain.
    (let [future-uncertain (record :common-control :unresolved
                                   :supersedes-root (:relationship/root conflict)
                                   :valid-from 20)
          unrelated-uncertain (record :funding :unresolved
                                      :supersedes-root (:relationship/root conflict))]
      (is (= :not-independent
             (:independence/result
              (evaluate [conflict future-uncertain] false {:as-of 10}))))
      (is (= :not-independent
             (:independence/result
              (evaluate [conflict unrelated-uncertain] false)))))
    ;; IND-06, IND-07: unverified and unauthorised corrections retain conflict.
    (is (= :not-independent
           (:independence/result (evaluate [conflict unverified-correction] true))))
    (is (= :not-independent
           (:independence/result
            (evaluate [conflict correction] true
                      {:admitted-determination-roots
                       #{(:relationship/determination-root conflict)}}))))
    ;; IND-10: a cyclic supersession chain cannot establish independence.
    (let [cycle-left-root (root "8")
          cycle-right-root (root "9")
          cycle-left (assoc (record :common-control :verified
                                    :determination-root (root "1")
                                    :supersedes-root cycle-right-root)
                            :relationship/root cycle-left-root)
          cycle-right (assoc (record :common-control :verified
                                     :determination-root (root "2")
                                     :supersedes-root cycle-left-root)
                             :relationship/root cycle-right-root)]
      (is (= :not-independent
             (:independence/result
              (with-redefs [interactions/relationship-root :relationship/root]
                (evaluate [cycle-left cycle-right] true
                          {:admitted-determination-roots #{(root "1") (root "2")}}))))))
    ;; IND-08, IND-09: valid correction applies only in its effective interval.
    (is (= :independent
           (:independence/result
            (evaluate [conflict correction] true
                      {:admitted-determination-roots
                       #{(:relationship/determination-root correction)}}))))
    (let [future (record :common-control :verified :determination-root (root "f")
                         :supersedes-root (:relationship/root conflict)
                         :valid-from 20)]
      (is (= :not-independent
             (:independence/result
              (evaluate [conflict future] true
                        {:as-of 10 :admitted-determination-roots #{(root "d") (root "f")}})))))
    ;; IND-11..13: malformed or mismatched assessment bindings fail reliance.
    (let [assessment (interactions/build-independence-assessment
                      {:activity-root activity :researcher a :reviewer b
                       :relationships [] :as-of 10
                       :completeness {:completeness/basis "pair history"
                                      :completeness/as-of 10
                                      :completeness/principal-refs ["a" "b"]}
                       :policy-root policy :authority-root (root "e")
                       :admission-status :admitted :result :independent})]
      (is (= :unresolved
             (:independence/result
              (evaluate [] true {:as-of 10 :eligibility-assessment
                                 (assoc assessment :assessment/root (root "f"))}))))
      (is (= :unresolved
             (:independence/result
              (evaluate [declared] true {:as-of 10 :eligibility-assessment assessment}))))
      (is (= :unresolved
             (:independence/result
              (evaluate [] true {:as-of 10 :policy-root (root "f")
                                 :eligibility-assessment assessment}))))
      ;; IND-14: historical replay with unchanged inputs reproduces the verdict.
      (let [request (merge request {:relationships [] :relationships-complete? true
                                    :as-of 10 :eligibility-assessment assessment})]
        (is (= :independent
               (:independence/result (interactions/independence-evaluation request))))
        (is (= (interactions/independence-evaluation request)
               (interactions/independence-evaluation request)))
        (is (= :unresolved
               (:independence/result
                (interactions/independence-evaluation (assoc request :as-of 11))))))
    ;; IND-15: an evidence root alone does not establish completeness.
      (is (= :unresolved (:independence/result (evaluate [declared] false)))))))

(deftest explicit-determination-admission-gates-verified-conflicts
  (let [activity (root "a")
        researcher (principal "a")
        reviewer (principal "b")
        conflict (interactions/build-relationship
                  {:type :common-control
                   :status :verified
                   :subjects [researcher reviewer]
                   :activity-root activity
                   :provenance :test
                   :evidence-roots [(root "c")]
                   :determination-root (root "d")})
        result (interactions/independence-evaluation
                {:activity-root activity
                 :researcher researcher
                 :reviewer reviewer
                 :relationships [conflict]
                 :relationships-complete? true
                 :admitted-determination-roots #{(root "e")}})]
    (is (= :unresolved (:independence/result result)))
    (is (some #{:conflict-determination-not-admitted} (:reasons result)))
    (is (= [(:relationship/root conflict)] (:evidence result)))))

(deftest unresolved-correction-without-evidence-does-not-suppress-conflict
  (let [activity (root "a")
        researcher (principal "a")
        reviewer (principal "b")
        conflict (interactions/build-relationship
                  {:type :common-control
                   :status :verified
                   :subjects [researcher reviewer]
                   :activity-root activity
                   :provenance :test
                   :evidence-roots [(root "c")]
                   :determination-root (root "d")})
        correction (interactions/build-relationship
                    {:type :common-control
                     :status :unresolved
                     :subjects [researcher reviewer]
                     :activity-root activity
                     :provenance :test
                     :evidence-roots []
                     :supersedes-root (:relationship/root conflict)})
        result (interactions/independence-evaluation
                {:activity-root activity
                 :researcher researcher
                 :reviewer reviewer
                 :relationships [conflict correction]
                 :relationships-complete? false})]
    (is (= :not-independent (:independence/result result)))
    (is (not (some #{:possible-conflict-correction} (:reasons result))))))

(deftest independence-compatibility-adapter-differential
  (let [activity (root "a")
        policy (root "b")
        a (principal "a")
        b (principal "b")
        conflict (interactions/build-relationship
                  {:type :common-control
                   :status :verified
                   :subjects [a b]
                   :activity-root activity
                   :provenance :test
                   :evidence-roots [(root "c")]
                   :determination-root (root "d")})
        invalid-assessment {:assessment/schema interactions/assessment-schema
                            :assessment/activity-root activity
                            :assessment/principal-refs ["a" "b"]
                            :assessment/policy-root policy
                            :assessment/as-of nil
                            :assessment/relationships-complete? true
                            :assessment/relationship-roots []
                            :assessment/admission-status :admitted
                            :assessment/result :independent
                            :assessment/root (root "f")}
        cases [{:label "complete evidence without a disqualifying conflict"
                :request {:activity-root activity :researcher a :reviewer b
                          :policy-root policy :relationships []
                          :relationships-complete? true}
                :verdict :independent :legacy-status :independent :complete? true}
               {:label "incomplete evidence without a known conflict"
                :request {:activity-root activity :researcher a :reviewer b
                          :policy-root policy :relationships []
                          :relationships-complete? false}
                :verdict :unresolved :legacy-status :independence-unknown
                :complete? false}
               {:label "verified conflict despite incomplete evidence"
                :request {:activity-root activity :researcher a :reviewer b
                          :policy-root policy :relationships [conflict]
                          :relationships-complete? false}
                :verdict :not-independent :legacy-status :not-independent
                :complete? false}
               {:label "invalid assessment binding"
                :request {:activity-root activity :researcher a :reviewer b
                          :policy-root policy :relationships []
                          :eligibility-assessment invalid-assessment}
                :verdict :unresolved :legacy-status :independence-unresolved
                :complete? false}]]
    (doseq [{:keys [label request verdict legacy-status complete?]} cases]
      (testing label
        (let [canonical (interactions/independence-evaluation request)
              compatibility (interactions/independence-result request)]
          (is (= verdict (:independence/result canonical)))
          (is (= verdict (:independence/result compatibility)))
          (is (= complete? (:relationships/complete? compatibility)))
          (is (= legacy-status (:status compatibility)))
          (is (= (:relationship-roots canonical)
                 (:relationship-roots compatibility))))))))

(deftest superseded-and-expired-relationships-do-not-remain-active-conflicts
  (let [activity (root "a")
        a (principal "researcher-a")
        b (principal "researcher-b")
        assessment {:assessment/activity-root activity
                    :assessment/principal-refs ["researcher-a" "researcher-b"]
                    :assessment/root (root "e")
                    :assessment/admission-status :admitted
                    :assessment/result :independent}
        old (interactions/build-relationship
             {:type :common-control :subjects [a b] :activity-root activity
              :provenance :adjudicated :evidence-roots [(root "c")]
              :status :verified :determination-root (root "d")})
        correction (interactions/build-relationship
                    {:type :common-control :subjects [a b] :activity-root activity
                     :provenance :adjudicated :evidence-roots [(root "f")]
                     :status :declared :supersedes-root (:relationship/root old)})
        forged-correction (assoc correction :relationship/root (root "9"))
        request {:activity-root activity :researcher a :reviewer b
                 :eligibility-assessment assessment}]
    (testing "an unverified correction cannot supersede the old verified conflict"
      (let [relationships [old correction]
            result (interactions/independence-result
                    (assoc request :relationships relationships))
            basis (interactions/eligibility-basis
                   (assoc request :relationships relationships :policy-root (root "b")))]
        (is (= :not-independent (:status result)))
        (is (= (vec (sort [(:relationship/root old)
                           (:relationship/root correction)]))
               (:eligibility/relationship-roots basis)))))
    (testing "an invalid supersession root cannot erase the verified conflict"
      (is (= :not-independent
             (:status (interactions/independence-result
                       (assoc request :relationships [old forged-correction]))))))
    (testing "an expired verified conflict is not current at the requested time"
      (let [expired (interactions/build-relationship
                     {:type :financial-interest :subjects [a b]
                      :activity-root activity :provenance :adjudicated
                      :evidence-roots [(root "1")] :status :verified
                      :determination-root (root "2")
                      :valid-from 1 :valid-until 10})]
        (is (= :independent
               (:status (interactions/independence-result
                         (assoc (dissoc request :eligibility-assessment)
                                :relationships [expired] :relationships-complete? true
                                :as-of 10)))))))))

(deftest independence-policy-object-must-match-its-committed-root
  (let [activity (root "a")
        researcher (principal "researcher-a")
        reviewer (principal "researcher-b")
        policy {:policy/disqualifying-relationship-types #{:funding}}
        policy-root (interactions/independence-policy-root policy)
        request {:activity-root activity
                 :researcher researcher
                 :reviewer reviewer
                 :relationships []
                 :relationships-complete? true
                 :policy policy
                 :policy-root policy-root}
        tampered (assoc policy :policy/disqualifying-relationship-types
                        #{:common-control})
        result (interactions/independence-evaluation
                (assoc request :policy tampered))]
    (is (= :independent
           (:independence/result (interactions/independence-evaluation request))))
    (is (= :unresolved (:independence/result result)))
    (is (some #{:policy-binding-invalid} (:reasons result)))))

(deftest responsibility-needs-an-exact-explicit-subject-acceptance
  (let [activity (root "a")
        policy (root "b")
        actor (principal "researcher-a")
        responsibility (interactions/build-responsibility
                        {:activity-root activity :policy-root policy
                         :principal actor :role :reviewer :scope "round/one"
                         :obligations [:disclose-conflicts :respond-to-challenges]
                         :valid-from 10 :valid-until 20})
        subject (interactions/responsibility-subject responsibility)
        accepted {:subject/root (:artifact/root subject)
                  :decision :accept :policy/root policy
                  :authority/id "researcher-a"
                  :verification/root (root "c")}
        state {:decisions {(:artifact/root subject) accepted}}]
    (is (interactions/accepted-responsibility? state responsibility))
    (is (not (interactions/accepted-responsibility?
              state (assoc responsibility :responsibility/scope "round/two"))))
    (is (not (interactions/accepted-responsibility?
              {:decisions {(:artifact/root subject)
                           (assoc accepted :decision :ratify)}}
              responsibility)))))

(deftest signed-responsibility-acceptance-is-reconstructed-from-history
  (let [reviewer (keypair)
        ratifier (keypair)
        activity (root "a")
        evidence-root (root "c")
        p (subject-decisions/policy
           {:domain :prf/research :purpose :prf/accountability
            :scope "accountability/eas-02"
            :subject-schema "researcher-responsibility.v1"
            :validation-root (root "d")
            :reviewer {:id "researcher-a" :public-key (public-pem reviewer)}
            :ratifier {:id "independent-ratifier" :public-key (public-pem ratifier)}})
        responsibility (interactions/build-responsibility
                        {:activity-root activity :policy-root (:artifact/root p)
                         :principal (principal "researcher-a") :role :reviewer
                         :scope "accountability/eas-02"
                         :obligations [:disclose-conflicts :respond-to-challenges]
                         :valid-from 10 :valid-until 20})
        subject (interactions/responsibility-subject responsibility)
        ;; The domain verifier rechecks the canonical responsibility and the
        ;; scope/validity fields from the resolved subject.
        verifier (with-meta (fn [resolved]
                              (let [body (:responsibility/body resolved)
                                    valid? (and (= (:responsibility/root responsibility)
                                                   (:responsibility/root resolved))
                                                (= (:responsibility/activity-root responsibility)
                                                   (:responsibility/activity-root body))
                                                (= "accountability/eas-02"
                                                   (:responsibility/scope body)))]
                                {:verified? valid? :eligible? valid?
                                 :scope "accountability/eas-02"
                                 :evidence/root evidence-root}))
                   {:validation/root (:validation-root p)})
        subjects {(:artifact/root subject) subject}
        request (subject-decisions/decision p (subject-decisions/initial-state p)
                                            verifier subject :accept)
        history [(subject-decisions/sign-decision request (.getPrivate reviewer))]
        state (subject-decisions/reconstruct p verifier subjects history)]
    (is (interactions/accepted-responsibility? state responsibility))
    (is (not (interactions/accepted-responsibility? state
                                                    (assoc responsibility
                                                           :responsibility/scope "other"))))
    (is (not (interactions/accepted-responsibility?
              (subject-decisions/reconstruct p verifier subjects []) responsibility)))))

(deftest accountability-outcomes-remain-evidence-bound-and-have-no-implicit-consequences
  (let [activity (root "a") policy (root "b")
        actor (principal "researcher-a")
        responsibility (interactions/build-responsibility
                        {:activity-root activity :policy-root policy :principal actor
                         :role :researcher :scope "finding/one"
                         :obligations [:reproduce :disclose-conflicts]})
        subject (interactions/responsibility-subject responsibility)
        accepted {:subject/root (:artifact/root subject)
                  :decision :accept :policy/root policy :authority/id "researcher-a"
                  :verification/root (root "c")}
        state {:decisions {(:artifact/root subject) accepted}}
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
