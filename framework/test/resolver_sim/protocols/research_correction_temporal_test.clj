(ns resolver-sim.protocols.research-correction-temporal-test
  "Scenario-level temporal applicability of a determination correction.

   The main EAS-08 scenario carries three synthetic determinations about
   principal/a and principal/d:
     D1 common control, effective from 100, open ended
     D2 financial interest, effective from 100 until 900 (exclusive)
     D3 correction of D1, effective from 900
   Canonical time semantics (`interactions/independence-result`): a record applies
   when valid-from <= as-of < valid-until, and a verified, applicable,
   same-type record that names another supersedes it and is itself a correction,
   not a conflict.

   The expected outcomes below are derived by `oracle` from the determination
   bodies alone, never from execution results, and then checked against the real
   scenario, independence assessment and adjudication paths. The variants are
   generated; only the evaluation point (or one determination, for a control)
   differs from the main scenario. Evidence is synthetic: this qualifies the
   simulation and its adversarial controls, not real-world independence."
  (:require [clojure.edn :as edn]
            [clojure.set :as set]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.io.resource-path :as resource-path]
            [resolver-sim.protocols.registry :as registry]
            [resolver-sim.protocols.research.extension]
            [resolver-sim.research.relationship-determination :as det]
            [resolver-sim.research.relationship-determination-fixture :as fixture]
            [resolver-sim.scenario.runner :as scenario-runner]
            [resolver-sim.scenario.suites :as suites]))

(def ^:private main-path fixture/source-scenario)

(defn- scenario [path] (edn/read-string (slurp path)))

(def ^:private strict-run
  "The registered determination-correction suite, run once under strict
   qualification (declared expectations must match exactly)."
  (delay
    (let [paths (suites/suite-paths :eas-08-determination-correction)
          entries (mapv (fn [path]
                          (let [sc (resource-path/edn-read path)]
                            {:name (:scenario-id sc) :scenario sc}))
                        paths)
          adapter (registry/get-protocol (suites/suite-protocol-id :eas-08-determination-correction))]
      (scenario-runner/run-collection
       {:entries entries
        :replay-fn #(replay/replay-events adapter % {:run-id "eas-08-correction"})}
       {:strict-qualification? true}))))

(defn- replayed
  "The replay result for a variant file, from the strict suite run."
  [path]
  (let [index (first (keep-indexed (fn [i point] (when (= path (fixture/variant-file point)) i))
                                   fixture/variant-points))]
    (:replay-result (nth (:results @strict-run) index))))

(defn- block [sc] (get-in sc [:protocol-params :relationship-determinations]))

;; ---------------------------------------------------------------------------
;; Independent oracle: expected outcome from determination contents only.

(defn- accepted-bodies
  "Determination root -> body for the determinations the replay accepts."
  [sc]
  (into {} (keep (fn [[root r]] (when (= :accepted (:status r)) [root (:body r)])))
        (det/verify-history (block sc))))

(defn- applicable? [as-of b]
  (and (<= (:determination/valid-from b) as-of)
       (or (nil? (:determination/valid-until b))
           (< as-of (:determination/valid-until b)))))

(defn- oracle
  "What the documented time semantics require for the (principal/d, principal/a)
   pair at `as-of`, from the accepted determinations and the specs that name them."
  [sc]
  (let [as-of (get-in sc [:protocol-params :independence-as-of])
        bodies (accepted-bodies sc)
        spec-roots (keep :determination-root
                         (get-in sc [:protocol-params :independence-relationship-specs]))
        incomplete? (some #(not (contains? bodies %)) spec-roots)
        in-force (into {} (filter (fn [[_ b]] (applicable? as-of b))) bodies)
        corrections (into {} (filter (fn [[_ b]]
                                       (let [target (get bodies (:determination/supersedes-root b))]
                                         (and target
                                              (= (:determination/relationship-type b)
                                                 (:determination/relationship-type target)))))
                                     in-force))
        superseded (into #{} (map (comp :determination/supersedes-root val)) corrections)
        conflicts (into #{} (comp (remove (fn [[r _]] (contains? corrections r)))
                                  (remove (fn [[r _]] (contains? superseded r)))
                                  (map key))
                        in-force)
        not-yet (into #{} (comp (remove (fn [[_ b]] (applicable? as-of b)))
                                (filter (fn [[_ b]] (< as-of (:determination/valid-from b))))
                                (map key))
                      bodies)
        lapsed (into #{} (comp (remove (fn [[_ b]] (applicable? as-of b)))
                               (filter (fn [[_ b]] (and (:determination/valid-until b)
                                                        (<= (:determination/valid-until b) as-of))))
                               (map key))
                     bodies)
        ;; Determinations in force and not superseded: the evaluation's selection.
        selected (into #{} (remove superseded) (keys in-force))
        assessment (get-in sc [:protocol-params :independence-assessment])
        context {:superseded superseded :not-yet-effective not-yet :lapsed lapsed
                 :selected selected}]
    (cond
      incomplete? (assoc context :status :independence-unresolved
                         :reason :relationship-set-incomplete
                         :conflicts #{} :selected #{} :superseded #{} :decided #{})
      (seq conflicts) (assoc context :status :not-independent :reason :verified-conflict
                             :conflicts conflicts :decided conflicts)
      (and (= :admitted (:admission-status assessment))
           (= :independent (:result assessment)))
      (assoc context :status :independent :reason :application-admitted-assessment
             :conflicts #{} :decided selected)
      :else (assoc context :status :independence-unknown :conflicts #{} :decided #{}))))

(defn- label
  "Stable name for a determination root in a scenario, from its content."
  [sc root]
  (let [b (get-in (block sc) [:subjects root :determination/body])]
    (cond (:determination/supersedes-root b) :D3
          (= :financial-interest (:determination/relationship-type b)) :D2
          :else :D1)))

(defn- labels [sc roots] (into #{} (map #(label sc %)) roots))

;; ---------------------------------------------------------------------------
;; Reading the real pipeline's output.

(defn- trace-at [result n] (nth (:trace result) n))

(defn- independence [result]
  (let [t (trace-at result 10)]
    (or (get-in t [:extra :independence])
        (get-in t [:world :research/challenge :adjudication/independence]))))

(defn- pair-evaluation [result pair]
  (first (filter #(= pair (:pair %)) (independence result))))

(defn- relationship->determination [result]
  (into {} (map (juxt :relationship/root :relationship/determination-root))
        (get-in (trace-at result 9) [:world :research/challenge :relationship-records :prior])))

(defn- observed
  "The determination labels the real adjudication decided on, from the
   independence read-out and the relationship records."
  [sc result]
  (let [evaluation (pair-evaluation result ["principal/d" "principal/a"])
        rel->det (relationship->determination result)
        decided (keep rel->det (get-in evaluation [:result :relationship-roots]))]
    {:status (get-in evaluation [:result :status])
     :reason (get-in evaluation [:result :reason])
     ;; An incomplete relationship set decides nothing: its roots are merely the
     ;; records that were considered.
     :decided (if (= :relationship-set-incomplete (get-in evaluation [:result :reason]))
                #{}
                (labels sc decided))}))

(def ^:private variants fixture/variant-points)

(defn- refused? [result] (= :rejected (:result (trace-at result 10))))

;; ---------------------------------------------------------------------------

(deftest suite-is-registered-in-order-and-strictly-qualified
  (is (= (map #(str "resource:" (fixture/variant-file %)) fixture/variant-points)
         (suites/suite-paths :eas-08-determination-correction)))
  (is (= 7 (:total @strict-run)))
  (is (:ok? @strict-run))
  (is (every? :pass? (:results @strict-run))))

(deftest oracle-is-derived-from-determination-contents
  (let [sc (scenario main-path)
        bodies (accepted-bodies sc)
        by-label (into {} (map (fn [[r b]] [(label sc r) b])) bodies)]
    (testing "the three determinations carry the intended effective intervals"
      (is (= #{:D1 :D2 :D3} (set (keys by-label))))
      (is (= [100 nil] ((juxt :determination/valid-from :determination/valid-until) (:D1 by-label))))
      (is (= [100 900] ((juxt :determination/valid-from :determination/valid-until) (:D2 by-label))))
      (is (= [900 nil] ((juxt :determination/valid-from :determination/valid-until) (:D3 by-label)))))
    (testing "hand-derived expectations at the boundary, independent of execution"
      (doseq [[as-of expected]
              {899 {:status :not-independent :conflicts #{:D1 :D2} :selected #{:D1 :D2}
                    :superseded #{} :not-yet-effective #{:D3} :lapsed #{}}
               900 {:status :independent :conflicts #{} :selected #{:D3}
                    :superseded #{:D1} :not-yet-effective #{} :lapsed #{:D2}}
               901 {:status :independent :conflicts #{} :selected #{:D3}
                    :superseded #{:D1} :not-yet-effective #{} :lapsed #{:D2}}}
              :let [o (oracle (assoc-in sc [:protocol-params :independence-as-of] as-of))]]
        (is (= (:status expected) (:status o)) (str "status at " as-of))
        (is (= (:conflicts expected) (labels sc (:conflicts o))) (str "conflicts at " as-of))
        (is (= (:selected expected) (labels sc (:selected o))) (str "selected at " as-of))
        (is (= (:superseded expected) (labels sc (:superseded o))) (str "superseded at " as-of))
        (is (= (:not-yet-effective expected) (labels sc (:not-yet-effective o)))
            (str "not yet effective at " as-of))
        (is (= (:lapsed expected) (labels sc (:lapsed o))) (str "lapsed at " as-of))))))

(deftest variants-differ-from-the-main-scenario-only-in-the-intended-inputs
  (let [main (scenario main-path)
        strip (fn [sc]
                (-> sc
                    (dissoc :scenario-id :expected-errors)
                    (update :protocol-params dissoc :independence-as-of
                            :independence-evidence-universe :relationship-determinations
                            :independence-relationship-specs :responsibility-consent)))]
    (doseq [point variants
            :let [sc (scenario (fixture/variant-file point))]]
      (testing (fixture/variant-id point)
        (is (= (strip main) (strip sc)) "events and every other input are identical")
        (is (= (:events main) (:events sc)) "no event is moved or re-timed")
        (is (= (get-in main [:protocol-params :independence-assessment])
               (get-in sc [:protocol-params :independence-assessment]))
            "independence is not injected: the admitted assessment input is unchanged")
        (is (= (:as-of point) (get-in sc [:protocol-params :independence-as-of])))
        (is (= (:as-of point)
               (get-in sc [:protocol-params :independence-evidence-universe :completeness/as-of])))
        (is (= (map #(dissoc % :determination-root) (take 3 (get-in main [:protocol-params :independence-relationship-specs])))
               (map #(dissoc % :determination-root) (take 3 (get-in sc [:protocol-params :independence-relationship-specs]))))
            "the relationship specs differ only in the determination roots they name")))
    (is (apply distinct? (map #(:scenario-id (scenario (fixture/variant-file %))) variants)))
    (is (= (sort-by :time (:events main)) (:events main)) "event times are non-decreasing")))

(deftest correction-temporal-matrix-matches-the-independent-oracle
  (doseq [point variants
          :let [path (fixture/variant-file point)
                sc (scenario path)
                result (replayed path)
                expected (oracle sc)
                got (observed sc result)]]
    (testing (fixture/variant-id point)
      (testing "prerequisites are untouched: events 0-9 are accepted in order"
        (is (every? #(= :ok (:result %)) (take 10 (:trace result))))
        (is (apply <= (map :time (:trace result)))))
      (testing "the independence evaluation matches the contents-derived oracle"
        (is (= (:status expected) (:status got)))
        (is (= (:reason expected) (:reason got)))
        (is (= (labels sc (:decided expected)) (:decided got))
            "the records the evaluation decided on are exactly those the oracle selects"))
      (testing "adjudication follows the independence outcome"
        (is (= (:refused? point) (refused? result)))
        (if (:refused? point)
          (is (false? (get-in (trace-at result 10) [:extra :adjudication-valid?])))
          (is (true? (get-in (trace-at result 10) [:world :research/challenge
                                                   :adjudication/valid?]))))
        (is (= (:refused? point)
               (= :research-challenge-adjudication-invalid (:error (trace-at result 10))))))
      (testing "the declared expectations (strict qualification) are met exactly"
        (is (= :pass (:outcome result)))
        (is (true? (get-in result [:expected-error-analysis :ok?]))))
      (testing "invariants hold in every event and none is violated"
        (is (every? :invariants-ok? (:trace result)))
        (is (zero? (get-in result [:metrics :invariant-violations])))))))

(deftest refused-adjudication-blocks-closure-settlement-and-composition
  (doseq [point (filter :refused? variants)
          :let [path (fixture/variant-file point)
                result (replayed path)
                world (:world (trace-at result 12))]]
    (testing (fixture/variant-id point)
      (is (= :rejected (:result (trace-at result 10))))
      (is (= :contested-unresolved
             (get-in (trace-at result 10) [:extra :successor-ratification :ratification/status])))
      (is (= :rejected (:result (trace-at result 11))))
      (is (= "Research challenge reference did not close"
             (get-in (trace-at result 11) [:extra :message])))
      (is (= :rejected (:result (trace-at result 12))))
      (is (= :admitted (get-in world [:research/challenge :workflow/stage]))
          "the lifecycle never advances past admission")
      (is (nil? (get-in world [:research/challenge :accounting]))
          "no settlement accounting is produced")
      (is (nil? (:research/composition world))))))

(deftest accepted-adjudication-closes-settles-and-composes
  (doseq [point (remove :refused? variants)
          :let [path (fixture/variant-file point)
                result (replayed path)
                world (:world (trace-at result 12))
                challenge (:research/challenge world)]]
    (testing (fixture/variant-id point)
      (is (every? #(= :ok (:result %)) (:trace result)))
      (is (= :settled (:workflow/stage challenge)))
      (is (= :ratified-with-dissent (get-in challenge [:successor-ratification :ratification/status])))
      (is (= {:challenger/opening 500 :challenger/after-post 400
              :challenger/closing 500 :reserve/closing 0 :bond/held 0}
             (:accounting challenge)))
      (is (every? true? (vals (:invariants challenge))))
      (is (:composition/valid? (:research/composition world))))))

(deftest each-cause-of-the-boundary-change-is-necessary
  ;; At 899 both D1 and D2 are in force. At 900 D2 lapses (valid-until exclusive)
  ;; and D3 takes effect (valid-from inclusive), superseding D1. Each control
  ;; removes one of those and must remain refused for the remaining cause only.
  (let [observe (fn [kind as-of]
                  (let [point (first (filter #(and (= kind (:kind %)) (= as-of (:as-of %))) variants))
                        path (fixture/variant-file point)]
                    (observed (scenario path) (replayed path))))]
    (testing "standard evaluation: 899 is decided by conflicts D1 and D2; at 900 the
              correction D3 is the determination in force and no conflict remains"
      (is (= #{:D1 :D2} (:decided (observe :standard 899))))
      (is (= #{:D3} (:decided (observe :standard 900))))
      (is (= :independent (:status (observe :standard 900)))))
    (testing "without the correction, D1 alone still decides at 900 (D2 has lapsed)"
      (is (= {:status :not-independent :reason :verified-conflict :decided #{:D1}}
             (observe :no-correction 900))))
    (testing "without the expiry, D2 alone still decides at 900 (D1 is corrected)"
      (is (= {:status :not-independent :reason :verified-conflict :decided #{:D2}}
             (observe :no-expiry 900))))
    (testing "a correction that is named but not accepted fails closed as an incomplete set"
      (is (= {:status :independence-unresolved :reason :relationship-set-incomplete :decided #{}}
             (observe :missing-determination 900)))
      (is (= {:status :independence-unresolved :reason :relationship-set-incomplete :decided #{}}
             (observe :premature-correction 900))))))

(deftest premature-correction-is-rejected-by-its-own-rule-and-never-helps
  (let [path (fixture/variant-file {:kind :premature-correction :as-of 900})
        sc (scenario path)
        results (det/verify-history (block sc))
        premature (first (filter #(= 800 (get-in % [:determination/body :determination/valid-from]))
                                 (vals (:subjects (block sc)))))]
    (is (some? premature))
    (is (= {:status :rejected :reason :correction-premature}
           (get results (:artifact/root premature)))
        "the replay names the rule, and the determination is not accepted")
    (is (= #{:accepted} (set (map :status (vals (dissoc results (:artifact/root premature)))))))
    (is (refused? (replayed path))
        "a correction effective before it was determined never retrospectively justifies adjudication")))
