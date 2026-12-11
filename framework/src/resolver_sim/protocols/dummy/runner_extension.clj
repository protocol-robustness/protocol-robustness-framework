(ns resolver-sim.protocols.dummy.runner-extension
  "Runner-owned capabilities for the stateless dummy protocol adapter."
  (:require [resolver-sim.protocols.registry :as registry]))

(defn- register-capabilities! []
  (registry/register-capability! "dummy" :runner/worker-safety :stateless-shared))

(registry/register-capability-provider! "dummy" :runner register-capabilities!)
(register-capabilities!)
