(ns resolver-sim.manifest.resolution
  "Fail-closed exact-reference resolution for PRF Manifest V1.

   Artifact-specific identity and compatibility remain owned by the artifact's
   existing package. Callers register explicit resolvers keyed by [role schema]."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.manifest.definition :as definition]
            [resolver-sim.manifest.validation :as validation]))

(defn- reference-key [{:keys [ref/role ref/id ref/schema ref/root]}]
  [role id schema root])

(defn- valid-resolver-result? [reference result]
  (and (map? result)
       (= (:ref/role reference) (:ref/role result))
       (= (:ref/id reference) (:ref/id result))
       (= (:ref/schema reference) (:ref/schema result))
       (= (:ref/root reference) (:ref/root result))
       (contains? #{:passed :not-applicable} (:compatibility/status result))
       (vector? (or (:required-refs result) []))
       (vector? (or (:required-capabilities result) []))
       (every? (fn [identity]
                 (and (map? identity)
                      (keyword? (:capability/kind identity))
                      (keyword? (:capability/id identity))
                      (or (nil? (:capability/version identity))
                          (and (integer? (:capability/version identity))
                               (pos? (:capability/version identity))))))
               (:required-capabilities result))
       (or (nil? (:artifact/identity result))
           (and (map? (:artifact/identity result))
                (keyword? (get-in result [:artifact/identity :capability/kind]))
                (keyword? (get-in result [:artifact/identity :capability/id]))
                (pos-int? (get-in result [:artifact/identity :capability/version]))))
       (every? keyword? (:required-invariants result))
       (every? keyword? (:enforced-invariants result))))

(defn- edge-order-key [{:keys [dependency/from dependency/to]}]
  [(pr-str from) (pr-str to)])

(defn- valid-composition-result? [result]
  (and (map? result)
       (every? #{:compatibility/status
                 :composition/plan-root
                 :composition/obligation-root}
               (keys result))
       (= :passed (:compatibility/status result))
       (every? hash-ref/valid-sha256-ref?
               (keep result [:composition/plan-root
                             :composition/obligation-root]))))

(defn manifest-artifact-resolver
  "Resolver adapter for a nested Manifest V1 artifact."
  [manifest _reference]
  {:ref/role :manifest
   :ref/id (:manifest/id manifest)
   :ref/schema (:manifest/schema manifest)
   :ref/root (:manifest/root manifest)
   :required-refs (:manifest/refs manifest)
   :compatibility/status :passed})

(defn resolve-manifest
  "Resolve a sealed manifest against an artifact map keyed by
   [role id schema root] and resolvers keyed by [role schema]. Each resolver
   receives [artifact reference] and returns recomputed identity, required
   references, and an explicit compatibility status. Unknown resolvers,
   mismatches, cycles, or unresolved dependencies fail closed."
  [manifest artifacts resolvers]
  (let [manifest-check (validation/validate-sealed-manifest manifest)]
    (if-not (:valid? manifest-check)
      {:valid? false :errors (:errors manifest-check) :resolved-references []}
      (let [resolver-for (fn [reference]
                           (if (= :manifest (:ref/role reference))
                             manifest-artifact-resolver
                             (get resolvers [(:ref/role reference) (:ref/schema reference)])))
            errors (atom [])
            dependency-edges (atom #{})
            resolved (atom {})]
        (letfn [(visit [reference stack]
                  (let [key (reference-key reference)]
                    (cond
                      (some #{key} stack)
                      (swap! errors conj {:error :manifest/dependency-cycle
                                          :cycle (conj (vec stack) key)})

                      (contains? @resolved key) nil

                      :else
                      (let [artifact (get artifacts key)
                            resolver (resolver-for reference)]
                        (cond
                          (nil? artifact)
                          (swap! errors conj {:error :manifest/reference-unresolved
                                              :reference reference})

                          (nil? resolver)
                          (swap! errors conj {:error :manifest/resolver-unregistered
                                              :reference reference})

                          :else
                          (let [result (try
                                         (resolver artifact reference)
                                         (catch Exception error
                                           {:resolver/error (.getMessage error)}))]
                            (cond
                              (nil? result)
                              (swap! errors conj {:error :manifest/resolver-returned-nil
                                                  :reference reference})

                              (:resolver/error result)
                              (swap! errors conj {:error :manifest/artifact-resolution-failed
                                                  :reference reference
                                                  :detail (:resolver/error result)})

                              (not (valid-resolver-result? reference result))
                              (swap! errors conj {:error :manifest/resolved-identity-mismatch
                                                  :reference reference
                                                  :actual (select-keys result
                                                                       [:ref/role :ref/id :ref/schema
                                                                        :ref/root :compatibility/status])})

                              :else
                              (do
                                (when (= :manifest (:ref/role reference))
                                  (let [nested-check (validation/validate-sealed-manifest artifact)]
                                    (when-not (:valid? nested-check)
                                      (swap! errors into (:errors nested-check)))))
                                (swap! resolved assoc key
                                       {:reference reference
                                        :artifact artifact
                                        :identity-result result
                                        :compatibility/status (:compatibility/status result)})
                                (doseq [dependency (:required-refs result)]
                                  (let [reference-errors (validation/reference-errors dependency nil)
                                        dependency-key (reference-key dependency)]
                                    (if (seq reference-errors)
                                      (swap! errors into reference-errors)
                                      (do
                                        (swap! dependency-edges conj
                                               {:dependency/from key :dependency/to dependency-key})
                                        (visit dependency (conj stack key))))))))))))))]
          (let [manifest-key [:manifest (:manifest/id manifest)
                              (:manifest/schema manifest) (:manifest/root manifest)]]
            (doseq [reference (:manifest/refs manifest)]
              (swap! dependency-edges conj
                     {:dependency/from manifest-key
                      :dependency/to (reference-key reference)})
              (visit reference []))))
        (let [references (->> @resolved vals
                              (map :reference)
                              (sort-by definition/reference-order-key)
                              vec)
              edges (->> @dependency-edges (sort-by edge-order-key) vec)
              composition-check (get resolvers :manifest/composition-check)
              composition-present? (some #(= :composition
                                             (get-in % [:reference :ref/role]))
                                         (vals @resolved))
              composition-result
              (when (and (empty? @errors) composition-present?
                         (> (count @resolved) 1))
                (if-not (fn? composition-check)
                  (do (swap! errors conj {:error :manifest/composition-check-unregistered}) nil)
                  (try
                    (composition-check
                     {:manifest manifest
                      :resolved (mapv #(get @resolved (reference-key %)) references)
                      :dependency-edges edges})
                    (catch Exception error
                      (swap! errors conj {:error :manifest/composition-check-failed
                                          :detail (.getMessage error)})))))
              required-invariants
              (set (mapcat #(get-in % [:identity-result :required-invariants] [])
                           (vals @resolved)))
              required-capabilities
              (->> (vals @resolved)
                   (mapcat #(get-in % [:identity-result :required-capabilities] []))
                   distinct
                   (sort-by pr-str)
                   vec)
              capability-identities
              (->> (vals @resolved)
                   (keep #(get-in % [:identity-result :artifact/identity]))
                   distinct
                   (sort-by pr-str)
                   vec)
              missing-capabilities
              (vec (remove (fn [required]
                             (some #(= required (select-keys % (keys required)))
                                   capability-identities))
                           required-capabilities))
              _ (when (seq missing-capabilities)
                  (swap! errors conj {:error :manifest/required-capability-missing
                                      :capabilities missing-capabilities}))
              enforced-invariants
              (set (mapcat #(get-in % [:identity-result :enforced-invariants] [])
                           (filter #(= :invariant-policy
                                       (get-in % [:reference :ref/role]))
                                   (vals @resolved))))
              missing-invariants (vec (sort-by str
                                               (remove enforced-invariants
                                                       required-invariants)))
              _ (when (seq missing-invariants)
                  (swap! errors conj {:error :manifest/mandatory-invariants-weakened
                                      :missing missing-invariants}))
              _ (when (and composition-present?
                           (fn? composition-check)
                           (> (count @resolved) 1)
                           (not (valid-composition-result? composition-result)))
                  (swap! errors conj {:error :manifest/composition-incompatible
                                      :result composition-result}))
              composition-root
              (when (empty? @errors)
                (hash-ref/sha256-ref
                 (canonical/domain-hash
                  :prf-manifest-resolved-composition-v1
                  {:manifest/root (:manifest/root manifest)
                   :references references
                   :dependency-edges edges
                   :compatibility composition-result})))]
          {:valid? (empty? @errors)
           :manifest/root (:manifest/root manifest)
           :resolved-composition/root composition-root
           :resolved-references references
           :dependency-edges edges
           :required-capabilities required-capabilities
           :capability-identities capability-identities
           :composition/result composition-result
           :compatibility/status (if (empty? @errors) :passed :failed)
           :artifacts (mapv #(get @resolved (reference-key %)) references)
           :errors (vec @errors)})))))
