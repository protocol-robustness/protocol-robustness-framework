(ns resolver-sim.commands.invariants-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.commands.invariants :as command]))

(deftest invariant-runner-requires-an-explicit-protocol
  (is (= :invariants/protocol-required
         (try
           (command/run {})
           nil
           (catch clojure.lang.ExceptionInfo e (:reason (ex-data e)))))))
