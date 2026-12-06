(ns resolver-sim.manifest.application-execution-test
  (:require [clojure.test :refer [deftest is]]
            [clojure.data.json :as json]
            [clojure.edn :as edn]
            [resolver-sim.benchmark.manifest :as benchmark-manifest]
            [resolver-sim.conformance.environment :as environment]
            [resolver-sim.execution.executable-distribution :as executable-distribution]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.manifest.adapters :as adapters]
            [resolver-sim.manifest.application-binding :as application-binding]
            [resolver-sim.manifest.cli :as manifest-cli]
            [resolver-sim.manifest.definition :as definition]
            [resolver-sim.manifest.resolution :as resolution]
            [resolver-sim.commands.run-benchmark :as run-benchmark]
            [resolver-sim.research.composition :as research-composition]
            [resolver-sim.research.withdrawal :as withdrawal]
            [resolver-sim.use-cases.application :as use-case-application]
            [resolver-sim.risk.limit-policy :as risk-policy]))

(defn- verify-in-independent-process [run-root]
  (let [run-root-path (if (instance? java.io.File run-root)
                        (.getPath ^java.io.File run-root)
                        (str run-root))
        expression (str "(require '[resolver-sim.benchmark.verify :as verify]) "
                        "(let [result (verify/verify! " (pr-str run-root-path) ")] "
                        "(prn result) "
                        "(System/exit (if (= \"passed\" (get result \"status\")) 0 2)))")
        process (-> (ProcessBuilder. ^java.util.List ["clojure" "-M:test" "-e" expression])
                    (.redirectErrorStream true)
                    (.start))
        output (slurp (.getInputStream process))
        exit-code (.waitFor process)]
    {:exit-code exit-code :output output}))

(defn- run-packaged-manifest-benchmark
  [{:keys [benchmark-file run-root manifest-file use-case-registry capability-file
           composition-file benchmark-manifests-file economic-file environment-file
           application-input-file]}]
  (let [jar-path (System/getenv "PRF_RUNNER_JAR")
        jar (java.io.File. jar-path)]
    (when-not (.isFile jar)
      (throw (ex-info "Packaged application qualification requires a built PRF runner"
                      {:jar (.getAbsolutePath jar)})))
    (let [args ["java" "-jar" (.getAbsolutePath jar) "run-benchmark"
                (.getPath ^java.io.File benchmark-file)
                "--run-root" (.getPath ^java.io.File run-root)
                "--prf-manifest" (.getPath ^java.io.File manifest-file)
                "--manifest-use-case-registry" use-case-registry
                "--manifest-capability-descriptors" (.getPath ^java.io.File capability-file)
                "--manifest-composition-artifacts" (.getPath ^java.io.File composition-file)
                "--manifest-benchmark-manifests" (.getPath ^java.io.File benchmark-manifests-file)
                "--manifest-economic-policies" (.getPath ^java.io.File economic-file)
                "--manifest-environments" (.getPath ^java.io.File environment-file)
                "--manifest-application-input" (.getPath ^java.io.File application-input-file)]
          output-file (java.io.File/createTempFile "prf-packaged-manifest-run" ".log")
          process (-> (ProcessBuilder. ^java.util.List args)
                      (.redirectErrorStream true)
                      (.redirectOutput output-file)
                      (.start))
          completed? (.waitFor process 300 java.util.concurrent.TimeUnit/SECONDS)
          _ (when-not completed?
              (.destroyForcibly process)
              (.waitFor process))
          output (slurp output-file)
          exit-code (if completed? (.exitValue process) 124)]
      (.delete output-file)
      {:exit-code exit-code :timed-out? (not completed?)
       :output output :runner-jar (.getAbsolutePath jar)})))

(defn- root [tag value]
  (hash-ref/sha256-ref (canonical/domain-hash tag value)))

(deftest executed-research-withdrawal-binds-to-a-resolved-application-manifest
  (let [use-case-registry "examples/researcher-accountability-registry.edn"
        use-case-id :research/accountable-withdrawal
        execution (research-composition/build-use-case-application
                   {:registry-path use-case-registry
                    :use-case-id use-case-id
                    :application-id :manifest-example/accountable-withdrawal
                    :case withdrawal/reference-case})
        capability (:descriptor execution)
        combination {:combination/id :manifest-example/withdrawal-allocation
                     :combination/version 1
                     :combination/nodes
                     [{:node/id :allocate
                       :capability/ref [(:capability/kind capability)
                                        (:capability/id capability)]
                       :capability/version (:capability/version capability)
                       :spec {}}]
                     :combination/input {:schema-ref :prf/allocation-context.v1
                                         :semantic-type :allocation-context}
                     :combination/expected-output
                     {:schema-ref :prf/allocation-result.v1
                      :semantic-type :allocation-result}
                     :combination/verification
                     {:obligations
                      [{:obligation/kind :invariant
                        :obligation/ref :pro-rata/conservation
                        :obligation/scope {:subject :combination/output
                                           :phase :post-execution}}]}}
        composition-set
        (adapters/composition-artifacts
         [{:combination combination
           :capability-descriptors [capability]
           :passive-invariant-claims [:pro-rata/conservation]}])
        use-case-set (adapters/use-case-artifacts use-case-registry)
        economic-policy
        (risk-policy/policy
         {:id "manifest-example/withdrawal"
          :unit/root (root :use-case-definition-v1 {:asset :synthetic-unit})
          :basis :after
          :limits [{:limit/id "available-cap"
                    :limit/kind :global
                    :limit/amount 1000}]})
        economic-set
        (adapters/risk-limit-economic-policy-artifacts [economic-policy])
        benchmark-body
        (edn/read-string
         (slurp "evaluation/benchmarks/packs/prf-core/yield-partial-fill-v1.edn"))
        benchmark
        (benchmark-manifest/build-manifest
         (assoc benchmark-body
                :benchmark/outcome-policy
                {:policy/kind :all-of
                 :policy/inputs [{:input/kind :scenario-results
                                  :input/selection :all}]}))
        benchmark-set (adapters/benchmark-artifacts [benchmark])
        environment-artifact
        (environment/environment
         {:profile/root (root :use-case-definition-v1 :withdrawal-profile)
          :implementation-registry/root (root :use-case-definition-v1 :local-implementation)
          :schema-catalog/root (root :use-case-definition-v1 :schemas-v1)
          :claim-policy-catalog/root (root :use-case-definition-v1 :claims-v1)
          :canonicalisation/id :prf-canonical-edn.v1
          :canonicalisation/implementation-root (root :use-case-definition-v1 :canonicalizer-v1)})
        environment-set (adapters/conformance-environment-artifacts [environment-artifact])
        evidence-set (adapters/evidence-policy-artifacts)
        reference-for (fn [artifacts role id]
                        (let [[[[artifact-role id schema artifact-root] _]]
                              (filter (fn [[key _]]
                                        (and (= role (first key))
                                             (= id (second key))))
                                      artifacts)]
                          {:ref/role artifact-role :ref/id id
                           :ref/schema schema :ref/root artifact-root}))
        use-case-ref (reference-for use-case-set :use-case use-case-id)
        capability-ref (reference-for (:capabilities composition-set) :capability
                                      (adapters/capability-reference-id capability))
        composition-ref (reference-for (:compositions composition-set) :composition
                                       (:combination/id combination))
        invariant-policy-ref (reference-for (:invariant-policies composition-set)
                                            :invariant-policy (:combination/id combination))
        economic-ref (reference-for economic-set :economic-policy
                                    (keyword (:risk-limit-policy/id economic-policy)))
        benchmark-ref (reference-for benchmark-set :benchmark (:benchmark/id benchmark))
        outcome-ref (reference-for benchmark-set :outcome-policy (:benchmark/id benchmark))
        environment-ref (reference-for environment-set :environment
                                       adapters/conformance-environment-id)
        evidence-ref (reference-for evidence-set :evidence-policy :evidence-policy/in-band)
        manifest (definition/build-manifest
                  {:manifest/id :manifest-example/accountable-withdrawal
                   :manifest/version 1
                   :manifest/profile :application
                   :manifest/refs [use-case-ref capability-ref composition-ref
                                   invariant-policy-ref economic-ref benchmark-ref
                                   outcome-ref evidence-ref environment-ref]})
        artifacts (merge use-case-set (:capabilities composition-set)
                         (:compositions composition-set)
                         (:invariant-policies composition-set)
                         economic-set benchmark-set environment-set evidence-set)
        resolved (resolution/resolve-manifest manifest artifacts adapters/resolvers)
        application-check
        (application-binding/verify-binding
         manifest resolved (:loaded execution)
         {:application (:application execution)
          :invocation-bindings [(:binding execution)]})
        manifest-file (java.io.File/createTempFile "prf-application-manifest" ".edn")
        application-file (java.io.File/createTempFile "prf-application-binding" ".edn")
        application-input-file (java.io.File/createTempFile "prf-application-input" ".edn")
        capability-file (java.io.File/createTempFile "prf-application-capabilities" ".edn")
        composition-file (java.io.File/createTempFile "prf-application-compositions" ".edn")
        benchmark-file (java.io.File/createTempFile "prf-application-benchmarks" ".edn")
        benchmark-selection-file (java.io.File/createTempFile "prf-application-selected-benchmark" ".edn")
        canonical-run-root (.toFile
                            (java.nio.file.Files/createTempDirectory
                             "prf-application-canonical-run"
                             (make-array java.nio.file.attribute.FileAttribute 0)))
        economic-file (java.io.File/createTempFile "prf-application-economics" ".edn")
        environment-file (java.io.File/createTempFile "prf-application-environment" ".edn")]
    (is (:valid? resolved) (pr-str (:errors resolved)))
    (is (= :passed (:compatibility/status resolved)))
    (is (= :passed (:application-binding/status application-check)))
    (is (= :contents-verified (:evidence/status application-check)))
    (is (:valid? (:validation execution)))
    (is (= [35 21 14]
           (mapv #(get-in (:allocation execution) [:rows % :funded-entitlement])
                 [:alice :bob :carol])))
    (try
      (spit manifest-file (pr-str manifest))
      (spit application-file
            (pr-str {:application (:application execution)
                     :invocation-bindings [(:binding execution)]}))
      (spit application-input-file
            (pr-str {:use-case/id use-case-id
                     :application/id :manifest-example/accountable-withdrawal
                     :case withdrawal/reference-case}))
      (spit capability-file (pr-str [capability]))
      (spit composition-file
            (pr-str [{:combination combination
                      :capability-descriptors [capability]
                      :passive-invariant-claims [:pro-rata/conservation]}]))
      (spit benchmark-file (pr-str [benchmark]))
      (spit benchmark-selection-file (pr-str benchmark))
      (spit economic-file (pr-str [economic-policy]))
      (spit environment-file (pr-str [environment-artifact]))
      (let [run-binding
            (run-benchmark/resolve-manifest-binding
             {:manifest-path (.getPath manifest-file)
              :use-case-registry use-case-registry
              :capability-descriptors (.getPath capability-file)
              :composition-artifacts (.getPath composition-file)
              :benchmark-manifests (.getPath benchmark-file)
              :economic-policies (.getPath economic-file)
              :environments (.getPath environment-file)
              :application-binding (.getPath application-file)})]
        (is (= (:application/root (:application execution))
               (:application/root run-binding)))
        (is (= :exact-artifact-closure (:verification/status run-binding))))
      (let [run-binding
            (run-benchmark/resolve-manifest-binding
             {:manifest-path (.getPath manifest-file)
              :use-case-registry use-case-registry
              :capability-descriptors (.getPath capability-file)
              :composition-artifacts (.getPath composition-file)
              :benchmark-manifests (.getPath benchmark-file)
              :economic-policies (.getPath economic-file)
              :environments (.getPath environment-file)
              :application-input (.getPath application-input-file)})
            execution-evidence (:application-execution run-binding)]
        (is (= (:application/root (:application execution))
               (get-in run-binding [:application-binding :application :application/root])))
        (is (= :completed (:execution/status execution-evidence)))
        (is (= (:allocation execution) (:execution/output execution-evidence)))
        (is (research-composition/valid-application-execution-evidence?
             execution-evidence
             (:application (:application-binding run-binding))
             (:invocation-bindings (:application-binding run-binding))))
        (is (false? (research-composition/valid-application-execution-evidence?
                     (assoc execution-evidence :execution/output
                            (assoc (:allocation execution) :liability 999))
                     (:application (:application-binding run-binding))
                     (:invocation-bindings (:application-binding run-binding))))))
      (let [packaged-runner? (boolean (System/getenv "PRF_RUNNER_JAR"))
            run-options {:cmd/args [(.getPath benchmark-selection-file)]
                         :run-root (.getPath canonical-run-root)
                         :prf-manifest (.getPath manifest-file)
                         :manifest-use-case-registry use-case-registry
                         :manifest-capability-descriptors (.getPath capability-file)
                         :manifest-composition-artifacts (.getPath composition-file)
                         :manifest-benchmark-manifests (.getPath benchmark-file)
                         :manifest-economic-policies (.getPath economic-file)
                         :manifest-environments (.getPath environment-file)
                         :manifest-application-input (.getPath application-input-file)}
            run-result (if packaged-runner?
                         (run-packaged-manifest-benchmark
                          {:benchmark-file benchmark-selection-file
                           :run-root canonical-run-root
                           :manifest-file manifest-file
                           :use-case-registry use-case-registry
                           :capability-file capability-file
                           :composition-file composition-file
                           :benchmark-manifests-file benchmark-file
                           :economic-file economic-file
                           :environment-file environment-file
                           :application-input-file application-input-file})
                         (with-redefs [executable-distribution/current-runtime-artifact-root
                                       (constantly (str "sha256:" (apply str (repeat 64 "0"))))]
                           (run-benchmark/run run-options)))
            run-manifest-file (java.io.File. canonical-run-root "manifest/run.json")
            verification (when (.isFile run-manifest-file)
                           (verify-in-independent-process canonical-run-root))
            run-manifest (when (.isFile run-manifest-file)
                           (json/read-str (slurp run-manifest-file)))]
        (is (= 0 (:exit-code run-result)) (pr-str run-result))
        (when packaged-runner?
          (is (= 9 (count (re-seq #"scenario/end" (:output run-result)))))
          (is (= 9 (count (re-seq #":outcome :pass" (:output run-result))))))
        (is (= 0 (:exit-code verification)) (:output verification))
        (is (re-find #"application-execution.*true" (:output verification)))
        (is (re-find #"manifest-outcome-policy.*true" (:output verification)))
        (is (= "manifest/resolved-benchmark.edn"
               (get-in run-manifest ["layout" "resolved_benchmark"]))))
      (let [verification-root (.toFile
                               (java.nio.file.Files/createTempDirectory
                                "prf-application-binding-verification"
                                (make-array java.nio.file.attribute.FileAttribute 0)))
            verification-manifest-dir (java.io.File. verification-root "manifest")
            execution-evidence
            (research-composition/application-execution-evidence execution withdrawal/reference-case)
            verification-run-manifest
            {"layout" {"application_binding" "manifest/application-binding.edn"
                       "application_execution" "manifest/application-execution.edn"}
             "prf_manifest_binding"
             {"application_root" (:application/root (:application execution))
              "application_binding_status" "passed"
              "application_evidence_status" "contents-verified"
              "application_execution_root" (:execution/root execution-evidence)
              "application_execution_status" "completed"}}
            verify-application-root
            (requiring-resolve 'resolver-sim.benchmark.verify/application-binding-root-valid?)
            verify-application-execution
            (requiring-resolve 'resolver-sim.benchmark.verify/application-execution-valid?)]
        (try
          (.mkdirs verification-manifest-dir)
          (spit (java.io.File. verification-manifest-dir "application-binding.edn")
                (pr-str {:application (:application execution)
                         :invocation-bindings [(:binding execution)]}))
          (spit (java.io.File. verification-manifest-dir "application-execution.edn")
                (pr-str execution-evidence))
          (is (true? (verify-application-root verification-root verification-run-manifest)))
          (is (true? (verify-application-execution verification-root verification-run-manifest)))
          (spit (java.io.File. verification-manifest-dir "application-execution.edn")
                (pr-str (assoc execution-evidence :execution/output
                               (assoc (:allocation execution) :liability 999))))
          (is (false? (verify-application-execution verification-root verification-run-manifest)))
          (spit (java.io.File. verification-manifest-dir "application-binding.edn")
                (pr-str {:application (assoc (:application execution)
                                             :application/root
                                             (root :use-case-definition-v1 {:tampered true}))
                         :invocation-bindings [(:binding execution)]}))
          (is (false? (verify-application-root verification-root verification-run-manifest)))
          (finally
            (doseq [file (reverse (file-seq verification-root))]
              (.delete file)))))
      (let [invalid-binding-file (java.io.File/createTempFile "prf-application-binding-invalid" ".edn")
            run-root (java.nio.file.Files/createTempDirectory
                      "prf-application-binding-run"
                      (make-array java.nio.file.attribute.FileAttribute 0))]
        (try
          (spit invalid-binding-file
                (pr-str {:application (assoc (:application execution)
                                             :application/root
                                             (root :use-case-definition-v1 {:tampered true}))
                         :invocation-bindings [(:binding execution)]}))
          (let [result
                (run-benchmark/run
                 {:cmd/args ["benchmark/prf-yield-partial-fill-v1"]
                  :run-root (.toString run-root)
                  :prf-manifest (.getPath manifest-file)
                  :manifest-use-case-registry use-case-registry
                  :manifest-capability-descriptors (.getPath capability-file)
                  :manifest-composition-artifacts (.getPath composition-file)
                  :manifest-benchmark-manifests (.getPath benchmark-file)
                  :manifest-economic-policies (.getPath economic-file)
                  :manifest-environments (.getPath environment-file)
                  :manifest-application-binding (.getPath invalid-binding-file)})]
            (is (= 2 (:exit-code result)) (pr-str result))
            (is (empty? (seq (.listFiles (.toFile run-root))))))
          (let [legacy-binding
                (use-case-application/capability-invocation-binding
                 {:capability capability
                  :input-root (:input-root execution)
                  :output-root (:output-root execution)
                  :evidence-roots #{(root :use-case-definition-v1 {:legacy true})}})
                legacy-application
                (use-case-application/build-application
                 {:loaded (:loaded execution)
                  :use-case-id use-case-id
                  :application-id :manifest-example/legacy-binding
                  :invocation-bindings [legacy-binding]
                  :capability-descriptors [capability]})]
            (spit invalid-binding-file
                  (pr-str {:application legacy-application
                           :invocation-bindings [legacy-binding]}))
            (let [result
                  (run-benchmark/run
                   {:cmd/args ["benchmark/prf-yield-partial-fill-v1"]
                    :run-root (.toString run-root)
                    :prf-manifest (.getPath manifest-file)
                    :manifest-use-case-registry use-case-registry
                    :manifest-capability-descriptors (.getPath capability-file)
                    :manifest-composition-artifacts (.getPath composition-file)
                    :manifest-benchmark-manifests (.getPath benchmark-file)
                    :manifest-economic-policies (.getPath economic-file)
                    :manifest-environments (.getPath environment-file)
                    :manifest-application-binding (.getPath invalid-binding-file)})]
              (is (= 2 (:exit-code result)) (pr-str result))
              (is (re-find #"require application evidence contents" (:message result)))
              (is (empty? (seq (.listFiles (.toFile run-root)))))))
          (finally
            (.delete invalid-binding-file)
            (java.nio.file.Files/deleteIfExists run-root))))
      (let [result (atom nil)
            captured (with-out-str
                       (reset! result
                               (manifest-cli/verify
                                {:cmd/args [(.getPath manifest-file)]
                                 :use-case-registry use-case-registry
                                 :capability-descriptors (.getPath capability-file)
                                 :composition-artifacts (.getPath composition-file)
                                 :benchmark-manifests (.getPath benchmark-file)
                                 :economic-policies (.getPath economic-file)
                                 :environments (.getPath environment-file)
                                 :application-binding (.getPath application-file)})))]
        (is (= 0 (:exit-code @result)) (pr-str @result))
        (is (= "manifest resolved and application binding matched; execution was not run"
               (:message @result)))
        (is (re-find #"contents-verified" captured)))
      (finally
        (doseq [file [manifest-file application-file capability-file composition-file
                      application-input-file benchmark-file benchmark-selection-file
                      economic-file environment-file]]
          (.delete file))
        (doseq [file (reverse (file-seq canonical-run-root))]
          (.delete file))))))
