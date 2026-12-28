(ns resolver-sim.commands.scenario-extraction-host-fns-test
  "Claimable classification builders are supplied by the host; PRF never
   loads one by name."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.commands.scenario-extraction :as extraction]))

(def ^:private sew-replay
  {:protocol/id "sew-v1" :outcome :pass :world {:w 1} :source {:scenario-id "s1"}})

(deftest sew-v1-requires-a-host-supplied-builder
  (testing "negative controls: nil, empty and wrong-protocol maps"
    (doseq [fns [nil {} {"other" (fn [& _] {})}]]
      (let [e (try (extraction/claimable-classification sew-replay "run-1" fns) nil
                   (catch clojure.lang.ExceptionInfo e e))]
        (is (some? e))
        (is (= :claimable-classification-fns (:missing-option (ex-data e))))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (extraction/claimable-classification sew-replay "run-1")))))

(deftest host-supplied-builder-receives-the-single-world-arguments
  (let [seen (atom nil)
        builder (fn [& args] (reset! seen (apply hash-map args)) {"built" true})
        doc (extraction/claimable-classification sew-replay "run-1" {"sew-v1" builder})]
    (is (= {"built" true} doc))
    (is (= [{:w 1}] (:worlds @seen)))
    (is (= "scenario/s1" (:scope @seen)))
    (is (= 1 (:scenarios-passed @seen)))
    (is (= {:run_id "run-1" :producer "scenario-extraction.clj"} (:provenance @seen)))))

(deftest generic-protocols-report-not-applicable-without-any-host-function
  (doseq [protocol ["yield-v1" "dummy" nil]]
    (let [doc (extraction/claimable-classification
               {:protocol/id protocol :world {}} "run-2")]
      (is (= "not-applicable" (get doc "status")))
      (is (= (or protocol "unknown") (get doc "protocol_id"))))))
