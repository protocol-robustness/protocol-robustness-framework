(ns resolver-sim.research.availability
  "Pure first-pass research artifact availability assessment.

   A requirement is satisfied only when admitted evidence establishes, for every
   required observation point in the effective scope, an audience-matched
   retrieval of the exact artifact root with every declared dependency checked,
   and when any declared independence threshold is met. Evidence is evaluated at
   an effective time using only events admitted by the evidence cutoff. Invalid
   or out-of-scope events are retained as exclusions with reasons; they never
   defeat valid evidence.

   Availability and research combination/completion (RCC) are reported
   separately. This namespace performs no transport, storage, reward or
   settlement work.

   Hashed values contain only integers, strings, keywords, booleans, maps and
   vectors. Sets are projected to sorted vectors before hashing."
  (:require [clojure.string :as str]
            [resolver-sim.hash.canonical :as canonical]))

(def input-schema-version "research-availability-input.v1")
(def assessment-schema-version "research-availability-assessment.v1")
(def ^:private assessment-domain "PRF_RESEARCH_AVAILABILITY_ASSESSMENT_V1")
(def ^:private artifact-domain "PRF_RESEARCH_AVAILABILITY_ARTIFACT_V1")

;; ---------------------------------------------------------------------------
;; Small helpers

(defn- ord
  "Deterministic sort key for ids and other printable values."
  [x]
  (pr-str x))

(defn- sorted-vec [xs]
  (vec (sort-by ord xs)))

(defn- nonblank-string? [x]
  (and (string? x) (not (str/blank? x))))

(defn- id? [x]
  (or (keyword? x) (nonblank-string? x)))

(defn- whole-number? [x]
  (integer? x))

(defn- canonical? [v]
  (try
    (canonical/canonical-bytes v)
    true
    (catch Exception _ false)))

(defn- drop-nil-values [m]
  (into {} (remove (comp nil? val)) m))

(defn- conjunction
  "Mandatory conjunction: conflict first, then unmet, then unknown. An empty
   set of checks never qualifies."
  [statuses]
  (cond
    (empty? statuses) :unknown
    (some #{:conflict} statuses) :conflict
    (some #{:unmet} statuses) :unmet
    (some #{:unknown} statuses) :unknown
    :else :satisfied))

;; ---------------------------------------------------------------------------
;; Effective scope

(defn- valid-effective? [effective]
  (and (map? effective)
       (let [ks (set (keys effective))]
         (cond
           (= #{:time} ks) (whole-number? (:time effective))
           (= #{:window} ks) (let [w (:window effective)]
                               (and (sequential? w)
                                    (= 2 (count w))
                                    (every? whole-number? w)
                                    (< (first w) (second w))))
           :else false))))

(defn- normalize-effective [effective]
  (if (contains? effective :time)
    {:time (:time effective)}
    {:window (vec (:window effective))}))

(defn- in-scope? [effective point]
  (if (contains? effective :time)
    (= point (:time effective))
    (let [[start end] (:window effective)]
      (and (<= start point) (< point end)))))

(defn- required-points
  "Points of a requirement that fall inside the effective scope, sorted."
  [effective requirement]
  (vec (sort (filter #(in-scope? effective %) (distinct (:points requirement))))))

;; ---------------------------------------------------------------------------
;; Validation

(defn- valid-independence? [independence]
  (or (nil? independence)
      (and (map? independence)
           (= #{:min-origins} (set (keys independence)))
           (whole-number? (:min-origins independence))
           (pos? (:min-origins independence)))))

(defn- valid-requirement? [requirement]
  (and (map? requirement)
       (id? (:requirement/id requirement))
       (nonblank-string? (:artifact/root requirement))
       (sequential? (:dependencies requirement))
       (every? nonblank-string? (:dependencies requirement))
       (keyword? (:audience requirement))
       (sequential? (:points requirement))
       (seq (:points requirement))
       (every? whole-number? (:points requirement))
       (= (count (:points requirement)) (count (distinct (:points requirement))))
       (valid-independence? (:independence requirement))))

(defn- valid-supply? [supply]
  (and (map? supply)
       (id? (:event/id supply))
       (id? (:requirement/id supply))
       (nonblank-string? (:contributor supply))
       (nonblank-string? (:artifact/root supply))
       (nonblank-string? (:origin supply))
       (whole-number? (:admitted supply))
       (or (not (contains? supply :provenance))
           (canonical? (:provenance supply)))))

(defn- valid-dependencies-checked? [checked]
  (and (map? checked)
       (every? (fn [[k v]] (and (nonblank-string? k) (boolean? v))) checked)))

(defn- valid-observation? [observation]
  (and (map? observation)
       (id? (:event/id observation))
       (nonblank-string? (:observer observation))
       (keyword? (:audience observation))
       (nonblank-string? (:artifact/root observation))
       (whole-number? (:observed observation))
       (whole-number? (:admitted observation))
       (contains? #{:retrieved :denied :timeout} (:result observation))
       (let [content-root (:content-root observation)]
         (if (= :retrieved (:result observation))
           (nonblank-string? content-root)
           (or (nil? content-root) (nonblank-string? content-root))))
       (valid-dependencies-checked? (get observation :dependencies-checked {}))
       (or (not (contains? observation :contributor))
           (nil? (:contributor observation))
           (nonblank-string? (:contributor observation)))))

(defn- optional-seq? [x]
  (or (nil? x) (sequential? x)))

(defn- valid-policy? [policy]
  (or (nil? policy)
      (and (map? policy)
           (let [origins (get policy :admitted-origins #{})]
             (and (or (set? origins) (sequential? origins))
                  (every? nonblank-string? origins))))))

(defn- event-id-conflicts? [events]
  (boolean
   (some (fn [[_ same-id]] (> (count (distinct same-id)) 1))
         (group-by :event/id events))))

(defn validate-input
  "Validate a research-availability-input.v1 map. Never throws.
   Returns {:ok? bool :errors [keyword ...]} with sorted, distinct error names."
  [input]
  (try
    (if-not (map? input)
      {:ok? false :errors [:input-malformed]}
      (let [requirements (:requirements input)
            supplies (:supplies input)
            observations (:observations input)
            policy (:policy input)
            rcc (:rcc input)
            requirements-list (when (sequential? requirements) requirements)
            requirement-errors
            (cond
              (or (nil? requirements) (and (sequential? requirements) (empty? requirements)))
              [:no-requirements]

              (not (sequential? requirements))
              [:requirements-malformed]

              (not (every? valid-requirement? requirements))
              [:requirement-malformed]

              (some (fn [[_ same-id]] (> (count same-id) 1))
                    (group-by :requirement/id requirements))
              [:duplicate-requirement-id]

              :else [])
            effective-valid? (valid-effective? (:effective input))
            scope-errors
            (if (and effective-valid? (seq requirements-list)
                     (every? valid-requirement? requirements-list))
              (when (some #(empty? (required-points (:effective input) %)) requirements-list)
                [:no-required-points])
              [])
            events-valid? (and (optional-seq? supplies) (optional-seq? observations))
            errors
            (concat
             requirement-errors
             scope-errors
             (when-not (= input-schema-version (:schema-version input))
               [:unsupported-schema])
             (when-not (id? (:question/id input))
               [:question-id-malformed])
             (when-not effective-valid?
               [:effective-malformed])
             (when-not (whole-number? (:cutoff input))
               [:cutoff-malformed])
             (when-not (valid-policy? policy)
               [:policy-malformed])
             (when-not (optional-seq? supplies)
               [:supplies-malformed])
             (when-not (optional-seq? observations)
               [:observations-malformed])
             (when (and (optional-seq? supplies) (not (every? valid-supply? (or supplies []))))
               [:supply-malformed])
             (when (and (optional-seq? observations)
                        (not (every? valid-observation? (or observations []))))
               [:observation-malformed])
             (when (and events-valid?
                        (event-id-conflicts? (concat supplies observations)))
               [:event-id-conflict])
             (when (and (some? rcc) (not (and (map? rcc) (canonical? rcc))))
               [:rcc-malformed]))
            errors (vec (sort (distinct errors)))]
        {:ok? (empty? errors) :errors errors}))
    (catch Exception _
      {:ok? false :errors [:input-malformed]})))

;; ---------------------------------------------------------------------------
;; Event admission

(defn- normalize-requirement [requirement]
  (-> requirement
      (update :dependencies #(sorted-vec (distinct %)))
      (update :points #(vec (sort (distinct %))))))

(defn- origins-of [input]
  (set (get-in input [:policy :admitted-origins] #{})))

(defn- observation-decisions
  "One decision per (observation, requirement) pair with a matching root.
   Observations matching no requirement root get one decision without a
   requirement id."
  [input requirements]
  (let [effective (:effective input)
        cutoff (:cutoff input)]
    (for [observation (sort-by (comp ord :event/id) (distinct (or (:observations input) [])))
          decision
          (let [matching (filter #(= (:artifact/root %) (:artifact/root observation))
                                 requirements)]
            (if (empty? matching)
              [{:event/id (:event/id observation) :kind :excluded
                :reason :no-matching-requirement}]
              (for [requirement matching
                    :let [id (:event/id observation)
                          rid (:requirement/id requirement)
                          point (:observed observation)
                          retrieved? (= :retrieved (:result observation))]]
                (cond
                  (not= (:audience requirement) (:audience observation))
                  {:event/id id :requirement/id rid :kind :excluded :reason :audience-mismatch}

                  (and retrieved? (not= (:artifact/root requirement) (:content-root observation)))
                  {:event/id id :requirement/id rid :kind :excluded :reason :content-mismatch}

                  (not (some #{point} (required-points effective requirement)))
                  {:event/id id :requirement/id rid :kind :excluded :reason :unrequired-point}

                  (> (:admitted observation) cutoff)
                  {:event/id id :requirement/id rid :kind :late}

                  :else
                  {:event/id id :requirement/id rid :kind :counted}))))]
      (assoc decision :observation observation))))

(defn- supply-decisions [input requirements]
  (let [cutoff (:cutoff input)
        by-id (into {} (map (juxt :requirement/id identity)) requirements)]
    (for [supply (sort-by (comp ord :event/id) (distinct (or (:supplies input) [])))]
      (let [id (:event/id supply)
            rid (:requirement/id supply)
            requirement (get by-id rid)]
        (cond
          (nil? requirement)
          {:event/id id :requirement/id rid :kind :excluded :reason :unknown-requirement
           :supply supply}

          (not= (:artifact/root requirement) (:artifact/root supply))
          {:event/id id :requirement/id rid :kind :excluded
           :reason :requirement-root-mismatch :supply supply}

          (> (:admitted supply) cutoff)
          {:event/id id :requirement/id rid :kind :late :supply supply}

          :else
          {:event/id id :requirement/id rid :kind :counted :supply supply})))))

;; ---------------------------------------------------------------------------
;; Point and requirement evaluation

(defn- dependency-true? [observation dependency]
  (true? (get (:dependencies-checked observation) dependency)))

(defn- success? [requirement observation]
  (and (= :retrieved (:result observation))
       (every? #(dependency-true? observation %) (:dependencies requirement))))

(defn- evaluate-point
  "Point outcome from counted observations at one required point. Returns the
   status with evidence (success ids), contrary (denial ids) and the dependency
   roots missing from retrieved observations when the point is unknown."
  [requirement counted point]
  (let [at-point (filter #(= point (:observed %)) counted)
        successes (filter #(success? requirement %) at-point)
        denials (filter #(= :denied (:result %)) at-point)
        status (cond
                 (and (seq successes) (seq denials)) :conflict
                 (seq successes) :satisfied
                 (seq denials) :unmet
                 :else :unknown)
        missing (when (= :unknown status)
                  (sorted-vec
                   (distinct
                    (for [observation at-point
                          :when (= :retrieved (:result observation))
                          dependency (:dependencies requirement)
                          :when (not (dependency-true? observation dependency))]
                      dependency))))]
    {:point point
     :status status
     :evidence (sorted-vec (map :event/id successes))
     :contrary (sorted-vec (map :event/id denials))
     :missing-dependencies (or missing [])}))

(defn- evaluate-independence [requirement origins supplies]
  (let [independence (:independence requirement)]
    (if (nil? independence)
      {:status :not-required}
      (let [admitted (sorted-vec (filter origins (distinct (map :origin supplies))))
            status (if (>= (count admitted) (:min-origins independence))
                     :satisfied
                     :unknown)]
        {:status status
         :min-origins (:min-origins independence)
         :origins admitted}))))

(defn- evaluate-requirement
  [effective origins requirement counted supplies]
  (let [points (mapv #(evaluate-point requirement counted %)
                     (required-points effective requirement))
        independence (evaluate-independence requirement origins supplies)
        status (conjunction (remove #{:not-required}
                                    (concat (map :status points)
                                            [(:status independence)])))
        missing (sorted-vec (distinct (mapcat :missing-dependencies points)))]
    {:requirement/id (:requirement/id requirement)
     :status status
     :points (mapv #(select-keys % [:point :status :evidence :contrary]) points)
     :independence independence
     :missing-dependencies missing}))

;; ---------------------------------------------------------------------------
;; Records

(defn- observation-record [observation]
  (-> observation
      (select-keys [:event/id :observer :audience :artifact/root :observed :admitted
                    :result :content-root :contributor :dependencies-checked])
      drop-nil-values
      (update :dependencies-checked #(or % {}))))

(defn- supply-record [supply]
  (-> supply
      (select-keys [:event/id :requirement/id :contributor :artifact/root :origin
                    :admitted :provenance])
      drop-nil-values))

;; ---------------------------------------------------------------------------
;; Assessment

(defn assess
  "Assess validated input at its effective time and evidence cutoff. Pure and
   deterministic: input ordering does not change the result or the root."
  [input]
  (let [effective (normalize-effective (:effective input))
        effective-scope (:effective input)
        cutoff (:cutoff input)
        origins (origins-of input)
        requirements (->> (:requirements input)
                          (map normalize-requirement)
                          (sort-by (comp ord :requirement/id))
                          vec)
        decisions (concat (observation-decisions input requirements)
                          (supply-decisions input requirements))
        counted (filter #(= :counted (:kind %)) decisions)
        counted-observations-for
        (fn [rid]
          (vec (distinct (for [d counted
                               :when (and (:observation d) (= rid (:requirement/id d)))]
                           (:observation d)))))
        counted-supplies-for
        (fn [rid]
          (vec (for [d counted
                     :when (and (:supply d) (= rid (:requirement/id d)))]
                 (:supply d))))
        results (vec (for [requirement requirements]
                       (let [rid (:requirement/id requirement)]
                         (evaluate-requirement effective-scope origins requirement
                                               (counted-observations-for rid)
                                               (counted-supplies-for rid)))))
        statuses (map :status results)
        status (conjunction statuses)
        satisfied-count (count (filter #(= :satisfied %) statuses))
        gaps (vec (for [result results
                        :when (not= :satisfied (:status result))]
                    {:requirement/id (:requirement/id result)
                     :status (:status result)
                     :missing-dependencies (:missing-dependencies result)
                     :independence-status (get-in result [:independence :status])}))
        excluded (sort-by (juxt (comp ord :event/id) (comp ord :requirement/id)
                                (comp ord :reason))
                          (for [d decisions
                                :when (= :excluded (:kind d))]
                            (cond-> {:event/id (:event/id d) :reason (:reason d)}
                              (:requirement/id d) (assoc :requirement/id (:requirement/id d)))))
        late (sorted-vec (distinct (for [d decisions :when (= :late (:kind d))]
                                     (:event/id d))))
        counted-evidence (vals (into {} (for [d counted]
                                          [(:event/id d)
                                           (if (:observation d)
                                             (observation-record (:observation d))
                                             (supply-record (:supply d)))])))
        suppliers (into {}
                        (for [requirement requirements
                              :let [rid (:requirement/id requirement)]]
                          [rid (vec (sort-by (comp ord :event/id)
                                             (for [supply (counted-supplies-for rid)]
                                               {:contributor (:contributor supply)
                                                :origin (:origin supply)
                                                :event/id (:event/id supply)})))]))
        rcc (if-let [given (:rcc input)]
              given
              {:status :absent})
        complete? (boolean
                   (and (= :satisfied status)
                        (or (not (contains? input :rcc))
                            (nil? (:rcc input))
                            (= :complete (:status rcc)))))
        body {:schema-version assessment-schema-version
              :question/id (:question/id input)
              :effective effective
              :cutoff cutoff
              :policy {:admitted-origins (sorted-vec origins)}
              :status status
              :coverage {:satisfied satisfied-count :total (count results)}
              :requirements (mapv #(dissoc % :missing-dependencies) results)
              :gaps gaps
              :excluded (vec excluded)
              :late late
              :suppliers suppliers
              :evidence (vec (sort-by (comp ord :event/id) counted-evidence))
              :rcc rcc
              :complete? complete?}]
    (assoc body :assessment/root
           (canonical/domain-hash assessment-domain body))))

(defn assess-input
  "Validate then assess. Returns the assessment, or {:ok? false :errors [...]}."
  [input]
  (let [validation (validate-input input)]
    (if (:ok? validation)
      (assess input)
      {:ok? false :errors (:errors validation)})))

(defn- status-by-requirement [assessment]
  (into {} (map (juxt :requirement/id :status)) (:requirements assessment)))

(defn compare-contribution
  "Compare admitted evidence with and without one contributor's contribution.
   Time, cutoff, policy and requirements are held fixed. The before view drops
   the contributor's supplies, observations they carry, and observations of
   artifact roots supplied only by that contributor."
  [input contributor]
  (let [validation (validate-input input)]
    (if-not (:ok? validation)
      {:ok? false :errors (:errors validation)}
      (let [supplies (or (:supplies input) [])
            roots-by-supplier (group-by :artifact/root supplies)
            contributor-only-roots
            (set (for [[root root-supplies] roots-by-supplier
                       :when (every? #(= contributor (:contributor %)) root-supplies)]
                   root))
            before-input (-> input
                             (assoc :supplies (vec (remove #(= contributor (:contributor %))
                                                           supplies)))
                             (assoc :observations
                                    (vec (remove (fn [observation]
                                                   (or (= contributor (:contributor observation))
                                                       (contains? contributor-only-roots
                                                                  (:artifact/root observation))))
                                                 (or (:observations input) [])))))
            after (assess input)
            before (assess before-input)
            before-status (status-by-requirement before)
            after-status (status-by-requirement after)
            ids (sorted-vec (keys after-status))]
        {:before before
         :after after
         :newly-satisfied (filterv #(and (= :satisfied (after-status %))
                                         (not= :satisfied (before-status %)))
                                   ids)
         :reopened (filterv #(and (= :satisfied (before-status %))
                                  (not= :satisfied (after-status %)))
                            ids)
         :still-unresolved (filterv #(not= :satisfied (after-status %)) ids)}))))

;; ---------------------------------------------------------------------------
;; Artifact registration

(defn register-artifact
  "Content-addressed, idempotent registration in a plain map root -> value.
   Returns {:ok? true :root r :store s' :created? bool}, or {:ok? false :error kw}."
  [store value declared-root]
  (try
    (let [root (canonical/domain-hash artifact-domain value)]
      (cond
        (and (some? declared-root) (not= declared-root root))
        {:ok? false :error :root-mismatch}

        (contains? store root)
        (if (= value (get store root))
          {:ok? true :root root :store store :created? false}
          {:ok? false :error :store-conflict})

        :else
        {:ok? true :root root :store (assoc store root value) :created? true}))
    (catch Exception _
      {:ok? false :error :non-canonical-artifact})))

;; ---------------------------------------------------------------------------
;; Text rendering

(defn- effective-text [effective]
  (if (contains? effective :time)
    (str "time " (:time effective))
    (let [[start end] (:window effective)]
      (str "[" start "," end ")"))))

(defn render-text
  "Deterministic plain-text rendering of an assessment. Same facts as the EDN."
  [assessment]
  (let [rcc (:rcc assessment)
        lines
        (concat
         [(str "availability " (ord (:question/id assessment))
               " cutoff " (:cutoff assessment)
               " effective " (effective-text (:effective assessment))
               " status " (name (:status assessment)))]
         (mapcat
          (fn [requirement]
            (concat
             [(str "requirement " (ord (:requirement/id requirement))
                   " " (name (:status requirement)))]
             (for [point (:points requirement)]
               (str "  point " (:point point) " " (name (:status point))
                    " evidence " (ord (:evidence point))
                    " contrary " (ord (:contrary point))))
             (let [independence (:independence requirement)]
               (if (= :not-required (:status independence))
                 []
                 [(str "  independence " (name (:status independence))
                       " min-origins " (:min-origins independence)
                       " origins " (ord (:origins independence)))]))))
          (:requirements assessment))
         [(str "coverage " (get-in assessment [:coverage :satisfied])
               "/" (get-in assessment [:coverage :total]))]
         (for [gap (:gaps assessment)]
           (str "gap " (ord (:requirement/id gap)) " " (name (:status gap))
                " missing-dependencies " (ord (:missing-dependencies gap))
                " independence " (name (:independence-status gap))))
         (for [supplier (mapcat (fn [[rid entries]]
                                  (map #(assoc % :requirement/id rid) entries))
                                (sort-by (comp ord key) (:suppliers assessment)))]
           (str "supplier " (ord (:requirement/id supplier))
                " " (ord (:contributor supplier))
                " origin " (ord (:origin supplier))
                " " (ord (:event/id supplier))))
         (for [excluded (:excluded assessment)]
           (str "excluded " (ord (:event/id excluded))
                " " (name (:reason excluded))
                (when-let [rid (:requirement/id excluded)]
                  (str " requirement " (ord rid)))))
         (for [event-id (:late assessment)]
           (str "late " (ord event-id)))
         [(str "rcc " (ord (:status rcc)))
          (str "complete? " (:complete? assessment))
          (str "root " (:assessment/root assessment))])]
    (str (str/join "\n" lines) "\n")))
