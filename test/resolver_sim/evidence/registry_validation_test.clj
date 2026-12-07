(ns resolver-sim.evidence.registry-validation-test
  (:require [clojure.data.json :as json]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.evidence.registry-validation :as sut]
            [resolver-sim.evidence.chain :as chain]
            [resolver-sim.io.event-evidence :as event-evidence]
            [resolver-sim.hash.canonical :as hc]))

(defn- temp-dir []
  (let [f (java.io.File/createTempFile "registry-validation" "")]
    (.delete f)
    (.mkdirs f)
    f))

(defn- validation-for [artifact embedded-hash & [layer]]
  (let [dir (temp-dir)
        evidence-dir (io/file dir "event-evidence")
        _ (.mkdirs evidence-dir)
        file (io/file evidence-dir "evidence.json")
        _ (spit file (json/write-str (hc/evidence-content-preimage
                                      (assoc artifact :evidence/hash embedded-hash))
                                     {:key-fn event-evidence/qualified-key}))
        entry {:evidence/id "e1" :evidence/type :example
               :hash/content embedded-hash :file/path "event-evidence/evidence.json"
               :scenario/id "scenario-1" :run/id "run-1" :event/index 0
               :evidence/layer (or layer :diagnostic)}
        result (sut/validate-evidence-registry {:entries [entry] :indexes {}}
                                               :artifact-dir (.getAbsolutePath dir))]
    (try
      (first (filter #(= "every-content-hash-matches-file" (:id %)) (:checks result)))
      (finally (io/delete-file dir :recursively)))))

(deftest registry-validation-recomputes-the-evidence-preimage
  (let [body {:evidence/type :example :payload {:amount 7
                                                :fraction 1/3
                                                :qualified-value :scheme/value}}
        hash (hc/hash-with-intent {:hash/intent :evidence-content} body)]
    (testing "an unchanged embedded hash does not hide payload tampering"
      (let [check (validation-for (assoc body :payload {:amount 8}) hash)]
        (is (= :failed (:status check)))))
    (testing "a legitimate canonical evidence hash passes"
      (let [check (validation-for body hash)]
        (is (= :passed (:status check)))))))

(deftest registry-validation-rejects-rewritten-hash-without-rewritten-content
  (let [body {:evidence/type :example :payload {:amount 7}}
        forged-hash (hc/hash-with-intent {:hash/intent :evidence-content}
                                         {:evidence/type :example :payload {:amount 9}})
        check (validation-for body forged-hash)]
    (is (= :failed (:status check)))))

(deftest registry-validation-rejects-hashes-from-another-intent
  (let [body {:evidence/type :example :payload {:amount 7}}
        wrong-intent-hash (hc/hash-with-intent {:hash/intent :world-structure} body)
        check (validation-for body wrong-intent-hash)]
    (is (= :failed (:status check)))))

(deftest registry-validation-rejects-missing-and-corrupt-artifacts
  (let [body {:evidence/type :example :payload {:amount 7}}
        content-hash (hc/hash-with-intent {:hash/intent :evidence-content} body)
        entry {:evidence/id "e1" :evidence/type :example
               :hash/content content-hash :file/path "event-evidence/evidence.json"
               :scenario/id "scenario-1" :run/id "run-1" :event/index 0
               :evidence/layer :diagnostic}
        dir (temp-dir)
        evidence-dir (io/file dir "event-evidence")
        _ (.mkdirs evidence-dir)
        file (io/file evidence-dir "evidence.json")]
    (try
      (let [missing (sut/validate-evidence-registry {:entries [entry] :indexes {}}
                                                    :artifact-dir (.getAbsolutePath dir))]
        (is (= :failed (:status (first (filter #(= "every-path-exists-and-is-contained" (:id %))
                                               (:checks missing))))))
        (is (= :failed (:status (first (filter #(= "every-content-hash-matches-file" (:id %))
                                               (:checks missing)))))))
      (spit file "{")
      (let [corrupt (sut/validate-evidence-registry {:entries [entry] :indexes {}}
                                                    :artifact-dir (.getAbsolutePath dir))]
        (is (= :failed (:status (first (filter #(= "every-content-hash-matches-file" (:id %))
                                               (:checks corrupt)))))))
      (finally (io/delete-file dir :recursively)))))

(deftest registry-validation-requires-targeted-evidence-chain-binding
  (let [rewritten-body {:evidence/type :example :payload {:amount 9}}
        rewritten-hash (hc/hash-with-intent {:hash/intent :evidence-content} rewritten-body)]
    (let [dir (temp-dir)
          evidence-dir (io/file dir "event-evidence")
          _ (.mkdirs evidence-dir)
          file (io/file evidence-dir "evidence.json")
          _ (spit file (json/write-str (assoc rewritten-body :evidence/hash rewritten-hash)
                                       {:key-fn event-evidence/qualified-key}))
          entry {:evidence/id "e1" :evidence/type :example :evidence/layer :targeted-protocol
                 :hash/content rewritten-hash :file/path "event-evidence/evidence.json"
                 :scenario/id "scenario-1" :run/id "run-1" :event/index 0}
          result (sut/validate-evidence-registry {:entries [entry] :indexes {}}
                                                 :artifact-dir (.getAbsolutePath dir))]
      (try
        (is (= :passed (:status (first (filter #(= "every-content-hash-matches-file" (:id %))
                                               (:checks result))))))
        (is (= :failed (:status (first (filter #(= "evidence-chain-references-valid" (:id %))
                                               (:checks result))))))
        (finally (io/delete-file dir :recursively))))))

(deftest registry-validation-verifies-the-chain-link-preimage
  (let [body {:evidence/type :example :payload {:amount 7}}
        content-hash (hc/hash-with-intent {:hash/intent :evidence-content} body)
        linked (assoc body
                      :evidence/hash content-hash
                      :evidence/chain-seq 1
                      :evidence/chain-hash-scheme "link-v1"
                      :evidence/chain-prev-hash nil
                      :evidence/chain-self-hash (chain/chain-link-hash content-hash 1 nil))
        dir (temp-dir)
        evidence-dir (io/file dir "event-evidence")
        _ (.mkdirs evidence-dir)
        file (io/file evidence-dir "evidence.json")
        entry {:evidence/id "e1" :evidence/type :example :evidence/layer :targeted-protocol
               :evidence/chain-seq 1 :hash/content content-hash
               :file/path "event-evidence/evidence.json"
               :scenario/id "scenario-1" :run/id "run-1" :event/index 0}]
    (try
      (spit file (json/write-str linked {:key-fn event-evidence/qualified-key}))
      (let [valid (sut/validate-evidence-registry {:entries [entry] :indexes {}}
                                                  :artifact-dir (.getAbsolutePath dir))]
        (is (= :passed (:status (first (filter #(= "evidence-chain-references-valid" (:id %))
                                               (:checks valid)))))))
      (spit file (json/write-str (assoc linked :evidence/chain-self-hash "sha256:tampered")
                                 {:key-fn event-evidence/qualified-key}))
      (let [invalid (sut/validate-evidence-registry {:entries [entry] :indexes {}}
                                                    :artifact-dir (.getAbsolutePath dir))]
        (is (= :failed (:status (first (filter #(= "evidence-chain-references-valid" (:id %))
                                               (:checks invalid)))))))
      (finally (io/delete-file dir :recursively)))))
