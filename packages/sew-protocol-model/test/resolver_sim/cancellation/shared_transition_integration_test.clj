(ns resolver-sim.cancellation.shared-transition-integration-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.allocation.certified-cancellation :as certified]
            [resolver-sim.cancellation.prospective :as prospective]
            [resolver-sim.cancellation.semantic :as semantic]
            [resolver-sim.canonical-transition :as transition]
            [resolver-sim.composition.semantic :as semantic-composition]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.protocols.sew.lifecycle :as lifecycle]
            [resolver-sim.protocols.protocol :as protocol]
            [resolver-sim.protocols.sew :as sew]
            [resolver-sim.protocols.sew.snapshot-fixtures :as snapshots]
            [resolver-sim.protocols.sew.types :as sew-types]
            [resolver-sim.cancellation.test-support.ed25519 :as keys])
  (:import [java.nio.file Files]))

(defn- deployment-ref []
  (hash-ref/sha256-ref
   (hc/domain-hash "CROSS_SURFACE_TEST_DEPLOYMENT_V1" {:deployment :test})))

(defn- trust-policy [pairs role]
  {:trusted-keys (mapv (fn [pair]
                         {:key/id (:key/id pair) :key/public (:public-hex pair)
                          :key/role role :key/status :active}) pairs)})

(defn- initial-world []
  (let [snapshot (snapshots/escrow-snapshot {:escrow-fee-bps 50
                                             :default-auto-release-delay 0
                                             :default-auto-cancel-delay 0
                                             :max-dispute-duration 3600
                                             :appeal-window-duration 1800})
        result (lifecycle/create-escrow (sew-types/empty-world 1000)
                                        "alice" :USDC "bob" 1000
                                        (sew-types/make-escrow-settings {})
                                        snapshot)]
    (assoc-in (:world result) [:allocation-rounds 0]
              (certified/allocation-round-genesis 0))))

(defn- prepared-ordinary [world-store deployment-root policy]
  (let [party-key (keys/keypair :ordinary-party)
        issuer-key (keys/keypair :ordinary-issuer)
        party-trust (keys/trust-policy party-key prospective/party-role :active)
        issuer-trust (keys/trust-policy issuer-key prospective/permit-issuer-role :active)
        intent (prospective/sign-ordinary-intent
                {:store (:store world-store) :store-key (:store/key world-store)
                 :deployment-root deployment-root :protocol-id :sew
                 :workflow-id 0 :party :sender :policy policy :principal "alice"
                 :operation-id :party-cancel-0
                 :private-key (:private-key party-key) :key-id (:key/id party-key)})
        permit (prospective/issue-ordinary-permit
                {:store (:store world-store) :store-key (:store/key world-store)
                 :deployment-root deployment-root :workflow-id 0 :intent intent
                 :policy policy :party-trust-policy party-trust
                 :key->principal {(:key/id party-key) "alice"}
                 :issuer-private-key (:private-key issuer-key)
                 :issuer-key-id (:key/id issuer-key)
                 :issuer-config-root (hash-ref/sha256-ref
                                     (hc/domain-hash "TEST_ISSUER_CONFIG_V1"
                                                     {:issuer :ordinary}))})]
    {:intent intent :permit permit :party-trust party-trust
     :issuer-trust issuer-trust :key->principal {(:key/id party-key) "alice"}}))

(defn- prepared-certified [world-store deployment-root world]
  (let [panel-keys (mapv keys/keypair [:panel-a :panel-b :panel-c])
        panel-policy (certified/build-panel-policy
                      :allocation-panel (mapv :key/id panel-keys))
        store (:store world-store)
        store-key (:store/key world-store)
        resource-key (transition/contention-key
                      {:deployment-root deployment-root
                       :target-kind :prf/allocation-round :target-id 0})
        world-root (hash-ref/sha256-ref
                    (hc/hash-with-intent {:hash/intent :world-structure} world))
        binding (certified/build-cancellation-binding
                 {:target-id 0 :target-state (get-in world [:allocation-rounds 0])
                  :world-root world-root :resource-key resource-key
                  :panel-policy panel-policy :reason :allocation-no-longer-needed
                  :validity-window {:version/from 0 :version/through 0}})
        decisions [:approve :approve :dissent]
        positions (mapv (fn [pair decision]
                          (certified/sign-position
                           binding panel-policy deployment-root :cert-cancel-0 decision
                           (:private-key pair) (:key/id pair)))
                        panel-keys decisions)
        certificate (certified/assemble-certificate
                     binding panel-policy deployment-root :cert-cancel-0 positions)]
    {:panel-policy panel-policy :certificate certificate
     :trust-policy (trust-policy panel-keys certified/panel-role)}))

(defn- fresh-context
  ([] (fresh-context false))
  ([durable?]
   (let [deployment-root (deployment-ref)
        world (initial-world)
        state-root (hash-ref/sha256-ref
                    (hc/hash-with-intent {:hash/intent :world-structure} world))
        world-store (if durable?
                      (transition/open-durable-world-store
                       (str (Files/createTempDirectory
                             "profile-commit-transition-"
                             (make-array java.nio.file.attribute.FileAttribute 0)))
                       deployment-root world state-root)
                      (transition/new-world-store deployment-root world state-root))
        policy0 {:policy/schema semantic/policy-schema
                 :policy/can-cancel? true :policy/unilateral-cancel? false}
        policy (assoc policy0 :policy/root (semantic/policy-root policy0))]
    {:deployment-root deployment-root :world world :world-store world-store
     :policy policy
     :ordinary (prepared-ordinary world-store deployment-root policy)
     :allocation (prepared-certified world-store deployment-root world)})))

(defn- run-party [context]
  (let [{:keys [deployment-root world-store policy ordinary]} context]
    (prospective/execute-ordinary!
     {:store (:store world-store) :store-key (:store/key world-store)
      :deployment-root deployment-root :workflow-id 0
      :intent (:intent ordinary) :permit (:permit ordinary)
      :policy policy :party-trust-policy (:party-trust ordinary)
      :key->principal (:key->principal ordinary)
      :permit-trust-policy (:issuer-trust ordinary)})))

(defn- run-certified [context]
  (let [{:keys [deployment-root world-store allocation]} context]
    (certified/commit-certified-cancellation!
     {:store (:store world-store) :store-key (:store/key world-store)
      :deployment-root deployment-root :target-id 0
      :operation-id :cert-cancel-0
      :certificate (:certificate allocation)
      :panel-policy (:panel-policy allocation)
      :trust-policy (:trust-policy allocation)})))

(deftest each-authority-profile-can-commit-and-reconstruct-independently
  (let [party-context (fresh-context)
        party-result (run-party party-context)
        party-check (prospective/verify-ordinary-commit
                     {:transition-record (:transition party-result)
                      :receipt (:receipt party-result)
                      :predecessor-world (:world party-context)
                      :intent (get-in party-context [:ordinary :intent])
                      :policy (:policy party-context)
                      :party-trust-policy (get-in party-context [:ordinary :party-trust])
                      :key->principal (get-in party-context [:ordinary :key->principal])
                      :permit-trust-policy (get-in party-context [:ordinary :issuer-trust])})
        cert-context (fresh-context true)
        cert-result (run-certified cert-context)
        cert-check (certified/verify-certified-cancellation-commit
                    {:transition-record (:transition cert-result)
                     :receipt (:receipt cert-result)
                     :predecessor-world (:world cert-context)
                     :certificate (get-in cert-context [:allocation :certificate])
                     :panel-policy (get-in cert-context [:allocation :panel-policy])
                     :trust-policy (get-in cert-context [:allocation :trust-policy])
                     :deployment-root (:deployment-root cert-context)
                     :target-id 0})]
    (is (= :committed (:status party-result)))
    (is (:valid? party-check))
    (is (false? (:terminal? (:transition party-result))))
    (is (= :committed (:status cert-result)))
    (is (:valid? cert-check))))

(deftest authoritative-sew-dispatch-routes-party-cancellation-through-fence
  (let [{:keys [deployment-root world world-store ordinary policy]} (fresh-context)
        context {:execution-mode :authoritative
                 :cancellation/execution
                 {:deployment/root deployment-root
                  :store (:store world-store)
                  :store/key (:store/key world-store)
                  :ordinary/policy policy
                  :party-trust-policy (:party-trust ordinary)
                  :key->principal (:key->principal ordinary)
                  :permit-trust-policy (:issuer-trust ordinary)}}
        result (sew/apply-action
                context world
                {:action "execute-party-cancellation"
                 :params {:intent (:intent ordinary) :permit (:permit ordinary)}})
        bypass (sew/apply-action
                context world
                {:action "sender-cancel" :params {:workflow-id 0} :agent "alice"})
        stale-world (update-in world [:escrow-transfers 0 :amount-after-fee] dec)
        stale (sew/apply-action
               context stale-world
               {:action "execute-party-cancellation"
                :params {:intent (:intent ordinary) :permit (:permit ordinary)}})]
    (is (:ok result))
    (is (= :committed (get-in result [:extra :canonical/status])))
    (is (some? (get-in result [:extra :canonical/receipt])))
    (is (false? (:ok bypass)))
    (is (= :cancellation/runtime-requires-fenced-action (:error bypass)))
    (is (false? (:ok stale)))
    (is (= :cancellation/runtime-binding-invalid (:error stale)))
    (is (= (:state/root (transition/current (:store world-store)
                                            (:store/key world-store)
                                            (prospective/sew-escrow-resource-key
                                             deployment-root 0)))
           (prospective/sew-world-root (:world result))))))

(deftest authoritative-runner-replay-loads-trusted-store-and-commits-party-command
  (let [scenario-id "authoritative-cancellation-runner-test"
        composition-record
        (:composition
         (semantic-composition/compose-authoritative
          :development [] {:schemas {} :effect-schemas {}} {}))
        composition (merge (semantic-composition/portable-body composition-record)
                           (select-keys composition-record
                                        [:selected-capabilities :action-modules
                                         :state-modules :invariant-modules]))
        scenario-base {:scenario-id scenario-id :schema-version "1.0"
                       :initial-block-time 1000
                       :agents [{:id "alice" :address "alice" :type "honest"}]
                       :allow-open-entities? true
                       :semantic-composition composition
                       :protocol-params {:execution-mode :authoritative
                                         :semantic-composition composition}}
        genesis (-> (protocol/init-world sew/protocol scenario-base)
                    (assoc-in [:params :scenario-id] scenario-id))
        created (lifecycle/create-escrow
                 genesis "alice" :USDC "bob" 1000
                 (sew-types/make-escrow-settings {})
                 (snapshots/escrow-snapshot {:escrow-fee-bps 50
                                             :default-auto-release-delay 0
                                             :default-auto-cancel-delay 0
                                             :max-dispute-duration 3600
                                             :appeal-window-duration 1800}))
        world (assoc-in (:world created) [:allocation-rounds 0]
                        (certified/allocation-round-genesis 0))
        deployment-root (deployment-ref)
        world-store (prospective/new-sew-world-store deployment-root world)
        policy0 {:policy/schema semantic/policy-schema
                 :policy/can-cancel? true :policy/unilateral-cancel? false}
        policy (assoc policy0 :policy/root (semantic/policy-root policy0))
        ordinary (prepared-ordinary world-store deployment-root policy)
        runtime {:deployment/root deployment-root
                 :store (:store world-store)
                 :store/key (:store/key world-store)
                 :world/current world
                 :execution-mode :authoritative
                 :ordinary/policy policy
                 :party-trust-policy (:party-trust ordinary)
                 :key->principal (:key->principal ordinary)
                 :permit-trust-policy (:issuer-trust ordinary)}
        scenario (assoc scenario-base
                        :events [{:seq 0 :time 1000 :agent "alice"
                                  :action "execute-party-cancellation"
                                  :params {:intent (:intent ordinary)
                                           :permit (:permit ordinary)}}])
        result (replay/replay-events sew/protocol scenario
                                     {:cancellation/execution runtime})
        final-root (prospective/sew-world-root (:world result))]
    (is (= 1 (:events-processed result)))
    (is (not= :invalid (:outcome result))
        (pr-str (select-keys result [:halt-reason :validation :errors])))
    (is (= :agree-to-cancel
           (get-in (:world result) [:escrow-transfers 0 :sender-status])))
    (is (= final-root
           (:state/root (transition/current
                         (:store world-store) (:store/key world-store)
                         (prospective/sew-escrow-resource-key deployment-root 0)))))))

(deftest authoritative-randomness-request-closes-certified-cancellation
  (let [{:keys [deployment-root world-store allocation]} (fresh-context)
        store (:store world-store)
        store-key (:store/key world-store)
        resource-key (transition/contention-key
                      {:deployment-root deployment-root
                       :target-kind :prf/allocation-round :target-id 0})
        before-world (transition/current-state store store-key)
        predecessor-root (hash-ref/sha256-ref
                          (hc/hash-with-intent {:hash/intent :world-structure}
                                               before-world))
        before-view (transition/current store store-key resource-key)
        authority-root (hash-ref/sha256-ref
                        (hc/domain-hash "TEST_RANDOMNESS_REQUEST_AUTHORITY_V1"
                                        {:request :randomness}))
        progress (certified/advance-round!
                  {:store store :store-key store-key :deployment-root deployment-root
                   :target-id 0 :operation-id :randomness-request-0
                   :next-state :randomness-requested :predecessor-root predecessor-root
                   :expected-version (:fence/version before-view)
                   :expected-state :allocation-committed
                   :authority {:request :randomness}
                   :verify-authority (fn [_] {:valid? true :authority/root authority-root})})
        rejected (try
                   (run-certified {:deployment-root deployment-root
                                   :world-store world-store
                                   :allocation allocation})
                   (catch clojure.lang.ExceptionInfo error error))
        current (transition/current store store-key resource-key)]
    (is (= :committed (:status progress)))
    (is (= :randomness-requested
           (get-in (transition/current-state store store-key)
                   [:allocation-rounds 0 :round/state])))
    (is (instance? clojure.lang.ExceptionInfo rejected))
    (is (= :cancellation/admission-rejected (:reason (ex-data rejected))))
    (is (= 1 (:fence/version current)))
    (is (= :randomness-requested
           (get-in (transition/current-state store store-key)
                   [:allocation-rounds 0 :round/state])))))

(deftest party-and-certified-allocation-profiles-share-one-fence
  (let [deployment-root (deployment-ref)
        world (initial-world)
        state-root (hash-ref/sha256-ref
                    (hc/hash-with-intent {:hash/intent :world-structure} world))
        directory (Files/createTempDirectory "cross-surface-transition-"
                                             (make-array java.nio.file.attribute.FileAttribute 0))
        world-store (transition/open-durable-world-store
                     (str directory) deployment-root world state-root)
        alternate-store (transition/new-durable-store
                         (transition/durable-world-store-path (str directory)
                                                               deployment-root))
        world-store (assoc world-store :alternate-store alternate-store)
        policy0 {:policy/schema semantic/policy-schema
                 :policy/can-cancel? true :policy/unilateral-cancel? false}
        policy (assoc policy0 :policy/root (semantic/policy-root policy0))
        ordinary (prepared-ordinary world-store deployment-root policy)
        allocation (prepared-certified world-store deployment-root world)
        start (promise)
        party-run (future
                    @start
                    (try
                      (prospective/execute-ordinary!
                       {:store (:store world-store) :store-key (:store/key world-store)
                        :deployment-root deployment-root :workflow-id 0
                        :intent (:intent ordinary) :permit (:permit ordinary)
                        :policy policy :party-trust-policy (:party-trust ordinary)
                        :key->principal (:key->principal ordinary)
                        :permit-trust-policy (:issuer-trust ordinary)})
                      (catch clojure.lang.ExceptionInfo error
                        {:status :rejected :reason (:reason (ex-data error))})))
        allocation-run (future
                         @start
                         (try
                           (certified/commit-certified-cancellation!
                            {:store (:alternate-store world-store)
                             :store-key (:store/key world-store)
                             :deployment-root deployment-root :target-id 0
                             :operation-id :cert-cancel-0
                             :certificate (:certificate allocation)
                             :panel-policy (:panel-policy allocation)
                             :trust-policy (:trust-policy allocation)})
                           (catch clojure.lang.ExceptionInfo error
                             {:status :rejected :reason (:reason (ex-data error))}))) ]
    (deliver start true)
    (let [party-result @party-run
          allocation-result @allocation-run
          winners (filter #(= :committed (:status %))
                          [party-result allocation-result])
          loser-results (filter #(= :rejected (:status %))
                                [party-result allocation-result])
          final-world (transition/current-state (:store world-store)
                                                (:store/key world-store))
          winning-verification
          (if (= :committed (:status party-result))
            (prospective/verify-ordinary-commit
             {:transition-record (:transition party-result)
              :receipt (:receipt party-result) :predecessor-world world
              :intent (:intent ordinary) :policy policy
              :party-trust-policy (:party-trust ordinary)
              :key->principal (:key->principal ordinary)
              :permit-trust-policy (:issuer-trust ordinary)})
            (certified/verify-certified-cancellation-commit
             {:transition-record (:transition allocation-result)
              :receipt (:receipt allocation-result) :predecessor-world world
              :certificate (:certificate allocation)
              :panel-policy (:panel-policy allocation)
              :trust-policy (:trust-policy allocation)
              :deployment-root deployment-root :target-id 0}))]
      (is (= 1 (count winners)))
      (is (= 1 (count loser-results)))
      (is (:valid? winning-verification))
      (is (= 1 (:fence/version
                (transition/current (:store world-store) (:store/key world-store)
                                    (transition/contention-key
                                     {:deployment-root deployment-root
                                      :target-kind :sew/escrow :target-id 0})))))
      (if (= :committed (:status party-result))
        (do
          (is (= :agree-to-cancel
                 (get-in final-world [:escrow-transfers 0 :sender-status])))
          (is (= :allocation-committed
                 (get-in final-world [:allocation-rounds 0 :round/state]))))
        (do
          (is (= :pending (get-in final-world [:escrow-transfers 0 :escrow-state])))
          (is (= :cancelled
                 (get-in final-world [:allocation-rounds 0 :round/state]))))))))
