(ns resolver-sim.commands.forensic-command-test
  "Generic PRF forensic command tests (no protocol dependency). They need the
   PRF checkout as the repo root, so they live in PRF."
  (:require [clojure.test :refer [deftest is]]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [resolver-sim.cli.dispatch :as dispatch]
            [resolver-sim.commands.forensic :as forensic]))

(defn- invoke [path request & options]
  (let [out (java.io.StringWriter.) err (java.io.StringWriter.)]
    (binding [*in* (java.io.StringReader. (pr-str request)) *out* out *err* err]
      (let [exit (dispatch/run (vec (concat path ["--input" "-"] options)))]
        {:exit exit :output (edn/read-string (str out)) :error (str err)}))))

(defn- temp-dir [] (.toFile (java.nio.file.Files/createTempDirectory "prf-command-" (make-array java.nio.file.attribute.FileAttribute 0))))

(defn- remove-tree! [root]
  (doseq [file (reverse (file-seq (io/file root)))] (io/delete-file file true)))

(def ^:private fixtures "/framework/test/forensic_python/fixtures")

(deftest forensic-adapter-verifies-real-golden-bundle-and-rejects-substitution
  (let [root (temp-dir)
        repo (.getCanonicalPath (io/file "."))]
    (try
      (let [unpack (shell/sh "python3" "-c"
                             "import sys,tarfile; tarfile.open(sys.argv[1]).extractall(sys.argv[2],filter='data')"
                             (str repo fixtures "/golden-bundle.tar.gz") (str root))
            request {:repo-root repo :run-dir (str (io/file root "golden-bundle"))
                     :public-key (str repo fixtures "/golden-ed25519.pub")}
            result (invoke ["forensic" "verify"] request)]
        (is (zero? (:exit unpack)))
        (is (= 0 (:exit result)) (:output result))
        (is (= "pass" (get-in result [:output :report :verify/status])))
        (let [validation (invoke ["forensic" "validate"]
                                 {:repo-root repo :bundle (:run-dir request)})]
          (is (= 1 (:exit validation)))
          (is (= "not-verified" (get-in validation [:output :report :validate/status]))))
        (spit (io/file root "golden-bundle/run-bundle-root.json") "{}")
        (is (= 1 (:exit (invoke ["forensic" "verify"] request)))))
      (finally (remove-tree! root)))))

(deftest forensic-argv-resolves-paths-against-request-and-rejects-option-injection
  (let [root (.getCanonicalPath (io/file "."))
        request {:repo-root root :run-dir "bundle with spaces;$(false)"}
        result (forensic/invocation :verify "/tmp/request.edn" request)]
    (is (= root (:root result)))
    (is (= "/tmp/bundle with spaces;$(false)" (last (:argv result))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (forensic/invocation :verify "/tmp/request.edn" (assoc request :shell "unsafe"))))))
