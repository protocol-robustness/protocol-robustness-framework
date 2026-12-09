(ns resolver-sim.evidence.dispute-review-adapter-test
  (:require [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.edn :as edn]
            [clojure.test :refer [deftest is]]
            [resolver-sim.evidence.dispute-review-adapter :as adapter]
            [resolver-sim.commands.dx :as dx]
            [resolver-sim.cli.dispatch :as dispatch]
            [resolver-sim.dispute-review :as dispute-review])
  (:import [java.nio.file Files StandardCopyOption]))

(def ^:private pilot-dir
  "examples/dispute-review-v0/prf-dispute-review.d30b15dbd6094112801acf1065a70826")

(defn- copy-package! [source target]
  (let [source-file (io/file source)
        target-file (io/file target)]
    (doseq [file (file-seq source-file)]
      (let [relative (if (= file source-file)
                       ""
                       (.substring (.getPath file) (inc (.length (.getPath source-file)))))
            destination (io/file target-file relative)]
        (if (.isDirectory file)
          (.mkdirs destination)
          (do
            (io/make-parents destination)
            (Files/copy (.toPath file) (.toPath destination)
                        (into-array java.nio.file.CopyOption
                                    [StandardCopyOption/REPLACE_EXISTING]))))))
    (.getPath target-file)))

(deftest dispute-review-is-projectable-through-the-shared-investigation-view
  (let [views (adapter/build-investigation-views pilot-dir)
        by-status (into {} (map (fn [result]
                                  [(get-in result [:projection/view :view/finding :finding/status])
                                   result]) views))
        supported (get by-status :supported)
        contradicted (get by-status :contradicted)
        insufficient (get by-status :insufficient-evidence)
        projection (:projection/view supported)]
    (is (= 3 (count views)))
    (is (every? :projection/valid? views))
    (is (= :not-performed (:view/source-validation projection)))
    (is (= :supported (get-in projection [:view/finding :finding/status])))
    (is (= :contradicted
           (get-in contradicted [:projection/view :view/finding :finding/status])))
    (is (= :insufficient-evidence
           (get-in insufficient [:projection/view :view/finding :finding/status])))
    (is (= "2026-10-25T00:00:00Z"
           (get-in projection [:view/current-world 0 :snapshot/observed-at])))
    (is (= :locally-consistent
           (get-in projection [:view/current-world 0 :snapshot/declared-trust-class])))
    (is (= :incomplete
           (get-in projection [:view/verification 0 :verification/status])))
    (is (= 0 (get-in projection [:view/graph :graph :summary :conflict-count]))
        "different source artifacts are references, not conflicting observations")
    (is (some #(and (= :missing (:artifact/availability %))
                    (= :unestablished (:artifact/declared-trust-class %)))
              (:view/artifacts projection)))
    (is (some #(and (= :declared (get-in % [:extensions :forensic/role]))
                    (= :not-available (get-in % [:extensions :forensic/gap :gap/status]))
                    (nil? (get-in % [:extensions :forensic/observed-root])))
              (get-in projection [:view/graph :nodes])))
    (is (= :not-run (get-in projection [:view/reproduction :reproduction/status])))))

(deftest pinned-review-reconstruction-is-deterministic-and-source-read-only
  (let [package (io/file pilot-dir)
        script (io/file package "reconstruct.clj")
        result-file (io/file package "reconstruction-result.edn")
        fixture-before (slurp (io/file package "frozen-current-world.edn"))
        result-before (slurp result-file)
        {:keys [exit out err]} (shell/sh "bb" "-f" (.getName script)
                                         "frozen-current-world.edn"
                                         :dir (.getPath package))]
    (is (= 0 exit) err)
    (is (= result-before out))
    (is (= fixture-before (slurp (io/file package "frozen-current-world.edn"))))
    (is (= result-before (slurp result-file)))
    (is (= :not-run
           (get-in (first (adapter/build-investigation-views pilot-dir))
                   [:projection/view :view/reproduction :reproduction/status])))))

(deftest dx-inspect-presents-the-second-domain-through-the-shared-view
  (let [output (java.io.StringWriter.)
        result (binding [*out* output]
                 (dx/inspect {:review pilot-dir}))
        projections (edn/read-string (.toString output))]
    (is (= 0 (:exit-code result)))
    (is (= 3 (count projections)))
    (is (every? :projection/valid? projections))
    (is (every? #(= :not-performed
                    (get-in % [:projection/view :view/evidence-authentication]))
                projections))))

(deftest registered-dx-inspect-command-accepts-a-review-package
  (let [output (java.io.StringWriter.)
        exit-code (binding [*out* output]
                    (dispatch/run ["dx" "inspect" "--review" pilot-dir]))
        projections (edn/read-string (.toString output))]
    (is (= 0 exit-code))
    (is (= 3 (count projections)))
    (is (every? :projection/valid? projections))))

(deftest empty-incomplete-review-does-not-look-like-successful-inspection
  (let [base (Files/createTempDirectory "empty-dispute-review"
                                        (make-array java.nio.file.attribute.FileAttribute 0))
        package (dispute-review/initialize! {:target "incomplete" :scope "no findings yet"} base)
        output (java.io.StringWriter.)
        result (binding [*out* output]
                 (dx/inspect {:review (:directory package)}))]
    (is (= 1 (:exit-code result)))
    (is (.contains (.toString output) ":error"))))

(deftest changed-pilot-source-is-reported-failed-not-available
  (let [tmp (Files/createTempDirectory "dispute-review-adapter" (make-array java.nio.file.attribute.FileAttribute 0))
        copied (copy-package! pilot-dir (.toString tmp))
        source (io/file copied "frozen-current-world.edn")]
    (spit source (str (slurp source) "\n; changed after pinning\n"))
    (let [views (adapter/build-investigation-views copied)
          view (:projection/view (first views))
          command-output (java.io.StringWriter.)
          cli-result (binding [*out* command-output]
                       (dx/inspect {:review copied}))]
      (is (every? :projection/valid? views))
      (is (= :failed (get-in view [:view/verification 0 :verification/status])))
      (is (some #(= :failed (:artifact/availability %)) (:view/artifacts view)))
      (is (= :not-performed (:view/evidence-authentication view)))
      (is (= 1 (:exit-code cli-result)) "failed source identities must produce a failing CLI exit"))
    (doseq [file (reverse (file-seq (.toFile tmp)))]
      (Files/deleteIfExists (.toPath file)))))
