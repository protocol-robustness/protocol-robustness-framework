(ns resolver-sim.research.method-verification-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as reference]
            [resolver-sim.research.method-verification :as method-verification]))

(defn- root [value]
  (reference/sha256-ref (canonical/domain-hash "RLC_METHOD_TEST" value)))

(deftest method-verification-requires-exact-independent-replay
  (let [method-root (root :method)
        implementation-root (root :independent-implementation)
        fixtures-root (root :fixtures)
        verifier-root (root :independent-verifier)
        evidence {:sample :method-evidence}
        expected {:method-result :passes}
        verifier {:method-root method-root
                  :implementation-root implementation-root
                  :fixtures-root fixtures-root
                  :verifier-root verifier-root
                  :verification-class :independent-reimplementation
                  :verify (fn [input] (when (= evidence input) expected))}
        input {:target-root (root :target) :policy-root (root :policy)
               :method-root method-root :implementation-root implementation-root
               :fixtures-root fixtures-root
               :evidence-root (method-verification/evidence-content-root evidence)
               :evidence evidence :expected-result expected
               :verifier-root verifier-root :trusted-method-verifier-root verifier-root
               :verifier-registry {verifier-root verifier}
               :limitations ["test implementation"]}
        result (method-verification/verify-method input)]
    (is (:valid? result))
    (is (= :verified (:status result)))
    (is (= "sha256:2f2647d61e68d5f8f849d7155d58d600578a47985351b12ea7bfd9df218d2d1a"
           (get-in result [:artifact :method/root]))
        "artifact root matches the independent Python replay vector")
    (is (:valid? (method-verification/validate-artifact (:artifact result))))
    (is (:valid? (method-verification/verify-artifact
                  (:artifact result) evidence verifier-root {verifier-root verifier})))
    (testing "same-implementation replay is reproducible but not an independent method gate"
      (let [same-implementation (assoc verifier :verification-class :same-implementation-replay)
            not-independent (method-verification/verify-method
                             (assoc input :verifier-registry
                                    {verifier-root same-implementation}))]
        (is (false? (:valid? not-independent)))
        (is (= :not-comparable (:status not-independent)))
        (is (= [:independent-method-verification-required]
               (:errors not-independent)))))
    (testing "missing trust binding and substituted evidence fail closed"
      (is (= :not-comparable
             (:status (method-verification/verify-method
                       (assoc input :trusted-method-verifier-root (root :wrong-verifier))))))
      (is (false? (:valid? (method-verification/verify-artifact
                            (:artifact result) {:substituted true}
                            verifier-root {verifier-root verifier})))))))

(deftest method-verification-golden-root-vector
  (let [result-root (reference/sha256-ref
                     (canonical/domain-hash "PRF_RESEARCH_METHOD_RESULT_V1"
                                            {:tests 3 :status :pass}))
        artifact {:schema/version method-verification/schema
                  :method/target-root (root :target)
                  :method/policy-root (root :policy)
                  :method/method-root (root :method)
                  :method/implementation-root (root :implementation)
                  :method/fixtures-root (root :fixtures)
                  :method/evidence-root (root :evidence)
                  :method/expected-result-root result-root
                  :method/observed-result-root result-root
                  :method/verifier-root (root :verifier)
                  :method/verification-class :independent-reimplementation
                  :method/status :verified
                  :method/limitations ["golden"]}]
    (is (= "sha256:659ed209b5443e6cd9e444d33a8802c3e5bee3de5c2265309c6c0c9b9aaa3fc4" result-root))
    (is (= "sha256:db8c14794d069c3bfde324f5f5e173b20c8732d2011a60922f100a61be1fa01b"
           (method-verification/artifact-root artifact)))))
