(ns resolver-sim.manifest.validation
  "Structural and profile validation for PRF Manifest V1."
  (:require [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.manifest.definition :as definition]))

(def profile-required-roles
  "Minimum reference roles for each registered V1 profile. These are structural
   minima; application-specific acceptance criteria remain in referenced policy artifacts."
  {:catalogue #{:concept-catalogue}
   :application #{:use-case :capability :composition :invariant-policy
                  :economic-policy :outcome-policy :evidence-policy :environment}
   :research #{:use-case :research-definition :acceptance-policy :evidence-policy}
   :assurance #{:benchmark :evidence-policy :requirement-mapping :invariant-policy}})

(defn- namespaced-keyword? [value]
  (and (keyword? value) (some? (namespace value))))

(defn- valid-schema-id? [value]
  (or (namespaced-keyword? value)
      (and (string? value) (not-empty value))))

(defn reference-errors
  "Errors for one manifest reference. A role is supported when it is in
   `definition/reference-roles` or in `extra-roles` (default none), the roles
   accepted for this call only. Nothing global is consulted or changed."
  ([reference index] (reference-errors reference index #{}))
  ([reference index extra-roles]
   (let [role (:ref/role reference)]
     (cond-> []
       (not (map? reference))
       (conj {:error :manifest/reference-not-a-map :index index})

       (and (map? reference) (not= definition/reference-fields (set (keys reference))))
       (conj {:error :manifest/reference-fields-invalid :index index
              :expected definition/reference-fields :actual (set (keys reference))})

       (and (map? reference)
            (not (or (contains? definition/reference-roles role)
                     (contains? extra-roles role))))
       (conj {:error :manifest/reference-role-unsupported :index index :role role})

       (and (map? reference) (not (namespaced-keyword? (:ref/id reference))))
       (conj {:error :manifest/reference-id-invalid :index index :id (:ref/id reference)})

       (and (map? reference) (not (valid-schema-id? (:ref/schema reference))))
       (conj {:error :manifest/reference-schema-invalid :index index
              :schema (:ref/schema reference)})

       (and (map? reference) (not (hash-ref/valid-sha256-ref? (:ref/root reference))))
       (conj {:error :manifest/reference-root-invalid :index index
              :root (:ref/root reference)})))))

(defn- validate-manifest*
  [manifest extra-roles]
  (let [refs (:manifest/refs manifest)
        refs-vector? (vector? refs)
        refs (if refs-vector? refs [])
        ref-errors (vec (mapcat (fn [[index reference]]
                                  (reference-errors reference index extra-roles))
                                (map-indexed vector refs)))
        ref-identities (mapv (juxt :ref/role :ref/id) (filter map? refs))
        duplicate-identities (->> ref-identities frequencies
                                  (keep (fn [[identity n]] (when (> n 1) identity)))
                                  (sort-by pr-str) vec)
        profile (:manifest/profile manifest)
        present-roles (set (map :ref/role (filter map? refs)))
        missing-profile-roles (vec (sort-by str
                                            (remove present-roles
                                                    (get profile-required-roles profile #{}))))
        root (:manifest/root manifest)
        actual-fields (if (map? manifest) (set (keys manifest)) #{})
        valid-fields? (or (= (disj definition/manifest-fields :manifest/root) actual-fields)
                          (= definition/manifest-fields actual-fields))
        expected-root (when (and (map? manifest)
                                 (= definition/schema (:manifest/schema manifest))
                                 refs-vector?
                                 (empty? ref-errors)
                                 (empty? duplicate-identities)
                                 (= refs (definition/canonical-references refs)))
                        (definition/manifest-root manifest))
        errors (cond-> []
                 (not (map? manifest))
                 (conj {:error :manifest/not-a-map})

                 (and (map? manifest) (not valid-fields?))
                 (conj {:error :manifest/fields-invalid
                        :expected [(disj definition/manifest-fields :manifest/root)
                                   definition/manifest-fields]
                        :actual actual-fields})

                 (and (map? manifest) (not= definition/schema (:manifest/schema manifest)))
                 (conj {:error :manifest/schema-unsupported
                        :actual (:manifest/schema manifest)})

                 (and (map? manifest) (not (namespaced-keyword? (:manifest/id manifest))))
                 (conj {:error :manifest/id-invalid :id (:manifest/id manifest)})

                 (and (map? manifest)
                      (not (and (integer? (:manifest/version manifest))
                                (pos? (:manifest/version manifest)))))
                 (conj {:error :manifest/version-invalid
                        :version (:manifest/version manifest)})

                 (and (map? manifest) (not (contains? definition/profiles profile)))
                 (conj {:error :manifest/profile-unsupported :profile profile})

                 (and (map? manifest) (not refs-vector?))
                 (conj {:error :manifest/references-not-a-vector})

                 (seq ref-errors) (into ref-errors)

                 (seq duplicate-identities)
                 (conj {:error :manifest/duplicate-reference-identity
                        :references duplicate-identities})

                 (seq missing-profile-roles)
                 (conj {:error :manifest/profile-references-missing
                        :profile profile :required-roles missing-profile-roles})

                 (and (map? manifest) (not= refs (definition/canonical-references refs)))
                 (conj {:error :manifest/references-not-canonical})

                 (and (contains? actual-fields :manifest/root)
                      (not (hash-ref/valid-sha256-ref? root)))
                 (conj {:error :manifest/root-invalid :root root})

                 (and root expected-root (not= root expected-root))
                 (conj {:error :manifest/root-mismatch
                        :expected expected-root :actual root})

                 (and root (nil? expected-root))
                 (conj {:error :manifest/root-not-recomputable}))]
    {:valid? (empty? errors)
     :sealed? (some? root)
     :root (when (empty? errors) (or root expected-root))
     :errors (vec errors)}))

(defn validate-manifest
  "Validate a Manifest V1 definition. An absent root means it is a valid draft;
   a supplied root must be well-formed and recompute exactly.
   `opts` may carry :extra-roles, reference roles accepted for this call only."
  ([manifest] (validate-manifest manifest {}))
  ([manifest {:keys [extra-roles] :or {extra-roles #{}}}]
   (validate-manifest* manifest extra-roles)))

(defn validate-sealed-manifest
  "Validate a manifest and require its immutable root. `opts` is as for
   `validate-manifest`."
  ([manifest] (validate-sealed-manifest manifest {}))
  ([manifest opts]
   (let [result (validate-manifest manifest opts)
         errors (cond-> (:errors result)
                  (and (:valid? result) (not (:sealed? result)))
                  (conj {:error :manifest/root-required}))]
     (assoc result :valid? (empty? errors) :errors (vec errors)))))
