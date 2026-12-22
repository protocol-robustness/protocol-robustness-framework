(ns resolver-sim.researcher.checkpoint-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.researcher.checkpoint :as checkpoint]
            [resolver-sim.researcher.fixtures :as fx]
            [resolver-sim.support.ed25519 :as ed25519]))

(def ^:private kp (ed25519/keypair :checkpoint-test))
(def ^:private other (ed25519/keypair :other-test))

(defn- chain
  ([n] (chain n nil))
  ([n heads-fn]
   (fx/checkpoint-chain kp "sha256:manifest" "policy-root" n
                        (or heads-fn
                            (fn [i] {:commitments {:length (inc i) :head (str "c" i)}})))))

(deftest sign-and-verify-round-trip
  (let [cp (first (chain 1))]
    (is (:ok? (checkpoint/verify-checkpoint cp)))))

(deftest tampered-body-is-a-root-mismatch
  (let [cp (assoc (first (chain 1)) :checkpoint/manifest-root "sha256:other")]
    (is (= [:root-mismatch] (:errors (checkpoint/verify-checkpoint cp))))))

(deftest tampered-signature-is-rejected
  (let [cp (first (chain 1))
        sig (:signature cp)
        flipped (str (if (= \0 (first sig)) "1" "0") (subs sig 1))
        cp' (assoc cp :signature flipped)]
    (is (= [:bad-signature] (:errors (checkpoint/verify-checkpoint cp'))))))

(deftest signature-by-another-key-is-rejected
  (let [cp (fx/checkpoint-chain other "m" "p" 1)
        forged (assoc (first cp) :repository/identity (:public-hex kp))]
    (is (not (:ok? (checkpoint/verify-checkpoint forged))))))

(deftest chain-gap-is-detected
  (let [[c0 _ c2] (chain 3)]
    (is (contains? (set (:errors (checkpoint/verify-chain [c0 c2]))) :chain-gap))))

(deftest heads-regress-is-detected
  (let [cps (chain 2 (fn [i] {:commitments {:length (if (zero? i) 5 4) :head "x"}}))]
    (is (contains? (set (:errors (checkpoint/verify-chain cps))) :heads-regress))))

(deftest consistent-chain-verifies
  (is (:ok? (checkpoint/verify-chain (chain 4)))))

(deftest same-seq-conflict-produces-a-third-party-verifiable-record
  (let [a (first (chain 1))
        b (checkpoint/build-checkpoint
           (assoc (select-keys a [:repository/identity :checkpoint/seq :checkpoint/previous
                                  :checkpoint/manifest-root :checkpoint/policy-set-root
                                  :checkpoint/heads :checkpoint/lineage-heads])
                  :checkpoint/manifest-root "sha256:different")
           (:private-key kp))
        {:keys [conflicts invalid]} (checkpoint/detect-conflicts [a b])
        rec (first (filter #(= :same-seq (:kind %)) conflicts))]
    (is (empty? invalid))
    (is (some? rec))
    (is (checkpoint/verify-conflict-record rec))
    (testing "mutating a named checkpoint invalidates the record"
      (let [mutated (update-in rec [:checkpoints 0] assoc :checkpoint/manifest-root "sha256:x")]
        (is (not (checkpoint/verify-conflict-record mutated)))))))

(deftest single-history-yields-no-conflicts
  (let [cps (chain 4)
        {:keys [conflicts invalid]} (checkpoint/detect-conflicts cps)]
    (is (empty? conflicts))
    (is (empty? invalid))))

(deftest non-extending-checkpoint-is-flagged
  (let [[c0 _] (chain 2)
        c1-fork (checkpoint/build-checkpoint
                 (assoc (select-keys c0 [:repository/identity :checkpoint/manifest-root
                                         :checkpoint/policy-set-root :checkpoint/heads
                                         :checkpoint/lineage-heads])
                        :checkpoint/seq 1
                        :checkpoint/previous "not-c0")
                 (:private-key kp))
        {:keys [conflicts]} (checkpoint/detect-conflicts [c0 c1-fork])
        rec (first (filter #(= :non-extending (:kind %)) conflicts))]
    (is (some? rec))
    (is (checkpoint/verify-conflict-record rec))))

(deftest invalid-signature-is-not-a-conflict
  (let [a (first (chain 1))
        forged (assoc (checkpoint/build-checkpoint
                       (assoc (select-keys a [:repository/identity :checkpoint/seq :checkpoint/previous
                                              :checkpoint/manifest-root :checkpoint/policy-set-root
                                              :checkpoint/heads :checkpoint/lineage-heads])
                              :checkpoint/manifest-root "sha256:different")
                       (:private-key kp))
                      :signature (:signature a))
        {:keys [conflicts invalid]} (checkpoint/detect-conflicts [a forged])]
    (is (empty? conflicts))
    (is (= 1 (count invalid)))))
