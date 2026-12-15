(ns resolver-sim.research.relationship-determination
  "Canonical determinations of researcher relationships, admitted through the
   existing subject-decision protocol.

   A determination is a signed `subject-decision.v2` over a rooted determination
   body. It binds the pair, the relationship type, the activity, the determining
   principal, the evidence roots and the evidence lifecycle (created, published,
   available to the pair, examined by the determiner), its own temporal
   applicability, and (for a correction) the determination it supersedes.

   Reused: `resolver-sim.assurance.subject-decisions` (policy, signing context,
   authenticated replay, checkpoints), `responsibility-consent`'s signature
   operations and pinned validation-root pattern, and
   `resolver-sim.benchmark.proof-of-possession` for possession status.

   New here, and only here: the typed rules the existing protocol does not
   express: non-party and conflict conditions for the determiner, evidence
   identity, evidence lifecycle ordering, support of the relationship type by
   the evidence, and correction justification.

   Evidence is synthetic. It is admissible for simulation qualification and
   adversarial control. It establishes no real-world independence, no
   production authority and no authenticity of external evidence."
  (:require [resolver-sim.assurance.subject-decisions :as sd]
            [resolver-sim.benchmark.proof-of-possession :as possession]
            [resolver-sim.research.responsibility-consent :as consent]))

(def determination-schema "researcher-relationship-determination.v1")
(def evidence-schema "researcher-relationship-evidence.v1")
(def verifier-schema "researcher-relationship-determination-verifier.v1")

(def validation-method
  "The pinned, versioned checks. Hashed into the policy's validation root."
  {:schema verifier-schema
   :version 1
   :checks [:subject-identity :pair-shape :non-party-determiner :determiner-conflicts
            :evidence-presence :evidence-identity :evidence-lifecycle
            :determiner-possession :evidence-supports-relationship
            :correction-justification :correction-not-premature]})

(def validation-root (sd/root verifier-schema validation-method))

(def ^:private supported-types #{:common-control :financial-interest})

(defn evidence-artifact
  "A content-addressed synthetic statement: each principal's value of the shared
   property (organisation for common control, interest for financial interest)
   as of `as-of`. `source` names where the statement came from, so the premise is
   never silently treated as researcher knowledge."
  [{:keys [as-of source statements]}]
  (let [body {:evidence/schema evidence-schema
              :evidence/source source
              :evidence/as-of as-of
              :evidence/statements (into (sorted-map) statements)}]
    (assoc body :evidence/root (sd/root evidence-schema body))))

(defn- evidence-identity-ok? [store root]
  (let [artifact (get store root)]
    (and (map? artifact)
         (= root (:evidence/root artifact))
         (= root (sd/root evidence-schema (dissoc artifact :evidence/root))))))

(defn determination-subject
  "Rooted determination subject. `lifecycle` is one entry per evidence root:
   {:evidence/root .. :evidence/created-at .. :evidence/published-at ..
    :evidence/available-to [principal refs] :evidence/examined-by [principal refs]}."
  [{:keys [activity-root pair relationship-type determiner as-of valid-from valid-until
           evidence-roots lifecycle supersedes-root conflicts conflict-basis status]}]
  (sd/rooted determination-schema
             {:domain :prf/research
              :purpose :prf/accountability
              :determination/body
              {:determination/schema determination-schema
               :determination/activity-root activity-root
               :determination/relationship-type relationship-type
               :determination/pair (vec (sort pair))
               :determination/determiner determiner
               :determination/status (or status :verified)
               :determination/as-of as-of
               :determination/valid-from valid-from
               :determination/valid-until valid-until
               :determination/evidence-roots (vec (sort evidence-roots))
               :determination/evidence-lifecycle (vec (sort-by :evidence/root lifecycle))
               :determination/supersedes-root supersedes-root
               :determination/determiner-conflicts (vec conflicts)
               :determination/conflict-basis conflict-basis}}))

(defn build-policy
  "Pin the determination policy for one scope and one reviewer (the determining
   authority). The ratifier is required by the protocol and is not used to
   determine relationships."
  [{:keys [scope reviewer ratifier]}]
  (sd/policy consent/signature-operations
             {:domain :prf/research :purpose :prf/accountability :scope scope
              :subject-schema determination-schema
              :validation-root validation-root
              :reviewer reviewer :ratifier ratifier}))

(defn- body [subject] (:determination/body subject))

(defn- statement-values
  "Values of each principal in `pair` across the evidence roots (nil if absent)."
  [store roots pair]
  (let [statements (apply merge {} (map #(get-in store [% :evidence/statements]) roots))]
    (mapv #(get statements %) pair)))

(defn- pair-shape-ok? [{pair :determination/pair}]
  (and (vector? pair) (= 2 (count pair)) (= 2 (count (set pair)))
       (every? #(and (string? %) (seq %)) pair)))

(defn- lifecycle-violation [b]
  (let [determiner (:determination/determiner b)
        as-of (:determination/as-of b)
        pair (set (:determination/pair b))
        by-root (into {} (map (juxt :evidence/root identity))
                      (:determination/evidence-lifecycle b))
        roots (:determination/evidence-roots b)]
    (cond
      (not (every? #(contains? by-root %) roots)) :evidence-lifecycle-incomplete
      (some (fn [r] (let [e (by-root r)]
                      (or (> (:evidence/created-at e) (:evidence/published-at e))
                          (> (:evidence/published-at e) as-of))))
            roots)
      :evidence-not-published
      (some (fn [r] (not (every? (set (:evidence/available-to (by-root r))) pair))) roots)
      :evidence-not-available-to-pair
      :else
      (when (some (fn [r]
                    (let [examined? (some #{determiner} (:evidence/examined-by (by-root r)))
                          status (if examined? :established :not-established)]
                      (not (:proof-of-possession/required-satisfied?
                            (possession/evaluate :required status)))))
                  roots)
        :determiner-possession-not-established))))

(defn- support-violation
  "Whether the cited evidence supports the determination. An original determination
   requires the pair to share the value. A correction requires an earlier,
   supported determination it supersedes, a later as-of, evidence on which the
   pair no longer shares the value, and an effective date no earlier than its own
   as-of (`:correction-premature` otherwise)."
  [b store subjects]
  (let [pair (:determination/pair b)
        roots (:determination/evidence-roots b)
        values (statement-values store roots pair)
        superseded (:determination/supersedes-root b)]
    (cond
      (not (contains? supported-types (:determination/relationship-type b)))
      :unsupported-relationship-type
      (nil? superseded)
      (when-not (and (every? some? values) (apply = values))
        :evidence-does-not-support-relationship)
      :else
      (let [original (get subjects superseded)
            ob (some-> original body)]
        (cond
          (nil? ob) :correction-target-unknown
          (not= (:determination/pair ob) pair) :correction-target-mismatch
          (not= (:determination/relationship-type ob) (:determination/relationship-type b))
          :correction-target-mismatch
          ;; A correction takes effect no earlier than the moment it was determined
          ;; (and so no earlier than its evidence was published). Otherwise it would
          ;; retrospectively justify evaluations made before it existed.
          (not (and (integer? (:determination/valid-from b))
                    (>= (:determination/valid-from b) (:determination/as-of b))))
          :correction-premature
          :else
          (let [original-values (statement-values store (:determination/evidence-roots ob) pair)]
            (when-not (and (every? some? original-values) (apply = original-values)
                           (every? some? values) (not (apply = values))
                           (> (:determination/as-of b) (:determination/as-of ob))
                           (every? (fn [r] (> (get-in store [r :evidence/as-of] 0)
                                              (:determination/as-of ob)))
                                   roots))
              :correction-not-justified)))))))

(defn subject-violation
  "The first typed rule the determination breaks, or nil. Independent of the
   authenticated replay, so a rejection names its rule."
  [subject subjects store]
  (let [b (body subject)
        determiner (:determination/determiner b)
        pair (set (:determination/pair b))
        roots (:determination/evidence-roots b)]
    (cond
      (not (pair-shape-ok? b)) :invalid-pair
      (contains? pair determiner) :determiner-is-relationship-party
      (some (fn [c] (and (some #{determiner} (:subjects c))
                         (some pair (:subjects c))))
            (:determination/determiner-conflicts b))
      :determiner-conflict
      (empty? roots) :evidence-missing
      (not (every? #(contains? store %) roots)) :evidence-not-found
      (not (every? #(evidence-identity-ok? store %) roots)) :evidence-tampered
      (lifecycle-violation b) (lifecycle-violation b)
      :else (support-violation b store subjects))))

(defn binding-violation
  "Whether an accepted determination `body` may govern a relationship for
   `activity-root`, `relationship-type` and the principal `pair` it is applied to.
   A determination is scoped: one for another activity, type or pair never
   governs this one. Returns a typed reason or nil."
  [body {:keys [activity-root relationship-type pair]}]
  (cond
    (not= activity-root (:determination/activity-root body)) :determination-activity-mismatch
    (not= relationship-type (:determination/relationship-type body)) :determination-type-mismatch
    (not= (set pair) (set (:determination/pair body))) :determination-pair-mismatch))

(defn verifier
  "The determination verifier for one replay. Its report is derived from the
   subject, the pinned scope, and the evidence and subjects it was given."
  [{:keys [scope subjects evidence-store]}]
  (with-meta
    (fn [subject]
      {:verified? (= (:artifact/root subject) (sd/artifact-root subject))
       :eligible? (nil? (subject-violation subject subjects evidence-store))
       :scope scope
       :evidence/root (:artifact/root subject)})
    {:validation/root validation-root}))

(defn verify-history
  "Replay a determination history under the pinned policy and return one result
   per subject root: `{:status :accepted :body ..}` or `{:status :rejected
   :reason ..}`. A rule violation names its own reason. A failed authenticated
   replay (for example an unauthorised signer) rejects every subject, because
   the history is then not authentic. Fails closed."
  [{:keys [policy history checkpoint subjects evidence-store]}]
  (let [reproduced? (= (:artifact/root policy)
                       (:artifact/root (build-policy {:scope (:scope policy)
                                                      :reviewer (:reviewer policy)
                                                      :ratifier (:ratifier policy)})))]
    (if-not reproduced?
      (into {} (map (fn [r] [r {:status :rejected :reason :policy-root-not-reproduced}])
                    (keys subjects)))
      (let [typed (into {} (map (fn [[r s]] [r (subject-violation s subjects evidence-store)]))
                        subjects)
            replay (try
                     {:state (sd/reconstruct-at consent/signature-operations policy
                                                (verifier {:scope (:scope policy)
                                                           :subjects subjects
                                                           :evidence-store evidence-store})
                                                subjects history checkpoint)}
                     (catch clojure.lang.ExceptionInfo e
                       {:error (or (some-> (ex-message e) keyword) :verification-failed)}))]
        (into {}
              (map (fn [[r s]]
                     [r (cond
                          (typed r) {:status :rejected :reason (typed r)}
                          (:error replay) {:status :rejected :reason (:error replay)}
                          (get-in (:state replay) [:decisions r])
                          {:status :accepted :body (body s)}
                          :else {:status :rejected :reason :not-accepted})]))
              subjects)))))

(defn accept-determinations
  "Generate a history by signing each determination, in order, with `private-key`.
   This is the canonical generator used to regenerate fixtures; the reference only
   verifies histories. Each determination is appended only after the existing
   replay accepts it."
  [{:keys [policy determinations private-key evidence-store]}]
  (reduce
   (fn [{:keys [history subjects]} subject]
     (let [subjects' (assoc subjects (:artifact/root subject) subject)
           v (verifier {:scope (:scope policy) :subjects subjects'
                        :evidence-store evidence-store})
           state (sd/reconstruct consent/signature-operations policy v subjects' history)
           request (sd/decision policy state v subject :accept)
           signed (sd/sign-decision consent/signature-operations request private-key)]
       {:history (sd/append consent/signature-operations policy v subjects' history signed)
        :subjects subjects'}))
   {:history [] :subjects {}}
   determinations))

(defn checkpoint-of
  "The checkpoint a history must commit to (detects truncation)."
  [{:keys [policy subjects evidence-store history]}]
  (let [state (sd/reconstruct consent/signature-operations policy
                              (verifier {:scope (:scope policy) :subjects subjects
                                         :evidence-store evidence-store})
                              subjects history)]
    {:history/root (:history/root state) :sequence (:sequence state)}))
