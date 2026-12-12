(ns resolver-sim.benchmark.research-combination-test
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is]]
            [resolver-sim.benchmark.research-combination :as combination]
            [resolver-sim.benchmark.research-analysis-comparison :as analysis-comparison]
            [resolver-sim.benchmark.research-definition :as definition]
            [resolver-sim.benchmark.research-completion :as completion]
            [resolver-sim.benchmark.research-workflow :as workflow]
            [resolver-sim.commands.research :as research-command]))

(defn- repository-spec []
  (loop [directory (.toPath (io/file (System/getProperty "user.dir")))]
    (let [candidate (.resolve directory
                              "docs/specs/PRF_RESEARCH_COMBINATION_AND_COMPLETION_V1.md")]
      (cond
        (.isFile (.toFile candidate)) (.toFile candidate)
        (.getParent directory) (recur (.getParent directory))
        :else (throw (ex-info "Cannot locate RCC frozen contract" {}))))))

(deftest documented-combination-schema-vector-has-the-frozen-root
  (let [spec (slurp (repository-spec))
        body-text (second
                   (re-find #"(?s)The combination body is the exact Clojure map below.*?```clojure\n(.*?)\n```"
                            spec))
        body (edn/read-string body-text)
        source (first (get-in body [:projection :sources]))]
    (is (= "sha256:f652bce51276239cb3a8d8db54e4997c9bcb812ad4222b3bc4a8e7d4e3ecb0d8"
           (combination/combination-root body)))
    (doseq [[kind rows id-key] [[:scenario (:scenario-results source) :scenario/id]
                                [:invariant (:invariant-results source) :invariant/id]]
            row rows]
      (is (= (:result-binding/root row)
             (combination/result-binding-root
              {:kind kind
               :definition-root (:research-definition/root body)
               :subject-root (:subject/root body)
               :revision-root (:subject/revision-root body)
               :scope-root (:scope/root body)
               :trust-root (:trust-context/root body)
               :result-id (get row id-key)
               :conditions-root (:conditions/root row)
               :claim-root (:claim/root row)
               :method-root (:method/root row)}))))
    (is (= 1 (count (get-in body [:projection :sources]))))
    (is (contains? source :source/container-root))))

(deftest trust-context-ordering-is-total-and-input-order-is-validated
  (let [root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        root-b "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        context {:verifiers [{:id :prf/a-verifier :revision "v1"}
                             {:id :prf/z-verifier :revision "v1"}]
                 :adapters [{:id :prf/a-adapter :revision "v1" :implementation/root root}
                            {:id :prf/a-adapter :revision "v1" :implementation/root root-b}
                            {:id :prf/z-adapter :revision "v1" :implementation/root root}]
                 :registry-roots [root]}]
    (is (string? (#'combination/trusted-context! context)))
    (is (thrown? clojure.lang.ExceptionInfo
                 (#'combination/trusted-context!
                  (-> context
                      (update :verifiers #(vec (reverse %)))))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (#'combination/trusted-context!
                  (-> context
                      (update :adapters #(vec (reverse %)))))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (#'combination/trusted-context!
                  (update context :adapters conj
                          {:id :prf/a-adapter :revision "v1" :implementation/root root}))))))

(deftest trust-context-rejects-duplicate-roots-and-unknown-fields
  (let [root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        context {:verifiers [{:id combination/source-verifier-id
                              :revision combination/source-verifier-revision}]
                 :adapters [{:id combination/source-adapter-id
                             :revision combination/source-adapter-revision
                             :implementation/root combination/benchmark-adapter-implementation-root}]
                 :registry-roots [root]}]
    (is (string? (#'combination/trusted-context! context)))
    (is (thrown? clojure.lang.ExceptionInfo
                 (#'combination/trusted-context! (assoc context :registry-roots [root root]))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (#'combination/trusted-context! (assoc context :caller/verified? true))))))

(deftest benchmark-source-verifier-rejection-is-persisted-as-invalid
  (let [root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        context {:verifiers [{:id combination/source-verifier-id
                              :revision combination/source-verifier-revision}]
                 :adapters [{:id combination/source-adapter-id
                             :revision combination/source-adapter-revision
                             :implementation/root combination/benchmark-adapter-implementation-root}]
                 :registry-roots [root]}
        definition {:research-definition/root root
                    :research-definition {(keyword "research" "subject/root") root
                                          (keyword "research" "subject-revision/root") root
                                          (keyword "research" "scope/root") root}}
        source {:source/adapter combination/source-adapter-id
                :source/package-root root
                :run-root "/unreadable/invalid-benchmark"}
        row (with-redefs [resolver-sim.benchmark.verify/verify!
                          (constantly {"status" "failed"})]
              (first (#'combination/normalize-source definition context root source)))]
    (is (= :invalid (:source/verification row)))
    (is (= root (:source/root row)))
    (is (= [] (:scenario-results row)))
    (is (= [] (:invariant-results row)))))

(deftest invalid-package-preserves-execution-root-status-for-exact-evidence-requirements
  (let [package-root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        execution-root "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        root-key (keyword "research" "subject/root")
        revision-key (keyword "research" "subject-revision/root")
        scope-key (keyword "research" "scope/root")
        context {:verifiers [{:id combination/source-verifier-id
                              :revision combination/source-verifier-revision}]
                 :adapters [{:id combination/source-adapter-id
                             :revision combination/source-adapter-revision
                             :implementation/root combination/benchmark-adapter-implementation-root}]
                 :registry-roots [package-root]}
        definition {:research-definition/root package-root
                    :research-definition {root-key package-root
                                          revision-key package-root
                                          scope-key package-root}}
        run-root (io/file (System/getProperty "java.io.tmpdir")
                          (str "invalid-research-package-" (random-uuid)))
        plan-file (io/file run-root "benchmark/execution-plan.edn")]
    (try
      (.mkdirs (.getParentFile plan-file))
      (spit plan-file (pr-str {:executions [{:execution/id execution-root}]}))
      (let [rows (with-redefs [resolver-sim.benchmark.verify/verify!
                               (constantly {"status" "failed"})]
                   (#'combination/normalize-source
                    definition context (combination/trust-context-root context)
                    {:source/adapter combination/source-adapter-id
                     :source/package-root package-root
                     :run-root (.getAbsolutePath run-root)}))]
        (is (= [execution-root] (mapv :source/root rows)))
        (is (= [package-root] (mapv :source/container-root rows)))
        (is (= [:invalid] (mapv :source/verification rows))))
      (finally
        (doseq [file (reverse (file-seq run-root))] (.delete file))))))

(deftest missing-benchmark-verifier-yields-unverified-source
  (let [root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        context {:verifiers []
                 :adapters [{:id combination/source-adapter-id
                             :revision combination/source-adapter-revision
                             :implementation/root combination/benchmark-adapter-implementation-root}]
                 :registry-roots [root]}
        definition {:research-definition/root root
                    :research-definition {(keyword "research" "subject/root") root
                                          (keyword "research" "subject-revision/root") root
                                          (keyword "research" "scope/root") root}}
        source {:source/adapter combination/source-adapter-id
                :source/package-root root
                :run-root "/unreadable/unverified-benchmark"}
        row (first (#'combination/normalize-source definition context root source))]
    (is (= :unverified (:source/verification row)))
    (is (= root (:source/root row)))))

(deftest nested-combination-resolves-leaf-sources-and-binds-container
  (let [root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        child-root "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        definition {:research-definition/root root
                    :research-definition {(keyword "research" "subject/root") root
                                          (keyword "research" "subject-revision/root") root
                                          (keyword "research" "scope/root") root}}
        trust-context {:verifiers [{:id combination/combination-source-verifier-id
                                    :revision combination/combination-source-verifier-revision}]
                       :adapters [{:id combination/combination-source-adapter-id
                                   :revision combination/combination-source-adapter-revision
                                   :implementation/root combination/combination-source-adapter-implementation-root}]
                       :registry-roots [root]}
        leaf {:source/root root :source/container-root root
              :source/verification :verified
              :scenario-results [] :invariant-results [] :comparison-roots []}
        artifact {:artifact/schema combination/schema
                  :research-combination/root child-root
                  :projection {:sources [leaf]}}
        source {:source/adapter combination/combination-source-adapter-id
                :source/package-root child-root
                :research-combination artifact
                :source/inputs [{:source/adapter combination/source-adapter-id}]}
        rows (with-redefs [combination/verify-combination (constantly {:valid? true})]
               (#'combination/normalize-combination-source
                definition trust-context root source))]
    (is (= [root] (mapv :source/root rows)))
    (is (= [child-root] (mapv :source/container-root rows)))
    (is (= :verified (:source/verification (first rows))))))

(deftest duplicate-leaves-from-overlapping-combinations-collapse-deterministically
  (let [root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        first-container "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        second-container "sha256:cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc"
        row {:source/root root :source/container-root second-container
             :scenario-results [] :invariant-results [] :comparison-roots []}
        rows (reduce #'combination/merge-source-row
                     {}
                     [row (assoc row :source/container-root first-container)])]
    (is (= 1 (count rows)))
    (is (= first-container (get-in rows [root :source/container-root])))
    (is (= rows (reduce #'combination/merge-source-row
                        {}
                        [(assoc row :source/container-root first-container) row])))))

(deftest benchmark-invariant-results-normalize-evaluation-with-bound-evidence
  (let [root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        descriptor {:scenario/model-root root
                    :protocol-config-hash root
                    :input/content-hash root
                    :parameter-set-hash root
                    :required-checks-hash root
                    :resolved-flags-hash root
                    :execution-profile "deterministic-replay.v1"
                    :seed-schedule root
                    :protocol/id "research-v1"
                    :protocol/revision "revision.v1"}
        package-root "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        normalize #'combination/normalize-invariant-results
        rows (normalize root root root root root package-root root
                        :benchmark/reference descriptor
                        {:invariant-results [{:id :accounting :result :pass}
                                             {:id "custody-preserved" :result :fail}]})]
    (is (= [:invariant/accounting :invariant/custody-preserved]
           (mapv :invariant/id rows)))
    (is (= [:holds :violated] (mapv :evaluation/outcome rows)))
    (is (every? #(= :evaluated (:evaluation/status %)) rows))
    (is (every? #(= (vec (sort [root package-root])) (:evidence-roots %)) rows))
    (is (thrown? clojure.lang.ExceptionInfo
                 (normalize root root root root root package-root root
                            :benchmark/reference descriptor
                            {:invariant-results [{:id :invariant/accounting :result :pass}
                                                 {:id :invariant/accounting :result :pass}]})))))

(deftest benchmark-seed-schedule-is-part-of-condition-binding
  (let [root-a "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        root-b "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        package-root "sha256:cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc"
        descriptor {:scenario/model-root root-a
                    :protocol-config-hash root-a
                    :input/content-hash root-a
                    :parameter-set-hash root-a
                    :required-checks-hash root-a
                    :resolved-flags-hash root-a
                    :execution-profile "deterministic-replay.v1"
                    :seed-schedule root-a
                    :protocol/id "research-v1"
                    :protocol/revision "revision.v1"}
        normalize #'combination/normalize-invariant-results
        normalize-result (fn [seed-schedule outcome execution-root]
                           (first
                            (normalize root-a root-a root-a root-a root-a package-root execution-root
                                       :benchmark/reference
                                       (assoc descriptor :seed-schedule seed-schedule)
                                       {:invariant-results [{:id :accounting :result outcome}]})))
        first-result (normalize-result root-a :pass root-a)
        second-result (normalize-result root-b :fail root-b)
        conflicts (#'combination/conflict-rows
                   [{:source/root root-a :invariant-results [first-result]}
                    {:source/root root-b :invariant-results [second-result]}])]
    (is (= (:claim/root first-result) (:claim/root second-result)))
    (is (= (:method/root first-result) (:method/root second-result)))
    (is (not= (:conditions/root first-result) (:conditions/root second-result)))
    (is (not= (:result-binding/root first-result)
              (:result-binding/root second-result)))
    (is (empty? conflicts))))

(deftest conflict-projection-preserves-only-equal-result-bindings
  (let [root-a "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        root-b "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        binding (combination/result-binding-root
                 {:kind :scenario
                  :definition-root root-a
                  :subject-root root-a
                  :revision-root root-a
                  :scope-root root-a
                  :trust-root root-a
                  :result-id :scenario/shortfall
                  :conditions-root root-a
                  :claim-root root-a
                  :method-root root-a})
        different-binding (combination/result-binding-root
                           {:kind :scenario
                            :definition-root root-a
                            :subject-root root-a
                            :revision-root root-a
                            :scope-root root-a
                            :trust-root root-a
                            :result-id :scenario/shortfall
                            :conditions-root root-b
                            :claim-root root-a
                            :method-root root-a})
        different-claim (combination/result-binding-root
                         {:kind :scenario
                          :definition-root root-a
                          :subject-root root-a
                          :revision-root root-a
                          :scope-root root-a
                          :trust-root root-a
                          :result-id :scenario/shortfall
                          :conditions-root root-a
                          :claim-root root-b
                          :method-root root-a})
        different-method (combination/result-binding-root
                          {:kind :scenario
                           :definition-root root-a
                           :subject-root root-a
                           :revision-root root-a
                           :scope-root root-a
                           :trust-root root-a
                           :result-id :scenario/shortfall
                           :conditions-root root-a
                           :claim-root root-a
                           :method-root root-b})
        sources [{:source/root root-b
                  :scenario-results [{:scenario/id :scenario/shortfall
                                      :result-binding/root binding
                                      :evaluation/outcome :holds}]}
                 {:source/root root-a
                  :scenario-results [{:scenario/id :scenario/shortfall
                                      :result-binding/root binding
                                      :evaluation/outcome :violated}
                                     {:scenario/id :scenario/shortfall
                                      :result-binding/root different-binding
                                      :evaluation/outcome :violated}
                                     {:scenario/id :scenario/shortfall
                                      :result-binding/root different-claim
                                      :evaluation/outcome :violated}
                                     {:scenario/id :scenario/shortfall
                                      :result-binding/root different-method
                                      :evaluation/outcome :violated}]}]
        conflicts (#'combination/conflict-rows sources)]
    (is (= 1 (count conflicts)))
    (is (= {:kind :scenario
            :id :scenario/shortfall
            :result-binding/root binding
            :outcomes [{:outcome :holds :source-roots [root-b]}
                       {:outcome :violated :source-roots [root-a]}]}
           (first conflicts)))))

(deftest comparison-adapter-rederives-and-binds-rooted-analysis-comparison
  (let [root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        left-root "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        right-root "sha256:cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc"
        definition {:research-definition/root root
                    :research-definition {(keyword "research" "subject/root") root
                                          (keyword "research" "subject-revision/root") left-root
                                          (keyword "research" "scope/root") right-root}}
        analysis (fn [analysis-root researcher]
                   {:research-analysis/root analysis-root
                    :research-definition/root root
                    :subject/root root
                    :subject/revision-root left-root
                    :scope/root right-root
                    :researcher researcher
                    :analysis/coordinates {[0 0] 1N}})
        left (analysis left-root {:researcher/id "a"})
        right (analysis right-root {:researcher/id "b"})
        artifact (analysis-comparison/compare-analyses left right)
        trust-context {:verifiers [{:id combination/comparison-source-verifier-id
                                    :revision combination/comparison-source-verifier-revision}]
                       :adapters [{:id combination/comparison-source-adapter-id
                                   :revision combination/comparison-source-adapter-revision
                                   :implementation/root combination/comparison-source-adapter-implementation-root}]
                       :registry-roots [root]}
        trust-root (combination/trust-context-root trust-context)
        input {:comparison/id :comparison/baseline
               :comparison/root (:research-analysis-comparison/root artifact)
               :left left :right right :research-analysis-comparison artifact}
        row (#'combination/comparison-source-row definition trust-context trust-root input)
        tampered (assoc input :comparison/root right-root)
        invalid-row (#'combination/comparison-source-row
                     definition trust-context trust-root tampered)
        unavailable-row (#'combination/comparison-source-row
                         definition {:verifiers [] :adapters [] :registry-roots [root]}
                         trust-root input)]
    (is (= :verified (:source/verification row)))
    (is (= [(:comparison/root input)] (:comparison-roots row)))
    (is (= :invalid (:source/verification invalid-row)))
    (is (= :unverified (:source/verification unavailable-row)))))

(deftest comparison-adapter-rederives-rooted-research-differential
  (let [root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        baseline-revision "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        protected-revision "sha256:cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc"
        scope-root "sha256:dddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddd"
        subject-key (keyword "research" "subject/root")
        revision-key (keyword "research" "subject-revision/root")
        scope-key (keyword "research" "scope/root")
        research-source (fn [revision]
                          {:artifact/schema "research-source.v1"
                           :research/id :study/baseline-protected
                           :research/title "Baseline and protected comparison"
                           :research/question "Does the comparison rederive?"
                           :research/vary {}
                           :research/measures []
                           :research/completion-requirements
                           [{:requirement/id :comparison/baseline-protected
                             :requirement/type :comparison-verified
                             :comparison/id :comparison/baseline-protected}]
                           subject-key root revision-key revision scope-key scope-root})
        baseline-definition (definition/freeze-research (research-source baseline-revision))
        protected-definition (definition/freeze-research (research-source protected-revision))
        combination-for (fn [frozen revision token]
                          {:artifact/schema combination/schema
                           :research-definition/root (:research-definition/root frozen)
                           :subject/root root :subject/revision-root revision
                           :scope/root scope-root
                           :trust-context/root token
                           :source-roots [] :comparison-roots [] :projection {:sources []}})
        baseline-combination (combination-for baseline-definition baseline-revision root)
        protected-combination (combination-for protected-definition protected-revision root)
        side (fn [frozen combo token]
               {:research-definition frozen
                :trust-context {:verifiers [] :adapters [] :registry-roots [token]}
                :sources []
                :research-combination combo
                :research-completion {:research-completion/root token
                                      :requirements [] :outstanding []}})
        left (side baseline-definition baseline-combination root)
        right (side protected-definition protected-combination root)
        trust-context {:verifiers [{:id combination/differential-source-verifier-id
                                    :revision combination/differential-source-verifier-revision}]
                       :adapters [{:id combination/differential-source-adapter-id
                                   :revision combination/differential-source-adapter-revision
                                   :implementation/root
                                   combination/differential-source-adapter-implementation-root}]
                       :registry-roots [root]}
        trust-root (combination/trust-context-root trust-context)]
    (with-redefs [combination/verify-combination (constantly {:valid? true})
                  completion/verify-completion (constantly {:valid? true})]
      (let [differential (workflow/differential left right)
            input {:comparison/id :comparison/baseline-protected
                   :comparison/root (:research-differential/root differential)
                   :left left :right right :research-differential differential}
            row (#'combination/comparison-source-row
                 protected-definition trust-context trust-root input)
            combined (combination/combine-research
                      {:research-definition protected-definition
                       :trust-context trust-context
                       :sources []
                       :comparison-inputs [input]})
            completed (completion/evaluate-completion
                       {:research-definition protected-definition
                        :trust-context trust-context
                        :sources []
                        :comparison-inputs [input]
                        :combination combined})
            forged (assoc-in input [:research-differential :comparison/claimable?] false)
            invalid-row (#'combination/comparison-source-row
                         protected-definition trust-context trust-root forged)
            untrusted-row (#'combination/comparison-source-row
                           protected-definition
                           {:verifiers [] :adapters [] :registry-roots [root]}
                           trust-root input)]
        (is (= :research-baseline-protected.v1 (:comparison/policy differential)))
        (is (= :verified (:source/verification row)))
        (is (= [(:comparison/root input)] (:comparison-roots row)))
        (is (= :satisfied
               (get-in completed [:requirements 0 :requirement/status])))
        (is (= [(:comparison/root input)]
               (get-in completed [:requirements 0 :evidence-roots])))
        (is (= :invalid (:source/verification invalid-row)))
        (is (= :unverified (:source/verification untrusted-row)))))))

(deftest normal-research-combine-command-persists-verified-comparison-source
  (let [root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        revision-root "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        scope-root "sha256:cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc"
        subject-key (keyword "research" "subject/root")
        revision-key (keyword "research" "subject-revision/root")
        scope-key (keyword "research" "scope/root")
        research-definition (definition/freeze-research
                             (assoc {:artifact/schema "research-source.v1"
                                     :research/id :study/comparison
                                     :research/title "Comparison"
                                     :research/question "Do comparable analyses reproduce?"
                                     :research/vary {}
                                     :research/measures []
                                     :research/completion-requirements
                                     [{:requirement/id :scenario/comparison
                                       :requirement/type :scenario-evaluated
                                       :scenario/id :scenario/comparison}
                                      {:requirement/id :requirement/baseline
                                       :requirement/type :comparison-verified
                                       :comparison/id :comparison/baseline}]}
                                    subject-key root revision-key revision-root scope-key scope-root))
        body (:research-definition research-definition)
        analysis (fn [analysis-root researcher]
                   {:research-analysis/root analysis-root
                    :research-definition/root (:research-definition/root research-definition)
                    :subject/root (get body subject-key)
                    :subject/revision-root (get body revision-key)
                    :scope/root (get body scope-key)
                    :researcher researcher
                    :analysis/coordinates {[0 0] 1N}})
        left (analysis root {:researcher/id "alice"})
        right (analysis revision-root {:researcher/id "bob"})
        comparison (analysis-comparison/compare-analyses left right)
        trust-context {:verifiers [{:id combination/comparison-source-verifier-id
                                    :revision combination/comparison-source-verifier-revision}]
                       :adapters [{:id combination/comparison-source-adapter-id
                                   :revision combination/comparison-source-adapter-revision
                                   :implementation/root combination/comparison-source-adapter-implementation-root}]
                       :registry-roots [root]}
        input {:research-definition research-definition
               :trust-context trust-context
               :sources []
               :comparison-inputs [{:comparison/id :comparison/baseline
                                    :comparison/root (:research-analysis-comparison/root comparison)
                                    :left left :right right
                                    :research-analysis-comparison comparison}]}
        input-file (java.io.File/createTempFile "research-combine-comparison-" ".edn")
        output-file (java.io.File/createTempFile "research-combine-comparison-out-" ".edn")
        completion-file (java.io.File/createTempFile "research-combine-completion-out-" ".edn")
        verify-file (java.io.File/createTempFile "research-combine-verify-" ".edn")]
    (try
      (with-open [writer (io/writer input-file)] (pprint/pprint input writer))
      (let [result (research-command/combine {:input (.getAbsolutePath input-file)
                                              :output (.getAbsolutePath output-file)})
            artifact (edn/read-string (slurp output-file))]
        (is (= 0 (:exit-code result)))
        (is (= [(:research-analysis-comparison/root comparison)]
               (:comparison-roots artifact)))
        (is (= :verified
               (get-in artifact [:projection :sources 0 :source/verification])))
        (let [completion-result (research-command/complete
                                 {:input (.getAbsolutePath input-file)
                                  :output (.getAbsolutePath completion-file)})
              completion-artifact (edn/read-string (slurp completion-file))
              baseline-requirement (first (filter #(= :requirement/baseline (:id %))
                                                  (:requirements completion-artifact)))]
          (is (= 0 (:exit-code completion-result)))
          (is (= :satisfied (:requirement/status baseline-requirement)))
          (is (= [(:research-analysis-comparison/root comparison)]
                 (:evidence-roots baseline-requirement)))
          (with-open [writer (io/writer verify-file)]
            (pprint/pprint (assoc input
                                  :combination artifact
                                  :completion completion-artifact)
                           writer))
          (let [verification (research-command/verify {:input (.getAbsolutePath verify-file)})]
            (is (= 0 (:exit-code verification)))
            (is (true? (get-in verification [:result :valid?]))))
          (let [invalid-input (assoc-in input
                                        [:comparison-inputs 0 :research-analysis-comparison
                                         :comparison/output]
                                        [])]
            (with-open [writer (io/writer input-file)]
              (pprint/pprint invalid-input writer))
            (let [result (research-command/complete
                          {:input (.getAbsolutePath input-file)
                           :output (.getAbsolutePath completion-file)})
                  invalid-completion (edn/read-string (slurp completion-file))
                  baseline-requirement (first (filter #(= :requirement/baseline (:id %))
                                                      (:requirements invalid-completion)))]
              (is (= 0 (:exit-code result)))
              (is (= :invalid (:requirement/status baseline-requirement)))
              (is (= :incomplete (:status invalid-completion)))))
          (let [untrusted-input
                (assoc input :trust-context
                       (assoc trust-context
                              :verifiers [{:id :other/verifier :revision "v1"}]
                              :adapters [{:id :other/adapter :revision "v1"
                                          :implementation/root root}]))]
            (with-open [writer (io/writer input-file)]
              (pprint/pprint untrusted-input writer))
            (let [result (research-command/complete
                          {:input (.getAbsolutePath input-file)
                           :output (.getAbsolutePath completion-file)})
                  unavailable-completion (edn/read-string (slurp completion-file))
                  baseline-requirement (first (filter #(= :requirement/baseline (:id %))
                                                      (:requirements unavailable-completion)))]
              (is (= 0 (:exit-code result)))
              (is (= :unverified (:requirement/status baseline-requirement)))
              (is (= :incomplete (:status unavailable-completion))))))
        (doseq [binding-key [(keyword "subject" "root")
                             (keyword "subject" "revision-root")
                             (keyword "scope" "root")]]
          (let [other-root "sha256:dddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddd"
                left-analysis (assoc left binding-key other-root)
                right-analysis (assoc right binding-key other-root)
                mismatched-comparison (analysis-comparison/compare-analyses
                                       left-analysis right-analysis)
                mismatched-input
                (assoc input :comparison-inputs
                       [{:comparison/id :comparison/baseline
                         :comparison/root
                         (:research-analysis-comparison/root mismatched-comparison)
                         :left left-analysis
                         :right right-analysis
                         :research-analysis-comparison mismatched-comparison}])]
            (with-open [writer (io/writer input-file)]
              (pprint/pprint mismatched-input writer))
            (let [result (research-command/complete
                          {:input (.getAbsolutePath input-file)
                           :output (.getAbsolutePath completion-file)})
                  artifact (edn/read-string (slurp completion-file))
                  baseline-requirement (first (filter #(= :requirement/baseline (:id %))
                                                      (:requirements artifact)))]
              (is (= 0 (:exit-code result)))
              (is (= :invalid (:requirement/status baseline-requirement)))
              (is (= :incomplete (:status artifact)))))))
      (finally
        (.delete input-file)
        (.delete output-file)
        (.delete completion-file)
        (.delete verify-file)))))
