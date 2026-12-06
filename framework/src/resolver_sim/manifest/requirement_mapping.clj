(ns resolver-sim.manifest.requirement-mapping
  "Content-addressed source snapshots and mappings to exact PRF references.

   Resolution verifies the mapping artifact's identity and closes over its
   declared PRF references. It does not verify that a source is official, that
   an issuer is authorized, or that a mapping is legally correct."
  (:require [clojure.string :as str]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.manifest.definition :as definition]
            [resolver-sim.manifest.validation :as validation]))

(def schema :prf/requirement-mapping.v1)

(def fields
  #{:requirement-mapping/schema :requirement-mapping/id
    :requirement-mapping/issuer :requirement-mapping/source
    :requirement-mapping/requirements :requirement-mapping/root})

(def source-fields #{:source/id :source/version :source/root})
(def requirement-fields
  #{:requirement/id :requirement/locator :requirement/text :requirement/refs})

(defn root
  "Compute the domain-separated SHA-256 identity of a mapping artifact."
  [mapping]
  (hash-ref/sha256-ref
   (canonical/domain-hash :prf-manifest-requirement-mapping-v1
                          (dissoc mapping :requirement-mapping/root))))

(defn- nonblank-string? [value]
  (and (string? value) (not (str/blank? value))))

(defn- validate-reference [reference]
  (let [errors (validation/reference-errors reference nil)]
    (cond-> errors
      (= :requirement-mapping (:ref/role reference))
      (conj {:error :requirement-mapping/cycle-forbidden
             :reference reference}))))

(defn validate
  "Validate the closed mapping shape and recompute its root.

   Source identity, excerpt text, locator, and target references are committed.
   This structural check makes no authenticity or legal-correctness claim."
  [mapping]
  (let [source (:requirement-mapping/source mapping)
        requirements (:requirement-mapping/requirements mapping)
        ids (when (vector? requirements) (mapv :requirement/id requirements))
        root-value (:requirement-mapping/root mapping)
        expected-root (when (map? mapping) (root mapping))
        errors
        (cond-> []
          (not (map? mapping))
          (conj {:error :requirement-mapping/not-a-map})

          (and (map? mapping) (not= fields (set (keys mapping))))
          (conj {:error :requirement-mapping/fields-invalid
                 :expected fields :actual (set (keys mapping))})

          (and (map? mapping) (not= schema (:requirement-mapping/schema mapping)))
          (conj {:error :requirement-mapping/schema-unsupported
                 :actual (:requirement-mapping/schema mapping)})

          (and (map? mapping)
               (not (and (keyword? (:requirement-mapping/id mapping))
                         (some? (namespace (:requirement-mapping/id mapping))))))
          (conj {:error :requirement-mapping/id-invalid
                 :id (:requirement-mapping/id mapping)})

          (and (map? mapping)
               (not (nonblank-string? (:requirement-mapping/issuer mapping))))
          (conj {:error :requirement-mapping/issuer-invalid})

          (not (map? source))
          (conj {:error :requirement-mapping/source-invalid})

          (and (map? source) (not= source-fields (set (keys source))))
          (conj {:error :requirement-mapping/source-fields-invalid
                 :expected source-fields :actual (set (keys source))})

          (and (map? source) (not (nonblank-string? (:source/id source))))
          (conj {:error :requirement-mapping/source-id-invalid})

          (and (map? source) (not (nonblank-string? (:source/version source))))
          (conj {:error :requirement-mapping/source-version-invalid})

          (and (map? source) (not (hash-ref/valid-sha256-ref? (:source/root source))))
          (conj {:error :requirement-mapping/source-root-invalid
                 :root (:source/root source)})

          (not (vector? requirements))
          (conj {:error :requirement-mapping/requirements-not-a-vector})

          (and (vector? requirements) (empty? requirements))
          (conj {:error :requirement-mapping/requirements-empty})

          (and (vector? requirements)
               (not= ids (vec (sort-by str ids))))
          (conj {:error :requirement-mapping/requirements-not-canonical})

          (and (vector? requirements)
               (not= (count ids) (count (distinct ids))))
          (conj {:error :requirement-mapping/duplicate-requirement-id})

          (not (hash-ref/valid-sha256-ref? root-value))
          (conj {:error :requirement-mapping/root-invalid :root root-value})

          (and root-value expected-root (not= root-value expected-root))
          (conj {:error :requirement-mapping/root-mismatch
                 :expected expected-root :actual root-value}))
        requirement-errors
        (when (vector? requirements)
          (vec
           (mapcat
            (fn [[index requirement]]
              (let [refs (:requirement/refs requirement)
                    reference-errors (when (vector? refs)
                                       (mapcat validate-reference refs))
                    ref-identities (when (vector? refs)
                                     (map (juxt :ref/role :ref/id) refs))]
                (cond-> []
                  (not (map? requirement))
                  (conj {:error :requirement-mapping/requirement-not-a-map
                         :index index})

                  (and (map? requirement)
                       (not= requirement-fields (set (keys requirement))))
                  (conj {:error :requirement-mapping/requirement-fields-invalid
                         :index index :expected requirement-fields
                         :actual (set (keys requirement))})

                  (and (map? requirement)
                       (not (nonblank-string? (:requirement/id requirement))))
                  (conj {:error :requirement-mapping/requirement-id-invalid
                         :index index})

                  (and (map? requirement)
                       (not (nonblank-string? (:requirement/locator requirement))))
                  (conj {:error :requirement-mapping/locator-invalid
                         :index index})

                  (and (map? requirement)
                       (not (nonblank-string? (:requirement/text requirement))))
                  (conj {:error :requirement-mapping/text-invalid
                         :index index})

                  (not (vector? refs))
                  (conj {:error :requirement-mapping/refs-not-a-vector
                         :index index})

                  (and (vector? refs) (empty? refs))
                  (conj {:error :requirement-mapping/refs-empty
                         :index index})

                  (and (vector? refs)
                       (not= refs (definition/canonical-references refs)))
                  (conj {:error :requirement-mapping/refs-not-canonical
                         :index index})

                  (and (vector? refs)
                       (not= (count ref-identities) (count (distinct ref-identities))))
                  (conj {:error :requirement-mapping/duplicate-ref-identity
                         :index index})

                  (seq reference-errors)
                  (into reference-errors))))
            (map-indexed vector requirements))))
        errors (into errors requirement-errors)]
    {:valid? (empty? errors)
     :schema schema
     :id (:requirement-mapping/id mapping)
     :root (when (empty? errors) root-value)
     :errors errors}))

(defn build
  "Canonicalize and root a requirement mapping from its committed source data."
  [mapping]
  (when-not (map? mapping)
    (throw (ex-info "Requirement mapping must be a map" {})))
  (let [canonical (-> mapping
                      (assoc :requirement-mapping/schema schema)
                      (update :requirement-mapping/requirements
                              (fn [requirements]
                                (mapv #(update % :requirement/refs
                                               definition/canonical-references)
                                      (sort-by :requirement/id requirements))))
                      (dissoc :requirement-mapping/root))
        rooted (assoc canonical :requirement-mapping/root (root canonical))
        check (validate rooted)]
    (when-not (:valid? check)
      (throw (ex-info "Invalid requirement mapping" check)))
    rooted))

(defn reference
  "Return the Manifest reference naming this validated mapping artifact."
  [mapping]
  (let [check (validate mapping)]
    (when-not (:valid? check)
      (throw (ex-info "Cannot reference an invalid requirement mapping" check)))
    {:ref/role :requirement-mapping
     :ref/id (:requirement-mapping/id mapping)
     :ref/schema schema
     :ref/root (:requirement-mapping/root mapping)}))

(defn resolve-mapping
  "Recompute the mapping identity and expose its declared exact PRF refs as
   dependencies. No source authenticity or compliance is inferred."
  [mapping requested]
  (let [actual (reference mapping)
        required-refs (->> (:requirement-mapping/requirements mapping)
                           (mapcat :requirement/refs)
                           distinct
                           definition/canonical-references)]
    (when-not (= actual (select-keys requested
                                     [:ref/role :ref/id :ref/schema :ref/root]))
      (throw (ex-info "Requirement-mapping reference does not match its artifact"
                      {:expected actual
                       :actual (select-keys requested
                                            [:ref/role :ref/id :ref/schema :ref/root])})))
    (assoc actual
           :compatibility/status :passed
           :required-refs required-refs
           :required-capabilities []
           :required-invariants #{}
           :enforced-invariants #{})))
