(ns resolver-sim.evidence.investigation-view-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is]]
            [resolver-sim.evidence.forensic-graph :as forensic]
            [resolver-sim.evidence.investigation-view :as view]
            [resolver-sim.benchmark.research-analysis :as research-analysis]
            [resolver-sim.notebook-support.speds.narrative-render :as speds-render]
            [resolver-sim.commands.dx :as dx]
            [resolver-sim.cli.dispatch :as dispatch]
            [resolver-sim.pro-rata.invocation-publication-binding :as pro-rata-binding]
            [resolver-sim.pro-rata.invocation-publication-binding-test :as pro-rata-fixture]))

(defn- root [n]
  (str "sha256:" (format "%064x" n)))

(defn- sha256-hex [^bytes bytes]
  (apply str (map #(format "%02x" (bit-and (int %) 0xff))
                  (.digest (java.security.MessageDigest/getInstance "SHA-256") bytes))))

(defn- sample-input []
  (let [subject {:subject/kind :application/funding-attempt
                 :subject/root (root 1)}
        node (forensic/build-forensic-evidence-node
              {:subject subject :role :observed :visibility :commitment-only
               :causal-parent-roots [(root 2)]})]
    {:subject subject
     :finding {:finding/id "finding-run-1-01"
               :finding/source-root (root 2)
               :finding/subject-root (root 1)
               :finding/reason :authority-context-mismatch
               :finding/classification :integration-failure
               :finding/status :rejected}
     :operation {:operation/kind :funding/attempt
                 :operation/root (root 3)
                 :operation/attempt-root (root 4)
                 :operation/status :rejected
                 :operation/accepted-frame-root nil}
     :application {:application/root (root 5)
                   :application/invocation-root (root 6)
                   :application/correspondence :declared}
     :artifacts [{:artifact/kind :receipt
                  :artifact/root (root 7)
                  :artifact/availability :missing
                  :artifact/declared-trust-class :unestablished}
                 {:artifact/kind :current-world-snapshot
                  :artifact/root (root 9)
                  :artifact/availability :available
                  :artifact/declared-trust-class :locally-consistent}]
     :snapshots [{:snapshot/root (root 9)
                  :snapshot/observed-at "2026-10-25T00:00:00Z"
                  :snapshot/source-provenance "frozen synthetic local fixture"
                  :snapshot/declared-trust-class :locally-consistent
                  :snapshot/availability :available
                  :snapshot/observation-roots [(root 1) (root 2)]}]
     :verification [{:verification/report-root (root 8)
                     :verification/validator-id :test/authority-validator
                     :verification/status :passed
                     :verification/source-roots [(root 1) (root 2)]
                     :verification/achieved-scope ["compared requested and supplied authority roots"]
                     :verification/limitations ["local fixture"]}]
     :execution {:execution/status :rejected
                 :execution/evidence-roots [(root 4)]}
     :state {:state/correspondence :not-observed}
     :causality [{:relation/type :candidate-cause
                  :relation/source-root (root 1)
                  :relation/target-root (root 4)
                  :relation/verification-root nil}]
     :reproduction {:reproduction/status :not-run
                    :reproduction/command "bb reproduce-authority-check"
                    :reproduction/input-roots [(root 2)]}
     :limitations ["No accepted frame or authoritative publication is available."]
     :graph {:adapter-id :test/funding
             :adapter-version 1
             :artifact-roots [(root 2)]
             :nodes [node]}}))

(deftest projection-preserves-rejected-attempt-and-missing-evidence-without-authority
  (let [input (sample-input)
        result (view/build-investigation-view input)
        projection (:projection/view result)]
    (is (:projection/valid? result) (pr-str (:projection/issues result)))
    (is (= "prf.investigation-view.v1" (:view/schema projection)))
    (is (= :read-only (:view/authority projection)))
    (is (= :not-performed (:view/source-validation projection)))
    (is (= :not-performed (:view/evidence-authentication projection)))
    (is (= :rejected (get-in projection [:view/operation :operation/status])))
    (is (nil? (get-in projection [:view/operation :operation/accepted-frame-root])))
    (is (= :missing (get-in projection [:view/artifacts 0 :artifact/availability])))
    (is (= :locally-consistent
           (get-in projection [:view/current-world 0 :snapshot/declared-trust-class])))
    (is (= :candidate-cause (get-in projection [:view/causality 0 :relation/type])))
    (is (= :not-observed (get-in projection [:view/state :state/correspondence])))
    (is (= :not-run (get-in projection [:view/reproduction :reproduction/status])))
    (is (:valid? (get-in projection [:view/graph :graph])))))

(deftest pro-rata-policy-mismatch-stays-at-the-integration-boundary
  (let [resolved (@#'pro-rata-fixture/fixture)
        binding (pro-rata-binding/build-binding resolved)
        policy-root (get-in resolved [:output :application-policy/root])
        substituted-root (root 41)
        mismatched (assoc-in resolved [:output :application-policy/root] substituted-root)
        app-root (get-in resolved [:use-case-application :application/root])
        invocation-root (get-in resolved [:capability-binding :binding/root])
        output-root (get-in resolved [:output :pro-rata-output/root])
        validator-passed? (pro-rata-binding/binding-valid? binding resolved)
        validator-failed? (pro-rata-binding/binding-valid? binding mismatched)
        report-root (root 42)
        input (-> (sample-input)
                  (assoc :subject {:subject/kind :application/pro-rata-operation
                                   :subject/root app-root})
                  (assoc :finding {:finding/id "pro-rata-policy-mismatch-001"
                                   :finding/source-root output-root
                                   :finding/subject-root app-root
                                   :finding/reason :authority-context-mismatch
                                   :finding/classification :integration-failure
                                   :finding/status :rejected})
                  (assoc :operation {:operation/kind :pro-rata/funding-attempt
                                     :operation/root output-root
                                     :operation/attempt-root invocation-root
                                     :operation/status :rejected
                                     :operation/accepted-frame-root nil})
                  (assoc :application {:application/root app-root
                                       :application/invocation-root invocation-root
                                       :application/correspondence :unresolved})
                  (update :artifacts into
                          [{:artifact/kind :synthetic-investigation-subject
                            :artifact/root (root 1)
                            :artifact/availability :available
                            :artifact/declared-trust-class :locally-consistent}
                           {:artifact/kind :requested-authority-context
                            :artifact/root (root 2)
                            :artifact/availability :available
                            :artifact/declared-trust-class :locally-consistent}
                           {:artifact/kind :pro-rata-output
                            :artifact/root output-root
                            :artifact/availability :available
                            :artifact/declared-trust-class :locally-consistent}
                           {:artifact/kind :application-policy
                            :artifact/root policy-root
                            :artifact/availability :available
                            :artifact/declared-trust-class :locally-consistent}
                           {:artifact/kind :supplied-application-policy
                            :artifact/root substituted-root
                            :artifact/availability :available
                            :artifact/declared-trust-class :locally-consistent}])
                  (assoc :verification [{:verification/report-root report-root
                                         :verification/validator-id :pro-rata/invocation-publication-binding
                                         :verification/status (if (not validator-failed?) :failed :passed)
                                         :verification/source-roots [app-root invocation-root output-root
                                                                     policy-root substituted-root]
                                         :verification/achieved-scope ["invocation and policy correspondence"]
                                         :verification/limitations ["synthetic local mismatch fixture"]}])
                  (assoc :limitations ["No accepted frame or authoritative publication is claimed."]))
        result (view/build-investigation-view input)
        projection (:projection/view result)]
    (is validator-passed? "the pinned fixture is internally valid before substitution")
    (is (false? validator-failed?) "the domain binding validator detects the substituted policy")
    (is (:projection/valid? result) (pr-str (:projection/issues result)))
    (is (= :integration-failure (get-in projection [:view/finding :finding/classification])))
    (is (= :unresolved (get-in projection [:view/application :application/correspondence])))
    (is (= :failed (get-in projection [:view/verification 0 :verification/status])))
    (is (nil? (get-in projection [:view/operation :operation/accepted-frame-root])))
    (is (= :not-observed (get-in projection [:view/state :state/correspondence])))))

(deftest speds-renders-the-same-investigation-projection-with-gaps-visible
  (let [projection (view/build-investigation-view (sample-input))
        rendered (->> (speds-render/render-investigation-view projection)
                      flatten (map str) (apply str))
        invalid (view/build-investigation-view
                 (assoc-in (sample-input) [:subject :subject/root] "sha256:invalid"))
        invalid-rendered (->> (speds-render/render-investigation-view invalid)
                              flatten (map str) (apply str))
        forged (assoc projection :projection/authority :settlement)
        forged-rendered (->> (speds-render/render-investigation-view forged)
                             flatten (map str) (apply str))]
    (is (.contains rendered "STRUCTURE VALID"))
    (is (.contains rendered "NOT QUALIFIED"))
    (is (.contains rendered "NOT PERFORMED"))
    (is (.contains rendered "missing"))
    (is (.contains rendered "No accepted frame or authoritative publication is available."))
    (is (.contains invalid-rendered "INVALID PROJECTION"))
    (is (not (.contains invalid-rendered "STRUCTURE VALID")))
    (is (.contains forged-rendered "INVALID PROJECTION"))
    (is (not (.contains forged-rendered "FUNDING-ATTEMPT")))))

(deftest dx-checks-confined-pinned-source-file-bytes
  (let [directory (java.nio.file.Files/createTempDirectory
                   "prf-dx-source-check" (make-array java.nio.file.attribute.FileAttribute 0))
        source (.resolve directory "evidence.edn")
        request-file (.resolve directory "request.edn")
        content "{:fixture/source :pinned}\n"
        expected (sha256-hex (.getBytes content java.nio.charset.StandardCharsets/UTF_8))
        base-input (-> (sample-input)
                       (assoc-in [:artifacts 0 :artifact/availability] :available)
                       (assoc-in [:artifacts 0 :artifact/source-reference]
                                 {:path "evidence.edn" :sha256 expected
                                  :role :corroborating}))
        run-inspect (fn [input]
                      (spit (.toFile request-file) (pr-str input))
                      (let [output (java.io.StringWriter.)
                            result (binding [*out* output]
                                     (dx/inspect {:input (.toString request-file)}))]
                        {:exit-code (:exit-code result)
                         :result (edn/read-string (.toString output))}))]
    (try
      (spit (.toFile source) content)
      (let [{:keys [exit-code result]} (run-inspect base-input)
            artifact (first (get-in result [:projection/view :view/artifacts]))
            rendered (->> (speds-render/render-investigation-view result)
                          flatten (map str) (apply str))]
        (is (= 0 exit-code))
        (is (= :passed (get-in artifact [:artifact/source-check :status])))
        (is (= :pinned-file-bytes (get-in artifact [:artifact/source-check :scope])))
        (is (.contains rendered "digest-matched"))
        (is (= {:path "evidence.edn" :sha256 expected :role :corroborating}
               (:artifact/source-reference artifact)))
        (is (= :available (:artifact/availability artifact))))
      (let [declared-missing (assoc-in base-input [:artifacts 0 :artifact/availability] :missing)
            {:keys [result]} (run-inspect declared-missing)
            artifact (first (get-in result [:projection/view :view/artifacts]))]
        (is (= :missing (:artifact/availability artifact))
            "a successful byte check does not promote a source declared missing")
        (is (= :missing (:artifact/declared-availability artifact)))
        (is (= :passed (get-in artifact [:artifact/source-check :status])))
        (is (= :unestablished (:artifact/declared-trust-class artifact))))
      (spit (.toFile source) "{:fixture/source :tampered}\n")
      (let [{:keys [exit-code result]} (run-inspect base-input)
            artifact (first (get-in result [:projection/view :view/artifacts]))]
        (is (= 1 exit-code))
        (is (= :failed (get-in artifact [:artifact/source-check :status])))
        (is (= :failed (:artifact/availability artifact))))
      (java.nio.file.Files/delete source)
      (let [{:keys [exit-code result]} (run-inspect base-input)
            artifact (first (get-in result [:projection/view :view/artifacts]))]
        (is (= 0 exit-code))
        (is (= :absent (get-in artifact [:artifact/source-check :status])))
        (is (= :missing (:artifact/availability artifact))))
      (with-open [file (java.io.RandomAccessFile. (.toFile source) "rw")]
        (.setLength file (inc (* 16 1024 1024))))
      (let [{:keys [result]} (run-inspect base-input)
            artifact (first (get-in result [:projection/view :view/artifacts]))]
        (is (= :unsupported (get-in artifact [:artifact/source-check :status])))
        (is (= :source-exceeds-size-limit
               (get-in artifact [:artifact/source-check :reason])))
        (is (= :unsupported (:artifact/availability artifact))))
      (java.nio.file.Files/delete source)
      (let [outside (assoc-in base-input [:artifacts 0 :artifact/source-reference :path]
                              "../outside.edn")
            {:keys [exit-code result]} (run-inspect outside)
            artifact (first (get-in result [:projection/view :view/artifacts]))]
        (is (= 1 exit-code))
        (is (= :failed (get-in artifact [:artifact/source-check :status])))
        (is (= :source-path-escapes-root
               (get-in artifact [:artifact/source-check :reason]))))
      (let [outside-dir (java.nio.file.Files/createTempDirectory
                         "prf-dx-outside" (make-array java.nio.file.attribute.FileAttribute 0))
            outside-file (.resolve outside-dir "outside.edn")
            symlink (.resolve directory "escape.edn")]
        (try
          (spit (.toFile outside-file) content)
          (java.nio.file.Files/createSymbolicLink symlink outside-file
                                                  (make-array java.nio.file.attribute.FileAttribute 0))
          (let [escaping (assoc-in base-input [:artifacts 0 :artifact/source-reference]
                                   {:path "escape.edn" :sha256 expected})
                {:keys [exit-code result]} (run-inspect escaping)
                artifact (first (get-in result [:projection/view :view/artifacts]))]
            (is (= 1 exit-code))
            (is (= :source-path-escapes-root
                   (get-in artifact [:artifact/source-check :reason]))))
          (finally
            (java.nio.file.Files/deleteIfExists symlink)
            (java.nio.file.Files/deleteIfExists outside-file)
            (java.nio.file.Files/deleteIfExists outside-dir))))
      (finally
        (java.nio.file.Files/deleteIfExists source)
        (java.nio.file.Files/deleteIfExists request-file)
        (java.nio.file.Files/deleteIfExists directory)))))

(deftest accepted-frame-state-and-publication-roots-remain-separately-navigable
  (let [base (sample-input)
        input (-> base
                  (assoc :operation {:operation/kind :funding/attempt
                                     :operation/root (root 3)
                                     :operation/attempt-root (root 4)
                                     :operation/status :succeeded
                                     :operation/accepted-frame-root (root 10)})
                  (assoc :execution {:execution/status :succeeded
                                     :execution/evidence-roots [(root 10)]})
                  (assoc :state {:state/before-root (root 11)
                                 :state/after-root (root 12)
                                 :state/publication-root (root 13)
                                 :state/correspondence :verified})
                  (assoc :artifacts
                         (into (:artifacts base)
                               (map (fn [artifact-root]
                                      {:artifact/kind :accepted-transition-reference
                                       :artifact/root artifact-root
                                       :artifact/availability :available
                                       :artifact/declared-trust-class :locally-consistent})
                                    [(root 10) (root 11) (root 12) (root 13)])))
                  (update-in [:verification 0 :verification/source-roots] into
                             [(root 10) (root 11) (root 12) (root 13)]))
        result (view/build-investigation-view input)
        projection (:projection/view result)]
    (is (:projection/valid? result))
    (is (= :succeeded (get-in projection [:view/operation :operation/status])))
    (is (= (root 10)
           (get-in projection [:view/operation :operation/accepted-frame-root])))
    (is (= (root 11) (get-in projection [:view/state :state/before-root])))
    (is (= (root 12) (get-in projection [:view/state :state/after-root])))
    (is (= (root 13) (get-in projection [:view/state :state/publication-root])))
    (is (= :verified (get-in projection [:view/state :state/correspondence])))
    (is (= :read-only (:view/authority projection)))))

(deftest projection-is-deterministic-and-does-not-create-an-investigation-root
  (let [input (sample-input)
        a (view/build-investigation-view input)
        b (view/build-investigation-view input)]
    (is (= a b))
    (is (nil? (get-in a [:projection/view :view/root])))))

(deftest invalid-graph-remains-visible-without-turning-view-structure-into-verification
  (let [subject {:subject/kind :application/funding-attempt :subject/root (root 1)}
        nodes (mapv (fn [observed]
                      (forensic/build-forensic-evidence-node
                       {:subject subject :role :observed :visibility :commitment-only
                        :observation-key :application/authority-root
                        :observed-root observed :causal-parent-roots [(root 2)]}))
                    [(root 20) (root 21)])
        input (assoc (sample-input) :graph {:adapter-id :test/funding
                                            :adapter-version 1
                                            :artifact-roots [(root 2)]
                                            :nodes nodes})
        result (view/build-investigation-view input)
        file (.toFile (java.nio.file.Files/createTempFile
                       "prf-dx-conflict" ".edn"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        output (java.io.StringWriter.)]
    (spit file (pr-str input))
    (is (:projection/valid? result) "projection shape can be valid while evidence conflicts")
    (is (false? (get-in result [:projection/view :view/graph :graph :valid?]))
        "the source graph conflict stays visible")
    (is (= 1 (get-in result [:projection/view :view/graph :graph :summary :conflict-count])))
    (is (= 1 (:exit-code (binding [*out* output]
                           (dx/inspect {:input (.getPath file)}))))
        "the inspect CLI must not exit successfully when the graph is conflicting")
    (.delete file)))

(deftest dx-inspect-is-an-explicit-read-only-projection-command
  (let [file (.toFile (java.nio.file.Files/createTempFile
                       "prf-dx-inspect" ".edn"
                       (make-array java.nio.file.attribute.FileAttribute 0)))
        request (sample-input)
        original (pr-str request)
        output (java.io.StringWriter.)]
    (spit file original)
    (let [result (binding [*out* output]
                   (dx/inspect {:input (.getPath file)}))]
      (is (= 0 (:exit-code result)))
      (is (.contains (.toString output) "#:projection{:valid? true"))
      (is (= original (slurp file))))
    (.delete file)))

(deftest dx-inspect-is-advertised-by-the-compact-prf-runner
  (let [variant-var (ns-resolve 'resolver-sim.cli.dispatch 'packaged-variant)]
    (with-redefs-fn {variant-var (constantly "prf-runnable")}
      #(is (dispatch/command-available? :dx-inspect)))))

(deftest verified-cause-requires-a-passing-validator-scoped-to-both-roots
  (let [input (sample-input)
        relation {:relation/type :verified-cause
                  :relation/source-root (root 1)
                  :relation/target-root (root 4)
                  :relation/verification-root (root 8)}
        unsupported (view/build-investigation-view
                     (assoc input :causality [relation]))
        supported (view/build-investigation-view
                   (-> input
                       (assoc :causality [relation])
                       (update-in [:verification 0 :verification/source-roots]
                                  conj (root 4))))]
    (is (false? (:projection/valid? unsupported)))
    (is (some #{:verified-cause-lacks-passing-validator-scope}
              (:projection/issues unsupported)))
    (is (:projection/valid? supported))
    (is (= :candidate-cause
           (get-in supported [:projection/view :view/causality 0 :relation/type])))
    (is (= :verified-cause
           (get-in supported [:projection/view :view/causality 0 :relation/asserted-type])))
    (is (= :awaiting-domain-validation
           (get-in supported [:projection/view :view/causality 0 :relation/qualification])))))

(deftest verified-correspondence-and-reproduction-require-resolved-evidence
  (let [input (sample-input)
        unverified-correspondence (view/build-investigation-view
                                   (assoc-in input [:application :application/correspondence]
                                             :verified))
        checked-correspondence (view/build-investigation-view
                                (-> input
                                    (assoc-in [:application :application/correspondence] :verified)
                                    (update-in [:verification 0 :verification/source-roots]
                                               into [(root 5) (root 6)])))
        result-root (root 30)
        unpinned-result (view/build-investigation-view
                         (assoc-in input [:reproduction]
                                   {:reproduction/status :passed
                                    :reproduction/command "bb reproduce"
                                    :reproduction/input-roots [(root 2)]
                                    :reproduction/result-root result-root}))
        unavailable-result (view/build-investigation-view
                            (-> input
                                (assoc-in [:reproduction]
                                          {:reproduction/status :passed
                                           :reproduction/command "bb reproduce"
                                           :reproduction/input-roots [(root 2)]
                                           :reproduction/result-root result-root})
                                (update :artifacts conj {:artifact/kind :reproduction-result
                                                         :artifact/root result-root
                                                         :artifact/availability :missing
                                                         :artifact/declared-trust-class :locally-consistent})))
        pinned-result (view/build-investigation-view
                       (-> input
                           (assoc-in [:reproduction]
                                     {:reproduction/status :passed
                                      :reproduction/command "bb reproduce"
                                      :reproduction/input-roots [(root 2)]
                                      :reproduction/result-root result-root})
                           (update :artifacts conj {:artifact/kind :reproduction-result
                                                    :artifact/root result-root
                                                    :artifact/availability :available
                                                    :artifact/declared-trust-class :locally-consistent})))]
    (is (some #{:verified-correspondence-lacks-validator-scope}
              (:projection/issues unverified-correspondence)))
    (is (:projection/valid? checked-correspondence))
    (is (some #{:unresolved-source-reference} (:projection/issues unpinned-result)))
    (is (some #{:reproduction-result-not-available}
              (:projection/issues unavailable-result)))
    (is (:projection/valid? pinned-result))))

(deftest invalid-roots-and-source-references-fail-closed
  (let [bad-subject (view/build-investigation-view
                     (assoc-in (sample-input) [:subject :subject/root] "sha256:bad"))
        mismatched-finding (view/build-investigation-view
                            (assoc-in (sample-input)
                                      [:finding :finding/subject-root] (root 99)))
        bad-availability (view/build-investigation-view
                          (assoc-in (sample-input)
                                    [:artifacts 0]
                                    {:artifact/kind :receipt
                                     :artifact/root nil
                                     :artifact/availability :available
                                     :artifact/declared-trust-class :unestablished}))
        bad-snapshot (view/build-investigation-view
                      (assoc-in (sample-input)
                                [:snapshots 0 :snapshot/observed-at] "not-a-timestamp"))
        unbound-reproduction (view/build-investigation-view
                              (assoc-in (sample-input)
                                        [:reproduction :reproduction/input-roots]
                                        [(root 99)]))]
    (is (false? (:projection/valid? bad-subject)))
    (is (some #{:invalid-subject} (:projection/issues bad-subject)))
    (is (some #{:finding-subject-root-mismatch}
              (:projection/issues mismatched-finding)))
    (is (false? (:projection/valid? bad-availability)))
    (is (some #{:invalid-artifact-references}
              (:projection/issues bad-availability)))
    (is (some #{:invalid-current-world-snapshots} (:projection/issues bad-snapshot)))
    (is (some #{:unresolved-source-reference}
              (:projection/issues unbound-reproduction)))))

(deftest research-claim-is-projected-with-distinct-subject-and-model-roots
  (let [base (sample-input)
        result {:schema-version research-analysis/result-schema-version
                :result/descriptor-root (root 30)
                :result/case-root (root 31)
                :result/value 1
                :result/classification :counterexample-found
                :result/witness-root (root 32)}
        claim-base {:schema-version research-analysis/claim-schema-version
                    :research-claim/analysis-output-root (root 33)
                    :research-claim/subject-root (root 1)
                    :research-claim/model-root (root 34)
                    :research-claim/proposition-id :claim/partial-fill-policy-invariance
                    :research-claim/domain-root (root 35)
                    :research-claim/metric-id :metric/maximum-row-allocation-difference
                    :research-claim/result result
                    :research-claim/evidence-root (root 36)
                    :research-claim/verification-root (root 8)
                    :research-claim/status :counterexample-found}
        claim (assoc claim-base :research-claim/root (research-analysis/claim-root claim-base))
        roots (->> (concat [(root 8) (:research-claim/root claim)]
                           (map claim [:research-claim/analysis-output-root
                                       :research-claim/subject-root :research-claim/model-root
                                       :research-claim/domain-root :research-claim/evidence-root
                                       :research-claim/verification-root])
                           (map result [:result/descriptor-root :result/case-root
                                        :result/witness-root]))
                   distinct
                   (remove #{(root 1) (root 2) (root 9)})
                   vec)
        artifacts (into (:artifacts base)
                        (map (fn [artifact-root]
                               {:artifact/kind :research-source
                                :artifact/root artifact-root
                                :artifact/availability :available
                                :artifact/declared-trust-class :locally-consistent})
                             (conj roots (root 2))))
        input (-> base
                  (assoc :research-claim claim :artifacts artifacts)
                  (update-in [:verification 0 :verification/source-roots] into
                             [(root 33) (root 34) (root 35) (root 36)]))
        research-only (view/build-investigation-view (dissoc input :finding))
        incomplete-input (-> input
                             (assoc-in [:verification 0 :verification/status] :incomplete)
                             (update :artifacts
                                     (fn [refs]
                                       (mapv #(if (= (root 34) (:artifact/root %))
                                                (assoc % :artifact/availability :missing)
                                                %) refs))))
        projected (view/build-investigation-view input)
        incomplete-evidence (view/build-investigation-view incomplete-input)
        positive-status-base (assoc (dissoc claim :research-claim/root)
                                    :research-claim/status :verified-general)
        unsupported-positive-status
        (view/build-investigation-view
         (assoc input :research-claim
                (assoc positive-status-base :research-claim/root
                       (research-analysis/claim-root positive-status-base))))
        passed-with-missing-source (view/build-investigation-view
                                    (assoc-in incomplete-input
                                              [:verification 0 :verification/status] :passed))
        tampered (view/build-investigation-view
                  (assoc-in input [:research-claim :research-claim/model-root] (root 99)))
        missing-model (view/build-investigation-view
                       (update input :artifacts
                               (fn [refs] (vec (remove #(= (root 34) (:artifact/root %)) refs)))))
        request-file (.toFile (java.nio.file.Files/createTempFile
                               "prf-research-dx" ".edn"
                               (make-array java.nio.file.attribute.FileAttribute 0)))
        cli-output (java.io.StringWriter.)]
    (spit request-file (pr-str (dissoc input :finding)))
    (is (:projection/valid? projected) (pr-str projected))
    (is (= (root 1) (get-in projected [:projection/view :view/research-claim
                                       :research-claim/subject-root])))
    (is (= (root 34) (get-in projected [:projection/view :view/research-claim
                                        :research-claim/model-root])))
    (is (= :counterexample-found
           (get-in projected [:projection/view :view/research-claim :research-claim/status]))
        "source claim classification is retained as a claim, not promoted to a verified theorem")
    (is (:projection/valid? incomplete-evidence))
    (is (= :incomplete (get-in incomplete-evidence
                               [:projection/view :view/verification 0 :verification/status])))
    (is (= :missing
           (:artifact/availability
            (some #(when (= (root 34) (:artifact/root %)) %)
                  (get-in incomplete-evidence [:projection/view :view/artifacts])))))
    (is (some #{:invalid-research-claim-reference}
              (:projection/issues unsupported-positive-status))
        "projection delegates claim status rules to the research artifact owner")
    (is (some #{:unresolved-source-reference}
              (:projection/issues passed-with-missing-source)))
    (is (:projection/valid? research-only) (pr-str research-only))
    (is (nil? (get-in research-only [:projection/view :view/finding])))
    (is (= (root 34) (get-in research-only [:projection/view :view/research-claim
                                            :research-claim/model-root])))
    (is (some #{:invalid-research-claim-reference} (:projection/issues tampered)))
    (is (some #{:unresolved-source-reference} (:projection/issues missing-model)))
    (is (= 0 (:exit-code (binding [*out* cli-output]
                           (dx/inspect {:input (.getPath request-file)}))))
        "the CLI request contract accepts existing research-analysis claims")
    (is (.contains (.toString cli-output) "research-claim"))
    (.delete request-file)))

(deftest incomplete-current-world-snapshot-is-retained-without-inventing-a-root
  (let [snapshot {:snapshot/root nil
                  :snapshot/observed-at "2026-10-25T00:00:00Z"
                  :snapshot/source-provenance "declared snapshot whose source identity failed"
                  :snapshot/declared-trust-class :unestablished
                  :snapshot/availability :failed
                  :snapshot/observation-roots []}
        result (view/build-investigation-view (assoc (sample-input) :snapshots [snapshot]))]
    (is (:projection/valid? result))
    (is (= snapshot (first (get-in result [:projection/view :view/current-world]))))))
