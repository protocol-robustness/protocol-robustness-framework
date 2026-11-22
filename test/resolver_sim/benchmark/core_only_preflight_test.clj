(ns resolver-sim.benchmark.core-only-preflight-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.benchmark.runner :as runner]
            [resolver-sim.io.input-source :as input-source]
            [resolver-sim.protocols.registry :as protocols]))

(deftest preflight-loads-only-the-explicitly-selected-core-adapter
  (let [dir (java.nio.file.Files/createTempDirectory
             "core-only-preflight-" (make-array java.nio.file.attribute.FileAttribute 0))
        scenario-file (.toFile (.resolve dir "scenario.edn"))]
    (spit scenario-file "{:protocol \"dummy\"}")
    (try
      (with-redefs [protocols/known-protocol-namespaces
                    (fn [] (throw (AssertionError. "unselected protocols must not load")))]
        (let [preflight (#'runner/validate-and-freeze-global-prerequisites!
                         [(input-source/source (.getPath scenario-file))]
                         {:benchmark/id :benchmark/core-only-test})]
          (is (= ["dummy"] (:preflight/protocol-ids preflight)))
          (is (= #{"dummy"}
                 (set (keys (:preflight/protocol-adapters preflight)))))))
      (finally
        (.delete scenario-file)
        (.delete (.toFile dir))))))
