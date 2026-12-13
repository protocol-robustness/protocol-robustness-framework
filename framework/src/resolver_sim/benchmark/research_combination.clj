(ns resolver-sim.benchmark.research-combination
  "Canonical composition of independently verified research source artifacts.

  V1 intentionally adapts the existing benchmark run package because it is the
  repository's generic persisted scenario/evaluation boundary. It invokes the
  package verifier and derives normalized rows from its committed execution
  plan and result summaries; it never accepts caller-authored result rows."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.data.json :as json]
            [clojure.set :as set]
            [resolver-sim.benchmark.verify :as benchmark-verify]
            [resolver-sim.benchmark.research-analysis-comparison :as analysis-comparison]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.execution.executable-distribution :as executable-distribution]
            [resolver-sim.run.package-index :as package-index]
            [resolver-sim.protocols.registry :as protocols]
            [resolver-sim.scenario.verify :as scenario-verify]))

(def schema "research-combination.v1")
(def source-adapter-id :prf/benchmark-run-package)
(def source-adapter-revision "benchmark-run-package.v1")
(def source-verifier-id :prf/benchmark-package-verifier)
(def source-verifier-revision "benchmark-verification.v1")
(def combination-source-adapter-id :prf/research-combination)
(def combination-source-adapter-revision "research-combination-source.v1")
(def combination-source-verifier-id :prf/research-combination-verifier)
(def combination-source-verifier-revision "research-combination.v1")
(def comparison-source-adapter-id :prf/research-analysis-comparison)
(def comparison-source-adapter-revision "research-analysis-comparison-source.v1")
(def comparison-source-verifier-id :prf/research-analysis-comparison-verifier)
(def comparison-source-verifier-revision "research-analysis-comparison.v1")
(def differential-source-adapter-id :prf/research-differential)
(def differential-source-adapter-revision "research-differential-source.v1")
(def differential-source-verifier-id :prf/research-differential-verifier)
(def differential-source-verifier-revision "research-differential.v1")
(def scenario-source-adapter-id :prf/scenario-run-package)
(def scenario-source-adapter-revision "scenario-run-package.v1")
(def scenario-source-verifier-id :prf/scenario-package-verifier)
(def scenario-source-verifier-revision "scenario-verification.v1")
(def ^:private subject-root-key (keyword "research" "subject/root"))
(def ^:private subject-revision-root-key (keyword "research" "subject-revision/root"))
(def ^:private scope-root-key (keyword "research" "scope/root"))

(defn- root [domain value]
  (hash-ref/sha256-ref (hc/domain-hash domain value)))

(defn combination-root [artifact]
  (root "prf:research-combination.v1:"
        (dissoc artifact :research-combination/root)))

(defn trust-context-root [context]
  (root "prf:research-trust-context.v1:" context))

(def ^:private implementation-artifact-root
  (executable-distribution/current-implementation-artifact-root))

(defn- implementation-root
  [adapter-id adapter-revision verifier-id verifier-revision]
  (when (hash-ref/valid-sha256-ref? implementation-artifact-root)
    (root "prf:research-adapter-implementation.v2:"
          {:adapter/id adapter-id
           :adapter/revision adapter-revision
           :verifier/id verifier-id
           :verifier/revision verifier-revision
           :executable-implementation/root implementation-artifact-root})))

(def benchmark-adapter-implementation-root
  (implementation-root source-adapter-id source-adapter-revision
                       source-verifier-id source-verifier-revision))

(def combination-source-adapter-implementation-root
  (implementation-root combination-source-adapter-id combination-source-adapter-revision
                       combination-source-verifier-id combination-source-verifier-revision))

(def comparison-source-adapter-implementation-root
  (implementation-root comparison-source-adapter-id comparison-source-adapter-revision
                       comparison-source-verifier-id comparison-source-verifier-revision))

(def differential-source-adapter-implementation-root
  (implementation-root differential-source-adapter-id differential-source-adapter-revision
                       differential-source-verifier-id differential-source-verifier-revision))

(def scenario-source-adapter-implementation-root
  (implementation-root scenario-source-adapter-id scenario-source-adapter-revision
                       scenario-source-verifier-id scenario-source-verifier-revision))

(defn result-binding-root
  [{:keys [kind definition-root subject-root revision-root scope-root trust-root
           result-id conditions-root claim-root method-root]}]
  (root "prf:research-result-binding.v1:"
        {:binding/kind kind
         :research-definition/root definition-root
         :subject/root subject-root
         :subject/revision-root revision-root
         :scope/root scope-root
         :trust-context/root trust-root
         :result/id result-id
         :conditions/root conditions-root
         :claim/root claim-root
         :method/root method-root}))

(defn- require-root! [value field]
  (when-not (hash-ref/valid-sha256-ref? value)
    (throw (ex-info "Expected a canonical SHA-256 reference"
                    {:field field :value value})))
  value)

(defn- read-edn! [file]
  (with-open [reader (java.io.PushbackReader. (io/reader file))]
    (edn/read reader)))

(defn- read-json! [file]
  (json/read-str (slurp file)))

(defn- package-file [root path]
  (let [base (.normalize (.toPath (io/file root)))
        target (.normalize (.toPath (io/file root path)))]
    (when-not (.startsWith target base)
      (throw (ex-info "Benchmark package path escapes run root"
                      {:path path})))
    (let [file (.toFile target)]
      (when-not (.isFile file)
        (throw (ex-info "Benchmark package artifact is missing"
                        {:path path})))
      file)))

(defn- package-binding [run-root]
  (let [verification (benchmark-verify/verify! run-root)]
    (if-not (= "passed" (get verification "status"))
      {:verification verification}
      (let [completion (read-json! (package-file run-root "completion.json"))
            plan (read-edn! (package-file run-root "benchmark/execution-plan.edn"))
            package-root (str "sha256:" (get completion "bundle_root_hash"))]
        (require-root! package-root :benchmark/package-root)
        {:package/root package-root
         :benchmark/id (get plan :benchmark/id)
         :executions (:executions plan)
         :verification verification}))))

(defn- trusted-context! [context]
  (let [verifiers (:verifiers context)
        adapters (:adapters context)
        registry-roots (:registry-roots context)
        verifier-ids (set (map (juxt :id :revision) verifiers))
        adapter-ids (set (map (juxt :id :revision :implementation/root) adapters))]
    (when-not (and (vector? verifiers) (seq verifiers)
                   (vector? adapters) (seq adapters)
                   (vector? registry-roots) (seq registry-roots)
                   (= #{:verifiers :adapters :registry-roots} (set (keys context)))
                   (= (count verifiers) (count verifier-ids))
                   (= (count adapters) (count adapter-ids))
                   (= (count registry-roots) (count (distinct registry-roots)))
                   (every? (fn [{:keys [id revision] :as verifier}]
                             (and (= #{:id :revision} (set (keys verifier)))
                                  (qualified-keyword? id) (string? revision) (not-empty revision)))
                           verifiers)
                   (every? (fn [{:keys [id revision] :as adapter}]
                             (and (= #{:id :revision :implementation/root} (set (keys adapter)))
                                  (qualified-keyword? id) (string? revision) (not-empty revision)
                                  (hash-ref/valid-sha256-ref? (:implementation/root adapter))))
                           adapters)
                   (every? hash-ref/valid-sha256-ref? registry-roots))
      (throw (ex-info "Trust context is malformed"
                      {:verifiers verifiers :adapters adapters :registry-roots registry-roots})))
    (when-not (= registry-roots (vec (sort registry-roots)))
      (throw (ex-info "Trust-context registry roots must be sorted" {})))
    (when-not (= verifiers (vec (sort-by (juxt (comp str :id) :revision) verifiers)))
      (throw (ex-info "Trust-context verifiers must be canonically sorted" {})))
    (when-not (= adapters (vec (sort-by (juxt (comp str :id) :revision :implementation/root) adapters)))
      (throw (ex-info "Trust-context adapters must be canonically sorted" {})))
    (doseq [adapter adapters]
      (require-root! (:implementation/root adapter) :adapter/implementation-root))
    (trust-context-root context)))

(defn- benchmark-source-trusted? [context]
  (and (some #(= [source-verifier-id source-verifier-revision]
                 [(:id %) (:revision %)])
             (:verifiers context))
       (some #(and (= source-adapter-id (:id %))
                   (= source-adapter-revision (:revision %))
                   (= benchmark-adapter-implementation-root (:implementation/root %)))
             (:adapters context))))

(defn- combination-source-trusted? [context]
  (and (some #(= [combination-source-verifier-id
                  combination-source-verifier-revision]
                 [(:id %) (:revision %)])
             (:verifiers context))
       (some #(and (= combination-source-adapter-id (:id %))
                   (= combination-source-adapter-revision (:revision %))
                   (= combination-source-adapter-implementation-root
                      (:implementation/root %)))
             (:adapters context))))

(defn- comparison-source-trusted? [context]
  (and (some #(= [comparison-source-verifier-id
                  comparison-source-verifier-revision]
                 [(:id %) (:revision %)])
             (:verifiers context))
       (some #(and (= comparison-source-adapter-id (:id %))
                   (= comparison-source-adapter-revision (:revision %))
                   (= comparison-source-adapter-implementation-root
                      (:implementation/root %)))
             (:adapters context))))

(defn- differential-source-trusted? [context]
  (and (some #(= [differential-source-verifier-id
                  differential-source-verifier-revision]
                 [(:id %) (:revision %)])
             (:verifiers context))
       (some #(and (= differential-source-adapter-id (:id %))
                   (= differential-source-adapter-revision (:revision %))
                   (= differential-source-adapter-implementation-root
                      (:implementation/root %)))
             (:adapters context))))

(defn- scenario-source-trusted? [context]
  (and (some #(= [scenario-source-verifier-id scenario-source-verifier-revision]
                 [(:id %) (:revision %)])
             (:verifiers context))
       (some #(and (= scenario-source-adapter-id (:id %))
                   (= scenario-source-adapter-revision (:revision %))
                   (= scenario-source-adapter-implementation-root
                      (:implementation/root %)))
             (:adapters context))))

(declare combine-research verify-combination)

(defn protocol-subject-root [protocol-id]
  (root "prf:research-protocol-subject.v1:" {:protocol/id protocol-id}))

(defn protocol-revision-root [revision]
  (root "prf:research-protocol-revision.v1:" {:protocol/revision revision}))

(defn benchmark-scope-root [benchmark-id]
  (root "prf:research-benchmark-scope.v1:" {:benchmark/id benchmark-id}))

(defn- scenario-id [value]
  (when-not (and (string? value) (not-empty value))
    (throw (ex-info "Benchmark execution has no scenario ID" {:scenario/id value})))
  (keyword "scenario" value))

(defn- invariant-id [value]
  (cond
    (and (keyword? value) (qualified-keyword? value)) value
    (keyword? value) (keyword "invariant" (name value))
    (and (string? value) (not-empty value)) (keyword "invariant" value)
    :else (throw (ex-info "Benchmark invariant result has no stable identifier"
                          {:invariant/id value}))))

(defn- validate-execution-descriptor! [descriptor]
  (doseq [field [:scenario/model-root :protocol-config-hash :input/content-hash
                 :parameter-set-hash :required-checks-hash :resolved-flags-hash]]
    (when-not (hash-ref/valid-sha256-ref? (get descriptor field))
      (throw (ex-info "Benchmark descriptor is missing a resolved condition binding"
                      {:field field :value (get descriptor field)}))))
  (doseq [field [:protocol/id :protocol/revision :execution-profile]]
    (when-not (and (string? (get descriptor field))
                   (not-empty (get descriptor field)))
      (throw (ex-info "Benchmark descriptor is missing a method binding"
                      {:field field :value (get descriptor field)}))))
  descriptor)

(defn- normalize-invariant-results
  [definition-root subject-root revision-root scope-root trust-root package-root
   execution-root benchmark-id descriptor summary]
  (let [_ (validate-execution-descriptor! descriptor)
        results (:invariant-results summary)
        conditions-root (root "prf:research-execution-conditions.v1:"
                              (select-keys descriptor [:scenario/model-root :protocol-config-hash
                                                       :input/content-hash :parameter-set-hash
                                                       :required-checks-hash :resolved-flags-hash
                                                       :execution-profile :seed-schedule]))
        method-root (root "prf:research-benchmark-method.v1:"
                          (select-keys descriptor [:protocol/id :protocol/revision
                                                   :execution-profile :protocol-config-hash
                                                   :required-checks-hash]))]
    (when-not (vector? results)
      (throw (ex-info "Benchmark execution invariant results must be a vector"
                      {:execution execution-root :invariant-results results})))
    (let [normalized (->> results
                          (map (fn [{:keys [id result] :as row}]
                                 (let [id (invariant-id id)
                                       outcome (case result
                                                 :pass :holds
                                                 :fail :violated
                                                 :inconclusive :inconclusive
                                                 (throw (ex-info "Benchmark invariant result has an unsupported status"
                                                                 {:execution execution-root :invariant row})))
                                       claim-root (root "prf:research-invariant-claim.v1:"
                                                        {:benchmark/id benchmark-id
                                                         :invariant/id id
                                                         :required-checks-hash (:required-checks-hash descriptor)})
                                       binding (result-binding-root {:kind :invariant
                                                                     :definition-root definition-root
                                                                     :subject-root subject-root
                                                                     :revision-root revision-root
                                                                     :scope-root scope-root
                                                                     :trust-root trust-root
                                                                     :result-id id
                                                                     :conditions-root conditions-root
                                                                     :claim-root claim-root
                                                                     :method-root method-root})]
                                   (when-not (and (= #{:id :result} (set (keys row)))
                                                  (contains? #{:pass :fail :inconclusive} result))
                                     (throw (ex-info "Benchmark invariant result has an invalid schema"
                                                     {:execution execution-root :invariant row})))
                                   {:invariant/id id
                                    :conditions/root conditions-root
                                    :claim/root claim-root
                                    :method/root method-root
                                    :result-binding/root binding
                                    :evaluation/status :evaluated
                                    :evaluation/outcome outcome
                                    :evidence-roots (->> [execution-root package-root]
                                                         distinct sort vec)})))
                          (sort-by (juxt (comp str :invariant/id) :result-binding/root))
                          vec)
          ids (map (juxt :invariant/id :result-binding/root) normalized)]
      (when-not (= (count ids) (count (distinct ids)))
        (throw (ex-info "Benchmark invariant result IDs and bindings must be unique"
                        {:execution execution-root :ids ids})))
      normalized)))

(defn- normalize-execution [frozen trust-root package-root benchmark-id entry run-root]
  (let [definition (:research-definition frozen)
        descriptor (:execution/descriptor entry)
        execution-root (:execution/id entry)
        dir (:execution/directory entry)
        summary (read-edn! (package-file run-root
                                         (str "benchmark/executions/" dir "/execution-summary.edn")))
        protocol-id (:protocol/id descriptor)
        protocol-revision (:protocol/revision descriptor)
        subject-root (protocol-subject-root protocol-id)
        revision-root (protocol-revision-root protocol-revision)
        scope-root (benchmark-scope-root benchmark-id)
        definition-root (:research-definition/root frozen)
        conditions-root (root "prf:research-execution-conditions.v1:"
                              (select-keys descriptor [:scenario/model-root :protocol-config-hash
                                                       :input/content-hash :parameter-set-hash
                                                       :required-checks-hash :resolved-flags-hash
                                                       :execution-profile :seed-schedule]))
        claim-root (root "prf:research-benchmark-claim.v1:"
                         {:benchmark/id benchmark-id
                          :required-checks-hash (:required-checks-hash descriptor)})
        method-root (root "prf:research-benchmark-method.v1:"
                          (select-keys descriptor [:protocol/id :protocol/revision
                                                   :execution-profile :protocol-config-hash
                                                   :required-checks-hash]))
        _ (validate-execution-descriptor! descriptor)
        sid (scenario-id (get-in descriptor [:scenario/id]))
        outcome (case (:outcome summary)
                  :pass :holds
                  :fail :violated
                  :inconclusive :inconclusive
                  :inconclusive)
        binding (result-binding-root {:kind :scenario
                                      :definition-root definition-root
                                      :subject-root subject-root
                                      :revision-root revision-root
                                      :scope-root scope-root
                                      :trust-root trust-root
                                      :result-id sid
                                      :conditions-root conditions-root
                                      :claim-root claim-root
                                      :method-root method-root})]
    (require-root! execution-root :execution/id)
    (when-not (and (= subject-root (get definition subject-root-key))
                   (= revision-root (get definition subject-revision-root-key))
                   (= scope-root (get definition scope-root-key)))
      (throw (ex-info "Benchmark execution does not match frozen research subject/revision/scope"
                      {:benchmark/id benchmark-id
                       :protocol/id protocol-id :protocol/revision protocol-revision
                       :expected {:subject/root subject-root
                                  :subject/revision-root revision-root
                                  :scope/root scope-root}
                       :definition {:subject/root (get definition subject-root-key)
                                    :subject/revision-root (get definition subject-revision-root-key)
                                    :scope/root (get definition scope-root-key)}})))
    (when-not (contains? #{:pass :fail :inconclusive} (:outcome summary))
      (throw (ex-info "Benchmark execution outcome is not evaluable"
                      {:execution execution-root :outcome (:outcome summary)})))
    {:source/root execution-root
     :source/container-root package-root
     :source/schema "benchmark-execution.v1"
     :source/verification :verified
     :source/applicability :current
     :research-definition/root definition-root
     :subject/root subject-root
     :subject/revision-root revision-root
     :scope/root scope-root
     :trust-context/root trust-root
     :scenario-results [{:scenario/id sid
                         :conditions/root conditions-root
                         :claim/root claim-root
                         :method/root method-root
                         :result-binding/root binding
                         :evaluation/status :evaluated
                         :evaluation/outcome outcome
                         :evidence-roots (->> [execution-root package-root]
                                              distinct sort vec)}]
     :invariant-results (normalize-invariant-results definition-root subject-root revision-root
                                                     scope-root trust-root package-root
                                                     execution-root benchmark-id descriptor summary)
     :comparison-roots []}))

(defn- unavailable-source-row [definition trust-root source-root source-schema status]
  (let [body (:research-definition definition)]
    {:source/root source-root
     :source/container-root source-root
     :source/schema source-schema
     :source/verification status
     :source/applicability :current
     :research-definition/root (:research-definition/root definition)
     :subject/root (get body subject-root-key)
     :subject/revision-root (get body subject-revision-root-key)
     :scope/root (get body scope-root-key)
     :trust-context/root trust-root
     :scenario-results []
     :invariant-results []
     :comparison-roots []}))

(defn- unavailable-benchmark-rows
  [definition trust-root package-root source status]
  (let [entries (try
                  (:executions
                   (read-edn! (package-file (:run-root source)
                                            "benchmark/execution-plan.edn")))
                  (catch Exception _ nil))
        requested (set (:execution/ids source))
        entries (if (seq requested)
                  (filterv #(contains? requested (:execution/id %)) entries)
                  entries)
        execution-roots (mapv :execution/id entries)]
    (if (and (seq execution-roots)
             (every? hash-ref/valid-sha256-ref? execution-roots))
      (mapv #(assoc (unavailable-source-row definition trust-root %
                                            "benchmark-execution.v1" status)
                    :source/container-root package-root)
            execution-roots)
      [(unavailable-source-row definition trust-root package-root
                               "benchmark-run-package.v1" status)])))

(defn- normalize-benchmark-source [definition trust-context trust-root source]
  (let [expected-package-root (require-root! (:source/package-root source)
                                             :benchmark/package-root)
        package-info (when (benchmark-source-trusted? trust-context)
                       (package-binding (:run-root source)))]
    (if-not (benchmark-source-trusted? trust-context)
      (unavailable-benchmark-rows definition trust-root expected-package-root
                                  source :unverified)
      (if-not (= "passed" (get-in package-info [:verification "status"]))
        (unavailable-benchmark-rows definition trust-root expected-package-root
                                    source :invalid)
        (let [package-root (:package/root package-info)
              benchmark-id (:benchmark/id package-info)
              executions (:executions package-info)
              _ (when-not (= package-root expected-package-root)
                  (throw (ex-info "Benchmark package root does not match the supplied root"
                                  {:expected expected-package-root :actual package-root})))
              selected (set (:execution/ids source))
              entries (if (seq selected)
                        (filterv #(contains? selected (:execution/id %)) executions)
                        executions)]
          (when (and (contains? source :execution/ids)
                     (or (not (vector? (:execution/ids source)))
                         (empty? (:execution/ids source))
                         (not= (count (:execution/ids source)) (count selected))))
            (throw (ex-info "Execution selection must be a non-empty vector of unique IDs"
                            {:execution/ids (:execution/ids source)})))
          (when (and (seq selected) (not= selected (set (map :execution/id entries))))
            (throw (ex-info "Selected execution IDs are missing from the verified benchmark package"
                            {:missing (set/difference selected (set (map :execution/id entries)))})))
          (when (empty? entries)
            (throw (ex-info "Benchmark package source selection is empty" {})))
          (mapv #(normalize-execution definition trust-root package-root benchmark-id % (:run-root source)) entries))))))

(defn- normalize-combination-source [definition trust-context trust-root source]
  (when-not (= #{:source/adapter :source/package-root :research-combination :source/inputs}
               (set (keys source)))
    (throw (ex-info "Research-combination source has an invalid schema"
                    {:source/keys (set (keys source))})))
  (let [expected-root (require-root! (:source/package-root source)
                                     :research-combination/root)
        artifact (:research-combination source)
        inputs (:source/inputs source)]
    (when-not (and (= schema (:artifact/schema artifact))
                   (= expected-root (:research-combination/root artifact))
                   (vector? inputs) (seq inputs))
      (throw (ex-info "Research-combination source is missing its rooted artifact or leaf inputs"
                      {:research-combination/root (:research-combination/root artifact)
                       :source/package-root expected-root})))
    (cond
      (not (combination-source-trusted? trust-context))
      [(unavailable-source-row definition trust-root expected-root schema :unverified)]

      :else
      (let [context {:research-definition definition
                     :trust-context trust-context
                     :sources inputs
                     :combination artifact}
            verification (verify-combination context)]
        (if-not (:valid? verification)
          [(unavailable-source-row definition trust-root expected-root schema :invalid)]
          (->> (get-in artifact [:projection :sources])
               (mapv #(assoc % :source/container-root expected-root))))))))

(defn- normalize-scenario-source [definition trust-context trust-root source]
  (when-not (= #{:source/adapter :source/package-root :run-root}
               (set (keys source)))
    (throw (ex-info "Scenario-run package source has an invalid schema"
                    {:source/keys (set (keys source))})))
  (let [expected-root (require-root! (:source/package-root source)
                                     :scenario/package-root)
        run-root (:run-root source)
        trusted? (scenario-source-trusted? trust-context)
        verification (when trusted? (scenario-verify/verify! run-root))
        package-valid? (and trusted? (package-index/runnable? run-root))
        read-index (package-index/read-index run-root)
        index (:index read-index)]
    (cond
      (not trusted?)
      [(unavailable-source-row definition trust-root expected-root
                               "scenario-run-package.v1" :unverified)]

      (not (and (= "passed" (get verification "status")) package-valid?))
      [(unavailable-source-row definition trust-root expected-root
                               "scenario-run-package.v1" :invalid)]

      (or (not= :single-scenario (:run/type index))
          (not= expected-root
                (str "sha256:" (:bundle/root-hash index))))
      (throw (ex-info "Scenario package root or package type does not match the supplied source"
                      {:expected expected-root
                       :actual (:bundle/root-hash index)
                       :run/type (:run/type index)}))

      :else
      (let [input-ref (get-in index [:artifacts :input-snapshot :ref])
            runner-ref (get-in index [:artifacts :runner-finalization :ref])
            input (read-edn! (package-file run-root input-ref))
            runner (read-json! (package-file run-root runner-ref))
            scenario-name (:scenario/id index)
            scenario-key (scenario-id scenario-name)
            protocol-id (:protocol input)
            protocol-id (if (keyword? protocol-id) (name protocol-id) (str protocol-id))
            protocol-subject (protocol-subject-root protocol-id)
            declared-protocol-revision (protocols/protocol-revision protocol-id)
            _ (when-not (and (string? declared-protocol-revision)
                             (not-empty declared-protocol-revision))
                (throw (ex-info "Scenario source protocol has no registered implementation revision"
                                {:protocol/id protocol-id})))
            protocol-revision (protocol-revision-root declared-protocol-revision)
            body (:research-definition definition)
            subject-root (get body subject-root-key)
            revision-root (get body subject-revision-root-key)
            definition-scope-root (get body scope-root-key)
            package-scope-root (get input scope-root-key)
            scope-root package-scope-root
            outcome (case (get-in runner ["execution/result" "semantic/outcome"])
                      "pass" :holds
                      "fail" :violated
                      "inconclusive" :inconclusive
                      nil)
            source-root expected-root
            conditions-root (root "prf:research-scenario-conditions.v1:"
                                  {:input/content-root (:sha256
                                                        (get-in index [:artifacts :input-snapshot]))})
            claim-root (root "prf:research-scenario-claim.v1:"
                             {:research-definition/root (:research-definition/root definition)
                              :scenario/id scenario-key})
            method-root (root "prf:research-scenario-method.v1:"
                              {:protocol/id protocol-id
                               :protocol/revision declared-protocol-revision
                               :runner/implementation-hash (get-in runner
                                                                   ["runner/implementation-hash"])})
            binding (result-binding-root {:kind :scenario
                                          :definition-root (:research-definition/root definition)
                                          :subject-root subject-root
                                          :revision-root revision-root
                                          :scope-root scope-root
                                          :trust-root trust-root
                                          :result-id scenario-key
                                          :conditions-root conditions-root
                                          :claim-root claim-root
                                          :method-root method-root})]
        (when-not (and (= protocol-subject subject-root)
                       (= protocol-revision revision-root)
                       (hash-ref/valid-sha256-ref? definition-scope-root)
                       (hash-ref/valid-sha256-ref? package-scope-root)
                       (= package-scope-root definition-scope-root))
          (throw (ex-info "Scenario package does not match frozen research subject, revision, or scope"
                          {:protocol/id protocol-id
                           :expected {:subject/root protocol-subject
                                      :subject/revision-root protocol-revision
                                      :scope/root definition-scope-root}
                           :definition {:subject/root subject-root
                                        :subject/revision-root revision-root
                                        :scope/root definition-scope-root}
                           :package {:scope/root package-scope-root}})))
        (when-not outcome
          (throw (ex-info "Scenario package has no supported semantic outcome"
                          {:run/id (:run/id index)
                           :outcome (get-in runner ["execution/result" "semantic/outcome"])})))
        [{:source/root source-root
          :source/container-root source-root
          :source/schema "scenario-run-package.v1"
          :source/verification :verified
          :source/applicability :current
          :research-definition/root (:research-definition/root definition)
          :subject/root subject-root
          :subject/revision-root revision-root
          :scope/root scope-root
          :trust-context/root trust-root
          :scenario-results [{:scenario/id scenario-key
                              :conditions/root conditions-root
                              :claim/root claim-root
                              :method/root method-root
                              :result-binding/root binding
                              :evaluation/status :evaluated
                              :evaluation/outcome outcome
                              :evidence-roots [source-root]}]
          :invariant-results []
          :comparison-roots []}]))))

(defn- normalize-source [definition trust-context trust-root source]
  (case (:source/adapter source)
    :prf/benchmark-run-package
    (normalize-benchmark-source definition trust-context trust-root source)

    :prf/research-combination
    (normalize-combination-source definition trust-context trust-root source)

    :prf/scenario-run-package
    (normalize-scenario-source definition trust-context trust-root source)

    (throw (ex-info "No registered research source adapter for this schema"
                    {:adapter (:source/adapter source)}))))

(defn- comparison-source-row
  [definition trust-context trust-root comparison-input]
  (let [analysis-input? (= #{:comparison/id :comparison/root :left :right
                             :research-analysis-comparison}
                           (set (keys comparison-input)))
        differential-input? (= #{:comparison/id :comparison/root :left :right
                                 :research-differential}
                               (set (keys comparison-input)))
        differential? (and (map? comparison-input) differential-input?)
        _ (when-not (and (map? comparison-input)
                         (or analysis-input? differential-input?)
                         (qualified-keyword? (:comparison/id comparison-input)))
            (throw (ex-info "Research comparison input has an invalid schema"
                            {:comparison-input comparison-input})))
        comparison-root (require-root! (:comparison/root comparison-input)
                                       :comparison/root)
        artifact (if differential?
                   (:research-differential comparison-input)
                   (:research-analysis-comparison comparison-input))
        input? (and (map? (:left comparison-input))
                    (map? (:right comparison-input))
                    (map? artifact)
                    (if differential?
                      (and (map? (get-in comparison-input [:left :research-combination]))
                           (map? (get-in comparison-input [:left :research-completion]))
                           (map? (get-in comparison-input [:right :research-combination]))
                           (map? (get-in comparison-input [:right :research-completion])))
                      true))
        differential-verifier (when differential?
                                (requiring-resolve
                                 'resolver-sim.benchmark.research-workflow/verify-differential))
        verification (cond
                       (not (if differential?
                              (differential-source-trusted? trust-context)
                              (comparison-source-trusted? trust-context))) :unverified
                       (not input?) :unverified
                       (or (not= comparison-root
                                 (if differential?
                                   (:research-differential/root artifact)
                                   (:research-analysis-comparison/root artifact)))
                           (not (:valid? (if differential?
                                           (differential-verifier comparison-input)
                                           (analysis-comparison/verify-comparison
                                            comparison-input))))) :invalid
                       :else :verified)
        expected (:research-definition definition)
        bindings (select-keys expected [subject-root-key subject-revision-root-key scope-root-key])
        bound? (if differential?
                 (let [combinations (when input?
                                      [(get-in comparison-input [:left :research-combination])
                                       (get-in comparison-input [:right :research-combination])])]
                   (and input?
                        (some #(= (:research-definition/root definition)
                                  (:research-definition/root %)) combinations)
                        (every? #(and (= (get bindings subject-root-key) (:subject/root %))
                                      (= (get bindings scope-root-key) (:scope/root %)))
                                combinations)))
                 (let [analyses (when input? [(:left comparison-input)
                                              (:right comparison-input)])]
                   (and input?
                        (every? (fn [analysis]
                                  (and (= (:research-definition/root definition)
                                          (:research-definition/root analysis))
                                       (= (get bindings subject-root-key) (:subject/root analysis))
                                       (= (get bindings subject-revision-root-key)
                                          (:subject/revision-root analysis))
                                       (= (get bindings scope-root-key) (:scope/root analysis))))
                                analyses))))
        verification (if (and (= :verified verification) (not bound?)) :invalid verification)]
    {:source/root comparison-root
     :source/container-root comparison-root
     :source/schema (if differential?
                      "research-differential.v1"
                      analysis-comparison/schema)
     :source/verification verification
     :source/applicability :current
     :research-definition/root (:research-definition/root definition)
     :subject/root (get bindings subject-root-key)
     :subject/revision-root (get bindings subject-revision-root-key)
     :scope/root (get bindings scope-root-key)
     :trust-context/root trust-root
     :scenario-results []
     :invariant-results []
     :comparison-roots [comparison-root]}))

(defn- conflict-rows [sources]
  (let [results (mapcat (fn [source]
                          (concat (map (fn [result]
                                         {:source/root (:source/root source)
                                          :result result})
                                       (:scenario-results source))
                                  (map (fn [result]
                                         {:source/root (:source/root source)
                                          :result result})
                                       (:invariant-results source))))
                        sources)
        kind-of (fn [result]
                  (if (contains? result :scenario/id) :scenario :invariant))
        id-of (fn [result]
                (or (:scenario/id result) (:invariant/id result)))
        groups (group-by (fn [{:keys [result]}]
                           [(kind-of result) (id-of result) (:result-binding/root result)])
                         results)]
    (->> groups
         (keep (fn [[[kind id binding-root] rows]]
                 (let [by-outcome (group-by (comp :evaluation/outcome :result) rows)]
                   (when (> (count by-outcome) 1)
                     {:kind kind
                      :id id
                      :result-binding/root binding-root
                      :outcomes (->> by-outcome
                                     (map (fn [[outcome entries]]
                                            {:outcome outcome
                                             :source-roots (->> entries
                                                                (map :source/root)
                                                                distinct sort vec)}))
                                     (sort-by (comp str :outcome))
                                     vec)}))))
         (sort-by (juxt (comp str :kind) (comp str :id) :result-binding/root))
         vec)))

(defn- validate-definition! [definition]
  (let [expected (:research-definition/root definition)
        body (:research-definition definition)]
    (when-not (and (map? body)
                   (= expected (hash-ref/sha256-ref
                                (hc/domain-hash :research-definition body)))
                   (hash-ref/valid-sha256-ref? (get body subject-root-key))
                   (hash-ref/valid-sha256-ref? (get body subject-revision-root-key))
                   (hash-ref/valid-sha256-ref? (get body scope-root-key)))
      (throw (ex-info "Frozen research definition or required binding is invalid"
                      {:research-definition/root expected})))
    definition))

(defn- merge-source-row [by-root row]
  (if-let [existing (get by-root (:source/root row))]
    (cond
      (= existing row) by-root
      (= (dissoc existing :source/container-root)
         (dissoc row :source/container-root))
      (assoc by-root (:source/root row)
             (assoc existing :source/container-root
                    (first (sort [(:source/container-root existing)
                                  (:source/container-root row)]))))
      :else
      (throw (ex-info "Duplicate source root resolves to different normalized data"
                      {:source/root (:source/root row)})))
    (assoc by-root (:source/root row) row)))

(defn combine-research
  "Resolve and independently verify concrete benchmark packages, then derive
  research-combination.v1. Input sources contain a package root and run-root;
  optional execution IDs select a committed subset of executions."
  [{:keys [research-definition trust-context sources comparison-inputs] :as _context}]
  (validate-definition! research-definition)
  (let [trust-root (trusted-context! trust-context)
        definition (:research-definition research-definition)
        comparison-ids (mapv :comparison/id comparison-inputs)
        _ (when-not (= (count comparison-ids) (count (distinct comparison-ids)))
            (throw (ex-info "Research comparison IDs must be unique"
                            {:comparison/ids comparison-ids})))
        rows (->> (concat
                   (mapcat #(normalize-source research-definition trust-context trust-root %) sources)
                   (map #(comparison-source-row research-definition trust-context trust-root %)
                        comparison-inputs))
                  (reduce merge-source-row {})
                  vals
                  (sort-by :source/root)
                  vec)
        body {:artifact/schema schema
              :research-definition/root (:research-definition/root research-definition)
              :subject/root (get definition subject-root-key)
              :subject/revision-root (get definition subject-revision-root-key)
              :scope/root (get definition scope-root-key)
              :trust-context/root trust-root
              :source-roots (mapv :source/root rows)
              :comparison-roots (->> rows (mapcat :comparison-roots) distinct sort vec)
              :projection {:sources rows :conflicts (conflict-rows rows)}}]
    (assoc body :research-combination/root (combination-root body))))

(defn verify-combination
  "Recompute a combination from its concrete package inputs and compare the
  complete derived artifact with the supplied artifact."
  [{:keys [combination] :as context}]
  (try
    (let [expected (combine-research context)]
      {:valid? (= expected combination)
       :expected/root (:research-combination/root expected)
       :actual/root (:research-combination/root combination)
       :errors (if (= expected combination) [] [:research-combination/mismatch])})
    (catch clojure.lang.ExceptionInfo e
      {:valid? false :errors [(or (:reason (ex-data e)) :research-combination/invalid-input)]
       :message (.getMessage e)})))
