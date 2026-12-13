(ns resolver-sim.protocols.sew.replay-extension
  "Legacy Sew replay accounting capability.

   The Sew adapter opts into the existing yield accounting projection here;
   the shared simulation execution loop has no Sew action or world-schema
   assumptions."
  (:require [resolver-sim.protocols.registry :as registry]
            [resolver-sim.protocols.yield.replay-extension :as yield-replay]))

(defn- register-capabilities! []
  (registry/register-capability! "sew-v1" :replay/execution-node
                                 yield-replay/execution-evidence))

(registry/register-capability-provider! "sew-v1" :replay register-capabilities!)
(register-capabilities!)
