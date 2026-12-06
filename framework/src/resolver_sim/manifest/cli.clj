(ns resolver-sim.manifest.cli
  "Inspection, validation, sealing, resolution, comparison, and explicitly
   gated Registry publication handlers for PRF Manifest V1."
  (:refer-clojure :exclude [compare])
  (:require [clojure.data.json :as json]
            [clojure.edn :as edn]
            [resolver-sim.manifest.adapters :as adapters]
            [resolver-sim.manifest.application-binding :as manifest-app-binding]
            [resolver-sim.manifest.compare :as comparison]
            [resolver-sim.manifest.definition :as definition]
            [resolver-sim.manifest.publication :as publication]
            [resolver-sim.manifest.resolution :as resolution]
            [resolver-sim.manifest.validation :as validation]
            [resolver-sim.use-cases.registry :as use-cases]))

(defn- read-manifest [path]
  (when-not (and (string? path) (not-empty path))
    (throw (ex-info "manifest path is required" {})))
  (let [manifest (edn/read-string (slurp path))]
    (when-not (map? manifest)
      (throw (ex-info "manifest EDN must contain a map" {:path path})))
    manifest))

(defn- emit [report json?]
  (if json?
    (println (json/write-str report
                             {:key-fn (fn [key]
                                        (if (keyword? key)
                                          (if-let [namespace (namespace key)]
                                            (str namespace "/" (name key))
                                            (name key))
                                          (str key)))
                              :value-fn (fn [_key value]
                                          (if (keyword? value)
                                            (if-let [namespace (namespace value)]
                                              (str namespace "/" (name value))
                                              (name value))
                                            value))
                              :escape-slash false
                              :indent true}))
    (println (pr-str report))))

(defn- result [status message]
  {:exit-code (if status 0 1) :message message})

(defn show
  [{:keys [json? cmd/args]}]
  (try
    (let [manifest (read-manifest (first args))
          check (validation/validate-manifest manifest)
          report {:manifest/id (:manifest/id manifest)
                  :manifest/schema (:manifest/schema manifest)
                  :manifest/version (:manifest/version manifest)
                  :manifest/profile (:manifest/profile manifest)
                  :manifest/root (:root check)
                  :sealed? (:sealed? check)
                  :valid? (:valid? check)
                  :references (:manifest/refs manifest)
                  :validation/errors (:errors check)}]
      (emit report json?)
      (result (:valid? check) (if (:valid? check) "manifest shown" "manifest is invalid")))
    (catch Exception error
      (println "manifest show:" (.getMessage error))
      {:exit-code 1 :message (.getMessage error)})))

(defn validate
  [{:keys [json? cmd/args]}]
  (try
    (let [manifest (read-manifest (first args))
          check (validation/validate-manifest manifest)
          report (assoc check :manifest/id (:manifest/id manifest)
                        :manifest/profile (:manifest/profile manifest)
                        :validation/scope :structure-and-reference-shape
                        :resolution/status :not-run)]
      (emit report json?)
      (result (:valid? check)
              (if (:valid? check)
                "manifest structure valid; reference resolution not run"
                "manifest validation failed")))
    (catch Exception error
      (println "manifest validate:" (.getMessage error))
      {:exit-code 1 :message (.getMessage error)})))

(defn seal
  [{:keys [json? out cmd/args]}]
  (try
    (let [manifest (definition/build-manifest (read-manifest (first args)))
          text (str (pr-str manifest) "\n")]
      (if out
        (do
          (spit out text)
          (when json?
            (println (json/write-str {:manifest/id (:manifest/id manifest)
                                      :manifest/root (:manifest/root manifest)
                                      :output out}
                                     :indent true))))
        (if json?
          (println (json/write-str manifest :indent true))
          (print text)))
      (result true "manifest sealed"))
    (catch Exception error
      (println "manifest seal:" (.getMessage error))
      {:exit-code 1 :message (.getMessage error)})))

(defn compare
  [{:keys [json? baseline-requirement-mappings
           candidate-requirement-mappings cmd/args]}]
  (try
    (let [[baseline-path candidate-path] args
          baseline (read-manifest baseline-path)
          candidate (read-manifest candidate-path)
          mapping-input? (or baseline-requirement-mappings
                             candidate-requirement-mappings)
          _ (when (and mapping-input?
                       (or (nil? baseline-requirement-mappings)
                           (nil? candidate-requirement-mappings)))
              (throw (ex-info "Both baseline and candidate requirement mappings are required"
                              {:error :manifest/both-requirement-mapping-sets-required})))
          baseline-mappings (when mapping-input?
                              (adapters/requirement-mapping-artifacts
                               (edn/read-string (slurp baseline-requirement-mappings))))
          candidate-mappings (when mapping-input?
                               (adapters/requirement-mapping-artifacts
                                (edn/read-string (slurp candidate-requirement-mappings))))
          report (comparison/compare-manifests baseline candidate nil nil
                                               baseline-mappings candidate-mappings)]
      (emit report json?)
      (result (:valid? report)
              (if (:valid? report) "manifest comparison complete"
                  "one or both manifests are invalid")))
    (catch Exception error
      (println "manifest compare:" (.getMessage error))
      {:exit-code 1 :message (.getMessage error)})))

(defn verify
  "Resolve exact artifact references using registered adapters. This establishes
   identity and dependency closure only; execution evidence, ratification,
   authority and publication are not inferred."
  [{:keys [json? use-case-registry capability-descriptors composition-artifacts
           benchmark-manifests acceptance-policies environments economic-policies
           research-definitions authority-policies requirement-mappings
           application-binding cmd/args]}]
  (try
    (let [manifest (read-manifest (first args))
          needs-foundation-catalogue?
          (some #(= :concept-catalogue (:ref/role %)) (:manifest/refs manifest))
          needs-concepts? (some #(= :concept (:ref/role %)) (:manifest/refs manifest))
          needs-evidence-policies? (some #(= :evidence-policy (:ref/role %))
                                         (:manifest/refs manifest))
          needs-use-cases? (some #(= :use-case (:ref/role %)) (:manifest/refs manifest))
          needs-composition? (some #(= :composition (:ref/role %)) (:manifest/refs manifest))
          needs-requirement-mappings? (some #(= :requirement-mapping (:ref/role %))
                                            (:manifest/refs manifest))
          _ (when (and needs-use-cases? (nil? use-case-registry))
              (throw (ex-info "Use-case references require --use-case-registry"
                              {:error :manifest/use-case-registry-required})))
          _ (when (and application-binding (nil? use-case-registry))
              (throw (ex-info "Application binding verification requires --use-case-registry"
                              {:error :manifest/application-binding-use-case-registry-required})))
          _ (when (and needs-composition? (nil? composition-artifacts))
              (throw (ex-info "Composition references require --composition-artifacts"
                              {:error :manifest/composition-artifacts-required})))
          _ (when (and needs-requirement-mappings? (nil? requirement-mappings))
              (throw (ex-info "Requirement-mapping references require --requirement-mappings"
                              {:error :manifest/requirement-mappings-required})))
          compositions (if composition-artifacts
                         (adapters/composition-artifacts
                          (edn/read-string (slurp composition-artifacts)))
                         {:compositions {} :capabilities {}})
          artifacts (merge (if needs-foundation-catalogue?
                             (adapters/foundation-catalogue-artifacts) {})
                           (if needs-concepts?
                             (adapters/foundation-concept-artifacts) {})
                           (if needs-evidence-policies?
                             (adapters/evidence-policy-artifacts) {})
                           (if needs-use-cases?
                             (adapters/use-case-artifacts use-case-registry) {})
                           (if capability-descriptors
                             (adapters/capability-artifacts
                              (edn/read-string (slurp capability-descriptors)))
                             {})
                           (if benchmark-manifests
                             (adapters/benchmark-artifacts
                              (edn/read-string (slurp benchmark-manifests)))
                             {})
                           (if acceptance-policies
                             (adapters/research-acceptance-artifacts
                              (edn/read-string (slurp acceptance-policies)))
                             {})
                           (if environments
                             (adapters/conformance-environment-artifacts
                              (edn/read-string (slurp environments)))
                             {})
                           (if economic-policies
                             (adapters/risk-limit-economic-policy-artifacts
                              (edn/read-string (slurp economic-policies)))
                             {})
                           (if research-definitions
                             (adapters/research-definition-artifacts
                              (edn/read-string (slurp research-definitions)))
                             {})
                           (if authority-policies
                             (adapters/local-authority-policy-artifacts
                              (edn/read-string (slurp authority-policies)))
                             {})
                           (if requirement-mappings
                             (adapters/requirement-mapping-artifacts
                              (edn/read-string (slurp requirement-mappings)))
                             {})
                           (:capabilities compositions)
                           (:compositions compositions)
                           (:invariant-policies compositions))
          report (resolution/resolve-manifest manifest artifacts adapters/resolvers)
          application-result (when application-binding
                               (manifest-app-binding/verify-binding
                                manifest report
                                (use-cases/load-use-case-registry use-case-registry)
                                (edn/read-string (slurp application-binding))))
          successful? (and (:valid? report)
                           (or (nil? application-result)
                               (= :passed
                                  (:application-binding/status application-result))))
          report (-> report
                     (dissoc :artifacts)
                     (assoc
                      :manifest/id (:manifest/id manifest)
                      :verification/scope :exact-artifact-identity-and-dependency-closure
                      :evidence/status :not-run
                      :publication/status :not-run
                      :ratification/status :not-run
                      :execution-authority/status :not-established)
                     (cond-> application-result
                       (assoc :application-binding/result application-result
                              :application-binding/status
                              (:application-binding/status application-result))))]
      (emit report json?)
      (result successful?
              (cond
                (not (:valid? report)) "manifest reference resolution failed"
                (and application-result (not= :passed
                                              (:application-binding/status application-result)))
                "application binding does not match the resolved manifest closure"
                application-result
                "manifest resolved and application binding matched; execution was not run"
                :else
                "manifest references resolved; execution evidence not verified")))
    (catch Exception error
      (println "manifest verify:" (.getMessage error))
      {:exit-code 1 :message (.getMessage error)})))

(defn publish
  "Prepare a PrfRegistry Definition by default. Broadcasting is an explicit
   external effect enabled only with --broadcast; canonical selection is never
   performed by this command."
  [{:keys [json? broadcast registry rpc-url account keystore password-file
           scope-id definition-id policy-root owner version predecessor-root
           cmd/args]}]
  (try
    (let [manifest (read-manifest (first args))
          prepared (publication/build-registry-definition
                    manifest (cond-> {:scope-id scope-id
                                      :definition-id definition-id
                                      :policy-root policy-root
                                      :owner owner
                                      :version (or version 1)}
                               predecessor-root (assoc :predecessor-root predecessor-root)))
          publication-result (if broadcast
                               (publication/publish-to-registry!
                                (:registry/definition prepared)
                                {:registry registry :rpc-url rpc-url :account account
                                 :keystore keystore :password-file password-file})
                               prepared)]
      (emit (cond-> publication-result
              broadcast (assoc :publication/effect :broadcast-and-readback-verified)
              (not broadcast) (assoc :publication/effect :prepared-only))
            json?)
      (result true (if broadcast "manifest published and read-back verified"
                       "manifest publication prepared; no network transaction sent")))
    (catch Exception error
      (println "manifest publish:" (.getMessage error))
      {:exit-code 1 :message (.getMessage error)})))
