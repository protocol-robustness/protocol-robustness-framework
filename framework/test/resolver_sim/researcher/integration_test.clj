(ns resolver-sim.researcher.integration-test
  "RR-M0 end to end: real simulate runs through verification and the gate."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.researcher.evidence :as evidence]
            [resolver-sim.researcher.fixtures :as fx]
            [resolver-sim.researcher.gate :as gate]
            [resolver-sim.researcher.policy-set :as policy-set]
            [resolver-sim.researcher.verify :as verify]))

(def ^:private policy
  (select-keys (policy-set/default-profile)
               [:publication-policy :disclosure-policy :evidence-policy]))

(defn- candidate-target [artifact]
  {:artifact (:artifact/root artifact) :state :candidate
   :label :candidate/unreplicated :disclosure {:class :public}
   :output-class :primary-evidence :derived-from []})

(deftest shared-capital-run-verifies-and-replays
  (let [repo (fx/repo {})
        report (verify/verify-repository repo)]
    (is (:ok? report))
    (is (= :passed (:result (first (filter #(= :artifact-replay (:check %)) (:checks report))))))))

(deftest candidate-permitted-and-claim-denied-for-the-real-run
  (let [repo (fx/repo {})
        report (verify/verify-repository repo)
        artifact (first (:artifacts repo))
        candidate (gate/evaluate-publication report (candidate-target artifact) policy)
        claim (gate/evaluate-publication report (assoc (candidate-target artifact)
                                                       :state :claim :label nil) policy)]
    (is (true? (:decision/permitted? candidate)))
    (is (false? (:decision/permitted? claim)))
    (is (some #(= :evidence-insufficient (:reason %)) (:requirements claim)))))

(deftest halted-scenario-reports-halted-and-not-qualified
  (let [artifact (fx/artifact-from-run {:id :halted :author "alice" :adapter-id :transfer
                                        :scenario (fx/broken-transfer-scenario)
                                        :state :candidate})
        repo (fx/repo {:artifacts [artifact]})
        report (verify/verify-repository repo)
        summary (get-in report [:artifacts (:artifact/root artifact)])]
    (is (:ok? report))
    (is (= :halted (:execution-status summary)))
    (is (not= :qualified (:qualification summary)))))

(deftest identical-inputs-give-identical-roots
  (let [a (verify/verify-repository (fx/repo {}))
        b (verify/verify-repository (fx/repo {}))
        artifact (first (:artifacts (fx/repo {})))
        da (gate/evaluate-publication a (candidate-target artifact) policy)
        db (gate/evaluate-publication b (candidate-target artifact) policy)]
    (is (= (:report/root a) (:report/root b)))
    (is (= (:decision/root da) (:decision/root db)))))

(deftest recorded-summary-is-the-simulate-summary
  (let [artifact (first (:artifacts (fx/repo {})))]
    (testing "replay of the recorded artifact reproduces its summary root"
      (is (= (evidence/summary-root (:artifact/run-summary artifact))
             (evidence/summary-root (evidence/replay artifact fx/adapters)))))))
