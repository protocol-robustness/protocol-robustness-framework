(ns resolver-sim.yield.invariants-hardening-test
  "Targeted unit tests for yield invariants that lack dedicated coverage.
   These tests construct minimal world states and verify invariant pass/fail
   behavior, avoiding the namespace issues in invariants_test.clj."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.yield.invariants :as inv]
            [resolver-sim.yield.risk :as risk]))

;; ── partial-liquidity-principal ─────────────────────────────────────────

(deftest partial-liquidity-principal-passes-on-no-haircut
  (testing "partial-liquidity-principal passes when haircut is 0 during partial liquidity"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal 1000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:fulfilled-amount 800 :deferred-amount 200
                                                     :haircut-amount 0 :basis-amount 1000}}}
                 :yield/risk {:m {:t {:liquidity-mode :shortfall
                                      :failure-modes [:partial-liquidity]}}}}
          risk (get-in world [:yield/risk :m :t])]
      (is (contains? (risk/normalize-failure-modes (:failure-modes risk)) :partial-liquidity))
      (is (inv/holds? :yield/partial-liquidity-principal world)))))

(deftest partial-liquidity-custody-includes-only-available-yield
  (let [world {:yield/risk {:m {:t {:failure-modes #{:partial-liquidity}
                                    :shortfall {:available-ratio 0.5}}}}}
        position {:module/id :m :token :t
                  :principal 10000 :realized-yield 0 :unrealized-yield 800}]
    (is (= 10400 (inv/position-custody-need world position)))))

(deftest partial-liquidity-principal-fails-on-haircut
  (testing "partial-liquidity-principal fails when haircut > 0 during partial liquidity"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal 1000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:fulfilled-amount 800 :deferred-amount 100
                                                     :haircut-amount 100 :basis-amount 1000}}}
                 :yield/risk {:m {:t {:liquidity-mode :shortfall
                                      :failure-modes [:partial-liquidity]}}}}
          risk (get-in world [:yield/risk :m :t])]
      (is (contains? (risk/normalize-failure-modes (:failure-modes risk)) :partial-liquidity))
      (is (not (inv/holds? :yield/partial-liquidity-principal world))))))

(deftest partial-liquidity-principal-passes-when-not-partial
  (testing "partial-liquidity-principal passes when not in partial-liquidity mode"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :active
                                         :principal 1000}}}
          risk (get-in world [:yield/risk :m :t] {})]
      (is (not (contains? (risk/normalize-failure-modes (:failure-modes risk)) :partial-liquidity)))
      (is (inv/holds? :yield/partial-liquidity-principal world)))))

;; ── value-conservation ─────────────────────────────────────────────────

(deftest value-conservation-passes-on-valid-shortfall
  (testing "value-conservation passes when deferred + haircut <= principal + unrealized"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal 1000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:deferred-amount 300 :haircut-amount 100
                                                     :fulfilled-amount 600 :basis-amount 1000}}}}]
      (is (inv/holds? :yield/value-conservation world)))))

(deftest value-conservation-uses-pre-settlement-value-when-recorded
  (testing "deferred yield remains bounded by value recorded before position yield is cleared"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal 10000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:deferred-amount 10500 :haircut-amount 0
                                                     :fulfilled-amount 0 :basis-amount 10500
                                                     :settlement-value 10500}}}}]
      (is (inv/holds? :yield/value-conservation world))
      (is (not (inv/holds? :yield/value-conservation
                           (assoc-in world [:yield/positions "u1" :shortfall :settlement-value]
                                     10499)))))))

(deftest value-conservation-fails-on-excessive-shortfall
  (testing "value-conservation fails when deferred + haircut exceeds principal + unrealized"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal 100 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:deferred-amount 300 :haircut-amount 100
                                                     :fulfilled-amount 600 :basis-amount 1000}}}}]
      (is (not (inv/holds? :yield/value-conservation world))))))

(deftest value-conservation-passes-on-negative-unrealized
  (testing "value-conservation handles negative unrealized (mark-to-market)"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal 1000 :realized-yield 0 :unrealized-yield -100
                                         :shortfall {:deferred-amount 300 :haircut-amount 100
                                                     :fulfilled-amount 600 :basis-amount 1000}}}}]
      (is (inv/holds? :yield/value-conservation world)))))

(deftest value-conservation-passes-when-no-shortfall
  (testing "value-conservation passes trivially when no shortfall exists"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :active
                                         :principal 1000}}}]
      (is (inv/holds? :yield/value-conservation world)))))

;; ── deferred-reclaim ───────────────────────────────────────────────────

(deftest deferred-reclaim-passes-on-clean-withdrawn
  (testing "deferred-reclaim passes on withdrawn position with no shortfall"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :withdrawn
                                         :principal 0 :realized-yield 0 :unrealized-yield 0
                                         :reclaimed-amount 100}}}]
      (is (inv/holds? :yield/deferred-reclaim world)))))

(deftest deferred-reclaim-fails-on-withdrawn-with-shortfall
  (testing "deferred-reclaim fails when withdrawn position still has shortfall"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :withdrawn
                                         :principal 0 :realized-yield 0 :unrealized-yield 0
                                         :reclaimed-amount 100
                                         :shortfall {:basis-amount 1000 :fulfilled-amount 600
                                                     :deferred-amount 400 :haircut-amount 0}}}}]
      (is (not (inv/holds? :yield/deferred-reclaim world))))))

(deftest deferred-reclaim-passes-on-active-position
  (testing "deferred-reclaim passes for non-withdrawn positions"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :active
                                         :principal 1000}}}]
      (is (inv/holds? :yield/deferred-reclaim world)))))

(deftest deferred-reclaim-fails-on-negative-reclaimed
  (testing "deferred-reclaim fails when reclaimed-amount is negative"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :withdrawn
                                         :principal 0 :realized-yield 0 :unrealized-yield 0
                                         :reclaimed-amount -50}}}]
      (is (not (inv/holds? :yield/deferred-reclaim world))))))

;; ── aggregate-shortfall-cap ─────────────────────────────────────────────

(deftest aggregate-shortfall-cap-passes-on-valid
  (testing "aggregate shortfall cap passes when basis <= value"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal 1000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 600 :fulfilled-amount 400
                                                     :deferred-amount 200 :haircut-amount 0}}
                                   "u2" {:module/id :m :token :t :status :unwinding
                                         :principal 2000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 800 :fulfilled-amount 600
                                                     :deferred-amount 200 :haircut-amount 0}}}}]
      (is (inv/holds? :yield/aggregate-shortfall-cap world)))))

(deftest aggregate-shortfall-cap-fails-on-overage
  (testing "aggregate shortfall cap fails when basis exceeds value"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal 100 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 600 :fulfilled-amount 400
                                                     :deferred-amount 200 :haircut-amount 0}}
                                   "u2" {:module/id :m :token :t :status :unwinding
                                         :principal 200 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 800 :fulfilled-amount 600
                                                     :deferred-amount 200 :haircut-amount 0}}}}]
      (is (not (inv/holds? :yield/aggregate-shortfall-cap world))))))

(deftest aggregate-shortfall-cap-passes-on-empty-positions
  (testing "aggregate shortfall cap passes with no positions"
    (let [world {:yield/positions {}}]
      (is (inv/holds? :yield/aggregate-shortfall-cap world)))))

(deftest aggregate-shortfall-cap-separates-modules
  (testing "aggregate shortfall cap separates different module/token pairs"
    (let [world {:yield/positions {"u1" {:module/id :m1 :token :t1 :status :unwinding
                                         :principal 1000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 600 :fulfilled-amount 400
                                                     :deferred-amount 200 :haircut-amount 0}}
                                   "u2" {:module/id :m2 :token :t2 :status :unwinding
                                         :principal 2000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 500 :fulfilled-amount 400
                                                     :deferred-amount 100 :haircut-amount 0}}}}]
      (is (inv/holds? :yield/aggregate-shortfall-cap world)))))

(deftest aggregate-shortfall-cap-fails-closed-on-non-integral-basis
  (testing "a fractional basis-amount is never silently truncated to long"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal 1 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 1.5}}}}
          result (inv/check-aggregate-shortfall-cap world)]
      (is (not (:holds? result)))
      (is (some #(= :non-integral-amount (:code %)) (:violations result)))
      (is (not (inv/holds? :yield/aggregate-shortfall-cap world))))))

(deftest aggregate-shortfall-cap-fails-closed-on-malformed-amount
  (testing "a non-numeric amount is flagged, not coerced"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal "one"}}}
          result (inv/check-aggregate-shortfall-cap world)]
      (is (not (:holds? result)))
      (is (some #(= :non-integral-amount (:code %)) (:violations result))))))

(deftest aggregate-shortfall-alias-stays-in-agreement
  (testing "the compatibility alias performs the identical check, including
            the non-integral fail-closed guard"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal 1 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 1.5}}}}
          cap (inv/check-aggregate-shortfall-cap world)
          alias (inv/check-aggregate-shortfall world)]
      (is (= (:holds? cap) (:holds? alias)))
      (is (= (:violations cap) (:violations alias))))))

;; ── aggregate-shortfall ────────────────────────────────────────────────────

(deftest aggregate-shortfall-passes-on-valid
  (testing "aggregate shortfall passes when total basis <= total value"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal 1000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 600 :fulfilled-amount 400
                                                     :deferred-amount 200 :haircut-amount 0}}
                                   "u2" {:module/id :m :token :t :status :unwinding
                                         :principal 2000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 800 :fulfilled-amount 600
                                                     :deferred-amount 200 :haircut-amount 0}}}}]
      (is (inv/holds? :yield/aggregate-shortfall world)))))

(deftest aggregate-shortfall-fails-on-overage
  (testing "aggregate shortfall fails when total basis exceeds total value"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal 100 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 600 :fulfilled-amount 400
                                                     :deferred-amount 200 :haircut-amount 0}}
                                   "u2" {:module/id :m :token :t :status :unwinding
                                         :principal 200 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 800 :fulfilled-amount 600
                                                     :deferred-amount 200 :haircut-amount 0}}}}]
      (is (not (inv/holds? :yield/aggregate-shortfall world))))))

(deftest aggregate-shortfall-passes-on-empty-positions
  (testing "aggregate shortfall passes with no positions"
    (let [world {:yield/positions {}}]
      (is (inv/holds? :yield/aggregate-shortfall world)))))

(deftest aggregate-shortfall-separates-modules
  (testing "aggregate shortfall separates different module/token pairs"
    (let [world {:yield/positions {"u1" {:module/id :m1 :token :t1 :status :unwinding
                                         :principal 1000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 600 :fulfilled-amount 400
                                                     :deferred-amount 200 :haircut-amount 0}}
                                   "u2" {:module/id :m2 :token :t2 :status :unwinding
                                         :principal 2000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 500 :fulfilled-amount 400
                                                     :deferred-amount 100 :haircut-amount 0}}}}]
      (is (inv/holds? :yield/aggregate-shortfall world)))))

;; ── aggregate ──────────────────────────────────────────────────────────────

(deftest aggregate-passes-on-valid
  (testing "aggregate consistency passes when splits reconcile and basis <= value"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal 1000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 600 :fulfilled-amount 400
                                                     :deferred-amount 200 :haircut-amount 0}}}}]
      (is (inv/holds? :yield/aggregate world)))))

(deftest aggregate-fails-on-unbalanced-splits
  (testing "aggregate consistency fails when shortfall splits do not reconcile to basis"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal 1000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 600 :fulfilled-amount 400
                                                     :deferred-amount 100 :haircut-amount 0}}}}]
      (is (not (inv/holds? :yield/aggregate world))))))

(deftest aggregate-fails-on-shortfall-over-value
  (testing "aggregate consistency fails when shortfall exceeds available value"
    (let [world {:yield/positions {"u1" {:module/id :m :token :t :status :unwinding
                                         :principal 100 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 600 :fulfilled-amount 400
                                                     :deferred-amount 200 :haircut-amount 0}}}}]
      (is (not (inv/holds? :yield/aggregate world))))))

(deftest aggregate-passes-on-empty-positions
  (testing "aggregate consistency passes with no positions"
    (let [world {:yield/positions {}}]
      (is (inv/holds? :yield/aggregate world)))))

(deftest aggregate-accepts-negative-unrealized-shortfall
  (testing "a legitimate negative-unrealized shortfall (basis folds the loss) reconciles"
    (let [world {:yield/positions {"u" {:module/id :m :token :t :status :unwinding
                                        :principal 100 :realized-yield 0 :unrealized-yield -20
                                        :shortfall {:basis-amount 80 :fulfilled-amount 50
                                                    :deferred-amount 30 :haircut-amount 20}}}}]
      (is (inv/holds? :yield/aggregate world))
      (is (inv/holds? :yield/aggregate-shortfall-cap world)))))

(deftest aggregate-still-rejects-genuine-split-imbalance-with-negative-unrealized
  (testing "a real imbalance is not masked by the negative-unrealized term"
    (let [world {:yield/positions {"u" {:module/id :m :token :t :status :unwinding
                                        :principal 100 :realized-yield 0 :unrealized-yield -20
                                        :shortfall {:basis-amount 80 :fulfilled-amount 50
                                                    :deferred-amount 20 :haircut-amount 20}}}}]
      ;; splits 90 + (-20) = 70 != basis 80
      (is (not (inv/holds? :yield/aggregate world))))))

(deftest aggregate-separates-modules
  (testing "aggregate consistency separates different module/token pairs"
    (let [world {:yield/positions {"u1" {:module/id :m1 :token :t1 :status :unwinding
                                         :principal 1000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 600 :fulfilled-amount 400
                                                     :deferred-amount 200 :haircut-amount 0}}
                                   "u2" {:module/id :m2 :token :t2 :status :unwinding
                                         :principal 2000 :realized-yield 0 :unrealized-yield 0
                                         :shortfall {:basis-amount 500 :fulfilled-amount 400
                                                     :deferred-amount 100 :haircut-amount 0}}}}]
      (is (inv/holds? :yield/aggregate world)))))

; ── aggregate pos-neg fallback boundary ────────────────────────────────────

(deftest aggregate-pos-neg-fallback-only-for-legacy-shortfalls
  (testing "legacy shortfall without :basis-negative-unrealized uses pos-neg fallback"
    (let [world {:yield/positions {"u" {:module/id :m :token :t :status :unwinding
                                        :principal 100 :realized-yield 0 :unrealized-yield -20
                                        :shortfall {:basis-amount 80 :fulfilled-amount 50
                                                    :deferred-amount 30 :haircut-amount 20}}}}]
      (is (inv/holds? :yield/aggregate world))))

  (testing "shared-withdrawal shortfall with :basis-negative-unrealized uses only first disjunct"
    (let [world {:yield/positions {"u" {:module/id :m :token :t :status :unwinding
                                        :principal 100 :realized-yield 0 :unrealized-yield -20
                                        :shortfall {:basis-amount 60 :fulfilled-amount 50
                                                    :deferred-amount 30 :haircut-amount 0
                                                    :basis-negative-unrealized -20}}}}]
      (is (inv/holds? :yield/aggregate world))))

  (testing "tampered :basis-negative-unrealized (zeroed) is detected, not masked by pos-neg"
    (let [world {:yield/positions {"u" {:module/id :m :token :t :status :unwinding
                                        :principal 100 :realized-yield 0 :unrealized-yield -20
                                        :shortfall {:basis-amount 60 :fulfilled-amount 50
                                                    :deferred-amount 30 :haircut-amount 0
                                                    :basis-negative-unrealized 0}}}}]
      (is (not (inv/holds? :yield/aggregate world))
          "zeroed fold with splits exceeding basis must not be masked by pos-neg")))

  (testing "shared-withdrawal shortfall with zero unrealized-yield passes"
    (let [world {:yield/positions {"u" {:module/id :m :token :t :status :unwinding
                                        :principal 100 :realized-yield 0 :unrealized-yield 0
                                        :shortfall {:basis-amount 80 :fulfilled-amount 50
                                                    :deferred-amount 30 :haircut-amount 0
                                                    :basis-negative-unrealized 0}}}}]
      (is (inv/holds? :yield/aggregate world))))

  (testing "shared-withdrawal shortfall with positive unrealized-yield passes"
    (let [world {:yield/positions {"u" {:module/id :m :token :t :status :unwinding
                                        :principal 100 :realized-yield 20 :unrealized-yield 0
                                        :shortfall {:basis-amount 80 :fulfilled-amount 50
                                                    :deferred-amount 30 :haircut-amount 0
                                                    :basis-negative-unrealized 0}}}}]
      (is (inv/holds? :yield/aggregate world))))

  (testing "genuine imbalance with :basis-negative-unrealized present is still rejected"
    (let [world {:yield/positions {"u" {:module/id :m :token :t :status :unwinding
                                        :principal 100 :realized-yield 0 :unrealized-yield -20
                                        :shortfall {:basis-amount 100 :fulfilled-amount 50
                                                    :deferred-amount 30 :haircut-amount 0
                                                    :basis-negative-unrealized -20}}}}]
      (is (not (inv/holds? :yield/aggregate world))
          "basis 100 != splits 50+30+0+(-20)=60 must be rejected"))))
