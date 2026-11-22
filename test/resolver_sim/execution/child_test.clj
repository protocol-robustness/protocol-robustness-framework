(ns resolver-sim.execution.child-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.execution.child :as child]))

(deftest child-execution-requires-a-frozen-protocol-selection
  (let [dir (java.nio.file.Files/createTempDirectory
             "child-selection-" (make-array java.nio.file.attribute.FileAttribute 0))
        root (.toFile dir)
        execution-root (.toFile (.resolve dir "execution"))
        error (try
                (child/execute! {:run/root (.getPath root)
                                 :execution/root (.getPath execution-root)
                                 :execution/id "child-1"
                                 :input/source {:input/display-name "scenario.edn"}
                                 :scenario {:scenario/id "scenario-1"}})
                nil
                (catch clojure.lang.ExceptionInfo e e))]
    (try
      (is (= :missing-frozen-protocol-selection (:reason (ex-data error))))
      (finally
        (doseq [file (reverse (file-seq root))]
          (.delete file))))))

(deftest child-execution-rejects-mismatched-frozen-protocol
  (let [dir (java.nio.file.Files/createTempDirectory
             "child-protocol-" (make-array java.nio.file.attribute.FileAttribute 0))
        root (.toFile dir)
        execution-root (.toFile (.resolve dir "execution"))
        error (try
                (child/execute! {:run/root (.getPath root)
                                 :execution/root (.getPath execution-root)
                                 :execution/id "child-1"
                                 :input/source {:input/display-name "scenario.edn"}
                                 :scenario {:scenario/id "scenario-1" :protocol "dummy"}
                                 :protocol/selection {:id "yield-v1"
                                                      :adapter (Object.)
                                                      :capabilities {}}})
                nil
                (catch clojure.lang.ExceptionInfo e e))]
    (try
      (is (= :protocol-selection-mismatch (:reason (ex-data error))))
      (finally
        (doseq [file (reverse (file-seq root))]
          (.delete file))))))
