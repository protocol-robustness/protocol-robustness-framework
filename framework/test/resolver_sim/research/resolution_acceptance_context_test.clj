(ns resolver-sim.research.resolution-acceptance-context-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.research.ratification :as ratification]
            [resolver-sim.research.resolution-lifecycle :as lifecycle]
            [resolver-sim.research.resolution-acceptance-context :as context]))

(deftest independence-aware-acceptance-fails-closed-without-context
  (let [result (context/derive-independence-aware-acceptance {})]
    (is (= :blocked (:profile/status result)))
    (is (nil? (:profile/root result)))
    (is (seq (:profile/errors result)))))

(deftest real-blocked-closure-cannot-satisfy-independence-aware-acceptance
  (let [closure (lifecycle/derive-historical-closure-report {})
        inputs {:closure-report (:report closure)
                :closure-inputs {}}
        profile (context/derive-independence-aware-acceptance inputs)
        replay (context/validate-independence-aware-acceptance profile inputs)]
    (is (= :blocked (:status closure)))
    (is (= :blocked (:profile/status profile)))
    (is (nil? (:profile/root profile)))
    (is (some #{:historical-closure-not-verified}
              (:profile/errors profile)))
    (is (:valid? replay))
    (is (= :blocked (:profile/status replay)))))

(deftest malformed-input-roots-do-not-leak-into-blocked-profile
  (let [profile
        (context/derive-independence-aware-acceptance
         {:closure-report {:closure/status :closed
                           :closure/root "bad-closure-root"
                           :report/root "bad-report-root"}
          :closure-inputs {}
          :manifest {:manifest/root "bad-manifest-root" :manifest/refs 7}
          :trusted-manifest-root "bad-trusted-manifest-root"
          :trusted-manifest-verifier-root "bad-manifest-verifier-root"
          :assessment {:assessment/root "bad-assessment-root"}
          :trusted-assessment-verifier-root "bad-assessment-verifier-root"})]
    (is (= :blocked (:profile/status profile)))
    (is (nil? (:profile/root profile)))
    (is (some #{:manifest-reference-vector-invalid}
              (:profile/errors profile)))
    (doseq [field [:profile/closure-report-root :profile/closure-root
                   :profile/manifest-root :profile/manifest-verifier-root
                   :profile/acceptance-policy-root
                   :profile/independence-policy-root :profile/assessment-root
                   :profile/assessment-verifier-root]]
      (is (nil? (get profile field)) (str field " must be null when malformed")))))

(defn- root [n]
  (str "sha256:" (apply str (repeat 64 (format "%x" n)))))

(deftest independence-aware-acceptance-requires-exact-manifest-and-assessment-bindings
  (let [manifest-root (root 1)
        target-root (root 2)
        subject-root (root 3)
        round-root (root 4)
        independence-policy-root (root 5)
        relationship-root (root 6)
        cutoff-root (root 7)
        closure-root (root 8)
        manifest-verifier-root (root 9)
        assessment-verifier-root (root 10)
        acceptance-policy
        (ratification/build-policy
         {:id :test/acceptance
          :authority-root (root 11)
          :eligible-principals [:researcher/alice]
          :threshold 1
          :require-independent? true})
        acceptance-reference {:ref/role :acceptance-policy
                              :ref/id (:policy/id acceptance-policy)
                              :ref/schema :prf/acceptance-policy.v1
                              :ref/root (:policy/root acceptance-policy)}
        independence-reference {:ref/role :independence-policy
                                :ref/id :test/research-independence
                                :ref/schema :prf/research-independence-policy.v1
                                :ref/root independence-policy-root}
        manifest {:manifest/root manifest-root
                  :manifest/refs [acceptance-reference independence-reference]}
        target {:target/root target-root
                :target/subject-root subject-root
                :target/round-root round-root
                :target/manifest-root manifest-root}
        contribution {:contribution/kind :approve
                      :contribution/principal-id :researcher/alice
                      :contribution/decision {:decision :approve}}
        assessment {:assessment/root (root 12)
                    :assessment/target-root target-root
                    :assessment/subject-root subject-root
                    :assessment/activity :research-ratification
                    :assessment/round-root round-root
                    :assessment/manifest-root manifest-root
                    :assessment/acceptance-policy-root (:policy/root acceptance-policy)
                    :assessment/independence-policy-root independence-policy-root
                    :assessment/governance-root (:policy/authority-root acceptance-policy)
                    :assessment/participant-ids [:researcher/alice]
                    :assessment/relationship-evidence-root relationship-root
                    :assessment/evidence-cutoff-root cutoff-root
                    :assessment/result :independent}
        inputs {:closure-report {:closure/status :closed
                                 :closure/root closure-root
                                 :report/root (root 13)}
                :closure-inputs
                {:policy {:policy/ratification-policy-root (:policy/root acceptance-policy)}
                 :ratification-inputs {:target target
                                       :policy acceptance-policy
                                       :contributions [contribution]}}
                :manifest manifest
                :trusted-manifest-root manifest-root
                :trusted-manifest-verifier-root manifest-verifier-root
                :manifest-verifier-registry
                {manifest-verifier-root
                 (fn [_] {:valid? true
                          :verifier/root manifest-verifier-root
                          :manifest/root manifest-root
                          :manifest/body manifest
                          :independence-policy/reference independence-reference
                          :independence-policy/root independence-policy-root
                          :acceptance-policy/reference acceptance-reference
                          :acceptance-policy/artifact acceptance-policy})}
                :assessment assessment
                :trusted-assessment-verifier-root assessment-verifier-root
                :assessment-verifier-registry
                {assessment-verifier-root
                 (fn [_] {:valid? true
                          :verifier/root assessment-verifier-root
                          :assessment/root (:assessment/root assessment)
                          :assessment/body assessment})}}
        result (with-redefs [lifecycle/verify-historical-closure-report
                             (fn [_ _] {:valid? true})]
                 (context/derive-independence-aware-acceptance inputs))
        replay (with-redefs [lifecycle/verify-historical-closure-report
                             (fn [_ _] {:valid? true})]
                 (context/validate-independence-aware-acceptance result inputs))
        tampered-replay (with-redefs [lifecycle/verify-historical-closure-report
                                      (fn [_ _] {:valid? true})]
                          (context/validate-independence-aware-acceptance
                           (assoc result :profile/status :blocked) inputs))
        substituted-manifest (with-redefs
                              [lifecycle/verify-historical-closure-report
                               (fn [_ _] {:valid? true})]
                               (context/derive-independence-aware-acceptance
                                (assoc-in inputs
                                          [:closure-inputs :ratification-inputs :target
                                           :target/manifest-root]
                                          (root 14))))
        ordinary-policy-result
        (with-redefs [lifecycle/verify-historical-closure-report
                      (fn [_ _] {:valid? true})]
          (context/derive-independence-aware-acceptance
           (assoc-in inputs
                     [:manifest-verifier-registry manifest-verifier-root]
                     (fn [_] {:valid? true
                              :verifier/root manifest-verifier-root
                              :manifest/root manifest-root
                              :manifest/body manifest
                              :independence-policy/reference independence-reference
                              :independence-policy/root independence-policy-root
                              :acceptance-policy/reference acceptance-reference
                              :acceptance-policy/artifact
                              (assoc acceptance-policy
                                     :policy/require-independent? false)}))))]
    (is (= :satisfied (:profile/status result)))
    (is (= closure-root (:profile/closure-root result)))
    (is (= manifest-verifier-root (:profile/manifest-verifier-root result)))
    (is (:valid? (ratification/validate-policy acceptance-policy)))
    (is (string? (:profile/root result)))
    (is (:valid? replay))
    (is (false? (:valid? tampered-replay)))
    (is (some #{:acceptance-profile-reconstruction-mismatch}
              (:errors tampered-replay)))
    (is (= :blocked (:profile/status substituted-manifest)))
    (is (nil? (:profile/root substituted-manifest)))
    (is (some #{:independence-assessment-binding-invalid}
              (:profile/errors substituted-manifest)))
    (is (= :blocked (:profile/status ordinary-policy-result)))
    (is (some #{:acceptance-policy-does-not-require-independent-approval}
              (:profile/errors ordinary-policy-result)))
    (testing "verifier adapters must return literal boolean true"
      (let [truthy-manifest-result
            (with-redefs [lifecycle/verify-historical-closure-report
                          (fn [_ _] {:valid? true})]
              (context/derive-independence-aware-acceptance
               (assoc-in inputs
                         [:manifest-verifier-registry manifest-verifier-root]
                         (fn [_] {:valid? "true"
                                  :verifier/root manifest-verifier-root
                                  :manifest/root manifest-root
                                  :manifest/body manifest
                                  :independence-policy/reference independence-reference
                                  :independence-policy/root independence-policy-root
                                  :acceptance-policy/reference acceptance-reference
                                  :acceptance-policy/artifact acceptance-policy}))))
            truthy-assessment-result
            (with-redefs [lifecycle/verify-historical-closure-report
                          (fn [_ _] {:valid? true})]
              (context/derive-independence-aware-acceptance
               (assoc-in inputs
                         [:assessment-verifier-registry assessment-verifier-root]
                         (fn [_] {:valid? 1
                                  :verifier/root assessment-verifier-root
                                  :assessment/root (:assessment/root assessment)
                                  :assessment/body assessment}))))
            truthy-closure-result
            (with-redefs [lifecycle/verify-historical-closure-report
                          (fn [_ _] {:valid? "true"})]
              (context/derive-independence-aware-acceptance inputs))]
        (is (= :blocked (:profile/status truthy-manifest-result)))
        (is (some #{:manifest-not-resolved}
                  (:profile/errors truthy-manifest-result)))
        (is (= :blocked (:profile/status truthy-assessment-result)))
        (is (some #{:independence-assessment-verification-failed}
                  (:profile/errors truthy-assessment-result)))
        (is (= :blocked (:profile/status truthy-closure-result)))
        (is (some #{:historical-closure-not-verified}
                  (:profile/errors truthy-closure-result)))))
    (let [unbound-independence-policy
          (with-redefs [lifecycle/verify-historical-closure-report
                        (fn [_ _] {:valid? true})]
            (context/derive-independence-aware-acceptance
             (assoc-in inputs
                       [:manifest-verifier-registry manifest-verifier-root]
                       (fn [_] {:valid? true
                                :verifier/root manifest-verifier-root
                                :manifest/root manifest-root
                                :manifest/body manifest
                                :acceptance-policy/reference acceptance-reference
                                :acceptance-policy/artifact acceptance-policy}))))]
      (is (= :blocked (:profile/status unbound-independence-policy)))
      (is (some #{:manifest-independence-policy-reference-mismatch}
                (:profile/errors unbound-independence-policy))))
    (testing "the resolver must return the exact manifest body and trusted root"
      (let [unverified (with-redefs [lifecycle/verify-historical-closure-report
                                     (fn [_ _] {:valid? true})]
                         (context/derive-independence-aware-acceptance
                          (assoc-in inputs
                                    [:manifest-verifier-registry manifest-verifier-root]
                                    (fn [_] {:valid? true
                                             :verifier/root manifest-verifier-root
                                             :manifest/root (root 15)
                                             :manifest/body manifest
                                             :independence-policy/reference independence-reference
                                             :independence-policy/root independence-policy-root
                                             :acceptance-policy/reference acceptance-reference
                                             :acceptance-policy/artifact acceptance-policy}))))]
        (is (= :blocked (:profile/status unverified)))
        (is (some #{:manifest-body-or-root-not-verified}
                  (:profile/errors unverified))))
      (let [substituted-body
            (with-redefs [lifecycle/verify-historical-closure-report
                          (fn [_ _] {:valid? true})]
              (context/derive-independence-aware-acceptance
               (assoc-in inputs
                         [:manifest-verifier-registry manifest-verifier-root]
                         (fn [_] {:valid? true
                                  :verifier/root manifest-verifier-root
                                  :manifest/root manifest-root
                                  :manifest/body (assoc manifest :manifest/version 2)
                                  :independence-policy/reference independence-reference
                                  :independence-policy/root independence-policy-root
                                  :acceptance-policy/reference acceptance-reference
                                  :acceptance-policy/artifact acceptance-policy}))))]
        (is (= :blocked (:profile/status substituted-body)))
        (is (some #{:manifest-body-or-root-not-verified}
                  (:profile/errors substituted-body)))))))
