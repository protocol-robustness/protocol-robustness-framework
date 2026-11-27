(ns resolver-sim.research.pro109-partial-fill
  "Bounded PRO-109 partial-fill invariant case over retained local Foundry evidence.

   This is a case-specific adapter, not an invariant DSL or authority artifact.
   It checks retained transition observations and projects the result through
   the existing read-only investigation view."
  (:require [clojure.data.json :as json]
            [clojure.string :as str]
            [resolver-sim.evidence.forensic-graph :as forensic]
            [resolver-sim.evidence.investigation-view :as investigation-view]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as hash-ref])
  (:import [java.nio.file Files Path Paths]))

(def manifest-root "sha256:4a8727f2829917d5c7186b26a0ab2f4b0f5e882151ffd0e3f5b5cb042f773c33")
(def evaluator-revision "pro109-partial-fill-invariants.v1")
(def max-evidence-file-bytes 2000000)
(def orders ["ABC" "ACB" "BAC" "BCA" "CAB" "CBA"])
(def claim-amounts {"A" 35 "B" 21 "C" 14})
(def recipient-addresses {"A" "0x1111111111111111111111111111111111111111"
                          "B" "0x2222222222222222222222222222222222222222"
                          "C" "0x3333333333333333333333333333333333333333"})
(def model-definition
  {:model/version "partial-fill-v3-controlled-local-fixture.v1"
   :request-total 100 :deposited 80 :restricted 10 :funded-claims 70
   :requested-by-claim {"A" 50 "B" 30 "C" 20}
   :allocated-by-claim claim-amounts
   :refund {:amount 10 :beneficiary "C"}
   :execution-boundary "local Foundry call sequence; chain ID 31337"})
(def invariant-definition
  {:predicate/version evaluator-revision
   :predicates [:initial-deposit-equals-restricted-plus-available
                :paid-plus-remaining-funded-liability-equals-70
                :claim-transfer-matches-entitlement-and-occurs-at-most-once
                :failed-transfer-preserves-claim-state
                :restricted-refund-is-separate-and-occurs-at-most-once]
   :evaluation-boundary :every-retained-claim-transition})

(defn- fail! [reason data]
  (throw (ex-info (name reason) (assoc data :reason reason))))

(defn- sha256-ref [^bytes bytes]
  (hash-ref/sha256-ref (canonical/bytes->hex (canonical/hash-bytes bytes))))

(defn- definition-root [schema definition]
  (hash-ref/sha256-ref (canonical/domain-hash schema definition)))

(defn- safe-child ^Path [^Path root relative]
  (let [rel (Paths/get relative (make-array String 0))
        child (.normalize (.resolve root rel))]
    (when (or (.isAbsolute rel) (not (.startsWith child root))
              (some #{"." ".."} (str/split relative #"/")))
      (fail! :unsafe-evidence-path {:path relative}))
    child))

(defn- read-bytes [^Path path]
  (when-not (Files/isRegularFile path (make-array java.nio.file.LinkOption 0))
    (fail! :missing-evidence-file {:path (str path)}))
  (when (> (Files/size path) max-evidence-file-bytes)
    (fail! :evidence-file-too-large {:path (str path)
                                     :max-bytes max-evidence-file-bytes}))
  (let [real (.toRealPath path (make-array java.nio.file.LinkOption 0))]
    (when-not (.startsWith real (.toRealPath (.getParent path)
                                             (make-array java.nio.file.LinkOption 0)))
      (fail! :evidence-path-escape {:path (str path)})))
  (Files/readAllBytes path))

(defn- parse-json [^bytes bytes]
  (json/read-str (String. bytes "UTF-8") :key-fn keyword))

(defn- marker-values [text marker]
  (let [prefix (str marker " ")]
    (->> (str/split-lines text)
         (keep (fn [line]
                 (when-let [index (str/index-of line prefix)]
                   (parse-json (.getBytes (subs line (+ index (count prefix))) "UTF-8")))))
         vec)))

(defn- ensure! [condition reason data]
  (when-not condition (fail! reason data)))

(defn- validate-evidence! [directory]
  (let [root (.normalize (.toAbsolutePath (Paths/get (str directory) (make-array String 0))))
        manifest-bytes (read-bytes (safe-child root "manifest.json"))
        _ (ensure! (= manifest-root (sha256-ref manifest-bytes)) :manifest-pin-mismatch {})
        manifest (parse-json manifest-bytes)
        entries (into {} (map (juxt :path identity) (:files manifest)))
        _ (ensure! (= #{"qualification.log" "qualification-result.json"
                        "accounting-journal.json" "full-stage2-qualification.log"}
                      (set (keys entries))) :evidence-file-coverage {})
        files (into {}
                    (for [[relative expected] entries
                          :let [bytes (read-bytes (safe-child root relative))
                                digest (subs (sha256-ref bytes) (count "sha256:"))]]
                      (do (ensure! (= digest (:sha256 expected)) :evidence-file-digest-mismatch
                                   {:path relative})
                          [relative bytes])))
        source-bytes (read-bytes (safe-child root "PartialFillV3Controlled.t.sol"))
        result (parse-json (get files "qualification-result.json"))
        log (String. ^bytes (get files "qualification.log") "UTF-8")
        source (:sourceTest manifest)]
    (ensure! (= "157cd0e6b8dca873a20c150b3148e66c47d80d08" (:sourceRevision manifest))
             :source-revision-mismatch {:source-revision (:sourceRevision manifest)})
    (ensure! (= "3a9432d34242b1028be152470d5187c9adce305ab47d5ec79294fc136e6b980b"
                (:sha256 source)) :source-test-digest-mismatch {})
    (ensure! (= (:sha256 source) (subs (sha256-ref source-bytes) (count "sha256:")))
             :source-test-body-mismatch {})
    (ensure! (= (:sourceRevision manifest) (:sourceRevision result)) :result-source-revision-mismatch {})
    (ensure! (= (:sha256 source) (:sourceTestSha256 result)) :result-source-test-mismatch {})
    (ensure! (= (sha256-ref (get files "qualification.log"))
                (str "sha256:" (:rawLogSha256 result))) :result-log-mismatch {})
    {:root root :manifest manifest :files files :result result :log log
     :source-body (String. ^bytes source-bytes "UTF-8")
     :manifest-root manifest-root
     :artifact-roots (assoc (into {} (map (fn [[path bytes]] [path (sha256-ref bytes)]) files))
                            "manifest.json" (sha256-ref manifest-bytes)
                            "PartialFillV3Controlled.t.sol" (sha256-ref source-bytes))}))

(defn- check-transitions! [steps summary order index]
  (ensure! (= order (:order summary)) :permutation-order-mismatch {:order order})
  (let [order-steps (subvec steps (* index 3) (+ (* index 3) 3))
        identity (:executionIdentity summary)
        claimants (mapv str order)]
    (ensure! (= 3 (count order-steps)) :transition-coverage-missing {:order order})
    (doseq [[i [step claimant]] (map-indexed vector (map vector order-steps claimants))
            :let [paid (+ (:aliceBalance step) (:bobBalance step) (:carolBalance step))
                  liability (:outstandingLiability step)]]
      (ensure! (= identity (:executionIdentity step)) :execution-identity-mismatch {:order order})
      (ensure! (= (inc i) (:step step)) :transition-order-mismatch {:order order :step i})
      (ensure! (= claimant (:claim step)) :claim-order-mismatch {:order order :step i})
      (ensure! (= 10 (:reserveBalance step)) :restricted-reserve-changed {:order order :step i})
      (ensure! (= 70 (+ paid liability)) :funded-liability-invariant-failed
               {:order order :step (inc i) :paid paid :liability liability})
      (ensure! (= (:claimedAmount step) paid) :claimed-total-mismatch {:order order :step (inc i)})
      (ensure! (= (reduce + 0 (map claim-amounts (take (inc i) claimants)))
                  paid) :paid-claim-projection-mismatch {:order order :step (inc i)}))
    (ensure! (= 70 (:claimedAmount summary)) :terminal-paid-mismatch {:order order})
    (ensure! (= 0 (:outstandingLiability summary)) :terminal-liability-mismatch {:order order})
    (ensure! (= 3 (:claimedCount summary)) :terminal-claim-count-mismatch {:order order})
    (ensure! (= 0 (:allocatorBalance summary) (:reserveBalance summary))
             :terminal-custody-mismatch {:order order})
    order-steps))

(defn- rooted-state [state]
  {:state state
   :state/root (definition-root "prf.pro109.partial-fill-economic-state.v1" state)})

(defn- failed-transfer-witness
  [source-body log retry-steps failure-record failure-terminal]
  (let [source-required ["token.setRejectTransfers(true);"
                         "function _runClaimPermutation(uint8 first, uint8 second, uint8 third, string memory order) private {\n        _assure(); _fund(); _activate();"
                         "function test_FailedTransferThenUnrelatedClaimsAndRetry() public {\n        _assure(); _fund(); _activate();"
                         "abi.encode(\"partial-fill-v3-adversarial-order.v1\", OP, \"failed-A-then-BCA\")"
                         "vm.expectRevert(bytes(\"controlled transfer rejection\"));"
                         "_withdraw(0, 35);"
                         "string memory beforeFailure = _failedBoundaryStateJson();"
                         "string memory afterFailure = _failedBoundaryStateJson();"
                         "assertEq(keccak256(bytes(afterFailure)), keccak256(bytes(beforeFailure)), \"failed transfer changed claim state\");"
                         "PARTIAL_FILL_FAILED_TRANSITION_JSON"
                         "assertFalse(allocator.consumed(OP, 0));"
                         "_claimOrderStep(1, executionIdentity, 1);"
                         "_claimOrderStep(2, executionIdentity, 2);"
                         "_claimOrderStep(0, executionIdentity, 3);"]
        _ (ensure! (every? #(str/includes? source-body %) source-required)
                   :failed-transfer-source-witness-missing {})
        _ (ensure! (re-find #"(?m)^\s*\[PASS\] test_FailedTransferThenUnrelatedClaimsAndRetry\(\)" log)
                   :failed-transfer-test-not-passed {})
        _ (ensure! (and (= "failed-transfer" (:case failure-record))
                        (= "controlled transfer rejection" (:reason failure-record)))
                   :failed-transfer-action-record-mismatch {})
        transition-records (marker-values log "PARTIAL_FILL_FAILED_TRANSITION_JSON")
        _ (ensure! (= 1 (count transition-records)) :failed-transfer-transition-record-count
                   {:count (count transition-records)})
        transition (first transition-records)
        retry-identity (:executionIdentity failure-terminal)
        _ (ensure! (and (string? retry-identity)
                        (= retry-identity (:executionIdentity transition))
                        (every? #(= retry-identity (:executionIdentity %)) retry-steps))
                   :failed-transfer-retry-identity-mismatch {})
        _ (ensure! (and (= "failed-transfer" (:case transition))
                        (= (:reason failure-record) (:reason transition))
                        (= "A" (:attemptedClaim transition))
                        (= 35 (:attemptedAmount transition)))
                   :failed-transfer-attempt-mismatch {})
        before (:before transition)
        after (:after transition)
        expected-state {:reserveBalance 10 :allocatorBalance 70 :aliceBalance 0 :bobBalance 0
                        :carolBalance 0 :claimedAmount 0 :claimedCount 0
                        :outstandingLiability 70 :aliceClaimConsumed false}
        economic-state #(dissoc % :stateDigest)
        _ (ensure! (and (map? before) (map? after)
                        (every? #(contains? before %) (keys expected-state))
                        (every? #(contains? after %) (keys expected-state)))
                   :failed-transfer-boundary-state-missing {})
        _ (ensure! (= expected-state (economic-state before) (economic-state after))
                   :failed-transfer-economic-state-changed
                   {:expected expected-state :before before :after after})
        before-root (rooted-state before)
        after-root (rooted-state after)
        action {:action/type :withdraw
                :action/claimant "A"
                :action/amount 35
                :action/outcome :reverted
                :action/reason "controlled transfer rejection"
                :action/execution-identity retry-identity
                :action/evidence-source :pinned-fixture-test-and-passing-run}
        action-root (definition-root "prf.pro109.partial-fill-failed-action.v1" action)
        witness-body {:witness/schema "prf.pro109.partial-fill-failed-transition.v1"
                      :witness/reconstruction :retained-immediate-same-invocation-snapshots
                      :witness/before before-root :witness/action action
                      :witness/action-root action-root :witness/after after-root
                      :witness/equality? (= before after)
                      :witness/limitations ["The pinned fixture emits the immediate before/after economic snapshots in the same invocation and the verifier independently compares every retained economic field."
                                            "The full EVM state digest remains an emitted consistency field; this verifier does not recompute storage outside the retained economic projection."]}]
    {:witness (assoc witness-body :witness/root
                     (definition-root "prf.pro109.partial-fill-failed-transition.v1" witness-body))
     :action action :before before-root :after after-root}))

(defn- mutant-witness [source-root]
  (let [before {:paid 0 :remaining-liability 70 :claim-consumed? false}
        action {:type :failed-transfer :claimant "A" :amount 35
                :synthetic-mutant :consume-claim-and-decrement-liability}
        after {:paid 0 :remaining-liability 35 :claim-consumed? true}
        failed? (not= 70 (+ (:paid after) (:remaining-liability after)))
        body {:schema "prf.pro109.partial-fill-fault-witness.v1"
              :source-root source-root :evaluator evaluator-revision
              :model-root (definition-root "prf.pro109.partial-fill-model.v1" model-definition)
              :predicate-root (definition-root "prf.pro109.partial-fill-predicates.v1"
                                invariant-definition)
              :predicate "paid + remaining funded claimant liability = 70"
              :before before :action action :after after
              :failed-predicate :funded-liability-conservation
              :classification :falsified-by-reproducible-counterexample
              :earliest-divergence {:transition-index 1 :ordering :single-synthetic-transition}
              :observed-paid 0 :expected-total 70 :actual-total 35
              :scope "synthetic mutant transition; not observed protocol behaviour"}]
    (ensure! failed? :synthetic-mutant-did-not-falsify {})
    (assoc body :witness/root
           (hash-ref/sha256-ref (canonical/domain-hash "prf.pro109.partial-fill-fault-witness.v1" body)))))

(defn- verify!
  "Verify the fixed PRO-109 retained corpus and return a read-only projection."
  [directory]
  (let [{:keys [manifest result log artifact-roots source-body]} (validate-evidence! directory)
        steps (marker-values log "PARTIAL_FILL_ORDER_STEP_JSON")
        summaries (marker-values log "PARTIAL_FILL_ORDER_JSON")
        transfer-sets (marker-values log "PARTIAL_FILL_ORDER_TRANSFERS_JSON")
        funding (first (marker-values log "PARTIAL_FILL_V3_FUNDING_JSON"))
        identities (first (marker-values log "PARTIAL_FILL_V3_IDENTITY_JSON"))
        failed (first (marker-values log "PARTIAL_FILL_ADVERSARIAL_JSON"))
        failure-terminals (marker-values log "PARTIAL_FILL_ADVERSARIAL_TERMINAL_JSON")
        adversarial (subvec steps 18)
        _ (ensure! (= 21 (count steps)) :transition-coverage-missing {:expected 21 :actual (count steps)})
        _ (ensure! (= 6 (count summaries)) :permutation-coverage-missing {})
        _ (ensure! (= 7 (count transfer-sets)) :transfer-coverage-missing {})
        _ (ensure! (= 1 (count failure-terminals)) :failed-transfer-terminal-coverage-mismatch {})
        _ (ensure! (= [80 10 70] [(:observedTransferAmount funding)
                                  (:protectedCapital funding) (:availableCapital funding)])
                   :funding-boundary-mismatch {})
        _ (ensure! (= 80 (+ (:protectedCapital funding) (:availableCapital funding)))
                   :initial-funding-conservation-failed {})
        checked (mapv (fn [i order]
                        (check-transitions! steps (nth summaries i) order i))
                      (range 6) orders)
        failed-witness (failed-transfer-witness source-body log adversarial failed
                                                (first failure-terminals))
        _ (doseq [[order stored computed] (map vector orders (:permutationMatrix result) checked)]
            (ensure! (= order (:order stored)) :persisted-result-order-mismatch {:order order})
            (ensure! (= computed (:intermediateStates stored))
                     :persisted-result-transition-mismatch {:order order})
            (ensure! (= (:terminalProjectionRoot (nth summaries (.indexOf orders order)))
                        (:terminalProjectionRoot stored))
                     :persisted-result-terminal-mismatch {:order order}))
        allocator (str/lower-case (:allocator identities))
        reserve (str/lower-case (:reserve identities))
        _ (doseq [[index order] (map-indexed vector orders)
                  :let [transfers (nth transfer-sets index)
                        claims (subvec (vec transfers) 0 3)
                        refund (nth transfers 3)]]
            (ensure! (= 4 (count transfers)) :claim-transfer-coverage-mismatch {:order order})
            (doseq [[transfer claimant] (map vector claims (map str order))]
              (ensure! (= allocator (str/lower-case (:from transfer)))
                       :claim-transfer-source-mismatch {:order order})
              (ensure! (= (str/lower-case (recipient-addresses claimant))
                          (str/lower-case (:to transfer)))
                       :claim-transfer-beneficiary-mismatch {:order order :claim claimant})
              (ensure! (= (claim-amounts claimant) (:amount transfer))
                       :claim-transfer-amount-mismatch {:order order :claim claimant}))
            (ensure! (and (= reserve (str/lower-case (:from refund)))
                          (= (str/lower-case (recipient-addresses "C"))
                             (str/lower-case (:to refund)))
                          (= 10 (:amount refund)))
                     :restricted-refund-mismatch {:order order}))
        terminal-roots (set (map :terminalProjectionRoot summaries))
        _ (ensure! (= 1 (count terminal-roots)) :terminal-projection-divergence {})
        _ (ensure! (= ["B" "C" "A"] (mapv :claim adversarial)) :retry-transition-coverage-mismatch {})
        _ (ensure! (every? #(= 70 (+ (:claimedAmount %) (:outstandingLiability %))) adversarial)
                   :retry-liability-invariant-failed {})
        retry-transfers (nth transfer-sets 6)
        _ (ensure! (= 4 (count retry-transfers)) :retry-transfer-coverage-mismatch {})
        _ (doseq [[transfer claimant] (map vector (subvec (vec retry-transfers) 0 3) ["B" "C" "A"])]
            (ensure! (and (= allocator (str/lower-case (:from transfer)))
                          (= (str/lower-case (recipient-addresses claimant))
                             (str/lower-case (:to transfer)))
                          (= (claim-amounts claimant) (:amount transfer)))
                     :retry-transfer-mismatch {:claim claimant}))
        _ (let [refund (nth retry-transfers 3)]
            (ensure! (and (= reserve (str/lower-case (:from refund)))
                          (= (str/lower-case (recipient-addresses "C"))
                             (str/lower-case (:to refund)))
                          (= 10 (:amount refund)))
                     :retry-refund-mismatch {}))
        source-root (get artifact-roots "qualification-result.json")
        witness (mutant-witness source-root)
        report-body {:schema "prf.pro109.partial-fill-verification.v1"
                     :evaluator evaluator-revision :source-root source-root
                     :model model-definition
                     :model-root (definition-root "prf.pro109.partial-fill-model.v1" model-definition)
                     :predicate invariant-definition
                     :predicate-root (definition-root "prf.pro109.partial-fill-predicates.v1"
                                       invariant-definition)
                     :source-revision (:sourceRevision manifest)
                     :source-test-sha256 (get-in manifest [:sourceTest :sha256])
                     :coverage {:permutations orders :transition-count (count steps)
                                :failed-transfer-retry true}
                     :classification :supported-on-enumerated-corpus
                     :failed-transfer-witness (:witness failed-witness)
                     :synthetic-counterexample witness
                     :limitations ["Synthetic three-claim fixture on local chain 31337 only."
                                   "Foundry call histories are not separate mined receipts."
                                   "This bounded corpus is not a universal proof or production defect claim."
                                   "Failed-transfer verification compares immediate retained economic snapshots from the same invocation; the full EVM state digest is not independently recomputed."
                                   "Source authenticity is not established by local digest consistency."]}
        report-root (hash-ref/sha256-ref
                     (canonical/domain-hash "prf.pro109.partial-fill-verification.v1" report-body))
        qualified-roots (assoc artifact-roots "pro109-verification-report" report-root)
        subject {:subject/kind :research/partial-fill-invariant-case
                 :subject/root (get qualified-roots "accounting-journal.json")}
        artifacts (mapv (fn [[path root]]
                          {:artifact/kind :research/partial-fill-evidence
                           :artifact/root root :artifact/availability :available
                           :artifact/declared-trust-class :locally-consistent
                           :artifact/source-reference path}) qualified-roots)
        operation {:operation/kind :research/fixed-corpus-replay
                   :operation/root (get artifact-roots "qualification.log")
                   :operation/status :succeeded}
        verification {:verification/report-root report-root
                      :verification/validator-id :research/pro109-partial-fill-evaluator
                      :verification/status :passed
                      :verification/source-roots (vec (sort (vals artifact-roots)))
                      :verification/achieved-scope ["six claim-order transition traces"
                                                    "failed transfer and retry transition trace"
                                                    "synthetic liability-consumption mutant"]
                      :verification/limitations (:limitations report-body)}
        result-root (get artifact-roots "qualification-result.json")
        finding {:finding/id (str "pro109-partial-fill-" (subs (subs result-root 7) 0 16))
                 :finding/source-root source-root :finding/subject-root (:subject/root subject)
                 :finding/reason :research/partial-fill-invariant-evaluation
                 :finding/classification :research/bounded-corpus-result
                 :finding/status :supported-on-enumerated-corpus}
        graph {:adapter-id :research/pro109-partial-fill :adapter-version 1
               :artifact-roots (vec (sort (vals qualified-roots)))
               :nodes [(forensic/build-forensic-evidence-node
                        {:subject subject :role :observed :visibility :commitment-only
                         :causal-parent-roots (vec (sort (vals qualified-roots)))})]}
        projection (investigation-view/build-investigation-view
                    {:subject subject :finding finding :operation operation :artifacts artifacts
                     :verification [verification] :graph graph
                     :causality []
                     :execution {:execution/status :succeeded
                                 :execution/evidence-roots (vec (sort (vals qualified-roots)))}
                     :reproduction {:reproduction/status :passed
                                    :reproduction/command "bb research:pro109:verify"
                                    :reproduction/input-roots (vec (sort (vals qualified-roots)))
                                    :reproduction/result-root report-root}
                     :limitations (:limitations report-body)})]
    (ensure! (:projection/valid? projection) :investigation-projection-invalid
             {:issues (:projection/issues projection)})
    {:status :passed :classification :supported-on-enumerated-corpus
     :verification report-body :verification/root report-root
     :fault-witness witness :projection projection
     :transition-count (count steps) :permutation-count (count checked)}))

(defn verify
  "Verify the fixed corpus. Missing required observations are returned as
   blocked; integrity and semantic mismatches are returned as failed."
  [directory]
  (try
    (verify! directory)
    (catch clojure.lang.ExceptionInfo error
      (let [reason (:reason (ex-data error))
            blocked? (contains? #{:missing-evidence-file :transition-coverage-missing
                                  :permutation-coverage-missing :transfer-coverage-missing
                                  :claim-transfer-coverage-mismatch :retry-transfer-coverage-mismatch}
                                reason)]
        {:status (if blocked? :blocked :failed)
         :classification (if blocked? :unresolved/blocked :invalid-evidence)
         :issues [reason]
         :limitations [(if blocked?
                         "Required retained evidence is missing; affected predicates are not-run."
                         "Evidence or invariant verification failed; no supported result is emitted.")]}))))

(defn -main [& args]
  (let [directory (or (first args) "examples/partial-fill/pro109/evidence")
        result (verify directory)]
    (println (json/write-str (cond-> {:status (name (:status result))
                                      :classification (subs (str (:classification result)) 1)}
                               (:verification/root result)
                               (assoc :verification-root (:verification/root result)
                                      :verification (:verification result)
                                      :fault-witness (:fault-witness result)
                                      :investigation-view (get-in result [:projection :projection/view]))
                               (:issues result) (assoc :issues (:issues result))
                               (:limitations result) (assoc :limitations (:limitations result)))))
    (when (not= :passed (:status result))
      (System/exit (if (= :blocked (:status result)) 2 1)))))
