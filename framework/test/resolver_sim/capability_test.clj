(ns resolver-sim.capability-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.capability :as cap]
            [resolver-sim.commands.invariants :as invariants]
            [resolver-sim.commands.suite-list :as suite-list]))

(deftest an-explicit-capability-map-takes-precedence
  (is (= :explicit ((cap/capability {:scenario/run-and-report (constantly :explicit)}
                                    :scenario/run-and-report)))))

(deftest a-symbol-capability-resolves-lazily
  (is (= 3 ((cap/capability {:x 'clojure.core/inc} :x) 2))))

(deftest an-unresolvable-symbol-is-a-missing-capability-not-a-load-failure
  (is (nil? (cap/capability {:x 'no.such.namespace/f} :x))))

(deftest require-capability-names-the-capability-and-command
  (let [e (try (cap/require-capability {} :scenario/run-and-report :command/demo)
               (catch clojure.lang.ExceptionInfo e e))
        data (ex-data e)]
    (is (= :missing-capability (:error/category data)))
    (is (= :scenario/run-and-report (:capability data)))
    (is (= :command/demo (:command data)))))

(deftest only-the-command-that-needs-a-capability-fails
  (testing "with no host, suite listing and invariants fail as missing-capability"
    (with-redefs [cap/host-capabilities (constantly {})]
      (doseq [thunk [#(suite-list/list-suites {}) #(invariants/run {:protocol "any"})]]
        (let [e (try (with-out-str (thunk)) nil (catch clojure.lang.ExceptionInfo e e))]
          (is (= :missing-capability (:error/category (ex-data e)))))))))
