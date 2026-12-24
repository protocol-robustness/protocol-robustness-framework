(ns resolver-sim.commands.scenario-compare-json-test
  (:require [clojure.data.json :as json]
            [clojure.test :refer [deftest is]]
            [resolver-sim.commands.scenario-compare :as scenario-compare]))

(deftest scenario-comparison-json-has-one-machine-readable-result
  (let [out (java.io.StringWriter.)
        result (binding [*out* out *err* (java.io.StringWriter.)]
                 (scenario-compare/compare-scenarios {:json? true :cmd/args []}))
        report (json/read-str (str out))]
    (is (= 2 (:exit-code result)))
    (is (= "scenario-trace-comparison.v1" (get report "schema-version")))
    (is (= "error" (get report "status")))
    (is (= "unavailable" (get report "execution/status")))))
