(ns resolver-sim.research.execution-checkpoint-test
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [resolver-sim.benchmark.research-definition :as research]
            [resolver-sim.research.execution-checkpoint :as checkpoint]
            [resolver-sim.research.execution-manifest :as manifest]
            [resolver-sim.research.parallel-executor :as executor]
            [resolver-sim.research.result-store :as result-store]
            [resolver-sim.research.scheduler-harness :as harness]
            [resolver-sim.pro-rata.application :as pro-rata-application]
            [resolver-sim.io.content-addressed-store :as cas]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.pro-rata.allocation :as allocation]
            [resolver-sim.pro-rata.canonical-effects :as effects]
            [resolver-sim.pro-rata.effect-compilation-binding-v2 :as compilation-binding]
            [resolver-sim.pro-rata.effect-compilation-semantics :as semantics]
            [resolver-sim.pro-rata.effect-compilation-v3 :as compilation]
            [resolver-sim.pro-rata.target-map :as target-map]
            [resolver-sim.hash.canonical :as canonical-hash])
  (:import [java.io File]
           [java.nio.file Files]
           [java.util.concurrent TimeUnit]))

(defn- root [character]
  (str "sha256:" (apply str (repeat 64 character))))

(defn- recovery-fixture
  ([] (recovery-fixture "Does recovery preserve retained research work?" nil))
  ([question] (recovery-fixture question nil))
  ([question application-bindings]
   (let [source {:artifact/schema research/source-schema
                 :research/id :checkpoint/recovery-fixture
                 :research/title "Checkpoint recovery fixture"
                 :research/question question
                 :research/vary {:fixture/load [1 2]}
                 :research/measures
                 [{:measure/id :fixture/makespan-ms
                   :measure/kind research/requirement-margin-kind
                   :measure/domain {:kind :integer :unit :unit/ms}
                   :measure/observation {:observation/id :fixture/makespan-ms}
                   :measure/requirement {:value 0 :unit :unit/ms}
                   :measure/satisfying-direction :at-least}]}
         frozen (research/freeze-research source)
         cases (get-in frozen [:research-definition :research/cases])
         workloads (mapv #(harness/workload {:id (:case/id %)}) cases)
         policy-root (harness/policy-subject-root :static false)
         dependencies (merge {:researcher-incentive/reward-key (root "d")
                              :researcher-incentive/contribution-root (root "e")}
                             (:checkpoint/evidence-roots application-bindings))
         execution-manifest
         (manifest/build-manifest
          frozen
          {:policy-subject-roots [policy-root]
           :case-workloads
           (into {}
                 (map (fn [research-case workload]
                        [(:case/id research-case)
                         {:workload/root (:workload/root workload)
                          :expected/root (harness/canonical-root workload)}])
                      cases workloads))
           :repeats [{:execution/repeat-id 0 :execution/fixture-id :fixture/recovery}]
           :checkpoint/starting-basis-root
           (or (:checkpoint/starting-basis-root application-bindings) (root "a"))
           :checkpoint/evidence-roots
           (merge dependencies (:checkpoint/evidence-roots application-bindings))})]
     {:manifest execution-manifest
      :dependencies dependencies
      :scope {:policy-by-subject-root {policy-root :static}
              :workload-by-root (into {} (map (juxt :workload/root identity) workloads))}})))

(defn- pro-rata-v2-fixture []
  (let [allocation-result (allocation/allocate
                           {:allocation/id :checkpoint/allocation
                            :available 10
                            :rows [{:row/id :claim/alice :requested 10 :weight 1}]})
        targets (target-map/build-target-map
                 {:allocation-subjects-root (root "3") :scope-root (root "4")
                  :mapping-profile-root (root "5")
                  :targets [{:allocation/subject-id :allocation/liquidity
                             :mapping/role :available :quantity/root (root "6")}
                            {:allocation/subject-id :claim/alice
                             :mapping/role :filled :quantity/root (root "7")}
                            {:allocation/subject-id :claim/alice
                             :mapping/role :outstanding :quantity/root (root "8")}]})
        compiler-semantics (semantics/build :all-active)
        artifact (compilation/compile {:allocation allocation-result
                                       :target-map targets
                                       :semantics compiler-semantics
                                       :allocation-policy-root (root "9")})
        raw-effects (effects/compile-pro-rata-effects
                     allocation-result
                     {:liquidity/root (root "6")
                      :claim/alice {:filled/root (root "7")
                                    :outstanding/root (root "8")}})
        canonical (effects/transition {(root "6") 10 (root "8") 10} raw-effects)
        binding (compilation-binding/build artifact canonical)
        body {:schema-version pro-rata-application/receipt-v2-schema
              :authorization/root (root "a")
              :protocol-effect-set/root (:effects/root artifact)
              :executed-effect-set/root (:effects/root artifact)
              :applied-adjustment-refinement/root (root "c")
              :applied-adjustments/root (root "d")
              :state-before/root (:state-before/root canonical)
              :state-after/root (:state-after/root canonical)
              :ledger-before/root (root "1")
              :ledger-after/root (root "2")
              :application/status :applied
              :effect-compilation-binding/root
              (:effect-compilation-binding/root binding)}
        receipt (assoc body :applied-effect-receipt/root
                       (canonical-hash/domain-hash :applied-effect-receipt body))
        bodies {(:realized-allocation/root artifact) allocation-result
                (:target-map/root targets) targets
                (:effect-compilation-semantics/root compiler-semantics) compiler-semantics}]
    {:receipt receipt :artifact artifact :canonical canonical :binding binding
     :bodies bodies}))

(defn- persist-v2-bodies! [directory bodies]
  (let [store (cas/create-store directory)]
    (doseq [[artifact-root artifact] bodies]
      (let [qualified-root (hash-ref/sha256-ref artifact-root)]
        (cas/put-if-absent! store {:hash-reference qualified-root
                                   :artifact artifact
                                   :verify #(= artifact %)})
        (cas/ensure-durable! store qualified-root #(= artifact %))))
    store))

(defn- delete-tree! [directory]
  (when (.exists directory)
    (doseq [file (reverse (file-seq directory))]
      (.delete file))))

(defn- run-checkpoint-in-child-jvm! [directory configuration]
  (let [configuration-file (Files/createTempFile
                            directory "recovery-configuration-" ".edn"
                            (make-array java.nio.file.attribute.FileAttribute 0))
        summary-file (Files/createTempFile
                      directory "recovery-summary-" ".edn"
                      (make-array java.nio.file.attribute.FileAttribute 0))
        log-file (Files/createTempFile
                  directory "recovery-process-" ".log"
                  (make-array java.nio.file.attribute.FileAttribute 0))
        classpath (str/join File/pathSeparator
                            (map #(.getAbsolutePath (io/file %))
                                 (str/split (System/getProperty "java.class.path")
                                            (re-pattern File/pathSeparator))))
        command [(str (System/getProperty "java.home") "/bin/java")
                 "-cp" classpath "clojure.main" "-m"
                 "resolver-sim.research.execution-checkpoint-process"
                 (.toString configuration-file) (.toString summary-file)]
        _ (spit (.toFile configuration-file) (pr-str configuration))
        process (.start (doto (ProcessBuilder. ^java.util.List command)
                          (.directory (io/file (System/getProperty "user.dir")))
                          (.redirectErrorStream true)
                          (.redirectOutput (.toFile log-file))))]
    (try
      (when-not (.waitFor process 180 TimeUnit/SECONDS)
        (throw (ex-info "Checkpoint recovery child JVM timed out"
                        {:log (slurp (.toFile log-file))})))
      {:exit (.exitValue process)
       :summary (when (.isFile (.toFile summary-file))
                  (edn/read-string (slurp (.toFile summary-file))))
       :log (slurp (.toFile log-file))}
      (finally
        (when (.isAlive process)
          (.destroyForcibly process)
          (.waitFor process 10 TimeUnit/SECONDS))
        (Files/deleteIfExists configuration-file)
        (Files/deleteIfExists summary-file)
        (Files/deleteIfExists log-file)))))

(defn- start-stale-writer-process! [directory configuration summary-file ready-file release-file]
  (let [configuration-file (Files/createTempFile
                            directory "stale-writer-configuration-" ".edn"
                            (make-array java.nio.file.attribute.FileAttribute 0))
        log-file (Files/createTempFile
                  directory "stale-writer-process-" ".log"
                  (make-array java.nio.file.attribute.FileAttribute 0))
        classpath (str/join File/pathSeparator
                            (map #(.getAbsolutePath (io/file %))
                                 (str/split (System/getProperty "java.class.path")
                                            (re-pattern File/pathSeparator))))
        command [(str (System/getProperty "java.home") "/bin/java")
                 "-cp" classpath "clojure.main" "-m"
                 "resolver-sim.research.stale-result-writer-process"
                 (.toString configuration-file) (.toString summary-file)
                 (.toString ready-file) (.toString release-file)]
        _ (spit (.toFile configuration-file) (pr-str configuration))
        process (.start (doto (ProcessBuilder. ^java.util.List command)
                          (.directory (io/file (System/getProperty "user.dir")))
                          (.redirectErrorStream true)
                          (.redirectOutput (.toFile log-file))))]
    {:process process :configuration-file configuration-file :log-file log-file}))

(deftest separate-jvms-persist-and-resume-research-checkpoint-equivalently
  (let [{:keys [receipt artifact canonical bodies]} (pro-rata-v2-fixture)
        cas-directory (str (.toFile (Files/createTempDirectory
                                     "research-pro-rata-v2-cas"
                                     (make-array java.nio.file.attribute.FileAttribute 0))))
        _ (persist-v2-bodies! cas-directory bodies)
        application-bindings
        (pro-rata-application/checkpoint-manifest-bindings
         receipt artifact canonical
         #(cas/resolve-artifact (cas/create-store cas-directory)
                                (hash-ref/sha256-ref %)))
        {:keys [manifest scope dependencies]}
        (recovery-fixture "Does recovery preserve retained research work?"
                          application-bindings)
        cells (:dispatch/cells manifest)
        first-cell (first cells)
        remaining-cell (second cells)
        directory (Files/createTempDirectory
                   "research-checkpoint-recovery"
                   (make-array java.nio.file.attribute.FileAttribute 0))
        result-directory (.getAbsolutePath (.toFile (.resolve directory "results")))
        checkpoint-directory (.getAbsolutePath (.toFile (.resolve directory "checkpoints")))
        initial-fence (root "b")]
    (try
      (is (:valid? (pro-rata-application/verify-checkpoint-manifest-binding
                    manifest receipt artifact canonical
                    #(cas/resolve-artifact (cas/create-store cas-directory)
                                           (hash-ref/sha256-ref %)))))
      (let [producer-result
            (run-checkpoint-in-child-jvm!
             directory
             {:operation :capture-initial
              :result-directory result-directory
              :checkpoint-directory checkpoint-directory
              :execution-manifest manifest
              :pro-rata/receipt receipt
              :pro-rata/compilation artifact
              :pro-rata/canonical-transition canonical
              :pro-rata/cas-directory cas-directory
              :first-cell-root (:research-execution-cell/root first-cell)
              :fence-root initial-fence
              :scope scope
              :dependencies dependencies})]
        (is (= 0 (:exit producer-result)) (:log producer-result))
        (when (and (zero? (:exit producer-result)) (map? (:summary producer-result)))
          (let [_ (is (:pro-rata/v2-binding-verified? (:summary producer-result)))
                initial-root (:checkpoint/root (:summary producer-result))
                initial (checkpoint/load-checkpoint checkpoint-directory initial-root)
                other-manifest (:manifest
                                (recovery-fixture "A different frozen research question"))
                retained-store (result-store/filesystem-store result-directory)
                resumed-child-result
                (run-checkpoint-in-child-jvm!
                 directory
                 {:operation :resume
                  :result-directory result-directory
                  :checkpoint-directory checkpoint-directory
                  :checkpoint-root initial-root
                  :execution-manifest manifest
                  :pro-rata/receipt receipt
                  :pro-rata/compilation artifact
                  :pro-rata/canonical-transition canonical
                  :pro-rata/cas-directory cas-directory
                  :scope scope
                  :dependencies dependencies})]
            (is (= (:research-execution-cell/root first-cell)
                   (:execution/work-root (:summary producer-result))))
            (is (= :duplicate (:store/duplicate-status (:summary producer-result))))
            (is (thrown? clojure.lang.ExceptionInfo
                         (checkpoint/recover
                          initial other-manifest retained-store
                          {:generation 1 :fence-root (root "9")
                           :dependencies dependencies :claim-authority? false})))
            (is (thrown? clojure.lang.ExceptionInfo
                         (checkpoint/recover
                          initial manifest retained-store
                          {:generation 1 :fence-root (root "c")
                           :dependencies {:researcher-incentive/reward-key (root "e")}
                           :claim-authority? false})))
            (let [child-result resumed-child-result]
              (is (= 0 (:exit child-result)) (:log child-result))
              (when (and (zero? (:exit child-result)) (map? (:summary child-result)))
                (let [{:keys [summary]} child-result
                      _ (is (:pro-rata/v2-binding-verified? summary))
                      successor-root (:checkpoint/successor-root summary)
                      lineage (checkpoint/load-lineage checkpoint-directory successor-root)
                      successor (peek lineage)
                      receipt (checkpoint/load-recovery-receipt
                               checkpoint-directory
                               (:execution/recovery-receipt-root summary))
                      recovered-results (mapv (fn [entry]
                                                {:research-execution-cell/root
                                                 (:research-execution-cell/root entry)
                                                 :execution/status
                                                 (if (= :complete (:checkpoint/work-status entry))
                                                   :complete :failed)
                                                 :research-execution-cell-result/root
                                                 (:research-execution-cell-result/root entry)})
                                              (:checkpoint/work successor))
                      retained-store (result-store/filesystem-store result-directory)]
                  (is (= :complete (:execution/outcome summary)))
                  (is (empty? (:execution/incomplete-work-roots summary)))
                  (is (= [(:research-execution-cell/root remaining-cell)]
                         (:recovery/reexecuted-work-roots summary)))
                  (is (= [(:research-execution-cell/root remaining-cell)]
                         (:recovery/reexecuted-work-roots receipt)))
                  (is (= [initial-root successor-root]
                         (mapv :research-execution-checkpoint/root lineage)))
                  (is (= :closing (:checkpoint/profile successor)))
                  (is (= dependencies
                         (get-in successor [:execution/checkpoint-binding
                                            :checkpoint/dependencies])))
                  (is (= (get dependencies :researcher-incentive/contribution-root)
                         (get-in receipt [:recovery/semantic-dependencies
                                          :researcher-incentive/contribution-root])))
                  (is (= dependencies (:recovery/semantic-dependencies receipt)))
                  (is (= 2 (count (:recovery/completed-results receipt))))
                  (is (= (executor/result-set (executor/execute-manifest scope manifest))
                         recovered-results))
                  (is (= (executor/result-set
                          (executor/execute-manifest scope manifest :thread-pool
                                                     {:max-concurrency 2}))
                         recovered-results))
                  (is (= 2 (count (:by-cell-root (result-store/snapshot retained-store)))))
                  (is (thrown? clojure.lang.ExceptionInfo
                               (checkpoint/resume-persisted!
                                result-directory checkpoint-directory successor-root
                                manifest scope
                                {:state-root nil :dependencies dependencies}
                                {:profile :closing})))))))))
      (finally
        (delete-tree! (.toFile directory))
        (delete-tree! (io/file cas-directory))))))

(deftest missing-retained-result-is-rejected-and-recomputed-before-closure
  (let [{:keys [manifest scope dependencies]} (recovery-fixture)
        first-cell (first (:dispatch/cells manifest))
        initial-report (executor/execute-cells manifest [first-cell] scope :sequential {})
        first-entry (first (:execution/entries initial-report))
        directory (Files/createTempDirectory
                   "research-checkpoint-missing-result"
                   (make-array java.nio.file.attribute.FileAttribute 0))
        result-directory (.getAbsolutePath (.toFile (.resolve directory "results")))
        checkpoint-directory (.getAbsolutePath (.toFile (.resolve directory "checkpoints")))
        result-store (result-store/filesystem-store result-directory)
        initial-fence (root "b")]
    (try
      (result-store/claim-authority! result-store
                                     {:generation 0 :fence-root initial-fence})
      (result-store/put-result! result-store (:result first-entry))
      (let [initial (checkpoint/capture
                     manifest result-store
                     {:generation 0 :fence-root initial-fence
                      :dependencies dependencies})
            initial-root (:research-execution-checkpoint/root initial)
            result-root (:research-execution-cell-result/root first-entry)
            result-file (io/file result-directory
                                 (subs result-root (count "sha256:"))
                                 "result.edn")]
        (checkpoint/persist! checkpoint-directory initial)
        (is (.delete result-file))
        (let [resumed (checkpoint/resume-persisted!
                       result-directory checkpoint-directory initial-root manifest scope
                       {:state-root nil :dependencies dependencies}
                       {:profile :closing})
              initial-receipt-root
              (get-in resumed [:recovery-evidence/initially-persisted
                               :execution/recovery-receipt-root])
              initial-receipt (checkpoint/load-recovery-receipt
                               checkpoint-directory initial-receipt-root)
              final-receipt (:execution/recovery-receipt resumed)]
          (is (= :complete (:execution/outcome resumed)))
          (is (= [result-root]
                 (mapv :execution/result-root
                       (:recovery/rejected-results initial-receipt))))
          (is (some #(= :result-unavailable (:recovery/rejection-reason %))
                    (:recovery/rejected-results initial-receipt)))
          (is (= (set (map :research-execution-cell/root (:dispatch/cells manifest)))
                 (set (:recovery/reexecuted-work-roots final-receipt))))
          (is (= (executor/result-set (executor/execute-manifest scope manifest))
                 (mapv (fn [entry]
                         {:research-execution-cell/root
                          (:research-execution-cell/root entry)
                          :execution/status
                          (if (= :complete (:checkpoint/work-status entry)) :complete :failed)
                          :research-execution-cell-result/root
                          (:research-execution-cell-result/root entry)})
                       (:checkpoint/work (:checkpoint/successor resumed)))))))
      (finally
        (delete-tree! (.toFile directory))))))

(deftest persisted-recovery-rejects-stale-result-store-authority
  (let [{:keys [manifest scope dependencies]} (recovery-fixture)
        [first-cell second-cell] (:dispatch/cells manifest)
        initial-report (executor/execute-cells manifest [first-cell] scope :sequential {})
        first-entry (first (:execution/entries initial-report))
        stale-entry (first (:execution/entries
                            (executor/execute-cells manifest [second-cell] scope :sequential {})))
        directory (Files/createTempDirectory
                   "research-checkpoint-stale-authority"
                   (make-array java.nio.file.attribute.FileAttribute 0))
        result-directory (.getAbsolutePath (.toFile (.resolve directory "results")))
        checkpoint-directory (.getAbsolutePath (.toFile (.resolve directory "checkpoints")))
        result-store (result-store/filesystem-store result-directory)
        stale-writer (result-store/filesystem-store result-directory)
        initial-fence (root "b")]
    (try
      (result-store/claim-authority! result-store
                                     {:generation 0 :fence-root initial-fence})
      (result-store/put-result! result-store (:result first-entry))
      (result-store/claim-authority! stale-writer
                                     {:generation 0 :fence-root initial-fence})
      (let [initial (checkpoint/capture
                     manifest result-store
                     {:generation 0 :fence-root initial-fence
                      :dependencies dependencies})
            initial-root (:research-execution-checkpoint/root initial)]
        (checkpoint/persist! checkpoint-directory initial)
        (result-store/claim-authority! result-store
                                       {:generation 2 :fence-root (root "c")})
        (is (thrown? clojure.lang.ExceptionInfo
                     (result-store/put-result! stale-writer (:result stale-entry))))
        (is (thrown? clojure.lang.ExceptionInfo
                     (checkpoint/resume-persisted!
                      result-directory checkpoint-directory initial-root manifest scope
                      {:generation 1 :fence-root (root "d")
                       :dependencies dependencies}
                      {:profile :closing}))))
      (finally
        (delete-tree! (.toFile directory))))))

(deftest filesystem-result-store-rejects-stale-writer-from-another-jvm
  (let [{:keys [manifest scope]} (recovery-fixture)
        cell (first (:dispatch/cells manifest))
        entry (first (:execution/entries
                      (executor/execute-cells manifest [cell] scope :sequential {})))
        directory (Files/createTempDirectory
                   "research-checkpoint-cross-process-fence"
                   (make-array java.nio.file.attribute.FileAttribute 0))
        result-directory (.getAbsolutePath (.toFile (.resolve directory "results")))
        summary-file (.toFile (.resolve directory "stale-writer-summary.edn"))
        ready-file (.toFile (.resolve directory "stale-writer-ready"))
        release-file (.toFile (.resolve directory "stale-writer-release"))
        stale-authority {:generation 0 :fence-root (root "b")}
        current-store (result-store/filesystem-store result-directory)
        process-state (atom nil)]
    (try
      (result-store/claim-authority! current-store stale-authority)
      (reset! process-state
              (start-stale-writer-process!
               directory {:result-directory result-directory
                          :authority stale-authority
                          :result (:result entry)}
               summary-file ready-file release-file))
      (let [{:keys [process configuration-file log-file]} @process-state
            deadline (+ (System/currentTimeMillis) 90000)]
        (loop []
          (cond
            (.exists ready-file) nil
            (not (.isAlive process))
            (throw (ex-info "Stale writer exited before claiming its authority"
                            {:exit (.exitValue process)
                             :log (slurp (str log-file))}))
            (> (System/currentTimeMillis) deadline)
            (throw (ex-info "Stale writer did not claim authority in time"
                            {:log (slurp (str log-file))}))
            :else (do (Thread/sleep 10) (recur))))
        (result-store/claim-authority!
         current-store {:generation 1 :fence-root (root "c")})
        (spit release-file "submit")
        (is (.waitFor process 90 TimeUnit/SECONDS)
            (slurp (str log-file)))
        (when-not (.isAlive process)
          (is (= 0 (.exitValue process)) (slurp (str log-file))))
        (let [report (edn/read-string (slurp summary-file))]
          (is (false? (:accepted? report)))
          (is (= :stale-execution-authority (:reason report)))
          (is (empty? (:by-cell-root (result-store/snapshot current-store)))))
        (Files/deleteIfExists configuration-file)
        (Files/deleteIfExists log-file))
      (finally
        (when-let [process (:process @process-state)]
          (when (.isAlive process)
            (.destroyForcibly process)
            (.waitFor process 10 TimeUnit/SECONDS)))
        (delete-tree! (.toFile directory))))))

(deftest persisted-recovery-rejects-corrupted-retained-result
  (let [{:keys [manifest scope dependencies]} (recovery-fixture)
        first-cell (first (:dispatch/cells manifest))
        initial-report (executor/execute-cells manifest [first-cell] scope :sequential {})
        first-entry (first (:execution/entries initial-report))
        directory (Files/createTempDirectory
                   "research-checkpoint-corrupt-result"
                   (make-array java.nio.file.attribute.FileAttribute 0))
        result-directory (.getAbsolutePath (.toFile (.resolve directory "results")))
        checkpoint-directory (.getAbsolutePath (.toFile (.resolve directory "checkpoints")))
        result-store (result-store/filesystem-store result-directory)
        initial-fence (root "b")]
    (try
      (result-store/claim-authority! result-store
                                     {:generation 0 :fence-root initial-fence})
      (result-store/put-result! result-store (:result first-entry))
      (let [initial (checkpoint/capture
                     manifest result-store
                     {:generation 0 :fence-root initial-fence
                      :dependencies dependencies})
            initial-root (:research-execution-checkpoint/root initial)
            result-root (:research-execution-cell-result/root first-entry)
            result-file (io/file result-directory
                                 (subs result-root (count "sha256:"))
                                 "result.edn")]
        (checkpoint/persist! checkpoint-directory initial)
        (spit result-file "{:artifact/schema :corrupted}")
        (is (thrown? clojure.lang.ExceptionInfo
                     (checkpoint/resume-persisted!
                      result-directory checkpoint-directory initial-root manifest scope
                      {:state-root nil :dependencies dependencies}
                      {:profile :closing}))))
      (finally
        (delete-tree! (.toFile directory))))))

(deftest closing-checkpoint-rejects-manifest-work-that-remains-outstanding
  (let [{:keys [manifest scope dependencies]} (recovery-fixture)
        first-cell (first (:dispatch/cells manifest))
        initial-report (executor/execute-cells manifest [first-cell] scope :sequential {})
        first-entry (first (:execution/entries initial-report))
        result-store (result-store/new-store)]
    (result-store/put-result! result-store (:result first-entry))
    (is (thrown? clojure.lang.ExceptionInfo
                 (checkpoint/capture
                  manifest result-store
                  {:generation 0 :fence-root (root "b")
                   :dependencies dependencies :profile :closing})))))
