(ns resolver-sim.execution.child
  "Scoped replay execution for suite and benchmark children. This namespace
   owns child-local inputs, replay output, and summaries only; callers retain
   all top-level lifecycle, aggregate, registry, and completion ownership."
  (:require [clojure.java.io :as io]
            [resolver-sim.commands.run-lifecycle :as lifecycle]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.evidence.chain :as chain]
            [resolver-sim.evidence.config :as evidence-config]

            [resolver-sim.protocols.registry :as protocols]
            [resolver-sim.io.edn :as ppedn]))

(defn- child-file [root & parts]
  (apply io/file (str root) parts))

(defn- write-edn! [file value]
  (.mkdirs (.getParentFile (io/file file)))
  (spit file (ppedn/ppr-str value))
  file)

(defn post-replay-check
  "Run the host-supplied post-replay check for `protocol` against `world`.
   `checks` is the host's map of protocol id to a function of the world. Returns
   nil when there is no world or no check for a protocol that does not require
   one; throws ex-info naming `:post-replay-checks` when `sew-v1` produced a
   world and the host supplied no check for it."
  [checks protocol world]
  (let [check-fn (get checks protocol)]
    (when (and (= "sew-v1" protocol) world (nil? check-fn))
      (throw (ex-info "Child execution of sew-v1 requires a host-supplied :post-replay-checks entry for the key \"sew-v1\""
                      {:missing-option :post-replay-checks
                       :protocol protocol})))
    (when (and check-fn world)
      (check-fn world))))

(defn execute!
  "Execute one planned child beneath `:execution/root`.

   Note: this has no production caller inside PRF (it is exercised by tests and
   kept as the child-execution entry point for runner transports and hosts);
   it is intentionally retained, not dead code to delete.

   Required keys are `:run/root`, `:execution/root`, `:execution/id`,
   `:input/source`, and `:scenario`. The returned references are root-relative
   to the owning run.

   Optional `:post-replay-checks` is a map of protocol id to a function of the
   final world returning the invariant results to record in the summary. It is
   host-supplied; nothing is resolved lazily. A `sew-v1` replay that produced a
   world requires an entry for the key \"sew-v1\" and throws ex-info naming
   `:post-replay-checks` when it is absent.

   This function never writes a lifecycle marker, registry, manifest, or
   completion record."
  [request]
  (let [run-root (:run/root request)
        execution-root-value (:execution/root request)
        execution-id (:execution/id request)
        source (:input/source request)
        scenario (:scenario request)]
    (when-not (and run-root execution-root-value execution-id source scenario)
      (throw (ex-info "Child execution requires root, id, input source, and scenario"
                      {:provided (keys request)})))
    (let [run-root-file (io/file (str run-root))
          execution-root (io/file (str execution-root-value))
          execution-path (.toPath execution-root)
          run-path (.toPath run-root-file)
          _ (when-not (.startsWith (.toAbsolutePath (.normalize execution-path))
                                   (.toAbsolutePath (.normalize run-path)))
              (throw (ex-info "Child execution root escapes owning run root"
                              {:run/root (str run-root) :execution/root (str execution-root-value)})))
          input-file (child-file execution-root "input" (:input/display-name source))
          replay-file (child-file execution-root "replay" "result.edn")
          summary-file (child-file execution-root "summary.edn")
          artifact-dir (child-file execution-root "evidence")
          protocol (:protocol scenario)
          _ (when-not (and (string? protocol) (not-empty protocol))
              (throw (ex-info "Child execution requires an explicit scenario protocol"
                              {:reason :execution/missing-protocol
                               :scenario-id (or (:scenario/id scenario)
                                                (:scenario-id scenario)
                                                (:id scenario))})))
          adapter (protocols/get-protocol protocol)
          _ (when-not adapter
              (throw (ex-info "Scenario protocol extension is unavailable"
                              {:protocol protocol
                               :known-protocols (vec (protocols/known-protocol-ids))})))
          provenance (lifecycle/snapshot-input! run-root source input-file)
          _ (.mkdirs artifact-dir)
          run-replay (fn []
                       (replay/replay-events
                        adapter scenario
                        (cond-> {:allow-dirty? (or chain/*allow-dirty* false)}
                          (= "yield-v1" protocol)
                          (assoc :flags {:yield-dt-validation? true
                                         :metrics-profile :yield-provider}))))
          result (binding [chain/*allow-dirty* (or (:allow-dirty? request) chain/*allow-dirty* false)
                           evidence-config/*artifact-dir* (.getPath artifact-dir)]
                   (run-replay))
          post-check (binding [chain/*allow-dirty* (or (:allow-dirty? request) chain/*allow-dirty* false)
                               evidence-config/*artifact-dir* (.getPath artifact-dir)]
                       (post-replay-check (:post-replay-checks request) protocol (:world result)))
          summary {:execution/id execution-id
                   :scenario/id (or (:scenario/id scenario) (:scenario-id scenario) (:id scenario))
                   :protocol protocol
                   :outcome (:outcome result)
                   :halt-reason (:halt-reason result)
                   :events-processed (:events-processed result)
                   :invariants post-check}
          _ (write-edn! replay-file result)
          _ (write-edn! summary-file summary)
          relative (fn [file] (str (.relativize run-path (.toPath (io/file file)))))]
      {:execution/id execution-id
       :outcome (:outcome result)
       :halt-reason (:halt-reason result)
       :metrics (:metrics result)
       :input provenance
       :artifacts {:execution/root (relative execution-root)
                   :input (relative input-file)
                   :replay (relative replay-file)
                   :summary (relative summary-file)
                   :evidence-root (relative artifact-dir)}})))
