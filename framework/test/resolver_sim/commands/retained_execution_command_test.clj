(ns resolver-sim.commands.retained-execution-command-test
  (:require [clojure.test :refer [deftest is]]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [resolver-sim.cli.dispatch :as dispatch]
            [resolver-sim.evidence.deployment-bound-test :as deployment-fixture]
            [resolver-sim.evidence.investigation-dispatcher-test :as investigation-fixture]))

(defn- invoke [path request & options]
  (let [out (java.io.StringWriter.) err (java.io.StringWriter.)]
    (binding [*in* (java.io.StringReader. (pr-str request)) *out* out *err* err]
      (let [exit (dispatch/run (vec (concat path ["--input" "-"] options)))]
        {:exit exit :output (edn/read-string (str out)) :error (str err)}))))

(deftest retained-execution-check-reconstructs-and-rejects-mutated-evidence
  (#'investigation-fixture/with-bundle (deployment-fixture/fixture-input)
                                       (fn [root]
                                         (let [request {:bundle-dir (str root)}
                                               result (invoke ["protocol" "pro-rata" "verify-execution"] request)]
                                           (is (= 0 (:exit result)))
                                           (is (= :retained-local-execution-evidence (get-in result [:output :scope])))
                                           (is (false? (get-in result [:output :live-observation?])))
                                           (is (seq (get-in result [:output :validation :gaps])) "Successful retained checks preserve assurance gaps")
                                           (spit (io/file root "artifacts/fixture.json") "{}")
                                           (is (not (zero? (:exit (invoke ["protocol" "pro-rata" "verify-execution"] request)))))))))
