(ns resolver-sim.research.responsibility-consent-test
  "Positive and adversarial coverage for canonical responsibility consent. The
   positive fixture is the regenerated EAS-08 consent; every negative case
   derives from it by one controlled change."
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.assurance.subject-decisions :as sd]
            [resolver-sim.benchmark.signing :as signing]
            [resolver-sim.research.interactions :as interactions]
            [resolver-sim.research.responsibility-consent :as consent]))

(def ^:private scenario-path "examples/researcher-incentive/eas-08/withdrawal-challenge-run.edn")
(def ^:private private-key-path "framework/test/fixtures/signing-keys/test-researcher-signing-key")

(defn- recorded [] (get-in (edn/read-string (slurp scenario-path))
                           [:protocol-params :responsibility-consent]))

(defn- private-key [] (signing/load-private-key! private-key-path nil))

(defn- responsibility-fields [recorded-consent]
  (let [r (:responsibility recorded-consent)]
    {:activity-root (:responsibility/activity-root r)
     :policy-root (:responsibility/policy-root r)
     :principal (:responsibility/principal r)
     :role (:responsibility/role r)
     :scope (:responsibility/scope r)
     :obligations (:responsibility/obligations r)
     :valid-from (:responsibility/valid-from r)
     :valid-until (:responsibility/valid-until r)
     :predecessor-root (:responsibility/predecessor-root r)}))

(defn- positive-responsibility []
  (consent/responsibility-from-fields (responsibility-fields (recorded))))

(defn- verify [consent-map responsibility]
  (consent/verify-consent {:consent consent-map :responsibility responsibility :as-of 1050}))

(deftest recorded-consent-reproduces-policy-responsibility-and-subject-roots
  (let [c (recorded)
        policy (consent/build-policy {:scope (get-in c [:policy :scope])
                                      :reviewer (select-keys (get-in c [:policy :reviewer]) [:id :public-key])
                                      :ratifier (select-keys (get-in c [:policy :ratifier]) [:id :public-key])})
        responsibility (positive-responsibility)
        subject (interactions/responsibility-subject responsibility)]
    (testing "the pinned policy reproduces from its declared inputs"
      (is (= (get-in c [:policy :artifact/root]) (:artifact/root policy))))
    (testing "the responsibility is rebuilt canonically from its declared fields"
      (is (= (get-in c [:responsibility :responsibility/root]) (:responsibility/root responsibility))))
    (testing "the subject root reproduces and matches the recorded history"
      (is (= (get-in c [:history 0 :subject/root]) (:artifact/root subject))))))

(deftest regenerated-positive-consent-is-admitted-through-canonical-replay
  (let [c (recorded)
        result (verify c (positive-responsibility))]
    (is (= :accepted (:status result)))
    (is (= 1 (:history/sequence result)))
    (is (= (get-in c [:history 0 :artifact/root]) (:decision/root result)))
    (is (= "principal/d" (:authority/id result)))))

(deftest authentic-signature-over-an-incorrect-subject-is-rejected
  (let [c (recorded)
        responsibility (positive-responsibility)
        ;; A different but still eligible responsibility: same principal and
        ;; obligations, a different validity end. It is authentically accepted,
        ;; so its signature is real while its subject is not the one under review.
        other (interactions/build-responsibility
               (assoc (responsibility-fields c)
                      :valid-until 3000))
        policy (consent/build-policy {:scope (get-in c [:policy :scope])
                                      :reviewer (select-keys (get-in c [:policy :reviewer]) [:id :public-key])
                                      :ratifier (select-keys (get-in c [:policy :ratifier]) [:id :public-key])})
        {:keys [history]} (consent/accept-responsibility
                           {:policy policy :responsibility other
                            :private-key (private-key) :as-of 1050})
        subject-of-other (interactions/responsibility-subject other)
        forged-checkpoint (let [state (sd/reconstruct consent/signature-operations policy
                                                      (consent/verifier {:as-of 1050 :scope (:scope policy)})
                                                      {(:artifact/root subject-of-other) subject-of-other}
                                                      history)]
                            (select-keys state [:history/root :sequence]))
        result (verify {:policy policy :history history :checkpoint forged-checkpoint}
                       responsibility)]
    (is (= :rejected (:status result)))
    (is (= :subject-scope-or-identity-mismatch (:reason result))
        "the signed subject root names a different responsibility than the one under review")))

(deftest consent_reused_against_another_responsibility_is_rejected
  (let [c (recorded)
        original (positive-responsibility)
        other-activity (interactions/build-responsibility
                        (assoc (responsibility-fields c)
                               :activity-root (:responsibility/root original)))
        result (verify c other-activity)]
    (is (= :rejected (:status result)))))

(deftest truncated-history-is-rejected-by-the-trusted-checkpoint
  (let [c (recorded)
        truncated (assoc c :checkpoint {:history/root (get-in c [:checkpoint :history/root])
                                        :sequence 0})
        result (verify truncated (positive-responsibility))]
    (is (= :rejected (:status result)))
    (is (= :checkpoint-mismatch (:reason result)))))

(deftest missing-or-empty-consent-is-rejected
  (is (= :rejected (:status (verify nil (positive-responsibility)))))
  (is (= :rejected (:status (verify (assoc (recorded) :history []) (positive-responsibility))))))

(deftest tampered-policy-root-is-not-reproduced
  (let [c (recorded)
        tampered (assoc-in c [:policy :artifact/root] (str "sha256:" (apply str (repeat 64 "e"))))
        result (verify tampered (positive-responsibility))]
    (is (= :rejected (:status result)))
    (is (= :policy-root-not-reproduced (:reason result)))))

(deftest signature-by-a-different-authority-is-rejected
  (let [c (recorded)
        tampered (update-in c [:history 0 :authority/id] (constantly "principal/c"))
        result (verify tampered (positive-responsibility))]
    (is (= :rejected (:status result)))))

(deftest responsibility-outside-its-validity-window-is-not-eligible
  (let [c (recorded)
        result (consent/verify-consent {:consent c :responsibility (positive-responsibility)
                                        :as-of 2500})]
    (is (= :rejected (:status result)))))
