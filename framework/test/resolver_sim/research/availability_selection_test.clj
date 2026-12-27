(ns resolver-sim.research.availability-selection-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.research.availability-selection :as selection]))

;; ---------------------------------------------------------------------------
;; Fixtures: example 05 (maximum loss A 30%, B 25%, C 20%; minimise loss)

(def ^:private schema "research-candidate-selection-input.v1")

(defn- candidate
  [id value status & {:keys [unit checks]
                      :or {unit "%" checks ::default}}]
  {:candidate/id id
   :measure {:value value :unit unit}
   :checks (if (= ::default checks)
             [{:check/id :split-resistance :status status}]
             checks)})

(defn- input
  [candidates & {:keys [preference unit] :or {preference {:minimise :value}
                                              unit "%"}}]
  (cond-> {:schema-version schema :question/id :q/max-loss :unit unit
           :candidates (vec candidates)}
    (some? preference) (assoc :preference preference)))

(defn- example-05
  "A and B satisfied; C takes the given status."
  [c-status]
  [(candidate :cand-a 30 :satisfied)
   (candidate :cand-b 25 :satisfied)
   (candidate :cand-c 20 c-status)])

(defn- select-ok [in]
  (let [out (selection/select-candidates in)]
    (is (not (contains? out :ok?)) (str "expected selection, got " (pr-str out)))
    out))

(defn- candidate-of [out id]
  (some #(when (= id (:candidate/id %)) %) (:candidates out)))

(defn- status-of [out id]
  (:status (candidate-of out id)))

(defn- errors-of [in] (:errors (selection/validate-input in)))

;; ---------------------------------------------------------------------------
;; Example 05 transitions

(deftest example-05-c-pending-prefers-b
  (let [out (select-ok (input (example-05 :unknown)))]
    (is (= :pending (status-of out :cand-c)))
    (is (= :cand-b (:preferred out)))
    (is (= :minimise-value (:ranking out)))))

(deftest example-05-c-unmet-is-excluded-and-b-preferred
  (let [out (select-ok (input (example-05 :unmet)))]
    (is (= :excluded (status-of out :cand-c)))
    (is (= :cand-b (:preferred out)))))

(deftest example-05-c-satisfied-is-eligible-and-c-preferred
  (let [out (select-ok (input (example-05 :satisfied)))]
    (is (= :eligible (status-of out :cand-c)))
    (is (= :cand-c (:preferred out)))))

(deftest eligible-to-pending-is-not-still-pending
  (let [eligible (select-ok (input (example-05 :satisfied)))
        pending (select-ok (input (example-05 :unknown)))
        c (selection/compare-selections eligible pending)]
    (is (= {:cand-c [:eligible :pending]} (:changed-status c)))
    (is (empty? (:still-pending c)))
    (is (empty? (:newly-eligible c)))
    (is (empty? (:newly-excluded c)))))

(deftest example-05-transitions-are-reported
  (let [pending (select-ok (input (example-05 :unknown)))
        excluded (select-ok (input (example-05 :unmet)))
        eligible (select-ok (input (example-05 :satisfied)))
        conflict (select-ok (input (example-05 :conflict)))]
    (testing "pending to excluded: C newly excluded, preferred unchanged"
      (let [c (selection/compare-selections pending excluded)]
        (is (= {:cand-c [:pending :excluded]} (:changed-status c)))
        (is (= [:cand-c] (:newly-excluded c)))
        (is (empty? (:newly-eligible c)))
        (is (empty? (:still-pending c)))
        (is (false? (:preferred-changed? c)))
        (is (= {:before :cand-b :after :cand-b} (:preferred c)))))
    (testing "pending to eligible: preferred changes from B to C"
      (let [c (selection/compare-selections pending eligible)]
        (is (= {:cand-c [:pending :eligible]} (:changed-status c)))
        (is (= [:cand-c] (:newly-eligible c)))
        (is (true? (:preferred-changed? c)))
        (is (= {:before :cand-b :after :cand-c} (:preferred c)))))
    (testing "unknown to conflict: still pending, nothing changed"
      (let [c (selection/compare-selections pending conflict)]
        (is (= {} (:changed-status c)))
        (is (= [:cand-c] (:still-pending c)))
        (is (empty? (:newly-excluded c)))))))

;; ---------------------------------------------------------------------------
;; Status rules and reasons

(deftest conflict-stays-pending-and-keeps-its-reason
  (let [out (select-ok (input (example-05 :conflict)))
        c (candidate-of out :cand-c)]
    (is (= :pending (:status c)))
    (is (= [{:check/id :split-resistance :reason :conflict}] (:reasons c)))
    (is (= :cand-b (:preferred out)))))

(deftest unmet-outranks-conflict-in-candidate-status
  (let [in (input [(candidate :cand-a 30 :satisfied)
                   (candidate :cand-b 25 :satisfied
                              :checks [{:check/id :split-resistance :status :conflict}
                                       {:check/id :replication :status :unmet}])])
        out (select-ok in)]
    (is (= :excluded (status-of out :cand-b)))
    (is (= :cand-a (:preferred out)))))

(deftest per-check-statuses-and-reasons-are-retained
  (let [out (select-ok (input [(candidate :cand-a 30 :satisfied
                                          :checks [{:check/id :replication :status :satisfied}
                                                   {:check/id :split-resistance :status :unknown}])]))
        a (candidate-of out :cand-a)]
    (is (= :pending (:status a)))
    (is (= [{:check/id :replication :status :satisfied}
            {:check/id :split-resistance :status :unknown}]
           (:checks a)))
    (is (= [{:check/id :split-resistance :reason :unknown}] (:reasons a)))))

(deftest eligible-candidate-has-no-reasons
  (let [out (select-ok (input (example-05 :satisfied)))]
    (is (= [] (:reasons (candidate-of out :cand-c))))))

;; ---------------------------------------------------------------------------
;; Preference and ranking

(deftest no-preference-means-no-preferred-candidate
  (let [out (select-ok (input (example-05 :satisfied) :preference nil))]
    (is (nil? (:preferred out)))
    (is (= :unavailable (:ranking out)))
    (is (= :eligible (status-of out :cand-c)))))

(deftest absent-preference-means-no-preferred-candidate
  (let [in (dissoc (input (example-05 :satisfied)) :preference)
        out (select-ok in)]
    (is (nil? (:preferred out)))
    (is (= :unavailable (:ranking out)))))

(deftest pending-candidate-is-never-preferred-even-with-best-measure
  (let [out (select-ok (input (example-05 :unknown)))]
    (is (= 20 (get-in (candidate-of out :cand-c) [:measure :value])))
    (is (not= :cand-c (:preferred out)))
    (is (= :cand-b (:preferred out)))))

(deftest excluded-candidate-is-never-preferred
  (let [out (select-ok (input (example-05 :unmet)))]
    (is (not= :cand-c (:preferred out)))))

(deftest no-eligible-candidate-gives-no-preferred
  (let [out (select-ok (input [(candidate :cand-a 30 :unknown)
                               (candidate :cand-b 25 :unmet)]))]
    (is (nil? (:preferred out)))
    (is (= :minimise-value (:ranking out)))))

(deftest ties-break-on-ascending-candidate-id
  (let [forward (select-ok (input [(candidate :cand-a 25 :satisfied)
                                   (candidate :cand-b 25 :satisfied)]))
        reversed (select-ok (input [(candidate :cand-b 25 :satisfied)
                                    (candidate :cand-a 25 :satisfied)]))]
    (is (= :cand-a (:preferred forward)))
    (is (= :cand-a (:preferred reversed)))))

(deftest maximise-prefers-the-largest-value
  (let [out (select-ok (input (example-05 :satisfied) :preference {:maximise :value}))]
    (is (= :cand-a (:preferred out)))
    (is (= :maximise-value (:ranking out)))))

(deftest unsupported-preferences-are-rejected
  (doseq [pref [{:minimise :other}
                {:maximise :cost}
                {:minimise :value :maximise :value}
                {:value :value}
                "minimise"]]
    (is (some #{:preference-unsupported :preference-malformed}
              (errors-of (input (example-05 :satisfied) :preference pref)))
        (pr-str pref))))

;; ---------------------------------------------------------------------------
;; Validation and negative controls

(deftest incompatible-unit-rejects-the-whole-comparison
  (let [in (input [(candidate :cand-a 30 :satisfied)
                   (candidate :cand-b 25 :satisfied)
                   (candidate :cand-c 20 :satisfied :unit "bp")])
        out (selection/select-candidates in)]
    (is (= {:ok? false :errors [:incompatible-measure]} out))
    (is (not (contains? out :candidates)))))

(deftest missing-value-is-rejected-and-never-zero
  (let [in (input [(candidate :cand-a 30 :satisfied)
                   {:candidate/id :cand-b :measure {:unit "%"}
                    :checks [{:check/id :split-resistance :status :satisfied}]}])]
    (is (= {:ok? false :errors [:value-not-integer]} (selection/select-candidates in)))))

(deftest non-integer-values-are-rejected
  (doseq [v [30.0 "30" 1/2 nil]]
    (is (some #{:value-not-integer}
              (errors-of (input [(assoc-in (candidate :cand-a 30 :satisfied)
                                           [:measure :value] v)])))
        (pr-str v))))

(deftest no-candidates-is-rejected
  (is (= {:ok? false :errors [:no-candidates]}
         (selection/select-candidates (input []))))
  (is (= [:no-candidates] (errors-of (dissoc (input []) :candidates)))))

(deftest duplicate-candidate-ids-are-rejected
  (is (some #{:duplicate-candidate-id}
            (errors-of (input [(candidate :cand-a 30 :satisfied)
                               (candidate :cand-a 25 :satisfied)])))))

(deftest candidate-with-no-checks-never-qualifies
  (doseq [checks [nil []]]
    (let [in (input [(candidate :cand-a 30 :satisfied)
                     (candidate :cand-b 10 nil :checks checks)])]
      (is (= {:ok? false :errors [:no-checks]} (selection/select-candidates in)))))
  (is (= [:no-checks] (errors-of (input [(candidate :cand-a 30 nil :checks [])])))))

(deftest unknown-status-keyword-is-rejected
  (is (some #{:unknown-status}
            (errors-of (input [(candidate :cand-a 30 :maybe)])))))

(deftest duplicate-check-ids-are-rejected
  (is (some #{:duplicate-check-id}
            (errors-of (input [(candidate :cand-a 30 nil
                                          :checks [{:check/id :split-resistance :status :satisfied}
                                                   {:check/id :split-resistance :status :unmet}])])))))

(deftest unsupported-schema-is-rejected
  (is (some #{:unsupported-schema}
            (errors-of (assoc (input (example-05 :satisfied))
                              :schema-version "research-candidate-selection-input.v2")))))

(deftest invalid-candidate-id-is-rejected
  (is (some #{:candidate-id-malformed}
            (errors-of (input [(assoc (candidate :cand-a 30 :satisfied)
                                      :candidate/id "cand-a")])))))

(deftest validate-and-select-never-throw
  (is (false? (:ok? (selection/validate-input nil))))
  (is (false? (:ok? (selection/validate-input "not a map"))))
  (is (= {:ok? false :errors [:input-malformed]} (selection/select-candidates nil)))
  (is (= {:ok? false :errors [:input-malformed]} (selection/select-candidates 42))))

(deftest valid-input-reports-ok
  (is (= {:ok? true :errors []} (selection/validate-input (input (example-05 :satisfied))))))

;; ---------------------------------------------------------------------------
;; Determinism and root

(deftest input-order-does-not-change-output-or-root
  (let [base (input (example-05 :unknown))
        reversed (update base :candidates reverse)
        rotated (update base :candidates #(concat (drop 1 %) (take 1 %)))
        out (select-ok base)]
    (is (= out (select-ok reversed)))
    (is (= out (select-ok rotated)))
    (is (= (:selection/root out) (:selection/root (select-ok reversed))))))

(deftest root-changes-when-a-status-changes
  (let [roots (map (comp :selection/root select-ok)
                   [(input (example-05 :unknown))
                    (input (example-05 :unmet))
                    (input (example-05 :satisfied))])]
    (is (= 3 (count (set roots))))))

(deftest root-changes-when-the-check-set-changes
  (let [base (select-ok (input (example-05 :satisfied)))
        extra (select-ok (input [(candidate :cand-a 30 :satisfied)
                                 (candidate :cand-b 25 :satisfied)
                                 (candidate :cand-c 20 :satisfied
                                            :checks [{:check/id :split-resistance :status :satisfied}
                                                     {:check/id :replication :status :satisfied}])]))]
    (is (not= (:selection/root base) (:selection/root extra)))))

(deftest output-shape-matches-the-contract
  (let [out (select-ok (input (example-05 :satisfied)))]
    (is (= "research-candidate-selection.v1" (:schema-version out)))
    (is (= :q/max-loss (:question/id out)))
    (is (= "%" (:unit out)))
    (is (= [:cand-a :cand-b :cand-c] (mapv :candidate/id (:candidates out))))
    (is (string? (:selection/root out)))))

;; ---------------------------------------------------------------------------
;; Comparison validation

(deftest compare-rejects-different-question-or-unit
  (let [a (select-ok (input (example-05 :unknown)))
        other-question (select-ok (assoc (input (example-05 :unknown)) :question/id :q/other))
        other-unit (select-ok (input (map #(assoc-in % [:measure :unit] "bp")
                                          (example-05 :unknown))
                                     :unit "bp"))]
    (is (= {:ok? false :errors [:question-mismatch]}
           (selection/compare-selections a other-question)))
    (is (= {:ok? false :errors [:unit-mismatch]}
           (selection/compare-selections a other-unit)))))

(deftest compare-rejects-different-candidate-sets-or-rankings
  (let [a (select-ok (input (example-05 :unknown)))
        fewer (select-ok (input (take 2 (example-05 :unknown))))
        unranked (select-ok (input (example-05 :unknown) :preference nil))]
    (is (= {:ok? false :errors [:candidate-set-mismatch]}
           (selection/compare-selections a fewer)))
    (is (= {:ok? false :errors [:ranking-mismatch]}
           (selection/compare-selections a unranked)))))

(deftest compare-rejects-tampered-selection
  (let [a (select-ok (input (example-05 :unknown)))
        b (select-ok (input (example-05 :satisfied)))
        tampered (assoc-in a [:candidates 2 :status] :eligible)]
    (is (= {:ok? false :errors [:root-mismatch]}
           (selection/compare-selections tampered b)))
    (is (= {:ok? false :errors [:selection-malformed]}
           (selection/compare-selections nil b)))))

;; ---------------------------------------------------------------------------
;; Rendering

(deftest render-text-is-deterministic-one-line-per-candidate-plus-preferred
  (let [out (select-ok (input (example-05 :unknown)))
        text (selection/render-text out)
        lines (str/split-lines text)]
    (is (= text (selection/render-text out)))
    (is (= 4 (count lines)))
    (is (= "preferred :cand-b ranking minimise-value" (last lines)))
    (is (re-find #"^candidate :cand-c pending measure 20 % checks split-resistance:unknown reasons split-resistance:unknown$"
                 (nth lines 2)))))
