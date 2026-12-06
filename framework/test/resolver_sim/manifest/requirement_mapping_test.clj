(ns resolver-sim.manifest.requirement-mapping-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.manifest.requirement-mapping :as mapping]))

(defn- root [c]
  (str "sha256:" (apply str (repeat 64 c))))

(def use-case-ref
  {:ref/role :use-case
   :ref/id :example/purchase
   :ref/schema :prf/use-case-definition.v1
   :ref/root (root "a")})

(defn- source-requirement [id text]
  {:requirement/id id
   :requirement/locator (str "section/" id)
   :requirement/text text
   :requirement/refs [use-case-ref]})

(defn- mapping-body [requirements]
  {:requirement-mapping/id :example/external-standard-v1
   :requirement-mapping/issuer "Example issuer (unverified identity claim)"
   :requirement-mapping/source {:source/id "example-standard"
                                :source/version "2026-01"
                                :source/root (root "b")}
   :requirement-mapping/requirements requirements})

(deftest mapping-roots-commit-source-excerpts-and-exact-prf-references
  (let [mapping (mapping/build
                 (mapping-body [(source-requirement "REQ-02" "Second requirement")
                                (source-requirement "REQ-01" "First requirement")]))
        resolved (mapping/resolve-mapping mapping (mapping/reference mapping))]
    (is (= ["REQ-01" "REQ-02"]
           (mapv :requirement/id (:requirement-mapping/requirements mapping))))
    (is (:valid? (mapping/validate mapping)))
    (is (= [use-case-ref] (:required-refs resolved)))
    (is (= :passed (:compatibility/status resolved)))
    (is (not= (:requirement-mapping/root mapping)
              (:requirement-mapping/root
               (mapping/build
                (mapping-body [(source-requirement "REQ-01" "Changed source text")
                               (source-requirement "REQ-02" "Second requirement")])))))))

(deftest mapping-verification-fails-closed-on-tampering-or-substitution
  (let [mapping (mapping/build
                 (mapping-body [(source-requirement "REQ-01" "Requirement")]))]
    (testing "content edits invalidate the root"
      (let [tampered (assoc-in mapping [:requirement-mapping/requirements 0
                                        :requirement/text] "Tampered")]
        (is (not (:valid? (mapping/validate tampered))))))
    (testing "a reference to a different mapping is rejected"
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #"does not match"
                            (mapping/resolve-mapping mapping
                                                     (assoc (mapping/reference mapping)
                                                            :ref/root (root "c"))))))
    (testing "a mapping cannot recursively depend on itself"
      (let [self-ref {:ref/role :requirement-mapping
                      :ref/id :example/external-standard-v1
                      :ref/schema mapping/schema
                      :ref/root (root "d")}
            body (mapping-body [(assoc (source-requirement "REQ-01" "Requirement")
                                       :requirement/refs [self-ref])])]
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Invalid requirement mapping"
                              (mapping/build body)))))))
