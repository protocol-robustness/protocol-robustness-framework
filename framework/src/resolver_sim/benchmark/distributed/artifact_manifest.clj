(ns resolver-sim.benchmark.distributed.artifact-manifest
  "Rooted successor for canonical benchmark artifact manifests."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [resolver-sim.evidence.node :as evidence-node]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref])
  (:import [java.math BigInteger]
           [java.nio.charset StandardCharsets]
           [java.nio.file Paths]
           [java.security MessageDigest]
           [java.util Base64]))

(def ^:const schema "benchmark-artifact-manifest.v2")
(def ^:const staged-bundle-schema "benchmark-staged-artifact-bundle.v1")
(def ^:private domain-tag "PRF_BENCHMARK_ARTIFACT_MANIFEST_V2")
(def ^:private staged-bundle-domain-tag "PRF_BENCHMARK_STAGED_ARTIFACT_BUNDLE_V1")

(defn manifest-body
  "Return the canonical V2 body committed by an artifact-manifest root."
  [manifest]
  (select-keys manifest [:artifact/manifest-version :artifacts]))

(defn manifest-root
  "Derive the aggregate identity of the existing ordered artifact manifest body."
  [manifest]
  (hash-ref/sha256-ref (hc/domain-hash domain-tag (manifest-body manifest))))

(defn rooted-manifest
  "Upgrade canonical V1 manifest contents into a derived-root V2 manifest."
  [manifest]
  (let [body {:artifact/manifest-version schema
              :artifacts (:artifacts manifest)}]
    (assoc body :artifact-manifest/root (manifest-root body))))

(defn verify-rooted-manifest
  "Return true only when a V2 manifest carries its derived aggregate root."
  [manifest]
  (and (= schema (:artifact/manifest-version manifest))
       (hash-ref/valid-sha256-ref? (:artifact-manifest/root manifest))
       (= (:artifact-manifest/root manifest) (manifest-root manifest))))

(defn staged-bundle-root [bundle]
  (hash-ref/sha256-ref
   (hc/domain-hash staged-bundle-domain-tag
                   (dissoc bundle :artifact-bundle/root))))

(defn build-staged-bundle
  "Build a self-rooted operational bundle for restoring manifested files.
   Bundle bytes do not participate in semantic execution identity."
  [manifest files]
  (let [body {:artifact-bundle/schema staged-bundle-schema
              :artifact-manifest/root (:artifact-manifest/root manifest)
              :artifact-bundle/files (vec files)}]
    (assoc body :artifact-bundle/root (staged-bundle-root body))))

(defn- safe-relative-artifact-path? [path]
  (try
    (let [parsed (Paths/get path (make-array String 0))
          components (map str parsed)]
      (and (string? path)
           (not (str/blank? path))
           (not (.isAbsolute parsed))
           (pos? (.getNameCount parsed))
           (= parsed (.normalize parsed))
           (not-any? #{".."} components)))
    (catch Exception _ false)))

(defn- byte-sha256 [bytes]
  (format "%064x"
          (BigInteger. 1 (.digest (doto (MessageDigest/getInstance "SHA-256")
                                    (.update ^bytes bytes))))))

(defn- file-entry-matches? [artifact bundle-file]
  (try
    (let [raw (.decode (Base64/getDecoder) ^String (:artifact/base64 bundle-file))
          canonical-node-hash (:artifact/canonical-node-hash artifact)
          evidence-node-file? (str/starts-with?
                               (:artifact/relative-path artifact) "evidence-nodes/")
          [committed-bytes committed-length]
          (if canonical-node-hash
            (let [node (edn/read-string (String. raw StandardCharsets/UTF_8))
                  computed-node-hash (evidence-node/compute-node-hash node)
                  canonical (evidence-node/canonical-node-projection node)]
              (when-not (and (= (:node-hash node) computed-node-hash)
                             (= canonical-node-hash computed-node-hash))
                (throw (ex-info "Evidence node content does not match its canonical node hash" {})))
              [canonical (alength ^bytes canonical)])
            [raw (alength ^bytes raw)])]
      (and (= (:artifact/relative-path artifact)
              (:artifact/relative-path bundle-file))
           (= evidence-node-file? (some? canonical-node-hash))
           (= (:artifact/sha256 artifact) (byte-sha256 committed-bytes))
           (= (:artifact/byte-count artifact) committed-length)))
    (catch Exception _ false)))

(defn valid-staged-bundle?
  "Validate the closed transport bundle shape, ordering, binding and root."
  [bundle manifest]
  (try
    (let [files (:artifact-bundle/files bundle)
          paths (mapv :artifact/relative-path files)]
      (and (map? bundle)
           (verify-rooted-manifest manifest)
           (= #{:artifact-bundle/schema :artifact-manifest/root
                :artifact-bundle/files :artifact-bundle/root}
              (set (keys bundle)))
           (= staged-bundle-schema (:artifact-bundle/schema bundle))
           (= (:artifact-manifest/root manifest)
              (:artifact-manifest/root bundle))
           (vector? files)
           (= paths (mapv :artifact/relative-path (:artifacts manifest)))
           (= files (vec (sort-by :artifact/relative-path files)))
           (= (count paths) (count (distinct paths)))
           (every? (fn [entry]
                     (and (map? entry)
                          (= #{:artifact/relative-path :artifact/base64}
                             (set (keys entry)))
                          (safe-relative-artifact-path?
                           (:artifact/relative-path entry))
                          (string? (:artifact/base64 entry))))
                   files)
           (every? true?
                   (map file-entry-matches?
                        (:artifacts manifest) files))
           (= (:artifact-bundle/root bundle)
              (staged-bundle-root bundle))))
    (catch Exception _ false)))
