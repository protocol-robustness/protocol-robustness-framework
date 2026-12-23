(ns resolver-sim.architecture.sew-reverse-dependency-test
  "Guard against reverse dependencies: PRF source must not name Sew
   namespaces. The allowlist `scripts/checks/sew-reverse-deps.edn` is empty and
   must stay empty; a new reference fails.

   Counted: non-comment lines in `framework/src` and `protocols_src/resolver_sim`
   that name `resolver-sim.protocols.sew*` or `resolver-sim.adapters.sew*`."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]))

(def ^:private sew-ns
  #"resolver-sim\.(protocols\.sew(\.[a-z0-9.-]+)?|adapters\.sew[a-z0-9.-]*)")

(def ^:private roots ["framework/src" "protocols_src/resolver_sim"])

(defn- clj-files []
  (for [root roots
        f (file-seq (io/file root))
        :when (and (.isFile ^java.io.File f) (str/ends-with? (.getName ^java.io.File f) ".clj"))]
    f))

(defn- count-references [^java.io.File f]
  (count (filter #(and (re-find sew-ns %) (not (str/starts-with? (str/triml %) ";")))
                 (str/split-lines (slurp f)))))

(defn- actual []
  (into (sorted-map)
        (keep (fn [f] (let [n (count-references f)] (when (pos? n) [(.getPath ^java.io.File f) n]))))
        (clj-files)))

(def ^:private allowlist
  (edn/read-string (slurp "scripts/checks/sew-reverse-deps.edn")))

(deftest no-new-reverse-dependency-on-sew
  (let [now (actual)]
    (testing "files not on the allowlist name no Sew namespace"
      (is (empty? (remove allowlist (keys now))) "new file names a Sew namespace"))
    (testing "allowlisted files do not gain references"
      (is (empty? (filter (fn [[f n]] (> n (get allowlist f 0))) now))))
    (testing "the allowlist is lowered when references are removed"
      (is (empty? (filter (fn [[f n]] (< (get now f 0) n)) allowlist))
          "allowlist states more references than exist; lower or delete the entry"))))

(deftest deps-edn-has-no-sew-coordinates
  (testing "PRF's own dependency file names no Sew repository or package"
    (let [deps (slurp "deps.edn")]
      (is (not (str/includes? deps "Sew-Protocol")))
      (is (not (re-find #"prf-sew-" deps)))
      (is (not (str/includes? deps ":sew-host"))))))
