(ns resolver-sim.publish.verify
  "Verification of a published artifact directory.

   A published directory is a directory that was promoted by the out-of-process
   publisher and therefore contains `publication.json` — the signed
   artifact-publish certificate. This module verifies, independently of the
   publisher:

     1. the certificate signature against a trusted key with the
        :artifact-publisher role;
     2. that the certificate's manifest commitment binds the exact bytes of the
        promoted tree (every file re-hashed, publication.json excluded);
     3. that every path the certificate declares as required is present.

   An in-process or unsigned promotion never satisfies verification, because
   the manifest commitment cannot be reproduced without the certificate's
   binding hash, and the signature cannot be forged without the publisher key."
  (:require [clojure.java.io :as io]
            [clojure.edn :as edn]
            [clojure.string :as str]
            [resolver-sim.publish.contract :as contract]
            [resolver-sim.publish.manifest :as manifest]
            [resolver-sim.signed-external-decision :as sed])
  (:import [java.nio.charset StandardCharsets]))

(def publication-file "publication.json")
(def ^:private max-publication-bytes 262144)
(def ^:private max-publication-depth 64)

(def ^:private certificate-keys
  #{:artifact/kind :artifact/version :publish/request-hash :publish/run-id
    :publish/root :publish/manifest-commit :publish/required :publish/decision
    :publish/policy-id :publish/policy-hash :publish/authority-key-id
    :publish/authority-assurance :publish/issued-at :signature})

(def ^:private signature-keys
  #{:schema-version :key-id :algorithm :signed-hash
    :signature-encoding :signature-bytes})

(defn- bounded-edn-depth? [s]
  (loop [i 0, depth 0, in-string? false, escaped? false, comment? false]
    (if (= i (count s))
      (zero? depth)
      (let [c (.charAt ^String s i)]
        (cond
          comment? (recur (inc i) depth in-string? escaped? (not= c \newline))
          in-string? (cond
                       escaped? (recur (inc i) depth true false false)
                       (= c \\) (recur (inc i) depth true true false)
                       (= c \u0022) (recur (inc i) depth false false false)
                       :else (recur (inc i) depth true false false))
          (= c \u0022) (recur (inc i) depth true false false)
          (= c \;) (recur (inc i) depth false false true)
          (= c \#) false
          (contains? #{\{ \[ \(} c)
          (let [next-depth (inc depth)]
            (and (<= next-depth max-publication-depth)
                 (recur (inc i) next-depth false false false)))
          (contains? #{\} \] \)} c) (recur (inc i) (dec depth) false false false)
          :else (recur (inc i) depth false false false))))))

(defn- read-publication-certificate [pub-file]
  (let [bytes (with-open [in (io/input-stream pub-file)]
                (.readNBytes in (inc max-publication-bytes)))]
    (when (> (alength ^bytes bytes) max-publication-bytes)
      (throw (ex-info "publication certificate exceeds size limit"
                      {:reason :certificate-too-large :bytes (alength ^bytes bytes)})))
    (let [content (String. ^bytes bytes StandardCharsets/UTF_8)]
      (when-not (bounded-edn-depth? content)
        (throw (ex-info "publication certificate has unsupported or excessive structure"
                        {:reason :certificate-structure-limit})))
      (let [reader (java.io.PushbackReader. (java.io.StringReader. content))
            opts {:readers {} :default (fn [tag _]
                                         (throw (ex-info "tagged literals are not allowed"
                                                         {:tag tag})))
                  :eof ::eof}
            cert (edn/read opts reader)
            trailing (edn/read opts reader)]
        (when (= ::eof cert)
          (throw (ex-info "publication certificate is empty"
                          {:reason :empty-certificate})))
        (when-not (= ::eof trailing)
          (throw (ex-info "publication certificate contains trailing forms"
                          {:reason :trailing-certificate-data})))
        (when-not (and (map? cert)
                       (= certificate-keys (set (keys cert)))
                       (map? (:signature cert))
                       (= signature-keys (set (keys (:signature cert))))
                       (= contract/decision-kind (:artifact/kind cert))
                       (= contract/protocol-version (:artifact/version cert))
                       (= :approve (:publish/decision cert))
                       (= contract/policy-id (:publish/policy-id cert))
                       (string? (:publish/request-hash cert))
                       (string? (:publish/root cert))
                       (string? (:publish/manifest-commit cert))
                       (string? (:publish/policy-hash cert))
                       (some? (:publish/authority-key-id cert))
                       (string? (:publish/run-id cert))
                       (seq (:publish/run-id cert))
                       (vector? (:publish/required cert))
                       (every? #(and (string? %) (seq %) (not (.isAbsolute (io/file %)))
                                     (not (str/includes? % "\\"))
                                     (not (some #{".." "." ""} (str/split % #"/"))))
                               (:publish/required cert))
                       (= (count (:publish/required cert))
                          (count (set (:publish/required cert)))))
          (throw (ex-info "publication certificate does not match the closed schema"
                          {:reason :invalid-certificate-schema})))
        cert))))

(defn- files-under
  "All regular files under a directory, recursively."
  [dir]
  (let [root (io/file dir)]
    (if (.isFile root)
      [root]
      (mapcat (fn [^java.io.File f]
                (if (.isDirectory f) (files-under f) [f]))
              (.listFiles root)))))

(declare verify-publication-certificate)

(defn entries-under
  "Manifest entries ({:path :sha256}) for every file in a directory except the
   publication certificate itself, with paths relative to the directory."
  [dir]
  (let [root (.toPath (io/file dir))]
    (->> (files-under dir)
         (remove (fn [^java.io.File f]
                   (= publication-file (str (.relativize root (.toPath f))))))
         (map (fn [^java.io.File f]
                {:path (str (.relativize root (.toPath f)))
                 :sha256 (manifest/file-sha256 f)}))
         (vec))))

(defn verify-publication
  "Verify a published artifact directory against a trust policy.

   dir: the promoted directory containing publication.json
   trust-policy: {:trusted-keys [{:key/id :key/public :key/role :artifact-publisher
                                  :key/status :active}]}

   Returns {:valid? true :run-id <...>} or {:valid? false :reason kw :detail ...}.
   Fail-closed on any missing/malformed certificate, signature failure,
   manifest-commit mismatch, or missing required path."
  [dir trust-policy]
  (let [pub-file (io/file dir publication-file)]
    (cond
      (not (and (.exists pub-file) (.isFile pub-file)))
      {:valid? false :reason :publication-missing
       :detail (str "no " publication-file " in " dir)}

      :else
      (let [cert (try (read-publication-certificate pub-file)
                      (catch Exception e
                        nil))]
        (if-not cert
          {:valid? false :reason :malformed-certificate}
          (verify-publication-certificate dir trust-policy pub-file cert))))))

(defn- verify-publication-certificate [dir trust-policy _pub-file cert]
  (cond
    (not= contract/decision-kind (:artifact/kind cert))
    {:valid? false :reason :unexpected-certificate-kind
     :detail (:artifact/kind cert)}

    :else
    (let [v (sed/verify-envelope cert contract/decision-domain
                                 trust-policy :artifact-publisher)]
      (if-not (:valid? v)
        {:valid? false :reason (:reason v) :detail (:detail v)}
              ;; Re-hash the promoted tree (excluding publication.json) and bind
              ;; it to the certificate's manifest commitment.
        (let [entries (entries-under dir)
              commit (manifest/manifest-commit (:publish/run-id cert) entries)
              required-set (set (:publish/required cert))
              entry-paths (set (map :path entries))
              missing-required (vec (sort (remove entry-paths required-set)))]
          (cond
            (not= commit (:publish/manifest-commit cert))
            {:valid? false :reason :manifest-commit-mismatch
             :detail {:certificate (:publish/manifest-commit cert)
                      :recomputed commit}}

            (seq missing-required)
            {:valid? false :reason :required-path-missing
             :detail {:paths missing-required}}

            :else
            {:valid? true
             :run-id (:publish/run-id cert)
             :entry-count (count entries)}))))))
