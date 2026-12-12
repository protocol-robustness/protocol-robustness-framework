(ns resolver-sim.benchmark.research-completion
  "Typed, fail-closed completion evaluation over a verified research combination."
  (:require [resolver-sim.benchmark.research-combination :as combination]
            [resolver-sim.benchmark.research-definition :as definition]
            [clojure.set :as set]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]))

(def schema "research-completion.v1")

(defn completion-root [artifact]
  (hash-ref/sha256-ref
   (hc/domain-hash "prf:research-completion.v1:"
                   (dissoc artifact :research-completion/root))))

(defn- valid-binding? [row kind result]
  (let [id (or (:scenario/id result) (:invariant/id result))
        expected (combination/result-binding-root
                  {:kind kind
                   :definition-root (:research-definition/root row)
                   :subject-root (:subject/root row)
                   :revision-root (:subject/revision-root row)
                   :scope-root (:scope/root row)
                   :trust-root (:trust-context/root row)
                   :result-id id
                   :conditions-root (:conditions/root result)
                   :claim-root (:claim/root result)
                   :method-root (:method/root result)})]
    (and (hash-ref/valid-sha256-ref? (:conditions/root result))
         (hash-ref/valid-sha256-ref? (:claim/root result))
         (hash-ref/valid-sha256-ref? (:method/root result))
         (= expected (:result-binding/root result)))))

(defn- valid-result? [row kind result]
  (let [id-key (if (= kind :scenario) :scenario/id :invariant/id)]
    (and (qualified-keyword? (get result id-key))
         (= :evaluated (:evaluation/status result))
         (contains? #{:holds :violated :inconclusive} (:evaluation/outcome result))
         (vector? (:evidence-roots result))
         (seq (:evidence-roots result))
         (every? hash-ref/valid-sha256-ref? (:evidence-roots result))
         (= (:evidence-roots result) (vec (sort (distinct (:evidence-roots result)))))
         (valid-binding? row kind result))))

(defn- current-rows [combination]
  (filter #(and (= :verified (:source/verification %))
                (= :current (:source/applicability %)))
          (get-in combination [:projection :sources])))

(defn- current-source-rows [combination]
  (filter #(= :current (:source/applicability %))
          (get-in combination [:projection :sources])))

(defn- matching-results [combination kind id]
  (for [row (current-rows combination)
        result (get row (if (= kind :scenario) :scenario-results :invariant-results))
        :when (and (= id (get result (if (= kind :scenario) :scenario/id :invariant/id)))
                   (valid-result? row kind result))]
    [row result]))

(defn- requirement-result
  ([combination requirement]
   (requirement-result combination requirement []))
  ([combination requirement comparison-inputs]
   (let [id (:requirement/id requirement)
         kind (:requirement/type requirement)
         comparison-root (when (= :comparison-verified kind)
                           (some #(when (= (:comparison/id requirement)
                                           (:comparison/id %))
                                    (:comparison/root %))
                                 comparison-inputs))
         all-source-rows (current-source-rows combination)
         invalid-source? (some #(= :invalid (:source/verification %)) all-source-rows)
         unverified-source? (some #(= :unverified (:source/verification %)) all-source-rows)
         results (case kind
                   :scenario-evaluated (matching-results combination :scenario (:scenario/id requirement))
                   (:invariant-evaluated :invariant-holds)
                   (matching-results combination :invariant (:invariant/id requirement))
                   :comparison-verified
                   (for [row all-source-rows
                         :when (and comparison-root
                                    (some #{comparison-root} (:comparison-roots row)))]
                     [row {:evidence-roots [comparison-root]
                           :evaluation/outcome (:source/verification row)}])
                   :evidence-verified
                   (for [row all-source-rows
                         :when (= (:source/root row) (:source/root requirement))]
                     [row {:evidence-roots [(:source/root row)]}])
                   [])
         outcomes (set (map (comp :evaluation/outcome second) results))
         conflicting? (some (fn [[_ bound-results]]
                              (> (count (set (map (comp :evaluation/outcome second)
                                                  bound-results)))
                                 1))
                            (group-by (comp :result-binding/root second) results))
         evidence-verification (when (contains? #{:evidence-verified :comparison-verified} kind)
                                 (or (some (fn [row]
                                             (when (or (and (:source/root requirement)
                                                            (= (:source/root requirement)
                                                               (:source/root row)))
                                                       (and comparison-root
                                                            (= comparison-root (:source/root row)))
                                                       (and (:source/root requirement)
                                                            (= (:source/root requirement)
                                                               (:source/container-root row))))
                                               (:source/verification row)))
                                           all-source-rows)))
         satisfied? (case kind
                      (:scenario-evaluated :invariant-evaluated)
                      (seq results)
                      :invariant-holds (and (seq results) (= #{:holds} outcomes))
                      :comparison-verified (= :verified evidence-verification)
                      :evidence-verified (= :verified evidence-verification)
                      false)
         unsatisfied? (and (= kind :invariant-holds)
                           (seq results)
                           (contains? outcomes :violated))
         evidence-roots (->> results (mapcat (comp :evidence-roots second)) distinct sort vec)
         status (cond
                  satisfied? :satisfied
                  conflicting? :contested
                  (= :invalid evidence-verification) :invalid
                  (= :unverified evidence-verification) :unverified
                  unsatisfied? :unsatisfied
                  (and (#{:scenario-evaluated :invariant-evaluated :invariant-holds} kind)
                       (empty? results) invalid-source?) :invalid
                  (and (#{:scenario-evaluated :invariant-evaluated :invariant-holds} kind)
                       (empty? results) unverified-source?) :unverified
                  (seq results) :unverified
                  :else :missing)]
     {:id id :requirement/status status :evidence-roots evidence-roots})))

(defn- subject-assessment [combination requirements]
  (let [results (mapcat :invariant-results (current-rows combination))
        valid (for [row (current-rows combination)
                    result (:invariant-results row)
                    :when (valid-result? row :invariant result)]
                result)
        declared-invariants (->> requirements
                                 (filter #(contains? #{:invariant-evaluated :invariant-holds}
                                                     (:requirement/type %)))
                                 (map :invariant/id)
                                 set)
        evaluated (set (map :invariant/id valid))]
    (cond
      (some #(= :violated (:evaluation/outcome %)) valid) :violations-found
      (and (seq declared-invariants) (set/subset? declared-invariants evaluated)
           (every? #(= :holds (:evaluation/outcome %)) valid))
      :no-violations-found-in-tested-scope
      (and (empty? results) (empty? declared-invariants)) :inconclusive
      :else :inconclusive)))

(defn- validate-definition! [research-definition]
  (let [body (:research-definition research-definition)
        requirements (:research/completion-requirements body)
        validation (definition/validate-frozen-definition research-definition)]
    (when-not (and (:valid? validation) (vector? requirements) (seq requirements))
      (throw (ex-info "Completion requires a rooted definition with requirements" {})))
    (doseq [requirement requirements]
      (when-not (and (qualified-keyword? (:requirement/id requirement))
                     (contains? #{:scenario-evaluated :invariant-evaluated :invariant-holds
                                  :comparison-verified :evidence-verified}
                                (:requirement/type requirement)))
        (throw (ex-info "Unsupported or malformed completion requirement"
                        {:requirement requirement}))))
    body))

(defn evaluate-completion
  "Evaluate every required predicate against a combination that was derived
  from its concrete sources under the supplied pinned trust context."
  [{:keys [research-definition combination comparison-inputs] :as context}]
  (let [definition (validate-definition! research-definition)
        supplied-combination? (some? combination)
        combination (or combination (combination/combine-research context))
        verification (when supplied-combination?
                       (combination/verify-combination (assoc context :combination combination)))]
    (when (and supplied-combination? (not (:valid? verification)))
      (throw (ex-info "Research combination failed independent verification"
                      {:verification verification})))
    (let [requirements (mapv #(requirement-result combination % comparison-inputs)
                             (:research/completion-requirements definition))
          outstanding (->> requirements
                           (remove #(= :satisfied (:requirement/status %)))
                           (map :id)
                           (sort-by str)
                           vec)
          body {:artifact/schema schema
                :research-definition/root (:research-definition/root research-definition)
                :research-combination/root (:research-combination/root combination)
                :subject/root (:subject/root combination)
                :subject/revision-root (:subject/revision-root combination)
                :scope/root (:scope/root combination)
                :trust-context/root (:trust-context/root combination)
                :status (if (empty? outstanding) :complete :incomplete)
                :requirements requirements
                :outstanding outstanding
                :subject-assessment (subject-assessment combination
                                                        (:research/completion-requirements definition))}]
      (assoc body :research-completion/root (completion-root body)))))

(defn verify-completion
  "Independently re-evaluate completion and compare the entire derived artifact."
  [{:keys [completion] :as context}]
  (try
    (let [expected (evaluate-completion context)]
      {:valid? (= expected completion)
       :expected/root (:research-completion/root expected)
       :actual/root (:research-completion/root completion)
       :errors (if (= expected completion) [] [:research-completion/mismatch])})
    (catch clojure.lang.ExceptionInfo e
      {:valid? false :errors [(or (:reason (ex-data e)) :research-completion/invalid-input)]
       :message (.getMessage e)})))
