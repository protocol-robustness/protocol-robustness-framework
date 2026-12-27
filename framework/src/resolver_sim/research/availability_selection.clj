(ns resolver-sim.research.availability-selection
  "Pure candidate selection over research availability checks.

   Each candidate carries one integer measure in the question's declared unit and
   a non-empty list of mandatory checks. Candidate status follows the mandatory
   conjunction rule: any :unmet check excludes the candidate (a verified
   failure); otherwise any :conflict or :unknown check leaves it :pending (a
   conflict is not a verified failure); otherwise it is :eligible. Per-check
   statuses and reasons are retained in the output.

   Ranking requires a declared preference, {:minimise :value} or
   {:maximise :value}. The preferred candidate is the best :eligible candidate
   by that rule. Ties on the measure break on ascending :candidate/id (keyword
   order). Pending and excluded candidates are never preferred.

   Inputs and outputs are plain EDN maps. Validation never throws. The
   selection root is a domain hash over the output without :selection/root.
   Candidates are sorted by id and checks by check id, so input order changes
   neither the output nor the root. No clocks, randomness, paths, sets or
   doubles enter hashed data."
  (:require [clojure.string :as str]
            [resolver-sim.hash.canonical :as canonical]))

(def input-schema-version "research-candidate-selection-input.v1")
(def output-schema-version "research-candidate-selection.v1")
(def ^:private selection-domain "PRF_RESEARCH_CANDIDATE_SELECTION_V1")
(def ^:private check-statuses #{:satisfied :unmet :unknown :conflict})

;; ---------------------------------------------------------------------------
;; Validation

(defn- nonblank-string? [x]
  (and (string? x) (not (str/blank? x))))

(defn- preference-direction
  "Direction keyword of a well-formed preference, or nil."
  [preference]
  (when (and (map? preference)
             (= 1 (count preference))
             (= :value (val (first preference)))
             (contains? #{:minimise :maximise} (key (first preference))))
    (key (first preference))))

(defn- preference-errors [preference]
  (cond
    (nil? preference) []
    (not (map? preference)) [:preference-malformed]
    (nil? (preference-direction preference)) [:preference-unsupported]
    :else []))

(defn- measure-errors [measure unit]
  (cond
    (not (map? measure)) [:measure-malformed]
    (not (integer? (:value measure))) [:value-not-integer]
    (not (string? (:unit measure))) [:measure-malformed]
    (not= unit (:unit measure)) [:incompatible-measure]
    :else []))

(defn- check-errors [checks]
  (cond
    (or (nil? checks) (and (sequential? checks) (empty? checks))) [:no-checks]
    (not (sequential? checks)) [:checks-malformed]
    :else
    (let [ids (keep #(when (and (map? %) (keyword? (:check/id %))) (:check/id %))
                    checks)]
      (vec (distinct
            (concat
             (keep (fn [check]
                     (cond
                       (not (map? check)) :check-malformed
                       (not (keyword? (:check/id check))) :check-malformed
                       (not (contains? check-statuses (:status check))) :unknown-status
                       :else nil))
                   checks)
             (when (not= (count ids) (count (distinct ids)))
               [:duplicate-check-id])))))))

(defn- candidate-errors [unit candidate]
  (cond
    (not (map? candidate)) [:candidate-malformed]
    (not (keyword? (:candidate/id candidate))) [:candidate-id-malformed]
    :else (vec (distinct (concat (measure-errors (:measure candidate) unit)
                                 (check-errors (:checks candidate)))))))

(defn- duplicate-ids? [candidates]
  (let [ids (keep #(when (map? %) (:candidate/id %)) candidates)]
    (not= (count ids) (count (distinct ids)))))

(defn validate-input
  "Validate a research-candidate-selection-input.v1 map. Never throws.
   Returns {:ok? bool :errors [keyword ...]} with sorted, distinct error names."
  [input]
  (try
    (if-not (map? input)
      {:ok? false :errors [:input-malformed]}
      (let [unit (:unit input)
            candidates (:candidates input)
            candidate-level
            (cond
              (or (nil? candidates) (and (sequential? candidates) (empty? candidates)))
              [:no-candidates]

              (not (sequential? candidates))
              [:candidates-malformed]

              :else
              (concat (mapcat #(candidate-errors unit %) candidates)
                      (when (duplicate-ids? candidates)
                        [:duplicate-candidate-id])))
            errors (vec (sort (distinct
                               (concat
                                (when-not (= input-schema-version (:schema-version input))
                                  [:unsupported-schema])
                                (when-not (keyword? (:question/id input))
                                  [:question-id-malformed])
                                (when-not (nonblank-string? unit)
                                  [:unit-malformed])
                                (preference-errors (:preference input))
                                candidate-level))))]
        {:ok? (empty? errors) :errors errors}))
    (catch Exception _
      {:ok? false :errors [:input-malformed]})))

;; ---------------------------------------------------------------------------
;; Selection

(defn- candidate-status
  "Mandatory conjunction: unmet excludes; conflict or unknown is pending;
   otherwise eligible. Callers guarantee a non-empty status list."
  [statuses]
  (cond
    (some #{:unmet} statuses) :excluded
    (some #{:conflict :unknown} statuses) :pending
    :else :eligible))

(defn- evaluate-candidate [candidate]
  (let [checks (vec (sort-by :check/id
                             (for [check (:checks candidate)]
                               {:check/id (:check/id check) :status (:status check)})))]
    {:candidate/id (:candidate/id candidate)
     :status (candidate-status (map :status checks))
     :measure {:value (get-in candidate [:measure :value])
               :unit (get-in candidate [:measure :unit])}
     :checks checks
     :reasons (vec (for [check checks
                         :when (not= :satisfied (:status check))]
                     {:check/id (:check/id check) :reason (:status check)}))}))

(defn- choose-preferred
  "Best eligible candidate by the declared direction, ties on ascending id."
  [direction candidates]
  (let [sign (if (= :maximise direction) - identity)]
    (->> candidates
         (filter #(= :eligible (:status %)))
         (sort-by (juxt #(sign (get-in % [:measure :value])) :candidate/id))
         first
         :candidate/id)))

(defn- ranking-name [direction]
  (case direction
    :minimise :minimise-value
    :maximise :maximise-value
    :unavailable))

(defn- selection-root [body]
  (canonical/domain-hash selection-domain body))

(defn select-candidates
  "Validate then select. Returns the research-candidate-selection.v1 map, or
   {:ok? false :errors [...]} for invalid input. Never throws."
  [input]
  (try
    (let [validation (validate-input input)]
      (if-not (:ok? validation)
        {:ok? false :errors (:errors validation)}
        (let [direction (preference-direction (:preference input))
              candidates (vec (map evaluate-candidate
                                   (sort-by :candidate/id compare (:candidates input))))
              body {:schema-version output-schema-version
                    :question/id (:question/id input)
                    :unit (:unit input)
                    :candidates candidates
                    :preferred (when direction (choose-preferred direction candidates))
                    :ranking (ranking-name direction)}]
          (assoc body :selection/root (selection-root body)))))
    (catch Exception _
      {:ok? false :errors [:input-malformed]})))

;; ---------------------------------------------------------------------------
;; Comparison

(defn- selection-errors [selection]
  (cond
    (not (map? selection)) [:selection-malformed]
    (not= output-schema-version (:schema-version selection)) [:unsupported-schema]
    (not (string? (:selection/root selection))) [:selection-malformed]
    (not= (:selection/root selection)
          (selection-root (dissoc selection :selection/root))) [:root-mismatch]
    :else []))

(defn- candidates-by-id [selection]
  (into {} (map (juxt :candidate/id identity)) (:candidates selection)))

(defn compare-selections
  "Compare two selections of the same question and unit. Returns the change
   summary, or {:ok? false :errors [...]} when either input is not a valid
   selection or the two are not comparable. Never throws."
  [before after]
  (try
    (let [structural (vec (sort (distinct (concat (selection-errors before)
                                                  (selection-errors after)))))
          errors (if (seq structural)
                   structural
                   (vec (sort (distinct
                               (concat
                                (when-not (= (:question/id before) (:question/id after))
                                  [:question-mismatch])
                                (when-not (= (:unit before) (:unit after))
                                  [:unit-mismatch])
                                (when-not (= (:ranking before) (:ranking after))
                                  [:ranking-mismatch])
                                (when-not (= (set (keys (candidates-by-id before)))
                                             (set (keys (candidates-by-id after))))
                                  [:candidate-set-mismatch]))))))]
      (if (seq errors)
        {:ok? false :errors errors}
        (let [before-by-id (candidates-by-id before)
              after-by-id (candidates-by-id after)
              ids (sort (keys before-by-id))
              changed (into (sorted-map)
                            (for [id ids
                                  :let [from (:status (before-by-id id))
                                        to (:status (after-by-id id))]
                                  :when (not= from to)]
                              [id [from to]]))]
          {:changed-status changed
           :newly-eligible (vec (for [[id [_ to]] changed :when (= :eligible to)] id))
           :newly-excluded (vec (for [[id [_ to]] changed :when (= :excluded to)] id))
           :still-pending (vec (for [id ids
                                     :when (and (= :pending (:status (before-by-id id)))
                                                (= :pending (:status (after-by-id id))))]
                                 id))
           :preferred-changed? (not= (:preferred before) (:preferred after))
           :preferred {:before (:preferred before) :after (:preferred after)}})))
    (catch Exception _
      {:ok? false :errors [:selection-malformed]})))

;; ---------------------------------------------------------------------------
;; Text rendering

(defn- check-text [checks]
  (str/join "," (for [check checks]
                  (str (name (:check/id check)) ":" (name (:status check))))))

(defn- reason-text [reasons]
  (if (empty? reasons)
    "none"
    (str/join "," (for [reason reasons]
                    (str (name (:check/id reason)) ":" (name (:reason reason)))))))

(defn render-text
  "Deterministic plain-text rendering: one line per candidate, then a preferred
   line. Same facts as the selection map."
  [selection]
  (let [lines
        (concat
         (for [candidate (:candidates selection)]
           (str "candidate " (pr-str (:candidate/id candidate))
                " " (name (:status candidate))
                " measure " (get-in candidate [:measure :value])
                " " (get-in candidate [:measure :unit])
                " checks " (check-text (:checks candidate))
                " reasons " (reason-text (:reasons candidate))))
         [(str "preferred " (if-let [preferred (:preferred selection)]
                              (pr-str preferred)
                              "none")
               " ranking " (name (:ranking selection)))])]
    (str (str/join "\n" lines) "\n")))
