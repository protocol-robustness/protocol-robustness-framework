(ns resolver-sim.commands.witness-build-host-adapters-test
  "Evidence adapters are supplied by the host; PRF never loads one by name."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.commands.witness-build :as wb]))

(def ^:private adapter {:correlation-paths [[:x]] :step-evidence-types {}})

(deftest load-adapter-selects-the-host-supplied-adapter
  (is (= adapter (wb/load-adapter :protocol/demo {:protocol/demo adapter}))))

(deftest load-adapter-without-host-adapters-throws-naming-the-option
  (testing "negative controls: nil, empty and wrong-protocol maps"
    (doseq [adapters [nil {} {:protocol/other adapter}]]
      (let [e (try (wb/load-adapter :protocol/demo adapters) nil
                   (catch clojure.lang.ExceptionInfo e e))]
        (is (some? e))
        (is (= :evidence-adapters (:missing-option (ex-data e))))
        (is (= :protocol/demo (:protocol/id (ex-data e))))))))

(deftest canonical-witness-verification-is-nil-when-no-witness-is-configured
  (let [dir (doto (java.io.File/createTempFile "witness-host-" "") (.delete) (.mkdirs))]
    (try
      (is (nil? (wb/canonical-witness-verification (.getPath dir) nil)))
      (finally (.delete dir)))))
