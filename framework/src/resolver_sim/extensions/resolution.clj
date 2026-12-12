(ns resolver-sim.extensions.resolution
  "Frozen extension resolution: builds the immutable resolution snapshot for a
   set of requested capabilities against an extension-map.

   Per ADR-0005 the snapshot contains the complete transitive dependency graph
   (not only directly requested capabilities), schema roots, effect schema
   roots validated against the canonical effect schema registry, and the
   runtime profile, closed by a content-addressed
   :extensions/resolution-root.

   The resolver fails on: missing capabilities, missing (non-optional)
   dependencies, dependency cycles, ambiguous providers (including transitive),
   incompatible contract versions, unsealed or source-pinned transitive
   dependencies in a sealed run, multiple roots for the same supposedly exact
   dependency (deduplicated per capability), unresolved schema references, and
   unknown effect-schema ids."
  (:require [resolver-sim.extensions.manifest :as em]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.economics.effects :as effects]))

(def ^:const resolution-version 2)

(def ^:const resolution-domain-tag
  "EXTENSION_RESOLUTION_V2")

;; ── helpers ───────────────────────────────────────────────────────────────

(defn- normalize-request
  [r]
  (when (and (vector? r)
             (= 2 (count r))
             (keyword? (nth r 0))
             (keyword? (nth r 1)))
    (vec r)))

(defn- dependency-specs
  "Dependency edges of a resolved registry entry:
   [{:to [kind id] :requirement <map-or-nil> :optional <boolean>} ...]."
  [entry]
  (mapv (fn [d]
          {:to [(get d :capability/kind) (get d :capability/id)]
           :requirement (:requirement d)
           :optional (:optional d false)})
        (:declared-dependencies (:capability entry) [])))

(defn- closure
  "Breadth-first transitive closure over the extension-map.
   Returns {:nodes {key entry} :edges [{:from key :to key :requirement map}]}."
  [extension-map roots]
  (loop [queue (vec roots)
         seen #{}
         nodes {}
         edges []]
    (if-let [k (first queue)]
      (let [rest-q (subvec queue 1)]
        (if (or (nil? (get extension-map k)) (contains? seen k))
          (recur rest-q seen nodes edges)
          (let [deps (dependency-specs (get extension-map k))
                seen' (conj seen k)
                nodes' (assoc nodes k (get extension-map k))
                queue' (into rest-q (remove seen' (map :to deps)))
                edges' (into edges (map (fn [d] (assoc d :from k)) deps))]
            (recur queue' seen' nodes' edges'))))
      {:nodes nodes :edges edges})))

(defn- find-cycle
  "Find a dependency cycle in the node graph; return the cycle path vector
   (e.g. [a b a]) or nil."
  [nodes]
  (let [adj (into {} (map (fn [[k entry]] [k (mapv :to (dependency-specs entry))]))
                  nodes)]
    (letfn [(dfs-from [start]
              (loop [stack [[start]]]
                (when (seq stack)
                  (let [path (peek stack)
                        rest-stack (pop stack)
                        node (peek path)
                        neighbors (adj node)]
                    (if (some #{start} neighbors)
                      (conj path start)
                      (let [nexts (remove (set path) neighbors)]
                        (if (seq nexts)
                          (recur (into rest-stack (map (fn [n] (conj path n))) nexts))
                          (recur rest-stack))))))))]
      (when-let [cycle (some (fn [start] (dfs-from start)) (keys adj))]
        (vec cycle)))))

(defn- requirement-satisfied?
  [requirement capability]
  (let [req-version (:capability/version requirement)
        req-contract (:capability/contract-version requirement)
        req-profile (:capability/profile requirement)]
    (and (or (nil? req-version) (= req-version (:capability/version capability)))
         (or (nil? req-contract) (= req-contract (:capability/contract-version capability)))
         (or (nil? req-profile) (= req-profile (:capability/profile capability))))))

(defn- schema-refs-of
  "Schema ids referenced by a resolved registry entry."
  [entry]
  (let [cap (:capability entry)]
    (concat
     (keep #(get cap %) [:input-schema :output-schema :verification/contract])
     (vals (:semantic-composition/policy-schema-refs cap)))))

(defn- provider-roots
  [entry]
  (vec (sort (map :package-root (:providers entry)))))

(defn- capability-providers
  "Map each resolved capability key to its provider package records, enabling
   the composition to prove which package/component root provides each capability
   and each dependency edge's resolved provider identity."
  [entry]
  {:providers (vec (sort-by :package-root
                            (map (fn [p]
                                   {:package/id (:package/id p)
                                    :package/version (:package/version p)
                                    :package-root (:package-root p)
                                    :sealed (:sealed p)})
                                 (:providers entry []))))})

(defn- enriched-dependency
  "Add resolved provider package/component roots to a dependency edge so the
   composition can prove, per edge, the consumer capability identity, declared
   requirement, and resolved provider package root."
  [edge nodes]
  (let [to-entry (get nodes (:to edge))]
    (if (nil? to-entry)
      edge
      (assoc edge :provider-package-roots (provider-roots to-entry)))))

(defn- dependency-cycle?
  [capabilities dependencies]
  (let [outgoing (group-by :from dependencies)]
    (boolean
     (some (fn [start]
             (loop [pending (mapv :to (get outgoing start))
                    seen #{}]
               (if-let [node (peek pending)]
                 (let [pending (pop pending)]
                   (cond
                     (= start node) true
                     (or (contains? seen node)
                         (not (contains? capabilities node)))
                     (recur pending seen)
                     :else
                     (recur (into pending (map :to (get outgoing node)))
                            (conj seen node))))
                 false)))
           (keys capabilities)))))

(defn- dependency-requirement-satisfied?
  [requirement capability]
  (and (or (nil? (:capability/version requirement))
           (= (:capability/version requirement)
              (:capability/version capability)))
       (or (nil? (:capability/contract-version requirement))
           (= (:capability/contract-version requirement)
              (:capability/contract-version capability)))
       (or (nil? (:capability/profile requirement))
           (= (:capability/profile requirement)
              (:capability/profile capability)))))

;; ── snapshot builder ──────────────────────────────────────────────────────

(defn- build-snapshot
  [nodes edges runtime-profile schemas effect-schemas]
  (let [packages (reduce (fn [acc [_ entry]]
                           (reduce (fn [acc' p]
                                     (assoc acc' (:package/id p)
                                            {:package/id (:package/id p)
                                             :package/version (:package/version p)
                                             :package-root (:package-root p)
                                             :package-projection (:package-projection p)
                                             :sealed (:sealed p)}))
                                   acc
                                   (:providers entry)))
                         {}
                         nodes)
         ;; capabilities are committed as their hashable projections
         ;; (entrypoints are symbols in manifests; the projection normalises
         ;; them to strings for the canonical encoder)
        capabilities (into {} (map (fn [[k entry]]
                                     [k (em/capability-projection (:capability entry))])
                                   nodes))
         ;; capability-provider bindings: proves which package provides each
         ;; resolved capability (provider package/component root per capability)
        provider-bindings (into {} (map (fn [[k entry]]
                                          [k (capability-providers entry)])
                                        nodes))
        dependencies (mapv #(enriched-dependency % nodes) edges)
        used-schema-ids (into (sorted-set) (mapcat schema-refs-of) (vals nodes))
        schema-roots (into {}
                           (keep (fn [id]
                                   (when (contains? schemas id)
                                     [id (get schemas id)])))
                           used-schema-ids)
        base {:extensions/resolution-version resolution-version
              :extensions/packages packages
              :extensions/capabilities capabilities
              :extensions/capability-providers provider-bindings
              :extensions/dependencies dependencies
              :extensions/schema-roots schema-roots
              :extensions/effect-schema-roots effect-schemas
              :extensions/runtime-profile runtime-profile}
        root (hc/domain-hash resolution-domain-tag base)]
    (assoc base :extensions/resolution-root root)))

;; ── public API ────────────────────────────────────────────────────────────

(defn resolve-requested
  "Resolve requested capability references against an extension-map.

   Requested is a seq of [capability-kind capability-id] vectors.

   Options:
     :runtime-profile — runtime profile map committed into the snapshot
     :sealed?         — require every resolved provider (transitive) to be
                        sealed; unsealed providers fail the resolution
     :schemas         — map of schema id -> schema root for resolving declared
                        schema references (fail-closed)
      :effect-schemas  — map of effect contract id -> root, validated
                        against the canonical effect-schema registry
                        (fail-closed on unknown ids)

   Returns {:valid? true, :resolution <snapshot>}
        or {:valid? false, :violations [...]}."
  [extension-map requested & [opts]]
  (let [{:keys [runtime-profile sealed? schemas effect-schemas]
         :or {sealed? false schemas {} effect-schemas {}}} opts
        requested-keys (mapv normalize-request requested)]
    (if (some nil? requested-keys)
      {:valid? false
       :violations [{:violation/id :extensions/error-invalid-requested-capability
                     :details {:requested requested}}]}
      (let [{:keys [nodes edges]} (closure extension-map requested-keys)
            missing-requested (vec (remove #(contains? nodes %) requested-keys))
            dep-keys (mapv :to (remove :optional edges))
            missing-deps (vec (remove #(contains? nodes %) dep-keys))
            cycle (find-cycle nodes)
             ;; sealed checks apply to every transitive node
            sealed-violations (into []
                                    (mapcat (fn [[k entry]]
                                              (let [providers (:providers entry)]
                                                (when (and sealed?
                                                           (some #(not= :artifact-replayable (:sealed %)) providers))
                                                  [{:violation/id :extensions/error-unsealed-in-sealed-run
                                                    :details {:capability k
                                                              :unsealed-providers
                                                              (mapv :package/id
                                                                    (filter #(not= :artifact-replayable (:sealed %)) providers))}}])))
                                            nodes))
             ;; ambiguous providers apply to every resolved capability
             ;; (directly requested or transitive)
            ambiguous-violations (into []
                                       (mapcat (fn [k]
                                                 (let [entry (get nodes k)
                                                       roots (provider-roots entry)]
                                                   (when (and entry (> (count roots) 1))
                                                     [{:violation/id :extensions/error-ambiguous-provider
                                                       :details {:capability k
                                                                 :package-roots (vec roots)}}])))
                                               (keys nodes)))
            req-violations (into []
                                 (mapcat (fn [{:keys [from to requirement]}]
                                           (let [entry (get nodes to)]
                                             (if (or (nil? entry)
                                                     (requirement-satisfied? requirement
                                                                             (:capability entry)))
                                               []
                                               [{:violation/id :extensions/error-incompatible-contract-version
                                                 :details {:from from
                                                           :to to
                                                           :requirement (or requirement {})
                                                           :provided-version (:capability/version (:capability entry))
                                                           :provided-contract-version
                                                           (:capability/contract-version (:capability entry))}}])))
                                         edges))
              ;; multiple roots for the same supposedly exact dependency
              ;; (deduplicated per capability to avoid diamond duplicates)
            dep-root-violations (into []
                                      (mapcat (fn [to]
                                                (let [entry (get nodes to)]
                                                  (when (and entry (> (count (provider-roots entry)) 1))
                                                    [{:violation/id :extensions/error-multiple-dependency-roots
                                                      :details {:capability to
                                                                :package-roots (vec (provider-roots entry))}}])))
                                              (distinct (map :to edges))))
            schema-ids (into (sorted-set) (mapcat schema-refs-of) (vals nodes))
            unresolved-schemas (vec (remove #(contains? schemas %) schema-ids))
            unknown-effect-schemas (vec (remove #(contains? effects/effect-schema-maps %)
                                                (keys effect-schemas)))
            all-violations (into []
                                 (concat
                                  (map (fn [k]
                                         {:violation/id :extensions/error-missing-capability
                                          :details {:capability k}})
                                       missing-requested)
                                  (map (fn [k]
                                         {:violation/id :extensions/error-missing-dependency
                                          :details {:capability k}})
                                       missing-deps)
                                  (when cycle
                                    [{:violation/id :extensions/error-dependency-cycle
                                      :details {:cycle cycle}}])
                                  sealed-violations
                                  ambiguous-violations
                                  req-violations
                                  dep-root-violations
                                  (when (seq unresolved-schemas)
                                    [{:violation/id :extensions/error-unresolved-schema-root
                                      :details {:unresolved unresolved-schemas}}])
                                  (when (seq unknown-effect-schemas)
                                    [{:violation/id :extensions/error-unknown-effect-schema
                                      :details {:unknown unknown-effect-schemas}}])))]
        (if (seq all-violations)
          {:valid? false
           :violations all-violations}
          {:valid? true
           :resolution (build-snapshot nodes edges runtime-profile
                                       schemas effect-schemas)})))))

(def ^:private portable-resolution-keys
  #{:extensions/resolution-version
    :extensions/packages
    :extensions/capabilities
    :extensions/capability-providers
    :extensions/dependencies
    :extensions/schema-roots
    :extensions/effect-schema-roots
    :extensions/runtime-profile
    :extensions/resolution-root})

(defn verify-portable!
  "Verify untrusted persisted extension-resolution.v1 material using the exact
   existing resolution snapshot projection. This performs no registry lookup or
   re-resolution; callers receive the verified closed material on success."
  [resolution]
  (when-not (and (map? resolution)
                 (= portable-resolution-keys (set (keys resolution))))
    (throw (ex-info "Portable extension resolution has invalid shape"
                    {:error :extensions/invalid-portable-resolution-shape})))
  (when-not (= resolution-version (:extensions/resolution-version resolution))
    (throw (ex-info "Portable extension resolution has unsupported version"
                    {:error :extensions/unsupported-resolution-version})))
  (let [computed (hc/domain-hash resolution-domain-tag
                                 (dissoc resolution :extensions/resolution-root))]
    (when-not (= computed (:extensions/resolution-root resolution))
      (throw (ex-info "Portable extension resolution root mismatch"
                      {:error :extensions/resolution-root-mismatch
                       :declared (:extensions/resolution-root resolution)
                       :computed computed})))
    ;; The snapshot hash alone only proves self-consistency. Bind every
    ;; capability projection to a package projection whose manifest root is
    ;; recomputed here, then bind provider records to that package identity.
    (let [packages (:extensions/packages resolution)
          capabilities (:extensions/capabilities resolution)
          bindings (:extensions/capability-providers resolution)
          package-projection-valid?
          (fn [[package-id package]]
            (let [projection (:package-projection package)]
              (and (map? package)
                   (= #{:package/id :package/version :package-root :package-projection :sealed}
                      (set (keys package)))
                   (= package-id (:package/id package))
                   (= package-id (:extension/id projection))
                   (= (:package/version package) (:extension/version projection))
                   (em/valid-package-projection? projection)
                   (= (:sealed package) (em/sealed-classification projection))
                   (= (:package-root package)
                      (hc/domain-hash em/package-manifest-domain-tag projection))))) ]
      (when-not (and (map? packages) (every? package-projection-valid? packages))
        (throw (ex-info "Portable resolution has an invalid package projection"
                        {:error :extensions/invalid-package-projection})))
      (when-not (map? capabilities)
        (throw (ex-info "Portable resolution has invalid capability material"
                        {:error :extensions/invalid-capabilities})))
      (doseq [[capability-key capability] capabilities]
        (when-not (and (map? capability)
                       (vector? capability-key) (= 2 (count capability-key))
                             (= capability-key [(:capability/kind capability)
                                                (:capability/id capability)])
                             (some (fn [[_ package]]
                                     (some #(= capability %)
                                           (get-in package [:package-projection
                                                            :extension/capabilities])))
                                   packages))
          (throw (ex-info "Portable capability is not included in a rooted package"
                          {:error :extensions/capability-package-binding-invalid
                           :capability capability-key}))))
      (when-not (and (map? bindings)
                     (= (set (keys capabilities)) (set (keys bindings))))
        (throw (ex-info "Portable resolution has incomplete provider bindings"
                        {:error :extensions/provider-bindings-invalid})))
      (doseq [[capability-key binding] bindings
              provider (:providers binding)]
        (let [package (get packages (:package/id provider))
              package-projection (:package-projection package)]
          (when-not (and (= #{:package/id :package/version :package-root :sealed}
                            (set (keys provider)))
                         (= #{:providers} (set (keys binding)))
                         (vector? (:providers binding))
                         (seq (:providers binding))
                         package
                         (= (:package/version provider) (:package/version package))
                         (= (:package-root provider) (:package-root package))
                         (= (:sealed provider) (:sealed package))
                         (some #(= (get capabilities capability-key) %)
                               (:extension/capabilities package-projection)))
            (throw (ex-info "Portable provider does not bind capability to package root"
                            {:error :extensions/capability-provider-binding-invalid
                             :capability capability-key
                             :provider (:package/id provider)})))))
      (doseq [[capability-key binding] bindings]
        (when-not (and (map? binding) (vector? (:providers binding))
                       (seq (:providers binding)))
          (throw (ex-info "Portable capability has no provider binding"
                          {:error :extensions/provider-bindings-invalid
                           :capability capability-key}))))
      (doseq [[capability-key capability] capabilities]
        (let [package-providers
              (into #{}
                    (keep (fn [[package-id package]]
                            (when (some #(= capability %)
                                        (get-in package [:package-projection
                                                         :extension/capabilities]))
                              (select-keys package
                                           [:package/id :package/version
                                            :package-root :sealed]))))
                    packages)
              bound-providers (get-in bindings [capability-key :providers])]
          (when-not (and (= 1 (count package-providers))
                         (= 1 (count bound-providers))
                         (= package-providers (set bound-providers))
                         (= (count bound-providers) (count (set bound-providers))))
            (throw (ex-info "Portable capability does not have one exact package provider"
                            {:error :extensions/ambiguous-provider-binding
                             :capability capability-key})))))
      ;; A self-consistent resolution hash still permits a caller to delete or
      ;; invent dependency edges and recompute that hash. Re-derive every edge
      ;; from the capability projections already bound to package roots.
      (let [dependency-declarations-valid?
            (every? (fn [[_ capability]]
                      (let [dependencies (:declared-dependencies capability [])]
                        (and (vector? dependencies)
                             (every? (fn [dependency]
                                       (and (map? dependency)
                                            (keyword? (:capability/kind dependency))
                                            (keyword? (:capability/id dependency))
                                            (or (nil? (:requirement dependency))
                                                (map? (:requirement dependency)))))
                                     dependencies))))
                    capabilities)
            expected-dependencies
            (when dependency-declarations-valid?
              (vec
               (mapcat (fn [[from capability]]
                         (map (fn [dependency]
                                (let [to [(:capability/kind dependency)
                                          (:capability/id dependency)]
                                      provider-binding (get bindings to)]
                                  (cond-> {:from from
                                           :to to
                                           :requirement (:requirement dependency)
                                           :optional (:optional dependency false)}
                                    provider-binding
                                    (assoc :provider-package-roots
                                           (mapv :package-root
                                                 (:providers provider-binding))))))
                              (:declared-dependencies capability [])))
                       capabilities)))
            missing-required-dependency?
            (some #(and (not (:optional %))
                        (not (contains? capabilities (:to %))))
                  expected-dependencies)
            incompatible-dependency?
            (some (fn [{:keys [to requirement]}]
                    (when-let [capability (get capabilities to)]
                      (when-not (dependency-requirement-satisfied?
                                 requirement capability)
                        {:to to :requirement requirement})))
                  expected-dependencies)
            cyclic-dependencies? (dependency-cycle? capabilities
                                                    expected-dependencies)]
        (when-not dependency-declarations-valid?
          (throw (ex-info "Portable capability has invalid dependency declarations"
                          {:error :extensions/invalid-capability-dependencies})))
        (when-not (and (vector? (:extensions/dependencies resolution))
                       (= (frequencies expected-dependencies)
                          (frequencies (:extensions/dependencies resolution))))
          (throw (ex-info "Portable dependency edges do not match rooted capability declarations"
                          {:error :extensions/dependency-declarations-mismatch})))
        (when missing-required-dependency?
          (throw (ex-info "Portable resolution omits a required capability dependency"
                          {:error :extensions/missing-required-dependency
                           :dependency (select-keys missing-required-dependency? [:from :to])})))
        (when incompatible-dependency?
          (throw (ex-info "Portable resolution violates a declared dependency requirement"
                          {:error :extensions/incompatible-dependency-requirement
                           :dependency incompatible-dependency?})))
        (when cyclic-dependencies?
          (throw (ex-info "Portable resolution contains a dependency cycle"
                          {:error :extensions/dependency-cycle}))))
      resolution)))

(defn resolution-root
  "Content-addressed root of a resolution snapshot."
  [resolution]
  (:extensions/resolution-root resolution))
