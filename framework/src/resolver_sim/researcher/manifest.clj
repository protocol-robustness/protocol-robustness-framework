(ns resolver-sim.researcher.manifest
  "Repository research manifest verification (spec 3.1).

   Uses the existing Manifest V1 validator. The repository manifest is a
   `:research` profile manifest that binds the policy set as exactly one
   `:researcher-policy` reference. Its `:ref/root` is the sha256 reference
   form of `policy-set-root` (the validator requires `sha256:<hex>`).

   Upstream dependency D1: `:researcher-policy` is not yet a registered
   reference role in `resolver-sim.manifest.definition`. It is registered
   locally, and only for the duration of this validation, below. No upstream
   namespace is modified. The only role set the validator consults for a
   reference is `definition/reference-roles`; `profile-required-roles` names
   required roles of an existing profile and needs no change."
  (:require [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.manifest.definition :as definition]
            [resolver-sim.manifest.validation :as validation]
            [resolver-sim.researcher.policy-set :as policy-set]))

(def ^:private research-required-roles
  #{:use-case :research-definition :acceptance-policy :evidence-policy})

(defn policy-set-ref-root
  "The manifest reference root for a policy set: the sha256 form of its root."
  [policy-set]
  (hash-ref/sha256-ref (policy-set/policy-set-root policy-set)))

(defn- validate-with-researcher-role [manifest]
  ;; D1: remove when :researcher-policy is registered in manifest.definition
  (with-redefs [definition/reference-roles
                (conj definition/reference-roles :researcher-policy)]
    (validation/validate-sealed-manifest manifest)))

(defn verify-manifest
  "Verify a sealed research manifest against a policy set.
   Returns {:ok? bool :errors [...]}."
  [manifest policy-set]
  (let [base (validate-with-researcher-role manifest)
        refs (if (vector? (:manifest/refs manifest)) (:manifest/refs manifest) [])
        policy-refs (filter #(= :researcher-policy (:ref/role %)) refs)
        present (set (map :ref/role refs))
        errors
        (cond-> (vec (:errors base))
          (not= :research (:manifest/profile manifest))
          (conj {:error :manifest/profile-not-research
                 :profile (:manifest/profile manifest)})

          (not= 1 (count policy-refs))
          (conj {:error :manifest/researcher-policy-ref-count
                 :count (count policy-refs)})

          (and (= 1 (count policy-refs))
               (not= (policy-set-ref-root policy-set) (:ref/root (first policy-refs))))
          (conj {:error :manifest/researcher-policy-root-mismatch
                 :expected (policy-set-ref-root policy-set)
                 :actual (:ref/root (first policy-refs))})

          (seq (remove present research-required-roles))
          (conj {:error :manifest/research-roles-missing
                 :missing (vec (sort (remove present research-required-roles)))}))]
    {:ok? (empty? errors) :errors errors}))
