(ns resolver-sim.protocols.research-withdrawal-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [clojure.java.io :as io]
            [clojure.data.json :as json]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.evidence.chain :as chain]
            [resolver-sim.io.atomic-file :as atomic-file]
            [resolver-sim.evidence.config :as evcfg]
            [resolver-sim.scenario.runner :as scenario-runner]
            [resolver-sim.scenario.suites :as suites]
            [resolver-sim.protocols.registry :as registry]
            [resolver-sim.protocols.research.extension]
            ))

(def scenario-file "examples/researcher-incentive/eas-08/withdrawal-challenge-run.edn")

(defn- scenario [] (edn/read-string (slurp scenario-file)))

(defn- semantic-result [result]
  (let [world (get-in result [:trace (dec (:events-processed result)) :world])]
    {:outcome (:outcome result)
     :events-processed (:events-processed result)
     :event-results (mapv #(select-keys % [:seq :action :result :invariants-ok?])
                          (:trace result))
     :settlement (select-keys (:research/settlement world) [:cash :restricted :paid])
     :challenge (some-> (:research/challenge world)
                        (select-keys [:workflow/status :accounting :invariants]))}))

(deftest complete-withdrawal-and-challenge-replay-is-persisted-and-reproducible
  (let [adapter (registry/get-protocol "research-v1")
        input (scenario)
        root (.toFile (java.nio.file.Files/createTempDirectory
                       "eas-08-replay-" (make-array java.nio.file.attribute.FileAttribute 0)))
        stored (binding [evcfg/*artifact-dir* (.getAbsolutePath root)]
                 (replay/replay-with-protocol adapter input
                                              {:run-id "eas-08-reference" :allow-dirty? true}))
        replay-result-path (io/file root "replay-result.json")
        _ (atomic-file/write-text! replay-result-path
                                   (replay/result->json-str stored)
                                   {:replace? false})
        persisted-result (json/read-str (slurp replay-result-path) :key-fn keyword)
        reproduction (replay/replay-events adapter input
                                           {:run-id "eas-08-independent-reproduction"})
        trace (:trace stored)
        final-world (get-in (last trace) [:world])
        settlement (get final-world :research/settlement)
        workflow (get final-world :research/challenge)
        evidence-registry (json/read-str (slurp (io/file root "evidence-registry.json"))
                                         :key-fn keyword)
        files (->> (file-seq root) (filter #(.isFile %)) vec)]
    (testing "normal replay records each allocation, reproduction, payout and challenge transition"
      (is (= :pass (:outcome stored)))
      (is (= 6 (:events-processed stored)))
      (is (= [0 1 2 3 4 5] (mapv :seq trace)))
      (is (= 0 (get-in stored [:metrics :invariant-violations])))
      (is (= {:alice 35 :bob 21 :carol 14}
             (get-in final-world [:research/reproduction :rows])))
      (is (= {:alice 35 :bob 21 :carol 14} (:paid settlement)))
      (is (= 0 (:cash settlement)))
      (is (= 10 (:restricted settlement)))
      (is (= 30 (get-in final-world [:research/allocation :unmet-request])))
      (is (= :complete (:workflow/status workflow)))
      (is (= {:challenger/opening 500 :challenger/after-post 400
              :challenger/closing 500 :reserve/closing 0}
             (:accounting workflow)))
      (is (every? true? (vals (:invariants workflow)))))
    (testing "independent replay has the same semantic trace and evidence was written"
      (is (= "pass" (:outcome persisted-result)))
      (is (= "6" (:events-processed persisted-result)))
      (is (= 6 (count (:trace persisted-result))))
      (is (= (semantic-result stored) (semantic-result reproduction)))
      (is (seq files))
      (is (>= (:evidence-count evidence-registry) 12))
      (is (:valid (chain/verify-registry-hash evidence-registry)))
      (is (some #(re-find #"evidence|chain|cursor" (.getName %)) files)))))

(deftest registered-strict-suite-qualifies-positive-and-intended-negative-controls
  (let [paths (suites/suite-paths :eas-08-withdrawal-challenge)
        entries (mapv (fn [path]
                        (let [scenario (edn/read-string (slurp path))]
                          {:name (:scenario-id scenario) :scenario scenario}))
                      paths)
        adapter (registry/get-protocol (suites/suite-protocol-id
                                        :eas-08-withdrawal-challenge))
        result (scenario-runner/run-collection
                {:entries entries
                 :replay-fn #(replay/replay-events adapter % {:run-id "eas-08-suite"})}
                {:strict-qualification? true})
        negative (second (:results result))]
    (is (= 2 (:total result)))
    (is (:ok? result))
    (is (:pass? (first (:results result))))
    (is (:pass? negative))
    (is (= :invariant-violation (get-in negative [:replay-result :halt-reason])))
    (is (= :fail (get-in negative [:replay-result :outcome])))
    (is (pos? (get-in negative [:replay-result :metrics :invariant-violations])))
    (is (= :invariant-violation (:expected-halt-reason negative)))))
