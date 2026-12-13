(ns resolver-sim.research.resolution-lifecycle-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as reference]
            [resolver-sim.benchmark.researcher-force-authorisation :as decisions]
            [resolver-sim.research.ratification :as ratification]
            [resolver-sim.research.resolution-lifecycle :as resolution]
            [resolver-sim.research.remediation-verification :as remediation]
            [resolver-sim.research.method-verification :as method-verification])
  (:import [java.nio.file Files]
           [java.security KeyPairGenerator]
           [java.util Base64]
           [java.util.concurrent TimeUnit]))

(defonce ^:private private-key-files (atom []))

(use-fixtures :each
  (fn [run]
    (try (run)
         (finally
           (doseq [path @private-key-files]
             (Files/deleteIfExists (.toPath (io/file path))))
           (reset! private-key-files [])))))

(defn- root [label]
  (reference/sha256-ref (canonical/domain-hash "RLC_TEST" {:label label})))

(deftest resolution-authority-root-matches-independent-python-vector
  (let [public-key-content
        (slurp "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub")
        authority
        (resolution/build-authority-set
         [{:authority/principal-root (root "authority-principal")
           :authority/key-id "golden-reviewer-key"
           :authority/role :disposition-reviewer
           :authority/allowed-dispositions [:dismissed]
           :authority/challenge-roots []
           :authority/public-key-content public-key-content
           :authority/valid-from-sequence 0
           :authority/revoked-from-sequence nil}])]
    (is (= "sha256:a738c6712fddcb2fe7f4f69e8d45193975e44f93314fe6ca4e042021b6ca3d83"
           (:authority/root authority)))))

(defn- key-pair! []
  (let [pair (.generateKeyPair (KeyPairGenerator/getInstance "Ed25519"))
        path (.toFile (Files/createTempFile "rlc-private-" ".pem"
                                            (make-array java.nio.file.attribute.FileAttribute 0)))
        pem (fn [kind bytes]
              (str "-----BEGIN " kind "-----\n"
                   (.encodeToString (Base64/getEncoder) bytes)
                   "\n-----END " kind "-----\n"))]
    (spit path (pem "PRIVATE KEY" (.getEncoded (.getPrivate pair))))
    (swap! private-key-files conj (.getAbsolutePath path))
    {:private-path (.getAbsolutePath path)
     :public (pem "PUBLIC KEY" (.getEncoded (.getPublic pair)))}))

(defn- source-policy [genesis cutoff-sequence cutoff-root key]
  {:source/id "challenge-register"
   :source/genesis-root genesis
   :source/cutoff-sequence cutoff-sequence
   :source/cutoff-root cutoff-root
   :source/scope-rule :exact-target-root
   :source/keys [{:key/id "review-key"
                  :key/principal-root (root "review-principal")
                  :key/public-key-content (:public key)
                  :key/valid-from-sequence 0
                  :key/revoked-from-sequence nil}]})

(defn- policy-with-authority!
  ([target sources authority-root]
   (policy-with-authority! target sources authority-root
                           (:exception-authority/root
                            (resolution/build-exception-authority-set []))))
  ([target sources authority-root exception-authority-root]
   (resolution/build-policy
    {:target-root target
     :method-root (root ["method" target])
     :intake-sources sources
     :disposition-authority-root authority-root
     :exception-authority-root exception-authority-root
     :ratification-policy-root (root "ratification-policy")})))

(defn- policy! [target sources]
  (policy-with-authority! target sources (root "disposition-authority")))

(deftest multiple-source-intake-reconstructs-independent-python-completeness-root
  (let [target (root "multi-source-target")
        public-key-content
        (slurp "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub")
        private-key-path "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.key"
        challenge-a (root "multi-source-included")
        challenge-b (root "multi-source-rejected")
        genesis-a (root "multi-source-genesis-register-a")
        genesis-b (root "multi-source-genesis-register-b")
        event-a (resolution/sign-intake-event
                 {:source-id "register-a" :sequence 1 :previous-root genesis-a
                  :target-root target :classification :included
                  :challenge-root challenge-a :key-id "key-register-a"
                  :private-key-path private-key-path})
        event-b (resolution/sign-intake-event
                 {:source-id "register-b" :sequence 1 :previous-root genesis-b
                  :target-root target :classification :excluded
                  :challenge-root challenge-b :reason-code :review/out-of-scope
                  :key-id "key-register-b" :private-key-path private-key-path})
        cutoff-a (resolution/intake-link-root "register-a" 1 genesis-a (:event/root event-a))
        cutoff-b (resolution/intake-link-root "register-b" 1 genesis-b (:event/root event-b))
        source (fn [id genesis cutoff key-id principal]
                 {:source/id id :source/genesis-root genesis :source/cutoff-sequence 1
                  :source/cutoff-root cutoff :source/scope-rule :exact-target-root
                  :source/keys [{:key/id key-id :key/principal-root principal
                                 :key/public-key-content public-key-content
                                 :key/valid-from-sequence 1
                                 :key/revoked-from-sequence nil}]})
        policy (resolution/build-policy
                {:target-root target :method-root (root "multi-source-method")
                 :intake-sources [(source "register-a" genesis-a cutoff-a "key-register-a"
                                          (root "principal-register-a"))
                                  (source "register-b" genesis-b cutoff-b "key-register-b"
                                          (root "principal-register-b"))]
                 :disposition-authority-root (root "multi-source-disposition-authority")
                 :exception-authority-root (root "multi-source-exception-authority")
                 :ratification-policy-root (root "multi-source-ratification-policy")})
        result (resolution/verify-challenge-completeness
                {:policy policy :trusted-policy-root (:policy/root policy)
                 :histories {"register-a" [event-a] "register-b" [event-b]}})
        multi-failure (resolution/verify-challenge-completeness
                       {:policy policy :trusted-policy-root (:policy/root policy)
                        :histories {"register-a" :not-a-vector
                                    "register-b" :not-a-vector}})
        cross-source-duplicate
        (resolution/sign-intake-event
         {:source-id "register-b" :sequence 1 :previous-root genesis-b
          :target-root target :classification :duplicate
          :challenge-root challenge-b :alias-root challenge-a
          :key-id "key-register-b" :private-key-path private-key-path})
        duplicate-cutoff-b
        (resolution/intake-link-root "register-b" 1 genesis-b
                                     (:event/root cross-source-duplicate))
        duplicate-policy
        (resolution/build-policy
         {:target-root target :method-root (root "multi-source-method")
          :intake-sources [(source "register-a" genesis-a cutoff-a "key-register-a"
                                   (root "principal-register-a"))
                           (source "register-b" genesis-b duplicate-cutoff-b "key-register-b"
                                   (root "principal-register-b"))]
          :disposition-authority-root (root "multi-source-disposition-authority")
          :exception-authority-root (root "multi-source-exception-authority")
          :ratification-policy-root (root "multi-source-ratification-policy")})
        duplicate-result
        (resolution/verify-challenge-completeness
         {:policy duplicate-policy :trusted-policy-root (:policy/root duplicate-policy)
          :histories {"register-a" [event-a]
                      "register-b" [cross-source-duplicate]}})]
    (is (:valid? result) (pr-str (:errors result)))
    (is (= [:register-a-cutoff-count-mismatch
            :register-a-missing-required-source-history
            :register-b-cutoff-count-mismatch
            :register-b-missing-required-source-history]
           (:errors multi-failure)))
    (is (= "sha256:46db7feb1803e1014403a7bebd79c3c4ece591d4c86ef4eaea2bf3de398e696d"
           (get-in result [:artifact :completeness/root])))
    (is (= [challenge-a] (get-in result [:artifact :completeness/challenge-roots])))
    (is (= [challenge-b]
           (get-in result [:artifact :completeness/rejected-challenge-roots])))
    (is (:valid? duplicate-result) (pr-str (:errors duplicate-result)))
    (is (= "sha256:33e5f53e9008a67857b48abcd96eaa216b4eacff851567230fc74af4785bcea7"
           (get-in duplicate-result [:artifact :completeness/root])))
    (is (= [challenge-b]
           (get-in duplicate-result [:artifact :completeness/duplicate-challenge-roots])))))

(deftest lifecycle-canonical-root-golden-vectors
  (let [target (root "golden-target")
        genesis (root "golden-genesis")
        policy (resolution/build-policy
                {:target-root target
                 :method-root (root "golden-method")
                 :intake-sources
                 [{:source/id "golden-register"
                   :source/genesis-root genesis
                   :source/cutoff-sequence 0
                   :source/cutoff-root genesis
                   :source/scope-rule :exact-target-root
                   :source/keys
                   [{:key/id "golden-key"
                     :key/principal-root (root "golden-principal")
                     :key/public-key-content "PUBLIC-KEY-GOLDEN-V1"
                     :key/valid-from-sequence 0
                     :key/revoked-from-sequence nil}]}]
                 :disposition-authority-root (root "golden-disposition-authority")
                 :exception-authority-root
                 (:exception-authority/root
                  (resolution/build-exception-authority-set []))
                 :ratification-policy-root (root "golden-ratification-policy")})
        event {:schema/version resolution/intake-event-schema
               :event/source-id "golden-register"
               :event/sequence 1
               :event/previous-root genesis
               :event/target-root target
               :event/classification :included
               :event/challenge-root (root "golden-challenge")
               :event/supersedes-challenge-root nil
               :event/alias-root nil
               :event/reason-code nil
               :event/key-id "golden-key"}
        event-root (resolution/intake-event-root event)
        empty-completeness
        (resolution/verify-challenge-completeness
         {:policy policy :trusted-policy-root (:policy/root policy)
          :histories {"golden-register" []}})
        closure (resolution/derive-historical-closure-report {})]
    (is (= "sha256:fccef2f8ba9f8219cc4620edf374476ef883daec6900ee87df4a364e94da33ea"
           (:policy/root policy)))
    (is (= "sha256:f2afd2a95738c14eae644a9dc080cc1c703f3166e25ecf3ad21daa805dff6a23"
           event-root))
    (is (= "sha256:42ba14a8aa4c8fa6dbf955b284939cc6542b14853716aa7c78bfe4092a1beb7c"
           (resolution/intake-link-root "golden-register" 1 genesis event-root)))
    (is (:valid? empty-completeness))
    (is (= "sha256:365302f82b1dafb6ebe3d17b35346c013a94f4d23ea71aeaa84e2a4d291da0b2"
           (get-in empty-completeness [:artifact :completeness/root])))
    (is (= "sha256:ee6404648d06401fc92a54a30a4f5fa06631a7374baa776efb845ffcde3d531d"
           (get-in closure [:report :report/root])))
    (is (= :blocked (:status closure)))))

(deftest signed-source-prefix-matches-independent-python-vector
  (let [target (root "independent-intake-target")
        genesis (root "independent-intake-genesis")
        challenge (root "independent-intake-challenge")
        key-path "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.key"
        public-key-content
        (slurp "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub")
        event (resolution/sign-intake-event
               {:source-id "independent-register" :sequence 1
                :previous-root genesis :target-root target :classification :included
                :challenge-root challenge :supersedes-challenge-root nil
                :alias-root nil :reason-code nil :key-id "researcher-key-a"
                :private-key-path key-path})
        cutoff (resolution/intake-link-root "independent-register" 1 genesis
                                            (:event/root event))
        policy (resolution/build-policy
                {:target-root target :method-root (root "independent-method")
                 :intake-sources
                 [{:source/id "independent-register" :source/genesis-root genesis
                   :source/cutoff-sequence 1 :source/cutoff-root cutoff
                   :source/scope-rule :exact-target-root
                   :source/keys [{:key/id "researcher-key-a"
                                  :key/principal-root (root "researcher-principal-a")
                                  :key/public-key-content public-key-content
                                  :key/valid-from-sequence 0
                                  :key/revoked-from-sequence nil}]}]
                 :disposition-authority-root (root "disposition-authority")
                 :exception-authority-root (root "exception-authority")
                 :ratification-policy-root (root "ratification-policy")})
        verified (resolution/verify-challenge-completeness
                  {:policy policy :trusted-policy-root (:policy/root policy)
                   :histories {"independent-register" [event]}})]
    (is (= "sha256:65098c3598866b36e9c47424288fd720645996fa780b9f4c4ec78d76f57196dd"
           (:event/root event)))
    (is (= "0cf469d2b6ddabd4595b58d62ae70d5ee369bf45f1a036b4fd52ba8b47539ba66ceabe4cae9252f5dcb483d964c86e1422f30b53c3756b83725e5d4b34bf0701"
           (:event/signature event)))
    (is (= "sha256:82ac791fe8c406db48306f2ffb908b9bb05aeab7eb25634480733df356dfdb88"
           cutoff))
    (is (= "sha256:51eec5ef64ae005ae1dca2ac35357ac8f5139c919b0b9dd30fe35668652e06af"
           (:policy/root policy)))
    (is (:valid? verified) (pr-str (:errors verified)))
    (is (= [challenge]
           (get-in verified [:artifact :completeness/challenge-roots])))))

(deftest disposition-manifest-and-accepted-risk-canonical-root-vectors
  (let [disposition {:schema/version resolution/disposition-schema
                     :disposition/policy-root (root :policy)
                     :disposition/authority-root (root :authority)
                     :disposition/target-root (root :target)
                     :disposition/completeness-root (root :completeness)
                     :disposition/challenge-root (root :challenge)
                     :disposition/status :upheld
                     :disposition/sequence 7
                     :disposition/reason-code :review/upheld
                     :disposition/explanation-root (root :explanation)
                     :disposition/evidence-roots [(root :evidence)]
                     :disposition/accepted-scope-root nil
                     :disposition/residual-scope-root nil
                     :disposition/authority-role :disposition-reviewer
                     :disposition/principal-root (root :reviewer)
                     :disposition/key-id "reviewer-key"
                     :disposition/predecessor-root nil
                     :disposition/superseded-by-challenge-root nil
                     :disposition/duplicate-of-challenge-root nil}
        manifest {:schema/version resolution/disposition-manifest-schema
                  :manifest/policy-root (root :policy)
                  :manifest/authority-root (root :authority)
                  :manifest/target-root (root :target)
                  :manifest/completeness-root (root :completeness)
                  :manifest/cutoff-label "golden-cutoff"
                  :manifest/cutoff-sequence 7
                  :manifest/disposition-roots [(root :disposition)]
                  :manifest/authority-principal-root (root :reviewer)
                  :manifest/key-id "reviewer-key"}
        private-key-path
        "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.key"
        signed-disposition
        (resolution/sign-disposition
         {:policy-root (:disposition/policy-root disposition)
          :authority-root (:disposition/authority-root disposition)
          :target-root (:disposition/target-root disposition)
          :completeness-root (:disposition/completeness-root disposition)
          :challenge-root (:disposition/challenge-root disposition)
          :status (:disposition/status disposition)
          :reason-code (:disposition/reason-code disposition)
          :sequence (:disposition/sequence disposition)
          :explanation-root (:disposition/explanation-root disposition)
          :evidence-roots (:disposition/evidence-roots disposition)
          :accepted-scope-root (:disposition/accepted-scope-root disposition)
          :residual-scope-root (:disposition/residual-scope-root disposition)
          :authority-role (:disposition/authority-role disposition)
          :principal-root (:disposition/principal-root disposition)
          :key-id (:disposition/key-id disposition)
          :predecessor-root (:disposition/predecessor-root disposition)
          :superseded-by-challenge-root
          (:disposition/superseded-by-challenge-root disposition)
          :duplicate-of-challenge-root
          (:disposition/duplicate-of-challenge-root disposition)
          :private-key-path private-key-path})
        signed-manifest
        (resolution/sign-disposition-manifest
         {:policy-root (root :policy) :authority-root (root :authority)
          :target-root (root :target) :completeness-root (root :completeness)
          :cutoff-label "golden-cutoff" :cutoff-sequence 7
          :disposition-roots [(root :disposition)]
          :principal-root (root :reviewer) :key-id "reviewer-key"
          :private-key-path private-key-path})
        exception {:schema/version resolution/exception-schema
                   :exception/policy-root (root :policy)
                   :exception/authority-root (root :exception-authority)
                   :exception/target-root (root :target)
                   :exception/completeness-root (root :completeness)
                   :exception/challenge-root (root :challenge)
                   :exception/disposition-root (root :disposition)
                   :exception/impact-root (root :impact)
                   :exception/affected-scope-root (root :scope)
                   :exception/evidence-roots [(root :exception-evidence)]
                   :exception/limitations-root (root :limitations)
                   :exception/review-condition-root (root :review-condition)
                   :exception/sequence 8
                   :exception/expires-at-sequence 12
                   :exception/approvals
                   [{:approval/principal-root (root :approver-a)
                     :approval/key-id "exception-a" :approval/signature "signature-a"}
                    {:approval/principal-root (root :approver-b)
                     :approval/key-id "exception-b" :approval/signature "signature-b"}]}]
    (is (= "sha256:67124865c4efbef632319b3d1d79c69a68ddade349d29d17da9ebaaa5efce940"
           (resolution/disposition-root disposition)))
    (is (= "sha256:4193a31331165a27e9b2ebf16d5806dcf1056540cd7450d302296dfa22261bff"
           (resolution/disposition-manifest-root manifest)))
    (is (= "68e0c69233dd804cf02342c8b3ace838ded1655666730100b779fa364254b9e72c31dfac1ddf41202958e20cd5e2eca030cda65d80a91e9dc6363b6142bf7d0e"
           (:disposition/signature signed-disposition))
        "disposition Ed25519 signature matches independent Python vector")
    (is (= "139fae6b100efd07d73df5b6ed66d1eeabf75bbc468cad4242f1ed33c33009d2960d52a9bbd8dec15968333ccd5109b3d1efd0a007202803bd1fe92e0f94ef02"
           (:manifest/signature signed-manifest))
        "manifest Ed25519 signature matches independent Python vector")
    (is (= "sha256:69ae236a6e239190557eab182015a0f11fa46461585618ee83b0b03504858293"
           (resolution/accepted-risk-root exception)))
    (is (= (resolution/accepted-risk-root exception)
           (resolution/accepted-risk-root
            (assoc-in exception [:exception/approvals 0 :approval/signature]
                      "different-signature")))
        "approval signatures are excluded from the exception content root")
    (is (not= (resolution/accepted-risk-root exception)
              (resolution/accepted-risk-root
               (assoc-in exception [:exception/approvals 0 :approval/key-id]
                         "substituted-key")))
        "approval identities remain committed by the exception content root")))

(deftest verified-empty-source-prefix-is-not-assumed
  (let [target (root "target")
        genesis (root "genesis")
        policy (policy! target [(source-policy genesis 0 genesis (key-pair!))])
        result (resolution/verify-challenge-completeness
                {:policy policy :trusted-policy-root (:policy/root policy)
                 :histories {"challenge-register" []}})]
    (is (:valid? result))
    (is (= :complete-within-declared-universe
           (get-in result [:artifact :completeness/status])))
    (is (empty? (get-in result [:artifact :completeness/challenge-roots])))
    (is (false? (get-in result [:artifact :completeness/operational-authority?])))))

(deftest signed-included-entry-replays-to-frozen-cutoff
  (let [key (key-pair!)
        target (root "target")
        genesis (root "genesis")
        challenge (root "challenge")
        event (resolution/sign-intake-event
               {:source-id "challenge-register" :sequence 1 :previous-root genesis
                :target-root target :classification :included :challenge-root challenge
                :alias-root nil :reason-code nil :key-id "review-key"
                :private-key-path (:private-path key)})
        cutoff (resolution/intake-link-root "challenge-register" 1 genesis (:event/root event))
        policy (policy! target [(source-policy genesis 1 cutoff key)])
        result (resolution/verify-challenge-completeness
                {:policy policy :trusted-policy-root (:policy/root policy)
                 :histories {"challenge-register" [event]}})]
    (is (:valid? result))
    (is (= [challenge] (get-in result [:artifact :completeness/challenge-roots])))
    (is (= [(:event/root event)]
           (get-in result [:artifact :completeness/included-event-roots])))))

(deftest intake-key-revocation-applies-from-the-pinned-sequence
  (let [key (key-pair!)
        target (root "revocation-target")
        genesis (root "revocation-genesis")
        first-event (resolution/sign-intake-event
                     {:source-id "challenge-register" :sequence 1 :previous-root genesis
                      :target-root target :classification :included
                      :challenge-root (root "before-revocation")
                      :key-id "review-key" :private-key-path (:private-path key)})
        link-1 (resolution/intake-link-root "challenge-register" 1 genesis
                                            (:event/root first-event))
        revoked-event (resolution/sign-intake-event
                       {:source-id "challenge-register" :sequence 2 :previous-root link-1
                        :target-root target :classification :included
                        :challenge-root (root "after-revocation")
                        :key-id "review-key" :private-key-path (:private-path key)})
        cutoff (resolution/intake-link-root "challenge-register" 2 link-1
                                            (:event/root revoked-event))
        source (source-policy genesis 2 cutoff key)
        source (assoc-in source [:source/keys 0 :key/revoked-from-sequence] 2)
        policy (policy! target [source])
        result (resolution/verify-challenge-completeness
                {:policy policy :trusted-policy-root (:policy/root policy)
                 :histories {"challenge-register" [first-event revoked-event]}})]
    (is (false? (:valid? result)))
    (is (some #(re-find #"unauthorized-or-invalid-signature" (name %))
              (:errors result)))
    (is (not (contains? (:report result) :completeness/root)))))

(deftest missing-or-truncated-source-is-not-established
  (let [key (key-pair!)
        target (root "target")
        genesis (root "genesis")
        event (resolution/sign-intake-event
               {:source-id "challenge-register" :sequence 1 :previous-root genesis
                :target-root target :classification :included :challenge-root (root "challenge")
                :alias-root nil :reason-code nil :key-id "review-key"
                :private-key-path (:private-path key)})
        cutoff (resolution/intake-link-root "challenge-register" 1 genesis (:event/root event))
        policy (policy! target [(source-policy genesis 1 cutoff key)])
        missing (resolution/verify-challenge-completeness
                 {:policy policy :trusted-policy-root (:policy/root policy) :histories {}})
        truncated (resolution/verify-challenge-completeness
                   {:policy policy :trusted-policy-root (:policy/root policy)
                    :histories {"challenge-register" []}})]
    (is (false? (:valid? missing)))
    (is (some #(re-find #"missing-required-source-history" (name %)) (:errors missing)))
    (is (not (contains? (:report missing) :completeness/root)))
    (is (false? (:valid? truncated)))
    (is (some #(re-find #"cutoff-count-mismatch" (name %)) (:errors truncated)))))

(deftest omitted-in-scope-entry-or-substituted-signed-prefix-is-not-established
  (let [key (key-pair!)
        target (root "omission-target")
        genesis (root "omission-genesis")
        first-challenge (root "omission-challenge-first")
        second-challenge (root "omission-challenge-second")
        first-event (resolution/sign-intake-event
                     {:source-id "challenge-register" :sequence 1 :previous-root genesis
                      :target-root target :classification :included
                      :challenge-root first-challenge :alias-root nil :reason-code nil
                      :key-id "review-key" :private-key-path (:private-path key)})
        first-link (resolution/intake-link-root "challenge-register" 1 genesis
                                                (:event/root first-event))
        committed-second (resolution/sign-intake-event
                          {:source-id "challenge-register" :sequence 2 :previous-root first-link
                           :target-root target :classification :included
                           :challenge-root second-challenge :alias-root nil :reason-code nil
                           :key-id "review-key" :private-key-path (:private-path key)})
        conflicting-second (resolution/sign-intake-event
                            {:source-id "challenge-register" :sequence 2 :previous-root first-link
                             :target-root target :classification :included
                             :challenge-root (root "substituted-challenge-second")
                             :alias-root nil :reason-code nil :key-id "review-key"
                             :private-key-path (:private-path key)})
        cutoff (resolution/intake-link-root "challenge-register" 2 first-link
                                            (:event/root committed-second))
        policy (policy! target [(source-policy genesis 2 cutoff key)])
        inputs {:policy policy :trusted-policy-root (:policy/root policy)}
        omitted (resolution/verify-challenge-completeness
                 (assoc inputs :histories {"challenge-register" [first-event]}))
        substituted (resolution/verify-challenge-completeness
                     (assoc inputs :histories
                            {"challenge-register" [first-event conflicting-second]}))]
    (is (false? (:valid? omitted)))
    (is (some #(re-find #"cutoff-count-mismatch" (name %)) (:errors omitted)))
    (is (not (contains? (:report omitted) :completeness/root)))
    (is (false? (:valid? substituted)))
    (is (some #(re-find #"cutoff-root-mismatch" (name %)) (:errors substituted)))
    (is (not (contains? (:report substituted) :completeness/root)))))

(deftest duplicate-alias-does-not-collapse-a-distinct-in-scope-challenge
  (let [key (key-pair!)
        target (root "distinct-challenges-target")
        genesis (root "distinct-challenges-genesis")
        challenge-a (root "distinct-challenge-a")
        challenge-b (root "distinct-challenge-b")
        event-a (resolution/sign-intake-event
                 {:source-id "challenge-register" :sequence 1 :previous-root genesis
                  :target-root target :classification :included :challenge-root challenge-a
                  :alias-root nil :reason-code nil :key-id "review-key"
                  :private-key-path (:private-path key)})
        link-a (resolution/intake-link-root "challenge-register" 1 genesis
                                            (:event/root event-a))
        event-b (resolution/sign-intake-event
                 {:source-id "challenge-register" :sequence 2 :previous-root link-a
                  :target-root target :classification :included :challenge-root challenge-b
                  :alias-root nil :reason-code nil :key-id "review-key"
                  :private-key-path (:private-path key)})
        link-b (resolution/intake-link-root "challenge-register" 2 link-a
                                            (:event/root event-b))
        duplicate (resolution/sign-intake-event
                   {:source-id "challenge-register" :sequence 3 :previous-root link-b
                    :target-root target :classification :duplicate :challenge-root challenge-a
                    :alias-root challenge-a :reason-code :intake/duplicate
                    :key-id "review-key" :private-key-path (:private-path key)})
        cutoff (resolution/intake-link-root "challenge-register" 3 link-b
                                            (:event/root duplicate))
        policy (policy! target [(source-policy genesis 3 cutoff key)])
        result (resolution/verify-challenge-completeness
                {:policy policy :trusted-policy-root (:policy/root policy)
                 :histories {"challenge-register" [event-a event-b duplicate]}})]
    (is (:valid? result) (pr-str (:errors result)))
    (is (= (vec (sort [challenge-a challenge-b]))
           (get-in result [:artifact :completeness/challenge-roots])))
    (is (= [challenge-a]
           (get-in result [:artifact :completeness/duplicate-challenge-roots])))))

(deftest malformed-history-container-fails-closed
  (let [target (root "malformed-target")
        genesis (root "malformed-genesis")
        policy (policy! target [(source-policy genesis 0 genesis (key-pair!))])
        result (resolution/verify-challenge-completeness
                {:policy policy :trusted-policy-root (:policy/root policy)
                 :histories [:not-a-source-map]})]
    (is (false? (:valid? result)))
    (is (some #{:invalid-source-history-map} (:errors result)))
    (is (= :not-established (get-in result [:report :completeness/status])))
    (is (not (contains? (:report result) :completeness/root)))))

(deftest rejects-untrusted-policy-and-undeclared-or-invalid-source-history
  (let [key (key-pair!)
        target (root "target")
        genesis (root "genesis")
        event (resolution/sign-intake-event
               {:source-id "challenge-register" :sequence 1 :previous-root genesis
                :target-root target :classification :included :challenge-root (root "challenge")
                :alias-root nil :reason-code nil :key-id "review-key"
                :private-key-path (:private-path key)})
        competing-branch (resolution/sign-intake-event
                          {:source-id "challenge-register" :sequence 1 :previous-root genesis
                           :target-root target :classification :included
                           :challenge-root (root "competing-branch-challenge")
                           :alias-root nil :reason-code nil :key-id "review-key"
                           :private-key-path (:private-path key)})
        cutoff (resolution/intake-link-root "challenge-register" 1 genesis (:event/root event))
        policy (policy! target [(source-policy genesis 1 cutoff key)])
        untrusted (resolution/verify-challenge-completeness
                   {:policy policy :trusted-policy-root (root "wrong-policy")
                    :histories {"challenge-register" [event]}})
        extra (resolution/verify-challenge-completeness
               {:policy policy :trusted-policy-root (:policy/root policy)
                :histories {"challenge-register" [event] "unlisted" []}})
        tampered (resolution/verify-challenge-completeness
                  {:policy policy :trusted-policy-root (:policy/root policy)
                   :histories {"challenge-register" [(assoc event :event/target-root (root "other"))]}})
        branch-supplied (resolution/verify-challenge-completeness
                         {:policy policy :trusted-policy-root (:policy/root policy)
                          :histories {"challenge-register" [event competing-branch]}})]
    (is (some #{:untrusted-policy-root} (:errors untrusted)))
    (is (some #{:undeclared-source-history} (:errors extra)))
    (is (false? (:valid? tampered)))
    (is (some #(re-find #"cutoff-root-mismatch|out-of-scope-entry-not-excluded|event-root-mismatch"
                        (name %))
              (:errors tampered)))
    (is (false? (:valid? branch-supplied))
        "a supplied competing same-sequence branch must not be merged into the prefix")
    (is (not (contains? (:report branch-supplied) :completeness/root)))))

(deftest rejects-invalid-exclusion-and-duplicate-aliases
  (testing "an in-scope rejected or quarantined item cannot omit its challenge identity"
    (doseq [[classification reason] [[:excluded :intake/rejected]
                                     [:quarantined :intake/quarantined]]]
      (let [key (key-pair!)
            target (root (str "missing-root-target-" (name classification)))
            genesis (root (str "missing-root-genesis-" (name classification)))
            event (resolution/sign-intake-event
                   {:source-id "challenge-register" :sequence 1 :previous-root genesis
                    :target-root target :classification classification
                    :challenge-root nil :reason-code reason :key-id "review-key"
                    :private-key-path (:private-path key)})
            cutoff (resolution/intake-link-root "challenge-register" 1 genesis
                                                (:event/root event))
            policy (policy! target [(source-policy genesis 1 cutoff key)])
            result (resolution/verify-challenge-completeness
                    {:policy policy :trusted-policy-root (:policy/root policy)
                     :histories {"challenge-register" [event]}})]
        (is (false? (:valid? result)))
        (is (some #{:challenge-register-missing-challenge-root}
                  (:errors result))))))
  (testing "foreign entries cannot be silently treated as admitted"
    (let [key (key-pair!)
          target (root "target")
          genesis (root "genesis")
          event (resolution/sign-intake-event
                 {:source-id "challenge-register" :sequence 1 :previous-root genesis
                  :target-root (root "foreign") :classification :included
                  :challenge-root (root "foreign-challenge") :alias-root nil
                  :reason-code nil :key-id "review-key" :private-key-path (:private-path key)})
          cutoff (resolution/intake-link-root "challenge-register" 1 genesis (:event/root event))
          policy (policy! target [(source-policy genesis 1 cutoff key)])
          result (resolution/verify-challenge-completeness
                  {:policy policy :trusted-policy-root (:policy/root policy)
                   :histories {"challenge-register" [event]}})]
      (is (false? (:valid? result)))
      (is (some #(re-find #"out-of-scope-entry-not-excluded" (name %)) (:errors result)))))
  (testing "a duplicate must alias a previously included canonical challenge"
    (let [key (key-pair!)
          target (root "target")
          genesis (root "genesis")
          challenge (root "challenge")
          event (resolution/sign-intake-event
                 {:source-id "challenge-register" :sequence 1 :previous-root genesis
                  :target-root target :classification :duplicate :challenge-root challenge
                  :alias-root challenge :reason-code :challenge/duplicate
                  :key-id "review-key" :private-key-path (:private-path key)})
          cutoff (resolution/intake-link-root "challenge-register" 1 genesis (:event/root event))
          policy (policy! target [(source-policy genesis 1 cutoff key)])
          result (resolution/verify-challenge-completeness
                  {:policy policy :trusted-policy-root (:policy/root policy)
                   :histories {"challenge-register" [event]}})]
      (is (false? (:valid? result)))
      (is (= [:duplicate-alias-not-included] (:errors result))))))

(deftest preserves-rejected-quarantined-and-duplicate-roots
  (let [key (key-pair!)
        target (root "target")
        genesis (root "genesis")
        accepted-root (root "accepted")
        rejected-root (root "rejected")
        quarantined-root (root "quarantined")
        accepted (resolution/sign-intake-event
                  {:source-id "challenge-register" :sequence 1 :previous-root genesis
                   :target-root target :classification :included :challenge-root accepted-root
                   :alias-root nil :reason-code nil :key-id "review-key"
                   :private-key-path (:private-path key)})
        link-1 (resolution/intake-link-root "challenge-register" 1 genesis (:event/root accepted))
        rejected (resolution/sign-intake-event
                  {:source-id "challenge-register" :sequence 2 :previous-root link-1
                   :target-root target :classification :excluded :challenge-root rejected-root
                   :alias-root nil :reason-code :intake/rejected :key-id "review-key"
                   :private-key-path (:private-path key)})
        link-2 (resolution/intake-link-root "challenge-register" 2 link-1 (:event/root rejected))
        quarantined (resolution/sign-intake-event
                     {:source-id "challenge-register" :sequence 3 :previous-root link-2
                      :target-root target :classification :quarantined
                      :challenge-root quarantined-root :alias-root nil
                      :reason-code :intake/quarantined :key-id "review-key"
                      :private-key-path (:private-path key)})
        link-3 (resolution/intake-link-root "challenge-register" 3 link-2 (:event/root quarantined))
        duplicate (resolution/sign-intake-event
                   {:source-id "challenge-register" :sequence 4 :previous-root link-3
                    :target-root target :classification :duplicate :challenge-root accepted-root
                    :alias-root accepted-root :reason-code :intake/duplicate
                    :key-id "review-key" :private-key-path (:private-path key)})
        cutoff (resolution/intake-link-root "challenge-register" 4 link-3 (:event/root duplicate))
        policy (policy! target [(source-policy genesis 4 cutoff key)])
        result (resolution/verify-challenge-completeness
                {:policy policy :trusted-policy-root (:policy/root policy)
                 :histories {"challenge-register" [accepted rejected quarantined duplicate]}})
        artifact (:artifact result)]
    (is (:valid? result))
    (is (= [accepted-root] (:completeness/challenge-roots artifact)))
    (is (= [rejected-root] (:completeness/rejected-challenge-roots artifact)))
    (is (= [quarantined-root] (:completeness/quarantined-challenge-roots artifact)))
    (is (= [accepted-root] (:completeness/duplicate-challenge-roots artifact)))
    (is (= [{:event/root (:event/root rejected)
             :event/challenge-root rejected-root
             :event/reason-code :intake/rejected}]
           (:completeness/excluded artifact)))
    (is (= [{:event/root (:event/root duplicate) :event/alias-root accepted-root}]
           (:completeness/duplicates artifact)))))

(deftest mixed-intake-classifications-match-independent-python-completeness-root
  (let [private-key-path "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.key"
        public-key-content
        (slurp "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub")
        target (root "independent-intake-target")
        genesis (root "independent-intake-genesis")
        challenge (root "independent-intake-challenge")
        rejected-root (root "independent-rejected")
        quarantined-root (root "independent-quarantined")
        key-id "researcher-key-a"
        source-id "independent-register"
        included (resolution/sign-intake-event
                  {:source-id source-id :sequence 1 :previous-root genesis
                   :target-root target :classification :included
                   :challenge-root challenge :alias-root nil :reason-code nil
                   :key-id key-id :private-key-path private-key-path})
        link-1 (resolution/intake-link-root source-id 1 genesis (:event/root included))
        rejected (resolution/sign-intake-event
                  {:source-id source-id :sequence 2 :previous-root link-1
                   :target-root target :classification :excluded
                   :challenge-root rejected-root :alias-root nil
                   :reason-code :intake/rejected :key-id key-id
                   :private-key-path private-key-path})
        link-2 (resolution/intake-link-root source-id 2 link-1 (:event/root rejected))
        quarantined (resolution/sign-intake-event
                     {:source-id source-id :sequence 3 :previous-root link-2
                      :target-root target :classification :quarantined
                      :challenge-root quarantined-root :alias-root nil
                      :reason-code :intake/quarantined :key-id key-id
                      :private-key-path private-key-path})
        link-3 (resolution/intake-link-root source-id 3 link-2
                                            (:event/root quarantined))
        duplicate (resolution/sign-intake-event
                   {:source-id source-id :sequence 4 :previous-root link-3
                    :target-root target :classification :duplicate
                    :challenge-root challenge :alias-root challenge
                    :reason-code :intake/duplicate :key-id key-id
                    :private-key-path private-key-path})
        cutoff (resolution/intake-link-root source-id 4 link-3 (:event/root duplicate))
        source {:source/id source-id
                :source/genesis-root genesis
                :source/cutoff-sequence 4
                :source/cutoff-root cutoff
                :source/scope-rule :exact-target-root
                :source/keys [{:key/id key-id
                               :key/principal-root (root "researcher-principal-a")
                               :key/public-key-content public-key-content
                               :key/valid-from-sequence 0
                               :key/revoked-from-sequence nil}]}
        policy (resolution/build-policy
                {:target-root target :method-root (root "independent-method")
                 :intake-sources [source]
                 :disposition-authority-root (root "disposition-authority")
                 :exception-authority-root (root "exception-authority")
                 :ratification-policy-root (root "ratification-policy")})
        result (resolution/verify-challenge-completeness
                {:policy policy :trusted-policy-root (:policy/root policy)
                 :histories {source-id [included rejected quarantined duplicate]}})
        artifact (:artifact result)]
    (is (:valid? result) (pr-str (:errors result)))
    (is (= [challenge] (:completeness/challenge-roots artifact)))
    (is (= [rejected-root] (:completeness/rejected-challenge-roots artifact)))
    (is (= [quarantined-root] (:completeness/quarantined-challenge-roots artifact)))
    (is (= [challenge] (:completeness/duplicate-challenge-roots artifact)))
    (is (= [{:event/root (:event/root rejected)
             :event/challenge-root rejected-root
             :event/reason-code :intake/rejected}]
           (:completeness/excluded artifact)))
    (is (= [{:event/root (:event/root quarantined)
             :event/challenge-root quarantined-root
             :event/reason-code :intake/quarantined}]
           (:completeness/quarantined artifact)))
    (is (= [{:event/root (:event/root duplicate) :event/alias-root challenge}]
           (:completeness/duplicates artifact)))
    (is (= "sha256:68c4c7211031ad670cbdc7dfe40a08a21b0dcb0eecf33e24173ebf35a1e7100a"
           (:completeness/root artifact)))))

(deftest verifies-signed-disposition-coverage-and-history
  (let [key {:private-path "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.key"
             :public (slurp "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub")}
        target (root "target")
        genesis (root "genesis")
        challenge (root "challenge")
        intake-event (resolution/sign-intake-event
                      {:source-id "challenge-register" :sequence 1 :previous-root genesis
                       :target-root target :classification :included
                       :challenge-root challenge :alias-root nil :reason-code nil
                       :key-id "review-key" :private-key-path (:private-path key)})
        cutoff (resolution/intake-link-root "challenge-register" 1 genesis
                                            (:event/root intake-event))
        reviewer (root "reviewer")
        authorities (resolution/build-authority-set
                     [{:authority/principal-root reviewer
                       :authority/key-id "reviewer-key"
                       :authority/role :disposition-reviewer
                       :authority/allowed-dispositions [:dismissed :withdrawn]
                       :authority/challenge-roots []
                       :authority/public-key-content (:public key)
                       :authority/valid-from-sequence 0
                       :authority/revoked-from-sequence nil}])
        policy (policy-with-authority!
                target [(source-policy genesis 1 cutoff key)]
                (:authority/root authorities))
        completeness-inputs {:policy policy :trusted-policy-root (:policy/root policy)
                             :histories {"challenge-register" [intake-event]}}
        completeness-result (resolution/verify-challenge-completeness completeness-inputs)
        completeness (:artifact completeness-result)
        first-disposition
        (resolution/sign-disposition
         {:policy-root (:policy/root policy) :authority-root (:authority/root authorities)
          :target-root target :completeness-root (:completeness/root completeness)
          :challenge-root challenge :status :dismissed :reason-code :review/not-supported
          :sequence 1
          :explanation-root (root "dismissal-explanation")
          :evidence-roots [(root "rebuttal-evidence")]
          :authority-role :disposition-reviewer :principal-root reviewer
          :key-id "reviewer-key" :predecessor-root nil
          :superseded-by-challenge-root nil :duplicate-of-challenge-root nil
          :private-key-path (:private-path key)})
        successor
        (resolution/sign-disposition
         {:policy-root (:policy/root policy) :authority-root (:authority/root authorities)
          :target-root target :completeness-root (:completeness/root completeness)
          :challenge-root challenge :status :dismissed :reason-code :review/reaffirmed
          :sequence 2
          :explanation-root (root "reaffirmation-explanation")
          :evidence-roots [(root "reaffirmed-evidence")]
          :authority-role :disposition-reviewer :principal-root reviewer
          :key-id "reviewer-key" :predecessor-root (:disposition/root first-disposition)
          :superseded-by-challenge-root nil :duplicate-of-challenge-root nil
          :private-key-path (:private-path key)})
        resolved-label
        (resolution/sign-disposition
         {:policy-root (:policy/root policy) :authority-root (:authority/root authorities)
          :target-root target :completeness-root (:completeness/root completeness)
          :challenge-root challenge :status :resolved :reason-code :review/resolved
          :sequence 2
          :explanation-root (root "unsupported-resolved-label")
          :evidence-roots [(root "unsupported-resolved-evidence")]
          :authority-role :disposition-reviewer :principal-root reviewer
          :key-id "reviewer-key" :predecessor-root (:disposition/root first-disposition)
          :superseded-by-challenge-root nil :duplicate-of-challenge-root nil
          :private-key-path (:private-path key)})
        manifest (resolution/sign-disposition-manifest
                  {:policy-root (:policy/root policy) :target-root target
                   :authority-root (:authority/root authorities)
                   :completeness-root (:completeness/root completeness)
                   :cutoff-label "review-round-1-final"
                   :disposition-roots [(:disposition/root first-disposition)
                                       (:disposition/root successor)]
                   :principal-root reviewer :key-id "reviewer-key"
                   :private-key-path (:private-path key)})
        manifest-terms {:policy-root (:policy/root policy)
                        :authority-root (:authority/root authorities)
                        :target-root target
                        :completeness-root (:completeness/root completeness)
                        :cutoff-label "review-round-boundary"
                        :cutoff-sequence 2
                        :disposition-roots [(:disposition/root first-disposition)
                                            (:disposition/root successor)]
                        :principal-root reviewer :key-id "reviewer-key"
                        :private-key-path (:private-path key)}
        sign-manifest-with (fn [changes]
                             (resolution/sign-disposition-manifest
                              (merge manifest-terms changes)))
        foreign-policy-manifest (sign-manifest-with {:policy-root (root "foreign-policy")})
        foreign-authority-manifest
        (sign-manifest-with {:authority-root (root "foreign-authority")})
        foreign-target-manifest (sign-manifest-with {:target-root (root "foreign-target")})
        foreign-completeness-manifest
        (sign-manifest-with {:completeness-root (root "foreign-completeness")})
        reversed-manifest (resolution/sign-disposition-manifest
                           {:policy-root (:policy/root policy) :target-root target
                            :authority-root (:authority/root authorities)
                            :completeness-root (:completeness/root completeness)
                            :cutoff-label "review-round-1-reversed"
                            :cutoff-sequence 2
                            :disposition-roots [(:disposition/root successor)
                                                (:disposition/root first-disposition)]
                            :principal-root reviewer :key-id "reviewer-key"
                            :private-key-path (:private-path key)})
        wrong-cutoff-manifest (resolution/sign-disposition-manifest
                               {:policy-root (:policy/root policy) :target-root target
                                :authority-root (:authority/root authorities)
                                :completeness-root (:completeness/root completeness)
                                :cutoff-label "review-round-wrong-cutoff"
                                :cutoff-sequence 1
                                :disposition-roots [(:disposition/root first-disposition)
                                                    (:disposition/root successor)]
                                :principal-root reviewer :key-id "reviewer-key"
                                :private-key-path (:private-path key)})
        extra-root-manifest (resolution/sign-disposition-manifest
                             {:policy-root (:policy/root policy) :target-root target
                              :authority-root (:authority/root authorities)
                              :completeness-root (:completeness/root completeness)
                              :cutoff-label "review-round-extra-root"
                              :cutoff-sequence 2
                              :disposition-roots [(:disposition/root first-disposition)
                                                  (:disposition/root successor)
                                                  (root "omitted-disposition")]
                              :principal-root reviewer :key-id "reviewer-key"
                              :private-key-path (:private-path key)})
        tampered-signature-manifest
        (assoc manifest :manifest/signature (apply str (repeat 128 "0")))
        resolved-manifest (resolution/sign-disposition-manifest
                           {:policy-root (:policy/root policy) :target-root target
                            :authority-root (:authority/root authorities)
                            :completeness-root (:completeness/root completeness)
                            :cutoff-label "review-round-resolved-label"
                            :disposition-roots [(:disposition/root first-disposition)
                                                (:disposition/root resolved-label)]
                            :principal-root reviewer :key-id "reviewer-key"
                            :private-key-path (:private-path key)})
        input {:policy policy :trusted-policy-root (:policy/root policy)
               :completeness completeness :completeness-inputs completeness-inputs
               :authority-set authorities :trusted-authority-root (:authority/root authorities)
               :dispositions [first-disposition successor] :manifest manifest
               :trusted-manifest-root (:manifest/root manifest)}
        verified (resolution/verify-disposition-set input)
        resolved-closure
        (resolution/derive-historical-closure-report
         {:policy policy :trusted-policy-root (:policy/root policy)
          :completeness completeness :completeness-inputs completeness-inputs
          :authority-set authorities :trusted-authority-root (:authority/root authorities)
          :dispositions [first-disposition resolved-label]
          :manifest resolved-manifest
          :trusted-manifest-root (:manifest/root resolved-manifest)})
        resolved-closure-verification
        (resolution/verify-historical-closure-report
         (:report resolved-closure)
         {:policy policy :trusted-policy-root (:policy/root policy)
          :completeness completeness :completeness-inputs completeness-inputs
          :authority-set authorities :trusted-authority-root (:authority/root authorities)
          :dispositions [first-disposition resolved-label]
          :manifest resolved-manifest
          :trusted-manifest-root (:manifest/root resolved-manifest)})
        missing-manifest (resolution/sign-disposition-manifest
                          {:policy-root (:policy/root policy) :target-root target
                           :authority-root (:authority/root authorities)
                           :completeness-root (:completeness/root completeness)
                           :cutoff-label "review-round-1-final" :disposition-roots []
                           :principal-root reviewer :key-id "reviewer-key"
                           :private-key-path (:private-path key)})
        fork (resolution/sign-disposition
              {:policy-root (:policy/root policy) :authority-root (:authority/root authorities)
               :target-root target :completeness-root (:completeness/root completeness)
               :challenge-root challenge :status :dismissed :reason-code :review/fork
               :sequence 3
               :explanation-root (root "fork-explanation")
               :evidence-roots [(root "fork-evidence")]
               :authority-role :disposition-reviewer :principal-root reviewer
               :key-id "reviewer-key" :predecessor-root (:disposition/root first-disposition)
               :superseded-by-challenge-root nil :duplicate-of-challenge-root nil
               :private-key-path (:private-path key)})
        gap (resolution/sign-disposition
             {:policy-root (:policy/root policy) :authority-root (:authority/root authorities)
              :target-root target :completeness-root (:completeness/root completeness)
              :challenge-root challenge :status :dismissed :reason-code :review/sequence-gap
              :sequence 4 :explanation-root (root "gap-explanation")
              :evidence-roots [(root "gap-evidence")]
              :authority-role :disposition-reviewer :principal-root reviewer
              :key-id "reviewer-key" :predecessor-root (:disposition/root first-disposition)
              :superseded-by-challenge-root nil :duplicate-of-challenge-root nil
              :private-key-path (:private-path key)})
        gap-manifest (resolution/sign-disposition-manifest
                      {:policy-root (:policy/root policy) :authority-root (:authority/root authorities)
                       :target-root target :completeness-root (:completeness/root completeness)
                       :cutoff-label "review-round-1-with-gap"
                       :disposition-roots [(:disposition/root first-disposition)
                                           (:disposition/root gap)]
                       :principal-root reviewer :key-id "reviewer-key"
                       :private-key-path (:private-path key)})
        future-predecessor
        (resolution/sign-disposition
         {:policy-root (:policy/root policy) :authority-root (:authority/root authorities)
          :target-root target :completeness-root (:completeness/root completeness)
          :challenge-root challenge :status :dismissed :reason-code :review/future-predecessor
          :sequence 2 :explanation-root (root "future-predecessor-explanation")
          :evidence-roots [(root "future-predecessor-evidence")]
          :authority-role :disposition-reviewer :principal-root reviewer
          :key-id "reviewer-key" :predecessor-root nil
          :superseded-by-challenge-root nil :duplicate-of-challenge-root nil
          :private-key-path (:private-path key)})
        backward-successor
        (resolution/sign-disposition
         {:policy-root (:policy/root policy) :authority-root (:authority/root authorities)
          :target-root target :completeness-root (:completeness/root completeness)
          :challenge-root challenge :status :dismissed :reason-code :review/backward-successor
          :sequence 1 :explanation-root (root "backward-successor-explanation")
          :evidence-roots [(root "backward-successor-evidence")]
          :authority-role :disposition-reviewer :principal-root reviewer
          :key-id "reviewer-key"
          :predecessor-root (:disposition/root future-predecessor)
          :superseded-by-challenge-root nil :duplicate-of-challenge-root nil
          :private-key-path (:private-path key)})
        backward-manifest
        (resolution/sign-disposition-manifest
         {:policy-root (:policy/root policy) :target-root target
          :authority-root (:authority/root authorities)
          :completeness-root (:completeness/root completeness)
          :cutoff-label "review-round-backward-lineage"
          :disposition-roots [(:disposition/root backward-successor)
                              (:disposition/root future-predecessor)]
          :principal-root reviewer :key-id "reviewer-key"
          :private-key-path (:private-path key)})
        fork-manifest (resolution/sign-disposition-manifest
                       {:policy-root (:policy/root policy) :target-root target
                        :authority-root (:authority/root authorities)
                        :completeness-root (:completeness/root completeness)
                        :cutoff-label "review-round-1-forked"
                        :disposition-roots (map :disposition/root
                                                [first-disposition successor fork])
                        :principal-root reviewer :key-id "reviewer-key"
                        :private-key-path (:private-path key)})
        withdrawn (resolution/sign-disposition
                   {:policy-root (:policy/root policy) :authority-root (:authority/root authorities)
                    :target-root target :completeness-root (:completeness/root completeness)
                    :challenge-root challenge :status :withdrawn
                    :sequence 1
                    :reason-code :review/claimant-withdrew
                    :explanation-root (root "withdrawal-explanation")
                    :evidence-roots [] :authority-role :disposition-reviewer
                    :principal-root reviewer :key-id "reviewer-key" :predecessor-root nil
                    :superseded-by-challenge-root nil :duplicate-of-challenge-root nil
                    :private-key-path (:private-path key)})
        withdrawal-manifest (resolution/sign-disposition-manifest
                             {:policy-root (:policy/root policy) :target-root target
                              :authority-root (:authority/root authorities)
                              :completeness-root (:completeness/root completeness)
                              :cutoff-label "review-round-withdrawal"
                              :disposition-roots [(:disposition/root withdrawn)]
                              :principal-root reviewer :key-id "reviewer-key"
                              :private-key-path (:private-path key)})]
    (is (:valid? completeness-result))
    (is (:valid? verified))
    (is (= (:disposition/root successor)
           (get-in verified [:artifact :verification/effective-dispositions challenge])))
    (is (some #{:untrusted-disposition-manifest-root}
              (:errors (resolution/verify-disposition-set
                        (assoc input :trusted-manifest-root (root "substituted-manifest"))))))
    (doseq [[altered-manifest error]
            [[foreign-policy-manifest :manifest-policy-mismatch]
             [foreign-authority-manifest :manifest-authority-root-mismatch]
             [foreign-target-manifest :manifest-target-mismatch]
             [foreign-completeness-manifest :manifest-completeness-mismatch]]]
      (is (some #{error}
                (:errors (resolution/verify-disposition-set
                          (assoc input :manifest altered-manifest
                                 :trusted-manifest-root
                                 (:manifest/root altered-manifest)))))))
    (is (some #{:manifest-disposition-order-mismatch}
              (:errors (resolution/verify-disposition-set
                        (assoc input :manifest reversed-manifest
                               :trusted-manifest-root (:manifest/root reversed-manifest))))))
    (is (some #{:disposition-cutoff-sequence-mismatch}
              (:errors (resolution/verify-disposition-set
                        (assoc input :manifest wrong-cutoff-manifest
                               :trusted-manifest-root
                               (:manifest/root wrong-cutoff-manifest))))))
    (is (some #{:manifest-disposition-set-mismatch}
              (:errors (resolution/verify-disposition-set
                        (assoc input :manifest extra-root-manifest
                               :trusted-manifest-root (:manifest/root extra-root-manifest))))))
    (is (some #{:invalid-disposition-manifest-signature}
              (:errors (resolution/verify-disposition-set
                        (assoc input :manifest tampered-signature-manifest))))
        "a cutoff signer cannot be replaced by a producer-supplied signature")
    (is (some #{:invalid-disposition-status}
              (:errors (resolution/verify-disposition-set
                        (assoc input :dispositions [first-disposition resolved-label]))))
        "a signed :resolved label is not a valid disposition or closure proof")
    (is (= :blocked (:status resolved-closure)))
    (is (:valid? resolved-closure-verification)
        "independent replay must reproduce the blocked :resolved report")
    (is (= "sha256:f2049a884936c3c705fcc1c1c5b05c80913eed668084ed9887fb1c385958e735"
           (get-in resolved-closure [:report :report/root])))
    (is (some #{:invalid-disposition-status}
              (get-in resolved-closure [:report :closure/blockers]))
        "even when the manifest signs it, :resolved cannot satisfy a closure gate")
    (is (some #{:disposition-not-permitted-for-signer}
              (get-in resolved-closure [:report :closure/blockers]))
        "a signature does not grant the signer permission to issue :resolved")
    (is (nil? (get-in resolved-closure [:report :closure/disposition-manifest-root]))
        "an invalid disposition set cannot bind its manifest into the report")
    (is (nil? (get-in resolved-closure [:report :closure/root])))
    (is (= [:disposition-coverage-mismatch]
           (:errors (resolution/verify-disposition-set
                     (assoc input :dispositions [] :manifest missing-manifest
                            :trusted-manifest-root (:manifest/root missing-manifest))))))
    (is (not (:valid? (resolution/verify-disposition-set
                       (assoc input :trusted-policy-root (root "wrong-policy"))))))
    (is (some #{:disposition-policy-mismatch}
              (:errors (resolution/verify-disposition-set
                        (assoc input
                               :dispositions [(assoc first-disposition
                                                     :disposition/policy-root (root "substituted-policy"))
                                              successor])))))
    (is (some #{:disposition-target-mismatch}
              (:errors (resolution/verify-disposition-set
                        (assoc input
                               :dispositions [(assoc first-disposition
                                                     :disposition/target-root
                                                     (root "foreign-round-target"))
                                              successor])))))
    (is (some #{:disposition-completeness-mismatch}
              (:errors (resolution/verify-disposition-set
                        (assoc input
                               :dispositions [(assoc first-disposition
                                                     :disposition/completeness-root
                                                     (root "foreign-completeness"))
                                              successor])))))
    (is (some #{:disposition-authority-root-mismatch}
              (:errors (resolution/verify-disposition-set
                        (assoc input
                               :dispositions [(assoc first-disposition
                                                     :disposition/authority-root
                                                     (root "foreign-authority"))
                                              successor])))))
    (is (some #{:disposition-sequence-gap-or-duplicate}
              (:errors (resolution/verify-disposition-set
                        (assoc input :dispositions [first-disposition gap]
                               :manifest gap-manifest
                               :trusted-manifest-root (:manifest/root gap-manifest))))))
    (is (some #{:nonmonotonic-disposition-successor-sequence}
              (:errors (resolution/verify-disposition-set
                        (assoc input
                               :dispositions [backward-successor future-predecessor]
                               :manifest backward-manifest
                               :trusted-manifest-root
                               (:manifest/root backward-manifest)))))
        "a disposition successor cannot precede the record it references")
    (is (= [:invalid-disposition-successor-lineage]
           (:errors (resolution/verify-disposition-set
                     (assoc input :dispositions [first-disposition successor fork]
                            :manifest fork-manifest
                            :trusted-manifest-root (:manifest/root fork-manifest))))))
    (is (some #{:missing-disposition-evidence}
              (:errors (resolution/verify-disposition-set
                        (assoc input
                               :dispositions [(assoc first-disposition
                                                     :disposition/evidence-roots [])
                                              successor]))))
        "a reviewer dismissal cannot pass its evidence gate with an empty evidence set")
    (is (some #{:withdrawal-not-authorized-by-challenger}
              (:errors (resolution/verify-disposition-set
                        (assoc input :dispositions [withdrawn] :manifest withdrawal-manifest
                               :trusted-manifest-root (:manifest/root withdrawal-manifest))))))))

(deftest upheld-inconclusive-and-duplicate-dispositions-verify-as-distinct-outcomes
  (let [intake-key (key-pair!)
        review-key (key-pair!)
        target (root "category-target")
        genesis (root "category-genesis")
        challenges [(root "category-upheld")
                    (root "category-inconclusive")
                    (root "category-duplicate")]
        [events final-link]
        (reduce (fn [[events previous] [index challenge]]
                  (let [sequence (inc index)
                        event (resolution/sign-intake-event
                               {:source-id "challenge-register" :sequence sequence
                                :previous-root previous :target-root target
                                :classification :included :challenge-root challenge
                                :alias-root nil :reason-code nil :key-id "review-key"
                                :private-key-path (:private-path intake-key)})
                        link (resolution/intake-link-root "challenge-register" sequence
                                                          previous (:event/root event))]
                    [(conj events event) link]))
                [[] genesis] (map-indexed vector challenges))
        cutoff final-link
        reviewer (root "category-reviewer")
        authorities (resolution/build-authority-set
                     [{:authority/principal-root reviewer
                       :authority/key-id "reviewer-key"
                       :authority/role :disposition-reviewer
                       :authority/allowed-dispositions
                       [:duplicate :dismissed :inconclusive :upheld]
                       :authority/challenge-roots []
                       :authority/public-key-content (:public review-key)
                       :authority/valid-from-sequence 0
                       :authority/revoked-from-sequence nil}])
        policy (policy-with-authority!
                target [(source-policy genesis 3 cutoff intake-key)]
                (:authority/root authorities))
        completeness-inputs {:policy policy :trusted-policy-root (:policy/root policy)
                             :histories {"challenge-register" events}}
        completeness-result (resolution/verify-challenge-completeness completeness-inputs)
        completeness (:artifact completeness-result)
        specs [[:upheld :review/upheld :category-upheld-evidence nil]
               [:inconclusive :review/inconclusive :category-inconclusive-evidence nil]
               [:duplicate :review/duplicate :category-duplicate-evidence (first challenges)]]
        dispositions
        (mapv (fn [index [status reason evidence-label duplicate-of]]
                (resolution/sign-disposition
                 {:policy-root (:policy/root policy)
                  :authority-root (:authority/root authorities)
                  :target-root target :completeness-root (:completeness/root completeness)
                  :challenge-root (nth challenges index) :status status
                  :reason-code reason :sequence (inc index)
                  :explanation-root (root ["category-explanation" status])
                  :evidence-roots [(root evidence-label)]
                  :accepted-scope-root nil :residual-scope-root nil
                  :authority-role :disposition-reviewer :principal-root reviewer
                  :key-id "reviewer-key" :predecessor-root nil
                  :superseded-by-challenge-root nil :duplicate-of-challenge-root duplicate-of
                  :private-key-path (:private-path review-key)}))
              (range) specs)
        manifest (resolution/sign-disposition-manifest
                  {:policy-root (:policy/root policy) :target-root target
                   :authority-root (:authority/root authorities)
                   :completeness-root (:completeness/root completeness)
                   :cutoff-label "category-vector" :cutoff-sequence 3
                   :disposition-roots (mapv :disposition/root dispositions)
                   :principal-root reviewer :key-id "reviewer-key"
                   :private-key-path (:private-path review-key)})
        verification-input {:policy policy :trusted-policy-root (:policy/root policy)
                            :completeness completeness :completeness-inputs completeness-inputs
                            :authority-set authorities
                            :trusted-authority-root (:authority/root authorities)
                            :dispositions dispositions :manifest manifest
                            :trusted-manifest-root (:manifest/root manifest)}
        result (resolution/verify-disposition-set verification-input)]
    (is (= 3 (count events)))
    (is (:valid? completeness-result) (pr-str (:errors completeness-result)))
    (is (:valid? result) (pr-str (:errors result)))
    (is (= (set challenges)
           (set (keys (get-in result [:artifact :verification/effective-dispositions])))))
    (doseq [disposition dispositions]
      (is (some #{:missing-disposition-evidence}
                (:errors
                 (resolution/verify-disposition-set
                  (assoc verification-input :dispositions
                         (mapv (fn [candidate]
                                 (if (= (:disposition/root candidate)
                                        (:disposition/root disposition))
                                   (assoc candidate :disposition/evidence-roots [])
                                   candidate))
                               dispositions)))))
          (str (:disposition/status disposition)
               " requires evidence even when the root/signature is changed")))
    (is (every? #{:upheld :inconclusive :duplicate}
                (map (fn [[_ disposition-root]]
                       (:disposition/status
                        (some #(when (= disposition-root (:disposition/root %)) %)
                              dispositions)))
                     (get-in result [:artifact :verification/effective-dispositions]))))))

(deftest revoked-review-key-is-rejected-even-with-active-cutoff-manifest-signer
  (let [intake-key (key-pair!)
        reviewer-key (key-pair!)
        manifest-key (key-pair!)
        target (root "revoked-review-target")
        genesis (root "revoked-review-genesis")
        challenge (root "revoked-review-challenge")
        event (resolution/sign-intake-event
               {:source-id "revoked-review-register" :sequence 1
                :previous-root genesis :target-root target
                :classification :included :challenge-root challenge
                :alias-root nil :reason-code nil :key-id "intake-key"
                :private-key-path (:private-path intake-key)})
        cutoff (resolution/intake-link-root "revoked-review-register" 1 genesis
                                            (:event/root event))
        reviewer (root "revoked-reviewer")
        manifest-reviewer (root "active-manifest-reviewer")
        authorities (resolution/build-authority-set
                     [{:authority/principal-root reviewer :authority/key-id "reviewer-key"
                       :authority/role :disposition-reviewer
                       :authority/allowed-dispositions [:dismissed]
                       :authority/challenge-roots []
                       :authority/public-key-content (:public reviewer-key)
                       :authority/valid-from-sequence 0
                       :authority/revoked-from-sequence 1}
                      {:authority/principal-root manifest-reviewer
                       :authority/key-id "manifest-key"
                       :authority/role :disposition-reviewer
                       :authority/allowed-dispositions [:dismissed]
                       :authority/challenge-roots []
                       :authority/public-key-content (:public manifest-key)
                       :authority/valid-from-sequence 0
                       :authority/revoked-from-sequence nil}])
        source (-> (source-policy genesis 1 cutoff intake-key)
                   (assoc :source/id "revoked-review-register")
                   (assoc-in [:source/keys 0 :key/id] "intake-key"))
        policy (policy-with-authority!
                target [source]
                (:authority/root authorities))
        completeness-inputs {:policy policy :trusted-policy-root (:policy/root policy)
                             :histories {"revoked-review-register" [event]}}
        completeness-result (resolution/verify-challenge-completeness completeness-inputs)
        completeness (:artifact completeness-result)
        disposition (resolution/sign-disposition
                     {:policy-root (:policy/root policy)
                      :authority-root (:authority/root authorities)
                      :target-root target :completeness-root (:completeness/root completeness)
                      :challenge-root challenge :status :dismissed
                      :reason-code :review/revoked-signer :sequence 1
                      :explanation-root (root "revoked-review-explanation")
                      :evidence-roots [(root "revoked-review-evidence")]
                      :authority-role :disposition-reviewer :principal-root reviewer
                      :key-id "reviewer-key" :predecessor-root nil
                      :superseded-by-challenge-root nil :duplicate-of-challenge-root nil
                      :private-key-path (:private-path reviewer-key)})
        manifest (resolution/sign-disposition-manifest
                  {:policy-root (:policy/root policy) :target-root target
                   :authority-root (:authority/root authorities)
                   :completeness-root (:completeness/root completeness)
                   :cutoff-label "revoked-review-cutoff" :cutoff-sequence 1
                   :disposition-roots [(:disposition/root disposition)]
                   :principal-root manifest-reviewer :key-id "manifest-key"
                   :private-key-path (:private-path manifest-key)})
        result (resolution/verify-disposition-set
                {:policy policy :trusted-policy-root (:policy/root policy)
                 :completeness completeness :completeness-inputs completeness-inputs
                 :authority-set authorities :trusted-authority-root (:authority/root authorities)
                 :dispositions [disposition] :manifest manifest
                 :trusted-manifest-root (:manifest/root manifest)})]
    (is (:valid? completeness-result))
    (is (false? (:valid? result)))
    (is (some #{:disposition-key-inactive-at-sequence} (:errors result)))
    (is (not (some #{:manifest-key-inactive-at-cutoff} (:errors result))))))

(deftest scoped-claimant-can-withdraw-only-their-own-challenge
  (let [intake-key (key-pair!)
        reviewer-key (key-pair!)
        claimant-key (key-pair!)
        target (root "claimant-withdrawal-target")
        genesis (root "claimant-withdrawal-genesis")
        challenge (root "claimant-withdrawal-challenge")
        claimant (root "claimant-withdrawal-principal")
        reviewer (root "claimant-withdrawal-reviewer")
        event (resolution/sign-intake-event
               {:source-id "challenge-register" :sequence 1 :previous-root genesis
                :target-root target :classification :included :challenge-root challenge
                :alias-root nil :reason-code nil :key-id "review-key"
                :private-key-path (:private-path intake-key)})
        cutoff (resolution/intake-link-root "challenge-register" 1 genesis (:event/root event))
        authorities (resolution/build-authority-set
                     [{:authority/principal-root reviewer
                       :authority/key-id "reviewer-key" :authority/role :disposition-reviewer
                       :authority/allowed-dispositions [:dismissed]
                       :authority/challenge-roots []
                       :authority/public-key-content (:public reviewer-key)
                       :authority/valid-from-sequence 0 :authority/revoked-from-sequence nil}
                      {:authority/principal-root claimant
                       :authority/key-id "claimant-key" :authority/role :claimant
                       :authority/allowed-dispositions [:withdrawn]
                       :authority/challenge-roots [challenge]
                       :authority/public-key-content (:public claimant-key)
                       :authority/valid-from-sequence 0 :authority/revoked-from-sequence nil}])
        policy (policy-with-authority!
                target [(source-policy genesis 1 cutoff intake-key)]
                (:authority/root authorities))
        completeness-inputs {:policy policy :trusted-policy-root (:policy/root policy)
                             :histories {"challenge-register" [event]}}
        completeness-result (resolution/verify-challenge-completeness completeness-inputs)
        completeness (:artifact completeness-result)
        withdrawal (resolution/sign-disposition
                    {:policy-root (:policy/root policy)
                     :authority-root (:authority/root authorities)
                     :target-root target :completeness-root (:completeness/root completeness)
                     :challenge-root challenge :status :withdrawn
                     :reason-code :claimant/withdrawn :sequence 1
                     :explanation-root (root "claimant-withdrawal-explanation")
                     :evidence-roots [] :authority-role :claimant
                     :principal-root claimant :key-id "claimant-key"
                     :predecessor-root nil :superseded-by-challenge-root nil
                     :duplicate-of-challenge-root nil
                     :private-key-path (:private-path claimant-key)})
        manifest (resolution/sign-disposition-manifest
                  {:policy-root (:policy/root policy) :target-root target
                   :authority-root (:authority/root authorities)
                   :completeness-root (:completeness/root completeness)
                   :cutoff-label "claimant-withdrawal" :cutoff-sequence 1
                   :disposition-roots [(:disposition/root withdrawal)]
                   :principal-root reviewer :key-id "reviewer-key"
                   :private-key-path (:private-path reviewer-key)})
        result (resolution/verify-disposition-set
                {:policy policy :trusted-policy-root (:policy/root policy)
                 :completeness completeness :completeness-inputs completeness-inputs
                 :authority-set authorities :trusted-authority-root (:authority/root authorities)
                 :dispositions [withdrawal] :manifest manifest
                 :trusted-manifest-root (:manifest/root manifest)})]
    (is (:valid? completeness-result) (pr-str (:errors completeness-result)))
    (is (:valid? result) (pr-str (:errors result)))
    (is (= :withdrawn (:disposition/status withdrawal)))
    (is (= (:disposition/root withdrawal)
           (get-in result [:artifact :verification/effective-dispositions challenge])))))

(deftest historical-closure-is-blocked-without-qualified-gates
  (let [result (resolution/derive-historical-closure-report {})
        report (:report result)]
    (is (= :blocked (:status result)))
    (is (= :blocked (:closure/status report)))
    (is (some #{:method-provenance-and-independent-verification-not-qualified}
              (:closure/blockers report)))
    (is (= "sha256:ee6404648d06401fc92a54a30a4f5fa06631a7374baa776efb845ffcde3d531d"
           (:report/root report))
        "blocked report root matches the independent Python canonical encoder")
    (is (nil? (:closure/root report)))
    (is (false? (:closure/operational-authority? report)))
    (is (= report (:report (resolution/derive-historical-closure-report {}))))
    (is (:valid? (resolution/verify-historical-closure-report report {})))
    (is (false? (:valid? (resolution/verify-historical-closure-report
                          (assoc report :closure/status :closed) {}))))))

(deftest exception-authority-rejects-one-public-key-under-distinct-principals
  (let [public-key-content
        (slurp "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub")
        authority-body
        {:schema/version "prf/research-exception-authority.v1"
         :exception-authority/threshold 2
         :exception-authority/signers
         (mapv (fn [index]
                 {:exception-authority/principal-root (root ["duplicate-exception-key" index])
                  :exception-authority/key-id (str "distinct-key-id-" index)
                  :exception-authority/challenge-roots []
                  :exception-authority/public-key-content public-key-content
                  :exception-authority/valid-from-sequence 0
                  :exception-authority/revoked-from-sequence nil})
               (range 3))}
        authority (assoc authority-body :exception-authority/root
                         (resolution/exception-authority-root authority-body))
        result (resolution/validate-exception-authority-set authority)]
    (is (false? (:valid? result)))
    (is (some #{:duplicate-exception-authority-public-key} (:errors result)))))

(deftest malformed-accepted-risk-record-remains-representable-in-blocked-report
  (let [report (:report
                (resolution/derive-historical-closure-report
                 {:accepted-risk-exceptions [nil]}))
        error (first (:closure/accepted-risk-exception-errors report))]
    (is (= :blocked (:closure/status report)))
    (is (contains? error :accepted-risk-exception-invalid))
    (is (nil? (:accepted-risk-exception-invalid error)))
    (is (seq (:errors error)))
    (is (nil? (:closure/root report)))
    (is (reference/valid-sha256-ref? (:report/root report)))))

(deftest empty-universe-closed-report-matches-independent-python-reconstruction
  (let [public-key (slurp "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.pub")
        private-key "framework/test/fixtures/signing-keys/research-policy-approvers/member-a.key"
        principal :principal/researcher
        dissent-public-key (slurp "framework/test/fixtures/signing-keys/research-policy-approvers/member-b.pub")
        dissent-private-key "framework/test/fixtures/signing-keys/research-policy-approvers/member-b.key"
        dissent-principal :principal/researcher-dissent
        round-root (root "full-closure-round")
        ratification-authority-root (root "full-closure-ratification-authority")
        ratification-policy (ratification/build-policy
                             {:id :research/full-closure-policy
                              :authority-root ratification-authority-root
                              :eligible-principals [principal dissent-principal] :threshold 1
                              :allow-dissent? true :challenges-block? true})
        ratification-target (ratification/build-target
                             {:domain :prf/research
                              :subject-root (root "full-closure-subject")
                              :evidence-root (root "full-closure-target-evidence")
                              :round-root round-root
                              :policy-root (:policy/root ratification-policy)
                              :schema "claim.v1"})
        target-root (:target/root ratification-target)
        method-root (root "full-closure-method")
        genesis (root "full-closure-source-genesis")
        source {:source/id "closure-register"
                :source/genesis-root genesis :source/cutoff-sequence 0
                :source/cutoff-root genesis :source/scope-rule :exact-target-root
                :source/keys [{:key/id "source-key"
                               :key/principal-root (root "full-closure-source-principal")
                               :key/public-key-content public-key
                               :key/valid-from-sequence 0
                               :key/revoked-from-sequence nil}]}
        reviewer {:authority/principal-root (root "full-closure-reviewer")
                  :authority/key-id "reviewer-key"
                  :authority/role :disposition-reviewer
                  :authority/allowed-dispositions [:dismissed]
                  :authority/challenge-roots []
                  :authority/public-key-content public-key
                  :authority/valid-from-sequence 0
                  :authority/revoked-from-sequence nil}
        authority (resolution/build-authority-set [reviewer])
        exception-authority (resolution/build-exception-authority-set [])
        policy (resolution/build-policy
                {:target-root target-root :method-root method-root
                 :intake-sources [source]
                 :disposition-authority-root (:authority/root authority)
                 :exception-authority-root (:exception-authority/root exception-authority)
                 :ratification-policy-root (:policy/root ratification-policy)})
        completeness-inputs {:policy policy :trusted-policy-root (:policy/root policy)
                             :histories {"closure-register" []}}
        completeness-result (resolution/verify-challenge-completeness completeness-inputs)
        completeness (:artifact completeness-result)
        manifest (resolution/sign-disposition-manifest
                  {:policy-root (:policy/root policy) :target-root target-root
                   :authority-root (:authority/root authority)
                   :completeness-root (:completeness/root completeness)
                   :cutoff-label "full-closure-empty-cutoff" :cutoff-sequence 0
                   :disposition-roots []
                   :principal-root (:authority/principal-root reviewer)
                   :key-id "reviewer-key" :private-key-path private-key})
        outcome-root (ratification/contribution-subject-root
                      {:target-root target-root :principal-id principal
                       :kind :approve :evidence-root nil})
        decision (-> (decisions/build-signed-decision-v2
                      "researcher-full-closure" target-root target-root round-root
                      outcome-root :approve private-key
                      :signing-key-id "researcher-key")
                     (assoc-in [:signature :signed-at] "2026-01-01T00:00:00Z"))
        contribution (ratification/build-contribution
                      {:target ratification-target :principal-id principal
                       :decision decision :kind :approve})
        dissent-outcome-root
        (ratification/contribution-subject-root
         {:target-root target-root :principal-id dissent-principal
          :kind :dissent :evidence-root nil})
        dissent-decision
        (-> (decisions/build-signed-decision-v2
             "researcher-full-closure-dissent" target-root target-root round-root
             dissent-outcome-root :dissent dissent-private-key
             :signing-key-id "researcher-dissent-key"
             :dissent-reason "Independent review identifies a remaining limitation")
            (assoc-in [:signature :signed-at] "2026-01-01T00:00:00Z"))
        dissent-contribution
        (ratification/build-contribution
         {:target ratification-target :principal-id dissent-principal
          :decision dissent-decision :kind :dissent})
        ratification-inputs
        {:target ratification-target :policy ratification-policy
         :contributions [contribution dissent-contribution]
         :key-bindings
         {"researcher-full-closure"
          {:researcher/id "researcher-full-closure" :principal/id principal
           :signing-key/id "researcher-key"
           :public-key-content public-key}
          "researcher-full-closure-dissent"
          {:researcher/id "researcher-full-closure-dissent"
           :principal/id dissent-principal :signing-key/id "researcher-dissent-key"
           :public-key-content dissent-public-key}}}
        ratification-artifact (ratification/reconstruct-ratification ratification-inputs)
        method-evidence {:fixture "full-closure-method"}
        method-result {:outcome :passed}
        verifier-root (root "full-closure-method-verifier")
        implementation-root (root "full-closure-method-implementation")
        fixtures-root (root "full-closure-method-fixtures")
        method-verifier {:verifier-root verifier-root :method-root method-root
                         :implementation-root implementation-root
                         :fixtures-root fixtures-root
                         :verification-class :independent-reimplementation
                         :verify (fn [evidence] (when (= method-evidence evidence)
                                                  method-result))}
        method-result-artifact
        (method-verification/verify-method
         {:target-root target-root :policy-root (:policy/root policy)
          :method-root method-root :implementation-root implementation-root
          :fixtures-root fixtures-root
          :evidence-root (method-verification/evidence-content-root method-evidence)
          :evidence method-evidence :expected-result method-result
          :verifier-root verifier-root :trusted-method-verifier-root verifier-root
          :verifier-registry {verifier-root method-verifier}
          :limitations ["deterministic full-closure fixture"]})
        closure-input
        {:policy policy :trusted-policy-root (:policy/root policy)
         :completeness completeness :completeness-inputs completeness-inputs
         :authority-set authority :trusted-authority-root (:authority/root authority)
         :dispositions [] :manifest manifest
         :trusted-manifest-root (:manifest/root manifest)
         :ratification-artifact ratification-artifact
         :ratification-inputs ratification-inputs
         :exception-authority-set exception-authority
         :trusted-exception-authority-root (:exception-authority/root exception-authority)
         :accepted-risk-exceptions [] :trusted-exception-cutoff-sequence 0
         :remediation-verification-inputs []
         :method-verification-inputs
         [{:artifact (:artifact method-result-artifact) :evidence method-evidence}]
         :trusted-method-verifier-root verifier-root
         :method-verifier-registry {verifier-root method-verifier}}
        closure (resolution/derive-historical-closure-report closure-input)
        composite-upheld-challenge (root "full-closure-composite-upheld")
        composite-dismissed-challenge (root "full-closure-composite-dismissed")
        composite-events-and-head
        (reduce (fn [[events previous] [sequence challenge]]
                  (let [event (resolution/sign-intake-event
                               {:source-id "closure-register" :sequence sequence
                                :previous-root previous :target-root target-root
                                :classification :included :challenge-root challenge
                                :key-id "source-key" :private-key-path private-key})
                        head (resolution/intake-link-root
                              "closure-register" sequence previous (:event/root event))]
                    [(conj events event) head]))
                [[] genesis]
                [[1 composite-upheld-challenge]
                 [2 composite-dismissed-challenge]])
        composite-events (first composite-events-and-head)
        composite-source (assoc source :source/cutoff-sequence 2
                                :source/cutoff-root (second composite-events-and-head))
        composite-authority
        (resolution/build-authority-set
         [(assoc reviewer :authority/allowed-dispositions [:dismissed :upheld])])
        composite-policy
        (resolution/build-policy
         {:target-root target-root :method-root method-root
          :intake-sources [composite-source]
          :disposition-authority-root (:authority/root composite-authority)
          :exception-authority-root (:exception-authority/root exception-authority)
          :ratification-policy-root (:policy/root ratification-policy)})
        composite-completeness-inputs
        {:policy composite-policy :trusted-policy-root (:policy/root composite-policy)
         :histories {"closure-register" composite-events}}
        composite-completeness
        (:artifact (resolution/verify-challenge-completeness
                    composite-completeness-inputs))
        composite-dispositions
        (mapv (fn [[sequence challenge status reason]]
                (resolution/sign-disposition
                 {:policy-root (:policy/root composite-policy)
                  :authority-root (:authority/root composite-authority)
                  :target-root target-root
                  :completeness-root (:completeness/root composite-completeness)
                  :challenge-root challenge :status status :reason-code reason
                  :sequence sequence
                  :explanation-root (root ["full-closure-composite-explanation" status])
                  :evidence-roots [(root ["full-closure-composite-evidence" status])]
                  :authority-role :disposition-reviewer
                  :principal-root (:authority/principal-root reviewer)
                  :key-id "reviewer-key" :predecessor-root nil
                  :superseded-by-challenge-root nil :duplicate-of-challenge-root nil
                  :private-key-path private-key}))
              [[1 composite-upheld-challenge :upheld :review/upheld]
               [2 composite-dismissed-challenge :dismissed :review/not-supported]])
        composite-manifest
        (resolution/sign-disposition-manifest
         {:policy-root (:policy/root composite-policy)
          :authority-root (:authority/root composite-authority)
          :target-root target-root
          :completeness-root (:completeness/root composite-completeness)
          :cutoff-label "full-closure-composite-cutoff" :cutoff-sequence 2
          :disposition-roots (mapv :disposition/root composite-dispositions)
          :principal-root (:authority/principal-root reviewer)
          :key-id "reviewer-key" :private-key-path private-key})
        composite-method-result-artifact
        (method-verification/verify-method
         {:target-root target-root :policy-root (:policy/root composite-policy)
          :method-root method-root :implementation-root implementation-root
          :fixtures-root fixtures-root
          :evidence-root (method-verification/evidence-content-root method-evidence)
          :evidence method-evidence :expected-result method-result
          :verifier-root verifier-root :trusted-method-verifier-root verifier-root
          :verifier-registry {verifier-root method-verifier}
          :limitations ["deterministic composite full-closure fixture"]})
        composite-remediation-evidence {:corrected-revision "r2"
                                        :regression-reproduced? false}
        composite-remediation-effect {:effect/kind :corrective-change
                                      :revision "r2" :regression-reproduced? false}
        composite-remediation-verifier-root (root "full-closure-composite-remediation-verifier")
        composite-remediation-verifier
        {:method-root method-root :verifier-root composite-remediation-verifier-root
         :verify (fn [evidence]
                   (when (= evidence composite-remediation-evidence)
                     composite-remediation-effect))}
        composite-remediation
        (remediation/verify-remediation
         {:outcome-kind :corrective-change :target-root target-root
          :challenge-root composite-upheld-challenge
          :disposition-root (:disposition/root (first composite-dispositions))
          :prior-revision-root (root "full-closure-composite-prior-revision")
          :successor-revision-root (root "full-closure-composite-successor-revision")
          :method-root method-root
          :evidence-root (remediation/evidence-content-root composite-remediation-evidence)
          :expected-effect composite-remediation-effect
          :evidence composite-remediation-evidence
          :verifier-root composite-remediation-verifier-root
          :limitations ["deterministic composite remediation fixture"]
          :verifier-registry {composite-remediation-verifier-root
                              composite-remediation-verifier}})
        composite-closure-input
        (-> closure-input
            (assoc :policy composite-policy
                   :trusted-policy-root (:policy/root composite-policy)
                   :completeness composite-completeness
                   :completeness-inputs composite-completeness-inputs
                   :authority-set composite-authority
                   :trusted-authority-root (:authority/root composite-authority)
                   :dispositions composite-dispositions
                   :manifest composite-manifest
                   :trusted-manifest-root (:manifest/root composite-manifest)
                   :method-verification-inputs
                   [{:artifact (:artifact composite-method-result-artifact)
                     :evidence method-evidence}]
                   :remediation-verification-inputs
                   [{:artifact (:artifact composite-remediation)
                     :evidence composite-remediation-evidence}]
                   :remediation-verifier-registry
                   {composite-remediation-verifier-root composite-remediation-verifier}))
        composite-closure
        (resolution/derive-historical-closure-report composite-closure-input)
        composite-closure-verification
        (resolution/verify-historical-closure-report
         (:report composite-closure) composite-closure-input)
        composite-unremediated-input
        (assoc composite-closure-input :remediation-verification-inputs [])
        composite-unremediated-closure
        (resolution/derive-historical-closure-report composite-unremediated-input)
        composite-unremediated-verification
        (resolution/verify-historical-closure-report
         (:report composite-unremediated-closure) composite-unremediated-input)
        mismatched-cutoff-manifest
        (resolution/sign-disposition-manifest
         {:policy-root (:policy/root policy) :target-root target-root
          :authority-root (:authority/root authority)
          :completeness-root (:completeness/root completeness)
          :cutoff-label "full-closure-wrong-cutoff"
          :cutoff-sequence 1 :disposition-roots []
          :principal-root (:authority/principal-root reviewer)
          :key-id "reviewer-key" :private-key-path private-key})
        mismatched-cutoff-input
        (assoc closure-input :manifest mismatched-cutoff-manifest
               :trusted-manifest-root (:manifest/root mismatched-cutoff-manifest))
        mismatched-cutoff-closure
        (resolution/derive-historical-closure-report mismatched-cutoff-input)
        mismatched-cutoff-verification
        (resolution/verify-historical-closure-report
         (:report mismatched-cutoff-closure) mismatched-cutoff-input)
        extra-disposition-root (root "full-closure-extra-disposition")
        extra-disposition-manifest
        (resolution/sign-disposition-manifest
         {:policy-root (:policy/root policy) :target-root target-root
          :authority-root (:authority/root authority)
          :completeness-root (:completeness/root completeness)
          :cutoff-label "full-closure-extra-disposition-root"
          :cutoff-sequence 0 :disposition-roots [extra-disposition-root]
          :principal-root (:authority/principal-root reviewer)
          :key-id "reviewer-key" :private-key-path private-key})
        extra-disposition-input
        (assoc closure-input :manifest extra-disposition-manifest
               :trusted-manifest-root (:manifest/root extra-disposition-manifest))
        extra-disposition-closure
        (resolution/derive-historical-closure-report extra-disposition-input)
        extra-disposition-verification
        (resolution/verify-historical-closure-report
         (:report extra-disposition-closure) extra-disposition-input)
        duplicate-disposition-manifest
        (resolution/sign-disposition-manifest
         {:policy-root (:policy/root policy) :target-root target-root
          :authority-root (:authority/root authority)
          :completeness-root (:completeness/root completeness)
          :cutoff-label "full-closure-duplicate-disposition-root"
          :cutoff-sequence 0
          :disposition-roots [extra-disposition-root extra-disposition-root]
          :principal-root (:authority/principal-root reviewer)
          :key-id "reviewer-key" :private-key-path private-key})
        duplicate-disposition-input
        (assoc closure-input :manifest duplicate-disposition-manifest
               :trusted-manifest-root (:manifest/root duplicate-disposition-manifest))
        duplicate-disposition-closure
        (resolution/derive-historical-closure-report duplicate-disposition-input)
        duplicate-disposition-verification
        (resolution/verify-historical-closure-report
         (:report duplicate-disposition-closure) duplicate-disposition-input)
        malformed-disposition-root-manifest
        (resolution/sign-disposition-manifest
         {:policy-root (:policy/root policy) :target-root target-root
          :authority-root (:authority/root authority)
          :completeness-root (:completeness/root completeness)
          :cutoff-label "full-closure-malformed-disposition-root"
          :cutoff-sequence 1 :disposition-roots ["not-a-sha256-root"]
          :principal-root (:authority/principal-root reviewer)
          :key-id "reviewer-key" :private-key-path private-key})
        malformed-disposition-root-input
        (assoc closure-input :manifest malformed-disposition-root-manifest
               :trusted-manifest-root
               (:manifest/root malformed-disposition-root-manifest))
        malformed-disposition-root-closure
        (resolution/derive-historical-closure-report
         malformed-disposition-root-input)
        malformed-disposition-root-verification
        (resolution/verify-historical-closure-report
         (:report malformed-disposition-root-closure)
         malformed-disposition-root-input)
        substituted-ratification-input
        (assoc closure-input :ratification-artifact
               (assoc ratification-artifact :ratification/status :rejected))
        substituted-ratification-closure
        (resolution/derive-historical-closure-report substituted-ratification-input)
        substituted-ratification-verification
        (resolution/verify-historical-closure-report
         (:report substituted-ratification-closure) substituted-ratification-input)
        missing-ratification-artifact-input
        (dissoc closure-input :ratification-artifact)
        missing-ratification-artifact-closure
        (resolution/derive-historical-closure-report
         missing-ratification-artifact-input)
        missing-ratification-artifact-verification
        (resolution/verify-historical-closure-report
         (:report missing-ratification-artifact-closure)
         missing-ratification-artifact-input)
        incomplete-ratification-input
        (assoc closure-input :ratification-inputs {:target ratification-target})
        incomplete-ratification-closure
        (resolution/derive-historical-closure-report incomplete-ratification-input)
        incomplete-ratification-verification
        (resolution/verify-historical-closure-report
         (:report incomplete-ratification-closure) incomplete-ratification-input)
        substituted-persisted-completeness-input
        (assoc closure-input :completeness
               (assoc completeness :completeness/status :not-established))
        substituted-persisted-completeness-closure
        (resolution/derive-historical-closure-report
         substituted-persisted-completeness-input)
        substituted-persisted-completeness-verification
        (resolution/verify-historical-closure-report
         (:report substituted-persisted-completeness-closure)
         substituted-persisted-completeness-input)
        missing-persisted-completeness-input
        (assoc closure-input :completeness nil)
        missing-persisted-completeness-closure
        (resolution/derive-historical-closure-report
         missing-persisted-completeness-input)
        missing-persisted-completeness-verification
        (resolution/verify-historical-closure-report
         (:report missing-persisted-completeness-closure)
         missing-persisted-completeness-input)
        malformed-history-map-input
        (assoc closure-input :completeness-inputs
               (assoc completeness-inputs :histories [:not-a-source-map]))
        malformed-history-map-closure
        (resolution/derive-historical-closure-report malformed-history-map-input)
        malformed-history-map-verification
        (resolution/verify-historical-closure-report
         (:report malformed-history-map-closure) malformed-history-map-input)
        substituted-policy-input
        (assoc closure-input :trusted-policy-root
               (root "substituted-full-closure-policy-root"))
        substituted-policy-closure
        (resolution/derive-historical-closure-report substituted-policy-input)
        substituted-policy-verification
        (resolution/verify-historical-closure-report
         (:report substituted-policy-closure) substituted-policy-input)
        substituted-authority-input
        (assoc closure-input :trusted-authority-root
               (root "substituted-full-closure-authority-root"))
        substituted-authority-closure
        (resolution/derive-historical-closure-report substituted-authority-input)
        substituted-authority-verification
        (resolution/verify-historical-closure-report
         (:report substituted-authority-closure) substituted-authority-input)
        tampered-policy (assoc policy :policy/root (root "tampered-policy-root-field"))
        tampered-policy-input
        (-> closure-input
            (assoc :policy tampered-policy)
            (assoc-in [:completeness-inputs :policy] tampered-policy))
        tampered-policy-closure
        (resolution/derive-historical-closure-report tampered-policy-input)
        tampered-policy-verification
        (resolution/verify-historical-closure-report
         (:report tampered-policy-closure) tampered-policy-input)
        malformed-policy-body (assoc policy :policy/extra-field "unsupported")
        malformed-policy
        (assoc malformed-policy-body :policy/root
               (resolution/policy-root malformed-policy-body))
        malformed-policy-input
        (-> closure-input
            (assoc :policy malformed-policy
                   :trusted-policy-root (:policy/root malformed-policy))
            (assoc :completeness-inputs
                   (assoc completeness-inputs
                          :policy malformed-policy
                          :trusted-policy-root (:policy/root malformed-policy))))
        malformed-policy-closure
        (resolution/derive-historical-closure-report malformed-policy-input)
        malformed-policy-verification
        (resolution/verify-historical-closure-report
         (:report malformed-policy-closure) malformed-policy-input)
        unsupported-policy-body
        (assoc policy :schema/version "prf/research-resolution-policy.v999")
        unsupported-policy
        (assoc unsupported-policy-body :policy/root
               (resolution/policy-root unsupported-policy-body))
        unsupported-policy-input
        (-> closure-input
            (assoc :policy unsupported-policy
                   :trusted-policy-root (:policy/root unsupported-policy))
            (assoc :completeness-inputs
                   (assoc completeness-inputs
                          :policy unsupported-policy
                          :trusted-policy-root (:policy/root unsupported-policy))))
        unsupported-policy-closure
        (resolution/derive-historical-closure-report unsupported-policy-input)
        unsupported-policy-verification
        (resolution/verify-historical-closure-report
         (:report unsupported-policy-closure) unsupported-policy-input)
        invalid-source-policy-body
        (assoc policy :policy/intake-sources
               [(assoc source :source/cutoff-root (root "invalid-zero-cutoff-root"))])
        invalid-source-policy
        (assoc invalid-source-policy-body :policy/root
               (resolution/policy-root invalid-source-policy-body))
        invalid-source-policy-input
        (-> closure-input
            (assoc :policy invalid-source-policy
                   :trusted-policy-root (:policy/root invalid-source-policy))
            (assoc :completeness-inputs
                   (assoc completeness-inputs
                          :policy invalid-source-policy
                          :trusted-policy-root (:policy/root invalid-source-policy))))
        invalid-source-policy-closure
        (resolution/derive-historical-closure-report invalid-source-policy-input)
        invalid-source-policy-verification
        (resolution/verify-historical-closure-report
         (:report invalid-source-policy-closure) invalid-source-policy-input)
        invalid-policy-method-root-body
        (assoc policy :policy/method-root "invalid-method-root")
        invalid-policy-method-root
        (assoc invalid-policy-method-root-body :policy/root
               (resolution/policy-root invalid-policy-method-root-body))
        invalid-policy-method-root-input
        (-> closure-input
            (assoc :policy invalid-policy-method-root
                   :trusted-policy-root (:policy/root invalid-policy-method-root))
            (assoc :completeness-inputs
                   (assoc completeness-inputs
                          :policy invalid-policy-method-root
                          :trusted-policy-root (:policy/root invalid-policy-method-root))))
        invalid-policy-method-root-closure
        (resolution/derive-historical-closure-report invalid-policy-method-root-input)
        invalid-policy-method-root-verification
        (resolution/verify-historical-closure-report
         (:report invalid-policy-method-root-closure) invalid-policy-method-root-input)
        empty-source-universe-policy-body
        (assoc policy :policy/intake-sources [])
        empty-source-universe-policy
        (assoc empty-source-universe-policy-body :policy/root
               (resolution/policy-root empty-source-universe-policy-body))
        empty-source-universe-input
        (-> closure-input
            (assoc :policy empty-source-universe-policy
                   :trusted-policy-root (:policy/root empty-source-universe-policy))
            (assoc :completeness-inputs
                   (assoc completeness-inputs
                          :policy empty-source-universe-policy
                          :trusted-policy-root (:policy/root empty-source-universe-policy))))
        empty-source-universe-closure
        (resolution/derive-historical-closure-report empty-source-universe-input)
        empty-source-universe-verification
        (resolution/verify-historical-closure-report
         (:report empty-source-universe-closure) empty-source-universe-input)
        multi-source-a
        (assoc source :source/cutoff-sequence 1
               :source/cutoff-root (root "closure-multi-error-cutoff-a"))
        multi-source-b
        (-> source
            (assoc :source/id "closure-register-b"
                   :source/genesis-root (root "closure-multi-error-genesis-b")
                   :source/cutoff-sequence 1
                   :source/cutoff-root (root "closure-multi-error-cutoff-b"))
            (assoc-in [:source/keys 0 :key/id] "source-key-b")
            (assoc-in [:source/keys 0 :key/principal-root]
                      (root "closure-source-principal-b")))
        multi-source-policy
        (resolution/build-policy
         {:target-root target-root :method-root method-root
          :intake-sources [multi-source-a multi-source-b]
          :disposition-authority-root (:authority/root authority)
          :exception-authority-root (:exception-authority/root exception-authority)
          :ratification-policy-root (:policy/root ratification-policy)})
        multi-source-failure-input
        (-> closure-input
            (assoc :policy multi-source-policy
                   :trusted-policy-root (:policy/root multi-source-policy))
            (assoc :completeness-inputs
                   {:policy multi-source-policy
                    :trusted-policy-root (:policy/root multi-source-policy)
                    :histories {"closure-register" :not-a-vector
                                "closure-register-b" :not-a-vector}}))
        noncanonical-multi-source-policy-body
        (assoc multi-source-policy :policy/intake-sources
               (vec (reverse (:policy/intake-sources multi-source-policy))))
        noncanonical-multi-source-policy
        (assoc noncanonical-multi-source-policy-body :policy/root
               (resolution/policy-root noncanonical-multi-source-policy-body))
        noncanonical-multi-source-input
        (-> multi-source-failure-input
            (assoc :policy noncanonical-multi-source-policy
                   :trusted-policy-root (:policy/root noncanonical-multi-source-policy))
            (assoc :completeness-inputs
                   {:policy noncanonical-multi-source-policy
                    :trusted-policy-root (:policy/root noncanonical-multi-source-policy)
                    :histories {"closure-register" :not-a-vector
                                "closure-register-b" :not-a-vector}}))
        noncanonical-multi-source-closure
        (resolution/derive-historical-closure-report noncanonical-multi-source-input)
        noncanonical-multi-source-verification
        (resolution/verify-historical-closure-report
         (:report noncanonical-multi-source-closure) noncanonical-multi-source-input)
        duplicate-multi-source-policy-body
        (assoc multi-source-policy :policy/intake-sources
               [(first (:policy/intake-sources multi-source-policy))
                (assoc (second (:policy/intake-sources multi-source-policy))
                       :source/id "closure-register")])
        duplicate-multi-source-policy
        (assoc duplicate-multi-source-policy-body :policy/root
               (resolution/policy-root duplicate-multi-source-policy-body))
        duplicate-multi-source-input
        (-> multi-source-failure-input
            (assoc :policy duplicate-multi-source-policy
                   :trusted-policy-root (:policy/root duplicate-multi-source-policy))
            (assoc :completeness-inputs
                   {:policy duplicate-multi-source-policy
                    :trusted-policy-root (:policy/root duplicate-multi-source-policy)
                    :histories {"closure-register" :not-a-vector}}))
        duplicate-multi-source-closure
        (resolution/derive-historical-closure-report duplicate-multi-source-input)
        duplicate-multi-source-verification
        (resolution/verify-historical-closure-report
         (:report duplicate-multi-source-closure) duplicate-multi-source-input)
        combined-invalid-multi-source-policy-body
        (assoc multi-source-policy :policy/intake-sources
               [(assoc multi-source-b :source/scope-rule :unsupported-scope)
                multi-source-a])
        combined-invalid-multi-source-policy
        (assoc combined-invalid-multi-source-policy-body :policy/root
               (resolution/policy-root combined-invalid-multi-source-policy-body))
        combined-invalid-multi-source-input
        (-> multi-source-failure-input
            (assoc :policy combined-invalid-multi-source-policy
                   :trusted-policy-root (:policy/root combined-invalid-multi-source-policy))
            (assoc :completeness-inputs
                   {:policy combined-invalid-multi-source-policy
                    :trusted-policy-root (:policy/root combined-invalid-multi-source-policy)
                    :histories {"closure-register" :not-a-vector
                                "closure-register-b" :not-a-vector}}))
        combined-invalid-multi-source-closure
        (resolution/derive-historical-closure-report combined-invalid-multi-source-input)
        combined-invalid-multi-source-verification
        (resolution/verify-historical-closure-report
         (:report combined-invalid-multi-source-closure)
         combined-invalid-multi-source-input)
        multi-source-failure-closure
        (resolution/derive-historical-closure-report multi-source-failure-input)
        multi-source-malformed-map-input
        (assoc multi-source-failure-input :completeness-inputs
               {:policy multi-source-policy
                :trusted-policy-root (:policy/root multi-source-policy)
                :histories [:not-a-source-map]})
        multi-source-malformed-map-closure
        (resolution/derive-historical-closure-report multi-source-malformed-map-input)
        multi-source-malformed-map-remediation-input
        (assoc multi-source-malformed-map-input
               :remediation-verification-inputs
               [{:artifact {:remediation/challenge-root []} :evidence {}}])
        multi-source-malformed-map-remediation-closure
        (resolution/derive-historical-closure-report
         multi-source-malformed-map-remediation-input)
        multi-source-malformed-map-remediation-verification
        (resolution/verify-historical-closure-report
         (:report multi-source-malformed-map-remediation-closure)
         multi-source-malformed-map-remediation-input)
        multi-source-replaced-history-input
        (assoc multi-source-failure-input :completeness-inputs
               {:policy multi-source-policy
                :trusted-policy-root (:policy/root multi-source-policy)
                :histories {"undeclared-register" []}})
        multi-source-replaced-history-closure
        (resolution/derive-historical-closure-report
         multi-source-replaced-history-input)
        multi-source-replaced-history-verification
        (resolution/verify-historical-closure-report
         (:report multi-source-replaced-history-closure)
         multi-source-replaced-history-input)
        multi-source-malformed-map-verification
        (resolution/verify-historical-closure-report
         (:report multi-source-malformed-map-closure)
         multi-source-malformed-map-input)
        multi-source-failure-verification
        (resolution/verify-historical-closure-report
         (:report multi-source-failure-closure) multi-source-failure-input)
        blocked-closure (resolution/derive-historical-closure-report
                         (assoc closure-input :method-verification-inputs []))
        malformed-exception-closure
        (resolution/derive-historical-closure-report
         (assoc closure-input :accepted-risk-exceptions [nil]))
        malformed-empty-exception-closure
        (resolution/derive-historical-closure-report
         (assoc closure-input :accepted-risk-exceptions [{}]))
        duplicate-malformed-exception-closure
        (resolution/derive-historical-closure-report
         (assoc closure-input :accepted-risk-exceptions [nil nil]))
        malformed-remediation-closure
        (resolution/derive-historical-closure-report
         (assoc closure-input :remediation-verification-inputs [nil]))
        duplicate-malformed-remediation-closure
        (resolution/derive-historical-closure-report
         (assoc closure-input :remediation-verification-inputs [nil nil]))
        malformed-remediation-artifact-closure
        (resolution/derive-historical-closure-report
         (assoc closure-input :remediation-verification-inputs
                [{:artifact {} :evidence {}}]))
        unavailable-replay-body
        {:schema/version "prf/research-remediation-verification.v1"
         :remediation/outcome-kind :corrective-change
         :remediation/target-root target-root
         :remediation/challenge-root (root "unavailable-replay-challenge")
         :remediation/disposition-root (root "unavailable-replay-disposition")
         :remediation/prior-revision-root (root "unavailable-replay-prior")
         :remediation/successor-revision-root (root "unavailable-replay-successor")
         :remediation/method-root method-root
         :remediation/evidence-root (remediation/evidence-content-root {})
         :remediation/expected-effect-root nil
         :remediation/observed-effect-root nil
         :remediation/verifier-root (root "unavailable-replay-verifier")
         :remediation/status :not-comparable
         :remediation/limitations []}
        unavailable-replay-artifact
        (assoc unavailable-replay-body :remediation/root
               (remediation/artifact-root unavailable-replay-body))
        malformed-effect-root (root "malformed-effect-verifier")
        malformed-effect-body
        (assoc unavailable-replay-body
               :remediation/challenge-root (root "malformed-effect-challenge")
               :remediation/disposition-root (root "malformed-effect-disposition")
               :remediation/evidence-root (remediation/evidence-content-root {})
               :remediation/expected-effect-root
               (reference/sha256-ref
                (canonical/domain-hash "PRF_RESEARCH_REMEDIATION_EFFECT_V1"
                                       {:effect/kind :corrective-change}))
               :remediation/observed-effect-root
               (reference/sha256-ref
                (canonical/domain-hash "PRF_RESEARCH_REMEDIATION_EFFECT_V1"
                                       {:effect/kind :corrective-change}))
               :remediation/verifier-root malformed-effect-root
               :remediation/status :verified)
        malformed-effect-artifact
        (assoc malformed-effect-body :remediation/root
               (remediation/artifact-root malformed-effect-body))
        malformed-effect-verifier
        {:method-root method-root :verifier-root malformed-effect-root
         :verify (fn [_] (fn [] :not-canonical))}
        malformed-effect-closure
        (resolution/derive-historical-closure-report
         (assoc closure-input
                :remediation-verification-inputs
                [{:artifact malformed-effect-artifact :evidence {}}]
                :remediation-verifier-registry
                {malformed-effect-root malformed-effect-verifier}))
        unavailable-replay-closure
        (resolution/derive-historical-closure-report
         (assoc closure-input :remediation-verification-inputs
                [{:artifact unavailable-replay-artifact :evidence {}}]))
        malformed-remediation-evidence-closure
        (resolution/derive-historical-closure-report
         (assoc closure-input :remediation-verification-inputs
                [{:artifact unavailable-replay-artifact
                  :evidence (fn [] :not-canonical)}]))
        unresolved-challenge (root "full-closure-unresolved-challenge")
        unresolved-event (resolution/sign-intake-event
                          {:source-id "closure-register" :sequence 1
                           :previous-root genesis :target-root target-root
                           :classification :included
                           :challenge-root unresolved-challenge
                           :key-id "source-key" :private-key-path private-key})
        unresolved-cutoff (resolution/intake-link-root
                           "closure-register" 1 genesis (:event/root unresolved-event))
        unresolved-source (assoc source :source/cutoff-sequence 1
                                 :source/cutoff-root unresolved-cutoff)
        unresolved-authority (resolution/build-authority-set
                              [(assoc reviewer :authority/allowed-dispositions
                                      [:dismissed :upheld])])
        unresolved-policy (resolution/build-policy
                           {:target-root target-root :method-root method-root
                            :intake-sources [unresolved-source]
                            :disposition-authority-root
                            (:authority/root unresolved-authority)
                            :exception-authority-root (:exception-authority/root
                                                       exception-authority)
                            :ratification-policy-root (:policy/root ratification-policy)})
        orphan-alias-event
        (resolution/sign-intake-event
         {:source-id "closure-register" :sequence 1 :previous-root genesis
          :target-root target-root :classification :duplicate
          :challenge-root unresolved-challenge
          :alias-root (root "orphan-duplicate-alias")
          :key-id "source-key" :private-key-path private-key})
        orphan-alias-cutoff (resolution/intake-link-root
                             "closure-register" 1 genesis
                             (:event/root orphan-alias-event))
        orphan-alias-source (assoc unresolved-source :source/cutoff-root
                                   orphan-alias-cutoff)
        orphan-alias-policy (resolution/build-policy
                             {:target-root target-root :method-root method-root
                              :intake-sources [orphan-alias-source]
                              :disposition-authority-root
                              (:authority/root unresolved-authority)
                              :exception-authority-root (:exception-authority/root
                                                         exception-authority)
                              :ratification-policy-root
                              (:policy/root ratification-policy)})
        unresolved-completeness-inputs
        {:policy unresolved-policy :trusted-policy-root (:policy/root unresolved-policy)
         :histories {"closure-register" [unresolved-event]}}
        orphan-alias-completeness-inputs
        {:policy orphan-alias-policy
         :trusted-policy-root (:policy/root orphan-alias-policy)
         :histories {"closure-register" [orphan-alias-event]}}
        unresolved-completeness-result
        (resolution/verify-challenge-completeness unresolved-completeness-inputs)
        unresolved-completeness (:artifact unresolved-completeness-result)
        unresolved-disposition
        (resolution/sign-disposition
         {:policy-root (:policy/root unresolved-policy)
          :authority-root (:authority/root unresolved-authority)
          :target-root target-root
          :completeness-root (:completeness/root unresolved-completeness)
          :challenge-root unresolved-challenge :status :upheld
          :reason-code :review/upheld :sequence 1
          :explanation-root (root "full-closure-unresolved-explanation")
          :evidence-roots [(root "full-closure-unresolved-evidence")]
          :authority-role :disposition-reviewer
          :principal-root (:authority/principal-root reviewer)
          :key-id "reviewer-key" :predecessor-root nil
          :superseded-by-challenge-root nil :duplicate-of-challenge-root nil
          :private-key-path private-key})
        unresolved-manifest
        (resolution/sign-disposition-manifest
         {:policy-root (:policy/root unresolved-policy) :target-root target-root
          :authority-root (:authority/root unresolved-authority)
          :completeness-root (:completeness/root unresolved-completeness)
          :cutoff-label "full-closure-unresolved-cutoff" :cutoff-sequence 1
          :disposition-roots [(:disposition/root unresolved-disposition)]
          :principal-root (:authority/principal-root reviewer)
          :key-id "reviewer-key" :private-key-path private-key})
        unresolved-method-result-artifact
        (method-verification/verify-method
         {:target-root target-root :policy-root (:policy/root unresolved-policy)
          :method-root method-root :implementation-root implementation-root
          :fixtures-root fixtures-root
          :evidence-root (method-verification/evidence-content-root method-evidence)
          :evidence method-evidence :expected-result method-result
          :verifier-root verifier-root :trusted-method-verifier-root verifier-root
          :verifier-registry {verifier-root method-verifier}
          :limitations ["deterministic full-closure fixture"]})
        unresolved-closure-input
        (-> closure-input
            (assoc :policy unresolved-policy
                   :trusted-policy-root (:policy/root unresolved-policy)
                   :completeness unresolved-completeness
                   :completeness-inputs unresolved-completeness-inputs
                   :authority-set unresolved-authority
                   :trusted-authority-root (:authority/root unresolved-authority)
                   :dispositions [unresolved-disposition]
                   :manifest unresolved-manifest
                   :trusted-manifest-root (:manifest/root unresolved-manifest)
                   :method-verification-inputs
                   [{:artifact (:artifact unresolved-method-result-artifact)
                     :evidence method-evidence}]))
        invalid-disposition-signature-input
        (assoc unresolved-closure-input :dispositions
               [(assoc unresolved-disposition :disposition/signature
                       (apply str (repeat 128 "0")))])
        invalid-disposition-signature-closure
        (resolution/derive-historical-closure-report
         invalid-disposition-signature-input)
        invalid-disposition-signature-verification
        (resolution/verify-historical-closure-report
         (:report invalid-disposition-signature-closure)
         invalid-disposition-signature-input)
        invalid-disposition-manifest-signature-input
        (assoc unresolved-closure-input :manifest
               (assoc unresolved-manifest :manifest/signature
                      (apply str (repeat 128 "0"))))
        invalid-disposition-manifest-signature-closure
        (resolution/derive-historical-closure-report
         invalid-disposition-manifest-signature-input)
        invalid-disposition-manifest-signature-verification
        (resolution/verify-historical-closure-report
         (:report invalid-disposition-manifest-signature-closure)
         invalid-disposition-manifest-signature-input)
        orphan-alias-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :policy orphan-alias-policy
                :trusted-policy-root (:policy/root orphan-alias-policy)
                :completeness-inputs orphan-alias-completeness-inputs))
        absent-predecessor-event
        (resolution/sign-intake-event
         {:source-id "closure-register" :sequence 1 :previous-root genesis
          :target-root target-root :classification :included
          :challenge-root unresolved-challenge
          :supersedes-challenge-root (root "missing-supersession-predecessor")
          :key-id "source-key" :private-key-path private-key})
        absent-predecessor-cutoff (resolution/intake-link-root
                                   "closure-register" 1 genesis
                                   (:event/root absent-predecessor-event))
        absent-predecessor-source (assoc unresolved-source :source/cutoff-root
                                         absent-predecessor-cutoff)
        absent-predecessor-policy
        (resolution/build-policy
         {:target-root target-root :method-root method-root
          :intake-sources [absent-predecessor-source]
          :disposition-authority-root (:authority/root unresolved-authority)
          :exception-authority-root (:exception-authority/root exception-authority)
          :ratification-policy-root (:policy/root ratification-policy)})
        absent-predecessor-completeness-inputs
        {:policy absent-predecessor-policy
         :trusted-policy-root (:policy/root absent-predecessor-policy)
         :histories {"closure-register" [absent-predecessor-event]}}
        absent-predecessor-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :policy absent-predecessor-policy
                :trusted-policy-root (:policy/root absent-predecessor-policy)
                :completeness-inputs absent-predecessor-completeness-inputs))
        future-predecessor-root (root "future-supersession-predecessor")
        future-successor-root (root "future-supersession-successor")
        future-successor-event
        (resolution/sign-intake-event
         {:source-id "closure-register" :sequence 1 :previous-root genesis
          :target-root target-root :classification :included
          :challenge-root future-successor-root
          :supersedes-challenge-root future-predecessor-root
          :key-id "source-key" :private-key-path private-key})
        future-link-1 (resolution/intake-link-root
                       "closure-register" 1 genesis
                       (:event/root future-successor-event))
        future-predecessor-event
        (resolution/sign-intake-event
         {:source-id "closure-register" :sequence 2 :previous-root future-link-1
          :target-root target-root :classification :included
          :challenge-root future-predecessor-root
          :key-id "source-key" :private-key-path private-key})
        future-cutoff (resolution/intake-link-root
                       "closure-register" 2 future-link-1
                       (:event/root future-predecessor-event))
        future-source (assoc unresolved-source
                             :source/cutoff-sequence 2
                             :source/cutoff-root future-cutoff)
        future-policy
        (resolution/build-policy
         {:target-root target-root :method-root method-root
          :intake-sources [future-source]
          :disposition-authority-root (:authority/root unresolved-authority)
          :exception-authority-root (:exception-authority/root exception-authority)
          :ratification-policy-root (:policy/root ratification-policy)})
        future-completeness-inputs
        {:policy future-policy :trusted-policy-root (:policy/root future-policy)
         :histories {"closure-register" [future-successor-event
                                         future-predecessor-event]}}
        future-predecessor-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :policy future-policy
                :trusted-policy-root (:policy/root future-policy)
                :completeness-inputs future-completeness-inputs))
        cycle-challenge-a (root "supersession-cycle-a")
        cycle-challenge-b (root "supersession-cycle-b")
        cycle-event-a
        (resolution/sign-intake-event
         {:source-id "closure-register" :sequence 1 :previous-root genesis
          :target-root target-root :classification :included
          :challenge-root cycle-challenge-a
          :supersedes-challenge-root cycle-challenge-b
          :key-id "source-key" :private-key-path private-key})
        cycle-link-1 (resolution/intake-link-root
                      "closure-register" 1 genesis (:event/root cycle-event-a))
        cycle-event-b
        (resolution/sign-intake-event
         {:source-id "closure-register" :sequence 2 :previous-root cycle-link-1
          :target-root target-root :classification :included
          :challenge-root cycle-challenge-b
          :supersedes-challenge-root cycle-challenge-a
          :key-id "source-key" :private-key-path private-key})
        cycle-cutoff (resolution/intake-link-root
                      "closure-register" 2 cycle-link-1 (:event/root cycle-event-b))
        cycle-source (assoc unresolved-source :source/cutoff-sequence 2
                            :source/cutoff-root cycle-cutoff)
        cycle-policy
        (resolution/build-policy
         {:target-root target-root :method-root method-root :intake-sources [cycle-source]
          :disposition-authority-root (:authority/root unresolved-authority)
          :exception-authority-root (:exception-authority/root exception-authority)
          :ratification-policy-root (:policy/root ratification-policy)})
        cycle-completeness-inputs
        {:policy cycle-policy :trusted-policy-root (:policy/root cycle-policy)
         :histories {"closure-register" [cycle-event-a cycle-event-b]}}
        cycle-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :policy cycle-policy
                :trusted-policy-root (:policy/root cycle-policy)
                :completeness-inputs cycle-completeness-inputs))
        merge-challenge-a (root "supersession-merge-a")
        merge-challenge-b (root "supersession-merge-b")
        merge-successor (root "supersession-merge-successor")
        merge-specs [[merge-challenge-a nil] [merge-challenge-b nil]
                     [merge-successor merge-challenge-a]
                     [merge-successor merge-challenge-b]]
        [merge-events merge-head]
        (reduce (fn [[events previous] [index [challenge predecessor]]]
                  (let [sequence (inc index)
                        event (resolution/sign-intake-event
                               {:source-id "closure-register" :sequence sequence
                                :previous-root previous :target-root target-root
                                :classification :included :challenge-root challenge
                                :supersedes-challenge-root predecessor
                                :key-id "source-key" :private-key-path private-key})
                        next-head (resolution/intake-link-root
                                   "closure-register" sequence previous (:event/root event))]
                    [(conj events event) next-head]))
                [[] genesis] (map-indexed vector merge-specs))
        merge-source (assoc unresolved-source :source/cutoff-sequence 4
                            :source/cutoff-root merge-head)
        merge-policy
        (resolution/build-policy
         {:target-root target-root :method-root method-root :intake-sources [merge-source]
          :disposition-authority-root (:authority/root unresolved-authority)
          :exception-authority-root (:exception-authority/root exception-authority)
          :ratification-policy-root (:policy/root ratification-policy)})
        merge-completeness-inputs
        {:policy merge-policy :trusted-policy-root (:policy/root merge-policy)
         :histories {"closure-register" merge-events}}
        merge-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :policy merge-policy
                :trusted-policy-root (:policy/root merge-policy)
                :completeness-inputs merge-completeness-inputs))
        tampered-intake-event (assoc unresolved-event :event/signature
                                     (apply str (repeat 128 "0")))
        tampered-completeness-inputs
        (assoc-in unresolved-completeness-inputs
                  [:histories "closure-register" 0] tampered-intake-event)
        tampered-completeness-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                tampered-completeness-inputs))
        missing-intake-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc-in unresolved-completeness-inputs
                          [:histories "closure-register"] [])))
        omitted-intake-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc unresolved-completeness-inputs
                       :histories {})))
        malformed-history-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc-in unresolved-completeness-inputs
                          [:histories "closure-register"] nil)))
        undeclared-history-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc unresolved-completeness-inputs :histories
                       {"closure-register" [unresolved-event]
                        "undeclared-register" []})))
        replaced-history-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc unresolved-completeness-inputs :histories
                       {"undeclared-register" []})))
        malformed-intake-event (assoc unresolved-event :event/unexpected-field true)
        malformed-intake-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc-in unresolved-completeness-inputs
                          [:histories "closure-register" 0]
                          malformed-intake-event)))
        wrong-intake-event-root
        (assoc unresolved-event :event/root (root "substituted-intake-event-root"))
        wrong-intake-event-root-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc-in unresolved-completeness-inputs
                          [:histories "closure-register" 0]
                          wrong-intake-event-root)))
        invalid-classification-event
        (assoc unresolved-event :event/classification :uncertain)
        invalid-classification-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc-in unresolved-completeness-inputs
                          [:histories "closure-register" 0]
                          invalid-classification-event)))
        predecessor-mismatch-event
        (assoc unresolved-event :event/previous-root (root "substituted-intake-predecessor"))
        predecessor-mismatch-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc-in unresolved-completeness-inputs
                          [:histories "closure-register" 0]
                          predecessor-mismatch-event)))
        out-of-scope-event
        (assoc unresolved-event :event/target-root (root "substituted-intake-target"))
        out-of-scope-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc-in unresolved-completeness-inputs
                          [:histories "closure-register" 0]
                          out-of-scope-event)))
        unsupported-event-schema-event
        (assoc unresolved-event :schema/version
               "prf/research-challenge-intake-event.v0")
        unsupported-event-schema-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc-in unresolved-completeness-inputs
                          [:histories "closure-register" 0]
                          unsupported-event-schema-event)))
        foreign-source-event
        (assoc unresolved-event :event/source-id "substituted-register")
        foreign-source-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc-in unresolved-completeness-inputs
                          [:histories "closure-register" 0]
                          foreign-source-event)))
        invalid-key-id-event (assoc unresolved-event :event/key-id 7)
        invalid-key-id-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc-in unresolved-completeness-inputs
                          [:histories "closure-register" 0]
                          invalid-key-id-event)))
        missing-signature-event (assoc unresolved-event :event/signature nil)
        missing-signature-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc-in unresolved-completeness-inputs
                          [:histories "closure-register" 0]
                          missing-signature-event)))
        malformed-event-shape-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc-in unresolved-completeness-inputs
                          [:histories "closure-register" 0]
                          "not-an-event-map")))
        missing-challenge-root-event (dissoc unresolved-event :event/challenge-root)
        missing-challenge-root-closure
        (resolution/derive-historical-closure-report
         (assoc unresolved-closure-input :completeness-inputs
                (assoc-in unresolved-completeness-inputs
                          [:histories "closure-register" 0]
                          missing-challenge-root-event)))
        unresolved-closure
        (resolution/derive-historical-closure-report unresolved-closure-input)
        mismatched-method-closure
        (resolution/derive-historical-closure-report
         (assoc-in unresolved-closure-input [:method-verifier-registry verifier-root]
                   (assoc method-verifier :verify (constantly {:outcome :failed}))))
        malformed-method-closure
        (resolution/derive-historical-closure-report
         (-> closure-input
             (assoc :policy unresolved-policy
                    :trusted-policy-root (:policy/root unresolved-policy)
                    :completeness unresolved-completeness
                    :completeness-inputs unresolved-completeness-inputs
                    :authority-set unresolved-authority
                    :trusted-authority-root (:authority/root unresolved-authority)
                    :dispositions [unresolved-disposition]
                    :manifest unresolved-manifest
                    :trusted-manifest-root (:manifest/root unresolved-manifest)
                    :method-verification-inputs [{:artifact {} :evidence {}}])))
        duplicate-malformed-method-closure
        (resolution/derive-historical-closure-report
         (assoc closure-input :method-verification-inputs [nil nil]))
        report (:report closure)]
    (is (:valid? completeness-result) (pr-str (:errors completeness-result)))
    (is (:valid? method-result-artifact) (pr-str (:errors method-result-artifact)))
    (is (= :ratified-with-dissent (:ratification/status ratification-artifact)))
    (is (= 1 (:ratification/dissent-count ratification-artifact)))
    (is (= :closed (:status closure)) (pr-str (:closure/blockers report)))
    (is (:valid? composite-remediation))
    (is (= :closed (:status composite-closure))
        (pr-str (get-in composite-closure [:report :closure/blockers])))
    (is (:valid? composite-closure-verification)
        (pr-str (:errors composite-closure-verification)))
    (is (= "sha256:01e93438bcd92f9235aabd48f424c49685774410b747ce74c8bcc5a352f516a5"
           (get-in composite-closure [:report :closure/root])))
    (is (= "sha256:3b484cc7a2c181863f9a92b4675fd368313eec99da71f1ac7bcdf687f4defdb5"
           (get-in composite-closure [:report :report/root])))
    (is (= :blocked (:status composite-unremediated-closure)))
    (is (nil? (get-in composite-unremediated-closure [:report :closure/root])))
    (is (= [{:challenge/root composite-upheld-challenge
             :disposition/status :upheld}]
           (get-in composite-unremediated-closure
                   [:report :closure/unresolved-dispositions])))
    (is (:valid? composite-unremediated-verification)
        (pr-str (:errors composite-unremediated-verification)))
    (is (= [:upheld :dismissed]
           (mapv :disposition/status composite-dispositions)))
    (is (= :ratified-with-dissent (:ratification/status ratification-artifact)))
    (is (= 1 (:ratification/dissent-count ratification-artifact)))
    (is (empty? (get-in composite-closure [:report :closure/unresolved-dispositions])))
    (is (= "sha256:b2311adbe6fb1a37279172e2ff5b03fff15a00fa435698d683a2af5b7b8683b9"
           (:closure/root report)))
    (is (= "sha256:e3efa4fb19eea3237a63edc6c7cee5212ba7e0cc0305421747e26a50e4d51d5b"
           (:report/root report)))
    (is (= :blocked (:status blocked-closure)))
    (is (= [:method-provenance-and-independent-verification-not-qualified]
           (get-in blocked-closure [:report :closure/blockers])))
    (is (= [:method-verification-required]
           (get-in blocked-closure [:report :closure/method-verification-errors])))
    (is (= "sha256:67236e632c15378c7083846e4c5ce966d9004d092b01a98bd23852773759d484"
           (get-in blocked-closure [:report :report/root])))
    (is (:valid? unresolved-completeness-result)
        (pr-str (:errors unresolved-completeness-result)))
    (is (:valid? unresolved-method-result-artifact)
        (pr-str (:errors unresolved-method-result-artifact)))
    (is (= :blocked (:status unresolved-closure)))
    (is (= [{:challenge/root unresolved-challenge :disposition/status :upheld}]
           (get-in unresolved-closure [:report :closure/unresolved-dispositions])))
    (is (= [:verified-remediation-or-authorized-exception-required]
           (get-in unresolved-closure [:report :closure/blockers])))
    (is (= "sha256:d4a6dd7f404ec8f986dea5c63dc35b4d1f0334ca868e6b804bafbb736b1ba48e"
           (get-in unresolved-closure [:report :report/root])))
    (is (= :blocked (:status invalid-disposition-signature-closure)))
    (is (:valid? invalid-disposition-signature-verification))
    (is (= (:completeness/root unresolved-completeness)
           (get-in invalid-disposition-signature-closure
                   [:report :closure/completeness-root])))
    (is (nil? (get-in invalid-disposition-signature-closure
                      [:report :closure/disposition-manifest-root])))
    (is (= [] (get-in invalid-disposition-signature-closure
                      [:report :closure/unresolved-dispositions])))
    (is (= [:invalid-disposition-signature]
           (get-in invalid-disposition-signature-closure
                   [:report :closure/blockers])))
    (is (= "sha256:38108fde5e7cefddd7086103c35e65edb7603f2faac3cc3768ffa4d371167efd"
           (get-in invalid-disposition-signature-closure [:report :report/root])))
    (is (= :blocked (:status invalid-disposition-manifest-signature-closure)))
    (is (:valid? invalid-disposition-manifest-signature-verification))
    (is (= (:completeness/root unresolved-completeness)
           (get-in invalid-disposition-manifest-signature-closure
                   [:report :closure/completeness-root])))
    (is (nil? (get-in invalid-disposition-manifest-signature-closure
                      [:report :closure/disposition-manifest-root])))
    (is (= [] (get-in invalid-disposition-manifest-signature-closure
                      [:report :closure/unresolved-dispositions])))
    (is (= [:invalid-disposition-manifest-signature]
           (get-in invalid-disposition-manifest-signature-closure
                   [:report :closure/blockers])))
    (is (= "sha256:cda2931d6169f1f546932bcb46b1f8aea465197581536a3003a43199cc3fa80f"
           (get-in invalid-disposition-manifest-signature-closure
                   [:report :report/root])))
    (is (= [:duplicate-alias-not-included
            :method-provenance-and-independent-verification-not-qualified]
           (get-in orphan-alias-closure [:report :closure/blockers])))
    (is (= "sha256:24e6ae2f2f2e4e8501079920f93f12938eb9b0d0747c02943fa0cbdd9b279265"
           (get-in orphan-alias-closure [:report :report/root])))
    (is (= [:method-provenance-and-independent-verification-not-qualified
            :supersession-predecessor-not-included]
           (get-in absent-predecessor-closure [:report :closure/blockers])))
    (is (= "sha256:50c28935401e1bd70bef837aa53aead7380aa33ddbcfb9f31e2572bd0c6c205e"
           (get-in absent-predecessor-closure [:report :report/root])))
    (is (= [:method-provenance-and-independent-verification-not-qualified
            :supersession-predecessor-not-prior]
           (get-in future-predecessor-closure [:report :closure/blockers])))
    (is (= "sha256:3d049620677bce25dc0cc2f62cc66c086f699ab8c0bdbf59f658b10fd347408d"
           (get-in future-predecessor-closure [:report :report/root])))
    (is (= [:method-provenance-and-independent-verification-not-qualified
            :supersession-cycle
            :supersession-predecessor-not-prior]
           (get-in cycle-closure [:report :closure/blockers])))
    (is (= "sha256:30e1cfd63a475ed978bc4e1e290e5edbae0de84ab6ab39914068caa8c4d1f423"
           (get-in cycle-closure [:report :report/root])))
    (is (= [:duplicate-included-challenge
            :method-provenance-and-independent-verification-not-qualified
            :supersession-merge]
           (get-in merge-closure [:report :closure/blockers])))
    (is (= "sha256:dd3bdeff705c1cf436c172715caa19e70ef2b2b2c2ad95eb8c09c8e11dc977eb"
           (get-in merge-closure [:report :report/root])))
    (is (= :blocked (:status malformed-method-closure)))
    (is (= [{:method-verification-invalid nil
             :errors [:invalid-fields :unsupported-schema :invalid-root
                      :invalid-verification-class :invalid-status :invalid-limitations
                      :root-mismatch :method-case-policy-binding-mismatch]}]
           (get-in malformed-method-closure
                   [:report :closure/method-verification-errors])))
    (is (= [:method-provenance-and-independent-verification-not-qualified
            :verified-remediation-or-authorized-exception-required]
           (get-in malformed-method-closure [:report :closure/blockers])))
    (is (= "sha256:a8f8012635b0cea40b7fc8c95ac990c04ec4577ae08d9f1dcb14ae0be1c5641b"
           (get-in malformed-method-closure [:report :report/root])))
    (is (= :blocked (:status duplicate-malformed-method-closure)))
    (is (= [:duplicate-method-verification
            {:method-verification-invalid nil
             :errors [:malformed-method-replay-input
                      :method-case-policy-binding-mismatch]}
            {:method-verification-invalid nil
             :errors [:malformed-method-replay-input
                      :method-case-policy-binding-mismatch]}]
           (get-in duplicate-malformed-method-closure
                   [:report :closure/method-verification-errors])))
    (is (= [:method-provenance-and-independent-verification-not-qualified]
           (get-in duplicate-malformed-method-closure [:report :closure/blockers])))
    (is (= "sha256:3acc0003034d28db5d5443bfd58b124862a1a6f4f0bc76e8e54bfe841d1d7780"
           (get-in duplicate-malformed-method-closure [:report :report/root])))
    (is (= :blocked (:status substituted-ratification-closure)))
    (is (:valid? substituted-ratification-verification))
    (is (nil? (get-in substituted-ratification-closure
                      [:report :closure/ratification-root])))
    (is (= [:ratification-mismatch :ratification-root-mismatch]
           (get-in substituted-ratification-closure [:report :closure/blockers])))
    (is (= "sha256:93ff69b574bcf422499b81ac02cd66879e464fc519d88844622a2aa997c69560"
           (get-in substituted-ratification-closure [:report :report/root])))
    (is (:valid? missing-ratification-artifact-verification))
    (is (= [:missing-ratification-inputs]
           (get-in missing-ratification-artifact-closure [:report :closure/blockers])))
    (is (= "sha256:65aedeb3e4e7bf1a8f0d429958ccedad2cb4d686818a81ee66be8d9f903d1d93"
           (get-in missing-ratification-artifact-closure [:report :report/root])))
    (is (= :blocked (:status incomplete-ratification-closure)))
    (is (:valid? incomplete-ratification-verification))
    (is (nil? (get-in incomplete-ratification-closure
                      [:report :closure/ratification-root])))
    (is (= [:policy-empty-eligible-principals
            :policy-invalid-challenge-policy
            :policy-invalid-dissent-policy
            :policy-invalid-eligible-principals
            :policy-invalid-policy-authority-root
            :policy-invalid-policy-id
            :policy-invalid-threshold
            :policy-unsupported-policy-schema
            :target-policy-mismatch]
           (get-in incomplete-ratification-closure [:report :closure/blockers])))
    (is (= "sha256:1a2e5953ab2fda039b91bf9a71cca9afd215f28ec41d2652939093fad81d6fe0"
           (get-in incomplete-ratification-closure [:report :report/root])))
    (is (= :blocked (:status substituted-persisted-completeness-closure)))
    (is (:valid? substituted-persisted-completeness-verification))
    (is (nil? (get-in substituted-persisted-completeness-closure
                      [:report :closure/completeness-root])))
    (is (nil? (get-in substituted-persisted-completeness-closure
                      [:report :closure/disposition-manifest-root])))
    (is (= [:completeness-artifact-mismatch]
           (get-in substituted-persisted-completeness-closure
                   [:report :closure/blockers])))
    (is (= "sha256:0d4a405bd73b7f4955e89a3f72e5731b8e5966d0431482d07a709be0f7543071"
           (get-in substituted-persisted-completeness-closure [:report :report/root])))
    (is (:valid? missing-persisted-completeness-verification))
    (is (= (:report substituted-persisted-completeness-closure)
           (:report missing-persisted-completeness-closure)))
    (is (= :blocked (:status mismatched-cutoff-closure)))
    (is (:valid? mismatched-cutoff-verification))
    (is (nil? (get-in mismatched-cutoff-closure
                      [:report :closure/disposition-manifest-root])))
    (is (= [:disposition-cutoff-sequence-mismatch]
           (get-in mismatched-cutoff-closure [:report :closure/blockers])))
    (is (= "sha256:4ad6950db4dce82c125c175ed974b72f0def0792fb4ee94d5755fc28b139373a"
           (get-in mismatched-cutoff-closure [:report :report/root])))
    (is (= :blocked (:status extra-disposition-closure)))
    (is (:valid? extra-disposition-verification))
    (is (nil? (get-in extra-disposition-closure
                      [:report :closure/disposition-manifest-root])))
    (is (= [:manifest-disposition-order-mismatch
            :manifest-disposition-set-mismatch]
           (get-in extra-disposition-closure [:report :closure/blockers])))
    (is (= :blocked (:status duplicate-disposition-closure)))
    (is (:valid? duplicate-disposition-verification))
    (is (nil? (get-in duplicate-disposition-closure
                      [:report :closure/disposition-manifest-root])))
    (is (= [:invalid-disposition-root-list]
           (get-in duplicate-disposition-closure [:report :closure/blockers])))
    (is (= "sha256:f1431dc934c802a518473d2f4189cf13e8120ed6bff7787f96b02e5cd2f68ad6"
           (get-in duplicate-disposition-closure [:report :report/root])))
    (is (= :blocked (:status malformed-disposition-root-closure)))
    (is (:valid? malformed-disposition-root-verification))
    (is (nil? (get-in malformed-disposition-root-closure
                      [:report :closure/disposition-manifest-root])))
    (is (= [:invalid-disposition-root-list]
           (get-in malformed-disposition-root-closure [:report :closure/blockers])))
    (is (= "sha256:f1431dc934c802a518473d2f4189cf13e8120ed6bff7787f96b02e5cd2f68ad6"
           (get-in malformed-disposition-root-closure [:report :report/root])))
    (is (= :blocked (:status mismatched-method-closure)))
    (is (= [{:method-verification-invalid
             (:method/root (:artifact unresolved-method-result-artifact))
             :errors [:observed-result-root-mismatch :persisted-status-mismatch]}]
           (get-in mismatched-method-closure
                   [:report :closure/method-verification-errors])))
    (is (= [:method-provenance-and-independent-verification-not-qualified
            :verified-remediation-or-authorized-exception-required]
           (get-in mismatched-method-closure [:report :closure/blockers])))
    (is (= "sha256:700d4baf423a86f4d8e1ab945e96741627cfe5690c09ceb7ce4c86c9db43e107"
           (get-in mismatched-method-closure [:report :report/root])))
    (is (= :blocked (:status tampered-completeness-closure)))
    (is (nil? (get-in tampered-completeness-closure
                      [:report :closure/completeness-root])))
    (is (= [:closure-register-cutoff-root-mismatch
            :closure-register-unauthorized-or-invalid-signature]
           (get-in tampered-completeness-closure [:report :closure/blockers])))
    (is (= "sha256:49db98ca39514bd8decdf0a8806844f9a449ee8eb4c86e68d08175cb31d1aebf"
           (get-in tampered-completeness-closure [:report :report/root])))
    (is (= :blocked (:status missing-intake-closure)))
    (is (= [:closure-register-cutoff-count-mismatch
            :closure-register-cutoff-root-mismatch]
           (get-in missing-intake-closure [:report :closure/blockers])))
    (is (= "sha256:3522a38b1afc55d25b87132af23de3775fb0a5c3fcec0a96130d5781cbc122b3"
           (get-in missing-intake-closure [:report :report/root])))
    (is (= :blocked (:status omitted-intake-closure)))
    (is (= [:closure-register-cutoff-count-mismatch
            :closure-register-missing-required-source-history]
           (get-in omitted-intake-closure [:report :closure/blockers])))
    (is (= "sha256:c18acf210a2981ad44cb8ef3c3a14dc21ae8d7dd98ef685bac571d46b4c6ae76"
           (get-in omitted-intake-closure [:report :report/root])))
    (is (= [:closure-register-cutoff-count-mismatch
            :closure-register-missing-required-source-history]
           (get-in malformed-history-closure [:report :closure/blockers])))
    (is (= "sha256:c18acf210a2981ad44cb8ef3c3a14dc21ae8d7dd98ef685bac571d46b4c6ae76"
           (get-in malformed-history-closure [:report :report/root])))
    (is (= :blocked (:status undeclared-history-closure)))
    (is (= [:undeclared-source-history]
           (get-in undeclared-history-closure [:report :closure/blockers])))
    (is (= "sha256:897c6336a15019f8afb1c222dfad49718b2cf22d11c7bf600cc76c57e364aa55"
           (get-in undeclared-history-closure [:report :report/root])))
    (is (= :blocked (:status replaced-history-closure)))
    (is (= [:closure-register-cutoff-count-mismatch
            :closure-register-missing-required-source-history
            :undeclared-source-history]
           (get-in replaced-history-closure [:report :closure/blockers])))
    (is (= "sha256:238bc2a2b0cce03611ddea1e535286fec27afa58c2c4b959ec406f02895cff10"
           (get-in replaced-history-closure [:report :report/root])))
    (is (= :blocked (:status malformed-intake-closure)))
    (is (= [:closure-register-cutoff-root-mismatch
            :closure-register-event-root-mismatch
            :closure-register-invalid-event-fields]
           (get-in malformed-intake-closure [:report :closure/blockers])))
    (is (= "sha256:e9088cda4c1502edb095de10c982a21394c25e34945a89e863422a771d34de9f"
           (get-in malformed-intake-closure [:report :report/root])))
    (is (= [:closure-register-cutoff-root-mismatch
            :closure-register-event-root-mismatch]
           (get-in wrong-intake-event-root-closure [:report :closure/blockers])))
    (is (= "sha256:e0a6ae4cd86b410923bd971b51be2fec97d47dfe3f3752011e23107272c727b7"
           (get-in wrong-intake-event-root-closure [:report :report/root])))
    (is (= [:closure-register-cutoff-root-mismatch
            :closure-register-event-root-mismatch
            :closure-register-invalid-classification]
           (get-in invalid-classification-closure [:report :closure/blockers])))
    (is (= "sha256:bbd9d4e2dddc04b48157400da5451ce30166dd9bf518680b96e00483fd896f57"
           (get-in invalid-classification-closure [:report :report/root])))
    (is (= [:closure-register-cutoff-root-mismatch
            :closure-register-event-root-mismatch
            :closure-register-predecessor-mismatch]
           (get-in predecessor-mismatch-closure [:report :closure/blockers])))
    (is (= "sha256:35ee00538412c98bcf481b94de74529bbd5ff63572c5ccdc24b0ce8d05a95262"
           (get-in predecessor-mismatch-closure [:report :report/root])))
    (is (= [:closure-register-cutoff-root-mismatch
            :closure-register-event-root-mismatch
            :closure-register-out-of-scope-entry-not-excluded]
           (get-in out-of-scope-closure [:report :closure/blockers])))
    (is (= "sha256:9128fe0269253f3085444c15bd56d76686e3ee68b61c3ad696b479b7be49c95c"
           (get-in out-of-scope-closure [:report :report/root])))
    (is (= [:closure-register-cutoff-root-mismatch
            :closure-register-event-root-mismatch
            :closure-register-unsupported-event-schema]
           (get-in unsupported-event-schema-closure [:report :closure/blockers])))
    (is (= "sha256:28044e72ac67bea434edae5f95e475ba282495cb9a050e08171160529a32e31e"
           (get-in unsupported-event-schema-closure [:report :report/root])))
    (is (= [:closure-register-cutoff-root-mismatch
            :closure-register-event-root-mismatch
            :closure-register-foreign-source]
           (get-in foreign-source-closure [:report :closure/blockers])))
    (is (= "sha256:a72a0e8090199d49ef24ee5cc9d57c8564b9080e7de564a205e89d5059c872b3"
           (get-in foreign-source-closure [:report :report/root])))
    (is (= [:closure-register-cutoff-root-mismatch
            :closure-register-event-root-mismatch
            :closure-register-invalid-key-id]
           (get-in invalid-key-id-closure [:report :closure/blockers])))
    (is (= "sha256:d7aaaa56185240af8b8ffba52c7849ad3b2a47b915cdf44f165511015c120a3d"
           (get-in invalid-key-id-closure [:report :report/root])))
    (is (= [:closure-register-cutoff-root-mismatch
            :closure-register-missing-signature]
           (get-in missing-signature-closure [:report :closure/blockers])))
    (is (= "sha256:e1c9d1ad20f73578663752b8841f52ffd58535477de68ce49e76717eb8c4db14"
           (get-in missing-signature-closure [:report :report/root])))
    (is (= [:closure-register-cutoff-root-mismatch
            :closure-register-event-root-mismatch
            :closure-register-foreign-source
            :closure-register-invalid-classification
            :closure-register-invalid-event-fields
            :closure-register-invalid-key-id
            :closure-register-invalid-target-root
            :closure-register-missing-signature
            :closure-register-predecessor-mismatch
            :closure-register-sequence-gap-or-reordering
            :closure-register-unsupported-event-schema]
           (get-in malformed-event-shape-closure [:report :closure/blockers])))
    (is (= "sha256:9a96f83e2702b2d614f0abf34eaf6eb6031d2a64e700ddf81b5c09fb8b4f992c"
           (get-in malformed-event-shape-closure [:report :report/root])))
    (is (= [:closure-register-cutoff-root-mismatch
            :closure-register-event-root-mismatch
            :closure-register-invalid-event-fields
            :closure-register-missing-challenge-root]
           (get-in missing-challenge-root-closure [:report :closure/blockers])))
    (is (= "sha256:8a44054c83f066b84e188834adf3b8efa7f49381abe15df7d41d1bf537fb2f80"
           (get-in missing-challenge-root-closure [:report :report/root])))
    (is (= :blocked (:status substituted-policy-closure)))
    (is (:valid? substituted-policy-verification))
    (is (= (:completeness/root completeness)
           (get-in substituted-policy-closure
                   [:report :closure/completeness-root])))
    (is (= [:untrusted-policy-or-authority-root]
           (get-in substituted-policy-closure [:report :closure/blockers])))
    (is (= [(:method/root (:artifact method-result-artifact))]
           (get-in substituted-policy-closure
                   [:report :closure/method-verification-roots])))
    (is (= "sha256:3dd653194f4e1c8ee5782791c1f5955937c99a8fc2fa3e52cded7368447cdcaa"
           (get-in substituted-policy-closure [:report :report/root])))
    (is (= :blocked (:status substituted-authority-closure)))
    (is (:valid? substituted-authority-verification))
    (is (= (:completeness/root completeness)
           (get-in substituted-authority-closure
                   [:report :closure/completeness-root])))
    (is (= [:untrusted-policy-or-authority-root]
           (get-in substituted-authority-closure [:report :closure/blockers])))
    (is (= [(:method/root (:artifact method-result-artifact))]
           (get-in substituted-authority-closure
                   [:report :closure/method-verification-roots])))
    (is (= "sha256:3dd653194f4e1c8ee5782791c1f5955937c99a8fc2fa3e52cded7368447cdcaa"
           (get-in substituted-authority-closure [:report :report/root])))
    (is (= :blocked (:status tampered-policy-closure)))
    (is (:valid? tampered-policy-verification))
    (is (nil? (get-in tampered-policy-closure [:report :closure/completeness-root])))
    (is (= [:method-provenance-and-independent-verification-not-qualified
            :policy-root-mismatch
            :untrusted-policy-or-authority-root]
           (get-in tampered-policy-closure [:report :closure/blockers])))
    (is (= "sha256:49b00ec42fa705cfbc5f0b52b8425bfb2b396c207ca0a724edc111a2248013f5"
           (get-in tampered-policy-closure [:report :report/root])))
    (is (= :blocked (:status malformed-policy-closure)))
    (is (:valid? malformed-policy-verification))
    (is (nil? (get-in malformed-policy-closure [:report :closure/completeness-root])))
    (is (= [:invalid-policy-fields
            :method-provenance-and-independent-verification-not-qualified]
           (get-in malformed-policy-closure [:report :closure/blockers])))
    (is (= "sha256:2eaab00e71194cb3293588d4419fce471b17ecd98199d3a7990b18a90cd33fab"
           (get-in malformed-policy-closure [:report :report/root])))
    (is (= :blocked (:status unsupported-policy-closure)))
    (is (:valid? unsupported-policy-verification))
    (is (nil? (get-in unsupported-policy-closure
                      [:report :closure/completeness-root])))
    (is (= [:method-provenance-and-independent-verification-not-qualified
            :unsupported-policy-schema]
           (get-in unsupported-policy-closure [:report :closure/blockers])))
    (is (= "sha256:0ceb567426802fe431d5b7a0b61715b1c6ed28d31ae05781ec781d475898ec2c"
           (get-in unsupported-policy-closure [:report :report/root])))
    (is (= :blocked (:status invalid-source-policy-closure)))
    (is (:valid? invalid-source-policy-verification))
    (is (nil? (get-in invalid-source-policy-closure
                      [:report :closure/completeness-root])))
    (is (= [:invalid-source-policy
            :method-provenance-and-independent-verification-not-qualified]
           (get-in invalid-source-policy-closure [:report :closure/blockers])))
    (is (= "sha256:eb031368b821aada4a31d42316030a288635adfd96c1ee59f586141b5a85b8de"
           (get-in invalid-source-policy-closure [:report :report/root])))
    (is (= :blocked (:status invalid-policy-method-root-closure)))
    (is (:valid? invalid-policy-method-root-verification))
    (is (nil? (get-in invalid-policy-method-root-closure
                      [:report :closure/completeness-root])))
    (is (= [:invalid-policy-method-root
            :method-provenance-and-independent-verification-not-qualified]
           (get-in invalid-policy-method-root-closure [:report :closure/blockers])))
    (is (= "sha256:62e5a46c90518e91db9704f563fed4ee310a6712f21a2c8063b26d7f0a0fb651"
           (get-in invalid-policy-method-root-closure [:report :report/root])))
    (is (= :blocked (:status empty-source-universe-closure)))
    (is (:valid? empty-source-universe-verification))
    (is (nil? (get-in empty-source-universe-closure
                      [:report :closure/completeness-root])))
    (is (= [:empty-or-invalid-required-source-universe
            :method-provenance-and-independent-verification-not-qualified
            :undeclared-source-history]
           (get-in empty-source-universe-closure [:report :closure/blockers])))
    (is (= "sha256:7fd01a227f7d1eced389d32daae806440915be0b0d134fb7f882434fc1d896b3"
           (get-in empty-source-universe-closure [:report :report/root])))
    (is (= :blocked (:status multi-source-failure-closure)))
    (is (:valid? multi-source-failure-verification))
    (is (nil? (get-in multi-source-failure-closure
                      [:report :closure/completeness-root])))
    (is (= [:closure-register-b-cutoff-count-mismatch
            :closure-register-b-missing-required-source-history
            :closure-register-cutoff-count-mismatch
            :closure-register-missing-required-source-history
            :method-provenance-and-independent-verification-not-qualified]
           (get-in multi-source-failure-closure [:report :closure/blockers])))
    (is (= "sha256:a27514dd87aa40f2c7156209a7a5e3e3b55ade41f66240eb61bf4b37ecbcb0eb"
           (get-in multi-source-failure-closure [:report :report/root])))
    (is (= :blocked (:status noncanonical-multi-source-closure)))
    (is (:valid? noncanonical-multi-source-verification))
    (is (nil? (get-in noncanonical-multi-source-closure
                      [:report :closure/completeness-root])))
    (is (= [:method-provenance-and-independent-verification-not-qualified
            :noncanonical-source-order]
           (get-in noncanonical-multi-source-closure [:report :closure/blockers])))
    (is (= "sha256:44caf3d1e5cec1d7642cf3b50af29e6ad9b7ac46070cf08ca84194972c47e8b5"
           (get-in noncanonical-multi-source-closure [:report :report/root])))
    (is (= :blocked (:status duplicate-multi-source-closure)))
    (is (:valid? duplicate-multi-source-verification))
    (is (nil? (get-in duplicate-multi-source-closure
                      [:report :closure/completeness-root])))
    (is (= [:duplicate-source-id
            :method-provenance-and-independent-verification-not-qualified]
           (get-in duplicate-multi-source-closure [:report :closure/blockers])))
    (is (= "sha256:c143cd08f005e17fee9099bb70b208fb4a5196f46212ac7efb7092094a2b5a87"
           (get-in duplicate-multi-source-closure [:report :report/root])))
    (is (= :blocked (:status combined-invalid-multi-source-closure)))
    (is (:valid? combined-invalid-multi-source-verification))
    (is (nil? (get-in combined-invalid-multi-source-closure
                      [:report :closure/completeness-root])))
    (is (= [:invalid-source-policy
            :method-provenance-and-independent-verification-not-qualified
            :noncanonical-source-order]
           (get-in combined-invalid-multi-source-closure [:report :closure/blockers])))
    (is (= "sha256:c14fbe35a05876fb66a224d20cbe03bdce4f2d628d8585f46418fab8a58bacd7"
           (get-in combined-invalid-multi-source-closure [:report :report/root])))
    (is (= :blocked (:status multi-source-malformed-map-closure)))
    (is (:valid? multi-source-malformed-map-verification))
    (is (= [:closure-register-b-cutoff-count-mismatch
            :closure-register-b-missing-required-source-history
            :closure-register-cutoff-count-mismatch
            :closure-register-missing-required-source-history
            :invalid-source-history-map
            :method-provenance-and-independent-verification-not-qualified]
           (get-in multi-source-malformed-map-closure [:report :closure/blockers])))
    (is (= "sha256:a92c7f4c85a0381720f70137fb5875506c4b2d4c8d3a00764bce8a996f9dacf0"
           (get-in multi-source-malformed-map-closure [:report :report/root])))
    (is (= :blocked (:status multi-source-malformed-map-remediation-closure)))
    (is (:valid? multi-source-malformed-map-remediation-verification))
    (is (nil? (get-in multi-source-malformed-map-remediation-closure
                      [:report :closure/remediation-verification-errors 0
                       :remediation-verification-invalid])))
    (is (= "sha256:e6c2f5031deddd006a9685cbe1d3cef712e284d57771e7f0f1420471c2b08e06"
           (get-in multi-source-malformed-map-remediation-closure
                   [:report :report/root])))
    (is (= :blocked (:status multi-source-replaced-history-closure)))
    (is (:valid? multi-source-replaced-history-verification))
    (is (nil? (get-in multi-source-replaced-history-closure
                      [:report :closure/completeness-root])))
    (is (= [:closure-register-b-cutoff-count-mismatch
            :closure-register-b-missing-required-source-history
            :closure-register-cutoff-count-mismatch
            :closure-register-missing-required-source-history
            :method-provenance-and-independent-verification-not-qualified
            :undeclared-source-history]
           (get-in multi-source-replaced-history-closure
                   [:report :closure/blockers])))
    (is (= "sha256:4fff36d321d4b584b68a89d8c48e19f0c05cbe19e31919ed23bb13ee00abf12b"
           (get-in multi-source-replaced-history-closure [:report :report/root])))
    (is (= :blocked (:status malformed-history-map-closure)))
    (is (:valid? malformed-history-map-verification))
    (is (nil? (get-in malformed-history-map-closure
                      [:report :closure/completeness-root])))
    (is (= [:closure-register-missing-required-source-history
            :invalid-source-history-map]
           (get-in malformed-history-map-closure [:report :closure/blockers])))
    (is (= "sha256:ea713fbafb99df0c6125cc1ba97286ec01a3f803f9158c1f8febc42e56f2b38a"
           (get-in malformed-history-map-closure [:report :report/root])))
    (is (= :blocked (:status malformed-exception-closure)))
    (is (= [{:accepted-risk-exception-invalid nil
             :errors [:untrusted-exception-authority-root
                      :invalid-accepted-risk-fields
                      :unsupported-accepted-risk-schema
                      :accepted-risk-policy-mismatch
                      :accepted-risk-target-mismatch
                      :accepted-risk-completeness-mismatch
                      :accepted-risk-unknown-challenge
                      :accepted-risk-not-bound-to-unresolved-disposition
                      :accepted-risk-expired-or-invalid-sequence
                      :invalid-exception-impact-root
                      :invalid-exception-affected-scope-root
                      :invalid-exception-evidence-roots
                      :invalid-exception-limitations-root
                      :invalid-exception-review-condition-root
                      :exception-requires-two-of-three-approvals
                      :accepted-risk-root-mismatch]}]
           (get-in malformed-exception-closure
                   [:report :closure/accepted-risk-exception-errors])))
    (is (= [:accepted-risk-exception-verification-failed]
           (get-in malformed-exception-closure [:report :closure/blockers])))
    (is (= "sha256:97ed81b29aa2e350398777b1a8b7b53c64caf345674ae1dd5d2a55163d6b249d"
           (get-in malformed-exception-closure [:report :report/root])))
    (is (= [:duplicate-accepted-risk-exception]
           (take 1 (get-in duplicate-malformed-exception-closure
                           [:report :closure/accepted-risk-exception-errors]))))
    (is (= 3 (count (get-in duplicate-malformed-exception-closure
                            [:report :closure/accepted-risk-exception-errors]))))
    (is (= [:accepted-risk-exception-verification-failed]
           (get-in duplicate-malformed-exception-closure [:report :closure/blockers])))
    (is (= :blocked (:status duplicate-malformed-exception-closure)))
    (is (= "sha256:8f29d36b4f07349dcc1c7628d37460baf33db410b17ca25cbbc247f3957da1e5"
           (get-in duplicate-malformed-exception-closure [:report :report/root])))
    (is (= :blocked (:status malformed-empty-exception-closure)))
    (is (= [{:accepted-risk-exception-invalid nil
             :errors [:untrusted-exception-authority-root
                      :invalid-accepted-risk-fields
                      :unsupported-accepted-risk-schema
                      :accepted-risk-policy-mismatch
                      :accepted-risk-target-mismatch
                      :accepted-risk-completeness-mismatch
                      :accepted-risk-unknown-challenge
                      :accepted-risk-not-bound-to-unresolved-disposition
                      :accepted-risk-expired-or-invalid-sequence
                      :invalid-exception-impact-root
                      :invalid-exception-affected-scope-root
                      :invalid-exception-evidence-roots
                      :invalid-exception-limitations-root
                      :invalid-exception-review-condition-root
                      :exception-requires-two-of-three-approvals
                      :accepted-risk-root-mismatch]}]
           (get-in malformed-empty-exception-closure
                   [:report :closure/accepted-risk-exception-errors])))
    (is (= "sha256:97ed81b29aa2e350398777b1a8b7b53c64caf345674ae1dd5d2a55163d6b249d"
           (get-in malformed-empty-exception-closure [:report :report/root])))
    (is (= :blocked (:status malformed-remediation-closure)))
    (is (= [{:remediation-verification-invalid nil
             :errors [:malformed-remediation-replay-input
                      :remediation-case-binding-mismatch]}]
           (get-in malformed-remediation-closure
                   [:report :closure/remediation-verification-errors])))
    (is (= [:remediation-verification-failed]
           (get-in malformed-remediation-closure [:report :closure/blockers])))
    (is (= "sha256:b6fda5dc155c663d62cd573aff0fb07f0d5c91f34f6aadf121fb2c866340955a"
           (get-in malformed-remediation-closure [:report :report/root])))
    (is (= [:duplicate-remediation-verification
            {:remediation-verification-invalid nil
             :errors [:malformed-remediation-replay-input
                      :remediation-case-binding-mismatch]}
            {:remediation-verification-invalid nil
             :errors [:malformed-remediation-replay-input
                      :remediation-case-binding-mismatch]}]
           (get-in duplicate-malformed-remediation-closure
                   [:report :closure/remediation-verification-errors])))
    (is (= [:remediation-verification-failed]
           (get-in duplicate-malformed-remediation-closure
                   [:report :closure/blockers])))
    (is (= :blocked (:status duplicate-malformed-remediation-closure)))
    (is (= "sha256:7a3db420e77a0332e684cebad0a7127edddf1ee54f5a0d0462c2fe6edc994778"
           (get-in duplicate-malformed-remediation-closure [:report :report/root])))
    (is (= [{:remediation-verification-invalid nil
             :errors [:invalid-fields :unsupported-schema :invalid-outcome-kind
                      :invalid-root :invalid-status :invalid-limitations :root-mismatch
                      :remediation-case-binding-mismatch]}]
           (get-in malformed-remediation-artifact-closure
                   [:report :closure/remediation-verification-errors])))
    (is (= [:remediation-verification-failed]
           (get-in malformed-remediation-artifact-closure
                   [:report :closure/blockers])))
    (is (= "sha256:43f611a11e3fe995ee6c809bc9f9b6516ec69b4f969ea605ec21b9b5be657f82"
           (get-in malformed-remediation-artifact-closure [:report :report/root])))
    (is (= [{:remediation-verification-invalid
             (:remediation/challenge-root unavailable-replay-artifact)
             :errors [:evidence-or-verifier-binding-invalid
                      :remediation-case-binding-mismatch]}]
           (get-in unavailable-replay-closure
                   [:report :closure/remediation-verification-errors])))
    (is (= [:remediation-verification-failed]
           (get-in unavailable-replay-closure [:report :closure/blockers])))
    (is (= "sha256:27300b2da513408803cdd99fcdd6ca16e373f345087b7c1010806c21831be0f5"
           (get-in unavailable-replay-closure [:report :report/root])))
    (is (= [{:remediation-verification-invalid
             (:remediation/challenge-root unavailable-replay-artifact)
             :errors [:malformed-remediation-replay-input
                      :remediation-case-binding-mismatch]}]
           (get-in malformed-remediation-evidence-closure
                   [:report :closure/remediation-verification-errors])))
    (is (= "sha256:db85c9b12ef5fc78e47be08438b39d1a0464411001461724161aa40fd489ad52"
           (get-in malformed-remediation-evidence-closure [:report :report/root])))
    (is (= [{:remediation-verification-invalid
             (:remediation/challenge-root malformed-effect-artifact)
             :errors [:malformed-remediation-replay-input
                      :remediation-case-binding-mismatch]}]
           (get-in malformed-effect-closure
                   [:report :closure/remediation-verification-errors])))
    (is (= "sha256:8c85fbe329d55c0f88f6cdc9ef032fc814fb58ef628d9402da4c01e246393a18"
           (get-in malformed-effect-closure [:report :report/root])))))

(deftest supersession-disposition-must-match-signed-intake-lineage
  (let [key (key-pair!)
        target (root "supersession-target")
        genesis (root "supersession-genesis")
        old-challenge (root "old-challenge")
        new-challenge (root "new-challenge")
        old-event (resolution/sign-intake-event
                   {:source-id "challenge-register" :sequence 1 :previous-root genesis
                    :target-root target :classification :included
                    :challenge-root old-challenge :key-id "review-key"
                    :private-key-path (:private-path key)})
        link-1 (resolution/intake-link-root "challenge-register" 1 genesis
                                            (:event/root old-event))
        new-event (resolution/sign-intake-event
                   {:source-id "challenge-register" :sequence 2 :previous-root link-1
                    :target-root target :classification :included
                    :challenge-root new-challenge
                    :supersedes-challenge-root old-challenge :key-id "review-key"
                    :private-key-path (:private-path key)})
        cutoff (resolution/intake-link-root "challenge-register" 2 link-1
                                            (:event/root new-event))
        reviewer (root "supersession-reviewer")
        authorities (resolution/build-authority-set
                     [{:authority/principal-root reviewer :authority/key-id "reviewer-key"
                       :authority/role :disposition-reviewer
                       :authority/allowed-dispositions [:dismissed :superseded]
                       :authority/challenge-roots []
                       :authority/public-key-content (:public key)
                       :authority/valid-from-sequence 0
                       :authority/revoked-from-sequence nil}])
        policy (policy-with-authority! target [(source-policy genesis 2 cutoff key)]
                                       (:authority/root authorities))
        completeness-inputs {:policy policy :trusted-policy-root (:policy/root policy)
                             :histories {"challenge-register" [old-event new-event]}}
        completeness (:artifact (resolution/verify-challenge-completeness completeness-inputs))
        disposition
        (resolution/sign-disposition
         {:policy-root (:policy/root policy) :authority-root (:authority/root authorities)
          :target-root target :completeness-root (:completeness/root completeness)
          :challenge-root old-challenge :status :superseded
          :sequence 1
          :reason-code :review/replaced-by-successor
          :explanation-root (root "supersession-explanation")
          :evidence-roots [(root "supersession-evidence")]
          :authority-role :disposition-reviewer :principal-root reviewer
          :key-id "reviewer-key" :superseded-by-challenge-root new-challenge
          :private-key-path (:private-path key)})
        successor-disposition
        (resolution/sign-disposition
         {:policy-root (:policy/root policy) :authority-root (:authority/root authorities)
          :target-root target :completeness-root (:completeness/root completeness)
          :challenge-root new-challenge :status :dismissed
          :sequence 2
          :reason-code :review/successor-evaluated
          :explanation-root (root "successor-explanation")
          :evidence-roots [(root "successor-evidence")]
          :authority-role :disposition-reviewer :principal-root reviewer
          :key-id "reviewer-key" :private-key-path (:private-path key)})
        manifest (resolution/sign-disposition-manifest
                  {:policy-root (:policy/root policy) :target-root target
                   :authority-root (:authority/root authorities)
                   :completeness-root (:completeness/root completeness)
                   :cutoff-label "supersession-round-final"
                   :disposition-roots [(:disposition/root disposition)
                                       (:disposition/root successor-disposition)]
                   :principal-root reviewer :key-id "reviewer-key"
                   :private-key-path (:private-path key)})
        input {:policy policy :trusted-policy-root (:policy/root policy)
               :completeness completeness :completeness-inputs completeness-inputs
               :authority-set authorities :trusted-authority-root (:authority/root authorities)
               :dispositions [disposition successor-disposition]
               :manifest manifest :trusted-manifest-root (:manifest/root manifest)}
        valid (resolution/verify-disposition-set input)
        invalid-disposition (resolution/sign-disposition
                             {:policy-root (:policy/root policy) :authority-root (:authority/root authorities)
                              :target-root target :completeness-root (:completeness/root completeness)
                              :challenge-root old-challenge :status :superseded
                              :sequence 1
                              :reason-code :review/wrong-successor
                              :explanation-root (root "wrong-successor-explanation")
                              :evidence-roots [(root "wrong-successor-evidence")]
                              :authority-role :disposition-reviewer :principal-root reviewer
                              :key-id "reviewer-key" :superseded-by-challenge-root old-challenge
                              :private-key-path (:private-path key)})]
    (is (:valid? valid))
    (is (= [{:challenge/root new-challenge
             :supersedes/challenge-root old-challenge
             :event/root (:event/root new-event)}]
           (:completeness/supersession-links completeness)))
    (is (some #{:invalid-supersession-target}
              (:errors (resolution/verify-disposition-set
                        (assoc input :dispositions [invalid-disposition successor-disposition])))))
    (is (some #{:missing-disposition-evidence}
              (:errors (resolution/verify-disposition-set
                        (assoc input :dispositions
                               [(assoc disposition :disposition/evidence-roots [])
                                successor-disposition])))))))

(deftest completeness-rejects-forked-supersession-lineage
  (let [key (key-pair!)
        target (root "forked-supersession-target")
        genesis (root "forked-supersession-genesis")
        challenges [(root "forked-supersession-old")
                    (root "forked-supersession-successor-a")
                    (root "forked-supersession-successor-b")]
        events
        (loop [remaining (map-indexed vector challenges)
               previous genesis
               result []]
          (if-let [[index challenge] (first remaining)]
            (let [event (resolution/sign-intake-event
                         {:source-id "challenge-register"
                          :sequence (inc index)
                          :previous-root previous
                          :target-root target
                          :classification :included
                          :challenge-root challenge
                          :supersedes-challenge-root (when (pos? index) (first challenges))
                          :key-id "review-key"
                          :private-key-path (:private-path key)})
                  next-head (resolution/intake-link-root "challenge-register"
                                                         (inc index) previous
                                                         (:event/root event))]
              (recur (next remaining) next-head (conj result event)))
            result))
        link-1 (resolution/intake-link-root "challenge-register" 1 genesis
                                            (:event/root (first events)))
        link-2 (resolution/intake-link-root "challenge-register" 2 link-1
                                            (:event/root (second events)))
        cutoff (resolution/intake-link-root "challenge-register" 3 link-2
                                            (:event/root (nth events 2)))
        policy (policy! target [(source-policy genesis 3 cutoff key)])
        result (resolution/verify-challenge-completeness
                {:policy policy :trusted-policy-root (:policy/root policy)
                 :histories {"challenge-register" events}})]
    (is (false? (:valid? result)))
    (is (= [:supersession-fork] (:errors result)))
    (is (not (contains? (:report result) :completeness/root)))))

(deftest completeness-rejects-supersession-of-a-future-challenge
  (let [key (key-pair!)
        target (root "future-supersession-target")
        genesis (root "future-supersession-genesis")
        predecessor (root "future-supersession-predecessor")
        successor (root "future-supersession-successor")
        first-event (resolution/sign-intake-event
                     {:source-id "challenge-register" :sequence 1 :previous-root genesis
                      :target-root target :classification :included
                      :challenge-root successor :supersedes-challenge-root predecessor
                      :key-id "review-key" :private-key-path (:private-path key)})
        link-1 (resolution/intake-link-root "challenge-register" 1 genesis
                                            (:event/root first-event))
        second-event (resolution/sign-intake-event
                      {:source-id "challenge-register" :sequence 2 :previous-root link-1
                       :target-root target :classification :included
                       :challenge-root predecessor
                       :key-id "review-key" :private-key-path (:private-path key)})
        cutoff (resolution/intake-link-root "challenge-register" 2 link-1
                                            (:event/root second-event))
        policy (policy! target [(source-policy genesis 2 cutoff key)])
        result (resolution/verify-challenge-completeness
                {:policy policy :trusted-policy-root (:policy/root policy)
                 :histories {"challenge-register" [first-event second-event]}})]
    (is (false? (:valid? result)))
    (is (= [:supersession-predecessor-not-prior] (:errors result)))
    (is (not (contains? (:report result) :completeness/root)))))

(deftest accepted-risk-is-separate-scoped-expiring-and-authorized
  (let [intake-key (key-pair!)
        reviewer-key (key-pair!)
        exception-keys [(key-pair!) (key-pair!) (key-pair!)]
        target (root "accepted-risk-target")
        genesis (root "accepted-risk-genesis")
        challenge (root "accepted-risk-challenge")
        event (resolution/sign-intake-event
               {:source-id "challenge-register" :sequence 1 :previous-root genesis
                :target-root target :classification :included :challenge-root challenge
                :key-id "review-key" :private-key-path (:private-path intake-key)})
        cutoff (resolution/intake-link-root "challenge-register" 1 genesis
                                            (:event/root event))
        reviewer (root "accepted-risk-reviewer")
        authorities (resolution/build-authority-set
                     [{:authority/principal-root reviewer :authority/key-id "reviewer-key"
                       :authority/role :disposition-reviewer
                       :authority/allowed-dispositions [:partially-upheld]
                       :authority/challenge-roots []
                       :authority/public-key-content (:public reviewer-key)
                       :authority/valid-from-sequence 0
                       :authority/revoked-from-sequence nil}])
        exception-principals [(root "accepted-risk-authority-a")
                              (root "accepted-risk-authority-b")
                              (root "accepted-risk-authority-c")]
        accepted-scope (root "accepted-risk-accepted-scope")
        residual-scope (root "accepted-risk-residual-scope")
        exception-authorities
        (resolution/build-exception-authority-set
         (mapv (fn [principal key index]
                 {:exception-authority/principal-root principal
                  :exception-authority/key-id (str "exception-key-" index)
                  :exception-authority/challenge-roots [challenge]
                  :exception-authority/public-key-content (:public key)
                  :exception-authority/valid-from-sequence 0
                  :exception-authority/revoked-from-sequence nil})
               exception-principals exception-keys (range 3)))
        policy (policy-with-authority! target [(source-policy genesis 1 cutoff intake-key)]
                                       (:authority/root authorities)
                                       (:exception-authority/root exception-authorities))
        completeness-inputs {:policy policy :trusted-policy-root (:policy/root policy)
                             :histories {"challenge-register" [event]}}
        completeness (:artifact (resolution/verify-challenge-completeness completeness-inputs))
        disposition (resolution/sign-disposition
                     {:policy-root (:policy/root policy)
                      :authority-root (:authority/root authorities)
                      :target-root target :completeness-root (:completeness/root completeness)
                      :challenge-root challenge :status :partially-upheld :sequence 1
                      :accepted-scope-root accepted-scope
                      :residual-scope-root residual-scope
                      :reason-code :review/risk-remains
                      :explanation-root (root "accepted-risk-disposition-explanation")
                      :evidence-roots [(root "accepted-risk-disposition-evidence")]
                      :authority-role :disposition-reviewer :principal-root reviewer
                      :key-id "reviewer-key" :private-key-path (:private-path reviewer-key)})
        manifest (resolution/sign-disposition-manifest
                  {:policy-root (:policy/root policy)
                   :authority-root (:authority/root authorities)
                   :target-root target :completeness-root (:completeness/root completeness)
                   :cutoff-label "accepted-risk-disposition-final"
                   :disposition-roots [(:disposition/root disposition)]
                   :principal-root reviewer :key-id "reviewer-key"
                   :private-key-path (:private-path reviewer-key)})
        disposition-inputs {:policy policy :trusted-policy-root (:policy/root policy)
                            :completeness completeness
                            :completeness-inputs completeness-inputs
                            :authority-set authorities
                            :trusted-authority-root (:authority/root authorities)
                            :dispositions [disposition] :manifest manifest
                            :trusted-manifest-root (:manifest/root manifest)}
        disposition-validity (resolution/verify-disposition-set disposition-inputs)
        partial-without-evidence
        (resolution/verify-disposition-set
         (assoc disposition-inputs :dispositions
                [(assoc disposition :disposition/evidence-roots [])]))
        partial-without-scope
        (resolution/verify-disposition-set
         (assoc disposition-inputs :dispositions
                [(assoc disposition :disposition/accepted-scope-root nil)]))
        exception-terms {:policy-root (:policy/root policy)
                         :authority-root (:exception-authority/root exception-authorities)
                         :target-root target :completeness-root (:completeness/root completeness)
                         :challenge-root challenge :disposition-root (:disposition/root disposition)
                         :impact-root (root "accepted-risk-impact")
                         :affected-scope-root residual-scope
                         :evidence-roots [(root "accepted-risk-evidence")]
                         :limitations-root (root "accepted-risk-limitations")
                         :review-condition-root (root "accepted-risk-review-condition")
                         :sequence 1 :expires-at-sequence 5}
        exception (resolution/sign-accepted-risk-exception
                   (assoc exception-terms :approvals
                          [{:principal-root (first exception-principals)
                            :key-id "exception-key-0"
                            :private-key-path (:private-path (first exception-keys))}
                           {:principal-root (second exception-principals)
                            :key-id "exception-key-1"
                            :private-key-path (:private-path (second exception-keys))}]))
        single-signer-exception
        (resolution/sign-accepted-risk-exception
         (assoc exception-terms :approvals
                [{:principal-root (first exception-principals)
                  :key-id "exception-key-0"
                  :private-key-path (:private-path (first exception-keys))}]))
        three-signer-exception
        (resolution/sign-accepted-risk-exception
         (assoc exception-terms :approvals
                (mapv (fn [principal key index]
                        {:principal-root principal :key-id (str "exception-key-" index)
                         :private-key-path (:private-path key)})
                      exception-principals exception-keys (range 3))))
        duplicate-principal-exception
        (resolution/sign-accepted-risk-exception
         (assoc exception-terms :approvals
                (repeat 2 {:principal-root (first exception-principals)
                           :key-id "exception-key-0"
                           :private-key-path (:private-path (first exception-keys))})))
        inputs {:policy policy :trusted-policy-root (:policy/root policy)
                :completeness completeness :disposition-inputs disposition-inputs
                :exception-authority-set exception-authorities
                :trusted-exception-authority-root (:exception-authority/root exception-authorities)
                :exception exception :trusted-exception-cutoff-sequence 5}
        valid (resolution/verify-accepted-risk-exception inputs)
        three-of-three (resolution/verify-accepted-risk-exception
                        (assoc inputs :exception three-signer-exception))
        duplicate-principals (resolution/verify-accepted-risk-exception
                              (assoc inputs :exception duplicate-principal-exception))
        one-approval (resolution/verify-accepted-risk-exception
                      (assoc inputs :exception single-signer-exception))
        tampered-approval (-> exception
                              (assoc-in [:exception/approvals 0 :approval/signature]
                                        (apply str (repeat 128 "0"))))
        tampered-verification (resolution/verify-accepted-risk-exception
                               (assoc inputs :exception tampered-approval))
        expired (resolution/verify-accepted-risk-exception
                 (assoc inputs :trusted-exception-cutoff-sequence 6))
        remediation-evidence {:observed-revision "r2" :regression-fixed? true}
        remediation-verifier-root (root "remediation-verifier")
        remediation-method-root (root "remediation-method")
        remediation-verifier
        {:method-root remediation-method-root
         :verifier-root remediation-verifier-root
         :verify (fn [evidence]
                   {:effect/kind :corrective-change
                    :revision (:observed-revision evidence)
                    :regression-fixed? (:regression-fixed? evidence)})}
        remediation-result
        (remediation/verify-remediation
         {:outcome-kind :corrective-change
          :target-root target :challenge-root challenge
          :disposition-root (:disposition/root disposition)
          :prior-revision-root (root "prior-revision")
          :successor-revision-root (root "successor-revision")
          :method-root remediation-method-root
          :evidence-root (remediation/evidence-content-root remediation-evidence)
          :evidence remediation-evidence
          :expected-effect {:effect/kind :corrective-change
                            :revision "r2" :regression-fixed? true}
          :verifier-root remediation-verifier-root
          :verifier-registry {remediation-verifier-root remediation-verifier}
          :limitations ["fixture verifier only"]})
        closure-with-remediation
        (resolution/derive-historical-closure-report
         {:policy policy :trusted-policy-root (:policy/root policy)
          :completeness completeness :completeness-inputs completeness-inputs
          :authority-set authorities :trusted-authority-root (:authority/root authorities)
          :dispositions [disposition] :manifest manifest
          :trusted-manifest-root (:manifest/root manifest)
          :accepted-risk-exceptions []
          :remediation-verification-inputs
          [{:artifact (:artifact remediation-result) :evidence remediation-evidence}]
          :remediation-verifier-registry
          {remediation-verifier-root remediation-verifier}})
        closure (resolution/derive-historical-closure-report
                 {:policy policy :trusted-policy-root (:policy/root policy)
                  :completeness completeness :completeness-inputs completeness-inputs
                  :authority-set authorities :trusted-authority-root (:authority/root authorities)
                  :dispositions [disposition] :manifest manifest
                  :trusted-manifest-root (:manifest/root manifest)
                  :exception-authority-set exception-authorities
                  :trusted-exception-authority-root (:exception-authority/root exception-authorities)
                  :accepted-risk-exceptions [exception]
                  :trusted-exception-cutoff-sequence 5})]
    (is (:valid? valid))
    (is (:valid? three-of-three))
    (is (false? (:valid? duplicate-principals)))
    (is (some #{:exception-approvals-must-be-distinct-and-canonical}
              (:errors duplicate-principals)))
    (is (false? (:valid? one-approval)))
    (is (some #{:exception-requires-two-of-three-approvals} (:errors one-approval)))
    (is (false? (:valid? tampered-verification)))
    (is (some #{:invalid-exception-approval-signature-or-scope}
              (:errors tampered-verification)))
    (is (= (:disposition/root disposition)
           (get-in valid [:artifact :verification/disposition-root])))
    (is (:valid? disposition-validity))
    (is (some #{:missing-disposition-evidence} (:errors partial-without-evidence)))
    (is (some #{:partial-disposition-scope-required} (:errors partial-without-scope)))
    (is (some #{:accepted-risk-expired-or-invalid-sequence} (:errors expired)))
    (is (= :blocked (:status closure)))
    (is (:valid? remediation-result))
    (is (= :blocked (:status closure-with-remediation)))
    (is (= [(:remediation/root (:artifact remediation-result))]
           (get-in closure-with-remediation
                   [:report :closure/remediation-verification-roots])))
    (is (empty? (get-in closure-with-remediation
                        [:report :closure/unresolved-dispositions])))
    (is (some #{:method-provenance-and-independent-verification-not-qualified}
              (get-in closure-with-remediation [:report :closure/blockers])))
    (is (= [(:exception/root exception)]
           (get-in closure [:report :closure/accepted-risk-exception-roots])))
    (is (empty? (get-in closure [:report :closure/unresolved-dispositions])))
    (is (some #{:method-provenance-and-independent-verification-not-qualified}
              (get-in closure [:report :closure/blockers])))
    (is (= :partially-upheld (:disposition/status disposition)))))

(deftest fresh-process-reconstructs-the-same-completeness-root
  (let [key (key-pair!)
        target (root "process-target")
        genesis (root "process-genesis")
        event (resolution/sign-intake-event
               {:source-id "process-register" :sequence 1 :previous-root genesis
                :target-root target :classification :included
                :challenge-root (root "process-challenge") :alias-root nil
                :reason-code nil :key-id "process-key"
                :private-key-path (:private-path key)})
        cutoff (resolution/intake-link-root "process-register" 1 genesis (:event/root event))
        policy (policy! target [(assoc (source-policy genesis 1 cutoff key)
                                       :source/id "process-register"
                                       :source/keys [{:key/id "process-key"
                                                      :key/principal-root (root "process-principal")
                                                      :key/public-key-content (:public key)
                                                      :key/valid-from-sequence 0
                                                      :key/revoked-from-sequence nil}])])
        input {:policy policy :trusted-policy-root (:policy/root policy)
               :histories {"process-register" [event]}}
        in-process (resolution/verify-challenge-completeness input)
        bundle (.toFile (Files/createTempFile "rlc-bundle-" ".edn"
                                              (make-array java.nio.file.attribute.FileAttribute 0)))
        output-file (.toFile (Files/createTempFile "rlc-child-output-" ".txt"
                                                   (make-array java.nio.file.attribute.FileAttribute 0)))
        code (str "(require 'clojure.edn 'resolver-sim.research.resolution-lifecycle) "
                  "(let [i (clojure.edn/read-string (slurp "
                  (pr-str (.getAbsolutePath bundle)) ")) "
                  "r (resolver-sim.research.resolution-lifecycle/verify-challenge-completeness i)] "
                  "(println (pr-str [(:valid? r) (get-in r [:artifact :completeness/root])])) )")]
    (spit bundle (pr-str input))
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
      (is finished? "fresh verifier process should exit within one minute")
      (when finished?
        (is (zero? (.exitValue process)) output)
        (is (= [true (get-in in-process [:artifact :completeness/root])]
               (read-string (last (str/split-lines output))))))
      (Files/deleteIfExists (.toPath bundle))
      (Files/deleteIfExists (.toPath output-file)))))
