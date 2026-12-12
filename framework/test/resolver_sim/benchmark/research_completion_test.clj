(ns resolver-sim.benchmark.research-completion-test
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]
            [resolver-sim.benchmark.research-combination :as combination]
            [resolver-sim.benchmark.research-completion :as completion]))

(defn- repository-spec []
  (loop [directory (.toPath (io/file (System/getProperty "user.dir")))]
    (let [candidate (.resolve directory
                              "docs/specs/PRF_RESEARCH_COMBINATION_AND_COMPLETION_V1.md")]
      (cond
        (.isFile (.toFile candidate)) (.toFile candidate)
        (.getParent directory) (recur (.getParent directory))
        :else (throw (ex-info "Cannot locate RCC frozen contract" {}))))))

(deftest documented-completion-schema-vector-has-the-frozen-root
  (let [spec (slurp (repository-spec))
        body-text (second
                   (re-find #"(?s)Given that combination root, this completion body:\n\n```clojure\n(.*?)\n```"
                            spec))
        body (edn/read-string body-text)]
    (is (= "sha256:758bdf6e6ffd96a22eee06f20aec3390fcf0164eee1a1bdae8b586cbf49952bf"
           (completion/completion-root body)))
    (is (= :complete (:status body)))
    (is (= [] (:outstanding body)))))

(deftest evaluated-invariant-violation-can-complete-with-negative-assessment
  (let [root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        subject-root-key (keyword "research" "subject/root")
        revision-root-key (keyword "research" "subject-revision/root")
        scope-root-key (keyword "research" "scope/root")
        requirement {:requirement/id :requirement/evaluate-accounting
                     :requirement/type :invariant-evaluated
                     :invariant/id :invariant/accounting}
        research-definition
        (resolver-sim.benchmark.research-definition/freeze-research
         (assoc {:artifact/schema "research-source.v1"
                 :research/id :study/accounting
                 :research/title "Accounting evaluation"
                 :research/question "Was accounting evaluated?"
                 :research/vary {}
                 :research/measures []
                 :research/completion-requirements [requirement]}
                subject-root-key root
                revision-root-key root
                scope-root-key root))
        definition-root (:research-definition/root research-definition)
        trust-root root
        invariant-result {:invariant/id :invariant/accounting
                          :conditions/root root
                          :claim/root root
                          :method/root root
                          :evaluation/status :evaluated
                          :evaluation/outcome :violated
                          :evidence-roots [root]}
        invariant-result (assoc invariant-result
                                :result-binding/root
                                (combination/result-binding-root
                                 {:kind :invariant
                                  :definition-root definition-root
                                  :subject-root root
                                  :revision-root root
                                  :scope-root root
                                  :trust-root trust-root
                                  :result-id :invariant/accounting
                                  :conditions-root root
                                  :claim-root root
                                  :method-root root}))
        row {:source/root root
             :source/verification :verified
             :source/applicability :current
             :research-definition/root definition-root
             :subject/root root
             :subject/revision-root root
             :scope/root root
             :trust-context/root trust-root
             :invariant-results [invariant-result]}
        combination-body {:artifact/schema "research-combination.v1"
                          :research-definition/root definition-root
                          :subject/root root
                          :subject/revision-root root
                          :scope/root root
                          :trust-context/root trust-root
                          :source-roots [root]
                          :comparison-roots []
                          :projection {:sources [row] :conflicts []}}
        combination (assoc combination-body
                           :research-combination/root
                           (combination/combination-root combination-body))
        artifact (with-redefs [combination/verify-combination (constantly {:valid? true})]
                   (completion/evaluate-completion
                    {:research-definition research-definition
                     :combination combination}))]
    (is (= :complete (:status artifact)))
    (is (= :satisfied (get-in artifact [:requirements 0 :requirement/status])))
    (is (= :violations-found (:subject-assessment artifact)))
    (is (= [root] (get-in artifact [:requirements 0 :evidence-roots])))))

(deftest rejected-and-unverifiable-evidence-remain-distinct
  (let [root "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        requirement {:requirement/id :requirement/source
                     :requirement/type :evidence-verified
                     :source/root "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"}
        combination-for (fn [verification]
                          {:projection
                           {:sources [{:source/root root
                                       :source/verification verification
                                       :source/applicability :current}]}})]
    (is (= :invalid
           (:requirement/status
            (#'completion/requirement-result
             (combination-for :invalid) requirement))))
    (is (= :unverified
           (:requirement/status
            (#'completion/requirement-result
             (combination-for :unverified) requirement))))
    (is (= :missing
           (:requirement/status
            (#'completion/requirement-result
             {:projection {:sources []}} requirement))))))

(deftest rejected-source-cannot-satisfy-scenario-evaluation
  (let [root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        requirement {:requirement/id :requirement/scenario
                     :requirement/type :scenario-evaluated
                     :scenario/id :scenario/required}
        combination {:projection
                     {:sources [{:source/root root
                                 :source/verification :invalid
                                 :source/applicability :current
                                 :scenario-results []}]}}]
    (is (= :invalid
           (:requirement/status
            (#'completion/requirement-result combination requirement))))))

(deftest evaluation-requirements-satisfy-while-predicate-requirements-retain-conflicts
  (let [root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        other-root "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        result (fn [binding outcome]
                 {:invariant/id :invariant/conservation
                  :evaluation/status :evaluated
                  :evaluation/outcome outcome
                  :result-binding/root binding
                  :evidence-roots [root]})
        row (fn [source result]
              {:source/root source
               :source/verification :verified
               :source/applicability :current
               :invariant-results [result]})
        scenario-row (fn [source result]
                       {:source/root source
                        :source/verification :verified
                        :source/applicability :current
                        :scenario-results [result]})
        requirement {:requirement/id :requirement/conservation
                     :requirement/type :invariant-holds
                     :invariant/id :invariant/conservation}
        evaluated-requirement {:requirement/id :requirement/evaluated
                               :requirement/type :invariant-evaluated
                               :invariant/id :invariant/conservation}
        scenario-requirement {:requirement/id :requirement/scenario
                              :requirement/type :scenario-evaluated
                              :scenario/id :scenario/withdrawal}
        scenario-result (fn [binding outcome]
                          {:scenario/id :scenario/withdrawal
                           :evaluation/status :evaluated
                           :evaluation/outcome outcome
                           :result-binding/root binding
                           :evidence-roots [root]})
        assess (fn [rows requirement]
                 (#'completion/requirement-result
                  {:projection {:sources rows}} requirement))]
    (with-redefs [completion/valid-result? (constantly true)]
      (is (= :unsatisfied
             (:requirement/status
              (assess [(row root (result root :holds))
                       (row other-root (result other-root :violated))]
                      requirement))))
      (is (= :contested
             (:requirement/status
              (assess [(row root (result root :holds))
                       (row other-root (result root :violated))]
                      requirement))))
      (is (= :satisfied
             (:requirement/status
              (assess [(row root (result root :holds))
                       (row other-root (result root :violated))]
                      evaluated-requirement))))
      (is (= :satisfied
             (:requirement/status
              (#'completion/requirement-result
               {:projection {:sources [(scenario-row root (scenario-result root :holds))
                                       (scenario-row other-root (scenario-result root :violated))]}}
               scenario-requirement)))))))

(deftest comparison-requirement-status-comes-from-resolved-source-verification
  (let [root "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        requirement {:requirement/id :requirement/baseline
                     :requirement/type :comparison-verified
                     :comparison/id :comparison/baseline}
        comparison-inputs [{:comparison/id :comparison/baseline
                            :comparison/root root}]
        assess (fn [verification]
                 (#'completion/requirement-result
                  {:projection {:sources [{:source/root root
                                           :source/container-root root
                                           :source/verification verification
                                           :source/applicability :current
                                           :comparison-roots [root]}]}}
                  requirement comparison-inputs))]
    (is (= :satisfied (:requirement/status (assess :verified))))
    (is (= :invalid (:requirement/status (assess :invalid))))
    (is (= :unverified (:requirement/status (assess :unverified))))
    (is (= :missing (:requirement/status
                     (#'completion/requirement-result
                      {:projection {:sources []}} requirement comparison-inputs))))
    (is (= :missing (:requirement/status
                     (#'completion/requirement-result
                      {:projection {:sources [{:source/root
                                               "sha256:cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc"
                                               :source/verification :invalid
                                               :source/applicability :current
                                               :comparison-roots []}]}}
                      requirement comparison-inputs))))))
