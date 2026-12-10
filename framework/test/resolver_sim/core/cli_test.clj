(ns resolver-sim.core.cli-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.core.cli :as cli]))

(deftest invariant-cli-requires-an-explicit-protocol
  (is (not (:ok? (cli/validate-args ["--invariants"]))))
  (is (= "research-v1"
         (get-in (cli/validate-args ["--invariants" "--protocol" "research-v1"])
                 [:options :protocol])))
  (is (= "sew-v1"
         (get-in (cli/validate-args ["--invariants" "--protocol" "sew-v1"])
                 [:options :protocol])))
  (is (:ok? (cli/validate-args ["--help"]))))
