(ns resolver-sim.manifest.resolution-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.manifest.definition :as definition]
            [resolver-sim.manifest.resolution :as resolution]))

(def root-a (str "sha256:" (apply str (repeat 64 "a"))))
(def root-b (str "sha256:" (apply str (repeat 64 "b"))))
(def root-c (str "sha256:" (apply str (repeat 64 "c"))))

(defn manifest-ref [role id schema root]
  {:ref/role role :ref/id id :ref/schema schema :ref/root root})

(def ref-a (manifest-ref :concept-catalogue :test/catalogue :test/catalogue.v1 root-a))
(def ref-b (manifest-ref :concept :test/concept :test/concept.v1 root-b))
(def ref-c (manifest-ref :concept :test/other :test/concept.v1 root-c))
(def ref-composition (manifest-ref :composition :test/composition
                                   :test/composition.v1 root-c))

(defn manifest [refs]
  (definition/build-manifest {:manifest/id :test/manifest
                              :manifest/version 1
                              :manifest/profile :catalogue
                              :manifest/refs refs}))

(defn artifact-map [& references]
  (into {} (map (fn [reference]
                  [[(:ref/role reference) (:ref/id reference)
                    (:ref/schema reference) (:ref/root reference)]
                   {:artifact/reference reference}]))
        references))

(defn resolver-for [reference required-refs required-invariants enforced-invariants status]
  (fn [_artifact _requested]
    (assoc reference
           :compatibility/status status
           :required-refs required-refs
           :required-invariants required-invariants
           :enforced-invariants enforced-invariants)))

(defn checkers-for [entries & {:keys [composition-check]}]
  (cond-> (into {} entries)
    composition-check (assoc :manifest/composition-check composition-check)))

(deftest resolves-exact-references-and-builds-closure-root
  (let [m (manifest [ref-a])
        result (resolution/resolve-manifest
                m (artifact-map ref-a)
                (checkers-for [[[(:ref/role ref-a) (:ref/schema ref-a)]
                                (resolver-for ref-a [] #{} #{} :passed)]]))]
    (is (:valid? result))
    (is (= (:manifest/root m) (:manifest/root result)))
    (is (re-matches #"sha256:[0-9a-f]{64}" (:resolved-composition/root result)))
    (is (= 1 (count (:dependency-edges result))))
    (is (= :passed (:compatibility/status result))))
  (testing "missing artifact and identity substitution fail closed"
    (let [m (manifest [ref-a])
          missing (resolution/resolve-manifest m {} {})
          wrong-resolver (fn [_ _] (assoc ref-a :ref/root root-b
                                          :compatibility/status :passed))
          mismatch (resolution/resolve-manifest
                    m (artifact-map ref-a)
                    {[(:ref/role ref-a) (:ref/schema ref-a)] wrong-resolver})]
      (is (not (:valid? missing)))
      (is (= :manifest/reference-unresolved (-> missing :errors first :error)))
      (is (not (:valid? mismatch)))
      (is (= :manifest/resolved-identity-mismatch
             (-> mismatch :errors first :error))))))

(deftest multi-artifact-composition-requires-an-explicit-compatible-plan
  (let [m (manifest [ref-a ref-composition])
        artifacts (artifact-map ref-a ref-composition)
        resolvers (checkers-for
                   [[[(:ref/role ref-a) (:ref/schema ref-a)]
                     (resolver-for ref-a [] #{} #{} :passed)]
                    [[(:ref/role ref-composition) (:ref/schema ref-composition)]
                     (resolver-for ref-composition [] #{} #{} :passed)]])
        no-check (resolution/resolve-manifest m artifacts resolvers)
        incompatible (resolution/resolve-manifest
                      m artifacts
                      (assoc resolvers :manifest/composition-check
                             (fn [_] {:compatibility/status :rejected})))
        compatible (resolution/resolve-manifest
                    m artifacts
                    (assoc resolvers :manifest/composition-check
                           (fn [_] {:compatibility/status :passed
                                    :composition/plan-root root-c})))]
    (is (not (:valid? no-check)))
    (is (some #{:manifest/composition-check-unregistered}
              (map :error (:errors no-check))))
    (is (not (:valid? incompatible)))
    (is (= :manifest/composition-incompatible (-> incompatible :errors last :error)))
    (is (:valid? compatible))
    (is (= 2 (count (:dependency-edges compatible)))))
  (testing "non-composition multi-reference manifests do not need a plan checker"
    (let [m (manifest [ref-a ref-b])
          artifacts (artifact-map ref-a ref-b)
          resolvers (checkers-for
                     [[[(:ref/role ref-a) (:ref/schema ref-a)]
                       (resolver-for ref-a [] #{} #{} :passed)]
                      [[(:ref/role ref-b) (:ref/schema ref-b)]
                       (resolver-for ref-b [] #{} #{} :passed)]])
          result (resolution/resolve-manifest m artifacts resolvers)]
      (is (:valid? result))
      (is (= 2 (count (:resolved-references result))))))
  (testing "artifact compatibility rejection is not treated as a successful composition"
    (let [m (manifest [ref-a])
          result (resolution/resolve-manifest
                  m (artifact-map ref-a)
                  (checkers-for [[[(:ref/role ref-a) (:ref/schema ref-a)]
                                  (resolver-for ref-a [] #{} #{} :rejected)]]))]
      (is (not (:valid? result)))
      (is (= :manifest/resolved-identity-mismatch (-> result :errors first :error))))))

(deftest required-dependencies-are-closed-and-cycles-are-rejected
  (let [m (manifest [ref-a])
        closed (resolution/resolve-manifest
                m (artifact-map ref-a ref-b)
                (checkers-for [[[(:ref/role ref-a) (:ref/schema ref-a)]
                                (resolver-for ref-a [ref-b] #{} #{} :passed)]
                               [[(:ref/role ref-b) (:ref/schema ref-b)]
                                (resolver-for ref-b [] #{} #{} :passed)]]
                              :composition-check (fn [_] {:compatibility/status :passed})))
        cycle (resolution/resolve-manifest
               m (artifact-map ref-a ref-b)
               (checkers-for [[[(:ref/role ref-a) (:ref/schema ref-a)]
                               (resolver-for ref-a [ref-b] #{} #{} :passed)]
                              [[(:ref/role ref-b) (:ref/schema ref-b)]
                               (resolver-for ref-b [ref-a] #{} #{} :passed)]]))]
    (is (:valid? closed))
    (is (= 2 (count (:resolved-references closed))))
    (is (= 2 (count (:dependency-edges closed))))
    (is (not (:valid? cycle)))
    (is (some #{:manifest/dependency-cycle} (map :error (:errors cycle))))))

(deftest required-invariants-cannot-be-weakened
  (let [policy-ref (manifest-ref :invariant-policy :test/policy :test/policy.v1 root-c)
        m (manifest [ref-a policy-ref])
        artifacts (artifact-map ref-a policy-ref)
        resolvers (checkers-for
                   [[[(:ref/role ref-a) (:ref/schema ref-a)]
                     (resolver-for ref-a [] #{:concept/conservation} #{} :passed)]
                    [[(:ref/role policy-ref) (:ref/schema policy-ref)]
                     (resolver-for policy-ref [] #{} #{} :passed)]]
                   :composition-check (fn [_] {:compatibility/status :passed}))
        result (resolution/resolve-manifest m artifacts resolvers)
        enforcing (assoc-in resolvers [[:invariant-policy (:ref/schema policy-ref)]]
                            (resolver-for policy-ref [] #{} #{:concept/conservation} :passed))
        accepted (resolution/resolve-manifest m artifacts enforcing)]
    (is (not (:valid? result)))
    (is (some #{:manifest/mandatory-invariants-weakened}
              (map :error (:errors result))))
    (is (:valid? accepted))))

(deftest an-unsealed-manifest-cannot-resolve
  (let [draft {:manifest/schema :prf/manifest.v1
               :manifest/id :test/draft :manifest/version 1
               :manifest/profile :catalogue :manifest/refs [ref-a]}
        result (resolution/resolve-manifest draft (artifact-map ref-a) {})]
    (is (not (:valid? result)))
    (is (= :manifest/root-required (-> result :errors first :error)))))
