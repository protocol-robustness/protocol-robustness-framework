(ns resolver-sim.manifest.definition
  "Canonical identity and construction for PRF Manifest V1."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as hash-ref]))

(def schema :prf/manifest.v1)
(def hash-domain :prf-manifest-v1)

(def profiles #{:catalogue :application :research :assurance})

(def reference-roles
  #{:concept-catalogue :concept :use-case :capability :composition
    :invariant-policy :economic-policy :authority-policy :outcome-policy
    :benchmark :research-definition :acceptance-policy :evidence-policy
    :environment :requirement-mapping :manifest})

(def manifest-fields
  #{:manifest/schema :manifest/id :manifest/version :manifest/profile
    :manifest/refs :manifest/root})

(def reference-fields #{:ref/role :ref/id :ref/schema :ref/root})

(defn- canonical-value [value]
  (cond
    (set? value) (->> value (map canonical-value) (sort-by pr-str) vec)
    (map? value) (into {} (map (fn [[key item]] [key (canonical-value item)])) value)
    (sequential? value) (mapv canonical-value value)
    :else value))

(defn reference-order-key
  [{:keys [ref/role ref/id ref/schema ref/root]}]
  [(str role) (str id) (str schema) root])

(defn canonical-references [references]
  (vec (sort-by reference-order-key references)))

(defn manifest-preimage
  "Return the canonical manifest body, excluding only its derived root."
  [manifest]
  (-> manifest
      (dissoc :manifest/root)
      (update :manifest/refs canonical-references)
      canonical-value))

(defn manifest-root
  "Compute the sha256 reference for a canonical Manifest V1 preimage."
  [manifest]
  (hash-ref/sha256-ref
   (canonical/domain-hash hash-domain (manifest-preimage manifest))))

(defn build-manifest
  "Canonicalize references, validate the definition, and attach its root.
   Profile-specific requirements are checked by resolver-sim.manifest.validation."
  [body]
  (when-not (map? body)
    (throw (ex-info "PRF Manifest V1 body must be a map" {:actual-type (type body)})))
  (let [_ (when (and (contains? body :manifest/schema)
                     (not= schema (:manifest/schema body)))
            (throw (ex-info "Unsupported PRF manifest schema"
                            {:expected schema :actual (:manifest/schema body)})))
        manifest (-> body
                     (assoc :manifest/schema schema)
                     (update :manifest/refs canonical-references)
                     (dissoc :manifest/root))
        root (manifest-root manifest)
        supplied-root (:manifest/root body)
        _ (when (and supplied-root (not= supplied-root root))
            (throw (ex-info "Supplied manifest root is stale"
                            {:expected root :actual supplied-root})))
        rooted (assoc manifest :manifest/root root)
        validation ((requiring-resolve 'resolver-sim.manifest.validation/validate-manifest)
                    rooted)]
    (when-not (:valid? validation)
      (throw (ex-info "Invalid PRF Manifest V1 definition" validation)))
    rooted))
