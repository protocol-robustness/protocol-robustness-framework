(ns resolver-sim.scenario.expectations
  "Expectation evaluator for CDRS v1.1 scenarios.

   Checks execution-level pass/fail criteria: named invariants, terminal world
   state, and metric assertions. This namespace is pure — no I/O, no DB.

   Depends on resolver-sim.scenario.theory for shared value helpers and
   evaluate-metric-op. The split is intentional: theory evaluation (claim
   falsification) and expectation evaluation (execution correctness) are
   separate concerns that may have different failure semantics."
  (:require [clojure.string :as str]
            [resolver-sim.scenario.theory :as theory]))

;; ---------------------------------------------------------------------------
;; Key-relaxed world lookup
;; ---------------------------------------------------------------------------

(defn- try-parse-int [k]
  (if (string? k)
    (try (Integer/parseInt k) (catch Exception _ nil))
    k))

(defn- get-relaxed
  "Get key k from map m, tolerating integer/string key type mismatch.
   Tries: exact key → integer parse → keyword parse → string of keyword."
  [m k]
  (let [int-k (try-parse-int k)
        kw-k  (when (string? k) (keyword k))]
    (cond
      (contains? m k)                          (get m k)
      (and int-k (contains? m int-k))          (get m int-k)
      (and kw-k (contains? m kw-k))            (get m kw-k)
      (and (keyword? k) (contains? m (name k))) (get m (name k))
      :else                                    (get m k))))

(defn- get-in-relaxed [m path]
  (reduce get-relaxed m path))

(defn- try-number [v]
  (cond
    (number? v) v
    (string? v) (try (Long/parseLong v) (catch Exception _ nil))
    :else nil))

(defn- normalize-path-segment [seg]
  (cond
    (and (vector? seg) (= 2 (count seg)))
    [(if (keyword? (first seg)) (first seg) (keyword (str (first seg))))
     (try-number (second seg))]

    (and (string? seg) (.contains ^String seg "/"))
    (let [parts (str/split seg #"/")]
      (if (and (= 3 (count parts))
               (= "sew" (first parts))
               (= "escrow" (second parts))
               (re-matches #"\d+" (nth parts 2)))
        [(keyword "sew/escrow") (Long/parseLong (nth parts 2))]
        (mapv keyword parts)))

    (string? seg) (case (keyword seg)
                    :yield-positions :yield/positions
                    :yield-indices   :yield/indices
                    :yield-held      :yield/held-balances
                    (keyword seg))

    (= seg :yield-positions) :yield/positions
    (= seg :yield-indices)   :yield/indices
    (= seg :yield-held)      :yield/held-balances

    :else seg))

(defn- normalize-path [path]
  (mapv normalize-path-segment path))

(defn- metric-within-slack? [actual target slack]
  (let [a (try-number actual)
        t (try-number target)
        s (long (or slack 0))]
    (and a t (<= (Math/abs (- a t)) s))))

(defn- terminal-check-ok? [actual spec]
  (let [op (or (:op spec) :=)]
    (if (:equals spec)
      (if (= op :=)
        (= (theory/normalize-val actual) (theory/normalize-val (:equals spec)))
        (theory/evaluate-metric-op op actual (:equals spec)))
      (theory/evaluate-metric-op op actual (:value spec)))))

;; ---------------------------------------------------------------------------
;; Invariant evaluation
;; ---------------------------------------------------------------------------

(def invariant-statuses
  "Closed vocabulary of invariant-check statuses (GS-00A).

     :passed           executed and satisfied — the only status that qualifies
     :failed           executed and violated
     :not-evaluated    a required check did not run (absence is never a pass)
     :unknown          the invariant identity is not recognised
     :inconclusive     the check ran but reached no verdict
     :not-applicable   explicitly out of scope; qualifies only where the
                       requirement permits it (:permit-not-applicable? true)
     :evaluation-error the check itself raised an error"
  #{:passed :failed :not-evaluated :unknown :inconclusive
    :not-applicable :evaluation-error})

(defn invariant-status-qualifies?
  "True when `status` satisfies a required invariant. :not-applicable counts
   only when the requirement explicitly permits it."
  ([status] (invariant-status-qualifies? status false))
  ([status permit-not-applicable?]
   (or (= :passed status)
       (and (true? permit-not-applicable?) (= :not-applicable status)))))

(def ^:private verdict->status
  "Per-invariant verdicts as recorded in [:metrics :invariant-results]."
  {:pass             :passed
   :passed           :passed
   :fail             :failed
   :failed           :failed
   :not-evaluated    :not-evaluated
   :inconclusive     :inconclusive
   :not-applicable   :not-applicable
   :evaluation-error :evaluation-error})

(defn- yield-inv
  "Resolve a yield.invariants var on demand. The generic expectations kernel
   must not load the yield domain unless a yield invariant is asked for."
  [sym]
  @(requiring-resolve (symbol "resolver-sim.yield.invariants" (name sym))))

(defn- yield-invariant-registered?
  "Every yield invariant id is in the `yield` namespace; any other id is never
   the yield domain's, so the domain is not loaded to answer."
  [inv-kw]
  (and (keyword? inv-kw)
       (= "yield" (namespace inv-kw))
       (contains? (set ((yield-inv 'registered-ids))) inv-kw)))

(defn- invariant-requirement
  "Normalise a declared invariant requirement: a name (keyword/string) or a map
   {:invariant name :permit-not-applicable? bool}. :id is nil when the identity
   is not recognisable as a name."
  [req]
  (let [m? (map? req)
        raw (if m? (or (:invariant req) (:id req)) req)]
    {:raw raw
     :id (cond
           (keyword? raw) raw
           (and (some? raw) (not (str/blank? (str raw)))) (keyword (str raw))
           :else nil)
     :permit-not-applicable? (and m? (true? (:permit-not-applicable? req)))}))

(defn- invariant-evidence
  "Resolve one invariant name to [status note] from the evidence in the result.
   Absence of evidence is :not-evaluated (or :unknown when the run reported the
   set of ids the adapter checked and this name is not in it) — never a pass."
  [{:keys [inv-map last-world checked-ids declared-ids]} inv-kw]
  (let [step-status (when (contains? inv-map inv-kw)
                      (get verdict->status (get inv-map inv-kw) :evaluation-error))
        yield?      (yield-invariant-registered? inv-kw)]
    (cond
      (= :failed step-status)
      [:failed "per-invariant result: fail"]

      (and yield? last-world)
      (try
        (if ((yield-inv 'holds?) inv-kw last-world)
          [(or step-status :passed) nil]
          [:failed "final world check: fail"])
        (catch Exception e
          [:evaluation-error (str "invariant evaluation error: " (ex-message e))]))

      step-status
      [step-status (when-not (= :passed step-status)
                     (str "per-invariant result: " (name step-status)))]

      (and (not yield?) (not (contains? declared-ids inv-kw))
           (not (contains? checked-ids inv-kw))
           (or (seq checked-ids) (seq declared-ids)))
      [:unknown "unknown invariant: not declared by the adapter and not reported as checked in this run"]

      :else
      [:not-evaluated "invariant not evaluated: no per-invariant result recorded for this run"])))

(defn evaluate-invariants
  "Check named invariants from :expectations/:invariants against the replay result.

   Fail-closed: a named invariant is satisfied only on positive evidence.
   Evidence, in order:
   1. Per-step map: result[:metrics :invariant-results] {inv-kw :pass|:fail ...}.
   2. Final world: for registered yield invariants, re-run on trace end world.

   There is no aggregate fallback. A name with no evidence is :not-evaluated, a
   name outside the ids the run reported as checked
   ([:invariant-status :checked-ids]) or an unrecognisable identity is :unknown.

   Returns {:ok? bool
            :violations [{:type :invariant-failed :invariant id :status s :note str}]
            :statuses {id status}}  ; status per `invariant-statuses`"
  [result named-invariants]
  (let [ctx        {:inv-map     (get-in result [:metrics :invariant-results] {})
                    :checked-ids (set (get-in result [:invariant-status :checked-ids]))
                    :declared-ids (set (get-in result [:invariant-status :declared-ids]))
                    :last-world  (get (last (:trace result)) :world)}
        evaluated  (mapv (fn [req]
                           (let [{:keys [raw id permit-not-applicable?]} (invariant-requirement req)
                                 [status note] (if id
                                                 (invariant-evidence ctx id)
                                                 [:unknown (str "unknown invariant identity: " (pr-str raw))])]
                             {:invariant (or id raw)
                              :status    status
                              :note      note
                              :ok?       (invariant-status-qualifies? status permit-not-applicable?)}))
                         named-invariants)
        violations (into []
                         (comp (remove :ok?)
                               (map (fn [e]
                                      {:type      :invariant-failed
                                       :invariant (:invariant e)
                                       :status    (:status e)
                                       :note      (:note e)})))
                         evaluated)]
    {:ok?        (empty? violations)
     :violations violations
     :statuses   (into {} (map (juxt :invariant :status)) evaluated)}))

;; ---------------------------------------------------------------------------
;; Expectations evaluation
;; ---------------------------------------------------------------------------

(defn analyze-expected-outcomes
  "Validate per-step :expected-outcomes against the replay trace.

   Each entry: {:seq n :action \"...\" :expect \"ok\"|\"rejected\"}."
  [scenario trace]
  (let [expected (vec (or (:expected-outcomes scenario) []))
        by-seq   (into {} (map (juxt :seq identity) trace))]
    (if (empty? expected)
      {:ok? true :violations []}
      (let [violations
            (for [{:keys [seq action expect]} expected
                  :let [entry (get-relaxed by-seq seq)
                        want  (keyword (or expect "ok"))
                        got   (:result entry)]
                  :when (or (nil? entry)
                            (not= (name got) (name want)))]
              {:type     :expected-outcome-mismatch
               :seq      seq
               :action   action
               :expected want
               :actual   got
               :error    (:error entry)})]
        {:ok? (empty? violations) :violations (vec violations)}))))

(defn evaluate-expectations
  "Evaluate execution-level pass/fail criteria from an :expectations block.

   Checks in order:
     0. :invariants — named invariant checks (aggregate fallback if no per-invariant map)
     1. :terminal   — world state at end of trace (path + :equals or :op/:value)
     2. :step-terminal — world snapshot after a given :seq
     3. :metrics    — named metric assertions (op + value, optional :slack)

   Returns {:ok? bool
            :violations [v-map]
            :summary {:expectations/total n
                      :expectations/passed m
                      :expectations/failed k
                      :expectations/not-evaluated j}}

   The summary is derived from evaluated results, never from declarations or
   caller-supplied counts: every declared expectation is accounted as passed,
   failed, or not-evaluated. A declared metric whose key is absent from the
   result metrics is reported as a :metric-not-evaluated violation (fail-closed)
   rather than silently omitted, so a missing metric can never masquerade as a
   pass."
  [result expectations]
  (let [metrics    (:metrics result)
        trace      (:trace result)
        last-world (get (last trace) :world)
        summary    (atom {:expectations/total 0
                          :expectations/passed 0
                          :expectations/failed 0
                          :expectations/not-evaluated 0})
        violations (atom [])
        pass!      (fn [] (swap! summary update :expectations/passed inc))
        fail!      (fn [v]
                     (swap! summary update :expectations/failed inc)
                     (swap! violations conj v))
        note!      (fn [v]
                     (swap! summary update :expectations/not-evaluated inc)
                     (swap! violations conj v))]

    ;; 0. Named invariant checks. A declared invariant is accounted as passed,
    ;; failed (violated) or not-evaluated (no positive evidence either way).
    (let [declared    (count (:invariants expectations []))
          inv-res     (evaluate-invariants result (:invariants expectations []))
          inv-fails   (count (filter #(= :failed (:status %)) (:violations inv-res)))
          inv-unknown (- (count (:violations inv-res)) inv-fails)]
      (swap! summary update :expectations/total + declared)
      (swap! summary update :expectations/passed + (- declared inv-fails inv-unknown))
      (swap! summary update :expectations/failed + inv-fails)
      (swap! summary update :expectations/not-evaluated + inv-unknown)
      (doseq [v (:violations inv-res)]
        (swap! violations conj v)))

    ;; 1. Terminal state checks
    (doseq [t (:terminal expectations)]
      (swap! summary update :expectations/total inc)
      (let [path   (normalize-path (:path t))
            actual (get-in-relaxed last-world path)]
        (if (terminal-check-ok? actual t)
          (pass!)
          (fail! {:type     :terminal-mismatch
                  :path     path
                  :expected (or (:equals t) (:value t))
                  :op       (:op t :=)
                  :actual   actual}))))

    ;; 2. Step terminal checks
    (doseq [t (:step-terminal expectations)]
      (swap! summary update :expectations/total inc)
      (let [seq-t  (if (string? (:seq t)) (Integer/parseInt (:seq t)) (:seq t))
            entry  (first (filter #(= seq-t (:seq %)) trace))
            world  (:world entry)
            path   (normalize-path (:path t))
            actual (get-in-relaxed world path)]
        (if (terminal-check-ok? actual t)
          (pass!)
          (fail! {:type     :step-terminal-mismatch
                  :seq      (:seq t)
                  :path     path
                  :expected (or (:equals t) (:value t))
                  :op       (:op t :=)
                  :actual   actual}))))

    ;; 3. Metric expectations
    (doseq [m (let [declared (:metrics expectations)]
                (if (map? declared)
                  (map (fn [[name spec]]
                         (if (map? spec)
                           (let [[op value] (first spec)]
                             {:name name
                              :op (case op :eq ":=" :gt ":>" :gte ":>=" :lt ":<" :lte ":<=" ":=")
                              :value value})
                           {:name name :op ":=" :value spec}))
                       declared)
                  declared))]
      (swap! summary update :expectations/total inc)
      (let [actual (get metrics (theory/metric-key (:name m)))
            target (:value m)
            slack  (:slack m)
            ok?    (if slack
                     (metric-within-slack? actual target slack)
                     (theory/evaluate-metric-op (:op m) actual target))]
        (cond
          (nil? actual)
          (note! {:type :metric-not-evaluated
                  :name (:name m)
                  :op   (:op m)
                  :expected target
                  :slack slack
                  :note "declared metric absent from result metrics"})

          ok?
          (pass!)

          :else
          (fail! {:type     :metric-violation
                  :name     (:name m)
                  :op       (:op m)
                  :expected target
                  :slack    slack
                  :actual   actual}))))

    {:ok? (empty? @violations)
     :violations @violations
     :summary @summary}))
