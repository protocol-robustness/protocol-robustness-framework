(ns resolver-sim.researcher.policy-set
  "Shared policy set for researcher repositories (spec 5.0, 5.15).

   A policy set is EDN data: one typed policy per role, plus identity fields.
   No policy engine is introduced; this namespace only collects, roots,
   floor-checks and strengthening-checks the typed policies.

   Floor rules checked as data (spec 5.0, `:prf.researcher/floor.v1`):
     F1  strict execution strictness
     F2  authoritative output classes are immutable; only :derived may overwrite
     F3  unknown or missing policy roles fail closed
     F4  output attestation label is required
     F5  claims are persisted evidence
     F6  no implicit migration, disclosure authorization or qualification
         upgrade keys anywhere in the set; output schema version is a string
     F7  supersession is author-only
     F8  candidates are candidate-grade inputs only
     F9  incentives are modeled only
     F12 checkpoints precede outbound envelopes and publication records

   Not data-checkable here (enforced structurally by other namespaces):
     F10 verification and the publication gate are separate namespaces
         (checked by resolver-sim.researcher.structure-test)
     F11 historical records are interpreted under their recorded roots
         (enforced by the verification replay in resolver-sim.researcher.verify)

   Strengthening: a replacement member is accepted only when every field
   that differs from the member it replaces has a typed comparator in
   `comparators` and is at least as strict. Any other difference is
   `:unresolved`; any weakening is `:weaker`. No logical implication between
   policies is attempted."
  (:require [clojure.edn :as edn]
            [clojure.set :as set]
            [clojure.java.io :as io]
            [resolver-sim.hash.canonical :as canonical]))

(def known-roles
  "Policy roles of the shared set (spec 5.1-5.14), as top-level keys."
  #{:evidence-policy :execution-policy :output-policy :independence-policy
    :acceptance-policy :incentive-policy :supersession-policy
    :interaction-policy :disclosure-policy :identity-policy :retention-policy
    :compatibility-policy :publication-policy :checkpoint-policy})

(def ^:private forbidden-keys
  #{:implicit-migration :auto-migrate :authorize-disclosure :upgrade-qualification})

(def ^:private authoritative-classes
  #{:primary-evidence :interaction :supersession :declaration})

(def ^:private retention-rank {:discard 0 :session 1 :permanent 2})

(def ^:private comparators
  "Typed comparators, keyed by role then by a path relative to the member.
   :ordinal  retention levels (:permanent > :session > :discard)
   :ge       numeric, candidate must be >= base
   :le       numeric, candidate must be <= base
   :superset candidate set must contain base set
   :subset   candidate set must be contained in base set"
  {:evidence-policy
   {[:evidence-policy/retention :core-evidence]      :ordinal
    [:evidence-policy/retention :diagnostic-evidence] :ordinal
    [:evidence-policy/retention :trace-evidence]      :ordinal
    [:evidence-policy/must-retain]                    :superset}
   :execution-policy
   {[:execution-policy/reproduction :self-re-executions-before-claim] :ge}
   :acceptance-policy
   {[:build-on :min-independent-replications] :ge}
   :interaction-policy
   {[:response-window :challenge-response :checkpoints] :le
    [:emit-and-accept]                                  :subset}
   :disclosure-policy
   {[:allowed-classes] :subset}
   :supersession-policy
   {[:kinds] :subset}
   :retention-policy
   {[:permanent] :superset}})

(defn default-profile
  "The default researcher policy set (`:prf.researcher/default.v1`), loaded
   from the resource copied verbatim from spec 5.15."
  []
  (-> (io/resource "prf/researcher/default-profile.v1.edn")
      slurp
      edn/read-string))

(defn- canonical-projection
  "Project sets to sorted vectors: sets are outside the canonical domain."
  [v]
  (cond
    (set? v) (->> v (map canonical-projection) (sort-by pr-str) vec)
    (map? v) (into {} (map (fn [[k x]] [k (canonical-projection x)])) v)
    (sequential? v) (mapv canonical-projection v)
    :else v))

(defn policy-set-root
  "Canonical root of a policy set (domain-separated, bare hex). Sets are
   projected to sorted vectors before hashing."
  [policy-set]
  (canonical/domain-hash "PRF_RESEARCHER_POLICY_SET_V1" (canonical-projection policy-set)))

(defn policy-roles
  "Role keys of a policy set: every key except :policy-set/* and :floor."
  [policy-set]
  (into #{} (remove #(or (= "policy-set" (namespace %)) (= :floor %)))
        (keys policy-set)))

(defn- tree-keys [v]
  (for [node (tree-seq coll? seq v)
        :when (map-entry? node)]
    (key node)))

(defn- v1-classes-violations [ps]
  (let [classes (get-in ps [:output-policy :output/classes])]
    (concat
     (for [c authoritative-classes
           :when (not (true? (get-in classes [c :immutable])))]
       {:rule :F2 :reason :authoritative-class-mutable :detail c})
     (for [c authoritative-classes
           :when (not (contains? classes c))]
       {:rule :F2 :reason :output-class-missing :detail c})
     (for [[c cfg] classes
           :when (and (contains? cfg :overwrite) (not= c :derived))]
       {:rule :F2 :reason :overwrite-not-permitted :detail c}))))

(defn floor-violations
  "Floor violations of a policy set as a vector of
   {:rule :F<n> :reason kw :detail ...}. Empty when the set is at or above
   the floor."
  [ps]
  (let [roles (policy-roles ps)
        unknown (remove known-roles roles)
        missing (remove roles known-roles)
        checks (fn [rule ok? reason detail]
                 (when-not ok? [{:rule rule :reason reason :detail detail}]))
        forbidden (filter forbidden-keys (tree-keys ps))]
    (vec
     (concat
      (checks :F1 (= :strict (get-in ps [:execution-policy :execution-policy/strictness]))
              :strictness-not-strict [:execution-policy :execution-policy/strictness])
      (v1-classes-violations ps)
      (for [k unknown] {:rule :F3 :reason :unknown-role :detail k})
      (for [k missing] {:rule :F3 :reason :role-missing :detail k})
      (for [k (distinct forbidden)]
        {:rule :F6 :reason :forbidden-key :detail k})
      (checks :F6 (string? (get-in ps [:output-policy :output-policy/schema-version]))
              :schema-version-not-string [:output-policy :output-policy/schema-version])
      (checks :F4 (= :required (get-in ps [:output-policy :output/attestation-label]))
              :attestation-label-not-required [:output-policy :output/attestation-label])
      (checks :F5 (= :persisted (get-in ps [:evidence-policy :evidence-policy/persistence :claim]))
              :claim-not-persisted [:evidence-policy :evidence-policy/persistence :claim])
      (checks :F7 (= :author-only (get-in ps [:supersession-policy :permitted-by]))
              :supersession-not-author-only [:supersession-policy :permitted-by])
      (checks :F8 (= :candidate-grade-only
                     (get-in ps [:acceptance-policy :candidate-inputs-to-composition]))
              :candidate-inputs-not-candidate-grade
              [:acceptance-policy :candidate-inputs-to-composition])
      (checks :F9 (true? (get-in ps [:incentive-policy :modeled-only]))
              :incentives-not-modeled-only [:incentive-policy :modeled-only])
      (checks :F12 (set/subset? #{:outbound-envelope :publication-record}
                                (set (get-in ps [:checkpoint-policy :emit-before])))
              :checkpoint-does-not-precede-emission
              [:checkpoint-policy :emit-before])))))

;; ── Strengthening ───────────────────────────────────────────────────────────

(defn- diff-leaves
  "Paths (relative to the member) at which base and candidate differ.
   Maps are walked key by key; any other value difference is a leaf."
  ([base candidate] (diff-leaves [] base candidate))
  ([path base candidate]
   (cond
     (= base candidate) []
     (and (map? base) (map? candidate))
     (vec (mapcat (fn [k] (diff-leaves (conj path k) (get base k ::absent) (get candidate k ::absent)))
                  (distinct (concat (keys base) (keys candidate)))))
     :else [{:path path :base base :candidate candidate}])))

(defn- compare-field [kind base candidate]
  (case kind
    :ordinal (let [b (retention-rank base) c (retention-rank candidate)]
               (cond
                 (or (nil? b) (nil? c)) :unresolved
                 (>= c b) :ok
                 :else :weaker))
    :ge (cond
          (not (and (number? base) (number? candidate))) :unresolved
          (>= candidate base) :ok
          :else :weaker)
    :le (cond
          (not (and (number? base) (number? candidate))) :unresolved
          (<= candidate base) :ok
          :else :weaker)
    :superset (cond
                (not (and (set? base) (set? candidate))) :unresolved
                (set/superset? candidate base) :ok
                :else :weaker)
    :subset (cond
              (not (and (set? base) (set? candidate))) :unresolved
              (set/subset? candidate base) :ok
              :else :weaker)))

(defn strengthens?
  "Compare a candidate member for `role` against the base member it replaces.
   Returns :stronger-or-equal, :weaker or :unresolved."
  [role base candidate]
  (let [table (get comparators role {})
        diffs (diff-leaves base candidate)
        results (for [{:keys [path] b :base c :candidate} diffs]
                  (if-let [kind (get table path)]
                    (compare-field kind b c)
                    :unresolved))]
    (cond
      (some #{:weaker} results) :weaker
      (some #{:unresolved} results) :unresolved
      :else :stronger-or-equal)))

(defn extend-policy-set
  "Extend `parent` with `replacements` (map of role -> new member, and
   optionally :policy-set/id and :policy-set/version).

   Returns {:ok ps} or {:errors [...]}. Each replaced member must be at least
   as strict as the member it replaces; new roles must be known roles; the
   result must have no floor violations. The result's :policy-set/extends is
   the root of `parent`."
  [parent replacements]
  (let [identity-keys #{:policy-set/id :policy-set/version}
        role-changes (apply dissoc replacements identity-keys)
        role-errors
        (for [role (keys role-changes)
              :when (not (known-roles role))]
          {:error :policy-unknown-role :role role})
        compat-errors
        (for [[role candidate] role-changes
              :when (contains? parent role)
              :let [verdict (strengthens? role (get parent role) candidate)]
              :when (not= :stronger-or-equal verdict)]
          {:error (if (= :weaker verdict)
                    :policy-weakened
                    :policy-compatibility-unresolved)
           :role role})
        ps (-> parent
               (merge (select-keys replacements identity-keys))
               (merge role-changes)
               (assoc :policy-set/extends (policy-set-root parent)))
        floor-errors (for [v (floor-violations ps)]
                       {:error :policy-below-floor :violation v})
        errors (vec (concat role-errors compat-errors floor-errors))]
    (if (empty? errors)
      {:ok ps}
      {:errors errors})))
