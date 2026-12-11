(ns resolver-sim.research.method-verification
  "Replay method provenance against a caller-pinned verifier registry.

   A successful record means the selected verifier reproduced the expected
   result using the exact method, implementation, fixture and evidence roots.
   Trust in the registry-to-executable mapping remains external."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as reference]))

(def schema "prf/research-method-verification.v1")
(def statuses #{:verified :failed :not-comparable})
(def verification-classes #{:independent-reimplementation :same-implementation-replay})
(def fields
  #{:schema/version :method/target-root :method/policy-root :method/method-root
    :method/implementation-root :method/fixtures-root :method/evidence-root
    :method/expected-result-root :method/observed-result-root
    :method/verifier-root :method/verification-class :method/status
    :method/limitations :method/root})

(defn- root? [value] (reference/valid-sha256-ref? value))
(defn evidence-content-root [evidence]
  (reference/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_METHOD_EVIDENCE_V1" evidence)))
(defn artifact-root [artifact]
  (reference/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_METHOD_VERIFICATION_V1"
                          (dissoc artifact :method/root))))

(defn verify-method
  "Replay one method qualification using an explicitly pinned verifier.

   Registry entry shape:
   {:verifier-root root :method-root root :implementation-root root
    :fixtures-root root :verification-class :independent-reimplementation
    :verify (fn [evidence] result)}

   Same-implementation replay is recorded as not-comparable for closure: it
   demonstrates reproducibility, not independent method verification."
  [{:keys [target-root policy-root method-root implementation-root fixtures-root
           evidence-root evidence expected-result verifier-root
           trusted-method-verifier-root verifier-registry limitations]}]
  (let [verifier (get verifier-registry verifier-root)
        binding-valid? (and (every? root? [target-root policy-root method-root
                                           implementation-root fixtures-root
                                           evidence-root verifier-root])
                            (= verifier-root trusted-method-verifier-root)
                            (map? verifier)
                            (= verifier-root (:verifier-root verifier))
                            (= method-root (:method-root verifier))
                            (= implementation-root (:implementation-root verifier))
                            (= fixtures-root (:fixtures-root verifier))
                            (contains? verification-classes (:verification-class verifier))
                            (fn? (:verify verifier))
                            (some? evidence)
                            (some? expected-result)
                            (= evidence-root (evidence-content-root evidence)))
        replay (when binding-valid?
                 (try {:ok? true :result ((:verify verifier) evidence)}
                      (catch Exception _ {:ok? false})))
        independent? (= :independent-reimplementation (:verification-class verifier))
        status (cond
                 (not binding-valid?) :not-comparable
                 (not independent?) :not-comparable
                 (or (not (:ok? replay)) (not (some? (:result replay)))) :failed
                 (= expected-result (:result replay)) :verified
                 :else :failed)
        observed (when (:ok? replay) (:result replay))
        body {:schema/version schema
              :method/target-root target-root
              :method/policy-root policy-root
              :method/method-root method-root
              :method/implementation-root implementation-root
              :method/fixtures-root fixtures-root
              :method/evidence-root evidence-root
              :method/expected-result-root
              (when (some? expected-result)
                (reference/sha256-ref
                 (canonical/domain-hash "PRF_RESEARCH_METHOD_RESULT_V1" expected-result)))
              :method/observed-result-root
              (when (some? observed)
                (reference/sha256-ref
                 (canonical/domain-hash "PRF_RESEARCH_METHOD_RESULT_V1" observed)))
              :method/verifier-root verifier-root
              :method/verification-class (:verification-class verifier)
              :method/status status
              :method/limitations (vec (sort (map str limitations)))}
        artifact (assoc body :method/root (artifact-root body))]
    {:valid? (= :verified status)
     :status status
     :errors (case status
               :verified []
               :not-comparable (if (and binding-valid? (not independent?))
                                 [:independent-method-verification-required]
                                 [:untrusted-or-mismatched-method-verifier])
               :failed [:method-replay-failed])
     :artifact artifact}))

(declare validate-artifact)

(defn verify-artifact
  "Replay a persisted method-verification artifact from retained evidence.
   Caller-provided status and result roots are not trusted."
  [artifact evidence trusted-method-verifier-root verifier-registry]
  (try
    (let [shape (validate-artifact artifact)
          verifier-root (:method/verifier-root artifact)
          verifier (get verifier-registry verifier-root)
          binding-valid? (and (:valid? shape)
                              (= verifier-root trusted-method-verifier-root)
                              (= (:method/evidence-root artifact)
                                 (evidence-content-root evidence))
                              (map? verifier)
                              (= verifier-root (:verifier-root verifier))
                              (= (:method/method-root artifact) (:method-root verifier))
                              (= (:method/implementation-root artifact)
                                 (:implementation-root verifier))
                              (= (:method/fixtures-root artifact) (:fixtures-root verifier))
                              (= (:method/verification-class artifact)
                                 (:verification-class verifier))
                              (fn? (:verify verifier))
                              (some? evidence))
          result (when binding-valid? ((:verify verifier) evidence))
          result-root (when binding-valid?
                        (reference/sha256-ref
                         (canonical/domain-hash "PRF_RESEARCH_METHOD_RESULT_V1" result)))
          independent? (= :independent-reimplementation
                          (:method/verification-class artifact))
          status (cond
                   (not binding-valid?) :not-comparable
                   (not independent?) :not-comparable
                   (not (some? result)) :failed
                   (= result-root (:method/expected-result-root artifact)) :verified
                   :else :failed)
          errors (cond-> []
                   (not (:valid? shape)) (into (:errors shape))
                   (and (:valid? shape) (not binding-valid?))
                   (conj :evidence-or-verifier-binding-invalid)
                   (and binding-valid? (not independent?))
                   (conj :independent-method-verification-required)
                   (and binding-valid?
                        (not= result-root (:method/observed-result-root artifact)))
                   (conj :observed-result-root-mismatch)
                   (and binding-valid? (not= status (:method/status artifact)))
                   (conj :persisted-status-mismatch))]
      {:valid? (and binding-valid? independent?
                    (= status (:method/status artifact))
                    (= result-root (:method/expected-result-root artifact))
                    (= result-root (:method/observed-result-root artifact)))
       :status status :errors errors :artifact/root (:method/root artifact)
       :replayed-result-root result-root})
    (catch Exception _
      {:valid? false :status :not-comparable :errors [:malformed-method-replay-input]})))

(defn validate-artifact [artifact]
  (let [errors (cond-> []
                 (not= fields (set (keys artifact))) (conj :invalid-fields)
                 (not= schema (:schema/version artifact)) (conj :unsupported-schema)
                 (not (every? root? (map artifact [:method/target-root :method/policy-root
                                                   :method/method-root
                                                   :method/implementation-root
                                                   :method/fixtures-root :method/evidence-root
                                                   :method/verifier-root :method/root])))
                 (conj :invalid-root)
                 (not (contains? verification-classes (:method/verification-class artifact)))
                 (conj :invalid-verification-class)
                 (not (contains? statuses (:method/status artifact))) (conj :invalid-status)
                 (and (= :verified (:method/status artifact))
                      (not (and (= :independent-reimplementation
                                   (:method/verification-class artifact))
                                (root? (:method/expected-result-root artifact))
                                (root? (:method/observed-result-root artifact))
                                (= (:method/expected-result-root artifact)
                                   (:method/observed-result-root artifact)))))
                 (conj :verified-independent-result-required)
                 (not (and (vector? (:method/limitations artifact))
                           (every? string? (:method/limitations artifact))))
                 (conj :invalid-limitations)
                 (not= (:method/root artifact) (artifact-root artifact))
                 (conj :root-mismatch))]
    {:valid? (empty? errors) :errors errors}))
