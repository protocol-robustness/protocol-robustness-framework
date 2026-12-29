(ns resolver-sim.benchmark.cli-test
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.tools.cli :as cli-opts]
            [resolver-sim.benchmark.cli :as cli]
            [resolver-sim.benchmark.integrity :as integrity]
            [resolver-sim.benchmark.registry :as registry]
            [resolver-sim.io.resource-path :as rp]
            [resolver-sim.io.scenarios :as scenarios]))

(deftest game-theory-strategic-flag-parses-to-strategic
  (testing "the --strategic flag routes the game-theory dispatch to the strategic branch"
    (let [all-opts (into cli/cli-options
                         (get cli/subcommand-options "validate-game-theory"))
          {:keys [options errors]}
          (cli-opts/parse-opts ["--strategic"] all-opts)]
      (is (nil? errors))
      (is (true? (:strategic options))
          "dispatch-game-theory reads :strategic; a mismatch here is the dead-flag regression"))))

(deftest record-history-best-effort-ignores-write-failures
  (testing "History write failures only emit a warning"
    (let [calls (atom [])]
      (with-redefs [registry/record-entry (fn [entry]
                                            (swap! calls conj entry)
                                            (throw (ex-info "boom" {:entry entry})))]
        (is (nil? (#'cli/record-history-best-effort! {:benchmark {:benchmark/id "bm-1"}})))
        (is (= 1 (count @calls)))))))

(deftest benchmark-index-retains-canonical-benchmark-ids
  (let [entries (:benchmarks (#'cli/load-index))
        replay (first (filter #(= :benchmark/prf-yield-partial-fill-v1
                                  (:benchmark/id %))
                              entries))]
    (is replay)
    (is (= "prf-core/prf-yield-partial-fill-v1" (:id replay)))
    (is (= :experimental (:status replay)))
    (is (pos? (:claims replay)))))

(deftest host-supplied-benchmark-index-is-merged-with-default
  (let [prf-id "prf-core/prf-yield-partial-fill-v1"
        prf-default-id "prf-core/researcher-withdrawal-challenge-v1"
        prf-default-manifest (cli/resolve-benchmark-manifest prf-default-id)
        index {:benchmarks [{:id "sew/force-authorisation-custody-v1"
                             :benchmark/id :benchmark/force-authorisation-custody-v1
                             :manifest "resource:packs/sew/force-authorisation-custody-v1.edn"}
                            {:id prf-id
                             :benchmark/id :benchmark/prf-yield-partial-fill-v1
                             :manifest "resource:host/override-prf-yield-partial-fill-v1.edn"}]}]
    (binding [cli/*benchmark-index* index]
      (testing "host-only ids resolve"
        (is (= "resource:packs/sew/force-authorisation-custody-v1.edn"
               (cli/resolve-benchmark-manifest "sew/force-authorisation-custody-v1"))))
      (testing "PRF default ids still resolve"
        (is (some? prf-default-manifest))
        (is (= prf-default-manifest (cli/resolve-benchmark-manifest prf-default-id))))
      (testing "a duplicate :id takes the host entry"
        (is (= "resource:host/override-prf-yield-partial-fill-v1.edn"
               (cli/resolve-benchmark-manifest prf-id)))))))

(deftest benchmark-registry-finds-the-packaged-classpath-root
  (with-redefs [rp/path-exists? #(= "resource:registry.edn" %)]
    (is (= "resource:registry.edn" (#'cli/canonical-registry-location))))
  (is (= "resource:packs/prf-core/registry.edn"
         (rp/pack-registry-path "packs/prf-core/registry.edn"
                                "resource:registry.edn")))
  (is (= "file:packs/prf-core/registry.edn"
         (rp/relative-to "file:registry.edn" "packs/prf-core/registry.edn"))))

(deftest scenario-path-resolves-the-runnable-jar-layout
  (with-redefs [rp/path-exists? #(= "resource:edn/example.edn" %)]
    (binding [scenarios/*scenario-dir* "evaluation/scenarios/edn"]
      (is (= "resource:edn/example.edn"
             (scenarios/scenario-path "example"))))))

(deftest legacy-bundle-hashes-remain-verifiable
  (testing "Legacy bundles with explicit version tags remain verifiable"
    (let [computed-hash "3438c8d9df37a645aae36a977c01c727ccb8fa405e4ed7ae076fc8ad5fd86e43"
          legacy {:benchmark {:benchmark/id :benchmark/test}
                  :metrics {:total 1 :passed 1}
                  :run/manifest {:manifest/version "run-manifest.v1"}
                  :benchmark-certification {:certification-hash "later"}
                  :evidence/commitment-version "bundle-root.v1"
                  :evidence/hash computed-hash}]
      (is (= {:hash-ok? true
              :scheme :legacy-v1
              :computed-hash computed-hash
              :reason :ok}
             (integrity/verify-bundle-hash legacy))))))

(deftest non-interactive-runs-suppress-the-post-run-prompt
  (is (#'cli/interactive-run? true {}))
  (is (not (#'cli/interactive-run? true {:non-interactive true})))
  (is (not (#'cli/interactive-run? false {}))))
