(ns resolver-sim.manifest.cli-test
  (:require [clojure.test :refer [deftest is]]
            [clojure.java.io :as io]
            [clojure.edn :as edn]
            [resolver-sim.manifest.adapters :as adapters]
            [resolver-sim.manifest.cli :as cli]
            [resolver-sim.manifest.definition :as definition]
            [resolver-sim.manifest.requirement-mapping :as mapping]))

(defn- sha [char]
  (str "sha256:" (apply str (repeat 64 char))))

(deftest verify-cli-checks-an-optional-application-binding-after-resolution
  (let [catalogue (adapters/load-foundation-catalogue)
        manifest (definition/build-manifest
                  {:manifest/id :test/catalogue-for-binding-check
                   :manifest/version 1
                   :manifest/profile :catalogue
                   :manifest/refs
                   [{:ref/role :concept-catalogue
                     :ref/id adapters/foundation-catalogue-id
                     :ref/schema adapters/foundation-catalogue-schema
                     :ref/root (:concept-bundle-catalogue/root catalogue)}]})
        manifest-file (io/file (System/getProperty "java.io.tmpdir")
                               (str "prf-manifest-binding-" (random-uuid) ".edn"))
        binding-file (io/file (System/getProperty "java.io.tmpdir")
                              (str "prf-application-binding-" (random-uuid) ".edn"))]
    (try
      (spit manifest-file (pr-str manifest))
      (spit binding-file (pr-str {:application {}
                                  :invocation-bindings []}))
      (let [output (with-out-str
                     (let [result (cli/verify
                                   {:cmd/args [(.getPath manifest-file)]
                                    :use-case-registry
                                    "examples/use-cases/pro-rata-allocation/registry.edn"
                                    :application-binding (.getPath binding-file)})]
                       (is (= 1 (:exit-code result)))))
            report (edn/read-string output)]
        (is (:valid? report) "manifest closure itself should resolve")
        (is (= :rejected (:application-binding/status report)))
        (is (= :manifest-profile-not-application
               (get-in report [:application-binding/result
                               :application-binding/issues 0 :issue/reason]))))
      (finally
        (.delete manifest-file)
        (.delete binding-file)))))

(deftest manifest-compare-cli-reports-mapped-external-requirement-ids
  (let [concept-ref {:ref/role :concept-catalogue
                     :ref/id :example/catalogue
                     :ref/schema :prf/concept-catalogue.v1
                     :ref/root (sha "a")}
        target-ref {:ref/role :concept
                    :ref/id :example/conservation
                    :ref/schema :prf/concept-definition.v1
                    :ref/root (sha "b")}
        build-mapping (fn [text]
                        (mapping/build
                         {:requirement-mapping/id :issuer/standard-v1
                          :requirement-mapping/issuer "Issuer claim"
                          :requirement-mapping/source
                          {:source/id "standard" :source/version "1"
                           :source/root (sha "c")}
                          :requirement-mapping/requirements
                          [{:requirement/id "REQ-1"
                            :requirement/locator "section/1"
                            :requirement/text text
                            :requirement/refs [target-ref]}]}))
        baseline-mapping (build-mapping "Conserve assets")
        candidate-mapping (build-mapping "Conserve and reconcile assets")
        build-manifest (fn [artifact]
                         (definition/build-manifest
                          {:manifest/id :example/assurance
                           :manifest/version 1
                           :manifest/profile :catalogue
                           :manifest/refs [concept-ref (mapping/reference artifact)]}))
        baseline (build-manifest baseline-mapping)
        candidate (build-manifest candidate-mapping)
        files (repeatedly 4 #(doto (io/file (System/getProperty "java.io.tmpdir")
                                            (str "prf-manifest-" (random-uuid) ".edn"))
                               .deleteOnExit))]
    (try
      (doseq [[file value] (map vector files
                                [baseline candidate [baseline-mapping]
                                 [candidate-mapping]])]
        (spit file (pr-str value)))
      (let [out (with-out-str
                  (is (= 0 (:exit-code
                            (cli/compare
                             {:cmd/args (mapv #(.getPath %) (take 2 files))
                              :baseline-requirement-mappings (.getPath (nth files 2))
                              :candidate-requirement-mappings (.getPath (nth files 3))})))))]
        (is (= ["REQ-1"]
               (get-in (edn/read-string out)
                       [:external-requirements :affected-ids]))))
      (finally
        (doseq [file files] (.delete file))))))
