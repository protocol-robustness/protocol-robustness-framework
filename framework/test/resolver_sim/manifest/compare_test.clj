(ns resolver-sim.manifest.compare-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.manifest.compare :as comparison]
            [resolver-sim.manifest.definition :as definition]
            [resolver-sim.manifest.requirement-mapping :as requirement-mapping]))

(def root-a (str "sha256:" (apply str (repeat 64 "a"))))
(def root-b (str "sha256:" (apply str (repeat 64 "b"))))
(def root-c (str "sha256:" (apply str (repeat 64 "c"))))

(defn manifest-ref [role id schema root]
  {:ref/role role :ref/id id :ref/schema schema :ref/root root})

(defn manifest [use-case-root policy-root]
  (definition/build-manifest
   {:manifest/schema :prf/manifest.v1
    :manifest/id :test/application
    :manifest/version 1
    :manifest/profile :application
    :manifest/refs [(manifest-ref :use-case :test/use-case :test/use-case.v1 use-case-root)
                    (manifest-ref :capability :test/capability :test/capability.v1 root-a)
                    (manifest-ref :composition :test/composition :test/composition.v1 root-c)
                    (manifest-ref :invariant-policy :test/invariants :test/invariant-policy.v1 policy-root)
                    (manifest-ref :economic-policy :test/economics :test/economic-policy.v1 root-b)
                    (manifest-ref :outcome-policy :test/outcomes :test/outcome-policy.v1 root-a)
                    (manifest-ref :evidence-policy :test/evidence :test/evidence-policy.v1 root-b)
                    (manifest-ref :environment :test/environment :test/environment.v1 root-c)]}))

(defn resolved [manifest concept-root]
  {:valid? true
   :manifest/root (:manifest/root manifest)
   :resolved-references (conj (:manifest/refs manifest)
                              (manifest-ref :concept :test/concept
                                            :test/concept.v1 concept-root))})

(deftest comparison-reports-direct-semantic-changes-and-never-transfers-acceptance
  (let [baseline (manifest root-a root-b)
        candidate (manifest root-a root-c)
        report (comparison/compare-manifests baseline candidate)]
    (is (:valid? report))
    (is (not (:equivalent? report)))
    (is (:reassessment-required? report))
    (is (false? (:acceptance-transfers? report)))
    (is (= [:invariants] (:affected-requirements report)))
    (is (= :not-supplied (get-in report [:resolved-dependencies :status])))
    (is (= 1 (count (get-in report [:references :changed]))))))

(deftest comparison-detects-transitive-dependency-changes
  (let [baseline (manifest root-a root-b)
        candidate (manifest root-a root-b)
        baseline-resolution (resolved baseline root-b)
        candidate-resolution (resolved candidate root-c)
        report (comparison/compare-manifests baseline candidate
                                             baseline-resolution candidate-resolution)]
    (is (:valid? report))
    (is (false? (:equivalent? report)))
    (is (:reassessment-required? report))
    (is (= :compared (get-in report [:resolved-dependencies :status])))
    (is (= [:concepts]
           (:affected-requirements report)))
    (is (= 1 (count (get-in report [:resolved-dependencies :changed]))))))

(deftest changed-identity-fields-also-require-reassessment
  (let [baseline (manifest root-a root-b)
        candidate (assoc baseline :manifest/version 2)
        report (comparison/compare-manifests baseline candidate)]
    (is (not (:valid? report)))
    (is (:reassessment-required? report))
    (is (false? (:acceptance-transfers? report)))))

(deftest comparison-identifies-external-requirement-ids-from-mapping-artifacts
  (let [catalogue-ref (manifest-ref :concept-catalogue :test/catalogue
                                    :test/catalogue.v1 root-a)
        mapped-ref-a (manifest-ref :concept :concept/conservation
                                   :prf/concept-definition.v1 root-b)
        mapped-ref-b (manifest-ref :concept :concept/conservation
                                   :prf/concept-definition.v1 root-c)
        mapping-body (fn [source-root requirements]
                       {:requirement-mapping/id :issuer/standard-v1
                        :requirement-mapping/issuer "Issuer identity (unverified)"
                        :requirement-mapping/source
                        {:source/id "standard-42"
                         :source/version "2026-01"
                         :source/root source-root}
                        :requirement-mapping/requirements requirements})
        requirement (fn [text reference]
                      {:requirement/id "STD-42.1"
                       :requirement/locator "section/42/1"
                       :requirement/text text
                       :requirement/refs [reference]})
        baseline-mapping (requirement-mapping/build
                          (mapping-body root-b
                                        [(requirement "Conserve assets" mapped-ref-a)]))
        candidate-mapping (requirement-mapping/build
                           (mapping-body root-c
                                         [(requirement "Preserve and reconcile assets" mapped-ref-b)
                                          {:requirement/id "STD-42.2"
                                           :requirement/locator "section/42/2"
                                           :requirement/text "Record all liabilities"
                                           :requirement/refs [catalogue-ref]}]))
        baseline-mapping-ref (requirement-mapping/reference baseline-mapping)
        candidate-mapping-ref (requirement-mapping/reference candidate-mapping)
        manifest-for (fn [mapping-ref]
                       (definition/build-manifest
                        {:manifest/id :test/standard-assurance
                         :manifest/version 1
                         :manifest/profile :catalogue
                         :manifest/refs [catalogue-ref mapping-ref]}))
        baseline (manifest-for baseline-mapping-ref)
        candidate (manifest-for candidate-mapping-ref)
        issuer-change (requirement-mapping/build
                       (assoc baseline-mapping
                              :requirement-mapping/issuer "Different unverified issuer claim"))
        issuer-candidate (manifest-for (requirement-mapping/reference issuer-change))
        artifacts-for (fn [mapping]
                        (let [reference (requirement-mapping/reference mapping)]
                          {[(:ref/role reference) (:ref/id reference)
                            (:ref/schema reference) (:ref/root reference)] mapping}))
        report (comparison/compare-manifests
                baseline candidate nil nil
                (artifacts-for baseline-mapping)
                (artifacts-for candidate-mapping))]
    (is (:valid? report))
    (is (= :compared (get-in report [:external-requirements :status])))
    (is (= ["STD-42.1" "STD-42.2"]
           (get-in report [:external-requirements :affected-ids])))
    (is (= #{"changed" "added"}
           (set (map (comp name :status)
                     (get-in report [:external-requirements :changes])))))
    (is (some #{:external-requirements} (:affected-requirements report)))
    (let [issuer-report (comparison/compare-manifests
                         baseline issuer-candidate nil nil
                         (artifacts-for baseline-mapping)
                         (artifacts-for issuer-change))]
      (is (= ["STD-42.1"]
             (get-in issuer-report [:external-requirements :affected-ids]))))))
