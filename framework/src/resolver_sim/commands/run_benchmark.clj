(ns resolver-sim.commands.run-benchmark
  "Run a benchmark by registered ID or manifest path."
  (:require [clojure.data.json :as json]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [resolver-sim.benchmark.conservation :as conservation]
            [resolver-sim.benchmark.adapter :as adapter]
            [resolver-sim.benchmark.cli :as benchmark-cli]
            [resolver-sim.benchmark.hardening :as hardening]
            [resolver-sim.benchmark.claim-registry :as claim-registry]
            [resolver-sim.benchmark.manifest :as benchmark-manifest]

            [resolver-sim.benchmark.research-pack :as research-pack]
            [resolver-sim.benchmark.distributed.result-store :as distributed-result-store]
            [resolver-sim.benchmark.distributed.postgres-coordinator :as postgres-coordinator]

            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.manifest.adapters :as manifest-adapters]
            [resolver-sim.manifest.application-binding :as manifest-app-binding]
            [resolver-sim.manifest.resolution :as manifest-resolution]
            [resolver-sim.extensions.manifest :as extension-manifest]
            [resolver-sim.research.composition :as research-composition]
            [resolver-sim.use-cases.application :as use-case-application]
            [resolver-sim.use-cases.registry :as use-cases]
            [resolver-sim.commands.benchmark-conclusion :as conclusion]
            [resolver-sim.commands.benchmark-inventory :as inventory]
            [resolver-sim.commands.benchmark-orchestration :as orchestration]
            [resolver-sim.commands.benchmark-run :as benchmark-run]
            [resolver-sim.commands.run-lifecycle :as lifecycle]
            [resolver-sim.commands.scenario-registry :as registry]
            [resolver-sim.commands.scenario-safety :as safety]
            [resolver-sim.evidence.chain :as chain]
            [resolver-sim.evidence.config :as evidence-config]
            [resolver-sim.evidence.node :as evidence-node]
            [resolver-sim.io.input-source :as input-source]
            [resolver-sim.io.paths :as paths]
            [resolver-sim.io.resource-path :as resource-path]
            [resolver-sim.run.runner-finalization :as runner-finalization]
            [resolver-sim.run.package-index :as package-index]
            [resolver-sim.run.verdict-policy :as verdict-policy]
            [resolver-sim.forensic.source-hash :as source-hash]
            [resolver-sim.run.distribution-provenance :as distribution]
            [resolver-sim.validation.integration.artifact-registry :as artifact-registry]
            [resolver-sim.commands.witness-build :as witness-build]
            [resolver-sim.db.pool :as db-pool]
            [resolver-sim.sensitivity.sentinel :as sensitivity-sentinel]

            [resolver-sim.util.thread-quiescence :as quiesce])
  (:import [java.nio.file Files StandardCopyOption]))

(declare sha-ref)
(declare claim-registry-input)

(defn manifest-binding
  "Validate resolved PRF manifest roots and optional application identity for
   inclusion in canonical benchmark run provenance. The two-argument form
   records caller-supplied roots only; application roots require an exact
   artifact-closure resolution."
  ([manifest-root composition-root]
   (manifest-binding manifest-root composition-root :caller-supplied-roots-only))
  ([manifest-root composition-root verification-status]
   (manifest-binding manifest-root composition-root verification-status nil))
  ([manifest-root composition-root verification-status application-root]
   (manifest-binding manifest-root composition-root verification-status application-root
                     (when application-root :identity-roots-only)))
  ([manifest-root composition-root verification-status application-root application-evidence-status]
   (when (or manifest-root composition-root application-root)
     (when-not (and (hash-ref/valid-sha256-ref? manifest-root)
                    (hash-ref/valid-sha256-ref? composition-root)
                    (contains? #{:caller-supplied-roots-only
                                 :exact-artifact-closure}
                               verification-status)
                    (or (nil? application-root)
                        (and (= :exact-artifact-closure verification-status)
                             (hash-ref/valid-sha256-ref? application-root)
                             (contains? #{:identity-roots-only :contents-verified}
                                        application-evidence-status))))
       (throw (ex-info "PRF manifest binding requires valid manifest, composition, and optional application SHA-256 roots"
                       {:manifest/root manifest-root
                        :resolved-composition/root composition-root
                        :verification/status verification-status
                        :application/root application-root
                        :application/evidence-status application-evidence-status})))
     (cond-> {:manifest/root manifest-root
              :resolved-composition/root composition-root
              :verification/status verification-status}
       application-root (assoc :application/root application-root
                               :application/evidence-status application-evidence-status)))))

(defn resolve-manifest-binding
  "Resolve a sealed manifest and its explicitly supplied artifacts before a
   benchmark run. Returns only roots from the successful resolver; callers
   cannot supply a passed status or substitute a composition root."
  [{:keys [manifest-path use-case-registry capability-descriptors
           composition-artifacts benchmark-manifests acceptance-policies
           environments economic-policies research-definitions authority-policies
           requirement-mappings application-binding application-input]}]
  (when-not (and (string? manifest-path) (not-empty manifest-path))
    (throw (ex-info "A PRF manifest path is required" {})))
  (let [manifest (edn/read-string (slurp manifest-path))
        refs (:manifest/refs manifest)
        needs-concepts? (some #(= :concept (:ref/role %)) refs)
        needs-evidence-policies? (some #(= :evidence-policy (:ref/role %)) refs)
        needs-use-cases? (some #(= :use-case (:ref/role %)) refs)
        needs-composition? (some #(= :composition (:ref/role %)) refs)
        needs-requirement-mappings? (some #(= :requirement-mapping (:ref/role %)) refs)
        _ (when (and needs-use-cases? (nil? use-case-registry))
            (throw (ex-info "Use-case references require --manifest-use-case-registry" {})))
        _ (when (and needs-composition? (nil? composition-artifacts))
            (throw (ex-info "Composition references require --manifest-composition-artifacts" {})))
        _ (when (and needs-requirement-mappings? (nil? requirement-mappings))
            (throw (ex-info "Requirement-mapping references require --manifest-requirement-mappings" {})))
        compiled (if composition-artifacts
                   (manifest-adapters/composition-artifacts
                    (edn/read-string (slurp composition-artifacts)))
                   {:compositions {} :capabilities {}})
        artifacts (merge
                   (if (some #(= :concept-catalogue (:ref/role %)) refs)
                     (manifest-adapters/foundation-catalogue-artifacts) {})
                   (if needs-concepts?
                     (manifest-adapters/foundation-concept-artifacts) {})
                   (if needs-evidence-policies?
                     (manifest-adapters/evidence-policy-artifacts) {})
                   (if needs-use-cases?
                     (manifest-adapters/use-case-artifacts use-case-registry) {})
                   (if capability-descriptors
                     (manifest-adapters/capability-artifacts
                      (edn/read-string (slurp capability-descriptors))) {})
                   (if benchmark-manifests
                     (manifest-adapters/benchmark-artifacts
                      (edn/read-string (slurp benchmark-manifests))) {})
                   (if acceptance-policies
                     (manifest-adapters/research-acceptance-artifacts
                      (edn/read-string (slurp acceptance-policies))) {})
                   (if environments
                     (manifest-adapters/conformance-environment-artifacts
                      (edn/read-string (slurp environments))) {})
                   (if economic-policies
                     (manifest-adapters/risk-limit-economic-policy-artifacts
                      (edn/read-string (slurp economic-policies))) {})
                   (if research-definitions
                     (manifest-adapters/research-definition-artifacts
                      (edn/read-string (slurp research-definitions))) {})
                   (if authority-policies
                     (manifest-adapters/local-authority-policy-artifacts
                      (edn/read-string (slurp authority-policies))) {})
                   (if requirement-mappings
                     (manifest-adapters/requirement-mapping-artifacts
                      (edn/read-string (slurp requirement-mappings))) {})
                   (:capabilities compiled)
                   (:compositions compiled)
                   (:invariant-policies compiled))
        report (manifest-resolution/resolve-manifest
                manifest artifacts manifest-adapters/resolvers)]
    (when-not (:valid? report)
      (throw (ex-info "PRF manifest did not resolve for benchmark execution"
                      {:manifest/root (:manifest/root report)
                       :errors (:errors report)})))
    (let [required-benchmarks (->> (:resolved-references report)
                                   (filter #(= :benchmark (:ref/role %)))
                                   (map #(select-keys % [:ref/id :ref/root]))
                                   distinct vec)
          required-outcome-policies (->> (:resolved-references report)
                                         (filter #(= :outcome-policy (:ref/role %)))
                                         (map #(select-keys % [:ref/id :ref/root]))
                                         distinct vec)
          resolved-benchmark-artifacts (filterv
                                        #(= :benchmark (get-in % [:reference :ref/role]))
                                        (:artifacts report))
          benchmark-artifact (when (= 1 (count resolved-benchmark-artifacts))
                               (:artifact (first resolved-benchmark-artifacts)))
          benchmark-outcome-policy (:benchmark/outcome-policy benchmark-artifact)
          benchmark-outcome-policy-root
          (when (map? benchmark-outcome-policy)
            (hash-ref/sha256-ref
             (canonical/domain-hash
              :prf-manifest-benchmark-outcome-policy-v1
              {:benchmark-manifest/root (:benchmark-manifest/root benchmark-artifact)
               :benchmark/outcome-policy benchmark-outcome-policy})))
          _ (when (and (seq required-outcome-policies)
                       (not (and (= 1 (count required-outcome-policies))
                                 (= 1 (count required-benchmarks))
                                 (= (:ref/id (first required-outcome-policies))
                                    (:ref/id (first required-benchmarks)))
                                 (= benchmark-outcome-policy-root
                                    (:ref/root (first required-outcome-policies))))))
              (throw (ex-info "Canonical execution supports one outcome policy bound to its exact benchmark"
                              {:benchmarks required-benchmarks
                               :outcome-policies required-outcome-policies})))
          application-execution
          (when application-input
            (when application-binding
              (throw (ex-info "Supply either an application binding or an application input, not both" {})))
            (when-not (and use-case-registry capability-descriptors)
              (throw (ex-info "Executing an application requires its use-case registry and capability descriptors" {})))
            (let [input (edn/read-string (slurp application-input))
                  expected-keys #{:use-case/id :application/id :case}
                  use-case-id (:use-case/id input)
                  loaded (use-cases/load-use-case-registry use-case-registry)
                  definition (get (use-cases/use-case-index loaded) use-case-id)
                  step-capability (get-in definition [:use-case/step-capabilities 0 :capability])
                  descriptors (edn/read-string (slurp capability-descriptors))
                  matches (filter #(= step-capability
                                      (select-keys % [:capability/kind :capability/id :capability/version]))
                                  descriptors)
                  descriptor (first matches)
                  expected-descriptor-root
                  (hash-ref/sha256-ref
                   (extension-manifest/capability-descriptor-root
                    research-composition/allocation-capability))
                  application-refs (filter #(= :use-case (:ref/role %)) refs)]
              (when-not (and (map? input) (= expected-keys (set (keys input)))
                             (qualified-keyword? (:application/id input))
                             (= :research/accountable-withdrawal use-case-id)
                             (= 1 (count application-refs))
                             (= use-case-id (:ref/id (first application-refs)))
                             definition (= 1 (count matches))
                             (= expected-descriptor-root
                                (hash-ref/sha256-ref
                                 (extension-manifest/capability-descriptor-root descriptor)))
                             (= #{:gross :available :restricted :claims}
                                (set (keys (:case input))))
                             (vector? (get-in input [:case :claims]))
                             (every? #(= #{:owner :requested} (set (keys %)))
                                     (get-in input [:case :claims])))
                (throw (ex-info "Application input does not select the supported use-case and exact manifest capability"
                                {:input/keys (when (map? input) (set (keys input)))
                                 :use-case/id use-case-id
                                 :manifest/use-cases (mapv :ref/id application-refs)
                                 :matching-capability-count (count matches)})))
              (let [execution (research-composition/build-use-case-application
                               {:registry-path use-case-registry
                                :use-case-id use-case-id
                                :application-id (:application/id input)
                                :case (:case input)
                                :capability-descriptor descriptor})
                    evidence (research-composition/application-execution-evidence
                              execution (:case input))]
                {:bundle {:application (:application execution)
                          :invocation-bindings [(:binding execution)]}
                 :evidence evidence})))
          application-bundle (or (:bundle application-execution)
                                 (when application-binding
                                   (edn/read-string (slurp application-binding))))
          application-result
          (when application-bundle
            (when-not use-case-registry
              (throw (ex-info "Application-binding verification requires --manifest-use-case-registry" {})))
            (manifest-app-binding/verify-binding
             manifest report (use-cases/load-use-case-registry use-case-registry)
             application-bundle))]
      (when (and application-result
                 (not= :passed (:application-binding/status application-result)))
        (throw (ex-info "Application binding does not match the resolved PRF manifest closure"
                        {:application-binding application-result})))
      (when (and application-result
                 (not= :contents-verified (:evidence/status application-result)))
        (throw (ex-info "Canonical Manifest-bound benchmark runs require application evidence contents"
                        {:application-binding application-result
                         :required-evidence-status :contents-verified})))
      {:manifest/root (:manifest/root report)
       :resolved-composition/root (:resolved-composition/root report)
       :application/root (:application/root application-result)
       :application/evidence-status (:evidence/status application-result)
       :application-binding application-bundle
       :application-execution (:evidence application-execution)
       :required-benchmarks (vec (sort-by (juxt (comp str :ref/id) :ref/root)
                                          required-benchmarks))
       :required-outcome-policies required-outcome-policies
       :benchmark-manifest benchmark-artifact
       :outcome-policy/root benchmark-outcome-policy-root
       :verification/status :exact-artifact-closure})))

(defn- execution-benchmark-matches-closure? [selection required-benchmarks]
  (try
    (let [path (benchmark-cli/resolve-benchmark-manifest selection)
          source (resource-path/edn-read path)
          executed (benchmark-manifest/build-manifest source)
          identity {:ref/id (:benchmark/id executed)
                    :ref/root (:benchmark-manifest/root executed)}]
      (boolean (some #(= identity %) required-benchmarks)))
    (catch Exception _ false)))

(def ^:dynamic ^:private *claim-registry-path*
  "Bound during a benchmark run to the explicitly selected claim registry path
   (CLI/env). Nil means no application-owned registry path was supplied."
  nil)

(defmacro with-claim-registry
  "Run body with the claim registry selection bound, so every phase (including
   evidence provenance writers) can see which registry governed the run."
  [claim-registry-path & body]
  `(binding [*claim-registry-path* ~claim-registry-path]
     ~@body))

(defn- validate-registry! [context]
  (let [registry-file (io/file (str (:manifest/dir context)) "artifacts.json")
        report-file (io/file (str (:manifest/dir context)) "artifacts-validation.json")
        result (artifact-registry/validate-artifact-registry-from-file (.getPath registry-file))]
    (lifecycle/atomic-json! report-file result)
    (when (= :failed (:status result))
      (throw (ex-info "Benchmark artifact registry validation failed" {:registry (.getPath registry-file)})))
    result))

(def ^:private content-registry-exclusions
  #{"benchmark/evidence/content-registry.json"
    "benchmark/finalization.json"
    "benchmark/assertions/canonical-integrity.json"
    "benchmark/assertions/forensic-claims-status.json"
    "manifest/verdict-policy.json"
    paths/artifacts-registry
    paths/artifacts-validation
    paths/run-package-index
    paths/completion paths/run-state paths/run-lock})

(defn- content-role [path]
  (cond
    (= path "benchmark/definition.edn") "benchmark-definition"
    (= path "benchmark/execution-plan.edn") "execution-plan"
    (= path "benchmark/research-pack.edn") "research-pack"
    (= path "manifest/run.json") "run-manifest"
    (= path "manifest/application-binding.edn") "prf-application-binding"
    (= path "manifest/application-execution.edn") "prf-application-execution"
    (= path "manifest/resolved-benchmark.edn") "prf-resolved-benchmark"
    (= path "benchmark/evidence/evidence.edn") "benchmark-evidence"
    (= path "benchmark/assertions/conservation.json") "conservation-artifact"
    (= path "benchmark/conclusion.json") "conclusion-input"
    (str/starts-with? path "benchmark/executions/") "scenario-evidence"
    :else "other-evidence"))

(defn- write-content-registry! [context]
  (let [root (io/file (str (:run/root context)))
        root-path (.toPath root)
        entries (->> (file-seq root)
                     (filter #(.isFile %))
                     (map (fn [file]
                            (let [path (str (.relativize root-path (.toPath file)))
                                  content (evidence-node/canonical-artifact-content path file)]
                              {"path" path "sha256" (:sha256 content)
                               "bytes" (:bytes content) "role" (content-role path)})))
                     (remove #(content-registry-exclusions (get % "path")))
                     (sort-by #(get % "path"))
                     vec)
        projection {"domain" "prf/benchmark-content-registry/v1"
                    "benchmark_id" (str (:benchmark/id context))
                    "artifacts" entries
                    "excluded_paths" (vec (sort content-registry-exclusions))}
        value {"schema_version" "benchmark-content-registry.v1"
               "domain" "prf/benchmark-content-registry/v1"
               "benchmark_id" (str (:benchmark/id context))
               "content_scope" "benchmark-evidence-inner-package"
               "hash_algorithm" "sha256"
               "excluded_paths" (vec (sort content-registry-exclusions))
               "artifacts" entries
               "content_root" (hash-ref/sha256-ref (canonical/domain-hash :benchmark-content-registry-v1 projection))}
        target (io/file root "benchmark/evidence/content-registry.json")]
    (lifecycle/atomic-json! target value)
    value))

(defn- write-finalization! [context _conclusion]
  (let [root (:run/root context)
        content-registry (io/file (str root) "benchmark/evidence/content-registry.json")
        assurance (io/file (str root) "benchmark/assertions/benchmark-assurance.json")
        conclusion-file (io/file (str root) "benchmark/conclusion.json")
        evidence-file (io/file (str root) "benchmark/evidence/evidence.edn")
        assurance-value (json/read-str (slurp assurance))
        evidence (edn/read-string (slurp evidence-file))
        ;; Phase 2C: Extract the semantic-composition/root from evidence results.
        ;; All scenario results must carry the same composition root for a
        ;; coherent benchmark; if any result lacks a composition root (legacy
        ;; scenarios without composition), nil is committed — distinguishing
        ;; "no composition" from "composition A".
        results (get evidence :results [])
        composition-roots (into #{} (keep :semantic-composition-root) results)
        composition-root (if (= 1 (count composition-roots))
                           (first composition-roots)
                           nil)
        _ (when (and (seq composition-roots)
                     (> (count composition-roots) 1))
            (throw (ex-info "Benchmark evidence contains mixed semantic-composition roots"
                            {:composition-roots (seq composition-roots)})))
        projection {"domain" "prf/benchmark-finalization/v1"
                    "benchmark_id" (str (:benchmark/id context))
                    "assurance_artifact_sha256" (:sha256 (evidence-node/canonical-artifact-content "benchmark/assertions/benchmark-assurance.json" assurance))
                    "conclusion_sha256" (:sha256 (evidence-node/canonical-artifact-content "benchmark/conclusion.json" conclusion-file))
                    "evidence_content_registry_sha256" (:sha256 (evidence-node/canonical-artifact-content "benchmark/evidence/content-registry.json" content-registry))
                    "input_set_root" (get assurance-value "input_set_root")
                    "semantic_composition_root" (or composition-root "")}
        value {"schema_version" "benchmark-finalization.v1"
               "domain" "prf/benchmark-finalization/v1"
               "benchmark_id" (str (:benchmark/id context))
               "run_id" (:run/id context)
               "assurance_artifact" {"ref" "benchmark/assertions/benchmark-assurance.json" "sha256" (sha-ref assurance)}
               "conclusion_sha256" (sha-ref conclusion-file)
               "evidence_content_registry_sha256" (sha-ref content-registry)
               "input_set_root" (get assurance-value "input_set_root")
               "semantic_composition_root" (or composition-root "")
               "final_ref" (hash-ref/sha256-ref (canonical/domain-hash :benchmark-finalization-v1 projection))}
        target (io/file (str root) "benchmark/finalization.json")]
    (lifecycle/atomic-json! target value)
    value))

(defn- write-canonical-assurance! [context]
  (let [root (io/file (str (:run/root context)))
        finalization (io/file root "benchmark/finalization.json")
        assurance (io/file root "benchmark/assertions/benchmark-assurance.json")
        conservation (io/file root "benchmark/assertions/conservation.json")
        content (io/file root "benchmark/evidence/content-registry.json")
        witness-path (io/file root "manifest/execution-witness.json")
        run-root-str (str root)
        ts-root (witness-build/configured-root run-root-str)
        witness-exists? (.isFile witness-path)
        ws-required (witness-build/witness-requirement (some? ts-root) witness-exists?)

        evidence-file (io/file root "benchmark/evidence/evidence.edn")
        evidence (when (.isFile evidence-file)
                   (edn/read-string (slurp evidence-file)))
        creation-provenance (or (:creation/provenance evidence) :in-band)
        creation-provenance-hash (when evidence
                                   (hash-ref/sha256-ref
                                    (canonical/hash-with-intent
                                     {:hash/intent :creation-provenance}
                                     {:creation/provenance creation-provenance})))
        source-creation (or (:source/creation evidence) {:provenance :in-band})
        source-creation-hash (when evidence
                               (hash-ref/sha256-ref
                                (canonical/hash-with-intent
                                 {:hash/intent :source-creation}
                                 {:source/creation source-creation})))

        ;; Run witness verification when configured and present
        witness-result (case ws-required
                         :required-present
                         (try
                           (witness-build/canonical-witness-verification run-root-str (:evidence-adapters context))
                           (catch Exception e
                             {:valid? false
                              :checks [{:check/code :execution-witness/error
                                        :check/status :fail
                                        :check/detail (.getMessage e)}]
                              :pass-count 0 :fail-count 1}))

                         :required-missing
                         {:valid? false
                          :checks [{:check/code :execution-witness/configured-missing
                                    :check/status :fail
                                    :check/detail "Trust-sequence configured but execution witness not found"}]
                          :pass-count 0 :fail-count 1}

                         nil)

        ;; Structured scope from witness verification
        witness-scope (when witness-result
                        (let [cs (:checks witness-result)
                              witness-def-root (try
                                                 (-> (json/read-str (slurp witness-path) :key-fn keyword)
                                                     :procedure-execution-witness/definition-root)
                                                 (catch Exception _ nil))]
                          {:execution-witness
                           {:status (if (:valid? witness-result) :verified :invalid)
                            :check-count (:pass-count witness-result 0)
                            :fail-count (:fail-count witness-result 0)
                            :not-run-count (:not-run-count witness-result 0)
                            :definition
                            {:status (if (some #(= :pass (:check/status %))
                                               (filter #(= :procedure-witness/definition-root-matches (:check/code %)) cs))
                                       :pass :fail)
                             :definition-root witness-def-root}
                            :evidence-chain
                            {:status (if (and (some #(= :evidence-chain/registry-hash-valid (:check/code %))
                                                    (filter #(= :pass (:check/status %)) cs))
                                              (some #(= :evidence-chain/chain-valid (:check/code %))
                                                    (filter #(= :pass (:check/status %)) cs)))
                                       :pass :fail)
                             :registry-verified (some #(= :evidence-chain/registry-hash-valid (:check/code %))
                                                      (filter #(= :pass (:check/status %)) cs))
                             :chain-verified (some #(= :evidence-chain/chain-valid (:check/code %))
                                                   (filter #(= :pass (:check/status %)) cs))
                             :selected-step-count (count (filter #(= :procedure-witness/evidence-resolved (:check/code %)) cs))}
                            :correlation
                            {:status (cond
                                       (and (some #(= :procedure-witness/correlation-internally-consistent (:check/code %))
                                                  (filter #(= :pass (:check/status %)) cs))
                                            (some #(= :procedure-witness/correlation-matches-planned-instance (:check/code %))
                                                  (filter #(= :pass (:check/status %)) cs))) :pass
                                       (some #(= :not-run (:check/status %))
                                             (filter #(= :procedure-witness/correlation-matches-planned-instance (:check/code %)) cs)) :not-verified
                                       :else :fail)
                             :internally-consistent (some #(= :procedure-witness/correlation-internally-consistent (:check/code %))
                                                          (filter #(= :pass (:check/status %)) cs))
                             :matches-expected (some #(= :procedure-witness/correlation-matches-planned-instance (:check/code %))
                                                     (filter #(= :pass (:check/status %)) cs))}
                            :result-binding
                            {:status (if (and (some #(= :procedure-witness/initial-input-matches (:check/code %))
                                                    (filter #(= :pass (:check/status %)) cs))
                                              (some #(= :procedure-witness/final-output-matches-result (:check/code %))
                                                    (filter #(= :pass (:check/status %)) cs)))
                                       :pass :fail)}
                            :runtime-policy-binding
                            {:status :not-verified
                             :reason :operative-policy-not-content-addressed}}}))

        assurance-status (case ws-required
                           :not-required "passed"
                           (:required-present :unexpected-present)
                           (if (:valid? witness-result) "passed" "failed")
                           :required-missing "failed")

        scope-base {"content_integrity" true "evidence_reconciliation" true
                    "operator_identity" false "runtime_isolation" false}
        scope (if witness-scope (assoc scope-base "execution_witness" witness-scope) scope-base)

        limitations ["Unsigned assurance does not establish operator identity or signature trust."
                     "Runtime isolation is outside this assurance scope."
                     (when ts-root "Runtime policy binding is code-backed, not content-addressed.")]
        limitations (remove nil? limitations)

        value (merge {"schema_version" "canonical-integrity.v1"
                      "assurance_kind" "unsigned-canonical-integrity"
                      "run_id" (:run/id context)
                      "benchmark_id" (str (:benchmark/id context))
                      "status" assurance-status
                      "scope" scope
                      "benchmark_finalization" {"ref" "benchmark/finalization.json" "sha256" (sha-ref finalization)}
                      "benchmark_assurance" {"ref" "benchmark/assertions/benchmark-assurance.json" "sha256" (sha-ref assurance)}
                      "conservation" {"ref" "benchmark/assertions/conservation.json" "sha256" (sha-ref conservation)}
                      "evidence_content_registry" {"ref" "benchmark/evidence/content-registry.json"
                                                   "sha256" (sha-ref content)}
                      "limitations" limitations
                      "creation_provenance" (name creation-provenance)
                      "creation_provenance_hash" (str creation-provenance-hash)
                      "source_creation" (get source-creation :provenance :in-band)
                      "source_creation_hash" (str source-creation-hash)})
        deferred {"schema_version" "forensic-claims-status.v1" "run_id" (:run/id context)
                  "status" "deferred" "reason_code" "unsigned-forensic-signing-not-configured"
                  "canonical_integrity_ref" "benchmark/assertions/canonical-integrity.json"}
        target (io/file root "benchmark/assertions/canonical-integrity.json")]
    (lifecycle/atomic-json! target value)
    (lifecycle/atomic-json! (io/file root "benchmark/assertions/forensic-claims-status.json") deferred)
    value))

(defn- closure-commitment
  "Stable commitment to the checked one-round closure assertion persisted in
   benchmark evidence. This binds the terminal seal to canonical work closure,
   not merely to the fact that finalization files happened to be written."
  [closure]
  (hash-ref/sha256-ref
   (canonical/hash-with-intent {:hash/intent :evidence-content} closure)))

(defn complete-canonical-benchmark-run-root!
  "Write the irreversible terminal seal for a fully finalized canonical benchmark
   root. All referenced package and registry artifacts must already exist; this
   function deliberately cannot turn a partial root into a completed package."
  [context conclusion]
  (let [root (:run/root context)
        finalization-file (io/file (str root) "benchmark/finalization.json")
        package-index-file (io/file (str root) paths/run-package-index)
        registry (io/file (str root) paths/artifacts-registry)
        validation (io/file (str root) paths/artifacts-validation)
        evidence-file (io/file (str root) "benchmark/evidence/evidence.edn")
        content-registry-file (io/file (str root) "benchmark/evidence/content-registry.json")
        required-files [finalization-file package-index-file registry validation evidence-file content-registry-file]]
    (when-let [missing (first (remove #(.isFile %) required-files))]
      (throw (ex-info "Canonical benchmark root is not ready for completion"
                      {:run-root (str root)
                       :missing-terminal-artifact (.getPath missing)})))
    (let [finalization (json/read-str (slurp finalization-file))
          evidence (edn/read-string (slurp evidence-file))
          content-registry (json/read-str (slurp content-registry-file))
          closure (:benchmark/execution-closure evidence)]
      (lifecycle/complete!
       root
       {:schema_version "benchmark-completion.v1"
        :benchmark_id (str (:benchmark/id context))
        :run_id (:run/id context)
        :run_type "benchmark"
        :lifecycle_status "completed"
        :semantic_status (get conclusion "outcome")
        ;; Direct terminal bindings supplement the package-index and artifact
        ;; registry closure. A copied completion marker or post-seal mutation
        ;; must fail before the package can be treated as canonical.
        :bundle_root_hash (:evidence/hash evidence)
        :artifact_set_root (get content-registry "content_root")
        :closure_commitment (closure-commitment closure)
        :finalization_ref "benchmark/finalization.json"
        :finalization_sha256 (sha-ref finalization-file)
        :final_ref (get finalization "final_ref")
        :input_set_root (get finalization "input_set_root")
        :semantic_composition_root (get finalization "semantic_composition_root")
        :artifact_registry_ref paths/artifacts-registry
        :artifact_registry_sha256 (hash-ref/sha256-ref (lifecycle/sha256-file registry))
        :registry_validation_ref paths/artifacts-validation
        :registry_validation_sha256 (hash-ref/sha256-ref (lifecycle/sha256-file validation))
        ;; Completion binds the immutable package index that closes every
        ;; indexed artifact, including an optional frozen research pack.
        :run_package_index_ref paths/run-package-index
        :run_package_index_sha256 (sha-ref package-index-file)
        :run_package_index_bytes (.length package-index-file)}))))

(defn- write-verdict-policy! [context _evidence conclusion]
  (let [root (io/file (str (:run/root context)))
        assurance (json/read-str (slurp (io/file root "benchmark/assertions/benchmark-assurance.json")))
        artifact (verdict-policy/build
                  {:run-id (:run/id context)
                   :run-type "benchmark"
                   :policy-id "canonical-benchmark-verdict.v1"
                   :version-id "verdict-policy.v1"
                   :semantic-outcome (get conclusion "outcome")
                   :inputs (get assurance "input_set")
                   :registries {"evidence_policy_hash" "benchmark-evidence-policy.v1"
                                "claim_definition_registry_hash" "benchmark-claim-registry.v1"
                                "claim_registry_selection" (claim-registry-input context)
                                "evaluator_registry" "resolver-sim.benchmark.claims/evaluator-registry.v1"}
                   :semantic-environment {"protocol_id" "benchmark"
                                          "runner_id" "runner/local-clojure"
                                          "benchmark_id" (str (:benchmark/id context))
                                          "execution_plan_sha256" (verdict-policy/sha-ref (io/file root "benchmark/execution-plan.edn"))}
                   :evaluator-implementation (let [source (source-hash/source-hash)]
                                               {"source_tree_hash" (str (or (:source/hash source) "unavailable"))
                                                "source_tree_hash_algorithm" (str (or (:source/hash-algorithm source) source-hash/source-tree-hash-algorithm))
                                                "source_roots" (vec (or (:source/included-roots source) []))
                                                "evaluator_id" "resolver-sim.benchmark.claims/evaluator-registry.v1"})
                   :distribution-provenance (distribution/distribution-identity)})]
    (verdict-policy/write! (io/file root "manifest/verdict-policy.json") artifact)))

(defn- write-package-index! [context execution]
  (let [root (io/file (str (:run/root context)))
        ref (fn [path]
              (let [file (io/file root path)]
                {:ref path :sha256 (when (.isFile file) (sha-ref file))}))
        run-root-str (str root)
        ts-root (witness-build/configured-root run-root-str)
        witness-exists? (.isFile (io/file root "manifest/execution-witness.json"))
        ws-required (witness-build/witness-requirement (some? ts-root) witness-exists?)
        witness-artifacts (case ws-required
                            :required-present
                            {:execution-witness (ref "manifest/execution-witness.json")}
                            :required-missing
                            (throw (ex-info "Package index: trust-sequence configured but execution witness missing"
                                            {:trust-sequence-definition-root ts-root}))
                            :unexpected-present
                            (throw (ex-info "Package index: execution witness present but no trust-sequence configured"
                                            {}))
                            :not-required
                            {})]
    (package-index/write!
     (io/file root paths/run-package-index)
     {:run-id (:run/id context)
      :run-type :benchmark
      ;; :bundle-root-hash is the SEMANTIC, reproducible bundle root
      ;; (:evidence/hash). The transport checksum of the persisted evidence
      ;; file lives in the :benchmark-evidence artifact's :sha256 (and in
      ;; runner-finalization :evidence-file-sha256); it is NOT the benchmark
      ;; outcome identity and is not expected to match across original and
      ;; reproduced runs.
      :bundle-root-hash (get-in execution [:evidence :evidence/hash])
      :artifacts (merge {:runner-finalization (ref "benchmark/execution/runner-finalization.json")
                         :benchmark-definition (ref "benchmark/definition.edn")
                         :execution-plan (ref "benchmark/execution-plan.edn")
                         :benchmark-index (ref "benchmark/index.edn")
                         :benchmark-evidence (ref "benchmark/evidence/evidence.edn")
                         :content-registry (ref "benchmark/evidence/content-registry.json")
                         :benchmark-conclusion (ref "benchmark/conclusion.json")
                         :benchmark-conservation (ref "benchmark/assertions/conservation.json")
                         :benchmark-finalization (ref "benchmark/finalization.json")
                         :benchmark-assurance (ref "benchmark/assertions/benchmark-assurance.json")
                         :canonical-integrity (ref "benchmark/assertions/canonical-integrity.json")
                         :verdict-policy (ref "manifest/verdict-policy.json")
                         :forensic-status (ref "benchmark/assertions/forensic-claims-status.json")}
                        witness-artifacts
                        (when (:research-pack/file context)
                          {:research-pack (ref "benchmark/research-pack.edn")}))})))

(defn- invoke! [benchmark-id {:keys [output key scenario-output-dir benchmark-index-path execution-plan-path
                                     parallelism chunk-size claimant-parallelism claimant-parallel-threshold
                                     budget quiescence-timeout-seconds creation/provenance
                                     benchmark/coordinator benchmark/run-id benchmark/sensitivity-root
                                     benchmark/run-id-recorder suite/registry
                                     benchmark/claim-evaluators]}]
  (let [benchmark-runner (requiring-resolve 'resolver-sim.benchmark.cli/run-and-report)
        write-evidence (requiring-resolve 'resolver-sim.benchmark.runner/write-evidence)
        benchmark-artifact-dir (some-> output io/file .getParent)
        result (binding [chain/*allow-dirty* true
                         evidence-config/*artifact-dir* benchmark-artifact-dir]
                 (benchmark-runner benchmark-id {:output output
                                                 :key key
                                                 :scenario-output-dir scenario-output-dir
                                                 :benchmark-index-path benchmark-index-path
                                                 :execution-plan-path execution-plan-path
                                                 :parallelism parallelism
                                                 :chunk-size chunk-size
                                                 :execution/claimant-parallelism claimant-parallelism
                                                 :execution/claimant-parallel-threshold claimant-parallel-threshold
                                                 :execution/budget budget
                                                 :execution/quiescence-timeout-seconds quiescence-timeout-seconds
                                                 :benchmark/coordinator coordinator
                                                 :benchmark/run-id run-id
                                                 :benchmark/sensitivity-root sensitivity-root
                                                 :benchmark/run-id-recorder run-id-recorder
                                                 :suite/registry registry
                                                 :benchmark/claim-evaluators claim-evaluators
                                                 :creation/provenance provenance}))]
    (when-let [evidence (:evidence result)]
      (write-evidence evidence output))
    result))

(defn- finalize-runner! [context execution]
  (let [evidence-file (:benchmark/evidence-file context)
        ;; Two-commitment model: :bundle/root-hash is the SEMANTIC, reproducible
        ;; bundle root (:evidence/hash), while :evidence-file-sha256 is the
        ;; exact-instance TRANSPORT checksum of the persisted evidence.edn file.
        ;; The transport checksum is NOT the benchmark outcome identity and is
        ;; not expected to match across an original and reproduced run.
        semantic-root (get-in execution [:evidence :evidence/hash])
        artifact (runner-finalization/build
                  {:run-id (:run/id context)
                   :runner-selection {:mode :pinned :runner-id :runner/local-clojure}
                   :execution-result {:execution/termination :completed
                                      :semantic/outcome (if (zero? (:exit-code execution)) :pass :fail)
                                      :bundle/root-hash semantic-root
                                      :evidence-file-sha256 (lifecycle/sha256-file evidence-file)}})]
    (runner-finalization/write!
     (io/file (str (:run/root context)) "benchmark/execution/runner-finalization.json")
     artifact)))

(defn- write-run-manifest! [context evidence]
  (let [target (io/file (str (:manifest/dir context)) "run.json")
        temp (io/file (str (.getPath target) ".tmp"))
        value (cond-> {"schema_version" "benchmark-run-manifest.v1"
                       "run" {"id" (:run/id context) "type" "benchmark"
                              "sensitivity_profile" (name (:sensitivity/profile context))}
                       "benchmark" {"id" (str (get-in evidence [:benchmark :benchmark/id]))
                                    "manifest_source" (get-in evidence [:run/manifest :benchmark/manifest-source])}
                       "layout" (cond-> {"definition" "benchmark/definition.edn"
                                         "execution_plan" "benchmark/execution-plan.edn"
                                         "index" "benchmark/index.edn"
                                         "evidence" "benchmark/evidence/evidence.edn"
                                         "summary" "benchmark/summary.json"
                                         "conclusion" "benchmark/conclusion.json"}
                                  (get-in context [:prf/manifest-binding :application/root])
                                  (assoc "application_binding" "manifest/application-binding.edn")
                                  (get-in context [:prf/manifest-binding :application-execution])
                                  (assoc "application_execution" "manifest/application-execution.edn")
                                  (get-in context [:prf/manifest-binding :benchmark-manifest])
                                  (assoc "resolved_benchmark" "manifest/resolved-benchmark.edn"))}
                (:prf/manifest-binding context)
                (assoc "prf_manifest_binding"
                       (cond-> {"manifest_root" (get-in context [:prf/manifest-binding :manifest/root])
                                "resolved_composition_root"
                                (get-in context [:prf/manifest-binding :resolved-composition/root])
                                "verification_status"
                                (name (get-in context [:prf/manifest-binding :verification/status]))}
                         (get-in context [:prf/manifest-binding :application/root])
                         (assoc "application_root"
                                (get-in context [:prf/manifest-binding :application/root])
                                "application_binding_status" "passed"
                                "application_evidence_status"
                                (name (get-in context [:prf/manifest-binding :application/evidence-status])))
                         (get-in context [:prf/manifest-binding :application-execution])
                         (assoc "application_execution_root"
                                (:execution/root
                                 (get-in context [:prf/manifest-binding :application-execution]))
                                "application_execution_status" "completed")
                         (get-in context [:prf/manifest-binding :outcome-policy/root])
                         (assoc "outcome_policy_root"
                                (get-in context [:prf/manifest-binding
                                                 :outcome-policy/root])))))]
    (.mkdirs (.getParentFile target))
    (spit temp (json/write-str value :indent true))
    (Files/move (.toPath temp) (.toPath target)
                (into-array StandardCopyOption [StandardCopyOption/REPLACE_EXISTING StandardCopyOption/ATOMIC_MOVE]))
    value))

(defn- scan-sensitivity! [context]
  (let [result (if (= :public (:sensitivity/profile context))
                 (safety/scan-public-bundle! (:run/root context))
                 (safety/scan-internal-bundle! (:run/root context)))]
    (safety/write-sensitivity-report! (:manifest/dir context) result)))

(declare snapshot-definition-source!)

(defn- snapshot-definition! [context evidence]
  (let [ref (get-in evidence [:run/manifest :benchmark/manifest-source])]
    (when-not ref (throw (ex-info "Benchmark evidence omitted manifest source" {})))
    (snapshot-definition-source! context ref)))

(defn- snapshot-definition-source! [context ref]
  (let [target (:benchmark/definition-file context)
        source (input-source/source ref)
        expected (input-source/freeze-source source)]
    (if (.isFile (io/file (str target)))
      (let [actual (Files/readAllBytes (.toPath (io/file (str target))))]
        (when-not (java.util.Arrays/equals ^bytes expected ^bytes actual)
          (throw (ex-info "Benchmark definition differs from the source frozen in this run root"
                          {:reason :benchmark-definition-snapshot-mismatch
                           :run/root (str (:run/root context)) :input/ref ref})))
        {:input/origin ref :input/snapshot (str target)
         :input/sha256 (input-source/sha256 source)
         :input/bytes (alength ^bytes expected)})
      (lifecycle/snapshot-input! (:run/root context) source target))))

(defn- snapshot-claim-registry!
  "Materialize the claim registry selected for this run into the bundle at the
   exact relative path committed in the input set. Without this the input-set
   and verdict-policy verifiers (which require every committed input to exist
   under the run root) can never validate the registry entry."
  [context]
  (let [cli-path (or (:claim-registry/path context) *claim-registry-path*)
        path (claim-registry/claim-registry-path cli-path)
        source (input-source/source path)
        target (io/file (str (:run/root context)) path)
        expected (input-source/freeze-source source)]
    (if (.isFile target)
      (let [actual (Files/readAllBytes (.toPath target))]
        (when-not (java.util.Arrays/equals ^bytes expected ^bytes actual)
          (throw (ex-info "Claim registry differs from the source frozen in this run root"
                          {:reason :claim-registry-snapshot-mismatch :input/ref path})))
        {:input/origin path :input/snapshot (.getPath target)
         :input/sha256 (input-source/sha256 source)
         :input/bytes (alength ^bytes expected)})
      (lifecycle/snapshot-input! (:run/root context) source target))))

(defn- write-conservation! [context evidence]
  (let [root (.toPath (io/file (str (:run/root context))))
        results (:results evidence)
        entry (fn [result]
                (let [execution-id (:execution/id result)
                      invariant (some #(when (= :conservation-of-funds (:id %)) %) (:invariant-results result))
                      summary-path (get-in result [:scenario/artifacts :scenario/summary])
                      relative (when summary-path
                                 (str (.relativize root (.toPath (io/file summary-path)))))]
                  {:execution_id execution-id
                   :result_ref relative
                   :result_sha256 (when summary-path (hash-ref/sha256-ref (lifecycle/sha256-file summary-path)))
                   :invariant_id "conservation-of-funds"
                   :status (cond
                             (nil? invariant) :incomplete
                             (= :pass (:result invariant)) :pass
                             :else :fail)}))
        artifact (conservation/project {:benchmark-id (str (get-in evidence [:benchmark :benchmark/id]))
                                        :run-id (:run/id context)
                                        :expected-execution-ids (mapv :execution/id results)
                                        :executions (mapv entry results)})
        target (io/file (str (:run/root context)) "benchmark/assertions/conservation.json")]
    (lifecycle/atomic-json! target artifact)
    artifact))

(defn- sha-ref [file]
  (hash-ref/sha256-ref (lifecycle/sha256-file file)))

(defn- input-set-root [inputs]
  (hash-ref/sha256-ref
   (canonical/domain-hash :benchmark-input-set-v1
                          (vec (sort-by #(get % "path")
                                        (map #(select-keys % ["logical_id" "source_kind" "path" "sha256"])
                                             inputs))))))

(defn- research-pack-input [context]
  (when-let [file (:research-pack/file context)]
    {"logical_id" "research-benchmark-pack"
     "source_kind" "research-benchmark-pack"
     "path" "benchmark/research-pack.edn"
     "sha256" (sha-ref file)}))

(defn- input-set [context evidence]
  (let [root (.toPath (io/file (str (:run/root context))))
        relative-path (fn [file]
                        (str (.relativize root (.toPath (io/file file)))))
        input-entry (fn [result]
                      (let [file (get-in result [:scenario/artifacts :scenario/input-path])]
                        (when-not file
                          (throw (ex-info "Benchmark execution omitted its input snapshot"
                                          {:execution/id (:execution/id result)})))
                        {"logical_id" (str "execution/" (:execution/id result) "/scenario-input")
                         "source_kind" "execution-input-snapshot"
                         "path" (relative-path file)
                         "sha256" (sha-ref file)}))]
    (vec (concat [{"logical_id" "benchmark-definition"
                   "source_kind" "benchmark-definition-snapshot"
                   "path" "benchmark/definition.edn"
                   "sha256" (sha-ref (:benchmark/definition-file context))}
                  {"logical_id" "benchmark-execution-plan"
                   "source_kind" "execution-plan"
                   "path" "benchmark/execution-plan.edn"
                   "sha256" (sha-ref (:benchmark/plan-file context))}
                  (claim-registry-input context)]
                 (cond-> []
                   (:research-pack/file context) (conj (research-pack-input context)))
                 (map input-entry (:results evidence))))))

(defn claim-registry-input
  "Commit the actually-selected claim registry as an input-set entry.

   Precedence: explicit CLI path → PRF_BENCHMARKS_CLAIM_REGISTRY → repository
   default. The committed entry carries the selected file's sha256 plus
    :source (:cli | :environment) so two audits cannot run against
   different registries while evidence obscures how the registry was chosen."
  [context]
  (let [cli-path (or (:claim-registry/path context) *claim-registry-path*)
        path (claim-registry/claim-registry-path cli-path)
        source (claim-registry/claim-registry-source cli-path)
        hash (claim-registry/registry-file-sha256 path)]
    {"logical_id" "claim-registry"
     "source_kind" "claim-registry"
     "path" path
     "sha256" hash
     "claim-registry/source" (name source)}))

(defn- write-assurance! [context evidence conclusion]
  (let [root (:run/root context)
        refs [{"role" "benchmark-definition" "path" "benchmark/definition.edn" "file" (:benchmark/definition-file context)}
              {"role" "execution-plan" "path" "benchmark/execution-plan.edn" "file" (:benchmark/plan-file context)}
              {"role" "benchmark-conclusion" "path" "benchmark/conclusion.json" "file" (:benchmark/conclusion-file context)}
              {"role" "benchmark-conservation" "path" "benchmark/assertions/conservation.json"
               "file" (io/file (str root) "benchmark/assertions/conservation.json")}]
        assertions (mapv (fn [{:strs [role path file]}]
                           {"role" role "path" path "sha256" (sha-ref file) "status" "present-and-valid"}) refs)
        conservation (last assertions)
        inputs (input-set context evidence)
        value {"schema_version" "benchmark-assurance.v1"
               "benchmark_id" (str (:benchmark/id context))
               "run_id" (:run/id context)
               "lifecycle_status" "completed"
               "benchmark_definition" (first assertions)
               "execution_plan" (second assertions)
               "conclusion" (assoc (nth assertions 2) "outcome" (get conclusion "outcome"))
               "conservation" {"status" (get (clojure.data.json/read-str (slurp (io/file (str root) "benchmark/assertions/conservation.json"))) "status")
                               "artifact_ref" "benchmark/assertions/conservation.json"
                               "artifact_sha256" (get conservation "sha256")
                               "required_by_claims" (->> (get-in evidence [:benchmark :benchmark/claims])
                                                         (map #(if (map? %) (:claim/id %) %))
                                                         (filter #{:claim/funds-conserved :claim/slashing-conservation :claim/no-unauthorized-release})
                                                         (mapv name))}
               "input_set" inputs
               "input_set_root" (input-set-root inputs)
               "required_artifact_assertions" assertions}
        target (io/file (str root) "benchmark/assertions/benchmark-assurance.json")]
    (lifecycle/atomic-json! target value)
    value))

(defn- write-summary! [context evidence conclusion]
  (let [target (io/file (str (:benchmark/summary-file context)))
        temp (io/file (str (.getPath target) ".tmp"))
        bm-def (get evidence :benchmark {})
        suite-provider (get bm-def :benchmark/suite-provider)
        value {"schema_version" "benchmark-summary.v1"
               "run_id" (:run/id context)
               "benchmark_id" (str (get-in evidence [:benchmark :benchmark/id]))
               "benchmark_owner" "prf-core"
               "suite_provider" (when suite-provider
                                  (str (:provider/id suite-provider)))
               "suite_id" (when suite-provider
                            (str (:suite/id suite-provider)))
               "conclusion" (select-keys conclusion ["outcome" "reason"])
               "metrics" (:metrics evidence)
               "execution_count" (count (:results evidence))
               "index_ref" "benchmark/index.edn"}]
    (.mkdirs (.getParentFile target))
    (spit temp (json/write-str value :indent true))
    (Files/move (.toPath temp) (.toPath target)
                (into-array StandardCopyOption [StandardCopyOption/REPLACE_EXISTING StandardCopyOption/ATOMIC_MOVE]))
    value))

(defn- validate-persisted-research-pack
  "Dispatch persisted-pack verification by its declared schema. Both branches
   verify before run initialization; v2 additionally verifies its closed-form
   extension-resolution snapshot and three-way resolution join."
  [pack]
  (if-not (map? pack)
    {:valid? false :errors [:research-pack/invalid-pack]}
    (case (:schema-version pack)
      "research-benchmark-pack.v1" (research-pack/validate-pack pack)
      "research-benchmark-pack.v2" (research-pack/validate-pack-v2 pack)
      {:valid? false :errors [:research-pack/unsupported-schema]})))

(defn- ensure-valid-persisted-research-pack!
  [pack details]
  (let [verification (validate-persisted-research-pack pack)]
    (when-not (:valid? verification)
      (throw (ex-info "Research pack is malformed or its roots do not match"
                      (merge {:reason :research-pack-invalid-persisted-plan
                              :errors (:errors verification)}
                             details))))
    pack))

(defn- load-research-pack!
  "Load and verify a portable frozen plan from an explicit EDN path before it
   reaches the shared runner."
  [path]
  (when path
    (ensure-valid-persisted-research-pack!
     (edn/read-string (slurp (io/file path)))
     {:path path})))

(defn- write-frozen-edn! [target value artifact-label]
  (let [target (io/file target)]
    (io/make-parents target)
    (if (.isFile target)
      (let [existing (edn/read-string (slurp target))]
        (when-not (= existing value)
          (throw (ex-info "Frozen run input differs from the value already bound to this root"
                          {:reason :frozen-run-input-mismatch
                           :artifact artifact-label :path (.getPath target)})))
        target)
      (do (spit target (pr-str value)) target))))

(defn- snapshot-research-pack!
  "Verify and snapshot a frozen plan before any runner work. The same portable
   artifact used for execution enters the package closure."
  [context pack]
  (let [target (io/file (str (:run/root context)) "benchmark/research-pack.edn")
        persisted (when (.isFile target) (edn/read-string (slurp target)))
        effective (or pack persisted)]
    (when (and pack persisted (not= pack persisted))
      (throw (ex-info "Research pack differs from the value already bound to this run root"
                      {:reason :frozen-run-input-mismatch :artifact :research-pack})))
    (when effective
      (ensure-valid-persisted-research-pack! effective {})
      (write-frozen-edn! target effective :research-pack))))

(defn run-with-root!
  "Run a canonical benchmark root. Optional overrides replace phase functions
   for integration failure testing without bypassing root ownership/locking.
   When a claim-registry-path was selected for the run, bind it via
   with-claim-registry so evidence commits provenance about the actual file."
  [benchmark-id run-root key sensitivity-profile overrides]
  (when-let [pack (:research-pack overrides)]
    (ensure-valid-persisted-research-pack! pack {}))
  (let [binding (cond-> (manifest-binding (:prf/manifest-root overrides)
                                          (:prf/resolved-composition-root overrides)
                                          (or (:prf/manifest-verification-status overrides)
                                              :caller-supplied-roots-only)
                                          (:prf/application-root overrides)
                                          (:prf/application-evidence-status overrides))
                  (:prf/application-execution overrides)
                  (assoc :application-execution (:prf/application-execution overrides))
                  (:prf/outcome-policy-root overrides)
                  (assoc :outcome-policy/root (:prf/outcome-policy-root overrides))
                  (seq (:prf/required-outcome-policies overrides))
                  (assoc :outcome-policy/reference
                         (first (:prf/required-outcome-policies overrides)))
                  (:prf/benchmark-manifest overrides)
                  (assoc :benchmark-manifest (:prf/benchmark-manifest overrides)))
        _ (when-let [application-binding (:prf/application-binding overrides)]
            (let [application (:application application-binding)
                  actual-root (when (map? application)
                                (use-case-application/application-root application))
                  expected-root (:application/root binding)
                  expected-evidence-status (:application/evidence-status binding)]
              (when-not (and (= expected-root actual-root)
                             (= expected-evidence-status
                                (:prf/application-evidence-status overrides)))
                (throw (ex-info "Application binding changed after manifest resolution"
                                {:expected-root expected-root :actual-root actual-root})))))
        _ (when-let [execution (:prf/application-execution overrides)]
            (when-not (research-composition/valid-application-execution-evidence?
                       execution (:application (:prf/application-binding overrides))
                       (:invocation-bindings (:prf/application-binding overrides)))
              (throw (ex-info "Application execution evidence failed replay validation" {}))))
        context (cond-> (assoc (benchmark-run/build-run-context
                                (or (get-in overrides [:prf/benchmark-manifest :benchmark/id])
                                    benchmark-id)
                                run-root "." (:run/resume? overrides) sensitivity-profile)
                               :sensitivity/profile sensitivity-profile
                               :execution/parallelism (or (:execution/parallelism overrides) 1)
                               :execution/chunk-size (or (:execution/chunk-size overrides) 1)
                       ;; Runtime-only settings: do not add these to context files,
                       ;; plan roots, evidence, or package projections.
                               :execution/claimant-parallelism (or (:execution/claimant-parallelism overrides) 1)
                               :execution/claimant-parallel-threshold (or (:execution/claimant-parallel-threshold overrides)
                                                                          (hardening/claimant-parallel-threshold))
                               :execution/budget (:execution/budget overrides)
                               ;; Host-supplied map of protocol id -> evidence adapter
                               ;; for execution-witness building/verification.
                               :evidence-adapters (:evidence-adapters overrides)
                               :execution/quiescence-timeout-seconds (hardening/quiescence-timeout-seconds
                                                                      (:execution/quiescence-timeout-seconds overrides)))
                  binding (assoc :prf/manifest-binding binding))
        lock (lifecycle/acquire-run-lock! (:run/root context) (:run/id context) :benchmark)
        quiescence-failed? (atom false)]
    (try
      (benchmark-run/initialize! context)
      (when-let [application-binding (:prf/application-binding overrides)]
        (let [target (io/file (str (:manifest/dir context)) "application-binding.edn")]
          (write-frozen-edn! target application-binding :application-binding)))
      (when-let [application-execution (:prf/application-execution overrides)]
        (let [target (io/file (str (:manifest/dir context)) "application-execution.edn")]
          (write-frozen-edn! target application-execution :application-execution)))
      (let [benchmark-selection
            (when-let [manifest (:prf/benchmark-manifest overrides)]
              (let [target (io/file (str (:manifest/dir context)) "resolved-benchmark.edn")]
                (write-frozen-edn! target manifest :resolved-benchmark-manifest)
                (.getPath target)))
            research-pack-file (snapshot-research-pack! context (:research-pack overrides))
            research-pack (when research-pack-file
                            (edn/read-string (slurp research-pack-file)))
            context (cond-> context
                      research-pack-file (assoc :research-pack/file research-pack-file)
                      benchmark-selection (assoc :benchmark/manifest-selection benchmark-selection))
            _ (snapshot-claim-registry! context)
            definition-snapshot
            (snapshot-definition-source!
             context
             (benchmark-cli/resolve-benchmark-manifest
              (or benchmark-selection benchmark-id)))
            execution-basis
            {:run/id (:run/id context)
             :benchmark/id (:benchmark/id context)
             :sensitivity/profile (:sensitivity/profile context)
             :benchmark/definition-sha256 (:input/sha256 definition-snapshot)
             :research-pack/root (:research-pack/root research-pack)
             :prf/manifest-binding binding
             :benchmark/coordinator-run-id (:benchmark/run-id overrides)
             :benchmark/coordinator-config (:benchmark/coordinator-config overrides)
             :benchmark/sensitivity-root (:benchmark/sensitivity-root overrides)
             :execution/chunk-size (or (:execution/chunk-size overrides) 1)}
            persisted-run-state (when (:run/resuming? context)
                                  (edn/read-string (slurp (str (:lifecycle/state-file context)))))
            persisted-execution-basis (get-in persisted-run-state
                                              [:run/metadata :execution/basis])
            coordinator-run-id (or (:benchmark/run-id overrides)
                                   (get-in persisted-run-state
                                           [:run/metadata :benchmark/coordinator-run-id]))
            _ (if (:run/resuming? context)
                (when-not (= execution-basis persisted-execution-basis)
                  (throw (ex-info "Resume inputs differ from the basis frozen in the run state"
                                  {:reason :execution-basis-mismatch
                                   :expected persisted-execution-basis
                                   :actual execution-basis})))
                (lifecycle/mark-running!
                 (:run/root context) (:run/id context) :benchmark
                 {:sensitivity/profile (:sensitivity/profile context)
                  :execution/basis execution-basis}))
            benchmark-conclusion (atom nil)
            {:keys [execution]} (orchestration/run!
                                 context
                                 (merge
                                  {:execute (fn [_]
                                              (let [result (invoke! (or (:benchmark/manifest-selection context)
                                                                        benchmark-id)
                                                                    {:output (str (:benchmark/evidence-file context))
                                                                     :key key
                                                                     :scenario-output-dir (str (:benchmark/executions-dir context))
                                                                     :benchmark-index-path (str (:benchmark/index-file context))
                                                                     :execution-plan-path (str (:benchmark/plan-file context))
                                                                     :parallelism (:execution/parallelism context)
                                                                     :chunk-size (:execution/chunk-size context)
                                                                     :claimant-parallelism (:execution/claimant-parallelism context)
                                                                     :claimant-parallel-threshold (:execution/claimant-parallel-threshold context)
                                                                     :budget (:execution/budget context)
                                                                     :quiescence-timeout-seconds (:execution/quiescence-timeout-seconds context)
                                                                     :benchmark/coordinator (:benchmark/coordinator overrides)
                                                                     :benchmark/run-id coordinator-run-id
                                                                     :benchmark/sensitivity-root (:benchmark/sensitivity-root overrides)
                                                                     :suite/registry (:suite/registry overrides)
                                                                     :benchmark/claim-evaluators (:benchmark/claim-evaluators overrides)
                                                                     :benchmark/run-id-recorder
                                                                     (fn [coordinator-run-id fixed-set]
                                                                       (lifecycle/record-coordinator-binding!
                                                                        (:run/root context) (:run/id context)
                                                                        coordinator-run-id
                                                                        (:execution-plan/root fixed-set)
                                                                        (:chunk-set/root fixed-set)))
                                                                     :research-pack research-pack})]
                                                (when-not (:evidence result)
                                                  (throw (ex-info "Benchmark execution produced no evidence; finalization aborted"
                                                                  {:benchmark benchmark-id :exit-code (:exit-code result)})))
                                                result))
                                   :finalize-runner (fn [_ result] (finalize-runner! context result))
                                   :write-manifest (fn [_ result] (write-run-manifest! context (:evidence result)))
                                   :snapshot-definition (fn [_ result] (snapshot-definition! context (:evidence result))
                                                          (snapshot-claim-registry! context))
                                   :write-conclusion (fn [_ result]
                                                       (write-conservation! context (:evidence result))
                                                       (reset! benchmark-conclusion (conclusion/write! context (:evidence result))))
                                   :write-summary (fn [_ result]
                                                    (write-assurance! context (:evidence result) @benchmark-conclusion)
                                                    (write-summary! context (:evidence result) @benchmark-conclusion))
                                   :scan-sensitivity (fn [_ _] (scan-sensitivity! context))
                                   :write-content-registry (fn [_ _] (write-content-registry! context))
                                   :write-finalization (fn [_ _] (write-finalization! context @benchmark-conclusion))
                                   :build-execution-witness (fn [_ _] (witness-build/build-and-write! context))
                                   :write-canonical-assurance (fn [_ _] (write-canonical-assurance! context))
                                   :write-verdict-policy (fn [_ result] (write-verdict-policy! context (:evidence result) @benchmark-conclusion))
                                   :write-package-index (fn [_ result] (write-package-index! context result))
                                   :build-inventory (fn [_ _] (inventory/build! context))
                                   :finalize-registry (fn [_ _] (registry/finalize! (:run/root context)))
                                   :validate-registry (fn [_ _] (validate-registry! context))
                                   :complete (fn [_ _] (complete-canonical-benchmark-run-root! context @benchmark-conclusion))} overrides))]
        {:exit-code (or (:exit-code execution) 1) :run/id (:run/id context) :run/root (str (:run/root context))})
      (catch clojure.lang.ExceptionInfo e
        (if (quiesce/quiescence-failed? e)
          (do
            (reset! quiescence-failed? true)
            (lifecycle/retain-run-lock! lock)
            (lifecycle/mark-quiescence-unknown! (:run/root context) (:run/id context) :benchmark
                                                {:quiescence/error (.getMessage e)
                                                 :quiescence/ex-data (ex-data e)})
            {:exit-code 1
             :run/id (:run/id context)
             :run/root (str (:run/root context))
             :command/status :quiescence-failed})
          (throw e)))
      (finally (when-not @quiescence-failed? (lifecycle/release-run-lock! lock (:run/id context)))))))

(defn- external-manifest-ref? [benchmark-id]
  (and (string? benchmark-id)
       (str/ends-with? benchmark-id ".edn")
       (not (str/starts-with? benchmark-id "classpath:"))
       (not (str/starts-with? benchmark-id "resource:"))))

(defn- legacy-scenario-suite-manifest?
  "True when a manifest relies on directory-discovery semantics that cannot
  produce a portable, explicit canonical execution plan."
  [benchmark-id]
  (let [manifest-path (benchmark-cli/resolve-benchmark-manifest benchmark-id)
        manifest (resource-path/edn-read manifest-path)]
    (contains? manifest :scenario-suites)))

(defn- empty-scenario-manifest?
  "True when a manifest resolves to zero scenarios, which would produce
  an empty canonical root if execution proceeded. Resolves scenarios through
  the same adapter the canonical run uses, so a host-supplied suite registry
  (`host-registry`, the `:suite-registry` host opt) is honoured."
  [benchmark-id host-registry]
  (let [manifest-path (benchmark-cli/resolve-benchmark-manifest benchmark-id)
        manifest (resource-path/edn-read manifest-path)]
    (try
      (let [default-adapter @(requiring-resolve 'resolver-sim.benchmark.runner/default-adapter)
            resolve-run-adapter @(requiring-resolve 'resolver-sim.benchmark.runner/resolve-run-adapter)
            run-adapter (resolve-run-adapter default-adapter host-registry nil nil nil)
            scenarios (adapter/load-scenarios run-adapter manifest)]
        (zero? (count scenarios)))
      (catch Exception _ false))))

(defn- resolved-scenario-count
  "Number of scenarios a benchmark manifest resolves to. Used only to derive a
  bounded automatic default scenario-worker parallelism for
  `parallel-benchmark-run` when --parallelism is omitted; an explicit
  --parallelism always overrides. Falls back to 1 so a resolution error can
  never silently select an unbounded worker pool."
  [benchmark-id]
  (try
    (let [manifest-path (benchmark-cli/resolve-benchmark-manifest benchmark-id)
          default-adapter @(requiring-resolve 'resolver-sim.benchmark.runner/default-adapter)
          manifest (resource-path/edn-read manifest-path)]
      (count (adapter/load-scenarios default-adapter manifest)))
    (catch Exception _ 1)))

(defn effective-parallelism
  "Resolve the :execution/parallelism for a canonical run.

   For the `parallel-benchmark-run` command (parallel? true):
     - an explicit --parallelism N is honored exactly (operator choice); it is
       never clamped or reinterpreted,
     - when --parallelism is omitted, a bounded automatic default
       min(max(1, scenario-count), parallel-ceiling) is used, so the implicit
       worker pool never exceeds the ceiling even when the resolved scenario
       count is larger. Callers validate explicit N's positivity separately.
   The plain `run-benchmark` command (parallel? false) uses the supplied value
   or 1. The automatic ceiling is resolved via hardening/parallel-ceiling
   (CLI > env PRF_PARALLEL_CEILING > config :hardening :parallel-ceiling)."
  ([parallel? parallelism-opt scenario-count]
   (effective-parallelism parallel? parallelism-opt scenario-count
                          (hardening/parallel-ceiling)))
  ([parallel? parallelism-opt scenario-count ceiling]
   (if parallel?
     (if (some? parallelism-opt)
       parallelism-opt
       (min (max 1 scenario-count) ceiling))
     (or parallelism-opt 1))))

(defn- configured-coordinator
  "Construct the existing PostgreSQL fixed-chunk coordinator when requested by
   the CLI. Database credentials come from DATABASE_URL; all other durable
   recovery inputs are explicit options so separate processes can share them."
  [{:keys [coordinator coordinator-result-store coordinator-checkpoint-dir
           coordinator-worker-id coordinator-lease-ms coordinator-sensitivity-level]}]
  (when coordinator
    (when-not (= "postgres" coordinator)
      (throw (ex-info "Unsupported benchmark coordinator" {:coordinator coordinator})))
    (let [database-url (System/getenv "DATABASE_URL")
          sensitivity-level (some-> coordinator-sensitivity-level
                                    (str/replace-first "^:" "")
                                    keyword)
          missing (cond-> []
                    (not (and (string? database-url) (not (str/blank? database-url))))
                    (conj "DATABASE_URL")
                    (not (and (string? coordinator-result-store)
                              (not (str/blank? coordinator-result-store))))
                    (conj "--coordinator-result-store")
                    (not (and (string? coordinator-checkpoint-dir)
                              (not (str/blank? coordinator-checkpoint-dir))))
                    (conj "--coordinator-checkpoint-dir")
                    (not (and (string? coordinator-worker-id)
                              (not (str/blank? coordinator-worker-id))))
                    (conj "--coordinator-worker-id")
                    (not (contains? sensitivity-sentinel/level-set sensitivity-level))
                    (conj "--coordinator-sensitivity-level"))]
      (when (seq missing)
        (throw (ex-info "PostgreSQL benchmark recovery requires explicit shared storage and worker provenance"
                        {:reason :incomplete-postgres-coordinator-configuration
                         :missing missing})))
      (let [datasource (db-pool/pool database-url {})]
        (try
          (let [database-uri (java.net.URI. (str/replace-first database-url "^jdbc:" ""))
                _ (when-not (and (= "postgresql" (.getScheme database-uri))
                                 (string? (.getHost database-uri))
                                 (seq (.getHost database-uri)))
                    (throw (ex-info "DATABASE_URL must identify a PostgreSQL endpoint"
                                    {:reason :invalid-postgres-database-url})))
                database-root
                (hash-ref/sha256-ref
                 (canonical/domain-hash
                  "PRF_BENCHMARK_COORDINATOR_DATABASE_ENDPOINT_V1"
                  {:scheme (.getScheme database-uri)
                   :host (.getHost database-uri)
                   :port (.getPort database-uri)
                   :database (some-> (.getPath database-uri)
                                     (str/replace-first "^/" ""))}))]
            {:coordinator
             (postgres-coordinator/postgres-coordinator
              datasource
              (distributed-result-store/filesystem-store coordinator-result-store)
              coordinator-worker-id
              (or coordinator-lease-ms 600000)
              {:sensitivity/level sensitivity-level}
              coordinator-checkpoint-dir)
             :config {:database/root database-root
                      :result-store/root coordinator-result-store
                      :checkpoint/root coordinator-checkpoint-dir
                      :sensitivity/level sensitivity-level}
             :close #(db-pool/close! datasource)})
          (catch Exception error
            (db-pool/close! datasource)
            (throw error)))))))

(defn- run*
  "Run a benchmark. `--run-root` creates a canonical benchmark-owned bundle;
    `--output` remains the legacy standalone evidence export destination.
    The `parallel-benchmark-run` command path is a bounded capability
    composition that adds local scenario/claimant parallelism to the same
    canonical run-benchmark algorithm (run-with-root! + run->benchmark).  When
    --parallelism is omitted the worker pool defaults to a bounded
    min(scenario-count, ceiling); an explicit --parallelism is honored exactly.
    Both commands accept an optional `--execution-budget` bounding TOTAL
    concurrent execution.  When omitted on `parallel-benchmark-run`, the
    execution budget defaults to the effective outer parallelism, so nested
    claimant work borrows spare capacity rather than multiplying threads
    unbounded."
  [{:keys [output key run-root resume-run-root sensitivity-profile claim-registry execution-budget
           parallel-ceiling quiescence-timeout-seconds research-pack manifest-root
           resolved-composition-root prf-manifest manifest-use-case-registry
           manifest-capability-descriptors manifest-composition-artifacts
           manifest-benchmark-manifests manifest-acceptance-policies
           manifest-environments manifest-economic-policies
           manifest-research-definitions manifest-authority-policies
           manifest-requirement-mappings manifest-application-binding
           manifest-application-input] :as opts}]
  (let [host-opts (:host/opts opts)
        benchmark-id (or (first (:cmd/args opts))
                         (:benchmark-id opts)
                         (:benchmark opts))
        _ (when (and resume-run-root (not run-root))
            (throw (ex-info "--resume-run-root requires --run-root" {})))
        loaded-research-pack (try
                               (load-research-pack! research-pack)
                               (catch Exception e
                                 {:research-pack/load-error (.getMessage e)}))
        parallel-command? (= "parallel-benchmark-run" (:cmd/path opts))
        effective-parallelism (effective-parallelism parallel-command?
                                                     (:parallelism opts)
                                                     (resolved-scenario-count benchmark-id)
                                                     (hardening/parallel-ceiling parallel-ceiling))
         ;; Default execution-budget for parallel-benchmark-run to the effective
         ;; outer parallelism, preventing unbounded nested thread multiplication
         ;; when --execution-budget is not explicitly supplied. A plain
         ;; run-benchmark defaults to a single worker (budget=1).
        effective-execution-budget (if execution-budget
                                     execution-budget
                                     (if parallel-command?
                                       effective-parallelism
                                       1))
        resolved-manifest (when prf-manifest
                            (try
                              (resolve-manifest-binding
                               {:manifest-path prf-manifest
                                :use-case-registry manifest-use-case-registry
                                :capability-descriptors manifest-capability-descriptors
                                :composition-artifacts manifest-composition-artifacts
                                :benchmark-manifests manifest-benchmark-manifests
                                :acceptance-policies manifest-acceptance-policies
                                :environments manifest-environments
                                :economic-policies manifest-economic-policies
                                :research-definitions manifest-research-definitions
                                :authority-policies manifest-authority-policies
                                :requirement-mappings manifest-requirement-mappings
                                :application-binding manifest-application-binding
                                :application-input manifest-application-input})
                              (catch Exception error
                                {:error (.getMessage error)})))
        resolved-manifest-error (when (:error resolved-manifest) resolved-manifest)
        effective-manifest-root (or (:manifest/root resolved-manifest) manifest-root)
        effective-composition-root (or (:resolved-composition/root resolved-manifest)
                                       resolved-composition-root)
        required-benchmarks (:required-benchmarks resolved-manifest)
        benchmark-outside-manifest? (and (seq required-benchmarks)
                                         (not (execution-benchmark-matches-closure?
                                               benchmark-id required-benchmarks)))
        ;; Fail closed: validate the selected claim registry up front so a run
        ;; can never proceed (and commit evidence) against an unrunnable or
        ;; invalid auditor-supplied registry. Applies whether the registry came
        ;; from --claim-registry, PRF_BENCHMARKS_CLAIM_REGISTRY, or the default.
        registry-error (try
                         (claim-registry/load-claim-registry claim-registry)
                         nil
                         (catch Exception e
                           {:exit-code 2 :message (str "Claim registry validation failed: " (.getMessage e))}))]
    (cond
      resolved-manifest-error
      {:exit-code 2 :message (str "PRF manifest resolution failed: " (:error resolved-manifest-error))}

      benchmark-outside-manifest?
      {:exit-code 2
       :message (str "Benchmark " benchmark-id
                     " does not match an exact benchmark artifact in the resolved PRF manifest closure: "
                     (str/join ", " (map #(str (:ref/id %) "@" (:ref/root %))
                                         required-benchmarks)))}

      (and prf-manifest (or manifest-root resolved-composition-root))
      {:exit-code 2 :message "Use --prf-manifest or caller-supplied manifest roots, not both"}

      (and manifest-application-binding (not prf-manifest))
      {:exit-code 2 :message "--manifest-application-binding requires --prf-manifest"}

      (and manifest-application-input (not prf-manifest))
      {:exit-code 2 :message "--manifest-application-input requires --prf-manifest"}

      (and manifest-application-input manifest-application-binding)
      {:exit-code 2 :message "Choose --manifest-application-input or --manifest-application-binding"}

      registry-error
      registry-error

      (:research-pack/load-error loaded-research-pack)
      {:exit-code 2 :message (:research-pack/load-error loaded-research-pack)}

      (nil? benchmark-id)
      {:exit-code 2 :message "Usage: <runner-jar> run-benchmark <benchmark-id> --run-root DIR"}

      (not (contains? #{nil :public :internal} sensitivity-profile))
      {:exit-code 2 :message "Sensitivity profile must be public or internal"}

      (not (and (integer? (or (:parallelism opts) 1))
                (pos? (or (:parallelism opts) 1))
                (integer? (or (:chunk-size opts) 1))
                (pos? (or (:chunk-size opts) 1))
                (integer? (or (:claimant-parallelism opts) 1))
                (pos? (or (:claimant-parallelism opts) 1))
                (integer? (or (:claimant-parallel-threshold opts)
                              (hardening/claimant-parallel-threshold)))
                (pos? (or (:claimant-parallel-threshold opts)
                          (hardening/claimant-parallel-threshold)))
                (integer? (or effective-execution-budget 1))
                (pos? (or effective-execution-budget 1))))
      {:exit-code 2 :message "Parallelism, chunk size, claimant parallelism, claimant threshold, and execution budget must be positive integers"}

      (and run-root output)
      {:exit-code 2 :message "Use --run-root for the canonical benchmark bundle; --output is a separate legacy export command"}

      (and (or manifest-root resolved-composition-root) (not run-root))
      {:exit-code 2 :message "PRF manifest bindings require a canonical --run-root package"}

      (and prf-manifest (not run-root))
      {:exit-code 2 :message "--prf-manifest requires a canonical --run-root package"}

      (and (or effective-manifest-root effective-composition-root)
           (not (and (hash-ref/valid-sha256-ref? effective-manifest-root)
                     (hash-ref/valid-sha256-ref? effective-composition-root))))
      {:exit-code 2 :message "Provide both valid --manifest-root and --resolved-composition-root SHA-256 references"}

      (and run-root (external-manifest-ref? benchmark-id)
           (not (and (seq required-benchmarks)
                     (execution-benchmark-matches-closure?
                      benchmark-id required-benchmarks))))
      {:exit-code 2
       :message "Filesystem benchmark manifests are not supported for canonical bundles yet; use a registered benchmark ID or bundled classpath: manifest"}

      (and run-root (legacy-scenario-suite-manifest? benchmark-id))
      {:exit-code 2
       :message "Canonical benchmark bundles do not support legacy :scenario-suites discovery; use an explicit :benchmark/scenario-suite or the legacy --output workflow"}

      (and run-root (empty-scenario-manifest? benchmark-id (:suite-registry host-opts)))
      {:exit-code 1
       :message "Benchmark manifest resolved zero scenarios; canonical bundle was not created"}

      run-root
      (with-claim-registry claim-registry
        (run-with-root! benchmark-id run-root key (or sensitivity-profile :public)
                        {:execution/parallelism effective-parallelism
                         :execution/chunk-size (or (:chunk-size opts) 1)
                         :execution/claimant-parallelism (or (:claimant-parallelism opts) 1)
                         :execution/claimant-parallel-threshold (or (:claimant-parallel-threshold opts)
                                                                    (hardening/claimant-parallel-threshold))
                         :execution/budget effective-execution-budget
                         :execution/quiescence-timeout-seconds (hardening/quiescence-timeout-seconds
                                                                quiescence-timeout-seconds)
                         ;; Host wiring carried from `:host/opts` (see cli.dispatch/run).
                         :suite/registry (:suite-registry host-opts)
                         :benchmark/claim-evaluators (:evaluators host-opts)
                         :evidence-adapters (:evidence-adapters host-opts)
                         :benchmark/coordinator (:benchmark/coordinator opts)
                         :benchmark/coordinator-config (:benchmark/coordinator-config opts)
                         :benchmark/run-id (:benchmark/run-id opts)
                         :benchmark/sensitivity-root (:benchmark/sensitivity-root opts)
                         :run/resume? (boolean resume-run-root)
                         :research-pack loaded-research-pack
                         :prf/manifest-root effective-manifest-root
                         :prf/resolved-composition-root effective-composition-root
                         :prf/manifest-verification-status
                         (when resolved-manifest
                           (:verification/status resolved-manifest))
                         :prf/application-root (:application/root resolved-manifest)
                         :prf/application-evidence-status (:application/evidence-status resolved-manifest)
                         :prf/application-binding (:application-binding resolved-manifest)
                         :prf/application-execution (:application-execution resolved-manifest)
                         :prf/benchmark-manifest (:benchmark-manifest resolved-manifest)
                         :prf/required-outcome-policies
                         (:required-outcome-policies resolved-manifest)
                         :prf/outcome-policy-root (:outcome-policy/root resolved-manifest)}))

      output
      (let [result (invoke! benchmark-id {:output output :key key
                                          :parallelism (:parallelism opts)
                                          :chunk-size (:chunk-size opts)
                                          :claimant-parallelism (:claimant-parallelism opts)
                                          :claimant-parallel-threshold (or (:claimant-parallel-threshold opts)
                                                                           (hardening/claimant-parallel-threshold))
                                          :budget effective-execution-budget
                                          :quiescence-timeout-seconds (hardening/quiescence-timeout-seconds
                                                                       quiescence-timeout-seconds)
                                          :benchmark/coordinator (:benchmark/coordinator opts)
                                          :benchmark/run-id (:benchmark/run-id opts)
                                          :benchmark/sensitivity-root (:benchmark/sensitivity-root opts)
                                          :suite/registry (:suite-registry host-opts)
                                          :benchmark/claim-evaluators (:evaluators host-opts)})]
        {:exit-code (or (:exit-code result) 1)})

      :else
      {:exit-code 2 :message "Specify --run-root for a canonical benchmark bundle or --output for a legacy export"})))

(defn run
  "Run a benchmark, optionally provisioning the existing PostgreSQL
   coordinator from explicit CLI recovery inputs. Programmatic callers may
   continue to inject `:benchmark/coordinator` directly."
  [opts]
  (let [opts (cond-> opts
               (:benchmark-run-id opts)
               (assoc :benchmark/run-id (:benchmark-run-id opts)))]
    (if (:benchmark/coordinator opts)
      (run* opts)
      (if-let [{:keys [coordinator config close]} (configured-coordinator opts)]
        (try
          (run* (assoc opts :benchmark/coordinator coordinator
                       :benchmark/coordinator-config config))
          (finally (close)))
        (run* opts)))))
