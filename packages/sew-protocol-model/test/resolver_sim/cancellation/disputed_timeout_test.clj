(ns resolver-sim.cancellation.disputed-timeout-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.cancellation.disputed-timeout :as timeout]
            [resolver-sim.canonical-transition :as transition]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.protocols.sew.lifecycle :as lifecycle]
            [resolver-sim.protocols.sew.registry :as registry]
            [resolver-sim.protocols.sew.snapshot-fixtures :as snapshots]
            [resolver-sim.protocols.sew.types :as sew-types]
            [resolver-sim.time.context :as time-context]
            [resolver-sim.cancellation.test-support.ed25519 :as keys])
  (:import [java.nio.file Files]))

(defn- sha-ref [domain value]
  (hash-ref/sha256-ref (hc/domain-hash domain value)))

(defn- fixture []
  (let [deployment-root (sha-ref "TIMEOUT_TEST_DEPLOYMENT_V1" {:deployment :timeout})
        authority (keys/keypair :chain-time-authority)
        trust-policy (keys/trust-policy authority timeout/time-authority-role :active)
        snapshot (snapshots/escrow-snapshot
                  {:escrow-fee-bps 0 :default-auto-release-delay 0
                   :default-auto-cancel-delay 0 :max-dispute-duration 10
                   :appeal-window-duration 5})
        settings (sew-types/make-escrow-settings {:custom-resolver "resolver"})
        funded (registry/register-stake (sew-types/empty-world 1000) "resolver" 5000)
        created (lifecycle/create-escrow funded
                                         "alice" :USDC "bob" 1000 settings snapshot)
        disputed (-> (:world created)
                     (assoc-in [:module-snapshots 0 :max-dispute-duration] 10)
                     (assoc-in [:escrow-transfers 0 :escrow-state] :disputed)
                     (assoc-in [:escrow-transfers 0 :sender-status] :raise-dispute)
                     (assoc-in [:escrow-transfers 0 :dispute-resolver] "resolver")
                     (assoc-in [:dispute-timestamps 0] 1000))
        world (time-context/with-temporal-context
               disputed
               (assoc (time-context/temporal-context disputed) :block-ts 100000000))
        world-root (hash-ref/sha256-ref
                    (hc/hash-with-intent {:hash/intent :world-structure} world))
        directory (Files/createTempDirectory "sew-timeout-transition-"
                                             (make-array java.nio.file.attribute.FileAttribute 0))
        world-store (transition/open-durable-world-store (str directory) deployment-root
                                                          world world-root)
        block-hash (sha-ref "TIMEOUT_TEST_BLOCK_V1" {:number 101 :chain :test})
        observation (timeout/sign-time-observation
                     {:deployment-root deployment-root :source-id :test-chain
                      :block-number 101 :block-hash block-hash :block-timestamp 100000000
                      :private-key (:private-key authority) :key-id (:key/id authority)})
        evidence (timeout/build-timeout-evidence
                  {:store (:store world-store) :store-key (:store/key world-store)
                   :deployment-root deployment-root :workflow-id 0
                   :operation-id :timeout-cancel-0 :observation observation
                   :expected-source-id :test-chain :time-trust-policy trust-policy})]
    {:deployment-root deployment-root :authority authority :trust-policy trust-policy
     :world world :world-store world-store :observation observation :evidence evidence}))

(deftest disputed-timeout-commits-signed-time-refund-slash-and-reconstructs
  (let [{:keys [deployment-root trust-policy world world-store evidence]} (fixture)
        result (timeout/execute-timeout!
                {:store (:store world-store) :store-key (:store/key world-store)
                 :deployment-root deployment-root :evidence evidence
                 :expected-source-id :test-chain :time-trust-policy trust-policy})
        check (timeout/verify-timeout-commit
               {:transition-record (:transition result) :receipt (:receipt result)
                :predecessor-world world :evidence evidence
                :deployment-root deployment-root :expected-source-id :test-chain
                :time-trust-policy trust-policy})]
    (is (= :committed (:status result)))
    (is (= :refunded (sew-types/escrow-state (:world result) 0)))
    (is (= 4000 (get-in (:world result) [:resolver-stakes "resolver"])))
    (is (:valid? check))))

(deftest disputed-timeout-rejects-pending-settlement-and-tampered-time
  (let [{:keys [deployment-root trust-policy world-store evidence authority]} (fixture)
        pending-world (assoc-in (transition/current-state (:store world-store)
                                                           (:store/key world-store))
                                [:pending-settlements 0] (assoc sew-types/empty-pending-settlement
                                                               :exists true))
        bad-observation (assoc-in evidence [:time-observation :block/timestamp] 100000001)
        pending-root (hash-ref/sha256-ref
                      (hc/hash-with-intent {:hash/intent :world-structure}
                                           pending-world))
        pending-store (transition/new-world-store deployment-root pending-world pending-root)]
    (testing "pending settlement blocks timeout cancellation"
      (is (thrown? clojure.lang.ExceptionInfo
                   (timeout/build-timeout-evidence
                    {:store (:store pending-store) :store-key (:store/key pending-store)
                     :deployment-root deployment-root :workflow-id 0
                     :operation-id :pending-timeout :observation (:time-observation evidence)
                     :expected-source-id :test-chain :time-trust-policy trust-policy}))))
    (testing "an altered timestamp cannot reuse the signed observation"
      (is (thrown? clojure.lang.ExceptionInfo
                   (timeout/execute-timeout!
                    {:store (:store world-store) :store-key (:store/key world-store)
                     :deployment-root deployment-root :evidence bad-observation
                     :expected-source-id :test-chain :time-trust-policy trust-policy}))))
    (is (some? authority))))
