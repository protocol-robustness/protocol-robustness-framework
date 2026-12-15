(ns resolver-sim.research.interactions-test
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [resolver-sim.assurance.subject-decisions :as subject-decisions]
            [resolver-sim.assurance.subject-decisions-test :as subject-decision-fixtures]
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
    (testing "missing relationship evidence is not independence"
      (is (= {:status :independence-unknown
              :reason :no-applicable-relationship-record
              :relationship-roots []}
             (interactions/independence-result
              {:activity-root activity :researcher a :reviewer b :relationships []
               :relationships-complete? true}))))
    (testing "the same principal cannot review their own work, even with an admitted assessment"
      (is (= :self-review
             (:reason (interactions/independence-result
                       {:activity-root activity :researcher a :reviewer a
                        :relationships [] :relationships-complete? true
                        :eligibility-assessment
                        {:assessment/activity-root activity
                         :assessment/principal-refs ["researcher-a" "researcher-a"]
                         :assessment/root (root "c")
                         :assessment/admission-status :admitted
                         :assessment/result :independent}})))))
    (testing "eligibility basis is rooted and policy scoped"
      (let [request {:activity-root activity :researcher a :reviewer b
                     :relationships [] :relationships-complete? true
                     :policy-root policy}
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

(defn- admitted-assessment
  "A canonical admitted assessment over exactly `relationships`, bound to the
   activity, pair, policy, authority and an explicit completeness basis."
  [activity a b relationships as-of]
  (interactions/build-independence-assessment
   {:activity-root activity :researcher a :reviewer b
    :relationships relationships :as-of as-of
    :completeness {:completeness/basis "test scoped relationship universe"
                   :completeness/as-of as-of
                   :completeness/principal-refs ["researcher-a" "researcher-b"]}
    :responsibility-root nil :policy-root (root "b") :authority-root (root "f")
    :admission-status :admitted :result :independent}))

(deftest superseded-and-expired-relationships-do-not-remain-active-conflicts
  (let [activity (root "a")
        a (principal "researcher-a")
        b (principal "researcher-b")
        old (interactions/build-relationship
             {:type :common-control :subjects [a b] :activity-root activity
              :provenance :adjudicated :evidence-roots [(root "c")]
              :status :verified :determination-root (root "d")})
        ;; A declared correction names the verified conflict but is not a
        ;; determination; it must not remove the conflict.
        declared-correction (interactions/build-relationship
                             {:type :common-control :subjects [a b] :activity-root activity
                              :provenance :adjudicated :evidence-roots [(root "f")]
                              :status :declared :supersedes-root (:relationship/root old)})
        ;; A determination-backed correction of the same type, applicable now,
        ;; is valid supersession.
        verified-correction (interactions/build-relationship
                             {:type :common-control :subjects [a b] :activity-root activity
                              :provenance :adjudicated :evidence-roots [(root "7")]
                              :status :verified :determination-root (root "8")
                              :supersedes-root (:relationship/root old)})
        forged-correction (assoc verified-correction :relationship/root (root "9"))
        request (fn [relationships]
                  {:activity-root activity :researcher a :reviewer b
                   :relationships-complete? true :relationships relationships
                   :eligibility-assessment (admitted-assessment activity a b relationships nil)})]
    (testing "a declared correction cannot supersede a verified conflict"
      (let [relationships [old declared-correction]]
        (is (= :not-independent
               (:status (interactions/independence-result (request relationships)))))
        (is (= :verified-conflict
               (:reason (interactions/independence-result (request relationships)))))))
    (testing "a determination-backed same-type correction supersedes the verified conflict"
      (let [relationships [old verified-correction]
            result (interactions/independence-result (request relationships))
            basis (interactions/eligibility-basis
                   (assoc (request relationships) :policy-root (root "b")))]
        (is (= :independent (:status result)))
        (is (= (vec (sort [(:relationship/root old)
                           (:relationship/root verified-correction)]))
               (:eligibility/relationship-roots basis)))))
    (testing "an invalid supersession root cannot erase the verified conflict"
      (is (= :not-independent
             (:status (interactions/independence-result
                       (request [old forged-correction]))))))
    (testing "an expired verified conflict is not current at the requested time"
      (let [expired (interactions/build-relationship
                     {:type :financial-interest :subjects [a b]
                      :activity-root activity :provenance :adjudicated
                      :evidence-roots [(root "1")] :status :verified
                      :determination-root (root "2")
                      :valid-from 1 :valid-until 10})]
        (is (= :independent
               (:status (interactions/independence-result
                         (assoc (request [expired])
                                :as-of 10
                                :eligibility-assessment
                                (admitted-assessment activity a b [expired] 10))))))))))

(deftest supersession-of-the-wrong-type-or-outside-its-window-retains-the-conflict
  (let [activity (root "a")
        a (principal "researcher-a")
        b (principal "researcher-b")
        old (interactions/build-relationship
             {:type :common-control :subjects [a b] :activity-root activity
              :provenance :adjudicated :evidence-roots [(root "c")]
              :status :verified :determination-root (root "d")})
        wrong-type (interactions/build-relationship
                    {:type :financial-interest :subjects [a b] :activity-root activity
                     :provenance :adjudicated :evidence-roots [(root "7")]
                     :status :verified :determination-root (root "8")
                     :supersedes-root (:relationship/root old)})
        expired-correction (interactions/build-relationship
                            {:type :common-control :subjects [a b] :activity-root activity
                             :provenance :adjudicated :evidence-roots [(root "7")]
                             :status :verified :determination-root (root "8")
                             :valid-from 1 :valid-until 5
                             :supersedes-root (:relationship/root old)})
        relationships [old wrong-type]]
    (is (= :not-independent
           (:status (interactions/independence-result
                     {:activity-root activity :researcher a :reviewer b
                      :relationships-complete? true :relationships relationships
                      :eligibility-assessment
                      (admitted-assessment activity a b relationships nil)}))))
    (is (= :not-independent
           (:status (interactions/independence-result
                     {:activity-root activity :researcher a :reviewer b
                      :relationships-complete? true :as-of 10
                      :relationships [old expired-correction]
                      :eligibility-assessment
                      (admitted-assessment activity a b [old expired-correction] 10)}))))))

(deftest tampered-or-stale-independence-assessments-do-not-establish-independence
  (let [activity (root "a")
        a (principal "researcher-a")
        b (principal "researcher-b")
        declared (interactions/build-relationship
                  {:type :collaboration :subjects [a b] :activity-root activity
                   :provenance :observed :evidence-roots [(root "c")]
                   :status :declared})
        assessment (admitted-assessment activity a b [declared] nil)
        base {:activity-root activity :researcher a :reviewer b
              :relationships-complete? true :relationships [declared]}]
    (testing "a freshly built assessment over the same set establishes independence"
      (is (= :independent
             (:status (interactions/independence-result
                       (assoc base :eligibility-assessment assessment))))))
    (testing "an edited assessment result no longer recomputes"
      (is (not= :independent
                (:status (interactions/independence-result
                          (assoc base :relationships-complete? true
                                 :eligibility-assessment
                                 (assoc assessment :assessment/result :independent
                                        :assessment/as-of 999)))))))
    (testing "an assessment over a different relationship set does not apply"
      (let [extra (interactions/build-relationship
                   {:type :funding :subjects [a b] :activity-root activity
                    :provenance :observed :evidence-roots [(root "e")]
                    :status :declared})]
        (is (= :independence-unknown
               (:status (interactions/independence-result
                         (assoc base :relationships [declared extra]
                                :eligibility-assessment assessment)))))))
    (testing "an incomplete assessment basis cannot be constructed"
      (is (thrown? clojure.lang.ExceptionInfo
                   (interactions/build-independence-assessment
                    {:activity-root activity :researcher a :reviewer b
                     :relationships [declared] :as-of nil
                     :completeness {:completeness/basis "" :completeness/as-of nil
                                    :completeness/principal-refs ["researcher-a"]}
                     :responsibility-root nil :policy-root (root "b")
                     :authority-root (root "f")
                     :admission-status :admitted :result :independent}))))))

(deftest incomplete-relationship-set-does-not-assert-independence
  (let [activity (root "a") a (principal "researcher-a") b (principal "researcher-b")
        verified (interactions/build-relationship
                  {:type :common-control :subjects [a b] :activity-root activity
                   :provenance :adjudicated :evidence-roots [(root "c")]
                   :status :verified :determination-root (root "d")})
        result (interactions/independence-result
                {:activity-root activity :researcher a :reviewer b
                 :relationships [verified]})
        basis (interactions/eligibility-basis
               {:activity-root activity :researcher a :reviewer b :relationships []
                :relationships-complete? false :policy-root (root "b")})
        classification (interactions/classify-independence
                        {:status :independence-unknown
                         :reason :no-applicable-relationship-record}
                        {:policy/root (root "e") :unknown-policy :allow-unknown})]
    (is (= :independence-unresolved (:status result)))
    (is (= :relationship-set-incomplete (:reason result)))
    (is (= :independence-unresolved (:eligibility/result basis)))
    (is (= :provisionally-eligible (:status classification)))
    (is (= (root "e") (:policy/root classification)))
    (is (= :allow-unknown (:policy/unknown-policy classification)))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo
                          #"rooted policy citation"
                          (interactions/classify-independence
                           {:status :independence-unknown}
                           {:unknown-policy :allow-unknown})))))

(deftest independence-relationship-fixture-exercises-admitted-status-semantics
  (let [fixture (edn/read-string
                 (slurp (io/resource
                         "examples/researcher-incentive/eas-02/independence-relationships.edn")))
        activity (:activity fixture)
        researcher (:researcher fixture)
        reviewer (:reviewer fixture)
        principal-by-ref {(:principal/ref researcher) researcher
                          (:principal/ref reviewer) reviewer}
        build (fn [{:keys [type status provenance subjects evidence determination
                           supersedes valid-until]}]
                (interactions/build-relationship
                 {:type type :status status :provenance provenance
                  :activity-root activity
                  :subjects (mapv principal-by-ref subjects)
                  :evidence-roots (cond-> [] evidence (conj evidence))
                  :determination-root determination
                  :supersedes-root supersedes
                  :valid-until valid-until}))
        records (into {} (map (juxt :id (comp build identity)) (:records fixture)))
        independence (fn [relationships & [as-of]]
                       (interactions/independence-result
                        {:activity-root activity :researcher researcher :reviewer reviewer
                         :relationships relationships :relationships-complete? true
                         :as-of as-of}))]
    (is (= :synthetic (:fixture/class fixture)))
    (testing "a declaration is not promoted to an established conflict"
      (is (= :independence-unknown
             (:status (independence [(records :declared-authorship)])))))
    (testing "a verified, evidence-backed authorship record excludes the reviewer"
      (is (= :not-independent
             (:status (independence [(records :verified-authorship)])))))
    (testing "disputed and unresolved conflicts remain unresolved"
      (is (= :independence-unresolved
             (:status (independence [(records :disputed-review-conflict)]))))
      (is (= :independence-unresolved
             (:status (independence [(records :unresolved-financial-interest)])))))
    (testing "superseded records do not establish the current result"
      (is (= :independence-unknown
             (:status (independence [(records :superseded-authorship)])))))
    (testing "validity windows are evaluated at the requested activity time"
      (is (= :independence-unresolved
             (:status (independence [(records :expired-financial-interest)] 49))))
      (is (= :independence-unknown
             (:status (independence [(records :expired-financial-interest)] 50))))
      (is (= :independence-unknown
             (:status (independence [(records :expired-authorship)] 49)))))))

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
        signature-operations subject-decision-fixtures/signature-operations
        p (subject-decisions/policy signature-operations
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
        request (subject-decisions/decision p
                                            (subject-decisions/initial-state signature-operations p)
                                            verifier subject :accept)
        history [(subject-decisions/sign-decision signature-operations request
                                                  (.getPrivate reviewer))]
        state (subject-decisions/reconstruct signature-operations p verifier subjects history)]
    (is (interactions/accepted-responsibility? state responsibility))
    (is (not (interactions/accepted-responsibility? state
                                                    (assoc responsibility
                                                           :responsibility/scope "other"))))
    (is (not (interactions/accepted-responsibility?
              (subject-decisions/reconstruct signature-operations p verifier subjects [])
              responsibility)))))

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

(deftest unadmitted-or-unauthorised-assessments-do-not-establish-independence
  (let [activity (root "a")
        a (principal "researcher-a")
        b (principal "researcher-b")
        declared (interactions/build-relationship
                  {:type :collaboration :subjects [a b] :activity-root activity
                   :provenance :observed :evidence-roots [(root "c")]
                   :status :declared})
        completeness {:completeness/basis "test scoped relationship universe"
                      :completeness/as-of nil
                      :completeness/principal-refs ["researcher-a" "researcher-b"]}
        build (fn [overrides]
                (interactions/build-independence-assessment
                 (merge {:activity-root activity :researcher a :reviewer b
                         :relationships [declared] :as-of nil :completeness completeness
                         :responsibility-root nil :policy-root (root "b")
                         :authority-root (root "f")
                         :admission-status :admitted :result :independent}
                        overrides)))
        request (fn [assessment]
                  {:activity-root activity :researcher a :reviewer b
                   :relationships-complete? true :relationships [declared]
                   :eligibility-assessment assessment})]
    (testing "an assessment that was not admitted is not an admitted decision"
      (is (= :independence-unknown
             (:status (interactions/independence-result
                       (request (build {:admission-status :unadmitted})))))))
    (testing "an assessment decided under another policy does not apply to this policy"
      (let [assessment (build {})]
        (is (= :independence-unknown
               (:eligibility/result (interactions/eligibility-basis
                                     {:activity-root activity :researcher a :reviewer b
                                      :relationships [declared] :relationships-complete? true
                                      :eligibility-assessment assessment
                                      :policy-root (root "9")}))))
        (is (= :independent
               (:eligibility/result (interactions/eligibility-basis
                                     {:activity-root activity :researcher a :reviewer b
                                      :relationships [declared] :relationships-complete? true
                                      :eligibility-assessment assessment
                                      :policy-root (root "b")}))))))))
