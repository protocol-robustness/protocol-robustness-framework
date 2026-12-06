(ns resolver-sim.manifest.adapters
  "Adapters from Manifest V1 references to existing PRF artifact loaders.

   Only adapters backed by an existing authoritative loader are registered
   here. New artifact roles must add an explicit adapter after their exact
   identity and compatibility contract is established."
  (:require [clojure.set :as set]
            [resolver-sim.concepts.registry :as concepts]
            [resolver-sim.extensions.manifest :as extension-manifest]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.composition.compiler :as composition-compiler]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.benchmark.manifest :as benchmark-manifest]
            [resolver-sim.research.ratification :as ratification]
            [resolver-sim.conformance.environment :as conformance-environment]
            [resolver-sim.risk.limit-policy :as risk-policy]
            [resolver-sim.authority-state :as authority-state]
            [resolver-sim.evidence.node :as evidence-node]
            [resolver-sim.definitions.passive-registries :as passive-registries]
            [resolver-sim.benchmark.research-definition :as research-definition]
            [resolver-sim.manifest.requirement-mapping :as requirement-mapping]
            [resolver-sim.use-cases.registry :as use-cases]))

(def foundation-catalogue-id :prf/foundation-concepts)
(def foundation-catalogue-schema :prf/concept-catalogue.v1)
(def concept-definition-schema :prf/concept-definition.v1)
(def use-case-definition-schema :prf/use-case-definition.v1)
(def capability-descriptor-schema :prf/capability-descriptor.v1)
(def composition-plan-schema :prf/composition-plan.v1)
(def composition-invariant-policy-schema :prf/invariant-policy.v1)
(def composition-obligation-domain :prf-manifest-composition-obligations-v1)
(def benchmark-manifest-schema benchmark-manifest/schema)
(def benchmark-outcome-policy-schema :prf/benchmark-outcome-policy.v1)
(def research-acceptance-policy-schema :prf/acceptance-policy.v1)
(def conformance-environment-schema :prf/conformance-environment.v1)
(def conformance-environment-id :prf/conformance-environment)
(def risk-limit-economic-policy-schema :prf/risk-limit-policy.v1)
(def research-definition-schema :prf/research-definition.v1)
(def local-authority-policy-id :prf/local-authority-policy)
(def local-authority-policy-schemas
  {"local-authority-policy.v1" :prf/local-authority-policy.v1
   "local-authority-policy.v2" :prf/local-authority-policy.v2
   "local-authority-policy.v3" :prf/local-authority-policy.v3})
(def evidence-policy-schema :prf/evidence-policy.v1)
(def requirement-mapping-schema requirement-mapping/schema)

(defn capability-reference-id
  "Return the stable qualified Manifest reference ID for a capability's full
   [kind, id] registry identity."
  [{:keys [capability/kind capability/id]}]
  (keyword (str "capability." (namespace kind) "." (name kind))
           (str (namespace id) "." (name id))))

(defn- capability-identity [capability]
  (select-keys capability
               [:capability/kind :capability/id :capability/version]))

(defn load-foundation-catalogue
  "Load and validate the pinned concept catalogue through its existing lock."
  []
  (concepts/load-registry))

(defn resolve-foundation-catalogue
  "Resolve a catalogue reference only when its exact ID, schema and locked root
   agree with the loaded concept package. The package loader performs the
   underlying source-lock and catalogue validation."
  [catalogue reference]
  (let [root (:concept-bundle-catalogue/root catalogue)
        identity {:ref/role :concept-catalogue
                  :ref/id foundation-catalogue-id
                  :ref/schema foundation-catalogue-schema
                  :ref/root root}]
    (when-not (and (= :concept-catalogue (:ref/role reference))
                   (= foundation-catalogue-id (:ref/id reference))
                   (= foundation-catalogue-schema (:ref/schema reference))
                   (= root (:ref/root reference)))
      (throw (ex-info "Concept catalogue reference does not match the locked foundation catalogue"
                      {:expected identity :actual (select-keys reference
                                                               [:ref/role :ref/id :ref/schema :ref/root])})))
    (assoc identity
           :compatibility/status :passed
           :required-refs []
           :required-capabilities []
           :required-invariants #{}
           :enforced-invariants #{})))

(defn resolve-concept-definition
  "Resolve one concept by its source-file content root in the locked foundation
   catalogue. Catalogue loading validates the full source lock before indexing."
  [{:keys [concept] :as artifact} reference]
  (let [id (:concept/id concept)
        root (:concept/content-root concept)
        identity {:ref/role :concept
                  :ref/id id
                  :ref/schema concept-definition-schema
                  :ref/root root}]
    (when-not (and (map? artifact) (qualified-keyword? id)
                   (hash-ref/valid-sha256-ref? root))
      (throw (ex-info "Invalid locked concept definition artifact"
                      {:concept/id id :concept/content-root root})))
    (when-not (= identity (select-keys reference [:ref/role :ref/id :ref/schema :ref/root]))
      (throw (ex-info "Concept reference does not match its locked definition"
                      {:expected identity
                       :actual (select-keys reference
                                            [:ref/role :ref/id :ref/schema :ref/root])})))
    (assoc identity
           :compatibility/status :passed
           :required-refs []
           :required-capabilities []
           :required-invariants #{}
           :enforced-invariants #{})))

(defn foundation-concept-artifacts
  "Index the validated locked foundation concepts under their source roots."
  []
  (let [loaded (load-foundation-catalogue)]
    (into {}
          (map (fn [concept]
                 (let [id (:concept/id concept)
                       root (:concept/content-root concept)]
                   [[:concept id concept-definition-schema root]
                    {:concept concept
                     :catalogue/root (:concept-bundle-catalogue/root loaded)}])))
          (:concepts loaded))))

(defn capability-artifact
  "Validate and root one existing extension capability descriptor."
  [descriptor]
  (let [{:keys [normalized conflicts]} (extension-manifest/normalize-capability-descriptor descriptor)
        validation (extension-manifest/validate-capability descriptor)]
    (when (seq conflicts)
      (throw (ex-info "Conflicting capability descriptor aliases"
                      {:conflicts conflicts})))
    (when-not (:valid? validation)
      (throw (ex-info "Invalid extension capability descriptor"
                      {:violations (:violations validation)})))
    {:descriptor normalized
     :identity (capability-identity normalized)
     :root (hash-ref/sha256-ref (extension-manifest/capability-descriptor-root normalized))}))

(defn resolve-capability-descriptor
  "Recompute a capability descriptor root and expose its declared capability
   dependencies for the manifest closure check."
  [{:keys [descriptor identity root]} reference]
  (let [expected-id (capability-reference-id descriptor)
        required-capabilities
        (->> (:declared-dependencies descriptor)
             (map (fn [dependency]
                    (cond-> (select-keys dependency [:capability/kind :capability/id])
                      (get-in dependency [:requirement :capability/version])
                      (assoc :capability/version
                             (get-in dependency [:requirement :capability/version])))))
             distinct
             (sort-by pr-str)
             vec)
        result {:ref/role :capability
                :ref/id expected-id
                :ref/schema capability-descriptor-schema
                :ref/root root
                :compatibility/status :passed
                :required-refs []
                :required-capabilities required-capabilities
                :required-invariants #{}
                :enforced-invariants #{}
                :artifact/identity identity}]
    (when-not (and (= :capability (:ref/role reference))
                   (= expected-id (:ref/id reference))
                   (= capability-descriptor-schema (:ref/schema reference))
                   (= root (:ref/root reference))
                   (= identity (capability-identity descriptor)))
      (throw (ex-info "Capability reference does not match its validated descriptor"
                      {:expected (select-keys result [:ref/role :ref/id :ref/schema :ref/root])
                       :actual (select-keys reference [:ref/role :ref/id :ref/schema :ref/root])})))
    result))

(defn capability-artifacts
  "Build the exact artifact map from explicitly supplied extension descriptors."
  [descriptors]
  (when-not (and (vector? descriptors) (every? map? descriptors))
    (throw (ex-info "Capability descriptors must be supplied as a vector of maps"
                    {:actual-type (type descriptors)})))
  (into {}
        (map (fn [descriptor]
               (let [artifact (capability-artifact descriptor)
                     key [:capability (capability-reference-id descriptor)
                          capability-descriptor-schema (:root artifact)]]
                 [key artifact])))
        descriptors))

(defn passive-invariant-obligation-definition
  "Project one validated passive invariant claim into the composition
   obligation identity contract. The definition root uses the claim registry's
   structural canonical hash; the satisfaction contract also commits to the
   transitive concept hash so dependency changes remain visible. Input and
   satisfaction contract roots are derived separately so compiler commitments
   retain the claim's consumed inputs and evaluator/output semantics. This
   binds identity only; it does not execute the invariant."
  [claim-id]
  (let [claim (some #(when (= claim-id (:id %)) %)
                    passive-registries/claim-definitions)]
    (when-not (and claim (= :invariant (:category claim))
                   (hash-ref/valid-sha256-ref?
                    (hash-ref/sha256-ref (:canonical-hash claim)))
                   (hash-ref/valid-sha256-ref?
                    (hash-ref/sha256-ref (:concept-hash claim)))
                   (vector? (:inputs claim))
                   (map? (:evaluation claim))
                   (vector? (:outputs claim)))
      (throw (ex-info "Unknown or non-invariant passive claim"
                      {:claim/id claim-id})))
    {:obligation/id claim-id
     :obligation/kind :invariant
     :obligation/root (hash-ref/sha256-ref (:canonical-hash claim))
     :obligation/input-contract-root
     (hash-ref/sha256-ref
      (canonical/domain-hash
       :prf-manifest-passive-invariant-input-v1
       {:claim/id claim-id :claim/version (:version claim) :inputs (:inputs claim)}))
     :obligation/satisfaction-contract-root
     (hash-ref/sha256-ref
      (canonical/domain-hash
       :prf-manifest-passive-invariant-satisfaction-v1
       {:claim/id claim-id :claim/version (:version claim)
        :claim/concept-hash (:concept-hash claim)
        :evaluation (:evaluation claim) :outputs (:outputs claim)}))
     :obligation/scope-contract
     {:subjects #{:combination/output}
      :phases #{:post-execution}
      :node-id-required? false}}))

(defn passive-invariant-obligation-registry
  "Build an explicit composition-obligation registry from unique invariant
   claim IDs in PRF's validated passive registry."
  [claim-ids]
  (when-not (and (vector? claim-ids) (seq claim-ids)
                 (every? keyword? claim-ids)
                 (= (count claim-ids) (count (set claim-ids))))
    (throw (ex-info "Passive invariant claim IDs must be a non-empty unique keyword vector"
                    {:claim/ids claim-ids})))
  (into {} (map (fn [claim-id]
                  [claim-id (passive-invariant-obligation-definition claim-id)]))
        claim-ids))

(defn- composition-input-artifact
  "Compile a declarative combination with the existing PRF compiler and exact
   capability descriptors. The caller cannot supply a passed status or plan
   root; both are reconstructed from committed compiler inputs."
  [{:keys [combination capability-descriptors evidence-contracts obligations
           passive-invariant-claims]}]
  (when-not (map? combination)
    (throw (ex-info "Composition artifact requires a combination map" {})))
  (when-not (and (vector? capability-descriptors)
                 (every? map? capability-descriptors))
    (throw (ex-info "Composition capability-descriptors must be a vector of maps" {})))
  (let [explicit-obligations (or obligations {})
        _ (when-not (map? explicit-obligations)
            (throw (ex-info "Composition obligations must be a definitions map"
                            {:actual-type (type explicit-obligations)})))
        passive-obligations (if (some? passive-invariant-claims)
                              (passive-invariant-obligation-registry
                               passive-invariant-claims)
                              {})
        duplicate-obligation-ids (seq (set/intersection
                                       (set (keys explicit-obligations))
                                       (set (keys passive-obligations))))
        _ (when duplicate-obligation-ids
            (throw (ex-info "Explicit and passive invariant obligations conflict"
                            {:claim/ids (vec (sort-by str duplicate-obligation-ids))})))
        obligation-registry (merge explicit-obligations passive-obligations)
        compiled-artifacts (mapv capability-artifact capability-descriptors)
        by-key (into {} (map (fn [artifact]
                               [(extension-manifest/capability-key (:descriptor artifact)) artifact]))
                     compiled-artifacts)
        _ (when-not (= (count by-key) (count compiled-artifacts))
            (throw (ex-info "Composition contains duplicate capability identities" {})))
        extension-map (into {} (map (fn [[key artifact]]
                                      [key {:capability (:descriptor artifact)
                                            :descriptor-root
                                            (subs (:root artifact) (count "sha256:"))}]))
                            by-key)
        compilation (composition-compiler/compile-combination
                     {:extensions extension-map
                      :evidence-contracts (or evidence-contracts {})
                      :obligations obligation-registry}
                     combination)]
    (when-not (= :valid (:status compilation))
      (throw (ex-info "PRF composition compiler rejected the combination"
                      {:violations (:violations compilation)})))
    (let [plan (:plan compilation)
          used-capability-keys (set (map :capability-key (:plan/nodes plan)))
          _ (when-not (= used-capability-keys (set (keys by-key)))
              (throw (ex-info "Composition descriptor set must exactly match compiled capability use"
                              {:used used-capability-keys :supplied (set (keys by-key))})))
          compiled-requirements
          (->> (:plan/nodes plan)
               (map (fn [{:keys [capability-key capability-version]}]
                      {:capability/kind (first capability-key)
                       :capability/id (second capability-key)
                       :capability/version capability-version}))
               distinct
               (sort-by pr-str)
               vec)
          required-refs
          (->> compiled-artifacts
               (filter #(contains? used-capability-keys
                                   (extension-manifest/capability-key (:descriptor %))))
               (map (fn [{:keys [descriptor root]}]
                      {:ref/role :capability
                       :ref/id (capability-reference-id descriptor)
                       :ref/schema capability-descriptor-schema
                       :ref/root root}))
               (sort-by (juxt (comp str :ref/id) :ref/root))
               vec)
          plan-root (hash-ref/sha256-ref (:plan/root plan))
          obligation-projection (get-in plan [:plan/verification :obligations] [])
          obligation-root (hash-ref/sha256-ref
                           (canonical/domain-hash composition-obligation-domain
                                                  obligation-projection))
          invariant-obligations (->> obligation-projection
                                     (filter #(= :invariant (:obligation/kind %)))
                                     (sort-by (comp str :obligation/id))
                                     vec)
          invariant-policy
          (when (seq invariant-obligations)
            (let [body {:plan/root plan-root
                        :invariant-policy/obligations invariant-obligations}
                  root (hash-ref/sha256-ref
                        (canonical/domain-hash :prf-manifest-invariant-policy-v1 body))]
              (assoc body
                     :invariant-policy/id (:combination/id combination)
                     :invariant-policy/schema composition-invariant-policy-schema
                     :invariant-policy/root root)))]
      {:combination combination
       :capability-descriptors capability-descriptors
       :plan plan
       :plan/root plan-root
       :obligation/root obligation-root
       :invariant-policy invariant-policy
       :required-capabilities compiled-requirements
       :required-refs required-refs})))

(defn resolve-composition-plan
  "Resolve a composition reference by recompiling its exact combination and
   descriptors with PRF's existing compiler."
  [artifact reference]
  (let [combination (:combination artifact)
        root (:plan/root artifact)
        obligation-root (:obligation/root artifact)
        required-capabilities (:required-capabilities artifact)
        required-refs (:required-refs artifact)
        invariant-policy (:invariant-policy artifact)
        required-invariants (set (map :obligation/id
                                      (:invariant-policy/obligations invariant-policy)))
        identity {:ref/role :composition
                  :ref/id (:combination/id combination)
                  :ref/schema composition-plan-schema
                  :ref/root root}]
    (when-not (and (= :composition (:ref/role reference))
                   (= composition-plan-schema (:ref/schema reference))
                   (= identity (select-keys reference [:ref/role :ref/id :ref/schema :ref/root])))
      (throw (ex-info "Composition reference does not match its compiled plan"
                      {:expected identity :actual reference})))
    (assoc identity
           :compatibility/status :passed
           :composition/plan-root root
           :composition/obligation-root obligation-root
           :composition/invariant-policy-root (:invariant-policy/root invariant-policy)
           :required-capabilities required-capabilities
           :required-refs required-refs
           :required-invariants required-invariants
           :enforced-invariants #{})))

(defn composition-artifacts
  "Compile an explicit vector of composition inputs and return their exact
   reference map plus the capability artifacts needed to resolve closure."
  [inputs]
  (when-not (and (vector? inputs) (every? map? inputs))
    (throw (ex-info "Composition artifacts must be supplied as a vector of maps" {})))
  (reduce (fn [{:keys [compositions capabilities invariant-policies]} input]
            (let [artifact (composition-input-artifact input)
                  combination (:combination artifact)
                  identity (:combination/id combination)
                  root (:plan/root artifact)
                  key [:composition identity composition-plan-schema root]
                  invariant-policy (:invariant-policy artifact)
                  invariant-key (when invariant-policy
                                  [:invariant-policy
                                   (:invariant-policy/id invariant-policy)
                                   composition-invariant-policy-schema
                                   (:invariant-policy/root invariant-policy)])
                  cap-map (capability-artifacts (:capability-descriptors artifact))]
              (when (contains? compositions key)
                (throw (ex-info "Duplicate compiled composition reference" {:reference key})))
              (when (and invariant-key (contains? invariant-policies invariant-key))
                (throw (ex-info "Duplicate compiled invariant-policy reference"
                                {:reference invariant-key})))
              {:compositions (assoc compositions key artifact)
               :capabilities (merge capabilities cap-map)
               :invariant-policies (cond-> invariant-policies
                                     invariant-key
                                     (assoc invariant-key invariant-policy))}))
          {:compositions {} :capabilities {} :invariant-policies {}}
          inputs))

(defn resolve-composition-invariant-policy
  "Resolve invariant obligations projected from a successfully recompiled
   composition plan. This establishes which invariant checks the plan commits
   to; it does not establish that an execution satisfied them."
  [policy reference]
  (let [obligations (:invariant-policy/obligations policy)
        plan-root (:plan/root policy)
        id (:invariant-policy/id policy)
        body {:plan/root plan-root
              :invariant-policy/obligations obligations}
        root (hash-ref/sha256-ref
              (canonical/domain-hash :prf-manifest-invariant-policy-v1 body))
        invariant-ids (set (map :obligation/id obligations))
        identity {:ref/role :invariant-policy
                  :ref/id id
                  :ref/schema composition-invariant-policy-schema
                  :ref/root root}]
    (when-not (and (keyword? id)
                   (hash-ref/valid-sha256-ref? plan-root)
                   (vector? obligations)
                   (seq obligations)
                   (every? #(and (= :invariant (:obligation/kind %))
                                 (keyword? (:obligation/id %))
                                 (hash-ref/valid-sha256-ref? (:obligation/root %))
                                 (hash-ref/valid-sha256-ref?
                                  (:obligation/input-contract-root %))
                                 (hash-ref/valid-sha256-ref?
                                  (:obligation/satisfaction-contract-root %)))
                           obligations)
                   (= obligations (vec (sort-by (comp str :obligation/id) obligations)))
                   (= composition-invariant-policy-schema
                      (:invariant-policy/schema policy))
                   (= root (:invariant-policy/root policy)))
      (throw (ex-info "Invalid compiled composition invariant-policy projection"
                      {:policy/id id :policy/root (:invariant-policy/root policy)})))
    (when-not (= identity (select-keys reference
                                       [:ref/role :ref/id :ref/schema :ref/root]))
      (throw (ex-info "Invariant-policy reference does not match its compiled plan"
                      {:expected identity
                       :actual (select-keys reference
                                            [:ref/role :ref/id :ref/schema :ref/root])})))
    (assoc identity
           :compatibility/status :passed
           :required-refs []
           :required-capabilities []
           :required-invariants invariant-ids
           :enforced-invariants invariant-ids
           :invariant-policy/plan-root plan-root)))

(defn composition-check
  "Require one independently compiled plan for a multi-artifact manifest,
   bind its invariant projection, and when a use-case is present require every
   composition capability to be declared by its steps. Other declared use-case
   capabilities remain required by the manifest closure and are bound by the
   use-case application sequence. Multiple plans are unresolved because PRF's
   compiler does not define a higher-order combination of compiled plans."
  [{:keys [resolved]}]
  (let [plans (->> resolved
                   (keep (fn [entry]
                           (when (= :composition (get-in entry [:reference :ref/role]))
                             (:identity-result entry))))
                   vec)
        use-case-capabilities (->> resolved
                                   (keep (fn [entry]
                                           (when (= :use-case (get-in entry [:reference :ref/role]))
                                             (get-in entry [:identity-result
                                                            :required-capabilities]))))
                                   (apply concat)
                                   set)
        use-case-present? (some #(= :use-case (get-in % [:reference :ref/role]))
                                resolved)]
    (let [policies (->> resolved
                        (keep (fn [entry]
                                (when (= :invariant-policy
                                         (get-in entry [:reference :ref/role]))
                                  (:identity-result entry))))
                        vec)]
      (let [plan (first plans)
            expected-policy-root (:composition/invariant-policy-root plan)
            expected-policy-count (if expected-policy-root 1 0)
            plan-capabilities (set (:required-capabilities plan))
            undeclared-plan-capabilities (remove use-case-capabilities plan-capabilities)]
        (if (and (= 1 (count plans))
                 (or (not use-case-present?)
                     (empty? undeclared-plan-capabilities))
                 (= expected-policy-count (count policies))
                 (or (empty? policies)
                     (every? #(and (= (:composition/plan-root plan)
                                      (:invariant-policy/plan-root %))
                                   (= expected-policy-root (:ref/root %)))
                             policies)))
          (select-keys (first plans)
                       [:compatibility/status :composition/plan-root
                        :composition/obligation-root])
          {:compatibility/status :rejected})))))

(defn resolve-use-case-definition
  "Recompute the selected use-case definition root using its existing public
   registry function and verify the manifest's logical identity."
  [{:keys [definition]} reference]
  (let [id (:concept/id definition)
        root (use-cases/definition-root definition)
        identity {:ref/role :use-case
                  :ref/id id
                  :ref/schema use-case-definition-schema
                  :ref/root root}]
    (when-not (and (= :use-case (:ref/role reference))
                   (= id (:ref/id reference))
                   (= use-case-definition-schema (:ref/schema reference))
                   (= root (:ref/root reference)))
      (throw (ex-info "Use-case reference does not match its recomputed definition"
                      {:expected identity :actual (select-keys reference
                                                               [:ref/role :ref/id :ref/schema :ref/root])})))
    (assoc identity
           :compatibility/status :passed
           :required-refs []
           :required-capabilities
           (->> (:use-case/step-capabilities definition)
                (map :capability)
                (map capability-identity)
                distinct
                (sort-by pr-str)
                vec)
           :required-invariants #{}
           :enforced-invariants #{})))

(defn use-case-artifacts
  "Load an explicit, confined use-case registry and expose its definitions as
   exact artifacts for Manifest V1 resolution."
  [registry-path]
  (let [loaded (use-cases/load-use-case-registry registry-path)]
    (into {}
          (map (fn [definition]
                 (let [id (:concept/id definition)
                       root (use-cases/definition-root definition)]
                   [[:use-case id use-case-definition-schema root]
                    {:definition definition
                     :registry/id (:use-case-registry/id loaded)
                     :registry/root (:use-case-registry/root loaded)}])))
          (:use-cases loaded))))

(defn resolve-benchmark-manifest
  "Resolve a benchmark reference through the existing benchmark-manifest.v1
   validator and domain-separated root function. A manifest root alone is
   never treated as evidence that its benchmark definition is valid."
  [artifact reference]
  (let [validation (benchmark-manifest/validate-manifest artifact)
        id (:benchmark/id artifact)
        root (:benchmark-manifest/root artifact)
        identity {:ref/role :benchmark
                  :ref/id id
                  :ref/schema benchmark-manifest-schema
                  :ref/root root}]
    (when-not (:valid? validation)
      (throw (ex-info "Invalid benchmark manifest"
                      {:errors (:errors validation)})))
    (when-not (and (= :benchmark (:ref/role reference))
                   (= id (:ref/id reference))
                   (= benchmark-manifest-schema (:ref/schema reference))
                   (= root (:ref/root reference)))
      (throw (ex-info "Benchmark reference does not match its validated manifest"
                      {:expected identity
                       :actual (select-keys reference
                                            [:ref/role :ref/id :ref/schema :ref/root])})))
    (assoc identity
           :compatibility/status :passed
           :required-refs []
           :required-capabilities []
           :required-invariants #{}
           :enforced-invariants #{})))

(defn resolve-benchmark-outcome-policy
  "Resolve the existing application-owned outcome policy embedded in an exact
   validated benchmark manifest. The dependency makes that source manifest
   part of the resolved closure."
  [artifact reference]
  (let [validation (benchmark-manifest/validate-manifest artifact)
        id (:benchmark/id artifact)
        benchmark-root (:benchmark-manifest/root artifact)
        policy (:benchmark/outcome-policy artifact)
        body {:benchmark-manifest/root benchmark-root
              :benchmark/outcome-policy policy}
        root (hash-ref/sha256-ref
              (canonical/domain-hash :prf-manifest-benchmark-outcome-policy-v1 body))
        identity {:ref/role :outcome-policy
                  :ref/id id
                  :ref/schema benchmark-outcome-policy-schema
                  :ref/root root}]
    (when-not (:valid? validation)
      (throw (ex-info "Invalid benchmark manifest for outcome policy"
                      {:errors (:errors validation)})))
    (when-not (map? policy)
      (throw (ex-info "Benchmark manifest has no resolvable outcome policy"
                      {:benchmark/id id})))
    (when-not (= identity (select-keys reference
                                       [:ref/role :ref/id :ref/schema :ref/root]))
      (throw (ex-info "Outcome-policy reference does not match its benchmark policy"
                      {:expected identity
                       :actual (select-keys reference
                                            [:ref/role :ref/id :ref/schema :ref/root])})))
    (assoc identity
           :compatibility/status :passed
           :required-refs [{:ref/role :benchmark
                            :ref/id id
                            :ref/schema benchmark-manifest-schema
                            :ref/root benchmark-root}]
           :required-capabilities []
           :required-invariants #{}
           :enforced-invariants #{})))

(defn benchmark-artifacts
  "Build an exact benchmark artifact map from explicit rooted benchmark
   manifests supplied by the caller."
  [manifests]
  (when-not (and (vector? manifests) (every? map? manifests))
    (throw (ex-info "Benchmark manifests must be supplied as a vector of maps"
                    {:actual-type (type manifests)})))
  (let [entries (mapv (fn [artifact]
                        (let [validation (benchmark-manifest/validate-manifest artifact)]
                          (when-not (:valid? validation)
                            (throw (ex-info "Invalid benchmark manifest"
                                            {:errors (:errors validation)})))
                          (let [id (:benchmark/id artifact)
                                root (:benchmark-manifest/root artifact)
                                benchmark-key [:benchmark id benchmark-manifest-schema root]
                                benchmark-entry [benchmark-key artifact]
                                policy (:benchmark/outcome-policy artifact)]
                            (cond-> [benchmark-entry]
                              policy
                              (conj [[:outcome-policy id benchmark-outcome-policy-schema
                                      (hash-ref/sha256-ref
                                       (canonical/domain-hash
                                        :prf-manifest-benchmark-outcome-policy-v1
                                        {:benchmark-manifest/root root
                                         :benchmark/outcome-policy policy}))]
                                     artifact])))))
                      manifests)
        entries (vec (mapcat identity entries))
        result (into {} entries)]
    (when-not (= (count entries) (count result))
      (throw (ex-info "Duplicate benchmark artifact identity"
                      {:identities (mapv first entries)})))
    result))

(defn resolve-research-acceptance-policy
  "Resolve only the existing, validated researcher-ratification policy schema."
  [policy reference]
  (let [validation (ratification/validate-policy policy)
        id (:policy/id policy)
        root (:policy/root policy)
        identity {:ref/role :acceptance-policy
                  :ref/id id
                  :ref/schema research-acceptance-policy-schema
                  :ref/root root}]
    (when-not (empty? (:errors validation))
      (throw (ex-info "Invalid researcher ratification policy"
                      validation)))
    (when-not (and (= :acceptance-policy (:ref/role reference))
                   (= id (:ref/id reference))
                   (= research-acceptance-policy-schema (:ref/schema reference))
                   (= root (:ref/root reference)))
      (throw (ex-info "Acceptance-policy reference does not match its validated policy"
                      {:expected identity
                       :actual (select-keys reference
                                            [:ref/role :ref/id :ref/schema :ref/root])})))
    (assoc identity
           :compatibility/status :passed
           :required-refs []
           :required-capabilities []
           :required-invariants #{}
           :enforced-invariants #{})))

(defn research-acceptance-artifacts
  "Build an exact artifact map from validated researcher-ratification policies."
  [policies]
  (when-not (and (vector? policies) (every? map? policies))
    (throw (ex-info "Research acceptance policies must be a vector of maps"
                    {:actual-type (type policies)})))
  (let [entries (mapv (fn [policy]
                        (let [validation (ratification/validate-policy policy)]
                          (when-not (empty? (:errors validation))
                            (throw (ex-info "Invalid researcher ratification policy"
                                            validation)))
                          [[:acceptance-policy (:policy/id policy)
                            research-acceptance-policy-schema (:policy/root policy)]
                           policy]))
                      policies)
        result (into {} entries)]
    (when-not (= (count entries) (count result))
      (throw (ex-info "Duplicate researcher acceptance-policy identity"
                      {:identities (mapv first entries)})))
    result))

(defn resolve-conformance-environment
  "Resolve a hermetic environment receipt by recomputing its committed root.
   Runtime and source-revision fields remain informational per the existing
   conformance environment contract."
  [environment reference]
  (let [schema (:environment/schema-version environment)
        committed (:environment/committed environment)
        recomputed (when (and (map? committed)
                              (map? (:environment/informational environment)))
                     (conformance-environment/environment
                      (merge committed (:environment/informational environment))))
        content-root (:environment/root recomputed)
        root (when content-root (hash-ref/sha256-ref content-root))
        identity {:ref/role :environment
                  :ref/id conformance-environment-id
                  :ref/schema conformance-environment-schema
                  :ref/root root}]
    (when-not (and (= conformance-environment/environment-schema-version schema)
                   root
                   (= recomputed environment))
      (throw (ex-info "Invalid conformance environment receipt"
                      {:expected-schema conformance-environment/environment-schema-version
                       :actual-schema schema
                       :expected-root recomputed
                       :actual-root environment})))
    (when-not (= identity (select-keys reference [:ref/role :ref/id :ref/schema :ref/root]))
      (throw (ex-info "Environment reference does not match its recomputed receipt"
                      {:expected identity
                       :actual (select-keys reference
                                            [:ref/role :ref/id :ref/schema :ref/root])})))
    (assoc identity
           :compatibility/status :passed
           :required-refs []
           :required-capabilities []
           :required-invariants #{}
           :enforced-invariants #{})))

(defn conformance-environment-artifacts
  "Index explicit conformance environment receipts under their exact roots."
  [environments]
  (when-not (and (vector? environments) (every? map? environments))
    (throw (ex-info "Conformance environments must be supplied as a vector of maps"
                    {:actual-type (type environments)})))
  (let [entries
        (mapv (fn [environment]
                (let [recomputed (conformance-environment/environment
                                  (merge (:environment/committed environment)
                                         (:environment/informational environment)))
                      reference {:ref/role :environment
                                 :ref/id conformance-environment-id
                                 :ref/schema conformance-environment-schema
                                 :ref/root (hash-ref/sha256-ref
                                            (:environment/root recomputed))}]
                  (resolve-conformance-environment environment reference)
                  [[:environment conformance-environment-id
                    conformance-environment-schema (:ref/root reference)]
                   environment]))
              environments)
        result (into {} entries)]
    (when-not (= (count entries) (count result))
      (throw (ex-info "Duplicate conformance environment identity"
                      {:identities (mapv first entries)})))
    result))

(defn- risk-policy-reference-id [policy]
  (let [id (:risk-limit-policy/id policy)
        parsed (when (string? id) (keyword id))]
    (when-not (and (qualified-keyword? parsed)
                   (= id (str (namespace parsed) "/" (name parsed))))
      (throw (ex-info "Risk policy ID must be a namespaced identifier"
                      {:risk-limit-policy/id id})))
    parsed))

(defn resolve-risk-limit-economic-policy
  "Resolve a risk-limit-policy.v1 under the Manifest economic-policy role.
   The existing closed-schema validator and domain root remain authoritative."
  [policy reference]
  (let [verification (risk-policy/verify-root policy)
        id (risk-policy-reference-id policy)
        root (:risk-limit-policy/root policy)
        identity {:ref/role :economic-policy
                  :ref/id id
                  :ref/schema risk-limit-economic-policy-schema
                  :ref/root root}]
    (when-not (= :pass (:status verification))
      (throw (ex-info "Invalid risk-limit economic policy"
                      {:verification verification})))
    (when-not (= identity (select-keys reference
                                       [:ref/role :ref/id :ref/schema :ref/root]))
      (throw (ex-info "Economic-policy reference does not match its validated risk policy"
                      {:expected identity
                       :actual (select-keys reference
                                            [:ref/role :ref/id :ref/schema :ref/root])})))
    (assoc identity
           :compatibility/status :passed
           :required-refs []
           :required-capabilities []
           :required-invariants #{}
           :enforced-invariants #{})))

(defn risk-limit-economic-policy-artifacts
  "Index validated risk-limit policies under the Manifest economic-policy role."
  [policies]
  (when-not (and (vector? policies) (every? map? policies))
    (throw (ex-info "Economic policies must be supplied as a vector of maps"
                    {:actual-type (type policies)})))
  (let [entries (mapv (fn [policy]
                        (let [id (risk-policy-reference-id policy)
                              verification (risk-policy/verify-root policy)
                              root (:risk-limit-policy/root policy)]
                          (when-not (= :pass (:status verification))
                            (throw (ex-info "Invalid risk-limit economic policy"
                                            {:verification verification})))
                          [[:economic-policy id risk-limit-economic-policy-schema root]
                           policy]))
                      policies)
        result (into {} entries)]
    (when-not (= (count entries) (count result))
      (throw (ex-info "Duplicate economic-policy identity"
                      {:identities (mapv first entries)})))
    result))

(defn resolve-research-definition
  "Resolve a frozen research definition by reconstructing its source projection
   and freezing it again through the existing research-definition compiler."
  [frozen reference]
  (let [definition (:research-definition frozen)
        source (when (map? definition)
                 {:artifact/schema research-definition/source-schema
                  :research/id (:research/id definition)
                  :research/title (:research/title definition)
                  :research/question (:research/question definition)
                  :research/vary (:research/parameters definition)
                  :research/measures (:research/measures definition)
                  :research/hypotheses (:research/hypotheses definition)})
        recomputed (when source (research-definition/freeze-research source))
        id (:research/id definition)
        root (:research-definition/root recomputed)
        identity {:ref/role :research-definition
                  :ref/id id
                  :ref/schema research-definition-schema
                  :ref/root root}]
    (when-not (and (= definition (:research-definition recomputed))
                   (= root (:research-definition/root frozen)))
      (throw (ex-info "Frozen research definition does not match its recompiled identity"
                      {:expected-root root
                       :actual-root (:research-definition/root frozen)})))
    (when-not (= identity (select-keys reference
                                       [:ref/role :ref/id :ref/schema :ref/root]))
      (throw (ex-info "Research-definition reference does not match its recompiled source"
                      {:expected identity
                       :actual (select-keys reference
                                            [:ref/role :ref/id :ref/schema :ref/root])})))
    (assoc identity
           :compatibility/status :passed
           :required-refs []
           :required-capabilities []
           :required-invariants #{}
           :enforced-invariants #{})))

(defn research-definition-artifacts
  "Index explicit frozen research definitions after deterministic recompilation."
  [definitions]
  (when-not (and (vector? definitions) (every? map? definitions))
    (throw (ex-info "Frozen research definitions must be supplied as a vector of maps"
                    {:actual-type (type definitions)})))
  (let [entries
        (mapv (fn [frozen]
                (let [definition (:research-definition frozen)
                      source {:artifact/schema research-definition/source-schema
                              :research/id (:research/id definition)
                              :research/title (:research/title definition)
                              :research/question (:research/question definition)
                              :research/vary (:research/parameters definition)
                              :research/measures (:research/measures definition)
                              :research/hypotheses (:research/hypotheses definition)}
                      recomputed (research-definition/freeze-research source)
                      id (:research/id definition)
                      root (:research-definition/root recomputed)]
                  (when-not (and (= definition (:research-definition recomputed))
                                 (= root (:research-definition/root frozen)))
                    (throw (ex-info "Frozen research definition does not match its recompiled identity"
                                    {:expected-root root
                                     :actual-root (:research-definition/root frozen)})))
                  [[:research-definition id research-definition-schema root] frozen]))
              definitions)
        result (into {} entries)]
    (when-not (= (count entries) (count result))
      (throw (ex-info "Duplicate research-definition identity"
                      {:identities (mapv first entries)})))
    result))

(defn resolve-local-authority-policy
  "Resolve a local-authority-policy.v1/v2/v3 through PRF's closed validator and
   version-specific root function. This proves policy identity, not approval."
  [policy reference]
  (let [schema (:authority-policy/schema policy)
        manifest-schema (get local-authority-policy-schemas schema)
        root (when manifest-schema (authority-state/local-authority-policy-root policy))
        identity {:ref/role :authority-policy
                  :ref/id local-authority-policy-id
                  :ref/schema manifest-schema
                  :ref/root root}]
    (when-not manifest-schema
      (throw (ex-info "Unsupported local authority-policy schema"
                      {:authority-policy/schema schema})))
    (when-not (:valid? (authority-state/validate-local-authority-policy policy))
      (throw (ex-info "Invalid local authority policy"
                      (authority-state/validate-local-authority-policy policy))))
    (when-not (= identity (select-keys reference
                                       [:ref/role :ref/id :ref/schema :ref/root]))
      (throw (ex-info "Authority-policy reference does not match its validated artifact"
                      {:expected identity
                       :actual (select-keys reference
                                            [:ref/role :ref/id :ref/schema :ref/root])})))
    (assoc identity
           :compatibility/status :passed
           :required-refs []
           :required-capabilities []
           :required-invariants #{}
           :enforced-invariants #{})))

(defn local-authority-policy-artifacts
  "Index explicit validated local-authority policies by schema and content root."
  [policies]
  (when-not (and (vector? policies) (every? map? policies))
    (throw (ex-info "Authority policies must be supplied as a vector of maps"
                    {:actual-type (type policies)})))
  (let [entries (mapv (fn [policy]
                        (let [schema (:authority-policy/schema policy)
                              manifest-schema (get local-authority-policy-schemas schema)
                              root (when manifest-schema
                                     (authority-state/local-authority-policy-root policy))]
                          (when-not manifest-schema
                            (throw (ex-info "Unsupported local authority-policy schema"
                                            {:authority-policy/schema schema})))
                          (when-not (:valid? (authority-state/validate-local-authority-policy policy))
                            (throw (ex-info "Invalid local authority policy"
                                            (authority-state/validate-local-authority-policy policy))))
                          [[:authority-policy local-authority-policy-id manifest-schema root]
                           policy]))
                      policies)
        result (into {} entries)]
    (when-not (= (count entries) (count result))
      (throw (ex-info "Duplicate authority-policy identity"
                      {:identities (mapv first entries)})))
    result))

(defn resolve-evidence-policy
  "Resolve an evidence policy only if it is present in PRF's validated passive
   evidence-policy registry and its existing evidence-policy hash matches."
  [policy reference]
  (let [registry-check (passive-registries/validate-evidence-policy-registry)
        id (:id policy)
        registered (evidence-node/evidence-policy-entry id)
        root (when registered
               (hash-ref/sha256-ref (evidence-node/evidence-policy-hash id)))
        identity {:ref/role :evidence-policy
                  :ref/id id
                  :ref/schema evidence-policy-schema
                  :ref/root root}]
    (when-not (:valid? registry-check)
      (throw (ex-info "PRF evidence-policy registry is invalid"
                      {:errors (:errors registry-check)})))
    (when-not (= policy registered)
      (throw (ex-info "Evidence policy is not the exact registered entry"
                      {:policy/id id})))
    (when-not (= identity (select-keys reference
                                       [:ref/role :ref/id :ref/schema :ref/root]))
      (throw (ex-info "Evidence-policy reference does not match its registry entry"
                      {:expected identity
                       :actual (select-keys reference
                                            [:ref/role :ref/id :ref/schema :ref/root])})))
    (assoc identity
           :compatibility/status :passed
           :required-refs []
           :required-capabilities []
           :required-invariants #{}
           :enforced-invariants #{})))

(defn evidence-policy-artifacts
  "Index every validated registered evidence policy by exact policy hash."
  []
  (let [registry-check (passive-registries/validate-evidence-policy-registry)
        registry (evidence-node/evidence-policy-registry)]
    (when-not (:valid? registry-check)
      (throw (ex-info "PRF evidence-policy registry is invalid"
                      {:errors (:errors registry-check)})))
    (into {}
          (map (fn [policy]
                 (let [id (:id policy)
                       root (hash-ref/sha256-ref (evidence-node/evidence-policy-hash id))]
                   [[:evidence-policy id evidence-policy-schema root] policy])))
          (:evidence-policies registry))))

(defn resolve-requirement-mapping
  "Resolve a versioned source snapshot and exact PRF reference mapping.

   This validates committed content and dependency identities only. It does
   not authenticate the issuer/source or establish legal compliance."
  [mapping reference]
  (requirement-mapping/resolve-mapping mapping reference))

(defn requirement-mapping-artifacts
  "Index explicit prf/requirement-mapping.v1 artifacts by their recomputed
   identities. Every mapped PRF reference is later resolved as a dependency."
  [mappings]
  (when-not (and (vector? mappings) (every? map? mappings))
    (throw (ex-info "Requirement mappings must be supplied as a vector"
                    {:actual-type (type mappings)})))
  (let [entries (mapv (fn [mapping]
                        (let [reference (requirement-mapping/reference mapping)]
                          [[(:ref/role reference) (:ref/id reference)
                            (:ref/schema reference) (:ref/root reference)]
                           mapping]))
                      mappings)
        result (into {} entries)]
    (when-not (= (count entries) (count result))
      (throw (ex-info "Duplicate requirement-mapping identity"
                      {:identities (mapv first entries)})))
    result))

(def resolvers
  "Resolver registrations for artifact types whose loaders are fixed and
   repository-owned. Caller-supplied artifact-specific resolvers can extend
   this map without changing Manifest V1."
  {[:concept-catalogue foundation-catalogue-schema]
   resolve-foundation-catalogue
   [:concept concept-definition-schema]
   resolve-concept-definition
   [:use-case use-case-definition-schema]
   resolve-use-case-definition
   [:capability capability-descriptor-schema]
   resolve-capability-descriptor
   [:composition composition-plan-schema]
   resolve-composition-plan
   [:invariant-policy composition-invariant-policy-schema]
   resolve-composition-invariant-policy
   [:benchmark benchmark-manifest-schema]
   resolve-benchmark-manifest
   [:outcome-policy benchmark-outcome-policy-schema]
   resolve-benchmark-outcome-policy
   [:acceptance-policy research-acceptance-policy-schema]
   resolve-research-acceptance-policy
   [:environment conformance-environment-schema]
   resolve-conformance-environment
   [:economic-policy risk-limit-economic-policy-schema]
   resolve-risk-limit-economic-policy
   [:research-definition research-definition-schema]
   resolve-research-definition
   [:authority-policy :prf/local-authority-policy.v1]
   resolve-local-authority-policy
   [:authority-policy :prf/local-authority-policy.v2]
   resolve-local-authority-policy
   [:authority-policy :prf/local-authority-policy.v3]
   resolve-local-authority-policy
   [:evidence-policy evidence-policy-schema]
   resolve-evidence-policy
   [:requirement-mapping requirement-mapping-schema]
   resolve-requirement-mapping
   :manifest/composition-check composition-check})

(defn foundation-catalogue-artifacts
  "Return the exact artifact map expected by resolve-manifest for a manifest
   that references the pinned foundation concept catalogue."
  []
  (let [catalogue (load-foundation-catalogue)
        key [:concept-catalogue foundation-catalogue-id foundation-catalogue-schema
             (:concept-bundle-catalogue/root catalogue)]]
    {key catalogue}))
