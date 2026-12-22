(ns resolver-sim.researcher.manifest-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.manifest.definition :as definition]
            [resolver-sim.researcher.fixtures :as fx]
            [resolver-sim.researcher.manifest :as manifest]))

(defn- errs [result] (set (map :error (:errors result))))

(deftest valid-fixture-manifest-passes
  (let [ps (fx/policy-set)
        m (fx/seal-manifest ps)]
    (is (:ok? (manifest/verify-manifest m ps)))))

(deftest wrong-policy-set-root-fails
  (let [ps (fx/policy-set)
        m (fx/seal-manifest ps)
        other (assoc-in ps [:acceptance-policy :build-on :min-independent-replications] 2)]
    (is (contains? (errs (manifest/verify-manifest m other))
                   :manifest/researcher-policy-root-mismatch))))

(deftest missing-researcher-policy-ref-fails
  (let [ps (fx/policy-set)
        refs (vec (remove #(= :researcher-policy (:ref/role %))
                          (:manifest/refs (fx/seal-manifest ps))))
        m (fx/seal-manifest ps {:refs refs})]
    (is (contains? (errs (manifest/verify-manifest m ps))
                   :manifest/researcher-policy-ref-count))))

(deftest unregistered-other-role-fails
  (let [ps (fx/policy-set)
        refs (conj (:manifest/refs (fx/seal-manifest ps))
                   {:ref/role :frobnicator :ref/id :fixture/frob :ref/schema :fixture/frob.v1
                    :ref/root (:ref/root (first (:manifest/refs (fx/seal-manifest ps))))})
        m (fx/seal-manifest ps {:refs refs})]
    (is (contains? (errs (manifest/verify-manifest m ps))
                   :manifest/reference-role-unsupported))))

(deftest profile-other-than-research-fails
  (let [ps (fx/policy-set)
        m (fx/seal-manifest ps {:profile :catalogue})]
    (is (contains? (errs (manifest/verify-manifest m ps))
                   :manifest/profile-not-research))))

(deftest registration-is-local-to-the-verifier
  ;; D1: the upstream role set is unchanged outside verify-manifest
  (let [ps (fx/policy-set)]
    (manifest/verify-manifest (fx/seal-manifest ps) ps)
    (is (not (contains? definition/reference-roles :researcher-policy)))))
