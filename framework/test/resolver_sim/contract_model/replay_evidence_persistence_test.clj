(ns resolver-sim.contract-model.replay-evidence-persistence-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.evidence.chain-registry :as chain-registry]
            [resolver-sim.evidence.config :as evcfg]
            [resolver-sim.protocols.counter :as counter])
  (:import (java.nio.file Files)))

(def ^:private counter-scenario
  {:scenario-id "evidence-persistence-counter"
   :schema-version "1.0"
   :initial-block-time 1000
   :agents [{:id "a" :address "0xA"}]
   :events [{:seq 0 :time 1000 :agent "a" :action "increment" :params {:by 2}}
            {:seq 1 :time 1001 :agent "a" :action "decrement" :params {:by 1}}]})

(defn- files-under [^java.io.File dir]
  (if (.exists dir)
    (set (map #(.getPath ^java.io.File %) (filter #(.isFile ^java.io.File %) (file-seq dir))))
    #{}))

(defn- fresh-dir []
  (.toFile (Files/createTempDirectory "evidence-persistence-test" (make-array java.nio.file.attribute.FileAttribute 0))))

(defn- run [dir opts]
  (binding [evcfg/*artifact-dir* (.getPath ^java.io.File dir)]
    (chain-registry/with-fresh-evidence-context*
      (fn []
        (let [result (replay/replay-events counter/protocol counter-scenario opts)
              snap (chain-registry/registry-snapshot)]
          {:result result
           :evidence-hashes (sort (:evidence-hashes snap))})))))

(deftest memory-persistence-writes-no-files-and-registers-commitments
  (testing ":evidence-persistence :memory writes no files and keeps in-memory commitments"
    (let [dir (fresh-dir)
          before (files-under dir)
          {:keys [result evidence-hashes]} (run dir {:evidence-persistence :memory})]
      (is (= :pass (:outcome result)))
      (is (= before (files-under dir)) "no artifact files written in :memory mode")
      (is (seq evidence-hashes) "in-memory registry holds commitments"))))

(deftest persisted-mode-writes-files-as-before
  (testing "default (:persisted) still writes event-evidence artifacts"
    (let [dir (fresh-dir)
          {:keys [result]} (run dir {})]
      (is (= :pass (:outcome result)))
      (is (seq (files-under dir))))))

(deftest memory-and-persisted-commitments-match
  (testing "the registered commitments are identical in :memory and :persisted modes"
    (let [mem (:evidence-hashes (run (fresh-dir) {:evidence-persistence :memory}))
          per (:evidence-hashes (run (fresh-dir) {:evidence-persistence :persisted}))]
      (is (seq mem))
      (is (= per mem)))))

(deftest invalid-evidence-persistence-fails-closed
  (testing "unknown :evidence-persistence values throw"
    (let [ex (try (replay/replay-events counter/protocol counter-scenario
                                        {:evidence-persistence :bogus})
                  nil
                  (catch clojure.lang.ExceptionInfo e e))]
      (is (some? ex))
      (is (= :invalid-evidence-persistence (:reason (ex-data ex)))))))

(deftest memory-with-required-checkpoint-evidence-fails-closed
  (testing ":memory cannot satisfy required checkpoint evidence"
    (let [ex (try (replay/replay-events counter/protocol counter-scenario
                                        {:evidence-persistence :memory
                                         :require-checkpoint-evidence? true})
                  nil
                  (catch clojure.lang.ExceptionInfo e e))]
      (is (some? ex))
      (is (= :evidence-persistence-required-by-policy (:reason (ex-data ex)))))))
