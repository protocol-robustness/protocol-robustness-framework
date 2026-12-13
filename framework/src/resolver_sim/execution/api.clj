(ns resolver-sim.execution.api
  "In-tree public facade for generic execution checkpoint contracts.

   Artifact semantics remain owned by resolver-sim.execution.checkpoint. This
   namespace provides the planned prf-execution boundary without claiming an
   independently extracted or released package."
  (:require [resolver-sim.execution.checkpoint :as checkpoint]))

(def build-checkpoint-binding checkpoint/build-binding)
(def checkpoint-binding-root checkpoint/binding-root)
(def validate-checkpoint-binding checkpoint/valid-binding?)
(def recovery-compatible? checkpoint/recovery-compatible?)
(def build-recovery-receipt checkpoint/build-recovery-receipt)
(def recovery-receipt-root checkpoint/recovery-receipt-root)
(def validate-recovery-receipt checkpoint/valid-recovery-receipt?)
(def compare-executions checkpoint/compare-executions)
