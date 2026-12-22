(ns resolver-sim.researcher.relations
  "Artifact relation and lineage integrity (spec 8.1-8.4).

   Five relations are kept distinct. Only supersession has a uniqueness rule:

     - identity, derivation, replication, composition: never affect heads;
     - supersession: within a DECLARED lineage, the head is the unique node
       not superseded. Two heads is `:lineage-fork`.

   Replications, compositions and derivations are checked only for dangling
   references. They are never inputs to the lineage computation, so no number
   of them can produce a fork.

   Lineage nodes are the lineage's first artifact plus every `:superseded-by`
   root. Supersession records are processed in the order given, which is the
   lineage order: each `:previous-record` must name the prior record's root.

   Errors (each a map with :error):
     :lineage-undeclared, :lineage-duplicate, :lineage-author-mismatch,
     :lineage-orphan, :lineage-fork, :supersession-not-author,
     :supersession-kind-not-permitted, :undeclared-delta,
     :supersession-chain-broken, :relation-dangling")

(defn- author-of [artifacts root]
  (get-in artifacts [root :artifact/author]))

(defn- lineage-check
  "Fold the supersession records of one declared lineage. Returns
   {:errors [...] :head root-or-nil}."
  [artifacts policy decl records]
  (let [lid (:lineage/id decl)
        first-root (:lineage/first decl)
        init {:errors [] :nodes #{first-root} :superseded #{}
              :successors {} :prev nil}
        err (fn [state m] (update state :errors conj (assoc m :lineage/id lid)))
        step
        (fn [state {:keys [supersedes superseded-by kind author previous-record
                           replay-delta? delta-declared? record/root]}]
          (let [state (cond-> state
                        (not= (:prev state) previous-record)
                        (err {:error :supersession-chain-broken
                              :record root :expected (:prev state)
                              :actual previous-record}))]
            (as-> state s
              (reduce (fn [st r]
                        (cond-> st
                          (and (contains? artifacts r)
                               (not= author (author-of artifacts r)))
                          (err {:error :supersession-not-author :root r})

                          (not (contains? artifacts r))
                          (err {:error :relation-dangling :root r})

                          (not (contains? (:nodes st) r))
                          (err {:error :lineage-orphan :root r})))
                      s supersedes)
              (reduce (fn [st r]
                        (cond-> st
                          (and (contains? artifacts r)
                               (not= author (author-of artifacts r)))
                          (err {:error :supersession-not-author :root r})

                          (not (contains? artifacts r))
                          (err {:error :relation-dangling :root r})))
                      s superseded-by)
              (cond-> s
                (not (contains? (:kinds policy) kind))
                (err {:error :supersession-kind-not-permitted :record root :kind kind})

                (and (true? replay-delta?) (not (true? delta-declared?)))
                (err {:error :undeclared-delta :record root}))
              (reduce (fn [st r]
                        (let [succ (into (get-in st [:successors r] #{}) superseded-by)]
                          (cond-> (assoc-in st [:successors r] succ)
                            (> (count succ) 1)
                            (err {:error :lineage-fork :reason :root-superseded-twice
                                  :root r :successors succ}))))
                      s supersedes)
              (-> s
                  (update :nodes into superseded-by)
                  (update :superseded into supersedes)
                  (assoc :prev root)))))
        final (reduce step init records)
        heads (remove (:superseded final) (:nodes final))
        final (cond-> final
                (not (contains? artifacts first-root))
                (err {:error :relation-dangling :root first-root})

                (and (contains? artifacts first-root)
                     (not= (:lineage/author decl) (author-of artifacts first-root)))
                (err {:error :lineage-author-mismatch :root first-root})

                (> (count heads) 1)
                (err {:error :lineage-fork :reason :multiple-heads :heads (vec (sort heads))}))]
    {:errors (:errors final)
     :head (when (= 1 (count heads)) (first heads))}))

(defn check-relations
  "Check artifact relations and declared lineages.

   records: {:artifacts [{:artifact/root r :artifact/author id}]
             :lineage-declarations [{:lineage/id l :lineage/first r :lineage/author id}]
             :supersessions [{:lineage/id l :supersedes [..] :superseded-by [..]
                              :kind k :author id :previous-record root-or-nil
                              :replay-delta? bool :delta-declared? bool :record/root r}]
             :replications [{:artifact r :replicates r}]
             :compositions [{:artifact r :composed-of [r ..]}]
             :derivations [{:artifact r :derived-from [r ..]}]}
   policy: the supersession policy map.

   Returns {:errors [..] :lineage-heads {lineage-id head-root} :ok? bool}."
  [{:keys [artifacts lineage-declarations supersessions replications
           compositions derivations]}
   policy]
  (let [artifacts (into {} (map (juxt :artifact/root identity)) artifacts)
        roots (set (keys artifacts))
        decls (group-by :lineage/id lineage-declarations)
        duplicate-errors (for [[lid ds] decls :when (next ds)]
                           {:error :lineage-duplicate :lineage/id lid})
        decl-by-id (into {} (map (fn [[lid ds]] [lid (first ds)])) decls)
        by-lineage (group-by :lineage/id supersessions)
        undeclared-errors (for [lid (keys by-lineage)
                                :when (not (contains? decl-by-id lid))]
                            {:error :lineage-undeclared :lineage/id lid})
        lineage-results
        (for [[lid decl] decl-by-id]
          [lid (lineage-check artifacts policy decl (get by-lineage lid []))])
        relation-errors
        (concat
         (for [{:keys [artifact replicates]} replications
               :when (not (and (roots artifact) (roots replicates)))]
           {:error :relation-dangling :relation :replication :artifact artifact})
         (for [{:keys [artifact composed-of]} compositions
               :when (not (every? roots (cons artifact composed-of)))]
           {:error :relation-dangling :relation :composition :artifact artifact})
         (for [{:keys [artifact derived-from]} derivations
               :when (not (every? roots (cons artifact derived-from)))]
           {:error :relation-dangling :relation :derivation :artifact artifact}))
        errors (vec (concat duplicate-errors undeclared-errors
                            (mapcat (comp :errors second) lineage-results)
                            relation-errors))]
    {:errors errors
     :lineage-heads (into {} (keep (fn [[lid r]]
                                     (when (:head r) [lid (:head r)])))
                          lineage-results)
     :ok? (empty? errors)}))
