(ns resolver-sim.researcher.verify-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.researcher.checkpoint :as checkpoint]
            [resolver-sim.researcher.evidence :as evidence]
            [resolver-sim.researcher.fixtures :as fx]
            [resolver-sim.researcher.verify :as verify]))

(defn- failing-checks [report]
  (set (map :check (remove #(= :passed (:result %)) (:checks report)))))

(deftest fully-valid-repository-verifies
  (let [report (verify/verify-repository (fx/repo {}))]
    (is (:ok? report))
    (is (= 8 (count (:checks report))))
    (is (= ["researcher-verification-report.v1"] [(:report/schema report)]))
    (is (= [:policy-set :manifest :pins :relations :artifact-replay
            :checkpoints :relationships :publication-history]
           (map :check (:checks report))))))

(deftest policy-set-check-fails-on-root-pin
  (let [r (verify/verify-repository
           (assoc-in (fx/repo {}) [:pins :policy-set-root] "bad"))]
    (is (= #{:policy-set} (failing-checks r)))))

(deftest manifest-check-fails-on-root-pin
  (let [r (verify/verify-repository
           (assoc-in (fx/repo {}) [:pins :manifest-root] "sha256:bad"))]
    (is (= #{:manifest} (failing-checks r)))))

(deftest pins-check-fails-on-unresolved-pin
  (let [r (verify/verify-repository (update (fx/repo {}) :pins dissoc :simulator))]
    (is (= #{:pins} (failing-checks r)))))

(deftest relations-check-fails-on-dangling-relation
  (let [repo (fx/repo {})
        repo (assoc-in repo [:records :replications] [{:artifact "x" :replicates "y"}])
        r (verify/verify-repository repo)]
    (is (= #{:relations} (failing-checks r)))))

(deftest artifact-replay-fails-on-tampered-summary
  (let [base (fx/repo {})
        tampered (assoc-in base [:artifacts 0 :artifact/run-summary :qualification] :not-evaluated)
        r (verify/verify-repository tampered)]
    (is (= #{:artifact-replay} (failing-checks r)))))

(deftest artifact-replay-fails-on-halted-run-marked-qualified
  (let [halted (fx/artifact-from-run {:id :h :author "a" :adapter-id :transfer
                                      :scenario (fx/broken-transfer-scenario)
                                      :state :candidate})
        base (fx/repo {:artifacts [halted]})
        r (verify/verify-repository
           (assoc-in base [:artifacts 0 :artifact/run-summary :qualification] :qualified))
        errors (:errors (first (filter #(= :artifact-replay (:check %)) (:checks r))))]
    (is (= :halted (get-in halted [:artifact/run-summary :execution-status])))
    (is (= #{:artifact-replay} (failing-checks r)))
    (is (some #(= :halted-run-qualified (:error %)) errors))))

(deftest checkpoints-check-fails-on-observed-conflict
  (let [base (fx/repo {})
        a (first (:checkpoints base))
        b (checkpoint/build-checkpoint
           (assoc (select-keys a [:repository/identity :checkpoint/seq :checkpoint/previous
                                  :checkpoint/manifest-root :checkpoint/policy-set-root
                                  :checkpoint/heads :checkpoint/lineage-heads])
                  :checkpoint/manifest-root "sha256:other")
           (:private-key (fx/author-keypair)))
        r (verify/verify-repository (update base :checkpoints conj b))
        errors (:errors (first (filter #(= :checkpoints (:check %)) (:checks r))))]
    (is (= #{:checkpoints} (failing-checks r)))
    (is (some #(= :same-seq (:kind %)) errors))))

(deftest relationships-check-fails-when-undeclared
  (let [r (verify/verify-repository (assoc-in (fx/repo {}) [:relationships :declared?] false))]
    (is (= #{:relationships} (failing-checks r)))))

(deftest publication-history-fails-on-missing-report
  (let [repo (assoc (fx/repo {})
                    :publications [{:record/root "P" :artifact "x" :state :candidate
                                    :report-root "missing" :decision-root "d"}]
                    :gate-decisions {"d" {:permitted? true :report-root "missing"}})
        r (verify/verify-repository repo)]
    (is (= #{:publication-history} (failing-checks r)))))

(deftest report-root-is-deterministic-and-content-sensitive
  (let [a (verify/verify-repository (fx/repo {}))
        b (verify/verify-repository (fx/repo {}))
        c (verify/verify-repository (assoc-in (fx/repo {}) [:relationships :declared?] false))]
    (is (= (:report/root a) (:report/root b)))
    (is (not= (:report/root a) (:report/root c)))))

(deftest replay-mismatch-is-reported-when-the-root-is-consistent
  ;; Recompute the artifact root for the tampered summary, so only the replay
  ;; comparison can fail.
  (let [base (fx/repo {})
        art (first (:artifacts base))
        tampered-summary (assoc (:artifact/run-summary art) :qualification :not-evaluated)
        new-root (evidence/artifact-root
                  (evidence/scenario-root (:artifact/scenario art))
                  tampered-summary)
        tampered (-> base
                     (assoc-in [:artifacts 0 :artifact/run-summary] tampered-summary)
                     (assoc-in [:artifacts 0 :artifact/root] new-root))
        errors (:errors (first (filter #(= :artifact-replay (:check %))
                                       (:checks (verify/verify-repository tampered)))))]
    (is (some #(= :summary-replay-mismatch (:error %)) errors))
    (is (not-any? #(= :artifact-root-mismatch (:error %)) errors))))
