(ns resolver-sim.commands.dx
  "Read-only developer experience commands over derived PRF projections."
  (:require [resolver-sim.commands.document :as doc]
            [clojure.string :as str]
            [resolver-sim.evidence.dispute-review-adapter :as dispute-review-adapter]
            [resolver-sim.evidence.investigation-view :as investigation-view])
  (:import [java.nio.file Files LinkOption Path Paths]
           [java.security MessageDigest]))

(def ^:private required-request-keys
  #{:subject :artifacts :verification :graph :causality :limitations})

(def ^:private optional-request-keys
  #{:finding :application :operation :execution :state :reproduction :snapshots
    :research-claim :research-context})

(defn- failed-projection? [result]
  (let [projection (:projection/view result)]
    (or (not (:projection/valid? result))
        (false? (get-in projection [:view/graph :graph :valid?]))
        (some #(= :failed (:verification/status %)) (:view/verification projection))
        (some #(contains? #{:failed :conflicting} (:artifact/availability %))
              (:view/artifacts projection))
        (some #(= :failed (get-in % [:artifact/source-check :status]))
              (:view/artifacts projection))
        (= :failed (get-in projection [:view/research-context-validation :status]))
        (= :failed (get-in projection [:view/reproduction :reproduction/status])))))

(def ^:private max-source-bytes (* 16 1024 1024))
(def ^:private max-source-total-bytes (* 64 1024 1024))
(def ^:private max-source-references 256)
(def ^:private source-digest-pattern #"^[0-9a-f]{64}$")

(defn- bytes->hex [^bytes bytes]
  (apply str (map #(format "%02x" (bit-and (int %) 0xff)) bytes)))

(defn- read-source-bytes [^Path source limit]
  (with-open [input (Files/newInputStream
                     source
                     (into-array java.nio.file.OpenOption [LinkOption/NOFOLLOW_LINKS]))]
    (.readNBytes input (inc limit))))

(defn- source-check-result [base-dir source-reference read-budget]
  (let [{:keys [path sha256]} source-reference
        reference-valid? (and (map? source-reference)
                              (every? #{:path :sha256 :role} (keys source-reference))
                              (contains? source-reference :path)
                              (contains? source-reference :sha256)
                              (or (not (contains? source-reference :role))
                                  (keyword? (:role source-reference)))
                              (string? path) (not (str/blank? path))
                              (string? sha256) (re-matches source-digest-pattern sha256))]
    (if-not reference-valid?
      {:status :failed :reason :invalid-source-reference}
      (try
        (let [base (.toRealPath ^Path base-dir (make-array LinkOption 0))
              relative (Paths/get path (make-array String 0))]
          (if (.isAbsolute relative)
            {:status :failed :reason :absolute-source-path}
            (let [normalized (.normalize (.resolve base relative))]
              (if-not (.startsWith normalized base)
                {:status :failed :reason :source-path-escapes-root}
                (let [source (.toRealPath normalized (make-array LinkOption 0))]
                  (cond
                    (not (.startsWith source base))
                    {:status :failed :reason :source-path-escapes-root}

                    (not (Files/isRegularFile source (make-array LinkOption 0)))
                    {:status :failed :reason :source-is-not-a-regular-file}

                    :else
                    (let [limit (min max-source-bytes read-budget)
                          bytes (read-source-bytes source limit)]
                      (if (> (alength bytes) limit)
                        {:status :unsupported
                         :reason (if (= limit max-source-bytes)
                                   :source-exceeds-size-limit :request-source-byte-limit)
                         :limit-bytes limit
                         :bytes-read (alength bytes)}
                        (let [actual (bytes->hex (.digest (MessageDigest/getInstance "SHA-256")
                                                          bytes))]
                          {:status (if (= sha256 actual) :passed :failed)
                           :scope :pinned-file-bytes
                           :reason (if (= sha256 actual) :digest-matched :digest-mismatch)
                           :expected-sha256 sha256
                           :actual-sha256 actual
                           :bytes-read (alength bytes)
                           :path path})))))))))
        (catch java.nio.file.NoSuchFileException _
          {:status :absent :reason :source-file-absent :path path})
        (catch Exception _
          {:status :failed :reason :source-read-failed :path path})))))

(defn- inspect-source-references [input-path request]
  (let [base (if (= "-" input-path)
               (.toPath (java.io.File. (System/getProperty "user.dir")))
               (.toPath (.getParentFile (.getAbsoluteFile (java.io.File. input-path)))))
        checked-artifacts
        (loop [remaining (:artifacts request)
               checked []
               references-checked 0
               bytes-remaining max-source-total-bytes]
          (if-let [artifact (first remaining)]
            (if-let [reference (:artifact/source-reference artifact)]
              (let [check (cond
                            (>= references-checked max-source-references)
                            {:status :unsupported :reason :source-reference-count-limit}

                            (zero? bytes-remaining)
                            {:status :unsupported :reason :request-source-byte-limit}

                            :else (source-check-result base reference bytes-remaining))
                    declared (:artifact/availability artifact)
                    availability (case (:status check)
                                   :passed (if (= :available declared) :available declared)
                                   :absent (if (= :available declared) :missing declared)
                                   :unsupported (if (= :available declared) :unsupported declared)
                                   :failed (if (= :available declared) :failed declared)
                                   declared)
                    checked-artifact (assoc artifact
                                            :artifact/declared-availability declared
                                            :artifact/availability availability
                                            :artifact/source-check (dissoc check :bytes-read))
                    consumed (min bytes-remaining (or (:bytes-read check) 0))]
                (recur (next remaining) (conj checked checked-artifact)
                       (inc references-checked) (- bytes-remaining consumed)))
              (recur (next remaining) (conj checked artifact)
                     references-checked bytes-remaining))
            checked))]
    (assoc request :artifacts checked-artifacts)))

(defn inspect
  "Inspect one explicit projection request or a local dispute-review package
   checked by its package verifier. Reads no live service; writes no artifacts."
  [opts]
  (let [input? (some? (:input opts))
        review? (some? (:review opts))]
    (cond
      (= input? review?)
      (doc/emit opts {:status :error
                      :message "Specify exactly one of --input or --review"} 2)

      input?
      (doc/execute
       opts
       (fn [request]
         (doc/closed! request required-request-keys optional-request-keys)
         (let [request (inspect-source-references (:input opts) request)
               projection (investigation-view/build-investigation-view request)]
           (doc/emit opts projection (if (failed-projection? projection) 1 0)))))

      :else
      (try
        (let [projections (dispute-review-adapter/build-investigation-views (:review opts))]
          (doc/emit opts projections (if (some failed-projection? projections) 1 0)))
        (catch Exception error
          (doc/emit opts {:status :error :message (.getMessage error)} 1))))))
