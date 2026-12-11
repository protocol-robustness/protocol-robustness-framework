(ns resolver-sim.protocols.yield.runner-extension
  "Runner-owned capabilities for the yield protocol adapter."
  (:require [resolver-sim.protocols.registry :as registry]
            [resolver-sim.protocols.yield :as yield]))

(defn- register-capabilities! []
  (registry/register-capability! "yield-v1" :runner/worker-safety :stateless-shared)
  (registry/register-capability!
   "yield-v1" :runner/replay
   (fn [scenario replay-opts]
     ((requiring-resolve 'resolver-sim.contract-model.replay/replay-events)
      yield/protocol scenario
      (update replay-opts :flags merge
              {:yield-dt-validation? true
               :metrics-profile :yield-provider}))))
  (registry/register-capability!
   "yield-v1" :runner/post-invariants
   (fn [world]
     (let [catalog @(requiring-resolve 'resolver-sim.yield.invariant-catalog/catalog)
           run-invariants (requiring-resolve 'resolver-sim.yield.invariants/run-invariants)
           ids (sort (keys catalog))]
       {:ids ids :results (run-invariants world ids)}))))

(registry/register-capability-provider! "yield-v1" :runner register-capabilities!)
(register-capabilities!)
