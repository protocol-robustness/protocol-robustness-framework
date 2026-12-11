(ns resolver-sim.evidence.investigation-view
  "Derived read-only investigation projection over existing PRF evidence.

   This view introduces no persisted finding, evidence identity, graph, or
   authority. Canonical evidence-node identity remains owned by
   resolver-sim.evidence.node; typed graph validation remains owned by
   resolver-sim.evidence.graph-producer and forensic-graph."
  (:require [clojure.string :as str]
            [resolver-sim.benchmark.research-analysis :as research-analysis]
            [resolver-sim.evidence.graph-producer :as graph-producer]
            [resolver-sim.hash.reference :as hash-ref]))

(def schema "prf.investigation-view.v1")

(def artifact-availability
  #{:available :missing :failed :conflicting :unresolved :unsupported})

(def verification-statuses
  #{:passed :failed :incomplete :not-run :unsupported})

(def execution-statuses
  #{:not-attempted :rejected :failed :succeeded :interrupted :unknown})

(def correspondence-statuses
  #{:verified :declared :unresolved :not-observed :not-applicable})

(def reproduction-statuses
  #{:not-run :passed :failed :unavailable})

(def declared-trust-classes
  #{:locally-consistent :externally-authenticated :unestablished})

(def causal-relations
  #{:evidence-for :precedes :depends-on :corresponds-to :contradicts
    :candidate-cause :verified-cause})

(defn- root? [value]
  (hash-ref/valid-sha256-ref? value))

(defn- nonblank? [value]
  (and (string? value) (not (str/blank? value))))

(defn- valid-artifact-ref? [reference]
  (and (map? reference)
       (keyword? (:artifact/kind reference))
       (contains? artifact-availability (:artifact/availability reference))
       (contains? declared-trust-classes (:artifact/declared-trust-class reference))
       (or (nil? (:artifact/root reference)) (root? (:artifact/root reference)))
       (or (not= :available (:artifact/availability reference))
           (root? (:artifact/root reference)))))

(defn- valid-snapshot? [snapshot]
  (and (map? snapshot)
       (string? (:snapshot/observed-at snapshot))
       (try
         (java.time.Instant/parse (:snapshot/observed-at snapshot))
         true
         (catch Exception _ false))
       (nonblank? (:snapshot/source-provenance snapshot))
       (contains? declared-trust-classes (:snapshot/declared-trust-class snapshot))
       (contains? artifact-availability (:snapshot/availability snapshot))
       (or (root? (:snapshot/root snapshot))
           (and (nil? (:snapshot/root snapshot))
                (not= :available (:snapshot/availability snapshot))))
       (vector? (:snapshot/observation-roots snapshot))
       (every? root? (:snapshot/observation-roots snapshot))))

(defn- valid-finding? [finding]
  (and (map? finding)
       (nonblank? (:finding/id finding))
       (root? (:finding/source-root finding))
       (root? (:finding/subject-root finding))
       (keyword? (:finding/reason finding))
       (keyword? (:finding/classification finding))
       (keyword? (:finding/status finding))))

(defn- valid-research-claim? [claim]
  (or (nil? claim)
      (and (map? claim)
           (:valid? (research-analysis/validate-claim claim))
           (= (:research-claim/root claim) (research-analysis/claim-root claim)))))

(defn- valid-subject? [subject]
  (and (map? subject)
       (qualified-keyword? (:subject/kind subject))
       (root? (:subject/root subject))))

(defn- valid-operation? [operation]
  (or (nil? operation)
      (and (map? operation)
           (keyword? (:operation/kind operation))
           (or (nil? (:operation/root operation)) (root? (:operation/root operation)))
           (contains? execution-statuses (:operation/status operation))
           (or (nil? (:operation/attempt-root operation))
               (root? (:operation/attempt-root operation)))
           (or (nil? (:operation/accepted-frame-root operation))
               (root? (:operation/accepted-frame-root operation))))))

(defn- valid-application? [application]
  (or (nil? application)
      (and (map? application)
           (or (nil? (:application/root application)) (root? (:application/root application)))
           (or (nil? (:application/invocation-root application))
               (root? (:application/invocation-root application)))
           (contains? correspondence-statuses (:application/correspondence application)))))

(defn- valid-state? [state]
  (or (nil? state)
      (and (map? state)
           (every? #(or (nil? (get state %)) (root? (get state %)))
                   [:state/before-root :state/after-root :state/publication-root])
           (contains? correspondence-statuses (:state/correspondence state)))))

(defn- valid-execution? [execution]
  (or (nil? execution)
      (and (map? execution)
           (contains? execution-statuses (:execution/status execution))
           (vector? (:execution/evidence-roots execution))
           (every? root? (:execution/evidence-roots execution)))))

(defn- valid-verification? [verification]
  (and (map? verification)
       (root? (:verification/report-root verification))
       (qualified-keyword? (:verification/validator-id verification))
       (contains? verification-statuses (:verification/status verification))
       (vector? (:verification/source-roots verification))
       (every? root? (:verification/source-roots verification))
       (vector? (:verification/achieved-scope verification))
       (every? nonblank? (:verification/achieved-scope verification))
       (vector? (:verification/limitations verification))
       (every? nonblank? (:verification/limitations verification))))

(defn- valid-causal-relation? [relation]
  (and (map? relation)
       (contains? causal-relations (:relation/type relation))
       (root? (:relation/source-root relation))
       (root? (:relation/target-root relation))
       (or (nil? (:relation/verification-root relation))
           (root? (:relation/verification-root relation)))
       (or (not= :verified-cause (:relation/type relation))
           (root? (:relation/verification-root relation)))))

(defn- valid-reproduction? [reproduction]
  (or (nil? reproduction)
      (and (map? reproduction)
           (contains? reproduction-statuses (:reproduction/status reproduction))
           (vector? (:reproduction/input-roots reproduction))
           (every? root? (:reproduction/input-roots reproduction))
           (or (nil? (:reproduction/command reproduction))
               (nonblank? (:reproduction/command reproduction)))
           (or (nil? (:reproduction/result-root reproduction))
               (root? (:reproduction/result-root reproduction)))
           (or (not= :passed (:reproduction/status reproduction))
               (and (nonblank? (:reproduction/command reproduction))
                    (root? (:reproduction/result-root reproduction)))))))

(defn- invalid-reasons [{:keys [subject finding research-claim operation application artifacts snapshots
                                verification execution state causality reproduction limitations]}]
  (cond-> []
    (not (valid-subject? subject)) (conj :invalid-subject)
    (not (valid-research-claim? research-claim)) (conj :invalid-research-claim-reference)
    (not (or (valid-finding? finding)
             (and (nil? finding) (valid-research-claim? research-claim))))
    (conj :invalid-finding-reference)
    (and finding (valid-subject? subject) (valid-finding? finding)
         (not= (:subject/root subject) (:finding/subject-root finding)))
    (conj :finding-subject-root-mismatch)
    (not (valid-operation? operation)) (conj :invalid-operation-reference)
    (not (valid-application? application)) (conj :invalid-application-reference)
    (not (and (vector? artifacts) (every? valid-artifact-ref? artifacts)))
    (conj :invalid-artifact-references)
    (not (and (vector? snapshots) (every? valid-snapshot? snapshots)))
    (conj :invalid-current-world-snapshots)
    (not (and (vector? verification) (every? valid-verification? verification)))
    (conj :invalid-verification-references)
    (not (valid-execution? execution)) (conj :invalid-execution-context)
    (not (valid-state? state)) (conj :invalid-state-correspondence)
    (not (and (vector? causality) (every? valid-causal-relation? causality)))
    (conj :invalid-causal-relations)
    (not (valid-reproduction? reproduction)) (conj :invalid-reproduction-reference)
    (not (and (vector? limitations) (every? nonblank? limitations)))
    (conj :invalid-limitations)))

(declare research-context-roots)

(defn- referenced-roots
  [{:keys [subject finding research-claim research-context application operation artifacts snapshots
           verification execution state causality reproduction]}]
  (concat [(:subject/root subject)
           (:finding/source-root finding)
           (:finding/subject-root finding)
           (:application/root application)
           (:application/invocation-root application)
           (:operation/root operation)
           (:operation/attempt-root operation)
           (:operation/accepted-frame-root operation)
           (:state/before-root state)
           (:state/after-root state)
           (:state/publication-root state)
           (:reproduction/result-root reproduction)]
          (when research-claim
            (map research-claim [:research-claim/root
                                 :research-claim/analysis-output-root
                                 :research-claim/subject-root
                                 :research-claim/model-root
                                 :research-claim/domain-root
                                 :research-claim/evidence-root
                                 :research-claim/verification-root]))
          (when-let [result (:research-claim/result research-claim)]
            (map result [:result/descriptor-root :result/case-root
                         :result/witness-root :result/root]))
          (research-context-roots research-context)
          (map :artifact/root artifacts)
          (map :snapshot/root snapshots)
          (mapcat :snapshot/observation-roots snapshots)
          (mapcat (fn [report]
                    (cons (:verification/report-root report)
                          (:verification/source-roots report))) verification)
          (:execution/evidence-roots execution)
          (mapcat (juxt :relation/source-root :relation/target-root :relation/verification-root)
                  causality)
          (:reproduction/input-roots reproduction)))

(defn- research-claim-verification-bound? [claim artifacts verification]
  (or (nil? claim)
      (some (fn [report]
              (let [result (:research-claim/result claim)
                    source-roots (remove nil?
                                         (concat [(:research-claim/analysis-output-root claim)
                                                  (:research-claim/model-root claim)
                                                  (:research-claim/domain-root claim)
                                                  (:research-claim/evidence-root claim)]
                                                 (map result [:result/descriptor-root
                                                              :result/case-root
                                                              :result/witness-root
                                                              :result/root])))]
                (and (= (:research-claim/verification-root claim)
                        (:verification/report-root report))
                     (every? (set (:verification/source-roots report))
                             [(:research-claim/analysis-output-root claim)
                              (:research-claim/model-root claim)
                              (:research-claim/domain-root claim)
                              (:research-claim/evidence-root claim)])
                     (or (not= :passed (:verification/status report))
                         (every? (fn [source-root]
                                   (some #(and (= source-root (:artifact/root %))
                                               (= :available (:artifact/availability %)))
                                         artifacts))
                                 source-roots)))))
            verification)))

(defn- research-context-roots [context]
  (let [{:keys [research-command incentive-model deviation-domain research-assignment
                outcome-manifest analysis-output analysis-closure]} context]
    (remove nil? [(:command/hash research-command)
                  (:incentive-model/root incentive-model)
                  (:deviation-domain/root deviation-domain)
                  (:research-assignment/hash research-assignment)
                  (:benchmark-outcome/hash outcome-manifest)
                  (:research-analysis-output/root analysis-output)
                  (:analysis-output/command-root analysis-output)
                  (:analysis-output/model-root analysis-output)
                  (:analysis-output/domain-root analysis-output)
                  (:analysis-output/assignment-root analysis-output)
                  (:analysis-output/outcome-root analysis-output)
                  (:analysis-output/closure-root analysis-output)
                  (:analysis-output/evidence-root analysis-output)
                  (:research-analysis/root analysis-closure)])))

(defn- verify-research-context [research-context research-claim artifacts]
  (if (nil? research-context)
    {:status :not-performed :scope :research-analysis-context-binding
     :limitations ["No source bodies were supplied to the existing research-analysis verifier."]}
    (try
      (let [verification (research-analysis/verify-output research-context)
            output (:analysis-output research-context)
            model (:incentive-model research-context)
            derived-claim (when (research-analysis/verification-valid? verification output)
                            (research-analysis/derive-claim output verification model))
            roots (research-context-roots research-context)
            available-roots (into #{} (keep (fn [artifact]
                                              (when (= :available (:artifact/availability artifact))
                                                (:artifact/root artifact)))) artifacts)
            errors (cond-> (vec (:errors verification))
                     (nil? research-claim) (conj :research-claim-not-provided)
                     (and research-claim derived-claim (not= research-claim derived-claim))
                     (conj :research-claim-does-not-match-derived-claim)
                     (and research-claim (nil? derived-claim))
                     (conj :research-claim-not-derivable)
                     (not (every? available-roots roots))
                     (conj :research-context-source-not-available))]
        {:status (if (empty? errors) :passed :failed)
         :scope :research-analysis-context-binding
         :verification-root (:research-analysis-verification/root verification)
         :source-roots (vec (sort roots))
         :errors errors
         :limitations ["Checks existing PRF research-analysis binding only; does not establish proposition truth or external authentication."]})
      (catch Exception error
        {:status :failed :scope :research-analysis-context-binding
         :errors [(or (:reason (ex-data error)) :research-context-verification-error)]
         :limitations ["Existing research-analysis verifier could not validate the supplied context."]}))))

(defn- references-closed? [{:keys [subject finding research-claim application operation artifacts snapshots
                                   verification execution state causality reproduction]}]
  (let [known (set (remove nil?
                           (concat [(:subject/root subject)
                                    (:finding/source-root finding)
                                    (:application/root application)
                                    (:application/invocation-root application)
                                    (:operation/root operation)
                                    (:operation/attempt-root operation)
                                    (:operation/accepted-frame-root operation)
                                    (:state/before-root state)
                                    (:state/after-root state)
                                    (:state/publication-root state)]
                                   (map :artifact/root artifacts)
                                   (map :verification/report-root verification)
                                   (:execution/evidence-roots execution))))]
    (and (every? known (:reproduction/input-roots reproduction))
         (or (nil? (:reproduction/result-root reproduction))
             (known (:reproduction/result-root reproduction)))
         (every? known (mapcat :verification/source-roots verification))
         (or (nil? research-claim)
             (and (= (:subject/root subject) (:research-claim/subject-root research-claim))
                  (every? known
                          (remove nil?
                                  (concat [(:research-claim/root research-claim)
                                           (:research-claim/analysis-output-root research-claim)
                                           (:research-claim/model-root research-claim)
                                           (:research-claim/domain-root research-claim)
                                           (:research-claim/evidence-root research-claim)
                                           (:research-claim/verification-root research-claim)]
                                          (map (:research-claim/result research-claim)
                                               [:result/descriptor-root :result/case-root
                                                :result/witness-root :result/root]))))
                  (research-claim-verification-bound? research-claim artifacts verification)))
         (every? known (remove nil? (map :snapshot/root snapshots)))
         (every? known (mapcat :snapshot/observation-roots snapshots))
         (every? known (remove nil?
                               (mapcat (juxt :relation/source-root :relation/target-root
                                             :relation/verification-root) causality))))))

(defn- verifier-covers-roots? [verification roots]
  (and (seq roots)
       (some (fn [report]
               (and (= :passed (:verification/status report))
                    (every? (set (:verification/source-roots report)) roots)))
             verification)))

(defn- verified-correspondence-supported?
  [{:keys [application state verification]}]
  (and (or (not= :verified (:application/correspondence application))
           (verifier-covers-roots? verification
                                   [(:application/root application)
                                    (:application/invocation-root application)]))
       (or (not= :verified (:state/correspondence state))
           (verifier-covers-roots? verification
                                   (vec (remove nil? [(:state/before-root state)
                                                      (:state/after-root state)
                                                      (:state/publication-root state)]))))))

(defn- reproduction-result-available? [{:keys [artifacts reproduction]}]
  (or (nil? (:reproduction/result-root reproduction))
      (some (fn [artifact]
              (and (= (:reproduction/result-root reproduction) (:artifact/root artifact))
                   (= :available (:artifact/availability artifact))))
            artifacts)))

(defn- verified-cause-supported? [relation verification]
  (or (not= :verified-cause (:relation/type relation))
      (some (fn [report]
              (and (= (:relation/verification-root relation)
                      (:verification/report-root report))
                   (= :passed (:verification/status report))
                   (every? (set (:verification/source-roots report))
                           [(:relation/source-root relation) (:relation/target-root relation)])))
            verification)))

(defn- project-causal-relation [relation]
  (if (= :verified-cause (:relation/type relation))
    (assoc relation
           :relation/asserted-type :verified-cause
           :relation/type :candidate-cause
           :relation/qualification :awaiting-domain-validation)
    relation))

(defn build-investigation-view
  "Compose a read-only investigation view over existing canonical evidence.

   `:graph` accepts the existing graph-producer inputs. Verification reports
   are references to reports independently validated by their domain owner;
   this function does not validate their semantics or trust producer flags.
   Returns a structural result with `:projection/valid?`; that status is never
   a finding verdict, evidence admission, or protocol authority."
  [{:keys [subject finding research-claim research-context application operation artifacts snapshots verification
           graph execution state causality reproduction limitations]}]
  (let [input {:subject subject :finding finding :application application
               :operation operation :research-claim research-claim
               :research-context research-context
               :artifacts artifacts :snapshots (or snapshots [])
               :verification verification
               :execution execution :state state
               :causality causality :reproduction reproduction
               :limitations limitations}
        issues (cond-> (invalid-reasons input)
                 (and (empty? (invalid-reasons input))
                      (not (references-closed? input)))
                 (conj :unresolved-source-reference)
                 (and (empty? (invalid-reasons input))
                      (not (verified-correspondence-supported? input)))
                 (conj :verified-correspondence-lacks-validator-scope)
                 (and (empty? (invalid-reasons input))
                      (not (reproduction-result-available? input)))
                 (conj :reproduction-result-not-available)
                 (and (vector? verification) (vector? causality)
                      (not (every? #(verified-cause-supported? % verification) causality)))
                 (conj :verified-cause-lacks-passing-validator-scope))
        graph-result (when (empty? issues)
                       (try
                         (let [roots (->> (concat (:artifact-roots graph)
                                                  (referenced-roots input))
                                          (remove nil?) distinct sort vec)]
                           (graph-producer/produce (assoc graph :artifact-roots roots)))
                         (catch Exception error
                           {:projection/error :invalid-evidence-graph-input
                            :detail (ex-data error)})))
        graph-error? (and graph-result (:projection/error graph-result))
        view (when (and (empty? issues) (not graph-error?))
               (let [research-validation (verify-research-context research-context research-claim artifacts)]
                 {:view/schema schema
                  :view/authority :read-only
                  :view/source-validation :not-performed
                  :view/evidence-authentication :not-performed
                  :view/subject subject
                  :view/finding finding
                  :view/research-claim research-claim
                  :view/research-context-validation research-validation
                  :view/application application
                  :view/operation operation
                  :view/artifacts artifacts
                  :view/current-world (or snapshots [])
                  :view/graph graph-result
                  :view/execution execution
                  :view/state state
                  :view/verification verification
                  :view/causality (mapv project-causal-relation causality)
                  :view/reproduction reproduction
                  :view/limitations limitations}))]
    {:projection/valid? (boolean view)
     :projection/issues (cond-> issues graph-error? (conj :invalid-evidence-graph-input))
     :projection/view view
     :projection/authority :read-only}))
