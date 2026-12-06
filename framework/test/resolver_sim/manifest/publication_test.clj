(ns resolver-sim.manifest.publication-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.manifest.definition :as definition]
            [resolver-sim.manifest.cli :as cli]
            [resolver-sim.manifest.publication :as publication]))

(defn repeated-root [digit]
  (str "0x" (apply str (repeat 64 digit))))

(deftest registry-revision-root-matches-the-prf-evm-shared-vector
  (let [definition {:scopeId "0x0102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f20"
                    :definitionId (repeated-root "1")
                    :kind (repeated-root "2")
                    :contentRoot (repeated-root "3")
                    :policyRoot (repeated-root "4")
                    :predecessorRoot (repeated-root "0")
                    :version 1
                    :owner "0x1234567890123456789012345678901234567890"}]
    (is (= "0x8d059063757e0a246f38f16b018953c2dfff979056696030820c20d2cf527183"
           (publication/registry-revision-root definition)))))

(deftest manifest-publication-binds-the-sealed-root-without-claiming-admission
  (let [manifest (definition/build-manifest
                  {:manifest/schema :prf/manifest.v1
                   :manifest/id :test/catalogue
                   :manifest/version 1
                   :manifest/profile :catalogue
                   :manifest/refs
                   [{:ref/role :concept-catalogue
                     :ref/id :test/catalogue
                     :ref/schema :test/catalogue.v1
                     :ref/root (str "sha256:" (apply str (repeat 64 "a")))}]})
        input {:scope-id (repeated-root "1")
               :definition-id (repeated-root "2")
               :policy-root (repeated-root "3")
               :owner "0x1234567890123456789012345678901234567890"}
        prepared (publication/build-registry-definition manifest input)
        definition (:registry/definition prepared)
        verified (publication/verify-registry-definition
                  definition definition (:registry/revision-root prepared))]
    (is (= (str "0x" (subs (:manifest/root manifest) 7)) (:contentRoot definition)))
    (is (= :prepared (:publication/status prepared)))
    (is (= :not-requested (:canonical-selection/status prepared)))
    (is (:valid? verified))
    (is (not (:valid? (publication/verify-registry-definition
                       definition (assoc definition :policyRoot (repeated-root "4"))
                       (:registry/revision-root prepared)))))))

(deftest registry-definitions-fail-closed-on-invalid-authority-and-history-fields
  (let [manifest (definition/build-manifest
                  {:manifest/schema :prf/manifest.v1
                   :manifest/id :test/catalogue
                   :manifest/version 1
                   :manifest/profile :catalogue
                   :manifest/refs
                   [{:ref/role :concept-catalogue
                     :ref/id :test/catalogue
                     :ref/schema :test/catalogue.v1
                     :ref/root (str "sha256:" (apply str (repeat 64 "a")))}]})]
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"nonzero"
                          (publication/build-registry-definition
                           manifest {:scope-id publication/zero-root
                                     :definition-id (repeated-root "2")
                                     :policy-root (repeated-root "3")
                                     :owner "0x1234567890123456789012345678901234567890"})))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"positive uint64"
                          (publication/build-registry-definition
                           manifest {:scope-id (repeated-root "1")
                                     :definition-id (repeated-root "2")
                                     :policy-root (repeated-root "3")
                                     :owner "0x1234567890123456789012345678901234567890"
                                     :version 0})))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"nonzero"
                          (publication/build-registry-definition
                           manifest {:scope-id (repeated-root "1")
                                     :definition-id (repeated-root "2")
                                     :policy-root (repeated-root "3")
                                     :owner "0x0000000000000000000000000000000000000000"})))))

(deftest publish-cli-prepares-without-broadcast-by-default
  (let [manifest (definition/build-manifest
                  {:manifest/id :test/catalogue
                   :manifest/version 1
                   :manifest/profile :catalogue
                   :manifest/refs [{:ref/role :concept-catalogue
                                    :ref/id :test/catalogue
                                    :ref/schema :test/catalogue.v1
                                    :ref/root (str "sha256:" (apply str (repeat 64 "a")))}]})
        file (java.io.File/createTempFile "manifest-cli" ".edn")]
    (try
      (spit file (pr-str manifest))
      (let [output (with-out-str
                     (is (= 0 (:exit-code
                               (cli/publish
                                {:cmd/args [(.getPath file)]
                                 :scope-id (repeated-root "1")
                                 :definition-id (repeated-root "2")
                                 :policy-root (repeated-root "3")
                                 :owner "0x1234567890123456789012345678901234567890"})))))]
        (is (re-find #":prepared" output))
        (is (re-find #":not-requested" output)))
      (finally (.delete file)))))

(deftest registry-broadcast-requires-and-verifies-exact-read-back
  (let [definition {:scopeId (repeated-root "1")
                    :definitionId (repeated-root "2")
                    :kind (publication/registry-kind)
                    :contentRoot (repeated-root "3")
                    :policyRoot (repeated-root "4")
                    :predecessorRoot (repeated-root "0")
                    :version 1
                    :owner "0x1234567890123456789012345678901234567890"}
        revision-root (publication/registry-revision-root definition)
        tuple (str "(" (:scopeId definition) ", " (:definitionId definition)
                   ", " (:kind definition) ", " (:contentRoot definition)
                   ", " (:policyRoot definition) ", " (:predecessorRoot definition)
                   ", 1, " (:owner definition) ")")
        cast-var (ns-resolve 'resolver-sim.manifest.publication 'run-cast!)
        calls (atom [])
        result (with-redefs-fn
                 {cast-var (fn [args]
                             (swap! calls conj args)
                             (case (first args)
                               "send" "{\"status\":\"0x1\"}"
                               "call" (if (= "isPublished(bytes32)(bool)" (nth args 2))
                                        "true"
                                        tuple)))}
                 #(publication/publish-to-registry!
                   definition {:registry "0x1234567890123456789012345678901234567890"
                               :rpc-url "http://127.0.0.1:8545"
                               :account "test"}))]
    (is (= :published (:publication/status result)))
    (is (= :not-requested (:canonical-selection/status result)))
    (is (= revision-root (:registry/revision-root result)))
    (is (= definition (:registry/definition result)))
    (is (:valid? (:verification result)))
    (is (= 3 (count @calls)))))
