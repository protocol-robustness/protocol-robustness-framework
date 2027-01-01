(ns resolver-sim.run.distribution-provenance-test
  "Distribution verification against a trusted commitment, using synthetic
   JARs built in-test with java.util.jar. No application dependency."
  (:require [clojure.data.json :as json]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.commands.verify-distribution :as verify-command]
            [resolver-sim.hash.reference :as hr]
            [resolver-sim.run.distribution-provenance :as dp]))

(def ^:private source-rev (apply str (repeat 40 "a")))
(def ^:private app-id "demo-app")

(defn- temp-dir []
  (.toFile (java.nio.file.Files/createTempDirectory
            "dist-verify-test" (make-array java.nio.file.attribute.FileAttribute 0))))

(defn- write-jar!
  "A JAR whose runner marker names `marker-variant` and whose one payload
   entry has text `payload`."
  ([file marker-variant]
   (write-jar! file marker-variant "(ns demo.host)"))
  ([file marker-variant payload]
   (with-open [out (java.util.jar.JarOutputStream. (io/output-stream file))]
     (doto out
       (.putNextEntry (java.util.jar.JarEntry. hr/prf-runner-edn-path))
       (.write (.getBytes (pr-str {:variant marker-variant :main "x" :entry-ns "demo.host"}) "UTF-8"))
       (.closeEntry)
       (.putNextEntry (java.util.jar.JarEntry. "demo/host.clj"))
       (.write (.getBytes payload "UTF-8"))
       (.closeEntry)))
   file))

(defn- sidecar-value
  "The sidecar a correct build would write for `jar`."
  [jar {:keys [variant source-revision deps-sha dirty? entry-ns]}]
  {"schema_version" "prf-distribution-provenance.v1"
   "variant" variant
   "version" "0.1.0"
   "main_class" "resolver-sim.cli-bootstrap"
   "jar_file" (.getName jar)
   "jar_sha256" (hr/sha256-ref-file (.getPath jar))
   "built_at" "2026-12-30T00:00:00Z"
   "source_revision" source-revision
   "source_tree_dirty" (if (nil? dirty?) false dirty?)
   "deps_descriptor_sha256" (or deps-sha (str "sha256:" (apply str (repeat 64 "b"))))
   "entry_namespace" (or entry-ns "demo.host")})

(defn- write-sidecar! [jar value]
  (let [f (io/file (str (.getPath jar) hr/provenance-sidecar-suffix))]
    (spit f (json/write-str value))
    f))

(defn- commitment-value [jar sidecar application-id]
  {"schema_version" "prf-distribution-trust-commitment.v1"
   "jar_sha256" (hr/sha256-ref-file (.getPath jar))
   "provenance_sha256" (hr/sha256-ref-file (.getPath sidecar))
   "application_id" application-id
   "source_revision" source-rev})

(defn- write-commitment! [dir value]
  (let [f (io/file dir "trusted-commitment.json")]
    (spit f (if (string? value) value (json/write-str value)))
    (.getPath f)))

(defn- app-fixture
  "An application JAR, its sidecar and a trust commitment in a fresh directory.
   The commitment lives apart from the artifact, as it would in a release."
  ([] (app-fixture app-id))
  ([application-id]
   (let [artifact-dir (temp-dir)
         trust-dir (temp-dir)
         jar (write-jar! (io/file artifact-dir "app-uber.jar") application-id)
         sidecar (write-sidecar! jar (sidecar-value jar {:variant application-id
                                                         :source-revision source-rev}))
         commitment (commitment-value jar sidecar application-id)]
     {:jar jar :sidecar sidecar :trust-dir trust-dir
      :commitment commitment})))

(defn- verify
  ([fx] (verify fx (:commitment fx) {}))
  ([fx trusted opts]
   (dp/verify-build-sidecar (.getPath (:jar fx)) (.getPath (:sidecar fx)) trusted opts)))

(defn- rewrite-sidecar! [{:keys [sidecar]} f]
  (spit sidecar (json/write-str (f (json/read-str (slurp sidecar))))))

(defn- recommit-sidecar [fx trusted]
  (assoc trusted "provenance_sha256" (hr/sha256-ref-file (.getPath (:sidecar fx)))))

(deftest good-jar-verifies-against-commitment
  (let [fx (app-fixture)
        result (verify fx)]
    (is (true? (:verified? result)) (str result))
    (is (= app-id (:variant result)))
    (is (= source-rev (:source-revision result)))))

(deftest application-id-may-match-a-legacy-prf-variant
  (doseq [application-id ["prf" "prf-runnable"]]
    (let [fx (app-fixture application-id)
          result (verify fx)]
      (is (true? (:verified? result)) (str application-id " " result))
      (is (= application-id (:variant result)))
      (is (= source-rev (:source-revision result))))))

(deftest one-appended-byte-is-rejected
  (let [fx (app-fixture)]
    (with-open [out (java.io.FileOutputStream. (:jar fx) true)]
      (.write out (int \x)))
    (let [result (verify fx)]
      (is (false? (:verified? result)))
      (is (str/starts-with? (:reason result) "trusted-jar-sha256-mismatch")))))

(deftest swapped-sidecar-jar-sha256-is-rejected
  (let [fx (app-fixture)
        other (write-jar! (io/file (temp-dir) "other.jar") app-id "(ns other.host)")]
    (rewrite-sidecar! fx #(assoc % "jar_sha256" (hr/sha256-ref-file (.getPath other))))
    (let [result (verify fx (recommit-sidecar fx (:commitment fx)) {})]
      (is (false? (:verified? result)))
      (is (str/starts-with? (:reason result) "jar-sha256-mismatch")))))

(deftest sidecar-substitution-is-rejected-by-trusted-commitment
  (let [fx (app-fixture)]
    (rewrite-sidecar! fx #(assoc % "source_tree_dirty" true))
    (let [result (verify fx)]
      (is (false? (:verified? result)))
      (is (str/starts-with? (:reason result) "trusted-provenance-sha256-mismatch")))))

(deftest consistent-substitution-of-jar-and-sidecar-is-rejected-by-commitment
  (testing "a different, self-consistent jar+sidecar pair passes internal checks but not the commitment"
    (let [fx (app-fixture)
          dir (temp-dir)
          forged (write-jar! (io/file dir "app-uber.jar") app-id "(ns forged.host)")
          forged-sidecar (write-sidecar! forged (sidecar-value forged {:variant app-id
                                                                       :source-revision source-rev}))
          forged-fx {:jar forged :sidecar forged-sidecar}
          forged-trusted {"jar_sha256" (hr/sha256-ref-file (.getPath forged))
                          "provenance_sha256" (hr/sha256-ref-file (.getPath forged-sidecar))}]
      (is (true? (:verified? (verify forged-fx forged-trusted {})))
          "internal consistency alone accepts the forged pair")
      (let [result (verify forged-fx (:commitment fx) {})]
        (is (false? (:verified? result)))
        (is (str/starts-with? (:reason result) "trusted-jar-sha256-mismatch"))))))

(deftest missing-or-invalid-commitment-fails-closed
  (let [fx (app-fixture)]
    (testing "no commitment map"
      (is (str/starts-with? (:reason (verify fx nil {})) "trusted-commitment-missing")))
    (testing "commitment file cases"
      (let [dir (:trust-dir fx)]
        (is (str/starts-with? (:error (dp/read-trust-commitment (str dir "/absent.json")))
                              "trusted-commitment-not-found"))
        (is (= "trusted-commitment-unreadable"
               (:error (dp/read-trust-commitment (write-commitment! dir "{not json")))))
        (is (= "trusted-commitment-unsupported-schema"
               (:error (dp/read-trust-commitment
                        (write-commitment! dir (assoc (:commitment fx) "schema_version" "x"))))))
        (is (= "trusted-commitment-malformed-jar-sha256"
               (:error (dp/read-trust-commitment
                        (write-commitment! dir (assoc (:commitment fx) "jar_sha256" "sha256:ABC"))))))
        (is (= "trusted-commitment-malformed-provenance-sha256"
               (:error (dp/read-trust-commitment
                        (write-commitment! dir (assoc (:commitment fx) "provenance_sha256" "sha256:ABC"))))))))
    (testing "command without --trusted-commitment exits 2"
      (is (= 2 (:exit-code (verify-command/run {:jar (.getPath (:jar fx))
                                                :sidecar (.getPath (:sidecar fx))})))))
    (testing "command with unreadable commitment exits 1"
      (let [bad (write-commitment! (:trust-dir fx) "not json")]
        (is (= 1 (:exit-code (verify-command/run {:jar (.getPath (:jar fx))
                                                  :sidecar (.getPath (:sidecar fx))
                                                  :trusted-commitment bad}))))))))

(deftest commitment-application-and-revision-are-enforced
  (let [fx (app-fixture)]
    (is (str/starts-with? (:reason (verify fx (assoc (:commitment fx) "application_id" "other-app") {}))
                          "trusted-application-id-mismatch"))
    (is (str/starts-with? (:reason (verify fx (assoc (:commitment fx) "source_revision" (apply str (repeat 40 "b"))) {}))
                          "trusted-source-revision-mismatch"))))

(deftest wrong-jar-file-name-is-rejected
  (let [fx (app-fixture)]
    (rewrite-sidecar! fx #(assoc % "jar_file" "some-other.jar"))
    (is (str/starts-with? (:reason (verify fx (recommit-sidecar fx (:commitment fx)) {})) "jar-file-mismatch"))))

(deftest wrong-schema-is-rejected
  (let [fx (app-fixture)]
    (rewrite-sidecar! fx #(assoc % "schema_version" "prf-distribution-provenance.v0"))
    (is (str/starts-with? (:reason (verify fx (recommit-sidecar fx (:commitment fx)) {})) "unsupported-schema-version"))))

(deftest sidecar-variant-must-agree-with-jar-marker
  (let [fx (app-fixture)]
    (rewrite-sidecar! fx #(assoc % "variant" "other-app"))
    (is (str/starts-with? (:reason (verify fx (recommit-sidecar fx
                                                                (assoc (:commitment fx) "application_id" "other-app")) {}))
                          "runner-marker-variant-mismatch"))))

(deftest entry-namespace-must-match-runner-marker
  (let [fx (app-fixture)]
    (rewrite-sidecar! fx #(assoc % "entry_namespace" "demo.other"))
    (let [result (verify fx (recommit-sidecar fx (:commitment fx)) {})]
      (is (false? (:verified? result)))
      (is (str/starts-with? (:reason result) "runner-marker-entry-namespace-mismatch")))))

(deftest application-provenance-fields-are-validated
  (let [fx (app-fixture)]
    (doseq [[field value reason]
            [["source_revision" "bad" "malformed-source-revision"]
             ["source_tree_dirty" "false" "malformed-source-tree-dirty"]
             ["deps_descriptor_sha256" "sha256:bad" "malformed-deps-descriptor-sha256"]]]
      (rewrite-sidecar! fx #(assoc % field value))
      (let [result (verify fx (recommit-sidecar fx (dissoc (:commitment fx) "source_revision")) {})]
        (is (false? (:verified? result)) field)
        (is (str/starts-with? (:reason result) reason) (str field " " (:reason result))))
      (rewrite-sidecar! fx #(assoc % field (get (sidecar-value (:jar fx)
                                                               {:variant app-id :source-revision source-rev}) field))))))

(deftest application-sidecar-without-source-revision-is-rejected
  (let [dir (temp-dir)
        jar (write-jar! (io/file dir "app.jar") app-id)
        sidecar (write-sidecar! jar (sidecar-value jar {:variant app-id}))]
    (is (str/starts-with?
         (:reason (dp/verify-build-sidecar (.getPath jar) (.getPath sidecar)
                                           {"jar_sha256" (hr/sha256-ref-file (.getPath jar))
                                            "provenance_sha256" (hr/sha256-ref-file (.getPath sidecar))} {}))
         "malformed-source-revision"))))

(deftest deps-descriptor-is-checked-when-supplied
  (let [dir (temp-dir)
        deps (doto (io/file dir "deps.edn") (spit "{:paths [\"src\"]}"))
        jar (write-jar! (io/file dir "app.jar") app-id)
        sidecar (write-sidecar! jar (sidecar-value jar {:variant app-id
                                                        :source-revision source-rev
                                                        :deps-sha (hr/sha256-ref-file (.getPath deps))}))
        trusted {"jar_sha256" (hr/sha256-ref-file (.getPath jar))
                 "provenance_sha256" (hr/sha256-ref-file (.getPath sidecar))}
        verify-deps (fn [] (dp/verify-build-sidecar (.getPath jar) (.getPath sidecar) trusted
                                                    {:deps-path (.getPath deps)}))]
    (is (true? (:verified? (verify-deps))))
    (spit deps "{:paths [\"src\" \"extra\"]}")
    (is (str/starts-with? (:reason (verify-deps)) "deps-descriptor-mismatch"))))

(deftest verify-command-exit-codes
  (let [fx (app-fixture)
        args {:jar (.getPath (:jar fx)) :sidecar (.getPath (:sidecar fx))
              :trusted-commitment (write-commitment! (:trust-dir fx) (:commitment fx))}]
    (testing "verified prints PASS and exits 0"
      (let [out (with-out-str (is (= 0 (:exit-code (verify-command/run args)))))]
        (is (str/starts-with? out "PASS"))))
    (testing "tampered jar exits 1 with the reason"
      (with-open [out (java.io.FileOutputStream. (:jar fx) true)]
        (.write out (int \y)))
      (let [result (verify-command/run args)]
        (is (= 1 (:exit-code result)))
        (is (str/includes? (:message result) "trusted-jar-sha256-mismatch"))))
    (testing "missing required options exit 2"
      (is (= 2 (:exit-code (verify-command/run {:jar (:jar args)})))))))

(deftest application-build-requires-clean-source-unless-allowed
  (let [dir (temp-dir)
        project (io/file dir "deps.edn")
        entry-file (io/file dir "demo/host.clj")
        dirty-file (io/file dir "uncommitted.txt")
        output (io/file dir "demo-app.jar")
        root (System/getProperty "user.dir")
        git (fn [& args] (apply shell/sh "git" "-C" (.getPath dir) args))
        build (fn [allow-dirty?]
                (shell/sh "clojure" "-T:build" "uberjar"
                          ":variant" "application"
                          ":project" (pr-str (.getPath project))
                          ":application-id" (pr-str "demo-app")
                          ":entry-ns" "demo.host"
                          ":output" (pr-str (.getPath output))
                          ":allow-dirty" (str allow-dirty?)
                          :dir root))]
    (.mkdirs (.getParentFile entry-file))
    (spit project "{:paths [\".\"] :deps {org.clojure/clojure {:mvn/version \"1.12.0\"}}}")
    (spit entry-file "(ns demo.host)\n(defn -main [& _])\n")
    (is (zero? (:exit (shell/sh "git" "init" "-q" :dir (.getPath dir)))))
    (is (zero? (:exit (git "config" "user.email" "test@example.invalid"))))
    (is (zero? (:exit (git "config" "user.name" "Build Test"))))
    (is (zero? (:exit (git "add" "deps.edn" "demo/host.clj"))))
    (is (zero? (:exit (git "commit" "-q" "-m" "initial"))))
    (spit dirty-file "changed after commit\n")
    (testing "dirty application source is rejected by default"
      (let [result (build false)]
        (is (not (zero? (:exit result))) (str result))
        (is (str/includes? (str (:err result) (:out result)) "uncommitted changes"))))
    (testing ":allow-dirty builds a sidecar with the source revision and dirty status"
      (let [revision (:out (git "rev-parse" "HEAD"))
            result (build true)
            sidecar (io/file (str (.getPath output) ".provenance.json"))
            value (when (.isFile sidecar) (json/read-str (slurp sidecar)))]
        (is (zero? (:exit result)) (str result))
        (is (= (str/trim revision) (get value "source_revision")))
        (is (true? (get value "source_tree_dirty")))
        (is (= "demo.host" (get value "entry_namespace")))))))
