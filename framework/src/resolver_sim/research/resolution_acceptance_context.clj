(ns resolver-sim.research.resolution-acceptance-context
  "Independence-aware consumer gate layered over historical RLC closure.

   This module binds an already verified historical closure to the exact
   acceptance and independence policies resolved from a research manifest
   and to a contextual independence assessment reconstructed by an externally
   pinned verifier.
   Manifest and assessment verification are composition-layer adapters so
   this research package does not acquire a reverse manifest dependency. This
   module does not evaluate relationships or change historical closure roots."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as reference]
            [resolver-sim.research.ratification :as ratification]
            [resolver-sim.research.resolution-lifecycle :as lifecycle]))

(def schema "prf/research-resolution-acceptance-context.v1")
(def profile-fields
  #{:schema/version :profile/status :profile/closure-report-root
    :profile/closure-root :profile/manifest-root :profile/manifest-verifier-root
    :profile/acceptance-policy-root :profile/independence-policy-root
    :profile/assessment-root :profile/assessment-verifier-root
    :profile/operational-authority? :profile/errors :profile/root})
(def ^:private profile-domain "PRF_RESEARCH_RESOLUTION_ACCEPTANCE_CONTEXT_V1")

(defn- profile-root [profile]
  (reference/sha256-ref
   (canonical/domain-hash profile-domain (dissoc profile :profile/root))))

(defn- valid-root? [value]
  (reference/valid-sha256-ref? value))

(defn- schema-root [value]
  (when (valid-root? value) value))

(defn- verified-by-pinned-adapter?
  [request verifier-root verifier-registry]
  (let [verifier (get verifier-registry verifier-root)
        result (when (fn? verifier)
                 (try
                   (verifier request)
                   (catch Exception _ nil)))]
    (and (map? result)
         (true? (:valid? result))
         (= verifier-root (:verifier/root result))
         result)))

(defn derive-independence-aware-acceptance
  "Derive a research-only independence profile result without changing the
   historical closure artifact.

   `:manifest-verifier-registry` maps an externally trusted verifier root to
   the composition-layer adapter that runs the existing Manifest V1 resolver.
   Its result must contain the exact manifest root and body, one
   acceptance-policy reference and validated policy artifact, plus exactly
   one manifest-selected independence-policy reference and its verified root.
   `:assessment-verifier-registry` maps an externally trusted verifier root to a verifier that reconstructs
   the assessment body and root. The caller remains responsible for
   authenticating both trust roots and their registry-to-executable mappings.

   Missing, unresolved, non-independent or misbound evidence returns
   `:profile/status :blocked` and no profile root. This profile is optional for
   ordinary closure consumers; callers invoke it only where independence is
   required by the selected application policy."
  [{:keys [closure-report closure-inputs manifest trusted-manifest-root
           trusted-manifest-verifier-root manifest-verifier-registry assessment
           trusted-assessment-verifier-root assessment-verifier-registry]}]
  (let [closure-verification
        (when (and (map? closure-report) (map? closure-inputs))
          (lifecycle/verify-historical-closure-report closure-report closure-inputs))
        closure-success? (and (true? (:valid? closure-verification))
                              (contains? #{:closed :closed-with-accepted-exceptions}
                                         (:closure/status closure-report))
                              (valid-root? (:closure/root closure-report))
                              (valid-root? (:report/root closure-report)))
        manifest-refs (:manifest/refs manifest)
        manifest-refs-valid? (vector? manifest-refs)
        manifest-refs (if manifest-refs-valid? manifest-refs [])
        expected-manifest-refs (filter #(= :acceptance-policy (:ref/role %))
                                       manifest-refs)
        expected-independence-refs (filter #(= :independence-policy (:ref/role %))
                                           manifest-refs)
        manifest-request {:manifest manifest
                          :trusted-manifest-root trusted-manifest-root}
        manifest-verification
        (when (and (map? manifest) (valid-root? trusted-manifest-root)
                   (valid-root? trusted-manifest-verifier-root)
                   (map? manifest-verifier-registry))
          (verified-by-pinned-adapter?
           manifest-request trusted-manifest-verifier-root
           manifest-verifier-registry))
        manifest-root-verified? (and (= trusted-manifest-root
                                        (:manifest/root manifest-verification))
                                     (= manifest
                                        (:manifest/body manifest-verification)))
        acceptance-reference (:acceptance-policy/reference manifest-verification)
        acceptance-artifact (:acceptance-policy/artifact manifest-verification)
        independence-reference (:independence-policy/reference manifest-verification)
        independence-policy-root (:ref/root independence-reference)
        independence-reference-verified?
        (and (= 1 (count expected-independence-refs))
             (= independence-reference (first expected-independence-refs))
             (= independence-policy-root
                (:independence-policy/root manifest-verification)))
        acceptance-validation (when (map? acceptance-artifact)
                                (try
                                  (ratification/validate-policy acceptance-artifact)
                                  (catch Exception _ {:valid? false})))
        independence-required? (= true (:policy/require-independent?
                                        acceptance-artifact))
        expected-acceptance-reference
        (when (map? acceptance-artifact)
          {:ref/role :acceptance-policy
           :ref/id (:policy/id acceptance-artifact)
           :ref/schema :prf/acceptance-policy.v1
           :ref/root (:policy/root acceptance-artifact)})
        ratification-inputs (:ratification-inputs closure-inputs)
        ratification-target (:target ratification-inputs)
        ratification-policy (:policy ratification-inputs)
        expected-approvers (try
                             (->> (:contributions ratification-inputs)
                                  (filter #(= :approve
                                              (get-in % [:contribution/decision :decision])))
                                  (map :contribution/principal-id)
                                  distinct sort vec)
                             (catch Exception _ []))
        acceptance-policy-root (:policy/root acceptance-artifact)
        expected-policy-root (get-in closure-inputs
                                     [:policy :policy/ratification-policy-root])
        expected-target-root (:target/root ratification-target)
        expected-target-manifest-root (:target/manifest-root ratification-target)
        expected-subject-root (:target/subject-root ratification-target)
        expected-round-root (:target/round-root ratification-target)
        expected-governance-root (:policy/authority-root ratification-policy)
        assessment-fields-valid?
        (and (map? assessment)
             (valid-root? (:assessment/root assessment))
             (= expected-target-root (:assessment/target-root assessment))
             (= trusted-manifest-root expected-target-manifest-root)
             (= trusted-manifest-root (:assessment/manifest-root assessment))
             (= expected-subject-root (:assessment/subject-root assessment))
             (= :research-ratification (:assessment/activity assessment))
             (= expected-round-root (:assessment/round-root assessment))
             (= acceptance-policy-root (:assessment/acceptance-policy-root assessment))
             (= independence-policy-root
                (:assessment/independence-policy-root assessment))
             (= expected-governance-root (:assessment/governance-root assessment))
             (= expected-approvers (:assessment/participant-ids assessment))
             (valid-root? (:assessment/relationship-evidence-root assessment))
             (valid-root? (:assessment/evidence-cutoff-root assessment))
             (= :independent (:assessment/result assessment)))
        verifier-selection-valid? (and (valid-root? trusted-assessment-verifier-root)
                                       (map? assessment-verifier-registry))
        assessment-request
        {:assessment assessment
         :trusted-assessment-verifier-root trusted-assessment-verifier-root
         :expected-bindings {:manifest/root trusted-manifest-root
                             :acceptance-policy/root acceptance-policy-root
                             :independence-policy/root independence-policy-root
                             :target/root expected-target-root
                             :subject/root expected-subject-root
                             :round/root expected-round-root
                             :governance/root expected-governance-root
                             :participant-ids expected-approvers}}
        assessment-verification
        (when (and assessment-fields-valid? verifier-selection-valid?)
          (verified-by-pinned-adapter?
           assessment-request trusted-assessment-verifier-root
           assessment-verifier-registry))
        assessment-verified?
        (and (map? assessment-verification)
             (= (:assessment/root assessment)
                (:assessment/root assessment-verification))
             (= assessment (:assessment/body assessment-verification)))
        errors (vec
                (concat
                 (when-not closure-success? [:historical-closure-not-verified])
                 (when-not manifest-verification [:manifest-not-resolved])
                 (when-not manifest-root-verified?
                   [:manifest-body-or-root-not-verified])
                 (when-not manifest-refs-valid?
                   [:manifest-reference-vector-invalid])
                 (when (not= 1 (count expected-independence-refs))
                   [:manifest-must-pin-one-independence-policy])
                 (when-not independence-reference-verified?
                   [:manifest-independence-policy-reference-mismatch])
                 (when-not (valid-root? independence-policy-root)
                   [:independence-policy-not-resolved-from-manifest])
                 (when (not= 1 (count expected-manifest-refs))
                   [:manifest-must-pin-one-acceptance-policy])
                 (when-not (= acceptance-reference
                              (first expected-manifest-refs))
                   [:manifest-acceptance-policy-reference-mismatch])
                 (when-not (true? (:valid? acceptance-validation))
                   [:acceptance-policy-not-validated])
                 (when-not independence-required?
                   [:acceptance-policy-does-not-require-independent-approval])
                 (when-not (= acceptance-reference expected-acceptance-reference)
                   [:acceptance-policy-reference-identity-mismatch])
                 (when-not (= expected-policy-root acceptance-policy-root)
                   [:acceptance-policy-does-not-match-ratification])
                 (when-not assessment-fields-valid?
                   [:independence-assessment-binding-invalid])
                 (when-not (and verifier-selection-valid?
                                (valid-root? trusted-manifest-verifier-root))
                   [:trusted-independence-verifier-required])
                 (when (and assessment-fields-valid?
                            verifier-selection-valid?
                            (not assessment-verified?))
                   [:independence-assessment-verification-failed])))
        status (if (empty? errors) :satisfied :blocked)
        profile {:schema/version schema
                 :profile/status status
                 :profile/closure-report-root (schema-root (:report/root closure-report))
                 :profile/closure-root (schema-root (:closure/root closure-report))
                 :profile/manifest-root (schema-root (:manifest/root manifest))
                 :profile/manifest-verifier-root
                 (schema-root trusted-manifest-verifier-root)
                 :profile/acceptance-policy-root (schema-root acceptance-policy-root)
                 :profile/independence-policy-root (schema-root independence-policy-root)
                 :profile/assessment-root (schema-root (:assessment/root assessment))
                 :profile/assessment-verifier-root
                 (schema-root trusted-assessment-verifier-root)
                 :profile/operational-authority? false
                 :profile/errors errors
                 :profile/root nil}]
    (if (= :satisfied status)
      (assoc profile :profile/root (profile-root profile))
      profile)))

(defn validate-independence-aware-acceptance
  "Reconstruct a persisted independence-aware profile from its source evidence.
   A blocked profile can be a valid reconstruction, but never grants acceptance."
  [profile inputs]
  (let [expected (derive-independence-aware-acceptance inputs)
        matches? (= profile expected)
        root-valid? (or (= :blocked (:profile/status expected))
                        (= (:profile/root expected) (profile-root profile)))
        errors (cond-> []
                 (not matches?) (conj :acceptance-profile-reconstruction-mismatch)
                 (not root-valid?) (conj :acceptance-profile-root-mismatch))]
    {:valid? (and matches? root-valid?)
     :errors errors
     :profile/status (:profile/status expected)
     :profile/root (when (and matches? root-valid?) (:profile/root expected))}))
