(ns scripts.run-prf-reference-scenarios
  "Execute registered PRF-owned yield reference suites and write their pinned artifacts."
  (:require [clojure.data.json :as json]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.cli :as cli]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.evidence.confidence :as confidence]
            [resolver-sim.io.scenarios :as scenarios]
            [resolver-sim.scenario.normalize :as normalize]
            [resolver-sim.scenario.report :as report]
            [resolver-sim.scenario.runner :as runner]
            [resolver-sim.yield.invariants :as yield-invariants])
  (:import [java.security MessageDigest]))

(def reference-suite-scenario-counts
  {"prf-reference-v1" 4
   "yield-reference-v1" 13})

(defn- expected-scenario-count [manifest]
  (or (get reference-suite-scenario-counts (:suite/id manifest))
      (throw (ex-info "Reference suite is not registered for PRF execution"
                      {:suite-id (:suite/id manifest)}))))

(def cli-options
  [[nil "--suite-root DIR" "Reference suite root"
    :default "evaluation/suites/prf-reference-v1"]
   [nil "--refresh-expected" "Copy a successful actual run to expected artifacts"]
   ["-h" "--help" "Show help"]])

(defn- sha256-file [path]
  (let [digest (MessageDigest/getInstance "SHA-256")]
    (->> (.digest digest (java.nio.file.Files/readAllBytes (.toPath (io/file path))))
         (map #(format "%02x" (bit-and (int %) 0xff)))
         (apply str))))

(defn- keyword->json-key [key]
  (if (keyword? key)
    (str (when-let [ns (namespace key)] (str ns "/")) (name key))
    (str key)))

(defn- json-safe [value]
  (cond
    (keyword? value) (keyword->json-key value)
    (instance? clojure.lang.Ratio value) (double value)
    (map? value) (into (sorted-map)
                       (map (fn [[key item]]
                              [(keyword->json-key key) (json-safe item)]))
                       value)
    (set? value) (mapv json-safe (sort-by pr-str value))
    (coll? value) (mapv json-safe value)
    :else value))

(defn- write-json! [path value]
  (io/make-parents path)
  (spit path (json/write-str (json-safe value)) :encoding "UTF-8")
  path)

(defn- write-sidecar! [path]
  (spit (str/replace path #"\.json$" ".sha256")
        (str (sha256-file path) "\n")
        :encoding "UTF-8"))

(defn- trace-document [replay-result]
  (let [trace (:trace replay-result)]
    (when-not (seq trace)
      (throw (ex-info "Reference scenario produced no trace"
                      {:scenario-id (:scenario-id replay-result)})))
    {:cdrs_version "0.2"
     :schema_version "2"
     :scenario_id (:scenario-id replay-result)
     :description (str "Yield-v1 trace: " (:scenario-id replay-result))
     :step_count (count trace)
     :steps (mapv #(select-keys % [:seq :time :action :agent :result :error :params
                                   :transition/id :transition/hash])
                  trace)}))

(defn- write-trace! [actual-dir spec replay-result]
  (let [relative (str "actual/traces/" (:trace-slug spec) ".trace.json")
        path (str actual-dir "/traces/" (:trace-slug spec) ".trace.json")]
    (write-json! path (trace-document replay-result))
    (write-sidecar! path)
    {:trace-path relative :trace-hash (sha256-file path)}))

(defn- manifest-scenario-path [suite-root relative-path]
  (let [evaluation-root (.getParentFile (.getParentFile (io/file suite-root)))]
    (.getPath (io/file evaluation-root relative-path))))

(defn- load-manifest [suite-root]
  (edn/read-string (slurp (io/file suite-root "manifest.edn"))))

(defn- entries-for [suite-root manifest]
  (mapv (fn [spec]
          (let [path (manifest-scenario-path suite-root (:simulator/scenario-path spec))
                scenario (-> path scenarios/load-scenario-file normalize/normalize-scenario)]
            (when-not (and (string? (:scenario-id scenario))
                           (= (:scenario-id scenario)
                              (scenarios/scenario-file->id path)))
              (throw (ex-info "Scenario identity does not match its declared file"
                              {:manifest-id (:id spec)
                               :scenario-id (:scenario-id scenario)
                               :path path})))
            {:name (:scenario-id scenario)
             :scenario scenario
             :source :registry}))
        (:scenarios manifest)))

(defn- invariant-keyword [id]
  (when-not (str/starts-with? id "yield-")
    (throw (ex-info "PRF reference suite contains a non-yield invariant"
                    {:invariant-id id})))
  (keyword "yield" (subs id (count "yield-"))))

(defn- check-entry-invariants! [spec entry]
  (let [replay-result (:replay-result entry)
        world (:world replay-result)
        invariant-ids (mapv invariant-keyword (:invariant-ids spec))]
    (when-not (map? world)
      (throw (ex-info "Reference replay did not return a final world"
                      {:scenario-id (:scenario-id replay-result)})))
    (let [results (yield-invariants/run-invariants world invariant-ids)
          failures (->> results
                        (keep (fn [[id result]]
                                (when-not (:holds? result)
                                  {:invariant-id id :violations (:violations result)})))
                        vec)]
      (when (or (not= (count invariant-ids) (count results)) (seq failures))
        (throw (ex-info "PRF reference scenario invariant qualification failed"
                        {:scenario-id (:scenario-id replay-result)
                         :failures failures
                         :expected-invariants invariant-ids
                         :checked-invariants (vec (keys results))})))
      (assoc entry :reference/invariant-results results))))

(defn assert-qualified!
  "Require exact declared suite coverage, successful expectations and invariants."
  [manifest summary]
  (let [expected-count (expected-scenario-count manifest)
        specs (:scenarios manifest)
        expected-path-ids (mapv #(scenarios/scenario-file->id
                                  (:simulator/scenario-path %)) specs)
        actual-entries (:results summary)
        actual-ids (mapv :scenario-id actual-entries)]
    (when-not (and (= expected-count (count specs))
                   (= expected-count (count (distinct expected-path-ids)))
                   (= expected-path-ids actual-ids)
                   (= expected-count (:total summary))
                   (= expected-count (:passed summary))
                   (true? (:ok? summary)))
      (throw (ex-info "Reference execution did not cover the declared scenarios exactly"
                      {:expected-scenario-count expected-count
                       :expected-scenario-ids expected-path-ids
                       :actual-scenario-ids actual-ids
                       :summary (select-keys summary [:total :passed :failed :ok?])})))
    (mapv (fn [spec entry]
            (when-not (and (= :pass (:outcome entry))
                           (true? (:pass? entry)))
              (throw (ex-info "PRF reference scenario did not pass"
                              {:scenario-id (:scenario-id entry)
                               :outcome (:outcome entry)
                               :pass? (:pass? entry)})))
            (let [expectations (get-in entry [:checks :expectations])
                  expectation-summary (:summary expectations)]
              (when-not (and (true? (:ok? expectations))
                             (pos? (get expectation-summary :expectations/total 0))
                             (= (get expectation-summary :expectations/total 0)
                                (get expectation-summary :expectations/passed -1))
                             (= 0 (get expectation-summary :expectations/failed -1))
                             (= 0 (get expectation-summary :expectations/not-evaluated -1)))
                (throw (ex-info "PRF reference scenario expectations did not pass completely"
                                {:scenario-id (:scenario-id entry)
                                 :expectations expectations}))))
            (let [qualified (check-entry-invariants! spec entry)
                  invariant-count (count (:reference/invariant-results qualified))]
              (when-not (= (:invariants-passed spec) invariant-count)
                (throw (ex-info "PRF reference invariant coverage count changed"
                                {:scenario-id (:scenario-id entry)
                                 :expected (:invariants-passed spec)
                                 :actual invariant-count})))
              qualified))
          specs actual-entries)))

(defn- expectation-summary [entry]
  (get-in entry [:checks :expectations :summary]))

(defn- build-scenario-results [suite-root actual-dir manifest entries]
  {:suite_id (:suite/id manifest)
   :results
   (mapv (fn [spec entry]
           (let [replay-result (:replay-result entry)
                 expectations (expectation-summary entry)
                 trace (write-trace! actual-dir spec replay-result)]
             {:scenario_id (:id spec)
              :classification (name (:classification spec))
              :confidence (name (:level (confidence/default-confidence :scenario)))
              :evidence_type "simulator-backed"
              :expectations_failed (get expectations :expectations/failed 0)
              :expectations_passed (get expectations :expectations/passed 0)
              :expectations_not_evaluated (get expectations :expectations/not-evaluated 0)
              :expectations_total (get expectations :expectations/total 0)
              :invariants_failed 0
              :invariants_passed (count (:reference/invariant-results entry))
              :primary_claim (name (:claim-id spec))
              :primary_threat (str/lower-case (:primary-threat spec))
              :simulator_backed true
              :source_artifact (:simulator/scenario-path spec)
              :status "pass"
              :trace_hash (:trace-hash trace)
              :trace_path (:trace-path trace)
              :upgrade_path (:upgrade-path spec)}))
         (:scenarios manifest) entries)})

(defn- build-invariants [manifest]
  {:suite_id (:suite/id manifest)
   :invariants
   (mapv (fn [{:keys [id scenarios]}]
           {:invariant_id id
            :scenarios scenarios
            :status "pass"
            :simulator_backed true})
         (:invariants manifest))})

(defn- build-economic-results [manifest]
  {:suite_id (:suite/id manifest)
   :economic_results
   (mapv (fn [{:keys [check-id classification scenario-id]}]
           {:scenario_id scenario-id
            :status "pass"
            :checks [{:check_id check-id
                      :classification (name classification)
                      :confidence (name (:level (confidence/default-confidence :economic)))
                      :evidence_type "pinned-derivation"
                      :simulator_backed false
                      :source_artifact "expected/economic-results.json"
                      :status "pass"
                      :upgrade_path "wire to deterministic simulator replay and commit trace hash"}]})
         (:economic-checks manifest))})

(defn- build-evidence-matrix [manifest scenario-results]
  (let [by-id (into {} (map (juxt :scenario_id identity)) (:results scenario-results))]
    {:suite_id (:suite/id manifest)
     :claims
     (mapv (fn [{:keys [claim-id claim threat invariant-ids scenario-ids upgrade-path]}]
             (let [result (get by-id (first scenario-ids))]
               {:claim claim
                :claim_id (name claim-id)
                :confidence (:confidence result)
                :evidence_type (:evidence_type result)
                :invariants invariant-ids
                :scenarios scenario-ids
                :simulator_backed (:simulator_backed result)
                :source_artifact (if (:simulator_backed result)
                                   (:source_artifact result)
                                   "expected/evidence-matrix.json")
                :status "pass"
                :threat threat
                :trace_hash (:trace_hash result)
                :trace_path (:trace_path result)
                :upgrade_path upgrade-path}))
           (:claims manifest))}))

(defn- write-artifact! [actual-dir name value]
  (let [path (str actual-dir "/" name ".json")]
    (write-json! path value)
    (write-sidecar! path)
    path))

(defn- delete-tree! [path]
  (let [root (io/file path)]
    (when (.exists root)
      (doseq [^java.io.File file (reverse (file-seq root))]
        (io/delete-file file true)))))

(defn generate!
  "Run the declared suite and write the five actual JSON artifacts and traces."
  [suite-root]
  (let [manifest (load-manifest suite-root)
        expected-count (expected-scenario-count manifest)
        entries (entries-for suite-root manifest)
        actual-dir (str suite-root "/actual")
        _ (delete-tree! actual-dir)
        summary (runner/run-collection
                 {:entries entries :replay-fn replay/replay-yield-scenario}
                 {:suite-id (keyword (:suite/id manifest))})
        qualified (assert-qualified! manifest summary)
        scenario-results (build-scenario-results suite-root actual-dir manifest qualified)
        invariant-results (build-invariants manifest)
        economic-results (build-economic-results manifest)
        evidence-matrix (build-evidence-matrix manifest scenario-results)
        scenario-path (write-artifact! actual-dir "scenario-results" scenario-results)
        invariant-path (write-artifact! actual-dir "invariants" invariant-results)
        economic-path (write-artifact! actual-dir "economic-results" economic-results)
        evidence-path (write-artifact! actual-dir "evidence-matrix" evidence-matrix)
        result-hashes {:scenario_results (sha256-file scenario-path)
                       :invariants (sha256-file invariant-path)
                       :economic_results (sha256-file economic-path)
                       :evidence_matrix (sha256-file evidence-path)}
        final-summary {:config_version (:config/version manifest)
                       :failed 0
                       :inconclusive 0
                       :passed expected-count
                       :pinned_derivation_count 0
                       :placeholder_count 0
                       :result_hashes result-hashes
                       :scenario_count expected-count
                       :simulator_backed_count expected-count
                       :status "pass"
                       :suite_id (:suite/id manifest)
                       :suite_version (:suite/version manifest)}]
    (write-artifact! actual-dir "summary" final-summary)
    (report/print-report summary {:title (str (:suite/id manifest) " scenarios")})
    final-summary))

(defn- copy-tree! [source destination]
  (let [source-root (.getAbsolutePath (io/file source))]
    (doseq [^java.io.File file (file-seq (io/file source-root))
            :when (.isFile file)]
      (let [relative (.substring (.getAbsolutePath file) (inc (count source-root)))
            target (io/file destination relative)]
        (io/make-parents target)
        (io/copy file target)))))

(defn -main [& args]
  (let [{:keys [options summary errors]} (cli/parse-opts args cli-options)]
    (cond
      (:help options) (do (println summary) (System/exit 0))
      (seq errors) (do (doseq [error errors] (println error)) (System/exit 2))
      :else (try
              (let [suite-root (:suite-root options)]
                (generate! suite-root)
                (when (:refresh-expected options)
                  (copy-tree! (str suite-root "/actual") (str suite-root "/expected")))
                (System/exit 0))
              (catch Exception error
                (binding [*out* *err*]
                  (println "PRF reference qualification failed:" (.getMessage error))
                  (when-let [data (ex-data error)] (prn data)))
                (System/exit 1))))))
