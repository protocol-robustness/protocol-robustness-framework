(ns resolver-sim.assurance.held-admission-test
  "Tests fail-closed admission of core and capability-declared operations."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.assurance.held-admission :as admission]
            [resolver-sim.extensions.registry :as registry]
            [resolver-sim.extensions.resolution :as resolution]))

(def operation-capability
  {:capability/kind :example/held-custody
   :capability/id :example/operation-classes-v1
   :capability/version 1
   :capability/contract-version 1
   :entrypoint 'clojure.core/identity
   :semantic-operation-classes {:example/ordinary-release :ordinary}})

(def operation-package
  {:extension/id :example/held-custody-operations
   :extension/version "1.0.0"
   :extension/api-version 1
   :extension/manifest-version 1
   :extension/capabilities [operation-capability]
   :extension/license "Apache-2.0"
   :extension/maintainers ["Example team"]
   :extension/support-policy :extension-owned
   :extension/funding-status :extension-owned
   :extension/status {:lifecycle :candidate :distribution :source-candidate
                      :conformance :partial :reproduction :source-pinned
                      :verification :in-repository :maintenance :supported
                      :adoption :single-adapter}})

(defn- rooted-operation-resolution []
  (resolution/resolve-requested
   (registry/register-package (registry/empty-extension-map) operation-package)
   [[:example/held-custody :example/operation-classes-v1]]))

(deftest only-rooted-capability-declarations-classify-domain-operations
  (testing "the core retains its protocol-neutral override class"
    (is (= :force-authorisation-override
           (admission/semantic-operation-class
            :held-custody/force-auth-mutation))))
  (testing "an unknown operation fails closed without a resolution"
    (is (= :never-overrideable
           (admission/semantic-operation-class :example/ordinary-release))))
  (testing "a verified, uniquely rooted capability can declare an operation"
    (let [resolved (rooted-operation-resolution)]
      (is (:valid? resolved))
      (is (= :ordinary
             (admission/semantic-operation-class
              :example/ordinary-release resolved)))
      (is (= :never-overrideable
             (admission/semantic-operation-class
              :example/ordinary-release
              {:valid? true :resolution {}})))))
  (testing "extension classes are never read from an invalid resolution wrapper"
    (is (= :never-overrideable
           (admission/semantic-operation-class
            :example/ordinary-release
            {:valid? false :resolution (:resolution (rooted-operation-resolution))})))))

(deftest ordinary-domain-operation-proceeds-only-with-rooted-declaration
  (let [resolved (rooted-operation-resolution)
        decision (admission/admit-held-mutation
                  {:operation-id :example/ordinary-release
                   :operation-resolution resolved})]
    (is (:valid? resolved))
    (is (= :proceed-ordinary (:admission decision))))
  (let [decision (admission/admit-held-mutation
                  {:operation-id :example/ordinary-release})]
    (is (= :reject (:admission decision)))
    (is (= :never-overrideable (:classification decision)))))

(deftest unknown-operation-never-proceeds
  (let [decision (admission/admit-held-mutation
                  {:operation-id :example/unclassified
                   :permits [{:authorization/id "untrusted-permit"}]})]
    (is (= :reject (:admission decision)))
    (is (= :never-overrideable (:classification decision)))))

(deftest exceptional-override-fails-closed-without-rooted-selection
  (let [decision (admission/admit-held-mutation
                  {:operation-id :held-custody/force-auth-mutation
                   :scope {:token :USD :amount 100}
                   :permits []})]
    (is (= :reject (:admission decision)))
    (is (= :exceptional-override-capability-invalid (:reason decision)))
    (is (= [:resolution-invalid] (:blocking-reasons decision)))))
