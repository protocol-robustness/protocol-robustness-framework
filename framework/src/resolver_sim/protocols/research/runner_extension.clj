(ns resolver-sim.protocols.research.runner-extension
  "Runner-owned capabilities for the research reference protocol."
  (:require [resolver-sim.protocols.registry :as registry]
            [resolver-sim.protocols.research-withdrawal :as research]))

(defn- register-capabilities! []
  (registry/register-capability!
   "research-v1" :runner/post-invariants research/runner-post-invariants))

(registry/register-capability-provider! "research-v1" :runner register-capabilities!)
(register-capabilities!)
