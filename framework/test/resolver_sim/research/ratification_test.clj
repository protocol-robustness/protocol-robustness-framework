(ns resolver-sim.research.ratification-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.benchmark.researcher-force-authorisation :as decisions]
            [resolver-sim.benchmark.review.three-member-certificate :as certificate]
            [resolver-sim.assurance.subject-decisions :as subject-decisions]
            [resolver-sim.assurance.subject-decisions-test :as subject-decision-fixtures]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as reference]
            [resolver-sim.research.interactions :as interactions]
            [resolver-sim.research.ratification :as ratification]
            [resolver-sim.research.method-verification :as method-verification]
            [resolver-sim.research.remediation-verification :as remediation]
            [resolver-sim.research.resolution-lifecycle :as resolution]))

(def ^:private private-key "framework/test/fixtures/signing-keys/test-researcher-signing-key")
(def ^:private public-key "framework/test/fixtures/signing-keys/test-researcher-signing-key.pub")
(def ^:private evidence-root (str "sha256:" (apply str (take 64 (cycle "ab")))))
(def ^:private round-root (str "sha256:" (apply str (take 64 (cycle "cd")))))
(def ^:private subject-root (str "sha256:" (apply str (take 64 (cycle "ef")))))
(defn- root [value]
  (reference/sha256-ref (canonical/domain-hash "RLC_RATIFICATION_TEST" value)))

(defn- fixture
  ([] (fixture {}))
  ([{:keys [allow-dissent? challenges-block? pending-challenge-hold?]
     :or {allow-dissent? true challenges-block? true}}]
   (let [policy (ratification/build-policy
                 (cond-> {:id :research/policy
                          :authority-root subject-root
                          :eligible-principals #{:principal/a :principal/b :principal/c :principal/d}
                          :threshold 2
                          :allow-dissent? allow-dissent?
                          :challenges-block? challenges-block?}
                   (some? pending-challenge-hold?)
                   (assoc :pending-challenge-hold? pending-challenge-hold?)))
         target (ratification/build-target
                 {:domain :prf/research
                  :subject-root subject-root
                  :evidence-root evidence-root
                  :round-root round-root
                  :policy-root (:policy/root policy)
                  :schema "claim.v1"})]
     {:policy policy :target target})))

(deftest manifest-ratification-target-binds-the-composition-roots
  (let [base (fixture)
        manifest-root (str "sha256:" (apply str (repeat 64 "a")))
        composition-root (str "sha256:" (apply str (repeat 64 "b")))
        target (ratification/build-target
                {:domain :prf/research
                 :subject-root subject-root
                 :evidence-root evidence-root
                 :round-root round-root
                 :policy-root (get-in base [:policy :policy/root])
                 :schema "claim.v1"
                 :manifest-root manifest-root
                 :composition-root composition-root})
        changed (ratification/build-target
                 {:domain :prf/research
                  :subject-root subject-root
                  :evidence-root evidence-root
                  :round-root round-root
                  :policy-root (get-in base [:policy :policy/root])
                  :schema "claim.v1"
                  :manifest-root manifest-root
                  :composition-root (str "sha256:" (apply str (repeat 64 "c")))})]
    (is (:valid? (ratification/validate-target target)))
    (is (= manifest-root (:target/manifest-root target)))
    (is (= composition-root (:target/composition-root target)))
    (is (not= (:target/root target) (:target/root changed)))))

(defn- contribution [target researcher principal outcome kind & [evidence-root*]]
  (let [subject-root (ratification/contribution-subject-root
                      {:target-root (:target/root target)
                       :principal-id principal :kind kind :evidence-root evidence-root*})
        decision (decisions/build-signed-decision-v2
                  researcher (:target/root target) (:target/root target)
                  (:target/round-root target)
                  subject-root outcome private-key
                  :signing-key-id "shared-test-key"
                  :dissent-reason (when (not= outcome :approve) "needs review"))]
    (ratification/build-contribution
     {:target target :principal-id principal :decision decision :kind kind
      :evidence-root evidence-root*})))

(def ^:private key-bindings
  {"researcher-a" {:researcher/id "researcher-a" :principal/id :principal/a
                   :public-key-path public-key}
   "researcher-b" {:researcher/id "researcher-b" :principal/id :principal/b
                   :public-key-path public-key}
   "researcher-c" {:researcher/id "researcher-c" :principal/id :principal/c
                   :public-key-path public-key}
   "researcher-d" {:researcher/id "researcher-d" :principal/id :principal/d
                   :public-key-path public-key}})

(deftest independent-python-ratification-vector-matches-clojure
  (let [principal :principal/a
        researcher "researcher-a"
        authority-root (root "ratification-authority")
        policy (ratification/build-policy
                {:id :research/policy :authority-root authority-root
                 :eligible-principals [principal] :threshold 1
                 :allow-dissent? true :challenges-block? true})
        target (ratification/build-target
                {:domain :prf/research
                 :subject-root (root "ratification-subject")
                 :evidence-root (root "ratification-evidence")
                 :round-root (root "ratification-round")
                 :policy-root (:policy/root policy) :schema "claim.v1"})
        outcome-root (ratification/contribution-subject-root
                      {:target-root (:target/root target) :principal-id principal
                       :kind :approve :evidence-root nil})
        decision (-> (decisions/build-signed-decision-v2
                      researcher (:target/root target) (:target/root target)
                      (:target/round-root target) outcome-root :approve
                      "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.key"
                      :signing-key-id "researcher-a-key")
                     (assoc-in [:signature :signed-at] "2026-01-01T00:00:00Z"))
        contribution (ratification/build-contribution
                      {:target target :principal-id principal :decision decision
                       :kind :approve})
        result (ratification/reconstruct-ratification
                {:target target :policy policy :contributions [contribution]
                 :key-bindings
                 {researcher {:researcher/id researcher :principal/id principal
                              :signing-key/id "researcher-a-key"
                              :public-key-path
                              "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub"}}})]
    (is (= "sha256:fed9926348ac5094734883bba188ab7399917bb66dcf7b0142bfd553720a7523"
           (:ratification/root result)))))

(deftest exact-target-approvals-reconstruct-ratification
  (let [{:keys [target policy]} (fixture)
        contributions [(contribution target "researcher-a" :principal/a :approve :approve)
                       (contribution target "researcher-b" :principal/b :approve :approve)]
        inputs {:target target :policy policy :contributions contributions
                :key-bindings key-bindings}
        result (ratification/reconstruct-ratification inputs)]
    (is (= :ratified (:ratification/status result)))
    (is (false? (:ratification/operational-authority? result)))
    (is (:valid? (ratification/validate-ratification result inputs)))))

(deftest organisation-approval-quotas-are-enforced-and-reconstructable
  (let [principals [:principal/a :principal/b :principal/c :principal/d]
        policy (ratification/build-policy
                {:id :research/multi-organisation
                 :authority-root subject-root
                 :eligible-principals principals
                 :threshold 2 :allow-dissent? true :challenges-block? true
                 :require-independent? false
                 :organisation-quotas {:organisation/north 1
                                       :organisation/south 1}
                 :principal-organisations
                 {:principal/a :organisation/north
                  :principal/b :organisation/north
                  :principal/c :organisation/south
                  :principal/d :organisation/south}})
        target (ratification/build-target
                {:domain :prf/research :subject-root subject-root
                 :evidence-root evidence-root :round-root round-root
                 :policy-root (:policy/root policy) :schema "claim.v1"})
        north-only [(contribution target "researcher-a" :principal/a :approve :approve)
                    (contribution target "researcher-b" :principal/b :approve :approve)]
        missing-org (ratification/reconstruct-ratification
                     {:target target :policy policy :contributions north-only
                      :key-bindings key-bindings})
        complete-but-unratified
        (ratification/reconstruct-ratification
         {:target target :policy policy
          :contributions (into north-only
                               [(contribution target "researcher-c" :principal/c :dissent :dissent)
                                (contribution target "researcher-d" :principal/d :dissent :dissent)])
          :key-bindings key-bindings})
        cross-contributions
        [(contribution target "researcher-a" :principal/a :approve :approve)
         (contribution target "researcher-b" :principal/b :dissent :dissent)
         (contribution target "researcher-c" :principal/c :approve :approve)
         (contribution target "researcher-d" :principal/d :dissent :dissent)]
        cross-organisation
        (ratification/reconstruct-ratification
         {:target target :policy policy
          :contributions cross-contributions
          :key-bindings key-bindings})
        accepted-inputs {:target target :policy policy
                         :contributions cross-contributions
                         :key-bindings key-bindings}]
    (is (= :contested-unresolved (:ratification/status missing-org)))
    (is (= {:required 1 :approved 0}
           (get-in missing-org [:ratification/organisation-approval-counts
                                :organisation/south])))
    (is (= :rejected (:ratification/status complete-but-unratified)))
    (is (= :ratified-with-dissent (:ratification/status cross-organisation)))
    (is (= {:required 1 :approved 1}
           (get-in cross-organisation [:ratification/organisation-approval-counts
                                       :organisation/north])))
    (is (= {:required 1 :approved 1}
           (get-in cross-organisation [:ratification/organisation-approval-counts
                                       :organisation/south])))
    (is (:valid? (ratification/validate-ratification
                  cross-organisation accepted-inputs)))
    (is (thrown? clojure.lang.ExceptionInfo
                 (ratification/build-policy
                  {:id :research/invalid-organisation-map
                   :authority-root subject-root
                   :eligible-principals principals
                   :threshold 2 :allow-dissent? true :challenges-block? true
                   :require-independent? false
                   :organisation-quotas {:organisation/unknown 1}
                   :principal-organisations
                   {:principal/a :organisation/north
                    :principal/b :organisation/north
                    :principal/c :organisation/south
                    :principal/d :organisation/south}})))))

(deftest favorable-descriptive-consensus-does-not-satisfy-policy-quorum
  (let [{:keys [target policy]} (fixture)
        descriptive-consensus
        (certificate/per-item-consensus
         :claim/x :conclusion
         [{:researcher/id "panel-a" :status :supported}
          {:researcher/id "panel-b" :status :supported}]
         ["panel-a" "panel-b" "panel-c"])
        one-approval (contribution target "researcher-a" :principal/a :approve :approve)
        result (ratification/reconstruct-ratification
                {:target target :policy policy :contributions [one-approval]
                 :key-bindings key-bindings})]
    (is (= :unanimous (:status descriptive-consensus)))
    (is (= 2 (:assessed-count descriptive-consensus)))
    (is (= 3 (:member-count descriptive-consensus)))
    ;; Even assessed-member unanimity is deliberately not an input to
    ;; ratification. It uses its own eligible panel and threshold.
    (is (= 2 (:policy/threshold policy)))
    (is (= 4 (count (:policy/eligible-principals policy))))
    (is (= 1 (:ratification/approval-count result)))
    (is (= :contested-unresolved (:ratification/status result)))
    (is (false? (:ratification/operational-authority? result)))))

(deftest dissent-and-challenge-remain-explicit
  (let [{:keys [target policy]} (fixture)
        contributions [(contribution target "researcher-a" :principal/a :approve :approve)
                       (contribution target "researcher-b" :principal/b :dissent :dissent)
                       (contribution target "researcher-c" :principal/c :dissent :challenge evidence-root)]
        result (ratification/reconstruct-ratification
                {:target target :policy policy :contributions contributions
                 :key-bindings key-bindings})]
    (is (= :contested-unresolved (:ratification/status result)))
    (is (= 2 (:ratification/dissent-count result)))
    (is (= [evidence-root] (:ratification/challenge-roots result)))))

(deftest valid-ratification-does-not-hide-an-incomplete-challenge-intake
  (let [{:keys [target policy]} (fixture)
        intake-target (:target/root target)
        genesis (root "challenge-intake-genesis")
        challenge-a (root "challenge-intake-a")
        challenge-b (root "challenge-intake-b")
        intake-key-id "ratification-test-intake-key"
        intake-private "framework/test/fixtures/signing-keys/research-policy-approvers/member-c.key"
        intake-public (slurp "framework/test/fixtures/signing-keys/research-policy-approvers/member-c.pub")
        first-event (resolution/sign-intake-event
                     {:source-id "ratification-challenge-intake" :sequence 1
                      :previous-root genesis :target-root intake-target
                      :classification :included :challenge-root challenge-a
                      :alias-root nil :reason-code nil :key-id intake-key-id
                      :private-key-path intake-private})
        first-link (resolution/intake-link-root "ratification-challenge-intake" 1
                                                genesis (:event/root first-event))
        second-event (resolution/sign-intake-event
                      {:source-id "ratification-challenge-intake" :sequence 2
                       :previous-root first-link :target-root intake-target
                       :classification :included :challenge-root challenge-b
                       :alias-root nil :reason-code nil :key-id intake-key-id
                       :private-key-path intake-private})
        second-link (resolution/intake-link-root "ratification-challenge-intake" 2
                                                 first-link (:event/root second-event))
        exception-authority-root
        (:exception-authority/root (resolution/build-exception-authority-set []))
        resolution-policy
        (resolution/build-policy
         {:target-root intake-target
          :method-root (root "ratification-method")
          :intake-sources
          [{:source/id "ratification-challenge-intake"
            :source/genesis-root genesis :source/cutoff-sequence 2
            :source/cutoff-root second-link :source/scope-rule :exact-target-root
            :source/keys
            [{:key/id intake-key-id :key/principal-root subject-root
              :key/public-key-content intake-public :key/valid-from-sequence 0
              :key/revoked-from-sequence nil}]}]
          :disposition-authority-root (root "disposition-authority")
          :exception-authority-root exception-authority-root
          :ratification-policy-root (:policy/root policy)})
        completeness-inputs {:policy resolution-policy
                             :trusted-policy-root (:policy/root resolution-policy)
                             :histories {"ratification-challenge-intake"
                                         [first-event second-event]}}
        complete (resolution/verify-challenge-completeness completeness-inputs)
        hidden (resolution/verify-challenge-completeness
                (assoc-in completeness-inputs
                          [:histories "ratification-challenge-intake"] [first-event]))
        qualified-key-bindings
        {"researcher-a" {:researcher/id "researcher-a" :principal/id :principal/a
                         :public-key-path
                         "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub"}
         "researcher-b" {:researcher/id "researcher-b" :principal/id :principal/b
                         :public-key-path
                         "framework/test/fixtures/signing-keys/research-policy-approvers/member-b.pub"}}
        signed-approval
        (fn [researcher principal key-path kind]
          (let [subject (ratification/contribution-subject-root
                         {:target-root (:target/root target)
                          :principal-id principal :kind kind :evidence-root nil})
                decision (decisions/build-signed-decision-v2
                          researcher (:target/root target) (:target/root target)
                          round-root subject :approve key-path
                          :signing-key-id researcher)]
            (ratification/build-contribution
             {:target target :principal-id principal :decision decision :kind kind})))
        valid-approvals
        [(signed-approval "researcher-a" :principal/a
                          "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.key"
                          :approve)
         (signed-approval "researcher-b" :principal/b
                          "framework/test/fixtures/signing-keys/research-policy-approvers/member-b.key"
                          :approve)]
        valid-ratification
        (ratification/reconstruct-ratification
         {:target target :policy policy :contributions valid-approvals
          :key-bindings qualified-key-bindings})
        insufficient-ratification
        (ratification/reconstruct-ratification
         {:target target :policy policy :contributions [(first valid-approvals)]
          :key-bindings qualified-key-bindings})]
    (is (:valid? complete))
    (is (= #{challenge-a challenge-b}
           (set (get-in complete [:artifact :completeness/challenge-roots]))))
    (is (false? (:valid? hidden))
        "a hidden event at the pinned source cutoff invalidates completeness")
    (is (= :ratified (:ratification/status valid-ratification)))
    (is (:valid? (ratification/validate-ratification
                  valid-ratification
                  {:target target :policy policy :contributions valid-approvals
                   :key-bindings qualified-key-bindings})))
    (is (:valid? complete)
        "complete challenge intake cannot compensate for an inadequate approval quorum")
    (is (= :contested-unresolved (:ratification/status insufficient-ratification)))))

(deftest closure-preserves-dissent-and-requires-remediation-and-independent-method
  (let [{:keys [target policy]} (fixture)
        intake-target (:target/root target)
        reviewer-key-path
        "framework/test/fixtures/signing-keys/research-policy-approvers/member-c.key"
        reviewer-public
        (slurp "framework/test/fixtures/signing-keys/research-policy-approvers/member-c.pub")
        intake-key-id "generic-case-intake-key"
        genesis (root "generic-case-genesis")
        upheld-challenge (root "generic-case-upheld")
        dismissed-challenge (root "generic-case-dismissed")
        event-a (resolution/sign-intake-event
                 {:source-id "generic-case-register" :sequence 1
                  :previous-root genesis :target-root intake-target
                  :classification :included :challenge-root upheld-challenge
                  :alias-root nil :reason-code nil :key-id intake-key-id
                  :private-key-path reviewer-key-path})
        link-a (resolution/intake-link-root "generic-case-register" 1 genesis
                                            (:event/root event-a))
        event-b (resolution/sign-intake-event
                 {:source-id "generic-case-register" :sequence 2
                  :previous-root link-a :target-root intake-target
                  :classification :included :challenge-root dismissed-challenge
                  :alias-root nil :reason-code nil :key-id intake-key-id
                  :private-key-path reviewer-key-path})
        link-b (resolution/intake-link-root "generic-case-register" 2 link-a
                                            (:event/root event-b))
        authorities
        (resolution/build-authority-set
         [{:authority/principal-root subject-root :authority/key-id "reviewer-key"
           :authority/role :disposition-reviewer
           :authority/allowed-dispositions [:dismissed :upheld]
           :authority/challenge-roots [] :authority/public-key-content reviewer-public
           :authority/valid-from-sequence 0 :authority/revoked-from-sequence nil}])
        exception-keys
        [{:principal (root "generic-case-exception-a")
          :key-id "exception-a" :private-path
          "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.key"
          :public (slurp "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub")}
         {:principal (root "generic-case-exception-b")
          :key-id "exception-b" :private-path
          "framework/test/fixtures/signing-keys/research-policy-approvers/member-b.key"
          :public (slurp "framework/test/fixtures/signing-keys/research-policy-approvers/member-b.pub")}
         {:principal (root "generic-case-exception-c")
          :key-id "exception-c" :private-path
          "framework/test/fixtures/signing-keys/research-policy-approvers/member-c.key"
          :public (slurp "framework/test/fixtures/signing-keys/research-policy-approvers/member-c.pub")}]
        exception-authorities
        (resolution/build-exception-authority-set
         (mapv (fn [{:keys [principal key-id public]}]
                 {:exception-authority/principal-root principal
                  :exception-authority/key-id key-id
                  :exception-authority/challenge-roots [upheld-challenge]
                  :exception-authority/public-key-content public
                  :exception-authority/valid-from-sequence 0
                  :exception-authority/revoked-from-sequence nil})
               exception-keys))
        exception-authority-root (:exception-authority/root exception-authorities)
        source {:source/id "generic-case-register" :source/genesis-root genesis
                :source/cutoff-sequence 2 :source/cutoff-root link-b
                :source/scope-rule :exact-target-root
                :source/keys [{:key/id intake-key-id :key/principal-root subject-root
                               :key/public-key-content reviewer-public
                               :key/valid-from-sequence 0
                               :key/revoked-from-sequence nil}]}
        resolution-policy
        (resolution/build-policy
         {:target-root intake-target :intake-sources [source]
          :method-root (root "generic-case-method")
          :disposition-authority-root (:authority/root authorities)
          :exception-authority-root exception-authority-root
          :ratification-policy-root (:policy/root policy)})
        completeness-inputs {:policy resolution-policy
                             :trusted-policy-root (:policy/root resolution-policy)
                             :histories {"generic-case-register" [event-a event-b]}}
        completeness-result
        (resolution/verify-challenge-completeness completeness-inputs)
        completeness (:artifact completeness-result)
        disposition-for
        (fn [challenge status sequence]
          (resolution/sign-disposition
           {:policy-root (:policy/root resolution-policy)
            :authority-root (:authority/root authorities)
            :target-root intake-target
            :completeness-root (:completeness/root completeness)
            :challenge-root challenge :status status :sequence sequence
            :reason-code (if (= status :upheld) :review/upheld :review/not-supported)
            :explanation-root (root ["generic-case-explanation" status])
            :evidence-roots [(root ["generic-case-evidence" status])]
            :accepted-scope-root nil :residual-scope-root nil
            :authority-role :disposition-reviewer :principal-root subject-root
            :key-id "reviewer-key" :predecessor-root nil
            :superseded-by-challenge-root nil :duplicate-of-challenge-root nil
            :private-key-path reviewer-key-path}))
        dispositions [(disposition-for upheld-challenge :upheld 1)
                      (disposition-for dismissed-challenge :dismissed 2)]
        manifest
        (resolution/sign-disposition-manifest
         {:policy-root (:policy/root resolution-policy)
          :authority-root (:authority/root authorities)
          :target-root intake-target :completeness-root (:completeness/root completeness)
          :cutoff-label "generic-case-final" :cutoff-sequence 2
          :disposition-roots (mapv :disposition/root dispositions)
          :principal-root subject-root :key-id "reviewer-key"
          :private-key-path reviewer-key-path})
        exception
        (resolution/sign-accepted-risk-exception
         {:policy-root (:policy/root resolution-policy)
          :authority-root exception-authority-root
          :target-root intake-target
          :completeness-root (:completeness/root completeness)
          :challenge-root upheld-challenge
          :disposition-root (:disposition/root (first dispositions))
          :impact-root (root "generic-case-accepted-impact")
          :affected-scope-root (root "generic-case-accepted-scope")
          :evidence-roots [(root "generic-case-accepted-evidence")]
          :limitations-root (root "generic-case-accepted-limitations")
          :review-condition-root (root "generic-case-accepted-review-condition")
          :sequence 1 :expires-at-sequence 5
          :approvals (mapv (fn [{:keys [principal key-id private-path]}]
                             {:principal-root principal :key-id key-id
                              :private-key-path private-path})
                           (take 2 exception-keys))})
        contributions
        (mapv (fn [[researcher principal key-path kind outcome]]
                (let [subject (ratification/contribution-subject-root
                               {:target-root (:target/root target)
                                :principal-id principal :kind kind :evidence-root nil})
                      decision (decisions/build-signed-decision-v2
                                researcher (:target/root target) (:target/root target)
                                round-root subject outcome key-path
                                :signing-key-id researcher
                                :dissent-reason (when (not= outcome :approve)
                                                  "independent review remains open"))]
                  (ratification/build-contribution
                   {:target target :principal-id principal :decision decision :kind kind})))
              [["researcher-a" :principal/a
                "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.key"
                :approve :approve]
               ["researcher-b" :principal/b
                "framework/test/fixtures/signing-keys/research-policy-approvers/member-b.key"
                :approve :approve]
               ["researcher-d" :principal/d
                private-key
                :dissent :dissent]])
        case-key-bindings
        {"researcher-a" {:researcher/id "researcher-a" :principal/id :principal/a
                         :public-key-path
                         "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub"}
         "researcher-b" {:researcher/id "researcher-b" :principal/id :principal/b
                         :public-key-path
                         "framework/test/fixtures/signing-keys/research-policy-approvers/member-b.pub"}
         "researcher-d" {:researcher/id "researcher-d" :principal/id :principal/d
                         :public-key-path public-key}}
        ratification-inputs {:target target :policy policy
                             :contributions contributions
                             :key-bindings case-key-bindings}
        ratification-artifact (ratification/reconstruct-ratification ratification-inputs)
        method-evidence {:reproduced-target (:target/root target)
                         :fixture-result :passes}
        method-root (root "generic-case-method")
        method-implementation-root (root "generic-case-independent-implementation")
        method-fixtures-root (root "generic-case-fixtures")
        method-verifier-root (root "generic-case-method-verifier")
        method-verifier {:method-root method-root
                         :implementation-root method-implementation-root
                         :fixtures-root method-fixtures-root
                         :verifier-root method-verifier-root
                         :verification-class :independent-reimplementation
                         :verify (fn [evidence]
                                   (when (= method-evidence evidence)
                                     {:reproduced-target (:reproduced-target evidence)
                                      :fixture-result (:fixture-result evidence)}))}
        method-result
        (method-verification/verify-method
         {:target-root (:target/root target)
          :policy-root (:policy/root resolution-policy)
          :method-root method-root
          :implementation-root method-implementation-root
          :fixtures-root method-fixtures-root
          :evidence-root (method-verification/evidence-content-root method-evidence)
          :evidence method-evidence
          :expected-result {:reproduced-target (:target/root target)
                            :fixture-result :passes}
          :verifier-root method-verifier-root
          :trusted-method-verifier-root method-verifier-root
          :verifier-registry {method-verifier-root method-verifier}
          :limitations ["generic case fixture"]})
        substituted-method-root (root "unapproved-generic-case-method")
        substituted-method-artifact
        (let [body (assoc (dissoc (:artifact method-result) :method/root)
                          :method/method-root substituted-method-root)]
          (assoc body :method/root (method-verification/artifact-root body)))
        remediation-evidence {:claim-regression :fixed}
        remediation-method-root (root "generic-case-remediation-method")
        remediation-verifier-root (root "generic-case-remediation-verifier")
        remediation-verifier {:method-root remediation-method-root
                              :verifier-root remediation-verifier-root
                              :verify (fn [evidence]
                                        {:effect/kind :corrective-change
                                         :claim-regression (:claim-regression evidence)})}
        remediation-result
        (remediation/verify-remediation
         {:outcome-kind :corrective-change
          :target-root intake-target :challenge-root upheld-challenge
          :disposition-root (:disposition/root (first dispositions))
          :prior-revision-root (root "generic-case-claim-before")
          :successor-revision-root (root "generic-case-claim-after")
          :method-root remediation-method-root
          :evidence-root (remediation/evidence-content-root remediation-evidence)
          :evidence remediation-evidence
          :expected-effect {:effect/kind :corrective-change :claim-regression :fixed}
          :verifier-root remediation-verifier-root
          :verifier-registry {remediation-verifier-root remediation-verifier}
          :limitations ["generic case fixture"]})
        closure-inputs {:policy resolution-policy
                        :trusted-policy-root (:policy/root resolution-policy)
                        :completeness completeness
                        :completeness-inputs completeness-inputs
                        :authority-set authorities
                        :trusted-authority-root (:authority/root authorities)
                        :dispositions dispositions :manifest manifest
                        :trusted-manifest-root (:manifest/root manifest)
                        :ratification-artifact ratification-artifact
                        :ratification-inputs ratification-inputs}
        closure (resolution/derive-historical-closure-report closure-inputs)
        qualified-closure-inputs
        (assoc closure-inputs
               :method-verification-inputs [{:artifact (:artifact method-result)
                                             :evidence method-evidence}]
               :trusted-method-verifier-root method-verifier-root
               :method-verifier-registry {method-verifier-root method-verifier}
               :remediation-verification-inputs [{:artifact (:artifact remediation-result)
                                                  :evidence remediation-evidence}]
               :remediation-verifier-registry {remediation-verifier-root remediation-verifier})
        qualified-closure
        (resolution/derive-historical-closure-report qualified-closure-inputs)
        qualified-exception-closure-inputs
        (assoc qualified-closure-inputs
               :remediation-verification-inputs []
               :exception-authority-set exception-authorities
               :trusted-exception-authority-root exception-authority-root
               :trusted-exception-cutoff-sequence 5
               :accepted-risk-exceptions [exception])
        qualified-exception-closure
        (resolution/derive-historical-closure-report
         qualified-exception-closure-inputs)
        untrusted-method-closure
        (resolution/derive-historical-closure-report
         (assoc qualified-closure-inputs
                :trusted-method-verifier-root (root "substituted-method-verifier")))
        same-implementation-closure
        (resolution/derive-historical-closure-report
         (assoc qualified-closure-inputs
                :method-verifier-registry
                {method-verifier-root
                 (assoc method-verifier :verification-class :same-implementation-replay)}))
        substituted-policy-method-closure
        (resolution/derive-historical-closure-report
         (assoc qualified-closure-inputs
                :method-verification-inputs
                [{:artifact substituted-method-artifact :evidence method-evidence}]
                :method-verifier-registry
                {method-verifier-root
                 (assoc method-verifier :method-root substituted-method-root)}))]
    (is (:valid? completeness-result))
    (is (= :ratified-with-dissent (:ratification/status ratification-artifact)))
    (is (= 1 (:ratification/dissent-count ratification-artifact)))
    (is (:valid? (resolution/verify-disposition-set
                  {:policy resolution-policy
                   :trusted-policy-root (:policy/root resolution-policy)
                   :completeness completeness :completeness-inputs completeness-inputs
                   :authority-set authorities
                   :trusted-authority-root (:authority/root authorities)
                   :dispositions dispositions :manifest manifest
                   :trusted-manifest-root (:manifest/root manifest)})))
    (is (= :blocked (:status closure)))
    (is (= (:ratification/root ratification-artifact)
           (get-in closure [:report :closure/ratification-root])))
    (is (= [{:challenge/root upheld-challenge :disposition/status :upheld}]
           (get-in closure [:report :closure/unresolved-dispositions])))
    (is (some #{:verified-remediation-or-authorized-exception-required}
              (:blockers closure)))
    (is (some #{:method-provenance-and-independent-verification-not-qualified}
              (:blockers closure)))
    (is (:valid? method-result))
    (is (:valid? remediation-result))
    (is (= :closed (:status qualified-closure)))
    (is (reference/valid-sha256-ref? (get-in qualified-closure [:report :closure/root])))
    (is (empty? (get-in qualified-closure [:report :closure/blockers])))
    (is (false? (get-in qualified-closure [:report :closure/operational-authority?])))
    (is (:valid? (resolution/verify-historical-closure-report
                  (:report qualified-closure) qualified-closure-inputs)))
    (is (= :closed-with-accepted-exceptions (:status qualified-exception-closure)))
    (is (reference/valid-sha256-ref?
         (get-in qualified-exception-closure [:report :closure/root])))
    (is (= [(:exception/root exception)]
           (get-in qualified-exception-closure
                   [:report :closure/accepted-risk-exception-roots])))
    (is (empty? (get-in qualified-exception-closure [:report :closure/blockers])))
    (is (false? (get-in qualified-exception-closure
                        [:report :closure/operational-authority?])))
    (is (:valid? (resolution/verify-historical-closure-report
                  (:report qualified-exception-closure)
                  qualified-exception-closure-inputs)))
    (is (= :blocked (:status untrusted-method-closure)))
    (is (nil? (get-in untrusted-method-closure [:report :closure/root])))
    (is (= :blocked (:status same-implementation-closure)))
    (is (= :blocked (:status substituted-policy-method-closure)))
    (is (some #(some #{:method-case-policy-binding-mismatch} (:errors %))
              (get-in substituted-policy-method-closure
                      [:report :closure/method-verification-errors])))
    (is (:valid? (resolution/verify-historical-closure-report
                  (:report closure) closure-inputs)))))

(deftest complete-opposition-is-rejected
  (let [{:keys [target policy]} (fixture)
        contributions [(contribution target "researcher-a" :principal/a :dissent :dissent)
                       (contribution target "researcher-b" :principal/b :dissent :dissent)
                       (contribution target "researcher-c" :principal/c :dissent :dissent)
                       (contribution target "researcher-d" :principal/d :dissent :dissent)]]
    (is (= :rejected
           (:ratification/status
            (ratification/reconstruct-ratification
             {:target target :policy policy :contributions contributions
              :key-bindings key-bindings}))))))

(deftest target-policy-and-principal-transplants-fail
  (let [{:keys [target policy]} (fixture)
        a (contribution target "researcher-a" :principal/a :approve :approve)
        b (contribution target "researcher-b" :principal/a :approve :approve)
        different-evidence (assoc target :target/evidence-root subject-root)
        tampered (assoc a :contribution/evidence-root subject-root)
        duplicate-principal-bindings
        (assoc key-bindings "researcher-b"
               {:researcher/id "researcher-b" :principal/id :principal/a
                :public-key-path public-key})]
    (testing "same signing key does not permit duplicate principals"
      (is (= [:duplicate-principal]
             (:errors (ex-data
                       (try
                         (ratification/reconstruct-ratification
                          {:target target :policy policy :contributions [a b]
                           :key-bindings duplicate-principal-bindings})
                         nil
                         (catch clojure.lang.ExceptionInfo error error)))))))
    (testing "foreign target cannot consume an existing signed decision"
      (is (thrown? clojure.lang.ExceptionInfo
                   (ratification/build-contribution
                    {:target different-evidence :principal-id :principal/a
                     :decision (:contribution/decision a) :kind :approve}))))
    (testing "a new immutable basis requires a new signature"
      (let [successor (ratification/build-target
                       {:domain :prf/research :subject-root subject-root
                        :evidence-root evidence-root :round-root round-root
                        :policy-root (:policy/root policy) :schema "claim.v1"
                        :predecessor-root (:target/root target)})]
        (is (thrown? clojure.lang.ExceptionInfo
                     (ratification/build-contribution
                      {:target successor :principal-id :principal/a
                       :decision (:contribution/decision a) :kind :approve})))))
    (testing "modified evidence changes the contribution root"
      (is (not (:valid? (ratification/validate-ratification
                         {:schema/version "prf/research-ratification.v1"}
                         {:target target :policy policy :contributions [tampered]
                          :key-bindings key-bindings})))))))

(deftest dissent-history-is-part-of-reconstruction
  (let [{:keys [target policy]} (fixture)
        approval (contribution target "researcher-a" :principal/a :approve :approve)
        dissent (contribution target "researcher-b" :principal/b :dissent :dissent)
        inputs {:target target :policy policy :contributions [approval dissent]
                :key-bindings key-bindings}
        persisted (ratification/reconstruct-ratification inputs)]
    (is (false? (:valid? (ratification/validate-ratification
                          persisted (assoc inputs :contributions [approval])))))))

(deftest equivocation-ineligible-principal-and-v1-approval-fail
  (let [{:keys [target policy]} (fixture)
        approval (contribution target "researcher-a" :principal/a :approve :approve)
        dissent (contribution target "researcher-a" :principal/a :dissent :dissent)
        ineligible (contribution target "researcher-b" :principal/unlisted :approve :approve)
        inputs {:target target :policy policy :key-bindings key-bindings}]
    (testing "same researcher cannot equivocate across outcomes"
      (is (thrown? clojure.lang.ExceptionInfo
                   (ratification/reconstruct-ratification
                    (assoc inputs :contributions [approval dissent])))))
    (testing "non-eligible principals cannot vote"
      (is (thrown? clojure.lang.ExceptionInfo
                   (ratification/reconstruct-ratification
                    (assoc inputs :contributions [ineligible])))))
    (testing "legacy v1 signatures cannot become new approvals"
      (is (thrown? clojure.lang.ExceptionInfo
                   (ratification/build-contribution
                    {:target target :principal-id :principal/a :kind :approve
                     :decision (assoc (:contribution/decision approval)
                                      :schema-version "researcher-decision.v1")}))))))

(defn- independence-check
  "Canonical eligibility basis for a fixture pair. The admitted assessment is built
   through `interactions/build-independence-assessment` over the supplied records,
   bound to the target, the policy and an explicit completeness basis. It is not an
   injected verdict: a verified conflict in `relationships` still wins."
  [target policy left right & [relationships]]
  (let [researcher {:principal/kind :opaque-id :principal/ref left}
        reviewer {:principal/kind :opaque-id :principal/ref right}
        relationships (vec relationships)]
    {:eligibility/researcher researcher
     :eligibility/reviewer reviewer
     :eligibility/relationships relationships
     :eligibility/relationships-complete? true
     :eligibility/assessment
     (interactions/build-independence-assessment
      {:activity-root (:target/root target) :researcher researcher :reviewer reviewer
       :relationships relationships :as-of nil
       :completeness {:completeness/basis "ratification fixture scoped relationship universe"
                      :completeness/as-of nil
                      :completeness/principal-refs [left right]}
       :responsibility-root nil :policy-root (:policy/root policy)
       :authority-root (root [:independence-authority left right])
       :admission-status :admitted :result :independent})}))

(deftest three-approval-policy-requires-all-pairs-to-be-independent
  (let [principals ["principal/a" "principal/b" "principal/c"]
        policy (ratification/build-policy
                {:id :research/three-independent
                 :authority-root subject-root
                 :eligible-principals principals
                 :threshold 3 :allow-dissent? true :challenges-block? true
                 :require-independent? true})
        target (ratification/build-target
                {:domain :prf/research :subject-root subject-root
                 :evidence-root evidence-root :round-root round-root
                 :policy-root (:policy/root policy) :schema "claim.v1"})
        contributions (mapv (fn [[researcher principal]]
                              (contribution target researcher principal :approve :approve))
                            [["researcher-a" "principal/a"]
                             ["researcher-b" "principal/b"]
                             ["researcher-c" "principal/c"]])
        checks [(independence-check target policy "principal/a" "principal/b")
                (independence-check target policy "principal/a" "principal/c")
                (independence-check target policy "principal/b" "principal/c")]
        accepted (ratification/reconstruct-ratification
                  {:target target :policy policy :contributions contributions
                   :key-bindings {"researcher-a" {:researcher/id "researcher-a"
                                                  :principal/id "principal/a" :public-key-path public-key}
                                  "researcher-b" {:researcher/id "researcher-b"
                                                  :principal/id "principal/b" :public-key-path public-key}
                                  "researcher-c" {:researcher/id "researcher-c"
                                                  :principal/id "principal/c" :public-key-path public-key}}
                   :independence-checks checks})
        linked (interactions/build-relationship
                {:type :common-control
                 :subjects [{:principal/kind :opaque-id :principal/ref "principal/a"}
                            {:principal/kind :opaque-id :principal/ref "principal/b"}]
                 :activity-root (:target/root target) :provenance :fixture
                 :evidence-roots [evidence-root] :status :verified
                 :determination-root subject-root})
        conflicted (ratification/reconstruct-ratification
                    {:target target :policy policy :contributions contributions
                     :key-bindings {"researcher-a" {:researcher/id "researcher-a"
                                                    :principal/id "principal/a" :public-key-path public-key}
                                    "researcher-b" {:researcher/id "researcher-b"
                                                    :principal/id "principal/b" :public-key-path public-key}
                                    "researcher-c" {:researcher/id "researcher-c"
                                                    :principal/id "principal/c" :public-key-path public-key}}
                     :independence-checks
                     [(independence-check target policy "principal/a" "principal/b" [linked])
                      (independence-check target policy "principal/a" "principal/c")
                      (independence-check target policy "principal/b" "principal/c")]})
        missing (ratification/reconstruct-ratification
                 {:target target :policy policy :contributions contributions
                  :key-bindings {"researcher-a" {:researcher/id "researcher-a"
                                                 :principal/id "principal/a" :public-key-path public-key}
                                 "researcher-b" {:researcher/id "researcher-b"
                                                 :principal/id "principal/b" :public-key-path public-key}
                                 "researcher-c" {:researcher/id "researcher-c"
                                                 :principal/id "principal/c" :public-key-path public-key}}})]
    (is (= :ratified (:ratification/status accepted)))
    (is (= 3 (:ratification/independent-approval-count accepted)))
    (is (= 3 (count (:ratification/eligibility-basis-roots accepted))))
    (is (= :contested-unresolved (:ratification/status conflicted)))
    (is (= 0 (:ratification/independent-approval-count conflicted)))
    (is (= :contested-unresolved (:ratification/status missing)))
    (is (= 0 (:ratification/independent-approval-count missing)))))

(defn- closure-fixture [status & [opts]]
  (let [{:keys [target policy]} (fixture (or opts {}))
        author {:principal/kind :opaque-id :principal/ref "principal/a"}
        challenger {:principal/kind :opaque-id :principal/ref "principal/c"}
        adjudicator {:principal/kind :opaque-id :principal/ref "principal/d"}
        challenge (ratification/build-finding-challenge
                   {:target target :author-principal author
                    :challenger-principal challenger
                    :assertion "The accounting claim does not match its evidence."
                    :evidence-roots [evidence-root]})
        unsigned {:schema/version "prf/research-finding-challenge-disposition.v1"
                  :challenge/root (:challenge/root challenge)
                  :challenge/target-root (:target/root target)
                  :challenge/policy-root (:policy/root policy)
                  :challenge/round-root (:target/round-root target)
                  :challenge/status status :challenge/adjudicator adjudicator
                  :challenge/evidence-root evidence-root
                  :challenge/successor-target-root nil}
        disposition-root (ratification/challenge-disposition-root unsigned)
        signed (decisions/build-signed-decision-v2
                "researcher-d" (:target/root target) (:target/root target)
                (:target/round-root target) disposition-root :approve private-key
                :signing-key-id "shared-test-key")
        disposition (ratification/build-challenge-disposition
                     {:challenge challenge :status status :adjudicator adjudicator
                      :evidence-root evidence-root :decision signed})
        approvals [(contribution target "researcher-a" :principal/a :approve :approve)
                   (contribution target "researcher-b" :principal/b :approve :approve)]
        challenged (contribution target "researcher-c" :principal/c :dissent :challenge
                                 (:challenge/root challenge))
        bindings (assoc key-bindings "researcher-d"
                        {:researcher/id "researcher-d" :principal/id "principal/d"
                         :public-key-path public-key})
        independence-checks [(independence-check target policy "principal/d" "principal/a")
                             (independence-check target policy "principal/d" "principal/c")]]
    {:target target :policy policy :challenge challenge :disposition disposition
     :contributions (conj approvals challenged) :key-bindings bindings
     :independence-checks independence-checks}))

(defn- evaluate-closure [fixture & [overrides]]
  (let [{:keys [target policy challenge disposition contributions key-bindings
                independence-checks]} fixture]
    (ratification/reconstruct-ratification
     (merge {:target target :policy policy :contributions contributions
             :key-bindings key-bindings :challenge-records [challenge]
             :challenge-dispositions [disposition]
             :independence-checks independence-checks}
            overrides))))

(deftest verified-independent-challenge-dispositions-control-closure
  (let [pending (closure-fixture :rejected)
        rejected (evaluate-closure pending)
        upheld (evaluate-closure (closure-fixture :upheld))
        inconclusive (evaluate-closure (closure-fixture :inconclusive))
        missing-independence (evaluate-closure
                              pending {:independence-checks []})
        unadmitted (ratification/reconstruct-ratification
                    {:target (:target pending) :policy (:policy pending)
                     :contributions (:contributions pending)
                     :key-bindings (:key-bindings pending)})]
    (is (= :ratified-with-dissent (:ratification/status rejected)))
    (is (= :rejected (get-in rejected [:ratification/challenge-records 0 :status])))
    (is (= :contested-unresolved (:ratification/status upheld)))
    (is (= :upheld (get-in upheld [:ratification/challenge-records 0 :status])))
    (is (= :contested-unresolved (:ratification/status inconclusive)))
    ;; An unverifiable disposition leaves the challenge undetermined: fail closed.
    (is (= :undetermined (get-in missing-independence
                                 [:ratification/challenge-records 0 :status])))
    (is (= :contested-unresolved (:ratification/status missing-independence)))
    ;; A contributed challenge with no examinable record cannot be classified: fail closed.
    (is (= :undetermined (:ratification/challenge-status unadmitted)))
    (is (= :contested-unresolved (:ratification/status unadmitted)))
    ;; Only an explicitly authorised policy hold blocks a pending submission.
    (let [held-closure (closure-fixture :rejected {:pending-challenge-hold? true})
          held (ratification/reconstruct-ratification
                {:target (:target held-closure) :policy (:policy held-closure)
                 :contributions (:contributions held-closure)
                 :key-bindings (:key-bindings held-closure)
                 :challenge-records [(:challenge held-closure)]
                 :challenge-dispositions []})]
      (is (= :contested-unresolved (:ratification/status held))))))

(defn- mandatory-validation-fixture [valid?]
  (let [{:keys [p subject subjects verifier] :as decision-fixture}
        (subject-decision-fixtures/setup)
        report (verifier subject)
        subject (subject-decisions/rooted
                 (:artifact/schema subject)
                 (assoc (dissoc subject :artifact/root)
                        :evidence/root (:evidence/root report)))
        subjects {(:artifact/root subject) subject}
        decision-fixture (assoc decision-fixture :subject subject :subjects subjects)
        root (:artifact/root subject)
        validation-history
        (if valid?
          (let [accept (subject-decision-fixtures/request decision-fixture [] :accept)]
            [accept (subject-decision-fixtures/request decision-fixture [accept] :ratify)])
          [(subject-decision-fixtures/request decision-fixture [] :reject)])
        policy (ratification/build-policy
                {:id :research/mandatory-accounting
                 :authority-root subject-root
                 :eligible-principals #{:principal/a :principal/b :principal/c}
                 :threshold 2 :allow-dissent? true :challenges-block? true
                 :require-validation? true :validation-policy-root (:artifact/root p)})
        target (ratification/build-target
                {:domain :accounting/research :subject-root root
                 :evidence-root (:evidence/root report) :round-root round-root
                 :policy-root (:policy/root policy) :schema "accounting.v1"})
        approvals [(contribution target "researcher-a" :principal/a :approve :approve)
                   (contribution target "researcher-b" :principal/b :approve :approve)]]
    {:target target :policy policy :contributions approvals
     :key-bindings key-bindings
     :mandatory-validation-input {:policy p :subject subject :subjects subjects
                                  :history validation-history :verifier verifier
                                  :signature-operations (:signature-operations decision-fixture)}}))

(deftest mandatory-validation-gate-cannot-be-overridden-by-approvals
  (let [valid-inputs (mandatory-validation-fixture true)
        invalid-inputs (mandatory-validation-fixture false)
        accepted (ratification/reconstruct-ratification valid-inputs)
        rejected (ratification/reconstruct-ratification invalid-inputs)
        missing (ratification/reconstruct-ratification
                 (dissoc valid-inputs :mandatory-validation-input))]
    (is (= :accepted (:ratification/validation-status accepted)))
    (is (= :ratified (:ratification/status accepted)))
    (is (= :rejected (:ratification/validation-status rejected)))
    (is (= :rejected (:ratification/status rejected)))
    (is (= :unresolved (:ratification/validation-status missing)))
    (is (= :contested-unresolved (:ratification/status missing)))))

(deftest unresolved-material-challenge-carries-into-successor-round
  ;; The unresolved (pending) challenge blocks only because this policy explicitly holds it.
  (let [old (closure-fixture :rejected {:pending-challenge-hold? true})
        prior-input {:target (:target old) :policy (:policy old)
                     :contributions (:contributions old)
                     :key-bindings (:key-bindings old)
                     :challenge-records [(:challenge old)]
                     :challenge-dispositions []}
        prior (ratification/reconstruct-ratification prior-input)
        old-target (:target old)
        successor (ratification/build-target
                   {:domain (:target/domain old-target)
                    :subject-root (:target/subject-root old-target)
                    :evidence-root (:target/evidence-root old-target)
                    :round-root (str "sha256:" (apply str (take 64 (cycle "7"))))
                    :policy-root (:policy/root (:policy old))
                    :schema (:target/schema old-target)
                    :predecessor-root (:target/root old-target)})
        new-contributions [(contribution successor "researcher-a" :principal/a :approve :approve)
                           (contribution successor "researcher-b" :principal/b :approve :approve)
                           (contribution successor "researcher-c" :principal/c :dissent :challenge
                                         (:challenge/root (:challenge old)))]
        base {:target successor :policy (:policy old) :contributions new-contributions
              :key-bindings (:key-bindings old) :challenge-records [(:challenge old)]
              :challenge-dispositions [] :prior-ratification prior}
        pending (ratification/reconstruct-ratification base)
        adjudicator {:principal/kind :opaque-id :principal/ref "principal/d"}
        unsigned {:schema/version "prf/research-finding-challenge-disposition.v1"
                  :challenge/root (:challenge/root (:challenge old))
                  :challenge/target-root (:target/root old-target)
                  :challenge/policy-root (:policy/root (:policy old))
                  :challenge/round-root (:target/round-root old-target)
                  :challenge/status :superseded :challenge/adjudicator adjudicator
                  :challenge/evidence-root evidence-root
                  :challenge/successor-target-root (:target/root successor)}
        signed (decisions/build-signed-decision-v2
                "researcher-d" (:target/root old-target) (:target/root old-target)
                (:target/round-root old-target)
                (ratification/challenge-disposition-root unsigned) :approve private-key
                :signing-key-id "shared-test-key")
        disposition (ratification/build-challenge-disposition
                     {:challenge (:challenge old) :status :superseded
                      :adjudicator adjudicator :evidence-root evidence-root
                      :successor-target-root (:target/root successor) :decision signed})
        bindings (assoc (:key-bindings old) "researcher-d"
                        {:researcher/id "researcher-d" :principal/id "principal/d"
                         :public-key-path public-key})
        checks [(independence-check successor (:policy old) "principal/d" "principal/a")
                (independence-check successor (:policy old) "principal/d" "principal/c")]
        closed (ratification/reconstruct-ratification
                (assoc base :challenge-dispositions [disposition]
                       :key-bindings bindings :independence-checks checks))]
    (is (= :contested-unresolved (:ratification/status prior)))
    (is (= :contested-unresolved (:ratification/status pending)))
    (is (= :pending (get-in pending [:ratification/challenge-records 0 :status])))
    (is (= :ratified-with-dissent (:ratification/status closed)))
    (is (= :superseded (get-in closed [:ratification/challenge-records 0 :status])))
    (is (= (:ratification/root prior)
           (:ratification/root (ratification/reconstruct-ratification prior-input))))))

;; Challenge applicability classification. Blocking requires admission,
;; applicability to this context, an unresolved status and an explicit policy
;; hold for pending submissions. Inapplicable and defective challenges do not
;; block; undetermined ones fail closed.

(defn- pending-review [fixture & [overrides]]
  (evaluate-closure fixture (merge {:challenge-dispositions []} overrides)))

(deftest pending-challenge-blocks-only-under-explicit-policy-hold
  (testing "negative: an unadjudicated submission does not block without a hold"
    (let [r (pending-review (closure-fixture :rejected))]
      (is (= :pending (get-in r [:ratification/challenge-records 0 :status])))
      (is (empty? (:ratification/blocking-roots r)))
      (is (not= :contested-unresolved (:ratification/status r)))))
  (testing "positive: the same submission blocks under an authorised hold"
    (let [r (pending-review (closure-fixture :rejected {:pending-challenge-hold? true}))]
      (is (= :contested-unresolved (:ratification/status r))))))

(deftest inapplicable-challenge-does-not-block
  (testing "a challenge that never claimed this policy context is inapplicable"
    (let [fixture (closure-fixture :rejected)
          other-policy-root (str "sha256:" (apply str (take 64 (cycle "9"))))
          claimed-elsewhere (assoc (:challenge fixture) :challenge/policy-root other-policy-root)
          r (pending-review fixture {:challenge-records [claimed-elsewhere]})]
      (is (= :inapplicable (get-in r [:ratification/challenge-records 0 :status])))
      (is (not= :contested-unresolved (:ratification/status r))))))

(deftest defective-challenge-binding-does-not-block
  (testing "a challenge claiming this context whose content violates its binding is defective"
    (let [fixture (closure-fixture :rejected)
          tampered (assoc (:challenge fixture) :challenge/assertion "tampered after signing")
          r (pending-review fixture {:challenge-records [tampered]})]
      (is (= :defective (get-in r [:ratification/challenge-records 0 :status])))
      (is (empty? (:ratification/blocking-roots r)))
      (is (not= :contested-unresolved (:ratification/status r))))))

(deftest undetermined-challenge-fails-closed
  (testing "a contributed challenge whose record cannot be examined blocks"
    (let [fixture (closure-fixture :rejected)
          r (pending-review fixture {:challenge-records []})]
      (is (= :undetermined (get-in r [:ratification/challenge-records 0 :status])))
      (is (= :contested-unresolved (:ratification/status r))))))

;; Invalid adjudicator dispositions are rejected transitions. They never change
;; the last valid challenge state and never reopen or block on their own.

(defn- forged-disposition
  "An adjudication whose claimed status no longer matches its signed decision."
  [disposition]
  (assoc disposition :challenge/status
         (if (= :upheld (:challenge/status disposition)) :rejected :upheld)))

(deftest invalid-disposition-after-valid-rejection-does-not-reopen-or-block
  (let [fixture (closure-fixture :rejected)
        r (evaluate-closure fixture {:challenge-dispositions
                                     [(:disposition fixture)
                                      (forged-disposition (:disposition fixture))]})]
    (is (= :rejected (get-in r [:ratification/challenge-records 0 :status])))
    (is (empty? (:ratification/blocking-roots r)))
    (is (= :ratified-with-dissent (:ratification/status r)))))

(deftest invalid-disposition-after-valid-upheld-keeps-the-valid-block
  (let [fixture (closure-fixture :upheld)
        r (evaluate-closure fixture {:challenge-dispositions
                                     [(:disposition fixture)
                                      (forged-disposition (:disposition fixture))]})]
    (is (= :upheld (get-in r [:ratification/challenge-records 0 :status])))
    (is (= :contested-unresolved (:ratification/status r)))))

(deftest invalid-only-disposition-leaves-the-challenge-undetermined-and-blocking
  (let [fixture (closure-fixture :rejected)
        r (evaluate-closure fixture {:challenge-dispositions
                                     [(forged-disposition (:disposition fixture))]})]
    (is (= :undetermined (get-in r [:ratification/challenge-records 0 :status])))
    (is (= :no-valid-disposition (get-in r [:ratification/challenge-records 0 :reason])))
    (is (= :contested-unresolved (:ratification/status r)))))

(deftest competing-valid-dispositions-are-undetermined-and-blocking
  (let [fixture (closure-fixture :rejected)
        r (evaluate-closure fixture {:challenge-dispositions
                                     [(:disposition fixture) (:disposition fixture)]})]
    (is (= :undetermined (get-in r [:ratification/challenge-records 0 :status])))
    (is (= :contested-unresolved (:ratification/status r)))))
