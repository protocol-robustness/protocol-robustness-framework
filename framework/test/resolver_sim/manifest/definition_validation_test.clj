(ns resolver-sim.manifest.definition-validation-test
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.data.json :as json]
            [resolver-sim.manifest.definition :as definition]
            [resolver-sim.manifest.cli :as cli]
            [resolver-sim.manifest.validation :as validation]))

(def root-a (str "sha256:" (apply str (repeat 64 "a"))))
(def root-b (str "sha256:" (apply str (repeat 64 "b"))))

(defn manifest-ref [role id schema root]
  {:ref/role role :ref/id id :ref/schema schema :ref/root root})

(defn catalogue-body []
  {:manifest/schema :prf/manifest.v1
   :manifest/id :test/catalogue
   :manifest/version 1
   :manifest/profile :catalogue
   :manifest/refs [(manifest-ref :concept :test/concept :test/concept.v1 root-b)
                   (manifest-ref :concept-catalogue :test/catalogue :test/catalogue.v1 root-a)]})

(deftest manifest-roots-are-canonical-and-bind-semantic-fields
  (let [body (catalogue-body)
        first-manifest (definition/build-manifest body)
        reordered (definition/build-manifest (update body :manifest/refs reverse))
        changed (definition/build-manifest (assoc body :manifest/version 2))]
    (is (= (:manifest/root first-manifest) (:manifest/root reordered)))
    (is (= (:manifest/refs first-manifest) (:manifest/refs reordered)))
    (is (not= (:manifest/root first-manifest) (:manifest/root changed)))
    (is (:valid? (validation/validate-sealed-manifest first-manifest)))))

(deftest json-cli-output-preserves-namespaced-field-identities
  (let [manifest (definition/build-manifest (catalogue-body))
        file (java.io.File/createTempFile "prf-manifest-json" ".edn")]
    (try
      (spit file (pr-str manifest))
      (let [output (with-out-str
                     (is (= 0 (:exit-code (cli/show {:json? true
                                                     :cmd/args [(.getPath file)]})))))]
        (is (re-find #"manifest/id" output))
        (is (re-find #"manifest/root" output))
        (is (re-find #"test/catalogue" output))
        (is (not (re-find #"\"id\"" output))))
      (finally (.delete file)))))

(deftest stale-roots-and-unsupported-schemas-fail-closed
  (let [sealed (definition/build-manifest (catalogue-body))]
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"stale"
                          (definition/build-manifest
                           (assoc (catalogue-body) :manifest/root root-b))))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Unsupported"
                          (definition/build-manifest
                           (assoc (catalogue-body) :manifest/schema :test/manifest.v9))))
    (is (= :manifest/root-mismatch
           (:error (first (:errors
                           (validation/validate-manifest
                            (assoc sealed :manifest/version 2)))))))))

(deftest manifest-shape-and-profile-requirements-are-enforced
  (testing "an unsealed catalogue is a valid draft"
    (is (:valid? (validation/validate-manifest (catalogue-body))))
    (is (not (:valid? (validation/validate-sealed-manifest (catalogue-body)))))
    (is (= :manifest/root-required
           (:error (first (:errors
                           (validation/validate-sealed-manifest (catalogue-body))))))))
  (testing "duplicate identities, unsupported roles, extra keys and noncanonical refs fail"
    (let [duplicate (assoc (catalogue-body) :manifest/refs
                           [(manifest-ref :concept-catalogue :test/catalogue :test/catalogue.v1 root-a)
                            (manifest-ref :concept-catalogue :test/catalogue :test/catalogue.v1 root-b)])
          unsupported (assoc (catalogue-body) :manifest/refs
                             [(manifest-ref :unknown :test/unknown :test/unknown.v1 root-a)])
          extra (assoc-in (catalogue-body) [:manifest/refs 0 :ref/path] "uncommitted")
          noncanonical (assoc (catalogue-body) :manifest/refs
                              (vec (reverse (definition/canonical-references
                                             (:manifest/refs (catalogue-body))))))]
      (is (some #{:manifest/duplicate-reference-identity}
                (map :error (:errors (validation/validate-manifest duplicate)))))
      (is (some #{:manifest/reference-role-unsupported}
                (map :error (:errors (validation/validate-manifest unsupported)))))
      (is (some #{:manifest/reference-fields-invalid}
                (map :error (:errors (validation/validate-manifest extra)))))
      (is (some #{:manifest/references-not-canonical}
                (map :error (:errors (validation/validate-manifest noncanonical)))))))
  (testing "non-map inputs return a validation error instead of throwing"
    (is (= [:manifest/not-a-map]
           (mapv :error (:errors (validation/validate-manifest :invalid))))))
  (testing "application profile minima cannot be omitted"
    (let [app {:manifest/schema :prf/manifest.v1
               :manifest/id :test/application
               :manifest/version 1
               :manifest/profile :application
               :manifest/refs [(manifest-ref :use-case :test/use-case
                                             :test/use-case.v1 root-a)]}
          errors (:errors (validation/validate-manifest app))]
      (is (some #{:manifest/profile-references-missing} (map :error errors)))
      (is (= #{:capability :composition :invariant-policy :economic-policy :outcome-policy
               :evidence-policy :environment}
             (set (:required-roles (first errors))))))))

(deftest profile-minima-match-the-published-json-schema
  (let [schema (json/read-str (slurp "schemas/prf-manifest.v1.json"))
        schema-profile-roles
        (fn [profile]
          (let [rule (some #(when (= (name profile)
                                     (get-in % ["if" "properties" "manifest/profile" "const"]))
                              %)
                           (get schema "allOf"))
                refs-schema (get-in rule ["then" "properties" "manifest/refs"])
                constraints (concat (when-let [contains (get refs-schema "contains")]
                                      [contains])
                                    (get refs-schema "allOf"))]
            (->> constraints
                 (keep #(or (get-in % ["contains" "properties" "ref/role" "const"])
                            (get-in % ["properties" "ref/role" "const"])))
                 (map keyword)
                 set)))]
    (doseq [profile definition/profiles]
      (is (= (get validation/profile-required-roles profile)
             (schema-profile-roles profile))
          (str "JSON Schema minima differ for profile " profile)))))

(defn- researcher-policy-manifest []
  (let [refs (definition/canonical-references
              (conj (:manifest/refs (catalogue-body))
                    (manifest-ref :researcher-policy :test/policy :test/policy.v1 root-b)))
        body (assoc (catalogue-body) :manifest/refs refs)]
    (assoc body :manifest/root (definition/manifest-root body))))

(deftest extra-roles-are-accepted-for-one-call-only
  (let [m (researcher-policy-manifest)
        unsupported? (fn [result]
                       (some #(= :manifest/reference-role-unsupported (:error %))
                             (:errors result)))
        ref (first (filter #(= :researcher-policy (:ref/role %)) (:manifest/refs m)))]
    (is (unsupported? (validation/validate-sealed-manifest m)))
    (is (unsupported? (validation/validate-manifest m)))
    (is (unsupported? (validation/validate-manifest m {:extra-roles #{:other-role}})))
    (is (unsupported? (validation/validate-sealed-manifest m {:extra-roles #{:other-role}})))
    (is (:valid? (validation/validate-sealed-manifest m {:extra-roles #{:researcher-policy}})))
    (is (not (unsupported? (validation/validate-manifest m {:extra-roles #{:researcher-policy}}))))
    (is (seq (validation/reference-errors ref 0)))
    (is (empty? (validation/reference-errors ref 0 #{:researcher-policy})))))
