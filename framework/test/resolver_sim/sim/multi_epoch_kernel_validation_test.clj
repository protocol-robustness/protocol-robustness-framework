(ns resolver-sim.sim.multi-epoch-kernel-validation-test
  "Kernel validation in multi-epoch runs is supplied by the caller. PRF has no
   protocol kernel of its own, so a missing function must fail explicitly."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.sim.multi-epoch :as me])
  (:import (java.util SplittableRandom)))

(def ^:private base-params
  {:n-resolvers 6
   :kernel-validation-sample-size 3
   :kernel-validation-min-pass-rate 0.8})

(defn- run [params]
  (me/run-multi-epoch (SplittableRandom. 1) 2 20 params))

(deftest supplied-validation-fn-is-called-once-per-epoch
  (let [calls (atom [])
        result (run (assoc base-params
                           :kernel-validation-fn
                           (fn [_ n _] (swap! calls conj n) {:pass-rate 1.0 :pass-count n :fail-count 0})))]
    (is (= [3 3] @calls))
    (is (= 1.0 (-> result :epoch-results first :kernel-validation :pass-rate)))
    (is (false? (-> result :epoch-results first :kernel-validation :below-threshold?)))))

(deftest below-threshold-pass-rate-is-flagged
  (let [result (run (assoc base-params
                           :kernel-validation-fn (fn [_ n _] {:pass-rate 0.5 :pass-count 1 :fail-count (dec n)})))
        kv (-> result :epoch-results first :kernel-validation)]
    (is (true? (:below-threshold? kv)))
    (is (= :kernel-validation-below-threshold (-> kv :violations first :type)))))

(deftest missing-validation-fn-fails-explicitly
  (testing "requested validation without a function is never skipped silently"
    (let [error (try (run base-params) nil (catch clojure.lang.ExceptionInfo e e))]
      (is (some? error))
      (is (= :kernel-validation/validation-fn-missing (:reason (ex-data error)))))))

(deftest no-validation-requested-needs-no-fn
  (is (nil? (-> (run (dissoc base-params :kernel-validation-sample-size))
                :epoch-results first :kernel-validation))))
