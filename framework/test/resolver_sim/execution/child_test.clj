(ns resolver-sim.execution.child-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.execution.child :as child]
            [resolver-sim.io.input-source :as input-source]))

(defn- temp-dir []
  (doto (java.io.File/createTempFile "child-execution-" "")
    (.delete)
    (.mkdirs)))

(deftest generic-child-execution-requires-an-explicit-protocol-before-writing
  (let [root (temp-dir)
        input-file (io/file root "scenario.edn")
        run-root (io/file root "run")
        execution-root (io/file run-root "executions" "one")
        _ (spit input-file "{:scenario-id \"missing-protocol\"}")
        result (try
                 (child/execute! {:run/root (.getPath run-root)
                                  :execution/root (.getPath execution-root)
                                  :execution/id "execution:one"
                                  :input/source (input-source/source (.getPath input-file))
                                  :scenario {:scenario-id "missing-protocol"}})
                 nil
                 (catch clojure.lang.ExceptionInfo e e))]
    (try
      (is (= :execution/missing-protocol (:reason (ex-data result))))
      (is (not (.exists run-root)) "no input snapshot or evidence directory is written")
      (finally
        (doseq [file (reverse (file-seq root))]
          (.delete file))))))
