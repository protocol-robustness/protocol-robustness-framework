(ns resolver-sim.research.eas04-forensic-fixture-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [clojure.data.json :as json]
            [resolver-sim.accounting.partial-fill-review :as accounting]
            [resolver-sim.pro-rata.exact-verifier :as exact]))

(def investigator-input
  (delay (edn/read-string (slurp "examples/researcher-incentive/eas-04/investigator-input.edn"))))
(def evidence-pin "sha256:48afd9aa8553076ba24b017344d07dc3cb7fa2756a5e591caf4f2881feb05798")
(def retained-evidence
  (delay (accounting/load-evidence! "examples/partial-fill/evidence/v3-live-context"
                                    evidence-pin)))

(deftest independent-investigator-reconstructs-the-pinned-allocation
  ;; This path reads investigator inputs and retained evidence only. The
  ;; simulator-only oracle-control fixture is deliberately not loaded here.
  (let [{:keys [economic-domain proposals]} @investigator-input
        {:keys [gross available restricted requested]} economic-domain
        reconstruction (exact/reconstruct
                        {:amount available :rounding :floor-with-largest-remainder
                         :ordering-policy :input-order :cap-treatment :unallocated
                         :items requested})
        expected (into {} (map (fn [[id row]] [id (:allocated row)]) (:rows reconstruction)))
        candidate-a (first proposals)
        candidate-b (second proposals)
        sum-a (reduce + (vals (:allocation candidate-a)))
        sum-b (reduce + (vals (:allocation candidate-b)))
        manifest-before (:manifest-bytes @retained-evidence)
        retained (accounting/statement @retained-evidence :allocation)
        generated (accounting/statement @retained-evidence :allocation true nil)
        report (accounting/verify-statement @retained-evidence generated)
        manifest-after (:manifest-bytes @retained-evidence)
        disk-manifest-before (slurp "examples/partial-fill/evidence/v3-live-context/manifest.json")
        _ (accounting/evidence-material @retained-evidence)
        disk-manifest-after (slurp "examples/partial-fill/evidence/v3-live-context/manifest.json")]
    (is (= {:claim-a 35 :claim-b 21 :claim-c 14} expected))
    (is (= expected (:allocation candidate-a)))
    (is (= gross (+ sum-a (- restricted (:restricted-use candidate-a)))))
    (is (= gross sum-b))
    (is (= restricted (:restricted-use candidate-b)))
    (is (= [35 21 14] (mapv :allocated (:rows retained))))
    (is (true? (get-in report [:checks :conservation])))
    (is (false? (get-in report [:checks :restricted-capital])))
    (is (false? (:eligible? report)))
    (is (= (seq manifest-before) (seq manifest-after)))
    (is (= disk-manifest-before disk-manifest-after))))

(deftest retained-recovery-fixture-distinguishes-semantic-and-byte-replay-equality
  (let [recovery (:recovery @investigator-input)
        phases (:accounting-phases @investigator-input)
        retained-readme (String. ^bytes (get-in @retained-evidence
                                                [:files "recovery/README.md"]) "UTF-8")
        rust-replay (json/read-str (String. ^bytes (get-in @retained-evidence
                                                          [:files "recovery/recovery-replay.json"])
                                           "UTF-8")
                                   :key-fn keyword)
        clojure-replay (json/read-str (String. ^bytes (get-in @retained-evidence
                                                              [:files "recovery/recovery-clojure-replay.json"])
                                               "UTF-8")
                                      :key-fn keyword)
        proof-verification (json/read-str (String. ^bytes (get-in @retained-evidence
                                                                  [:files "recovery/proof-verification.json"])
                                                   "UTF-8")
                                          :key-fn keyword)
        foundry-source (String. ^bytes (get-in @retained-evidence
                                               [:files "PartialFillV3Controlled.t.sol"])
                                "UTF-8")
        blocked-finalization-log (String. ^bytes
                                         (get-in @retained-evidence
                                                 [:files "recovery/blocked-finalization-test.log"])
                                         "UTF-8")
        assessment (accounting/recovery-assessment @retained-evidence)]
    (is (= [:starting :validation :progression :recovery-start :recovery-closing]
           (mapv :phase phases)))
    (is (= 81 (:gross-reserve recovery)))
    (is (= 11 (+ (:protected-capital recovery) (:separate-active-hold recovery))))
    (is (= 70 (:available-capital recovery)))
    (is (= :blocked-without-state-change (:finalization recovery)))
    (is (false? (:obligation-reset? recovery)))
    (is (re-find #"captured state digest is unchanged" retained-readme))
    (is (re-find #"11 units remain in reserve custody" retained-readme))
    (is (= rust-replay clojure-replay))
    ;; The replay maps are semantically equal while their serialized bytes
    ;; differ. The retained flag matches byte identity, but does not declare
    ;; whether that or semantic equality is intended.
    (is (re-find #"beforeBlockedFinalization = _digest\(\)" foundry-source))
    (is (re-find #"operator\.finalizeProtectedCapital\(\);" foundry-source))
    (is (re-find #"assertEq\(_digest\(\), beforeBlockedFinalization\)" foundry-source))
    (is (re-find #"\[PASS\] test_RecoveryWithFreshV3Proof\(\)" blocked-finalization-log))
    (is (false? (get-in proof-verification [:sourceReplay :equal])))
    (is (= :unresolved (:status assessment)))
    (is (true? (get-in assessment [:checks :context-and-witness])))
    (is (true? (get-in assessment [:checks :reserve-binding])))
    (is (true? (get-in assessment [:checks :proof-snapshot])))
    (is (true? (get-in assessment [:checks :replay-operation])))
    (is (true? (get-in assessment [:checks :replay-reserve-commitment])))
    (is (true? (get-in assessment [:checks :replay-entitlements])))
    (is (true? (get-in assessment [:checks :rust-clojure-replay-semantic-equal])))
    (is (false? (get-in assessment [:checks :rust-clojure-replay-byte-equal])))
    (is (true? (get-in assessment [:checks :recorded-replay-equal-matches-byte-identity])))
    (is (true? (get-in assessment [:checks :foundry-qualification-passed])))
    (is (true? (:foundry-finalization-attempted? assessment)))
    (is (true? (:actual-source-replay-equal? assessment)))
    (is (false? (:actual-source-replay-byte-equal? assessment)))
    (is (false? (:recorded-source-replay-equal? assessment)))
    (is (true? (:recorded-source-replay-matches-byte-identity? assessment)))
    (is (false? (:recorded-source-replay-matches-semantic-equality? assessment)))
    (is (contains? (set (:issues assessment)) :source-replay-equality-semantics-ambiguous))
    (is (contains? (set (:issues assessment)) :recovery-outcome-scope-ambiguous))))

(deftest missing-and-unreadable-evidence-fail-closed
  (let [material @retained-evidence
        missing (update material :files dissoc "transfers.json")
        unreadable (assoc-in material [:files "transfers.json"] (.getBytes "{" "UTF-8"))]
    (is (thrown? Exception (accounting/evidence-material missing)))
    (is (thrown? Exception (accounting/evidence-material unreadable)))))
