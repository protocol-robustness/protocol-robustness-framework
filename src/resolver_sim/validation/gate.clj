(ns resolver-sim.validation.gate
  "Phase-gate model for closed-form validation.

   Provides three sequential gates: integrity, economic-model, and strategic.
   Downstream gates are blocked when upstream gates fail, preventing weak
   algebraic checks from being cited as supporting stronger claims.

   Each gate function accepts existing check results and returns a verdict
   map.  No existing checks are modified — the gating is an aggregation
   layer on top."
  (:require [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]))

;; ---------------------------------------------------------------------------
;; Status vocabulary
;; ---------------------------------------------------------------------------

(def pass-statuses
  "Status values that count toward a passing gate."
  #{:pass :not-applicable :verified})

(def block-statuses
  "Status values that block a gate from passing."
  #{:fail :failed :violated :not-exercised})

(def ^:private passing-check-statuses #{:pass :passed :verified})
(def ^:private known-check-statuses
  (into passing-check-statuses #{:fail :failed :violated :warning :inconclusive :not-applicable}))

(defn- policy-backed-na? [result]
  (let [policy (or (:not-applicable-policy result) (:policy result))]
    (and (= :not-applicable (:status result))
         (map? policy)
         (some? (:policy/id policy))
         (hash-ref/valid-sha256-ref? (:policy/root policy)))))

(defn- pinned-policy? [policy]
  (and (map? policy)
       (some? (:policy/id policy))
       (hash-ref/valid-sha256-ref? (:policy/root policy))))

(defn validation-profile-root
  "Return the canonical sha256 reference for a gate profile's declared scope.
   The root binds the exact check/property sets and any explicit policy-backed
   strategic not-applicable decision."
  [profile]
  (hash-ref/sha256-ref
   (hc/hash-with-intent
    {:hash/intent :evidence-record}
    {:profile/id (:profile/id profile)
     :integrity-check-ids (vec (sort-by str (:integrity-check-ids profile)))
     :economic-check-ids (vec (sort-by str (:economic-check-ids profile)))
     :strategic-property-ids (vec (sort-by str (:strategic-property-ids profile)))
     :required-mechanisms (vec (sort-by str (:required-mechanisms profile)))
     :strategic-not-applicable-policy (:strategic-not-applicable-policy profile)})))

(defn- check-set-errors [checks required-ids]
  (let [ids (mapv :check/id checks)
        ids-set (set ids)]
    (cond-> []
      (empty? checks) (conj :no-applicable-checks)
      (some nil? ids) (conj :missing-check-id)
      (not= (count ids) (count ids-set)) (conj :duplicate-check-id)
      (some #(not (contains? known-check-statuses (:status %))) checks)
      (conj :unknown-check-status)
      (some #(and (= :not-applicable (:status %)) (not (policy-backed-na? %))) checks)
      (conj :unauthorized-not-applicable)
      (and required-ids (not= (set required-ids) ids-set))
      (conj :required-check-set-mismatch))))

;; ---------------------------------------------------------------------------
;; Integrity Gate
;; ---------------------------------------------------------------------------

(defn- algebraic-integrity-results
  "Filter check results to only those with :validation.class/algebraic-integrity."
  [check-results]
  (filter #(= (:validation-class %) :validation.class/algebraic-integrity)
          check-results))

(defn- check-failures
  "Return checks with a failing status."
  [check-results]
  (filter #(contains? block-statuses (:status %)) check-results))

(defn- exercised-witnesses
  "Return witnesses where the mechanism branch was actually exercised."
  [witnesses]
  (filter #(true? (:exercised-fill? %)) witnesses))

(defn evaluate-integrity-gate
  "Evaluate the integrity gate.

   Accepts:
     `check-results` — a seq of {:check/id kw, :status kw, :validation-class kw, ...}
     `witnesses` — a seq of {:settlement-mode kw, :fill-mode kw, :exercised-fill? bool, ...}
     `required-mechanisms` — a set of mechanism-level keywords that must have
                             at least one exercised witness (default nil)

   Returns {:gate :integrity
            :verdict :pass | :blocked
            :checks-executed N
            :checks-passed N
            :checks-blocked [{:check/id kw, :status kw, :details map} ...]
            :witnesses-exercised N
            :witnesses-total N
            :blocked-reason nil | string}"
  [check-results & {:keys [witnesses required-mechanisms required-check-ids]
                    :or {witnesses [], required-mechanisms nil}}]
  (let [integrity-checks (algebraic-integrity-results check-results)
        failures (check-failures integrity-checks)
        check-errors (check-set-errors integrity-checks required-check-ids)
        exercised (exercised-witnesses witnesses)
        total-witnesses (count witnesses)
        exercised-count (count exercised)
        ;; Check required mechanisms have at least one exercised witness
        mechanism-coverage (when required-mechanisms
                             (reduce (fn [acc mech]
                                       (let [covered? (some #(= (:fill-mode %) mech) exercised)]
                                         (assoc acc mech covered?)))
                                     {} required-mechanisms))
        missing-mechanisms (when required-mechanisms
                             (keep (fn [[mech covered?]]
                                     (when-not covered? mech))
                                   mechanism-coverage))
        blocked? (or (seq failures) (seq check-errors)
                     (not (every? #(or (contains? passing-check-statuses (:status %))
                                       (policy-backed-na? %)) integrity-checks))
                     (empty? exercised)
                     (and required-mechanisms (seq missing-mechanisms))
                     (and required-mechanisms (empty? exercised)))
        blocked-reason (cond
                         (seq failures)
                         (str (count failures) " algebraic-integrity check(s) failed")
                         (seq check-errors)
                         (str "invalid or incomplete integrity checks: " (pr-str check-errors))
                         (seq missing-mechanisms)
                         (str "required mechanism(s) not exercised: " (vec missing-mechanisms))
                         (and required-mechanisms (empty? exercised))
                         "no exercised witnesses found for required mechanisms"
                         :else nil)]
    {:gate :integrity
     :verdict (if blocked? :blocked :pass)
     :checks-executed (count integrity-checks)
     :checks-passed (count (filter #(or (contains? passing-check-statuses (:status %))
                                        (policy-backed-na? %)) integrity-checks))
     :check-errors check-errors
     :checks-blocked (vec (take 10 (map (fn [f]
                                          {:check/id (:check/id f)
                                           :status (:status f)
                                           :details (:details f)})
                                        failures)))
     :witnesses-total total-witnesses
     :witnesses-exercised exercised-count
     :mechanism-coverage mechanism-coverage
     :blocked-reason blocked-reason}))

;; ---------------------------------------------------------------------------
;; Economic-Model Gate
;; ---------------------------------------------------------------------------

(defn evaluate-economic-model-gate
  "Evaluate the economic-model gate.

   Requires an upstream integrity verdict.  When the integrity gate is
   `:blocked`, this gate is also `:blocked`.

   Accepts:
     `integrity-verdict` — result from `evaluate-integrity-gate`
     `check-results` — a seq of check result maps
     `assumptions` — a map of economic assumptions used

   Returns {:gate :economic-model
            :verdict :pass | :blocked | :inconclusive
            :checks-executed N
            :checks-passed N
            :assumptions map
            :blocked-reason nil | string}"
  [integrity-verdict check-results & {:keys [assumptions required-check-ids]
                                      :or {assumptions {}}}]
  (if (not= :pass (:verdict integrity-verdict))
    {:gate :economic-model
     :verdict :blocked
     :blocked-reason (str "upstream integrity gate blocked: " (:blocked-reason integrity-verdict))
     :checks-executed 0
     :checks-passed 0
     :assumptions assumptions}
    (let [payoff-checks (filter #(#{:validation.class/payoff-property
                                    :validation.class/allocation-property}
                                  (:validation-class %))
                                check-results)
          failures (check-failures payoff-checks)
          inconclusive (filter #(= :inconclusive (:status %)) payoff-checks)
          check-errors (check-set-errors payoff-checks required-check-ids)
          blocked? (or (seq failures) (seq inconclusive) (seq check-errors)
                       (not (every? #(or (contains? passing-check-statuses (:status %))
                                         (policy-backed-na? %)) payoff-checks)))
          blocked-reason (cond
                           (seq failures)
                           (str (count failures) " payoff/allocation check(s) failed")
                           (seq inconclusive)
                           (str (count inconclusive) " check(s) inconclusive")
                           (seq check-errors)
                           (str "invalid or incomplete economic checks: " (pr-str check-errors))
                           :else nil)]
      {:gate :economic-model
       :verdict (if blocked? :blocked :pass)
       :checks-executed (count payoff-checks)
       :checks-passed (count (filter #(or (contains? passing-check-statuses (:status %))
                                          (policy-backed-na? %)) payoff-checks))
       :check-errors check-errors
       :checks-blocked (vec (take 10 (map (fn [f]
                                            {:check/id (:check/id f)
                                             :status (:status f)
                                             :details (:details f)})
                                          (concat failures inconclusive))))
       :assumptions assumptions
       :blocked-reason blocked-reason})))

;; ---------------------------------------------------------------------------
;; Strategic Gate
;; ---------------------------------------------------------------------------

(defn evaluate-strategic-gate
  "Evaluate the strategic gate.

   Requires an upstream economic-model verdict.  When the economic-model
   gate is `:blocked`, this gate is also `:blocked`.

   Accepts:
     `economic-verdict` — result from `evaluate-economic-model-gate`
     `deviation-results` — a seq of {:property kw, :verdict :verified | :violated, ...}
     `equilibrium-results` — a seq of {:property kw, :status kw, ...}
     `contract-id` — a single deviation contract id (legacy form)
     `contract-ids` — the resolved deviation contract ids used; when supplied,
                      `:contract-id` is derived from the first member for
                      single-contract compatibility
     `scope` — the enumeration scope

   Contract provenance fails closed: when both `contract-id` and `contract-ids`
   are supplied they must agree — `contract-id` must be the sole member of the
   deduplicated `contract-ids` vector — otherwise an exception is thrown rather
   than silently recording a misleading contract label.

   Returns {:gate :strategic
            :verdict :verified | :violated | :inconclusive | :blocked
            :properties [...]
            :contract-id kw | nil
            :contract-ids [kw ...]
            :scope map
            :blocked-reason nil | string}"
  [economic-verdict deviation-results equilibrium-results
   & {:keys [contract-id contract-ids scope required-properties not-applicable-policy]}]
  (let [ids (vec (distinct (or contract-ids
                               (when contract-id [contract-id]))))
        _ (when (and contract-id (some? contract-ids) (seq ids)
                     (not (and (= 1 (count ids))
                               (= contract-id (first ids)))))
            (throw (ex-info "contract-id disagrees with contract-ids"
                            {:contract-id contract-id
                             :contract-ids ids})))
        effective-id (or contract-id (first ids))]
    (if (not= :pass (:verdict economic-verdict))
      {:gate :strategic
       :verdict :blocked
       :blocked-reason (str "upstream economic-model gate blocked: " (:blocked-reason economic-verdict))
       :properties []
       :contract-id effective-id
       :contract-ids ids
       :scope scope}
      (let [all-results (concat deviation-results
                                (map (fn [er] {:property (:property er)
                                               :verdict (case (:status er)
                                                          (:pass :verified) :verified
                                                          (:fail :failed :violated) :violated
                                                          :inconclusive)
                                               :status (:status er)})
                                     equilibrium-results))
            violated (filter #(= :violated (:verdict %)) all-results)
            inconclusive (filter #(not (contains? #{:verified :violated} (:verdict %))) all-results)
            properties (map :property all-results)
            property-errors (cond-> []
                              (empty? all-results) (conj :no-strategic-results)
                              (not= (count all-results) (count (set properties)))
                              (conj :duplicate-strategic-property)
                              (and required-properties (not= (set required-properties) (set properties)))
                              (conj :required-property-set-mismatch))
            not-applicable? (and (empty? all-results)
                                 (seq required-properties)
                                 (pinned-policy? not-applicable-policy))]
        {:gate :strategic
         :verdict (cond
                    (seq violated) :violated
                    not-applicable? :verified
                    (or (seq inconclusive) (seq property-errors)) :inconclusive
                    :else :verified)
         :properties (if not-applicable?
                       [{:property :policy/not-applicable
                         :verdict :verified
                         :policy not-applicable-policy}]
                       (vec all-results))
         :contract-id effective-id
         :contract-ids ids
         :scope scope
         :property-errors property-errors
         :blocked-reason (cond
                           (seq violated) (str (count violated) " property/properties violated")
                           (seq inconclusive) (str (count inconclusive) " check(s) inconclusive")
                           :else nil)}))))

;; ---------------------------------------------------------------------------
;; Combined evaluation
;; ---------------------------------------------------------------------------

(defn- validation-profile-errors [profile]
  (cond-> []
    (not (map? profile)) (conj :profile-missing)
    (and (map? profile)
         (not (or (keyword? (:profile/id profile))
                  (and (string? (:profile/id profile)) (seq (:profile/id profile))))))
    (conj :profile-id-missing)
    (and (map? profile)
         (or (not (hash-ref/valid-sha256-ref? (:profile/root profile)))
             (not= (:profile/root profile) (validation-profile-root profile))))
    (conj :profile-root-invalid)
    (and (map? profile)
         (not (and (set? (:integrity-check-ids profile))
                   (seq (:integrity-check-ids profile))
                   (every? keyword? (:integrity-check-ids profile)))))
    (conj :integrity-check-set-missing)
    (and (map? profile)
         (not (and (set? (:economic-check-ids profile))
                   (seq (:economic-check-ids profile))
                   (every? keyword? (:economic-check-ids profile)))))
    (conj :economic-check-set-missing)
    (and (map? profile)
         (not (and (set? (:strategic-property-ids profile))
                   (seq (:strategic-property-ids profile))
                   (every? keyword? (:strategic-property-ids profile))))
         (not (pinned-policy? (:strategic-not-applicable-policy profile))))
    (conj :strategic-profile-scope-missing)))

(defn evaluate-gates
  "Run all three gates sequentially.

   Each downstream gate is skipped when the upstream gate is :blocked.

   Returns {:gates [{:gate kw, :verdict kw, ...} ...]
            :overall-verdict kw} where overall-verdict is the weakest
   of the three gate verdicts."
  [integrity-checks economic-checks strategic-deviation-results strategic-equilibrium-results
   & {:keys [witnesses required-mechanisms assumptions contract-id contract-ids scope profile]}]
  (let [profile-errors (validation-profile-errors profile)
        integrity (evaluate-integrity-gate integrity-checks
                                           :witnesses witnesses
                                           :required-mechanisms (or required-mechanisms (:required-mechanisms profile))
                                           :required-check-ids (:integrity-check-ids profile))
        integrity (cond-> integrity
                    (seq profile-errors)
                    (assoc :verdict :blocked
                           :blocked-reason (str "validation profile is not pinned or scoped: " (pr-str profile-errors))))
        economic (evaluate-economic-model-gate integrity economic-checks
                                               :assumptions assumptions
                                               :required-check-ids (:economic-check-ids profile))
        strategic (evaluate-strategic-gate economic
                                           strategic-deviation-results
                                           strategic-equilibrium-results
                                           :contract-id contract-id
                                           :contract-ids contract-ids
                                           :scope scope
                                           :required-properties (:strategic-property-ids profile)
                                           :not-applicable-policy (:strategic-not-applicable-policy profile))
        verdicts [(:verdict integrity) (:verdict economic) (:verdict strategic)]
        ;; Weakest verdict wins
        overall (cond
                  (some #{:blocked} verdicts) :blocked
                  (some #{:violated} verdicts) :violated
                  (some #{:inconclusive} verdicts) :inconclusive
                  (every? #{:pass :verified} verdicts) :verified
                  :else :inconclusive)]
    {:gates [integrity economic strategic]
     :profile-errors profile-errors
     :overall-verdict overall}))
