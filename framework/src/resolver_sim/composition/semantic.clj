(ns resolver-sim.composition.semantic
  "semantic-composition.v1 — authoritative semantic composition derived from
   canonical capability resolution.

   This namespace constructs semantic composition exclusively from resolved
   capability facts. A caller must NOT be able to supply arbitrary:
   - resolution-root;
   - provider package roots;
   - capability descriptors;
   - action modules;
   - state modules;
   - invariant modules.

   The production constructor accepts only:
   - :profile                — semantic profile keyword (e.g. :production-governed)
   - :requested-capabilities  — seq of [kind id] capability references
   - :policy-inputs         — canonical policy inputs (schemas, effect schemas)

   and a canonical extension-map (the registry snapshot). Everything else is
   derived internally: dependency closure, selected capabilities, selected
   provider package roots, action/state/invariant modules, and policy bindings.

   Canonical root domain tag:
     \"SEMANTIC_COMPOSITION_V1\""
  (:require
   [resolver-sim.extensions.resolution :as resolution]
   [resolver-sim.hash.canonical :as hc]))

;; ── canonical root domain ─────────────────────────────────────────────

(def composition-domain-tag
  "Semantic composition root domain tag."
  "SEMANTIC_COMPOSITION_V1")

(def ^:private semantic-composition-version 1)

;; ── generic capability-contributed modules ────────────────────────────

(defn expand-modules
  "Expand set-valued module entries into their members; pass other entries
   through. Returns a flat vector of distinct keys."
  [modules]
  (->> modules
       (mapcat (fn [m] (if (set? m) m [m])))
       distinct
       (sort-by hc/canonical-bytes-hex)
       vec))

(defn- module-identity?
  [value]
  (or (keyword? value)
      (string? value)
      (and (vector? value)
           (seq value)
           (every? #(or (keyword? %) (string? %)) value))))

(defn- modules-for
  [resolution module-kind]
  (->> (:extensions/capabilities resolution)
       vals
       (mapcat #(get-in % [:semantic-composition/modules module-kind] []))
       distinct
       (sort-by hc/canonical-bytes-hex)
       vec))

(defn- policy-bindings-for
  [resolution]
  (let [schema-roots (:extensions/schema-roots resolution)
        declarations (for [capability (vals (:extensions/capabilities resolution))
                           [policy-key schema-id]
                           (:semantic-composition/policy-schema-refs capability)]
                       [policy-key schema-id (get schema-roots schema-id)])
        grouped (group-by first declarations)]
    {:bindings (into {}
                     (keep (fn [[policy-key entries]]
                             (let [roots (set (map #(nth % 2) entries))]
                               (when (and (= 1 (count roots))
                                          (string? (first roots)))
                                 [policy-key (first roots)]))))
                     grouped)
     :violations (into []
                       (keep (fn [[policy-key entries]]
                               (when (or (> (count (set (map second entries))) 1)
                                         (some nil? (map #(nth % 2) entries)))
                                 {:violation/id :composition/error-ambiguous-policy-binding
                                  :details {:policy-key policy-key}})))
                       grouped)}))

(defn validate-modules
  "Validate the generic module vectors materialized from selected capability
   declarations. Capability selection and module provenance are already bound
   by the rooted resolution; this function checks only the portable shape."
  [_selected action-modules state-modules invariant-modules]
  (into []
        (keep (fn [[module-kind modules]]
                (when-not (and (vector? modules)
                               (= (count modules) (count (distinct modules)))
                               (every? module-identity? modules))
                  {:violation/id :composition/error-invalid-module-vector
                   :details {:module-kind module-kind :modules modules}})))
        [[:actions action-modules]
         [:state-regions state-modules]
         [:invariants invariant-modules]]))

;; ── authoritative constructor ──────────────────────────────────────────

(defn- build-canonical-snapshot
  "Run resolve-requested and build a validated dependency closure.
   Returns [:ok resolution] or [:error violations]."
  [extension-map requested-capabilities opts]
  (let [result (resolution/resolve-requested extension-map requested-capabilities opts)]
    (if (:valid? result)
      [:ok (:resolution result)]
      [:error (:violations result)])))

(defn- selected-capability-keys
  "Set of [kind id] keys from a resolution snapshot's capabilities."
  [resolution]
  (set (map (fn [[k _v]] k) (:extensions/capabilities resolution))))

(defn- provider-package-roots
  "Derive the set of provider package roots from the resolution snapshot."
  [resolution]
  (into #{} (map :package-root)
        (vals (:extensions/packages resolution))))

(defn- committed-capabilities
  "Project resolved capabilities to their committed identity form."
  [resolution]
  (:extensions/capabilities resolution))

(defn- committed-dependencies
  "Project resolved dependency edges."
  [resolution]
  (:extensions/dependencies resolution))

(defn- committed-packages
  "Project resolved provider packages."
  [resolution]
  (:extensions/packages resolution))

(defn- composition-root-from-portable-body
  "Derive a semantic-composition root from the exact portable identity
   projection. This is shared by the trusted constructor and the untrusted
   portable-material verifier so they cannot drift."
  [body]
  (hc/domain-hash composition-domain-tag
                  (hc/project-canonical-safe
                   (dissoc body :semantic-composition/root))))

(defn- compose-root
  "Compute the canonical composition root from all committed fields."
  [base]
  (assoc base :semantic-composition/root
         (composition-root-from-portable-body base)))

(defrecord SemanticComposition
           [profile
            requested-capabilities
            resolution-root
            packages
            capabilities
            dependencies
            selected-capabilities
            provider-package-roots
            action-modules
            state-modules
            invariant-modules
            policy-bindings
            composed-root])

(defn compose-authoritative
  "Authoritative production constructor for semantic-composition.v1.

   Accepts ONLY semantic inputs:
   - profile:               semantic profile keyword (e.g. :production-governed or :development)
   - requested-capabilities: seq of [capability-kind capability-id] vectors
   - opts:                  canonical options passed through to resolution
                            (:runtime-profile, :sealed?, :schemas, :effect-schemas)
   - extension-map:         canonical extension registry snapshot (REQUIRED)

   Derives ALL resolved facts internally via canonical capability resolution.
   A caller must NOT supply resolution-root, provider package roots, capability
   descriptors, action modules, state modules, or invariant modules.

   Physical-package availability rule:
   - physical package absent + plain composition -> valid
   - physical package absent + force-auth capability requested -> fail closed
     with :composition/error-requested-capability-unavailable"
  ([profile requested-capabilities opts extension-map]
   (let [normalised-requested (vec (map (fn [[k id]] [k id]) requested-capabilities))
         resolution-result (build-canonical-snapshot extension-map normalised-requested opts)]
     (if (= :ok (first resolution-result))
       (let [resolution (second resolution-result)
             selected (selected-capability-keys resolution)
             action-modules (modules-for resolution :actions)
             state-modules (modules-for resolution :state-regions)
             invariant-modules (modules-for resolution :invariants)
             module-violations (validate-modules selected action-modules state-modules invariant-modules)
             {:keys [bindings violations]} (policy-bindings-for resolution)
             policy-binding-violations violations]
         (if (or (seq module-violations) (seq policy-binding-violations))
           {:valid? false
            :violations (into module-violations policy-binding-violations)}
           (let [policy-binding bindings
                 composition (->SemanticComposition
                              profile
                              normalised-requested
                              (:extensions/resolution-root resolution)
                              (committed-packages resolution)
                              (committed-capabilities resolution)
                              (committed-dependencies resolution)
                              selected
                              (provider-package-roots resolution)
                              action-modules
                              state-modules
                              invariant-modules
                              policy-binding
                              nil)
                 root (-> {:semantic-composition/version semantic-composition-version
                           :semantic-composition/profile profile
                           :semantic-composition/requested-capabilities normalised-requested
                           :semantic-composition/resolution-root (:extensions/resolution-root resolution)
                           :semantic-composition/packages (committed-packages resolution)
                           :semantic-composition/capabilities (committed-capabilities resolution)
                           :semantic-composition/dependencies (committed-dependencies resolution)
                           :semantic-composition/selected-capabilities selected
                           :semantic-composition/provider-package-roots (provider-package-roots resolution)
                           :semantic-composition/action-modules action-modules
                           :semantic-composition/state-modules state-modules
                           :semantic-composition/invariant-modules invariant-modules
                           :semantic-composition/policy-bindings policy-binding}
                          (compose-root))
                 final-composition (assoc composition :composed-root (:semantic-composition/root root))]
             {:valid? true
              :composition (-> final-composition
                               (assoc :root (:semantic-composition/root root))
                               (assoc :resolution resolution))})))
       (let [violations (second resolution-result)]
         {:valid? false
          :violations violations})))))

;; ── query interface ────────────────────────────────────────────────────

(defn validate
  "Validate a semantic-composition.v1 map.
   Returns {:valid? bool :errors [...]}."
  [composition]
  (let [errors (atom [])
        report! (fn [& msgs] (swap! errors #(into % msgs)))]
    (when-not (map? composition)
      (report! "semantic-composition must be a map"))
    (when (map? composition)
      (when-not (= semantic-composition-version
                   (:semantic-composition/version composition))
        (report! (str "semantic-composition/version must be "
                      semantic-composition-version
                      ", got " (pr-str (:semantic-composition/version composition)))))
      (when-not (contains? composition :semantic-composition/root)
        (report! "semantic-composition/root missing"))
      (when-not (contains? composition :selected-capabilities)
        (report! "selected-capabilities missing"))
      (when-not (contains? composition :action-modules)
        (report! "action-modules missing"))
      (when-not (contains? composition :state-modules)
        (report! "state-modules missing"))
      (when-not (contains? composition :invariant-modules)
        (report! "invariant-modules missing"))
      (let [violations
            (validate-modules (:selected-capabilities composition)
                              (:action-modules composition)
                              (:state-modules composition)
                              (:invariant-modules composition))]
        (when (seq violations)
          (report! "module violations" (pr-str violations)))))
    {:valid? (empty? @errors) :errors (vec @errors)}))

(defn selected-capability?
  "True when the named [kind id] capability is in this composition's selected set."
  [composition capability-key]
  (contains? (:selected-capabilities composition) capability-key))

(defn active-regions
  "Set of live state-region keys for this composition."
  [composition]
  (set (:state-modules composition)))

(defn active-actions
  "Vector of active action module keys for this composition."
  [composition]
  (:action-modules composition))

(defn active-invariants
  "Set of active invariant module keys for this composition. Returned as a
   set so membership predicates read as value containment, not vector index
   containment."
  [composition]
  (set (:invariant-modules composition)))

(defn allows-action?
  "True when the action module key is in this composition's active actions."
  [composition action-key]
  (let [actions (set (:action-modules composition))]
    (contains? actions action-key)))

(defn resolution-root
  "The content-addressed resolution root committed by this composition."
  [composition]
  (:resolution-root composition))

(defn composition-root
  "The content-addressed semantic-composition root."
  [composition]
  (:root composition))

(def ^:private portable-keys
  #{:semantic-composition/version :semantic-composition/profile
    :semantic-composition/requested-capabilities :semantic-composition/resolution-root
    :semantic-composition/packages :semantic-composition/capabilities
    :semantic-composition/dependencies :semantic-composition/selected-capabilities
    :semantic-composition/provider-package-roots :semantic-composition/action-modules
    :semantic-composition/state-modules :semantic-composition/invariant-modules
    :semantic-composition/policy-bindings :semantic-composition/root})

(defn portable-body
  "Return the exact canonical semantic-composition body suitable for persistence."
  [composition]
  {:semantic-composition/version semantic-composition-version
   :semantic-composition/profile (:profile composition)
   :semantic-composition/requested-capabilities (:requested-capabilities composition)
   :semantic-composition/resolution-root (:resolution-root composition)
   :semantic-composition/packages (:packages composition)
   :semantic-composition/capabilities (:capabilities composition)
   :semantic-composition/dependencies (:dependencies composition)
   :semantic-composition/selected-capabilities (:selected-capabilities composition)
   :semantic-composition/provider-package-roots (:provider-package-roots composition)
   :semantic-composition/action-modules (:action-modules composition)
   :semantic-composition/state-modules (:state-modules composition)
   :semantic-composition/invariant-modules (:invariant-modules composition)
   :semantic-composition/policy-bindings (:policy-bindings composition)
   :semantic-composition/root (composition-root composition)})

(defn- portable-capability-key?
  [value]
  (and (vector? value)
       (= 2 (count value))
       (every? keyword? value)))

(defn- distinct-vector?
  [value]
  (and (vector? value) (= (count value) (count (distinct value)))))

(defn- portable-structure-errors
  "Return errors detectable from the persisted material alone. In particular,
   this does not re-resolve capabilities or consult an extension registry: a
   frozen portable body must be a complete closed-form materialization."
  [body]
  (let [requested (:semantic-composition/requested-capabilities body)
        selected (:semantic-composition/selected-capabilities body)
        packages (:semantic-composition/packages body)
        capabilities (:semantic-composition/capabilities body)
        dependencies (:semantic-composition/dependencies body)
        provider-roots (:semantic-composition/provider-package-roots body)
        actions (:semantic-composition/action-modules body)
        states (:semantic-composition/state-modules body)
        invariants (:semantic-composition/invariant-modules body)
        policy-bindings (:semantic-composition/policy-bindings body)
        package-roots (when (map? packages)
                        (into #{} (keep :package-root) (vals packages)))
        selected-keys (when (set? selected) selected)
        module-violations (when (and (set? selected) (vector? actions)
                                     (vector? states) (vector? invariants))
                            (validate-modules selected actions states invariants))]
    (cond-> []
      (not (keyword? (:semantic-composition/profile body)))
      (conj :semantic-composition/invalid-profile)
      (not (string? (:semantic-composition/resolution-root body)))
      (conj :semantic-composition/invalid-resolution-root)
      (not (and (distinct-vector? requested)
                (every? portable-capability-key? requested)))
      (conj :semantic-composition/invalid-requested-capabilities)
      (not (set? selected))
      (conj :semantic-composition/invalid-selected-capabilities)
      (and (set? selected) (not (every? portable-capability-key? selected)))
      (conj :semantic-composition/invalid-selected-capability)
      (not (map? packages))
      (conj :semantic-composition/invalid-packages)
      (and (map? packages)
           (not (every? (fn [[id package]]
                          (and (keyword? id)
                               (map? package)
                               (= id (:package/id package))
                               (string? (:package/version package))
                               (string? (:package-root package))
                               (contains? package :sealed)))
                        packages)))
      (conj :semantic-composition/invalid-package-entry)
      (not (map? capabilities))
      (conj :semantic-composition/invalid-capabilities)
      (and (map? capabilities)
           (not (every? (fn [[key descriptor]]
                          (and (portable-capability-key? key)
                               (map? descriptor)
                               (= key [(:capability/kind descriptor)
                                       (:capability/id descriptor)])))
                        capabilities)))
      (conj :semantic-composition/invalid-capability-entry)
      (and (set? selected-keys) (map? capabilities)
           (not= selected-keys (set (keys capabilities))))
      (conj :semantic-composition/selected-capability-mismatch)
      (and (set? selected-keys)
           (not (every? selected-keys requested)))
      (conj :semantic-composition/requested-capability-missing)
      (not (and (vector? dependencies)
                (every? (fn [edge]
                          (and (map? edge)
                               (portable-capability-key? (:from edge))
                               (portable-capability-key? (:to edge))))
                        dependencies)))
      (conj :semantic-composition/invalid-dependencies)
      (and (vector? dependencies) (set? selected-keys)
           (not (every? #(and (selected-keys (:from %))
                              (selected-keys (:to %)))
                        dependencies)))
      (conj :semantic-composition/dependency-capability-mismatch)
      (not (set? provider-roots))
      (conj :semantic-composition/invalid-provider-package-roots)
      (and (set? provider-roots) (not (every? string? provider-roots)))
      (conj :semantic-composition/invalid-provider-package-root)
      (and package-roots (set? provider-roots) (not= package-roots provider-roots))
      (conj :semantic-composition/provider-package-root-mismatch)
      (not (and (vector? actions) (vector? states) (vector? invariants)))
      (conj :semantic-composition/invalid-module-entry)
      (not (map? policy-bindings))
      (conj :semantic-composition/invalid-policy-bindings)
      (seq module-violations)
      (conj :semantic-composition/module-consistency-failure))))

(defn verify-portable!
  "Verify untrusted persisted composition material and return its canonical body.

   This is the deserialization trust boundary for semantic-composition.v1. It
   validates a closed shape and closed form using only `body`, then recomputes
   the root over the exact constructor projection. It never performs extension
   lookup, provider re-resolution, or ambient recovery."
  [body]
  (when-not (and (map? body) (= portable-keys (set (keys body))))
    (throw (ex-info "Portable semantic composition has invalid shape"
                    {:error :semantic-composition/invalid-portable-shape})))
  (when-not (= semantic-composition-version (:semantic-composition/version body))
    (throw (ex-info "Portable semantic composition has unsupported version"
                    {:error :semantic-composition/unsupported-version})))
  (when-let [errors (seq (portable-structure-errors body))]
    (throw (ex-info "Portable semantic composition has invalid closed form"
                    {:error :semantic-composition/invalid-portable-material
                     :errors (vec errors)})))
  (let [root (composition-root-from-portable-body body)]
    (when-not (= root (:semantic-composition/root body))
      (throw (ex-info "Portable semantic composition root mismatch"
                      {:error :semantic-composition/root-mismatch
                       :declared (:semantic-composition/root body) :computed root})))
    body))

(defn verify-resolution-binding!
  "Verify that a portable semantic composition is the materialization of its
   verified extension resolution. A matching resolution-root string alone is
   insufficient: module and policy selections must also be derived from the
   rooted capability declarations."
  [composition portable-resolution]
  (let [body (if (contains? composition :semantic-composition/profile)
               (let [body (select-keys composition portable-keys)]
                 (verify-portable! body))
               (verify-portable! (portable-body composition)))
        aliases {:profile :semantic-composition/profile
                 :requested-capabilities :semantic-composition/requested-capabilities
                 :resolution-root :semantic-composition/resolution-root
                 :packages :semantic-composition/packages
                 :capabilities :semantic-composition/capabilities
                 :dependencies :semantic-composition/dependencies
                 :selected-capabilities :semantic-composition/selected-capabilities
                 :provider-package-roots :semantic-composition/provider-package-roots
                 :action-modules :semantic-composition/action-modules
                 :state-modules :semantic-composition/state-modules
                 :invariant-modules :semantic-composition/invariant-modules
                 :policy-bindings :semantic-composition/policy-bindings
                 :root :semantic-composition/root}
        _ (doseq [[field portable-field] aliases
                  :when (contains? composition field)]
            (when-not (= (get composition field) (get body portable-field))
              (throw (ex-info "Runtime composition fields differ from portable identity"
                              {:error :semantic-composition/runtime-portable-mismatch
                               :field field}))))
        resolved (resolution/verify-portable! portable-resolution)
        selected (selected-capability-keys resolved)
        {:keys [bindings violations]} (policy-bindings-for resolved)
        requested (:semantic-composition/requested-capabilities body)
        reachable (loop [pending (vec requested)
                         seen #{}]
                    (if-let [capability (first pending)]
                      (let [pending (subvec pending 1)]
                        (if (or (contains? seen capability)
                                (not (contains? selected capability)))
                          (recur pending seen)
                          (let [dependencies
                                (into [] (keep (fn [{:keys [from to]}]
                                                 (when (and (= from capability)
                                                            (contains? selected to))
                                                   to)))
                                      (:extensions/dependencies resolved))]
                            (recur (into pending dependencies)
                                   (conj seen capability)))))
                      seen))
        expected
        {:semantic-composition/resolution-root
         (:extensions/resolution-root resolved)
         :semantic-composition/packages (committed-packages resolved)
         :semantic-composition/capabilities (committed-capabilities resolved)
         :semantic-composition/dependencies (committed-dependencies resolved)
         :semantic-composition/selected-capabilities selected
         :semantic-composition/provider-package-roots (provider-package-roots resolved)
         :semantic-composition/action-modules (modules-for resolved :actions)
         :semantic-composition/state-modules (modules-for resolved :state-regions)
         :semantic-composition/invariant-modules (modules-for resolved :invariants)
         :semantic-composition/policy-bindings bindings}
        mismatches (into [] (keep (fn [[field value]]
                                    (when (not= value (get body field)) field)))
                         expected)]
    (when (seq violations)
      (throw (ex-info "Resolved capability declarations have invalid composition policy bindings"
                      {:error :semantic-composition/invalid-resolution-policy-bindings
                       :violations violations})))
    (when-not (= selected reachable)
      (throw (ex-info "Composition selection is not the dependency closure of its requests"
                      {:error :semantic-composition/requested-capability-closure-mismatch
                       :requested (set requested)
                       :reachable reachable
                       :selected selected})))
    (when (seq mismatches)
      (throw (ex-info "Semantic composition does not match its rooted capability resolution"
                      {:error :semantic-composition/resolution-binding-mismatch
                       :fields mismatches})))
    composition))

(defn- build*
  "Unchecked constructor backing build. Normalizes module descriptors,
   derives the composition root over the canonical-safe projection of the
   input, and returns a SemanticComposition satisfying validate."
  [{:semantic-composition/keys [profile capabilities action-modules
                                state-region-modules invariant-modules
                                policy-bindings resolution-root]
    :or {capabilities [] action-modules [] state-region-modules []
         invariant-modules [] policy-bindings {}}}]
  (let [selected (set capabilities)
        actions (expand-modules action-modules)
        state-regions-selected (expand-modules state-region-modules)
        state-mods state-regions-selected
        invariants (expand-modules invariant-modules)
        base {:semantic-composition/version semantic-composition-version
              :semantic-composition/profile profile
              :semantic-composition/capabilities (vec selected)
              :semantic-composition/action-modules actions
              :semantic-composition/state-region-modules state-regions-selected
              :semantic-composition/invariant-modules invariants
              :semantic-composition/policy-bindings policy-bindings
              :semantic-composition/resolution-root resolution-root}
        root (str "sha256:"
                  (hc/domain-hash composition-domain-tag
                                  (hc/project-canonical-safe base)))]
    (-> (->SemanticComposition
         profile [] resolution-root nil nil nil selected nil
         actions state-mods invariants
         policy-bindings
         root)
        ;; validate reads these keys directly off the composition value.
        (assoc :root root
               :semantic-composition/root root
               :semantic-composition/version semantic-composition-version))))

(defn build
  "Unchecked constructor for test fixtures and explicitly identified
   local compositions. Accepts a map with :semantic-composition/ keys:
     :schema, :version, :protocol, :profile,
     :capabilities            — seq of [kind id] capability selectors
     :action-modules          — module descriptors (sets expand to members)
     :state-region-modules    — module descriptors (sets expand to members)
     :invariant-modules       — module descriptors (sets expand to members)
     :policy-bindings         — policy binding map
     :resolution-root         — declared resolution provenance root
   NOT for authoritative production use — compose-authoritative is the
   production constructor and derives everything from canonical capability
   resolution. The returned composition satisfies validate."
  [{:semantic-composition/keys [version] :as m}]
  (when-not (= 1 version)
    (throw (ex-info "semantic-composition/version must be 1"
                    {:got version})))
  (build* m))

(defn state-regions-selected?
  "True when a composition selects every region in the supplied module.
   Region identities are declared by the owning capability, not by core."
  [composition region-keys]
  (let [active (set (:state-modules composition))]
    (and (map? composition)
         (seq region-keys)
         (every? active region-keys))))

(defn state-region-invalidation
  "Report present, capability-owned state regions that are absent from the
   composition's selected state modules. The owning extension supplies the
   region identities; core applies the same check to any module."
  [composition world region-keys]
  (let [active (set (:state-modules composition))
        present (filter #(contains? world %) region-keys)]
    (mapv (fn [key]
            {:violation/id :composition/error-unselected-state-region
             :state-key key})
          (remove active present))))

;; ── legacy unchecked constructor (test-only) ──────────────────────────


