(ns build
  "Build the PRF framework and runnable distributions.

   Variants:
     :prf — strict framework profile/view library, with no executable entry point
     :prf-runnable — framework plus the unified CLI bootstrapper
     :sew — Sew-enabled runnable distribution using the pinned :with-sew deps alias

   Usage:
     clojure -T:build uberjar :variant prf
     clojure -T:build uberjar :variant prf-runnable
     clojure -T:build uberjar :variant sew"
  (:require [clojure.data.json :as json]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.tools.build.api :as b]))

(def version "0.1.0")

(defn- jar-build-instant []
  (if-let [source-date-epoch (System/getenv "SOURCE_DATE_EPOCH")]
    (try
      (java.time.Instant/ofEpochSecond (Long/parseLong source-date-epoch))
      (catch NumberFormatException e
        (throw (ex-info "SOURCE_DATE_EPOCH must be an integer Unix timestamp"
                        {:source-date-epoch source-date-epoch}
                        e))))
    (java.time.Instant/now)))

(defn- sha256-file [file]
  (let [digest (java.security.MessageDigest/getInstance "SHA-256")]
    (with-open [in (io/input-stream file)]
      (let [buffer (byte-array 8192)]
        (loop [read (.read in buffer)]
          (when (pos? read)
            (.update digest buffer 0 read)
            (recur (.read in buffer))))))
    (format "%064x" (java.math.BigInteger. 1 (.digest digest)))))

(defn- write-distribution-provenance! [jar-file variant main-class]
  (let [jar (io/file jar-file)
        target (io/file (str jar-file ".provenance.json"))
        value {"schema_version" "prf-distribution-provenance.v1"
               "variant" (name variant)
               "version" version
               "main_class" (str main-class)
               "jar_file" (.getName jar)
               "jar_sha256" (str "sha256:" (sha256-file jar))
               "built_at" (str (java.time.Instant/now))}]
    (spit target (json/write-str value))
    (println "  Wrote distribution provenance:" (.getName target))
    value))

(defn uberjar
  [{:keys [variant main output]
    :or {variant "prf" main nil}}]
  (let [variant (cond
                  (keyword? variant) variant
                  (string? variant) (keyword variant)
                  (instance? clojure.lang.Symbol variant) (keyword (name variant))
                  :else (throw (ex-info "Unsupported variant type" {:variant variant})))
        _ (when-not (#{:prf :prf-runnable :sew} variant)
            (throw (ex-info "Unknown JAR build variant"
                            {:variant variant :supported [:prf :prf-runnable :sew]})))
        is-prf (= variant :prf)
        main-cls (when-not is-prf (or main "resolver-sim.cli-bootstrap"))
        lib (symbol (str "resolver-sim/prf-runner-" (name variant)))
        deps-str (pr-str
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
                            "yield_runtime_src" "pro-rata/contract-source" "framework/resources"]})
        deps-path (when-not (= variant :sew)
                    (str (System/getProperty "java.io.tmpdir")
                         "/prf-build-deps-" (System/nanoTime) ".edn"))
        _ (when deps-path (spit deps-path deps-str))
        basis (if (= variant :sew)
                (b/create-basis {:project "deps.edn" :aliases [:with-sew :with-concepts]})
                (b/create-basis {:project deps-path}))
        src-dirs (case variant
                   :prf [".profile-view/framework"]
                   :prf-runnable ["framework/src" "framework/packages/prf-execution/clj/src"
                                  "yield_runtime_src"
                                  "pro-rata/contract-source" "framework/resources"
                                  "evaluation/scenarios"]
                   :sew ["framework/src" "framework/packages/prf-execution/clj/src"
                         "yield_runtime_src"
                         "pro-rata/contract-source" "framework/resources"
                         "evaluation/scenarios" "evaluation/benchmarks"
                         "evaluation/suites" "protocols_src"])
        class-dir (str (System/getProperty "java.io.tmpdir")
                       "/prf-build-" (System/nanoTime))
        jar-file (or output
                     (case variant
                       :prf "target/prf.jar"
                       :prf-runnable "target/prf-runnable.jar"
                       :sew "target/prf-runner-sew-0.1.0-uber.jar"))]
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
                        :prf-runnable ["data" "config" "framework/resources/prf"]
                        :sew ["data" "config" "framework/resources/prf"])]
      (when (.exists (java.io.File. extra-dir))
        (.mkdirs (java.io.File. class-dir extra-dir))
        (b/copy-dir {:src-dirs [extra-dir]
                     :target-dir (str class-dir "/" extra-dir)})))
    (.mkdirs (java.io.File. (str class-dir "/META-INF")))
    (spit (str class-dir "/META-INF/prf-runner.edn")
          (pr-str {:variant (name variant) :main main-cls :version version
                   :source-only true :built-at (str (jar-build-instant))}))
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
    (write-distribution-provenance! jar-file variant main-cls)
    (b/delete {:path class-dir})
    (when deps-path (io/delete-file deps-path))
    (println "\n=== Results ===")
    (let [f (java.io.File. jar-file)]
      (when (.exists f)
        (printf "  %-50s %d KB\n" (.getName f) (quot (.length f) 1024))))
    (println "  Done.\n")
    (flush)))
