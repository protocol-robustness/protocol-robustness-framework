(ns resolver-sim.research.pro109-partial-fill-test
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [resolver-sim.research.pro109-partial-fill :as pro109])
  (:import [java.nio.file Files StandardCopyOption]))

(defn- evidence-dir []
  (let [test-file (-> (io/resource "resolver_sim/research/pro109_partial_fill_test.clj")
                      .toURI java.io.File.)
        repo-root (-> test-file .toPath .getParent .getParent .getParent .getParent)]
    (str (.resolve repo-root "examples/partial-fill/pro109/evidence"))))

(defn- copied-evidence []
  (let [target (Files/createTempDirectory "pro109-evidence-"
                                          (make-array java.nio.file.attribute.FileAttribute 0))
        source (java.io.File. (evidence-dir))]
    (doseq [file (.listFiles source)]
      (Files/copy (.toPath file) (.resolve target (.getName file))
                  (into-array StandardCopyOption [StandardCopyOption/REPLACE_EXISTING])))
    target))

(deftest fixed-partial-fill-corpus-projects-and-falsifies-mutant
  (let [result (pro109/verify (evidence-dir))
        view (get-in result [:projection :projection/view])
        witness (:fault-witness result)
        failed-witness (get-in result [:verification :failed-transfer-witness])]
    (is (= :supported-on-enumerated-corpus (:classification result)))
    (is (= 21 (:transition-count result)))
    (is (= 6 (:permutation-count result)))
    (is (= "prf.investigation-view.v1" (get-in view [:view/schema])))
    (is (= :not-performed (:view/evidence-authentication view)))
    (is (= :supported-on-enumerated-corpus (get-in view [:view/finding :finding/status])))
    (is (= 70 (:expected-total witness)))
    (is (= 35 (:actual-total witness)))
    (is (= 1 (get-in witness [:earliest-divergence :transition-index])))
    (is (= "synthetic mutant transition; not observed protocol behaviour" (:scope witness)))
    (is (= "sha256:2ae90abb508da35a1e101f607b025b5500869bfe4b52c860aa755cf0d4684e6e"
           (:witness/root witness)))
    (is (= "sha256:cbb9dcaca58b5aa551d764f0407cb1f81235a4b430987c8f8ba788ffa4926ce7"
           (:verification/root result)))
    (is (= true (:witness/equality? failed-witness)))
    (is (= :retained-immediate-same-invocation-snapshots
           (:witness/reconstruction failed-witness)))
    (is (= "A" (get-in failed-witness [:witness/action :action/claimant])))
    (is (= 35 (get-in failed-witness [:witness/action :action/amount])))
    (is (re-matches #"0x[0-9a-f]{64}"
                    (get-in failed-witness [:witness/action :action/execution-identity])))
    (is (= (get-in failed-witness [:witness/before :state/root])
           (get-in failed-witness [:witness/after :state/root])))
    (is (= {:reserveBalance 10 :allocatorBalance 70 :aliceBalance 0 :bobBalance 0
            :carolBalance 0 :claimedAmount 0 :claimedCount 0 :outstandingLiability 70
            :aliceClaimConsumed false}
           (dissoc (get-in failed-witness [:witness/before :state]) :stateDigest)))
    (is (= (get-in failed-witness [:witness/before :state])
           (get-in failed-witness [:witness/after :state])))
    (is (= 100 (get-in result [:verification :model :request-total])))
    (is (= {"A" 50 "B" 30 "C" 20}
           (get-in result [:verification :model :requested-by-claim])))))

(deftest pinned-evidence-source-and-coverage-fail-closed
  (testing "the bundled source body must match its independently pinned digest"
    (let [directory (copied-evidence)
          source (.resolve directory "PartialFillV3Controlled.t.sol")]
      (spit (.toFile source) (str (slurp (.toFile source)) "\n// tampered\n"))
      (let [result (pro109/verify (str directory))]
        (is (= :failed (:status result)))
        (is (= [:source-test-body-mismatch] (:issues result))))))
  (testing "a missing transition fails instead of retaining the producer's pass flag"
    (let [directory (copied-evidence)
          log (.resolve directory "qualification.log")]
      (spit (.toFile log) (str/replace (slurp (.toFile log))
                                       "PARTIAL_FILL_ORDER_STEP_JSON" "PARTIAL_FILL_ORDER_OBSERVATION_JSON"))
      (is (= :failed (:status (pro109/verify (str directory)))))))
  (testing "an absent retained observation is blocked and not reported as passing"
    (let [directory (copied-evidence)]
      (Files/delete (.resolve directory "qualification.log"))
      (let [result (pro109/verify (str directory))]
        (is (= :blocked (:status result)))
        (is (= :unresolved/blocked (:classification result)))))))
