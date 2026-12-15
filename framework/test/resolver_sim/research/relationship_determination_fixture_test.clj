(ns resolver-sim.research.relationship-determination-fixture-test
  "Ordinary-test verification of the committed determination fixtures.

   This only reads and replays: it regenerates every determination block, policy,
   history, checkpoint, evidence artifact and generated variant in memory and
   compares them with the scenario files. It never rewrites a fixture and never
   updates an expected commitment. To change a fixture on purpose, run

     clojure -M:test -m resolver-sim.research.relationship-determination-fixture regenerate

   and review the diff; `verify` is the same check as a command."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.research.relationship-determination-fixture :as fixture])
  (:import (java.security MessageDigest)))

(defn- digest [^String path]
  (let [md (MessageDigest/getInstance "SHA-256")]
    (apply str (map #(format "%02x" %) (.digest md (.getBytes (slurp path)))))))

(deftest committed-determination-fixtures-reproduce-without-being-rewritten
  (let [paths (vec (concat (fixture/scenario-files)
                           (map fixture/variant-file fixture/variant-points)))
        before (into {} (map (juxt identity digest)) paths)
        {:keys [ok? files]} (fixture/verify)
        after (into {} (map (juxt identity digest)) paths)]
    (testing "every hand-authored block, every generated variant and the main consent reproduce"
      (is ok?)
      (doseq [{:keys [file ok? differs]} files]
        (is ok? (str file " differs in " (pr-str differs)))))
    (testing "verification covers the committed files and nothing else"
      (is (= 6 (count (fixture/scenario-files))))
      (is (= 7 (count fixture/variant-points)))
      (is (every? #(.exists (io/file %)) paths)))
    (testing "ordinary verification never rewrites a fixture"
      (is (= before after)))))

(deftest regeneration-is-deterministic
  (let [source (edn/read-string (slurp fixture/source-scenario))
        activity "sha256:8bbcc1e2f9e7ed3a4da84bc305e9aab82017eaa386a265e0433306aee6acc585"
        a (fixture/generate-block source activity)
        b (fixture/generate-block source activity)]
    (is (= a b) "signing is deterministic, so regeneration reproduces every commitment")
    (is (= (fixture/commitments a) (fixture/commitments b)))))
