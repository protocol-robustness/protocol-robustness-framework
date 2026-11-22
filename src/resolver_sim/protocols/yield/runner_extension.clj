(ns resolver-sim.protocols.yield.runner-extension
  "Yield-owned runner capabilities used by protocol-neutral benchmark dispatch."
  (:require [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.protocols.registry :as registry]
            [resolver-sim.yield.invariant-catalog :as catalog]
            [resolver-sim.yield.invariants :as invariants]))

(defn register-capabilities! []
  (registry/register-capability!
   "yield-v1" :runner/replay
   (fn [scenario options]
     (replay/replay-events (registry/get-protocol "yield-v1") scenario
                           (assoc options :flags {:yield-dt-validation? true
                                                  :metrics-profile :yield-provider}))))
  (registry/register-capability!
   "yield-v1" :runner/post-invariants
   (fn [world]
     (let [ids (sort (keys catalog/catalog))]
       {:ids ids :results (invariants/run-invariants world ids)}))))

(registry/register-capability-provider! "yield-v1" :runner register-capabilities!)
(register-capabilities!)

(def installed? true)
