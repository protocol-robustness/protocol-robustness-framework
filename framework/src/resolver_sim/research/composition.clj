(ns resolver-sim.research.composition
  "Thin evidence composition for the registered withdrawal/research reference.

   Capability application roots and each owning module's outputs are validated
   at their existing boundaries. This module only checks their ordered joins;
   it is not a scenario engine or an authority source."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.extensions.manifest :as manifest]
            [resolver-sim.use-cases.application :as application]
            [resolver-sim.use-cases.registry :as use-cases]
            [resolver-sim.research.withdrawal :as withdrawal]))

(def allocation-capability
  {:capability/kind :economics/allocation
   :capability/id :prf/pro-rata-allocation
   :capability/version 1
   :capability/contract-version 1
   :entrypoint 'resolver-sim.yield.exact-math/largest-remainder-alloc
   :input-schema :prf/allocation-context.v1
   :output-schema :prf/allocation-result.v1})

(def required-phases
  [:withdrawal :investigation :bonded-challenge :accounting-acceptance :ratification])

(def required-statuses
  [:executed :reproduced :disposed :accepted :ratified])

(defn- root-ref [domain value]
  (ref/sha256-ref (canonical/domain-hash domain value)))

(defn- phase-errors [phases economic-root]
  (let [phase-ids (mapv :phase phases)
        continuity (keep-indexed
                    (fn [index [left right]]
                      (when-not (= (:output-root left) (:input-root right))
                        [:discontinuous-phase-roots index]))
                    (partition 2 1 phases))
        immutable-economic (keep-indexed
                            (fn [index phase]
                              (when-not (= economic-root (:economic-root phase))
                                [:economic-history-mutated index])) phases)
        bad-root (keep-indexed
                  (fn [index phase]
                    (when-not (and (ref/valid-sha256-ref? (:input-root phase))
                                   (ref/valid-sha256-ref? (:output-root phase))
                                   (vector? (:evidence-roots phase))
                                   (seq (:evidence-roots phase))
                                   (every? ref/valid-sha256-ref? (:evidence-roots phase)))
                      [:invalid-phase-evidence index])) phases)
        bad-status (keep-indexed
                    (fn [index [phase expected]]
                      (when-not (= expected (:status phase))
                        [:invalid-phase-status index expected (:status phase)]))
                    (map vector phases required-statuses))]
    (vec (concat
          (when-not (= required-phases phase-ids) [[:phase-order-or-coverage phase-ids]])
          continuity immutable-economic bad-root bad-status
          (when-not (= :valid (:challenge-outcome (nth phases 2 nil)))
            [[:challenge-outcome-not-valid (:challenge-outcome (nth phases 2 nil))]])
          (when-not (= :refund (:bond-disposition (nth phases 2 nil)))
            [[:bond-not-returned (:bond-disposition (nth phases 2 nil))]])
          (when-not (= :accepted (:acceptance-status (nth phases 3 nil)))
            [[:accounting-not-accepted (:acceptance-status (nth phases 3 nil))]])
          (when-not (#{:ratified :ratified-with-dissent}
                     (:ratification-status (nth phases 4 nil)))
            [[:successor-not-ratified (:ratification-status (nth phases 4 nil))]])))))

(defn build-use-case-application
  "Execute the registered protected allocation adapter and bind its input,
   output and evidence roots using the existing use-case application contract."
  [{:keys [registry-path use-case-id application-id case]}]
  (let [loaded (use-cases/load-use-case-registry registry-path)
        result (withdrawal/protected-allocation case)
        input-root (root-ref :use-case-definition-v1
                             {:available (:available case)
                              :restricted (:restricted case)
                              :claims (:claims case)})
        output-root (root-ref :use-case-definition-v1 result)
        evidence-roots [(root-ref :use-case-definition-v1
                                  {:gross (:gross case)
                                   :available (:available case)
                                   :restricted (:restricted case)})]
        binding (application/capability-invocation-binding
                 {:capability allocation-capability :input-root input-root
                  :output-root output-root :evidence-roots evidence-roots})
        app (application/build-application
             {:loaded loaded :use-case-id use-case-id :application-id application-id
              :invocation-bindings [binding]
              :capability-descriptors [allocation-capability]})
        validation (application/valid-application
                    loaded [binding] [allocation-capability] app)]
    {:loaded loaded :application app :binding binding :descriptor allocation-capability
     :allocation result :input-root input-root :output-root output-root
     :validation validation :executed? true :operational-authority? false}))

(defn compose-reference
  "Validate rooted outputs from EAS-02 through EAS-05 in the declared end-to-end
   order. The phase outputs must be created by their owning modules; a status
   word alone is not authority."
  [{:keys [application-result phases economic-root source-evidence-roots]}]
  (let [app-validation (get-in application-result [:validation :valid?])
        issues (vec (concat (when-not app-validation [[:invalid-use-case-application]])
                            (when-not (ref/valid-sha256-ref? economic-root)
                              [[:invalid-economic-root]])
                            (when-not (and (vector? source-evidence-roots)
                                           (seq source-evidence-roots)
                                           (every? ref/valid-sha256-ref? source-evidence-roots))
                              [[:invalid-source-evidence-roots]])
                            (phase-errors phases economic-root)
                            (keep-indexed
                             (fn [index phase]
                               (when-not (every? (set (:evidence-roots phase))
                                                 source-evidence-roots)
                                 [:pinned-source-not-carried index])) phases)))
        body {:schema/version "prf/accountable-withdrawal-composition.v1"
              :composition/use-case-root
              (get-in application-result [:application :application/root])
              :composition/economic-root economic-root
              :composition/source-evidence-roots (vec (sort (distinct source-evidence-roots)))
              :composition/phase-roots (mapv :output-root phases)
              :composition/phases (mapv #(select-keys % [:phase :status :input-root :output-root
                                                         :evidence-roots :challenge-outcome
                                                         :bond-disposition :acceptance-status
                                                         :ratification-status]) phases)
              :composition/valid? (empty? issues)
              :composition/issues issues
              :composition/operational-authority? false
              :composition/historical-economic-mutation? false}]
    (assoc body :composition/root
           (root-ref :research-ratification-v1 body))))
