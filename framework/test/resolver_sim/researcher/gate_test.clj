(ns resolver-sim.researcher.gate-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.researcher.fixtures :as fx]
            [resolver-sim.researcher.gate :as gate]
            [resolver-sim.researcher.policy-set :as policy-set]
            [resolver-sim.researcher.verify :as verify]))

;; Artifacts are :draft so the verification report does not replay them; the
;; gate reads their recorded summaries. The summaries are real (memory run,
;; halted run) or hand-built (persisted, signed).

(def ^:private mem
  (fx/artifact-from-run {:id :mem :author "alice" :adapter-id :shared-funds
                         :scenario (fx/shared-capital-scenario) :state :draft}))

(def ^:private halted
  (fx/artifact-from-run {:id :halted :author "alice" :adapter-id :transfer
                         :scenario (fx/broken-transfer-scenario) :state :draft}))

(def ^:private persisted
  (fx/artifact-from-summary {:id :persisted :author "alice"
                             :scenario (fx/shared-capital-scenario) :adapter-id :shared-funds
                             :summary (fx/persisted-signed-summary) :state :draft}))

(defn- report-for [& artifacts]
  (verify/verify-repository (fx/repo {:artifacts (vec artifacts)})))

(def ^:private policy
  (select-keys (policy-set/default-profile)
               [:publication-policy :disclosure-policy :evidence-policy]))

(defn- target [art & {:as attrs}]
  (merge {:artifact (:artifact/root art) :state :candidate :label :candidate/unreplicated
          :disclosure {:class :public} :output-class :primary-evidence :derived-from []}
         attrs))

(defn- reasons
  "Reasons of the requirements that failed."
  [decision]
  (set (keep #(when-not (:ok? %) (:reason %)) (:requirements decision))))

(deftest sanity-report-verifies
  (is (:ok? (report-for mem persisted halted))))

(deftest candidate-permitted-for-memory-unattested-qualified-run
  (let [r (report-for mem)
        d (gate/evaluate-publication r (target mem) policy)]
    (is (true? (:decision/permitted? d)))
    (is (= :candidate (:decision/state d)))
    (is (= 9 (count (:requirements d))))
    (is (every? :ok? (:requirements d)))))

(deftest claim-denied-for-memory-run-as-evidence-insufficient
  (let [r (report-for mem)
        d (gate/evaluate-publication r (target mem :state :claim :label nil) policy)]
    (is (false? (:decision/permitted? d)))
    (is (= #{:evidence-insufficient} (reasons d)))
    (is (nil? (gate/publication-record r d)))))

(deftest claim-permitted-for-persisted-signed-qualified-run
  (let [r (report-for persisted)
        d (gate/evaluate-publication r (target persisted :state :claim :label nil) policy)]
    (is (true? (:decision/permitted? d)))
    (is (some? (gate/publication-record r d)))
    (is (= (:decision/root d) (:decision-root (gate/publication-record r d))))))

(deftest halted-run-denies-claim-and-permits-candidate-only-when-labelled
  (let [r (report-for halted)]
    (testing "claim denied as not qualifiable"
      (let [d (gate/evaluate-publication r (target halted :state :claim :label nil) policy)]
        (is (false? (:decision/permitted? d)))
        (is (contains? (reasons d) :not-qualifiable))))
    (testing "candidate permitted only with the not-qualified label"
      (let [d (gate/evaluate-publication
               r (target halted :qualification-label :candidate/not-qualified) policy)]
        (is (true? (:decision/permitted? d)))))
    (testing "without the label it is unlabelled"
      (let [d (gate/evaluate-publication r (target halted) policy)]
        (is (false? (:decision/permitted? d)))
        (is (contains? (reasons d) :candidate-unlabelled))))))

(deftest stale-or-tampered-report-fails-verification
  (let [r (report-for mem)]
    (testing "a report whose content was changed without re-rooting"
      (let [tampered (assoc-in r [:artifacts (:artifact/root mem) :qualification] :not-evaluated)
            d (gate/evaluate-publication tampered (target mem) policy)]
        (is (contains? (reasons d) :verification-failed))))
    (testing "a report whose verification failed"
      (let [bad (verify/verify-repository (assoc-in (fx/repo {:artifacts [mem]})
                                                    [:relationships :declared?] false))
            d (gate/evaluate-publication bad (target mem) policy)]
        (is (false? (:decision/permitted? d)))
        (is (contains? (reasons d) :verification-failed))))))

(deftest unresolved-pins-fail-the-pin-requirement
  (let [bad (verify/verify-repository (update (fx/repo {:artifacts [mem]}) :pins dissoc :simulator))
        d (gate/evaluate-publication bad (target mem) policy)]
    (is (contains? (reasons d) :pin-unresolved))))

(deftest nil-state-is-unlabelled
  (let [r (report-for mem)
        d (gate/evaluate-publication r (target mem :state nil) policy)]
    (is (false? (:decision/permitted? d)))
    (is (= [{:n 0 :ok? false :reason :state-unlabelled}] (:requirements d)))))

(deftest uncited-derived-output-is-refused
  (let [r (report-for mem)
        d (gate/evaluate-publication r (target mem :output-class :derived :derived-from []) policy)]
    (is (contains? (reasons d) :derived-uncited))))

(deftest restricted-disclosure-needs-redaction-map-and-examiner-access
  (let [r (report-for mem)]
    (is (contains? (reasons (gate/evaluate-publication
                             r (target mem :disclosure {:class :restricted-to-examiners}) policy))
                   :disclosure-violation))
    (is (contains? (reasons (gate/evaluate-publication
                             r (target mem :disclosure {:class :restricted-to-examiners
                                                        :redaction-map-root "sha256:x"
                                                        :examiner-access? false}) policy))
                   :disclosure-violation))
    (is (true? (:decision/permitted?
                (gate/evaluate-publication
                 r (target mem :disclosure {:class :restricted-to-examiners
                                            :redaction-map-root "sha256:x"
                                            :examiner-access? true}) policy))))))

(deftest publication-record-is-nil-when-denied
  (let [r (report-for mem)
        d (gate/evaluate-publication r (target mem :state :claim :label nil) policy)]
    (is (nil? (gate/publication-record r d)))))

(deftest gate-decisions-are-deterministic
  (let [r (report-for mem)
        a (gate/evaluate-publication r (target mem) policy)
        b (gate/evaluate-publication r (target mem) policy)]
    (is (= (:decision/root a) (:decision/root b)))))

(deftest claim-needs-persistence-independently-of-attestation
  (let [unattested-persisted
        (fx/artifact-from-summary
         {:id :pu :author "alice" :scenario (fx/shared-capital-scenario) :adapter-id :shared-funds
          :summary (assoc (fx/persisted-signed-summary) :attestation :unattested) :state :draft})
        r (report-for unattested-persisted)
        d (gate/evaluate-publication r (target unattested-persisted :state :claim :label nil) policy)]
    (is (= #{:evidence-insufficient} (reasons d)))))

(deftest claim-needs-attestation-independently-of-persistence
  (let [signed-memory
        (fx/artifact-from-summary
         {:id :ms :author "alice" :scenario (fx/shared-capital-scenario) :adapter-id :shared-funds
          :summary (assoc (fx/persisted-signed-summary) :persistence :memory) :state :draft})
        r (report-for signed-memory)
        d (gate/evaluate-publication r (target signed-memory :state :claim :label nil) policy)]
    (is (= #{:evidence-insufficient} (reasons d)))))

(deftest candidate-label-must-be-the-unreplicated-candidate-label
  (let [r (report-for mem)]
    (is (= #{:candidate-unlabelled}
           (reasons (gate/evaluate-publication r (target mem :label :claim/signed) policy))))
    (is (= #{:candidate-unlabelled}
           (reasons (gate/evaluate-publication r (target mem :label nil) policy))))))
