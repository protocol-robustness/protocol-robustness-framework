(ns resolver-sim.allocation.certified-cancellation
  "Certified pre-randomness allocation cancellation through the shared
   canonical transition store. The panel proof is operation-specific; fencing,
   state commitment, replay, and receipt construction are shared."
  (:require [resolver-sim.assurance.canonical-force-authorisation :as cfa]
            [resolver-sim.canonical-transition :as transition]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.signed-external-decision :as signed]))

(def certificate-schema "certified-allocation-cancellation.v1")
(def position-schema "certified-allocation-cancellation-position.v1")
(def certificate-domain :certified-allocation-cancellation-v1)
(def position-domain :certified-allocation-cancellation-position-v1)
(def authority-domain :certified-allocation-cancellation-authority-v1)
(def effects-domain :certified-allocation-cancellation-effects-v1)
(def panel-role :allocation-cancellation-panel-member)
(def panel-schema "allocation-cancellation-panel-policy.v1")
(def panel-domain :allocation-cancellation-panel-policy-v1)
(def profile-schema "probabilistic-allocation-cancellation-profile.v1")
(def profile-id "prf.lifecycle-window/probabilistic-allocation")
(def profile-version 1)
(def cancellation-action :cancel-allocation-round)
(def cancellation-effects
  #{:invalidate-authorisation :release-reservation :prevent-consumption
    :emit-terminal-cancellation-receipt :preserve-cancellation-evidence})

(def ^:private certificate-fields
  #{:certificate/schema :deployment/root :operation/id :certificate/binding :certificate/binding-root
    :certificate/panel-root :certificate/positions :certificate/root})
(def ^:private position-fields
  #{:position/schema :deployment/root :position/member-key-id :operation/id :binding/root :panel/root :decision :position/root
    :signature})

(defn- root [domain value]
  (hash-ref/sha256-ref (hc/domain-hash domain value)))

(defn- valid-version-window? [window version]
  (and (map? window)
       (= #{:version/from :version/through} (set (keys window)))
       (integer? (:version/from window))
       (integer? (:version/through window))
       (<= 0 (:version/from window) (:version/through window))
       (integer? version)
       (<= (:version/from window) version (:version/through window))))

(defn panel-policy-root
  [policy]
  (root panel-domain (dissoc policy :panel/root)))

(defn valid-panel-policy?
  [policy]
  (and (map? policy)
       (= panel-schema (:panel/schema policy))
       (some? (:panel/id policy))
       (= 1 (:panel/version policy))
       (= 3 (:panel/member-count policy))
       (= 2 (:panel/threshold policy))
       (vector? (:panel/key-ids policy))
       (= 3 (count (:panel/key-ids policy)))
       (= 3 (count (distinct (:panel/key-ids policy))))
       (= (:panel/key-ids policy) (vec (sort-by pr-str (:panel/key-ids policy))))
       (every? some? (:panel/key-ids policy))
       (= (:panel/root policy) (panel-policy-root (dissoc policy :panel/root)))))

(defn build-panel-policy
  "Pin exactly three distinct trusted key ids and the canonical 2-of-3 rule."
  [panel-id key-ids]
  (when-not (and (vector? key-ids) (= 3 (count key-ids))
                 (= 3 (count (distinct key-ids))) (every? some? key-ids))
    (throw (ex-info "allocation cancellation panel must name three distinct keys"
                    {:key-ids key-ids})))
  (let [body {:panel/schema panel-schema :panel/id panel-id :panel/version 1
              :panel/member-count 3 :panel/threshold 2
              :panel/key-ids (vec (sort-by pr-str key-ids))}]
    (assoc body :panel/root (panel-policy-root body))))

(defn target-state-root [target-state]
  (root :allocation-cancellation-target-state-v1 target-state))

(defn cancellation-binding-root [binding]
  (cfa/cancellation-binding-hash binding))

(defn build-cancellation-binding
  "Build the complete Cfa binding for an allocation-round cancellation. The
   state evidence root is the full shared-world predecessor; target hash is the
   exact allocation-round record root."
  [{:keys [target-id target-state world-root resource-key panel-policy
           reason validity-window]}]
  (when-not (and (some? target-id)
                 (hash-ref/valid-sha256-ref? world-root)
                 (hash-ref/valid-sha256-ref? resource-key)
                 (valid-panel-policy? panel-policy)
                 (some? reason) (valid-version-window? validity-window
                                                       (:version/from validity-window)))
    (throw (ex-info "allocation cancellation binding inputs are incomplete" {})))
  (let [body {:target/id target-id
              :target/hash (target-state-root target-state)
              :lifecycle/profile-id profile-id
              :lifecycle/profile-version profile-version
              :target/state-evidence-root world-root
              :cancellation/action cancellation-action
              :cancellation/effects (vec (sort-by pr-str cfa/cancellation-effects))
              :cancellation/reason reason
              :decision/profile-id (:panel/id panel-policy)
              :policy/instance (:panel/root panel-policy)
              :decision/validity-window validity-window
              :conflict/consumption-key resource-key}]
    (assoc body :cancellation/binding-hash
           (cancellation-binding-root body))))

(defn sign-position
  "Sign one approve/dissent position over the exact complete cancellation
   binding and panel policy roots."
  [binding panel-policy deployment-root operation-id decision private-key key-id]
  (when-not (and (cfa/cancellation-binding-complete? binding)
                 (cfa/cancellation-binding-hash-valid? binding)
                 (valid-panel-policy? panel-policy)
                 (hash-ref/valid-sha256-ref? deployment-root)
                 (contains? #{:approve :dissent} decision)
                 (contains? (set (:panel/key-ids panel-policy)) key-id))
    (throw (ex-info "invalid allocation cancellation position context"
                    {:decision decision :key-id key-id})))
  (let [body {:position/schema position-schema
              :deployment/root deployment-root
              :position/member-key-id key-id
              :operation/id operation-id
              :binding/root (:cancellation/binding-hash binding)
              :panel/root (:panel/root panel-policy)
              :decision decision}
        position (assoc body :position/root (root position-domain body))]
    (signed/sign-envelope position position-domain private-key key-id)))

(defn certificate-root [certificate]
  (root certificate-domain (dissoc certificate :certificate/root)))

(defn assemble-certificate
  "Assemble the three signed panel positions. Integrity is checked here;
   callers still use `verify-certificate` before issuing a transition."
  [binding panel-policy deployment-root operation-id positions]
  (when-not (and (cfa/cancellation-binding-complete? binding)
                 (cfa/cancellation-binding-hash-valid? binding)
                 (valid-panel-policy? panel-policy)
                 (hash-ref/valid-sha256-ref? deployment-root)
                 (vector? positions) (= 3 (count positions)))
    (throw (ex-info "invalid allocation cancellation certificate inputs" {})))
  (let [positions (vec (sort-by #(pr-str (get-in % [:signature :key-id])) positions))
        body {:certificate/schema certificate-schema
              :deployment/root deployment-root
              :operation/id operation-id
              :certificate/binding binding
              :certificate/binding-root (:cancellation/binding-hash binding)
              :certificate/panel-root (:panel/root panel-policy)
              :certificate/positions positions}]
    (assoc body :certificate/root (certificate-root body))))

(defn verify-certificate
  "Verify certificate structure, full target binding, 2-of-3 member signatures,
   and the open probabilistic-allocation lifecycle window."
  [{:keys [certificate panel-policy trust-policy current-binding
           target-state resource-key current-version deployment-root]}]
  (let [binding (:certificate/binding certificate)
        positions (:certificate/positions certificate)
        member-ids (mapv #(get-in % [:signature :key-id]) positions)
        roots (mapv :position/root positions)
        profiles (cfa/classify-cancellation
                  {:member-count 3 :threshold 2
                   :profile-id (:decision/profile-id binding)
                   :named-policy? true
                   :window cfa/probabilistic-allocation-window}
                  target-state)
        signature-results
        (mapv (fn [position]
                (let [errors (cond-> []
                               (not= position-fields (set (keys position))) (conj :position/shape-mismatch)
                               (not= position-schema (:position/schema position)) (conj :position/schema-mismatch)
                               (not= (get-in position [:signature :key-id])
                                     (:position/member-key-id position)) (conj :position/member-mismatch)
                               (not= deployment-root (:deployment/root position)) (conj :position/deployment-mismatch)
                               (not= (:deployment/root certificate) (:deployment/root position)) (conj :position/certificate-deployment-mismatch)
                               (not (contains? #{:approve :dissent} (:decision position))) (conj :position/invalid-decision)
                               (not= (:certificate/binding-root certificate) (:binding/root position)) (conj :position/binding-mismatch)
                               (not= (:certificate/panel-root certificate) (:panel/root position)) (conj :position/panel-mismatch)
                               (not= (:operation/id certificate) (:operation/id position)) (conj :position/operation-mismatch)
                               (not= (:position/root position)
                                     (root position-domain (dissoc position :position/root :signature)))
                               (conj :position/root-mismatch))
                      signature (when (empty? errors)
                                  (signed/verify-envelope position position-domain
                                                          trust-policy panel-role))]
                  {:valid? (and (empty? errors) (:valid? signature))
                   :key-id (:key-id signature) :errors errors
                   :reason (:reason signature)}))
              positions)
        approved (count (filter #(= :approve (:decision %)) positions))
        expected-binding (select-keys current-binding cfa/cancellation-binding-fields)
        observed-binding (select-keys binding cfa/cancellation-binding-fields)
        errors (cond-> []
                 (not= certificate-fields (set (keys certificate))) (conj :certificate/shape-mismatch)
                 (not= certificate-schema (:certificate/schema certificate)) (conj :certificate/schema-mismatch)
                 (not= deployment-root (:deployment/root certificate)) (conj :certificate/deployment-mismatch)
                 (not (hash-ref/valid-sha256-ref? (:deployment/root certificate))) (conj :certificate/deployment-invalid)
                 (not= (:certificate/root certificate) (certificate-root certificate)) (conj :certificate/root-mismatch)
                 (not (cfa/cancellation-binding-hash-valid? binding)) (conj :binding/root-invalid)
                 (not= (conj cfa/cancellation-binding-fields :cancellation/binding-hash)
                       (set (keys binding))) (conj :binding/shape-mismatch)
                 (not= (:certificate/binding-root certificate) (:cancellation/binding-hash binding)) (conj :certificate/binding-root-mismatch)
                 (not (some? (:operation/id certificate))) (conj :certificate/operation-id-missing)
                 (not (valid-panel-policy? panel-policy)) (conj :panel-policy/invalid)
                 (not= (:panel/root panel-policy) (:certificate/panel-root certificate)) (conj :certificate/panel-mismatch)
                 (not= (:panel/id panel-policy) (:decision/profile-id binding)) (conj :binding/decision-profile-mismatch)
                 (not= (:panel/root panel-policy) (:policy/instance binding)) (conj :binding/policy-instance-mismatch)
                 (not= cancellation-action (:cancellation/action binding)) (conj :binding/action-mismatch)
                 (not= cfa/cancellation-effects (set (:cancellation/effects binding))) (conj :binding/effects-mismatch)
                 (not= profile-id (:lifecycle/profile-id binding)) (conj :binding/lifecycle-profile-mismatch)
                 (not= profile-version (:lifecycle/profile-version binding)) (conj :binding/lifecycle-version-mismatch)
                 (not (valid-version-window? (:decision/validity-window binding)
                                             current-version)) (conj :binding/validity-window-mismatch)
                 (not= 3 (count positions)) (conj :certificate/member-count-mismatch)
                 (not= 3 (count (distinct member-ids))) (conj :certificate/duplicate-member)
                 (not= (:panel/key-ids panel-policy) member-ids) (conj :certificate/panel-membership-mismatch)
                 (not= 3 (count (distinct roots))) (conj :certificate/duplicate-position-root)
                 (not= expected-binding observed-binding) (conj :binding/current-state-mismatch)
                 (not= (:conflict/consumption-key binding) resource-key) (conj :binding/conflict-key-mismatch)
                 (not= :open (:cancellation/window profiles)) (conj :lifecycle/window-closed)
                 (not (:cancellation/profile-conforming? profiles)) (conj :decision/profile-invalid)
                 (< approved 2) (conj :decision/threshold-not-met)
                 (not (every? :valid? signature-results)) (conj :certificate/signature-invalid))]
    {:valid? (empty? errors)
     :errors errors
     :signature-results signature-results
     :authority/root (when (empty? errors)
                       (root authority-domain
                             {:certificate/root (:certificate/root certificate)
                              :binding/root (:certificate/binding-root certificate)
                              :panel/root (:certificate/panel-root certificate)}))
     :binding/root (:certificate/binding-root certificate)
     :cancellation/window (:cancellation/window profiles)}))

(defn allocation-effects [binding]
  (let [body {:effects/schema "certified-allocation-cancellation-effects.v1"
              :effects/kinds (vec (sort cfa/cancellation-effects))
              :effects/target-id (:target/id binding)
              :effects/action (:cancellation/action binding)}]
    (assoc body :effects/root (root effects-domain body))))

(def allocation-profile-root
  (root :probabilistic-allocation-cancellation-profile-v1
        {:profile/schema profile-schema
         :lifecycle/profile-id profile-id
         :lifecycle/profile-version profile-version
         :open-state :allocation-committed
         :successor-state :cancelled
         :effects (vec (sort cfa/cancellation-effects))}))

(def allocation-progress-profile-root
  (root :probabilistic-allocation-progress-profile-v1
        {:profile/schema "probabilistic-allocation-progress-profile.v1"
         :lifecycle/profile-id profile-id
         :lifecycle/profile-version profile-version
         :transitions (into (sorted-map-by #(compare (pr-str %1) (pr-str %2)))
                            (map (fn [[from to]] [from (vec (sort to))]))
                            (:transitions cfa/probabilistic-allocation-window))}))

(defn allocation-round-genesis
  "Canonical pre-cutpoint lifecycle record to place under
   `[:allocation-rounds target-id]` in the shared world state."
  [round-id]
  {:round/id round-id
   :round/state :allocation-committed
   :reservation/status :reserved
   :authorisation/status :active
   :consumption/status :unconsumed})

(defn open-durable-allocation-world-store
  "Open the same deployment-keyed durable world slot as the SEW adapter. The
   supplied world is used only to initialize a store that has no genesis yet."
  [store-directory deployment-root world]
  (transition/open-durable-world-store
   store-directory deployment-root world
   (hash-ref/sha256-ref
    (hc/hash-with-intent {:hash/intent :world-structure} world))))

(defn advance-round!
  "Advance an allocation round through the same world slot and stable resource
   key as certified cancellation. `verify-authority` verifies the
   operation-specific randomness/request evidence and returns its root."
  [{:keys [store store-key deployment-root target-id operation-id next-state
           predecessor-root expected-version expected-state authority verify-authority]}]
  (let [resource-key (transition/contention-key {:deployment-root deployment-root
                                                 :target-kind :prf/allocation-round
                                                 :target-id target-id})
        _ (when-not (= store-key (transition/world-store-key deployment-root))
            (throw (ex-info "allocation transition store is bound to another deployment"
                            {:reason :deployment/store-key-mismatch})))
        world (transition/current-state store store-key)
        current-state (get-in world [:allocation-rounds target-id :round/state])
        intent {:deployment/root deployment-root :target/id target-id
                :predecessor/root predecessor-root :from expected-state :to next-state
                :operation/id operation-id}
        intent-root (root :prf-allocation-round-transition-intent-v1 intent)
        effects-body {:effects/schema "probabilistic-allocation-round-effects.v1"
                      :effects/target-id target-id :effects/from expected-state
                      :effects/to next-state}
        effects (assoc effects-body :effects/root
                       (root :prf-allocation-round-effects-v1 effects-body))]
    (if-let [prior (transition/replay store store-key deployment-root resource-key
                                      operation-id intent-root)]
      (assoc prior :world (transition/current-state store store-key))
      (let [world (transition/current-state store store-key)
            current-root (hash-ref/sha256-ref
                          (hc/hash-with-intent {:hash/intent :world-structure} world))
            current-state (get-in world [:allocation-rounds target-id :round/state])
            allowed-next (get-in cfa/probabilistic-allocation-window
                                 [:transitions current-state])]
        (when-not (and (hash-ref/valid-sha256-ref? predecessor-root)
                       (integer? expected-version)
                       (= predecessor-root current-root)
                       (= expected-state current-state)
                       (contains? allowed-next next-state)
                       (fn? verify-authority))
          (throw (ex-info "allocation round transition is not permitted"
                          {:reason :round/transition-invalid
                           :from current-state :to next-state})))
        (let [result
              (transition/commit!
               {:store store :store-key store-key
                :deployment-root deployment-root :resource-key resource-key
                :operation-id operation-id :intent-root intent-root
                :profile-root allocation-progress-profile-root
                :expected-version expected-version :predecessor-root predecessor-root
                :authority authority
                :authorize (fn [evidence]
                             (let [verified (verify-authority evidence)]
                               (assoc verified :authority/root (:authority/root verified))))
                :derive (fn [current-world]
                          (let [observed-root (hash-ref/sha256-ref
                                               (hc/hash-with-intent {:hash/intent :world-structure}
                                                                    current-world))
                                observed-state (get-in current-world
                                                       [:allocation-rounds target-id :round/state])]
                            (when-not (and (= observed-root predecessor-root)
                                           (= observed-state expected-state))
                              (throw (ex-info "allocation round predecessor is stale"
                                              {:reason :fence/stale})))
                            (let [next-world (assoc-in current-world
                                                       [:allocation-rounds target-id :round/state]
                                                       next-state)
                                  successor-root (hash-ref/sha256-ref
                                                  (hc/hash-with-intent {:hash/intent :world-structure}
                                                                       next-world))]
                              {:state next-world :state/root successor-root
                               :effects effects :effects/root (:effects/root effects)
                               :terminal? (= :claim-consumption-started next-state)
                               :outcome next-state})))})]
          (assoc result :world (transition/current-state store store-key)))))))

(defn commit-certified-cancellation!
  "Commit a certified pre-randomness allocation cancellation through the same
   shared world slot used by other operation profiles. The authority proof and
   lifecycle are profile-specific; predecessor fencing, deterministic state
   commitment, replay, and receipt creation use canonical-transition."
  [{:keys [store store-key deployment-root target-id operation-id certificate
           panel-policy trust-policy]}]
  (let [resource-key (transition/contention-key {:deployment-root deployment-root
                                                 :target-kind :prf/allocation-round
                                                 :target-id target-id})
        intent-root (:certificate/root certificate)]
    (when-not (= operation-id (:operation/id certificate))
      (throw (ex-info "operation id is not committed by certificate"
                      {:reason :operation/id-mismatch})))
    (when-not (= store-key (transition/world-store-key deployment-root))
      (throw (ex-info "allocation transition store is bound to another deployment"
                      {:reason :deployment/store-key-mismatch})))
    (if-let [prior (transition/replay store store-key deployment-root resource-key
                                      operation-id intent-root)]
      (assoc prior :world (transition/current-state store store-key))
      (let [world (transition/current-state store store-key)
            current-view (transition/current store store-key resource-key)
            expected-version (:fence/version current-view)
            predecessor-root (hash-ref/sha256-ref
                              (hc/hash-with-intent {:hash/intent :world-structure} world))
            round (get-in world [:allocation-rounds target-id])
            target-root (target-state-root round)
            binding (:certificate/binding certificate)
            expected-binding (assoc binding
                                    :target/hash target-root
                                    :target/state-evidence-root predecessor-root
                                    :policy/instance (:panel/root panel-policy)
                                    :cancellation/effects (vec (sort-by pr-str cfa/cancellation-effects))
                                    :conflict/consumption-key resource-key)
            verified (verify-certificate {:certificate certificate :panel-policy panel-policy
                                          :trust-policy trust-policy
                                          :current-binding expected-binding
                                          :target-state (:round/state round)
                                          :resource-key resource-key
                                          :current-version expected-version
                                          :deployment-root deployment-root})]
        (when-not (and round
                       (= :allocation-committed (:round/state round))
                       (= :reserved (:reservation/status round))
                       (= :active (:authorisation/status round))
                       (= :unconsumed (:consumption/status round))
                       (:valid? verified))
          (throw (ex-info "certified allocation cancellation rejected"
                          {:reason :cancellation/admission-rejected
                           :verification verified})))
        (let [effects (allocation-effects binding)
              result
              (transition/commit!
               {:store store :store-key store-key
                :deployment-root deployment-root :resource-key resource-key
                :operation-id operation-id :intent-root intent-root
                :profile-root allocation-profile-root
                :expected-version expected-version
                :predecessor-root predecessor-root
                :authority certificate
                :authorize (fn [cert]
                             (let [result (verify-certificate
                                           {:certificate cert :panel-policy panel-policy
                                            :trust-policy trust-policy
                                            :current-binding expected-binding
                                            ;; The transition authority checks the current
                                            ;; predecessor/version before invoking authorize;
                                            ;; this captured state is therefore the state under
                                            ;; the same fence and avoids a nested durable-store lock.
                                            :target-state (:round/state round)
                                            :resource-key resource-key
                                            :current-version expected-version
                                            :deployment-root deployment-root})]
                               (assoc result :authority/root (:authority/root result))))
                :derive (fn [current-world]
                          (let [current-round (get-in current-world [:allocation-rounds target-id])
                                current-root (hash-ref/sha256-ref
                                              (hc/hash-with-intent {:hash/intent :world-structure}
                                                                   current-world))]
                            (when-not (and (= predecessor-root current-root)
                                           (= :allocation-committed (:round/state current-round)))
                              (throw (ex-info "allocation cancellation fence is stale"
                                              {:reason :fence/stale})))
                            (let [next-world (-> current-world
                                                 (assoc-in [:allocation-rounds target-id :round/state] :cancelled)
                                                 (assoc-in [:allocation-rounds target-id :reservation/status] :released)
                                                 (assoc-in [:allocation-rounds target-id :authorisation/status] :invalidated)
                                                 (assoc-in [:allocation-rounds target-id :consumption/status] :prevented)
                                                 (assoc-in [:allocation-rounds target-id :cancellation/certificate-root]
                                                           (:certificate/root certificate))
                                                 (assoc-in [:allocation-rounds target-id :cancellation/effects-root]
                                                           (:effects/root effects)))
                                  state-root (hash-ref/sha256-ref
                                              (hc/hash-with-intent {:hash/intent :world-structure} next-world))]
                              {:state next-world :state/root state-root
                               :effects effects :effects/root (:effects/root effects)
                               :terminal? true :outcome :cancelled})))})]
          (assoc result :world (transition/current-state store store-key)))))))

(defn verify-certified-cancellation-commit
  "Independently reconstruct the certified cancellation successor and effects
   from its committed predecessor and signed authority certificate."
  [{:keys [transition-record receipt predecessor-world certificate panel-policy
           trust-policy deployment-root target-id]}]
  (let [resource-key (transition/contention-key {:deployment-root deployment-root
                                                 :target-kind :prf/allocation-round
                                                 :target-id target-id})
        predecessor-root (hash-ref/sha256-ref
                          (hc/hash-with-intent {:hash/intent :world-structure}
                                               predecessor-world))
        predecessor-round (get-in predecessor-world [:allocation-rounds target-id])
        binding (:certificate/binding certificate)
        expected-binding (assoc binding
                                :target/hash (target-state-root predecessor-round)
                                :target/state-evidence-root predecessor-root
                                :policy/instance (:panel/root panel-policy)
                                :conflict/consumption-key resource-key)
        verified (verify-certificate {:certificate certificate
                                      :panel-policy panel-policy
                                      :trust-policy trust-policy
                                      :current-binding expected-binding
                                      :target-state (:round/state predecessor-round)
                                      :resource-key resource-key
                                      :current-version (:fence/version transition-record)
                                      :deployment-root deployment-root})
        effects (allocation-effects binding)
        derive (fn [world]
                 (let [round (get-in world [:allocation-rounds target-id])]
                   (when-not (and (:valid? verified)
                                  (= :allocation-committed (:round/state round))
                                  (= :reserved (:reservation/status round))
                                  (= :active (:authorisation/status round))
                                  (= :unconsumed (:consumption/status round)))
                     (throw (ex-info "certified cancellation predecessor is ineligible"
                                     {:reason :verification/predecessor-ineligible})))
                   (let [next-world (-> world
                                        (assoc-in [:allocation-rounds target-id :round/state] :cancelled)
                                        (assoc-in [:allocation-rounds target-id :reservation/status] :released)
                                        (assoc-in [:allocation-rounds target-id :authorisation/status] :invalidated)
                                        (assoc-in [:allocation-rounds target-id :consumption/status] :prevented)
                                        (assoc-in [:allocation-rounds target-id :cancellation/certificate-root]
                                                  (:certificate/root certificate))
                                        (assoc-in [:allocation-rounds target-id :cancellation/effects-root]
                                                  (:effects/root effects)))
                         state-root (hash-ref/sha256-ref
                                     (hc/hash-with-intent {:hash/intent :world-structure}
                                                          next-world))]
                     {:state next-world :state/root state-root
                      :effects effects :effects/root (:effects/root effects)
                      :terminal? true :outcome :cancelled})))
        result (transition/verify-commit
                {:transition transition-record :receipt receipt
                 :deployment-root deployment-root :resource-key resource-key
                 :operation-id (:operation/id certificate)
                 :intent-root (:certificate/root certificate)
                 :predecessor-state predecessor-world
                 :predecessor-root predecessor-root
                 :verify-authority (fn [evidence]
                                     (if (and (= (:certificate/root evidence)
                                                 (:certificate/root certificate))
                                              (:valid? verified))
                                       {:valid? true :authority/root (:authority/root verified)}
                                       {:valid? false}))
                 :derive derive})]
    (assoc result :certificate/verification verified)))
