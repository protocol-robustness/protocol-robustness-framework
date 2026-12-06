(ns scripts.generate-concept-catalogue-solidity-test
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]
            [resolver-sim.concepts.bundles :as bundles]
            [resolver-sim.hash.reference :as reference]
            [scripts.generate-concept-catalogue-solidity :as generator]))

(defn- loaded-catalogue []
  (let [catalogue (bundles/load-bundles "resource:concepts/registry.edn")
        order (:concept-order (edn/read-string
                               (slurp (io/resource "concepts/legacy-registry-order.edn"))))
        concepts-by-id (into {} (map (juxt :concept/id identity))
                             (:concept-bundle-catalogue/concepts catalogue))]
    {:root (:concept-bundle-catalogue/root catalogue)
     :order order
     :concepts (mapv concepts-by-id order)}))

(defn- sample-concepts []
  [{:concept/id :example/one :concept/summary "one"}
   {:concept/id :example/two :concept/summary "two"}])

(def sample-root (reference/sha256-ref (apply str (repeat 64 "a"))))
(def other-root (reference/sha256-ref (apply str (repeat 64 "b"))))

(deftest locked-catalogue-matches-solidity-values
  (let [{:keys [root concepts]} (loaded-catalogue)
        source (slurp "contracts/src/ConceptCatalogueV1.sol")]
    (is (= 50 (count concepts)))
    (is (generator/verify-rendered! source (reference/parse-sha256-ref root) concepts))))

(deftest repeated-generation-is-byte-identical
  (let [{:keys [root concepts]} (loaded-catalogue)
        catalogue-root (reference/parse-sha256-ref root)
        first-output (generator/generate-source catalogue-root concepts)
        second-output (generator/generate-source catalogue-root concepts)]
    (is (= first-output second-output))
    (is (= (slurp "contracts/src/ConceptCatalogueV1.sol") first-output))))

(deftest rejects-modified-definition
  (let [{:keys [root concepts]} (loaded-catalogue)
        changed (update-in concepts [0 :concept/summary] str " changed")]
    (is (thrown? clojure.lang.ExceptionInfo
                 (generator/verify-rendered!
                  (slurp "contracts/src/ConceptCatalogueV1.sol")
                  (reference/parse-sha256-ref root)
                  changed)))))

(deftest rejects-duplicate-ids
  (let [[first-concept second-concept] (sample-concepts)
        duplicate (assoc second-concept :concept/id (:concept/id first-concept))]
    (is (thrown? clojure.lang.ExceptionInfo
                 (generator/validate-catalogue!
                  sample-root sample-root 2
                  [:example/one :example/one]
                  [first-concept duplicate])))))

(deftest rejects-omitted-concept
  (is (thrown? clojure.lang.ExceptionInfo
               (generator/validate-catalogue!
                sample-root sample-root 2
                [:example/one :example/two]
                [(first (sample-concepts))]))))

(deftest rejects-reordered-concepts
  (let [concepts (sample-concepts)]
    (is (thrown? clojure.lang.ExceptionInfo
                 (generator/validate-catalogue!
                  sample-root sample-root 2
                  [:example/one :example/two]
                  (vec (reverse concepts)))))))

(deftest rejects-incorrect-catalogue-root
  (is (thrown? clojure.lang.ExceptionInfo
               (generator/validate-catalogue!
                sample-root other-root 2
                [:example/one :example/two]
                (sample-concepts)))))
