(ns resolver-sim.cancellation.disputed-timeout
  "Protocol-time-authorized disputed-escrow timeout cancellation. This profile is
   deliberately separate from ordinary party intent and certified allocation
   cancellation: it binds a signed block-time observation, rejects pending
   settlement, and commits the existing refund/slash/bond lifecycle operation
   through the shared transition boundary."
  (:require [resolver-sim.canonical-transition :as transition]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.signed-external-decision :as signed]
            [resolver-sim.time.context :as time-context]
            [resolver-sim.time.deadlines :as deadlines]
            [resolver-sim.cancellation.prospective :as prospective]
            [resolver-sim.protocols.sew.lifecycle :as lifecycle]
            [resolver-sim.protocols.sew.state-machine :as state-machine]
            [resolver-sim.protocols.sew.types :as sew-types]))

(def time-observation-schema "sew-authoritative-time-observation.v1")
(def evidence-schema "sew-disputed-timeout-cancellation-evidence.v1")
(def profile-id "sew.lifecycle-window/disputed-timeout-cancellation")
(def profile-version 1)
(def time-authority-role :protocol-time-authority)
(def time-observation-domain :sew-authoritative-time-observation-v1)
(def evidence-domain :sew-disputed-timeout-cancellation-evidence-v1)
(def authority-domain :sew-disputed-timeout-cancellation-authority-v1)
(def effects-domain :sew-disputed-timeout-cancellation-effects-v1)
(def profile-root
  (hash-ref/sha256-ref
   (hc/domain-hash :sew-disputed-timeout-cancellation-profile-v1
                   {:profile/schema "sew-disputed-timeout-cancellation-profile.v1"
                    :lifecycle/profile-id profile-id
                    :lifecycle/profile-version profile-version
                    :predecessor/state :disputed
                    :required/pending-settlement? false
                    :time/source :signed-protocol-block-observation
                    :effects [:refund-escrow :slash-resolver-stake
                              :return-workflow-bonds]})))

(def ^:private observation-fields
  #{:observation/schema :deployment/root :source/id :block/number :block/hash
    :block/timestamp :block/context-root :observation/root :signature})
(def ^:private evidence-fields
  #{:evidence/schema :deployment/root :workflow/id :resource/key :operation/id
    :predecessor/root :fence/version :target/state-root :lifecycle/profile-id
    :lifecycle/profile-version :timeout/source-id :timeout/observation-root
    :timeout/observed-at :timeout/dispute-raised-at :timeout/duration
    :timeout/deadline :timeout/pending-settlement? :timeout/resolver
    :time-observation :evidence/root})

(defn- root [domain value]
  ;; SEW snapshots can retain floating-point diagnostic metadata. Commit the
  ;; exact float representation instead of allowing such metadata to make a
  ;; valid predecessor unhashable (or silently rounding it).
  (hash-ref/sha256-ref
   (hc/domain-hash domain (hc/project-committable-content value))))

(defn world-root [world]
  (hash-ref/sha256-ref
   (hc/hash-with-intent {:hash/intent :world-structure} world)))

(defn resource-key [deployment-root workflow-id]
  ;; target-kind is contextual only; this collides with ordinary party
  ;; cancellation for the same escrow in the same deployment.
  (transition/contention-key {:deployment-root deployment-root
                              :target-kind :sew/disputed-escrow
                              :target-id workflow-id}))

(defn- observation-context-root [observation]
  (root :sew-authoritative-time-observation-v1
        (select-keys observation [:deployment/root :source/id :block/number
                                  :block/hash :block/timestamp])))

(defn sign-time-observation
  "Create a signed committed-block-time observation. The key must be trusted
   under `:protocol-time-authority`; wall-clock values are not accepted."
  [{:keys [deployment-root source-id block-number block-hash block-timestamp
           private-key key-id]}]
  (when-not (and (hash-ref/valid-sha256-ref? deployment-root)
                 (some? source-id)
                 (integer? block-number) (not (neg? block-number))
                 (hash-ref/valid-sha256-ref? block-hash)
                 (integer? block-timestamp) (not (neg? block-timestamp))
                 private-key (some? key-id))
    (throw (ex-info "invalid authoritative time observation"
                    {:reason :time-observation/invalid-input})))
  (let [body {:observation/schema time-observation-schema
              :deployment/root deployment-root
              :source/id source-id
              :block/number block-number
              :block/hash block-hash
              :block/timestamp block-timestamp}
        body (assoc body :block/context-root (observation-context-root body))
        body (assoc body :observation/root
                    (root time-observation-domain body))]
    (signed/sign-envelope body time-observation-domain private-key key-id)))

(defn verify-time-observation
  [{:keys [observation deployment-root expected-source-id trust-policy]}]
  (let [signature (when (= observation-fields (set (keys observation)))
                    (signed/verify-envelope observation time-observation-domain
                                            trust-policy time-authority-role))
        errors (cond-> []
                 (not= observation-fields (set (keys observation)))
                 (conj :time-observation/shape-mismatch)
                 (not= time-observation-schema (:observation/schema observation))
                 (conj :time-observation/schema-mismatch)
                 (not= deployment-root (:deployment/root observation))
                 (conj :time-observation/deployment-mismatch)
                 (not= expected-source-id (:source/id observation))
                 (conj :time-observation/source-mismatch)
                 (not (hash-ref/valid-sha256-ref? (:block/hash observation)))
                 (conj :time-observation/block-hash-invalid)
                 (not= (:block/context-root observation)
                       (observation-context-root observation))
                 (conj :time-observation/context-root-mismatch)
                 (not= (:observation/root observation)
                       (root time-observation-domain
                             (dissoc observation :observation/root :signature)))
                 (conj :time-observation/root-mismatch)
                 (not (:valid? signature))
                 (conj :time-observation/signature-invalid))]
    {:valid? (empty? errors) :errors errors
     :authority/root (when (empty? errors)
                       (root authority-domain
                             {:observation/root (:observation/root observation)
                              :deployment/root deployment-root
                              :source/id expected-source-id}))}))

(defn- target-state-root [world workflow-id]
  (root :sew-disputed-timeout-cancellation-evidence-v1
        {:transfer (get-in world [:escrow-transfers workflow-id])
         :dispute/raised-at (get-in world [:dispute-timestamps workflow-id])
         :pending-settlement (get-in world [:pending-settlements workflow-id])
         :module-snapshot (get-in world [:module-snapshots workflow-id])}))

(defn- timeout-evidence-body
  [{:keys [world deployment-root workflow-id operation-id resource-key
           predecessor-root fence-version observation expected-source-id
           trust-policy]}]
  (let [time-check (verify-time-observation
                    {:observation observation :deployment-root deployment-root
                     :expected-source-id expected-source-id
                     :trust-policy trust-policy})
        transfer (get-in world [:escrow-transfers workflow-id])
        snapshot (get-in world [:module-snapshots workflow-id])
        raised-at (get-in world [:dispute-timestamps workflow-id])
        duration (:max-dispute-duration snapshot)
        observed-at (:block/timestamp observation)
        pending? (boolean (:exists (sew-types/get-pending world workflow-id)))
        eligible? (and (:valid? time-check)
                       (= observed-at (time-context/block-ts world))
                       (sew-types/dispute-active? world workflow-id)
                       (not pending?)
                       (integer? raised-at) (pos? raised-at)
                       (integer? duration) (pos? duration)
                       (state-machine/dispute-timeout-exceeded? world workflow-id))]
    (when-not eligible?
      (throw (ex-info "disputed timeout cancellation is not eligible"
                      {:reason :timeout/not-eligible
                       :time-verification time-check
                       :disputed? (sew-types/dispute-active? world workflow-id)
                       :pending-settlement? pending?
                       :timeout-exceeded? (state-machine/dispute-timeout-exceeded?
                                           world workflow-id)
                       :dispute-raised-at raised-at
                       :max-dispute-duration duration
                       :computed-deadline (when (and (integer? raised-at)
                                                     (integer? duration))
                                            (deadlines/deadline raised-at duration))
                       :world-block-time (time-context/block-ts world)
                       :observed-block-time observed-at})))
    {:evidence/schema evidence-schema
     :deployment/root deployment-root
     :workflow/id workflow-id
     :resource/key resource-key
     :operation/id operation-id
     :predecessor/root predecessor-root
     :fence/version fence-version
     :target/state-root (target-state-root world workflow-id)
     :lifecycle/profile-id profile-id
     :lifecycle/profile-version profile-version
     :timeout/source-id expected-source-id
     :timeout/observation-root (:observation/root observation)
     :timeout/observed-at observed-at
     :timeout/dispute-raised-at raised-at
     :timeout/duration duration
     :timeout/deadline (deadlines/deadline raised-at duration)
     :timeout/pending-settlement? false
     :timeout/resolver (:dispute-resolver transfer)
     :time-observation observation}))

(defn timeout-evidence-root [evidence]
  (root evidence-domain (dissoc evidence :evidence/root)))

(defn build-timeout-evidence
  "Build timeout evidence against the current shared world head. The supplied
   signed observation must describe the exact block timestamp committed in
   that world; the operator's local wall clock is never consulted."
  [{:keys [store store-key deployment-root workflow-id operation-id observation
           expected-source-id time-trust-policy]}]
  (let [resource-key (resource-key deployment-root workflow-id)
        view (transition/current store store-key resource-key)
        world (transition/current-state store store-key)]
    (when-not (= store-key (transition/world-store-key deployment-root))
      (throw (ex-info "timeout store is bound to another deployment"
                      {:reason :deployment/store-key-mismatch})))
    (when-not (and view world (= (:state/root view) (world-root world)))
      (throw (ex-info "timeout predecessor is unavailable"
                      {:reason :fence/predecessor-unavailable})))
    (let [body (timeout-evidence-body
                {:world world :deployment-root deployment-root
                 :workflow-id workflow-id :operation-id operation-id
                 :resource-key resource-key :predecessor-root (:state/root view)
                 :fence-version (:fence/version view) :observation observation
                 :expected-source-id expected-source-id
                 :trust-policy time-trust-policy})]
      (assoc body :evidence/root (timeout-evidence-root body)))))

(defn- verify-timeout-evidence-against
  [evidence world deployment-root expected-source-id time-trust-policy
   resource-key fence-version]
  (try
    (let [predecessor-root (world-root world)
          expected (timeout-evidence-body
                    {:world world :deployment-root deployment-root
                     :workflow-id (:workflow/id evidence)
                     :operation-id (:operation/id evidence)
                     :resource-key resource-key
                     :predecessor-root predecessor-root
                     :fence-version fence-version
                     :observation (:time-observation evidence)
                     :expected-source-id expected-source-id
                     :trust-policy time-trust-policy})
          expected (assoc expected :evidence/root (timeout-evidence-root expected))
          errors (cond-> []
                   (not= evidence-fields (set (keys evidence)))
                   (conj :timeout-evidence/shape-mismatch)
                   (not= evidence-schema (:evidence/schema evidence))
                   (conj :timeout-evidence/schema-mismatch)
                   (not= expected evidence)
                   (conj :timeout-evidence/current-head-mismatch)
                   (not= (:evidence/root evidence) (timeout-evidence-root evidence))
                   (conj :timeout-evidence/root-mismatch))]
      {:valid? (empty? errors) :errors errors
       :authority/root (when (empty? errors)
                         (root authority-domain
                               {:evidence/root (:evidence/root evidence)
                                :time-observation/root
                                (:timeout/observation-root evidence)
                                :deployment/root deployment-root}))})
    (catch clojure.lang.ExceptionInfo error
      {:valid? false :errors [(:reason (ex-data error) :timeout-evidence/invalid)]})))

(defn- timeout-effects [before after workflow-id evidence]
  (let [transfer (get-in before [:escrow-transfers workflow-id])
        token (:token transfer)
        resolver (:dispute-resolver transfer)
        stake-before (get-in before [:resolver-stakes resolver] 0)
        stake-after (get-in after [:resolver-stakes resolver] 0)
        refunds-before (get-in before [:total-refunded token] 0)
        refunds-after (get-in after [:total-refunded token] 0)
        bonds-before (get-in before [:bond-balances workflow-id] {})
        bonds-after (get-in after [:bond-balances workflow-id] {})
        body {:effects/schema "sew-disputed-timeout-cancellation-effects.v1"
              :effects/kinds [:refund-escrow :slash-resolver-stake
                              :return-workflow-bonds]
              :effects/workflow-id workflow-id
              :effects/token token
              :effects/refund-amount (- refunds-after refunds-before)
              :effects/resolver resolver
              :effects/resolver-stake-slashed (- stake-before stake-after)
              :effects/bonds-before bonds-before
              :effects/bonds-after bonds-after
              :effects/time-observation-root (:timeout/observation-root evidence)}]
    (assoc body :effects/root (root effects-domain body))))

(defn- commit-replay-progress [next-world predecessor-world replay-time-context]
  (if-not (map? replay-time-context)
    next-world
    (let [current-time (time-context/temporal-context predecessor-world)
          next-time (assoc current-time
                           :step (max (inc (long (:step current-time 0)))
                                      (long (:step replay-time-context 0)))
                           :event-seq (max (inc (long (:event-seq current-time 0)))
                                           (long (:event-seq replay-time-context 0))))]
      (time-context/with-temporal-context next-world next-time))))

(defn execute-timeout!
  "Execute disputed escrow timeout refund, resolver slash, and bond handling
   through the shared world fence. Authority comes from a signed protocol-time
   observation plus the model's deterministic timeout guards, not party or
   panel consent."
  [{:keys [store store-key deployment-root evidence expected-source-id
           time-trust-policy replay-time-context]}]
  (let [workflow-id (:workflow/id evidence)
        operation-id (:operation/id evidence)
        resource-key (resource-key deployment-root workflow-id)
        intent-root (:evidence/root evidence)]
    (when-not (= store-key (transition/world-store-key deployment-root))
      (throw (ex-info "timeout store is bound to another deployment"
                      {:reason :deployment/store-key-mismatch})))
    (when-not (and (= evidence-fields (set (keys evidence)))
                   (= intent-root (timeout-evidence-root evidence)))
      (throw (ex-info "timeout evidence shape or root is invalid"
                      {:reason :timeout-evidence/invalid})))
    (if-let [prior (transition/replay store store-key deployment-root resource-key
                                      operation-id intent-root)]
      (assoc prior :world (transition/current-state store store-key))
      (let [view (transition/current store store-key resource-key)
            world (transition/current-state store store-key)
            verification (verify-timeout-evidence-against
                          evidence world deployment-root expected-source-id
                          time-trust-policy resource-key (:fence/version view))]
        (when-not (:valid? verification)
          (throw (ex-info "disputed timeout cancellation rejected"
                          {:reason :timeout/admission-rejected
                           :verification verification})))
        (let [result
              (transition/commit!
               {:store store :store-key store-key
                :deployment-root deployment-root :resource-key resource-key
                :operation-id operation-id :intent-root intent-root
                :profile-root profile-root
                :expected-version (:fence/version view)
                :predecessor-root (:state/root view)
                :authority evidence
                :authorize (fn [observed-evidence]
                             (let [checked (verify-timeout-evidence-against
                                            observed-evidence world deployment-root
                                            expected-source-id time-trust-policy
                                            resource-key (:fence/version view))]
                               (assoc checked :authority/root
                                      (:authority/root checked))))
                :derive (fn [current-world]
                          (when-not (= (:state/root view) (world-root current-world))
                            (throw (ex-info "disputed timeout predecessor is stale"
                                            {:reason :fence/stale})))
                          (let [outcome (lifecycle/auto-cancel-disputed-escrow
                                         current-world workflow-id)]
                            (when-not (:ok outcome)
                              (throw (ex-info "SEW disputed-timeout lifecycle rejected"
                                              {:reason :sew/timeout-cancellation-rejected
                                               :error (:error outcome)})))
                          (let [next-world (commit-replay-progress
                                            (:world outcome) current-world
                                            replay-time-context)
                                  effects (timeout-effects current-world next-world
                                                           workflow-id evidence)]
                              {:state next-world :state/root (world-root next-world)
                               :effects effects :effects/root (:effects/root effects)
                               :terminal? true :outcome :disputed-timeout-cancelled})))})]
          (assoc result :world (transition/current-state store store-key)))))))

(defn verify-timeout-commit
  "Independently reconstruct a committed timeout cancellation, including its
   signed block-time basis and the refund/slash/bond state and effects roots."
  [{:keys [transition-record receipt predecessor-world evidence deployment-root
           expected-source-id time-trust-policy replay-time-context]}]
  (let [workflow-id (:workflow/id evidence)
        resource-key (resource-key deployment-root workflow-id)
        predecessor-root (world-root predecessor-world)
        verification (verify-timeout-evidence-against
                      evidence predecessor-world deployment-root expected-source-id
                      time-trust-policy resource-key (:fence/version transition-record))
        derive (fn [world]
                 (when-not (:valid? verification)
                   (throw (ex-info "timeout evidence is invalid"
                                   {:reason :timeout/verification-invalid})))
                 (let [outcome (lifecycle/auto-cancel-disputed-escrow world workflow-id)]
                   (when-not (:ok outcome)
                     (throw (ex-info "timeout predecessor is ineligible"
                                     {:reason :timeout/predecessor-ineligible})))
                   (let [next-world (commit-replay-progress
                                     (:world outcome) world replay-time-context)
                         effects (timeout-effects world next-world workflow-id evidence)]
                     {:state next-world :state/root (world-root next-world)
                      :effects effects :effects/root (:effects/root effects)
                      :terminal? true :outcome :disputed-timeout-cancelled})))
        result (transition/verify-commit
                {:transition transition-record :receipt receipt
                 :deployment-root deployment-root :resource-key resource-key
                 :operation-id (:operation/id evidence)
                 :intent-root (:evidence/root evidence)
                 :predecessor-state predecessor-world
                 :predecessor-root predecessor-root
                 :verify-authority (fn [observed]
                                     (if (= (:evidence/root observed)
                                            (:evidence/root evidence))
                                       (assoc verification :authority/root
                                              (:authority/root verification))
                                       {:valid? false}))
                 :derive derive})]
    (assoc result :timeout-evidence/verification verification)))
