(ns resolver-sim.research.composition-test
  (:require [clojure.test :refer [deftest is]]
            [clojure.edn :as edn]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.research.composition :as composition]
            [resolver-sim.research.withdrawal :as withdrawal]))

(defn- root [value]
  (ref/sha256-ref (canonical/domain-hash :research-contribution-v1 value)))

(defn- application-result []
  (composition/build-use-case-application
   {:registry-path "examples/researcher-accountability-registry.edn"
    :use-case-id :research/accountable-withdrawal
    :application-id :research/eas-001-reference
    :case withdrawal/reference-case}))

(defn- phases [economic-root]
  (let [roots (mapv #(root [:phase %]) (range 6))
        evidence (root :pinned-source)]
    [{:phase :withdrawal :status :executed :input-root (nth roots 0)
      :output-root (nth roots 1) :economic-root economic-root
      :evidence-roots [evidence]}
     {:phase :investigation :status :reproduced :input-root (nth roots 1)
      :output-root (nth roots 2) :economic-root economic-root
      :evidence-roots [evidence]}
     {:phase :bonded-challenge :status :disposed :input-root (nth roots 2)
      :output-root (nth roots 3) :economic-root economic-root
      :evidence-roots [evidence] :challenge-outcome :valid :bond-disposition :refund}
     {:phase :accounting-acceptance :status :accepted :input-root (nth roots 3)
      :output-root (nth roots 4) :economic-root economic-root
      :evidence-roots [evidence] :acceptance-status :accepted}
     {:phase :ratification :status :ratified :input-root (nth roots 4)
      :output-root (nth roots 5) :economic-root economic-root
      :evidence-roots [evidence] :ratification-status :ratified}]))

(deftest reference-use-case-binds-executed-allocation-input-output-and-evidence
  (let [{:keys [application binding validation allocation output-root]} (application-result)]
    (is (:valid? validation))
    (is (= :research/accountable-withdrawal
           (get-in application [:application/use-case :id])))
    (is (= (:invocation/output-root binding) output-root))
    (is (= [35 21 14]
           (mapv #(get-in allocation [:rows % :funded-entitlement])
                 [:alice :bob :carol])))))

(deftest ordered-assurance-composition-preserves-economic-history
  (let [application-result (application-result)
        economic-root (root :immutable-original-withdrawal)
        result (composition/compose-reference
                {:application-result application-result
                 :phases (phases economic-root)
                 :economic-root economic-root
                 :source-evidence-roots [(root :pinned-source)]})]
    (is (:composition/valid? result))
    (is (false? (:composition/operational-authority? result)))
    (is (false? (:composition/historical-economic-mutation? result)))
    (is (ref/valid-sha256-ref? (:composition/root result)))))

(deftest composition-detects-broken-continuity-and-invalid-outcomes
  (let [app (application-result)
        economic-root (root :immutable-original-withdrawal)
        steps (phases economic-root)
        broken (-> steps
                   (assoc-in [1 :input-root] (root :substituted-input))
                   (assoc-in [2 :bond-disposition] :forfeit)
                   (assoc-in [4 :ratification-status] :contested-unresolved))
        result (composition/compose-reference
                {:application-result app :phases broken :economic-root economic-root
                 :source-evidence-roots [(root :pinned-source)]})]
    (is (false? (:composition/valid? result)))
    (is (some #(= :discontinuous-phase-roots (first %))
              (:composition/issues result)))
    (is (some #(= :bond-not-returned (first %))
              (:composition/issues result)))
    (is (some #(= :successor-not-ratified (first %))
              (:composition/issues result)))))

(deftest ca06-fixture-keeps-consent-independence-and-consequences-explicit
  (let [fixture (edn/read-string
                 (slurp "examples/researcher-incentive/eas-06/ca-06-accountability.edn"))]
    (is (every? #{:accepted} (vals (:consent fixture))))
    (is (= 3 (:required-independent-approvals fixture)))
    (is (= :excluded-author (get-in fixture [:eligibility :researcher-a])))
    (is (= :excluded-collaborator (get-in fixture [:eligibility :reviewer-c])))
    (is (= :independence-unknown (get-in fixture [:eligibility :reviewer-d])))
    (is (= #{:fulfilled :breached :unresolved}
           (set (map :status (vals (:outcomes fixture))))))
    (is (= :required (get-in fixture [:consequences :breached :authorization])))
    (is (false? (:operational-authority? fixture)))))

(deftest concept-status-report-marks-unsupported-mappings
  (let [report (edn/read-string
                (slurp "examples/researcher-incentive/eas-06/concept-bindings.edn"))
        bindings (:bindings report)
        by-concept (into {} (map (juxt :concept identity) bindings))]
    (is (= :validated (get-in by-concept [:pro-rata :status])))
    (is (= :validated (get-in by-concept [:acceptance :status])))
    (is (= :simulated (get-in by-concept [:accountability :status])))
    (is (= :unsupported (get-in by-concept [:finality :status])))
    (is (= :unsupported (get-in by-concept [:operator-liveness :status])))
    (is (every? #(or (contains? % :operation) (contains? % :reason)) bindings))))
