(ns resolver-sim.research.operator-accountability
  "Minimal, deterministic operator accountability and disposition (EAS-08).

   Four dimensions are evaluated independently and never derived from one
   another: withdrawal completion, operator availability, operator
   accountability, and economic disposition. A successful owner self-service
   fallback demonstrates withdrawal liveness; it is not an input here, so it
   neither establishes operator performance nor excuses operator failure.

   Inputs: the declared policy (operator, obligation, deadline, breach rule,
   recognised exception kinds, disposition mapping), the observed service
   history, and admitted exception claims. Outputs are canonical artifacts:

     observation   one service observation for the operator
     exception     one admitted exception claim
     determination outcome, reason, bound to operator, policy and evidence
     disposition   :none, :record-only or :pending for that determination

   Outcomes: :fulfilled, :breach-established, :excused, :undetermined.
   Dispositions carry no economic effect: no slashing, compensation, staking or
   bond settlement. A determination is evidence of a simulated evaluation. It
   asserts no independent adjudication and no production authority.

   Pure: no I/O, no clock, no randomness. Replay is deterministic."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]))

(def outcomes #{:fulfilled :breach-established :excused :undetermined})
(def dispositions #{:none :record-only :pending})
(def breach-rules #{:missed-deadline})

(def determination-schema "operator-accountability-determination.v1")
(def disposition-schema "operator-disposition.v1")

(defn- artifact-root [tag body]
  (ref/sha256-ref (canonical/domain-hash tag body)))

(def ^:private policy-tag "RESEARCH_OPERATOR_ACCOUNTABILITY_POLICY_V1")
(def ^:private observation-tag "RESEARCH_OPERATOR_SERVICE_OBSERVATION_V1")
(def ^:private exception-tag "RESEARCH_OPERATOR_EXCEPTION_CLAIM_V1")
(def ^:private determination-tag "RESEARCH_OPERATOR_DETERMINATION_V1")
(def ^:private disposition-tag "RESEARCH_OPERATOR_DISPOSITION_V1")

;; ---------------------------------------------------------------------------
;; Policy
;; ---------------------------------------------------------------------------

(defn policy-issues
  "Why `policy` cannot be used to evaluate accountability, or [] when it can.
   Every key is required: an absent rule is never defaulted into a verdict."
  [policy]
  (if-not (map? policy)
    [:policy-missing]
    (let [{:keys [operator obligation deadline breach-rule recognised-exceptions
                  disposition-by-outcome]} policy]
      (cond-> []
        (not (and (string? operator) (seq operator))) (conj :operator-missing)
        (not (keyword? obligation)) (conj :obligation-missing)
        (not (integer? deadline)) (conj :deadline-missing)
        (not (contains? breach-rules breach-rule)) (conj :breach-rule-missing-or-unsupported)
        (not (and (sequential? recognised-exceptions)
                  (every? keyword? recognised-exceptions)))
        (conj :recognised-exceptions-missing)
        (not (and (map? disposition-by-outcome)
                  (every? #(contains? dispositions (get disposition-by-outcome %)) outcomes)))
        (conj :disposition-mapping-incomplete)))))

(defn- normalize-policy [policy]
  (-> (select-keys policy [:operator :obligation :deadline :breach-rule
                           :recognised-exceptions :disposition-by-outcome])
      (update :recognised-exceptions #(vec (sort (distinct %))))))

(defn policy-root [policy]
  (artifact-root policy-tag (normalize-policy policy)))

;; ---------------------------------------------------------------------------
;; Evidence records
;; ---------------------------------------------------------------------------

(defn observation
  "A service observation for `operator`. `status` is :served or :unavailable;
   `source` names where it was observed."
  [{:keys [operator status at source]}]
  (let [body {:observation/operator operator :observation/status status
              :observation/at at :observation/source source}]
    (assoc body :observation/root (artifact-root observation-tag body))))

(defn exception-claim
  "An exception claim for `operator`: a kind, the window it covers, and the
   root of the evidence offered for it (nil when none was offered)."
  [{:keys [operator kind window evidence-root]}]
  (let [body {:exception/operator operator :exception/kind kind
              :exception/window window :exception/evidence-root evidence-root}]
    (assoc body :exception/root (artifact-root exception-tag body))))

(defn- record-root-valid? [record root-key tag]
  (= (get record root-key) (artifact-root tag (dissoc record root-key))))

(defn- exception-status
  "Whether `claim` applies to the declared deadline under `policy`:
   :applicable, :insufficient-evidence (recognised and covering the deadline,
   but its evidence is absent or unreadable), or :not-applicable."
  [policy claim]
  (let [{:keys [deadline recognised-exceptions operator]} policy
        [from to] (:exception/window claim)]
    (cond
      (not= operator (:exception/operator claim)) :not-applicable
      (not (some #{(:exception/kind claim)} recognised-exceptions)) :not-applicable
      (not (and (integer? from) (integer? to) (<= from deadline to))) :not-applicable
      (not (ref/valid-sha256-ref? (:exception/evidence-root claim))) :insufficient-evidence
      :else :applicable)))

;; ---------------------------------------------------------------------------
;; Evaluation
;; ---------------------------------------------------------------------------

(defn evaluate
  "Decide the accountability outcome. First match wins:

     served at or before the deadline            :fulfilled
     no observed miss of the deadline            :undetermined (no evidence)
     an applicable recognised exception          :excused
     a recognised exception lacking evidence     :undetermined
     otherwise                                   :breach-established

   A miss is an :unavailable observation at or after the deadline, or a
   :served observation after it. Withdrawal completion is not an input."
  [policy observations claims]
  (let [deadline (:deadline policy)
        served (filter #(= :served (:observation/status %)) observations)
        unavailable (filter #(= :unavailable (:observation/status %)) observations)
        in-time? (some #(<= (:observation/at %) deadline) served)
        missed? (or (some #(>= (:observation/at %) deadline) unavailable)
                    (some #(> (:observation/at %) deadline) served))
        statuses (set (map #(exception-status policy %) claims))]
    (cond
      in-time? {:outcome :fulfilled :reason :served-within-deadline}
      (not missed?) {:outcome :undetermined :reason :no-service-evidence}
      (contains? statuses :applicable)
      {:outcome :excused :reason :recognised-exception-applies}
      (contains? statuses :insufficient-evidence)
      {:outcome :undetermined :reason :exception-evidence-insufficient}
      :else {:outcome :breach-established :reason :deadline-missed-without-exception})))

(defn determination
  "Evaluate and bind the result to the operator, the policy root and the roots
   of every observation and exception claim used. `as-of` is the evaluation
   time. Throws when the policy is unusable."
  [policy observations claims as-of]
  (let [issues (policy-issues policy)
        _ (when (seq issues)
            (throw (ex-info "Operator accountability policy is unusable"
                            {:error :operator-policy-invalid :issues issues})))
        {:keys [outcome reason]} (evaluate policy observations claims)
        body {:determination/schema determination-schema
              :determination/operator (:operator policy)
              :determination/obligation (:obligation policy)
              :determination/deadline (:deadline policy)
              :determination/policy-root (policy-root policy)
              :determination/outcome outcome
              :determination/reason reason
              :determination/observation-roots (vec (sort (map :observation/root observations)))
              :determination/exception-roots (vec (sort (map :exception/root claims)))
              :determination/as-of as-of
              :determination/basis :simulated-evaluation
              :determination/independent-adjudication? false
              :determination/production-authority? false}]
    (assoc body :determination/root (artifact-root determination-tag body))))

(defn disposition
  "The disposition the policy assigns to the determination's outcome. It is a
   record only: `:disposition/economic-effect?` is always false."
  [policy determination]
  (let [body {:disposition/schema disposition-schema
              :disposition/determination-root (:determination/root determination)
              :disposition/operator (:determination/operator determination)
              :disposition/policy-root (policy-root policy)
              :disposition/status (get-in policy [:disposition-by-outcome
                                                  (:determination/outcome determination)])
              :disposition/economic-effect? false}]
    (assoc body :disposition/root (artifact-root disposition-tag body))))

;; ---------------------------------------------------------------------------
;; Verification
;; ---------------------------------------------------------------------------

(defn verify
  "Re-derive the determination and disposition from the stored policy and
   evidence and compare them with what was stored. Any altered policy,
   observation, exception claim, root or outcome fails verification.

   Returns {:determination {:valid? :issues} :disposition {:valid? :issues}}.
   A section with nothing stored is not valid: absence is not a pass."
  [policy observations claims stored-determination stored-disposition]
  (let [policy-problems (policy-issues policy)
        determination-issues
        (cond-> []
          (seq policy-problems) (conj :policy-unusable)
          (nil? stored-determination) (conj :determination-missing)
          (not (every? #(record-root-valid? % :observation/root observation-tag) observations))
          (conj :observation-root-mismatch)
          (not (every? #(record-root-valid? % :exception/root exception-tag) claims))
          (conj :exception-root-mismatch)
          (and stored-determination
               (not (record-root-valid? stored-determination :determination/root
                                        determination-tag)))
          (conj :determination-root-mismatch))
        determination-issues
        (if (and (empty? policy-problems) stored-determination
                 (not (some #{:observation-root-mismatch :exception-root-mismatch}
                            determination-issues)))
          (cond-> determination-issues
            (not= stored-determination
                  (determination policy observations claims
                                 (:determination/as-of stored-determination)))
            (conj :determination-binding-mismatch))
          determination-issues)
        disposition-issues
        (cond-> []
          (nil? stored-disposition) (conj :disposition-missing)
          (and stored-disposition (seq determination-issues))
          (conj :determination-invalid)
          (and stored-disposition stored-determination (empty? policy-problems)
               (not= stored-disposition (disposition policy stored-determination)))
          (conj :disposition-binding-mismatch)
          (and stored-disposition (not (false? (:disposition/economic-effect? stored-disposition))))
          (conj :disposition-has-economic-effect))]
    {:determination {:valid? (empty? determination-issues) :issues determination-issues}
     :disposition {:valid? (empty? disposition-issues) :issues disposition-issues}}))
