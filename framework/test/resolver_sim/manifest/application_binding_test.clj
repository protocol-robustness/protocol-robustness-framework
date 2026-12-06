(ns resolver-sim.manifest.application-binding-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.extensions.manifest :as extension-manifest]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.manifest.adapters :as adapters]
            [resolver-sim.manifest.application-binding :as application-binding]
            [resolver-sim.manifest.definition :as manifest-definition]
            [resolver-sim.use-cases.application :as use-case-application]
            [resolver-sim.use-cases.registry :as use-cases]))

(defn- root-ref [value]
  (hash-ref/sha256-ref (canonical/domain-hash :registry value)))

(def capability
  {:capability/kind :economics/allocation
   :capability/id :prf/pro-rata-allocation
   :capability/version 1
   :capability/contract-version 1
   :entrypoint 'external.clean-room/pro-rata
   :input-schema :prf/allocation-context.v1
   :output-schema :prf/allocation-result.v1})

(def definition
  {:concept/id :test/application-use-case
   :use-case/sequence {:sequence/steps [{:sequence.step/id :allocate}
                                        {:sequence.step/id :verify}]}
   :use-case/step-capabilities
   (mapv (fn [step-id]
           {:sequence.step/id step-id
            :capability (select-keys capability
                                     [:capability/kind :capability/id
                                      :capability/version])})
         [:allocate :verify])})

(def loaded
  {:use-case-registry/root (root-ref :registry)
   :use-cases [definition]})

(def definition-root (use-cases/definition-root definition))
(def capability-root
  (hash-ref/sha256-ref (extension-manifest/capability-descriptor-root capability)))

(def manifest
  (manifest-definition/build-manifest
   {:manifest/id :test/application-manifest
    :manifest/version 1
    :manifest/profile :application
    :manifest/refs
    [{:ref/role :use-case :ref/id (:concept/id definition)
      :ref/schema adapters/use-case-definition-schema :ref/root definition-root}
     {:ref/role :capability :ref/id (adapters/capability-reference-id capability)
      :ref/schema adapters/capability-descriptor-schema :ref/root capability-root}
     {:ref/role :composition :ref/id :test/composition
      :ref/schema adapters/composition-plan-schema :ref/root (root-ref :composition)}
     {:ref/role :invariant-policy :ref/id :test/invariant-policy
      :ref/schema adapters/composition-invariant-policy-schema :ref/root (root-ref :invariant-policy)}
     {:ref/role :economic-policy :ref/id :test/economics
      :ref/schema adapters/risk-limit-economic-policy-schema :ref/root (root-ref :economic-policy)}
     {:ref/role :outcome-policy :ref/id :test/outcome
      :ref/schema adapters/benchmark-outcome-policy-schema :ref/root (root-ref :outcome)}
     {:ref/role :evidence-policy :ref/id :test/evidence
      :ref/schema adapters/evidence-policy-schema :ref/root (root-ref :evidence)}
     {:ref/role :environment :ref/id adapters/conformance-environment-id
      :ref/schema adapters/conformance-environment-schema :ref/root (root-ref :environment)}]}))

(def application-artifact
  (let [bindings [(use-case-application/capability-invocation-binding
                   {:capability capability :input-root (root-ref :input)
                    :output-root (root-ref :allocated) :evidence-roots #{(root-ref :allocation-evidence)}})
                  (use-case-application/capability-invocation-binding
                   {:capability capability :input-root (root-ref :allocated)
                    :output-root (root-ref :verified) :evidence-roots #{(root-ref :validation-evidence)}})]]
    {:application (use-case-application/build-application
                   {:loaded loaded
                    :use-case-id (:concept/id definition)
                    :application-id :test/application-instance
                    :invocation-bindings bindings
                    :capability-descriptors [capability capability]})
     :invocation-bindings bindings}))

(def resolved
  {:valid? true
   :manifest/root (:manifest/root manifest)
   :resolved-composition/root (root-ref :composition)
   :artifacts
   [{:reference {:ref/role :use-case
                 :ref/id (:concept/id definition)
                 :ref/schema adapters/use-case-definition-schema
                 :ref/root definition-root}
     :artifact {:registry/root (:use-case-registry/root loaded)}}
    {:reference {:ref/role :capability
                 :ref/id (adapters/capability-reference-id capability)
                 :ref/schema adapters/capability-descriptor-schema
                 :ref/root capability-root}
     :artifact {:descriptor capability}
     :identity-result {:artifact/identity
                       (select-keys capability
                                    [:capability/kind :capability/id :capability/version])}}]})

(deftest manifest-binding-checks-the-exact-ordered-use-case-application
  (let [verified (application-binding/verify-binding
                  manifest resolved loaded application-artifact)]
    (is (= :passed (:application-binding/status verified)))
    (is (= (:manifest/root resolved) (:manifest/root verified)))
    (is (= (:application/root (:application application-artifact))
           (:application/root verified)))
    (is (= 2 (:capability-count verified)))
    (is (= :identity-roots-only (:evidence/status verified)))))

(deftest manifest-binding-rejects-a-use-case-from-a-different-registry-root
  (let [stale-resolved (update resolved :artifacts
                               (fn [artifacts]
                                 (mapv (fn [entry]
                                         (if (= :use-case (get-in entry [:reference :ref/role]))
                                           (assoc-in entry [:artifact :registry/root]
                                                     (root-ref :other-registry))
                                           entry))
                                       artifacts)))
        verified (application-binding/verify-binding
                  manifest stale-resolved loaded application-artifact)]
    (is (= :rejected (:application-binding/status verified)))
    (is (= :application-use-case-registry-mismatch
           (get-in verified [:application-binding/issues 0 :issue/reason])))))

(deftest manifest-binding-rejects-wrong-profile-or-capability-closure
  (let [wrong-profile-manifest
        (manifest-definition/build-manifest
         (-> manifest
             (dissoc :manifest/root)
             (assoc :manifest/profile :research)
             (update :manifest/refs conj
                     {:ref/role :research-definition :ref/id :test/research
                      :ref/schema :prf/research-definition.v1 :ref/root (root-ref :research)}
                     {:ref/role :acceptance-policy :ref/id :test/acceptance
                      :ref/schema :prf/acceptance-policy.v1 :ref/root (root-ref :acceptance)})))
        wrong-profile (application-binding/verify-binding
                       wrong-profile-manifest
                       (assoc resolved :manifest/root
                              (:manifest/root wrong-profile-manifest))
                       loaded application-artifact)
        stale-resolution (application-binding/verify-binding
                          manifest (assoc resolved :manifest/root (root-ref :stale-manifest))
                          loaded application-artifact)
        missing-capability (application-binding/verify-binding
                            manifest
                            (update resolved :artifacts pop)
                            loaded application-artifact)]
    (is (= :rejected (:application-binding/status wrong-profile)))
    (is (= :manifest-profile-not-application
           (get-in wrong-profile [:application-binding/issues 0 :issue/reason])))
    (is (= :rejected (:application-binding/status stale-resolution)))
    (is (= :manifest-resolution-root-mismatch
           (get-in stale-resolution [:application-binding/issues 0 :issue/reason])))
    (is (= :rejected (:application-binding/status missing-capability)))
    (is (= :application-step-capability-not-in-manifest-closure
           (get-in missing-capability [:application-binding/issues 0 :issue/reason])))))
