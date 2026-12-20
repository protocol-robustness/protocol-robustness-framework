(ns resolver-sim.scenario.simulate
  "Thin simulation entry point over `contract-model.replay`.

   `simulate` runs one scenario through one `SimulationAdapter` and reports two
   separate facts that must never be collapsed:

   :execution      what happened when the events ran (completed, halted, error)
   :qualification  whether the run may be used as evidence for the checks the
                   scenario or adapter declared

   Qualification is :not-evaluated, never :qualified, when no check is declared.
   A completed run with nothing to check proves nothing.

   Strictness is the replay kernel's, unchanged: expected errors are enforced,
   invariant statuses fail closed, and a declared check needs positive
   evidence. This namespace adds no way to relax them. Replay options that
   disable checking (`:flags`) make the run exploratory, which never qualifies.

   No parallel simulation interface or registry: the adapter is an ordinary
   `protocols.protocol/SimulationAdapter`, optionally with `InvariantCatalog`."
  (:require [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.protocols.protocol :as proto]
            [resolver-sim.scenario.expectations :as expectations]))

(def result-schema "prf/simulation-result.v1")

(defn- requirement-id [requirement]
  (let [id (if (map? requirement)
             (or (:invariant requirement) (:id requirement))
             requirement)]
    (if (keyword? id) id (keyword (str id)))))

(defn declared-checks
  "The checks a run is accountable for: those the scenario requires under
   [:expectations :invariants], plus every id the adapter declares through
   InvariantCatalog. Scenario requirement entries are kept as written so a
   requirement's options survive; catalog ids already named are not repeated."
  [adapter scenario]
  (let [required (vec (get-in scenario [:expectations :invariants]))
        named (into #{} (map requirement-id) required)
        catalog (when (satisfies? proto/InvariantCatalog adapter)
                  (sort (proto/invariant-ids adapter)))]
    (into required (remove named) catalog)))

(defn- execution-summary [scenario result persistence]
  (let [halt-reason (:halt-reason result)
        ;; :expected-error-mismatch is reported after every event ran; it is a
        ;; qualification matter, not a halt.
        halted? (and (some? halt-reason) (not= :expected-error-mismatch halt-reason))]
    {:status (if halted? :halted :completed)
     ;; What evidence this run carries. `simulate` registers commitments in
     ;; memory and attests nothing; an attested, persisted record comes from
     ;; replay-with-protocol.
     :evidence {:persistence persistence :attestation :unattested}
     :outcome (:outcome result)
     :halt-reason halt-reason
     :events-processed (:events-processed result 0)
     :events-total (count (:events scenario))
     :rejected (into []
                     (comp (filter #(= :rejected (:result %)))
                           (map #(select-keys % [:seq :action :error])))
                     (:trace result))}))

(defn- qualification-summary [adapter scenario execution result]
  (let [checks (declared-checks adapter scenario)
        replay-qualification (:qualification result)]
    (if (empty? checks)
      {:status :not-evaluated
       :reasons [:no-checks-declared]
       :checks {}
       :replay-qualification replay-qualification}
      (let [evaluated (expectations/evaluate-invariants result checks)
            replay-ok? (true? (:qualifies? replay-qualification))
            qualified? (and replay-ok? (:ok? evaluated)
                            (not= :halted (:status execution)))]
        {:status (if qualified? :qualified :not-qualified)
         :reasons (cond-> (vec (:reasons replay-qualification))
                    (= :halted (:status execution)) (conj :execution-halted)
                    (not (:ok? evaluated)) (conj :declared-checks-not-passed))
         :checks (:statuses evaluated)
         :replay-qualification replay-qualification}))))

(defn- project [adapter world]
  (when (some? world)
    (let [projection (proto/project-state adapter world :public-world)]
      (when-not (and (map? projection)
                     (= :unsupported-projection (:error projection)))
        projection))))

(defn- state-entry
  "A completed run reports :final-state. A halted run has no final world: it
   reports :last-valid-state, the state before the halting step, under a
   different key so the two cannot be mistaken for each other."
  [adapter execution result]
  (if (= :halted (:status execution))
    (when-let [state (project adapter (:last-valid-world result))]
      [:last-valid-state state])
    (when-let [state (project adapter (:world result))]
      [:final-state state])))

(defn simulate
  "Run `scenario` through `adapter` and report execution and qualification
   separately.

   `opts` is passed to `replay/replay-events` (:run-id, :flags, ...).

   Returns {:simulation/schema :protocol :scenario-id
            :execution      {:status :completed|:halted|:error ...}
            :qualification  {:status :qualified|:not-qualified|:not-evaluated
                             :reasons [...] :checks {id status}}
            :final-state    adapter :public-world projection of a completed
                            run, when the adapter supports one
            :last-valid-state  the same projection of the state before the
                            halting step, for a halted run
            :replay-result  the full replay result (absent on :error)}

   An exception from the adapter or replay is reported as execution :error and
   qualification :not-evaluated. It is never thrown to the caller."
  ([adapter scenario] (simulate adapter scenario {}))
  ([adapter scenario opts]
   (let [opts (update opts :flags #(merge {:evidence-persistence :memory} %))
         persistence (get-in opts [:flags :evidence-persistence])
         base {:simulation/schema result-schema
               :protocol (proto/protocol-id adapter)
               :scenario-id (:scenario-id scenario)}
         outcome (try
                   {:result (replay/replay-events adapter scenario opts)}
                   (catch Exception e
                     {:error {:message (ex-message e) :data (ex-data e)}}))]
     (if-let [error (:error outcome)]
       (assoc base
              :execution {:status :error :error error}
              :qualification {:status :not-evaluated
                              :reasons [:execution-error]
                              :checks {}})
       (let [result (:result outcome)
             execution (execution-summary scenario result persistence)
             [state-key state] (state-entry adapter execution result)]
         (cond-> (assoc base
                        :execution execution
                        :qualification (qualification-summary adapter scenario execution result)
                        :replay-result result)
           state (assoc state-key state)))))))
