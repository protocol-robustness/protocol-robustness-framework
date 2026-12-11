(ns resolver-sim.benchmark.outcome-manifest
  "Canonical benchmark outcome manifest.

   The outcome layer answers three distinct questions:
     What happened?       → execution results (execution section)
     What was established? → theorem outcomes and concentrated conclusions
     Why does the evidence support that? → premises, inference, falsifiers

   Hierarchy:
     execution results → theorem outcomes → concentrated conclusions → manifest

   Singular outcome-hash:
     Commits to benchmark content root, execution identity, theorem outcome
     hashes, and conclusion root. Two researchers only share the same
     outcome-hash when they reached the same canonical theorem results and
     conclusions over the same execution scope.

   Plural outcome-hashes:
     Independently addressable results per theorem and conclusion — a
     researcher can reproduce one theorem while challenging another without
     disputing the entire outcome.

   Execution fields:
     parameter-domain-root         — declared parameter bounds/domain
     sampling-policy-root          — generator, selection policy, seed schedule
     generated-case-set-root       — the generated case identifiers
     command-root                  — structured execution provenance

   Comparison predicates distinguish exact replication, independent
   sampling and model-level corroboration. All predicates are symmetric."
  (:require [resolver-sim.hash.canonical :as hc]
            [resolver-sim.benchmark.research-command :as command]
            [resolver-sim.benchmark.research-theorem-outcome :as theorem]
            [resolver-sim.benchmark.research-conclusion :as conclusion]
            [resolver-sim.benchmark.research-benchmark-model :as benchmark-model]
            [resolver-sim.hash.reference :as hash-ref]))

(def ^:const schema-version "benchmark-outcome.v1")

(def ^:const execution-statuses
  "Controlled vocabulary for execution/status."
  #{:completed :partial :failed})

(def ^:private hash-excluded-keys
  "Keys excluded from the singular outcome hash projection.
 
   Mirrored top-level fields are committed via :outcome-hashes
   (the canonical commitment map), not individually. The
   :outcome-hashes map itself IS included in the projection.
   :benchmark-outcome/hash is self-excluded."
  [:execution/command-root :outcomes/operational-root
   :outcomes/incentive-root :outcomes/incentive-compatibility-root
   :outcomes/incentives-strategies-root
   :outcomes/incentives-coalitions-root
   :outcomes/theorems :outcomes/conclusions
   :benchmark-outcome/hash])

(def ^:const valid-manifest-keys
  "Known top-level keys in a canonical benchmark-outcome.v1 manifest.
   Any key outside this set is rejected by validate-manifest."
  #{:schema-version
    :benchmark/content-root :benchmark/model-root
    :benchmark/evaluation-policy-root
    :execution/status
    :execution/model-instance-root :execution/plan-root
    :execution/parameter-domain-root :execution/sampling-policy-root
    :execution/generated-case-set-root :execution/realised-parameter-set-root
    :execution/baseline :execution/variation-roots
    :execution/command-root :execution/force-authorisation
    :results/operational :results/incentives :results/claims
    :results/model-coverage-root
    :evidence/semantic-commitments :evidence/dimension-support-root
    :outcomes/operational-root :outcomes/incentive-root
    :outcomes/incentive-compatibility-root
    :outcomes/incentives-strategies-root
    :outcomes/incentives-coalitions-root
    :outcomes/theorems :outcomes/conclusions
    :outcome-hashes :benchmark-outcome/hash})

(defn- hash-projection
  "Return the map committed by the singular outcome hash.
   Excludes mirrored top-level fields (carried in :outcome-hashes)
   and the self-hash field."
  [manifest]
  (apply dissoc manifest hash-excluded-keys))

(defn derive-outcome-hashes
  "Derive the canonical commitment projection from a manifest's
   top-level hierarchical fields.

   This is the sole authoritative source for :outcome-hashes — the
   parent hash commits to this map.  Callers must not supply an
   :outcome-hashes key independently; build-manifest derives it.
   validate-manifest asserts exact equality.

   Returns nil when no hierarchical fields are present."
  [manifest]
  (let [entries (cond-> {}
                  (:execution/command-root manifest)
                  (assoc :command-root
                         (:execution/command-root manifest))

                  (:outcomes/operational-root manifest)
                  (assoc :operational-root
                         (:outcomes/operational-root manifest))

                  (:outcomes/incentive-root manifest)
                  (assoc :incentive-root
                         (:outcomes/incentive-root manifest))

                  (:outcomes/incentive-compatibility-root manifest)
                  (assoc :incentive-compatibility-root
                         (:outcomes/incentive-compatibility-root manifest))

                  (:outcomes/incentives-strategies-root manifest)
                  (assoc :incentives/strategies-root
                         (:outcomes/incentives-strategies-root manifest))

                  (:outcomes/incentives-coalitions-root manifest)
                  (assoc :incentives/coalitions-root
                         (:outcomes/incentives-coalitions-root manifest))

                  (:evidence/dimension-support-root manifest)
                  (assoc :dimension-support-root
                         (:evidence/dimension-support-root manifest))

                  (:outcomes/theorems manifest)
                  (assoc :theorem-root
                         (theorem/theorem-outcome-collective-hash
                          (:outcomes/theorems manifest)))

                  (:outcomes/conclusions manifest)
                  (assoc :conclusion-root
                         (conclusion/conclusion-collective-hash
                          (:outcomes/conclusions manifest))))]
    (when (seq entries) entries)))

(defn build-manifest
  "Build a canonical benchmark outcome manifest.

   Required:
     benchmark/content-root       — semantic content root of the benchmark model
     benchmark/model-root         — root hash of the research-benchmark-model.v1
     execution/status             — :completed | :partial | :failed

   Optional (legacy flat results — kept for backward compatibility):
     benchmark/evaluation-policy-root
     execution/parameter-domain-root
     execution/sampling-policy-root
     execution/generated-case-set-root
     results/operational, results/incentives, results/claims
     evidence/semantic-commitments
     execution/model-instance-root, execution/plan-root
     results/model-coverage-root

   Optional (hierarchical outcome structure):
     execution/command-root       — research-command.v1 hash
     outcomes/operational-root    — operational outcome hash
     outcomes/incentive-root      — incentive outcome hash
     outcomes/incentive-compatibility-root — incentive-compatibility theorem hash
     outcomes/theorems            — [{:theorem/id kw :theorem/hash sha256 :status kw}]
     outcomes/conclusions         — [{:conclusion/id kw :conclusion/hash sha256}]

   Optional (force-authorisation execution binding):
     execution/force-authorisation — map:
       {:authorisation-hash sha256
        :consumption-key sha256
        :reservation-hash sha256
        :execution-attempt-id kw
        :branch-descriptor-hash sha256
        :baseline-content-root sha256
        :executed-content-root sha256
        :status :consumed}  — references pre-execution reservation, not
                              post-execution consumption receipt (acyclic)

   When hierarchical fields are provided, the outcome hash commits to them
   alongside the execution identity. Plural outcome-hashes are computed
   from the theorems and conclusions collections."
  [{:keys [benchmark/content-root
           benchmark/model-root
           benchmark/evaluation-policy-root
           execution/status
           execution/model-instance-root
           execution/plan-root
           execution/parameter-domain-root
           execution/sampling-policy-root
           execution/generated-case-set-root
           execution/baseline
           execution/variation-roots
           execution/command-root
           results/operational
           results/incentives
           results/claims
           results/model-coverage-root
           evidence/semantic-commitments
           outcomes/operational-root
           outcomes/incentive-root
           outcomes/incentive-compatibility-root
           outcomes/theorems
           outcomes/conclusions
           execution/force-authorisation]
    :as options}]
  (let [base {:schema-version schema-version
              :benchmark/content-root content-root
              :benchmark/model-root model-root
              :benchmark/evaluation-policy-root evaluation-policy-root
              :execution/status status
              :execution/model-instance-root model-instance-root
              :execution/plan-root plan-root
              :execution/parameter-domain-root parameter-domain-root
              :execution/sampling-policy-root sampling-policy-root
              :execution/generated-case-set-root generated-case-set-root
              :results/operational (or operational {})
              :results/incentives (or incentives {})
              :results/claims (or claims {})
              :results/model-coverage-root model-coverage-root
              :evidence/semantic-commitments (or semantic-commitments {})}
        ;; ── Execution command root (optional) ───────────────────────
        base (if (some? command-root)
               (assoc base :execution/command-root command-root)
               base)
        base (cond-> base
               (some? (:execution/baseline options))
               (assoc :execution/baseline (:execution/baseline options))
               (some? (:execution/variation-roots options))
               (assoc :execution/variation-roots (:execution/variation-roots options)))
        ;; ── Force-authorisation (optional) ──────────────────────────
        base (if (some? force-authorisation)
               (assoc base :execution/force-authorisation force-authorisation)
               base)
        ;; ── Hierarchical outcome roots (independently optional) ─────
        base (if (some? operational-root)
               (assoc base :outcomes/operational-root operational-root)
               base)
        base (if (some? incentive-root)
               (assoc base :outcomes/incentive-root incentive-root)
               base)
        base (if (some? incentive-compatibility-root)
               (assoc base :outcomes/incentive-compatibility-root
                      incentive-compatibility-root)
               base)
        ;; ── Extended outcome roots (typed scope dimensions) ─────────
        base (if-let [sr (:outcomes/incentives-strategies-root options)]
               (assoc base :outcomes/incentives-strategies-root sr)
               base)
        base (if-let [cr (:outcomes/incentives-coalitions-root options)]
               (assoc base :outcomes/incentives-coalitions-root cr)
               base)
        ;; ── Evidence dimension support (provenance) ──────────────────
        base (if-let [dsr (:evidence/dimension-support-root options)]
               (assoc base :evidence/dimension-support-root dsr)
               base)
        ;; ── Theorem and conclusion references (optional) ───────────
        base (if (seq theorems)
               (assoc base :outcomes/theorems (vec theorems))
               base)
        base (if (seq conclusions)
               (assoc base :outcomes/conclusions (vec conclusions))
               base)
        ;; ── Canonical commitment projection (derived, not supplied) ──
        outcome-hashes (derive-outcome-hashes base)
        base (if outcome-hashes
               (assoc base :outcome-hashes outcome-hashes)
               base)
        ;; ── Singular outcome-hash (excludes mirrored top-level fields) ──
        outcome-hash (hash-ref/sha256-ref
                      (hc/domain-hash :benchmark-outcome
                                      (hash-projection base)))]
    (assoc base :benchmark-outcome/hash outcome-hash)))

(defn outcome-hash
  "Return the outcome-hash from a benchmark-outcome manifest."
  [manifest]
  (:benchmark-outcome/hash manifest))

(defn recompute-outcome-hash
  "Deterministically recompute the outcome root from a manifest's committed
   fields (excluding the committed hash).  Used for exact outcome-root
   reproduction under the research-benchmark-reproduction.v1 conformance
   profile."
  [manifest]
  (hash-ref/sha256-ref
   (hc/domain-hash :benchmark-outcome (hash-projection manifest))))

(defn manifest-valid?
  "Structural validity check for a benchmark outcome manifest."
  [manifest]
  (and (= schema-version (:schema-version manifest))
       (some? (:benchmark/content-root manifest))
       (some? (:benchmark/model-root manifest))
       (or (nil? (:execution/baseline manifest))
           (and (benchmark-model/valid-baseline-reference? (:execution/baseline manifest))
                (map? (:execution/variation-roots manifest))
                (= (set (keys (:execution/variation-roots manifest)))
                   (set (concat (keys (get-in manifest [:execution/baseline :baseline/fixed-variables]))
                                (get-in manifest [:execution/baseline :baseline/changed-variables]))))
                (every? hash-ref/valid-sha256-ref?
                        (vals (:execution/variation-roots manifest)))))
       (or (some? (:execution/baseline manifest))
           (nil? (:execution/variation-roots manifest)))
       (some? (:benchmark-outcome/hash manifest))
       (let [projection (hash-projection manifest)
             computed (hash-ref/sha256-ref (hc/domain-hash :benchmark-outcome projection))]
         (= computed (:benchmark-outcome/hash manifest)))))

;; ── Comparison predicates (all symmetric) ─────────────────────────────────

(declare hash-prefix-valid?)

(defn- executed-content-root
  "Extract the executed content root from a manifest.
   For force-authorised runs, this is :executed-content-root in the FA section.
   For normal runs, it is the baseline :benchmark/content-root."
  [manifest]
  (or (get-in manifest [:execution/force-authorisation :executed-content-root])
      (:benchmark/content-root manifest)))

(def ^:private exact-scope-keys
  [:benchmark/content-root
   :benchmark/model-root
   :execution/model-instance-root
   :execution/plan-root
   :execution/parameter-domain-root
   :execution/sampling-policy-root
   :execution/generated-case-set-root
   :benchmark/evaluation-policy-root
   :schema-version])

(defn exact-replication-scope?
  "True when two complete manifests are from the same exact execution scope.
   Required for direct byte-identical outcome-hash comparison.

   All scope identity fields must be present on both manifests. This makes the
   predicate safe for externally loaded manifests: matching absent roots never
   qualify as exact replication. The predicate compares effective execution
   scope only — not authorisation provenance — so independently authorised
   reproductions of the same branch can classify as exact replication."
  [a b]
  (let [root-keys (disj (set exact-scope-keys) :schema-version)]
    (and (= schema-version (:schema-version a) (:schema-version b))
         (every? #(and (hash-prefix-valid? (get a %))
                       (hash-prefix-valid? (get b %)))
                 root-keys)
         (hash-prefix-valid? (executed-content-root a))
         (hash-prefix-valid? (executed-content-root b))
         (= (:execution/baseline a) (:execution/baseline b))
         (= (:execution/variation-roots a) (:execution/variation-roots b))
         (every? #(= (get a %) (get b %)) exact-scope-keys)
         (= (executed-content-root a) (executed-content-root b)))))

(defn exact-execution-scope?
  "Alias for exact-replication-scope?.  Same semantics."
  [a b]
  (exact-replication-scope? a b))

(defn same-authorisation-provenance?
  "True when two manifests share the same force-authorisation provenance.
   Checks the authorisation, reservation, and consumption identity fields
   inside :execution/force-authorisation.

   Returns true when both manifests lack an FA section.
   Returns false when one has an FA section and the other does not.
   Symmetric."
  [a b]
  (let [fa-a (:execution/force-authorisation a)
        fa-b (:execution/force-authorisation b)]
    (if (and (nil? fa-a) (nil? fa-b))
      true
      (and (some? fa-a) (some? fa-b)
           (= (:authorisation-hash fa-a) (:authorisation-hash fa-b))
           (= (:reservation-hash fa-a) (:reservation-hash fa-b))
           (= (:consumption-key fa-a) (:consumption-key fa-b))
           (= (:execution-attempt-id fa-a) (:execution-attempt-id fa-b))))))

(defn sampling-comparison-scope?
  "True when two manifests share the same model, parameter domain and
   sampling policy but generated independent case sets.

   Structural root equality (content-root, parameter-domain-root,
   sampling-policy-root) is used instead of byte-identical hashes,
   because independent case generation legitimately differs at the
   realized-case-set level while remaining comparable by outcome roots."
  [a b]
  (and (= (:benchmark/content-root a) (:benchmark/content-root b))
       (= (:execution/parameter-domain-root a) (:execution/parameter-domain-root b))
       (= (:execution/sampling-policy-root a) (:execution/sampling-policy-root b))
       (not= (:execution/generated-case-set-root a) (:execution/generated-case-set-root b))))

(defn controlled-variation-scope?
  "Recognize an explicitly declared controlled variation over one pinned
   baseline. Every fixed-variable root must match; at least one declared
   changed-variable root must differ. The baseline identity and policy are
   exact and versioned, never resolved through a moving alias."
  [a b]
  (let [baseline (:execution/baseline a)
        changed (:baseline/changed-variables baseline)
        fixed (:baseline/fixed-variables baseline)
        va (:execution/variation-roots a)
        vb (:execution/variation-roots b)]
    (and (benchmark-model/valid-baseline-reference? baseline)
         (= baseline (:execution/baseline b))
         (= :comparison/controlled-variation (:baseline/comparison-policy baseline))
         (seq changed)
         (every? #(and (hash-ref/valid-sha256-ref? (get va %))
                       (hash-ref/valid-sha256-ref? (get vb %))) changed)
         (every? (fn [[variable pinned-root]]
                   (and (= pinned-root (get va variable))
                        (= pinned-root (get vb variable))))
                 fixed)
         (some #(not= (get va %) (get vb %)) changed)
         (= (:benchmark/model-root a) (:benchmark/model-root b))
         (= (:execution/parameter-domain-root a) (:execution/parameter-domain-root b))
         (= (:execution/sampling-policy-root a) (:execution/sampling-policy-root b)))))

(defn- baseline-scope-valid?
  [a b]
  (let [ba (:execution/baseline a) bb (:execution/baseline b)]
    (cond
      (and (nil? ba) (nil? bb)) true
      (or (nil? ba) (nil? bb)) false
      (not= ba bb) false
      :else
      (let [fixed (keys (:baseline/fixed-variables ba))
            variables (set (concat fixed (:baseline/changed-variables ba)))
            va (:execution/variation-roots a)
            vb (:execution/variation-roots b)]
        (and (benchmark-model/valid-baseline-reference? ba)
             (= variables (set (keys va)) (set (keys vb)))
             (every? hash-ref/valid-sha256-ref? (vals va))
             (every? hash-ref/valid-sha256-ref? (vals vb))
             (every? (fn [variable]
                       (let [pinned-root (get-in ba [:baseline/fixed-variables variable])]
                         (and (= pinned-root (get va variable))
                              (= pinned-root (get vb variable)))))
                     fixed))))))

(defn related-model-scope?
  "True when two manifests share the same primary model root but may
   differ in any other component. Outcomes must not be grouped as
   directly replicated results."
  [a b]
  (= (:benchmark/model-root a) (:benchmark/model-root b)))

(defn classify-outcome-compatibility
  "Classify the comparison scope between two outcome manifests.
   Symmetric: (classify-outcome-compatibility a b) == (classify b a).
   
   Returns :exact-replication | :controlled-variation | :independent-sampling | :model-corroboration
           | :incompatible-scope"
  [a b]
  (cond
    (not (baseline-scope-valid? a b)) :incompatible-scope
    (exact-replication-scope? a b) :exact-replication
    (controlled-variation-scope? a b) :controlled-variation
    (sampling-comparison-scope? a b) :independent-sampling
    (and (related-model-scope? a b)
         (some? (:benchmark/evaluation-policy-root a))
         (some? (:benchmark/evaluation-policy-root b))) :model-corroboration
    :else :incompatible-scope))

(defn compatible-outcomes?
  "Boolean wrapper: true when two manifests are in the same comparison scope
   (any level except :incompatible-scope)."
  [a b]
  (not= :incompatible-scope
        (classify-outcome-compatibility a b)))

(defn- hash-prefix-valid?
  "True when v is a sha256: prefixed hash string (the canonical encoding)."
  [v]
  (and (string? v) (re-matches #"sha256:[0-9a-f]{64}" v)))

(def ^:private scope-ref-output-semantics
  "AUTHORITATIVE output-resolution registry for typed research scope refs.

   This is the single source of truth that maps every admitted v2 scope-ref
   to exactly one output-resolution semantic.  It must be kept in step with
   command/valid-command-scope-refs; `scope-registry-complete?` asserts
   exhaustiveness so the two cannot silently diverge.

   Each value is one of:
     {:output? true  :root-key <manifest-key>}  — produces one manifest root
     {:output? false :reason :contextual}        — purely contextual, no direct
                                                   manifest output

   Every ref in every admitted kind is classified here:
     :research-scope/analysis  — incentive analyses each produce an outcome root
     :research-scope/dimension — consensus dimensions expand to their own root
                                  (or share the incentive root for participants)
     :research-scope/artifact  — artifact selection is contextual; no direct root
     :research-scope/model     — model selection is contextual; no direct root"
  (let [analysis {:research-analysis/incentive
                  {:output? true :root-key :outcomes/incentive-root}
                  :research-analysis/incentive-compatibility
                  {:output? true :root-key :outcomes/incentive-compatibility-root}}
        dimension {:incentives/participants
                   {:output? true :root-key :outcomes/incentive-root}
                   :incentives/strategies
                   {:output? true :root-key :outcomes/incentives-strategies-root}
                   :incentives/coalitions
                   {:output? true :root-key :outcomes/incentives-coalitions-root}}
        contextual {:output? false :reason :contextual}]
    {:research-scope/analysis  (into {} (map (fn [[k v]] [k v])) analysis)
     :research-scope/dimension (into {} (map (fn [[k v]] [k v])) dimension)
     :research-scope/artifact  (into {} (map (fn [ref] [ref contextual])
                                             (get command/valid-command-scope-refs
                                                  :research-scope/artifact #{})))
     :research-scope/model     (into {} (map (fn [ref] [ref contextual])
                                             (get command/valid-command-scope-refs
                                                  :research-scope/model #{})))}))

(defn- scope-ref-semantic
  "Return the output-resolution semantic for a typed scope-ref
   {:kind kw :ref kw}, or nil when it is not a recognised scope-ref."
  [scope-ref]
  (get-in scope-ref-output-semantics
          [(:kind scope-ref) (:ref scope-ref)]))

(defn scope-registry-complete?
  "True when every scope-ref admitted by command/valid-command-scope-refs
   has exactly one declared output-resolution semantic in this registry.

   This is the exhaustiveness invariant: the scope validator (research
   command) and the output resolver (outcome manifest) must not each know
   a separate, drifting subset of the vocabulary."
  []
  (every?
   (fn [[kind refs]]
     (every? (fn [ref]
               (and (contains? scope-ref-output-semantics kind)
                    (contains? (get scope-ref-output-semantics kind) ref)))
             refs))
   command/valid-command-scope-refs))

(def ^:private command-output-roots
  "Maps output domain identifiers (legacy keywords for v1) to manifest
   root keys.  :operational is the baseline always-required domain.
   v2 typed scope-refs are resolved via scope-ref-output-semantics."
  {:operational :outcomes/operational-root
   :incentive :outcomes/incentive-root
   :incentive-compatibility :outcomes/incentive-compatibility-root})

(defn- requested-output-domains
  "Return the baseline (:operational) and include-selected output
   domains for a command.  Handles both v1 (:command/include) and
   v2 (:command/includes) formats."
  [research-command]
  (let [sv (:schema-version research-command)]
    (if (= command/schema-version-v2 sv)
      (into #{:operational}
            (map (fn [sr] [(:kind sr) (:ref sr)])
                 (:command/includes research-command)))
      (into #{:operational} (:command/include research-command)))))

(defn- resolve-output-root-key
  "Resolve a domain identifier (legacy keyword or [kind ref] vector)
   to a manifest root key via the appropriate mapping.
   A contextual scope-ref (no direct output) resolves to :no-direct-output."
  [domain]
  (cond
    (keyword? domain)
    (get command-output-roots domain)

    (vector? domain)
    (let [{:keys [output? root-key]} (scope-ref-semantic
                                      {:kind (first domain) :ref (second domain)})]
      (cond
        output? root-key
        :else :no-direct-output))

    :else nil))

(defn outcome-complete-for-command?
  "Validate that manifest contains every valid output root requested by a
   validated research command. The command root must bind the manifest to that
   exact command artifact; include domains require their corresponding output
   roots, while unrequested domains remain optional.

   Handles both research-command.v1 and research-command.v2.

   Returns {:complete? bool :errors [string] :requested-domains #{...}}."
  [research-command manifest]
  (let [errors (atom [])
        command-validation (command/validate-command research-command)
        requested-domains (requested-output-domains research-command)]
    (when-not (:valid? command-validation)
      (swap! errors into (map #(str "invalid research command: " %)
                              (:errors command-validation))))
    (when-not (= (:command/hash research-command)
                 (:execution/command-root manifest))
      (swap! errors conj "manifest :execution/command-root does not bind the research command"))
    (doseq [domain requested-domains]
      (let [resolution (resolve-output-root-key domain)]
        (cond
          (= resolution :no-direct-output)
          nil ;; contextual scope-ref: no direct manifest output required

          (some? resolution)
          (let [root (get manifest resolution)]
            (when-not (hash-prefix-valid? root)
              (swap! errors conj (str "missing or invalid " resolution
                                      " required by command domain " domain))))

          :else
          (swap! errors conj (str "unsupported command include domain " domain)))))
    {:complete? (empty? @errors)
     :errors @errors
     :requested-domains requested-domains}))

(defn exact-claim-scope?
  "True when executions share exact operational scope, command semantic identity,
   and request-defining semantic commitments. Command hashes need not match:
   independent reproductions may use separately constructed command artifacts
   with the same include semantics."
  [manifest-a command-a manifest-b command-b]
  (and (exact-execution-scope? manifest-a manifest-b)
       (:valid? (command/validate-command command-a))
       (:valid? (command/validate-command command-b))
       (command/same-semantic-command? command-a command-b)
       (= (:evidence/semantic-commitments manifest-a)
          (:evidence/semantic-commitments manifest-b))))

(defn identical-outcome?
  "True when two complete, exact-claim-scope executions produced identical
   applicable output roots. Scope equality alone intentionally does not imply
   this result equality."
  [manifest-a command-a manifest-b command-b]
  (let [complete-a (outcome-complete-for-command? command-a manifest-a)
        complete-b (outcome-complete-for-command? command-b manifest-b)
        domains (:requested-domains complete-a)]
    (and (:complete? complete-a)
         (:complete? complete-b)
         (= domains (:requested-domains complete-b))
         (exact-claim-scope? manifest-a command-a manifest-b command-b)
         (every? (fn [domain]
                   (let [resolution (resolve-output-root-key domain)]
                     (cond
                       (= resolution :no-direct-output)
                       true ;; contextual scope-ref: no direct root to compare

                       (some? resolution)
                       (= (get manifest-a resolution)
                          (get manifest-b resolution))

                       :else
                       false)))
                 domains))))

(def ^:const hash-bearing-root-keys
  "Top-level manifest keys that must carry a valid sha256: hash when present.
   Shared by pre-application-checks and validate-manifest so both gates apply
   the same, complete hash-encoding rule."
  [:benchmark/content-root
   :benchmark/model-root
   :benchmark/evaluation-policy-root
   :execution/model-instance-root
   :execution/plan-root
   :execution/parameter-domain-root
   :execution/sampling-policy-root
   :execution/generated-case-set-root
   :execution/realised-parameter-set-root
   :execution/command-root
   :evidence/dimension-support-root
   :outcomes/operational-root
   :outcomes/incentive-root
   :outcomes/incentive-compatibility-root
   :outcomes/incentives-strategies-root
   :outcomes/incentives-coalitions-root])

(def ^:const force-authorisation-hash-keys
  "Hash-bearing fields inside :execution/force-authorisation."
  [:authorisation-hash :consumption-key :reservation-hash
   :branch-descriptor-hash :baseline-content-root :executed-content-root])

(defn- check-hash-fields!
  "Append an error for every hash-bearing top-level key present in m whose
   value is not a valid sha256: hash."
  [errors m]
  (doseq [k hash-bearing-root-keys
          :let [v (get m k)]
          :when (some? v)
          :when (not (hash-prefix-valid? v))]
    (swap! errors conj (str k " is not a valid sha256: hash: " v)))
  errors)

(defn- check-force-authorisation!
  "Validate the :execution/force-authorisation section, if present."
  [errors manifest]
  (when-let [fa (:execution/force-authorisation manifest)]
    (when-not (map? fa)
      (swap! errors conj ":execution/force-authorisation must be a map"))
    (doseq [k [:authorisation-hash :reservation-hash :consumption-key
               :execution-attempt-id :status]]
      (when (nil? (get fa k))
        (swap! errors conj (str ":execution/force-authorisation missing :"
                                (name k)))))
    (doseq [k force-authorisation-hash-keys
            :let [v (get fa k)]
            :when (some? v)
            :when (not (hash-prefix-valid? v))]
      (swap! errors conj (str ":execution/force-authorisation." (name k)
                              " is not a valid sha256: hash: " v))))
  errors)

(defn- check-theorem-conclusion-hashes!
  "Validate per-entry hashes in :outcomes/theorems and :outcomes/conclusions."
  [errors manifest]
  (doseq [t (:outcomes/theorems manifest)
          :when (map? t)]
    (when-not (hash-prefix-valid? (:theorem/hash t))
      (swap! errors conj (str "invalid :theorem/hash in :outcomes/theorems: "
                              (:theorem/hash t)))))
  (doseq [c (:outcomes/conclusions manifest)
          :when (map? c)]
    (when-not (hash-prefix-valid? (:conclusion/hash c))
      (swap! errors conj (str "invalid :conclusion/hash in :outcomes/conclusions: "
                              (:conclusion/hash c)))))
  errors)

(defn pre-application-checks
  "Pre-application validation: verify that an outcome manifest is valid
   and ready for benchmark execution.
   
   Checks that must pass BEFORE a benchmark run can proceed:
     1. Schema version is recognised
     2. Content root is present (model identity)
     3. Model root is present (model version pinning)
     4. Evaluation policy root is present (scoring policy)
     5. Execution fields are present (parameter domain, sampling policy,
        generated case set — required for execution traceability)
     6. Status is set (benchmark lifecycle state)
     7. Every present identity and execution root (content, model,
        evaluation-policy, model-instance, plan, parameter-domain,
        sampling-policy, realised-parameter-set, generated-case-set,
        command, and the three outcome roots) carries a valid sha256:
        hash encoding, and any :execution/force-authorisation section
        and :outcomes/theorems / :outcomes/conclusions entries carry
        valid hashes
     8. :outcome-hashes exactly matches the derived projection from
        top-level fields (when :outcome-hashes is present)
   
   Unlike validate-manifest (post-hoc), this does NOT require a
   pre-computed outcome-hash — the hash is a result, not a precondition.
   
   Returns {:pre-application-valid? bool :errors [string]}."
  [manifest]
  (let [errors (atom [])]
    (when-not (= schema-version (:schema-version manifest))
      (swap! errors conj (str "expected schema-version " schema-version
                              " got " (:schema-version manifest))))
    (when-not (some? (:benchmark/content-root manifest))
      (swap! errors conj "missing :benchmark/content-root"))
    (when-not (some? (:benchmark/model-root manifest))
      (swap! errors conj "missing :benchmark/model-root"))
    (when-not (some? (:benchmark/evaluation-policy-root manifest))
      (swap! errors conj "missing :benchmark/evaluation-policy-root (required for scoring)"))
    (when-not (some? (:execution/parameter-domain-root manifest))
      (swap! errors conj "missing :execution/parameter-domain-root"))
    (when-not (some? (:execution/sampling-policy-root manifest))
      (swap! errors conj "missing :execution/sampling-policy-root"))
    (when-not (some? (:execution/generated-case-set-root manifest))
      (swap! errors conj "missing :execution/generated-case-set-root"))
    (let [exec-st (:execution/status manifest)]
      (when-not exec-st
        (swap! errors conj "missing :execution/status"))
      (when (and exec-st (not (contains? execution-statuses exec-st)))
        (swap! errors conj (str "invalid execution/status: " exec-st))))
    ;; ── Hash encoding of all identity and execution roots ──────────
    (check-hash-fields! errors manifest)
    ;; ── Force-authorisation section ─────────────────────────────────
    (check-force-authorisation! errors manifest)
    ;; ── Theorem and conclusion per-entry hashes ─────────────────────
    (check-theorem-conclusion-hashes! errors manifest)
    ;; ── Derived outcome-hashes consistency ──────────────────────────
    (when (some? (:outcome-hashes manifest))
      (let [derived (derive-outcome-hashes manifest)]
        (if (nil? derived)
          (swap! errors conj ":outcome-hashes present but no hierarchical fields found")
          (when-not (= (:outcome-hashes manifest) derived)
            (swap! errors conj (str ":outcome-hashes mismatch: declared "
                                    (pr-str (:outcome-hashes manifest))
                                    " derived " (pr-str derived)))))))
    {:pre-application-valid? (empty? @errors) :errors @errors}))

(defn cross-artifact-roots-consistent?
  "Pre-condition: verify that a registry entry and outcome manifest
   agree on content-root and model-root.
   
   Returns {:consistent? bool :mismatches [{:field field :entry-value v :manifest-value v}]}."
  [registry-entry outcome-manifest]
  (let [pairs [[:benchmark/content-root :benchmark/content-root]
               [:benchmark/model-root :benchmark/model-root]
               [:benchmark/evaluation-policy-root :benchmark/evaluation-policy-root]]
        mismatches (vec (keep (fn [[entry-key manifest-key]]
                                (let [ev (get registry-entry entry-key)
                                      mv (get outcome-manifest manifest-key)]
                                  (when (not= ev mv)
                                    {:field entry-key
                                     :entry-value ev
                                     :manifest-value mv})))
                              pairs))]
    {:consistent? (empty? mismatches) :mismatches mismatches}))

(defn validate-manifest
  "Standalone validator for a loaded outcome manifest.
   Recomputes the outcome hash, checks required fields, verifies
   that :outcome-hashes exactly matches the derived projection,
   and rejects unknown top-level keys.

   Returns {:valid? bool :errors [string]}."
  [manifest]
  (let [errors (atom [])]
    (when-not (= schema-version (:schema-version manifest))
      (swap! errors conj (str "expected schema-version " schema-version
                              " got " (:schema-version manifest))))
    (when-not (some? (:benchmark/content-root manifest))
      (swap! errors conj "missing :benchmark/content-root"))
    (when-not (some? (:benchmark/model-root manifest))
      (swap! errors conj "missing :benchmark/model-root"))
    ;; ── Hash encoding of all identity and execution roots ──────────
    (check-hash-fields! errors manifest)
    ;; ── Force-authorisation section ─────────────────────────────────
    (check-force-authorisation! errors manifest)
    ;; ── Theorem and conclusion per-entry hashes ─────────────────────
    (check-theorem-conclusion-hashes! errors manifest)
    ;; ── Reject unknown top-level keys ───────────────────────────────
    (doseq [k (keys manifest)
            :when (not (contains? valid-manifest-keys k))]
      (swap! errors conj (str "unknown manifest key: " (pr-str k))))
    ;; ── Hash projection integrity ───────────────────────────────────
    (when (some? (:benchmark-outcome/hash manifest))
      (let [projection (hash-projection manifest)
            computed (hash-ref/sha256-ref (hc/domain-hash :benchmark-outcome projection))]
        (when-not (= computed (:benchmark-outcome/hash manifest))
          (swap! errors conj (str "outcome-hash mismatch: declared "
                                  (:benchmark-outcome/hash manifest)
                                  " computed " computed)))))
    ;; ── Derived outcome-hashes exact match ──────────────────────────
    (when (some? (:outcome-hashes manifest))
      (let [derived (derive-outcome-hashes manifest)]
        (if (nil? derived)
          (swap! errors conj ":outcome-hashes present but no hierarchical fields found")
          (when-not (= (:outcome-hashes manifest) derived)
            (swap! errors conj (str ":outcome-hashes mismatch: declared "
                                    (pr-str (:outcome-hashes manifest))
                                    " derived " (pr-str derived)))))))
    {:valid? (empty? @errors) :errors @errors}))

(defn validate-manifest-against-model
  "Validate a manifest in the context of the exact selected model artifact.

   Structural validation alone can verify that a baseline descriptor is
   well-formed, but cannot prove that its id, version, and root belong to the
   selected model. This contextual check resolves only the exact id/version;
   it does not accept moving aliases such as :latest."
  [manifest model]
  (let [base-result (validate-manifest manifest)
        model-result (benchmark-model/validate-model model)
        baseline (:execution/baseline manifest)
        selected (when baseline
                   (try
                     (benchmark-model/select-baseline model
                                                      (:baseline/id baseline)
                                                      (:baseline/version baseline))
                     (catch Exception _ nil)))
        errors (cond-> (into (vec (:errors base-result))
                             (when-not (:valid? model-result)
                               ["selected benchmark model artifact is invalid"]))
                 (not= (:model/hash model) (:benchmark/model-root manifest))
                 (conj "manifest model root does not match selected model")
                 (and baseline (nil? selected))
                 (conj "execution baseline id/version does not resolve in selected model")
                 (and baseline selected (not= baseline selected))
                 (conj "execution baseline descriptor differs from selected model pin"))]
    {:valid? (empty? errors) :errors errors
     :resolved-baseline selected}))

(defn semantic-commitment
  "Lookup a semantic commitment from the evidence section by key."
  [manifest key]
  (get-in manifest [:evidence/semantic-commitments key]))
