(ns resolver-sim.notebook-support.host-load-check-test
  "The notebook lane delegates application-runtime notebooks explicitly; the
   delegation file must stay well-formed so a delegation cannot become a silent
   exclusion."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.notebook-support.host-load-check :as check]))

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

;; Contract with application owners: every `:owner` named in
;; data/notebook-delegations.edn is expected to validate that notebook against
;; the same pinned source (Sew does so in its integration suite). PRF does not
;; cross-check any owner's list; it only fails the lane on a stale delegation.
(deftest stale-delegation-is-detected
  (let [delegated {"notebooks/a.clj" {:path "notebooks/a.clj" :owner :sew}
                   "notebooks/gone.clj" {:path "notebooks/gone.clj" :owner :sew}}]
    (testing "a delegation whose notebook is not in the pinned registry is reported stale"
      (with-redefs [check/delegations (constantly delegated)
                    check/registry-notebook-files (constantly #{"notebooks/a.clj"})]
        (is (= ["notebooks/gone.clj"] (check/stale-delegations)))))
    (testing "negative control: every delegation present in the registry is not stale"
      (with-redefs [check/delegations (constantly delegated)
                    check/registry-notebook-files (constantly #{"notebooks/a.clj" "notebooks/gone.clj"})]
        (is (empty? (check/stale-delegations)))))))
