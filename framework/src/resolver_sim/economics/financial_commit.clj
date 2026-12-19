(ns resolver-sim.economics.financial-commit
  "The single commit path for the shared financial state (GS-01).

   Every financial change is committed through
   `canonical-transition/commit!`: fenced against the predecessor version and
   root, idempotent by operation and intent, producing a content-addressed
   transition and receipt. Nothing else may change a committed state. A state
   that no longer matches its committed root was changed out of band, and
   `intact?` reports it.

   The ledger is a plain value (the canonical store slot plus a replay log), so
   it can live in a simulation world. Each commit wraps the slot in a transient
   in-memory store, runs the canonical commit, and reads the slot back. Authority
   is modeled: it asserts no external custody or production authority."
  (:require [resolver-sim.canonical-transition :as ct]
            [resolver-sim.economics.financial-effects :as fe]
            [resolver-sim.economics.financial-state :as fs]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]))

(defn- root [domain value]
  (ref/sha256-ref (canonical/domain-hash domain value)))

(def deployment-root (root "PRF_FINANCIAL_DEPLOYMENT_V1" {:application "prf/shared-financial-state"}))
(def profile-root
  "The versioned financial profile root: binds the state schema and the schema
   root of every financial effect contract into each transition."
  (fe/profile-root))
(def resource-key (root "PRF_FINANCIAL_RESOURCE_V1" {:ledger "shared-financial-state"}))

(defn new-ledger
  "A ledger at version 0 holding `state`."
  [state]
  (let [state-root (fs/state-root state)]
    {:version 0 :state state :state-root state-root :genesis/root state-root
     :transitions {} :genesis state :log []}))

(defn intent-root [{:keys [operation-id actor effects]}]
  (root "PRF_FINANCIAL_INTENT_V1" {:operation-id (str operation-id) :actor actor
                                   :effects effects}))

(defn- authorize [actor]
  (if (and (string? actor) (seq actor))
    {:valid? true :authority/root (root "PRF_FINANCIAL_AUTHORITY_V1"
                                        {:actor actor :basis :modeled})}
    {:valid? false}))

(defn- commit*
  [ledger {:keys [operation-id actor effects expected-version] :as operation}]
  (let [store (atom {:resources {resource-key (dissoc ledger :genesis :log)}})
        derive (fn [state]
                 (let [result (fs/apply-effects state effects)]
                   (when-not (:ok? result) (throw (ex-info "effects rejected" result)))
                   {:state (:state result)
                    :state/root (fs/state-root (:state result))
                    :effects/root (fs/effects-root effects)
                    :outcome :applied}))]
    (try
      (let [result (ct/commit! {:store store :store-key resource-key
                                :deployment-root deployment-root :resource-key resource-key
                                :operation-id (str operation-id)
                                :intent-root (intent-root operation)
                                :profile-root profile-root
                                :expected-version (or expected-version (:version ledger))
                                :predecessor-root (:state-root ledger)
                                :authority actor :authorize authorize :derive derive})
            slot (get-in @store [:resources resource-key])
            next-ledger (merge ledger (select-keys slot [:version :state :state-root :transitions]))]
        {:status (:status result) :transition (:transition result)
         :receipt (:receipt result)
         :ledger (if (= :committed (:status result))
                   (update next-ledger :log conj {:operation-id (str operation-id)
                                                  :actor actor :effects effects})
                   ledger)})
      (catch clojure.lang.ExceptionInfo e
        (let [data (ex-data e)]
          {:status :rejected :ledger ledger
           :error (or (:error data) (:reason data) :commit-rejected)
           :index (:index data)
           :detail (dissoc data :error :reason :index)})))))

(defn commit
  "Commit `effects` for `operation-id` by `actor`. Returns
   {:status :committed|:replayed|:rejected :ledger l' ...}. A rejection and an
   exact replay both leave the ledger unchanged.

   Each effect is validated against its versioned contract and committed WITH
   its contract id (`financial-effects/versioned`): an unversioned effect is
   stamped with its type's current contract, and an unknown, mismatched or
   malformed one is rejected as `:effect-contract-invalid` before anything is
   applied."
  [ledger {:keys [effects] :as operation}]
  (if-not (vector? effects)
    (commit* ledger operation)
    (let [checked (fe/versioned effects)]
      (if (:ok? checked)
        (commit* ledger (assoc operation :effects (:effects checked)))
        {:status :rejected :ledger ledger :error :effect-contract-invalid
         :index (:index checked) :detail {:violations (:violations checked)}}))))

(defn- last-receipt [ledger]
  (when-let [id (:operation-id (last (:log ledger)))]
    (->> (vals (:transitions ledger))
         (filter #(= id (get-in % [:receipt :operation/id])))
         first :receipt)))

(defn intact?
  "True when the committed state still matches its committed root and the
   last receipt. False means the state changed outside the commit path."
  [ledger]
  (let [receipt (last-receipt ledger)]
    (and (= (:state-root ledger) (fs/state-root (:state ledger)))
         (= (:state-root ledger)
            (if receipt (:successor/root receipt) (:genesis/root ledger))))))

(defn verify
  "Independently replay the whole log from genesis and check every committed
   transition and receipt against the replayed roots. Returns
   {:valid? bool :issues [...]}. Detects altered state, effects, roots or log."
  [ledger]
  (let [by-operation (into {} (map (fn [{:keys [transition receipt]}]
                                     [(:operation/id transition) {:transition transition
                                                                  :receipt receipt}])
                                   (vals (:transitions ledger))))
        step (fn [[state issues] {:keys [operation-id actor effects] :as operation}]
               (let [{:keys [transition receipt]} (get by-operation operation-id)
                     result (fs/apply-effects state effects)
                     next-state (:state result)
                     verified (when (and (:ok? result) transition receipt)
                                (ct/verify-commit
                                 {:transition transition :receipt receipt
                                  :predecessor-state state
                                  :predecessor-root (fs/state-root state)
                                  :deployment-root deployment-root :resource-key resource-key
                                  :operation-id operation-id
                                  :intent-root (intent-root operation)
                                  :verify-authority (fn [_] (authorize actor))
                                  :derive (fn [predecessor]
                                            (let [r (fs/apply-effects predecessor effects)]
                                              {:state/root (fs/state-root (:state r))
                                               :effects/root (fs/effects-root effects)}))}))]
                 [(if (:ok? result) next-state state)
                  (cond-> issues
                    (not (:ok? result)) (conj {:operation operation-id :issue :effects-do-not-apply})
                    (not (and (vector? effects)
                              (every? :effect/contract effects)
                              (:ok? (fe/versioned effects))
                              (= effects (:effects (fe/versioned effects)))))
                    (conj {:operation operation-id :issue :effect-contract-invalid})
                    (not (and transition receipt)) (conj {:operation operation-id :issue :record-missing})
                    (and verified (not (:valid? verified)))
                    (conj {:operation operation-id :issue :verification-failed
                           :detail (:issues verified)}))]))
        [final issues] (reduce step [(:genesis ledger) []] (:log ledger))
        issues (cond-> issues
                 (not= (fs/state-root final) (fs/state-root (:state ledger)))
                 (conj {:issue :state-differs-from-replay})
                 (not= (fs/state-root final) (:state-root ledger))
                 (conj {:issue :committed-root-differs-from-replay})
                 (not= (count (:log ledger)) (:version ledger))
                 (conj {:issue :log-version-mismatch}))]
    {:valid? (empty? issues) :issues issues}))
