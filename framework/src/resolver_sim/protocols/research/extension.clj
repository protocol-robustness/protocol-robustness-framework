(ns resolver-sim.protocols.research.extension
  "Conventional bootstrap for the EAS research reference adapter."
  (:require [resolver-sim.protocols.registry :as registry]
            [resolver-sim.protocols.research-withdrawal]))

(registry/register-extension! "research-v1"
                              'resolver-sim.protocols.research-withdrawal/protocol
                              "research-withdrawal-adapter.v1")
