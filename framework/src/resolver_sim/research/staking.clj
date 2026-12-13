(ns resolver-sim.research.staking
  "Research application adapter for staking against an accepted researcher
   responsibility. Responsibility admission remains in subject-decisions; the
   economic lock is derived by the shared application staking kernel."
  (:require [resolver-sim.economics.staking :as kernel]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.research.interactions :as interactions]))

(defn- admission-root [admission]
  (ref/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_STAKE_RESPONSIBILITY_ADMISSION_V1"
                          (dissoc admission :responsibility/admission-root))))

(defn restrict-for-responsibility
  "Lock stake against an immutable researcher responsibility accepted in a
   subject-decisions state. `decision-state` must be reconstructed from the
   authoritative decision history by that subsystem. The amount is supplied by
   research policy; it is not added to or used to rewrite the responsibility."
  [position {:keys [responsibility decision-state restriction-id amount operation-id]}]
  (let [subject (try (interactions/responsibility-subject responsibility)
                     (catch Exception _ nil))
        subject-root (:artifact/root subject)
        acceptance (get-in decision-state [:decisions subject-root])
        accepted? (interactions/accepted-responsibility? decision-state responsibility)
        principal-ref (get-in responsibility [:responsibility/principal :principal/ref])
        valid-scope? (and (= (:application/root position)
                             (:responsibility/activity-root responsibility))
                          (= (:principal/ref (:principal position)) principal-ref)
                          (ref/valid-sha256-ref? (:responsibility/policy-root responsibility)))
        fields {:responsibility/schema "researcher-responsibility.v1"
                :responsibility/root (:responsibility/root responsibility)
                :responsibility/subject-root subject-root
                :responsibility/policy-root (:responsibility/policy-root responsibility)
                :decision/verification-root (:verification/root acceptance)
                :application/root (:application/root position)
                :position/id (:position/id position)
                :position/root (:position/root position)
                :policy/root (:policy/root position)
                :principal/ref principal-ref
                :restriction/id restriction-id
                :restriction/amount amount
                :authority/root (get-in position [:policy :policy/authority-root])}
        admission (assoc fields :responsibility/admission-status :admitted)
        admission (assoc admission :responsibility/admission-root (admission-root admission))]
    (cond
      (not accepted?)
      {:accepted? false :errors [:responsibility-not-accepted] :position position}

      (not valid-scope?)
      {:accepted? false :errors [:responsibility-scope-or-principal-mismatch]
       :position position}

      :else
      (kernel/restrict position
                       {:restriction/id restriction-id
                        :responsibility {:responsibility/root
                                         (:responsibility/root responsibility)}
                        :amount amount :operation/id operation-id
                        :admission admission}))))
