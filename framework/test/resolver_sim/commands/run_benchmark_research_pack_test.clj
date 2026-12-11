(ns resolver-sim.commands.run-benchmark-research-pack-test
  "Public --research-pack validation must complete before canonical run creation."
  (:require [clojure.java.io :as io]
            [clojure.edn :as edn]
            [clojure.data.json :as json]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.benchmark.research-pack :as research-pack]
            [resolver-sim.benchmark.manifest :as benchmark-manifest]
            [resolver-sim.benchmark.cli :as benchmark-cli]
            [resolver-sim.composition.semantic :as semantic]
            [resolver-sim.commands.run-benchmark :as command]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.benchmark.claim-registry :as claim-registry]
            [resolver-sim.manifest.adapters :as manifest-adapters]
            [resolver-sim.manifest.definition :as manifest-definition]
            [resolver-sim.manifest.requirement-mapping :as requirement-mapping]))

(defn- delete-tree! [file]
  (when (.exists file)
    (doseq [child (reverse (file-seq file))]
      (.delete child))))

(defn- root [value]
  (hash-ref/sha256-ref (hc/domain-hash :research-benchmark-pack {:fixture value})))

(defn- frozen-pack []
  (research-pack/freeze-pack
   {:pack-id :test/research-pack
    :command-root (root :command)
    :assignment-root (root :assignment)
    :plan-root (root :plan)
    :members [{:member/id :test/member
               :member/contract "test.member.v1"
               :member/input-root (root :input)
               :member/parameters-root (root :parameters)
               :member/expected-outputs {}}]
    :requested-capabilities []
    :profile :development
    :resolution-options {:schemas {} :effect-schemas {}}
    :extension-map {}}))

(defn- frozen-pack-v2 []
  (research-pack/freeze-pack-v2
   {:pack-id :test/research-pack
    :command-root (root :command)
    :assignment-root (root :assignment)
    :plan-root (root :plan)
    :members [{:member/id :test/member
               :member/contract "test.member.v1"
               :member/input-root (root :input)
               :member/parameters-root (root :parameters)
               :member/expected-outputs {}}]
    :requested-capabilities []
    :profile :development
    :resolution-options {:schemas {} :effect-schemas {}}
    :extension-map {}}))

(deftest canonical-run-resolves-manifest-before-delegating
  (let [catalogue (manifest-adapters/load-foundation-catalogue)
        manifest (manifest-definition/build-manifest
                  {:manifest/id :prf/foundation-concepts
                   :manifest/version 1
                   :manifest/profile :catalogue
                   :manifest/refs [{:ref/role :concept-catalogue
                                    :ref/id manifest-adapters/foundation-catalogue-id
                                    :ref/schema manifest-adapters/foundation-catalogue-schema
                                    :ref/root (:concept-bundle-catalogue/root catalogue)}]})
        file (java.io.File/createTempFile "prf-manifest-run" ".edn")
        delegated (atom nil)
        run-with-root-var (ns-resolve 'resolver-sim.commands.run-benchmark 'run-with-root!)
        scenario-count-var (ns-resolve 'resolver-sim.commands.run-benchmark 'resolved-scenario-count)
        legacy-suite-var (ns-resolve 'resolver-sim.commands.run-benchmark 'legacy-scenario-suite-manifest?)
        empty-manifest-var (ns-resolve 'resolver-sim.commands.run-benchmark 'empty-scenario-manifest?)]
    (try
      (spit file (pr-str manifest))
      (let [result (with-redefs-fn
                     {#'claim-registry/load-claim-registry (fn [_] {:valid? true})
                      run-with-root-var (fn [benchmark-id run-root _ sensitivity overrides]
                                          (reset! delegated {:benchmark/id benchmark-id
                                                             :run/root run-root
                                                             :sensitivity sensitivity
                                                             :overrides overrides})
                                          {:exit-code 0})
                      scenario-count-var (fn [_] 1)
                      legacy-suite-var (fn [_] false)
                      empty-manifest-var (fn [_] false)}
                     #(command/run {:cmd/args ["benchmark/test"]
                                    :run-root "/tmp/prf-manifest-test-run"
                                    :prf-manifest (.getPath file)}))
            binding (command/resolve-manifest-binding {:manifest-path (.getPath file)})]
        (is (= 0 (:exit-code result)))
        (is (= "benchmark/test" (:benchmark/id @delegated)))
        (is (= (:manifest/root binding)
               (get-in @delegated [:overrides :prf/manifest-root])))
        (is (= (:resolved-composition/root binding)
               (get-in @delegated [:overrides :prf/resolved-composition-root])))
        (is (= :exact-artifact-closure
               (get-in @delegated [:overrides :prf/manifest-verification-status]))))
      (finally (.delete file)))))

(deftest canonical-run-resolves-requirement-mappings-through-the-exact-closure
  (let [[catalogue-key] (first (manifest-adapters/foundation-catalogue-artifacts))
        [_ catalogue-id catalogue-schema catalogue-root] catalogue-key
        catalogue-ref {:ref/role :concept-catalogue :ref/id catalogue-id
                       :ref/schema catalogue-schema :ref/root catalogue-root}
        mapping (requirement-mapping/build
                 {:requirement-mapping/id :test/standard
                  :requirement-mapping/issuer "Issuer claim, not authenticated"
                  :requirement-mapping/source
                  {:source/id "standard" :source/version "1"
                   :source/root (root :source)}
                  :requirement-mapping/requirements
                  [{:requirement/id "REQ-1"
                    :requirement/locator "section/1"
                    :requirement/text "Preserve the catalogue commitment"
                    :requirement/refs [catalogue-ref]}]})
        manifest (manifest-definition/build-manifest
                  {:manifest/id :test/assurance
                   :manifest/version 1
                   :manifest/profile :catalogue
                   :manifest/refs [catalogue-ref
                                   (requirement-mapping/reference mapping)]})
        manifest-file (java.io.File/createTempFile "prf-manifest-assurance" ".edn")
        mapping-file (java.io.File/createTempFile "prf-mapping-assurance" ".edn")]
    (try
      (spit manifest-file (pr-str manifest))
      (spit mapping-file (pr-str [mapping]))
      (let [binding (command/resolve-manifest-binding
                     {:manifest-path (.getPath manifest-file)
                      :requirement-mappings (.getPath mapping-file)})]
        (is (= (:manifest/root manifest) (:manifest/root binding)))
        (is (= :exact-artifact-closure (:verification/status binding))))
      (is (thrown-with-msg? clojure.lang.ExceptionInfo
                            #"require --manifest-requirement-mappings"
                            (command/resolve-manifest-binding
                             {:manifest-path (.getPath manifest-file)})))
      (finally
        (.delete manifest-file)
        (.delete mapping-file)))))

(deftest canonical-run-rejects-a-benchmark-outside-the-manifest-closure
  (let [catalogue (manifest-adapters/load-foundation-catalogue)
        benchmark (benchmark-manifest/build-manifest
                   {:benchmark/id :benchmark/declared
                    :benchmark/evidence-class :analytic})
        benchmark-artifact-file (java.io.File/createTempFile "prf-benchmark-artifact" ".edn")
        manifest-file (java.io.File/createTempFile "prf-benchmark-manifest" ".edn")
        executed-source-file (java.io.File/createTempFile "prf-other-benchmark" ".edn")
        catalogue-ref {:ref/role :concept-catalogue
                       :ref/id manifest-adapters/foundation-catalogue-id
                       :ref/schema manifest-adapters/foundation-catalogue-schema
                       :ref/root (:concept-bundle-catalogue/root catalogue)}
        benchmark-ref {:ref/role :benchmark
                       :ref/id (:benchmark/id benchmark)
                       :ref/schema manifest-adapters/benchmark-manifest-schema
                       :ref/root (:benchmark-manifest/root benchmark)}
        manifest (manifest-definition/build-manifest
                  {:manifest/id :test/benchmark-assurance
                   :manifest/version 1
                   :manifest/profile :catalogue
                   :manifest/refs [catalogue-ref benchmark-ref]})
        run-with-root-var (ns-resolve 'resolver-sim.commands.run-benchmark 'run-with-root!)
        scenario-count-var (ns-resolve 'resolver-sim.commands.run-benchmark 'resolved-scenario-count)
        delegated (atom false)]
    (try
      (spit benchmark-artifact-file (pr-str [benchmark]))
      (spit manifest-file (pr-str manifest))
      (spit executed-source-file (pr-str {:benchmark/id :benchmark/other}))
      (let [result (with-redefs-fn
                     {#'claim-registry/load-claim-registry (constantly {:valid? true})
                      #'benchmark-cli/resolve-benchmark-manifest
                      (fn [_] (.getPath executed-source-file))
                      run-with-root-var (fn [& _] (reset! delegated true) {:exit-code 0})
                      scenario-count-var (constantly 1)}
                     #(command/run {:cmd/args ["benchmark/other"]
                                    :run-root "/tmp/prf-manifest-benchmark-mismatch"
                                    :prf-manifest (.getPath manifest-file)
                                    :manifest-benchmark-manifests (.getPath benchmark-artifact-file)}))]
        (is (= 2 (:exit-code result)))
        (is (re-find #"does not match an exact benchmark artifact"
                     (:message result)))
        (is (false? @delegated)))
      (let [binding (command/resolve-manifest-binding
                     {:manifest-path (.getPath manifest-file)
                      :benchmark-manifests (.getPath benchmark-artifact-file)})]
        (is (= [{:ref/id :benchmark/declared
                 :ref/root (:benchmark-manifest/root benchmark)}]
               (:required-benchmarks binding))))
      (finally
        (.delete benchmark-artifact-file)
        (.delete manifest-file)
        (.delete executed-source-file)))))

(deftest canonical-run-accepts-only-the-exact-benchmark-definition-in-closure
  (let [selection "benchmark/declared"
        source {:benchmark/id :benchmark/declared
                :benchmark/evidence-class :analytic
                :benchmark/scenarios [{:scenario/id "scenario/one"}]}
        benchmark (benchmark-manifest/build-manifest source)
        [catalogue-key] (first (manifest-adapters/foundation-catalogue-artifacts))
        [_ catalogue-id catalogue-schema catalogue-root] catalogue-key
        catalogue-ref {:ref/role :concept-catalogue :ref/id catalogue-id
                       :ref/schema catalogue-schema :ref/root catalogue-root}
        benchmark-ref {:ref/role :benchmark
                       :ref/id (:benchmark/id benchmark)
                       :ref/schema manifest-adapters/benchmark-manifest-schema
                       :ref/root (:benchmark-manifest/root benchmark)}
        manifest (manifest-definition/build-manifest
                  {:manifest/id :test/exact-benchmark
                   :manifest/version 1
                   :manifest/profile :catalogue
                   :manifest/refs [catalogue-ref benchmark-ref]})
        benchmark-file (java.io.File/createTempFile "prf-exact-benchmark" ".edn")
        manifest-file (java.io.File/createTempFile "prf-exact-manifest" ".edn")
        source-file (java.io.File/createTempFile "prf-executed-benchmark" ".edn")
        run-with-root-var (ns-resolve 'resolver-sim.commands.run-benchmark 'run-with-root!)
        scenario-count-var (ns-resolve 'resolver-sim.commands.run-benchmark 'resolved-scenario-count)
        legacy-suite-var (ns-resolve 'resolver-sim.commands.run-benchmark 'legacy-scenario-suite-manifest?)
        empty-manifest-var (ns-resolve 'resolver-sim.commands.run-benchmark 'empty-scenario-manifest?)
        delegated (atom false)]
    (try
      (spit benchmark-file (pr-str [benchmark]))
      (spit manifest-file (pr-str manifest))
      (spit source-file (pr-str source))
      (let [result (with-redefs-fn
                     {#'claim-registry/load-claim-registry (constantly {:valid? true})
                      #'benchmark-cli/resolve-benchmark-manifest (fn [_] (.getPath source-file))
                      run-with-root-var (fn [& _] (reset! delegated true) {:exit-code 0})
                      scenario-count-var (constantly 1)
                      legacy-suite-var (constantly false)
                      empty-manifest-var (constantly false)}
                     #(command/run {:cmd/args [selection]
                                    :run-root "/tmp/prf-manifest-benchmark-match"
                                    :prf-manifest (.getPath manifest-file)
                                    :manifest-benchmark-manifests (.getPath benchmark-file)}))]
        (is (= 0 (:exit-code result)) (pr-str result))
        (is @delegated))
      (finally
        (.delete benchmark-file)
        (.delete manifest-file)
        (.delete source-file)))))

(defn- write-edn! [file value]
  (spit file (pr-str value))
  (.getPath file))

(defn- body-a-with-root-b [pack]
  (let [a (:research-pack/composition pack)
        b (assoc a :semantic-composition/policy-bindings {:policy/b :different})
        root-b (hc/domain-hash semantic/composition-domain-tag
                               (hc/project-canonical-safe
                                (dissoc b :semantic-composition/root)))
        attacked (assoc pack
                        :research-pack/composition
                        (assoc a :semantic-composition/root root-b)
                        :research-pack/composition-root root-b)]
    (assoc attacked :research-pack/root (research-pack/pack-root attacked))))

(defn- run-with-pack [pack-file run-root calls]
  (with-redefs-fn {#'command/run-with-root! (fn [& _]
                                              (swap! calls inc)
                                              {:exit-code 0})
                   #'claim-registry/load-claim-registry (constantly {})
                   #'resolver-sim.commands.run-benchmark/resolved-scenario-count (constantly 1)
                   #'resolver-sim.commands.run-benchmark/legacy-scenario-suite-manifest? (constantly false)
                   #'resolver-sim.commands.run-benchmark/empty-scenario-manifest? (constantly false)}
    #(command/run {:cmd/args ["benchmark/test"]
                   :run-root (.getPath run-root)
                   :research-pack pack-file})))

(deftest persisted-v2-research-pack-is-validated-before-run-creation
  (let [temp (.toFile (java.nio.file.Files/createTempDirectory "research-pack-v2-cli" (make-array java.nio.file.attribute.FileAttribute 0)))
        run-root (io/file temp "canonical-run")
        calls (atom 0)]
    (try
      (let [pack (frozen-pack-v2)
            valid-file (write-edn! (io/file temp "valid-v2.edn") pack)
            invalid-file (write-edn!
                          (io/file temp "invalid-v2-resolution.edn")
                          (assoc-in pack [:research-pack/resolution
                                          :extensions/capability-providers]
                                    {:attacker/capability {:providers []}}))]
        (is (= 2 (:exit-code (run-with-pack invalid-file run-root calls))))
        (is (zero? @calls))
        (is (not (.exists run-root)))
        (is (zero? (:exit-code (run-with-pack valid-file run-root calls))))
        (is (= 1 @calls)))
      (finally
        (delete-tree! temp)))))

(deftest optional-prf-manifest-binding-requires-both-exact-roots
  (let [manifest-root (root :manifest)
        composition-root (root :composition)
        application-root (root :application)
        binding (command/manifest-binding manifest-root composition-root)]
    (is (= manifest-root (:manifest/root binding)))
    (is (= composition-root (:resolved-composition/root binding)))
    (is (= :caller-supplied-roots-only (:verification/status binding)))
    (is (= application-root
           (:application/root (command/manifest-binding manifest-root composition-root
                                                        :exact-artifact-closure application-root))))
    (is (= :contents-verified
           (:application/evidence-status
            (command/manifest-binding manifest-root composition-root
                                      :exact-artifact-closure application-root
                                      :contents-verified))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (command/manifest-binding manifest-root composition-root
                                           :caller-supplied-roots-only application-root)))
    (is (thrown? clojure.lang.ExceptionInfo
                 (command/manifest-binding nil nil :exact-artifact-closure application-root)))
    (is (thrown? clojure.lang.ExceptionInfo
                 (command/manifest-binding manifest-root nil)))
    (is (thrown? clojure.lang.ExceptionInfo
                 (command/manifest-binding "not-a-root" composition-root)))))

(deftest canonical-run-manifest-records-verified-application-root
  (let [temp (.toFile (java.nio.file.Files/createTempDirectory
                       "application-root-run-manifest"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        manifest-root (root :manifest)
        composition-root (root :composition)
        application-root (root :application)
        write-run-manifest (ns-resolve 'resolver-sim.commands.run-benchmark
                                       'write-run-manifest!)]
    (try
      (write-run-manifest
       {:manifest/dir (.getPath (io/file temp "manifest"))
        :run/id "test-run"
        :run/root (.getPath temp)
        :sensitivity/profile :public
        :prf/manifest-binding
        (command/manifest-binding manifest-root composition-root
                                  :exact-artifact-closure application-root)}
       {})
      (let [run-manifest (json/read-str (slurp (io/file temp "manifest" "run.json")))]
        (is (= "manifest/application-binding.edn"
               (get-in run-manifest ["layout" "application_binding"])))
        (is (= manifest-root (get-in run-manifest ["prf_manifest_binding" "manifest_root"])))
        (is (= composition-root
               (get-in run-manifest ["prf_manifest_binding" "resolved_composition_root"])))
        (is (= application-root
               (get-in run-manifest ["prf_manifest_binding" "application_root"])))
        (is (= "passed"
               (get-in run-manifest ["prf_manifest_binding" "application_binding_status"])))
        (is (= "identity-roots-only"
               (get-in run-manifest ["prf_manifest_binding" "application_evidence_status"])))
        (is (= "exact-artifact-closure"
               (get-in run-manifest ["prf_manifest_binding" "verification_status"]))))
      (finally (delete-tree! temp)))))

(deftest persisted-research-pack-is-validated-before-run-creation
  (let [temp (.toFile (java.nio.file.Files/createTempDirectory "research-pack-cli" (make-array java.nio.file.attribute.FileAttribute 0)))
        run-root (io/file temp "canonical-run")
        calls (atom 0)]
    (try
      (let [pack (frozen-pack)
            cases [[:unreadable (.getPath (io/file temp "missing.edn"))]
                   [:malformed-edn (doto (io/file temp "malformed.edn") (spit "{") .getPath)]
                   [:pack-root-mismatch (write-edn! (io/file temp "bad-pack-root.edn")
                                                    (assoc pack :research-pack/root "sha256:bad"))]
                   [:malformed-composition (write-edn! (io/file temp "malformed-composition.edn")
                                                       (assoc pack :research-pack/composition {:bad true}))]
                   [:nested-root-mismatch (write-edn! (io/file temp "nested-root.edn")
                                                      (assoc-in pack [:research-pack/composition :semantic-composition/root]
                                                                "attacker-root"))]
                   [:outer-root-mismatch (write-edn! (io/file temp "outer-root.edn")
                                                     (assoc pack :research-pack/composition-root "attacker-root"))]
                   [:body-a-root-b (write-edn! (io/file temp "body-a-root-b.edn")
                                               (body-a-with-root-b pack))]]]
        (doseq [[label pack-file] cases]
          (testing (name label)
            (reset! calls 0)
            (let [result (run-with-pack pack-file run-root calls)]
              (is (= 2 (:exit-code result)))
              (is (zero? @calls))
              (is (not (.exists run-root))))))
        (testing "a valid persisted frozen pack reaches the shared runner"
          (let [pack-file (write-edn! (io/file temp "valid.edn") pack)
                result (run-with-pack pack-file run-root calls)]
            (is (zero? (:exit-code result)))
            (is (= 1 @calls)))))
      (finally
        (delete-tree! temp)))))
