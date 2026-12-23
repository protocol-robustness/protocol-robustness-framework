(ns resolver-sim.commands.scenario-runner-availability-test
  "P1-30 negative control: the canonical scenario runner is an optional component
   (classpath alias :sew-host). Without it the ordinary scenario command must fail,
   with the cause named, and must never report a pass."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.commands.scenario :as scenario-command]))

(defn- delete-tree! [^java.io.File root]
  (doseq [f (reverse (file-seq root))] (.delete f)))

(deftest missing-runner-fails-the-ordinary-scenario-command
  (let [root (.toFile (java.nio.file.Files/createTempDirectory
                       "scenario-runner-unavailable-"
                       (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (testing "an unresolvable runner entry is a failure that names its cause"
        (with-redefs [requiring-resolve
                      (fn [sym]
                        (when-not (= 'resolver-sim.io.scenario-runner/run-and-report sym)
                          (clojure.core/requiring-resolve sym)))]
          (let [result (scenario-command/run-argv
                        ["examples/researcher-incentive/eas-08/withdrawal-challenge-run.edn"
                         "--run-root" (.getPath root)])]
            (is (= :failed (:command/status result)))
            (is (not= :pass (:scenario/outcome result)))
            (is (re-find #"scenario runner is not on the classpath"
                         (str (:error result)))))))
      (finally (delete-tree! root)))))
