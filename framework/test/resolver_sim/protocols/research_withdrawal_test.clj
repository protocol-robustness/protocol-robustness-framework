(ns resolver-sim.protocols.research-withdrawal-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [clojure.java.io :as io]
            [clojure.data.json :as json]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.evidence.chain :as chain]
            [resolver-sim.io.atomic-file :as atomic-file]
            [resolver-sim.io.resource-path :as resource-path]
            [resolver-sim.evidence.config :as evcfg]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.commands.scenario :as scenario-command]
            [resolver-sim.commands.scenario-run :as scenario-run]
            [clojure.java.io :as java-io]
            [resolver-sim.scenario.runner :as scenario-runner]
            [resolver-sim.scenario.suites :as suites]
            [resolver-sim.protocols.registry :as registry]
            [resolver-sim.research.challenge-reference :as challenge]
            [resolver-sim.protocols.research.extension]))

(def scenario-file "examples/researcher-incentive/eas-08/withdrawal-challenge-run.edn")

(defn- scenario [] (edn/read-string (slurp scenario-file)))

(defn- semantic-result [result]
  (let [world (get-in result [:trace (dec (:events-processed result)) :world])]
    {:outcome (:outcome result)
     :events-processed (:events-processed result)
     :event-results (mapv #(select-keys % [:seq :action :result :invariants-ok?])
                          (:trace result))
     :challenge/stages (->> (:trace result)
                            (keep #(get-in % [:world :research/challenge :workflow/stage]))
                            (partition-by identity)
                            (map first)
                            vec)
     :settlement (select-keys (:research/settlement world) [:cash :restricted :paid])
     :withdrawal-attempts (:research/withdrawal-attempts world)
     :challenge (some-> (:research/challenge world)
                        (select-keys [:root :workflow/input-root :workflow/status
                                      :accounting-review/root
                                      :accounting :invariants :relationship-records]))
     :accounting-review (some-> (:research/accounting-review world)
                                (select-keys [:valid? :evidence/root
                                              :cross-history-consistent?
                                              :allocation :realized :candidate-b
                                              :retained-recovery]))
     :composition (some-> (:research/composition world)
                          (select-keys [:composition/valid? :composition/root
                                        :composition/phase-roots])
                          (update :composition/phases
                                  (fn [_]
                                    (mapv #(select-keys % [:phase :status])
                                          (get-in world [:research/composition
                                                         :composition/phases])))))}))

(deftest complete-withdrawal-and-challenge-replay-is-persisted-and-reproducible
  (let [adapter (registry/get-protocol "research-v1")
        input (scenario)
        root (.toFile (java.nio.file.Files/createTempDirectory
                       "eas-08-replay-" (make-array java.nio.file.attribute.FileAttribute 0)))
        stored (binding [evcfg/*artifact-dir* (.getAbsolutePath root)]
                 (replay/replay-with-protocol adapter input
                                              {:run-id "eas-08-reference" :allow-dirty? true}))
        replay-result-path (io/file root "replay-result.json")
        _ (atomic-file/write-text! replay-result-path
                                   (replay/result->json-str stored)
                                   {:replace? false})
        persisted-result (json/read-str (slurp replay-result-path) :key-fn keyword)
        reproduction (replay/replay-events adapter input
                                           {:run-id "eas-08-independent-reproduction"})
        trace (:trace stored)
        final-world (get-in (last trace) [:world])
        settlement (get final-world :research/settlement)
        workflow (get final-world :research/challenge)
        evidence-registry (json/read-str (slurp (io/file root "evidence-registry.json"))
                                         :key-fn keyword)
        files (->> (file-seq root) (filter #(.isFile %)) vec)]
    (testing "normal replay records each allocation, reproduction, payout and challenge transition"
      (is (= :pass (:outcome stored)))
      (is (= 13 (:events-processed stored)))
      (is (= (vec (range 13)) (mapv :seq trace)))
      (is (= 0 (get-in stored [:metrics :invariant-violations])))
      (is (= {:alice 35 :bob 21 :carol 14}
             (get-in final-world [:research/reproduction :rows])))
      (is (= {:alice 35 :bob 21 :carol 14} (:paid settlement)))
      (is (= 1 (count (:research/withdrawal-attempts final-world))))
      (is (= :transfer-failed
             (get-in final-world [:research/withdrawal-attempts 0 :status])))
      (is (= :replayed (get-in final-world [:research/transitions 4 :evidence :status])))
      (is (= 0 (:cash settlement)))
      (is (= 10 (:restricted settlement)))
      (is (= 30 (get-in final-world [:research/allocation :unmet-request])))
      (is (= :complete (:workflow/status workflow)))
      (is (= :settled (:workflow/stage workflow)))
      (is (= :ratified (get-in workflow
                               [:prior-ratification :ratification/status])))
      (is (= (get-in workflow [:prior-ratification :ratification/target-root])
             (get-in workflow [:challenge :challenge/target-root])))
      (is (= (get-in workflow [:prior-ratification :ratification/target-root])
             (get-in workflow [:successor-target :target/predecessor-root])))
      (is (= 2 (get-in workflow
                       [:prior-ratification :ratification/approval-count])))
      (is (empty? (get-in workflow
                          [:prior-ratification :ratification/challenge-records])))
      (is (= (get-in final-world [:research/accounting-review :evidence/root])
             (:accounting-review/root workflow)))
      (is (= {:organisation/a {:required 1 :approved 1}
              :organisation/b {:required 1 :approved 1}}
             (get-in workflow
                     [:successor-ratification :ratification/organisation-approval-counts])))
      (is (= :accepted (get-in workflow [:responsibility/consent :status])))
      (is (= 1 (get-in workflow [:responsibility/consent :history/sequence])))
      (is (ref/valid-sha256-ref?
           (get-in workflow [:responsibility/consent :decision/root])))
      (is (= [:admitted :adjudicated :settled]
             (:challenge/stages (semantic-result stored))))
      (let [relationships (get-in workflow [:relationship-records :successor])]
        (is (= 3 (count relationships)))
        (is (= (:relationship/root (first relationships))
               (:relationship/supersedes-root (second relationships))))
        (is (= 900 (:relationship/valid-until (nth relationships 2))))
        (is (every? ref/valid-sha256-ref?
                    (map :relationship/root relationships)))
        (is (seq (get-in workflow [:successor-ratification
                                   :ratification/challenge-records 0
                                   :eligibility-basis-roots]))))
      (is (:composition/valid? (:research/composition final-world)))
      (let [review (:research/accounting-review final-world)]
        (is (:valid? review))
        (is (ref/valid-sha256-ref? (:evidence/root review)))
        (is (:cross-history-consistent? review))
        (is (get-in review [:allocation :verification :verified?]))
        (is (get-in review [:realized :verification :verified?]))
        (is (false? (get-in review [:candidate-b :verification :verified?])))
        (is (false? (get-in review [:candidate-b :verification :checks :restricted-capital])))
        (is (= :unresolved (get-in review [:retained-recovery :status])))
        (is (true? (get-in review [:retained-recovery :checks
                                   :rust-clojure-replay-semantic-equal])))
        (is (false? (get-in review [:retained-recovery :recorded-source-replay-equal?]))))
      (is (= 5 (count (get-in final-world [:research/composition :composition/phase-roots]))))
      (is (ref/valid-sha256-ref?
           (get-in final-world [:research/composition :composition/root])))
      (is (= {:challenger/opening 500 :challenger/after-post 400
              :challenger/closing 500 :reserve/closing 0 :bond/held 0}
             (:accounting workflow)))
      (is (every? true? (vals (:invariants workflow)))))
    (testing "independent replay has the same semantic trace and evidence was written"
      (is (= "pass" (:outcome persisted-result)))
      (is (= "13" (:events-processed persisted-result)))
      (is (= 13 (count (:trace persisted-result))))
      (is (= (semantic-result stored) (semantic-result reproduction)))
      (is (ref/valid-sha256-ref?
           (get-in (semantic-result stored) [:composition :composition/root])))
      (is (seq files))
      (is (>= (:evidence-count evidence-registry) 13))
      (is (:valid (chain/verify-registry-hash evidence-registry)))
      (is (some #(re-find #"evidence|chain|cursor" (.getName %)) files)))))

(deftest registered-strict-suite-qualifies-positive-and-intended-negative-controls
  (let [paths (suites/suite-paths :eas-08-withdrawal-challenge)
        entries (mapv (fn [path]
                        (let [scenario (resource-path/edn-read path)]
                          {:name (:scenario-id scenario) :scenario scenario}))
                      paths)
        adapter (registry/get-protocol (suites/suite-protocol-id
                                        :eas-08-withdrawal-challenge))
        result (scenario-runner/run-collection
                {:entries entries
                 :replay-fn #(replay/replay-events adapter % {:run-id "eas-08-suite"})}
                {:strict-qualification? true})
        forfeit (second (:results result))
        held (nth (:results result) 2)
        stale-interaction (nth (:results result) 3)
        unknown-independence (nth (:results result) 4)
        missing-consent (nth (:results result) 5)
        wrong-consent (nth (:results result) 6)
        truncated-consent-history (nth (:results result) 7)
        negative (nth (:results result) 8)
        liveness (nth (:results result) 9)
        accounting-gate (nth (:results result) 10)
        quota-deficient (nth (:results result) 11)]
    (is (= 13 (:total result)))
    (is (:ok? result))
    (is (:pass? (first (:results result))))
    (is (true? (get-in (first (:results result))
                       [:replay-result :world :research/accounting-review :valid?])))
    (is (false? (get-in (first (:results result))
                        [:replay-result :world :research/accounting-review
                         :candidate-b :verification :verified?])))
    (is (= :unresolved (get-in (first (:results result))
                               [:replay-result :world :research/accounting-review
                                :retained-recovery :status])))
    (is (true? (get-in (first (:results result))
                       [:replay-result :world :research/accounting-review
                        :retained-recovery :actual-source-replay-equal?])))
    (is (false? (get-in (first (:results result))
                        [:replay-result :world :research/accounting-review
                         :retained-recovery :recorded-source-replay-equal?])))
    (is (= :accepted (get-in (first (:results result))
                             [:replay-result :world :research/challenge
                              :responsibility/consent :status])))
    (is (:pass? forfeit))
    (is (= :complete (get-in forfeit [:replay-result :world :research/challenge :workflow/status])))
    (is (= :forfeit (get-in forfeit [:replay-result :world :research/challenge
                                     :bond/settlement :disposition])))
    (is (= {:challenger/opening 500 :challenger/after-post 400
            :challenger/closing 400 :reserve/closing 100 :bond/held 0}
           (get-in forfeit [:replay-result :world :research/challenge :accounting])))
    (is (:pass? held))
    (is (= :held (get-in held [:replay-result :world :research/challenge :workflow/status])))
    (is (= :inconclusive
           (get-in held [:replay-result :world :research/challenge :challenge/adjudication])))
    (is (nil? (get-in held [:replay-result :world :research/challenge :oracle/challenge-valid?])))
    (is (not (contains? (get-in held [:replay-result :world :research/challenge
                                      :strategy/participant-view])
                        :oracle/challenge-valid?)))
    (is (= :held
           (get-in held [:replay-result :world :research/challenge :bond/settlement :disposition])))
    (is (= :contested-unresolved
           (get-in held [:replay-result :world :research/challenge
                         :prior-ratification :ratification/status])))
    (is (= {:challenger/opening 500 :challenger/after-post 400
            :challenger/closing 400 :reserve/closing 0 :bond/held 100}
           (get-in held [:replay-result :world :research/challenge :accounting])))
    (is (every? true?
                (vals (get-in held [:replay-result :world :research/challenge :invariants]))))
    (is (:pass? stale-interaction))
    (is (= [{:seq 4 :action "research-challenge-adjudicate"
             :error :research-transition-rejected}]
           (get-in stale-interaction [:replay-result :expected-error-analysis :matched])))
    (is (= :rejected (get-in stale-interaction [:replay-result :trace 4 :result])))
    (is (= :ratification-inputs-invalid
           (get-in stale-interaction [:replay-result :trace 4 :extra :reason])))
    (is (= :admitted
           (get-in stale-interaction [:replay-result :trace 3 :world
                                      :research/challenge :workflow/stage])))
    (is (:pass? unknown-independence))
    (is (= [{:seq 4 :action "research-challenge-adjudicate"
             :error :research-challenge-adjudication-invalid}]
           (get-in unknown-independence [:replay-result :expected-error-analysis :matched])))
    (is (= :admitted
           (get-in unknown-independence [:replay-result :trace 3 :world
                                         :research/challenge :workflow/stage])))
    (doseq [[negative-consent reason]
            [[missing-consent :responsibility-consent-required]
             [wrong-consent :invalid-or-unauthorized-signature]
             [truncated-consent-history :checkpoint-mismatch]]]
      (is (:pass? negative-consent))
      (is (= reason (get-in negative-consent [:replay-result :trace 7 :extra :reason])))
      (is (= [{:seq 7 :action "research-challenge-admit"
               :error :research-transition-rejected}]
             (get-in negative-consent [:replay-result :expected-error-analysis :matched])))
      (is (= :rejected (get-in negative-consent [:replay-result :trace 7 :result])))
      (is (nil? (get-in negative-consent [:replay-result :trace 7 :world
                                          :research/challenge]))))
    (is (:pass? negative))
    (is (= :invariant-violation (get-in negative [:replay-result :halt-reason])))
    (is (= :fail (get-in negative [:replay-result :outcome])))
    (is (pos? (get-in negative [:replay-result :metrics :invariant-violations])))
    (is (= :invariant-violation (:expected-halt-reason negative)))
    (is (:pass? liveness))
    (is (= 6 (get-in liveness [:replay-result :events-processed])))
    (is (= {:alice 35 :bob 21 :carol 14}
           (get-in liveness [:replay-result :world :research/settlement :paid])))
    (is (= 10 (get-in liveness [:replay-result :world :research/settlement :restricted])))
    (is (= 3 (count (get-in liveness
                            [:replay-result :world :research/self-service-payments]))))
    (is (= :completed (get-in liveness
                              [:replay-result :world :research/operator-liveness :status])))
    (is (true? (get-in liveness
                       [:replay-result :world :research/operator-liveness :valid?])))
    (is (:pass? accounting-gate))
    (is (= [{:seq 7 :action "research-accounting-review"
             :error :research-transition-rejected}
            {:seq 9 :action "research-challenge-adjudicate"
             :error :research-ratification-accounting-unqualified}]
           (get-in accounting-gate [:replay-result :expected-error-analysis :matched])))
    (is (= :rejected (get-in accounting-gate [:replay-result :trace 9 :result])))
    (is (= :admitted
           (get-in accounting-gate [:replay-result :trace 9 :world
                                    :research/challenge :workflow/stage])))
    (is (:pass? quota-deficient))
    (is (= [{:seq 10 :action "research-challenge-adjudicate"
             :error :research-challenge-adjudication-invalid}]
           (get-in quota-deficient [:replay-result :expected-error-analysis :matched])))
    (is (= :rejected (get-in quota-deficient [:replay-result :trace 10 :result])))
    (is (= {:required 1 :approved 0}
           (get-in quota-deficient
                   [:replay-result :trace 10 :extra :successor-ratification
                    :ratification/organisation-approval-counts :organisation/b])))
    (is (= :contested-unresolved
           (get-in quota-deficient
                   [:replay-result :trace 10 :extra :successor-ratification
                    :ratification/status])))
    (is (= :admitted
           (get-in quota-deficient [:replay-result :trace 10 :world
                                    :research/challenge :workflow/stage])))))

(deftest reference-policy-root-matches-the-root-fixtures-are-bound-to
  ;; Consents bind to the target root, which commits the policy. If the policy
  ;; encoding changes, every signed consent stops verifying, so pin it.
  (let [fixture (get-in (resource-path/edn-read
                         "examples/researcher-incentive/eas-08/withdrawal-challenge-forfeit.edn")
                        [:protocol-params :responsibility-consent])
        challenge-input {:subject-root "sha256:0000000000000000000000000000000000000000000000000000000000000001"
                         :responsibility-consent nil}]
    (is (= challenge/responsibility-policy-root (get-in fixture [:policy :artifact/root])))
    (is (= challenge/responsibility-validation-root (get-in fixture [:policy :validation-root])))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"consent is required"
                          (challenge/execute-reference
                           (assoc challenge-input :stop-after :admitted))))))

(deftest owner-self-service-after-timeout-rejects-another-actor-through-generic-runner
  (let [base (edn/read-string
              (slurp "examples/researcher-incentive/eas-08/withdrawal-operator-timeout.edn"))
        cases [{:id "wd-13-wrong-actor"
                :scenario (-> base
                              (assoc-in [:events 2 :agent] "mallory")
                              (assoc-in [:events 2 :params :authorized?] true)
                              (update :agents conj {:id "mallory"
                                                    :address "research:mallory"
                                                    :strategy "adversarial"}))
                ;; Mallory's rejected settle leaves alice unpaid, so liveness-close
                ;; must reject: its rule requires every funded owner paid via fallback
                :expected-errors [{:seq 2 :action "research-withdrawal-settle" :error :unauthorized}
                                  {:seq 5 :action "research-withdrawal-liveness-close"
                                   :error :research-operator-liveness-incomplete}]}
               {:id "wd-13-outside-delay-bound"
                :expected-errors [{:seq 2 :action "research-withdrawal-settle" :error :unauthorized}]
                :scenario (-> base
                              (assoc-in [:events 2 :time] 1031)
                              (update :events #(subvec % 0 3)))}]
        adapter (registry/get-protocol "research-v1")]
    (doseq [{:keys [id scenario expected-errors]} cases]
      (let [input (assoc scenario :expected-errors expected-errors)
            result (scenario-runner/run-collection
                    {:entries [{:name (:scenario-id input) :scenario input}]
                     :replay-fn #(replay/replay-events adapter % {:run-id id})}
                    {:strict-qualification? true})
            replay-result (get-in result [:results 0 :replay-result])]
        (is (:ok? result))
        (is (:pass? (first (:results result))))
        (is (= expected-errors
               (get-in replay-result [:expected-error-analysis :matched])))
        (is (nil? (get-in replay-result [:trace 2 :world :research/settlement :paid :alice])))))))

(deftest suite-protocol-resolution-requires-an-explicit-registered-mapping
  (is (= "research-v1"
         (suites/suite-protocol-id :eas-08-withdrawal-challenge)))
  (let [error (try
                (suites/suite-protocol-id :suite/not-registered)
                nil
                (catch clojure.lang.ExceptionInfo e e))]
    (is (= :suite/not-registered (:suite (ex-data error))))
    (is (false? (:registered? (ex-data error))))))

(deftest challenge-stage-rejects-changed-adjudication-inputs
  (let [input (scenario)
        changed-input (-> input
                          (assoc-in [:events 10 :params :oracle/challenge-valid?] false)
                          (update :events #(subvec % 0 11))
                          (assoc :expected-errors
                                 [{:seq 10 :action "research-challenge-adjudicate"
                                   :error :research-challenge-adjudication-invalid}]))
        result (replay/replay-events (registry/get-protocol "research-v1") changed-input
                                     {:run-id "eas-challenge-stage-input-mismatch"})
        before (get-in result [:trace 9 :world :research/challenge])
        after (get-in result [:trace 10 :world :research/challenge])]
    (is (= :pass (:outcome result)))
    (is (= [{:seq 10 :action "research-challenge-adjudicate"
             :error :research-challenge-adjudication-invalid}]
           (get-in result [:expected-error-analysis :matched])))
    (is (= :admitted (:workflow/stage after)))
    (is (= (:workflow/input-root before) (:workflow/input-root after)))))

(deftest ordinary-scenario-command-persists-eas-state-and-seals-package
  (let [root (.toFile (java.nio.file.Files/createTempDirectory
                       "eas-08-normal-command-"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        slug (scenario-run/scenario-slug scenario-file)
        scenario-root (io/file root "scenarios" slug)
        result (scenario-command/run-argv [scenario-file "--run-root" (.getPath root)])]
    (try
      (let [completion (json/read-str (slurp (io/file root "completion.json")) :key-fn keyword)
            finalization (json/read-str
                          (slurp (io/file root "evidence/finalizations/run/evidence-finalization.json"))
                          :key-fn keyword)
            event-files (->> (file-seq (io/file scenario-root "forensic/event-evidence"))
                             (filter #(.isFile %))
                             (filter #(re-find #"transition-.*\.json$" (.getName %)))
                             (sort-by #(.getName %))
                             vec)
            composition-evidence (some (fn [file]
                                         (let [evidence (json/read-str (slurp file) :key-fn keyword)]
                                           (when (= 12 (:event/seq evidence)) evidence)))
                                       event-files)
            accounting-review-evidence (some (fn [file]
                                               (let [evidence (json/read-str (slurp file) :key-fn keyword)]
                                                 (when (= 7 (:event/seq evidence)) evidence)))
                                             event-files)
            world-final (json/read-str
                         (slurp (io/file scenario-root "state/world-final.json"))
                         :key-fn keyword)
            projected-world (:world world-final)
            metrics-summary (json/read-str
                             (slurp (io/file scenario-root "summaries/metrics.json"))
                             :key-fn keyword)
            mechanism-summary (json/read-str
                               (slurp (io/file scenario-root "summaries/mechanism-summary.json"))
                               :key-fn keyword)
            claimable-summary (json/read-str
                               (slurp (io/file scenario-root "summaries/claimable-classification.json"))
                               :key-fn keyword)
            challenge-states (->> event-files
                                  (map #(json/read-str (slurp %) :key-fn keyword))
                                  (filter #(<= 9 (:event/seq %) 11))
                                  (sort-by :event/seq)
                                  (map #(get-in % [:post-state :research/challenge]))
                                  vec)
            package-index (json/read-str (slurp (io/file root "manifest/run-package-index.json"))
                                         :key-fn keyword)
            artifact-registry (json/read-str (slurp (io/file root "manifest/artifacts.json"))
                                             :key-fn keyword)]
        (is (= :completed (:command/status result)))
        (is (= :pass (:scenario/outcome result)))
        (is (= "completed" (:lifecycle_status completion)))
        (is (= "verified" (get-in finalization [:verification :status])))
        (is (= 13 (count event-files)))
        (is (= "research-accounting-review"
               (get-in accounting-review-evidence [:inputs :event/action])))
        (is (true? (get-in accounting-review-evidence
                           [:post-state :research/accounting-review :valid?])))
        (is (= (get-in accounting-review-evidence
                       [:post-state :research/accounting-review :evidence/root])
               (:accounting-review/root (first challenge-states))))
        (is (every? #(= (get-in accounting-review-evidence
                                [:post-state :research/accounting-review :evidence/root])
                        (:accounting-review/root %))
                    challenge-states))
        (is (ref/valid-sha256-ref?
             (get-in accounting-review-evidence
                     [:post-state :research/accounting-review :evidence/root])))
        (is (= "unresolved"
               (get-in accounting-review-evidence
                       [:post-state :research/accounting-review :retained-recovery :status])))
        (is (true? (get-in accounting-review-evidence
                           [:post-state :research/accounting-review :retained-recovery
                            :checks :foundry-qualification-passed])))
        (is (= ["admitted" "adjudicated" "settled"]
               (mapv :workflow/stage challenge-states)))
        (is (every? #(= "accepted" (get-in % [:responsibility/consent :status]))
                    challenge-states))
        (is (= 1 (get-in (first challenge-states)
                         [:responsibility/consent :history/sequence])))
        (is (ref/valid-sha256-ref?
             (get-in (first challenge-states)
                     [:responsibility/consent :decision/root])))
        (is (= 1 (count (set (map :workflow/input-root challenge-states)))))
        (is (ref/valid-sha256-ref? (:workflow/input-root (first challenge-states))))
        (is (= "ratified"
               (get-in (second challenge-states)
                       [:prior-ratification :ratification/status])))
        (is (= "ratified-with-dissent"
               (get-in (second challenge-states)
                       [:successor-ratification :ratification/status])))
        (is (= {:organisation/a {:required 1 :approved 1}
                :organisation/b {:required 1 :approved 1}}
               (get-in (second challenge-states)
                       [:successor-ratification :ratification/organisation-approval-counts])))
        (let [relationships (get-in (second challenge-states)
                                    [:relationship-records :successor])]
          (is (= 3 (count relationships)))
          (is (= (:relationship/root (first relationships))
                 (:relationship/supersedes-root (second relationships))))
          (is (= 900 (:relationship/valid-until (nth relationships 2))))
          (is (every? ref/valid-sha256-ref? (map :relationship/root relationships))))
        (is (= "refund"
               (get-in (nth challenge-states 2) [:bond/settlement :disposition])))
        (is (= 500 (get-in (nth challenge-states 2) [:accounting :challenger/closing])))
        (is (every? true? (vals (:invariants (nth challenge-states 2)))))
        (is (true? (get-in composition-evidence
                           [:post-state :research/composition :composition/valid?])))
        (is (re-find #"transition-eas-08-complete-withdrawal-and-challenge-13\.json$"
                     (get-in world-final [:derived_from :state_source])))
        (is (= 35 (get-in projected-world [:settlement :paid :alice])))
        (is (= 21 (get-in projected-world [:settlement :paid :bob])))
        (is (= 14 (get-in projected-world [:settlement :paid :carol])))
        (is (= "ratified-with-dissent"
               (get-in projected-world [:challenge :successor-ratification :status])))
        (is (every? true? (vals (get-in projected-world
                                        [:challenge :invariants]))))
        (is (true? (get-in projected-world
                           [:accounting-review :retained-recovery
                            :checks :rust-clojure-replay-semantic-equal])))
        (is (not (contains? (get-in projected-world [:challenge])
                            :oracle/challenge-valid?)))
        (is (not (contains? projected-world :responsibility-consent)))
        (is (= {} (:metrics metrics-summary)))
        (is (= "not-applicable" (:summary_status mechanism-summary)))
        (is (= "research-v1" (:protocol_id claimable-summary)))
        (is (= "not-applicable" (:status claimable-summary)))
        (is (contains? (:artifacts package-index) :artifact-registry))
        (is (some #(= "execution.replay-output" (:id %)) (:artifacts artifact-registry))))
      (finally
        (doseq [file (reverse (file-seq root))]
          (java-io/delete-file file true))))))

(deftest ordinary-scenario-command-persists-quota-deficiency-diagnostic
  (let [root (.toFile (java.nio.file.Files/createTempDirectory
                       "eas-08-quota-deficient-command-"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        scenario-path "examples/researcher-incentive/eas-08/withdrawal-quota-deficient-ratification.edn"
        slug (scenario-run/scenario-slug scenario-path)
        scenario-root (io/file root "scenarios" slug)
        result (scenario-command/run-argv [scenario-path "--run-root" (.getPath root)])]
    (try
      (let [event-files (->> (file-seq (io/file scenario-root "forensic/event-evidence"))
                             (filter #(.isFile %))
                             (filter #(re-find #"transition-.*\.json$" (.getName %)))
                             vec)
            rejected (some (fn [file]
                             (let [evidence (json/read-str (slurp file) :key-fn keyword)]
                               (when (= 10 (:event/seq evidence)) evidence)))
                           event-files)
            diagnostic (get-in rejected
                               [:calculation :extra :successor-ratification])]
        (is (= :completed (:command/status result)))
        (is (= :pass (:scenario/outcome result)))
        (is (= 11 (count event-files)))
        (is (= "research-challenge-adjudicate"
               (get-in rejected [:inputs :event/action])))
        (is (= "research-challenge-adjudication-invalid"
               (get-in rejected [:calculation :error])))
        (is (= "contested-unresolved" (:ratification/status diagnostic)))
        (is (= {:required 1 :approved 0}
               (get-in diagnostic
                       [:ratification/organisation-approval-counts :organisation/b])))
        (is (= (:world/before-hash rejected) (:world/after-hash rejected))))
      (finally
        (doseq [file (reverse (file-seq root))]
          (java-io/delete-file file true))))))

(deftest ordinary-scenario-command-rejects-missing-substituted-or-unreadable-accounting-evidence
  (doseq [{:keys [scenario-id evidence-case]}
          [{:scenario-id "eas-08-accounting-evidence-substitution"
            :evidence-case :substituted}
           {:scenario-id "eas-08-accounting-evidence-missing"
            :evidence-case :missing}
           {:scenario-id "eas-08-accounting-evidence-unreadable"
            :evidence-case :unreadable}]]
    (let [root (.toFile (java.nio.file.Files/createTempDirectory
                         "eas-08-accounting-evidence-rejection-"
                         (make-array java.nio.file.attribute.FileAttribute 0)))
          evidence-directory (io/file root "evidence")
          _ (when (= :unreadable evidence-case)
              (let [source-directory (io/file "examples/partial-fill/evidence/v3-live-context")
                    source-path (.toPath source-directory)]
                (doseq [source (filter #(.isFile %) (file-seq source-directory))
                        :let [relative (.relativize source-path (.toPath source))
                              target (.toFile (.resolve (.toPath evidence-directory) relative))]]
                  (.mkdirs (.getParentFile target))
                  (java.nio.file.Files/copy
                   (.toPath source) (.toPath target)
                   (into-array java.nio.file.CopyOption
                               [java.nio.file.StandardCopyOption/REPLACE_EXISTING])))
                (spit (io/file evidence-directory "transfers.json") "{")))
          params (case evidence-case
                   :substituted {:expected-manifest
                                 "sha256:0000000000000000000000000000000000000000000000000000000000000000"}
                   :missing {:evidence-directory "examples/partial-fill/evidence/missing"}
                   :unreadable {:evidence-directory (.getPath evidence-directory)
                                :expected-manifest
                                "sha256:48afd9aa8553076ba24b017344d07dc3cb7fa2756a5e591caf4f2881feb05798"})
          input (-> (scenario)
                    (assoc :scenario-id scenario-id)
                    (update-in [:events 7 :params] merge params)
                    (update :events #(subvec % 0 8))
                    (assoc :expected-errors
                           [{:seq 7 :action "research-accounting-review"
                             :error :research-transition-rejected}]))
          path (io/file root "scenario.edn")
          run-root (io/file root "run")
          _ (spit path (pr-str input))
          result (scenario-command/run-argv [(.getPath path) "--run-root" (.getPath run-root)])]
      (try
        (let [event-files (->> (file-seq (io/file run-root "scenarios"))
                               (filter #(.isFile %))
                               (filter #(re-find #"transition-.*\.json$" (.getName %)))
                               (map #(json/read-str (slurp %) :key-fn keyword)))
              rejected (some #(when (= 7 (:event/seq %)) %) event-files)]
          (is (= :completed (:command/status result)))
          ;; Each command only passes because the expected-error check matched
          ;; the fail-closed accounting-review event at seq 7.
          (is (= :pass (:scenario/outcome result)))
          (is (= "research-accounting-review"
                 (get-in rejected [:inputs :event/action])))
          (is (= "research-transition-rejected"
                 (get-in rejected [:calculation :error])))
          (is (= (:pre-state rejected) (:post-state rejected)))
          (is (nil? (get-in rejected [:post-state :research/accounting-review])))
          (is (= 8 (count event-files)))
          (is (= "completed"
                 (:lifecycle_status
                  (json/read-str (slurp (io/file run-root "completion.json"))
                                 :key-fn keyword)))))
        (finally
          (doseq [file (reverse (file-seq root))]
            (java-io/delete-file file true)))))))

(deftest ordinary-scenario-command-persists-inconclusive-held-challenge
  (let [scenario-path "examples/researcher-incentive/eas-08/withdrawal-challenge-held.edn"
        root (.toFile (java.nio.file.Files/createTempDirectory
                       "eas-held-command-"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        slug (scenario-run/scenario-slug scenario-path)
        result (scenario-command/run-argv [scenario-path "--run-root" (.getPath root)])]
    (try
      (let [completion (json/read-str (slurp (io/file root "completion.json")) :key-fn keyword)
            event-files (->> (file-seq (io/file root "scenarios" slug "forensic/event-evidence"))
                             (filter #(.isFile %))
                             (filter #(re-find #"transition-.*\.json$" (.getName %)))
                             (sort-by #(.getName %))
                             vec)
            challenge-evidence (some (fn [file]
                                       (let [evidence (json/read-str (slurp file) :key-fn keyword)]
                                         (when (= 8 (:event/seq evidence)) evidence)))
                                     event-files)
            challenge (get-in challenge-evidence
                              [:post-state :research/challenge])]
        (is (= :completed (:command/status result)))
        (is (= :pass (:scenario/outcome result)))
        (is (= "completed" (:lifecycle_status completion)))
        (is (= 9 (count event-files)))
        (is (= "held" (:workflow/status challenge)))
        (is (= "contested-unresolved"
               (get-in challenge [:prior-ratification :ratification/status])))
        (is (= "held" (get-in challenge [:bond/settlement :disposition])))
        (is (= 100 (get-in challenge [:accounting :bond/held])))
        (is (every? true? (vals (:invariants challenge)))))
      (finally
        (doseq [file (reverse (file-seq root))]
          (java-io/delete-file file true))))))

(deftest ordinary-scenario-command-persists-operator-timeout-self-service-liveness
  (let [scenario-path "examples/researcher-incentive/eas-08/withdrawal-operator-timeout.edn"
        root (.toFile (java.nio.file.Files/createTempDirectory
                       "eas-operator-liveness-command-"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        slug (scenario-run/scenario-slug scenario-path)
        result (scenario-command/run-argv [scenario-path "--run-root" (.getPath root)])]
    (try
      (let [completion (json/read-str (slurp (io/file root "completion.json")) :key-fn keyword)
            scenario-root (io/file root "scenarios" slug)
            event-files (->> (file-seq (io/file scenario-root "forensic/event-evidence"))
                             (filter #(.isFile %))
                             (filter #(re-find #"transition-.*\.json$" (.getName %)))
                             (sort-by #(.getName %))
                             vec)
            timeout (some (fn [file]
                            (let [evidence (json/read-str (slurp file) :key-fn keyword)]
                              (when (= 1 (:event/seq evidence)) evidence)))
                          event-files)
            final-transition (some (fn [file]
                                     (let [evidence (json/read-str (slurp file) :key-fn keyword)]
                                       (when (= 5 (:event/seq evidence)) evidence)))
                                   event-files)
            public-world (:world (json/read-str
                                  (slurp (io/file scenario-root "state/world-final.json"))
                                  :key-fn keyword))]
        (is (= :completed (:command/status result)))
        (is (= :pass (:scenario/outcome result)))
        (is (= "completed" (:lifecycle_status completion)))
        (is (= 6 (count event-files)))
        (is (= "research-withdrawal-operator-timeout"
               (get-in timeout [:inputs :event/action])))
        (is (= "unavailable"
               (get-in timeout [:post-state :research/operator-service :status])))
        (is (= "research-withdrawal-liveness-close"
               (get-in final-transition [:inputs :event/action])))
        (is (= "completed"
               (get-in final-transition [:post-state :research/operator-liveness :status])))
        (is (= "completed" (get-in public-world [:operator-liveness :status])))
        (is (true? (get-in public-world [:operator-liveness :valid?])))
        (is (= {:alice 35 :bob 21 :carol 14}
               (get-in public-world [:settlement :paid])))
        (is (= 10 (get-in public-world [:settlement :restricted])))
        (is (= 3 (count (:self-service-payments public-world))))
        (is (.isFile (io/file root "manifest/run-package-index.json"))))
      (finally
        (doseq [file (reverse (file-seq root))]
          (java-io/delete-file file true))))))

(deftest ordinary-scenario-command-qualifies-stale-interaction-rejection
  (let [scenario-path "examples/researcher-incentive/eas-08/withdrawal-stale-interaction.edn"
        root (.toFile (java.nio.file.Files/createTempDirectory
                       "eas-stale-interaction-command-"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        slug (scenario-run/scenario-slug scenario-path)
        result (scenario-command/run-argv [scenario-path "--run-root" (.getPath root)])]
    (try
      (let [completion (json/read-str (slurp (io/file root "completion.json")) :key-fn keyword)
            replay-output (json/read-str
                           (slurp (io/file root "scenarios" slug "execution/replay-output.json"))
                           :key-fn keyword)
            event-files (->> (file-seq (io/file root "scenarios" slug "forensic/event-evidence"))
                             (filter #(.isFile %))
                             (filter #(re-find #"transition-.*\.json$" (.getName %)))
                             vec)]
        (is (= :completed (:command/status result)))
        (is (= :pass (:scenario/outcome result)))
        (is (= "completed" (:lifecycle_status completion)))
        (is (= 5 (count event-files)))
        (is (= ":pass" (get-in replay-output [:overview :results 0 :outcome])))
        (is (true? (get-in replay-output [:overview :results 0 :pass?]))))
      (finally
        (doseq [file (reverse (file-seq root))]
          (java-io/delete-file file true))))))

(deftest ordinary-scenario-command-qualifies-unknown-independence-rejection
  (let [scenario-path "examples/researcher-incentive/eas-08/withdrawal-unknown-independence.edn"
        root (.toFile (java.nio.file.Files/createTempDirectory
                       "eas-unknown-independence-command-"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        slug (scenario-run/scenario-slug scenario-path)
        result (scenario-command/run-argv [scenario-path "--run-root" (.getPath root)])]
    (try
      (let [completion (json/read-str (slurp (io/file root "completion.json")) :key-fn keyword)
            replay-output (json/read-str
                           (slurp (io/file root "scenarios" slug "execution/replay-output.json"))
                           :key-fn keyword)
            event-files (->> (file-seq (io/file root "scenarios" slug "forensic/event-evidence"))
                             (filter #(.isFile %))
                             (filter #(re-find #"transition-.*\.json$" (.getName %)))
                             vec)]
        (is (= :completed (:command/status result)))
        (is (= :pass (:scenario/outcome result)))
        (is (= "completed" (:lifecycle_status completion)))
        (is (= 5 (count event-files)))
        (is (= ":pass" (get-in replay-output [:overview :results 0 :outcome])))
        (is (true? (get-in replay-output [:overview :results 0 :pass?]))))
      (finally
        (doseq [file (reverse (file-seq root))]
          (java-io/delete-file file true))))))

(deftest ordinary-scenario-command-seals-invalid-consent-rejections
  (doseq [scenario-path ["examples/researcher-incentive/eas-08/withdrawal-missing-consent.edn"
                         "examples/researcher-incentive/eas-08/withdrawal-wrong-consent.edn"
                         "examples/researcher-incentive/eas-08/withdrawal-truncated-consent-history.edn"]]
    (let [root (.toFile (java.nio.file.Files/createTempDirectory
                         "eas-consent-rejection-command-"
                         (make-array java.nio.file.attribute.FileAttribute 0)))
          slug (scenario-run/scenario-slug scenario-path)
          result (scenario-command/run-argv [scenario-path "--run-root" (.getPath root)])]
      (try
        (let [completion (json/read-str (slurp (io/file root "completion.json")) :key-fn keyword)
              replay-output (json/read-str
                             (slurp (io/file root "scenarios" slug "execution/replay-output.json"))
                             :key-fn keyword)
              event-files (->> (file-seq (io/file root "scenarios" slug "forensic/event-evidence"))
                               (filter #(.isFile %))
                               (filter #(re-find #"transition-.*\.json$" (.getName %)))
                               vec)
              finalization (json/read-str
                            (slurp (io/file root
                                            "evidence/finalizations/run/evidence-finalization.json"))
                            :key-fn keyword)]
          (is (= :completed (:command/status result)))
          (is (= :pass (:scenario/outcome result)))
          (is (= "completed" (:lifecycle_status completion)))
          (is (= "verified" (get-in finalization [:verification :status])))
          (is (= 8 (count event-files)))
          (is (= ":pass" (get-in replay-output [:overview :results 0 :outcome]))))
        (finally
          (doseq [file (reverse (file-seq root))]
            (java-io/delete-file file true)))))))

(deftest withdrawal-completion-does-not-discharge-operator-obligation
  (let [adapter (registry/get-protocol "research-v1")
        input (edn/read-string
               (slurp "examples/researcher-incentive/eas-08/withdrawal-operator-timeout.edn"))
        result (replay/replay-with-protocol adapter input {:run-id "eas-08-operator-accountability"
                                                           :allow-dirty? true})
        world (get-in result [:trace (dec (:events-processed result)) :world])]
    (testing "owners are paid through the valid fallback route"
      (is (= :pass (:outcome result)))
      (is (= {:alice 35 :bob 21 :carol 14} (get-in world [:research/settlement :paid]))))
    (testing "liveness closure is recorded as a proof of completion"
      (is (true? (get-in world [:research/operator-liveness :valid?]))))
    (testing "operator non-performance remains on record after completion"
      (is (= :unavailable (get-in world [:research/operator-service :status])))
      (is (= 1010 (get-in world [:research/operator-service :deadline]))))
    (testing "no operator disposition exists: the accountability position is outstanding"
      ;; Existing disposition machinery (bond settlement, slashing) is bound to
      ;; challenges and staking, not to withdrawal operators. Documented as a gap.
      (is (nil? (:research/operator-disposition world))))))
