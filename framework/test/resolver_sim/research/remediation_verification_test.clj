(ns resolver-sim.research.remediation-verification-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as reference]
            [resolver-sim.research.remediation-verification :as remediation]))

(defn- root [x]
  (reference/sha256-ref (canonical/domain-hash "RLC_REMEDIATION_TEST" x)))

(deftest remediation-needs-a-pinned-independent-replay
  (let [method (root :method)
        verifier-root (root :verifier)
        evidence {:sample :bounded-remediation-input}
        evidence-root (remediation/evidence-content-root evidence)
        base {:outcome-kind :corrective-change
              :target-root (root :target)
              :challenge-root (root :challenge)
              :disposition-root (root :disposition)
              :prior-revision-root (root :before)
              :successor-revision-root (root :after)
              :method-root method
              :evidence-root evidence-root
              :evidence evidence
              :expected-effect {:effect/kind :corrective-change :fixed? true}
              :claimed-observed-effect {:fixed? false}
              :verifier-root verifier-root
              :limitations ["fixture only"]}
        verifier {:method-root method :verifier-root verifier-root
                  :verify (fn [evidence]
                            (when (= {:sample :bounded-remediation-input} evidence)
                              {:effect/kind :corrective-change :fixed? true}))}
        result (remediation/verify-remediation
                (assoc base :verifier-registry {verifier-root verifier}))]
    (is (:valid? result))
    (is (= :verified (:status result)))
    (is (= (get-in result [:artifact :remediation/expected-effect-root])
           (get-in result [:artifact :remediation/observed-effect-root])))
    (is (:valid? (remediation/validate-artifact (:artifact result))))
    (is (:valid? (remediation/verify-artifact
                  (:artifact result) evidence {verifier-root verifier})))
    (is (false? (:valid? (remediation/verify-artifact
                          (:artifact result) {:substituted true}
                          {verifier-root verifier}))))
    (testing "untrusted verifier identity cannot self-assert success"
      (let [bad (remediation/verify-remediation
                 (assoc base :verifier-registry {}))]
        (is (false? (:valid? bad)))
        (is (= :not-comparable (:status bad)))
        (is (= [:untrusted-or-mismatched-verifier] (:errors bad)))))
    (testing "a verifier that reproduces a different effect fails"
      (let [mismatch (remediation/verify-remediation
                      (assoc base :expected-effect {:effect/kind :corrective-change :fixed? false}
                             :verifier-registry {verifier-root verifier}))]
        (is (false? (:valid? mismatch)))
        (is (= :failed (:status mismatch)))
        (testing "a faithfully persisted failed result is not accepted as remediation"
          (let [replay (remediation/verify-artifact
                        (:artifact mismatch) evidence {verifier-root verifier})]
            (is (false? (:valid? replay)))
            (is (= :failed (:status replay)))
            (is (some #{:independent-remediation-replay-failed}
                      (:errors replay)))))))
    (testing "a missing expected effect cannot be verified vacuously"
      (let [missing (remediation/verify-remediation
                     (assoc base :expected-effect nil
                            :verifier-registry {verifier-root verifier}))]
        (is (false? (:valid? missing)))
        (is (= :not-comparable (:status missing)))
        (is (nil? (get-in missing [:artifact :remediation/expected-effect-root])))))
    (testing "a nil replay result cannot satisfy an expected effect"
      (let [nil-verifier (assoc verifier :verify (constantly nil))
            missing-result (remediation/verify-remediation
                            (assoc base :verifier-registry {verifier-root nil-verifier}))]
        (is (false? (:valid? missing-result)))
        (is (= :failed (:status missing-result)))
        (is (nil? (get-in missing-result [:artifact :remediation/observed-effect-root])))))
    (testing "nil evidence cannot be promoted by a verifier that returns a green effect"
      (let [green-verifier (assoc verifier :verify (constantly {:fixed? true}))
            missing-evidence (remediation/verify-remediation
                              (assoc base :evidence nil
                                     :evidence-root (remediation/evidence-content-root nil)
                                     :verifier-registry {verifier-root green-verifier}))]
        (is (false? (:valid? missing-evidence)))
        (is (= :not-comparable (:status missing-evidence)))
        (is (not (:valid? (remediation/verify-artifact
                           (:artifact missing-evidence) nil
                           {verifier-root green-verifier}))))))
    (testing "a persisted green label with missing effect commitments is rejected"
      (let [missing (remediation/verify-remediation
                     (assoc base :expected-effect nil
                            :verifier-registry {verifier-root verifier}))
            forged (-> (:artifact missing)
                       (assoc :remediation/status :verified)
                       (assoc :remediation/root nil))
            forged (assoc forged :remediation/root (remediation/artifact-root forged))]
        (is (false? (:valid? (remediation/validate-artifact forged))))
        (is (some #{:verified-effect-roots-required}
                  (:errors (remediation/validate-artifact forged))))))
    (testing "a nil effect cannot be replayed as a committed expected effect"
      (let [nil-verifier (assoc verifier :verify (constantly nil))
            nil-effect-root (reference/sha256-ref
                             (canonical/domain-hash
                              "PRF_RESEARCH_REMEDIATION_EFFECT_V1" nil))
            forged (-> (:artifact result)
                       (assoc :remediation/expected-effect-root nil-effect-root
                              :remediation/observed-effect-root nil-effect-root
                              :remediation/status :verified
                              :remediation/root nil))
            forged (assoc forged :remediation/root (remediation/artifact-root forged))
            replay (remediation/verify-artifact
                    forged evidence {verifier-root nil-verifier})]
        (is (:valid? (remediation/validate-artifact forged)))
        (is (false? (:valid? replay)))
        (is (= :failed (:status replay)))))))

(deftest claim-scope-withdrawal-is-a-distinct-replayed-outcome
  (let [method (root :withdrawal-method)
        verifier-root (root :withdrawal-verifier)
        withdrawn (root :withdrawn-scope)
        retained (root :retained-scope)
        evidence {:prior-claim (root :prior-claim)
                  :successor-claim (root :successor-claim)}
        effect {:effect/kind :claim-scope-withdrawal
                :effect/withdrawn-scope-roots [withdrawn]
                :effect/retained-scope-roots [retained]}
        verifier {:method-root method :verifier-root verifier-root
                  :verify (fn [_] effect)}
        inputs {:outcome-kind :claim-scope-withdrawal
                :target-root (root :target) :challenge-root (root :challenge)
                :disposition-root (root :disposition)
                :prior-revision-root (root :prior-claim)
                :successor-revision-root (root :successor-claim)
                :method-root method :evidence-root (remediation/evidence-content-root evidence)
                :evidence evidence :expected-effect effect
                :verifier-root verifier-root :verifier-registry {verifier-root verifier}
                :limitations ["fixture only"]}
        result (remediation/verify-remediation inputs)]
    (is (:valid? result))
    (is (= :claim-scope-withdrawal
           (get-in result [:artifact :remediation/outcome-kind])))
    (is (:valid? (remediation/verify-artifact
                  (:artifact result) evidence {verifier-root verifier})))
    (testing "a correction effect cannot be labeled as claim-scope withdrawal"
      (let [mismatch (remediation/verify-remediation
                      (assoc inputs :expected-effect
                             {:effect/kind :corrective-change :fixed? true}))]
        (is (false? (:valid? mismatch)))
        (is (= :not-comparable (:status mismatch)))))
    (testing "withdrawn and retained scope roots must be disjoint"
      (let [overlap (assoc effect :effect/retained-scope-roots [withdrawn])
            overlap-result (remediation/verify-remediation
                            (assoc inputs :expected-effect overlap
                                   :verifier-registry
                                   {verifier-root (assoc verifier :verify (constantly overlap))}))]
        (is (false? (:valid? overlap-result)))
        (is (= :not-comparable (:status overlap-result)))))))

(deftest remediation-claim-scope-withdrawal-canonical-root-vector
  (let [withdrawn (root :withdrawn-scope)
        retained (root :retained-scope)
        effect {:effect/kind :claim-scope-withdrawal
                :effect/withdrawn-scope-roots [withdrawn]
                :effect/retained-scope-roots [retained]}
        effect-root (reference/sha256-ref
                     (canonical/domain-hash "PRF_RESEARCH_REMEDIATION_EFFECT_V1" effect))
        evidence {:sample :scope-withdrawal}
        body {:schema/version remediation/schema
              :remediation/outcome-kind :claim-scope-withdrawal
              :remediation/target-root (root :target)
              :remediation/challenge-root (root :challenge)
              :remediation/disposition-root (root :disposition)
              :remediation/prior-revision-root (root :prior)
              :remediation/successor-revision-root (root :successor)
              :remediation/method-root (root :method)
              :remediation/evidence-root (remediation/evidence-content-root evidence)
              :remediation/expected-effect-root effect-root
              :remediation/observed-effect-root effect-root
              :remediation/verifier-root (root :verifier)
              :remediation/status :verified
              :remediation/limitations ["cross-language vector"]}]
    (is (= "sha256:81cc83c0589097cddd12ffd9e3adc877688378ce339520c586922fa9c92afbb1"
           effect-root))
    (is (= "sha256:b482120946458ca8e6725ae33ef6342b6fceb8b8dd00847684f7587b6fa653d0"
           (remediation/artifact-root body)))))
