(ns resolver-sim.research.remediation-verification
  "Narrow, verifier-owned remediation replay contract.

   A producer's claimed status is never accepted. The caller supplies a
   verifier registry pinned by its trust configuration; the selected verifier
   recomputes the effect from the evidence before a record can be verified.
   This module does not assert that a verifier is authoritative or that a
   repaired system is safe outside the recorded scope."
  (:require [clojure.set :as set]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as reference]))

(def schema "prf/research-remediation-verification.v1")
(def statuses #{:verified :failed :not-comparable})
(def outcome-kinds #{:corrective-change :claim-scope-withdrawal})
(def fields #{:schema/version :remediation/outcome-kind :remediation/target-root
              :remediation/challenge-root :remediation/disposition-root
              :remediation/prior-revision-root :remediation/successor-revision-root
              :remediation/method-root :remediation/evidence-root
              :remediation/expected-effect-root :remediation/observed-effect-root
              :remediation/verifier-root :remediation/status
              :remediation/limitations :remediation/root})

(defn- root? [x] (reference/valid-sha256-ref? x))
(defn evidence-content-root [evidence]
  (reference/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_REMEDIATION_EVIDENCE_V1" evidence)))
(defn artifact-root [artifact]
  (reference/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_REMEDIATION_VERIFICATION_V1"
                          (dissoc artifact :remediation/root))))

(defn- sorted-distinct-roots? [values allow-empty?]
  (and (vector? values)
       (or allow-empty? (seq values))
       (= values (vec (sort (distinct values))))
       (every? root? values)))

(defn- valid-effect?
  "Bind the verifier result to a correction or an explicit, disjoint claim-scope delta.
   Withdrawal evidence lists withdrawn and retained proposition/scope roots."
  [outcome-kind effect]
  (and (map? effect)
       (= outcome-kind (:effect/kind effect))
       (case outcome-kind
         :corrective-change true
         :claim-scope-withdrawal
         (let [withdrawn (:effect/withdrawn-scope-roots effect)
               retained (:effect/retained-scope-roots effect)]
           (and (sorted-distinct-roots? withdrawn false)
                (sorted-distinct-roots? retained true)
                (empty? (set/intersection (set withdrawn) (set retained)))))
         false)))

(defn verify-remediation
  "Replay one exact remediation claim with a verifier selected from a
   separately pinned registry. The evidence payload must match evidence-root.
   Each registry entry is {:method-root root, :verifier-root root, :verify fn}.
   The callback receives the evidence payload and returns the recomputed
   effect value; neither its return status nor producer-supplied effects are
   trusted. A claim-scope-withdrawal result only establishes what the selected
   verifier can prove from evidence; it does not authenticate claimant consent
   unless that verifier's pinned method explicitly checks it. Unknown or
   mismatched verifier identities fail closed."
  [{:keys [outcome-kind target-root challenge-root disposition-root prior-revision-root
           successor-revision-root method-root evidence-root expected-effect
           evidence verifier-root limitations verifier-registry]}]
  (let [verifier (get verifier-registry verifier-root)
        ids-valid? (and (contains? outcome-kinds outcome-kind)
                        (every? root? [target-root challenge-root disposition-root
                                       prior-revision-root successor-revision-root
                                       method-root evidence-root verifier-root])
                        (map? verifier)
                        (= method-root (:method-root verifier))
                        (= verifier-root (:verifier-root verifier))
                        (fn? (:verify verifier))
                        (some? evidence)
                        (valid-effect? outcome-kind expected-effect)
                        (= evidence-root (evidence-content-root evidence)))
        replay (when ids-valid?
                 (try {:ok? true :effect ((:verify verifier) evidence)}
                      (catch Exception _ {:ok? false})))
        status (cond
                 (not ids-valid?) :not-comparable
                 (or (not (:ok? replay))
                     (not (some? (:effect replay)))) :failed
                 (= expected-effect (:effect replay)) :verified
                 :else :failed)
        observed (when (:ok? replay) (:effect replay))
        body {:schema/version schema
              :remediation/outcome-kind outcome-kind
              :remediation/target-root target-root
              :remediation/challenge-root challenge-root
              :remediation/disposition-root disposition-root
              :remediation/prior-revision-root prior-revision-root
              :remediation/successor-revision-root successor-revision-root
              :remediation/method-root method-root
              :remediation/evidence-root evidence-root
              :remediation/expected-effect-root
              (when (some? expected-effect)
                (reference/sha256-ref
                 (canonical/domain-hash "PRF_RESEARCH_REMEDIATION_EFFECT_V1" expected-effect)))
              :remediation/observed-effect-root
              (when (some? observed)
                (reference/sha256-ref
                 (canonical/domain-hash "PRF_RESEARCH_REMEDIATION_EFFECT_V1" observed)))
              :remediation/verifier-root verifier-root
              :remediation/status status
              :remediation/limitations (vec (sort (map str limitations)))}
        artifact (assoc body :remediation/root (artifact-root body))]
    {:valid? (= :verified status)
     :status status
     :errors (case status
               :verified []
               :not-comparable [:untrusted-or-mismatched-verifier]
               :failed [:independent-remediation-replay-failed])
     :artifact artifact}))

(declare validate-artifact)

(defn verify-artifact
  "Independently replay a persisted remediation artifact from the retrieved
   evidence payload and a trust-configured verifier registry. A producer's
   rooted `:verified` label is insufficient: schema, content-addressed evidence,
   verifier identity, method binding, expected effect and replayed effect are
   all checked again. The trust configuration must bind verifier-root to the
   reviewed executable/source; this function does not authenticate that
   external trust configuration."
  [artifact evidence verifier-registry]
  (try
    (let [shape (validate-artifact artifact)
          verifier-root (:remediation/verifier-root artifact)
          outcome-kind (:remediation/outcome-kind artifact)
          verifier (get verifier-registry verifier-root)
          binding-valid? (and (:valid? shape)
                              (= (:remediation/evidence-root artifact)
                                 (evidence-content-root evidence))
                              (map? verifier)
                              (= (:remediation/method-root artifact)
                                 (:method-root verifier))
                              (= verifier-root (:verifier-root verifier))
                              (contains? outcome-kinds outcome-kind)
                              (some? evidence)
                              (fn? (:verify verifier)))
          effect (when binding-valid?
                   ((:verify verifier) evidence))
          effect-root (when binding-valid?
                        (reference/sha256-ref
                         (canonical/domain-hash "PRF_RESEARCH_REMEDIATION_EFFECT_V1"
                                                effect)))
          expected-status (cond
                            (not binding-valid?) :not-comparable
                            (not (valid-effect? outcome-kind effect)) :failed
                            (not (some? effect)) :failed
                            (= effect-root (:remediation/expected-effect-root artifact))
                            :verified
                            :else :failed)
          errors (cond-> []
                   (not (:valid? shape)) (into (:errors shape))
                   (and (:valid? shape) (not binding-valid?))
                   (conj :evidence-or-verifier-binding-invalid)
                   (and binding-valid?
                        (not= effect-root (:remediation/observed-effect-root artifact)))
                   (conj :observed-effect-root-mismatch)
                   (and binding-valid?
                        (not= expected-status (:remediation/status artifact)))
                   (conj :persisted-status-mismatch)
                   (and binding-valid? (= :failed expected-status))
                   (conj :independent-remediation-replay-failed))]
      {:valid? (and binding-valid? (= :verified expected-status)
                    (= expected-status (:remediation/status artifact))
                    (= effect-root (:remediation/observed-effect-root artifact)))
       :status expected-status
       :errors errors
       :artifact/root (:remediation/root artifact)
       :replayed-effect-root effect-root})
    (catch Exception _
      {:valid? false :status :not-comparable
       :errors [:malformed-remediation-replay-input]})))

(defn validate-artifact [artifact]
  (let [errors (cond-> []
                 (not= fields (set (keys artifact))) (conj :invalid-fields)
                 (not= schema (:schema/version artifact)) (conj :unsupported-schema)
                 (not (contains? outcome-kinds (:remediation/outcome-kind artifact)))
                 (conj :invalid-outcome-kind)
                 (not (every? root? (map artifact [:remediation/target-root
                                                   :remediation/challenge-root
                                                   :remediation/disposition-root
                                                   :remediation/prior-revision-root
                                                   :remediation/successor-revision-root
                                                   :remediation/method-root
                                                   :remediation/evidence-root
                                                   :remediation/verifier-root
                                                   :remediation/root])))
                 (conj :invalid-root)
                 (not (contains? statuses (:remediation/status artifact)))
                 (conj :invalid-status)
                 (and (= :verified (:remediation/status artifact))
                      (not (and (root? (:remediation/expected-effect-root artifact))
                                (root? (:remediation/observed-effect-root artifact)))))
                 (conj :verified-effect-roots-required)
                 (and (= :verified (:remediation/status artifact))
                      (not= (:remediation/expected-effect-root artifact)
                            (:remediation/observed-effect-root artifact)))
                 (conj :verified-effect-roots-mismatch)
                 (not (and (vector? (:remediation/limitations artifact))
                           (every? string? (:remediation/limitations artifact))))
                 (conj :invalid-limitations)
                 (not= (:remediation/root artifact) (artifact-root artifact))
                 (conj :root-mismatch))]
    {:valid? (empty? errors) :errors errors}))
