(ns resolver-sim.evidence.dispute-review-adapter
  "Read-only projection from a verified PRF dispute-review package.

   Review semantics and package verification remain owned by
   resolver-sim.dispute-review. This adapter maps those domain-owned results
   into the generic investigation view without creating another evidence graph
   or treating local consistency as external authentication."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [resolver-sim.dispute-review :as dispute-review]
            [resolver-sim.evidence.forensic-graph :as forensic]
            [resolver-sim.evidence.investigation-view :as investigation-view]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as hash-ref]))

(def adapter-id :prf.dispute-review/investigation-view)
(def adapter-version 1)

(defn- root-from-reference [reference]
  (when (and (string? (:sha256 reference))
             (re-matches #"[0-9a-fA-F]{64}" (:sha256 reference)))
    (hash-ref/sha256-ref (str/lower-case (:sha256 reference)))))

(defn- check-status [reference-checks reference]
  (:status (some #(when (= reference (:reference %)) %) reference-checks)))

(defn- availability [status]
  (case status
    :passed :available
    :failed :failed
    :absent :missing
    :unresolved))

(defn- artifact-refs [manifest verification]
  (let [checks (concat (get-in verification [:source-identities :checks])
                       (get-in verification [:evidence :references]))
        refs (distinct (concat (:review/source-refs manifest)
                               (keep identity [(get-in manifest [:review/subject :subject/reference])
                                               (get-in manifest [:review/policy :reference])])
                               (:review/evidence manifest)
                               (mapcat :observations (:review/current-world manifest))
                               (map :result-ref (:review/reproduction manifest))))]
    (->> refs
         (map (fn [reference]
                (let [status (check-status checks reference)]
                  {:artifact/kind :dispute-review/source
                   :artifact/root (root-from-reference reference)
                   :artifact/availability (availability status)
                   :artifact/declared-trust-class (or (:trust-class reference) :unestablished)
                   :artifact/source-reference (select-keys reference [:path :sha256 :role])})))
         (group-by (fn [artifact]
                     (or (:artifact/root artifact)
                         [:unrooted (get-in artifact [:artifact/source-reference :path])])))
         (map (fn [[_ group]]
                (let [availability-values (set (map :artifact/availability group))
                      trust-values (set (map :artifact/declared-trust-class group))]
                  (assoc (first group)
                         :artifact/availability (if (= 1 (count availability-values))
                                                  (first availability-values) :conflicting)
                         :artifact/declared-trust-class (if (= 1 (count trust-values))
                                                          (first trust-values) :unestablished)
                         :artifact/source-references (mapv :artifact/source-reference group)))))
         (sort-by (juxt #(or (:artifact/root %) "")
                        #(get-in % [:artifact/source-reference :path])))
         vec)))

(defn- report-status [verification]
  (let [checks [(:schema verification)
                (:content-identity verification)
                (get-in verification [:source-identities :status])
                (get-in verification [:subject-identity :status])
                (get-in verification [:policy-identity :status])
                (get-in verification [:reproducibility :status])]
        evidence (get-in verification [:evidence])]
    (cond
      (some #{:failed} checks) :failed
      (pos? (get evidence :failed 0)) :failed
      (or (some #{:absent} checks)
          (pos? (get evidence :absent 0))
          (= :incomplete (:qualification verification))) :incomplete
      :else :passed)))

(defn- verifier-reference [manifest verification artifacts]
  (let [report-body (select-keys verification
                                 [:review/id :schema :content-identity :source-identities
                                  :policy-identity :subject-identity :evidence :reproducibility
                                  :qualification :trust-classification])]
    {:verification/report-root
     (hash-ref/sha256-ref
      (canonical/hash-with-intent {:hash/intent :evidence-record} report-body))
     :verification/validator-id :prf.dispute-review/package-verifier
     :verification/status (report-status verification)
     :verification/source-roots
     (->> (concat [(:review/canonical-root manifest)] (map :artifact/root artifacts))
          (filter hash-ref/valid-sha256-ref?) distinct sort vec)
     :verification/achieved-scope ["review schema, canonical identity, pinned references, and recorded result comparison"]
     :verification/limitations
     (cond-> ["The review verifier does not execute the recorded reproduction command."
              "External source authentication and public-chain finality are not established."]
       (pos? (get-in verification [:evidence :absent] 0))
       (conj "One or more evidence references are absent."))}))

(defn- snapshot-views [manifest artifacts]
  (let [by-path (into {} (mapcat (fn [artifact]
                                   (map (fn [reference] [(:path reference) artifact])
                                        (:artifact/source-references artifact)))
                                 artifacts))]
    (->> (:review/current-world manifest)
         (mapcat (fn [snapshot]
                   (for [observation (:observations snapshot)
                         :let [artifact (get by-path (:path observation))
                               root (:artifact/root artifact)]]
                     {:snapshot/root root
                      :snapshot/observed-at (:observed-at snapshot)
                      :snapshot/source-provenance (:source-provenance snapshot)
                      :snapshot/declared-trust-class (or (:trust-class snapshot) :unestablished)
                      :snapshot/availability (or (:artifact/availability artifact) :unresolved)
                      :snapshot/observation-roots (cond-> [] root (conj root))})))
         (sort-by #(or (:snapshot/root %) ""))
         vec)))

(defn- evidence-nodes [subject artifacts]
  (mapv (fn [artifact]
          (let [root (:artifact/root artifact)
                unavailable? (not= :available (:artifact/availability artifact))]
            (forensic/build-forensic-evidence-node
             {:subject subject
              :role :declared
              :visibility :commitment-only
              :causal-parent-roots [root]
              :gap (when unavailable?
                     {:gap/status (if (= :missing (:artifact/availability artifact))
                                    :not-available :not-verifiable)
                      :gap/reason (if (= :missing (:artifact/availability artifact))
                                    :source-reference-missing :source-reference-failed)})})))
        (filter :artifact/root artifacts)))

(defn- reproduction-view [manifest]
  (when-let [item (first (:review/reproduction manifest))]
    {:reproduction/status :not-run
     :reproduction/command (:command item)
     :reproduction/input-roots (->> (:input-refs item) (keep root-from-reference) distinct sort vec)
     :reproduction/result-root (root-from-reference (:result-ref item))}))

(defn build-investigation-views
  "Verify an existing review package with its domain owner, then adapt each
   nonbinding finding into the shared PRF investigation projection.

   The result reports what the dispute-review verifier found. It does not run
   commands or claim that the projection authenticated external evidence."
  [review-dir]
  (let [manifest (edn/read-string (slurp (.toFile (dispute-review/manifest-path review-dir))))
        verification (dispute-review/verify review-dir)
        artifacts (artifact-refs manifest verification)
        subject {:subject/kind :prf/dispute-review-subject
                 :subject/root (get-in manifest [:review/subject :subject/root])}
        report (verifier-reference manifest verification artifacts)
        graph {:adapter-id adapter-id
               :adapter-version adapter-version
               :artifact-roots (->> (map :artifact/root artifacts)
                                    (filter hash-ref/valid-sha256-ref?) distinct sort vec)
               :nodes (evidence-nodes subject artifacts)}
        snapshots (snapshot-views manifest artifacts)
        reproduction (reproduction-view manifest)
        limitations (vec (distinct (concat (:review/limitations manifest)
                                           (:review/uncertainties manifest)
                                           (:verification/limitations report))))
        findings (:review/findings manifest)]
    (when-not (seq findings)
      (throw (ex-info "Review package has no findings to project"
                      {:reason :no-review-findings
                       :review/id (:review/instance-id manifest)})))
    (mapv (fn [finding]
            (investigation-view/build-investigation-view
             {:subject subject
              :finding {:finding/id (:id finding)
                        :finding/source-root (:review/canonical-root manifest)
                        :finding/subject-root (:subject/root subject)
                        :finding/reason :dispute-review/evidence-assessment
                        :finding/classification :dispute-review/nonbinding-assessment
                        :finding/status (:assessment finding)}
              :artifacts artifacts
              :snapshots snapshots
              :verification [report]
              :graph graph
              :causality []
              :reproduction reproduction
              :limitations limitations}))
          findings)))
