(ns resolver-sim.benchmark.force-authorisation-custody-identity-test
  "Canonical benchmark identity regression tests.
   Verifies that every persisted definition and registry artifact uses the
   PRF-owned benchmark identity, not the legacy Sew-pack identity."
  (:require [clojure.edn :as edn]

            [clojure.test :refer [deftest is]]))

(def canonical-benchmark-path
  "evaluation/benchmarks/packs/prf-core/force-authorisation-custody-v1.edn")

(def prf-registry-path
  "evaluation/benchmarks/packs/prf-core/registry.edn")

(def canonical-registry-path
  "evaluation/benchmarks/registry.edn")

(defn- edn-read [path]
  (edn/read-string (slurp path)))

(deftest canonical-benchmark-uses-prf-identity
  (let [defn (edn-read canonical-benchmark-path)]
    (is (= :benchmark/force-authorisation-custody-v1 (:benchmark/id defn))
        "Canonical ID must be :benchmark/force-authorisation-custody-v1")
    (is (= :protocol/sew (:benchmark/protocol defn))
        "Protocol disclosure must be :protocol/sew")
    (is (= {:provider/id :protocol/sew
            :suite/id :suite/sew-force-authorisation-custody-v1}
           (:benchmark/suite-provider defn))
        "Suite-provider must identify Sew as the implementation supplier")
    (is (some? (:benchmark/capability defn))
        "Capability must be present")
    (is (some? (:benchmark/subject-kind defn))
        "Subject-kind must be present")))

(deftest alias-file-was-removed
  (is (not (.exists (java.io.File. "evaluation/benchmarks/packs/sew/force-authorisation-custody-v1.edn")))
      "Old Sew alias file should have been removed; canonical is in prf-core pack only"))

(deftest registry-has-no-duplicate-canonical
  (let [prf-reg (edn-read prf-registry-path)
        canonical-reg (edn-read canonical-registry-path)]
    (is (some #(= :benchmark/force-authorisation-custody-v1 (:benchmark/id %))
              (:benchmarks prf-reg))
        "PRF-core registry must contain the canonical entry")
    (is (= [:pack/prf-core] (mapv :pack/id (:packs canonical-reg)))
        "Canonical registry must name only present pack registries")))

(deftest canonical-definition-source-is-prf-core
  (let [prf-reg (edn-read prf-registry-path)
        entry (first (filter #(= :benchmark/force-authorisation-custody-v1 (:benchmark/id %))
                             (:benchmarks prf-reg)))]
    (is (= "force-authorisation-custody-v1.edn" (:benchmark/file entry))
        "Registry must point to the prf-core file")
    (is (= :experimental (:benchmark/status entry))
        "Status must match canonical definition")))

(deftest retired-pack-is-not-advertised-by-current-catalogues
  (let [canonical-reg (edn-read canonical-registry-path)
        legacy-index (edn-read "evaluation/benchmarks/BENCHMARKS.edn")]
    (is (not-any? #(= :pack/sew (:pack/id %)) (:packs canonical-reg)))
    (is (every? #(.exists (java.io.File. (:manifest %))) (:benchmarks legacy-index)))))

(deftest canonical-suite-is-prf-owned
  (let [defn (edn-read canonical-benchmark-path)]
    (is (= :suite/force-authorisation-custody-v1 (:benchmark/scenario-suite defn))
        "The canonical suite key must be :suite/force-authorisation-custody-v1")
    (is (= {:provider/id :protocol/sew
            :suite/id :suite/sew-force-authorisation-custody-v1}
           (:benchmark/suite-provider defn))
        "The suite-provider must reference the Sew-specific implementation suite")))

(deftest generic-claims-exist
  (let [claims (edn/read-string (slurp "data/claims/force_authorisation_claims.edn"))]
    (is (= 5 (count claims)) "Expected 5 generic force-authorisation claims")
    (doseq [claim-id [:force-authorisation/scope-enforced
                      :force-authorisation/single-use
                      :force-authorisation/expiry-enforced
                      :force-authorisation/evidence-linkage
                      :force-authorisation/custody-isolation]]
      (is (some #(= claim-id (:claim/id %)) claims)
          (str "Claim " claim-id " must be present in generic claims file")))))
