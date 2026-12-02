(ns resolver-sim.cancellation.prospective
  "Prospective party-cancellation intent and permit artifacts.

   These artifacts are deliberately separate from cancellation-operation.v1
   and its retrospective admission decision."
  (:require [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.signed-external-decision :as signed]
            [resolver-sim.canonical-transition :as transition]
            [resolver-sim.cancellation.semantic :as semantic]
            [resolver-sim.cancellation.sew-projection :as sew-projection]
            [resolver-sim.protocols.sew.lifecycle :as sew-lifecycle]
            [resolver-sim.protocols.sew.types :as sew-types]
            [resolver-sim.time.context :as time-context]))

(def intent-schema "sew-party-cancellation-intent.v1")
(def permit-schema "sew-party-cancellation-permit.v1")
(def intent-domain :sew-party-cancellation-intent-v1)
(def permit-domain :sew-party-cancellation-permit-v1)
(def party-role :protocol-party-cancellation)
(def permit-issuer-role :cancellation-permit-issuer)
(def effect-kinds #{:record-party-agreement :refund-sender})
(def ordinary-profile-schema "sew-ordinary-party-cancellation-profile.v1")
(def ordinary-profile-root
  (hash-ref/sha256-ref
   (hc/domain-hash :sew-ordinary-party-cancellation-profile-v1
                   {:profile/schema ordinary-profile-schema
                    :predecessor/state :pending
                    :effects/kinds (vec (sort effect-kinds))
                    :policy/schema semantic/policy-schema})))
(def ordinary-lifecycle-profile-id "sew.lifecycle-window/ordinary-party-cancellation")
(def ordinary-lifecycle-profile-version 1)
(def ^:private intent-fields
  #{:intent/schema :deployment/root :protocol/id :workflow/id :resource/key :state-before/root
    :lifecycle/head-root :lifecycle/profile-id :lifecycle/profile-version
    :policy/root :party :principal :effects/intent-kind :operation/id
    :fence/expected-version :intent/root :signature})
(def ^:private permit-fields
  #{:permit/schema :intent/root :deployment/root :resource/key :operation/id
    :principal :profile/root :window/state :lifecycle/profile-id
    :lifecycle/profile-version :fence :effects/intent-kind :policy/root
    :issuer :issuer-config/root :permit/root :signature})

(defn- root [domain artifact root-key]
  (hash-ref/sha256-ref (hc/domain-hash domain (dissoc artifact root-key :signature))))

(defn intent-root [intent] (root intent-domain intent :intent/root))
(defn permit-root [permit] (root permit-domain permit :permit/root))

(defn sew-world-root
  "Canonical state root used by the SEW ordinary cancellation profile."
  [world]
  (hash-ref/sha256-ref (hc/hash-with-intent {:hash/intent :world-structure} world)))

(defn sew-world-store-key
  "One shared store slot per deployment. Escrow transition records retain
   per-resource contention keys while all updates serialize against the
   authoritative complete SEW world."
  [deployment-root]
  (transition/world-store-key deployment-root))

(defn new-sew-world-store
  "Create the reference shared-world store and install its single genesis."
  [deployment-root world]
  (transition/new-world-store deployment-root world (sew-world-root world)))

(defn open-durable-sew-world-store
  "Open the deployment-keyed durable shared-world store. Allocation and SEW
   profiles must use this same directory to contend on one durable head."
  [store-directory deployment-root world]
  (transition/open-durable-world-store store-directory deployment-root world
                                       (sew-world-root world)))

(defn durable-execution-context
  "Build trusted replay configuration for authoritative cancellation.

   The runner invokes the initializer with its fully initialized genesis
   world, so a first run installs exactly that head and a restart recovers the
   already committed head. `profile-config` carries authority policies and
   must come from the trusted caller, not scenario input."
  [store-directory deployment-root profile-config]
  (when-not (hash-ref/valid-sha256-ref? deployment-root)
    (throw (ex-info "invalid active cancellation deployment root"
                    {:reason :deployment/root-invalid})))
  (let [base (assoc profile-config :deployment/root deployment-root)]
    (assoc base :store/initialize
           (fn [world]
             (let [world-store (open-durable-sew-world-store
                                store-directory deployment-root world)]
               (-> (merge base world-store
                          {:world/current (transition/current-state
                                           (:store world-store)
                                           (:store/key world-store))})
                   (dissoc :store/initialize)))))))

(defn sew-escrow-resource-key [deployment-root workflow-id]
  (transition/contention-key {:deployment-root deployment-root
                              :target-kind :sew/escrow
                              :target-id workflow-id}))

(defn ordinary-lifecycle-head-root
  "The ordinary SEW profile's lifecycle head is the complete authoritative
   world-state root. This binds cancellation to every relevant world mutation."
  [world]
  (sew-world-root world))

(defn- ordinary-sew-transition
  [world workflow-id party cancel-strategy]
  (let [before-root (sew-world-root world)
        path (case party :sender :sender-cancel :recipient :recipient-cancel nil)
        result (case party
                 :sender (sew-lifecycle/sender-cancel world workflow-id
                                                     (get-in world [:escrow-transfers workflow-id :from])
                                                     cancel-strategy)
                 :recipient (sew-lifecycle/recipient-cancel world workflow-id
                                                            (get-in world [:escrow-transfers workflow-id :to])
                                                            cancel-strategy)
                 nil)]
    (when-not path
      (throw (ex-info "ordinary cancellation requires a party" {:party party})))
    (when-not (:ok result)
      (throw (ex-info "SEW lifecycle rejected ordinary cancellation"
                      {:reason :sew/cancellation-rejected :error (:error result)})))
    (let [next-world (:world result)
          effects (sew-projection/project-effects world workflow-id path cancel-strategy)
          terminal? (sew-types/terminal-state? next-world workflow-id)]
      {:state next-world
       :state/root (sew-world-root next-world)
       :effects effects
       :effects/root (:effects/root effects)
       :terminal? terminal?
       :outcome (if terminal? :terminal-cancellation :party-agreement-recorded)
       :predecessor/root before-root})))

(defn- commit-replay-progress
  "Carry replay-local logical progress into the same fenced world transition
   while retaining protocol time from the authoritative predecessor. Scenario
   timestamps never advance authoritative block time."
  [result predecessor-world replay-time-context]
  (if-not (map? replay-time-context)
    result
    (let [current-time (time-context/temporal-context predecessor-world)
          next-time (assoc current-time
                           :step (max (inc (long (:step current-time 0)))
                                      (long (:step replay-time-context 0)))
                           :event-seq (max (inc (long (:event-seq current-time 0)))
                                           (long (:event-seq replay-time-context 0))))
          next-world (time-context/with-temporal-context (:state result) next-time)]
      (assoc result :state next-world :state/root (sew-world-root next-world)))))

(defn classify-ordinary-intent
  "Recompute the ordinary SEW window against the current complete world. The
   only open predecessor is a pending escrow at the exact signed world root."
  [world intent]
  (let [workflow-id (:workflow/id intent)
        transfer (get-in world [:escrow-transfers workflow-id])
        profile-valid? (and (= ordinary-lifecycle-profile-id (:lifecycle/profile-id intent))
                            (= ordinary-lifecycle-profile-version (:lifecycle/profile-version intent)))
        world-root (sew-world-root world)]
    {:window/state (if (and transfer profile-valid?
                            (= world-root (:state-before/root intent))
                            (= world-root (:lifecycle/head-root intent))
                            (= :pending (sew-types/escrow-state world workflow-id)))
                     :open :invalid)
     :state/root world-root
     :blocking-reasons (cond-> []
                         (nil? transfer) (conj :target/not-found)
                         (not profile-valid?) (conj :lifecycle/profile-mismatch)
                         (not= world-root (:state-before/root intent)) (conj :state/stale)
                         (not= world-root (:lifecycle/head-root intent)) (conj :lifecycle/stale)
                         (and transfer (not= :pending (sew-types/escrow-state world workflow-id)))
                         (conj :snapshot/not-pending))}))

(defn authorize-ordinary-intent
  "Operation-specific authorization and effect check used by permit issuance.
   It binds the signer to the current sender/recipient and independently
   recomputes whether this intent records agreement or refunds."
  [world policy intent _verified-signer]
  (let [workflow-id (:workflow/id intent)
        transfer (get-in world [:escrow-transfers workflow-id])
        party (:party intent)
        expected-principal (case party
                             :sender (:from transfer)
                             :recipient (:to transfer)
                             nil)
        policy-valid? (and (semantic/policy-root-valid? policy)
                           (= (:policy/root policy) (:policy/root intent))
                           (:policy/can-cancel? policy))
        strategy {:can-cancel? (:policy/can-cancel? policy)
                  :unilateral-cancel? (:policy/unilateral-cancel? policy)}
        path (case party :sender :sender-cancel :recipient :recipient-cancel nil)
        effects (when (and transfer path policy-valid?
                           (= :pending (sew-types/escrow-state world workflow-id)))
                  (sew-projection/project-effects world workflow-id path strategy))
        valid? (and transfer path policy-valid?
                    (= :open (:window/state (classify-ordinary-intent world intent)))
                    (= expected-principal (:principal intent))
                    (= (:effects/kind effects) (:effects/intent-kind intent)))]
    {:valid? (boolean valid?)
     :profile/root ordinary-profile-root
     :reason (cond
               (not transfer) :target/not-found
               (not policy-valid?) :policy/invalid-or-forbidden
               (not= expected-principal (:principal intent)) :authority/not-current-party
               (not= :open (:window/state (classify-ordinary-intent world intent))) :window/not-open
               (not= (:effects/kind effects) (:effects/intent-kind intent)) :intent/effect-mismatch
               :else nil)}))

(declare sign-intent issue-permit)

(defn sign-ordinary-intent
  "Build and sign ordinary intent bindings from the current shared-world slot.
   The intended effect is derived from the current policy and escrow state."
  [{:keys [store store-key deployment-root protocol-id workflow-id party
           policy principal operation-id private-key key-id]}]
  (let [resource-key (sew-escrow-resource-key deployment-root workflow-id)
        view (transition/current store store-key resource-key)
        world (transition/current-state store store-key)
        policy-valid? (and (semantic/policy-root-valid? policy)
                           (:policy/can-cancel? policy))
        expected-principal (case party
                             :sender (get-in world [:escrow-transfers workflow-id :from])
                             :recipient (get-in world [:escrow-transfers workflow-id :to])
                             nil)
        strategy {:can-cancel? (:policy/can-cancel? policy)
                  :unilateral-cancel? (:policy/unilateral-cancel? policy)}
        path (case party :sender :sender-cancel :recipient :recipient-cancel nil)
        effects (when (and path world policy-valid?
                           (= :pending (sew-types/escrow-state world workflow-id)))
                  (sew-projection/project-effects world workflow-id path strategy))]
    (when-not (and view (= (:state/root view) (sew-world-root world))
                   (= :pending (sew-types/escrow-state world workflow-id))
                   policy-valid? (= principal expected-principal) effects)
      (throw (ex-info "ordinary party intent is not issuable"
                      {:reason :intent/issuance-rejected :workflow-id workflow-id})))
    (sign-intent {:deployment-root deployment-root
                  :protocol-id protocol-id :workflow-id workflow-id
                  :resource-key resource-key
                  :state-before-root (:state/root view)
                  :lifecycle-head-root (ordinary-lifecycle-head-root world)
                  :profile-id ordinary-lifecycle-profile-id
                  :profile-version ordinary-lifecycle-profile-version
                  :policy-root (:policy/root policy)
                  :party party :principal principal
                  :effect-kind (:effects/kind effects)
                  :operation-id operation-id
                  :expected-version (:fence/version view)}
                 private-key key-id)))

(defn issue-ordinary-permit
  "Issue an ordinary permit using profile-owned current-state and policy
   checks. The permit issuer key is distinct from the party signer key."
  [{:keys [store store-key deployment-root workflow-id intent policy
           party-trust-policy key->principal issuer-private-key issuer-key-id
           issuer-config-root]}]
  (let [resource-key (sew-escrow-resource-key deployment-root workflow-id)
        view (transition/current store store-key resource-key)
        world (transition/current-state store store-key)]
    (when-not (and view (= workflow-id (:workflow/id intent))
                   (= ordinary-lifecycle-profile-id (:lifecycle/profile-id intent))
                   (= ordinary-lifecycle-profile-version (:lifecycle/profile-version intent))
                   (semantic/policy-root-valid? policy)
                   (= (:policy/root policy) (:policy/root intent)))
      (throw (ex-info "ordinary permit context is invalid"
                      {:reason :permit/context-invalid :workflow-id workflow-id})))
    (issue-permit
     {:intent intent
      :trust-policy party-trust-policy :key->principal key->principal
      :issuer-private-key issuer-private-key :issuer-key-id issuer-key-id
      :current-state-root (:state/root view)
      :current-lifecycle-head-root (ordinary-lifecycle-head-root world)
      :current-version (:fence/version view)
      :issuer-config-root issuer-config-root
      :classify-window #(classify-ordinary-intent world %)
      :authorize-intent #(authorize-ordinary-intent world policy %1 %2)})))

(defn intent-errors [intent]
  (vec (remove nil?
               [(when-not (map? intent) :intent/not-a-map)
                (when (and (map? intent) (seq (remove intent-fields (keys intent)))) :intent/unknown-fields)
                (when (and (map? intent) (not= intent-schema (:intent/schema intent))) :intent/unsupported-schema)
                (when (and (map? intent) (not (hash-ref/valid-sha256-ref? (:deployment/root intent)))) :intent/invalid-deployment-root)
                (when (and (map? intent) (not (some? (:protocol/id intent)))) :intent/missing-protocol-id)
                (when (and (map? intent) (not (some? (:workflow/id intent)))) :intent/missing-workflow-id)
                (when (and (map? intent) (not (hash-ref/valid-sha256-ref? (:resource/key intent)))) :intent/invalid-resource-key)
                (when (and (map? intent) (not (hash-ref/valid-sha256-ref? (:state-before/root intent)))) :intent/invalid-predecessor)
                (when (and (map? intent) (not (hash-ref/valid-sha256-ref? (:lifecycle/head-root intent)))) :intent/invalid-lifecycle-head)
                (when (and (map? intent) (not (some? (:lifecycle/profile-id intent)))) :intent/missing-lifecycle-profile)
                (when (and (map? intent) (not (integer? (:lifecycle/profile-version intent)))) :intent/invalid-lifecycle-profile-version)
                (when (and (map? intent) (not (hash-ref/valid-sha256-ref? (:policy/root intent)))) :intent/invalid-policy-root)
                (when (and (map? intent) (not (contains? #{:sender :recipient} (:party intent)))) :intent/invalid-party)
                (when (and (map? intent) (not (contains? effect-kinds (:effects/intent-kind intent)))) :intent/invalid-effect-kind)
                (when (and (map? intent) (not (integer? (:fence/expected-version intent)))) :intent/invalid-version)
                (when (and (map? intent) (not (some? (:operation/id intent)))) :intent/missing-operation-id)
                (when (and (map? intent) (not (some? (:principal intent)))) :intent/missing-principal)
                (when (and (map? intent) (not= (:intent/root intent) (intent-root intent))) :intent/root-mismatch)])))

(defn sign-intent
  "Sign a closed intent payload. `:intent/root` commits the unsigned content;
   the signature then commits that root and every field in the envelope."
  [{:keys [deployment-root resource-key state-before-root lifecycle-head-root
           workflow-id profile-id profile-version policy-root party principal effect-kind
           operation-id expected-version protocol-id]
    :as input}
   private-key key-id]
  (let [body {:intent/schema intent-schema
              :deployment/root deployment-root :protocol/id protocol-id
              :workflow/id workflow-id
              :resource/key resource-key :state-before/root state-before-root
              :lifecycle/head-root lifecycle-head-root
              :lifecycle/profile-id profile-id :lifecycle/profile-version profile-version
              :policy/root policy-root :party party :principal principal
              :effects/intent-kind effect-kind :operation/id operation-id
              :fence/expected-version expected-version}
        intent (assoc body :intent/root (intent-root body))]
    (when (seq (intent-errors intent))
      (throw (ex-info "invalid party-cancellation intent"
                      {:errors (intent-errors intent) :input input})))
    (signed/sign-envelope intent intent-domain private-key key-id)))

(defn verify-intent
  "Validate intent shape/root, signature role/status, and signer-to-principal
   binding. The result includes the stable key identity for permit evidence."
  [intent trust-policy key->principal]
  (let [errors (intent-errors intent)
        signature-result (when (empty? errors)
                           (signed/verify-envelope intent intent-domain trust-policy party-role))
        key-id (:key-id signature-result)
        principal (get key->principal key-id)]
    (cond
      (seq errors) {:valid? false :reason :intent/invalid :errors errors}
      (not (:valid? signature-result)) signature-result
      (nil? principal) {:valid? false :reason :authority/unbound-principal :key-id key-id}
      (not= principal (:principal intent)) {:valid? false :reason :authority/principal-mismatch :key-id key-id}
      :else {:valid? true :key-id key-id :principal principal
             :intent/root (:intent/root intent)})))

(defn issue-permit
  "Issue a prospective permit only after intent signature, current predecessor,
   open-window, rooted policy, and profile authorization are verified. Callbacks
   are supplied by the operation-specific profile, never by the party intent."
  [{:keys [intent trust-policy key->principal issuer-private-key issuer-key-id
           current-state-root current-lifecycle-head-root
           current-version issuer-config-root classify-window authorize-intent]}]
  (let [verified (verify-intent intent trust-policy key->principal)
        window (when (and (:valid? verified) (fn? classify-window))
                 (classify-window intent))
        authorized (when (and (:valid? verified) (map? window)
                              (= :open (:window/state window))
                              (fn? authorize-intent))
                     (authorize-intent intent verified))]
    (when-not (and (:valid? verified)
                   (= current-state-root (:state-before/root intent))
                   (= current-lifecycle-head-root (:lifecycle/head-root intent))
                   (= current-version (:fence/expected-version intent))
                   (hash-ref/valid-sha256-ref? issuer-config-root)
                   (= :open (:window/state window))
                   (map? authorized) (true? (:valid? authorized))
                   (hash-ref/valid-sha256-ref? (:profile/root authorized)))
      (throw (ex-info "party cancellation permit issuance rejected"
                      {:reason :permit/issuance-rejected
                       :intent-verification verified :window window
                       :authorized authorized})))
    (let [body {:permit/schema permit-schema
                :intent/root (:intent/root intent)
                :deployment/root (:deployment/root intent)
                :resource/key (:resource/key intent)
                :operation/id (:operation/id intent)
                :principal (:principal intent)
                :profile/root (:profile/root authorized)
                :window/state :open
                :lifecycle/profile-id (:lifecycle/profile-id intent)
                :lifecycle/profile-version (:lifecycle/profile-version intent)
                :fence {:state-before/root current-state-root
                        :lifecycle/head-root current-lifecycle-head-root
                        :expected-version current-version}
                :effects/intent-kind (:effects/intent-kind intent)
                :policy/root (:policy/root intent)
                :issuer {:role permit-issuer-role :key-id issuer-key-id}
                :issuer-config/root issuer-config-root}
          permit (assoc body :permit/root (permit-root body))]
      (signed/sign-envelope permit permit-domain issuer-private-key issuer-key-id))))

(defn verify-permit
  "Verify permit signature and its direct bindings to an already verified
   intent. Commit code must still compare the fence with current store state."
  [permit intent trust-policy]
  (let [verified (signed/verify-envelope permit permit-domain trust-policy permit-issuer-role)
        expected {:permit/schema permit-schema
                  :intent/root (:intent/root intent)
                  :deployment/root (:deployment/root intent)
                  :resource/key (:resource/key intent)
                  :operation/id (:operation/id intent)
                  :principal (:principal intent)
                  :lifecycle/profile-id (:lifecycle/profile-id intent)
                  :lifecycle/profile-version (:lifecycle/profile-version intent)
                  :effects/intent-kind (:effects/intent-kind intent)
                  :policy/root (:policy/root intent)
                  :state-before/root (:state-before/root intent)
                  :lifecycle/head-root (:lifecycle/head-root intent)
                  :expected-version (:fence/expected-version intent)}
        observed {:permit/schema (:permit/schema permit)
                  :intent/root (:intent/root permit)
                  :deployment/root (:deployment/root permit)
                  :resource/key (:resource/key permit)
                  :operation/id (:operation/id permit)
                  :principal (:principal permit)
                  :lifecycle/profile-id (:lifecycle/profile-id permit)
                  :lifecycle/profile-version (:lifecycle/profile-version permit)
                  :effects/intent-kind (:effects/intent-kind permit)
                  :policy/root (:policy/root permit)
                  :state-before/root (get-in permit [:fence :state-before/root])
                  :lifecycle/head-root (get-in permit [:fence :lifecycle/head-root])
                  :expected-version (get-in permit [:fence :expected-version])}
        errors (cond-> []
                 (not= permit-fields (set (keys permit))) (conj :permit/shape-mismatch)
                 (not= expected observed) (conj :permit/intent-binding-mismatch)
                 (not= (:permit/root permit) (permit-root permit)) (conj :permit/root-mismatch)
                 (not= :open (:window/state permit)) (conj :permit/window-not-open)
                 (not= permit-issuer-role (get-in permit [:issuer :role])) (conj :permit/issuer-role-mismatch)
                 (not= (get-in permit [:issuer :key-id]) (get-in permit [:signature :key-id])) (conj :permit/issuer-key-mismatch)
                 (not= #{:role :key-id} (set (keys (:issuer permit)))) (conj :permit/issuer-shape-mismatch)
                 (not= :ed25519 (get-in permit [:signature :algorithm])) (conj :permit/signature-algorithm-mismatch)
                 (not (hash-ref/valid-sha256-ref? (:profile/root permit))) (conj :permit/invalid-profile-root)
                 (not (hash-ref/valid-sha256-ref? (:issuer-config/root permit))) (conj :permit/invalid-issuer-config-root)
                 (not= #{:state-before/root :lifecycle/head-root :expected-version}
                       (set (keys (:fence permit)))) (conj :permit/fence-shape-mismatch)
                 (not (contains? effect-kinds (:effects/intent-kind permit))) (conj :permit/invalid-effect-kind))]
    (if (and (:valid? verified) (empty? errors))
      {:valid? true :permit/root (:permit/root permit)
       :profile/root (:profile/root permit) :issuer-key-id (get-in permit [:signature :key-id])}
      {:valid? false :reason (or (:reason verified) (first errors) :permit/invalid)
       :errors errors})))

(defn commit-intent!
  "Consume a verified prospective permit at the shared fenced transition
   boundary. `derive` is the operation-specific profile's deterministic state
   and effects function. Permit consumption, state update, transition record,
   and receipt are one atomic store update."
  [{:keys [store store-key intent permit party-trust-policy key->principal
           permit-trust-policy profile-root lifecycle-head-root derive]}]
  (let [intent-verification (verify-intent intent party-trust-policy key->principal)
        permit-verification (verify-permit permit intent permit-trust-policy)]
    (when-not (and (:valid? intent-verification)
                   (:valid? permit-verification)
                   (= profile-root (:profile/root permit-verification))
                   (fn? lifecycle-head-root)
                   (fn? derive))
      (throw (ex-info "prospective cancellation commit rejected"
                      {:reason :permit/invalid-at-commit
                       :intent-verification intent-verification
                       :permit-verification permit-verification})))
    (transition/commit!
     {:store store
      :store-key store-key
      :deployment-root (:deployment/root intent)
      :resource-key (:resource/key intent)
      :operation-id (:operation/id intent)
      :intent-root (:intent/root intent)
      :profile-root profile-root
      :expected-version (get-in permit [:fence :expected-version])
      :predecessor-root (get-in permit [:fence :state-before/root])
      :authority permit
      :authorize (fn [signed-permit]
                   (let [result (verify-permit signed-permit intent permit-trust-policy)]
                     (assoc result :authority/root (:permit/root signed-permit))))
      :derive (fn [current-state]
                (when-not (= (get-in permit [:fence :lifecycle/head-root])
                             (lifecycle-head-root current-state))
                  (throw (ex-info "stale lifecycle head at transition commit"
                                  {:reason :fence/lifecycle-head-mismatch})))
                (let [result (derive current-state)]
                  (when-not (and (= (:effects/intent-kind permit)
                                    (get-in result [:effects :effects/kind]))
                                 (hash-ref/valid-sha256-ref? (:state/root result))
                                 (hash-ref/valid-sha256-ref? (:effects/root result)))
                    (throw (ex-info "profile transition disagrees with signed intent"
                                    {:reason :transition/intent-effect-mismatch
                                     :intent-kind (:effects/intent-kind permit)
                                     :effects (select-keys result [:effects :effects/root])})))
                  result))})))

(defn execute-ordinary!
  "Execute one signed ordinary party cancellation against the shared SEW world
   slot. The policy artifact is validated and rooted before its settings are
   used to invoke the existing lifecycle operation. Agreement-only outcomes
   remain nonterminal; the second consent or unilateral policy may refund."
  [{:keys [store store-key deployment-root workflow-id intent permit policy
           party-trust-policy key->principal permit-trust-policy
           replay-time-context]}]
  (let [resource-key (sew-escrow-resource-key deployment-root workflow-id)
        _ (when-not (= store-key (transition/world-store-key deployment-root))
            (throw (ex-info "SEW transition store is bound to another deployment"
                            {:reason :deployment/store-key-mismatch})))
        _ (when-not (and (map? policy) (semantic/policy-root-valid? policy)
                         (= workflow-id (:workflow/id intent))
                         (= (:policy/root policy) (:policy/root intent))
                         (= resource-key (:resource/key intent))
                         (= ordinary-lifecycle-profile-id (:lifecycle/profile-id intent))
                         (= ordinary-lifecycle-profile-version (:lifecycle/profile-version intent))
                         (= ordinary-profile-root (:profile/root permit)))
            (throw (ex-info "ordinary SEW profile binding rejected"
                            {:reason :profile/binding-mismatch
                             :workflow-id workflow-id})))
        cancel-strategy {:can-cancel? (:policy/can-cancel? policy)
                         :unilateral-cancel? (:policy/unilateral-cancel? policy)}
        _ (when-not (:policy/can-cancel? policy)
            (throw (ex-info "ordinary cancellation policy forbids execution"
                            {:reason :policy/cancellation-forbidden})))
        result (commit-intent!
                {:store store :store-key store-key :intent intent :permit permit
                 :party-trust-policy party-trust-policy :key->principal key->principal
                 :permit-trust-policy permit-trust-policy
                 :profile-root ordinary-profile-root
                 :lifecycle-head-root ordinary-lifecycle-head-root
                 :derive (fn [world]
                           (let [party (:party intent)
                                 expected-principal (case party
                                                      :sender (get-in world [:escrow-transfers workflow-id :from])
                                                      :recipient (get-in world [:escrow-transfers workflow-id :to])
                                                      nil)]
                             (when-not (= expected-principal (:principal intent))
                               (throw (ex-info "signed party is not the current escrow party"
                                               {:reason :authority/not-current-party
                                                :party party})))
                             (commit-replay-progress
                              (ordinary-sew-transition world workflow-id party cancel-strategy)
                              world replay-time-context)))})]
    (assoc result :world (transition/current-state store store-key))))

(defn verify-ordinary-commit
  "Independently reconstruct an ordinary SEW transition and receipt from the
   authoritative predecessor world, signed intent, and rooted policy."
  [{:keys [transition-record receipt predecessor-world intent policy
           party-trust-policy key->principal permit-trust-policy]}]
  (let [intent-verification (verify-intent intent party-trust-policy key->principal)
        policy-valid? (and (semantic/policy-root-valid? policy)
                           (= (:policy/root policy) (:policy/root intent)))
        strategy {:can-cancel? (:policy/can-cancel? policy)
                  :unilateral-cancel? (:policy/unilateral-cancel? policy)}
        workflow-id (:workflow/id intent)
        party (:party intent)
        principal (case party
                    :sender (get-in predecessor-world [:escrow-transfers workflow-id :from])
                    :recipient (get-in predecessor-world [:escrow-transfers workflow-id :to])
                    nil)
        derived (fn [world]
                  (when-not (and (:valid? intent-verification) policy-valid?
                                 (= principal (:principal intent))
                                 (= ordinary-profile-root (:profile/root transition-record)))
                    (throw (ex-info "ordinary transition reconstruction context rejected"
                                    {:reason :verification/profile-context-invalid})))
                  (ordinary-sew-transition world workflow-id party strategy))]
    (transition/verify-commit
     {:transition transition-record :receipt receipt
      :deployment-root (:deployment/root intent)
      :resource-key (:resource/key intent)
      :operation-id (:operation/id intent)
      :intent-root (:intent/root intent)
      :predecessor-state predecessor-world
      :predecessor-root (sew-world-root predecessor-world)
      :verify-authority (fn [permit]
                          (let [verification (verify-permit permit intent permit-trust-policy)]
                            (assoc verification :authority/root (:permit/root permit))))
      :derive derived})))
