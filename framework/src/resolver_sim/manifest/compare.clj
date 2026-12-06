(ns resolver-sim.manifest.compare
  "Semantic comparison of two PRF Manifest V1 definitions."
  (:require [resolver-sim.manifest.definition :as definition]
            [resolver-sim.manifest.requirement-mapping :as requirement-mapping]
            [resolver-sim.manifest.validation :as validation]))

(defn- reference-index [manifest]
  (into {} (map (fn [{:keys [ref/role ref/id ref/schema ref/root]}]
                  [[role id schema] root]))
        (:manifest/refs manifest)))

(defn- dependency-index [resolution]
  (into {} (map (fn [{:keys [ref/role ref/id ref/schema ref/root]}]
                  [[role id schema] root]))
        (:resolved-references resolution)))

(defn- resolution-matches-manifest? [manifest resolution]
  (let [direct (reference-index manifest)
        closure (when (map? resolution) (dependency-index resolution))]
    (and (:valid? resolution)
         (= (:manifest/root manifest) (:manifest/root resolution))
         (every? (fn [[identity root]] (= root (get closure identity)))
                 direct))))

(defn- affected-requirements [changed-refs]
  (->> changed-refs
       (map (fn [{:keys [reference]}]
              (case (first reference)
                :invariant-policy :invariants
                :economic-policy :economic-behavior
                :authority-policy :authority
                :outcome-policy :success-criteria
                :acceptance-policy :acceptance
                :evidence-policy :evidence
                :benchmark :examinations
                :environment :execution-environment
                :requirement-mapping :external-requirements
                :capability :implementation-capabilities
                :use-case :application-scope
                :composition :composition
                :concept-catalogue :concepts
                :concept :concepts
                :manifest :nested-manifests
                :manifest-scope)))
       distinct
       (sort-by str)
       vec))

(defn- compare-indexes [left right]
  (let [left-keys (set (keys left))
        right-keys (set (keys right))]
    {:added (vec (for [key (sort-by pr-str (remove left-keys right-keys))]
                   {:reference key :root (get right key)}))
     :removed (vec (for [key (sort-by pr-str (remove right-keys left-keys))]
                     {:reference key :root (get left key)}))
     :changed (vec (for [key (sort-by pr-str (filter right-keys left-keys))
                         :when (not= (get left key) (get right key))]
                     {:reference key :baseline-root (get left key)
                      :candidate-root (get right key)}))}))

(defn- mapped-requirements [manifest artifacts]
  (let [references (filter #(= :requirement-mapping (:ref/role %))
                           (:manifest/refs manifest))]
    (reduce
     (fn [result reference]
       (let [key [(:ref/role reference) (:ref/id reference)
                  (:ref/schema reference) (:ref/root reference)]
             mapping (get artifacts key)]
         (when-not mapping
           (throw (ex-info "Requirement-mapping artifact is missing for comparison"
                           {:reference reference})))
         (let [_ (requirement-mapping/resolve-mapping mapping reference)
               source (:requirement-mapping/source mapping)
               mapping-id (:requirement-mapping/id mapping)]
           (reduce (fn [requirements entry]
                     (let [requirement-id (:requirement/id entry)
                           key [mapping-id requirement-id]
                           value {:mapping/id mapping-id
                                  :mapping/issuer (:requirement-mapping/issuer mapping)
                                  :source/id (:source/id source)
                                  :source/version (:source/version source)
                                  :source/root (:source/root source)
                                  :requirement/id requirement-id
                                  :requirement/locator (:requirement/locator entry)
                                  :requirement/text (:requirement/text entry)
                                  :requirement/refs (:requirement/refs entry)}]
                       (when (contains? requirements key)
                         (throw (ex-info "Duplicate external requirement identity"
                                         {:identity key})))
                       (assoc requirements key value)))
                   result (:requirement-mapping/requirements mapping)))))
     {} references)))

(defn- compare-requirement-mappings
  [baseline candidate baseline-artifacts candidate-artifacts]
  (let [baseline-has-mappings? (some #(= :requirement-mapping (:ref/role %))
                                     (:manifest/refs baseline))
        candidate-has-mappings? (some #(= :requirement-mapping (:ref/role %))
                                      (:manifest/refs candidate))]
    (cond
      (and (nil? baseline-artifacts) (nil? candidate-artifacts))
      {:status (if (or baseline-has-mappings? candidate-has-mappings?)
                 :not-supplied :not-applicable)
       :valid? true :added [] :removed [] :changed [] :affected-ids []}

      (or (nil? baseline-artifacts) (nil? candidate-artifacts))
      {:status :invalid :valid? false :added [] :removed [] :changed []
       :affected-ids [] :error :manifest/both-mapping-artifact-sets-required}

      :else
      (try
        (let [left (mapped-requirements baseline baseline-artifacts)
              right (mapped-requirements candidate candidate-artifacts)
              diff (compare-indexes left right)
              changes (into []
                            (concat
                             (map #(assoc % :status :added
                                          :requirement/id (second (:reference %)))
                                  (:added diff))
                             (map #(assoc % :status :removed
                                          :requirement/id (second (:reference %)))
                                  (:removed diff))
                             (map #(assoc % :status :changed
                                          :requirement/id (second (:reference %)))
                                  (:changed diff))))]
          {:status :compared :valid? true
           :added (:added diff) :removed (:removed diff) :changed (:changed diff)
           :affected-ids (->> changes (map :requirement/id) distinct sort vec)
           :changes changes})
        (catch Exception error
          {:status :invalid :valid? false :added [] :removed [] :changed []
           :affected-ids [] :error :manifest/requirement-mapping-comparison-failed
           :detail (.getMessage error)})))))

(defn compare-manifests
  "Compare two manifests by identity-bearing fields and exact reference roots.
   A changed manifest always requires reassessment; prior acceptance does not
   transfer to a successor root."
  ([baseline candidate]
   (compare-manifests baseline candidate nil nil))
  ([baseline candidate baseline-resolution candidate-resolution]
   (compare-manifests baseline candidate baseline-resolution candidate-resolution
                      nil nil))
  ([baseline candidate baseline-resolution candidate-resolution
    baseline-mapping-artifacts candidate-mapping-artifacts]
   (let [baseline-check (validation/validate-manifest baseline)
         candidate-check (validation/validate-manifest candidate)
         left (reference-index baseline)
         right (reference-index candidate)
         direct-diff (compare-indexes left right)
         resolution-supplied? (or baseline-resolution candidate-resolution)
         resolved? (and (resolution-matches-manifest? baseline baseline-resolution)
                        (resolution-matches-manifest? candidate candidate-resolution))
         dependency-diff (when resolved?
                           (compare-indexes (dependency-index baseline-resolution)
                                            (dependency-index candidate-resolution)))
         dependency-diff (or dependency-diff {:added [] :removed [] :changed []})
         mapping-comparison (compare-requirement-mappings
                             baseline candidate baseline-mapping-artifacts
                             candidate-mapping-artifacts)
         changed-mapped-reqs? (seq (:affected-ids mapping-comparison))
         affected (cond-> (affected-requirements
                           (concat (:added direct-diff)
                                   (:removed direct-diff)
                                   (:changed direct-diff)
                                   (:added dependency-diff)
                                   (:removed dependency-diff)
                                   (:changed dependency-diff)))
                    changed-mapped-reqs?
                    (conj :external-requirements)
                    true (->> distinct (sort-by str) vec))
         semantic-fields [:manifest/id :manifest/version :manifest/profile]
         field-changes (into {} (keep (fn [key]
                                        (when (not= (get baseline key) (get candidate key))
                                          [key {:baseline (get baseline key)
                                                :candidate (get candidate key)}]))
                                      semantic-fields))
         roots-differ? (not= (or (:manifest/root baseline)
                                 (when (:valid? baseline-check)
                                   (definition/manifest-root baseline)))
                             (or (:manifest/root candidate)
                                 (when (:valid? candidate-check)
                                   (definition/manifest-root candidate))))
         dependency-changed? (some seq (vals dependency-diff))]
     {:valid? (and (:valid? baseline-check) (:valid? candidate-check)
                   (or (not resolution-supplied?) resolved?)
                   (:valid? mapping-comparison))
      :baseline {:id (:manifest/id baseline) :root (:root baseline-check)
                 :valid? (:valid? baseline-check)}
      :candidate {:id (:manifest/id candidate) :root (:root candidate-check)
                  :valid? (:valid? candidate-check)}
      :field-changes field-changes
      :references direct-diff
      :resolved-dependencies {:status (cond resolved? :compared
                                            resolution-supplied? :invalid
                                            :else :not-supplied)
                              :added (:added dependency-diff)
                              :removed (:removed dependency-diff)
                              :changed (:changed dependency-diff)}
      :affected-requirements affected
      :external-requirements mapping-comparison
      :equivalent? (and (:valid? baseline-check) (:valid? candidate-check)
                        (not roots-differ?)
                        (not dependency-changed?))
      :reassessment-required? (or roots-differ?
                                  dependency-changed?
                                  (not (:valid? baseline-check))
                                  (not (:valid? candidate-check)))
      :acceptance-transfers? false})))
