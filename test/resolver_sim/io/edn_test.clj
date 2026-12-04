(ns resolver-sim.io.edn-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.io.edn :as pretty-edn]))

(deftest ppr-str-serializes-readable-edn-without-flushing
  (testing "pretty EDN string output remains readable"
    (let [value {:run/id "run-1" :run/type :scenario :items [1 2 3]}
          rendered (pretty-edn/ppr-str value)]
      (is (string? rendered))
      (is (= value (edn/read-string rendered))))))
