(ns resolver-sim.run.distribution-provenance
  "Release-distribution identity for verdict provenance, and fresh-process
   verification of a build JAR against its provenance sidecar."
  (:require [clojure.data.json :as json]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [resolver-sim.commands.run-lifecycle :as lifecycle]
            [resolver-sim.hash.reference :as hash-ref]))

(def schema-version hash-ref/provenance-schema-version)

(def ^:private prf-variants #{"prf" "prf-runnable"})

(def ^:private trust-commitment-schema "prf-distribution-trust-commitment.v1")

(defn- variant-id? [v]
  (and (string? v) (boolean (re-matches #"[a-z0-9][a-z0-9._-]*" v))))

(defn- jar-entry []
  (some (fn [entry]
          (let [file (io/file entry)]
            (when (and (.isFile file)
                       (.endsWith (.getName file) ".jar"))
              (try
                (with-open [jar (java.util.jar.JarFile. file)]
                  (when (.getJarEntry jar hash-ref/prf-runner-edn-path) file))
                (catch Exception _ nil)))))
        (str/split (System/getProperty "java.class.path" "")
                   (re-pattern (java.util.regex.Pattern/quote java.io.File/pathSeparator)))))

(defn distribution-identity []
  (if-let [jar (jar-entry)]
    (let [sidecar (io/file (str (.getPath jar) hash-ref/provenance-sidecar-suffix))]
      (if (.isFile sidecar)
        (let [manifest (json/read-str (slurp sidecar))
              jar-sha (or (hash-ref/sha256-ref-file (.getPath jar))
                          (hash-ref/sha256-ref (lifecycle/sha256-file jar)))]
          {"mode" (if (= jar-sha (get manifest "jar_sha256")) "release-distribution" "unverified-distribution")
           "jar_path" (.getName jar)
           "jar_sha256" jar-sha
           "build_manifest" manifest
           "reason" (when-not (= jar-sha (get manifest "jar_sha256")) "build-manifest-jar-hash-mismatch")})
        {"mode" "unverified-distribution"
         "jar_path" (.getName jar)
         "jar_sha256" (hash-ref/sha256-ref (lifecycle/sha256-file jar))
         "reason" "missing-build-provenance-sidecar"}))
    {"mode" "source-classpath"
     "reason" "no-prf-distribution-jar-on-classpath"}))

(defn release-verified? [identity]
  (= "release-distribution" (get identity "mode")))

(defn- runner-marker
  "The runner marker map in the JAR, or nil when absent or unreadable."
  [jar-path]
  (try
    (with-open [jar (java.util.jar.JarFile. (io/file jar-path))]
      (when-let [entry (.getJarEntry jar hash-ref/prf-runner-edn-path)]
        (edn/read-string (slurp (.getInputStream jar entry)))))
    (catch Exception _ nil)))

(defn- failure [reason & [detail]]
  {:verified? false
   :reason (cond-> reason detail (str ": " detail))})

(defn read-trust-commitment
  "Read a trust commitment file, supplied separately from the artifact:
     {\"schema_version\" \"prf-distribution-trust-commitment.v1\"
      \"jar_sha256\" \"sha256:<hex>\"          (required)
      \"provenance_sha256\" \"sha256:<hex>\"   (required; raw sidecar bytes)
      \"application_id\" \"...\"               (optional)
      \"source_revision\" \"<40 hex>\"         (optional)}
   Returns {:ok commitment} or {:error reason}. Fails closed on any
   unreadable, unknown-schema or malformed value."
  [path]
  (let [f (io/file (str path))]
    (if-not (.isFile f)
      {:error (str "trusted-commitment-not-found: " path)}
      (let [parsed (try (json/read-str (slurp f)) (catch Exception _ ::unreadable))]
        (cond
          (= ::unreadable parsed) {:error "trusted-commitment-unreadable"}
          (not (map? parsed)) {:error "trusted-commitment-not-an-object"}
          (not= trust-commitment-schema (get parsed "schema_version"))
          {:error "trusted-commitment-unsupported-schema"}
          (not (hash-ref/valid-sha256-ref? (get parsed "jar_sha256")))
          {:error "trusted-commitment-malformed-jar-sha256"}
          (not (hash-ref/valid-sha256-ref? (get parsed "provenance_sha256")))
          {:error "trusted-commitment-malformed-provenance-sha256"}
          (and (contains? parsed "application_id")
               (not (variant-id? (get parsed "application_id"))))
          {:error "trusted-commitment-malformed-application-id"}
          (and (contains? parsed "source_revision")
               (not (and (string? (get parsed "source_revision"))
                         (re-matches #"[0-9a-f]{40}" (get parsed "source_revision")))))
          {:error "trusted-commitment-malformed-source-revision"}
          :else {:ok parsed})))))

(defn verify-build-sidecar
  "Verify a build JAR against its `.provenance.json` sidecar and an
   independently supplied trust commitment.

   `trusted` is the commitment map (see read-trust-commitment) and is REQUIRED:
   a sidecar that sits next to the JAR can be replaced together with the JAR,
   so consistency between the two is not evidence of authenticity. Every
   sidecar field is additionally checked against the JAR bytes and its runner
   marker.

   Options (all optional):
     :deps-path  deps.edn whose bytes must match `deps_descriptor_sha256`

   Returns {:verified? true ...} or {:verified? false :reason \"...\"}."
  [jar-path sidecar-path trusted {:keys [deps-path]}]
  (let [jar (io/file jar-path)
        sidecar (io/file sidecar-path)]
    (cond
      (not (map? trusted)) (failure "trusted-commitment-missing")
      (not (.isFile jar)) (failure "jar-not-found" (str jar-path))
      (not= (get trusted "jar_sha256") (hash-ref/sha256-ref-file (.getPath jar)))
      (failure "trusted-jar-sha256-mismatch"
               (str "commitment " (get trusted "jar_sha256")
                    ", recomputed " (hash-ref/sha256-ref-file (.getPath jar))))
      (not (.isFile sidecar)) (failure "sidecar-not-found" (str sidecar-path))
      :else
      (let [actual-sha (hash-ref/sha256-ref-file (.getPath jar))
            actual-provenance-sha (hash-ref/sha256-ref-file (.getPath sidecar))]
        (cond
          ;; Both artifacts are anchored before the sidecar is parsed.
          (not= (get trusted "provenance_sha256") actual-provenance-sha)
          (failure "trusted-provenance-sha256-mismatch"
                   (str "commitment " (get trusted "provenance_sha256")
                        ", recomputed " actual-provenance-sha))

          :else
          (let [parsed (try (json/read-str (slurp sidecar))
                            (catch Exception _ ::unreadable))]
            (cond
              (= ::unreadable parsed) (failure "sidecar-unreadable" (str sidecar-path))
              (not (map? parsed)) (failure "sidecar-not-an-object")
              :else
              (let [{variant "variant" recorded-jar "jar_file" recorded-sha "jar_sha256"
                     schema "schema_version" source-rev "source_revision"
                     dirty? "source_tree_dirty" deps-sha "deps_descriptor_sha256"
                     entry-ns "entry_namespace"} parsed
                    marker (runner-marker (.getPath jar))
                    marker-variant (:variant marker)
                    marker-entry-ns (:entry-ns marker)
                    application? (or (not (prf-variants variant)) (some? marker-entry-ns))
                    trusted-app (get trusted "application_id")
                    trusted-rev (get trusted "source_revision")]
                (cond
                  (and trusted-app (not= trusted-app variant))
                  (failure "trusted-application-id-mismatch"
                           (str "commitment " (pr-str trusted-app) ", sidecar " (pr-str variant)))

                  (and trusted-rev (not= trusted-rev source-rev))
                  (failure "trusted-source-revision-mismatch"
                           (str "commitment " trusted-rev ", sidecar " (pr-str source-rev)))

                  ;; Sidecar-internal consistency.
                  (not= schema schema-version)
                  (failure "unsupported-schema-version" (pr-str schema))

                  (not (variant-id? variant))
                  (failure "malformed-variant" (pr-str variant))

                  (not= recorded-jar (.getName jar))
                  (failure "jar-file-mismatch"
                           (str "sidecar names " (pr-str recorded-jar) ", file is " (.getName jar)))

                  (not (hash-ref/valid-sha256-ref? recorded-sha))
                  (failure "malformed-jar-sha256" (pr-str recorded-sha))

                  (not= recorded-sha actual-sha)
                  (failure "jar-sha256-mismatch"
                           (str "sidecar " recorded-sha ", recomputed " actual-sha))

                  (nil? marker)
                  (failure "missing-runner-marker" (str "no " hash-ref/prf-runner-edn-path " in JAR"))

                  (not= marker-variant variant)
                  (failure "runner-marker-variant-mismatch"
                           (str "JAR marker " (pr-str marker-variant) ", sidecar " (pr-str variant)))

                  (and application?
                       (not (and (string? source-rev)
                                 (re-matches #"[0-9a-f]{40}" source-rev))))
                  (failure "malformed-source-revision" "application sidecars must record a 40-character lower-case git revision")

                  (and application? (not (boolean? dirty?)))
                  (failure "malformed-source-tree-dirty" (pr-str dirty?))

                  (and application?
                       (not (hash-ref/valid-sha256-ref? deps-sha)))
                  (failure "malformed-deps-descriptor-sha256" (pr-str deps-sha))

                  (and application?
                       (not (and (string? entry-ns) (not (str/blank? entry-ns)))))
                  (failure "missing-entry-namespace" (pr-str entry-ns))

                  (and application? (not= marker-entry-ns entry-ns))
                  (failure "runner-marker-entry-namespace-mismatch"
                           (str "JAR marker " (pr-str marker-entry-ns)
                                ", sidecar " (pr-str entry-ns)))

                  (and deps-path (not (.isFile (io/file deps-path))))
                  (failure "deps-not-found" (str deps-path))

                  (and deps-path (not= deps-sha (hash-ref/sha256-ref-file deps-path)))
                  (failure "deps-descriptor-mismatch"
                           (str "sidecar " (pr-str deps-sha)
                                ", recomputed " (hash-ref/sha256-ref-file deps-path)))

                  :else
                  {:verified? true
                   :variant variant
                   :jar-file (.getName jar)
                   :jar-sha256 actual-sha
                   :provenance-sha256 actual-provenance-sha
                   :source-revision source-rev})))))))))
