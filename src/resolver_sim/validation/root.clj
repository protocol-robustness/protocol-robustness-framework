(ns resolver-sim.validation.root
  "Validation-root builder built on resolver-sim.validation.state.

   This is the only namespace that should integrate the semantic state API
   with the finalized validation root shape. It does NOT call
   resolver-sim.util.state-monad directly — all state operations go through
   resolver-sim.validation.state.

   ── public API ──

     empty-root           — initial validation state map
     derive-root-status   — :passed | :warning | :failed from accumulated keys
     finalize-root        — add :status and :validation/root-version
     build-root           — run a state computation, finalize, return root
     merge-suite-result   — absorb a suite result map into current state

   ── finalized root shape ──

     {:validation/root-version \"validation-root.v1\"
      :status               :passed | :warning | :failed
      :status-keys          #{...}
      :error-keys           #{...}
      :warning-keys         #{...}
      :checks               [...]
      :errors               [...]
      :warnings             [...]
      :evidence             [...]
      :metrics              {:checks N :passed N :failed N :warnings N}
      :extra                {:run-id ...}
      :suite/id             keyword|nil
      :suite/type           keyword|nil}"

  (:require [resolver-sim.validation.state :as vs]))

(def status-precedence
  "Ordered vector of status keywords from most severe to least.
   Status derivation follows this order — the first matching condition wins.

     [:failed :warning :passed]"
  [:failed :warning :passed])

(def empty-root
  "Initial validation state before any checks are executed."
  {:status       :unknown
   :status-keys  #{}
   :error-keys   #{}
   :warning-keys #{}
   :checks       []
   :errors       []
   :warnings     []
   :evidence     []
   :metrics      {:checks 0 :passed 0 :failed 0 :warnings 0}
   :extra        {}
   :suite/id     nil
   :suite/type   nil})

(def empty-validation-root
  "Alias for empty-root. Retained for backward compatibility."
  empty-root)

(defn derive-root-status
  "Derive final root status from accumulated state.
   Precedence order (defined in status-precedence):
     :failed  — any :error-keys present
     :warning — any :warning-keys present, no errors
     :passed  — no error or warning keys

   See also status-precedence for the ordered priority ladder."
  [root]
  (cond
    (seq (:error-keys root))   :failed
    (seq (:warning-keys root)) :warning
    :else                      :passed))

(defn finalize-root
  "Finalize a validation state map by deriving :status and adding
   :validation/root-version. Returns the completed root map."
  [state]
  (-> state
      (assoc :status (derive-root-status state))
      (assoc :validation/root-version "validation-root.v1")))

(def ^:private qualified-statuses
  #{:pass :passed :verified :fail :failed :violated :warning :inconclusive})

(defn qualify-validation-root
  "Strictly qualify a finalized validation root for consumption.

   The historical builder remains an accumulator and may legitimately produce
   an empty `validation-root.v1`. Consumers that need a verdict call this
   function with a nonempty pinned `:required-check-ids` set and source/run
   bindings. Returns `{:qualified? bool :status ... :errors [...]}`; it never
   mutates the input root."
  [root {:keys [required-check-ids expected-run-id expected-source-id]}]
  (let [checks (when (map? root) (:checks root))
        ids (mapv :check/id checks)
        statuses (mapv :status checks)
        required (set required-check-ids)
        metrics (:metrics root)
        metric-values (when (map? metrics) (mapv metrics [:checks :passed :failed :warnings]))
        metrics-valid? (and (= 4 (count metric-values))
                            (every? #(and (integer? %) (not (neg? %))) metric-values))
        metrics (if metrics-valid? metrics {:checks 0 :passed 0 :failed 0 :warnings 0})
        error-keys (:error-keys root)
        warning-keys (:warning-keys root)
        errors-list (:errors root)
        warnings-list (:warnings root)
        counts (frequencies statuses)
        run-id (or (get-in root [:extra :run-id]) (:run/id root))
        source-id (or (get-in root [:extra :source-id]) (:source/id root))
        errors (cond-> []
                 (not= "validation-root.v1" (:validation/root-version root))
                 (conj :invalid-root-version)
                 (empty? required) (conj :empty-required-check-set)
                 (not (and (string? expected-run-id) (seq expected-run-id)))
                 (conj :expected-run-binding-missing)
                 (not (and (string? expected-source-id) (seq expected-source-id)))
                 (conj :expected-source-binding-missing)
                 (not metrics-valid?) (conj :invalid-metrics)
                 (not (vector? checks)) (conj :checks-not-vector)
                 (empty? checks) (conj :no-checks-executed)
                 (some nil? ids) (conj :check-id-missing)
                 (not= (count ids) (count (set ids))) (conj :duplicate-check-id)
                 (not= required (set ids)) (conj :required-check-set-mismatch)
                 (some #(not (contains? qualified-statuses %)) statuses)
                 (conj :unknown-check-status)
                 (not= (count checks) (:checks metrics)) (conj :check-count-mismatch)
                 (not= (+ (get counts :pass 0) (get counts :passed 0)
                          (get counts :verified 0)) (:passed metrics))
                 (conj :passed-count-mismatch)
                 (not= (+ (get counts :fail 0) (get counts :failed 0)
                          (get counts :violated 0)) (:failed metrics))
                 (conj :failed-count-mismatch)
                 (not= (get counts :warning 0) (:warnings metrics))
                 (conj :warning-count-mismatch)
                 (not (and (set? error-keys) (vector? errors-list)
                           (= error-keys (set (map #(or (:key %) :unclassified-error) errors-list)))))
                 (conj :error-keys-inconsistent)
                 (not (and (set? warning-keys) (vector? warnings-list)
                           (= warning-keys (set (map #(or (:key %) :unclassified-warning) warnings-list)))))
                 (conj :warning-keys-inconsistent)
                 (not= (+ (:passed metrics 0) (:failed metrics 0) (:warnings metrics 0))
                       (:checks metrics))
                 (conj :aggregate-count-mismatch)
                 (and (pos? (:failed metrics 0)) (empty? error-keys))
                 (conj :failed-checks-without-error-keys)
                 (and (zero? (:failed metrics 0)) (seq error-keys))
                 (conj :error-keys-without-failed-checks)
                 (and (pos? (:warnings metrics 0)) (empty? warning-keys))
                 (conj :warning-checks-without-warning-keys)
                 (and (zero? (:warnings metrics 0)) (seq warning-keys))
                 (conj :warning-keys-without-warning-checks)
                 (not (contains? #{:passed :warning :failed} (:status root)))
                 (conj :unknown-root-status)
                 (and expected-run-id (not= expected-run-id run-id))
                 (conj :run-id-mismatch)
                 (and expected-source-id (not= expected-source-id source-id))
                 (conj :source-id-mismatch)
                 (and (zero? (:failed metrics 0)) (pos? (:warnings metrics 0))
                      (not= :warning (:status root))) (conj :root-status-mismatch)
                 (and (pos? (:failed metrics 0)) (not= :failed (:status root)))
                 (conj :root-status-mismatch)
                 (and (zero? (:failed metrics 0)) (zero? (:warnings metrics 0))
                      (not= :passed (:status root))) (conj :root-status-mismatch))]
    {:qualified? (empty? errors)
     :status (when (empty? errors) (:status root))
     :errors errors
     :check-count (count checks)
     :run-id run-id
     :source-id source-id}))

(defn build-root
  "Run a state computation (built from resolver-sim.validation.state
   semantic operations) against empty-root and finalize the result.

   Example:
     (build-root
       (vs/bind (vs/record-pass)
         (fn [_]
           (vs/record-evidence {:check/id :yield/solvency
                                :status :passed}))))"
  [computation]
  (-> (vs/exec-state computation empty-root)
      finalize-root))

(defn merge-suite-result
  "Return a state computation that absorbs a suite-result map into the
   current validation state. The suite-result should have:
     :status-keys, :error-keys, :warning-keys,
     :errors, :warnings, :evidence, :checks, :metrics,
     :suite/id, :suite/type (all optional, anything present is merged)"
  [suite-result]
  (fn [state]
    (let [state' (-> state
                     (update :status-keys  into (:status-keys  suite-result #{}))
                     (update :error-keys   into (:error-keys   suite-result #{}))
                     (update :warning-keys into (:warning-keys suite-result #{}))
                     (update :errors       into (:errors       suite-result []))
                     (update :warnings     into (:warnings     suite-result []))
                     (update :evidence     into (:evidence     suite-result []))
                     (update :checks       into (:checks       suite-result []))
                     (update :metrics (fn [m]
                                        (merge-with + m (:metrics suite-result))))
                     (cond-> (:suite/id suite-result)
                       (assoc :suite/id (:suite/id suite-result)))
                     (cond-> (:suite/type suite-result)
                       (assoc :suite/type (:suite/type suite-result))))]
      [nil state'])))
