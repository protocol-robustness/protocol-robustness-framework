(ns resolver-sim.researcher.manifest-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.manifest.definition :as definition]
            [resolver-sim.manifest.validation :as validation]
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

(defn- plain-rejects?
  "The plain validator (no extra roles) rejects the researcher-policy reference."
  [m]
  (contains? (errs (validation/validate-sealed-manifest m)) :manifest/reference-role-unsupported))

(deftest registration-is-local-to-the-verifier
  ;; D1: the upstream role set is identical before and after verify-manifest
  (let [ps (fx/policy-set)
        before definition/reference-roles]
    (manifest/verify-manifest (fx/seal-manifest ps) ps)
    (is (= before definition/reference-roles))
    (is (not (contains? definition/reference-roles :researcher-policy)))))

(deftest plain-validation-rejects-the-role-before-during-and-after-verification
  (let [ps (fx/policy-set)
        m (fx/seal-manifest ps)]
    (is (plain-rejects? m))
    (is (:ok? (manifest/verify-manifest m ps)))
    (is (plain-rejects? m))))

(deftest concurrent-validations-do-not-share-the-researcher-role
  (let [ps (fx/policy-set)
        m (fx/seal-manifest ps)
        before definition/reference-roles
        start (promise)
        jobs (vec (for [i (range 400)]
                    (future
                      @start
                      (if (even? i)
                        {:kind :researcher :accepted? (true? (:ok? (manifest/verify-manifest m ps)))}
                        {:kind :plain :rejected? (plain-rejects? m)}))))]
    (deliver start true)
    (let [results (mapv deref jobs)
          researcher (filter #(= :researcher (:kind %)) results)
          plain (filter #(= :plain (:kind %)) results)]
      (is (= 400 (count results)))
      (is (= 200 (count researcher)))
      (is (every? :accepted? researcher))
      (is (= 200 (count plain)))
      (is (every? :rejected? plain)))
    (is (= before definition/reference-roles))
    (is (plain-rejects? m))))
