(ns resolver-sim.research.resolution-applicability-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.string :as str]
            [clojure.java.io :as io]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as reference]
            [resolver-sim.research.resolution-lifecycle :as lifecycle]
            [resolver-sim.research.resolution-applicability :as applicability])
  (:import [java.nio.file Files]
           [java.security KeyPairGenerator]
           [java.util Base64]
           [java.util.concurrent TimeUnit]))

(defonce ^:private private-key-files (atom []))
(defn- root [value]
  (reference/sha256-ref (canonical/domain-hash "RLC_APPLICABILITY_TEST" value)))
(defn- time-context [epoch]
  {:time/as-of-epoch-seconds epoch :time/context-root (root {:as-of epoch})})
(defn- key-pair! []
  (let [pair (.generateKeyPair (KeyPairGenerator/getInstance "Ed25519"))
        path (.toFile (Files/createTempFile "rlc-applicability-private-" ".pem"
                                            (make-array java.nio.file.attribute.FileAttribute 0)))
        pem (fn [kind bytes]
              (str "-----BEGIN " kind "-----\n"
                   (.encodeToString (Base64/getEncoder) bytes)
                   "\n-----END " kind "-----\n"))]
    (spit path (pem "PRIVATE KEY" (.getEncoded (.getPrivate pair))))
    (swap! private-key-files conj (.getAbsolutePath path))
    {:private-path (.getAbsolutePath path)
     :public (pem "PUBLIC KEY" (.getEncoded (.getPublic pair)))}))

(use-fixtures :each
  (fn [run]
    (try (run)
         (finally
           (doseq [path @private-key-files]
             (Files/deleteIfExists (.toPath (io/file path))))
           (reset! private-key-files [])))))

(defn- setup! []
  (let [key (key-pair!)
        principal (root :observer)
        authority (applicability/build-observer-authority
                   [{:observer/id "observer-1" :observer/principal-root principal
                     :observer/key-id "observer-key"
                     :observer/public-key-content (:public key)
                     :observer/valid-from-sequence 0
                     :observer/revoked-from-sequence nil}])
        time-verifier-root (root :time-verifier)
        policy (applicability/build-policy
                {:subject-root (root :subject)
                 :historical-closure-root (root :closure)
                 :current-revision-root (root :revision)
                 :dependency-set-root (root :dependencies)
                 :method-root (root :method) :membership-root (root :membership)
                 :observer-authority-root (:authority/root authority)
                 :time-verifier-root time-verifier-root
                 :required-observer-count 1 :max-age-seconds 100})
        time-verifiers {time-verifier-root
                        (fn [context]
                          (= (:time/context-root context)
                             (root {:as-of (:time/as-of-epoch-seconds context)})))}
        obs (fn [{:keys [status current-revision-root sequence expires-at-epoch-seconds
                         superseded-by-root]}]
              (applicability/sign-observation
               {:policy policy :subject-root (:policy/subject-root policy)
                :historical-closure-root (:policy/historical-closure-root policy)
                :current-revision-root (or current-revision-root
                                           (:policy/current-revision-root policy))
                :dependency-set-root (:policy/dependency-set-root policy)
                :method-root (:policy/method-root policy)
                :membership-root (:policy/membership-root policy)
                :sequence (or sequence 1) :observed-at-epoch-seconds 950
                :expires-at-epoch-seconds (or expires-at-epoch-seconds 1100)
                :status (or status :current)
                :superseded-by-root (when (= :superseded status)
                                      (or superseded-by-root (root :successor)))
                :invalidation-root (when (= :invalidated status) (root :invalidation))
                :key-id "observer-key" :private-key-path (:private-path key)}))]
    {:key key :principal principal :authority authority :policy policy
     :time-verifiers time-verifiers :observation obs}))

(defn- inputs [setup observations as-of]
  {:policy (:policy setup) :trusted-policy-root (:policy/root (:policy setup))
   :authority-set (:authority setup)
   :trusted-authority-root (:authority/root (:authority setup))
   :observations observations :trusted-time-context (time-context as-of)
   :time-verifiers (:time-verifiers setup)})

(deftest applicability-observation-and-assessment-canonical-vectors
  (let [public-key (slurp "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub")
        private-key "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.key"
        principal (root :golden-observer)
        authority (applicability/build-observer-authority
                   [{:observer/id "golden-observer"
                     :observer/principal-root principal
                     :observer/key-id "golden-observer-key"
                     :observer/public-key-content public-key
                     :observer/valid-from-sequence 0
                     :observer/revoked-from-sequence nil}])
        time-verifier-root (root :golden-time-verifier)
        policy (applicability/build-policy
                {:subject-root (root :golden-subject)
                 :historical-closure-root (root :golden-closure)
                 :current-revision-root (root :golden-revision)
                 :dependency-set-root (root :golden-dependencies)
                 :method-root (root :golden-method)
                 :membership-root (root :golden-membership)
                 :observer-authority-root (:authority/root authority)
                 :time-verifier-root time-verifier-root
                 :required-observer-count 1 :max-age-seconds 100})
        context (time-context 1000)
        observation (applicability/sign-observation
                     {:policy policy
                      :subject-root (:policy/subject-root policy)
                      :historical-closure-root (:policy/historical-closure-root policy)
                      :current-revision-root (:policy/current-revision-root policy)
                      :dependency-set-root (:policy/dependency-set-root policy)
                      :method-root (:policy/method-root policy)
                      :membership-root (:policy/membership-root policy)
                      :sequence 1 :observed-at-epoch-seconds 950
                      :expires-at-epoch-seconds 1100 :status :current
                      :superseded-by-root nil :invalidation-root nil
                      :key-id "golden-observer-key" :private-key-path private-key})
        result (applicability/derive-applicability
                {:policy policy :trusted-policy-root (:policy/root policy)
                 :authority-set authority :trusted-authority-root (:authority/root authority)
                 :observations [observation] :trusted-time-context context
                 :time-verifiers
                 {time-verifier-root
                  (fn [value]
                    (= (:time/context-root value)
                       (root {:as-of (:time/as-of-epoch-seconds value)})))}})
        assessment (:assessment result)]
    (is (= "sha256:e352ccfe751d10ce502281bf06e8f42585e25724cacef7d9e521850c9c73355f"
           (:authority/root authority)))
    (is (= "sha256:67f4bc858ff83726c48503323c1a74231e0f93fd38e2f692b8fbf792133afe92"
           (:policy/root policy)))
    (is (= "sha256:ed2766792e1d409d5fb2230a98b0de799ff10b079b520f4bf9385b9ef567574b"
           (:time/context-root context)))
    (is (= "sha256:cb8d9cc6a73a4db8b233b8827b848a9567cb6b2246285cdafbebbb17978fe80c"
           (:observation/root observation)))
    (is (= "sha256:0f05ce98c4b9c798a0550a1b4b492d080c77a182be37dcf9d0061170733d0ab6"
           (:applicability/root assessment)))
    (is (= :current-observed (:status result)))
    (is (:valid? (applicability/validate-assessment assessment)))
    (is (:valid? (applicability/verify-assessment assessment
                                                  {:policy policy
                                                   :trusted-policy-root (:policy/root policy)
                                                   :authority-set authority
                                                   :trusted-authority-root
                                                   (:authority/root authority)
                                                   :observations [observation]
                                                   :trusted-time-context context
                                                   :time-verifiers
                                                   {time-verifier-root
                                                    (fn [value]
                                                      (= (:time/context-root value)
                                                         (root {:as-of
                                                                (:time/as-of-epoch-seconds
                                                                 value)})))}})))
    (is (false? (:applicability/operational-authority? assessment)))))

(deftest applicability-assessment-reconstructs-in-a-fresh-jvm
  (let [setup (setup!)
        observation ((:observation setup) {})
        base-input {:policy (:policy setup)
                    :trusted-policy-root (:policy/root (:policy setup))
                    :authority-set (:authority setup)
                    :trusted-authority-root (:authority/root (:authority setup))
                    :trusted-time-context (time-context 1000)}
        time-root (:time/context-root (:trusted-time-context base-input))
        policy-time-root (:policy/time-verifier-root (:policy setup))
        altered-observation ((:observation setup)
                             {:current-revision-root (root :conflicting-revision)})
        tampered-observation (assoc observation :observation/current-revision-root
                                    (root :tampered-revision))
        expired-observation ((:observation setup) {:expires-at-epoch-seconds 1000})
        successor-observation ((:observation setup) {:sequence 2})
        superseded-observation
        ((:observation setup) {:status :superseded
                               :superseded-by-root (:observation/root successor-observation)})
        invalidated-observation ((:observation setup) {:status :invalidated})
        altered-time-context (assoc (:trusted-time-context base-input)
                                    :time/context-root (root :substituted-time-context))
        cases [(assoc base-input :observations [observation])
               (assoc base-input :observations [tampered-observation])
               (assoc base-input :observations [observation altered-observation])
               (assoc base-input :observations [expired-observation])
               (assoc base-input :observations [superseded-observation
                                                successor-observation])
               (assoc base-input :observations [invalidated-observation])
               (assoc base-input :observations [observation]
                      :trusted-time-context nil)
               (assoc base-input :observations [observation]
                      :trusted-policy-root (root :substituted-policy))
               (assoc base-input :observations [observation]
                      :trusted-authority-root (root :substituted-authority))
               (assoc base-input :observations [observation]
                      :trusted-time-context altered-time-context)
               (assoc-in base-input [:policy :policy/time-verifier-root]
                         (root :substituted-time-verifier))]
        time-verifiers {policy-time-root
                        (fn [context] (= time-root (:time/context-root context)))}
        in-process-results (mapv #(applicability/derive-applicability
                                   (assoc % :time-verifiers time-verifiers))
                                 cases)
        bundle (.toFile (Files/createTempFile "rlc-applicability-bundle-" ".edn"
                                              (make-array java.nio.file.attribute.FileAttribute 0)))
        output-file (.toFile (Files/createTempFile "rlc-applicability-child-" ".txt"
                                                   (make-array java.nio.file.attribute.FileAttribute 0)))
        code (str "(require 'clojure.edn 'resolver-sim.research.resolution-applicability) "
                  "(let [cases (clojure.edn/read-string (slurp "
                  (pr-str (.getAbsolutePath bundle)) ")) "
                  "results (mapv (fn [i] "
                  "(let [r (resolver-sim.research.resolution-applicability/derive-applicability "
                  "(assoc i :time-verifiers {" (pr-str policy-time-root)
                  " (fn [context] (= " (pr-str time-root)
                  " (:time/context-root context)))}))] "
                  "[(:status r) (get-in r [:assessment :applicability/root])])) cases)] "
                  "(println (pr-str results)))")]
    (spit bundle (pr-str cases))
    (let [process (.start (-> (ProcessBuilder.
                               ^java.util.List ["java" "-cp"
                                                (System/getProperty "java.class.path")
                                                "clojure.main" "-e" code
                                                (.getAbsolutePath bundle)])
                              (.redirectErrorStream true)
                              (.redirectOutput output-file)))
          finished? (.waitFor process 60 TimeUnit/SECONDS)
          _ (when-not finished?
              (.destroyForcibly process)
              (.waitFor process 5 TimeUnit/SECONDS))
          output (slurp output-file)]
      (is finished? "fresh applicability verifier should exit within one minute")
      (when finished?
        (is (zero? (.exitValue process)) output)
        (is (= (mapv (fn [result]
                       [(:status result)
                        (get-in result [:assessment :applicability/root])])
                     in-process-results)
               (read-string (last (str/split-lines output))))))
      (is (= [:current-observed :stale-or-unknown :conflicting :expired
              :superseded :invalidated :stale-or-unknown :stale-or-unknown
              :stale-or-unknown :stale-or-unknown :stale-or-unknown]
             (mapv :status in-process-results)))
      (Files/deleteIfExists (.toPath bundle))
      (Files/deleteIfExists (.toPath output-file)))))

(deftest derives-scoped-current-applicability-with-independent-bindings
  (let [setup (setup!)
        observation ((:observation setup) {})
        input (inputs setup [observation] 1000)
        result (applicability/derive-applicability input)
        assessment (:assessment result)]
    (is (= :current-observed (:status result)))
    (is (= (:policy/historical-closure-root (:policy setup))
           (:applicability/historical-closure-root assessment)))
    (is (= [(:observer/principal-root
             (first (:authority/observers (:authority setup))))]
           (:applicability/observer-principals assessment)))
    (is (= :not-established (:applicability/latestness assessment)))
    (is (= :not-established (:applicability/observer-independence assessment)))
    (is (:valid? (applicability/validate-assessment assessment)))
    (is (:valid? (applicability/verify-assessment assessment input)))
    (is (false? (:applicability/operational-authority? assessment)))))

(deftest successor-evidence-changes-applicability-without-rewriting-historical-closure
  (let [historical (lifecycle/derive-historical-closure-report {})
        historical-report (:report historical)
        historical-root (:report/root historical-report)
        setup (setup!)
        original-policy (:policy setup)
        policy (applicability/build-policy
                {:subject-root (:policy/subject-root original-policy)
                 :historical-closure-root historical-root
                 :current-revision-root (:policy/current-revision-root original-policy)
                 :dependency-set-root (:policy/dependency-set-root original-policy)
                 :method-root (:policy/method-root original-policy)
                 :membership-root (:policy/membership-root original-policy)
                 :observer-authority-root (:authority/root (:authority setup))
                 :time-verifier-root (:policy/time-verifier-root original-policy)
                 :required-observer-count 1 :max-age-seconds 100})
        successor-policy
        (applicability/build-policy
         {:subject-root (:policy/subject-root policy)
          :historical-closure-root historical-root
          :current-revision-root (root :successor-revision)
          :dependency-set-root (:policy/dependency-set-root policy)
          :method-root (:policy/method-root policy)
          :membership-root (:policy/membership-root policy)
          :observer-authority-root (:authority/root (:authority setup))
          :time-verifier-root (:policy/time-verifier-root policy)
          :required-observer-count 1 :max-age-seconds 100})
        make-observation
        (fn [bound-policy sequence revision]
          (applicability/sign-observation
           {:policy bound-policy :subject-root (:policy/subject-root bound-policy)
            :historical-closure-root historical-root
            :current-revision-root revision
            :dependency-set-root (:policy/dependency-set-root bound-policy)
            :method-root (:policy/method-root bound-policy)
            :membership-root (:policy/membership-root bound-policy)
            :sequence sequence :observed-at-epoch-seconds 950
            :expires-at-epoch-seconds 1100 :status :current
            :superseded-by-root nil :invalidation-root nil
            :key-id "observer-key" :private-key-path (:private-path (:key setup))}))
        initial (make-observation policy 1 (:policy/current-revision-root policy))
        successor (make-observation successor-policy 2
                                    (:policy/current-revision-root successor-policy))
        initial-input (assoc (inputs setup [initial] 1000)
                             :policy policy :trusted-policy-root (:policy/root policy))
        successor-input (assoc (inputs setup [successor] 1000)
                               :policy successor-policy
                               :trusted-policy-root (:policy/root successor-policy))
        initial-assessment (applicability/derive-applicability initial-input)
        successor-assessment (applicability/derive-applicability successor-input)
        recomputed-historical (lifecycle/derive-historical-closure-report {})]
    (is (= :blocked (:status historical)))
    (is (= :current-observed (:status initial-assessment)))
    (is (= :current-observed (:status successor-assessment)))
    (is (= historical-root
           (get-in successor-assessment
                   [:assessment :applicability/historical-closure-root])))
    (is (not= (get-in initial-assessment [:assessment :applicability/root])
              (get-in successor-assessment [:assessment :applicability/root])))
    (is (= historical-report (:report recomputed-historical)))
    (is (= historical-root (get-in recomputed-historical [:report :report/root]))
        "successor applicability evidence cannot rewrite the historical closure artifact")))

(deftest applicability-policy-has-a-pinned-canonical-root-vector
  (let [policy (applicability/build-policy
                {:subject-root (root :subject)
                 :historical-closure-root (root :closure)
                 :current-revision-root (root :revision)
                 :dependency-set-root (root :dependencies)
                 :method-root (root :method) :membership-root (root :membership)
                 :observer-authority-root (root :authority)
                 :time-verifier-root (root :time-verifier)
                 :required-observer-count 2 :max-age-seconds 100})]
    (is (= "sha256:c5063bf62d91c315973a6db78a248bce0f55fe9d3373c00014421a23a0da8699"
           (:policy/root policy)))))

(deftest derives-expiry-supersession-and-invalidation-separately
  (let [setup (setup!)
        make-observation (:observation setup)
        observations [((:observation setup) {})]
        successor (make-observation {:sequence 2})
        superseded (make-observation {:status :superseded :sequence 1
                                      :superseded-by-root (:observation/root successor)})]
    (is (= :expired (:status
                     (applicability/derive-applicability
                      (inputs setup observations 1200)))))
    (is (= :stale-or-unknown (:status
                              (applicability/derive-applicability
                               (inputs setup [(make-observation {:status :superseded})] 1000))))
        "an unresolved supersession reference cannot assert a terminal state")
    (is (= :superseded (:status
                        (applicability/derive-applicability
                         (inputs setup [superseded successor] 1000))))
        "supersession must resolve to a later signed current observation from the same key")
    (is (= :invalidated (:status
                         (applicability/derive-applicability
                          (inputs setup [(make-observation {:status :invalidated})] 1000)))))
    (is (= :stale-or-unknown
           (:status (applicability/derive-applicability
                     (assoc (inputs setup [(make-observation {:status :invalidated})] 1000)
                            :trusted-time-context nil))))
        "an invalidation label cannot bypass the trusted as-of context")))

(deftest conflicting-authenticated-current-observations-do-not-select-a-head
  (let [setup (setup!)
        make-observation (:observation setup)
        original (make-observation {:sequence 4})
        conflicting (make-observation {:sequence 4
                                       :current-revision-root (root :conflicting-revision)})
        result (applicability/derive-applicability
                (inputs setup [original conflicting] 1000))]
    (is (= :conflicting (:status result)))
    (is (some #{:conflicting-applicability-records} (:reasons result)))
    (is (not= :current-observed (:applicability/status (:assessment result))))
    (is (:valid? (applicability/verify-assessment (:assessment result)
                                                  (inputs setup [original conflicting] 1000))))))

(deftest supersession-link-rejects-nonlater-successors
  (let [setup (setup!)
        make-observation (:observation setup)
        successor (make-observation {:sequence 1 :current-revision-root (root :other-revision)})
        superseded (make-observation {:status :superseded :sequence 1
                                      :superseded-by-root (:observation/root successor)})
        result (applicability/derive-applicability
                (inputs setup [superseded successor] 1000))]
    (is (= :stale-or-unknown (:status result)))
    (is (some #{:supersession-successor-not-verified} (:reasons result)))))

(deftest fails-closed-for-stale-untrusted-and-tampered-observations
  (let [setup (setup!)
        observation ((:observation setup) {})
        time-root (:policy/time-verifier-root (:policy setup))]
    (is (= :stale-or-unknown (:status
                              (applicability/derive-applicability
                               (inputs setup [] 1000)))))
    (is (= :stale-or-unknown
           (:status (applicability/derive-applicability
                     (assoc (inputs setup [observation] 1000)
                            :policy (dissoc (:policy setup)
                                            :policy/required-observer-count)))))
        "malformed threshold policy is reported fail-closed instead of throwing")
    (is (= :stale-or-unknown (:status
                              (applicability/derive-applicability
                               (update (inputs setup [observation] 1000)
                                       :time-verifiers dissoc time-root)))))
    (is (= :stale-or-unknown (:status
                              (applicability/derive-applicability
                               (inputs setup [(assoc observation
                                                     :observation/current-revision-root
                                                     (root :tampered))] 1000)))))
    (is (= :stale-or-unknown (:status
                              (applicability/derive-applicability
                               (inputs setup
                                       [observation
                                        (assoc observation :observation/key-id "untrusted")]
                                       1000)))))
    (is (= :stale-or-unknown (:status
                              (applicability/derive-applicability
                               (inputs setup
                                       [((:observation setup)
                                         {:expires-at-epoch-seconds 2000})]
                                       1200)))))
    (testing "missing time evidence becomes an explicit unknown result"
      (let [missing-time (applicability/derive-applicability
                          (assoc (inputs setup [observation] 1000)
                                 :trusted-time-context nil))]
        (is (= :stale-or-unknown (:status missing-time)))
        (is (:valid? (applicability/validate-assessment
                      (:assessment missing-time))))))))

(deftest distinct-key-signatures-from-one-principal-do-not-meet-a-two-party-quorum
  (let [key-a (key-pair!)
        key-b (key-pair!)
        principal (root :same-person)
        authority (applicability/build-observer-authority
                   [{:observer/id "key-a" :observer/principal-root principal
                     :observer/key-id "key-a" :observer/public-key-content (:public key-a)
                     :observer/valid-from-sequence 0 :observer/revoked-from-sequence nil}
                    {:observer/id "key-b" :observer/principal-root principal
                     :observer/key-id "key-b" :observer/public-key-content (:public key-b)
                     :observer/valid-from-sequence 0 :observer/revoked-from-sequence nil}])
        time-verifier-root (root :time-verifier)
        policy (applicability/build-policy
                {:subject-root (root :subject) :historical-closure-root (root :closure)
                 :current-revision-root (root :revision)
                 :dependency-set-root (root :dependencies) :method-root (root :method)
                 :membership-root (root :membership)
                 :observer-authority-root (:authority/root authority)
                 :time-verifier-root time-verifier-root
                 :required-observer-count 2 :max-age-seconds 100})
        sign-with (fn [key key-id sequence status]
                    (applicability/sign-observation
                     {:policy policy :subject-root (:policy/subject-root policy)
                      :historical-closure-root (:policy/historical-closure-root policy)
                      :current-revision-root (:policy/current-revision-root policy)
                      :dependency-set-root (:policy/dependency-set-root policy)
                      :method-root (:policy/method-root policy)
                      :membership-root (:policy/membership-root policy)
                      :sequence sequence :observed-at-epoch-seconds 950
                      :expires-at-epoch-seconds 1100 :status status
                      :superseded-by-root nil
                      :invalidation-root (when (= :invalidated status) (root :invalidation))
                      :key-id key-id :private-key-path (:private-path key)}))
        input {:policy policy :trusted-policy-root (:policy/root policy)
               :authority-set authority :trusted-authority-root (:authority/root authority)
               :observations [(sign-with key-a "key-a" 1 :current)
                              (sign-with key-b "key-b" 2 :current)]
               :trusted-time-context (time-context 1000)
               :time-verifiers
               {time-verifier-root #(= (:time/context-root %) (root {:as-of 1000}))}}
        result (applicability/derive-applicability input)]
    (is (= :stale-or-unknown (:status result)))
    (is (some #{:distinct-observer-threshold-not-met} (:reasons result)))
    (is (= [principal]
           (get-in result [:assessment :applicability/observer-principals])))
    (let [invalidated-result
          (applicability/derive-applicability
           (assoc input :observations [(sign-with key-a "key-a" 1 :invalidated)
                                       (sign-with key-b "key-b" 2 :current)]))]
      (is (= :stale-or-unknown (:status invalidated-result))
          "a terminal label cannot bypass the distinct-principal threshold")
      (is (some #{:distinct-observer-threshold-not-met}
                (:reasons invalidated-result))))))
