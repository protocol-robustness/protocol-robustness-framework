(ns resolver-sim.contract-model.replay-execution-checkpoints-test
  (:require [clojure.test :refer [deftest is]]
            [clojure.java.io :as io]
            [clojure.edn :as edn]
            [clojure.string :as str]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.contract-model.replay.metrics :as metrics]
            [resolver-sim.io.content-addressed-store :as content-store]
            [resolver-sim.benchmark.research-definition :as research]
            [resolver-sim.research.execution-manifest :as execution-manifest]
            [resolver-sim.protocols.dummy :as dummy]
            [resolver-sim.protocols.protocol :as protocol])
  (:import [java.io File]
           [java.nio.file Files]
           [java.util.concurrent TimeUnit]))

(defn- root [character]
  (str "sha256:" (apply str (repeat 64 character))))

(defn- stable-runtime-op [world]
  world)

(deftest simulation-world-root-uses-stable-runtime-function-symbols
  (let [world {:runtime/operation stable-runtime-op}
        first-root (replay/world-state-root dummy/protocol world)
        second-root (replay/world-state-root dummy/protocol world)]
    (is (re-matches #"sha256:[0-9a-f]{64}" first-root))
    (is (= first-root second-root))
    (is (thrown-with-msg?
         clojure.lang.ExceptionInfo
         #"no stable checkpoint identity"
         (replay/world-state-root dummy/protocol {:runtime/operation (fn [x] x)})))))

(defn- delete-tree! [directory]
  (when (.exists directory)
    (doseq [file (reverse (file-seq directory))]
      (.delete file))))

(defn- run-simulation-command-in-child! [directory configuration]
  (let [configuration-file (Files/createTempFile
                            directory "simulation-command-" ".edn"
                            (make-array java.nio.file.attribute.FileAttribute 0))
        summary-file (Files/createTempFile
                      directory "simulation-command-summary-" ".edn"
                      (make-array java.nio.file.attribute.FileAttribute 0))
        log-file (Files/createTempFile
                  directory "simulation-command-log-" ".txt"
                  (make-array java.nio.file.attribute.FileAttribute 0))
        classpath (str/join File/pathSeparator
                            (map #(.getAbsolutePath (io/file %))
                                 (str/split (System/getProperty "java.class.path")
                                            (re-pattern File/pathSeparator))))
        command [(str (System/getProperty "java.home") "/bin/java")
                 "-cp" classpath "clojure.main" "-m"
                 "resolver-sim.contract-model.simulation-checkpoint-process"
                 (.toString configuration-file) (.toString summary-file)]
        _ (spit (.toFile configuration-file) (pr-str configuration))
        process (.start (doto (ProcessBuilder. ^java.util.List command)
                          (.directory (io/file (System/getProperty "user.dir")))
                          (.redirectErrorStream true)
                          (.redirectOutput (.toFile log-file))))]
    (try
      (when-not (.waitFor process 180 TimeUnit/SECONDS)
        (throw (ex-info "Simulation checkpoint command child JVM timed out"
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

(defn- simulation-manifest [scenario agents protocol-params events initial-metrics options
                            initial-world]
  (let [scenario-id (:scenario-id scenario)
        continuation {:agents agents :protocol-params protocol-params
                      :scenario-id scenario-id :events events :trace []
                      :metrics initial-metrics :options options}
        continuation-root (replay/simulation-resume-inputs-root continuation)
        dependencies (into (sorted-map)
                           {:simulation/protocol-root
                            (replay/simulation-protocol-root "dummy")
                            :simulation/initial-resume-inputs-root continuation-root})
        frozen (research/freeze-research
                {:artifact/schema research/source-schema
                 :research/id :checkpoint/simulation-cli
                 :research/title "Simulation CLI checkpoint fixture"
                 :research/question "Does command recovery preserve simulation results?"
                 :research/vary {:simulation/load [1]}
                 :research/measures
                 [{:measure/id :simulation/result
                   :measure/kind research/requirement-margin-kind
                   :measure/domain {:kind :integer :unit :unit/count}
                   :measure/observation {:observation/id :simulation/result}
                   :measure/requirement {:value 0 :unit :unit/count}
                   :measure/satisfying-direction :at-least}]})
        cases (get-in frozen [:research-definition :research/cases])
        policy-root (root "1")
        workload-root (root "2")
        expected-root (root "3")
        manifest (execution-manifest/build-manifest
                  frozen
                  {:policy-subject-roots [policy-root]
                   :case-workloads
                   (into {} (map (fn [research-case]
                                   [(:case/id research-case)
                                    {:workload/root workload-root
                                     :expected/root expected-root}]) cases))
                   :repeats [{:execution/repeat-id 0
                              :execution/fixture-id :fixture/simulation}]
                   :checkpoint/starting-basis-root
                   (replay/world-state-root dummy/protocol initial-world)
                   :checkpoint/evidence-roots
                   {:simulation/initial-resume-inputs-root continuation-root
                    :simulation/execution-dependencies-root
                    (replay/simulation-execution-dependencies-root dependencies)}})]
    {:manifest manifest :dependencies dependencies
     :continuation-root continuation-root}))

(deftest persisted-simulation-checkpoint-resumes-and-reproduces-through-replay-api
  (let [scenario {:scenario-id "simulation-checkpoint-recovery"
                  :schema-version "1.0"
                  :initial-block-time 1000
                  :agents [{:id "a" :address "0xA"}]
                  :events [{:seq 0 :time 1000 :agent "a" :action "noop" :params {}}
                           {:seq 1 :time 1001 :agent "a" :action "noop" :params {}}]}
        scenario-id (:scenario-id scenario)
        agents (:agents scenario)
        events (:events scenario)
        protocol-params {}
        initial-world (-> (protocol/init-world dummy/protocol scenario)
                          (assoc-in [:params :scenario-id] scenario-id))
        initial-metrics (metrics/zero-metrics dummy/protocol)
        options {:scenario scenario :run-id "simulation-checkpoint-recovery"}
        prefix-result (replay/resume-from-snapshot
                       dummy/protocol agents protocol-params scenario-id initial-world
                       [(first events)] [] initial-metrics options)
        directory (Files/createTempDirectory
                   "simulation-execution-checkpoint"
                   (make-array java.nio.file.attribute.FileAttribute 0))
        store (content-store/create-store (.getAbsolutePath (.toFile directory)))
        manifest-root (root "a")
        starting-basis-root (root "b")]
    (try
      (let [initial-write
            (replay/persist-execution-world-checkpoint!
             store
             {:protocol dummy/protocol
              :world initial-world
              :manifest-root manifest-root
              :starting-basis-root starting-basis-root
              :generation 0
              :fence-root (root "c")
              :agents agents
              :protocol-params protocol-params
              :scenario-id scenario-id
              :events events
              :trace []
              :metrics initial-metrics
              :options options})
            initial (:checkpoint/artifact initial-write)
            initial-root (:simulation/execution-world-checkpoint-root initial)
            successor-write
            (replay/persist-execution-world-checkpoint!
             store
             {:protocol dummy/protocol
              :world (:world prefix-result)
              :manifest-root manifest-root
              :starting-basis-root starting-basis-root
              :generation 1
              :fence-root (root "d")
              :predecessor-root initial-root
              :initial-resume-inputs-root
              (:simulation/initial-resume-inputs-root initial)
              :agents agents
              :protocol-params protocol-params
              :scenario-id scenario-id
              :events [(second events)]
              :trace (:trace prefix-result)
              :metrics (:metrics prefix-result)
              :options options})
            successor (:checkpoint/artifact successor-write)
            successor-root (:simulation/execution-world-checkpoint-root successor)
            different-scope-write
            (replay/persist-execution-world-checkpoint!
             store
             {:protocol dummy/protocol
              :world initial-world
              :manifest-root (root "f")
              :starting-basis-root starting-basis-root
              :generation 0
              :fence-root (root "8")
              :agents agents
              :protocol-params protocol-params
              :scenario-id scenario-id
              :events events
              :trace []
              :metrics initial-metrics
              :options options})
            different-scope-root
            (get-in different-scope-write
                    [:checkpoint/artifact :simulation/execution-world-checkpoint-root])
            lineage (replay/load-execution-world-checkpoint-lineage
                     store dummy/protocol successor-root)
            dependencies (get-in successor
                                 [:execution/checkpoint-binding :checkpoint/dependencies])
            resumed
            (replay/resume-from-execution-world-checkpoint
             {:protocol dummy/protocol
              :checkpoint successor
              :checkpoint-lineage lineage
              :execution-checkpoint-root successor-root
              :execution-manifest-root manifest-root
              :expected-resume-inputs-root
              (:simulation/initial-resume-inputs-root initial)
              :starting-basis-root starting-basis-root
              :dependencies dependencies
              :recovery-authority {:generation 2 :fence-root (root "e")}
              :recovery-store store})
            receipt (replay/load-simulation-recovery-receipt
                     store successor-root (:recovery/receipt-root resumed))
            reproduction (replay/reproduce-simulation-recovery-receipt
                          dummy/protocol store lineage successor
                          (:recovery/receipt-root resumed))
            comparison (replay/compare-simulation-checkpoints
                        dummy/protocol store initial-root different-scope-root)]
        (is (:crash-durable? initial-write))
        (is (:crash-durable? successor-write))
        (is (= :pass (:outcome resumed)))
        (is (= :resumed-from-reproduced-world (:recovery/status resumed)))
        (is (= :available (:recovery/receipt-status receipt)))
        (is (= 2 (count (:recovery/completed-results (:recovery/receipt receipt)))))
        (is (empty? (:recovery/outstanding-work-roots (:recovery/receipt receipt))))
        (is (:valid? reproduction))
        (is (= :incompatible-scope (:comparison/outcome comparison))))
      (finally
        (delete-tree! (.toFile directory))))))

(deftest simulation-recovery-command-resumes-and-reproduces-in-fresh-jvms
  (let [scenario {:scenario-id "simulation-checkpoint-fresh-jvm"
                  :schema-version "1.0"
                  :initial-block-time 1000
                  :agents [{:id "a" :address "0xA"}]
                  :events [{:seq 0 :time 1000 :agent "a" :action "noop" :params {}}
                           {:seq 1 :time 1001 :agent "a" :action "noop" :params {}}]}
        scenario-id (:scenario-id scenario)
        agents (:agents scenario)
        events (:events scenario)
        protocol-params {}
        initial-world (-> (protocol/init-world dummy/protocol scenario)
                          (assoc-in [:params :scenario-id] scenario-id))
        initial-metrics (metrics/zero-metrics dummy/protocol)
        options {:scenario scenario :run-id "simulation-checkpoint-fresh-jvm"}
        {:keys [manifest dependencies continuation-root]}
        (simulation-manifest scenario agents protocol-params events initial-metrics
                             options initial-world)
        directory (Files/createTempDirectory
                   "simulation-checkpoint-fresh-jvm"
                   (make-array java.nio.file.attribute.FileAttribute 0))
        store-directory (.getAbsolutePath (.toFile (.resolve directory "store")))
        store (content-store/create-store store-directory)
        manifest-file (.toFile (.resolve directory "manifest.edn"))
        dependencies-file (.toFile (.resolve directory "dependencies.edn"))
        manifest-root (:research-execution-manifest/root manifest)
        starting-basis-root (:checkpoint/starting-basis-root manifest)
        initial-resume-inputs {:agents agents :protocol-params protocol-params
                               :scenario-id scenario-id :events events :trace []
                               :metrics initial-metrics :options options}
        prefix (replay/resume-from-snapshot dummy/protocol agents protocol-params
                                            scenario-id initial-world
                                            [(first events)] [] initial-metrics options)]
    (try
      (spit manifest-file (pr-str manifest))
      (spit dependencies-file (pr-str dependencies))
      (let [initial-write
            (replay/persist-execution-world-checkpoint!
             store {:protocol dummy/protocol :world initial-world
                    :manifest-root manifest-root
                    :starting-basis-root starting-basis-root
                    :generation 0 :fence-root (root "c")
                    :dependencies dependencies
                    :agents agents :protocol-params protocol-params
                    :scenario-id scenario-id :events events :trace []
                    :metrics initial-metrics :options options})
            initial (:checkpoint/artifact initial-write)
            initial-root (:simulation/execution-world-checkpoint-root initial)
            prefix-write
            (replay/persist-execution-world-checkpoint!
             store {:protocol dummy/protocol :world (:world prefix)
                    :manifest-root manifest-root
                    :starting-basis-root starting-basis-root
                    :generation 1 :fence-root (root "d")
                    :predecessor-root initial-root
                    :initial-resume-inputs-root continuation-root
                    :dependencies dependencies
                    :agents agents :protocol-params protocol-params
                    :scenario-id scenario-id :events [(second events)]
                    :trace (:trace prefix) :metrics (:metrics prefix)
                    :options options})
            checkpoint-root
            (:simulation/execution-world-checkpoint-root
             (:checkpoint/artifact prefix-write))
            resumed
            (run-simulation-command-in-child!
             directory {:operation :resume :manifest (.getAbsolutePath manifest-file)
                        :dependencies (.getAbsolutePath dependencies-file)
                        :checkpoint-dir store-directory :checkpoint-root checkpoint-root
                        :protocol "dummy"})]
        (is (:crash-durable? initial-write))
        (is (:crash-durable? prefix-write))
        (is (= 0 (:exit resumed)) (:log resumed))
        (when (and (zero? (:exit resumed)) (map? (:summary resumed)))
          (let [resume-report (:summary resumed)
                independently-verified
                (run-simulation-command-in-child!
                 directory {:operation :verify-recovery
                            :manifest (.getAbsolutePath manifest-file)
                            :dependencies (.getAbsolutePath dependencies-file)
                            :checkpoint-dir store-directory :checkpoint-root checkpoint-root
                            :protocol "dummy"})
                uninterrupted
                (replay/resume-from-snapshot dummy/protocol agents protocol-params
                                             scenario-id (:world prefix) [(second events)]
                                             (:trace prefix) (:metrics prefix) options)]
            (is (:valid? resume-report) (pr-str resume-report))
            (is (= :pass (:simulation/outcome resume-report)))
            (is (= 2 (:simulation/events-processed resume-report)))
            (is (= (replay/world-state-root dummy/protocol (:world uninterrupted))
                   (:simulation/final-world-root resume-report)))
            (is (= 0 (:exit independently-verified)) (:log independently-verified))
            (is (:valid? (:summary independently-verified))
                (pr-str (:summary independently-verified))))))
      (finally
        (delete-tree! (.toFile directory))))))

(deftest simulation-branches-resume-from-the-same-starting-basis
  (let [scenario {:scenario-id "simulation-branch-checkpoint"
                  :schema-version "1.0"
                  :initial-block-time 1000
                  :agents [{:id "a" :address "0xA"}]}
        agents (:agents scenario)
        protocol-params {}
        initial-world (-> (protocol/init-world dummy/protocol scenario)
                          (assoc-in [:params :scenario-id] (:scenario-id scenario)))
        initial-metrics (metrics/zero-metrics dummy/protocol)
        starting-basis-root (replay/world-state-root dummy/protocol initial-world)
        directory (Files/createTempDirectory
                   "simulation-checkpoint-branches"
                   (make-array java.nio.file.attribute.FileAttribute 0))
        store (content-store/create-store (.getAbsolutePath (.toFile directory)))]
    (try
      (let [branches
            (mapv
             (fn [branch]
               (let [event {:seq 0 :time 1000 :agent "a" :action "noop"
                            :params {:branch branch}}
                     branch-scenario (assoc scenario :events [event])
                     options {:scenario branch-scenario
                              :run-id (str "simulation-branch-" (name branch))
                              :branch branch}
                     {:keys [manifest dependencies continuation-root]}
                     (simulation-manifest branch-scenario agents protocol-params
                                          [event] initial-metrics options initial-world)
                     initial-write
                     (replay/persist-execution-world-checkpoint!
                      store {:protocol dummy/protocol :world initial-world
                             :manifest-root (:research-execution-manifest/root manifest)
                             :starting-basis-root starting-basis-root
                             :generation 0 :fence-root (root (if (= branch :left) "c" "d"))
                             :dependencies dependencies
                             :agents agents :protocol-params protocol-params
                             :scenario-id (:scenario-id scenario) :events [event]
                             :trace [] :metrics initial-metrics :options options})
                     checkpoint (:checkpoint/artifact initial-write)
                     checkpoint-root
                     (:simulation/execution-world-checkpoint-root checkpoint)
                     lineage (replay/load-execution-world-checkpoint-lineage
                              store dummy/protocol checkpoint-root)
                     resumed
                     (replay/resume-from-execution-world-checkpoint
                      {:protocol dummy/protocol :checkpoint checkpoint
                       :checkpoint-lineage lineage
                       :execution-checkpoint-root checkpoint-root
                       :execution-manifest-root
                       (:research-execution-manifest/root manifest)
                       :expected-resume-inputs-root continuation-root
                       :starting-basis-root starting-basis-root
                       :dependencies dependencies
                       :recovery-authority
                       {:generation 1 :fence-root (root (if (= branch :left) "e" "f"))}
                       :recovery-store store})
                     reproduction
                     (replay/reproduce-simulation-recovery-receipt
                      dummy/protocol store lineage checkpoint
                      (:recovery/receipt-root resumed))]
                 {:branch branch :manifest manifest :checkpoint checkpoint
                  :starting-basis-root
                  (get-in checkpoint [:execution/checkpoint-binding
                                      :checkpoint/starting-basis-root])
                  :checkpoint-root checkpoint-root :resumed resumed
                  :reproduction reproduction}))
             [:left :right])]
        (is (every? #(= starting-basis-root (:starting-basis-root %)) branches))
        (is (not= (get-in (first branches)
                          [:manifest :research-execution-manifest/root])
                  (get-in (second branches)
                          [:manifest :research-execution-manifest/root])))
        (is (every? #(= :pass (get-in % [:resumed :outcome])) branches))
        (is (every? #(true? (:valid? (:reproduction %))) branches))
        (is (every? #(= 1 (count (get-in % [:resumed :recovery/receipt-artifact
                                            :recovery/completed-results])))
                    branches)))
      (finally
        (delete-tree! (.toFile directory))))))
