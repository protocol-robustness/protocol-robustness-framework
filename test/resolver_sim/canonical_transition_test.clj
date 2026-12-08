(ns resolver-sim.canonical-transition-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.canonical-transition :as transition]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref])
  (:import [java.nio.file Files]))

(defn- test-root [domain value]
  (hash-ref/sha256-ref (hc/domain-hash domain value)))

(defn- state-root [state]
  (hash-ref/sha256-ref
   (hc/hash-with-intent {:hash/intent :world-structure} state)))

(defn- temp-directory []
  (Files/createTempDirectory "canonical-transition-test-"
                             (make-array java.nio.file.attribute.FileAttribute 0)))

(defn- commit-request
  [{:keys [store store-key deployment-root resource-key predecessor-root
           expected-version operation-id delta]}]
  (let [intent-root (test-root "TEST_TRANSITION_INTENT_V1"
                               {:operation/id operation-id :delta delta})
        profile-root (test-root "TEST_TRANSITION_PROFILE_V1" {:profile :counter})
        authority-root (test-root "TEST_TRANSITION_AUTHORITY_V1" {:authority :test})
        effects {:effects/delta delta}
        effects-root (test-root "TEST_TRANSITION_EFFECTS_V1" effects)]
    {:store store :store-key store-key :deployment-root deployment-root
     :resource-key resource-key :operation-id operation-id :intent-root intent-root
     :profile-root profile-root :expected-version expected-version
     :predecessor-root predecessor-root :authority {:authority :test}
     :authorize (fn [_] {:valid? true :authority/root authority-root})
     :derive (fn [state]
               (let [next-state (update state :counter + delta)]
                 {:state next-state :state/root (state-root next-state)
                  :effects effects :effects/root effects-root
                  :terminal? false :outcome :counter-updated}))}))

(deftest durable-store-recovers-and-reconstructs-receipt
  (let [directory (temp-directory)
        deployment-root (test-root "TEST_DEPLOYMENT_V1" {:deployment :alpha})
        genesis {:counter 0}
        genesis-root (state-root genesis)
        world (transition/open-durable-world-store
               (str directory) deployment-root genesis genesis-root)
        store (:store world)
        store-key (:store/key world)
        resource-key (transition/contention-key {:deployment-root deployment-root
                                                 :target-kind :test/counter
                                                 :target-id "counter-1"})
        committed (transition/commit!
                   (commit-request {:store store :store-key store-key
                                    :deployment-root deployment-root
                                    :resource-key resource-key
                                    :predecessor-root genesis-root
                                    :expected-version 0 :operation-id :increment-1
                                    :delta 2}))
        reopened (transition/new-durable-store
                  (transition/durable-world-store-path (str directory) deployment-root))
        transition-record (:transition committed)
        receipt (:receipt committed)
        verification (transition/verify-commit
                      {:transition transition-record :receipt receipt
                       :deployment-root deployment-root :resource-key resource-key
                       :operation-id :increment-1
                       :intent-root (:intent/root transition-record)
                       :predecessor-state genesis :predecessor-root genesis-root
                       :verify-authority (fn [_]
                                           {:valid? true
                                            :authority/root
                                            (test-root "TEST_TRANSITION_AUTHORITY_V1"
                                                       {:authority :test})})
                       :derive (fn [state]
                                 (let [next-state (update state :counter + 2)
                                       effects {:effects/delta 2}]
                                   {:state next-state :state/root (state-root next-state)
                                    :effects effects
                                    :effects/root (test-root "TEST_TRANSITION_EFFECTS_V1" effects)}))})
        conflicting-retry (try
                            (transition/commit!
                             (commit-request {:store reopened :store-key store-key
                                              :deployment-root deployment-root
                                              :resource-key resource-key
                                              :predecessor-root genesis-root
                                              :expected-version 0 :operation-id :increment-1
                                              :delta 3}))
                            (catch clojure.lang.ExceptionInfo error error))]
    (is (= {:counter 2} (transition/current-state reopened store-key)))
    (is (= :committed (:status committed)))
    (is (:valid? verification))
    (is (= :operation/intent-mismatch (:reason (ex-data conflicting-retry))))
    (is (= :replayed
           (:status (transition/commit!
                     (commit-request {:store reopened :store-key store-key
                                      :deployment-root deployment-root
                                      :resource-key resource-key
                                      :predecessor-root genesis-root
                                      :expected-version 0 :operation-id :increment-1
                                      :delta 2})))))))

(deftest same-file-profiles-contend-on-one-world-version
  (let [directory (temp-directory)
        deployment-root (test-root "TEST_DEPLOYMENT_V1" {:deployment :beta})
        genesis {:counter 0}
        genesis-root (state-root genesis)
        world (transition/open-durable-world-store
               (str directory) deployment-root genesis genesis-root)
        store-key (:store/key world)
        resource-key (transition/contention-key {:deployment-root deployment-root
                                                 :target-kind :test/counter
                                                 :target-id "same-resource"})
        other-store (transition/new-durable-store
                     (transition/durable-world-store-path (str directory) deployment-root))
        start (promise)
        contenders (mapv (fn [[store op]]
                           (future
                             @start
                             (try
                               (transition/commit!
                                (commit-request {:store store :store-key store-key
                                                 :deployment-root deployment-root
                                                 :resource-key resource-key
                                                 :predecessor-root genesis-root
                                                 :expected-version 0 :operation-id op
                                                 :delta 1}))
                               (catch clojure.lang.ExceptionInfo error
                                 {:status :rejected :reason (:reason (ex-data error))}))))
                         [[(:store world) :cancel-profile]
                          [other-store :progress-profile]])]
    (deliver start true)
    (let [results (mapv deref contenders)]
      (is (= 1 (count (filter #(= :committed (:status %)) results))))
      (is (= 1 (count (filter #(= :rejected (:status %)) results))))
      (is (= 1 (:fence/version (transition/current other-store store-key)))))))
