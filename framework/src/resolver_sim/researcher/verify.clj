(ns resolver-sim.researcher.verify
  "Repository verification (spec 10): a pure, deterministic function of
   repository content that produces a rooted verification report.

   Verification depends only on repository content. It never reads a gate
   decision as an input to its checks, and it does not evaluate publication
   decisions: the publication-history check reads recorded decisions as data.
   The report is consumed by a separate publication evaluation, which is
   not referenced from this namespace.

   Checks, in fixed order:
     1 :policy-set          floor violations and the policy-set root pin
     2 :manifest            research manifest (manifest namespace) and its pin
     3 :pins                every pin present; policy-set and manifest roots match
     4 :relations           relation and lineage integrity under the supersession policy
     5 :artifact-replay     replay of every non-draft artifact; roots and qualification
     6 :checkpoints         checkpoint signatures, chains and observed conflicts
     7 :relationships       declared relationships
     8 :publication-history each recorded publication cites a permitting decision
                            and a report that existed

   The report is `researcher-verification-report.v1` and is not a
   qualification of the research: it states what was checked and the result."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.researcher.checkpoint :as checkpoint]
            [resolver-sim.researcher.evidence :as evidence]
            [resolver-sim.researcher.manifest :as manifest]
            [resolver-sim.researcher.policy-set :as policy-set]
            [resolver-sim.researcher.relations :as relations]
            [resolver-sim.researcher.roots :as roots]))

(def report-schema "researcher-verification-report.v1")

(def ^:private pin-keys [:simulator :protocol-profile :policy-set-root :manifest-root])

(defn- check [id scope errors]
  {:check id :scope (vec scope) :result (if (empty? errors) :passed :failed)
   :errors (vec errors)})

(defn- check-policy-set [{:keys [policy-set pins]}]
  (let [root (policy-set/policy-set-root policy-set)]
    (check :policy-set [root]
           (concat
            (for [v (policy-set/floor-violations policy-set)]
              {:error :policy-below-floor :violation v})
            (when (not= (:policy-set-root pins) root)
              [{:error :policy-set-root-pin-mismatch
                :expected root :actual (:policy-set-root pins)}])))))

(defn- check-manifest [{:keys [manifest policy-set pins]}]
  (let [result (manifest/verify-manifest manifest policy-set)
        scope [(:manifest/root manifest)]]
    (check :manifest scope
           (concat
            (:errors result)
            (when (not= (:manifest-root pins) (:manifest/root manifest))
              [{:error :manifest-root-pin-mismatch
                :expected (:manifest/root manifest) :actual (:manifest-root pins)}])))))

(defn- check-pins [{:keys [pins]}]
  (let [missing (for [k pin-keys :when (nil? (get pins k))]
                  {:error :pin-unresolved :pin k})]
    (check :pins []
           (concat missing))))

(defn- check-relations [{:keys [records policy-set]}]
  (let [result (relations/check-relations records (:supersession-policy policy-set))]
    (check :relations (map :artifact/root (:artifacts records)) (:errors result))))

(defn- check-artifact [adapters artifact]
  (let [root (:artifact/root artifact)
        recorded (:artifact/run-summary artifact)
        fresh (evidence/replay artifact adapters)
        scenario-root (evidence/scenario-root (:artifact/scenario artifact))]
    (cond-> []
      (nil? fresh)
      (conj {:error :adapter-unregistered :artifact root
             :adapter-id (:artifact/adapter-id artifact)})

      (and fresh (not= (evidence/summary-root recorded) (evidence/summary-root fresh)))
      (conj {:error :summary-replay-mismatch :artifact root})

      (not= root (evidence/artifact-root scenario-root recorded))
      (conj {:error :artifact-root-mismatch :artifact root})

      (and (not= :completed (:execution-status recorded))
           (= :qualified (:qualification recorded)))
      (conj {:error :halted-run-qualified :artifact root})

      (and fresh (not= :qualified (:qualification fresh))
           (= :qualified (:qualification recorded)))
      (conj {:error :qualification-not-reproduced :artifact root})

      (and fresh (not= :completed (:execution-status fresh))
           (= :qualified (:qualification fresh)))
      (conj {:error :halted-replay-qualified :artifact root}))))

(defn- check-artifact-replay [{:keys [artifacts adapters]}]
  (let [replayable (remove #(= :draft (:artifact/state %)) artifacts)]
    (check :artifact-replay (map :artifact/root replayable)
           (mapcat #(check-artifact adapters %) replayable))))

(defn- report-field
  "A checkpoint field in canonical-safe form for the report. Strings are kept;
   anything else (possible only in a malformed checkpoint) is its printed form,
   so that a malformed checkpoint cannot make the report unhashable."
  [v]
  (if (string? v) v (pr-str v)))

(defn- check-checkpoints [{:keys [checkpoints]}]
  (let [by-identity (group-by :repository/identity checkpoints)
        ;; sorted by printed form: identities of malformed checkpoints may not be comparable
        chain-errors (for [[identity cps] (sort-by (comp pr-str key) by-identity)
                           :let [r (checkpoint/verify-chain cps)]
                           :when (not (:ok? r))]
                       {:error :checkpoint-chain-invalid :identity (report-field identity)
                        :errors (vec (distinct (concat (:errors r)
                                                       (mapcat :errors (:invalid r)))))})
        {:keys [conflicts]} (checkpoint/detect-conflicts checkpoints)
        conflict-errors (for [c conflicts] (assoc c :error :observed-conflict))]
    (check :checkpoints (map (comp report-field :checkpoint/root) checkpoints)
           (concat (when (empty? checkpoints) [{:error :no-checkpoints}])
                   chain-errors conflict-errors))))

(defn- check-relationships [{:keys [relationships]}]
  (check :relationships []
         (when-not (true? (:declared? relationships))
           [{:error :relationships-undeclared}])))

(defn- publication-errors
  "Errors for one recorded publication. The record must recompute its own
   root, cite a stored gate decision whose content and key agree and which
   permitted this artifact and state, and cite a report that existed and that
   the decision was made over."
  [reports gate-decisions
   {:keys [record/root artifact state report-root decision-root] :as record}]
  (let [decision (get gate-decisions decision-root)
        decision-ok-root? (and (some? decision)
                               (= (roots/gate-decision-root decision) decision-root)
                               (= (roots/gate-decision-root decision) (:decision/root decision)))]
    (concat
     (when-not (= root (roots/publication-record-root record))
       [{:error :publication-record-root-mismatch :record root}])
     (when-not (contains? reports report-root)
       [{:error :publication-report-missing :record root}])
     (cond
       (nil? decision)
       [{:error :publication-decision-missing :record root}]

       (not decision-ok-root?)
       [{:error :publication-decision-root-mismatch :record root}]

       (not (true? (:decision/permitted? decision)))
       [{:error :publication-decision-not-permitted :record root}]

       (not (and (= artifact (:decision/artifact decision))
                 (= state (:decision/state decision))))
       [{:error :publication-binding-mismatch :record root}]

       (not= report-root (:decision/report-root decision))
       [{:error :publication-report-mismatch :record root}]

       :else nil))))

(defn- check-publication-history [{:keys [publications reports gate-decisions]}]
  (check :publication-history (map :record/root publications)
         (mapcat #(publication-errors reports gate-decisions %) publications)))

(defn verify-repository
  "Verify a repository. `repo` is a map with :manifest :policy-set :pins
   :records :artifacts :adapters :checkpoints :relationships :publications
   :reports :gate-decisions (see the namespace docstring and the spec).

   Returns the rooted verification report:
   {:report/schema :checks [...] :artifacts {root summary} :ok? bool :report/root r}."
  [repo]
  (let [checks [(check-policy-set repo)
                (check-manifest repo)
                (check-pins repo)
                (check-relations repo)
                (check-artifact-replay repo)
                (check-checkpoints repo)
                (check-relationships repo)
                (check-publication-history repo)]
        body {:report/schema report-schema
              :checks checks
              :artifacts (into {} (map (juxt :artifact/root :artifact/run-summary))
                               (:artifacts repo))
              :ok? (every? #(= :passed (:result %)) checks)}]
    (assoc body :report/root
           (canonical/domain-hash "PRF_RESEARCHER_VERIFICATION_REPORT_V1" body))))
