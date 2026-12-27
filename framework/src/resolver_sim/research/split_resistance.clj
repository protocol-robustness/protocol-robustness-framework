(ns resolver-sim.research.split-resistance
  "Pure integer check for split resistance under largest-remainder allocation
   (availability spec section 7, example 02).

   `allocate` distributes an integer total over weights by largest remainder.
   Ties in the fractional remainder go to the lower index. Weights and total are
   exact integers; invalid input returns `{:ok? false :errors [...]}` and never
   throws.

   `split-resistance-check` compares three allocations of the same total:
   - base: the original weights;
   - merged: the weights after splitting identity `:index` into `:parts`,
     rounded as separate identities, with the split identity's shares then
     summed;
   - protected: the original weights with the split identity's parts summed
     before rounding (so it equals base for every valid input).

   A counterexample is the first identity whose merged share exceeds its base
   share. `:resistant?` holds when there is no counterexample and no unsplit
   identity changes. Under conservation a gain implies some loss, so this is
   equivalent to merged = base. `:conserved?` requires base, protected and merged
   to each sum to the total. `:protected-equals-base?` compares the protected
   and base allocations.

   `investigation-status` reports completion and the hypothesis. The
   investigation is complete when the result is valid, conserved and
   protected = base. The hypothesis is refuted when a counterexample exists,
   supported when complete with no counterexample, and inconclusive otherwise.
   Conservation alone never certifies split resistance.

   The finding root is the domain hash of the result body without
   `:finding/root`, with nil values omitted. The body contains only integers,
   keywords, vectors, maps and booleans. This namespace performs no transport,
   storage, reward or settlement work, and is not wired into research
   completion (RCC)."
  (:require [resolver-sim.hash.canonical :as canonical]))

(def schema-version "research-split-resistance.v1")
(def ^:private finding-domain "PRF_RESEARCH_SPLIT_RESISTANCE_V1")

;; ---------------------------------------------------------------------------
;; Allocation

(defn- largest-remainder
  "Shares of `total` over `weights` (already validated). Each identity gets
   floor(total * w / sum); the leftover units go to the largest fractional
   remainders, ties to the lower index."
  [total weights]
  (let [s (reduce + weights)
        products (mapv #(*' total %) weights)
        base (mapv #(quot % s) products)
        remainders (mapv #(rem % s) products)
        left (- total (reduce + base))
        winners (set (take left (sort-by (fn [i] [(- (remainders i)) i])
                                         (range (count weights)))))]
    (vec (map-indexed (fn [i q] (if (contains? winners i) (inc q) q)) base))))

(defn- weight-errors [weights]
  (cond
    (not (sequential? weights)) [:weights/not-sequential]
    (empty? weights) [:weights/empty]
    (not-every? integer? weights) [:weights/non-integer]
    (some neg? weights) [:weights/negative]
    (zero? (reduce + weights)) [:weights/zero-sum]
    :else []))

(defn allocate
  "Largest-remainder allocation of integer `total` over integer `weights`.
   Zero weights are allowed; the weights must sum to a positive value.
   Returns `{:ok? true :shares [...]}` or `{:ok? false :errors [...]}`."
  [total weights]
  (let [errors (into (if (and (integer? total) (pos? total))
                       []
                       [:total/not-positive-integer])
                     (weight-errors weights))]
    (if (seq errors)
      {:ok? false :errors errors}
      {:ok? true :shares (largest-remainder total (vec weights))})))

;; ---------------------------------------------------------------------------
;; Split check

(defn- split-errors [weights split]
  (let [{:keys [index parts]} split]
    (cond
      (not (map? split)) [:split/not-a-map]
      (not (and (integer? index) (<= 0 index) (< index (count weights))))
      [:split/index-out-of-range]
      (not (sequential? parts)) [:split/parts-not-sequential]
      (< (count parts) 2) [:split/too-few-parts]
      (not-every? integer? parts) [:split/non-integer-part]
      (some #(not (pos? %)) parts) [:split/non-positive-part]
      (not= (reduce + parts) (nth weights index)) [:split/parts-sum-mismatch]
      :else [])))

(defn- positive-weight-errors [weights]
  (if (some zero? weights) [:weights/zero] []))

(defn- finding-root [body]
  (canonical/domain-hash finding-domain (into {} (remove (comp nil? val)) body)))

(defn- check-body
  [total weights {:keys [index parts]}]
  (let [k (count parts)
        split-weights (vec (concat (subvec weights 0 index) parts
                                   (subvec weights (inc index))))
        split-shares (largest-remainder total split-weights)
        merged (vec (concat (subvec split-shares 0 index)
                            [(reduce + (subvec split-shares index (+ index k)))]
                            (subvec split-shares (+ index k))))
        base (largest-remainder total weights)
        aggregated (assoc weights index (reduce + parts))
        protected (largest-remainder total aggregated)
        conserved? (and (= total (reduce + base))
                        (= total (reduce + protected))
                        (= total (reduce + merged)))
        gains (vec (for [i (range (count base))
                         :when (> (merged i) (base i))]
                     {:identity i :base (base i) :merged (merged i)
                      :gain (- (merged i) (base i))}))
        unsplit-shifts (vec (for [i (range (count base))
                                  :when (and (not= i index)
                                             (not= (merged i) (base i)))]
                              {:identity i :base (base i) :merged (merged i)
                               :delta (- (merged i) (base i))}))
        counterexample (first gains)]
    {:ok? true
     :schema-version schema-version
     :input {:total total :weights (vec weights)
             :split {:index index :parts (vec parts)}}
     :base base
     :split-shares split-shares
     :merged merged
     :protected protected
     :counterexample counterexample
     :unsplit-shifts unsplit-shifts
     :protected-equals-base? (= protected base)
     :conserved? conserved?
     :resistant? (and (nil? counterexample) (empty? unsplit-shifts))}))

(defn split-resistance-check
  "Evaluate `{:total T :weights [...] :split {:index i :parts [...]}}`.
   Returns the result map with `:finding/root`, or `{:ok? false :errors [...]}`
   for invalid input."
  [input]
  (if-not (map? input)
    {:ok? false :errors [:input/not-a-map]}
    (let [{:keys [total weights split]} input
          errors (into [] (concat
                           (when-not (and (integer? total) (pos? total))
                             [:total/not-positive-integer])
                           (weight-errors weights)))
          errors (if (seq errors)
                   errors
                   (into (vec (positive-weight-errors weights))
                         (split-errors weights split)))]
      (if (seq errors)
        {:ok? false :errors errors}
        (let [body (check-body total (vec weights) split)]
          (assoc body :finding/root (finding-root body)))))))

(defn investigation-status
  "Return `{:complete? bool :hypothesis :refuted|:supported|:inconclusive}`.
   Complete when the result is valid, every allocation conserves the total and
   the protected allocation equals base. A counterexample refutes the hypothesis
   even when the result is not complete. Supported means complete with no
   counterexample."
  [result]
  (let [complete? (boolean (and (:ok? result)
                                (:conserved? result)
                                (:protected-equals-base? result)))
        refuted? (some? (:counterexample result))]
    {:complete? complete?
     :hypothesis (cond
                   refuted? :refuted
                   (and complete? (not refuted?)) :supported
                   :else :inconclusive)}))
