(ns resolver-sim.protocols.registry-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.protocols.registry :as registry]))

(deftest generic-registry-does-not-select-a-default-protocol
  (is (nil? registry/default-protocol-id)))

(deftest optional-extension-registration-is-lazy
  (let [protocol-id "test-extension-v1"
        adapter-symbol 'resolver-sim.protocols.dummy/protocol]
    (try
      (is (= protocol-id (registry/register-extension! protocol-id adapter-symbol)))
      (is (some #{protocol-id} (registry/known-protocol-ids)))
      (is (some? (registry/get-protocol protocol-id)))
      (finally
        (registry/unregister-extension! protocol-id)))
    (is (not (some #{protocol-id} (registry/known-protocol-ids))))))

(deftest adapter-revision-is-owned-by-registration
  (let [protocol-id "test-revision-v1"]
    (try
      (registry/register-extension! protocol-id
                                    'resolver-sim.protocols.dummy/protocol
                                    "dummy-adapter.test-revision")
      (is (= "dummy-adapter.test-revision"
             (registry/protocol-revision protocol-id)))
      (finally
        (registry/unregister-extension! protocol-id)))
    (is (nil? (registry/protocol-revision protocol-id)))))

(deftest extension-capabilities-follow-extension-lifecycle
  (let [protocol-id "test-capability-v1"
        capability :test/contract
        value {:answer 42}]
    (try
      (registry/register-extension! protocol-id 'resolver-sim.protocols.dummy/protocol)
      (is (= capability (registry/register-capability! protocol-id capability value)))
      (is (= value (registry/get-capability protocol-id capability)))
      (finally
        (registry/unregister-extension! protocol-id)))
    (is (nil? (registry/get-capability protocol-id capability)))))

(deftest loaded-sew-yield-extension-restores-capabilities-after-unregister
  (let [protocol-id "sew-v1"
        capability :yield/apply-op]
    (try
      (is (fn? (registry/get-capability protocol-id capability)))
      (registry/unregister-extension! protocol-id)
      (is (fn? (registry/get-capability protocol-id capability)))
      (is (some? (registry/get-protocol protocol-id)))
      (finally
        ;; Leave the shared process with its lazy core adapter reloaded.
        (registry/get-protocol protocol-id)))))

(deftest built-in-runner-capabilities-are-adapter-owned-and-reloadable
  (doseq [[protocol-id capabilities]
          [["dummy" {:runner/worker-safety :stateless-shared}]
           ["yield-v1" {:runner/worker-safety :stateless-shared
                        :runner/replay fn?
                        :runner/post-invariants fn?}]]]
    (doseq [[capability expected] capabilities]
      (let [value (registry/get-capability protocol-id capability)]
        (if (fn? expected)
          (is (fn? value) (str protocol-id " " capability " is executable"))
          (is (= expected value) (str protocol-id " " capability " is declared"))))
      (registry/unregister-extension! protocol-id)
      (let [value (registry/get-capability protocol-id capability)]
        (if (fn? expected)
          (is (fn? value) (str protocol-id " " capability " reloads"))
          (is (= expected value) (str protocol-id " " capability " reloads")))))))
