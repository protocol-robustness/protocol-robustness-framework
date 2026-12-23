(ns resolver-sim.contract-model.sew-operation-resolution
  "Explicit rooted operation-selection fixture for Sew replay integration tests."
  (:require [resolver-sim.extensions.registry :as registry]
            [resolver-sim.composition.semantic :as semantic]
            [resolver-sim.protocols.sew.extension-manifest :as extension-manifest]))

(def ^:private schemas
  {:sew/force-authorised-custody-execution-input.v1 "sha256:sew-test-input"
   :sew/force-authorised-custody-execution-result.v1 "sha256:sew-test-output"
   :sew/force-authorisation-governed-provenance.v1 "sha256:sew-test-policy"})

(def ^:private composition-result
  (semantic/compose-authoritative
   :production-governed
   [[:sew/force-authorisation :force-authorisation/custody-execution-v1]]
   {:schemas schemas}
   (extension-manifest/install (registry/empty-extension-map))))

(def ^:private composition-record
  (if (:valid? composition-result)
    (:composition composition-result)
    (throw (ex-info "Sew operation test capability did not compose"
                    {:violations (:violations composition-result)}))))

(def ^:private operation-composition
  (merge (semantic/portable-body composition-record)
         (select-keys composition-record
                      [:selected-capabilities :action-modules :state-modules
                       :invariant-modules])))

(defn selected-scenario
  "Attach Sew's rooted operation declarations to a replay scenario."
  [scenario]
  (-> scenario
      (assoc :semantic-composition operation-composition)
      (update :protocol-params assoc :operation-resolution (:resolution composition-record))))
