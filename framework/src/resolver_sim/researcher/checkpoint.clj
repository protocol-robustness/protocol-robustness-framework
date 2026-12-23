(ns resolver-sim.researcher.checkpoint
  "Minimal signed repository checkpoints and observed conflicting histories
   (spec 9.2).

   A checkpoint binds a repository identity (raw Ed25519 public key, hex) to
   its append-only log heads and its declared lineage heads at one sequence
   number. Signing uses the existing Ed25519 facility; the signed bytes are
   the UTF-8 bytes of the checkpoint root.

   `detect-conflicts` reports OBSERVED conflicting histories only:
     :same-seq                         two validly signed roots at one seq
     :non-extending                    seq n does not extend the held seq n-1
     :heads-regress                    a log head shrank or changed without growing
     :lineage-head-without-supersession a lineage head changed without the
                                       supersession log growing

   A single consistent history yields zero conflicts. That is NOT proof of a
   single history: with no witness, anchor or exchange of checkpoints, an
   identity that shows disjoint observers disjoint histories is not detected.
   V1 makes no claim of guaranteed equivocation discovery (spec 9.2).

   A conflict record names two checkpoints and is verifiable from the
   checkpoints' signatures alone (`verify-conflict-record`)."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.signed-external-decision :as sed]))

(def ^:private required-fields
  #{:repository/identity :checkpoint/seq :checkpoint/previous
    :checkpoint/manifest-root :checkpoint/policy-set-root
    :checkpoint/heads :checkpoint/lineage-heads})

(def ^:private body-fields (conj required-fields :checkpoint/root :signature))

(defn- body-of [cp]
  (select-keys cp required-fields))

(defn- root-of-body [body]
  (canonical/domain-hash "PRF_RESEARCHER_CHECKPOINT_V1" body))

(defn- signable-bytes [root]
  (.getBytes ^String root "UTF-8"))

(defn build-checkpoint
  "Attach :checkpoint/root and :signature to `body` using `private-key`."
  [body private-key]
  (let [root (root-of-body (select-keys body required-fields))]
    (assoc body
           :checkpoint/root root
           :signature (sed/ed25519-sign-bytes (signable-bytes root) private-key))))

(defn- nonneg-int? [x]
  (and (integer? x) (not (neg? x))))

(defn- log-heads-ok?
  "Every entry maps a keyword log to exactly {:length non-negative-integer :head string}."
  [heads]
  (and (map? heads)
       (every? (fn [[log entry]]
                 (and (keyword? log)
                      (map? entry)
                      (= #{:length :head} (set (keys entry)))
                      (nonneg-int? (:length entry))
                      (string? (:head entry))))
               heads)))

(defn- lineage-heads-ok?
  "Every entry maps a keyword lineage identity to a string head."
  [heads]
  (and (map? heads)
       (every? (fn [[lineage-id head]] (and (keyword? lineage-id) (string? head)))
               heads)))

(defn- malformed-detail
  "The reasons `cp` has an unexpected shape, as {:field f :problem p} records.
   Empty when the shape is as specified. Never throws, whatever `cp` is."
  [cp]
  (cond
    (not (map? cp)) [{:field :checkpoint :problem :not-a-map}]
    (not= body-fields (set (keys cp))) [{:field :checkpoint :problem :fields-invalid}]
    :else
    (let [identity (:repository/identity cp)
          seq-no (:checkpoint/seq cp)
          previous (:checkpoint/previous cp)]
      (cond-> []
        (not (and (string? identity) (re-matches #"[0-9a-f]{64}" identity)))
        (conj {:field :repository/identity :problem :not-hex-public-key})

        (not (nonneg-int? seq-no))
        (conj {:field :checkpoint/seq :problem :not-non-negative-integer})

        (not (or (nil? previous) (string? previous)))
        (conj {:field :checkpoint/previous :problem :not-nil-or-string})

        (and (nonneg-int? seq-no)
             (if (zero? seq-no) (some? previous) (not (string? previous))))
        (conj {:field :checkpoint/previous :problem :does-not-match-seq})

        (not (string? (:checkpoint/manifest-root cp)))
        (conj {:field :checkpoint/manifest-root :problem :not-string})

        (not (string? (:checkpoint/policy-set-root cp)))
        (conj {:field :checkpoint/policy-set-root :problem :not-string})

        (not (log-heads-ok? (:checkpoint/heads cp)))
        (conj {:field :checkpoint/heads :problem :not-log-head-map})

        (not (lineage-heads-ok? (:checkpoint/lineage-heads cp)))
        (conj {:field :checkpoint/lineage-heads :problem :not-lineage-head-map})

        (not (string? (:checkpoint/root cp)))
        (conj {:field :checkpoint/root :problem :not-string})

        (not (string? (:signature cp)))
        (conj {:field :signature :problem :not-string})))))

(defn verify-checkpoint
  "Verify one checkpoint from its own content and signature. Never throws.
   Returns {:ok? bool :errors [:malformed | :root-mismatch | :bad-signature]}.
   A :malformed result also carries :detail, the shape reasons."
  [cp]
  (let [detail (malformed-detail cp)]
    (cond
      (seq detail) {:ok? false :errors [:malformed] :detail detail}
      (not= (:checkpoint/root cp) (root-of-body (body-of cp)))
      {:ok? false :errors [:root-mismatch]}
      (not (sed/ed25519-verify-bytes (signable-bytes (:checkpoint/root cp))
                                     (:signature cp)
                                     (:repository/identity cp)))
      {:ok? false :errors [:bad-signature]}
      :else {:ok? true :errors []})))

;; ── Head comparisons ────────────────────────────────────────────────────────

(defn- log-state [cp log]
  {:length (get-in cp [:checkpoint/heads log :length] 0)
   :head (get-in cp [:checkpoint/heads log :head])})

(defn- heads-regress?
  "True when some append-only log in `later` does not extend `earlier`."
  [earlier later]
  (let [logs (into (set (keys (:checkpoint/heads earlier)))
                   (keys (:checkpoint/heads later)))]
    (boolean
     (some (fn [log]
             (let [a (log-state earlier log) b (log-state later log)]
               (or (< (:length b) (:length a))
                   (and (= (:length a) (:length b))
                        (not= (:head a) (:head b))))))
           logs))))

(defn- lineage-change-without-supersession?
  "A lineage head may change only if the supersession log grew."
  [earlier later]
  (let [a-heads (:checkpoint/lineage-heads earlier)
        b-heads (:checkpoint/lineage-heads later)
        grew? (> (get-in later [:checkpoint/heads :supersessions :length] 0)
                 (get-in earlier [:checkpoint/heads :supersessions :length] 0))]
    (boolean
     (and (not grew?)
          (some (fn [[lid head]]
                  (let [prior (get a-heads lid)]
                    (and (some? prior) (not= prior head))))
                b-heads)))))

;; ── Chains ──────────────────────────────────────────────────────────────────

(defn verify-chain
  "Verify the checkpoints of ONE identity as a chain. Never throws.
   Every checkpoint is verified first. If any is invalid the result is
   {:ok? false :errors [:checkpoint-invalid] :invalid [{:checkpoint/seq s :errors [..]}]}
   and no comparisons are made. Otherwise the errors are:
   :chain-gap :chain-previous-mismatch :heads-regress
   :lineage-head-without-supersession :chain-mixed-identities."
  [cps]
  (let [invalid (vec (keep (fn [cp]
                             (let [r (verify-checkpoint cp)]
                               (when-not (:ok? r)
                                 {:checkpoint/seq (when (map? cp) (:checkpoint/seq cp))
                                  :errors (:errors r)})))
                           cps))]
    (if (seq invalid)
      {:ok? false :errors [:checkpoint-invalid] :invalid invalid}
      (let [identities (set (map :repository/identity cps))
            sorted (sort-by :checkpoint/seq cps)
            errs
            (concat
             (when-not (= 1 (count identities)) [:chain-mixed-identities])
             (when (seq sorted)
               (let [seqs (map :checkpoint/seq sorted)]
                 (cond-> []
                   (not= seqs (range (count sorted))) (conj :chain-gap)
                   (not= (:checkpoint/seq (first sorted)) 0) (conj :chain-gap))))
             (mapcat (fn [[prior cur]]
                       (cond-> []
                         (or (not= (:checkpoint/previous cur) (:checkpoint/root prior))
                             (not= (inc (:checkpoint/seq prior)) (:checkpoint/seq cur)))
                         (conj :chain-previous-mismatch)

                         (heads-regress? prior cur) (conj :heads-regress)

                         (lineage-change-without-supersession? prior cur)
                         (conj :lineage-head-without-supersession)))
                     (partition 2 1 sorted))
             (when (seq sorted)
               (when-not (nil? (:checkpoint/previous (first sorted)))
                 [:chain-previous-mismatch])))
            errs (vec (distinct errs))]
        {:ok? (empty? errs) :errors errs}))))

;; ── Conflicts ───────────────────────────────────────────────────────────────

(def ^:private conflict-schema-tag "PRF_RESEARCHER_CONFLICT_V1")

(defn- conflict-root [rec]
  (canonical/domain-hash conflict-schema-tag (dissoc rec :record/root)))

(defn- make-conflict [identity kind a b]
  (let [rec {:record/type :researcher/conflict
             :identity identity
             :kind kind
             :checkpoints [a b]}]
    (assoc rec :record/root (conflict-root rec))))

(defn- kind-holds?
  "Does `kind` hold for the ordered pair [a b] as a checkpoint pair, from the
   checkpoint content alone?"
  [kind a b]
  (case kind
    :same-seq (and (= (:checkpoint/seq a) (:checkpoint/seq b))
                   (not= (:checkpoint/root a) (:checkpoint/root b)))
    :non-extending (and (= (inc (:checkpoint/seq a)) (:checkpoint/seq b))
                        (not= (:checkpoint/previous b) (:checkpoint/root a)))
    :heads-regress (and (< (:checkpoint/seq a) (:checkpoint/seq b))
                        (heads-regress? a b))
    :lineage-head-without-supersession
    (and (< (:checkpoint/seq a) (:checkpoint/seq b))
         (lineage-change-without-supersession? a b))
    false))

(defn detect-conflicts
  "Detect observed conflicting histories among any identities' checkpoints.
   Only validly signed checkpoints are considered; others are reported under
   :invalid. Returns {:conflicts [conflict-record ...] :invalid [...]}."
  [cps]
  (let [checked (map (fn [cp] [cp (verify-checkpoint cp)]) cps)
        invalid (vec (for [[cp r] checked :when (not (:ok? r))]
                       {:checkpoint cp :errors (:errors r)}))
        valid (for [[cp r] checked :when (:ok? r)] cp)
        by-identity (group-by :repository/identity valid)
        conflicts
        (for [[identity held] by-identity
              ;; de-duplicate by root; sorted for deterministic output
              :let [distinct-cps (vec (sort-by :checkpoint/root (distinct held)))]
              i (range (count distinct-cps))
              j (range (inc i) (count distinct-cps))
              :let [x (nth distinct-cps i)
                    y (nth distinct-cps j)
                    [a b] (if (<= (:checkpoint/seq x) (:checkpoint/seq y)) [x y] [y x])]
              kind [:same-seq :non-extending :heads-regress
                    :lineage-head-without-supersession]
              :when (kind-holds? kind a b)]
          (make-conflict identity kind a b))]
    {:conflicts (vec (distinct conflicts))
     :invalid invalid}))

(defn verify-conflict-record
  "True only if the record names two checkpoints that verify from their
   signatures alone, share the stated identity, and the stated kind holds for
   them, and the record root is its content root."
  [rec]
  (let [[a b] (:checkpoints rec)]
    (boolean
     (and (map? rec)
          (= :researcher/conflict (:record/type rec))
          (= 2 (count (:checkpoints rec)))
          (= (:record/root rec) (conflict-root rec))
          (every? (fn [cp] (:ok? (verify-checkpoint cp))) [a b])
          (every? #(= (:identity rec) (:repository/identity %)) [a b])
          (kind-holds? (:kind rec) a b)))))
