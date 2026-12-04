(ns resolver-sim.io.edn-test
  (:require [clojure.edn :as edn]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.io.edn :as pretty-edn]))

(deftest ppr-str-serializes-readable-edn-without-flushing
  (testing "pretty EDN string output remains readable"
    (let [value {:run/id "run-1" :run/type :scenario :items [1 2 3]}
          rendered (pretty-edn/ppr-str value)]
      (is (string? rendered))
      (is (= value (edn/read-string rendered))))))

(deftest ppr-str-falls-back-when-pretty-writer-classes-diverge
  (let [value {:run/id "run-2" :items [1 2 3]}]
    (with-redefs [pprint/pprint (fn [_]
                                  (throw (ClassCastException.
                                          "PrettyFlush class loader mismatch")))]
      (is (= value (edn/read-string (pretty-edn/ppr-str value)))))))
