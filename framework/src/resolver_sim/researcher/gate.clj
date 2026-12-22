(ns resolver-sim.researcher.gate
  "Publication gate (spec 6.3, 10): evaluates the requirements for a
   `:candidate` or `:claim` over a rooted verification report.

   The gate only reads the report it is given. It does not run verification,
   and it does not re-derive the report beyond recomputing the report's own
   root from its content. A stale, missing or tampered report fails with
   `:verification-failed`. Publication is a ladder: a candidate is offered for
   independent examination and asserts nothing; a claim asserts the author's
   result at the attestation level the policy requires. Independent
   reproduction is not a requirement of either state.

   Requirements (spec 6.3 table, numbered as there):
     1 report self-consistent, :ok?, artifact present           :verification-failed
     2 pins check passed                                        :pin-unresolved
     3 run summary recorded with status and qualification       :qualification-unrecorded
     4 claim only: qualification :qualified                     :not-qualifiable
     5 claim only: persisted and attested at the required level :evidence-insufficient
     6 disclosure class allowed, or public, or redaction map    :disclosure-violation
     7 derived output cites its inputs                          :derived-uncited
     8 relationships check passed                               :relationship-undeclared
     9 candidate only: candidate label and qualification label  :candidate-unlabelled

   A nil state fails with the single requirement {:n 0 :reason :state-unlabelled}.
   A failed requirement is recorded and cannot be bypassed by relabelling."
  (:require [resolver-sim.hash.canonical :as canonical]))

(def ^:private attestation-rank {:unattested 0 :signed 1 :signed+timestamped 2})

(defn- report-root-ok? [report]
  (= (:report/root report)
     (canonical/domain-hash "PRF_RESEARCHER_VERIFICATION_REPORT_V1"
                            (dissoc report :report/root))))

(defn- check-of [report id]
  (first (filter #(= id (:check %)) (:checks report))))

(defn- req [n ok? reason]
  {:n n :ok? (boolean ok?) :reason (when-not ok? reason)})

(defn- not-required [n] {:n n :ok? true :reason :not-required})

(defn- requirements [report target policy]
  (let [{:keys [artifact state label qualification-label disclosure output-class derived-from]} target
        summary (get-in report [:artifacts artifact])
        qualification (:qualification summary)
        claim? (= :claim state)
        candidate? (= :candidate state)
        disclosure-policy (:disclosure-policy policy)
        allowed (set (:allowed-classes disclosure-policy))
        required-attestation (get-in policy [:evidence-policy :evidence-policy/attestation :claim])
        disclosure-ok?
        (and (some? disclosure)
             (contains? allowed (:class disclosure))
             (or (= :public (:class disclosure))
                 (and (some? (:redaction-map-root disclosure))
                      (true? (:examiner-access? disclosure)))))]
    [(req 1 (and (report-root-ok? report) (true? (:ok? report))
                 (contains? (:artifacts report) artifact))
          :verification-failed)
     (req 2 (= :passed (:result (check-of report :pins)))
          :pin-unresolved)
     (req 3 (and (some? (:execution-status summary)) (some? qualification))
          :qualification-unrecorded)
     (if claim?
       (req 4 (= :qualified qualification) :not-qualifiable)
       (not-required 4))
     (if claim?
       (req 5 (and (= :persisted (:persistence summary))
                   (>= (get attestation-rank (:attestation summary) -1)
                       (get attestation-rank required-attestation Integer/MAX_VALUE)))
            :evidence-insufficient)
       (not-required 5))
     (req 6 disclosure-ok? :disclosure-violation)
     (req 7 (or (not= :derived output-class) (seq derived-from))
          :derived-uncited)
     (req 8 (let [c (check-of report :relationships)] (and c (= :passed (:result c))))
          :relationship-undeclared)
     (if candidate?
       (req 9 (and (= :candidate/unreplicated label)
                   (or (= :qualified qualification)
                       (= :candidate/not-qualified qualification-label)))
            :candidate-unlabelled)
       (not-required 9))]))

(defn evaluate-publication
  "Evaluate publication of `target` against a verification `report`.

   target: {:artifact r :state :candidate|:claim|nil :label kw|nil
            :qualification-label kw|nil
            :disclosure {:class c :redaction-map-root r :examiner-access? bool}
            :output-class kw :derived-from [r ..]}
   policy: {:publication-policy .. :disclosure-policy .. :evidence-policy ..}

   Returns {:decision/permitted? :decision/state :decision/artifact
            :decision/report-root :requirements [...] :decision/root r}."
  [report target policy]
  (let [state (:state target)
        reqs (if (contains? #{:candidate :claim} state)
               (requirements report target policy)
               [{:n 0 :ok? false :reason :state-unlabelled}])
        permitted? (every? :ok? reqs)
        decision {:decision/permitted? permitted?
                  :decision/state state
                  :decision/artifact (:artifact target)
                  :decision/report-root (:report/root report)
                  :requirements reqs}]
    (assoc decision :decision/root
           (canonical/domain-hash "PRF_RESEARCHER_GATE_DECISION_V1" decision))))

(defn publication-record
  "The publication record for a permitted decision, or nil when denied. The
   record cites both the report root and the decision root."
  [report decision]
  (when (true? (:decision/permitted? decision))
    (let [record {:artifact (:decision/artifact decision)
                  :state (:decision/state decision)
                  :report-root (:report/root report)
                  :decision-root (:decision/root decision)}]
      (assoc record :record/root
             (canonical/domain-hash "PRF_RESEARCHER_PUBLICATION_RECORD_V1" record)))))
