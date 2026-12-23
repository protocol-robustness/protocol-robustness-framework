(ns resolver-sim.commands.execution-checkpoint
  "CLI entry points for supported research, benchmark, and simulation checkpoint profiles."
  (:require [clojure.data.json :as json]
            [clojure.edn :as edn]
            [resolver-sim.benchmark.distributed.execution-checkpoint :as benchmark-checkpoint]
            [resolver-sim.benchmark.distributed.result-store :as benchmark-result-store]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.io.content-addressed-store :as content-store]
            [resolver-sim.protocols.registry :as protocol-registry]
            [resolver-sim.research.execution-checkpoint :as checkpoint]
            [resolver-sim.research.execution-manifest :as manifest]
            [resolver-sim.research.result-store :as result-store]))

(declare result)

(defn- read-edn [path expected]
  (let [value (edn/read-string (slurp path))]
    (when-not (expected value)
      (throw (ex-info "Input artifact has an unexpected EDN shape" {:path path})))
    value))

(defn- read-map [path]
  (read-edn path map?))

(defn- read-dependencies [path]
  (if path (read-map path) {}))

(defn- profile-name [profile]
  (cond
    (keyword? profile) (name profile)
    (string? profile) profile
    (nil? profile) "research"
    :else nil))

(defn- simulation-manifest-context [manifest-path dependencies-path protocol-id]
  (let [execution-manifest (read-map manifest-path)
        validation (manifest/validate-manifest execution-manifest)
        _ (when-not (:valid? validation)
            (throw (ex-info "Simulation recovery requires a valid frozen manifest"
                            {:reason :invalid-execution-manifest
                             :validation validation})))
        dependencies (read-dependencies dependencies-path)
        evidence-roots (:checkpoint/evidence-roots execution-manifest)
        resume-inputs-root (:simulation/initial-resume-inputs-root evidence-roots)
        dependencies-root (:simulation/execution-dependencies-root evidence-roots)
        expected-protocol-root (replay/simulation-protocol-root protocol-id)
        actual-dependencies-root
        (try
          (replay/simulation-execution-dependencies-root dependencies)
          (catch Exception error
            (throw (ex-info "Simulation recovery dependency map is invalid"
                            {:reason :invalid-simulation-dependencies
                             :cause (ex-data error)}))))
        _ (when-not (and (string? resume-inputs-root)
                         (= dependencies-root actual-dependencies-root)
                         (= expected-protocol-root (:simulation/protocol-root dependencies))
                         (= resume-inputs-root
                            (:simulation/initial-resume-inputs-root dependencies))
                         (:checkpoint/starting-basis-root execution-manifest))
            (throw (ex-info "Frozen manifest does not bind the simulation replay context"
                            {:reason :simulation-manifest-binding-mismatch
                             :resume-inputs/root resume-inputs-root
                             :dependencies/root dependencies-root
                             :actual-dependencies/root actual-dependencies-root
                             :protocol/root expected-protocol-root
                             :starting-basis/root
                             (:checkpoint/starting-basis-root execution-manifest)})))
        protocol (protocol-registry/get-protocol protocol-id)
        _ (when-not protocol
            (throw (ex-info "Simulation protocol adapter is unavailable"
                            {:reason :simulation-protocol-unavailable
                             :protocol/id protocol-id})))]
    {:manifest execution-manifest
     :manifest-root (:research-execution-manifest/root execution-manifest)
     :starting-basis-root (:checkpoint/starting-basis-root execution-manifest)
     :resume-inputs-root resume-inputs-root
     :dependencies dependencies
     :protocol protocol}))

(defn- simulation-resume*
  [{:keys [manifest checkpoint-dir checkpoint-root protocol generation fence-root dependencies json?]}]
  (let [context (simulation-manifest-context manifest dependencies protocol)
        store (content-store/create-store checkpoint-dir)
        loaded (replay/load-execution-world-checkpoint
                store (:protocol context) checkpoint-root)
        _ (when-not (= :available (:checkpoint/status loaded))
            (throw (ex-info "Simulation checkpoint is unavailable or invalid"
                            {:reason :simulation-checkpoint-unavailable
                             :checkpoint/root checkpoint-root
                             :status (:checkpoint/status loaded)})))
        binding (:execution/checkpoint-binding (:checkpoint/artifact loaded))
        lineage (replay/load-execution-world-checkpoint-lineage
                 store (:protocol context) checkpoint-root)
        _ (when-not (and (:valid? lineage)
                         (= (:manifest-root context) (:execution/manifest-root binding))
                         (= (:starting-basis-root context)
                            (:checkpoint/starting-basis-root binding))
                         (= (:dependencies context) (:checkpoint/dependencies binding))
                         (= (:resume-inputs-root context)
                            (:simulation/initial-resume-inputs-root
                             (:checkpoint/artifact loaded))))
            (throw (ex-info "Simulation checkpoint lineage differs from the frozen manifest"
                            {:reason :simulation-checkpoint-binding-invalid
                             :checkpoint/root checkpoint-root})))
        reproduction (replay/reproduce-execution-world-checkpoint
                      (:protocol context) lineage (:checkpoint/artifact loaded))
        _ (when-not (:valid? reproduction)
            (throw (ex-info "Simulation checkpoint state cannot be independently reproduced"
                            {:reason :simulation-checkpoint-reproduction-failed
                             :reproduction reproduction})))
        prior-head (replay/load-simulation-recovery-head store checkpoint-root)
        _ (when (= :unavailable (:recovery/head-status prior-head))
            (throw (ex-info "Prior simulation recovery evidence is unavailable"
                            {:reason :simulation-recovery/head-invalid
                             :checkpoint/root checkpoint-root})))
        prior-reproduction (when (= :available (:recovery/head-status prior-head))
                             (replay/reproduce-simulation-recovery-receipt
                              (:protocol context) store lineage (:checkpoint/artifact loaded)
                              (get-in prior-head
                                      [:recovery/head :execution/recovery-receipt-root])))
        _ (when (and prior-reproduction (not (:valid? prior-reproduction)))
            (throw (ex-info "Prior simulation recovery evidence cannot be independently reproduced"
                            {:reason :simulation-recovery/prior-reproduction-failed
                             :reproduction prior-reproduction})))
        authority-store (result-store/filesystem-store checkpoint-dir)
        authority (cond
                    (and (nil? generation) (nil? fence-root))
                    (:authority (result-store/claim-next-authority!
                                 authority-store
                                 (inc (:checkpoint/generation binding))))

                    (and generation fence-root)
                    (do (result-store/claim-authority!
                         authority-store {:generation generation :fence-root fence-root})
                        {:checkpoint/generation generation :checkpoint/fence-root fence-root})

                    :else
                    (throw (ex-info "Simulation recovery generation and fence root must be supplied together"
                                    {:reason :incomplete-execution-authority})))
        recovered (replay/resume-from-execution-world-checkpoint
                   {:protocol (:protocol context)
                    :checkpoint (:checkpoint/artifact loaded)
                    :checkpoint-lineage lineage
                    :execution-checkpoint-root checkpoint-root
                    :execution-manifest-root (:manifest-root context)
                    :expected-resume-inputs-root (:resume-inputs-root context)
                    :starting-basis-root (:starting-basis-root context)
                    :dependencies (:dependencies context)
                    :recovery-authority {:generation (:checkpoint/generation authority)
                                         :fence-root (:checkpoint/fence-root authority)}
                    :recovery-authority-guard
                    #(result-store/with-claimed-authority
                       authority-store
                       {:generation (:checkpoint/generation authority)
                        :fence-root (:checkpoint/fence-root authority)}
                       %)
                    :recovery-store store})
        _ (result-store/claim-authority!
           authority-store {:generation (:checkpoint/generation authority)
                            :fence-root (:checkpoint/fence-root authority)})
        final-world (or (:world recovered) (:last-valid-world recovered))
        report {:valid? (and (not= :invalid (:outcome recovered))
                             (:recovery/receipt-durable? recovered))
                :simulation/outcome (:outcome recovered)
                :simulation/halt-reason (:halt-reason recovered)
                :execution/checkpoint-root checkpoint-root
                :simulation/recovery-status (:recovery/status recovered)
                :simulation/recovery-reproduction (:recovery/reproduction recovered)
                :execution/recovery-receipt-root (:recovery/receipt-root recovered)
                :execution/recovery-receipt-durable? (:recovery/receipt-durable? recovered)
                :simulation/final-world-root (when final-world
                                               (replay/world-state-root
                                                (:protocol context) final-world))
                :simulation/events-processed (:events-processed recovered)
                :simulation/metrics (:metrics recovered)}]
    (result report json?)))

(defn- simulation-recovery-verify*
  [{:keys [manifest checkpoint-dir checkpoint-root recovery-receipt-root protocol
           generation fence-root dependencies json?]}]
  (let [context (simulation-manifest-context manifest dependencies protocol)
        store (content-store/create-store checkpoint-dir)
        head (when (or (nil? recovery-receipt-root)
                       (= "latest" recovery-receipt-root))
               (replay/load-simulation-recovery-head store checkpoint-root))
        _ (when (and head (not= :available (:recovery/head-status head)))
            (throw (ex-info "Latest simulation recovery evidence is unavailable"
                            {:reason :simulation-recovery/head-unavailable
                             :checkpoint/root checkpoint-root
                             :head/status (:recovery/head-status head)})))
        recovery-receipt-root (or (get-in head
                                          [:recovery/head :execution/recovery-receipt-root])
                                  recovery-receipt-root)
        loaded (replay/load-execution-world-checkpoint
                store (:protocol context) checkpoint-root)
        _ (when-not (= :available (:checkpoint/status loaded))
            (throw (ex-info "Simulation checkpoint is unavailable or invalid"
                            {:reason :simulation-checkpoint-unavailable
                             :checkpoint/root checkpoint-root})))
        lineage (replay/load-execution-world-checkpoint-lineage
                 store (:protocol context) checkpoint-root)
        checkpoint (:checkpoint/artifact loaded)
        binding (:execution/checkpoint-binding checkpoint)
        receipt-loaded (replay/load-simulation-recovery-receipt
                        store checkpoint-root recovery-receipt-root)
        receipt (:recovery/receipt receipt-loaded)
        generation (or generation (:recovery/generation receipt))
        fence-root (or fence-root (:recovery/fence-root receipt))
        _ (when-not (and (= (:manifest-root context) (:execution/manifest-root binding))
                         (= (:starting-basis-root context)
                            (:checkpoint/starting-basis-root binding))
                         (= (:dependencies context) (:checkpoint/dependencies binding))
                         (= (:resume-inputs-root context)
                            (:simulation/initial-resume-inputs-root checkpoint))
                         (= :available (:recovery/receipt-status receipt-loaded))
                         (= (:execution/manifest-root binding)
                            (:execution/manifest-root receipt))
                         (= (:execution/checkpoint-binding-root binding)
                            (:execution/checkpoint-binding-root receipt))
                         (= (:checkpoint/dependencies binding)
                            (:recovery/semantic-dependencies receipt))
                         (= generation (:recovery/generation receipt))
                         (= fence-root (:recovery/fence-root receipt))
                         (>= generation (:checkpoint/generation binding))
                         (or (> generation (:checkpoint/generation binding))
                             (= fence-root (:checkpoint/fence-root binding))))
            (throw (ex-info "Simulation checkpoint or recovery receipt differs from the frozen manifest and authority"
                            {:reason :simulation-recovery-binding-mismatch
                             :checkpoint/root checkpoint-root})))
        reproduced (replay/reproduce-simulation-recovery-receipt
                    (:protocol context) store lineage checkpoint recovery-receipt-root)]
    (result {:valid? (:valid? reproduced)
             :execution/checkpoint-root checkpoint-root
             :execution/recovery-receipt-root recovery-receipt-root
             :simulation/recovery-reproduction reproduced}
            json?)))

(defn- simulation-recover*
  [{:keys [manifest checkpoint-dir checkpoint-root protocol generation fence-root
           dependencies json?]}]
  (let [context (simulation-manifest-context manifest dependencies protocol)
        store (content-store/create-store checkpoint-dir)
        loaded (replay/load-execution-world-checkpoint
                store (:protocol context) checkpoint-root)
        _ (when-not (= :available (:checkpoint/status loaded))
            (throw (ex-info "Simulation checkpoint is unavailable or invalid"
                            {:reason :simulation-checkpoint-unavailable
                             :checkpoint/root checkpoint-root})))
        checkpoint (:checkpoint/artifact loaded)
        lineage (replay/load-execution-world-checkpoint-lineage
                 store (:protocol context) checkpoint-root)
        binding (:execution/checkpoint-binding checkpoint)
        _ (when-not (and (:valid? lineage)
                         (= (:manifest-root context) (:execution/manifest-root binding))
                         (= (:starting-basis-root context)
                            (:checkpoint/starting-basis-root binding))
                         (= (:dependencies context) (:checkpoint/dependencies binding))
                         (= (:resume-inputs-root context)
                            (:simulation/initial-resume-inputs-root checkpoint)))
            (throw (ex-info "Simulation checkpoint differs from its frozen manifest"
                            {:reason :simulation-checkpoint-binding-invalid
                             :checkpoint/root checkpoint-root})))
        checkpoint-reproduction (replay/reproduce-execution-world-checkpoint
                                 (:protocol context) lineage checkpoint)
        _ (when-not (:valid? checkpoint-reproduction)
            (throw (ex-info "Simulation checkpoint cannot be independently reproduced"
                            {:reason :simulation-checkpoint-reproduction-failed
                             :reproduction checkpoint-reproduction})))
        head (replay/load-simulation-recovery-head store checkpoint-root)
        _ (when (= :unavailable (:recovery/head-status head))
            (throw (ex-info "Simulation recovery head is unavailable"
                            {:reason :simulation-recovery/head-invalid
                             :checkpoint/root checkpoint-root})))
        receipt-root (get-in head [:recovery/head :execution/recovery-receipt-root])
        receipt (when receipt-root (:recovery/receipt head))
        receipt-binding-valid? (or (nil? receipt)
                                   (and (= (:execution/manifest-root binding)
                                           (:execution/manifest-root receipt))
                                        (= (:execution/checkpoint-binding-root binding)
                                           (:execution/checkpoint-binding-root receipt))
                                        (= (:checkpoint/dependencies binding)
                                           (:recovery/semantic-dependencies receipt))))
        receipt-authority-compatible? (or (nil? receipt)
                                          (and (>= (:recovery/generation receipt)
                                                   (:checkpoint/generation binding))
                                               (or (> (:recovery/generation receipt)
                                                      (:checkpoint/generation binding))
                                                   (= (:recovery/fence-root receipt)
                                                      (:checkpoint/fence-root binding)))))
        authority-valid? (or (nil? receipt)
                             (and receipt-authority-compatible?
                                  (or (nil? generation)
                                      (= generation (:recovery/generation receipt)))
                                  (or (nil? fence-root)
                                      (= fence-root (:recovery/fence-root receipt)))))
        _ (when-not (and receipt-binding-valid? authority-valid?)
            (throw (ex-info "Retained simulation receipt differs from the frozen binding or requested authority"
                            {:reason (if receipt-binding-valid?
                                       :simulation-recovery/authority-mismatch
                                       :simulation-recovery/binding-mismatch)
                             :receipt/root receipt-root})))
        receipt-reproduction (when receipt-root
                               (replay/reproduce-simulation-recovery-receipt
                                (:protocol context) store lineage checkpoint receipt-root))
        _ (when (and receipt-root (not (:valid? receipt-reproduction)))
            (throw (ex-info "Retained simulation progress cannot be independently reproduced"
                            {:reason :simulation-recovery/reproduction-failed
                             :reproduction receipt-reproduction})))
        report {:valid? true
                :checkpoint/profile :simulation
                :execution/checkpoint-root checkpoint-root
                :simulation/checkpoint-reproduction checkpoint-reproduction
                :simulation/recovery-status (if receipt :retained-progress :checkpoint-only)
                :execution/recovery-receipt-root receipt-root
                :execution/recovery-receipt-durable? (boolean receipt-root)
                :recovery/outcome (:recovery/outcome receipt)
                :recovery/generation (:recovery/generation receipt)
                :recovery/fence-root (:recovery/fence-root receipt)
                :recovery/completed-work-count
                (count (:recovery/completed-results receipt))
                :recovery/outstanding-work-count
                (count (:recovery/outstanding-work-roots receipt))
                :simulation/recovery-reproduction receipt-reproduction}]
    (result report json?)))

(defn- store-authority [store generation fence-root]
  (cond
    (and (nil? generation) (nil? fence-root))
    (:authority (result-store/claim-next-authority! store))

    (and generation fence-root)
    (do (result-store/claim-authority! store {:generation generation :fence-root fence-root})
        {:checkpoint/generation generation :checkpoint/fence-root fence-root})

    :else
    (throw (ex-info "Generation and fence root must be supplied together"
                    {:reason :incomplete-execution-authority}))))

(defn- emit [report json?]
  (if json?
    (println (json/write-str report
                             {:key-fn (fn [key]
                                        (if (keyword? key)
                                          (if-let [ns (namespace key)]
                                            (str ns "/" (name key))
                                            (name key))
                                          (str key)))
                              :value-fn (fn [_ value]
                                          (if (keyword? value)
                                            (if-let [ns (namespace value)]
                                              (str ns "/" (name value))
                                              (name value))
                                            value))
                              :indent true}))
    (println (pr-str report))))

(defn- result [report json?]
  (emit report json?)
  {:exit-code (if (:valid? report) 0 1)
   :message (if (:valid? report) "checkpoint operation complete" "checkpoint operation failed")})

(defn- failure-result [operation error json?]
  (let [data (when (instance? clojure.lang.ExceptionInfo error)
               (ex-data error))
        fallback-reason (get {:create :checkpoint-create-failed
                              :verify :checkpoint-verification-failed
                              :compare :checkpoint-comparison-failed
                              :recover :execution-recovery-failed
                              :verify-recovery :recovery-verification-failed
                              :resume :execution-resume-failed}
                             operation
                             :checkpoint-operation-failed)]
    (result (cond-> {:valid? false
                     :checkpoint/operation operation
                     :error (.getMessage error)
                     :failure/reason (or (:reason data) fallback-reason)}
              (= operation :compare)
              (assoc :comparison/status :invalid
                     :comparison/outcome :invalid)
              (instance? clojure.lang.ExceptionInfo error)
              (assoc :failure/data data))
            json?)))

(defn- create*
  [{:keys [manifest results starting-basis-root state-root generation fence-root dependencies
           predecessor-root recovery-receipt-root profile out json?]}]
  (let [execution-manifest (read-map manifest)
        manifest-validation (manifest/validate-manifest execution-manifest)
        _ (when-not (:valid? manifest-validation)
            (throw (ex-info "Cannot create a checkpoint for an invalid manifest"
                            manifest-validation)))
        _ (when (and predecessor-root (nil? recovery-receipt-root))
            (throw (ex-info "A successor checkpoint requires --recovery-receipt-root"
                            {:reason :missing-successor-recovery-receipt
                             :predecessor/root predecessor-root})))
        recovery-receipt (when recovery-receipt-root
                           (checkpoint/load-recovery-receipt out recovery-receipt-root))
        predecessor (when predecessor-root
                      (peek (checkpoint/load-lineage out predecessor-root)))
        _ (when (and recovery-receipt
                     (not= predecessor-root (:execution/checkpoint-root recovery-receipt)))
            (throw (ex-info "Recovery receipt names a different checkpoint predecessor"
                            {:reason :recovery-receipt-predecessor-mismatch
                             :predecessor/root predecessor-root
                             :receipt-predecessor/root
                             (:execution/checkpoint-root recovery-receipt)})))
        store (result-store/filesystem-store results)
        dependencies* (read-dependencies dependencies)
        _ (when recovery-receipt
            (let [reproduced (checkpoint/recover
                              predecessor execution-manifest store
                              {:state-root state-root
                               :generation (:recovery/generation recovery-receipt)
                               :fence-root (:recovery/fence-root recovery-receipt)
                               :dependencies dependencies*
                               :result-inventory-root
                               (:recovery/result-inventory-root recovery-receipt)
                               :claim-authority? false})]
              (when-not (= recovery-receipt (:execution/recovery-receipt reproduced))
                (throw (ex-info "Recovery receipt does not reproduce against its retained inventory"
                                {:reason :recovery-receipt-reproduction-mismatch
                                 :recovery-receipt/root recovery-receipt-root})))))
        authority (if recovery-receipt
                    (let [receipt-authority
                          {:generation (:recovery/generation recovery-receipt)
                           :fence-root (:recovery/fence-root recovery-receipt)}]
                      (when (or (and generation (not= generation (:generation receipt-authority)))
                                (and fence-root (not= fence-root (:fence-root receipt-authority)))
                                (not= (boolean generation) (boolean fence-root)))
                        (throw (ex-info "Supplied authority differs from the recovery receipt"
                                        {:reason :recovery-authority-mismatch
                                         :receipt-authority receipt-authority
                                         :generation generation
                                         :fence-root fence-root})))
                      (result-store/claim-authority!
                       store {:generation (:generation receipt-authority)
                              :fence-root (:fence-root receipt-authority)})
                      {:checkpoint/generation (:generation receipt-authority)
                       :checkpoint/fence-root (:fence-root receipt-authority)})
                    (store-authority store generation fence-root))
        rooted (checkpoint/capture execution-manifest store
                                   {:starting-basis-root starting-basis-root
                                    :state-root state-root
                                    :generation (:checkpoint/generation authority)
                                    :fence-root (:checkpoint/fence-root authority)
                                    :dependencies dependencies*
                                    :predecessor-root predecessor-root
                                    :recovery-receipt-root recovery-receipt-root
                                    :profile (some-> profile keyword)})
        persisted (checkpoint/persist! out rooted)]
    (result {:valid? true
             :research-execution-manifest/root
             (:research-execution-manifest/root execution-manifest)
             :research-execution-checkpoint/root
             (:research-execution-checkpoint/root rooted)
             :checkpoint/ref (:checkpoint/ref persisted)
             :checkpoint/work (count (:checkpoint/work rooted))}
            json?)))

(def ^:private simulation-checkpoint-input-keys
  #{:world :agents :protocol-params :scenario-id :events :trace :metrics :options})

(defn- create-simulation*
  [{:keys [manifest simulation-inputs out protocol dependencies generation fence-root json?]}]
  (when-not (every? string? [manifest simulation-inputs out protocol dependencies])
    (throw (ex-info "Simulation checkpoint creation requires manifest, simulation inputs, output store, protocol, and dependency file"
                    {:reason :missing-simulation-checkpoint-input})))
  (let [context (simulation-manifest-context manifest dependencies protocol)
        supplied (read-map simulation-inputs)
        _ (when-not (= simulation-checkpoint-input-keys (set (keys supplied)))
            (throw (ex-info "Simulation checkpoint input must contain exactly the replay continuation fields"
                            {:reason :invalid-simulation-checkpoint-input
                             :expected-keys simulation-checkpoint-input-keys
                             :actual-keys (set (keys supplied))})))
        checkpoint-input (assoc supplied
                                :protocol (:protocol context)
                                :manifest-root (:manifest-root context)
                                :starting-basis-root (:starting-basis-root context)
                                :dependencies (:dependencies context))
        resume-inputs (select-keys supplied
                                   [:agents :protocol-params :scenario-id :events :trace :metrics :options])
        actual-resume-root (replay/simulation-resume-inputs-root resume-inputs)
        _ (when-not (= (:resume-inputs-root context) actual-resume-root)
            (throw (ex-info "Simulation checkpoint continuation differs from the frozen manifest"
                            {:reason :simulation-manifest-binding-mismatch
                             :expected-resume-inputs-root (:resume-inputs-root context)
                             :actual-resume-inputs-root actual-resume-root})))
        authority-store (result-store/filesystem-store out)
        authority (store-authority authority-store generation fence-root)
        checkpoint-input (assoc checkpoint-input
                                :generation (:checkpoint/generation authority)
                                :fence-root (:checkpoint/fence-root authority))
        content-store (content-store/create-store out)
        persisted (replay/persist-execution-world-checkpoint! content-store checkpoint-input)
        artifact (:checkpoint/artifact persisted)
        _ (when-not (and (= :created (:status persisted))
                         (:crash-durable? persisted))
            (when-not (and (= :exists (:status persisted))
                           (:crash-durable? persisted))
              (throw (ex-info "Simulation checkpoint was not durably installed"
                              {:reason :simulation-checkpoint-not-durable
                               :status (:status persisted)
                               :crash-durable? (:crash-durable? persisted)}))))]
    (result {:valid? true
             :checkpoint/profile :simulation
             :simulation/execution-world-checkpoint-root
             (:simulation/execution-world-checkpoint-root artifact)
             :simulation/initial-resume-inputs-root actual-resume-root
             :checkpoint/generation (:checkpoint/generation authority)
             :checkpoint/fence-root (:checkpoint/fence-root authority)
             :checkpoint/status (:status persisted)
             :checkpoint/crash-durable? (:crash-durable? persisted)}
            json?)))

(defn create [options]
  (try
    (case (profile-name (:checkpoint-profile options))
      "simulation" (create-simulation* options)
      "research" (do
                   (when-not (every? string? (map options [:manifest :results :out]))
                     (throw (ex-info "Research checkpoint creation requires manifest, results, and output directories"
                                     {:reason :missing-research-checkpoint-input})))
                   (create* options))
      (throw (ex-info "Unsupported checkpoint creation profile"
                      {:reason :unsupported-checkpoint-profile
                       :checkpoint/profile (:checkpoint-profile options)})))
    (catch Exception error
      (failure-result :create error (:json? options)))))

(defn- verify*
  [{:keys [checkpoint-dir checkpoint-root json?]}]
  (let [lineage (checkpoint/load-lineage checkpoint-dir checkpoint-root)
        latest (peek lineage)]
    (result {:valid? true
             :research-execution-checkpoint/root
             (:research-execution-checkpoint/root latest)
             :checkpoint/lineage-roots
             (mapv :research-execution-checkpoint/root lineage)
             :checkpoint/profile (:checkpoint/profile latest)}
            json?)))

(defn- verify-simulation*
  [{:keys [checkpoint-dir checkpoint-root protocol json?]}]
  (let [store (content-store/create-store checkpoint-dir)
        adapter (protocol-registry/get-protocol protocol)
        _ (when-not adapter
            (throw (ex-info "Simulation protocol adapter is unavailable"
                            {:reason :simulation-protocol-unavailable
                             :protocol/id protocol})))
        lineage (replay/load-execution-world-checkpoint-lineage
                 store adapter checkpoint-root)
        _ (when-not (:valid? lineage)
            (throw (ex-info "Simulation checkpoint lineage is invalid"
                            {:reason :simulation-checkpoint-lineage-invalid
                             :lineage lineage})))
        latest (peek (:checkpoint/artifacts lineage))]
    (result {:valid? true
             :simulation/execution-world-checkpoint-root checkpoint-root
             :checkpoint/lineage-roots (:checkpoint/lineage-roots lineage)
             :simulation/protocol-id (:simulation/protocol-id latest)}
            json?)))

(defn- verify-benchmark*
  [{:keys [checkpoint-dir checkpoint-root json?]}]
  (let [lineage (benchmark-checkpoint/load-lineage checkpoint-dir checkpoint-root)
        latest (peek lineage)]
    (result {:valid? true
             :benchmark/execution-checkpoint-root
             (:benchmark/execution-checkpoint-root latest)
             :benchmark/run-id (:benchmark/run-id latest)
             :checkpoint/lineage-roots
             (mapv :benchmark/execution-checkpoint-root lineage)
             :checkpoint/profile :benchmark}
            json?)))

(defn verify [options]
  (try
    (case (profile-name (:checkpoint-profile options))
      "research" (verify* options)
      "benchmark" (verify-benchmark* options)
      "simulation" (verify-simulation* options)
      (throw (ex-info "Unsupported checkpoint verification profile"
                      {:reason :unsupported-checkpoint-profile
                       :checkpoint/profile (:checkpoint-profile options)})))
    (catch Exception error
      (failure-result :verify error (:json? options)))))

(defn- compare-checkpoints*
  [{:keys [checkpoint-dir baseline-root candidate-root checkpoint-profile protocol json?]}]
  (let [profile (cond
                  (keyword? checkpoint-profile) (name checkpoint-profile)
                  (string? checkpoint-profile) checkpoint-profile
                  (nil? checkpoint-profile) "research"
                  :else nil)
        report (case profile
                 "research" (checkpoint/compare-checkpoints
                             checkpoint-dir baseline-root candidate-root)
                 "benchmark" (benchmark-checkpoint/compare-checkpoints
                              checkpoint-dir baseline-root candidate-root)
                 "simulation" (let [adapter (protocol-registry/get-protocol protocol)
                                    _ (when-not adapter
                                        (throw (ex-info "Simulation protocol adapter is unavailable"
                                                        {:reason :simulation-protocol-unavailable
                                                         :protocol/id protocol})))
                                    store (content-store/create-store checkpoint-dir)]
                                (replay/compare-simulation-checkpoints
                                 adapter store baseline-root candidate-root))
                 (throw (ex-info "Unsupported checkpoint comparison profile"
                                 {:reason :unsupported-checkpoint-profile
                                  :checkpoint/profile checkpoint-profile})))]
    (result (assoc report :valid? (contains? #{:comparable :incompatible}
                                             (:comparison/status report)))
            json?)))

(defn compare-checkpoints [options]
  (try
    (compare-checkpoints* options)
    (catch Exception error
      (failure-result :compare error (:json? options)))))

(defn recover
  [{:keys [manifest results checkpoint-dir checkpoint-root state-root generation fence-root
           dependencies checkpoint-profile] :as options}]
  (if (= "simulation" (profile-name checkpoint-profile))
    (try
      (simulation-recover* options)
      (catch Exception error
        (failure-result :recover error (:json? options))))
    (try
      (when-not (and (string? results) (string? checkpoint-dir))
        (throw (ex-info "Research recovery requires result and checkpoint directories"
                        {:reason :missing-research-recovery-storage})))
      (let [execution-manifest (read-map manifest)
            store (result-store/filesystem-store results)
            artifact (peek (checkpoint/load-lineage checkpoint-dir checkpoint-root))
            recovered (checkpoint/recover artifact execution-manifest store
                                          {:generation generation
                                           :state-root state-root
                                           :fence-root fence-root
                                           :dependencies (read-dependencies dependencies)})
            evidence (checkpoint/persist-recovery-receipt!
                      checkpoint-dir (:execution/recovery-receipt recovered))]
        (result (-> recovered
                    (dissoc :result-store)
                    (assoc :recovery-evidence/persisted evidence)
                    (assoc :valid? true))
                (:json? options)))
      (catch Exception error
        (failure-result :recover error (:json? options))))))

(defn- verify-benchmark-recovery*
  [{:keys [results checkpoint-dir checkpoint-root recovery-receipt-root fixed-chunk-set json?]}]
  (when-not (every? string? [results checkpoint-dir checkpoint-root
                             recovery-receipt-root fixed-chunk-set])
    (throw (ex-info "Benchmark recovery verification requires result storage, checkpoint root, receipt root, and fixed chunk set"
                    {:reason :missing-benchmark-recovery-inputs})))
  (let [receipt (benchmark-checkpoint/load-recovery-receipt
                 checkpoint-dir recovery-receipt-root)
        lineage (benchmark-checkpoint/load-lineage checkpoint-dir checkpoint-root)
        successor (peek lineage)
        predecessor (when (> (count lineage) 1) (nth lineage (- (count lineage) 2)))
        reproduced (when predecessor
                     (benchmark-checkpoint/recovery-receipt predecessor successor))
        _ (when-not (and predecessor
                         (= recovery-receipt-root
                            (:benchmark/recovery-receipt-root successor))
                         (= recovery-receipt-root
                            (:execution/recovery-receipt-root receipt))
                         (= reproduced receipt))
            (throw (ex-info "Benchmark recovery receipt does not reproduce from its retained checkpoint lineage"
                            {:reason :benchmark-recovery-receipt-mismatch
                             :checkpoint/root checkpoint-root
                             :recovery-receipt/root recovery-receipt-root})))
        retained-results (benchmark-checkpoint/verify-retained-results!
                          successor
                          (benchmark-result-store/filesystem-store results)
                          (read-map fixed-chunk-set))]
    (result {:valid? true
             :checkpoint/profile :benchmark
             :benchmark/execution-checkpoint-root checkpoint-root
             :benchmark/run-id (:benchmark/run-id successor)
             :checkpoint/lineage-roots
             (mapv :benchmark/execution-checkpoint-root lineage)
             :execution/recovery-receipt-root recovery-receipt-root
             :recovery/receipt-matches-reproduction? true
             :recovery/outcome (:recovery/outcome receipt)
             :recovery/generation (:recovery/generation receipt)
             :recovery/fence-root (:recovery/fence-root receipt)
             :recovery/completed-results (:recovery/completed-results receipt)
             :recovery/rejected-results (:recovery/rejected-results receipt)
             :recovery/outstanding-work-roots (:recovery/outstanding-work-roots receipt)
             :recovery/reexecuted-work-roots (:recovery/reexecuted-work-roots receipt)
             :retained-results retained-results}
            json?)))

(defn verify-recovery
  [{:keys [manifest results checkpoint-dir recovery-receipt-root state-root generation fence-root
           dependencies checkpoint-profile json?] :as options}]
  (if (= "simulation" (profile-name checkpoint-profile))
    (try
      (simulation-recovery-verify* options)
      (catch Exception error
        (failure-result :verify-recovery error json?)))
    (if (= "benchmark" (profile-name checkpoint-profile))
      (try
        (verify-benchmark-recovery* options)
        (catch Exception error
          (failure-result :verify-recovery error json?)))
      (try
        (when-not (and (string? results) (string? checkpoint-dir))
          (throw (ex-info "Research recovery verification requires result and checkpoint directories"
                          {:reason :missing-research-recovery-storage})))
        (when-not (and (string? recovery-receipt-root)
                       (integer? generation)
                       (string? fence-root))
          (throw (ex-info "Research recovery verification requires an explicit receipt root, generation, and fence root"
                          {:reason :missing-research-recovery-authority})))
        (let [execution-manifest (read-map manifest)
              expected (checkpoint/load-recovery-receipt checkpoint-dir recovery-receipt-root)
              store (if (:recovery/result-inventory-root expected)
                      (result-store/filesystem-store results {:load-results? false})
                      (result-store/filesystem-store results))
              artifact (peek (checkpoint/load-lineage
                              checkpoint-dir (:execution/checkpoint-root expected)))
              recovered (checkpoint/recover artifact execution-manifest store
                                            {:generation generation
                                             :state-root state-root
                                             :fence-root fence-root
                                             :dependencies (read-dependencies dependencies)
                                             :result-inventory-root
                                             (:recovery/result-inventory-root expected)
                                             :claim-authority? false})
              actual (:execution/recovery-receipt recovered)
              report {:valid? (= expected actual)
                      :execution/recovery-receipt-root recovery-receipt-root
                      :receipt-matches-reproduction? (= expected actual)
                      :reproduced-outcome (:recovery/outcome actual)
                      :checkpoint/root (:execution/checkpoint-root expected)
                      :recovery/result-inventory-root (:recovery/result-inventory-root actual)
                      :recovery/completed-results (:recovery/completed-results actual)
                      :recovery/rejected-results (:recovery/rejected-results actual)
                      :recovery/outstanding-work-roots (:recovery/outstanding-work-roots actual)
                      :recovery/conflicting-work-roots (:recovery/conflicting-work-roots actual)}]
          (result report json?))
        (catch Exception error
          (failure-result :verify-recovery error json?))))))

(defn resume
  [{:keys [manifest results checkpoint-dir checkpoint-root scope state-root generation fence-root
           dependencies executor max-concurrency profile checkpoint-profile json?] :as options}]
  (if (= "simulation" (profile-name checkpoint-profile))
    (try
      (simulation-resume* options)
      (catch Exception error
        (failure-result :resume error json?)))
    (try
      (when-not (and (string? scope) (string? results))
        (throw (ex-info "Research resume requires a scope and result-store directory"
                        {:reason :missing-research-resume-input})))
      (let [execution-manifest (read-map manifest)
            execution-scope (read-map scope)
            resumed (checkpoint/resume-persisted!
                     results checkpoint-dir checkpoint-root execution-manifest execution-scope
                     {:generation generation
                      :state-root state-root
                      :fence-root fence-root
                      :dependencies (read-dependencies dependencies)}
                     {:executor-kind (some-> executor keyword)
                      :executor-options (cond-> {}
                                          max-concurrency (assoc :max-concurrency max-concurrency))
                      :profile (some-> profile keyword)})
            report (:execution/report resumed)
            projection (:checkpoint/projection resumed)
            failed-work-roots (->> (:execution/entries report)
                                   (filter #(= :failed (:execution/status %)))
                                   (map :research-execution-cell/root))
            incomplete-work-roots (->> (concat failed-work-roots
                                               (:checkpoint/outstanding-cell-roots projection)
                                               (:checkpoint/conflicting-cell-roots projection))
                                       distinct
                                       sort
                                       vec)]
        (result {:valid? (empty? incomplete-work-roots)
                 :execution/outcome (:execution/outcome resumed)
                 :execution/incomplete-work-roots incomplete-work-roots
                 :execution/report report
                 :checkpoint/projection projection
                 :research-execution-checkpoint/root
                 (:research-execution-checkpoint/root (:checkpoint/successor resumed))
                 :checkpoint/ref (get-in resumed [:checkpoint/persisted :checkpoint/ref])
                 :recovery-evidence/persisted (:recovery-evidence/persisted resumed)}
                json?))
      (catch clojure.lang.ExceptionInfo error
        (let [data (ex-data error)]
          (if-let [evidence (:recovery-evidence data)]
            (result {:valid? false
                     :error (.getMessage error)
                     :reason (:reason data)
                     :recovery-receipt-root (:recovery-receipt-root data)
                     :recovery-evidence/persisted evidence}
                    json?)
            (failure-result :resume error json?))))
      (catch Exception error
        (failure-result :resume error json?)))))
