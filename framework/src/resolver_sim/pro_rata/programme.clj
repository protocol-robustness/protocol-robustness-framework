(ns resolver-sim.pro-rata.programme
  "SP-C: exact allocation programme — plan, identity, reconciliation, receipt.

   PROGRAMME SCOPE: pro-rata-programme.v1 runs ONE canonical allocation per
   programme (single-allocation vertical slice). The multi-allocation batch
   programme is open; when it lands, reconciliation MUST generalize from
   per-stage id equality (v1) to planned/executed/receipt request-root SET
   equality, so a different request cannot satisfy reconciliation under the
   same semantic id.

   ORDER OF DEPENDENCY (built 'claim first'):
     plan (SP-C.1) -> stage algebra / exact-set reconciliation (SP-C.2)
     -> receipt verifier (SP-C.3) -> runner producing verifiable receipts (SP-C.4)
     -> realized-statement binding (narrow V1 bridge)
     -> proof import / verifier receipt / cryptographic-computation admission.

   AGGREGATE VERDICT: receipt semantic fields (:semantic/status,
   :programme/status, :summary, :stages, :exact-set-complete,
   :validation/status) are DERIVED by derive-programme-verdict from artifacts,
   never trusted from a stored claim. An exact-verifier :unsupported verdict
   propagates as :unsupported into the aggregate (never :failed nor :pass).

   Programme identity is established BEFORE the runner exists, so every later
   programme operation has a stable thing to refer to.

   FROZEN into programme identity (SP-C.1): programme/id, exact allocation
   request root (:allocation-request-root), semantic allocation set/order
   (:semantic-ids), requested stages (:stages), validation profile/root, and
   (when requested) statement profile/root, proof profile identity, admission
   profile identity.

   EXPLICITLY EXCLUDED from identity (operational, never hashed): parallelism,
   progress callbacks, worker pools, host, timestamps, paths, cancel atom.

   INVARIANT (SP-A + SP-B tie-in): the programme validation result equals the
   exact verifier result for the exact request/result pair, and execution
   settings (serial/parallel, progress atom, callback, worker budget) cannot
   change request-root, result-root, validation status/details, evidence-root,
   or receipt semantic fields."
  (:require [clojure.data.json :as json]
            [resolver-sim.allocation.persisted-statement-admission :as persisted-statement]
            [resolver-sim.allocation.proof-admission :as proof-admission]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.pro-rata.evaluation :as pro-rata-evaluation]
            [resolver-sim.pro-rata.exact-verifier :as exact-verifier]
            [resolver-sim.pro-rata.progress :as progress]
            [resolver-sim.execution.budget :as budget]))

;; ---------------------------------------------------------------------------
;; SP-C.2 — stage vocabulary (the valid stage alphabet)
;; ---------------------------------------------------------------------------

(def programme-stage-keys
  "Ordered semantic stage vocabulary of a programme."
  [:allocation :validation :evidence :statement :proof :verification :admission])

(def required-stage-keys
  "Stages every programme must execute."
  [:allocation :validation :evidence])

(def optional-stage-keys
  "Stages that may be :requested or :not-requested."
  [:statement :proof :verification :admission])

(def stage-allowed-statuses
  "Statuses valid for each stage. Not every status is valid for every stage;
   this is what disambiguates receipt verification."
  {:allocation #{:completed :failed :cancelled :error}
   :validation #{:passed :failed :unsupported :error}
   :evidence #{:completed :failed :cancelled :error}
   :statement #{:completed :not-requested :failed :cancelled :error}
   :proof #{:completed :not-requested :failed :cancelled :error}
   :verification #{:passed :not-requested :failed :unsupported :error}
   :admission #{:completed :not-requested :failed :cancelled :error}})

(defn valid-stage-status?
  "True when `status` is a legal state for `stage`."
  [stage status]
  (contains? (get stage-allowed-statuses stage #{}) status))

(defn- normalize-stages
  "Normalize a plan's `:stages` map. Required stages default to :requested;
   optional stages default to :not-requested. Rejects unknown stages and
   non-request flags."
  [stages]
  (let [stages (or stages {})
        unknown (vec (remove (set programme-stage-keys) (keys stages)))]
    (when (seq unknown)
      (throw (ex-info "Unknown programme stage" {:unknown unknown
                                                 :known programme-stage-keys})))
    (reduce (fn [acc k]
              (let [v (get stages k (if (contains? (set required-stage-keys) k)
                                      :requested
                                      :not-requested))]
                (when-not (#{:requested :not-requested} v)
                  (throw (ex-info "Stage flag must be :requested or :not-requested"
                                  {:stage k :value v})))
                (when (and (contains? (set required-stage-keys) k)
                           (= :not-requested v))
                  (throw (ex-info "Required programme stage cannot be :not-requested"
                                  {:stage k :value v})))
                (assoc acc k v)))
            {}
            programme-stage-keys)))

(defn- validate-stage-dependencies!
  "Reject requested optional stages whose prerequisite stage is omitted.
   Apply this to the normalized stage map so raw and identity-mode plans share
   the same dependency rules."
  [stages]
  (doseq [[stage prerequisite] [[:proof :statement]
                                [:verification :proof]
                                [:admission :verification]]]
    (when (and (= :requested (get stages stage))
               (not= :requested (get stages prerequisite)))
      (throw (ex-info "Programme stage requires its prerequisite stage"
                      {:reason :stage-dependency-required
                       :stage stage
                       :required-stage prerequisite}))))
  stages)

;; ---------------------------------------------------------------------------
;; SP-C.1 — canonical programme plan and identity
;; ---------------------------------------------------------------------------

(def ^:const plan-schema-version "programme-plan.v1")

(defn- valid-root? [value]
  (and (string? value) (boolean (re-matches #"[0-9a-f]{64}" value))))

(defn- canonical-scalar? [value]
  (or (keyword? value) (string? value) (symbol? value) (integer? value)))

(defn- validate-identity-plan-fields!
  "Fail closed on malformed identity-mode plans before idempotence checks.
   Re-normalizing arbitrary values must not turn them into accepted identity."
  [plan]
  (let [expected-keys #{:schema-version :programme/id :allocation-request-root
                        :semantic-ids :stages :validation-profile-root
                        :statement-profile-root :proof-profile-id
                        :admission-profile-id}]
    (when-not (= expected-keys (set (keys plan)))
      (throw (ex-info "Canonical programme plan has an invalid field set"
                      {:expected expected-keys :actual (set (keys plan))}))))
  (when-not (= plan-schema-version (:schema-version plan))
    (throw (ex-info "Unsupported programme plan schema version"
                    {:schema-version (:schema-version plan)
                     :expected plan-schema-version})))
  (when-not (valid-root? (:allocation-request-root plan))
    (throw (ex-info "Canonical programme plan requires a valid allocation request root"
                    {:allocation-request-root (:allocation-request-root plan)})))
  (when-not (and (vector? (:semantic-ids plan))
                 (every? canonical-scalar? (:semantic-ids plan)))
    (throw (ex-info "Canonical programme plan requires semantic IDs as a vector of canonical scalars"
                    {:semantic-ids (:semantic-ids plan)})))
  (when-not (and (map? (:stages plan))
                 (= (set programme-stage-keys) (set (keys (:stages plan)))))
    (throw (ex-info "Canonical programme plan requires the complete stage map"
                    {:stages (:stages plan)})))
  (doseq [key [:validation-profile-root :statement-profile-root]]
    (when-not (or (nil? (get plan key)) (valid-root? (get plan key)))
      (throw (ex-info "Canonical programme profile root must be nil or a valid root"
                      {:field key :value (get plan key)}))))
  (doseq [key [:proof-profile-id :admission-profile-id]]
    (when-not (or (nil? (get plan key)) (canonical-scalar? (get plan key)))
      (throw (ex-info "Canonical programme profile ID must be nil or a canonical scalar"
                      {:field key :value (get plan key)}))))
  (when (some? (:validation-profile-root plan))
    (throw (ex-info "Validation profiles are not supported until profile selection is implemented"
                    {:validation-profile-root (:validation-profile-root plan)})))
  plan)

(defn allocation-request-root
  "Root identity of the exact allocation request. Frozen and independent of any
   execution state (no parallelism/progress/budget/timestamps)."
  [{:keys [schema-version allocation/id amount participants policy use-case unit source metadata]}]
  (hc/domain-hash :programme-allocation-request-v1
                  {:schema-version (or schema-version 1)
                   :allocation/id id
                   :amount amount
                   :participants (mapv #(select-keys % [:id :weight :cap]) participants)
                   :policy (or policy {})
                   :use-case use-case
                   :unit unit
                   :source (or source {})
                   :metadata (or metadata {})}))

(defn semantic-allocation-ids
  "The semantic allocation set/order: participant IDs in request order."
  [request]
  (mapv :id (:participants request)))

(defn- profile-root
  "Root identity of an optional profile when its stage is :requested and the
   profile/identity is present, else nil."
  [plan profile-key stage-key tag]
  (when (and (= :requested (get-in plan [:stages stage-key]))
             (some? (get plan profile-key)))
    (hc/domain-hash tag (get plan profile-key))))

(declare realized-statement-input proof-source)

(defn canonical-programme-plan
  "Normalize a programme plan into its frozen, identity-bearing form.

   Two modes:
     * raw input (plan has :request)   — request-root / semantic-ids are derived.
     * identity mode (no :request)     — an already-canonical plan is revalidated
       against its own frozen fields, so canonicalization is idempotent.

   Only the frozen field set survives; operational keys (parallelism, progress,
   worker pools, host, timestamps, paths, cancel atom) are deliberately dropped."
  [plan]
  (let [has-request (some? (:request plan))
        stages (normalize-stages (:stages plan))
        _stage-dependency-check (validate-stage-dependencies! stages)
        statement-input (when has-request
                          (realized-statement-input (:request plan)))
        _profile-check (when (and has-request (some? (:validation-profile plan)))
                         (throw (ex-info "Validation profiles are not supported until profile selection is implemented"
                                         {:validation-profile (:validation-profile plan)})))
        _statement-profile-check
        (when (and has-request (= :requested (:statement stages)))
          (let [profile (:statement-profile plan)]
            (when-not (and (map? profile)
                           (= #{:schema-version :profile/id} (set (keys profile)))
                           (= "realized-allocation-statement.v1" (:schema-version profile))
                           (= proof-admission/proof-profile (:profile/id profile)))
              (throw (ex-info "Requested statement stage requires the existing realized-allocation-statement.v1 profile"
                              {:statement-profile profile})))
            (when-not (or (map? statement-input) (string? statement-input))
              (throw (ex-info "Requested statement stage requires source-bound realized-statement input"
                              {:reason :missing-realized-statement-input})))))
        _proof-stage-check
        (when (and has-request
                   (some #(= :requested (get stages %))
                         [:proof :verification :admission]))
          (let [source (proof-source (:request plan))
                proof-profile (get-in plan [:proof-profile :id])]
            (when-not (= proof-admission/proof-profile proof-profile)
              (throw (ex-info "Proof stages require the configured realized-allocation proof profile"
                              {:proof-profile proof-profile})))
            (when-not (and (map? source)
                           (string? (:artifact-json source))
                           (string? (:verifier-receipt-json source))
                           (string? statement-input))
              (throw (ex-info "Proof stages require source-bound raw statement JSON, artifact JSON, and verifier receipt JSON"
                              {:reason :incomplete-proof-input
                               :realized-statement-input-must-be-raw-json true})))
            (when (and (= :requested (:admission stages))
                       (not= :assurance/cryptographic-computation
                             (get-in plan [:admission-profile :id])))
              (throw (ex-info "Admission stage requires an explicit admission profile id"
                              {:reason :admission-profile-required})))))
        _identity-check (when-not has-request (validate-identity-plan-fields! plan))
        cid (or (:programme/id plan) (get-in plan [:request :programme/id]))
        normalized-plan (assoc plan :stages stages)]
    (when (nil? cid)
      (throw (ex-info "Programme requires :programme/id" {})))
    (when-not (or (keyword? cid) (string? cid) (symbol? cid) (integer? cid))
      (throw (ex-info "Programme id must be a canonical scalar" {:programme/id cid})))
    (when-not (or has-request (:allocation-request-root plan))
      (throw (ex-info "Programme requires an exact allocation :request (or a canonical plan)"
                      {})))
    {:schema-version plan-schema-version
     :programme/id cid
     :allocation-request-root (if has-request
                                (allocation-request-root (:request plan))
                                (:allocation-request-root plan))
     :semantic-ids (if has-request
                     (semantic-allocation-ids (:request plan))
                     (:semantic-ids plan))
     :stages stages
     :validation-profile-root (if has-request
                                (profile-root normalized-plan :validation-profile :validation
                                              "PROGRAMME_VALIDATION_PROFILE_V1")
                                (:validation-profile-root plan))
     :statement-profile-root (if has-request
                               (profile-root normalized-plan :statement-profile :statement
                                             "PROGRAMME_STATEMENT_PROFILE_V1")
                               (:statement-profile-root plan))
     :proof-profile-id (if has-request
                         (get-in plan [:proof-profile :id])
                         (:proof-profile-id plan))
     :admission-profile-id (if has-request
                             (get-in plan [:admission-profile :id])
                             (:admission-profile-id plan))}))

(defn programme-plan-root
  "Root identity of the canonical programme plan (the stable thing later stages
   refer to). Pure function of the frozen plan fields."
  [canonical-plan]
  (hc/domain-hash :programme-plan-v1 canonical-plan))

(defn verify-programme-plan
  "Verify a programme plan is canonical and canonicalization is idempotent.
   Returns {:status :passed|:invalid :programme-plan-root ...}. Never throws."
  [plan]
  (try
    (let [canonical (canonical-programme-plan plan)
          re-derived (canonical-programme-plan canonical)]
      (if (= canonical re-derived)
        {:status :passed
         :programme-plan-root (programme-plan-root canonical)
         :plan canonical}
        {:status :invalid
         :details {:reason :not-canonical :canonical canonical :re-derived re-derived}}))
    (catch Exception e
      {:status :invalid
       :details {:reason :invalid-plan :error (.getMessage e)}})))

;; ---------------------------------------------------------------------------
;; SP-C.2 — exact-set reconciliation (planned = executed = recorded)
;; ---------------------------------------------------------------------------

(defn- dupes
  [coll]
  (->> coll frequencies (keep (fn [[k n]] (when (> n 1) k))) vec))

(defn reconcile-programme-stages
  "Reconcile the sets of stage keys that were planned, executed, and recorded.
   Pass {:planned [...] :executed [...] :recorded [...]} (order-independent).
   Returns a passed/failed map listing missing (planned but not executed/
   recorded), unexpected (executed but not planned) and duplicate (executed
   twice) entries."
  [{:keys [planned executed recorded]}]
  (let [planned (vec (or planned []))
        executed (vec (or executed []))
        recorded (vec (or recorded []))
        pset (set planned)
        eset (set executed)
        rset (set recorded)
        missing-from-exec (vec (remove eset planned))
        missing-from-record (vec (remove rset planned))
        unexpected-exec (vec (remove pset executed))
        unexpected-record (vec (remove pset recorded))
        duplicates-exec (dupes executed)
        fail? (or (seq missing-from-exec) (seq missing-from-record)
                  (seq unexpected-exec) (seq unexpected-record)
                  (seq duplicates-exec))]
    {:status (if fail? :failed :passed)
     :planned planned
     :executed executed
     :recorded recorded
     :missing {:from-execution missing-from-exec :from-receipt missing-from-record}
     :unexpected {:in-execution unexpected-exec :in-receipt unexpected-record}
     :duplicates duplicates-exec}))

(defn reconcile-programme-ids
  "Exact-set reconciliation over per-stage artifact IDs:
   {:planned {stage id} :executed {stage id} :recorded {stage id}}.
   Rejects duplicate/missing/unexpected IDs and any stage whose executed or
   recorded id deviates from its planned id."
  [{:keys [planned executed recorded]}]
  (let [planned (or planned {})
        executed (or executed {})
        recorded (or recorded {})
        stage-reconcile (reconcile-programme-stages
                         {:planned (keys planned)
                          :executed (keys executed)
                          :recorded (keys recorded)})
        stage-mismatch (vec (keep (fn [k]
                                    (let [p (get planned k)
                                          x (get executed k)
                                          r (get recorded k)]
                                      (when (or (nil? x) (nil? r) (not= p x r))
                                        {:stage k :planned p :executed x :recorded r})))
                                  (keys planned)))
        fail? (or (= :failed (:status stage-reconcile))
                  (seq stage-mismatch))]
    {:status (if fail? :failed :passed)
     :stage-id-mismatches stage-mismatch
     :reconciliation stage-reconcile}))

;; ---------------------------------------------------------------------------
;; SP-C.3 — evidence + receipt verifier (built before the runner)
;; ---------------------------------------------------------------------------

(def ^:const evidence-schema-version "programme-mechanism-evidence.v1")
(def ^:const evidence-schema-version-v2 "programme-mechanism-evidence.v2")
(def ^:const evidence-schema-version-v3 "programme-mechanism-evidence.v3")
(def ^:const evidence-domain-v2 :programme-evidence-v2)
(def ^:const evidence-domain-v3 :programme-evidence-v3)

(declare statement-evidence-binding)

(defn programme-evidence-artifact
  "Hash-committed programme evidence envelope derived from an evaluation. The
   evidence root commits the request-root, result-root and the independent
   exact-verifier validation verdict. When a realized statement is supplied,
   the envelope also binds its root to this exact evaluation evidence root."
  [{:keys [programme/id request evaluation validation-status validation-details
           statement proof verification admission]}]
  (let [result-root (get-in evaluation [:result :artifact/hash])
        extended? (or proof verification admission)
        base {:schema-version (cond extended? evidence-schema-version-v3
                                    statement evidence-schema-version-v2
                                    :else evidence-schema-version)
              :programme/id id
              :request-root (allocation-request-root request)
              :result-root result-root
              :validation-status validation-status
              :validation-details validation-details
              :evidence/id (cond-> [:programme-evidence id
                                    (allocation-request-root request)
                                    result-root]
                             statement (conj (:statement/root statement))
                             proof (conj (:proof/artifact-hash proof))
                             verification (conj (:verification/root verification))
                             admission (conj (:admission/root admission)))}
        base (cond-> base
               statement
               (assoc :statement/root (:statement/root statement)
                      :scenario-statement-binding
                      (statement-evidence-binding id result-root statement))
               proof (assoc :proof/artifact-hash (:proof/artifact-hash proof))
               verification (assoc :verification/root (:verification/root verification))
               admission (assoc :admission/root (:admission/root admission)))]
    (assoc base :evidence/hash
           (hc/domain-hash (cond extended? evidence-domain-v3
                                 statement evidence-domain-v2
                                 :else :programme-evidence-v1)
                           (dissoc base :evidence/hash)))))

(defn evidence-root
  "The evidence root (hash) of a programme evidence artifact."
  [artifact]
  (:evidence/hash artifact))

(def ^:const receipt-schema-version "programme-receipt.v1")

(defn- stage-success-status
  "The terminal status that counts as success for each implemented stage."
  [stage]
  (case stage
    (:allocation :evidence :statement :proof :admission) :completed
    (:validation :verification) :passed))

(defn derive-programme-verdict
  "Derive the programme's AGGREGATE verdict from its leaves — per-stage statuses
   and exact-set reconciliation — NOT trusted from the receipt. Used identically
   by the runner (build) and the receipt verifier (verify), so an aggregate
   claim can never diverge from the per-stage facts.

   Leaves: :stage-statuses {stage -> status}, :substantiated-stages (optional
   stages reconstructed from artifacts), and :reconciliation (from
   reconcile-programme-ids). An optional :completed/:passed label without its
   artifact stage id remains incomplete. Validation status is read from
   (:stage-statuses :validation), so an exact-verifier :unsupported stays an
   :unsupported programme semantic — never flattened to :failed or :pass.

   Returns {:semantic/status :programme/status :summary {...} :exact-set-complete?}."
  [{:keys [stage-statuses reconciliation substantiated-stages]}]
  (let [requested-stages (filterv #(not= :not-requested (get stage-statuses %))
                                  programme-stage-keys)
        substantiated-stages (set substantiated-stages)
        substantiated? (fn [stage]
                         (or (contains? (set required-stage-keys) stage)
                             (contains? substantiated-stages stage)))
        optional-pending? (some #(not (or (= :not-requested (get stage-statuses %))
                                          (and (= (stage-success-status %) (get stage-statuses %))
                                               (substantiated? %))))
                                optional-stage-keys)
        status-of (fn [stage] (get stage-statuses stage))
        successes (filterv (fn [stage]
                             (and (= (stage-success-status stage) (status-of stage))
                                  (substantiated? stage)))
                           requested-stages)
        failed (filterv (fn [stage] (contains? #{:failed :error} (status-of stage))) requested-stages)
        cancelled (filterv (fn [stage] (= :cancelled (status-of stage))) requested-stages)
        validation-status (status-of :validation)
        exact-set-complete (= :passed (:status reconciliation))
        complete? (and (= (count requested-stages) (count successes))
                       exact-set-complete
                       (not optional-pending?))
        semantic-status (cond
                          (= :unsupported validation-status) :unsupported
                          (= :error validation-status) :error
                          (seq failed) :fail
                          complete? :pass
                          :else :incomplete)
        programme-status (cond
                           (seq cancelled) :cancelled
                           (seq failed) :failed
                           (= :error validation-status) :error
                           (= :unsupported validation-status) :completed
                           complete? :completed
                           :else :executing)]
    {:semantic/status semantic-status
     :programme/status programme-status
     :summary {:required-total (count requested-stages)
               :required-completed (count successes)
               :failed (count failed)
               :cancelled (count cancelled)
               :unsupported (if (= :unsupported validation-status) 1 0)}
     :exact-set-complete exact-set-complete
     :validation/status validation-status}))

(defn- derived-exact-request
  "Rebuild the exact-verifier request from an evaluation's canonical request."
  [evaluation]
  (let [n (get-in evaluation [:result :artifact/value :canonical-request])
        policy (:policy n)]
    {:amount (:amount n)
     :items (:participants n)
     :rounding (:rounding policy)
     :cap-treatment (:cap-treatment policy)
     :ordering-policy (:tie-break policy)}))

(defn programme-validation-result
  "The programme validation result = the exact verifier verdict for the exact
   request/result pair of this evaluation. This is the single authoritative
   validation verdict, independent of execution settings."
  [evaluation]
  (exact-verifier/verify-weighted-proportionality
   (derived-exact-request evaluation)
   (:allocation evaluation)))

(defn- realized-statement-input
  [request]
  (get-in request [:source :realized-statement-input]))

(defn- realized-statement-input-json
  [request]
  (let [input (realized-statement-input request)]
    (cond
      (string? input) input
      (map? input) (json/write-str input)
      :else (throw (ex-info "Programme requires a source-bound realized-statement input"
                            {:reason :missing-realized-statement-input})))))

(defn programme-statement-artifact
  "Reconstruct the existing realized-allocation statement profile from the
   source input committed in the programme request, and require it to describe
   the exact allocation produced by this programme.

   The bridge is deliberately narrow: string claim IDs, request weights equal
   the source claims' requested amounts, no effective caps, unallocated cap
   treatment, and largest-remainder rounding. Unsupported semantic
   translations fail closed rather than proving a different allocation."
  [request evaluation]
  (let [raw-input (realized-statement-input request)]
    (when-not (or (map? raw-input) (string? raw-input))
      (throw (ex-info "Programme statement stage requires :source/:realized-statement-input"
                      {:reason :missing-realized-statement-input})))
    (let [input-json (realized-statement-input-json request)
          input (json/read-str input-json :key-fn identity)
          {:keys [allocation-context decision round-lifecycle statement] :as rebuilt}
          (persisted-statement/reconstruct-input input-json)
          canonical (get-in evaluation [:result :artifact/value :canonical-request])
          participants (:participants canonical)
          source-claimants (:claimants allocation-context)
          source-by-id (into {} (map (juxt :claim/id identity) source-claimants))
          requested (get input "requested")
          participant-ids (mapv :id participants)
          source-ids (mapv :claim/id source-claimants)
          allocations (get-in evaluation [:allocation :allocations])
          programme-filled (into {} (map (juxt (comp str :id) :allocated) allocations))]
      (when-not (and (every? string? participant-ids)
                     (= (set participant-ids) (set source-ids))
                     (= (count participant-ids) (count source-ids)))
        (throw (ex-info "Programme participants do not match realized-statement claims"
                        {:reason :claim-set-mismatch
                         :programme-claim-ids participant-ids
                         :statement-claim-ids source-ids})))
      (when-not (= (:amount canonical) (bigint (get input "available")))
        (throw (ex-info "Programme amount differs from realized-statement availability"
                        {:reason :available-amount-mismatch})))
      (when-not (and (= :unallocated (get-in canonical [:policy :cap-treatment]))
                     (= :floor-with-largest-remainder (get-in canonical [:policy :rounding]))
                     (= "pro-rata" (get-in input ["policy" "mode"]))
                     (= "largest-remainder" (get-in input ["policy" "rounding-policy"]))
                     (every? (fn [{:keys [id weight cap]}]
                               (let [source-claim (get source-by-id id)
                                     requested-amount (bigint (get requested id))]
                                 (and (nil? cap)
                                      (= weight requested-amount)
                                      (= weight (:weight source-claim))
                                      (= requested-amount (:amount source-claim)))))
                             participants))
        (throw (ex-info "Programme policy is outside the realized-statement bridge profile"
                        {:reason :unsupported-programme-policy})))
      (when-not (= programme-filled (:filled decision))
        (throw (ex-info "Programme allocation differs from reconstructed statement allocation"
                        {:reason :allocation-result-mismatch
                         :programme-allocation programme-filled
                         :statement-allocation (:filled decision)})))
      (when-not (and (= :supported (:status (proof-admission/proof-profile-result decision)))
                     (proof-admission/statement-match?
                      {:statement statement
                       :allocation-context allocation-context
                       :decision decision
                       :round-lifecycle round-lifecycle}))
        (throw (ex-info "Reconstructed realized statement is outside its admitted profile"
                        {:reason :realized-statement-profile-rejected})))
      (:statement rebuilt))))

(defn- statement-evidence-binding
  [programme-id evidence-content-root statement]
  (let [binding {:scenario-id programme-id
                 :evidence-content-root evidence-content-root
                 :statements-root (:statement/root statement)}]
    (assoc binding :binding-root
           (proof-admission/scenario-statement-binding-root binding))))

(defn- proof-source
  [request]
  (get-in request [:source :proof-input]))

(defn programme-proof-artifact
  "Import and validate a source-bound realized-allocation proof artifact.
   Proof bytes remain with the external verifier; the signed verifier receipt
   later binds the exact proof hash."
  [request statement]
  (let [{:keys [artifact-json]} (proof-source request)
        ingested (proof-admission/ingest-proof-artifact-json artifact-json)
        artifact (:artifact ingested)]
    (when-not (:valid? ingested)
      (throw (ex-info "Programme proof artifact is invalid" ingested)))
    (when-not (= (:statement/root statement) (:statement/root artifact))
      (throw (ex-info "Programme proof does not bind the reconstructed statement"
                      {:reason :proof-statement-root-mismatch
                       :expected (:statement/root statement)
                       :actual (:statement/root artifact)})))
    artifact))

(defn programme-verification-artifact
  "Verify the external verifier's signed receipt against the imported proof,
   the host-configured trust policy and approved-program registry, and the
   statement's public values. This
   validates a verifier attestation; it does not run an SP1 verifier itself."
  [request proof statement proof-config]
  (let [{:keys [verifier-receipt-json]} (proof-source request)
        {:keys [trust-policy program-registry]} proof-config
        ingested (proof-admission/ingest-verifier-receipt-json verifier-receipt-json)
        receipt (:receipt ingested)
        expected-input-sha256
        (persisted-statement/sha256-bytes-ref
         (.getBytes (realized-statement-input-json request) "UTF-8"))
        signature-result (when (:valid? ingested)
                           (proof-admission/verify-verifier-receipt
                            proof receipt trust-policy))]
    (when-not (:valid? ingested)
      (throw (ex-info "Programme verifier receipt is invalid" ingested)))
    (when-not (and (:valid? signature-result)
                   (= expected-input-sha256 (:persisted-input/sha256 receipt))
                   (= (:statement/root statement) (:statement/root receipt))
                   (proof-admission/public-values-match? proof statement))
      (throw (ex-info "Programme proof verification receipt was rejected"
                      {:reason :verifier-receipt-rejected
                       :expected-input-sha256 expected-input-sha256
                       :actual-input-sha256 (:persisted-input/sha256 receipt)
                       :signature-result signature-result})))
    (when-not (and (map? trust-policy) (map? program-registry)
                   (proof-admission/approved-program? program-registry proof))
      (throw (ex-info "Programme proof is not approved by the configured verifier profile"
                      {:reason :unapproved-program})))
    (let [verification {:receipt receipt
                        :trust-policy-root (hc/domain-hash :proof-verifier-trust-policy-v1 trust-policy)
                        :program-registry-root (hc/domain-hash :proof-verifier-program-registry-v1
                                                               program-registry)}]
      (assoc verification :verification/root
             (hc/domain-hash :programme-verifier-receipt-v1 verification)))))

(defn programme-admission-artifact
  "Apply the existing cryptographic-computation admission contract to the
   reconstructed statement and independently signed verifier receipt."
  [request statement proof verification proof-config]
  (let [{:keys [trust-policy program-registry]} proof-config
        input-json (realized-statement-input-json request)
        {:keys [allocation-context decision round-lifecycle]}
        (persisted-statement/reconstruct-input input-json)
        receipt (:receipt verification)
        admitted? (proof-admission/cryptographic-computation-admitted?
                   {:artifact proof
                    :receipt receipt
                    :trust-policy trust-policy
                    :program-registry program-registry
                    :statement statement
                    :allocation-context allocation-context
                    :decision decision
                    :round-lifecycle round-lifecycle})
        admission {:status (if admitted? :admitted :rejected)
                   :proof/artifact-hash (:proof/artifact-hash proof)
                   :statement/root (:statement/root statement)
                   :verification/root (:verification/root verification)}]
    (when-not admitted?
      (throw (ex-info "Programme cryptographic-computation admission rejected"
                      {:reason :cryptographic-computation-not-admitted})))
    (assoc admission :admission/root
           (hc/domain-hash :programme-cryptographic-computation-admission-v1 admission))))

(defn build-programme-receipt
  "Construct the claim (receipt) that verify-programme-receipt must reconstruct
   from the execution artifacts. The aggregate verdict fields
   (:semantic/status :programme/status :summary :exact-set-complete) are DERIVED
   via derive-programme-verdict from the per-stage statuses and the exact-set
   reconciliation, never authored independently."
  [execution]
  (let [{:keys [programme/id request evaluation stages validation-status
                validation-details evidence-artifact stage-ids programme-plan-root
                reconciliation]}
        execution
        substantiated-stages (set (filter (set optional-stage-keys) (keys stage-ids)))
        derived (derive-programme-verdict {:stage-statuses stages
                                           :reconciliation reconciliation
                                           :substantiated-stages substantiated-stages})
        base (merge
              {:schema-version receipt-schema-version
               :programme/id id
               :programme-plan-root programme-plan-root
               :request-root (allocation-request-root request)
               :result-root (get-in evaluation [:result :artifact/hash])
               :stages stages
               :stage-ids stage-ids
               :validation-status validation-status
               :validation-details validation-details
               :evidence-root (evidence-root evidence-artifact)
               :evidence-id (:evidence/id evidence-artifact)}
              (select-keys derived [:semantic/status :programme/status :summary
                                    :exact-set-complete :validation/status]))]
    (assoc base :receipt-hash
           (hc/domain-hash :programme-receipt-v1 (dissoc base :receipt-hash)))))

(defn verify-programme-receipt
  "Independently reconstruct the complete receipt from its plan and execution
   artifacts. The plan must include its original request. Receipt hashes,
   stage IDs, optional stages, and aggregate claims are checked against that
   reconstruction.

   The artifacts map contains :plan, :request, :evaluation, and the reconstructed
   stage artifacts requested by the plan. Returns
   {:status :passed|:failed :mismatches [...]} and never throws."
  [artifacts receipt]
  (try
    (let [{:keys [plan request evaluation evidence-artifact statement-artifact
                  proof-artifact verification-artifact admission-artifact proof-config]} artifacts
          canonical-plan (canonical-programme-plan plan)
          plan-request-root (allocation-request-root (:request plan))
          request-root (allocation-request-root request)]
      (cond
        (nil? (:request plan))
        {:status :failed
         :mismatches [{:field :plan :reason :original-request-required}]}

        (not= plan-request-root request-root)
        {:status :failed
         :mismatches [{:field :plan/request-root
                       :expected plan-request-root
                       :actual request-root}]}

        :else
        (let [derived-result-root (hc/domain-hash :pro-rata-evaluation-v1
                                                  (get-in evaluation [:result :artifact/value]))
              evaluation-result-root (get-in evaluation [:result :artifact/hash])
              derived-verdict (programme-validation-result evaluation)
              validation-status (:status derived-verdict)
              validation-details (:details derived-verdict)
              statement (when (= :requested (get-in canonical-plan [:stages :statement]))
                          (programme-statement-artifact request evaluation))
              proof (when (= :requested (get-in canonical-plan [:stages :proof]))
                      (programme-proof-artifact request statement))
              verification (when (= :requested (get-in canonical-plan [:stages :verification]))
                             (programme-verification-artifact request proof statement proof-config))
              admission (when (= :requested (get-in canonical-plan [:stages :admission]))
                          (programme-admission-artifact request statement proof verification proof-config))
              expected-evidence (programme-evidence-artifact
                                 {:programme/id (:programme/id canonical-plan)
                                  :request request
                                  :evaluation evaluation
                                  :validation-status validation-status
                                  :validation-details validation-details
                                  :statement statement
                                  :proof proof
                                  :verification verification
                                  :admission admission})
              expected-evaluation
              (pro-rata-evaluation/evaluate-pro-rata-allocation request)
              expected-evaluation-request
              (get-in expected-evaluation [:result :artifact/value :canonical-request])
              evaluation-request
              (get-in evaluation [:result :artifact/value :canonical-request])
              expected-projection (get expected-evaluation :projection)
              evaluation-projection (get evaluation :projection)
              expected-result-value
              (get-in expected-evaluation [:result :artifact/value])
              evaluation-result-value
              (get-in evaluation [:result :artifact/value])
              expected-result-projection-hash
              (get-in expected-evaluation [:result :artifact/value :projection-hash])
              evaluation-result-projection-hash
              (get-in evaluation [:result :artifact/value :projection-hash])
              evaluation-allocation
              (get-in evaluation [:result :artifact/value :allocation])
              expected-stage-ids (cond-> {:allocation request-root
                                          :validation request-root
                                          :evidence (:evidence/id expected-evidence)}
                                   statement (assoc :statement (:statement/root statement))
                                   proof (assoc :proof (:proof/artifact-hash proof))
                                   verification (assoc :verification (:verification/root verification))
                                   admission (assoc :admission (:admission/root admission)))
              expected-stages {:allocation :completed
                               :validation validation-status
                               :evidence :completed
                               :statement (if statement :completed :not-requested)
                               :proof (if proof :completed :not-requested)
                               :verification (if verification :passed :not-requested)
                               :admission (if admission :completed :not-requested)}
              reconciliation (reconcile-programme-ids
                              {:planned expected-stage-ids
                               :executed expected-stage-ids
                               :recorded expected-stage-ids})
              expected-receipt (build-programme-receipt
                                {:programme/id (:programme/id canonical-plan)
                                 :programme-plan-root (programme-plan-root canonical-plan)
                                 :request request
                                 :evaluation evaluation
                                 :stages expected-stages
                                 :stage-ids expected-stage-ids
                                 :validation-status validation-status
                                 :validation-details validation-details
                                 :evidence-artifact expected-evidence
                                 :reconciliation reconciliation})
              all-fields (sort-by str (set (concat (keys expected-receipt)
                                                   (keys receipt))))
              receipt-mismatches
              (vec (keep (fn [field]
                           (let [expected? (contains? expected-receipt field)
                                 actual? (contains? receipt field)
                                 expected (get expected-receipt field)
                                 actual (get receipt field)]
                             (when (or (not= expected? actual?)
                                       (not= expected actual))
                               {:field field :expected expected :actual actual})))
                         all-fields))
              artifact-mismatches
              (cond-> []
                (not= derived-result-root evaluation-result-root)
                (conj {:field :evaluation/result-root
                       :expected derived-result-root
                       :actual evaluation-result-root})

                (not= expected-evaluation-request evaluation-request)
                (conj {:field :evaluation/request-root
                       :expected expected-evaluation-request
                       :actual evaluation-request})

                (not= expected-projection evaluation-projection)
                (conj {:field :evaluation/projection
                       :expected expected-projection
                       :actual evaluation-projection})

                (not= expected-result-value evaluation-result-value)
                (conj {:field :evaluation/result
                       :expected expected-result-value
                       :actual evaluation-result-value})

                (not= expected-result-projection-hash evaluation-result-projection-hash)
                (conj {:field :evaluation/result-projection-hash
                       :expected expected-result-projection-hash
                       :actual evaluation-result-projection-hash})

                (not= evaluation-allocation (:allocation evaluation))
                (conj {:field :evaluation/allocation
                       :expected evaluation-allocation
                       :actual (:allocation evaluation)})

                (not= expected-evidence evidence-artifact)
                (conj {:field :evidence-artifact
                       :expected expected-evidence
                       :actual evidence-artifact})

                (not= statement statement-artifact)
                (conj {:field :statement-artifact
                       :expected statement
                       :actual statement-artifact})

                (not= proof proof-artifact)
                (conj {:field :proof-artifact
                       :expected proof
                       :actual proof-artifact})

                (not= verification verification-artifact)
                (conj {:field :verification-artifact
                       :expected verification
                       :actual verification-artifact})

                (not= admission admission-artifact)
                (conj {:field :admission-artifact
                       :expected admission
                       :actual admission-artifact}))
              mismatches (into artifact-mismatches receipt-mismatches)]
          (if (seq mismatches)
            {:status :failed :mismatches mismatches}
            {:status :passed
             :programme-plan-root (:programme-plan-root expected-receipt)
             :semantic/status (:semantic/status expected-receipt)}))))
    (catch Exception e
      {:status :failed
       :mismatches [{:field :verification-inputs
                     :reason :invalid
                     :error (.getMessage e)}]})))

;; ---------------------------------------------------------------------------
;; SP-C.4 — runner (allocate -> validate -> evidence -> complete)
;; ---------------------------------------------------------------------------

(defn- emit
  "SP-A typed progress dispatch: forward to an :on-progress callback and reduce
   typed events into a caller-owned :progress-atom. Observer failure never affects
   results."
  [opts event]
  (when-let [cb (:on-progress opts)]
    (try (cb event) (catch Exception _ nil)))
  (when-let [atom-progress (:progress-atom opts)]
    (try (swap! atom-progress progress/reducer event) (catch Exception _ nil)))
  nil)

(defn- execute-required-stages
  [plan canonical opts proof-config on-complete]
  (let [request (:request plan)]
    (emit opts {:event :phase-started :phase :allocating
                :status :running :current 0 :total 4})
    (let [evaluation (pro-rata-evaluation/evaluate-pro-rata-allocation request)]
      (emit opts {:event :phase-completed :phase :allocating
                  :status :running :current 1})
      (emit opts {:event :phase-started :phase :validating})
      (let [verdict (programme-validation-result evaluation)
            validation-status (:status verdict)
            validation-details (:details verdict)]
        (emit opts {:event :phase-completed :phase :validating
                    :validation-status validation-status :status :running :current 2})
        (emit opts {:event :phase-started :phase :evidence})
        (let [statement (when (= :requested (get-in canonical [:stages :statement]))
                          (programme-statement-artifact request evaluation))
              proof (when (= :requested (get-in canonical [:stages :proof]))
                      (programme-proof-artifact request statement))
              verification (when (= :requested (get-in canonical [:stages :verification]))
                             (programme-verification-artifact request proof statement proof-config))
              admission (when (= :requested (get-in canonical [:stages :admission]))
                          (programme-admission-artifact request statement proof verification proof-config))
              evidence (programme-evidence-artifact
                        {:programme/id (:programme/id canonical)
                         :request request
                         :evaluation evaluation
                         :validation-status validation-status
                         :validation-details validation-details
                         :statement statement
                         :proof proof
                         :verification verification
                         :admission admission})]
          (emit opts {:event :phase-completed :phase :evidence
                      :status :running :current 3})
          (let [stage-ids (cond-> {:allocation (:allocation-request-root canonical)
                                   :validation (:allocation-request-root canonical)
                                   :evidence (:evidence/id evidence)}
                            statement (assoc :statement (:statement/root statement))
                            proof (assoc :proof (:proof/artifact-hash proof))
                            verification (assoc :verification (:verification/root verification))
                            admission (assoc :admission (:admission/root admission)))]
            (on-complete {:request request
                          :evaluation evaluation
                          :evidence-artifact evidence
                          :statement-artifact statement
                          :proof-artifact proof
                          :verification-artifact verification
                          :admission-artifact admission
                          :validation-status validation-status
                          :validation-details validation-details
                          :stage-ids stage-ids})))))))

(defn run-programme
  "Execute a programme: allocate -> validate -> optionally reconstruct the
   existing realized statement profile -> optional imported proof -> optional
   verifier-receipt verification -> optional cryptographic-computation admission
   -> evidence -> complete. Proof bytes are produced/verified by an external
   SP1 tool; this runner imports the artifact and checks its signed verifier
   receipt and configured admission policy.

   Operational options: :on-progress (SP-A typed event callback),
   :progress-atom, :budget-permits, and host-supplied :proof-config containing
   the trusted verifier policy and approved program registry. Proof-config
   digests are committed in the verification artifact and programme evidence."
  [plan & {:keys [on-progress progress-atom budget-permits proof-config]}]
  (let [opts {:on-progress on-progress :progress-atom progress-atom}]
    (emit opts {:event :phase-started :phase :preparing
                :status :running :current 0 :total 4})
    (try
      (let [canonical (canonical-programme-plan plan)
            stages (:stages canonical)
            run (fn []
                  (let [execution (execute-required-stages plan canonical opts proof-config identity)
                        programme-plan-root (programme-plan-root canonical)
                        finished-stages (merge stages
                                               {:allocation :completed
                                                :validation (:validation-status execution)
                                                :evidence :completed
                                                :statement (if (:statement-artifact execution)
                                                             :completed :not-requested)
                                                :proof (if (:proof-artifact execution)
                                                         :completed :not-requested)
                                                :verification (if (:verification-artifact execution)
                                                                :passed :not-requested)
                                                :admission (if (:admission-artifact execution)
                                                             :completed :not-requested)})
                        stage-ids (:stage-ids execution)
                        reconciliation (reconcile-programme-ids
                                        {:planned stage-ids
                                         :executed stage-ids
                                         :recorded stage-ids})
                        receipt (build-programme-receipt
                                 (assoc execution
                                        :programme/id (:programme/id canonical)
                                        :programme-plan-root programme-plan-root
                                        :stages finished-stages
                                        :reconciliation reconciliation))
                        _ (emit opts {:event :phase-started :phase :verifying
                                      :status :running :current 3})
                        verification (verify-programme-receipt
                                      {:plan plan
                                       :request (:request execution)
                                       :evaluation (:evaluation execution)
                                       :evidence-artifact (:evidence-artifact execution)
                                       :statement-artifact (:statement-artifact execution)
                                       :proof-artifact (:proof-artifact execution)
                                       :verification-artifact (:verification-artifact execution)
                                       :admission-artifact (:admission-artifact execution)
                                       :proof-config proof-config}
                                      receipt)
                        completed? (and (= :passed (:status verification))
                                        (= :completed (:programme/status receipt)))]
                    (emit opts {:event :phase-completed :phase :completed
                                :status (if completed? :completed :failed)
                                :current (if completed? 4 3)})
                    {:canonical-plan canonical
                     :stages finished-stages
                     :evaluation (:evaluation execution)
                     :evidence-artifact (:evidence-artifact execution)
                     :statement-artifact (:statement-artifact execution)
                     :proof-artifact (:proof-artifact execution)
                     :verification-artifact (:verification-artifact execution)
                     :admission-artifact (:admission-artifact execution)
                     :reconciliation reconciliation
                     :receipt receipt
                     :verification verification}))]
        (if (and budget-permits (pos? budget-permits))
          (budget/with-execution-budget budget-permits (run))
          (run)))
      (catch Exception e
        (emit opts {:event :phase-completed :status :failed})
        (throw e)))))
