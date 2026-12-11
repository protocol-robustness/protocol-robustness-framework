(ns resolver-sim.manifest.adapters-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.manifest.adapters :as adapters]
            [resolver-sim.manifest.definition :as definition]
            [resolver-sim.manifest.requirement-mapping :as requirement-mapping]
            [resolver-sim.manifest.resolution :as resolution]
            [resolver-sim.commands.run-benchmark :as run-benchmark]
            [resolver-sim.composition.fixtures :as composition-fixtures]
            [resolver-sim.composition.plan :as composition-plan]
            [resolver-sim.benchmark.manifest :as benchmark-manifest]
            [resolver-sim.conformance.environment :as conformance-environment]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.research.ratification :as ratification]
            [resolver-sim.risk.limit-policy :as risk-policy]
            [resolver-sim.extensions.core :as core-economics]
            [resolver-sim.definitions.passive-registries :as passive-registries]
            [resolver-sim.authority-state :as authority-state]
            [resolver-sim.genesis :as genesis]
            [resolver-sim.benchmark.research-definition :as research-definition]
            [resolver-sim.use-cases.registry :as use-cases]))

(deftest benchmark-manifest-reference-is-revalidated-from-exact-artifact
  (let [artifact (benchmark-manifest/build-manifest
                  {:benchmark/id :test/benchmark
                   :benchmark/evidence-class :analytic})
        artifacts (adapters/benchmark-artifacts [artifact])
        reference {:ref/role :benchmark
                   :ref/id :test/benchmark
                   :ref/schema adapters/benchmark-manifest-schema
                   :ref/root (:benchmark-manifest/root artifact)}
        resolved (adapters/resolve-benchmark-manifest artifact reference)]
    (is (= 1 (count artifacts)))
    (is (= :passed (:compatibility/status resolved)))
    (is (= (:benchmark-manifest/root artifact) (:ref/root resolved)))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"does not match"
                          (adapters/resolve-benchmark-manifest
                           artifact (assoc reference :ref/root
                                           (str "sha256:" (apply str (repeat 64 "0")))))))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Duplicate benchmark"
                          (adapters/benchmark-artifacts [artifact artifact])))))

(deftest benchmark-manifest-root-commits-complete-set-bearing-runner-definitions
  (let [body {:benchmark/id :test/set-bearing-benchmark
              :benchmark/evidence-class :analytic
              :benchmark/property-types #{:fairness :safety}
              :benchmark/scenarios [{:scenario/id "scenario/one"}]
              :benchmark/claims [{:claim/id :claim/passed}]}
        first-artifact (benchmark-manifest/build-manifest body)
        reordered-set (benchmark-manifest/build-manifest
                       (assoc body :benchmark/property-types
                              (into #{} (reverse (vec (:benchmark/property-types body))))))
        changed-body (benchmark-manifest/build-manifest
                      (assoc body :benchmark/property-types #{:fairness}))]
    (is (:valid? (benchmark-manifest/validate-manifest first-artifact)))
    (is (= (:benchmark-manifest/root first-artifact)
           (:benchmark-manifest/root reordered-set)))
    (is (not= (:benchmark-manifest/root first-artifact)
              (:benchmark-manifest/root changed-body)))))

(deftest outcome-policy-is-resolved-from-an-exact-validated-benchmark
  (let [artifact (benchmark-manifest/build-manifest
                  {:benchmark/id :test/outcome-policy
                   :benchmark/evidence-class :analytic
                   :benchmark/outcome-policy
                   {:policy/kind :all-of
                    :policy/inputs [{:input/kind :scenario-results
                                     :input/selection :all}]}})
        artifacts (adapters/benchmark-artifacts [artifact])
        [[key _]] (filter (fn [[key _]] (= :outcome-policy (first key))) artifacts)
        [_ id schema root] key
        reference {:ref/role :outcome-policy :ref/id id :ref/schema schema :ref/root root}
        result (adapters/resolve-benchmark-outcome-policy artifact reference)
        catalogue-artifacts (adapters/foundation-catalogue-artifacts)
        [catalogue-key] (keys catalogue-artifacts)
        [_ catalogue-id catalogue-schema catalogue-root] catalogue-key
        catalogue-ref {:ref/role :concept-catalogue
                       :ref/id catalogue-id
                       :ref/schema catalogue-schema
                       :ref/root catalogue-root}
        manifest (definition/build-manifest
                  {:manifest/id :test/outcome-closure
                   :manifest/version 1
                   :manifest/profile :catalogue
                   :manifest/refs [catalogue-ref reference]})
        closure (resolution/resolve-manifest
                 manifest (merge catalogue-artifacts artifacts) adapters/resolvers)]
    (is (= :test/outcome-policy id))
    (is (= :passed (:compatibility/status result)))
    (is (= [{:ref/role :benchmark
             :ref/id :test/outcome-policy
             :ref/schema benchmark-manifest/schema
             :ref/root (:benchmark-manifest/root artifact)}]
           (:required-refs result)))
    (is (:valid? closure))
    (is (= #{:concept-catalogue :outcome-policy :benchmark}
           (set (map :ref/role (:resolved-references closure)))))
    (is (= 3 (count (:dependency-edges closure))))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"does not match"
                          (adapters/resolve-benchmark-outcome-policy
                           artifact (assoc reference :ref/root
                                           (str "sha256:" (apply str (repeat 64 "0")))))))))

(deftest concept-reference-is-bound-to-pinned-source-file-content
  (let [artifacts (adapters/foundation-concept-artifacts)
        [[key artifact]] (filter (fn [[key _]]
                                   (and (= :concept (first key))
                                        (= :concept/conservation (second key))))
                                 artifacts)
        [_ id schema root] key
        reference {:ref/role :concept :ref/id id :ref/schema schema :ref/root root}
        result (adapters/resolve-concept-definition artifact reference)]
    (is (= adapters/concept-definition-schema schema))
    (is (hash-ref/valid-sha256-ref? root))
    (is (= :passed (:compatibility/status result)))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"does not match"
                          (adapters/resolve-concept-definition
                           artifact (assoc reference :ref/root
                                           (str "sha256:" (apply str (repeat 64 "0")))))))))

(deftest acceptance-policy-reference-uses-research-ratification-validator
  (let [policy (ratification/build-policy
                {:id :test/research-acceptance
                 :authority-root (str "sha256:" (apply str (repeat 64 "a")))
                 :eligible-principals [:researcher/alice :researcher/bob]
                 :threshold 2
                 :allow-dissent? true
                 :challenges-block? true
                 :require-independent? true
                 :require-validation? false})
        artifacts (adapters/research-acceptance-artifacts [policy])
        reference {:ref/role :acceptance-policy
                   :ref/id :test/research-acceptance
                   :ref/schema adapters/research-acceptance-policy-schema
                   :ref/root (:policy/root policy)}
        resolved (adapters/resolve-research-acceptance-policy policy reference)]
    (is (= 1 (count artifacts)))
    (is (= :passed (:compatibility/status resolved)))
    (is (= (:policy/root policy) (:ref/root resolved)))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"does not match"
                          (adapters/resolve-research-acceptance-policy
                           policy (assoc reference :ref/id :test/other))))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Duplicate researcher acceptance-policy"
                          (adapters/research-acceptance-artifacts [policy policy])))))

(deftest environment-reference-recomputes-hermetic-committed-root
  (let [environment (conformance-environment/environment
                     {:canonicalisation/id :test/canonical
                      :canonicalisation/implementation-root
                      (str "sha256:" (apply str (repeat 64 "b")))})
        artifacts (adapters/conformance-environment-artifacts [environment])
        reference {:ref/role :environment
                   :ref/id adapters/conformance-environment-id
                   :ref/schema adapters/conformance-environment-schema
                   :ref/root (str "sha256:" (:environment/root environment))}
        result (adapters/resolve-conformance-environment environment reference)]
    (is (= 1 (count artifacts)))
    (is (= :passed (:compatibility/status result)))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Invalid conformance environment"
                          (adapters/resolve-conformance-environment
                           (assoc-in environment [:environment/committed :canonicalisation/id]
                                     :test/tampered)
                           reference)))))

(deftest economic-policy-reference-uses-risk-policy-validator
  (let [policy (risk-policy/policy
                {:id "prf/withdrawal-limits"
                 :unit/root (str "sha256:" (apply str (repeat 64 "c")))
                 :basis :after
                 :limits [{:limit/id "total"
                           :limit/kind :global
                           :limit/amount 1000}]})
        artifacts (adapters/risk-limit-economic-policy-artifacts [policy])
        reference {:ref/role :economic-policy
                   :ref/id :prf/withdrawal-limits
                   :ref/schema adapters/risk-limit-economic-policy-schema
                   :ref/root (:risk-limit-policy/root policy)}
        result (adapters/resolve-risk-limit-economic-policy policy reference)]
    (is (= 1 (count artifacts)))
    (is (= :passed (:compatibility/status result)))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"does not match"
                          (adapters/resolve-risk-limit-economic-policy
                           policy (assoc reference :ref/root
                                         (str "sha256:" (apply str (repeat 64 "0")))))))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Duplicate economic-policy"
                          (adapters/risk-limit-economic-policy-artifacts [policy policy])))))

(deftest composition-invariant-identities-derive-from-registered-passive-claims
  (let [claim-id :pro-rata/conservation
        definition (adapters/passive-invariant-obligation-definition claim-id)
        registry (adapters/passive-invariant-obligation-registry [claim-id])
        capability (composition-fixtures/cap :test/allocation)
        claim (some #(when (= claim-id (:id %)) %)
                    passive-registries/claim-definitions)
        combination {:combination/id :test/passive-invariant-composition
                     :combination/version 1
                     :combination/nodes
                     [(composition-fixtures/node
                       :step/allocate
                       [(:capability/kind capability) (:capability/id capability)])]
                     :combination/input {:schema-ref :prf/award-amount-context.v1
                                         :semantic-type :amount}
                     :combination/expected-output
                     {:schema-ref :prf/calculation-result.v1
                      :semantic-type :amount}
                     :combination/verification
                     {:obligations
                      [{:obligation/kind :invariant
                        :obligation/ref claim-id
                        :obligation/scope {:subject :combination/output
                                           :phase :post-execution}}]}}
        artifacts (adapters/composition-artifacts
                   [{:combination combination
                     :capability-descriptors [capability]
                     :passive-invariant-claims [claim-id]}])
        invalid-claim-input {:combination combination
                             :capability-descriptors [capability]
                             :passive-invariant-claims [:test/unknown-invariant]}
        colliding-claim-input {:combination combination
                               :capability-descriptors [capability]
                               :passive-invariant-claims [claim-id]
                               :obligations {claim-id definition}}
        [_ policy] (first (:invariant-policies artifacts))]
    (is (= claim-id (:obligation/id definition)))
    (is (= (hash-ref/sha256-ref (:canonical-hash claim))
           (:obligation/root definition)))
    (is (hash-ref/valid-sha256-ref? (:obligation/input-contract-root definition)))
    (is (hash-ref/valid-sha256-ref?
         (:obligation/satisfaction-contract-root definition)))
    (is (= #{claim-id} (set (map :obligation/id
                                 (:invariant-policy/obligations policy)))))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Unknown or non-invariant"
                          (adapters/passive-invariant-obligation-definition
                           :projection-canonical-safe)))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Unknown or non-invariant"
                          (adapters/composition-artifacts [invalid-claim-input])))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"obligations conflict"
                          (adapters/composition-artifacts [colliding-claim-input])))))

(deftest research-definition-must-recompile-to-the-same-frozen-identity
  (let [source {:artifact/schema research-definition/source-schema
                :research/id :study/manifest-adapter
                :research/title "Manifest adapter study"
                :research/question "Does the frozen definition remain identical?"
                :research/vary {:parameter/size [1 2]}
                :research/measures
                [{:measure/id :measure/coverage
                  :measure/kind :requirement-margin.v1
                  :measure/domain {:kind :integer :unit :units}
                  :measure/observation {:observation/id :observation/coverage}
                  :measure/requirement {:requirement/kind :constant :value 1 :unit :units}
                  :measure/satisfying-direction :at-least}]
                :research/hypotheses []}
        frozen (research-definition/freeze-research source)
        artifacts (adapters/research-definition-artifacts [frozen])
        reference {:ref/role :research-definition
                   :ref/id :study/manifest-adapter
                   :ref/schema adapters/research-definition-schema
                   :ref/root (:research-definition/root frozen)}
        result (adapters/resolve-research-definition frozen reference)]
    (is (= 1 (count artifacts)))
    (is (= :passed (:compatibility/status result)))
    (is (thrown? clojure.lang.ExceptionInfo
                 (adapters/resolve-research-definition
                  (assoc-in frozen [:research-definition :research/title] "Tampered")
                  reference)))))

(deftest authority-policy-reference-establishes-identity-without-approval
  (let [policy {:authority-policy/schema "local-authority-policy.v1"
                :protocol/genesis-root genesis/protocol-genesis-fixture-root
                :execution/chain-id 31337
                :authority/governor "0xf39fd6e51aad88f6f4ce6ab8827279cfffb92266"
                :authority/capabilities (vec (sort authority-state/capabilities))}
        root (authority-state/local-authority-policy-root policy)
        reference {:ref/role :authority-policy
                   :ref/id adapters/local-authority-policy-id
                   :ref/schema :prf/local-authority-policy.v1
                   :ref/root root}
        artifacts (adapters/local-authority-policy-artifacts [policy])
        result (adapters/resolve-local-authority-policy policy reference)]
    (is (= 1 (count artifacts)))
    (is (= :passed (:compatibility/status result)))
    (is (= root (:ref/root result)))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"does not match"
                          (adapters/resolve-local-authority-policy
                           policy (assoc reference :ref/id :prf/other-policy))))))

(deftest evidence-policy-reference-is-bound-to-registered-policy-hash
  (let [artifacts (adapters/evidence-policy-artifacts)
        [[key policy]] (filter (fn [[key _]]
                                 (= :evidence-policy/computed (second key)))
                               artifacts)
        [_ id schema root] key
        reference {:ref/role :evidence-policy :ref/id id :ref/schema schema :ref/root root}
        result (adapters/resolve-evidence-policy policy reference)]
    (is (= adapters/evidence-policy-schema schema))
    (is (= :passed (:compatibility/status result)))
    (is (hash-ref/valid-sha256-ref? root))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"does not match"
                          (adapters/resolve-evidence-policy
                           policy (assoc reference :ref/root
                                         (str "sha256:" (apply str (repeat 64 "0")))))))))

(deftest benchmark-binding-comes-from-successful-manifest-resolution
  (let [catalogue (adapters/load-foundation-catalogue)
        manifest (definition/build-manifest
                  {:manifest/id :prf/foundation-concepts
                   :manifest/version 1
                   :manifest/profile :catalogue
                   :manifest/refs [{:ref/role :concept-catalogue
                                    :ref/id adapters/foundation-catalogue-id
                                    :ref/schema adapters/foundation-catalogue-schema
                                    :ref/root (:concept-bundle-catalogue/root catalogue)}]})
        file (java.io.File/createTempFile "prf-manifest-benchmark" ".edn")]
    (try
      (spit file (pr-str manifest))
      (let [binding (run-benchmark/resolve-manifest-binding
                     {:manifest-path (.getPath file)})]
        (is (= (:manifest/root manifest) (:manifest/root binding)))
        (is (hash-ref/valid-sha256-ref? (:resolved-composition/root binding)))
        (is (= :exact-artifact-closure (:verification/status binding))))
      (spit file (pr-str (assoc manifest :manifest/root
                                (str "sha256:" (apply str (repeat 64 "0"))))))
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #"did not resolve"
                            (run-benchmark/resolve-manifest-binding
                             {:manifest-path (.getPath file)})))
      (finally (.delete file)))))

(deftest explicit-use-case-registry-resolves-exact-definition-roots
  (let [artifacts (adapters/use-case-artifacts
                   "examples/use-cases/pro-rata-allocation/registry.edn")
        [key artifact] (first artifacts)
        [_role id schema root] key
        reference {:ref/role :use-case :ref/id id :ref/schema schema :ref/root root}
        result (adapters/resolve-use-case-definition artifact reference)]
    (is (= 1 (count artifacts)))
    (is (= adapters/use-case-definition-schema schema))
    (is (= (use-cases/definition-root (:definition artifact)) root))
    (is (= :passed (:compatibility/status result)))
    (is (= id (:ref/id result)))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"does not match"
                          (adapters/resolve-use-case-definition
                           artifact (assoc reference :ref/root
                                           (str "sha256:" (apply str (repeat 64 "0")))))))))

(deftest use-case-step-capabilities-are-mandatory-composition-dependencies
  (let [use-case-artifacts (adapters/use-case-artifacts
                            "examples/use-cases/pro-rata-allocation/registry.edn")
        [use-case-key use-case-artifact] (first use-case-artifacts)
        [_ id schema root] use-case-key
        use-case-ref {:ref/role :use-case :ref/id id :ref/schema schema :ref/root root}
        catalogue-ref {:ref/role :concept-catalogue
                       :ref/id :test/catalogue
                       :ref/schema :test/catalogue.v1
                       :ref/root (str "sha256:" (apply str (repeat 64 "a")))}
        catalogue-resolver (fn [_ reference]
                             (assoc reference :compatibility/status :passed
                                    :required-refs [] :required-invariants #{}
                                    :enforced-invariants #{}))
        catalog-key [:concept-catalogue (:ref/id catalogue-ref)
                     (:ref/schema catalogue-ref) (:ref/root catalogue-ref)]
        catalog-artifacts {catalog-key {:catalogue :fixture}}
        use-case-artifacts-map (merge catalog-artifacts use-case-artifacts)
        required-capabilities (->> (:use-case/step-capabilities
                                    (:definition use-case-artifact))
                                   (map :capability)
                                   distinct)
        descriptors (mapv (fn [{:keys [capability/kind capability/id capability/version]}]
                            {:capability/kind kind
                             :capability/id id
                             :capability/version version
                             :capability/contract-version 1
                             :entrypoint 'test.capability/run
                             :declared-dependencies []})
                          required-capabilities)
        capability-artifacts (adapters/capability-artifacts descriptors)
        all-artifacts (merge use-case-artifacts-map capability-artifacts)
        all-references (into [catalogue-ref use-case-ref]
                             (map (fn [descriptor]
                                    (let [artifact (adapters/capability-artifact descriptor)]
                                      {:ref/role :capability
                                       :ref/id (adapters/capability-reference-id descriptor)
                                       :ref/schema adapters/capability-descriptor-schema
                                       :ref/root (:root artifact)})))
                             descriptors)
        manifest-body {:manifest/schema :prf/manifest.v1
                       :manifest/id :test/pro-rata
                       :manifest/version 1
                       :manifest/profile :catalogue
                       :manifest/refs all-references}
        m (definition/build-manifest manifest-body)
        resolver-set (assoc adapters/resolvers
                            [:concept-catalogue :test/catalogue.v1] catalogue-resolver
                            :manifest/composition-check
                            (fn [_] {:compatibility/status :passed}))
        no-capabilities (resolution/resolve-manifest
                         m use-case-artifacts-map resolver-set)
        resolved (resolution/resolve-manifest m all-artifacts resolver-set)]
    (is (= 4 (count descriptors)))
    (is (not (:valid? no-capabilities)))
    (is (some #{:manifest/required-capability-missing}
              (map :error (:errors no-capabilities))))
    (is (:valid? resolved))
    (is (= 4 (count (:capability-identities resolved))))))

(deftest composition-reference-is-recompiled-by-the-prf-composition-compiler
  (let [capability (composition-fixtures/cap :test/allocation)
        combination {:combination/id :test/composition
                     :combination/version 1
                     :combination/nodes
                     [(composition-fixtures/node :step/allocate
                                                 [:economics/award-amount :test/allocation])]
                     :combination/input {:schema-ref :prf/award-amount-context.v1
                                         :semantic-type :amount}
                     :combination/expected-output {:schema-ref :prf/calculation-result.v1
                                                   :semantic-type :amount}}
        compiled (adapters/composition-artifacts
                  [{:combination combination
                    :capability-descriptors [capability]}])
        [[key artifact]] (seq (:compositions compiled))
        [_ id schema root] key
        reference {:ref/role :composition :ref/id id :ref/schema schema :ref/root root}
        resolved (adapters/resolve-composition-plan artifact reference)
        checked (adapters/composition-check
                 {:resolved [{:reference reference :identity-result resolved}]})]
    (is (= schema adapters/composition-plan-schema))
    (is (= :passed (:compatibility/status resolved)))
    (is (= (hash-ref/sha256-ref (composition-plan/plan-root (:plan artifact))) root))
    (is (= :passed (:compatibility/status checked)))
    (is (= 1 (count (:required-capabilities resolved))))
    (is (= 1 (count (:required-refs resolved))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (adapters/resolve-composition-plan
                  artifact (assoc reference :ref/root
                                  (str "sha256:" (apply str (repeat 64 "f")))))))))

(deftest application-composition-cannot-add-undeclared-step-capabilities
  (let [root (str "sha256:" (apply str (repeat 64 "a")))
        required {:capability/kind :economics/allocation
                  :capability/id :prf/pro-rata-allocation
                  :capability/version 1}
        other {:capability/kind :verification/admission
               :capability/id :prf/proof-admission
               :capability/version 1}
        composition {:reference {:ref/role :composition}
                     :identity-result {:composition/plan-root root
                                       :composition/obligation-root root
                                       :compatibility/status :passed
                                       :required-capabilities [required]}}
        composition-with-extra-capability
        (assoc-in composition [:identity-result :required-capabilities]
                  [required other])
        matching-use-case {:reference {:ref/role :use-case}
                           :identity-result {:required-capabilities [required]}}
        use-case-with-additional-stages {:reference {:ref/role :use-case}
                                         :identity-result
                                         {:required-capabilities [required other]}}]
    (is (= :passed (:compatibility/status
                    (adapters/composition-check
                     {:resolved [composition matching-use-case]}))))
    (is (= :passed (:compatibility/status
                    (adapters/composition-check
                     {:resolved [composition use-case-with-additional-stages]}))))
    (is (= :rejected (:compatibility/status
                      (adapters/composition-check
                       {:resolved [composition-with-extra-capability
                                   matching-use-case]}))))))

(deftest invariant-policy-is-derived-from-the-exact-compiled-composition
  (let [capability (composition-fixtures/cap :test/invariant)
        obligation-ref :test/ledger-balanced
        invariant-id :assurance/ledger-balanced
        root (fn [character] (str "sha256:" (apply str (repeat 64 character))))
        obligations
        {obligation-ref
         {:obligation/id invariant-id
          :obligation/kind :invariant
          :obligation/root (root "a")
          :obligation/input-contract-root (root "b")
          :obligation/satisfaction-contract-root (root "c")
          :obligation/scope-contract {:subjects #{:combination/output}
                                      :phases #{:post-execution}
                                      :node-id-required? false}}}
        combination {:combination/id :test/invariant-composition
                     :combination/version 1
                     :combination/nodes
                     [(composition-fixtures/node :step/invariant
                                                 [(:capability/kind capability)
                                                  (:capability/id capability)])]
                     :combination/input {:schema-ref :prf/award-amount-context.v1
                                         :semantic-type :amount}
                     :combination/expected-output {:schema-ref :prf/calculation-result.v1
                                                   :semantic-type :amount}
                     :combination/verification
                     {:obligations [{:obligation/kind :invariant
                                     :obligation/ref obligation-ref
                                     :obligation/scope {:subject :combination/output
                                                        :phase :post-execution}}]}}
        compiled (adapters/composition-artifacts
                  [{:combination combination
                    :capability-descriptors [capability]
                    :obligations obligations}])
        [composition-key composition-artifact] (first (:compositions compiled))
        [_ composition-id composition-schema composition-root] composition-key
        composition-ref {:ref/role :composition :ref/id composition-id
                         :ref/schema composition-schema :ref/root composition-root}
        [invariant-key invariant-policy] (first (:invariant-policies compiled))
        [_ invariant-id* invariant-schema invariant-root] invariant-key
        invariant-ref {:ref/role :invariant-policy :ref/id invariant-id*
                       :ref/schema invariant-schema :ref/root invariant-root}
        composition-result (adapters/resolve-composition-plan
                            composition-artifact composition-ref)
        invariant-result (adapters/resolve-composition-invariant-policy
                          invariant-policy invariant-ref)
        forged-obligations (update-in invariant-policy
                                      [:invariant-policy/obligations 0]
                                      assoc :obligation/root (root "d"))
        forged-body (select-keys forged-obligations
                                 [:plan/root :invariant-policy/obligations])
        forged-root (hash-ref/sha256-ref
                     (canonical/domain-hash :prf-manifest-invariant-policy-v1 forged-body))
        forged-policy (assoc forged-obligations :invariant-policy/root forged-root)
        forged-ref (assoc invariant-ref :ref/root forged-root)
        forged-result (adapters/resolve-composition-invariant-policy forged-policy forged-ref)
        compatibility (adapters/composition-check
                       {:resolved [{:reference composition-ref
                                    :identity-result composition-result}
                                   {:reference invariant-ref
                                    :identity-result invariant-result}]})
        mismatched (adapters/composition-check
                    {:resolved [{:reference composition-ref
                                 :identity-result composition-result}
                                {:reference invariant-ref
                                 :identity-result
                                 (assoc invariant-result :invariant-policy/plan-root
                                        (root "f"))}]})]
    (is (= (:combination/id combination) invariant-id*))
    (is (= :passed (:compatibility/status invariant-result)))
    (is (= #{invariant-id} (:required-invariants invariant-result)))
    (is (= #{invariant-id} (:enforced-invariants invariant-result)))
    (is (= :passed (:compatibility/status compatibility)))
    (is (= :rejected (:compatibility/status mismatched)))
    (is (= :rejected
           (:compatibility/status
            (adapters/composition-check
             {:resolved [{:reference composition-ref
                          :identity-result composition-result}
                         {:reference forged-ref :identity-result forged-result}]}))))))

(deftest use-case-capabilities-and-composition-plan-resolve-as-one-closure
  (let [capability (composition-fixtures/cap :test/allocation)
        capability-id {:capability/kind (:capability/kind capability)
                       :capability/id (:capability/id capability)
                       :capability/version (:capability/version capability)}
        validation-capability
        (assoc (composition-fixtures/cap :test/integer-domain)
               :capability/kind :validation/examination)
        validation-capability-id {:capability/kind (:capability/kind validation-capability)
                                  :capability/id (:capability/id validation-capability)
                                  :capability/version (:capability/version validation-capability)}
        validation-artifacts (adapters/capability-artifacts [validation-capability])
        [validation-key] (first validation-artifacts)
        [_ validation-id validation-schema validation-root] validation-key
        validation-ref {:ref/role :capability :ref/id validation-id
                        :ref/schema validation-schema :ref/root validation-root}
        combination {:combination/id :test/application-composition
                     :combination/version 1
                     :combination/nodes
                     [(composition-fixtures/node :step/allocate
                                                 [(:capability/kind capability)
                                                  (:capability/id capability)])]
                     :combination/input {:schema-ref :prf/award-amount-context.v1
                                         :semantic-type :amount}
                     :combination/expected-output {:schema-ref :prf/calculation-result.v1
                                                   :semantic-type :amount}}
        composition-set (adapters/composition-artifacts
                         [{:combination combination
                           :capability-descriptors [capability]}])
        [composition-key _] (first (:compositions composition-set))
        [_ composition-id composition-schema composition-root] composition-key
        composition-ref {:ref/role :composition :ref/id composition-id
                         :ref/schema composition-schema :ref/root composition-root}
        use-case {:concept/id :test/use-case
                  :use-case/step-capabilities
                  [{:sequence.step/id :step/allocate :capability capability-id}
                   {:sequence.step/id :step/examine-integer-domain
                    :capability validation-capability-id}]}
        use-case-root (use-cases/definition-root use-case)
        use-case-ref {:ref/role :use-case :ref/id :test/use-case
                      :ref/schema adapters/use-case-definition-schema
                      :ref/root use-case-root}
        catalogue-ref {:ref/role :concept-catalogue :ref/id :test/catalogue
                       :ref/schema :test/catalogue.v1
                       :ref/root (str "sha256:" (apply str (repeat 64 "a")))}
        catalog-key [:concept-catalogue (:ref/id catalogue-ref)
                     (:ref/schema catalogue-ref) (:ref/root catalogue-ref)]
        use-case-key [:use-case (:ref/id use-case-ref)
                      (:ref/schema use-case-ref) (:ref/root use-case-ref)]
        use-case-artifact {:definition use-case}
        reference-set [catalogue-ref use-case-ref composition-ref validation-ref]
        manifest (definition/build-manifest
                  {:manifest/id :test/composed-application
                   :manifest/version 1
                   :manifest/profile :catalogue
                   :manifest/refs reference-set})
        catalogue-resolver (fn [_ reference]
                             (assoc reference :compatibility/status :passed
                                    :required-refs [] :required-capabilities []
                                    :required-invariants #{} :enforced-invariants #{}))
        resolver-set (assoc adapters/resolvers
                            [:concept-catalogue :test/catalogue.v1] catalogue-resolver)
        artifacts (merge {catalog-key {:catalogue :fixture}
                          use-case-key use-case-artifact}
                         (:compositions composition-set)
                         (:capabilities composition-set)
                         validation-artifacts)
        resolved (resolution/resolve-manifest manifest artifacts resolver-set)
        unrelated-capability (composition-fixtures/cap :test/unrelated)
        unrelated-capability-artifacts (adapters/capability-artifacts [unrelated-capability])
        unrelated-key (first (keys unrelated-capability-artifacts))
        unrelated-ref {:ref/role :capability :ref/id (nth unrelated-key 1)
                       :ref/schema (nth unrelated-key 2) :ref/root (nth unrelated-key 3)}
        mismatched-use-case (assoc use-case :use-case/step-capabilities
                                   [{:capability (select-keys unrelated-capability
                                                              [:capability/kind :capability/id
                                                               :capability/version])}])
        mismatched-use-case-ref (assoc use-case-ref :ref/root
                                       (use-cases/definition-root mismatched-use-case))
        mismatched-use-case-key [:use-case (:ref/id mismatched-use-case-ref)
                                 (:ref/schema mismatched-use-case-ref)
                                 (:ref/root mismatched-use-case-ref)]
        mismatched-manifest (definition/build-manifest
                             {:manifest/id :test/composition-omits-required-step
                              :manifest/version 1 :manifest/profile :catalogue
                              :manifest/refs [catalogue-ref mismatched-use-case-ref
                                              composition-ref unrelated-ref]})
        mismatched-artifacts (merge
                              {catalog-key {:catalogue :fixture}
                               mismatched-use-case-key {:definition mismatched-use-case}}
                              (:compositions composition-set)
                              (:capabilities composition-set)
                              unrelated-capability-artifacts)
        mismatched-resolution (resolution/resolve-manifest
                               mismatched-manifest mismatched-artifacts resolver-set)]
    (is (:valid? resolved) (pr-str (:errors resolved)))
    (is (= #{:concept-catalogue :use-case :composition :capability}
           (set (map :ref/role (:resolved-references resolved)))))
    (is (= #{capability-id validation-capability-id}
           (set (:required-capabilities resolved))))
    (is (re-matches #"sha256:[0-9a-f]{64}" (:resolved-composition/root resolved)))
    (is (not (:valid? mismatched-resolution)))
    (is (some #{:manifest/composition-incompatible}
              (map :error (:errors mismatched-resolution))))))

(deftest application-profile-resolves-existing-use-case-economics-and-policy-artifacts
  (let [root (fn [c] (str "sha256:" (apply str (repeat 64 c))))
        loaded-use-cases (use-cases/load-use-case-registry
                          "examples/use-cases/ecommerce/registry.edn")
        source-use-case (first (:use-cases loaded-use-cases))
        ;; Test-scoped sequence requirement aligns the use-case projection with
        ;; the capability compiled below. This is not a production use-case.
        use-case-definition
        (assoc source-use-case :use-case/step-capabilities
               [{:sequence.step/id :step/award-amount
                 :capability {:capability/kind :economics/award-amount
                              :capability/id :prf/rate-of-gross
                              :capability/version 1}}])
        use-case-id (:concept/id use-case-definition)
        use-case-root (use-cases/definition-root use-case-definition)
        use-case-key [:use-case use-case-id adapters/use-case-definition-schema
                      use-case-root]
        use-case-artifacts
        {use-case-key {:definition use-case-definition
                       :registry/id "test-scoped-application-fixture"
                       :registry/root (root "0")}}
        use-case-schema adapters/use-case-definition-schema
        use-case-ref {:ref/role :use-case :ref/id use-case-id
                      :ref/schema use-case-schema :ref/root use-case-root}
        capability (first (filter #(= [:economics/award-amount :prf/rate-of-gross]
                                      [(:capability/kind %) (:capability/id %)])
                                  core-economics/core-capabilities))
        capability-artifacts (adapters/capability-artifacts [capability])
        [capability-key] (first capability-artifacts)
        [_ capability-id capability-schema capability-root] capability-key
        capability-ref {:ref/role :capability :ref/id capability-id
                        :ref/schema capability-schema :ref/root capability-root}
        combination {:combination/id :test/ecommerce-purchase-composition
                     :combination/version 1
                     :combination/nodes
                     [(composition-fixtures/node
                       :step/award-amount
                       [(:capability/kind capability) (:capability/id capability)])]
                     :combination/input {:schema-ref :prf/award-amount-context.v1
                                         :semantic-type :amount}
                     :combination/expected-output {:schema-ref :prf/calculation-result.v1
                                                   :semantic-type :amount}
                     :combination/verification
                     {:obligations
                      [{:obligation/kind :invariant
                        :obligation/ref :test/amount-conservation
                        :obligation/scope {:subject :combination/output
                                           :phase :post-execution}}]}}
        obligation-definition
        ;; Test-scoped invariant identity exercises the manifest adapter path;
        ;; it is not a registered production assurance definition.
        {:obligation/id :test/amount-conservation
         :obligation/kind :invariant
         :obligation/root (root "a")
         :obligation/input-contract-root (root "b")
         :obligation/satisfaction-contract-root (root "c")
         :obligation/scope-contract {:subjects #{:combination/output}
                                     :phases #{:post-execution}
                                     :node-id-required? false}}
        composition-set (adapters/composition-artifacts
                         [{:combination combination
                           :capability-descriptors [capability]
                           :obligations {:test/amount-conservation obligation-definition}}])
        [composition-key] (first (:compositions composition-set))
        [_ composition-id composition-schema composition-root] composition-key
        composition-ref {:ref/role :composition :ref/id composition-id
                         :ref/schema composition-schema :ref/root composition-root}
        [invariant-key] (first (:invariant-policies composition-set))
        [_ invariant-id invariant-schema invariant-root] invariant-key
        invariant-ref {:ref/role :invariant-policy :ref/id invariant-id
                       :ref/schema invariant-schema :ref/root invariant-root}
        benchmark (benchmark-manifest/build-manifest
                   {:benchmark/id :test/ecommerce-outcome
                    :benchmark/evidence-class :analytic
                    :benchmark/outcome-policy
                    {:policy/kind :all-of
                     :policy/inputs [{:input/kind :scenario-results
                                      :input/selection :all}]}})
        benchmark-set (adapters/benchmark-artifacts [benchmark])
        [outcome-key] (first (filter (fn [[key _]] (= :outcome-policy (first key)))
                                     benchmark-set))
        [_ outcome-id outcome-schema outcome-root] outcome-key
        outcome-ref {:ref/role :outcome-policy :ref/id outcome-id
                     :ref/schema outcome-schema :ref/root outcome-root}
        policy (risk-policy/policy {:id "ecommerce/limits"
                                    :unit/root (root "d")
                                    :basis :after
                                    :limits [{:limit/id "purchase-cap"
                                              :limit/kind :global
                                              :limit/amount 1000000}]})
        economic-set (adapters/risk-limit-economic-policy-artifacts [policy])
        [economic-key] (first economic-set)
        [_ economic-id economic-schema economic-root] economic-key
        economic-ref {:ref/role :economic-policy :ref/id economic-id
                      :ref/schema economic-schema :ref/root economic-root}
        environment (conformance-environment/environment
                     {:profile/root (root "e")
                      :implementation-registry/root (root "f")
                      :schema-catalog/root (root "1")
                      :claim-policy-catalog/root (root "2")
                      :canonicalisation/id :prf-canonical-edn.v1
                      :canonicalisation/implementation-root (root "3")})
        environment-set (adapters/conformance-environment-artifacts [environment])
        [environment-key] (first environment-set)
        [_ environment-id environment-schema environment-root] environment-key
        environment-ref {:ref/role :environment :ref/id environment-id
                         :ref/schema environment-schema :ref/root environment-root}
        evidence-set (adapters/evidence-policy-artifacts)
        [evidence-key] (first evidence-set)
        [_ evidence-id evidence-schema evidence-root] evidence-key
        evidence-ref {:ref/role :evidence-policy :ref/id evidence-id
                      :ref/schema evidence-schema :ref/root evidence-root}
        manifest (definition/build-manifest
                  {:manifest/id :test/ecommerce-application
                   :manifest/version 1
                   :manifest/profile :application
                   :manifest/refs [use-case-ref capability-ref composition-ref
                                   invariant-ref economic-ref outcome-ref
                                   evidence-ref environment-ref]})
        artifacts (merge use-case-artifacts capability-artifacts
                         (:compositions composition-set)
                         (:capabilities composition-set)
                         (:invariant-policies composition-set)
                         benchmark-set economic-set environment-set evidence-set)
        resolved (resolution/resolve-manifest manifest artifacts adapters/resolvers)]
    (is (:valid? resolved) (pr-str (:errors resolved)))
    (is (= (:manifest/root manifest) (:manifest/root resolved)))
    (is (= #{:use-case :capability :composition :invariant-policy
             :economic-policy :benchmark :outcome-policy :evidence-policy :environment}
           (set (map :ref/role (:resolved-references resolved)))))
    (is (= :passed (:compatibility/status resolved)))
    (is (some #(= (:ref/root composition-ref) (:ref/root %))
              (:resolved-references resolved)))))

(deftest requirement-mapping-resolves-exact-prf-dependencies-in-manifest-closure
  (let [catalogue-artifacts (adapters/foundation-catalogue-artifacts)
        [catalogue-key] (first catalogue-artifacts)
        [_ catalogue-id catalogue-schema catalogue-root] catalogue-key
        catalogue-ref {:ref/role :concept-catalogue :ref/id catalogue-id
                       :ref/schema catalogue-schema :ref/root catalogue-root}
        mapping (requirement-mapping/build
                 {:requirement-mapping/id :test/standard
                  :requirement-mapping/issuer "Test source owner (unverified)"
                  :requirement-mapping/source
                  {:source/id "test-standard"
                   :source/version "2026-01"
                   :source/root (str "sha256:" (apply str (repeat 64 "a")))}
                  :requirement-mapping/requirements
                  [{:requirement/id "STD-1"
                    :requirement/locator "section/1"
                    :requirement/text "Define and preserve a concept catalogue."
                    :requirement/refs [catalogue-ref]}]})
        mapping-ref (requirement-mapping/reference mapping)
        manifest (definition/build-manifest
                  {:manifest/id :test/requirements
                   :manifest/version 1
                   :manifest/profile :catalogue
                   :manifest/refs [catalogue-ref mapping-ref]})
        mapping-artifacts (adapters/requirement-mapping-artifacts [mapping])
        resolved (resolution/resolve-manifest
                  manifest (merge catalogue-artifacts mapping-artifacts)
                  adapters/resolvers)]
    (is (:valid? resolved) (pr-str (:errors resolved)))
    (is (= #{:concept-catalogue :requirement-mapping}
           (set (map :ref/role (:resolved-references resolved)))))
    (is (some #(= catalogue-root (:ref/root %))
              (:resolved-references resolved)))
    (is (= :passed (:compatibility/status resolved)))))
