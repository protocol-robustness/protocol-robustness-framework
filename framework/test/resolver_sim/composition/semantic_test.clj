(ns resolver-sim.composition.semantic-test
  "Tests generic capability-owned semantic declarations and composition."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.composition.semantic :as semantic]
            [resolver-sim.extensions.manifest :as manifest]
            [resolver-sim.extensions.registry :as registry]
            [resolver-sim.extensions.resolution :as resolution]
            [resolver-sim.hash.canonical :as hc]))

(def semantic-capability
  {:capability/kind :example/custody
   :capability/id :example/custody-execution-v1
   :capability/version 1
   :capability/contract-version 1
   :entrypoint 'clojure.core/identity
   :input-schema :example/custody-input.v1
   :output-schema :example/custody-result.v1
   :verification/contract :example/custody-verification.v1
   :semantic-operation-classes {:example/custody-release :ordinary}
   :semantic-composition/modules
   {:actions #{"release-custody"}
    :state-regions #{:example/held-custody}
    :invariants #{:example/custody-accounting-consistent}}
   :semantic-composition/policy-schema-refs
   {:example/custody-policy :example/custody-policy.v1}})

(def semantic-package
  {:extension/id :example/custody-extension
   :extension/version "1.0.0"
   :extension/api-version 1
   :extension/manifest-version 1
   :extension/capabilities [semantic-capability]
   :extension/license "Apache-2.0"
   :extension/maintainers ["Example team"]
   :extension/support-policy :extension-owned
   :extension/funding-status :extension-owned
   :extension/status {:lifecycle :candidate :distribution :source-candidate
                      :conformance :partial :reproduction :source-pinned
                      :verification :in-repository :maintenance :supported
                      :adoption :single-adapter}})

(def schema-roots
  {:example/custody-input.v1 "sha256:input"
   :example/custody-result.v1 "sha256:result"
   :example/custody-verification.v1 "sha256:verification"
   :example/custody-policy.v1 "sha256:policy"})

(defn- extension-map []
  (registry/register-package (registry/empty-extension-map) semantic-package))

(defn- composition-result [extension-map]
  (semantic/compose-authoritative
   :production-governed
   [[:example/custody :example/custody-execution-v1]]
   {:schemas schema-roots :effect-schemas {}}
   extension-map))

(deftest semantic-declarations-are-content-addressed
  (testing "operation classes and module declarations affect capability identity"
    (let [changed (assoc semantic-capability
                         :semantic-operation-classes
                         {:example/custody-release :never-overrideable})]
      (is (not= (manifest/capability-descriptor-root semantic-capability)
                (manifest/capability-descriptor-root changed)))))
  (testing "resolution carries the committed declaration and its unique root"
    (let [resolved (resolution/resolve-requested
                    (extension-map)
                    [[:example/custody :example/custody-execution-v1]]
                    {:schemas schema-roots})
          snapshot (:resolution resolved)]
      (is (:valid? resolved))
      (when (:valid? resolved)
        (is (= :ordinary
               (get-in snapshot
                       [:extensions/capabilities
                        [:example/custody :example/custody-execution-v1]
                        :semantic-operation-classes :example/custody-release])))
        (is (= 1 (count (get-in snapshot
                                [:extensions/capability-providers
                                 [:example/custody :example/custody-execution-v1]
                                 :providers]))))
        (is (identical? snapshot (resolution/verify-portable! snapshot)))))))

(deftest composition-derives-only-selected-capability-semantics
  (let [result (composition-result (extension-map))]
    (is (:valid? result))
    (when (:valid? result)
      (let [composition (:composition result)]
        (is (= ["release-custody"] (:action-modules composition)))
        (is (= [:example/held-custody] (:state-modules composition)))
        (is (= [:example/custody-accounting-consistent]
               (:invariant-modules composition)))
        (is (= {:example/custody-policy "sha256:policy"}
               (:policy-bindings composition)))
        (is (semantic/selected-capability?
             composition [:example/custody :example/custody-execution-v1]))))))

(deftest composition-resolution-binding-rejects-rooted-module-forgery
  (let [composition (:composition (composition-result (extension-map)))
        resolution (:resolution composition)
        forged (assoc composition :action-modules ["attacker-action"])
        body (semantic/portable-body forged)
        root (hc/domain-hash semantic/composition-domain-tag
                             (hc/project-canonical-safe
                              (dissoc body :semantic-composition/root)))
        forged (assoc forged :root root :semantic-composition/root root)]
    (is (semantic/verify-resolution-binding! composition resolution))
    (is (thrown? clojure.lang.ExceptionInfo
                 (semantic/verify-resolution-binding! forged resolution)))))

(deftest composition-resolution-binding-rejects-unrequested-capability
  (let [second-capability (assoc semantic-capability
                                 :capability/id :example/custody-observer-v1
                                 :semantic-composition/modules {})
        package (assoc semantic-package :extension/capabilities
                       [semantic-capability second-capability])
        emap (registry/register-package (registry/empty-extension-map) package)
        result (semantic/compose-authoritative
                :production-governed
                [[:example/custody :example/custody-execution-v1]
                 [:example/custody :example/custody-observer-v1]]
                {:schemas schema-roots :effect-schemas {}}
                emap)
        composition (:composition result)
        resolution (:resolution composition)
        forged (assoc composition :requested-capabilities
                      [[:example/custody :example/custody-execution-v1]])
        body (semantic/portable-body forged)
        root (hc/domain-hash semantic/composition-domain-tag
                             (hc/project-canonical-safe
                              (dissoc body :semantic-composition/root)))
        forged (assoc forged :root root :semantic-composition/root root)]
    (is (:valid? result))
    (is (thrown? clojure.lang.ExceptionInfo
                 (semantic/verify-resolution-binding! forged resolution)))))

(deftest unknown-or-unresolved-policy-declarations-fail-closed
  (testing "plain composition has no extension-owned modules"
    (let [result (semantic/compose-authoritative
                  :development [] {:schemas {} :effect-schemas {}}
                  (registry/empty-extension-map))]
      (is (:valid? result))
      (when (:valid? result)
        (is (empty? (:action-modules (:composition result))))
        (is (empty? (:state-modules (:composition result))))
        (is (empty? (:invariant-modules (:composition result)))))))
  (testing "missing declared schema roots reject resolution"
    (let [result (semantic/compose-authoritative
                  :production-governed
                  [[:example/custody :example/custody-execution-v1]]
                  {:schemas {} :effect-schemas {}}
                  (extension-map))]
      (is (false? (:valid? result))))))
