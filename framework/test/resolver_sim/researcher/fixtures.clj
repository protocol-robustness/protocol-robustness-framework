(ns resolver-sim.researcher.fixtures
  "Shared fixture builders for the researcher RR-M0 tests. Not a test namespace.

   Repositories are built from real `simulate` runs where the test needs real
   evidence. Artifacts whose summaries are hand-built (persisted, signed) are
   marked :draft so that replay is not expected to reproduce them; the gate
   reads their recorded summaries as data."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.manifest.definition :as definition]
            [resolver-sim.protocols.shared-funds :as shared-funds]
            [resolver-sim.protocols.transfer :as transfer]
            [resolver-sim.researcher.checkpoint :as checkpoint]
            [resolver-sim.researcher.evidence :as evidence]
            [resolver-sim.researcher.gate :as gate]
            [resolver-sim.researcher.manifest :as manifest]
            [resolver-sim.researcher.policy-set :as policy-set]
            [resolver-sim.researcher.roots :as roots]
            [resolver-sim.researcher.verify :as verify]
            [resolver-sim.scenario.simulate :as simulate]
            [resolver-sim.support.ed25519 :as ed25519]))

(defn policy-set [] (policy-set/default-profile))

(def ^:private author-kp (ed25519/keypair :fixture-author))

(defn shared-capital-scenario []
  (edn/read-string (slurp (io/file "examples/shared-capital/stake-and-appeal-bond.edn"))))

(defn broken-transfer-scenario
  "The halted scenario from simulate_test broken-conservation-halts-and-is-reported-as-failed."
  []
  {:scenario-id "transfer-corrupt" :schema-version "1.0" :initial-block-time 1000
   :agents [{:id "a" :address "0xA"}]
   :protocol-params {:balances {"alice" 100 "bob" 0}}
   :events [{:seq 0 :time 1000 :agent "a" :action "transfer"
             :params {:from "alice" :to "bob" :amount 10}}
            {:seq 1 :time 1001 :agent "a" :action "credit-without-debit"
             :params {:to "bob" :amount 5}}]})

(def adapters
  {:shared-funds shared-funds/protocol
   :transfer transfer/protocol})

(defn- fixture-root [label] (hash-ref/sha256-ref (canonical/domain-hash "PRF_RESEARCHER_FIXTURE_V1" label)))

(defn seal-manifest
  "Build and root a research manifest over `ps`. The researcher policy
   reference is bound by its sha256 root. `extra-refs` are appended; `refs`
   overrides the default reference list when given."
  ([ps] (seal-manifest ps {}))
  ([ps {:keys [refs profile]}]
   (let [default-refs
         [{:ref/role :use-case :ref/id :fixture/use-case :ref/schema :fixture/use-case.v1
           :ref/root (fixture-root "use-case")}
          {:ref/role :research-definition :ref/id :fixture/research :ref/schema :fixture/research.v1
           :ref/root (fixture-root "research")}
          {:ref/role :acceptance-policy :ref/id :researcher/acceptance :ref/schema :prf.researcher/acceptance.v1
           :ref/root (fixture-root "acceptance")}
          {:ref/role :evidence-policy :ref/id :researcher/evidence :ref/schema :prf.researcher/evidence.v1
           :ref/root (fixture-root "evidence")}
          {:ref/role :researcher-policy :ref/id :prf.researcher/default.v1
           :ref/schema :prf.researcher/policy-set.v1
           :ref/root (manifest/policy-set-ref-root ps)}]
         refs (vec (definition/canonical-references (or refs default-refs)))
         body {:manifest/schema definition/schema
               :manifest/id :prf.researcher/fixture-repository
               :manifest/version 1
               :manifest/profile (or profile :research)
               :manifest/refs refs}]
     (assoc body :manifest/root (definition/manifest-root body)))))

(defn artifact-from-run
  "An artifact whose summary comes from a real simulate run."
  [{:keys [id author scenario adapter-id state]}]
  (let [result (simulate/simulate (adapters adapter-id) scenario)
        summary (evidence/run-summary result)]
    {:artifact/root (evidence/artifact-root (evidence/scenario-root scenario) summary)
     :artifact/author author
     :artifact/scenario scenario
     :artifact/adapter-id adapter-id
     :artifact/run-summary summary
     :artifact/state state
     :artifact/id id}))

(defn artifact-from-summary
  "An artifact whose summary is supplied by hand. Use state :draft so replay is not run."
  [{:keys [id author scenario adapter-id summary state]}]
  {:artifact/root (evidence/artifact-root (evidence/scenario-root scenario) summary)
   :artifact/author author
   :artifact/scenario scenario
   :artifact/adapter-id adapter-id
   :artifact/run-summary summary
   :artifact/state state
   :artifact/id id})

(defn checkpoint-chain
  "n signed checkpoints for one identity, seq 0..n-1, linked by previous root.
   `heads-fn` maps a seq to the :checkpoint/heads value; defaults to a growing log."
  ([kp manifest-root policy-root n]
   (checkpoint-chain kp manifest-root policy-root n
                     (fn [i] {:commitments {:length (inc i) :head (str "commitments-" i)}})))
  ([kp manifest-root policy-root n heads-fn]
   (reduce
    (fn [acc i]
      (let [previous (when (seq acc) (:checkpoint/root (peek acc)))
            body {:repository/identity (:public-hex kp)
                  :checkpoint/seq i
                  :checkpoint/previous previous
                  :checkpoint/manifest-root manifest-root
                  :checkpoint/policy-set-root policy-root
                  :checkpoint/heads (heads-fn i)
                  :checkpoint/lineage-heads {}}]
        (conj acc (checkpoint/build-checkpoint body (:private-key kp)))))
    []
    (range n))))

(defn repo
  "A complete, fully valid repository over `artifacts` (default: one real
   shared-capital candidate run). Returns the map verify-repository expects."
  [{:keys [artifacts checkpoints]}]
  (let [ps (policy-set)
        m (seal-manifest ps)
        artifacts (or artifacts
                      [(artifact-from-run {:id :capital :author "alice"
                                           :scenario (shared-capital-scenario)
                                           :adapter-id :shared-funds
                                           :state :candidate})])
        kp author-kp]
    {:manifest m
     :policy-set ps
     :pins {:simulator "fixture-simulator"
            :protocol-profile "fixture-profile"
            :policy-set-root (policy-set/policy-set-root ps)
            :manifest-root (:manifest/root m)}
     :records {:artifacts (mapv (fn [a] {:artifact/root (:artifact/root a)
                                         :artifact/author (:artifact/author a)})
                                artifacts)
               :lineage-declarations []
               :supersessions []
               :replications []
               :compositions []
               :derivations []}
     :artifacts artifacts
     :adapters adapters
     :checkpoints (or checkpoints
                      (checkpoint-chain kp (:manifest/root m) (policy-set/policy-set-root ps) 3))
     :relationships {:declared? true}
     :publications []
     :reports #{}
     :gate-decisions {}}))

(defn author-keypair [] author-kp)

(defn persisted-signed-summary
  "A hand-built summary: a qualified, persisted, signed run."
  []
  {:execution-status :completed :qualification :qualified :checks {}
   :persistence :persisted :attestation :signed})

;; ── Publications ────────────────────────────────────────────────────────────

(def publication-policy
  "The gate policy under which the publication fixtures are decided."
  (select-keys (policy-set/default-profile)
               [:publication-policy :disclosure-policy :evidence-policy]))

(defn- candidate-target [artifact]
  {:artifact (:artifact/root artifact) :state :candidate
   :label :candidate/unreplicated :disclosure {:class :public}
   :output-class :primary-evidence :derived-from []})

(defn record-of
  "The publication record for `decision` over `report`, built exactly as
   `gate/publication-record` builds it. The gate records only permitted
   decisions; this is used for the denied ones."
  [report decision]
  (let [record {:artifact (:decision/artifact decision)
                :state (:decision/state decision)
                :report-root (:report/root report)
                :decision-root (:decision/root decision)}]
    (assoc record :record/root (roots/publication-record-root record))))

(defn rerooted-record
  "`record` with `changes` merged in and its root recomputed, so that only the
   changed fields disagree with the decision, not the record root."
  [record changes]
  (let [r (merge (dissoc record :record/root) changes)]
    (assoc r :record/root (roots/publication-record-root r))))

(defn with-publication
  "`repo` with one publication of its first artifact (or the artifact named by
   the :artifact override). The report of `repo` as it stands becomes a prior
   report (:reports). The gate decides over that report with the candidate
   target merged with `target-overrides`, and the decision is recorded under
   its root. The publication record is the gate's record when the decision
   permits publication, and `record-of` the decision otherwise."
  ([repo] (with-publication repo {}))
  ([repo target-overrides]
   (let [report (verify/verify-repository repo)
         target (merge (candidate-target (first (:artifacts repo))) target-overrides)
         decision (gate/evaluate-publication report target publication-policy)
         record (or (gate/publication-record report decision)
                    (record-of report decision))]
     (assoc repo
            :publications [record]
            :reports #{(:report/root report)}
            :gate-decisions {(:decision/root decision) decision}))))
