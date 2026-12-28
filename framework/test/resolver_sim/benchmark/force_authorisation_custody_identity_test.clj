(ns resolver-sim.benchmark.force-authorisation-custody-identity-test
  "Canonical benchmark identity regression tests.
   The force-authorisation-custody-v1 benchmark runs the Sew workload and is
   owned by the Sew repository (its definition and identity checks live in
   extensions/sew-integration-tests `sew-pack-registry-test`). PRF keeps the
   generic force-authorisation claims and must not advertise the benchmark."
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is]]))

(def prf-registry-path
  "evaluation/benchmarks/packs/prf-core/registry.edn")

(def canonical-registry-path
  "evaluation/benchmarks/registry.edn")

(defn- edn-read [path]
  (edn/read-string (slurp path)))

(deftest benchmark-definition-is-not-in-the-prf-pack
  (let [prf-reg (edn-read prf-registry-path)]
    (is (not-any? #(= :benchmark/force-authorisation-custody-v1 (:benchmark/id %))
                  (:benchmarks prf-reg))
        "PRF-core registry must not contain the Sew-owned benchmark")
    (is (not (.exists (java.io.File. "evaluation/benchmarks/packs/prf-core/force-authorisation-custody-v1.edn")))
        "The manifest moved to the Sew repository")))

(deftest canonical-registry-names-only-present-packs
  (let [canonical-reg (edn-read canonical-registry-path)]
    (is (= [:pack/prf-core] (mapv :pack/id (:packs canonical-reg)))
        "Canonical registry must name only present pack registries")))

(deftest retired-pack-is-not-advertised-by-current-catalogues
  (let [canonical-reg (edn-read canonical-registry-path)
        legacy-index (edn-read "evaluation/benchmarks/BENCHMARKS.edn")]
    (is (not-any? #(= :pack/sew (:pack/id %)) (:packs canonical-reg)))
    (is (every? #(.exists (java.io.File. (:manifest %))) (:benchmarks legacy-index)))))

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
