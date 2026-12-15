(ns scripts.source-inventory
  "Shared source-root inventory used by the load and definition guards.

  Source roots can contain symlinks into another declared root. Only count
  canonical files that remain beneath the root currently being scanned."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.namespace.find :as find]))

(def default-roots
  ["framework/src"
   "framework/packages/prf-execution/clj/src"
   "yield_runtime_src"
   "protocols_src"])

(defn- within-root? [root file]
  (let [root-path (.toPath (.getCanonicalFile (io/file root)))
        file-path (.toPath (.getCanonicalFile file))]
    (.startsWith file-path root-path)))

(defn source-pairs
  "Return [root file] pairs for non-test Clojure sources physically in roots."
  [roots]
  (for [root roots
        file (find/find-clojure-sources-in-dir (io/file root))
        :when (and (within-root? root file)
                   (not (some #{"test"}
                              (str/split (str (.getPath file)) #"/"))))]
    [root file]))

(defn file->ns [root ^java.io.File file]
  (let [root-path (.toPath (.getCanonicalFile (io/file root)))
        file-path (.toPath (.getCanonicalFile file))
        relative (str (.relativize root-path file-path))]
    (-> (str/replace relative #"\.clj$" "")
        (str/replace java.io.File/separator ".")
        (str/replace "_" "-")
        symbol)))
