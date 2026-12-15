(ns resolver-sim.research.challenge-causal-ordering-test
  "Causal ordering of researcher challenges against ratification checkpoints.

   A challenge effective before or at prior confirmation blocks that
   confirmation. A challenge filed after confirmation contests the conclusion
   through a successor ratification and must not retrospectively invalidate the
   historical prior ratification. Invalid (unsustained) challenges must not
   contest the prior conclusion."
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.assurance.subject-decisions :as sd]
            [resolver-sim.benchmark.signing :as signing]
            [resolver-sim.research.appeal-bond :as bond]
            [resolver-sim.research.challenge-reference :as challenge]
            [resolver-sim.research.ratification :as ratification]
            [resolver-sim.research.responsibility-consent :as consent]))

(defn- all-true? [m] (every? true? (vals m)))

(def ^:private scenario-path "examples/researcher-incentive/eas-08/withdrawal-challenge-run.edn")

(defn- target-root-for
  "The challenged target root for `opts`. The reference builds the target before
   any check that can fail, so the first target it constructs is captured even
   when the lifecycle later rejects the run."
  [opts]
  (let [captured (atom nil)
        real ratification/build-target]
    (with-redefs [ratification/build-target
                  (fn [m] (let [t (real m)]
                            (when (nil? @captured) (reset! captured (:target/root t)))
                            t))]
      (try (challenge/execute-reference opts) (catch Exception _ nil)))
    @captured))

(defn- default-target-root [] (target-root-for {}))

(def ^:private consent-scope "research/challenge-adjudication")

(declare canonical-consent)

(defn- canonical-consent
  "A responsibility consent generated for the reference's default target, or for
   the target of the given root. It is the same canonical generator used to
   regenerate the EAS-08 fixture."
  ([] (canonical-consent (default-target-root)))
  ([target-root]
   (let [recorded (get-in (edn/read-string (slurp scenario-path))
                          [:protocol-params :responsibility-consent :policy])
         policy (consent/build-policy
                 {:scope consent-scope
                  :reviewer (select-keys (:reviewer recorded) [:id :public-key])
                  :ratifier (select-keys (:ratifier recorded) [:id :public-key])})
         responsibility (consent/responsibility-from-fields
                         {:activity-root target-root
                          :policy-root (:artifact/root policy)
                          :principal {:principal/kind :opaque-id :principal/ref "principal/d"}
                          :role :reviewer :scope consent-scope
                          :obligations [:adjudicate-challenge :disclose-conflicts]
                          :valid-from 1000 :valid-until 2000 :predecessor-root nil})
         private-key (signing/load-private-key! "framework/test/fixtures/signing-keys/test-researcher-signing-key" nil)
         {:keys [history subject]} (consent/accept-responsibility
                                    {:policy policy :responsibility responsibility
                                     :private-key private-key :as-of 1050})
         state (sd/reconstruct consent/signature-operations policy
                               (consent/verifier {:as-of 1050 :scope consent-scope})
                               {(:artifact/root subject) subject} history)]
     {:policy policy :responsibility responsibility :history history
      :checkpoint (select-keys state [:history/root :sequence]) :as-of 1050})))

(def ^:private canonical-inputs
  "Canonical independence and consent inputs. The universe is an explicit, empty
   declared relationship set for these principals, and the assessment is an
   admitted decision bound to it. These tests exercise causal ordering, not
   relationship evidence."
  (let [consent-map (canonical-consent)]
    {:responsibility-consent consent-map
     :independence-relationship-specs []
     :independence-as-of 1000
     :independence-evidence-universe
     {:completeness/basis "causal-ordering fixture: no declared relationships for principal/a..principal/d"
      :completeness/as-of 1000
      :completeness/principal-refs ["principal/a" "principal/b" "principal/c" "principal/d"]}
     :independence-assessment {:admission-status :admitted :result :independent}}))

(defn- run [opts]
  (challenge/execute-reference (merge canonical-inputs opts)))

(defn- run-for-target
  "Run with a responsibility consent generated for this run's own challenged
   target: a different organisation quota changes the target root."
  [opts]
  (run (assoc opts :responsibility-consent (canonical-consent (target-root-for opts)))))

(deftest ratification-without-applicable-blocking-challenge
  (testing "a confirmation whose challenge is filed afterwards is ratified on its own evidence"
    (let [r (run {:prior-ratified? true})]
      (is (= :complete (:workflow/status r)))
      (is (= :ratified (get-in r [:prior-ratification :ratification/status])))
      (is (= [] (get-in r [:prior-ratification :ratification/challenge-records])))
      (is (all-true? (:invariants r))))))

(deftest blocking-challenge-preceding-confirmation-prevents-ratification
  (testing "a challenge effective before confirmation keeps the prior contested"
    (let [r (run {})]
      (is (= :complete (:workflow/status r)))
      (is (= :contested-unresolved
             (get-in r [:prior-ratification :ratification/status])))
      (is (true? (get-in r [:invariants :pending-challenge-policy-applied?]))))))

(deftest challenge-following-valid-confirmation-contests-without-rewriting-history
  (testing "a later sustained challenge leaves the prior ratified and supersedes it on a successor"
    (let [r (run {:prior-ratified? true :challenge-valid? true})]
      (is (= :complete (:workflow/status r)))
      (is (= :ratified (get-in r [:prior-ratification :ratification/status])))
      (is (= :ratified-with-dissent
             (get-in r [:successor-ratification :ratification/status])))
      (is (true? (get-in r [:invariants :prior-ratification-valid?])))
      (is (all-true? (:invariants r))))))

(deftest successor-ratification-carries-applicable-challenge
  (testing "the successor records the sustained challenge as dissent rather than ignoring it"
    (let [r (run {:challenge-valid? true})]
      (is (= :superseded (get-in r [:challenge/disposition :challenge/status])))
      (is (= :ratified-with-dissent
             (get-in r [:successor-ratification :ratification/status])))
      (is (not= (get-in r [:prior-ratification :ratification/root])
                (get-in r [:successor-ratification :ratification/root]))))))

(deftest historical-prior-verifies-after-subsequent-challenge-and-supersession
  (testing "the prior ratification remains valid after the challenge is superseded"
    (let [after (run {:prior-ratified? true :challenge-valid? true})
          before (run {:challenge-valid? true})]
      (is (true? (get-in after [:invariants :prior-ratification-valid?])))
      (is (= :ratified (get-in after [:prior-ratification :ratification/status])))
      (is (true? (get-in before [:invariants :prior-ratification-valid?])))
      (is (= :contested-unresolved
             (get-in before [:prior-ratification :ratification/status]))))))

(deftest invalid-challenge-invariant-holds
  (testing "an unsustained challenge does not contest the conclusion it was filed against"
    (doseq [opts [{:challenge-valid? false}
                  {:prior-ratified? true :challenge-valid? false}]]
      (let [r (run opts)]
        (is (true? (get-in r [:invariants :invalid-challenge-non-blocking?])) (pr-str opts))
        (is (= :rejected (get-in r [:challenge/disposition :challenge/status])) (pr-str opts))
        (is (not= :contested-unresolved
                  (get-in r [:prior-ratification :ratification/status])) (pr-str opts))))))

(deftest staged-views-expose-the-causal-checkpoints
  (testing "stop-after returns the staged view of the same computation"
    (let [prior (run {:stop-after :prior-ratified
                      :prior-ratified? true})
          admitted (run {:stop-after :admitted})
          adjudicated (run {:stop-after :adjudicated
                            :challenge-valid? true})]
      (is (= :prior-ratified (:workflow/stage prior)))
      (is (true? (:prior-ratification-valid? prior)))
      (is (= :admitted (:workflow/stage admitted)))
      (is (get-in admitted [:bond/post :accepted?]))
      (is (= :adjudicated (:workflow/stage adjudicated)))
      (is (true? (:adjudication/valid? adjudicated))))))

(deftest inconclusive-adjudication-holds-the-bond-through-the-canonical-kernel
  (testing "an inconclusive challenge blocks the prior and holds, never forfeits, the bond"
    (let [r (run {:adjudication :inconclusive})]
      (is (= :held (:workflow/status r)))
      (is (= :inconclusive (:challenge/adjudication r)))
      (is (= :contested-unresolved
             (get-in r [:prior-ratification :ratification/status])))
      (is (= :held (get-in r [:bond/settlement :disposition])))
      (is (nil? (:successor-ratification r)))
      (is (= {:challenger/opening 500 :challenger/after-post 400
              :challenger/closing 400 :reserve/closing 0 :bond/held 100}
             (:accounting r)))
      (is (all-true? (:invariants r))))))

(deftest unsustained-challenge-forfeits-the-bond-through-the-canonical-kernel
  (testing "an unsustained challenge forfeits its bond to the reserve"
    (let [r (run {:challenge-valid? false})]
      (is (= :complete (:workflow/status r)))
      (is (= :forfeit (get-in r [:bond/settlement :disposition])))
      (is (= {:challenger/opening 500 :challenger/after-post 400
              :challenger/closing 400 :reserve/closing 100 :bond/held 0}
             (:accounting r)))
      (is (all-true? (:invariants r))))))

(def ^:private unestablished-independence
  "No universe and no admitted assessment: the pair cannot be shown independent."
  {:independence-evidence-universe nil
   :independence-assessment nil})

(deftest staged-projections-do-not-qualify-incomplete-lifecycles
  (testing "a staged view of an unestablished lifecycle is a projection, not a completed workflow"
    (let [adjudicated (run (merge unestablished-independence {:stop-after :adjudicated}))]
      (is (= :adjudicated (:workflow/stage adjudicated)))
      (is (nil? (:workflow/status adjudicated)))
      (is (false? (:adjudication/valid? adjudicated))))
    (testing "the complete workflow still refuses to close an unestablished lifecycle"
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #"did not close"
                            (run unestablished-independence))))))

(deftest unsettled-bond-stays-held-and-is-not-reusable-without-an-authorised-outcome
  (testing "an admitted, unsettled bond keeps its held obligation out of the principal's balance"
    (let [admitted (run (merge unestablished-independence {:stop-after :admitted}))
          state (get-in admitted [:bond/post :state])]
      (is (true? (get-in admitted [:bond/post :accepted?])))
      (is (= 400 (get-in state [:accounts "principal/c" :synthetic-unit])))
      (is (= 0 (get-in state [:reserve :synthetic-unit] 0)))
      (testing "an outcome the application did not admit cannot settle the held bond"
        (let [bond-record (get-in state [:bonds "eas-research-challenge-1"])
              unadmitted (merge (select-keys bond-record [:application/root :challenge/root
                                                          :subject/root :policy/root])
                                {:outcome/admission-status :rejected
                                 :outcome/authority-root (get-in bond-record [:policy :policy/authority-root])
                                 :outcome/root (str "sha256:" (apply str (repeat 64 \0)))
                                 :outcome/result :successful})
              result (bond/settle-challenge
                      state {:bond-id "eas-research-challenge-1" :outcome unadmitted
                             :operation-id "eas-forged-1"})]
          (is (false? (:accepted? result)))
          (is (= [:outcome-not-admitted] (:errors result)))
          (is (= 400 (get-in result [:state :accounts "principal/c" :synthetic-unit]))))))))

(def ^:private quota-inputs
  "The scenario's organisation quota (one approval per organisation) and the
   principal-to-organisation map it is evaluated against."
  {:prior-ratified? true   ; the challenge is filed after confirmation (as in the scenario)
   :organisation-quotas #:organisation{:a 1 :b 1}
   :principal-organisations {"principal/a" :organisation/a "principal/b" :organisation/b
                             "principal/c" :organisation/a "principal/d" :organisation/b}})

(def ^:private quota-short-plan
  "Organisation b (principal/b) does not approve the successor; quota 1 of 1 is unmet."
  [{:researcher "researcher-a" :principal-id "principal/a" :outcome :approve :kind :approve}
   {:researcher "researcher-c" :principal-id "principal/c" :outcome :dissent :kind :challenge}])

(def ^:private quota-satisfied-plan
  [{:researcher "researcher-a" :principal-id "principal/a" :outcome :approve :kind :approve}
   {:researcher "researcher-b" :principal-id "principal/b" :outcome :approve :kind :approve}
   {:researcher "researcher-c" :principal-id "principal/c" :outcome :dissent :kind :challenge}])

(deftest unsatisfied-quota-blocks-closure-but-not-adjudication
  (testing "an unmet organisation quota is a successor-ratification condition: the adjudication stays valid, the successor stays contested, and the lifecycle cannot close"
    (let [adjudicated (run-for-target (merge quota-inputs {:successor-vote-plan quota-short-plan :stop-after :adjudicated}))]
      (is (true? (:adjudication/valid? adjudicated)))
      (is (= :contested-unresolved
             (get-in adjudicated [:successor-ratification :ratification/status])))
      (is (= {:required 1 :approved 0}
             (get-in adjudicated [:successor-ratification :ratification/organisation-approval-counts
                                  :organisation/b])))
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #"did not close"
                            (run-for-target (merge quota-inputs {:successor-vote-plan quota-short-plan}))))))
  (testing "the same run closes once the quota is satisfied (positive control)"
    (let [complete (run-for-target (merge quota-inputs {:successor-vote-plan quota-satisfied-plan}))]
      (is (= :complete (:workflow/status complete)))
      (is (= :ratified-with-dissent
             (get-in complete [:successor-ratification :ratification/status]))))))

(deftest oracle-challenge-validity-keeps-absent-false-and-true-distinct
  ;; `:oracle/challenge-valid?` is the effective value the reference applied (an
  ;; absent input means the challenge is sustained). `:oracle/input-challenge-valid?`
  ;; is the supplied value, so absent (nil), explicit false and explicit true remain
  ;; distinguishable. Consumers read the effective key: the composition's
  ;; challenge outcome and the strategy replay.
  (testing "absent input: effective true, supplied absent"
    (let [r (run {:prior-ratified? true})]
      (is (true? (:oracle/challenge-valid? r)))
      (is (contains? r :oracle/input-challenge-valid?))
      (is (nil? (:oracle/input-challenge-valid? r)))
      (is (= :ratified-with-dissent (get-in r [:successor-ratification :ratification/status])))))
  (testing "explicit true: effective true, supplied true"
    (let [r (run {:prior-ratified? true :challenge-valid? true})]
      (is (true? (:oracle/challenge-valid? r)))
      (is (true? (:oracle/input-challenge-valid? r)))))
  (testing "explicit false: effective false, supplied false (not conflated with absent)"
    (let [r (run {:prior-ratified? true :challenge-valid? false})]
      (is (false? (:oracle/challenge-valid? r)))
      (is (false? (:oracle/input-challenge-valid? r)))
      (is (nil? (:successor-ratification r)) "an unsustained challenge reaches no successor")))
  (testing "absent and explicit true produce the same effective outcome; false differs"
    (is (= (:oracle/challenge-valid? (run {:prior-ratified? true}))
           (:oracle/challenge-valid? (run {:prior-ratified? true :challenge-valid? true}))))
    (is (not= (:oracle/challenge-valid? (run {:prior-ratified? true :challenge-valid? true}))
              (:oracle/challenge-valid? (run {:prior-ratified? true :challenge-valid? false}))))))
