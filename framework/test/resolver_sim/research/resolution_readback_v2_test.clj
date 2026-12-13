(ns resolver-sim.research.resolution-readback-v2-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as reference]
            [resolver-sim.research.resolution-readback-v2 :as readback]))

(defn- root [v]
  (reference/sha256-ref (canonical/domain-hash "RLC_READBACK_TEST" v)))

(defn- passing-verdicts [overrides]
  (merge (zipmap readback/required-sub-verdicts (repeat :pass)) overrides))

(defn- fixture-registry [trust-root verifier-root expected-evidence]
  {verifier-root
   {:trust/root trust-root
    :verifier/root verifier-root
    :verify (fn [{:keys [view evidence-bundle]}]
              (let [evidence-valid? (= expected-evidence evidence-bundle)
                    closure-status (:view/closure-status view)
                    applicability-status (:view/applicability-status view)]
                {:result/view-root (:view/root view)
                 :result/trust-root trust-root
                 :result/verifier-root verifier-root
                 :result/sub-verdicts
                 (passing-verdicts
                  {:structure (if evidence-valid? :pass :not-established)
                   :authority (if evidence-valid? :pass :not-established)
                   :history-completeness (if evidence-valid? :pass :not-established)
                   :disposition-coverage (if evidence-valid? :pass :not-established)
                   :remediation (if evidence-valid? :not-applicable :not-established)
                   :ratification (if evidence-valid? :pass :not-established)
                   :method-provenance (if evidence-valid? :pass :not-established)
                   :historical-closure
                   (if (and evidence-valid?
                            (contains? #{:historically-closed
                                         :historically-closed-with-accepted-exceptions}
                                       closure-status))
                     :pass :fail)
                   :current-applicability
                   (if (and evidence-valid? (= :current-observed applicability-status))
                     :pass :fail)})}))}})

(deftest historical-closure-and-current-applicability-are-separate
  (let [trust-root (root :trust)
        verifier-root (root :verifier)
        evidence-bundle {:bundle/root (root :bundle)}
        registry (fixture-registry trust-root verifier-root evidence-bundle)
        view (readback/build-view
              {:subject-root (root :subject) :claim-root (root :claim)
               :policy-root (root :policy)
               :scope-root (root :scope) :cutoff-root (root :cutoff)
               :method-root (root :method) :source-roots [(root :source)]
               :challenge-total 2
               :disposition-counts {:upheld 1 :dismissed 1}
               :closure-status :historically-closed :closure-root (root :closure)
               :outstanding-roots [] :exception-roots [] :remediation-roots []
               :vote-roots [(root :vote)]
               :dissent-roots [(root :dissent)]
               :applicability-status :expired :applicability-root (root :applicability)
               :as-of "2026-12-03T00:00:00Z"
               :observation-observed-at-epoch-seconds 1796252400
               :limitations ["historical only"]})
        receipt (readback/build-receipt
                 {:view view :evidence-bundle evidence-bundle
                  :verifier-registry registry :trusted-trust-root trust-root
                  :trusted-verifier-root verifier-root})
        current-view
        (let [body (-> view
                       (assoc :view/applicability-status :current-observed
                              :view/root nil))]
          (assoc body :view/root (readback/view-root body)))
        current-receipt
        (readback/build-receipt
         {:view current-view :evidence-bundle evidence-bundle
          :verifier-registry registry :trusted-trust-root trust-root
          :trusted-verifier-root verifier-root})
        exception-closure-without-root
        (-> view
            (assoc :view/closure-status :historically-closed-with-accepted-exceptions
                   :view/root nil))
        exception-closure-without-root
        (assoc exception-closure-without-root :view/root
               (readback/view-root exception-closure-without-root))
        plain-closure-with-exception-root
        (-> view
            (assoc :view/exception-roots [(root :unexpected-exception)]
                   :view/root nil))
        plain-closure-with-exception-root
        (assoc plain-closure-with-exception-root :view/root
               (readback/view-root plain-closure-with-exception-root))]
    (is (:valid? (readback/validate-view view)))
    (is (= "sha256:df70496823e253039c913ed3428f0701d318ead562b4273511fe58bf3b7729f3"
           (:view/root view)) "V2 canonical view golden root")
    (is (= 2 (:view/challenge-total view)))
    (is (= 0 (:view/undisposed-count view)))
    (is (= 1 (:view/eligible-vote-count view)))
    (is (= 1 (:view/dissent-count view)))
    (is (= 3600 (:view/observation-age-seconds view)))
    (is (= :historically-closed (:view/closure-status view)))
    (is (= :expired (:view/applicability-status view)))
    (is (some #{:exception-closure-requires-exception-roots}
              (:errors (readback/validate-view exception-closure-without-root))))
    (is (some #{:ordinary-closure-cannot-carry-accepted-exception-roots}
              (:errors (readback/validate-view plain-closure-with-exception-root))))
    (testing "re-rooting cannot hide inconsistent readback totals or observation age"
      (let [bad-counts (-> view
                           (assoc-in [:view/disposition-counts :dismissed] 2)
                           (assoc :view/undisposed-count 0 :view/root nil))
            bad-counts (assoc bad-counts :view/root (readback/view-root bad-counts))
            bad-age (-> view (assoc :view/observation-age-seconds 3599 :view/root nil))
            bad-age (assoc bad-age :view/root (readback/view-root bad-age))
            bad-closed (-> view
                           (assoc :view/undisposed-count 1
                                  :view/outstanding-roots [(root :blocker)]
                                  :view/root nil))
            bad-closed (assoc bad-closed :view/root (readback/view-root bad-closed))]
        (is (some #{:disposition-counts-exceed-challenge-total}
                  (:errors (readback/validate-view bad-counts))))
        (is (some #{:observation-age-mismatch}
                  (:errors (readback/validate-view bad-age))))
        (is (some #{:closed-view-has-outstanding-items}
                  (:errors (readback/validate-view bad-closed))))))
    (is (= :not-established (:receipt/status receipt)))
    (is (= "sha256:5be16236d8b59fb7689e2ba05f33f167487ef93b3b07dcd462f943abe801d2d3"
           (:receipt/root receipt))
        "receipt root matches the independent Python canonical encoder")
    (is (= :pass (:receipt/status current-receipt))
        "a closed history with preserved dissent can be read back when applicability is current")
    (is (:valid? (readback/verify-receipt
                  current-receipt current-view evidence-bundle registry
                  trust-root verifier-root)))
    (is (false? (:receipt/authority? receipt)))
    (is (:valid? (readback/validate-receipt receipt)))
    (is (= :not-established
           (:receipt/status
            (readback/build-receipt
             {:view view :evidence-bundle {:bundle/root (root :wrong-bundle)}
              :verifier-registry registry :trusted-trust-root trust-root
              :trusted-verifier-root verifier-root}))))
    (is (= :trusted-verifier-replay-failed
           (first (:errors (readback/verify-receipt
                            receipt view evidence-bundle registry
                            (root :substituted-trust) verifier-root))))
        "a substituted trusted root cannot authenticate the configured verifier")
    (testing "re-rooting producer verdicts does not replace verifier replay"
      (let [forged (-> receipt
                       (assoc :receipt/sub-verdicts (into (sorted-map)
                                                          (passing-verdicts {}))
                              :receipt/status :pass)
                       (assoc :receipt/root nil))
            forged (assoc forged :receipt/root (readback/receipt-root forged))
            replay (readback/verify-receipt forged view evidence-bundle registry
                                            trust-root verifier-root)]
        (is (:valid? (readback/validate-receipt forged))
            "a self-rooted receipt may be structurally valid")
        (is (false? (:valid? replay)))
        (is (some #{:receipt-verdicts-do-not-match-replay} (:errors replay)))))
    (testing "blocked history cannot be upgraded by an internally consistent producer receipt"
      (let [blocked-view (-> view
                             (assoc :view/closure-status :blocked
                                    :view/applicability-status :current-observed)
                             (assoc :view/root nil))
            blocked-view (assoc blocked-view :view/root (readback/view-root blocked-view))
            blocked-receipt (readback/build-receipt
                             {:view blocked-view :evidence-bundle evidence-bundle
                              :verifier-registry registry :trusted-trust-root trust-root
                              :trusted-verifier-root verifier-root})
            forged (-> blocked-receipt
                       (assoc :receipt/sub-verdicts (into (sorted-map)
                                                          (passing-verdicts {}))
                              :receipt/status :pass)
                       (assoc :receipt/root nil))
            forged (assoc forged :receipt/root (readback/receipt-root forged))
            replay (readback/verify-receipt forged blocked-view evidence-bundle registry
                                            trust-root verifier-root)]
        (is (= :not-established (:receipt/status blocked-receipt)))
        (is (:valid? (readback/validate-receipt forged)))
        (is (false? (:valid? replay)))
        (is (some #{:receipt-verdicts-do-not-match-replay} (:errors replay)))))
    (testing "the builder cannot be handed producer-supplied verdicts"
      (is (thrown? clojure.lang.ExceptionInfo
                   (readback/build-receipt
                    {:view view :trust-root trust-root :verifier-root verifier-root
                     :sub-verdicts (passing-verdicts {})}))))))

(deftest receipt-replay-requires-the-exact-retained-evidence-bundle
  (let [trust-root (root :trust)
        verifier-root (root :verifier)
        evidence {:manifest/root (root :manifest)}
        view (readback/build-view
              {:subject-root (root :subject) :claim-root (root :claim)
               :policy-root (root :policy)
               :scope-root (root :scope) :cutoff-root (root :cutoff)
               :method-root (root :method) :source-roots [(root :source)]
               :challenge-total 1 :disposition-counts {:dismissed 1}
               :closure-status :historically-closed :closure-root (root :closure)
               :outstanding-roots [] :exception-roots [] :remediation-roots []
               :vote-roots [] :dissent-roots []
               :applicability-status :current-observed
               :applicability-root (root :applicability)
               :as-of "2026-12-03T00:00:00Z"
               :observation-observed-at-epoch-seconds 1796255990
               :limitations []})
        registry (fixture-registry trust-root verifier-root evidence)
        receipt (readback/build-receipt
                 {:view view :evidence-bundle evidence :verifier-registry registry
                  :trusted-trust-root trust-root :trusted-verifier-root verifier-root})]
    (is (= :pass (:receipt/status receipt)))
    (is (:valid? (readback/verify-receipt receipt view evidence registry
                                          trust-root verifier-root)))
    (is (false? (:valid? (readback/verify-receipt
                          receipt view {:manifest/root (root :substituted)} registry
                          trust-root verifier-root))))))

(deftest view-v2-covers-accepted-exception-stale-applicability-and-tampering
  (let [trust-root (root :trust)
        verifier-root (root :verifier)
        evidence {:manifest/root (root :manifest)}
        view (readback/build-view
              {:subject-root (root :subject) :claim-root (root :claim)
               :policy-root (root :policy) :scope-root (root :scope)
               :cutoff-root (root :cutoff) :method-root (root :method)
               :source-roots [(root :source)] :challenge-total 1
               :disposition-counts {:dismissed 1}
               :closure-status :historically-closed-with-accepted-exceptions
               :closure-root (root :closure) :outstanding-roots []
               :exception-roots [(root :accepted-exception)]
               :remediation-roots [] :vote-roots [(root :eligible-vote)]
               :dissent-roots [] :applicability-status :stale-or-unknown
               :applicability-root (root :stale-applicability)
               :as-of "2026-12-03T00:00:00Z"
               :observation-observed-at-epoch-seconds nil
               :limitations ["latest observation not established"]})
        registry (fixture-registry trust-root verifier-root evidence)
        receipt (readback/build-receipt
                 {:view view :evidence-bundle evidence :verifier-registry registry
                  :trusted-trust-root trust-root :trusted-verifier-root verifier-root})
        current-exception-view
        (let [body (-> view
                       (assoc :view/applicability-status :current-observed
                              :view/observation-observed-at-epoch-seconds 1796255990
                              :view/observation-age-seconds 10
                              :view/root nil))]
          (assoc body :view/root (readback/view-root body)))
        current-exception-receipt
        (readback/build-receipt
         {:view current-exception-view :evidence-bundle evidence
          :verifier-registry registry :trusted-trust-root trust-root
          :trusted-verifier-root verifier-root})
        tampered (assoc view :view/root (root :tampered-view))]
    (is (:valid? (readback/validate-view view)))
    (is (= :historically-closed-with-accepted-exceptions (:view/closure-status view)))
    (is (nil? (:view/observation-age-seconds view)))
    (is (= :not-established (:receipt/status receipt))
        "accepted-exception closure does not turn stale applicability into current applicability")
    (is (= :pass (:receipt/status current-exception-receipt)))
    (is (:valid? (readback/verify-receipt
                  current-exception-receipt current-exception-view evidence registry
                  trust-root verifier-root)))
    (is (some #{:root-mismatch} (:errors (readback/validate-view tampered))))))
