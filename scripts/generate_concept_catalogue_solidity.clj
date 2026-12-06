(ns scripts.generate-concept-catalogue-solidity
  "Generate the Solidity view of the pinned PRF concept catalogue."
  (:gen-class)
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [resolver-sim.concepts.bundles :as bundles]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as reference]))

(def output-path "contracts/src/ConceptCatalogueV1.sol")
(def lock-path "framework/resources/prf/concept-catalogue-lock.edn")
(def registry-path "resource:concepts/registry.edn")

(defn- hex [bytes]
  (apply str (map #(format "%02x" (bit-and (int %) 0xff)) bytes)))

(defn- sha256-hex [bytes]
  (hex (canonical/hash-bytes bytes)))

(defn- constant-name [id]
  (-> (subs (str id) 1)
      (str/replace "/" "_")
      (str/replace #"[^A-Za-z0-9_]" "_")
      str/upper-case))

(defn- concept-id-hex [id]
  (let [text (subs (str id) 1)
        bytes (.getBytes text java.nio.charset.StandardCharsets/UTF_8)]
    (sha256-hex bytes)))

(defn validate-catalogue!
  "Fail closed unless catalogue identity, membership, and order match the lock."
  [expected-root actual-root expected-count expected-order concepts]
  (let [ids (mapv :concept/id concepts)]
    (when-not (= expected-root actual-root)
      (throw (ex-info "resolved catalogue does not match PRF source lock"
                      {:expected expected-root :actual actual-root})))
    (when-not (and (reference/valid-sha256-ref? expected-root)
                   (reference/valid-sha256-ref? actual-root))
      (throw (ex-info "catalogue root is not a canonical SHA-256 reference"
                      {:expected expected-root :actual actual-root})))
    (when-not (= expected-count (count concepts))
      (throw (ex-info "catalogue does not match locked concept count"
                      {:expected expected-count :actual (count concepts)})))
    (when (some nil? ids)
      (throw (ex-info "catalogue contains a concept without an ID" {})))
    (when-not (= (count ids) (count (distinct ids)))
      (throw (ex-info "catalogue contains duplicate concept IDs" {:ids ids})))
    (when-not (= expected-order ids)
      (throw (ex-info "catalogue concept order differs from the authoritative lock"
                      {:expected expected-order :actual ids})))
    concepts))

(defn- render [catalogue-root concepts]
  (let [names (mapv (comp constant-name :concept/id) concepts)]
    (when-not (= (count names) (count (distinct names)))
      (throw (ex-info "concept IDs collide after Solidity identifier conversion" {})))
    (str
     "// SPDX-License-Identifier: Apache-2.0\n"
     "pragma solidity ^0.8.20;\n\n"
     "/**\n"
     " * @notice Generated from the pinned PRF concept catalogue. Do not edit by hand.\n"
     " * @dev Per-concept hashes use SHA-256 over PRF canonical binary encoding of\n"
     " *      each source definition (package-injected :concept/owner is excluded).\n"
     " *      IDs are SHA-256 of the UTF-8 namespaced ID, without the leading colon.\n"
     " */\n"
     "library ConceptCatalogueV1 {\n"
     (format "    uint256 internal constant CONCEPT_COUNT = %d;\n" (count concepts))
     (format "    bytes32 internal constant CATALOGUE_ROOT = 0x%s;\n\n" catalogue-root)
     (apply str
            (map (fn [concept name]
                   (let [id (:concept/id concept)
                         definition (canonical/project-committable-content
                                     (dissoc concept :concept/owner))
                         id-hash (concept-id-hex id)
                         definition-hash (sha256-hex (canonical/canonical-bytes definition))]
                     (str (format "    // %s\n" id)
                          (format "    bytes32 internal constant ID_%s =\n        0x%s;\n" name id-hash)
                          (format "    bytes32 internal constant DEFINITION_%s =\n        0x%s;\n\n"
                                  name definition-hash))))
                 concepts names))
     "    error IndexOutOfBounds(uint256 index);\n\n"
     "    function conceptIdAt(uint256 index) internal pure returns (bytes32) {\n"
     (apply str (map-indexed (fn [i concept]
                               (format "        if (index == %d) return ID_%s;\n"
                                       i (constant-name (:concept/id concept)))) concepts))
     "        revert IndexOutOfBounds(index);\n"
     "    }\n\n"
     "    function definitionHashAt(uint256 index) internal pure returns (bytes32) {\n"
     (apply str (map-indexed (fn [i concept]
                               (format "        if (index == %d) return DEFINITION_%s;\n"
                                       i (constant-name (:concept/id concept)))) concepts))
     "        revert IndexOutOfBounds(index);\n"
     "    }\n"
     "}\n")))

(defn- expected-entries [concepts]
  (mapv (fn [concept]
          (let [id (:concept/id concept)
                definition (canonical/project-committable-content
                            (dissoc concept :concept/owner))]
            {:name (constant-name id)
             :id-hash (concept-id-hex id)
             :definition-hash (sha256-hex (canonical/canonical-bytes definition))}))
        concepts))

(defn generate-source
  "Render deterministic Solidity for a validated catalogue root and ordered concepts."
  [catalogue-root concepts]
  (render catalogue-root concepts))

(defn verify-rendered!
  "Verify every generated contract value against independently loaded data."
  [source catalogue-root concepts]
  (let [actual-root (some->> (re-find #"CATALOGUE_ROOT = 0x([0-9a-f]{64});" source) second)
        actual-count (some->> (re-find #"CONCEPT_COUNT = (\d+);" source) second Long/parseLong)
        ids (mapv second (re-seq #"bytes32 internal constant ID_([A-Z0-9_]+) =\s*0x[0-9a-f]{64};" source))
        id-lookups (mapv (fn [[_ index name]] [(Long/parseLong index) name])
                         (re-seq #"if \(index == (\d+)\) return ID_([A-Z0-9_]+);" source))
        definition-lookups (mapv (fn [[_ index name]] [(Long/parseLong index) name])
                                 (re-seq #"if \(index == (\d+)\) return DEFINITION_([A-Z0-9_]+);" source))
        definitions (into {} (map (fn [[_ name digest]] [name digest])
                                  (re-seq #"bytes32 internal constant DEFINITION_([A-Z0-9_]+) =\s*0x([0-9a-f]{64});" source)))
        id-values (into {} (map (fn [[_ name digest]] [name digest])
                                (re-seq #"bytes32 internal constant ID_([A-Z0-9_]+) =\s*0x([0-9a-f]{64});" source)))
        expected (expected-entries concepts)
        expected-names (mapv :name expected)]
    (when-not (= catalogue-root actual-root)
      (throw (ex-info "Solidity catalogue root mismatch" {:expected catalogue-root :actual actual-root})))
    (when-not (= (count concepts) actual-count)
      (throw (ex-info "Solidity concept count mismatch" {:expected (count concepts) :actual actual-count})))
    (when-not (= expected-names ids)
      (throw (ex-info "Solidity concept IDs are missing, duplicated, or reordered"
                      {:expected expected-names :actual ids})))
    (when-not (= (mapv vector (range (count expected)) expected-names) id-lookups)
      (throw (ex-info "Solidity concept ID lookup order is incorrect" {:actual id-lookups})))
    (when-not (= (mapv vector (range (count expected)) expected-names) definition-lookups)
      (throw (ex-info "Solidity definition-hash lookup order is incorrect"
                      {:actual definition-lookups})))
    (doseq [{:keys [name id-hash definition-hash]} expected]
      (when-not (= id-hash (get id-values name))
        (throw (ex-info "Solidity concept ID hash mismatch" {:name name})))
      (when-not (= definition-hash (get definitions name))
        (throw (ex-info "Solidity concept definition hash mismatch" {:name name}))))
    (when-not (= (count expected) (count definitions) (count id-values))
      (throw (ex-info "Solidity has unexpected or duplicate concept constants"
                      {:expected (count expected) :ids (count id-values)
                       :definitions (count definitions)})))
    true))

(defn -main [& args]
  (let [check? (= ["--check"] (vec args))
        write? (or (empty? args) (= ["--write"] (vec args)))]
    (when-not (or check? write?)
      (throw (ex-info "usage: clojure -M -m scripts.generate-concept-catalogue-solidity [--write|--check]" {})))
    (let [lock (edn/read-string (slurp lock-path))
          catalogue (bundles/load-bundles registry-path)
          actual-root (:concept-bundle-catalogue/root catalogue)
          concepts-by-id (into {} (map (juxt :concept/id identity))
                               (:concept-bundle-catalogue/concepts catalogue))
          package-lock (edn/read-string (slurp (io/resource "concepts/catalogue-lock.edn")))
          order-lock (edn/read-string (slurp (io/resource "concepts/legacy-registry-order.edn")))
          order (:concept-order order-lock)
          concepts (mapv concepts-by-id order)
          expected-root (:catalogue/root lock)]
      (when-not (and (= :prf.concept-catalogue-lock.v1 (:schema package-lock))
                     (= expected-root (:catalogue/root package-lock))
                     (= (:concept-count lock) (:concept-count package-lock))
                     (= order (:concept-order package-lock))
                     (= (:concept-count lock) (count order)))
        (throw (ex-info "extension catalogue lock does not match PRF source lock and order snapshot"
                        {:prf-root expected-root
                         :extension-root (:catalogue/root package-lock)
                         :prf-count (:concept-count lock)
                         :extension-count (:concept-count package-lock)})))
      (validate-catalogue! expected-root actual-root (:concept-count lock) order concepts)
      (let [root-hex (reference/parse-sha256-ref expected-root)
            generated (generate-source root-hex concepts)
            _ (verify-rendered! generated root-hex concepts)
            target (io/file output-path)]
        (if check?
            (when-not (and (.isFile target) (= generated (slurp target)))
            (throw (ex-info "generated Solidity catalogue is stale; run with --write" {:path output-path})))
          (do
            (.mkdirs (.getParentFile target))
            (spit target generated)
            (println (str "generated " output-path " for " (count concepts) " concepts"))))))))
