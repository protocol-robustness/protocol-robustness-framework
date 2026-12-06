(ns resolver-sim.research.ratification-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.benchmark.researcher-force-authorisation :as decisions]
            [resolver-sim.benchmark.review.three-member-certificate :as certificate]
            [resolver-sim.assurance.subject-decisions :as subject-decisions]
            [resolver-sim.assurance.subject-decisions-test :as subject-decision-fixtures]
            [resolver-sim.research.interactions :as interactions]
            [resolver-sim.research.ratification :as ratification]))

(def ^:private private-key "framework/test/fixtures/signing-keys/test-researcher-signing-key")
(def ^:private public-key "framework/test/fixtures/signing-keys/test-researcher-signing-key.pub")
(def ^:private evidence-root (str "sha256:" (apply str (take 64 (cycle "ab")))))
(def ^:private round-root (str "sha256:" (apply str (take 64 (cycle "cd")))))
(def ^:private subject-root (str "sha256:" (apply str (take 64 (cycle "ef")))))

(defn- fixture
  ([] (fixture {}))
  ([{:keys [allow-dissent? challenges-block?]
     :or {allow-dissent? true challenges-block? true}}]
   (let [policy (ratification/build-policy
                 {:id :research/policy
                  :authority-root subject-root
                  :eligible-principals #{:principal/a :principal/b :principal/c :principal/d}
                  :threshold 2
                  :allow-dissent? allow-dissent?
                  :challenges-block? challenges-block?})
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

(defn- independence-check [target policy left right & [relationships]]
  (let [refs (vec (sort [left right]))]
    {:eligibility/researcher {:principal/kind :opaque-id :principal/ref left}
     :eligibility/reviewer {:principal/kind :opaque-id :principal/ref right}
     :eligibility/relationships (vec relationships)
     :eligibility/assessment
     {:assessment/activity-root (:target/root target)
      :assessment/principal-refs refs
      :assessment/root evidence-root
      :assessment/admission-status :admitted
      :assessment/result :independent}}))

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

(defn- closure-fixture [status]
  (let [{:keys [target policy]} (fixture)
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
    (is (= :unadmitted (get-in missing-independence
                               [:ratification/challenge-records 0 :status])))
    (is (= :unadmitted (:ratification/challenge-status unadmitted)))
    (is (= :contested-unresolved (:ratification/status unadmitted)))))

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
                                  :history validation-history :verifier verifier}}))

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
  (let [old (closure-fixture :rejected)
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
    (is (= :unadmitted (get-in pending [:ratification/challenge-records 0 :status])))
    (is (= :ratified-with-dissent (:ratification/status closed)))
    (is (= :superseded (get-in closed [:ratification/challenge-records 0 :status])))
    (is (= (:ratification/root prior)
           (:ratification/root (ratification/reconstruct-ratification prior-input))))))
