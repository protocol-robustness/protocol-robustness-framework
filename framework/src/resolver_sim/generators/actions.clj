(ns resolver-sim.generators.actions
  "State-aware action generation from the SimulationAdapter action contract.

   The adapter supplies candidates for each actor. Generic orchestration adds
   event sequence/time fields and verifies each candidate by dispatching it
   against the current world."
  (:require [clojure.string :as str]
            [resolver-sim.protocols.protocol :as proto]))

(defn extension-provider
  "Resolve an optional generator provider using the selected protocol's
   existing extension namespace convention. The generic dispatcher does not
   name or branch on any protocol identifier."
  [protocol area operation]
  (let [protocol-id (proto/protocol-id protocol)
        extension (first (str/split protocol-id #"-"))
        provider (symbol (str "resolver-sim.generators." extension "." area)
                         (name operation))]
    (try
      (requiring-resolve provider)
      (catch java.io.FileNotFoundException _ nil))))

(defn- candidate-events
  "Build deterministic event candidates from adapter-owned legal actions."
  [protocol context world seq-number time]
  (if-let [provider (extension-provider protocol "actions" 'candidate-events)]
    (vec (provider world seq-number time))
    (let [actors (sort (keys (:agent-index context)))]
      (->> actors
           (mapcat (fn [actor]
                     (for [{:keys [action params]} (proto/available-actions protocol world actor)]
                       {:seq seq-number
                        :time time
                        :agent actor
                        :action (if (keyword? action) (name action) action)
                        :params (or params {})})))
           (sort-by (juxt :agent :action (comp pr-str :params)))
           vec))))

(defn valid-next-actions
  "Return protocol-valid next events for this world at seq/time.
   Uses protocol dispatch to validate candidate actions and avoid shadow logic."
  [protocol context world seq time]
  (->> (candidate-events protocol context world seq time)
       (filter (fn [ev]
                 (let [r (proto/dispatch-action protocol context world ev)]
                   (:ok r))))
       vec))
