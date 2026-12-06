(ns resolver-sim.manifest.application-binding
  "Bind an existing ordered use-case application assertion to a resolved
   Manifest V1 closure. This validates identity and invocation-root structure;
   v2 invocation bindings also recompute their included evidence-content roots.
   It does not establish evidence origin or execute capabilities."
  (:require [resolver-sim.manifest.adapters :as manifest-adapters]
            [resolver-sim.manifest.definition :as manifest-definition]
            [resolver-sim.manifest.validation :as manifest-validation]
            [resolver-sim.use-cases.application :as use-case-application]
            [resolver-sim.use-cases.registry :as use-cases]))

(defn- capability-identity [capability]
  (select-keys capability
               [:capability/kind :capability/id :capability/version]))

(defn- rejected [reason details]
  {:application-binding/status :rejected
   :application-binding/issues [{:issue/reason reason :details details}]})

(defn verify-binding
  "Verify one :prf/use-case-application.v1 artifact against a successful
   manifest resolution and the same explicit use-case registry. `bundle` has
   exactly :application and :invocation-bindings. Its evidence status is
   `:contents-verified` only when every invocation uses v2 content-bearing
   bindings; otherwise it is `:identity-roots-only`. Content-root verification
   does not authenticate evidence origin or execute capabilities."
  [manifest resolved loaded bundle]
  (let [manifest-check (manifest-validation/validate-sealed-manifest manifest)
        expected-manifest-root (when (:valid? manifest-check)
                                 (manifest-definition/manifest-root manifest))
        application (:application bundle)
        invocation-bindings (:invocation-bindings bundle)]
    (cond
      (not (:valid? manifest-check))
      (rejected :manifest-not-sealed-or-invalid
                {:errors (:errors manifest-check)})

      (not (:valid? resolved))
      (rejected :manifest-closure-not-resolved
                {:manifest/status (:compatibility/status resolved)})

      (not= expected-manifest-root (:manifest/root resolved))
      (rejected :manifest-resolution-root-mismatch
                {:expected expected-manifest-root :actual (:manifest/root resolved)})

      (not= :application (:manifest/profile manifest))
      (rejected :manifest-profile-not-application
                {:manifest/profile (:manifest/profile manifest)})

      (not (and (map? bundle)
                (= #{:application :invocation-bindings} (set (keys bundle)))
                (map? application)
                (vector? invocation-bindings)))
      (rejected :application-binding-envelope-invalid
                {:keys (when (map? bundle) (set (keys bundle)))})

      :else
      (let [use-case-id (get-in application [:application/use-case :id])
            definition (get (use-cases/use-case-index loaded) use-case-id)
            definition-root (when definition (use-cases/definition-root definition))
            use-case-entries (filterv (fn [{:keys [reference]}]
                                        (and (= :use-case (:ref/role reference))
                                             (= use-case-id (:ref/id reference))
                                             (= definition-root (:ref/root reference))
                                             (= manifest-adapters/use-case-definition-schema
                                                (:ref/schema reference))))
                                      (:artifacts resolved))
            use-case-entry (when (= 1 (count use-case-entries))
                             (first use-case-entries))
            matching-use-case? (some? use-case-entry)
            matching-registry? (and matching-use-case?
                                    (= (:use-case-registry/root loaded)
                                       (get-in use-case-entry [:artifact :registry/root])))
            capability-entries (->> (:artifacts resolved)
                                    (filter #(= :capability
                                                (get-in % [:reference :ref/role])))
                                    (map (fn [entry]
                                           {:descriptor (get-in entry [:artifact :descriptor])
                                            :identity (get-in entry [:identity-result
                                                                     :artifact/identity])
                                            :root (get-in entry [:reference :ref/root])}))
                                    vec)
            required (get definition :use-case/step-capabilities)
            descriptors (when (and definition (vector? required))
                          (mapv (fn [step]
                                  (let [identity (capability-identity (:capability step))
                                        matches (filter #(= identity (:identity %))
                                                        capability-entries)]
                                    (when (= 1 (count matches))
                                      (:descriptor (first matches)))))
                                required))
            validation (when (and matching-use-case?
                                  (= (count required) (count descriptors))
                                  (every? some? descriptors))
                         (use-case-application/valid-application
                          loaded invocation-bindings descriptors application))]
        (cond
          (nil? definition)
          (rejected :application-use-case-unknown {:use-case/id use-case-id})

          (not matching-use-case?)
          (rejected :application-use-case-not-in-manifest-closure
                    {:use-case/id use-case-id :definition/root definition-root})

          (not matching-registry?)
          (rejected :application-use-case-registry-mismatch
                    {:use-case/id use-case-id
                     :resolved-registry/root (get-in use-case-entry
                                                     [:artifact :registry/root])
                     :binding-registry/root (:use-case-registry/root loaded)})

          (or (not (vector? required))
              (not= (count required) (count descriptors))
              (some nil? descriptors))
          (rejected :application-step-capability-not-in-manifest-closure
                    {:use-case/id use-case-id
                     :required (mapv #(capability-identity (:capability %)) required)})

          (not (:valid? validation))
          (rejected :application-binding-invalid
                    {:issues (:issues validation)})

          :else
          (let [evidence-verified? (every? #(= use-case-application/capability-binding-content-schema
                                               (:binding/schema %))
                                           invocation-bindings)]
            {:application-binding/status :passed
             :application/root (:application/root application)
             :manifest/root (:manifest/root resolved)
             :resolved-composition/root (:resolved-composition/root resolved)
             :use-case/id use-case-id
             :use-case/definition-root definition-root
             :capability-count (count descriptors)
             :invocation-binding-count (count invocation-bindings)
             :evidence/status (if evidence-verified?
                                :contents-verified
                                :identity-roots-only)}))))))
