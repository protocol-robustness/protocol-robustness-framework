(ns resolver-sim.test-vectors.pro-rata-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.test-vectors.pro-rata :as sut]
            [resolver-sim.yield.partial-fill :as partial-fill]))

(defn- parse-amount
  [x]
  (bigint x))

(defn- get-in-str
  [m ks]
  (get-in m (mapv name ks)))

(defn- liquidity-vector?
  [v]
  (= "liquidity-fulfillment" (:domain v)))

(defn- assert-liquidity-invariants
  [v]
  (let [out (:expected-output v)
        total-requested (parse-amount (:total-requested out))
        total-fulfilled (parse-amount (:total-fulfilled out))
        total-unmet (parse-amount (:total-unmet out))
        available (parse-amount (:available-liquidity out))]
    (is (= total-requested (+ total-fulfilled total-unmet)))
    (is (<= total-fulfilled available))
    (doseq [bucket (:bucket-results out)]
      (let [claim (parse-amount (:claim-amount bucket))
            fulfilled (parse-amount (:fulfilled-amount bucket))
            unmet (parse-amount (:unmet-amount bucket))]
        (is (<= 0 fulfilled claim))
        (is (<= 0 unmet))))))

(deftest emitters-are-pure-wrappers-around-current-implementations
  (testing "liquidity vector expected output reflects calculate-fulfillment-pro-rata"
    (let [spec {:vector-id "wrapper-liquidity"
                :description "wrapper check"
                :available-liquidity 500
                :requested {:principal 700 :realized-yield 300}}
          policy (merge partial-fill/default-partial-fill-policy
                        {:mode :pro-rata :rounding-policy :largest-remainder})
          expected (partial-fill/calculate-fulfillment-pro-rata 500 (:requested spec) policy)
          emitted (sut/emit-liquidity-fulfillment-vector spec)]
      (is (= expected (get-in emitted [:expected-output :reference-output]))))))

(deftest emitted-vectors-have-schema-and-satisfy-invariants
  (doseq [v (sut/golden-vectors)]
    (testing (:vector-id v)
      (is (contains? v :schema-version))
      (is (seq (:invariants v)))
      (is (seq (:canonical-input-hash v)))
      (is (seq (:canonical-expected-output-hash v)))
      (is (seq (:full-vector-hash v)))
      (case (:domain v)
        "liquidity-fulfillment"
        (do
          (is (liquidity-vector? v))
          (is (= sut/liquidity-schema-version (:schema-version v)))
          (assert-liquidity-invariants v))

        "slash-allocation"
        (do
          (is (= "slash-allocation-vector.v1" (:schema-version v)))
          (is (= (:full-vector-hash v)
                 (sut/canonical-hash (dissoc v :full-vector-hash)))))

        (is false (str "unknown vector domain: " (:domain v)))))))

(deftest deterministic-json-and-hashes
  (let [v (first (sut/golden-vectors))
        json-1 (sut/canonical-json v)
        json-2 (sut/canonical-json v)]
    (is (= json-1 json-2))
    (is (= (:canonical-input-hash v) (sut/canonical-hash (:input v))))
    (is (= (:canonical-expected-output-hash v)
           (sut/canonical-hash (:expected-output v))))
    (is (= (:full-vector-hash v)
           (sut/canonical-hash (dissoc v :full-vector-hash))))))

(deftest json-output-round-trips-cleanly
  (doseq [v (sut/golden-vectors)]
    (let [json (sut/canonical-json v)
          parsed (sut/read-json json)]
      (is (= (:schema-version v) (get parsed "schema-version")))
      (is (= (:vector-id v) (get parsed "vector-id")))
      (is (= (:domain v) (get parsed "domain")))
      (is (= (:full-vector-hash v) (get parsed "full-vector-hash")))
      (is (= "amount-like and weight-like fields are decimal strings; no floats"
             (get-in-str parsed [:units :json-numeric-representation]))))))

(deftest committed-golden-fixtures-match-emitters
  (doseq [v (sut/golden-vectors)]
    (let [path (str "test-vectors/pro-rata/" (sut/vector-filename v))
          resource (io/resource path)]
      (testing path
        (is (some? resource))
        (when resource
          (is (= (str (sut/canonical-json v) "\n") (slurp resource))))))))
