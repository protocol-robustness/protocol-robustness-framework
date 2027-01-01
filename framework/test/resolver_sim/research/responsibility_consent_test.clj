(ns resolver-sim.research.responsibility-consent-test
  "Standalone positive and adversarial coverage for generic responsibility consent."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.assurance.subject-decisions :as sd]
            [resolver-sim.research.responsibility-consent :as consent])
  (:import [java.security KeyPairGenerator]
           [java.util Base64]))

(defn- keypair []
  (.generateKeyPair (KeyPairGenerator/getInstance "Ed25519")))

(defn- public-pem [pair]
  (str "-----BEGIN PUBLIC KEY-----\n"
       (.encodeToString (Base64/getEncoder) (.getEncoded (.getPublic pair)))
       "\n-----END PUBLIC KEY-----\n"))

(defn- fixture []
  (let [reviewer (keypair)
        ratifier (keypair)
        activity-root (sd/root "research-activity.v1" {:activity "review"})
        policy (consent/build-policy
                {:scope "research/challenge-adjudication"
                 :reviewer {:id "reviewer/a" :public-key (public-pem reviewer)}
                 :ratifier {:id "ratifier/a" :public-key (public-pem ratifier)}})
        responsibility (consent/responsibility-from-fields
                        {:activity-root activity-root
                         :policy-root (:artifact/root policy)
                         :principal {:principal/kind :opaque-id :principal/ref "reviewer/a"}
                         :role :reviewer
                         :scope "research/challenge-adjudication"
                         :obligations [:adjudicate-challenge :disclose-conflicts]
                         :valid-from 1000 :valid-until 2000})
        accepted (consent/accept-responsibility
                  {:policy policy :responsibility responsibility
                   :private-key (.getPrivate reviewer) :as-of 1050})
        subjects {(:artifact/root (:subject accepted)) (:subject accepted)}
        decision-state (sd/reconstruct policy
                                       (consent/verifier {:as-of 1050 :scope (:scope policy)})
                                       subjects (:history accepted))]
    {:policy policy :responsibility responsibility
     :consent {:policy policy :history (:history accepted)
               :checkpoint (select-keys decision-state [:history/root :sequence])}}))

(deftest independently-built-consent-is-admitted
  (let [{:keys [consent responsibility]} (fixture)
        result (consent/verify-consent {:consent consent :responsibility responsibility :as-of 1050})]
    (is (= :accepted (:status result)))
    (is (= (:responsibility/root responsibility) (:responsibility/root result)))
    (is (= "reviewer/a" (:authority/id result)))))

(deftest checkpoint-rejects-truncated-consent-history
  (let [{:keys [consent responsibility]} (fixture)
        truncated (assoc consent :checkpoint {:history/root (get-in consent [:checkpoint :history/root])
                                              :sequence 0})
        result (consent/verify-consent {:consent truncated :responsibility responsibility :as-of 1050})]
    (is (= :rejected (:status result)))
    (is (= :checkpoint-mismatch (:reason result)))))

(deftest consent-does-not-transfer-to-another-responsibility
  (let [{:keys [consent responsibility]} (fixture)
        other (consent/responsibility-from-fields
               {:activity-root (:responsibility/activity-root responsibility)
                :policy-root (:responsibility/policy-root responsibility)
                :principal (:responsibility/principal responsibility)
                :role (:responsibility/role responsibility)
                :scope (:responsibility/scope responsibility)
                :obligations (:responsibility/obligations responsibility)
                :valid-from (:responsibility/valid-from responsibility)
                :valid-until 3000})
        result (consent/verify-consent {:consent consent :responsibility other :as-of 1050})]
    (testing "the signed subject commits to the full responsibility"
      (is (= :rejected (:status result))))))

(deftest consent-policy-scope-must-match-responsibility-scope
  (let [{:keys [consent responsibility]} (fixture)
        other (consent/responsibility-from-fields
               {:activity-root (:responsibility/activity-root responsibility)
                :policy-root (:responsibility/policy-root responsibility)
                :principal (:responsibility/principal responsibility)
                :role (:responsibility/role responsibility)
                :scope "research/other"
                :obligations (:responsibility/obligations responsibility)
                :valid-from (:responsibility/valid-from responsibility)
                :valid-until (:responsibility/valid-until responsibility)})
        result (consent/verify-consent {:consent consent :responsibility other :as-of 1050})]
    (is (= :rejected (:status result)))))
