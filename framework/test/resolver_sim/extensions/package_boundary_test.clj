(ns resolver-sim.extensions.package-boundary-test
  "Keep package runtime imports and project paths behind the versioned core API."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]))

(def ^:private packages
  [{:id :force-authorisation
    :root "../../prf-extensions/packages/force-authorisation"
    :source "../../prf-extensions/packages/force-authorisation/src"}
   {:id :held-custody
    :root "../../prf-extensions/packages/held-custody"
    :source "../../prf-extensions/packages/held-custody/src"}])

(def ^:private public-core-api
  #{'resolver-sim.extensions.api.v1
    'resolver-sim.extensions.api.pro-rata.v1
    'resolver-sim.extensions.api.protocol.v1
    'resolver-sim.protocols.protocol})

(def ^:private api-implementation-dependencies
  #{'resolver-sim.assurance.force-authorisation
    'resolver-sim.assurance.held-admission
    'resolver-sim.configuration-head
    'resolver-sim.evidence.artifact
    'resolver-sim.hash.canonical
    'resolver-sim.hash.reference
    'resolver-sim.hash.sequence
    'resolver-sim.sensitivity.sentinel
    'resolver-sim.extensions.api.protocol.v1})

(def ^:private protocol-api-implementation-dependencies
  #{'resolver-sim.protocols.registry})

(def ^:private pro-rata-api-implementation-dependencies
  #{'resolver-sim.evidence.node
    'resolver-sim.pro-rata.allocation
    'resolver-sim.pro-rata.evidence
    'resolver-sim.pro-rata.evaluation})

(defn- source-files [root]
  (->> (file-seq (io/file root))
       (filter #(.isFile %))
       (filter #(= ".clj" (subs (.getName %) (max 0 (- (count (.getName %)) 4)))))))

(defn- resolver-sim-requires [source]
  (->> (re-seq #"\[\s*(resolver-sim(?:\.[A-Za-z0-9_-]+)+)" source)
       (map (comp symbol second))
       set))

(defn- package-owned-namespace? [source-root namespace]
  (let [relative (-> (str namespace)
                     (str/replace "." "/")
                     (str/replace "-" "_")
                     (str ".clj"))]
    (.isFile (io/file source-root relative))))

(deftest package-runtime-depends-only-on-the-versioned-core-api
  (doseq [{:keys [id source]} packages
          file (source-files source)]
    (let [contents (slurp file)
          requires (resolver-sim-requires contents)]
      (is (every? #(or (public-core-api %)
                       (package-owned-namespace? source %))
                  requires)
          (str id " runtime source " (.getPath file)
               " may import only the versioned core API or its own package; found "
               requires)))))

(deftest public-core-api-is-the-only-package-facing-core-namespace
  (let [core-requires (resolver-sim-requires
                       (slurp "framework/src/resolver_sim/extensions/api/v1.clj"))
        pro-rata-requires (resolver-sim-requires
                           (slurp "framework/src/resolver_sim/extensions/api/pro_rata/v1.clj"))]
    (is (= api-implementation-dependencies core-requires)
        "Review any change to the internal dependency closure of extension API v1")
    (is (= pro-rata-api-implementation-dependencies pro-rata-requires)
        "Review any change to the internal dependency closure of pro-rata API v1")
    (is (= protocol-api-implementation-dependencies
           (resolver-sim-requires
            (slurp "framework/src/resolver_sim/extensions/api/protocol/v1.clj")))
        "Review any change to the internal dependency closure of protocol API v1")))

(deftest package-runtime-and-test-paths-are-separated
  (doseq [{:keys [id root]} packages]
    (let [{:keys [paths aliases]} (edn/read-string (slurp (str root "/deps.edn")))]
      (is (= ["src"] paths) (str id " runtime paths must contain source only"))
      (is (= "test" (first (get-in aliases [:test :extra-paths])))
          (str id " tests must require the explicit :test alias"))
      (is (every? #{"test" "../../src"} (get-in aliases [:test :extra-paths]))
          (str id " test alias has an unexpected source path")))))

(deftest source-candidate-is-registered-without-claiming-release
  (let [catalog (edn/read-string (slurp "framework/packages/module-boundaries.edn"))
        candidate (get-in catalog [:package-contracts :prf-extension-api-v1])
        manifest (edn/read-string
                  (slurp "framework/packages/prf-extension-api-v1/DEPENDENCIES.edn"))]
    (is (= 'resolver-sim.extensions.api.v1 (:public-namespace candidate)))
    (is (= ['resolver-sim.extensions.api.pro-rata.v1
            'resolver-sim.extensions.api.protocol.v1
            'resolver-sim.protocols.protocol]
           (:additional-public-namespaces candidate)))
    (is (= 'resolver-sim.extensions.api.pro-rata.v1
           (get-in manifest [:additional-public-api 0 :namespace])))
    (is (= 'resolver-sim.extensions.api.protocol.v1
           (get-in manifest [:additional-public-api 1 :namespace])))
    (is (= 'resolver-sim.protocols.protocol
           (get-in manifest [:additional-public-api 2 :namespace])))
    (is (some #{:portable-pro-rata-evaluation.v1} (:api candidate)))
    (is (= :in-tree-source-candidate (:status candidate)))
    (is (= "framework/packages/prf-extension-api-v1/DEPENDENCIES.edn"
           (:dependency-manifest candidate)))
    (is (false? (get-in candidate [:qualification :released-artifact?])))
    (is (false? (get-in candidate [:qualification :immutable-coordinate?])))
    (is (= :in-tree-source-candidate (:package/status manifest)))
    (is (false? (get-in manifest [:source-layout :independently-released?])))
    (is (nil? (get-in manifest [:publication :dependency-coordinate])))))
