(ns resolver-sim.scenario.suites
  "Named deterministic scenario collections for run-collection.
   Scenario IDs are resolved to file paths via resolver-sim.io.scenarios/scenario-path.

   THREE GROUPING CONCEPTS exist in this codebase.
   They differ in registration, execution model, and purpose:

   ─────────────────────────────────────────────────────────────────
   SUITE  (run:scenario:suite)
     Registered, curated scenario ID list in `suites` (this file).
     Executes in a single Clojure process via run-collection.
     Used by: CI gates, golden report refresh, coverage tiers.
     Examples: :yield-provider-scenarios, :eas-08-withdrawal-challenge
     Keyword namespace: bare keywords (no prefix).

   BENCHMARK PACK SUITE  (bb benchmark:run)
     Same registry as suites but kept in `pack-suites` to avoid
     duplicate scenario-id validation errors.  Referenced by
     benchmark pack manifests via :benchmark/scenario-suite.
     Executes inside a benchmark evidence bundle.
     Keyword namespace: :suite/ prefix (e.g. :suite/yield-provider-scenarios).

   SEARCH  (run:scenario:search)
     NOT a registered grouping.  Ad-hoc text search across all scenario
     file paths and contents (case-insensitive substring).  Executes
     each match in a separate subprocess.  Results are not suitable
     for canonical CI, benchmark definitions, or published evidence.
     No file in this namespace implements search logic;
     the selector runs entirely in bb.edn.

   ─────────────────────────────────────────────────────────────────
   Generic registry only: protocol-specific suites (for example Sew's) are
   supplied by their owner and composed explicitly with `compose-suite-registry`;
   the default registry never includes them.

   Suite naming:
     :yield-provider-scenarios — standalone `yield-v1` provider scenarios (evaluation/scenarios/Y01..Y05)"
  (:require [resolver-sim.io.scenarios :as sc]))

;; ── Suite path resolution ─────────────────────────────────────────────────────
;; Scenario IDs are resolved to file paths via sc/scenario-path.
;; Suites that declare :paths (trace or application-supplied references) store explicit paths.

(def ^:private yield-provider-scenario-ids
  ["Y01_vault-shared-liquidity"
   "Y02_vault-shortfall-partial-withdraw"
   "Y03_vault-risk-override-schedule-shadowing"
   "Y04_vault-recovery-claim-deferred"
   "Y05_auto-generated-shortfall"
   "Y06_multi-party-pro-rata-shortfall"
   "Y07_adversarial-shortfall-exploit"
   "Y08_optimal-strategy-load-stress"
   "Y09_shared-pool-zero-liquidity-pro-rata"
   "Y10_shared-pool-largest-remainder-pro-rata"
   "Y11_cap-constrained-pro-rata-redistribution"
   "Y12_cascading-cap-redistribution"
   "Y13_all-caps-residual-liquidity"
   "Y14_round-two-shared-liquidity"])

(def ^:private yield-partial-fill-v1-scenario-ids
  ["Y06_multi-party-pro-rata-shortfall"
   "Y07_adversarial-shortfall-exploit"
   "Y08_optimal-strategy-load-stress"
   "Y09_shared-pool-zero-liquidity-pro-rata"
   "Y10_shared-pool-largest-remainder-pro-rata"
   "Y11_cap-constrained-pro-rata-redistribution"
   "Y12_cascading-cap-redistribution"
   "Y13_all-caps-residual-liquidity"
   "Y14_round-two-shared-liquidity"])

(def ^:private eas-08-withdrawal-scenario-paths
  ["resource:examples/researcher-incentive/eas-08/withdrawal-challenge-run.edn"
   "resource:examples/researcher-incentive/eas-08/withdrawal-challenge-forfeit.edn"
   "resource:examples/researcher-incentive/eas-08/withdrawal-challenge-held.edn"
   "resource:examples/researcher-incentive/eas-08/withdrawal-stale-interaction.edn"
   "resource:examples/researcher-incentive/eas-08/withdrawal-unknown-independence.edn"
   "resource:examples/researcher-incentive/eas-08/withdrawal-missing-consent.edn"
   "resource:examples/researcher-incentive/eas-08/withdrawal-wrong-consent.edn"
   "resource:examples/researcher-incentive/eas-08/withdrawal-truncated-consent-history.edn"
   "resource:examples/researcher-incentive/eas-08/withdrawal-negative-control.edn"
   "resource:examples/researcher-incentive/eas-08/withdrawal-operator-timeout.edn"
   "resource:examples/researcher-incentive/eas-08/withdrawal-accounting-gate-failure.edn"
   "resource:examples/researcher-incentive/eas-08/withdrawal-quota-deficient-ratification.edn"
   "resource:examples/researcher-incentive/eas-08/rcc/scenarios/protected-withdrawal-orders-rcc05.edn"])

(def ^:private eas-08-operator-accountability-scenario-paths
  ["resource:examples/researcher-incentive/eas-08/withdrawal-operator-performs-within-deadline.edn"
   "resource:examples/researcher-incentive/eas-08/withdrawal-operator-timeout-disposition.edn"
   "resource:examples/researcher-incentive/eas-08/withdrawal-operator-exception-excused.edn"
   "resource:examples/researcher-incentive/eas-08/withdrawal-operator-insufficient-evidence.edn"
   "resource:examples/researcher-incentive/eas-08/withdrawal-operator-fallback-fails.edn"])

;; ── Suite definitions ─────────────────────────────────────────────────────────
;; Use :scenario-ids for executable scenarios (resolved via sc/scenario-path)
;; or :paths for trace/reference files (used as-is).

(def suites
  "Suite keyword → {:scenario-ids [str ...] or :paths [str ...] :protocol-id ...}."
  {:yield-provider-scenarios     {:scenario-ids yield-provider-scenario-ids
                                  :protocol-id  "yield-v1"
                                  :title        "Yield provider scenarios"
                                  :description  "Standalone yield-v1 provider scenarios."
                                  :kind         :file-path-suite
                                  :ci-tier      :provider}
   :eas-08-withdrawal-challenge   {:paths eas-08-withdrawal-scenario-paths
                                   :protocol-id "research-v1"
                                   :title "EAS-08 withdrawal and challenge reference"
                                   :description "Generic replay of withdrawal accounting, challenge closure, and a strict restricted-capital negative control."
                                   :kind :file-path-suite
                                   :ci-tier :reference}
   :eas-08-operator-accountability
   {:paths eas-08-operator-accountability-scenario-paths
    :protocol-id "research-v1"
    :title "EAS-08 operator accountability and disposition"
    :description "Generic replay of operator accountability determinations (fulfilled, breach established, excused, undetermined) and record-only dispositions, evaluated independently of owner self-service withdrawal liveness. No economic effects."
    :kind :file-path-suite
    :ci-tier :reference}
   :eas-09-researcher-strategies {:paths ["examples/researcher-incentive/eas-09/honest-challenge.edn"
                                          "examples/researcher-incentive/eas-09/spam-challenge.edn"]
                                  :protocol-id "research-v1"
                                  :title "EAS-09 honest and adversarial challenge strategies"
                                  :description "Generic replay of evidence-backed honest challenge and rejected manufactured-evidence spam with fixed-bond accounting."
                                  :kind :file-path-suite
                                  :ci-tier :reference}
   :eas-10-researcher-coalitions {:paths ["examples/researcher-incentive/eas-10/coalition-case.edn"]
                                  :protocol-id "research-v1"
                                  :title "EAS-10 reciprocal coalition reference"
                                  :description "Generic replay of reciprocal review and reward proposals, contextual independence, and coalition transfer accounting."
                                  :kind :file-path-suite
                                  :ci-tier :reference}
   :eas-11-higher-bond-reference {:paths ["examples/researcher-incentive/eas-11/higher-bond-challenge.edn"]
                                  :protocol-id "research-v1"
                                  :title "EAS-11 higher-bond challenge policy reference"
                                  :description "Generic research replay of the successful challenge lifecycle with an explicit 200-unit bond policy."
                                  :kind :file-path-suite
                                  :ci-tier :reference}
   :eas-11-no-bond-reference {:paths ["examples/researcher-incentive/eas-11/no-bond-challenge.edn"]
                              :protocol-id "research-v1"
                              :title "EAS-11 no-bond challenge policy reference"
                              :description "Generic research replay of the successful challenge lifecycle with an explicit no-bond policy and unchanged challenger funds."
                              :kind :file-path-suite
                              :ci-tier :reference}
   :eas-11-no-bond-rejected-challenge {:paths ["examples/researcher-incentive/eas-11/no-bond-rejected-challenge.edn"]
                                       :protocol-id "research-v1"
                                       :title "EAS-11 rejected challenge without a bond"
                                       :description "Generic research replay of the rejected challenge path under an explicit no-bond policy."
                                       :kind :file-path-suite
                                       :ci-tier :reference}
   :eas-11-independent-ratification {:paths ["examples/researcher-incentive/eas-11/eas-11-independent-ratification.edn"]
                                     :protocol-id "research-v1"
                                     :title "EAS-11 independent ratification policy"
                                     :description "Generic research replay requiring independent approvals for ratification."
                                     :kind :file-path-suite
                                     :ci-tier :reference}
   :eas-11-allow-pending-ratification {:paths ["examples/researcher-incentive/eas-11/eas-11-allow-pending-ratification.edn"]
                                       :protocol-id "research-v1"
                                       :title "EAS-11 pending challenge treatment policy"
                                       :description "Generic research replay allowing ratification while a challenge is pending, before its adjudication and successor round."
                                       :kind :file-path-suite
                                       :ci-tier :reference}})

(def pack-suites
  "Benchmark pack suite keywords — used by evaluation/benchmarks/packs/*/ manifests.

   Kept separate from `suites` to avoid duplicate scenario-id
   errors in file-backed suite registry validation.  When new
   protocol-specific scenarios are added for a benchmark pack,
   its pack suite should define its own ID list here."
  {:suite/eas-08-withdrawal-challenge
   {:paths eas-08-withdrawal-scenario-paths
    :protocol-id "research-v1"
    :title "EAS-08 withdrawal and challenge benchmark suite"
    :description "Research-v1 scenarios for withdrawal, challenge lifecycle, protected-order comparison, expected rejection, and accounting invariant qualification."
    :kind :file-path-suite
    :ci-tier :reference}
   :suite/yield-provider-scenarios
   {:scenario-ids yield-provider-scenario-ids
    :protocol-id  "yield-v1"
    :title        "Yield provider benchmark suite"
    :description  "Standalone yield-v1 provider scenarios for partial-fill
       benchmark evaluation. Used by the yield-partial-fill-v0 benchmark pack."
    :kind         :file-path-suite
    :ci-tier      :provider}
   :suite/yield-partial-fill-v1
   {:scenario-ids yield-partial-fill-v1-scenario-ids
    :protocol-id  "yield-v1"
    :title        "Yield partial-fill benchmark suite v1"
    :description  "Expanded partial-fill coverage for adversarial ordering,
       zero liquidity, rounding, redistribution caps, residuals, and round-two
       lineage. Used by the yield-partial-fill-v1 benchmark pack."
    :kind         :file-path-suite
    :ci-tier      :provider}})

;; ── Host-supplied composition ─────────────────────────────────────────────────
;; Pure: returns a new registry map; never mutates `suites`. A host (for example
;; Sew) supplies its own suite definitions as data. Duplicate suite identities are
;; rejected, so a host cannot silently shadow a generic suite.

(defn compose-suite-registry
  "Merge host-supplied suite definitions into the generic registry (`suites` and
   benchmark `pack-suites`). Throws if any host key collides with a generic key.
   Returns a new map usable with the two-argument suite lookups."
  [host-suites]
  (let [generic (merge pack-suites suites)
        duplicates (sort (filter #(contains? generic %) (keys host-suites)))]
    (when (seq duplicates)
      (throw (ex-info "Duplicate suite identity in host registry"
                      {:duplicates (vec duplicates)})))
    (merge generic host-suites)))

;; ── Suite path resolution ─────────────────────────────────────────────────────
;; Scenario IDs are resolved to file paths via sc/scenario-path.
;; Suite entries with :paths (trace references) are returned as-is.

(defn- resolve-suite-registry-map
  "The generic registry: `pack-suites` merged under `suites`, so `suites` wins
   on identical keys, as before."
  []
  (merge pack-suites suites))

(defn suite-protocol-id
  "Protocol registry id for a registered suite. Suites must declare it explicitly.
   The one-argument form reads the generic registry; the two-argument form reads
   the explicit registry map supplied by the caller."
  ([suite-key] (suite-protocol-id (resolve-suite-registry-map) suite-key))
  ([registry suite-key]
   (let [definition (get registry suite-key)
         protocol-id (:protocol-id definition)]
     (when-not (and definition (string? protocol-id) (seq protocol-id))
       (throw (ex-info "Registered suite must declare a protocol id"
                       {:suite suite-key
                        :registered? (some? definition)
                        :protocol-id protocol-id})))
     protocol-id)))

(defn suite-paths
  "Return resolved file paths for a registered suite keyword, or nil if unknown.
   Suite entries with :scenario-ids are resolved via sc/scenario-path.
   Entries with :paths (trace/reference files) are returned as-is.
   The two-argument form resolves against the explicit registry map."
  ([suite-key] (suite-paths (resolve-suite-registry-map) suite-key))
  ([registry suite-key]
   (when-let [definition (get registry suite-key)]
     (if-let [ids (:scenario-ids definition)]
       (mapv sc/scenario-path ids)
       (:paths definition)))))

(defn suite-definition
  "Return the registry entry for a named suite keyword, or nil if unknown.
   The two-argument form reads the explicit registry map."
  ([suite-key] (suite-definition (resolve-suite-registry-map) suite-key))
  ([registry suite-key] (get registry suite-key)))

(defn suite-metadata
  "Return suite metadata without the scenario list."
  [suite-key]
  (some-> (suite-definition suite-key)
          (dissoc :scenario-ids :paths)))

(defn suite-path-count
  "Return the number of scenario files registered for suite-key."
  [suite-key]
  (count (or (suite-paths suite-key) [])))

(defn known-suite-keys
  "Return sorted vector of all registered suite keywords."
  []
  (vec (sort (keys suites))))

(defn known-suite-definitions
  "Return the full registry map for all named scenario suites."
  []
  suites)
