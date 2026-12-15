(ns resolver-sim.pro-rata.application-checkpoint-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.pro-rata.application :as application]))

(defn- root [character]
  (str "sha256:" (apply str (repeat 64 character))))

(defn- applied-receipt []
  (let [body {:schema-version application/receipt-schema
              :authorization/root (root "a")
              :protocol-effect-set/root (root "b")
              :executed-effect-set/root (root "b")
              :applied-adjustment-refinement/root (root "c")
              :applied-adjustments/root (root "d")
              :state-before/root (root "e")
              :state-after/root (root "f")
              :ledger-before/root (root "1")
              :ledger-after/root (root "2")
              :application/status :applied}]
    (assoc body :applied-effect-receipt/root
           (hc/domain-hash :applied-effect-receipt body))))

(deftest applied-pro-rata-receipt-binds-checkpoint-start-and-evidence
  (let [receipt (applied-receipt)
        bindings (application/checkpoint-manifest-bindings receipt)
        execution-manifest (merge {:research-execution-manifest/root (root "3")}
                                  bindings)]
    (is (application/receipt-valid? receipt))
    (is (:valid? (application/verify-checkpoint-manifest-binding
                  execution-manifest receipt)))
    (is (= (:state-after/root receipt)
           (:checkpoint/starting-basis-root execution-manifest)))
    (is (= (hash-ref/sha256-ref (:applied-effect-receipt/root receipt))
           (get-in execution-manifest
                   [:checkpoint/evidence-roots :pro-rata/applied-effect-receipt])))
    (is (not (:valid? (application/verify-checkpoint-manifest-binding
                       (assoc execution-manifest :checkpoint/starting-basis-root (root "5"))
                       receipt))))
    (is (not (:valid? (application/verify-checkpoint-manifest-binding
                       (update execution-manifest :checkpoint/evidence-roots
                               dissoc :pro-rata/authorization)
                       receipt))))))
