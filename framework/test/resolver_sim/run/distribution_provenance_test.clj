(ns resolver-sim.run.distribution-provenance-test
  "Distribution verification against a trusted commitment, using synthetic
   JARs built in-test with java.util.jar. No application dependency."
  (:require [clojure.data.json :as json]
            [clojure.java.io :as io]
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
       (.write (.getBytes (pr-str {:variant marker-variant :main "x"}) "UTF-8"))
       (.closeEntry)
       (.putNextEntry (java.util.jar.JarEntry. "demo/host.clj"))
       (.write (.getBytes payload "UTF-8"))
       (.closeEntry)))
   file))

(defn- sidecar-value
  "The sidecar a correct build would write for `jar`."
  [jar {:keys [variant source-revision deps-sha]}]
  (cond-> {"schema_version" "prf-distribution-provenance.v1"
           "variant" variant
           "version" "0.1.0"
           "main_class" "resolver-sim.cli-bootstrap"
           "jar_file" (.getName jar)
           "jar_sha256" (hr/sha256-ref-file (.getPath jar))
           "built_at" "2026-12-30T00:00:00Z"}
    source-revision (assoc "source_revision" source-revision)
    deps-sha (assoc "deps_descriptor_sha256" deps-sha)))

(defn- write-sidecar! [jar value]
  (let [f (io/file (str (.getPath jar) hr/provenance-sidecar-suffix))]
    (spit f (json/write-str value))
    f))

(defn- commitment-value [jar]
  {"schema_version" "prf-distribution-trust-commitment.v1"
   "jar_sha256" (hr/sha256-ref-file (.getPath jar))
   "application_id" app-id
   "source_revision" source-rev})

(defn- write-commitment! [dir value]
  (let [f (io/file dir "trusted-commitment.json")]
    (spit f (if (string? value) value (json/write-str value)))
    (.getPath f)))

(defn- app-fixture
  "An application JAR, its sidecar and a trust commitment in a fresh directory.
   The commitment lives apart from the artifact, as it would in a release."
  []
  (let [artifact-dir (temp-dir)
        trust-dir (temp-dir)
        jar (write-jar! (io/file artifact-dir "app-uber.jar") app-id)
        sidecar (write-sidecar! jar (sidecar-value jar {:variant app-id
                                                        :source-revision source-rev}))
        commitment (commitment-value jar)]
    {:jar jar :sidecar sidecar :trust-dir trust-dir
     :commitment commitment}))

(defn- verify
  ([fx] (verify fx (:commitment fx) {}))
  ([fx trusted opts]
   (dp/verify-build-sidecar (.getPath (:jar fx)) (.getPath (:sidecar fx)) trusted opts)))

(defn- rewrite-sidecar! [{:keys [sidecar]} f]
  (spit sidecar (json/write-str (f (json/read-str (slurp sidecar))))))

(deftest good-jar-verifies-against-commitment
  (let [fx (app-fixture)
        result (verify fx)]
    (is (true? (:verified? result)) (str result))
    (is (= app-id (:variant result)))
    (is (= source-rev (:source-revision result)))))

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
    (let [result (verify fx)]
      (is (false? (:verified? result)))
      (is (str/starts-with? (:reason result) "jar-sha256-mismatch")))))

(deftest consistent-substitution-of-jar-and-sidecar-is-rejected-by-commitment
  (testing "a different, self-consistent jar+sidecar pair passes internal checks but not the commitment"
    (let [fx (app-fixture)
          dir (temp-dir)
          forged (write-jar! (io/file dir "app-uber.jar") app-id "(ns forged.host)")
          forged-sidecar (write-sidecar! forged (sidecar-value forged {:variant app-id
                                                                       :source-revision source-rev}))
          forged-fx {:jar forged :sidecar forged-sidecar}]
      (is (true? (:verified? (verify forged-fx {"jar_sha256" (hr/sha256-ref-file (.getPath forged))}
                                     {})))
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
                        (write-commitment! dir (assoc (:commitment fx) "jar_sha256" "sha256:ABC"))))))))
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
    (is (str/starts-with? (:reason (verify fx)) "jar-file-mismatch"))))

(deftest wrong-schema-is-rejected
  (let [fx (app-fixture)]
    (rewrite-sidecar! fx #(assoc % "schema_version" "prf-distribution-provenance.v0"))
    (is (str/starts-with? (:reason (verify fx)) "unsupported-schema-version"))))

(deftest sidecar-variant-must-agree-with-jar-marker
  (let [fx (app-fixture)]
    (rewrite-sidecar! fx #(assoc % "variant" "other-app"))
    (is (str/starts-with? (:reason (verify fx (assoc (:commitment fx) "application_id" "other-app") {}))
                          "runner-marker-variant-mismatch"))))

(deftest application-sidecar-without-source-revision-is-rejected
  (let [dir (temp-dir)
        jar (write-jar! (io/file dir "app.jar") app-id)
        sidecar (write-sidecar! jar (sidecar-value jar {:variant app-id}))]
    (is (str/starts-with?
         (:reason (dp/verify-build-sidecar (.getPath jar) (.getPath sidecar)
                                           {"jar_sha256" (hr/sha256-ref-file (.getPath jar))} {}))
         "missing-source-revision"))))

(deftest deps-descriptor-is-checked-when-supplied
  (let [dir (temp-dir)
        deps (doto (io/file dir "deps.edn") (spit "{:paths [\"src\"]}"))
        jar (write-jar! (io/file dir "app.jar") app-id)
        sidecar (write-sidecar! jar (sidecar-value jar {:variant app-id
                                                        :source-revision source-rev
                                                        :deps-sha (hr/sha256-ref-file (.getPath deps))}))
        trusted {"jar_sha256" (hr/sha256-ref-file (.getPath jar))}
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
