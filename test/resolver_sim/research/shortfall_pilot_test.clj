(ns resolver-sim.research.shortfall-pilot-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is]]
            [resolver-sim.research.shortfall-pilot :as pilot]
            [resolver-sim.network.shortfall-pilot-adapter :as pilot-adapter]
            [resolver-sim.network.researcher-challenges :as challenges]
            [resolver-sim.research.researcher-challenges-cli :as cli]
            [resolver-sim.research.shortfall-pilot-cli :as pilot-cli]
            [resolver-sim.research.researcher-challenges-test :as helpers]
            [resolver-sim.benchmark.research-analysis :as analysis]
            [resolver-sim.pro-rata-contract.contract :as portable-contract]
            [resolver-sim.evidence.node :as node]
            [resolver-sim.benchmark.signing :as signing]
            [resolver-sim.evidence.forensic-graph :as forensic]
            [resolver-sim.evidence.investigation-view :as investigation-view]
            [resolver-sim.hash.reference :as reference]
            [resolver-sim.hash.canonical :as canonical])
  (:import [java.nio.file Files]))

(defn- inputs []
  (mapv #(edn/read-string (slurp (str "examples/researcher-challenges/shortfall-stress/" % ".edn")))
        ["unallocated" "redistribute"]))

(defn- candidate-inputs []
  ;; Test-only non-calibration case. The published examples remain excluded.
  (mapv #(assoc % :allocation/id :researcher-pilot/non-calibration-test-case) (inputs)))

(defn- scope-candidate []
  (edn/read-string
   (slurp "examples/researcher-challenges/shortfall-stress/challenge-001-scope-candidate.v1.edn")))

(defn- fixture []
  (let [f (#'helpers/fixture)
        old (first (:definitions f))
        definition (challenges/build-challenge
                    {:id :challenge/shortfall :subject-root (:subject/root old)
                     :subject-revision (:subject/revision-root old) :contribution-type :adversarial-finding
                     :acceptance-criteria {:proposition-id pilot/proposition :metric-id pilot/metric
                                           :result-classifications #{:counterexample-found}}
                     :base-reward 100 :capacity 2 :reward-policy-root (get-in f [:config :reward/policy :artifact/root])})
        config (challenges/configuration (get-in f [:config :network/id])
                                         (get-in f [:reviewer :public]) (get-in f [:config :reward/policy]) [definition])
        comparison (pilot/execute-comparison (candidate-inputs))
        metadata {:subject-root (:subject/root old)
                  :environment-root (get-in f [:context :research-command :command/environment-root])
                  :runner-root (get-in f [:context :research-command :command/runner-root])
                  :assignment-fields (select-keys (get-in f [:context :research-assignment])
                                                  [:research-assignment/id :research-assignment/policy-hash
                                                   :research-assignment/review-round-hash :research-assignment/target
                                                   :research-assignment/plan-root])}]
    (assoc f :config config :definition definition :comparison comparison :metadata metadata
           :context (pilot/build-context metadata comparison)
           :profile (pilot-adapter/build-profile config comparison)
           :evidence {(:artifact/root comparison) comparison})))

(defn- challenge-001-fixture []
  (let [f (fixture)
        candidate (scope-candidate)
        subject-root (reference/sha256-ref
                      (canonical/domain-hash "challenge-001-subject.v1" (:subject candidate)))
        definition (challenges/build-challenge
                    {:id (:challenge/id candidate) :subject-root subject-root
                     :subject-revision (get-in candidate [:source/revision-observation
                                                          :source-content-manifest/root])
                     :contribution-type :adversarial-finding
                     :acceptance-criteria {:proposition-id pilot/proposition :metric-id pilot/metric
                                           :result-classifications #{:counterexample-found}}
                     :base-reward 100 :capacity 2
                     :reward-policy-root (get-in f [:config :reward/policy :artifact/root])})
        config (challenges/configuration (get-in f [:config :network/id])
                                         (get-in f [:reviewer :public])
                                         (get-in f [:config :reward/policy]) [definition])
        comparison (pilot/execute-comparison (candidate-inputs))
        metadata (assoc (:metadata f) :subject-root subject-root)
        context (pilot/build-context metadata comparison)
        profile (pilot-cli/build-challenge-001-profile config candidate comparison)]
    (assoc f :config config :definition definition :candidate candidate
           :comparison comparison :metadata metadata :context context :profile profile
           :evidence {(:artifact/root comparison) comparison})))

(defn- submission [f history context]
  (#'helpers/transact f history (:alice-ref f) (:alice f) :submit (:definition f)
                      {:task-claim/root (:artifact/root (#'helpers/latest f history)) :evidence/context context}))

(defn- before-submission [f]
  (#'helpers/claim-task f (#'helpers/enroll f [] :alice) :alice (:definition f)))

(defn- reroot [x]
  (assoc x :artifact/root (reference/sha256-ref
                           (canonical/domain-hash (:artifact/schema x) (dissoc x :artifact/root)))))

(defn- reroot-candidate [x]
  (assoc x :candidate/root (reference/sha256-ref
                            (canonical/domain-hash (:artifact/schema x) (dissoc x :candidate/root)))))

(deftest real-arithmetic-and-closed-inputs
  (let [comparison (pilot/execute-comparison (inputs))]
    (is (= 12 (:value comparison)))
    (is (= [76 100] (mapv :allocated-total (:results comparison))))
    (is (= ["fca0d5cb0b56e8df5a7fc94d9f292130b03658fe2e3ade27f5e48b79c7fb4ec4"
            "46f3a6ecafbd1c1b46f66e8a79092fb6bdae1d6bb5bb98c84976eccbfc33468a"]
           (mapv :allocation/hash (:results comparison))))
    (is (= comparison (pilot/validate-comparison! (edn/read-string (pr-str comparison)))))
    (is (= 0 (:value (pilot/execute-comparison [(first (inputs)) (first (inputs))]))))
    (doseq [bad [(assoc-in (inputs) [0 :expected-result] 12)
                 (assoc-in (inputs) [0 :runner] :runtime/alice)
                 (assoc-in (inputs) [0 :rows 0 :callback] :runtime/callback)
                 (assoc-in (inputs) [1 :available] 101)
                 (assoc-in (inputs) [1 :rows 0 :obligation/id] :obligation/wrong)]]
      (is (thrown? clojure.lang.ExceptionInfo (pilot/execute-comparison bad))))
    (doseq [bad [(assoc comparison :value 99)
                 (reroot (assoc comparison :value 99))
                 (reroot (assoc-in comparison [:results 0 :rows 0 :allocated] 99))]]
      (is (thrown? clojure.lang.ExceptionInfo (pilot/validate-comparison! bad))))))

(deftest fresh-qualification-case-matches-independent-portable-contract
  (let [directory "examples/research-resolution/shortfall/"
        requests (mapv #(edn/read-string (slurp (str directory %)))
                       ["case-001-unallocated.edn" "case-001-redistribute.edn"])
        retained (edn/read-string (slurp (str directory "case-001-comparison.edn")))
        replayed (pilot/execute-comparison requests)
        independent (mapv portable-contract/allocate requests)
        row-allocations #(into {} (map (juxt :row/id :allocated) (:rows %)))]
    (is (= retained replayed))
    (is (= "sha256:7f26595fb757d544afd670c977666289d2e9a1813435e7de1044bfbf6c1210ba"
           (:case/root retained)))
    (is (= 10 (:value retained)))
    (is (= (mapv row-allocations (:results replayed))
           (mapv row-allocations independent)))
    (is (= [#:claim{:alpha 19N :bravo 26N :charlie 19N :delta 11N}
            #:claim{:alpha 19N :bravo 36N :charlie 27N :delta 15N}]
           (mapv row-allocations independent)))))

(deftest shortfall-pilot-claim-projects-through-generic-investigation-view
  (let [f (fixture)
        context (:context f)
        output (:analysis-output context)
        verification (analysis/verify-output context)
        claim (analysis/derive-claim output verification (:incentive-model context))
        replayed-comparison (pilot/execute-comparison (candidate-inputs))
        replayed-context (pilot/build-context (:metadata f) replayed-comparison)
        replayed-output (:analysis-output replayed-context)
        replayed-verification (analysis/verify-output replayed-context)
        replayed-claim (analysis/derive-claim replayed-output replayed-verification
                                              (:incentive-model replayed-context))
        result (:research-claim/result claim)
        roots (->> (concat [(:research-claim/root claim)
                            (get-in context [:research-command :command/hash])
                            (get-in context [:incentive-model :incentive-model/root])
                            (get-in context [:deviation-domain :deviation-domain/root])
                            (get-in context [:research-assignment :research-assignment/hash])
                            (get-in context [:outcome-manifest :benchmark-outcome/hash])
                            (:research-analysis-output/root output)
                            (:analysis-output/command-root output)
                            (:analysis-output/model-root output)
                            (:analysis-output/domain-root output)
                            (:analysis-output/assignment-root output)
                            (:analysis-output/outcome-root output)
                            (:analysis-output/closure-root output)
                            (:analysis-output/evidence-root output)
                            (:research-claim/subject-root claim)
                            (:research-claim/model-root claim)
                            (:research-claim/domain-root claim)
                            (:research-claim/evidence-root claim)
                            (:research-claim/verification-root claim)]
                           (map result [:result/descriptor-root :result/case-root
                                        :result/witness-root :result/root]))
                   (remove nil?) distinct vec)
        artifacts (mapv (fn [artifact-root]
                          {:artifact/kind :research-source
                           :artifact/root artifact-root
                           :artifact/availability :available
                           :artifact/declared-trust-class :locally-consistent})
                        roots)
        subject {:subject/kind :research/shortfall-replay
                 :subject/root (:research-claim/subject-root claim)}
        evidence-node (forensic/build-forensic-evidence-node
                       {:subject subject :role :observed :visibility :commitment-only
                        :causal-parent-roots [(:research-claim/evidence-root claim)]})
        report {:verification/report-root (:research-claim/verification-root claim)
                :verification/validator-id :research/analysis-verifier
                :verification/status :passed
                :verification/source-roots (vec (sort (distinct
                                                       [(:research-claim/analysis-output-root claim)
                                                        (:research-claim/model-root claim)
                                                        (:research-claim/domain-root claim)
                                                        (:research-claim/evidence-root claim)])))
                :verification/achieved-scope ["research-analysis output binding"]
                :verification/limitations ["method-specific arithmetic is validated separately"]}
        request {:subject subject :research-claim claim :research-context context :artifacts artifacts
                 :verification [report] :graph {:adapter-id :research/shortfall-pilot
                                                :adapter-version 1 :nodes [evidence-node]
                                                :artifact-roots roots}
                 :causality [] :limitations ["Synthetic/local PRF pilot evidence; no public-chain claim."]}
        projection (investigation-view/build-investigation-view request)]
    (is (analysis/verification-valid? verification output))
    (is (= (get-in context [:analysis-output :analysis-output/evidence-root])
           (:artifact/root replayed-comparison)))
    (is (= claim replayed-claim)
        "fresh reconstruction of the pinned pilot inputs yields the same canonical claim")
    (is (:projection/valid? projection) (pr-str projection))
    (is (= :counterexample-found
           (get-in projection [:projection/view :view/research-claim :research-claim/status])))
    (is (= (:incentive-model/root (:incentive-model context))
           (get-in projection [:projection/view :view/research-claim :research-claim/model-root])))
    (is (= :not-performed (get-in projection [:projection/view :view/evidence-authentication])))
    (is (= :passed (get-in projection [:projection/view :view/research-context-validation :status])))
    (let [tampered (assoc-in request [:research-context :analysis-output :analysis-output/result :result/value] 99)
          rejected (investigation-view/build-investigation-view tampered)]
      (is (= :failed (get-in rejected [:projection/view :view/research-context-validation :status]))
          "tampered context is reported as failed by the existing domain verifier"))))

(deftest network-adapter-preserves-pilot-profile-identities
  (let [f (fixture)
        method-profile (pilot/build-profile (:config f) (:comparison f))
        adapted-profile (pilot-adapter/build-profile (:config f) (:comparison f))
        policy (challenges/build-control-policy (:config f) [])
        controlled (pilot-adapter/build-controlled-profile (:config f) method-profile policy [])
        expected-body {:artifact/schema "researcher-shortfall-controlled-pilot.v1"
                       :configuration/root (:artifact/root (:config f))
                       :pilot/profile method-profile
                       :control-policy/root (:artifact/root policy)
                       :activation/history-root (:activation/history-root policy)}
        expected-root (reference/sha256-ref
                       (canonical/domain-hash "researcher-shortfall-controlled-pilot.v1"
                                              expected-body))]
    (is (= method-profile adapted-profile))
    (is (= expected-root (:artifact/root controlled)))
    (is (= expected-body (dissoc controlled :artifact/root)))))

(deftest challenge-001-scope-candidate-is-bounded-and-non-admitting
  (let [candidate (scope-candidate)
        comparison (pilot/execute-comparison (candidate-inputs))
        checked (pilot/validate-challenge-001-scope-candidate! candidate comparison)]
    (is (= :valid-candidate-input (:scope/status checked)))
    (is (= :counterexample-found (:result/classification checked)))
    (is (true? (:falsification-condition-met? checked)))
    (is (true? (:novelty/review-required? checked)))
    (is (= (:artifact/root comparison) (get-in checked [:witness :comparison/root])))
    (is (= 12N (get-in checked [:witness :maximum-difference])))
    ;; The boundary classification is supported, not a falsification and not
    ;; an authority/reward transition.
    (let [zero-inputs (mapv #(assoc % :available 0) (candidate-inputs))
          zero (pilot/execute-comparison zero-inputs)
          zero-checked (pilot/validate-challenge-001-scope-candidate! candidate zero)]
      (is (= :supported (:result/classification zero-checked)))
      (is (false? (:falsification-condition-met? zero-checked)))
      (is (empty? (get-in zero-checked [:witness :rows]))))
    ;; Fresh arithmetic outside the proposed bounded domain is rejected.
    (let [out-of-domain (mapv #(-> %
                                   (assoc-in [:rows 0 :requested] 1000001)
                                   (assoc-in [:rows 0 :weight] 1000001))
                              (candidate-inputs))
          comparison-outside (pilot/execute-comparison out-of-domain)]
      (is (thrown? clojure.lang.ExceptionInfo
                   (pilot/validate-challenge-001-scope-candidate! candidate comparison-outside))))
    ;; A same-policy pair cannot stand in for the specifically declared contrast.
    (let [same-policy (mapv #(assoc % :redistribution-policy :unallocated)
                            (candidate-inputs))
          comparison-same-policy (pilot/execute-comparison same-policy)]
      (is (thrown? clojure.lang.ExceptionInfo
                   (pilot/validate-challenge-001-scope-candidate! candidate comparison-same-policy))))
    ;; The exact published calibration root remains ineligible.
    (is (thrown-with-msg? clojure.lang.ExceptionInfo
                          #"calibration-case-not-qualifying"
                          (pilot/validate-challenge-001-scope-candidate!
                           candidate (pilot/execute-comparison (inputs)))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (pilot/validate-challenge-001-scope-candidate!
                  (assoc candidate :challenge/title "substituted without rerooting") comparison)))
    (is (thrown? clojure.lang.ExceptionInfo
                 (pilot/validate-challenge-001-scope-candidate!
                  (reroot-candidate (assoc-in candidate [:input-domain :allocation-row-count :maximum] 99))
                  comparison)))))

(deftest challenge-001-profile-binds-candidate-scope-at-admission-and-replay
  (let [f (challenge-001-fixture)
        profile (:profile f)
        candidate (:candidate f)
        definition (:definition f)
        validate #(pilot/validate-context! (:config f) profile
                                           (:artifact/root definition) %1 %2)]
    (is (= pilot/challenge-001-profile-schema (:artifact/schema profile)))
    (is (= (:candidate/root candidate) (:scope/candidate-root profile)))
    (is (= :proposed-not-authorized
           (get-in profile [:scope/candidate :candidate/status])))
    (is (map? (validate (:context f) (:evidence f))))
    (let [directory (.toFile (Files/createTempDirectory "challenge-001-profile-cli-"
                                                        (make-array java.nio.file.attribute.FileAttribute 0)))
          path #(str directory "/" %)]
      (spit (path "config.edn") (pr-str (:config f)))
      (spit (path "candidate.edn") (pr-str candidate))
      (doseq [[index request] (map-indexed vector (:requests (:comparison f)))]
        (spit (path (str "request-" index ".edn")) (pr-str request)))
      (let [cli-profile (edn/read-string
                         (with-out-str
                           (pilot-cli/-main "challenge-001-profile"
                                            (path "config.edn") (path "candidate.edn")
                                            (path "request-0.edn") (path "request-1.edn"))))]
        (is (= profile cli-profile)))
      (doseq [file (reverse (file-seq directory))] (.delete file)))
    (let [initial (before-submission f)
          valid-history (submission f initial (:context f))
          directory (.toFile (Files/createTempDirectory "challenge-001-in-bound-admission-"
                                                        (make-array java.nio.file.attribute.FileAttribute 0)))
          path #(str directory "/" %)
          gate #(pilot-adapter/replay %1 profile %2 (:evidence f))]
      (spit (path "config.edn") (pr-str (:config f)))
      (spit (path "history.edn") (pr-str initial))
      (spit (path "action.edn") (pr-str (last valid-history)))
      (is (map? (cli/apply-checked-file! (path "config.edn") (path "history.edn")
                                         (path "action.edn") nil gate)))
      (is (= valid-history (edn/read-string (slurp (path "history.edn")))))
      (doseq [file (reverse (file-seq directory))] (.delete file)))
    (is (= (:state (pilot-adapter/replay (:config f) profile
                                         (submission f (before-submission f) (:context f))
                                         (:evidence f)))
           (challenges/replay (:config f)
                              (submission f (before-submission f) (:context f)))))
    (let [outside-inputs (mapv #(-> %
                                    (assoc-in [:rows 0 :requested] 1000001)
                                    (assoc-in [:rows 0 :weight] 1000001))
                               (candidate-inputs))
          outside (pilot/execute-comparison outside-inputs)
          outside-context (pilot/build-context (:metadata f) outside)]
      (is (thrown? clojure.lang.ExceptionInfo
                   (pilot/validate-context! (:config f) profile
                                            (:artifact/root definition) outside-context
                                            {(:artifact/root outside) outside}))))
    (let [changed-candidate (assoc-in profile [:scope/candidate :input-domain
                                               :allocation-row-count :maximum] 99)
          changed-profile (reroot changed-candidate)]
      (is (thrown? clojure.lang.ExceptionInfo
                   (pilot/validate-profile! (:config f) changed-profile))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (pilot-cli/build-challenge-001-profile
                  (:config (fixture)) candidate (:comparison f))))
    (let [comparison (:comparison f)
          tampered (update-in comparison [:results 0 :rows 0 :allocated] inc)
          tampered (assoc tampered :artifact/root
                          (reference/sha256-ref
                           (canonical/domain-hash (:artifact/schema tampered)
                                                  (dissoc tampered :artifact/root))))]
      (is (thrown? clojure.lang.ExceptionInfo
                   (pilot/validate-challenge-001-scope-candidate! candidate tampered))))))

(deftest challenge-001-out-of-scope-submission-does-not-change-history
  (let [f (challenge-001-fixture)
        initial (before-submission f)
        outside-inputs (mapv #(-> %
                                  (assoc-in [:rows 0 :requested] 1000001)
                                  (assoc-in [:rows 0 :weight] 1000001))
                             (candidate-inputs))
        outside (pilot/execute-comparison outside-inputs)
        context (pilot/build-context (:metadata f) outside)
        proposed (submission f initial context)
        directory (.toFile (Files/createTempDirectory "challenge-001-bounds-"
                                                      (make-array java.nio.file.attribute.FileAttribute 0)))
        path #(str directory "/" %)
        gate #(pilot-adapter/replay %1 (:profile f) %2
                                    {(:artifact/root outside) outside})]
    (spit (path "config.edn") (pr-str (:config f)))
    (spit (path "history.edn") (pr-str initial))
    (spit (path "action.edn") (pr-str (last proposed)))
    (let [before (slurp (path "history.edn"))]
      (is (thrown? clojure.lang.ExceptionInfo
                   (cli/apply-checked-file! (path "config.edn") (path "history.edn")
                                            (path "action.edn") nil gate)))
      (is (= before (slurp (path "history.edn")))))))

(deftest signed-economic-evidence-remains-separate-from-review-and-reward
  (let [f (fixture) history (submission f (before-submission f) (:context f))
        checked (pilot-adapter/replay (:config f) (:profile f) history (:evidence f))
        submitted (#'helpers/latest f history)
        reviewed (#'helpers/approve f history (:definition f) submitted :accepted :eligible)
        final (pilot-adapter/replay (:config f) (:profile f) reviewed (:evidence f))]
    (is (= (:state checked) (challenges/replay (:config f) history)))
    (is (empty? (get-in checked [:state :reviews])))
    (is (= 1 (count (:replay/nodes checked))))
    (is (= :validated (get-in checked [:replay/nodes 0 :extensions :forensic/role])))
    (is (= :counterexample-found (get-in submitted [:claim :research-claim/result :result/classification])))
    (is (some? (get-in (#'helpers/latest f reviewed) [:obligation :researcher-reward-obligation/root])))
    (is (= (:state final) (challenges/replay (:config f) reviewed)))
    (let [recovered (pilot-adapter/replay (:config f) (:profile f) (edn/read-string (pr-str reviewed))
                                          (edn/read-string (pr-str (:evidence f))))]
      (is (= (:state final) (:state recovered)))
      (is (= (mapv :node-hash (:replay/nodes final))
             (mapv :node-hash (:replay/nodes recovered)))))))

(deftest method-gate-rejects-rooted-but-false-results-and-policy-substitution
  (let [f (fixture) context (:context f)
        validate #(pilot/validate-context! (:config f) (:profile f) (:artifact/root (:definition f)) % (:evidence f))]
    (is (map? (validate context)))
    (doseq [[path value] [[[:analysis-output/result :result/value] 99]
                          [[:analysis-output/result :result/witness-root] (:method/root (:comparison f))]
                          [[:analysis-output/result :result/case-root] (:method/root (:comparison f))]
                          [[:analysis-output/evidence-root] (:method/root (:comparison f))]
                          [[:analysis-engine/version] "wrong"]]]
      (let [output (assoc-in (:analysis-output context) path value)
            changed (assoc context :analysis-output
                           (assoc output :research-analysis-output/root (analysis/output-root output)))]
        (when (= path [:analysis-output/result :result/value])
          ;; Generic provenance verification alone cannot establish arithmetic.
          (is (analysis/verification-valid? (analysis/verify-output changed) (:analysis-output changed))))
        (is (thrown? clojure.lang.ExceptionInfo (validate changed)))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (pilot/validate-context! (:config f) (:profile f) (:artifact/root (:definition f)) context {})))
    (is (thrown? clojure.lang.ExceptionInfo
                 (pilot/validate-context! (:config f)
                                          (reroot (assoc (:profile f) :allocation-policy/roots [pilot/method-root]))
                                          (:artifact/root (:definition f)) context (:evidence f))))
    (let [changed (pilot/build-context (assoc (:metadata f) :runner-root pilot/method-root) (:comparison f))]
      (is (map? (validate changed)))
      (is (= (get-in context [:analysis-output :analysis-output/evidence-root])
             (get-in changed [:analysis-output :analysis-output/evidence-root]))))))

(deftest published-calibration-case-cannot-qualify-as-a-contribution
  (let [f (fixture)
        calibration (pilot/execute-comparison (inputs))
        metadata (:metadata f)
        context (pilot/build-context metadata calibration)
        evidence {(:artifact/root calibration) calibration}]
    (is (some #{(:case/root calibration)}
              (:excluded-calibration-case/roots (:profile f))))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo
                          #"calibration-case-not-qualifying"
                          (pilot/validate-context! (:config f) (:profile f)
                                                   (:artifact/root (:definition f)) context evidence)))))

(deftest failed-method-admission-leaves-durable-history-byte-exact
  (let [f (fixture) history (before-submission f)
        good (submission f history (:context f))
        directory (.toFile (Files/createTempDirectory "shortfall-admission-" (make-array java.nio.file.attribute.FileAttribute 0)))
        path #(str directory "/" %)
        check #(pilot-adapter/replay %1 (:profile f) %2 (:evidence f))]
    (spit (path "config.edn") (pr-str (:config f)))
    (spit (path "history.edn") (pr-str history))
    (spit (path "action.edn") (pr-str (last good)))
    (let [bytes (slurp (path "history.edn"))]
      (is (thrown? clojure.lang.ExceptionInfo
                   (cli/apply-checked-file! (path "config.edn") (path "history.edn") (path "action.edn") nil
                                            #(pilot-adapter/replay %1 (:profile f) %2 {}))))
      (is (= bytes (slurp (path "history.edn")))))
    (is (map? (cli/apply-checked-file! (path "config.edn") (path "history.edn") (path "action.edn") nil check)))
    (is (= good (edn/read-string (slurp (path "history.edn")))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (cli/apply-checked-file! (path "config.edn") (path "history.edn") (path "action.edn") nil check)))))

(deftest controlled-history-composes-with-the-shortfall-arithmetic-gate
  (let [f (fixture)
        submitted-history (submission f (before-submission f) (:context f))
        submission-body (#'helpers/latest f submitted-history)
        reviewed-history (#'helpers/approve f submitted-history (:definition f)
                                            submission-body :accepted :eligible)
        activation-history reviewed-history
        control-policy (challenges/build-control-policy (:config f) activation-history)
        profile (pilot-adapter/build-controlled-profile (:config f) (:profile f) control-policy activation-history)
        state (challenges/replay (:config f) reviewed-history)
        review (get-in state [:reviews (:submission/root submission-body)])
        withdrawal-payload (#'helpers/withdraw-payload submission-body review)
        controlled-state (challenges/replay-controlled (:config f) control-policy activation-history)
        unsigned (challenges/control-action (:config f) control-policy (:history/root controlled-state)
                                            :withdraw-review "withdraw-shortfall-review" withdrawal-payload)
        signed (#'helpers/signed unsigned (:reviewer f))
        history (:history (challenges/append-controlled-action (:config f) control-policy activation-history signed))
        result (pilot-adapter/replay-controlled (:config f) profile control-policy history (:evidence f))]
    (is (= 1 (count (filter #(= :submit (:action/kind %)) history))))
    (is (= 2 (count (filter #(= :validated (get-in % [:extensions :forensic/role]))
                            (:replay/nodes result)))))
    (is (= 1 (count (get-in result [:state :withdrawals]))))
    (is (= (challenges/replay-controlled (:config f) control-policy history) (:state result)))
    (is (:valid? (node/validate-node-dag (:replay/nodes result))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (pilot-adapter/replay-controlled (:config f) profile
                                                  (assoc control-policy :artifact/root (reference/sha256-ref "wrong"))
                                                  history (:evidence f))))
    (let [directory (.toFile (Files/createTempDirectory "controlled-shortfall-" (make-array java.nio.file.attribute.FileAttribute 0)))
          path #(str directory "/" %)
          action (last history)]
      (spit (path "config.edn") (pr-str (:config f)))
      (spit (path "profile.edn") (pr-str profile))
      (spit (path "policy.edn") (pr-str control-policy))
      (spit (path "history.edn") (pr-str activation-history))
      (spit (path "action.edn") (pr-str action))
      (spit (path "evidence.edn") (pr-str (:evidence f)))
      (let [before (slurp (path "history.edn"))]
        (is (thrown? clojure.lang.ExceptionInfo
                     (cli/apply-controlled-checked-file!
                      (path "config.edn") (path "policy.edn") (path "history.edn") (path "action.edn") nil
                      #(pilot-adapter/replay-controlled %1 profile control-policy %2 {}))))
        (is (= before (slurp (path "history.edn")))))
      (is (map? (cli/apply-controlled-checked-file!
                 (path "config.edn") (path "policy.edn") (path "history.edn") (path "action.edn") nil
                 #(pilot-adapter/replay-controlled %1 profile control-policy %2 (:evidence f)))))
      (is (= history (edn/read-string (slurp (path "history.edn"))))))))

(deftest devtest-approval-signatures-bind-the-current-payload-without-authorizing-it
  (let [payload (edn/read-string
                 (slurp "examples/researcher-challenges/shortfall-stress/challenge-001-approval-payload.v1.edn"))
        bundle (edn/read-string
                (slurp "examples/researcher-challenges/shortfall-stress/challenge-001-approval-signatures.devtest.v1.edn"))
        signatures (:signatures bundle)
        root (:approval/root payload)
        expected-root (reference/sha256-ref
                       (canonical/domain-hash (:artifact/schema payload)
                                              (dissoc payload :approval/root)))
        public-key-content (mapv :public-key/content signatures)
        public-key-bytes (mapv #(.getEncoded (signing/parse-public-key-content %))
                               public-key-content)
        operator (first signatures)
        reviewer (second signatures)
        operator-signature (:signature/hex operator)
        tampered-signature (str (subs operator-signature 0 (dec (count operator-signature)))
                                (if (= \0 (last operator-signature)) \1 \0))]
    (is (= root expected-root))
    (is (= root (:approval/root bundle)))
    (is (= [:operator :reviewer] (mapv :role signatures)))
    (is (= 2 (count (set public-key-bytes))))
    (is (reference/valid-sha256-ref? root))
    (is (not (reference/valid-sha256-ref? "sha256:not-a-root")))
    (is (signing/verify-signature-with-public-key-content
         root operator-signature (:public-key/content operator)))
    (is (signing/verify-signature-with-public-key-content
         root (:signature/hex reviewer) (:public-key/content reviewer)))
    (is (not (signing/verify-signature-with-public-key-content
              root operator-signature (:public-key/content reviewer))))
    (is (not (signing/verify-signature-with-public-key-content
              root (:signature/hex reviewer) (:public-key/content operator))))
    (is (not (signing/verify-signature-with-public-key-content
              (str root "stale") operator-signature (:public-key/content operator))))
    (is (not (signing/verify-signature-with-public-key-content
              root tampered-signature (:public-key/content operator))))
    (is (= :test-only-not-owner-authorization (:demo/status bundle)))
    (is (false? (:activation/authorized? bundle)))))
