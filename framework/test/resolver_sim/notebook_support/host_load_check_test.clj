(ns resolver-sim.notebook-support.host-load-check-test
  "The notebook lane delegates application-runtime notebooks explicitly; the
   delegation file must stay well-formed so a delegation cannot become a silent
   exclusion."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]))

(def ^:private delegation-file (io/file "data/notebook-delegations.edn"))

(deftest delegation-file-is-well-formed
  (let [{:keys [schema delegations]} (edn/read-string (slurp delegation-file))
        paths (map :path delegations)]
    (is (= "prf.notebook-delegations.v1" schema))
    (testing "unique notebook paths"
      (is (= (count paths) (count (distinct paths)))))
    (testing "each delegation names an owner and the runtime it needs"
      (doseq [{:keys [path owner requires]} delegations]
        (is (str/starts-with? path "notebooks/") path)
        (is (str/ends-with? path ".clj") path)
        (is (keyword? owner) path)
        (is (not (str/blank? requires)) path)))))
