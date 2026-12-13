(ns resolver-sim.research.resolution-applicability
  "RLC-07 case-specific applicability observations.

   Historical closure is an input binding and is never changed here. Current
   applicability is derived only from sequence-valid signed observer records,
   a separately trusted time verifier, and an exact policy snapshot. Observer
   keys prove key control, not personhood or independence."
  (:require [clojure.string :as str]
            [resolver-sim.benchmark.signing :as signing]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as reference]))

(def policy-schema "prf/research-resolution-applicability-policy.v1")
(def authority-schema "prf/research-applicability-authority.v1")
(def observation-schema "prf/research-applicability-observation.v1")
(def assessment-schema "prf/research-applicability-assessment.v1")
(def statuses #{:current-observed :stale-or-unknown :superseded :expired
                :invalidated :conflicting})
(def record-statuses #{:current :superseded :invalidated})
(defn- root? [x] (reference/valid-sha256-ref? x))
(defn- exact-fields? [x fields] (and (map? x) (= fields (set (keys x)))))
(defn- root [domain value]
  (reference/sha256-ref (canonical/domain-hash domain value)))

(def policy-fields
  #{:schema/version :policy/subject-root :policy/historical-closure-root
    :policy/current-revision-root :policy/dependency-set-root :policy/method-root
    :policy/membership-root :policy/observer-authority-root
    :policy/time-verifier-root :policy/required-observer-count
    :policy/max-age-seconds :policy/root})
(def observer-fields
  #{:observer/id :observer/principal-root :observer/key-id
    :observer/public-key-content :observer/valid-from-sequence
    :observer/revoked-from-sequence})
(def authority-fields #{:schema/version :authority/observers :authority/root})
(def observation-fields
  #{:schema/version :observation/policy-root :observation/subject-root
    :observation/historical-closure-root :observation/current-revision-root
    :observation/dependency-set-root :observation/method-root
    :observation/membership-root :observation/sequence
    :observation/observed-at-epoch-seconds :observation/expires-at-epoch-seconds
    :observation/status :observation/superseded-by-root
    :observation/invalidation-root :observation/key-id
    :observation/root :observation/signature})
(def assessment-fields
  #{:schema/version :applicability/policy-root :applicability/subject-root
    :applicability/historical-closure-root :applicability/as-of-epoch-seconds
    :applicability/time-context-root
    :applicability/observation-roots :applicability/status
    :applicability/reasons :applicability/observer-principals
    :applicability/observer-independence :applicability/latestness
    :applicability/operational-authority? :applicability/root})

(defn policy-root [policy]
  (root "PRF_RESEARCH_RESOLUTION_APPLICABILITY_POLICY_V1"
        (dissoc policy :policy/root)))
(defn authority-root [authority]
  (root "PRF_RESEARCH_APPLICABILITY_AUTHORITY_V1"
        (dissoc authority :authority/root)))
(defn observation-root [observation]
  (root "PRF_RESEARCH_APPLICABILITY_OBSERVATION_V1"
        (dissoc observation :observation/root :observation/signature)))
(defn assessment-root [assessment]
  (root "PRF_RESEARCH_APPLICABILITY_ASSESSMENT_V1"
        (dissoc assessment :applicability/root)))

(declare validate-observer-authority validate-policy)

(defn build-observer-authority [observers]
  (let [body {:schema/version authority-schema
              :authority/observers (->> observers (sort-by :observer/id) vec)}
        authority (assoc body :authority/root (authority-root body))
        result (validate-observer-authority authority)]
    (when-not (:valid? result)
      (throw (ex-info "Invalid applicability observer authority" result)))
    authority))

(defn validate-observer-authority [authority]
  (let [observers (:authority/observers authority)
        ids (mapv :observer/id observers)
        key-ids (mapv :observer/key-id observers)
        errors (cond-> []
                 (not (exact-fields? authority authority-fields)) (conj :invalid-authority-fields)
                 (not= authority-schema (:schema/version authority)) (conj :unsupported-authority-schema)
                 (not (and (vector? observers) (seq observers))) (conj :empty-observer-authority)
                 (not= ids (vec (sort ids))) (conj :noncanonical-observer-order)
                 (not= (count ids) (count (set ids))) (conj :duplicate-observer-id)
                 (not= (count key-ids) (count (set key-ids))) (conj :duplicate-observer-key-id)
                 (some (fn [observer]
                         (or (not (exact-fields? observer observer-fields))
                             (not (and (string? (:observer/id observer))
                                       (not (str/blank? (:observer/id observer)))))
                             (not (root? (:observer/principal-root observer)))
                             (not (and (string? (:observer/key-id observer))
                                       (not (str/blank? (:observer/key-id observer)))))
                             (not (and (string? (:observer/public-key-content observer))
                                       (not (str/blank? (:observer/public-key-content observer)))))
                             (not (and (integer? (:observer/valid-from-sequence observer))
                                       (<= 0 (:observer/valid-from-sequence observer))))
                             (not (or (nil? (:observer/revoked-from-sequence observer))
                                      (and (integer? (:observer/revoked-from-sequence observer))
                                           (<= (:observer/valid-from-sequence observer)
                                               (:observer/revoked-from-sequence observer)))))))
                       (when (vector? observers) observers)) (conj :invalid-observer-entry)
                 (not= (:authority/root authority)
                       (try (authority-root authority) (catch Exception _ nil)))
                 (conj :authority-root-mismatch))]
    {:valid? (empty? errors) :errors errors}))

(defn build-policy
  [{:keys [subject-root historical-closure-root current-revision-root
           dependency-set-root method-root membership-root observer-authority-root
           time-verifier-root required-observer-count max-age-seconds]}]
  (let [body {:schema/version policy-schema
              :policy/subject-root subject-root
              :policy/historical-closure-root historical-closure-root
              :policy/current-revision-root current-revision-root
              :policy/dependency-set-root dependency-set-root
              :policy/method-root method-root :policy/membership-root membership-root
              :policy/observer-authority-root observer-authority-root
              :policy/time-verifier-root time-verifier-root
              :policy/required-observer-count required-observer-count
              :policy/max-age-seconds max-age-seconds}
        policy (assoc body :policy/root (policy-root body))
        result (validate-policy policy)]
    (when-not (:valid? result)
      (throw (ex-info "Invalid resolution applicability policy" result)))
    policy))

(defn validate-policy [policy]
  (let [errors (cond-> []
                 (not (exact-fields? policy policy-fields)) (conj :invalid-policy-fields)
                 (not= policy-schema (:schema/version policy)) (conj :unsupported-policy-schema)
                 (not-every? root? (map policy [:policy/subject-root
                                                :policy/historical-closure-root
                                                :policy/current-revision-root
                                                :policy/dependency-set-root
                                                :policy/method-root :policy/membership-root
                                                :policy/observer-authority-root
                                                :policy/time-verifier-root]))
                 (conj :invalid-policy-root-reference)
                 (not (and (integer? (:policy/required-observer-count policy))
                           (pos? (:policy/required-observer-count policy))))
                 (conj :invalid-required-observer-count)
                 (not (and (integer? (:policy/max-age-seconds policy))
                           (pos? (:policy/max-age-seconds policy))))
                 (conj :invalid-max-age)
                 (not= (:policy/root policy) (try (policy-root policy) (catch Exception _ nil)))
                 (conj :policy-root-mismatch))]
    {:valid? (empty? errors) :errors errors}))

(defn- active-observer [authority key-id sequence]
  (when (integer? sequence)
    (some (fn [observer]
            (when (and (= key-id (:observer/key-id observer))
                       (<= (:observer/valid-from-sequence observer) sequence)
                       (or (nil? (:observer/revoked-from-sequence observer))
                           (< sequence (:observer/revoked-from-sequence observer))))
              observer))
          (:authority/observers authority))))

(defn sign-observation
  [{:keys [policy subject-root historical-closure-root current-revision-root
           dependency-set-root method-root membership-root sequence observed-at-epoch-seconds
           expires-at-epoch-seconds status superseded-by-root invalidation-root key-id
           private-key-path]}]
  (let [body {:schema/version observation-schema
              :observation/policy-root (:policy/root policy)
              :observation/subject-root subject-root
              :observation/historical-closure-root historical-closure-root
              :observation/current-revision-root current-revision-root
              :observation/dependency-set-root dependency-set-root
              :observation/method-root method-root
              :observation/membership-root membership-root
              :observation/sequence sequence
              :observation/observed-at-epoch-seconds observed-at-epoch-seconds
              :observation/expires-at-epoch-seconds expires-at-epoch-seconds
              :observation/status status
              :observation/superseded-by-root superseded-by-root
              :observation/invalidation-root invalidation-root
              :observation/key-id key-id}
        identity (observation-root body)
        signature (signing/sign-hash (subs identity 7) private-key-path nil)]
    (assoc body :observation/root identity :observation/signature signature)))

(defn- valid-observation? [policy authority observation]
  (let [sequence (:observation/sequence observation)
        signer (active-observer authority (:observation/key-id observation) sequence)
        status (:observation/status observation)]
    (and (exact-fields? observation observation-fields)
         (= observation-schema (:schema/version observation))
         (= (:policy/root policy) (:observation/policy-root observation))
         (every? root? (map observation [:observation/subject-root
                                         :observation/historical-closure-root
                                         :observation/current-revision-root
                                         :observation/dependency-set-root
                                         :observation/method-root
                                         :observation/membership-root
                                         :observation/root]))
         (integer? sequence) (<= 0 sequence)
         (integer? (:observation/observed-at-epoch-seconds observation))
         (<= 0 (:observation/observed-at-epoch-seconds observation))
         (integer? (:observation/expires-at-epoch-seconds observation))
         (< (:observation/observed-at-epoch-seconds observation)
            (:observation/expires-at-epoch-seconds observation))
         (contains? record-statuses status)
         (if (= :superseded status)
           (root? (:observation/superseded-by-root observation))
           (nil? (:observation/superseded-by-root observation)))
         (if (= :invalidated status)
           (root? (:observation/invalidation-root observation))
           (nil? (:observation/invalidation-root observation)))
         signer
         (= (:observation/root observation) (observation-root observation))
         (string? (:observation/signature observation))
         (try (signing/verify-signature-with-public-key-content
               (subs (:observation/root observation) 7)
               (:observation/signature observation)
               (:observer/public-key-content signer))
              (catch Exception _ false)))))

(defn- expected-state [observation]
  (select-keys observation [:observation/subject-root
                            :observation/historical-closure-root
                            :observation/current-revision-root
                            :observation/dependency-set-root
                            :observation/method-root :observation/membership-root]))
(defn- policy-state [policy]
  {:observation/subject-root (:policy/subject-root policy)
   :observation/historical-closure-root (:policy/historical-closure-root policy)
   :observation/current-revision-root (:policy/current-revision-root policy)
   :observation/dependency-set-root (:policy/dependency-set-root policy)
   :observation/method-root (:policy/method-root policy)
   :observation/membership-root (:policy/membership-root policy)})

(defn derive-applicability
  "Derive current applicability for one subject as-of a caller-pinned trusted
   time context. `time-verifiers` maps the policy's exact verifier root to a
   function that authenticates the supplied time context and returns true only
   when valid. This status is for the named roots and as-of value; it says
   nothing about unobserved sources, human independence, or global latestness."
  [{:keys [policy trusted-policy-root authority-set trusted-authority-root
           observations trusted-time-context time-verifiers]}]
  (let [policy-valid? (and (:valid? (validate-policy policy))
                           (= (:policy/root policy) trusted-policy-root))
        authority-valid? (and (:valid? (validate-observer-authority authority-set))
                              (= (:authority/root authority-set) trusted-authority-root)
                              (= (:policy/observer-authority-root policy)
                                 trusted-authority-root))
        time-verifier (get time-verifiers (:policy/time-verifier-root policy))
        as-of (:time/as-of-epoch-seconds trusted-time-context)
        time-valid? (and (map? trusted-time-context) (integer? as-of)
                         (<= 0 as-of) (root? (:time/context-root trusted-time-context))
                         (fn? time-verifier)
                         (try (true? (time-verifier trusted-time-context))
                              (catch Exception _ false)))
        observations (if (vector? observations) observations [])
        valid-records (if (and policy-valid? authority-valid?)
                        (filterv #(valid-observation? policy authority-set %) observations) [])
        invalid-observation? (not= (count observations) (count valid-records))
        unique-records (->> valid-records
                            (reduce (fn [m record] (assoc m (:observation/root record) record))
                                    (sorted-map)) vals vec)
        records-by-root (into {} (map (juxt :observation/root identity) unique-records))
        invalid-supersession-link?
        (some (fn [record]
                (when (= :superseded (:observation/status record))
                  (let [successor (get records-by-root
                                       (:observation/superseded-by-root record))]
                    (not (and successor
                              (= :current (:observation/status successor))
                              (= (:observation/policy-root record)
                                 (:observation/policy-root successor))
                              (= (:observation/subject-root record)
                                 (:observation/subject-root successor))
                              (= (:observation/key-id record)
                                 (:observation/key-id successor))
                              (> (:observation/sequence successor)
                                 (:observation/sequence record)))))))
              unique-records)
        observer-principals
        (->> unique-records
             (keep (fn [record]
                     (:observer/principal-root
                      (active-observer authority-set (:observation/key-id record)
                                       (:observation/sequence record)))))
             distinct sort vec)
        observer-threshold-met?
        (let [required (:policy/required-observer-count policy)]
          (and (integer? required) (pos? required)
               (<= required (count observer-principals))
               (<= required (count unique-records))))
        states (set (map expected-state unique-records))
        future-record? (and (integer? as-of)
                            (some #(> (:observation/observed-at-epoch-seconds %) as-of)
                                  unique-records))
        too-old? (and (integer? as-of)
                      (some #(> (- as-of (:observation/observed-at-epoch-seconds %))
                                (:policy/max-age-seconds policy)) unique-records))
        expired? (and (integer? as-of) (seq unique-records)
                      (some #(>= as-of (:observation/expires-at-epoch-seconds %))
                            unique-records))
        status (cond
                 (not (and policy-valid? authority-valid? time-valid?)) :stale-or-unknown
                 invalid-observation? :stale-or-unknown
                 invalid-supersession-link? :stale-or-unknown
                 (not observer-threshold-met?)
                 :stale-or-unknown
                 (some #(= :invalidated (:observation/status %)) unique-records) :invalidated
                 (and (not invalid-supersession-link?)
                      (some #(= :superseded (:observation/status %)) unique-records)) :superseded
                 (> (count states) 1) :conflicting
                 expired? :expired
                 (or future-record? too-old?) :stale-or-unknown
                 (not= #{(policy-state policy)} states) :conflicting
                 (some #(not= :current (:observation/status %)) unique-records)
                 :stale-or-unknown
                 :else :current-observed)
        reasons (vec (sort (distinct
                            (concat
                             (when-not policy-valid? [:untrusted-or-invalid-policy])
                             (when-not authority-valid? [:untrusted-or-invalid-observer-authority])
                             (when-not time-valid? [:untrusted-or-invalid-as-of-context])
                             (when invalid-observation?
                               [:invalid-or-unauthorized-observation])
                             (when invalid-supersession-link?
                               [:supersession-successor-not-verified])
                             (when (or (not (integer? (:policy/required-observer-count policy)))
                                       (< (count observer-principals)
                                          (:policy/required-observer-count policy)))
                               [:distinct-observer-threshold-not-met])
                             (when (or (not (integer? (:policy/required-observer-count policy)))
                                       (< (count unique-records)
                                          (:policy/required-observer-count policy)))
                               [:observation-threshold-not-met])
                             (when expired? [:observations-expired])
                             (when future-record? [:observation-after-as-of])
                             (when too-old? [:observation-exceeds-max-age])
                             (when (= :conflicting status) [:conflicting-applicability-records])
                             (when (= :superseded status) [:subject-superseded])
                             (when (= :invalidated status) [:subject-invalidated])
                             (when-not (contains? #{:current-observed :superseded :invalidated
                                                    :conflicting :expired}
                                                  status)
                               [:current-applicability-not-established])))))
        base {:schema/version assessment-schema
              :applicability/policy-root (:policy/root policy)
              :applicability/subject-root (:policy/subject-root policy)
              :applicability/historical-closure-root
              (:policy/historical-closure-root policy)
              :applicability/as-of-epoch-seconds (when (integer? as-of) as-of)
              :applicability/time-context-root
              (when (root? (:time/context-root trusted-time-context))
                (:time/context-root trusted-time-context))
              :applicability/observation-roots (mapv :observation/root unique-records)
              :applicability/status status :applicability/reasons reasons
              :applicability/observer-principals observer-principals
              :applicability/observer-independence :not-established
              :applicability/latestness :not-established
              :applicability/operational-authority? false}
        assessment (assoc base :applicability/root (assessment-root base))]
    {:status status :reasons reasons :assessment assessment}))

(defn validate-assessment [assessment]
  (let [observation-roots (:applicability/observation-roots assessment)
        principals (:applicability/observer-principals assessment)
        errors (into []
                     (keep (fn [[invalid? reason]] (when invalid? reason)))
                     [[(not (exact-fields? assessment assessment-fields)) :invalid-assessment-fields]
                      [(not= assessment-schema (:schema/version assessment)) :unsupported-assessment-schema]
                      [(not-every? root? (map assessment [:applicability/policy-root
                                                          :applicability/subject-root
                                                          :applicability/historical-closure-root
                                                          :applicability/root]))
                       :invalid-assessment-root-reference]
                      [(not (or (nil? (:applicability/time-context-root assessment))
                                (root? (:applicability/time-context-root assessment))))
                       :invalid-time-context-root]
                      [(and (= :current-observed (:applicability/status assessment))
                            (not (root? (:applicability/time-context-root assessment))))
                       :current-status-requires-trusted-time-root]
                      [(not (or (nil? (:applicability/as-of-epoch-seconds assessment))
                                (and (integer? (:applicability/as-of-epoch-seconds assessment))
                                     (<= 0 (:applicability/as-of-epoch-seconds assessment)))))
                       :invalid-as-of]
                      [(not (and (vector? observation-roots)
                                 (= observation-roots (vec (sort (distinct observation-roots))))
                                 (every? root? observation-roots))) :invalid-observation-roots]
                      [(not (contains? statuses (:applicability/status assessment)))
                       :invalid-applicability-status]
                      [(not (and (vector? (:applicability/reasons assessment))
                                 (every? keyword? (:applicability/reasons assessment))))
                       :invalid-reasons]
                      [(not (and (vector? principals)
                                 (= principals (vec (sort (distinct principals))))
                                 (every? root? principals)))
                       :invalid-observer-principals]
                      [(not= :not-established (:applicability/observer-independence assessment))
                       :observer-independence-must-remain-unestablished]
                      [(not= :not-established (:applicability/latestness assessment))
                       :global-latestness-must-remain-unestablished]
                      [(not= false (:applicability/operational-authority? assessment))
                       :assessment-cannot-issue-authority]
                      [(not= (:applicability/root assessment)
                             (try (assessment-root assessment) (catch Exception _ nil)))
                       :assessment-root-mismatch]])]
    {:valid? (empty? errors) :errors errors}))

(defn verify-assessment [persisted inputs]
  (try
    (let [expected (:assessment (derive-applicability inputs))]
      {:valid? (= expected persisted)
       :errors (if (= expected persisted) [] [:applicability-assessment-mismatch])})
    (catch Exception _ {:valid? false :errors [:malformed-applicability-input]})))
