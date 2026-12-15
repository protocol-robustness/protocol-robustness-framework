(ns resolver-sim.research.relationship-determination-test
  "Negative and positive controls for canonical researcher relationship
   determinations. Evidence and keys are synthetic committed fixtures; the
   qualification scope is simulation and adversarial control only."
  (:require [clojure.edn :as edn]
            [clojure.set :as set]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.assurance.subject-decisions :as sd]
            [resolver-sim.benchmark.signing :as signing]
            [resolver-sim.research.challenge-reference :as challenge]
            [resolver-sim.research.interactions :as interactions]
            [resolver-sim.research.relationship-determination :as det]
            [resolver-sim.research.responsibility-consent :as consent]))

(def ^:private scenario-path
  "examples/researcher-incentive/eas-08/withdrawal-challenge-run.edn")

(def ^:private researcher-key-path
  "framework/test/fixtures/signing-keys/test-researcher-signing-key")

(def ^:private scenario-rd
  (get-in (edn/read-string (slurp scenario-path))
          [:protocol-params :relationship-determinations]))

(def ^:private subjects (:subjects scenario-rd))
(def ^:private store (:evidence-store scenario-rd))
(def ^:private scope (get-in scenario-rd [:policy :scope]))
(def ^:private ratifier (get-in scenario-rd [:policy :ratifier]))

;; Canonical PEM of the committed synthetic determination key (principal/e).
(def ^:private reviewer
  {:id "principal/e"
   :public-key "-----BEGIN PUBLIC KEY-----\nMCowBQYDK2VwAyEAtHHr7cIs6BSqhWVMOEJMKrziUa1f36+N2Kg4lKu413M=\n-----END PUBLIC KEY-----"})

(def ^:private policy
  (det/build-policy {:scope scope :reviewer reviewer :ratifier ratifier}))

(defn- by-activity-type
  "The subject in the scenario history with the given relationship type and
   as-of value."
  [relationship-type as-of]
  (first (filter (fn [s]
                   (let [b (:determination/body s)]
                     (and (= relationship-type (:determination/relationship-type b))
                          (= as-of (:determination/as-of b)))))
                 (vals subjects))))

(defn- d1 [] (by-activity-type :common-control 100))
(defn- d3 [] (by-activity-type :common-control 900))

(defn- rebuild
  "A new determination with the same activity, pair, lifecycle and evidence as
   `original`, but a different determiner, correction or temporal fields."
  [original & {:as overrides}]
  (let [b (:determination/body original)]
    (det/determination-subject
     (merge {:activity-root (:determination/activity-root b)
             :relationship-type (:determination/relationship-type b)
             :pair (:determination/pair b)
             :determiner (:determination/determiner b)
             :as-of (:determination/as-of b)
             :valid-from (:determination/valid-from b)
             :valid-until (:determination/valid-until b)
             :evidence-roots (:determination/evidence-roots b)
             :lifecycle (:determination/evidence-lifecycle b)
             :supersedes-root nil
             :conflicts []
             :conflict-basis nil
             :status :verified}
            overrides))))

(deftest scenario-determinations-are-accepted-under-the-pinned-policy
  (testing "the committed history replays and reproduces its checkpoint"
    (let [result (det/verify-history (merge scenario-rd {:policy policy}))]
      (is (= 3 (count result)))
      (is (every? #(= :accepted (:status %)) (vals result)))))
  (testing "the checkpoint reproduces from the same history"
    (is (= (get-in scenario-rd [:checkpoint :history/root])
           (:history/root (det/checkpoint-of
                           {:policy policy :subjects subjects :evidence-store store
                            :history (:history scenario-rd)}))))))

(deftest relationship-party-cannot-determine-its-own-relationship
  (let [original (d1)
        ;; principal/d is in the pair (a, d): a party determining its own relationship.
        party (rebuild original :determiner "principal/d")]
    (is (= :determiner-is-relationship-party
           (det/subject-violation party (assoc subjects (:artifact/root party) party) store)))))

(deftest unauthorised-signer-fails-authenticated-replay-for-every-subject
  ;; Signed with the researcher's key while the policy pins principal/e's key.
  (let [subject (d1)
        subjects* {(:artifact/root subject) subject}
        v (det/verifier {:scope scope :subjects subjects* :evidence-store store})
        state (sd/initial-state consent/signature-operations policy)
        researcher-key (signing/load-private-key! researcher-key-path nil)
        request (sd/decision policy state v subject :accept)
        signed (sd/sign-decision consent/signature-operations request researcher-key)
        history [signed]
        ;; No checkpoint can be derived from an unauthenticated history
        ;; (checkpoint-of replays it and fails closed), so verification runs
        ;; without one and must still reject through the authenticated replay.
        result (det/verify-history {:policy policy :history history
                                    :checkpoint nil :subjects subjects*
                                    :evidence-store store})]
    (is (= :rejected (get-in result [(:artifact/root subject) :status])))
    (is (= :invalid-or-unauthorized-signature
           (get-in result [(:artifact/root subject) :reason])))))

(deftest unjustified-correction-is-rejected
  ;; Same evidence and same values as the original: the correction changes
  ;; nothing that the evidence supports, so it cannot justify superseding it.
  (let [original (d1)
        correction (rebuild original
                            :as-of 900 :valid-from 900
                            :supersedes-root (:artifact/root original))
        all (assoc subjects (:artifact/root correction) correction)]
    (is (= :correction-not-justified
           (det/subject-violation correction all store)))))

(deftest justified-correction-is-not-rejected-by-the-correction-rule
  ;; The scenario's correction (D3) changes the evidenced organisation for
  ;; principal/d, so it is justified and passes the correction rule.
  (let [correction (d3)]
    (is (not= :correction-not-justified
              (det/subject-violation correction subjects store)))))

(def ^:private determination-key-path
  "framework/test/fixtures/signing-keys/test-determination-signing-key")

(defn- append-throws?
  "Whether the normal, canonical append path refuses these determinations (each is
   appended only after the replay accepts it)."
  [determinations]
  (try (det/accept-determinations
        {:policy policy :determinations determinations
         :private-key (signing/load-private-key! determination-key-path nil)
         :evidence-store store})
       false
       (catch clojure.lang.ExceptionInfo e
         (= "subject-ineligible" (ex-message e)))))

(deftest premature-correction-is-rejected
  ;; Effective (valid-from 800) before it was determined (as-of 900): it would
  ;; retrospectively justify evaluations made before it existed.
  (let [original (d1)
        premature (rebuild (d3) :valid-from 800 :supersedes-root (:artifact/root original))]
    (is (= :correction-premature
           (det/subject-violation premature
                                  (assoc subjects (:artifact/root premature) premature)
                                  store)))
    (testing "the committed correction is not premature"
      (is (not= :correction-premature (det/subject-violation (d3) subjects store))))))

(deftest determination-governs-only-its-own-activity-type-and-pair
  (let [body (:determination/body (d1))
        scope {:activity-root (:determination/activity-root body)
               :relationship-type :common-control
               :pair ["principal/d" "principal/a"]}]
    (is (nil? (det/binding-violation body scope)) "pair order does not matter")
    (is (= :determination-activity-mismatch
           (det/binding-violation body (assoc scope :activity-root
                                              "sha256:0000000000000000000000000000000000000000000000000000000000000000"))))
    (is (= :determination-type-mismatch
           (det/binding-violation body (assoc scope :relationship-type :financial-interest))))
    (is (= :determination-pair-mismatch
           (det/binding-violation body (assoc scope :pair ["principal/a" "principal/b"]))))))

(deftest normal-append-path-rejects-ineligible-subjects
  ;; Malformed histories are built by hand only in the negative tests above; the
  ;; canonical append path itself must refuse every ineligible subject.
  (let [e1-d1 (d1)
        party (rebuild e1-d1 :determiner "principal/d")
        unjustified (rebuild e1-d1 :as-of 900 :valid-from 900
                             :supersedes-root (:artifact/root e1-d1))
        premature (rebuild (d3) :valid-from 800 :supersedes-root (:artifact/root e1-d1))]
    (is (true? (append-throws? [party])) "relationship party")
    (is (true? (append-throws? [e1-d1 unjustified])) "unjustified correction")
    (is (true? (append-throws? [e1-d1 premature])) "premature correction")
    (is (false? (append-throws? [e1-d1])) "an eligible determination is appended")))

;; ---------------------------------------------------------------------------
;; Historical replay: a later determination cannot silently alter an earlier
;; recorded assessment replayed against its original checkpoint.

(def ^:private scenario (edn/read-string (slurp scenario-path)))
(def ^:private specs (get-in scenario [:protocol-params :independence-relationship-specs]))
(def ^:private activity (:determination/activity-root (:determination/body (d1))))
(def ^:private history (:history scenario-rd))
(def ^:private prefix (vec (take 2 history)))
(def ^:private original-subjects
  (select-keys subjects (map :subject/root prefix)))
(def ^:private original-checkpoint
  (det/checkpoint-of {:policy policy :subjects original-subjects
                      :evidence-store store :history prefix}))
(def ^:private later-checkpoint (:checkpoint scenario-rd))
(def ^:private relationship-set (var-get #'challenge/relationship-set))
(def ^:private researcher {:principal/kind :opaque-id :principal/ref "principal/d"})
(def ^:private reviewer-a {:principal/kind :opaque-id :principal/ref "principal/a"})

(defn- accepted-bodies [history checkpoint subjs]
  (into {} (keep (fn [[r x]] (when (= :accepted (:status x)) [r (:body x)])))
        (det/verify-history {:policy policy :history history :checkpoint checkpoint
                             :subjects subjs :evidence-store store})))

(defn- records [specs* bodies] (:records (relationship-set activity specs* bodies)))

(defn- assessment [recs as-of]
  (interactions/build-independence-assessment
   {:activity-root activity :researcher researcher :reviewer reviewer-a
    :relationships recs :as-of as-of
    :completeness {:completeness/basis "synthetic: the specs are the complete relationship evidence"
                   :completeness/as-of as-of
                   :completeness/principal-refs ["principal/a" "principal/d"]}
    :responsibility-root (:artifact/root policy) :policy-root (:artifact/root policy)
    :authority-root (:artifact/root policy)
    :admission-status :admitted :result :independent}))

(defn- verdict [recs as-of assessment*]
  (interactions/independence-result
   {:activity-root activity :researcher researcher :reviewer reviewer-a
    :relationships recs :as-of as-of :relationships-complete? true
    :eligibility-assessment assessment*}))

(defn- roots [recs] (vec (sort (map :relationship/root recs))))

(deftest checkpoints-bind-the-history-an-assessment-was-recorded-against
  (let [original (accepted-bodies prefix original-checkpoint original-subjects)
        later (accepted-bodies history later-checkpoint subjects)]
    (testing "the original checkpoint reproduces over the original prefix"
      (is (= 2 (:sequence original-checkpoint)))
      (is (= 2 (count original))))
    (testing "the later history is not accepted under the original checkpoint"
      (is (empty? (accepted-bodies history original-checkpoint subjects))
          "an extended history cannot be replayed against an earlier checkpoint"))
    (testing "the truncated history is not accepted under the later checkpoint"
      (is (empty? (accepted-bodies prefix later-checkpoint subjects))))
    (testing "the later history is accepted under the later checkpoint"
      (is (= 3 (count later))))))

(deftest later-determination-does-not-inherit-or-alter-an-earlier-assessment
  (let [original (accepted-bodies prefix original-checkpoint original-subjects)
        later (accepted-bodies history later-checkpoint subjects)
        recs0 (records (subvec specs 0 3) original)
        recs1 (records specs later)
        a0 (assessment recs0 899)]
    (testing "the original assessment verifies against the original checkpoint's set"
      (is (= 3 (count recs0)))
      (is (interactions/assessment-verified? a0 (roots recs0))))
    (testing "the later set contains the correction, so the old assessment no longer verifies"
      (is (= 4 (count recs1)))
      (is (not (interactions/assessment-verified? a0 (roots recs1)))
          "a later determination changes the relationship set, so the verdict is not inherited"))
    (testing "at the original evaluation point the later determination does not change the verdict"
      (is (= :not-independent (:status (verdict recs0 899 a0))))
      (is (= :not-independent (:status (verdict recs1 899 nil))))
      (is (= :verified-conflict (:reason (verdict recs0 899 a0))))
      (is (= :verified-conflict (:reason (verdict recs1 899 nil)))))
    (testing "at 900 the original checkpoint still reports the conflict; the later set reassesses"
      (is (= :not-independent (:status (verdict recs0 900 a0)))
          "replayed against its original checkpoint, the earlier evaluation is unchanged")
      (is (= :independence-unknown (:status (verdict recs1 900 a0)))
          "the stale assessment is not honoured against the later set")
      (is (= :independent (:status (verdict recs1 900 (assessment recs1 900))))
          "a fresh assessment over the later set is required, and then holds"))))

(deftest effective-time-is-distinct-from-availability-and-availability-is-signer-asserted
  (testing "availability evidence (published-at) never post-dates effectiveness"
    (doseq [s (vals subjects)
            :let [b (:determination/body s)]]
      (is (<= (apply max (map :evidence/published-at (:determination/evidence-lifecycle b)))
              (:determination/valid-from b)))))
  (testing "documented limitation: nothing in the history records when an entry was appended"
    (is (every? #(empty? (set/intersection #{:time :recorded-at :appended-at :timestamp}
                                           (set (keys %))))
                history)
        "the history orders determinations by sequence and checkpoint, not by time")))

