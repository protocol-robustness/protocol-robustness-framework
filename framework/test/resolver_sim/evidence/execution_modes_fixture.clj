(ns resolver-sim.evidence.execution-modes-fixture
  "Test-only registration of the execution modes that evidence nodes reference
   (:execution/replay, :execution/diff, :evidence/commitment-root).

   These modes are contributed by the optional external runner component in a
   full Sew build. Core evidence code must not depend on that component, so the
   evidence tests register equivalent entries here. Entry points resolve to
   core namespaces; the entries are never part of the canonical core registry.")

(require '[resolver-sim.definitions.passive-registries :as registries])

(def ^:private entries
  [{:id :execution/simulation
    :version registries/entry-version
    :kind :simulation
    :runner :phase-runner
    :entry 'resolver-sim.evidence.node/build-execution-node
    :execution/type :simulation
    :execution/mode :full
    :description "Test fixture: full simulation execution mode."
    :claims #{:deterministic-replay :evidence-completeness}}
   {:id :execution/batch
    :version registries/entry-version
    :kind :batch
    :runner :phase-runner
    :entry 'resolver-sim.evidence.node/build-execution-node
    :execution/type :batch
    :execution/mode :sweep
    :depends-on [:execution/simulation]
    :description "Test fixture: batch execution mode."
    :claims #{:deterministic-replay}}
   {:id :execution/replay
    :version registries/entry-version
    :kind :replay
    :runner :scenario-runner
    :entry 'resolver-sim.evidence.node/build-execution-node
    :execution/type :replay
    :execution/mode :deterministic
    :description "Test fixture: deterministic replay execution mode."
    :claims #{:deterministic-replay :trace-fidelity}}
   {:id :execution/diff
    :version registries/entry-version
    :kind :differential
    :runner :differential-runner
    :entry 'resolver-sim.evidence.node/build-execution-node
    :execution/type :diff
    :execution/mode :comparison
    :depends-on [:execution/replay]
    :description "Test fixture: trace diff execution mode."
    :claims #{:trace-fidelity}}
   {:id :evidence/commitment-root
    :version registries/entry-version
    :kind :commitment-root
    :runner :scenario-runner
    :entry 'resolver-sim.evidence.node/build-execution-node
    :execution/type :commitment-root
    :execution/mode :inline
    :description "Test fixture: evidence commitment root."
    :claims #{}}])

(def registered
  (registries/register-execution-registry-extension! :test/evidence-execution-modes entries))
