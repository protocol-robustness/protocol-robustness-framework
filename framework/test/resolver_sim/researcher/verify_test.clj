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

(defn- errors-of [report check-id]
  (set (map :error (:errors (first (filter #(= check-id (:check %)) (:checks report)))))))

;; One candidate publication by the gate over the fixture repository, with its
;; decision and record. Its report is a prior report in :reports.
(def ^:private published (fx/with-publication (fx/repo {})))

(defn- publication-errors [repo]
  (errors-of (verify/verify-repository repo) :publication-history))

(deftest gate-published-record-verifies
  (let [r (verify/verify-repository published)]
    (is (:ok? r))
    (is (empty? (errors-of r :publication-history)))))

(deftest publication-record-with-changed-state-but-kept-root-fails
  (let [repo (assoc-in published [:publications 0 :state] :claim)]
    (is (= #{:publication-history} (failing-checks (verify/verify-repository repo))))
    (is (contains? (publication-errors repo) :publication-record-root-mismatch))
    (is (contains? (publication-errors repo) :publication-binding-mismatch))))

(deftest publication-record-with-changed-artifact-but-kept-root-fails
  (let [repo (assoc-in published [:publications 0 :artifact] "sha256:other")]
    (is (= #{:publication-history} (failing-checks (verify/verify-repository repo))))
    (is (contains? (publication-errors repo) :publication-record-root-mismatch))))

(deftest publication-record-with-changed-root-only-fails
  (let [repo (assoc-in published [:publications 0 :record/root] "sha256:bad")]
    (is (= #{:publication-history} (failing-checks (verify/verify-repository repo))))
    (is (= #{:publication-record-root-mismatch} (publication-errors repo)))))

(deftest publication-with-decision-for-a-different-artifact-fails
  (let [a (fx/artifact-from-run {:id :a :author "alice" :adapter-id :shared-funds
                                 :scenario (fx/shared-capital-scenario) :state :candidate})
        b (fx/artifact-from-run {:id :b :author "alice" :adapter-id :transfer
                                 :scenario (fx/broken-transfer-scenario) :state :candidate})
        base (fx/repo {:artifacts [a b]})
        pub (fx/with-publication base {:artifact (:artifact/root b)
                                       :qualification-label :candidate/not-qualified})
        record (first (:publications pub))
        repo (assoc pub :publications
                    [(fx/rerooted-record record {:artifact (:artifact/root a)})])]
    (is (true? (:decision/permitted? (first (vals (:gate-decisions pub))))))
    (is (= #{:publication-binding-mismatch} (publication-errors repo)))))

(deftest publication-whose-decision-content-does-not-match-its-key-fails
  (let [k (ffirst (:gate-decisions published))
        repo (assoc-in published [:gate-decisions k :requirements] [])]
    (is (= #{:publication-decision-root-mismatch} (publication-errors repo)))))

(deftest denied-decision-fails-the-publication
  (let [denied (fx/with-publication (fx/repo {}) {:state :claim :label nil})]
    (is (false? (:decision/permitted? (first (vals (:gate-decisions denied))))))
    (is (contains? (publication-errors denied) :publication-decision-not-permitted))))

(deftest publication-with-unknown-decision-root-fails
  (let [record (first (:publications published))
        repo (assoc published :publications
                    [(fx/rerooted-record record {:decision-root "sha256:unknown"})])]
    (is (= #{:publication-decision-missing} (publication-errors repo)))))

(deftest publication-with-missing-report-fails
  (let [repo (assoc published :reports #{})]
    (is (= #{:publication-report-missing} (publication-errors repo)))))

(deftest publication-whose-report-is-not-the-decided-report-fails
  (let [record (first (:publications published))
        other "sha256:other-report"
        repo (-> published
                 (assoc :reports #{(:report-root record) other})
                 (assoc :publications
                        [(fx/rerooted-record record {:report-root other})]))]
    (is (= #{:publication-report-mismatch} (publication-errors repo)))))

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

(deftest malformed-signed-checkpoints-fail-the-checkpoint-check-without-throwing
  (let [cps (fx/checkpoint-chain (fx/author-keypair) "sha256:manifest" "policy-root" 2
                                 (fn [i] {:commitments {:length (str (inc i)) :head "c"}}))
        r (verify/verify-repository (assoc (fx/repo {}) :checkpoints cps))]
    (is (= #{:checkpoints} (failing-checks r)))
    (is (contains? (errors-of r :checkpoints) :checkpoint-chain-invalid))
    (is (false? (:ok? r)))))

(deftest malformed-identity-type-is-a-failed-check-not-an-unhashable-report
  (let [cp (first (:checkpoints (fx/repo {})))
        r (verify/verify-repository
           (assoc (fx/repo {}) :checkpoints [(assoc cp :repository/identity 1.5)]))]
    (is (false? (:ok? r)))
    (is (= #{:checkpoints} (failing-checks r)))))
