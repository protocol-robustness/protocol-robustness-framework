(ns resolver-sim.evidence.chain-test
  (:require [clojure.data.json :as json]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is use-fixtures]]
            [resolver-sim.evidence.chain :as chain]
            [resolver-sim.evidence.config :as evcfg]
            [resolver-sim.benchmark.signing :as signing]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.util.evidence :as ev]))

(use-fixtures :each (fn [f] (chain/with-fresh-registry (f))))

(def ^:private sample-attribution
  {:ctx/run-id "test-run-1"
   :ctx/scenario-id "test-scenario"
   :ctx/step 1
   :ctx/event-id "evt-001"})

(defn- make-sample-evidence [n]
  (ev/make-evidence-record
   {:artifact-kind :transition
    :step 1
    :block-time 1000
    :before {:counter (dec n)}
    :after {:counter n}
    :action {:type :increment :n n}
    :result {:ok true}
    :attribution sample-attribution}))

(defn- evidence-with-provenance [n provenance]
  (assoc (make-sample-evidence n) :research-provenance provenance))

(deftest provenance-rejects-principal-root-for-anonymous-and-pseudonymous
  (doseq [status [:anonymous :pseudonymous]]
    (is (try
          (chain/research-provenance
           {:researcher/authentication-status status
            :principal/root "sha256:contradictory"})
          false
          (catch clojure.lang.ExceptionInfo e
            (re-find #"Principal root is forbidden" (.getMessage e)))))))

(deftest provenance-rejects-unknown-authentication-state
  (is (try
        (chain/research-provenance
         {:researcher/authentication-status :future-level})
        false
        (catch clojure.lang.ExceptionInfo e
          (re-find #"Unknown research authentication status" (.getMessage e))))))

;; ── Registry lifecycle ────────────────────────────────────────────────────

(deftest reset-registry-clears-state
  (chain/reset-registry! :run-id "test")
  (let [status (chain/registry-status)]
    (is (zero? (:evidence-count status)))
    (is (= "test" (:run-id status)))))

(deftest register-evidence-adds-to-registry
  (chain/reset-registry!)
  (let [ev1 (make-sample-evidence 1)
        eh (chain/register-evidence! ev1)]
    (is (string? eh))
    (is (= (:evidence-hash ev1) eh))
    (is (= 1 (:evidence-count (chain/registry-status))))))

(deftest register-evidence-idempotent
  (chain/reset-registry!)
  (let [ev1 (make-sample-evidence 1)]
    (chain/register-evidence! ev1)
    (chain/register-evidence! ev1)
    (is (= 1 (:evidence-count (chain/registry-status))))))

(deftest register-evidence-concurrent-idempotent
  (chain/reset-registry!)
  (let [evidence (make-sample-evidence 1)
        futures (repeatedly 10 #(future (chain/register-evidence! evidence)))]
    (doseq [f futures] @f)
    (is (= 1 (:evidence-count (chain/registry-status)))
        "Concurrent duplicate calls should not create duplicates")))

(deftest register-multiple-evidences
  (chain/reset-registry!)
  (let [ev1 (make-sample-evidence 1)
        ev2 (make-sample-evidence 2)
        ev3 (make-sample-evidence 3)]
    (chain/register-evidence! ev1)
    (chain/register-evidence! ev2)
    (chain/register-evidence! ev3)
    (is (= 3 (:evidence-count (chain/registry-status))))))

;; ── Build registry ────────────────────────────────────────────────────────

(deftest build-registry-produces-self-hashed-map
  (chain/reset-registry!)
  (chain/register-evidence! (make-sample-evidence 1))
  (chain/register-evidence! (make-sample-evidence 2))
  (let [registry (chain/build-registry :run-id "test-run")]
    (is (= "evidence-registry.v1" (:schema-version registry)))
    (is (= "test-run" (:run-id registry)))
    (is (string? (:generated-at registry)))
    (is (= 2 (:evidence-count registry)))
    (is (= 2 (count (:evidence-hashes registry))))
    (is (= 2 (count (:artifacts registry))))
    (is (string? (:registry-hash registry)))))

(deftest build-registry-registry-hash-commits-to-content
  (chain/reset-registry!)
  (chain/register-evidence! (make-sample-evidence 1))
  (let [reg1 (chain/build-registry :run-id "a")]
    (chain/register-evidence! (make-sample-evidence 2))
    (let [reg2 (chain/build-registry :run-id "a")]
      (is (not= (:registry-hash reg1) (:registry-hash reg2))
          "Adding evidence changes registry hash"))))

(deftest build-registry-run-id-changes-hash
  (chain/reset-registry!)
  (chain/register-evidence! (make-sample-evidence 1))
  (let [reg-a (chain/build-registry :run-id "run-a")
        reg-b (chain/build-registry :run-id "run-b")]
    (is (not= (:registry-hash reg-a) (:registry-hash reg-b)))))

(deftest provenance-is-committed-by-registry-root
  (chain/reset-registry!)
  (chain/register-evidence!
   (evidence-with-provenance 1 {:research-verification/status :verified
                                :researcher/authentication-status :anonymous}))
  (let [registry (chain/build-registry)
        changed (assoc-in registry [:artifacts 0 :research-provenance :researcher/authentication-status]
                          "authenticated-principal")]
    (is (true? (:valid (chain/verify-registry-hash registry))))
    (is (false? (:valid (chain/verify-registry-hash changed))))))

;; ── Artifact entries ──────────────────────────────────────────────────────

(deftest artifact-entries-contain-evidence-hash
  (chain/reset-registry!)
  (let [ev (make-sample-evidence 1)]
    (chain/register-evidence! ev)
    (let [registry (chain/build-registry)
          entry (first (:artifacts registry))]
      (is (= (:evidence-hash ev) (:evidence-hash entry)))
      (is (= (:context-hash ev) (:context-hash entry)))
      (is (= (:before-hash ev) (:before-hash entry)))
      (is (= (:after-hash ev) (:after-hash entry)))
      (is (= (:action-hash ev) (:action-hash entry)))
      (is (= (:result-hash ev) (:result-hash entry)))
      (is (= (name (:artifact-kind ev)) (:artifact-kind entry))))))

(deftest chain-preserves-anonymous-research-provenance
  (chain/reset-registry!)
  (chain/register-evidence!
   (evidence-with-provenance 1 {:research-verification/status :verified
                                :researcher/authentication-status :anonymous}))
  (let [entry (first (:artifacts (chain/build-registry)))]
    (is (= "verified" (get-in entry [:research-provenance :research-verification/status])))
    (is (= "anonymous" (get-in entry [:research-provenance :researcher/authentication-status])))
    (is (= "not-established" (get-in entry [:research-provenance :proof-of-possession/status])))))

(deftest chain-preserves-pseudonymous-research-provenance
  (chain/reset-registry!)
  (chain/register-evidence!
   (evidence-with-provenance 1 {:research-verification/status :verified
                                :researcher/authentication-status :pseudonymous
                                :proof-of-possession/status :verified}))
  (let [entry (first (:artifacts (chain/build-registry)))]
    (is (= "pseudonymous" (get-in entry [:research-provenance :researcher/authentication-status])))
    (is (= "verified" (get-in entry [:research-provenance :proof-of-possession/status])))
    (is (nil? (get-in entry [:research-provenance :principal/root])))))

(deftest chain-preserves-authenticated-principal-provenance
  (chain/reset-registry!)
  (chain/register-evidence!
   (evidence-with-provenance 1 {:research-verification/status :verified
                                :researcher/authentication-status :authenticated-principal
                                :proof-of-possession/status :verified
                                :principal/root "sha256:alice"}))
  (let [entry (first (:artifacts (chain/build-registry)))]
    (is (= "authenticated-principal" (get-in entry [:research-provenance :researcher/authentication-status])))
    (is (= "sha256:alice" (get-in entry [:research-provenance :principal/root])))))

(deftest chain-mixed-provenance-never-claims-an-authenticated-researcher
  (chain/reset-registry!)
  (chain/register-evidence!
   (evidence-with-provenance 1 {:research-verification/status :verified
                                :researcher/authentication-status :anonymous}))
  (chain/register-evidence!
   (evidence-with-provenance 2 {:research-verification/status :verified
                                :researcher/authentication-status :authenticated-principal
                                :proof-of-possession/status :verified
                                :principal/root "sha256:alice"}))
  (let [registry (chain/build-registry)]
    (is (= "mixed" (get-in registry [:research-provenance/coverage :researcher/authentication-status])))
    (is (nil? (:principal/root registry)))
    (is (= "anonymous" (get-in registry [:artifacts 0 :research-provenance :researcher/authentication-status])))
    (is (= "authenticated-principal" (get-in registry [:artifacts 1 :research-provenance :researcher/authentication-status])))))

(deftest authenticated-wrapper-cannot-upgrade-anonymous-evidence
  (chain/reset-registry!)
  (let [anonymous (evidence-with-provenance 1 {:research-verification/status :verified
                                               :researcher/authentication-status :anonymous})
        wrapped (assoc anonymous :outer-wrapper {:researcher/authentication-status :authenticated-principal
                                                 :principal/root "sha256:wrapper"})]
    (chain/register-evidence! wrapped)
    (let [entry (first (:artifacts (chain/build-registry)))]
      (is (= "anonymous" (get-in entry [:research-provenance :researcher/authentication-status])))
      (is (= "not-established" (get-in entry [:research-provenance :proof-of-possession/status])))
      (is (nil? (get-in entry [:research-provenance :principal/root]))))))

(deftest artifact-entries-have-consistent-ids
  (chain/reset-registry!)
  (chain/register-evidence! (make-sample-evidence 1))
  (chain/register-evidence! (make-sample-evidence 2))
  (let [registry (chain/build-registry)
        ids (map :id (:artifacts registry))]
    (is (= 2 (count ids)))
    (is (apply distinct? ids))
    (is (every? #(re-matches #"evidence-[a-f0-9]+" %) ids))))

;; ── Verification ──────────────────────────────────────────────────────────

(deftest verify-registry-hash-valid
  (chain/reset-registry!)
  (chain/register-evidence! (make-sample-evidence 1))
  (chain/register-evidence! (make-sample-evidence 2))
  (let [registry (chain/build-registry)
        result (chain/verify-registry-hash registry)]
    (is (:valid result))))

(deftest verify-registry-hash-invalid-when-tampered
  (chain/reset-registry!)
  (chain/register-evidence! (make-sample-evidence 1))
  (let [registry (chain/build-registry)
        tampered (assoc registry :evidence-count 999)
        result (chain/verify-registry-hash tampered)]
    (is (not (:valid result)))))

(deftest verify-evidence-in-registry-present
  (chain/reset-registry!)
  (let [ev (make-sample-evidence 1)]
    (chain/register-evidence! ev)
    (let [registry (chain/build-registry)
          result (chain/verify-evidence-in-registry registry (:evidence-hash ev))]
      (is (:present result))
      (is (= (:evidence-hash ev) (get-in result [:entry :evidence-hash]))))))

(deftest verify-evidence-in-registry-absent
  (chain/reset-registry!)
  (let [registry (chain/build-registry)
        result (chain/verify-evidence-in-registry registry "nonexistent-hash")]
    (is (not (:present result)))))

(deftest evidence-chain-integrity-intact
  (chain/reset-registry!)
  (chain/register-evidence! (make-sample-evidence 1))
  (chain/register-evidence! (make-sample-evidence 2))
  (let [registry (chain/build-registry)
        result (chain/evidence-chain-integrity registry)]
    (is (:registry-hash-valid result))
    (is (:all-hashes-registered result))
    (is (:chain-intact result))
    (is (= 2 (:artifact-count result)))))

;; ── Serialization ─────────────────────────────────────────────────────────

(deftest registry-round-trip-json
  (chain/reset-registry!)
  (chain/register-evidence! (make-sample-evidence 1))
  (let [registry (chain/build-registry)
        json-str (chain/registry->json registry)
        re-read (json/read-str json-str)]
    (is (string? json-str))
    (is (= (:schema-version registry) (get re-read "schema-version")))
    (is (= (:run-id registry) (get re-read "run-id")))
    (is (= (:registry-hash registry) (get re-read "registry-hash")))
    (is (= 1 (count (get re-read "artifacts"))))))

;; ── Integration with dispatcher ───────────────────────────────────────────

(deftest dispatcher-registers-evidence-automatically
  (chain/reset-registry!)
  (let [ev (make-sample-evidence 1)]
    (chain/register-evidence! ev)
    (is (= 1 (:evidence-count (chain/registry-status))))
    (let [registry (chain/build-registry)
          entry (first (:artifacts registry))]
      (is (= (:evidence-hash ev) (:evidence-hash entry))))))

;; ── Phase 3: Artifact Registry Integration ───────────────────────────────

(deftest compute-file-sha256-returns-hex
  (chain/reset-registry!)
  (let [registry (chain/build-registry)
        path (chain/write-registry! registry)
        sha (chain/compute-file-sha256 path)]
    (is (string? sha))
    (is (= 64 (count sha)))
    (is (re-matches #"[a-f0-9]+" sha))))

(deftest finalize-and-write-produces-registry-and-entry
  (chain/reset-registry! :run-id "phase3-test")
  (chain/register-evidence! (make-sample-evidence 1))
  (chain/register-evidence! (make-sample-evidence 2))
  (let [{:keys [registry artifact-entry path]} (chain/finalize-and-write! :run-id "phase3-test")]
    (is (map? registry))
    (is (= "evidence-registry.v1" (:schema-version registry)))
    (is (string? (:registry-hash registry)))
    (is (= 2 (:evidence-count registry)))
    (is (string? path))
    (is (.exists (java.io.File. path)))
    ;; artifact entry for test-artifacts.json
    (is (map? artifact-entry))
    (is (= "evidence-registry" (:id artifact-entry)))
    (is (= "evidence-registry" (:kind artifact-entry)))
    (is (string? (:sha256 artifact-entry)))
    (is (string? (:path artifact-entry)))
    (is (= (:registry-hash registry) (:registry-hash artifact-entry)))
    (is (= (:evidence-count registry) (:evidence-count artifact-entry)))))

(deftest finalize-and-write-file-is-valid-json
  (chain/reset-registry!)
  (chain/register-evidence! (make-sample-evidence 1))
  (let [{:keys [path registry]} (chain/finalize-and-write! :run-id "json-test")
        re-read (json/read-str (slurp path))]
    (is (= (:schema-version registry) (get re-read "schema-version")))
    (is (= (:registry-hash registry) (get re-read "registry-hash")))
    (is (= 1 (get re-read "evidence-count")))
    (is (= 1 (count (get re-read "artifacts"))))))

(deftest registry-artifact-entry-nil-when-no-file
  (chain/reset-registry!)
  (let [path (str (evcfg/artifact-dir) "/" chain/evidence-registry-filename)
        f (java.io.File. path)]
    (when (.exists f) (.delete f)))
  (let [registry (chain/build-registry)
        entry (chain/registry-artifact-entry registry)]
    (is (nil? entry) "No artifact entry when evidence-registry.json doesn't exist")))

(deftest registry-artifact-entry-produces-entry-when-file-exists
  (chain/reset-registry!)
  (chain/register-evidence! (make-sample-evidence 1))
  (let [{:keys [registry]} (chain/finalize-and-write!)
        entry (chain/registry-artifact-entry registry)]
    (is (map? entry))
    (is (string? (:sha256 entry)))
    (is (= "evidence-registry" (:id entry)))))

(deftest full-chain-from-evidence-to-artifact-entry
  (chain/reset-registry!)
  (let [ev1 (make-sample-evidence 1)
        ev2 (make-sample-evidence 2)]
    (chain/register-evidence! ev1)
    (chain/register-evidence! ev2)
    (let [{:keys [registry artifact-entry]} (chain/finalize-and-write! :run-id "full-chain")
          integrity (chain/evidence-chain-integrity registry)]
      ;; Evidence chain is intact
      (is (:chain-intact integrity))
      ;; Registry hash is included in the artifact entry
      (is (= (:registry-hash registry) (:registry-hash artifact-entry)))
      ;; Evidence hashes are registered
      (is (some #(= (:evidence-hash ev1) %) (:evidence-hashes registry)))
      (is (some #(= (:evidence-hash ev2) %) (:evidence-hashes registry)))
      ;; Artifact entry sha256 matches file hash
      (let [file-sha (chain/compute-file-sha256 (:path artifact-entry))]
        (is (= file-sha (:sha256 artifact-entry)))))))

;; ── Source Provenance in Cursor ───────────────────────────────────────────

(def ^:private mock-snapshot
  {:cursor/scope :targeted-evidence
   :cursor/final-seq 5
   :cursor/final-self-hash "abcd1234efgh5678"
   :cursor/total-captured 5})

(def ^:private mock-source
  {:git-commit-sha "deadbeef"
   :source/hash "cafebabe"
   :source/hash-algorithm "source-tree-hash.v1.path-content-sha256"
   :source/hash-roots ["src" "protocols_src" "benchmarks"]
   :code-hash "cafebabe"
   :deps-hash "d1e2f3"
   :input-hash "a1b2c3"
   :dirty? false})

(deftest enrich-cursor-data-includes-source-when-provided
  (let [result (chain/enrich-cursor-data mock-snapshot mock-source)]
    (is (contains? result :cursor/source))
    (is (= "deadbeef" (get-in result [:cursor/source :git-commit-sha])))
    (is (= "cafebabe" (get-in result [:cursor/source :source/hash])))
    (is (= "source-tree-hash.v1.path-content-sha256"
           (get-in result [:cursor/source :source/hash-algorithm])))
    (is (= ["src" "protocols_src" "benchmarks"]
           (get-in result [:cursor/source :source/hash-roots])))
    (is (= "cafebabe" (get-in result [:cursor/source :code-hash])))
    (is (= "d1e2f3" (get-in result [:cursor/source :deps-hash])))
    (is (= "a1b2c3" (get-in result [:cursor/source :input-hash])))
    (is (false? (get-in result [:cursor/source :dirty?])))))

(deftest enrich-cursor-data-includes-all-dimension-keys
  (let [result (chain/enrich-cursor-data mock-snapshot mock-source)
        src (:cursor/source result)]
    (is (contains? src :git-commit-sha))
    (is (contains? src :source/hash))
    (is (contains? src :source/hash-algorithm))
    (is (contains? src :source/hash-roots))
    (is (contains? src :code-hash))
    (is (contains? src :deps-hash))
    (is (contains? src :input-hash))
    (is (contains? src :dirty?))))

(deftest enrich-cursor-data-omits-source-when-nil
  (let [result (chain/enrich-cursor-data mock-snapshot nil)]
    (is (not (contains? result :cursor/source)))))

(deftest enrich-cursor-data-preserves-snapshot-fields
  (let [result (chain/enrich-cursor-data mock-snapshot mock-source)]
    (is (= :targeted-evidence (:cursor/scope result)))
    (is (= 5 (:cursor/final-seq result)))
    (is (= "abcd1234efgh5678" (:cursor/final-self-hash result)))
    (is (= 5 (:cursor/total-captured result)))))

(deftest cursor-content-hash-changes-when-source-added
  (let [no-source (chain/enrich-cursor-data mock-snapshot nil)
        with-source (chain/enrich-cursor-data mock-snapshot mock-source)
        h1 (hc/hash-with-intent {:hash/intent :evidence-chain} no-source)
        h2 (hc/hash-with-intent {:hash/intent :evidence-chain} with-source)]
    (is (not= h1 h2) "Adding source provenance changes cursor content hash")))

(deftest cursor-content-hash-changes-when-source-content-changes
  (let [src-a (chain/enrich-cursor-data mock-snapshot
                                        (assoc mock-source :git-commit-sha "aaa" :code-hash "bbb"))
        src-b (chain/enrich-cursor-data mock-snapshot
                                        (assoc mock-source :git-commit-sha "ccc" :code-hash "ddd"))
        h1 (hc/hash-with-intent {:hash/intent :evidence-chain} src-a)
        h2 (hc/hash-with-intent {:hash/intent :evidence-chain} src-b)]
    (is (not= h1 h2) "Different source values produce different cursor hashes")))

(deftest cursor-content-hash-changes-when-dirty-flag-changes
  (let [clean (chain/enrich-cursor-data mock-snapshot (assoc mock-source :dirty? false))
        dirty (chain/enrich-cursor-data mock-snapshot (assoc mock-source :dirty? true))
        h1 (hc/hash-with-intent {:hash/intent :evidence-chain} clean)
        h2 (hc/hash-with-intent {:hash/intent :evidence-chain} dirty)]
    (is (not= h1 h2) "dirty? flag changes cursor content hash")))

(deftest cursor-content-hash-changes-when-diff-hash-added
  (let [no-diff (chain/enrich-cursor-data mock-snapshot (assoc mock-source :dirty? true))
        with-diff (chain/enrich-cursor-data mock-snapshot
                                            (assoc mock-source :dirty? true) "diffhash123")
        h1 (hc/hash-with-intent {:hash/intent :evidence-chain} no-diff)
        h2 (hc/hash-with-intent {:hash/intent :evidence-chain} with-diff)]
    (is (not= h1 h2) "dirty-diff-hash changes cursor content hash")
    (is (= "diffhash123" (get-in with-diff [:cursor/source :dirty-diff-hash])))))

(deftest final-evidence-self-hash-independent-of-cursor-source
  (chain/reset-chain-cursor!)
  (chain/reset-registry!)
  (let [evidence-content {:action {:type :increment :n 1}
                          :after {:counter 1}
                          :before {:counter 0}
                          :result {:ok true}
                          :step 1
                          :block-time 1000}
        raw-ev (ev/make-evidence-record
                {:artifact-kind :transition
                 :step 1
                 :block-time 1000
                 :before {:counter 0}
                 :after {:counter 1}
                 :action {:type :increment :n 1}
                 :result {:ok true}
                 :attribution {:ctx/run-id "source-test"
                               :ctx/scenario-id "sc"
                               :ctx/step 1
                               :ctx/event-id "evt-001"}})
        evidence-hash (hc/hash-with-intent {:hash/intent :evidence-content} evidence-content)
        ev (-> raw-ev
               (assoc :evidence/hash evidence-hash)
               (chain/inject-chain-fields))]
    (chain/register-evidence! ev)
    (let [snap (chain/cursor-snapshot)]
      (is (some? snap))
      (is (= (:cursor/final-self-hash snap)
             (chain/chain-link-hash evidence-hash 1 nil))
          "final-self-hash commits to evidence content, sequence, and predecessor"))
    (is (= 64 (count evidence-hash)) "SHA-256 hex is 64 chars")
    (let [recomputed (hc/hash-with-intent {:hash/intent :evidence-content} evidence-content)]
      (is (= evidence-hash recomputed) "Evidence hash deterministic from content, independent of cursor"))))

(deftest source-provenance-dirty-flag-explicit
  (let [result (chain/enrich-cursor-data mock-snapshot (assoc mock-source :dirty? true))]
    (is (true? (get-in result [:cursor/source :dirty?]))))
  (let [result (chain/enrich-cursor-data mock-snapshot (assoc mock-source :dirty? false))]
    (is (false? (get-in result [:cursor/source :dirty?])))))

(deftest source-provenance-absent-represents-unknown
  (let [result (chain/enrich-cursor-data mock-snapshot nil)]
    (is (not (contains? result :cursor/source))
        "Nil source-provenance (no VCS root) means no :cursor/source key — unknown source")))

(deftest cursor-file-envelope-contains-dimension-mirrors
  (chain/reset-registry!)
  (chain/reset-chain-cursor!)
  (let [ev (-> (ev/make-evidence-record
                {:artifact-kind :transition
                 :step 1 :block-time 1000
                 :before {:counter 0} :after {:counter 1}
                 :action {:type :increment :n 1} :result {:ok true}
                 :attribution {:ctx/run-id "mirror-test"
                               :ctx/scenario-id "sc" :ctx/step 1
                               :ctx/event-id "evt-001"}})
               (assoc :evidence/hash "test-hash-mirror-001")
               (chain/inject-chain-fields))]
    (chain/register-evidence! ev)
    (let [path (chain/write-chain-cursor-final! :dir (str (evcfg/artifact-dir))
                                                :run-id "test-mirror-run"
                                                :allow-dirty? true)
          content (when path (json/read-str (slurp path)))]
      (when (and content (string? (get content "code-hash")))
        (is (string? (get content "source/hash")))
        (is (string? (get content "source/hash-algorithm")))
        (is (vector? (get content "source/hash-roots")))
        (is (string? (get content "code-hash")))
        (is (string? (get content "deps-hash")))
        (is (string? (get content "input-hash"))))))
  (chain/reset-registry!))

;; ── Dirty Policy — tested through pure enrich-cursor-data ─────────────────

(deftest enrich-cursor-data-accepts-dirty-diff-hash
  (let [source (assoc mock-source :dirty? true)
        result (chain/enrich-cursor-data mock-snapshot source "abc123diff")]
    (is (= "abc123diff" (get-in result [:cursor/source :dirty-diff-hash])))
    (is (true? (get-in result [:cursor/source :dirty?])))
    (is (= "deadbeef" (get-in result [:cursor/source :git-commit-sha])))))

(deftest enrich-cursor-data-omits-dirty-diff-hash-when-not-override
  (let [source (assoc mock-source :dirty? true)
        result (chain/enrich-cursor-data mock-snapshot source nil)]
    (is (not (contains? (get result :cursor/source) :dirty-diff-hash))
        "no :dirty-diff-hash without explicit override")))

(deftest cursor-data-contains-source-with-run-config-hash
  (let [enriched (chain/enrich-cursor-data mock-snapshot (assoc mock-source :run-config-hash "run-conf-001"))]
    (is (= "run-conf-001" (get-in enriched [:cursor/source :run-config-hash]))))
  (let [no-run-hash (chain/enrich-cursor-data mock-snapshot mock-source)]
    (is (not (contains? (get no-run-hash :cursor/source) :run-config-hash)))))

;; ── Signature rejection ────────────────────────────────────────────────────

(deftest scenario-chain-finalization-verifies-a-linked-chain
  (let [r1 {:scenario/id "S1" :evidence/hash "content-1"
            :evidence/chain-hash-scheme chain/chain-hash-scheme
            :evidence/chain-seq 1 :evidence/chain-prev-hash nil}
        r1 (assoc r1 :evidence/chain-self-hash
                  (chain/chain-link-hash (:evidence/hash r1) 1 nil))
        r2 {:scenario/id "S1" :evidence/hash "content-2"
            :evidence/chain-hash-scheme chain/chain-hash-scheme
            :evidence/chain-seq 2
            :evidence/chain-prev-hash (:evidence/chain-self-hash r1)}
        r2 (assoc r2 :evidence/chain-self-hash
                  (chain/chain-link-hash (:evidence/hash r2) 2 (:evidence/chain-prev-hash r2)))
        result (chain/build-scenario-chain-finalization
                {:scenario/id "S1" :scenario/input-hash "input-1"
                 :scenario/seq 1 :scenario/status :completed
                 :records [r2 r1]})]
    (is (= :verified (:chain/status result)))
    (is (= :complete (:chain/completeness result)))
    (is (= 2 (:chain/record-count result)))
    (is (= (:evidence/chain-self-hash r2) (:chain/head-hash result)))
    (is (true? (:chain/terminal-unique? result)))))

(deftest scenario-chain-finalization-distinguishes-empty-chain
  (let [result (chain/build-scenario-chain-finalization
                {:scenario/id "S-empty" :scenario/input-hash "input-empty"
                 :scenario/seq 2 :scenario/status :completed :records []})]
    (is (= :empty (:chain/status result)))
    (is (= :complete (:chain/completeness result)))
    (is (zero? (:chain/record-count result)))
    (is (nil? (:chain/head-hash result)))))

(deftest scenario-chain-finalization-rejects-duplicate-sequences
  (let [record {:scenario/id "S1" :evidence/hash "content"
                :evidence/chain-hash-scheme chain/chain-hash-scheme
                :evidence/chain-seq 1 :evidence/chain-prev-hash nil}
        record (assoc record :evidence/chain-self-hash
                      (chain/chain-link-hash (:evidence/hash record) 1 nil))
        result (chain/verify-scenario-chain [record record] :scenario-id "S1")]
    (is (= :invalid (:chain/status result)))
    (is (some #(= :duplicate-sequences (:reason %)) (:chain/errors result)))))

(deftest chain-link-hash-deterministic
  ;; Same inputs always produce the same chain-link hash.
  (let [h1 (chain/chain-link-hash "content-hash-abc" 1 nil)
        h2 (chain/chain-link-hash "content-hash-abc" 1 nil)]
    (is (= h1 h2))
    (is (string? h1))
    (is (= 64 (count h1)) "SHA-256 hex is 64 chars")))

(deftest chain-link-hash-compartment-separates-schemes
  "Different chain-hash-scheme values produce different hashes
   even when all other inputs are identical."
  (let [base-hash (chain/chain-link-hash "test-content" 1 nil)
        alt-hash (hc/hash-with-intent
                  {:hash/intent :evidence-chain-link-v1}
                  {:chain/hash-scheme "link-v2-alt"
                   :evidence/hash "test-content"
                   :evidence/chain-seq 1
                   :evidence/chain-prev-hash nil})]
    (is (not= base-hash alt-hash))))

(deftest inject-chain-fields-missing-evidence-hash
  ;; inject-chain-fields without an :evidence/hash still produces chain fields.
  (chain/reset-chain-cursor!)
  (let [result (chain/inject-chain-fields {:scenario/id "S1"})]
    (is (nil? (:evidence/hash result)))
    (is (= chain/chain-hash-scheme (:evidence/chain-hash-scheme result)))
    (is (= 1 (:evidence/chain-seq result)))
    (is (nil? (:evidence/chain-prev-hash result)))
    (is (string? (:evidence/chain-self-hash result)))))

(deftest inject-chain-fields-monotonic-seq
  ;; Consecutive inject-chain-fields calls produce strictly increasing sequences.
  (chain/reset-chain-cursor!)
  (let [e1 (chain/inject-chain-fields {:evidence/hash "h1"})
        e2 (chain/inject-chain-fields {:evidence/hash "h2"})
        e3 (chain/inject-chain-fields {:evidence/hash "h3"})]
    (is (= 1 (:evidence/chain-seq e1)))
    (is (= 2 (:evidence/chain-seq e2)))
    (is (= 3 (:evidence/chain-seq e3)))
    (is (nil? (:evidence/chain-prev-hash e1)))
    (is (= (:evidence/chain-self-hash e1) (:evidence/chain-prev-hash e2)))
    (is (= (:evidence/chain-self-hash e2) (:evidence/chain-prev-hash e3)))))

(deftest inject-chain-fields-after-reset-restarts-seq
  ;; Resetting the cursor restarts the sequence from 1.
  (chain/reset-chain-cursor!)
  (chain/inject-chain-fields {:evidence/hash "h1"})
  (chain/reset-chain-cursor!)
  (let [e (chain/inject-chain-fields {:evidence/hash "h2"})]
    (is (= 1 (:evidence/chain-seq e)))
    (is (nil? (:evidence/chain-prev-hash e)))))

(deftest evidence-set-reconciliation-requires-exact-identity-sets
  (let [exact (chain/reconcile-evidence-sets
               {:disk-evidence-hashes ["h2" "h1"]
                :registry-evidence-hashes ["h1" "h2"]
                :chain-reachable-hashes ["h2" "h1"]
                :aggregate-declared-hashes ["h1" "h2"]})
        mismatch (chain/reconcile-evidence-sets
                  {:disk-evidence-hashes ["h1" "h2"]
                   :registry-evidence-hashes ["h1"]
                   :chain-reachable-hashes ["h1"]
                   :aggregate-declared-hashes ["h1" "h3"]})]
    (is (= :exact (:reconciliation/status exact)))
    (is (= (chain/evidence-hash-set-root ["h1" "h2"])
           (:evidence/set-root exact)))
    (is (= :mismatch (:reconciliation/status mismatch)))
    (is (= #{"h2"} (:disk-only mismatch)))
    (is (= #{"h2"} (:unreachable mismatch)))
    (is (= #{"h2"} (:undeclared mismatch)))
    (is (= #{"h3"} (:declared-only mismatch)))))

(deftest run-finalization-binds-scenarios-and-exact-reconciliation
  (let [scenario-a {:scenario/id "S-a" :scenario/seq 2
                    :chain/reachable-hashes ["h2"]}
        scenario-b {:scenario/id "S-b" :scenario/seq 1
                    :chain/reachable-hashes ["h1"]}
        result (chain/build-run-evidence-finalization
                {:run/id "run-1"
                 :run/input-commitment "input-root"
                 :run/status :completed
                 :registry/root-hash "registry-root"
                 :scenario-finalizations [scenario-a scenario-b]
                 :disk-evidence-hashes ["h1" "h2"]
                 :registry-evidence-hashes ["h2" "h1"]})]
    (is (= :run-evidence (:finalization/type result)))
    (is (= ["S-b" "S-a"] (mapv :scenario/id (:scenario-finalizations result))))
    (is (= :exact (get-in result [:reconciliation :reconciliation/status])))
    (is (= 2 (:evidence/total-count result)))))

(deftest forensic-policy-distinguishes-required-and-optional-outcomes
  (let [policy {:policy/signature {:required? true
                                   :trusted-signer? true
                                   :allowed-algorithms #{:ed25519}}
                :policy/timestamp {:required? false}
                :policy/registry {:required? true :exact-reconciliation? true}
                :policy/finalization {:required? true :run-complete? true}}
        result (chain/evaluate-forensic-policy
                policy
                {:signature {:present? true :valid? true :trusted? false :algorithm :ed25519}
                 :timestamp {:present? false}
                 :registry {:present? true :valid? true :exact? false}
                 :finalization {:present? false}})]
    (is (false? (:policy/satisfied? result)))
    (is (= :requirement/present-untrusted
           (get-in result [:policy/requirements :signature :requirement/status])))
    (is (= :requirement/not-required
           (get-in result [:policy/requirements :timestamp :requirement/status])))
    (is (= :requirement/present-invalid
           (get-in result [:policy/requirements :registry :requirement/status])))
    (is (= :requirement/missing
           (get-in result [:policy/requirements :finalization :requirement/status])))))

(deftest registry-verification-rejects-an-invalid-signature
  (let [registry {:registry-hash "a-valid-looking-hash"}
        signature {:signature "tampered-signature" :signer "test-key"}
        result (with-redefs [signing/verify-signature (fn [& _] false)]
                 (chain/verify-registry-signature registry signature))]
    (is (false? (:valid result)))
    (is (= :invalid-signature (:reason result)))))

(deftest cursor-verification-rejects-an-invalid-signature
  (let [base {:cursor/scope :targeted-evidence
              :cursor/final-seq 1
              :cursor/final-self-hash "evidence-hash"
              :cursor/total-captured 1}
        signed-hash (hc/hash-with-intent {:hash/intent :evidence-chain} base)
        cursor (assoc base
                      :cursor/signed-hash signed-hash
                      :cursor/forensic {:cursor/signature "tampered-signature"
                                        :cursor/signer "test-key"})
        result (with-redefs [signing/verify-signature (fn [& _] false)]
                 (chain/verify-cursor-signature cursor))]
    (is (false? (:valid result)))
    (is (= :invalid-signature (:reason result)))))

(deftest registry-verification-reports-missing-signature-data
  (let [result (chain/verify-registry-signature {:registry-hash "registry-hash"} {})]
    (is (false? (:valid result)))
    (is (= :missing-signature-data (:reason result)))))

(deftest cursor-verification-reports-missing-signature-data
  (let [cursor {:cursor/scope :targeted-evidence
                :cursor/final-seq 1
                :cursor/final-self-hash "evidence-hash"
                :cursor/total-captured 1}
        result (chain/verify-cursor-signature cursor)]
    (is (false? (:valid result)))
    (is (= :missing-signature-data (:reason result)))))

(deftest cursor-verification-reports-signed-payload-mismatch
  (let [cursor {:cursor/scope :targeted-evidence
                :cursor/final-seq 1
                :cursor/final-self-hash "evidence-hash"
                :cursor/total-captured 1
                :cursor/signed-hash "not-the-reconstructed-hash"
                :cursor/forensic {:cursor/signature "signature"
                                  :cursor/signer "test-key"}}
        result (chain/verify-cursor-signature cursor)]
    (is (false? (:valid result)))
    (is (= :signed-payload-mismatch (:reason result)))))

(deftest forensic-status-fails-when-required-artifacts-are-missing
  (let [dir (str (.toFile (java.nio.file.Files/createTempDirectory
                           "forensic-status-missing"
                           (make-array java.nio.file.attribute.FileAttribute 0))))
        result (chain/forensic-status :dir dir)
        criteria (into {} (map (juxt :criterion identity) (:criteria result)))]
    (is (false? (:all-pass? result)))
    (is (= 2 (:criteria-total result)))
    (is (= :missing-evidence-registry
           (get-in criteria [:registry-hash-verifies :detail :reason])))
    (is (= :missing-chain-cursor
           (get-in criteria [:cursor-verifies :detail :reason])))))

(deftest reconciliation-reports-unreadable-evidence-files
  (let [dir (str (.toFile (java.nio.file.Files/createTempDirectory
                           "reconcile-corrupt"
                           (make-array java.nio.file.attribute.FileAttribute 0))))
        evidence-dir (io/file dir "event-evidence")]
    (.mkdirs evidence-dir)
    (spit (io/file evidence-dir "corrupt.json") "not-json")
    (spit (io/file dir "evidence-registry.json") "{\"evidence-count\": 1}")
    (spit (io/file dir "chain-cursor-final.json") "{\"cursor/final-seq\": 1}")
    (let [result (chain/reconcile-evidence! :artifact-dir dir :throw-on-error false)]
      (is (false? (:reconciled? result)))
      (is (= 1 (count (:parse-errors result))))
      (is (re-find #"Unreadable evidence file corrupt\.json"
                   (first (:errors result)))))))
