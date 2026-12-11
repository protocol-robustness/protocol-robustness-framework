(ns resolver-sim.benchmark.execution-identity-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.benchmark.execution-identity :as execution-identity]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.io.input-source :as input-source]))

(deftest execution-identity-projects-runtime-floating-point-seeds
  (let [scenario-file (java.io.File/createTempFile "benchmark-execution-identity" ".edn")]
    (try
      (spit scenario-file "{:scenario/id \"float-seed\" :protocol \"sample-v1\"}")
      (let [source (input-source/source (.getPath scenario-file))
            descriptor (execution-identity/descriptor
                        source {:scenario/id "float-seed"
                                :protocol "sample-v1"
                                :seed 7.5}
                        0)
            execution-id (execution-identity/execution-id descriptor)]
        (is (hash-ref/valid-sha256-ref? execution-id))
        (is (= execution-id (execution-identity/execution-id descriptor))))
      (finally
        (.delete scenario-file)))))
