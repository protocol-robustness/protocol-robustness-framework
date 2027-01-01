(ns build
  "Build the PRF framework and runnable distributions.

   Variants:
     :prf — strict framework profile/view library, with no executable entry point
     :prf-runnable — framework plus the unified CLI bootstrapper
     :application — an uberjar assembled from a caller's own deps.edn
            (:project). Every input is caller-supplied: :application-id,
            :entry-ns (a namespace whose -main is the entry point), :output,
            :source-revision (default: git HEAD of the project's repository,
            which must be clean unless :allow-dirty true). PRF adds only the
            bootstrap, the runner marker and the provenance sidecar.

   Usage:
     clojure -T:build uberjar :variant prf
     clojure -T:build uberjar :variant prf-runnable
     clojure -T:build uberjar :variant application :project '\"/abs/app/deps.edn\"'
                              :application-id '\"app-id\"' :entry-ns app.host
                              :output '\"/abs/out/app.jar\"' [:source-revision '\"SHA\"']"
  (:require [clojure.data.json :as json]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.string :as str]
            [clojure.tools.build.api :as b]))

(def version "0.1.0")

(defn- sha256-file [file]
  (let [digest (java.security.MessageDigest/getInstance "SHA-256")]
    (with-open [in (io/input-stream file)]
      (let [buffer (byte-array 8192)]
        (loop [read (.read in buffer)]
          (when (pos? read)
            (.update digest buffer 0 read)
            (recur (.read in buffer))))))
    (format "%064x" (java.math.BigInteger. 1 (.digest digest)))))

(defn- write-distribution-provenance!
  "Write <jar>.provenance.json. `extra` adds additive fields (for example the
   source revision); the schema version is unchanged by additive fields."
  ([jar-file variant main-class]
   (write-distribution-provenance! jar-file variant main-class {}))
  ([jar-file variant main-class extra]
   (let [jar (io/file jar-file)
         target (io/file (str jar-file ".provenance.json"))
         value (merge {"schema_version" "prf-distribution-provenance.v1"
                       "variant" (name variant)
                       "version" version
                       "main_class" (str main-class)
                       "jar_file" (.getName jar)
                       "jar_sha256" (str "sha256:" (sha256-file jar))
                       "built_at" (str (java.time.Instant/now))}
                      extra)]
     (spit target (json/write-str value))
     (println "  Wrote distribution provenance:" (.getName target))
     value)))

(defn- git-sh [dir & args]
  (let [result (apply shell/sh "git" "-C" (str dir) args)]
    (when (zero? (:exit result))
      (str/trim (:out result)))))

(defn- application-source-facts
  "Revision and cleanliness of the repository that contains the project.
   Fails closed when the project is not in a git repository and no explicit
   revision is supplied."
  [project-dir {:keys [source-revision allow-dirty]}]
  (let [top (git-sh project-dir "rev-parse" "--show-toplevel")
        head (when top (git-sh top "rev-parse" "HEAD"))
        status (when top (git-sh top "status" "--porcelain"))
        dirty? (boolean (and status (not (str/blank? status))))
        revision (or source-revision head)]
    (when-not (and revision (re-matches #"[0-9a-f]{40}" revision))
      (throw (ex-info "Application build needs a source revision: pass :source-revision or build from a git checkout"
                      {:project-dir (str project-dir) :source-revision source-revision})))
    (when (and dirty? (not allow-dirty))
      (throw (ex-info "Application source tree has uncommitted changes; commit them or pass :allow-dirty true"
                      {:repository top :status status})))
    {"source_revision" revision
     "source_tree_dirty" dirty?}))

(defn uberjar
  [{:keys [variant main output project application-id source-revision allow-dirty entry-ns]
    :or {variant "prf" main nil allow-dirty false}}]
  (let [variant (cond
                  (keyword? variant) variant
                  (string? variant) (keyword variant)
                  (instance? clojure.lang.Symbol variant) (keyword (name variant))
                  :else (throw (ex-info "Unsupported variant type" {:variant variant})))
        _ (when-not (#{:prf :prf-runnable :application} variant)
            (throw (ex-info "Unknown JAR build variant"
                            {:variant variant :supported [:prf :prf-runnable :application]})))
        is-prf (= variant :prf)
        is-app (= variant :application)
        project-file (when is-app
                       (let [f (io/file (or project ""))]
                         (when-not (.isFile f)
                           (throw (ex-info ":project must name an existing deps.edn for the :application variant"
                                           {:project project})))
                         (.getCanonicalFile f)))
        _ (when (and is-app (or (str/blank? (str application-id))
                                (not (re-matches #"[a-z0-9][a-z0-9._-]*" (str application-id)))))
            (throw (ex-info ":application-id is required for the :application variant (lowercase letters, digits, . _ -)"
                            {:application-id application-id})))
        _ (when (and is-app (str/blank? (str entry-ns)))
            (throw (ex-info ":entry-ns is required for the :application variant" {})))
        app-facts (when is-app
                    (application-source-facts (.getParentFile project-file)
                                              {:source-revision source-revision
                                               :allow-dirty allow-dirty}))
        main-cls (when-not is-prf "resolver-sim.cli-bootstrap")
        entry-cls (when is-app (str entry-ns))
        lib (symbol (str "resolver-sim/prf-runner-" (name variant)))
        deps-str (when-not is-app
                   (pr-str
                  '{:deps {org.clojure/clojure {:mvn/version "1.12.0"}
                           prf/canonical {:git/url "https://github.com/protocol-robustness/prf-canonical.git"
                                          :git/sha "5e2b520feca812b049ba397b7b3681963c66a48c"
                                          :deps/root "clj"}
                           prf/pro-rata-allocation
                           {:git/url "https://github.com/protocol-robustness/prf-pro-rata-allocation.git"
                            :git/sha "cf38de1ea4ef03654ee3de8bead56c32ef078b10"
                            :deps/root "clj"}
                           org.protocol-robustness/prf-concepts
                           {:git/url "https://github.com/protocol-robustness/prf-extensions.git"
                            :git/sha "0078ab6c8e4b07d281629ce78a20a76fa8624bd4"
                            :deps/root "concepts"}
                           org.clojure/tools.logging {:mvn/version "1.2.4"}
                           org.slf4j/slf4j-api {:mvn/version "1.7.36"}
                           org.slf4j/slf4j-simple {:mvn/version "1.7.36"}
                           org.clojure/tools.cli {:mvn/version "1.0.219"}
                           org.clojure/data.json {:mvn/version "2.4.0"}
                           buddy/buddy-core {:mvn/version "1.12.0-430"}
                           ;; Keep Buddy's provider, PKIX and ASN.1 modules
                           ;; aligned in the packaged PRF runner. Mixing the
                           ;; provider from a newer transitive resolution with
                           ;; these support modules causes linkage errors.
                           org.bouncycastle/bcprov-jdk18on {:mvn/version "1.78.1"}
                           org.bouncycastle/bcpkix-jdk18on {:mvn/version "1.78.1"}
                           org.bouncycastle/bcutil-jdk18on {:mvn/version "1.78.1"}
                           com.github.seancorfield/next.jdbc {:mvn/version "1.3.939"}
                           org.postgresql/postgresql {:mvn/version "42.7.2"}
                           metosin/malli {:mvn/version "0.17.0"}
                           org.clojure/core.async {:mvn/version "1.9.865"}
                           io.grpc/grpc-netty-shaded {:mvn/version "1.64.0"}
                           io.grpc/grpc-stub {:mvn/version "1.64.0"}
                           scicloj/tablecloth {:mvn/version "7.029.2"}}
                    :paths ["framework/src" "framework/packages/prf-execution/clj/src"
                            "yield_runtime_src" "pro-rata/contract-source" "framework/resources"]}))
        deps-path (when-not is-app
                    (str (System/getProperty "java.io.tmpdir")
                         "/prf-build-deps-" (System/nanoTime) ".edn"))
        _ (when deps-path (spit deps-path deps-str))
        ;; Application: the caller's own deps.edn is the classpath; PRF does not
        ;; add its sources to the distribution.
        basis (if is-app
                (b/create-basis {:project (str project-file)})
                (b/create-basis {:project deps-path}))
        src-dirs (case variant
                   :prf [".profile-view/framework"]
                   :prf-runnable ["framework/src" "framework/packages/prf-execution/clj/src"
                                  "yield_runtime_src"
                                  "pro-rata/contract-source" "framework/resources"
                                  "evaluation/scenarios"]
                   ;; b/uber packs only jars from the basis, so the application's
                   ;; own source and resource roots (and local/git roots that are
                   ;; directories) are copied first. Relative roots are relative
                   ;; to the project's deps.edn, not the working directory.
                   :application
                   (let [project-dir (.getParentFile project-file)]
                     (->> (:classpath-roots basis)
                          (map #(let [f (java.io.File. ^String %)]
                                  (if (.isAbsolute f) f (java.io.File. project-dir ^String %))))
                          (filter #(.isDirectory ^java.io.File %))
                          (mapv #(.getCanonicalPath ^java.io.File %)))))
        class-dir (str (System/getProperty "java.io.tmpdir")
                       "/prf-build-" (System/nanoTime))
        jar-file (or output
                     (case variant
                       :prf "target/prf.jar"
                       :prf-runnable "target/prf-runnable.jar"
                       :application "target/application-uber.jar"))]
    (println "\n=== Build:" (name variant) "===")
    (printf "  Main class: %s\n" main-cls)
    (printf "  Source dirs: %s\n" (pr-str src-dirs))
    (when is-prf
      (println "  Generating strict framework profile view...")
      (let [result (shell/sh "bb" "profile:view" "framework")]
        (when-not (zero? (:exit result))
          (throw (ex-info "Framework profile view generation failed"
                          {:exit (:exit result) :out (:out result) :err (:err result)})))))
    (doseq [sd src-dirs]
      (when (.exists (java.io.File. sd))
        (b/copy-dir {:src-dirs [sd] :target-dir class-dir})))
    (doseq [extra-dir (case variant
                        :prf []
                        :application []
                        :prf-runnable ["data" "config" "framework/resources/prf"])]
      (when (.exists (java.io.File. extra-dir))
        (.mkdirs (java.io.File. class-dir extra-dir))
        (b/copy-dir {:src-dirs [extra-dir]
                     :target-dir (str class-dir "/" extra-dir)})))
    (.mkdirs (java.io.File. (str class-dir "/META-INF")))
    (spit (str class-dir "/META-INF/prf-runner.edn")
          (pr-str (cond-> {:variant (if is-app (str application-id) (name variant))
                           :main main-cls :version version
                           :source-only true :built-at (str (java.time.Instant/now))}
                    is-app (assoc :entry-ns entry-cls))))
    (if is-prf
      (b/jar {:class-dir class-dir :jar-file jar-file :lib lib :version version})
      (let [bootstrap-deps (pr-str '{:deps {org.clojure/clojure {:mvn/version "1.12.0"}}
                                    :paths ["scripts/cli-bootstrap"]})
            bootstrap-file (str (System/getProperty "java.io.tmpdir")
                                "/prf-bs-deps-" (System/nanoTime) ".edn")]
        (spit bootstrap-file bootstrap-deps)
        (let [bootstrap-basis (b/create-basis {:project bootstrap-file})]
          (b/compile-clj {:basis bootstrap-basis
                          :src-dirs ["scripts/cli-bootstrap"]
                          :class-dir class-dir
                          :ns-compile-command ['resolver-sim.cli-bootstrap]}))
        (io/delete-file bootstrap-file)
        (b/uber {:class-dir class-dir :uber-file jar-file :basis basis
                 :main 'resolver-sim.cli-bootstrap})))
    (write-distribution-provenance!
     jar-file (if is-app (str application-id) variant) main-cls
     (if is-app
       (assoc app-facts
              "deps_descriptor_sha256" (str "sha256:" (sha256-file project-file))
              "entry_namespace" entry-cls)
       {}))
    (b/delete {:path class-dir})
    (when deps-path (io/delete-file deps-path))
    (println "\n=== Results ===")
    (let [f (java.io.File. jar-file)]
      (when (.exists f)
        (printf "  %-50s %d KB\n" (.getName f) (quot (.length f) 1024))))
    (println "  Done.\n")
    (flush)))
