(ns resolver-sim.cartesi.handler-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.cartesi.handler :as handler]))

(deftest cartesi-protocol-selection-fails-closed
  (let [select-protocol (ns-resolve 'resolver-sim.cartesi.handler 'protocol-for-id)
        error (try (select-protocol nil) nil
                   (catch clojure.lang.ExceptionInfo e e))]
    (is (some? error))
    (is (= :protocol/missing-runtime-selection (:reason (ex-data error))))))
