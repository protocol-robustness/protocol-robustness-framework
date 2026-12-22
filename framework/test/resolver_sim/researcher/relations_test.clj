(ns resolver-sim.researcher.relations-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.researcher.relations :as relations]))

(def policy
  {:permitted-by :author-only
   :kinds #{:canonicalize :re-derive :re-run :correct :narrow :widen :merge :retract}
   :undeclared-delta :verification-failure})

(defn- artifacts [& pairs]
  (mapv (fn [[root author]] {:artifact/root root :artifact/author author}) pairs))

(def base-artifacts
  (artifacts ["A" "alice"] ["B" "alice"] ["C" "alice"] ["Z" "bob"]))

(defn- records [& {:as overrides}]
  (merge {:artifacts base-artifacts
          :lineage-declarations [{:lineage/id :l1 :lineage/first "A" :lineage/author "alice"}]
          :supersessions []
          :replications []
          :compositions []
          :derivations []}
         overrides))

(defn- supersession [root & {:as attrs}]
  (merge {:lineage/id :l1 :supersedes ["A"] :superseded-by ["B"] :kind :correct
          :author "alice" :previous-record nil :replay-delta? false
          :delta-declared? false :record/root root}
         attrs))

(defn- errors-of [result] (set (map :error (:errors result))))

(deftest declared-lineage-with-one-head-is-ok
  (let [r (relations/check-relations (records :supersessions [(supersession "S1")]) policy)]
    (is (:ok? r))
    (is (= {:l1 "B"} (:lineage-heads r)))))

(deftest two-heads-in-one-lineage-is-a-fork
  (let [s1 (supersession "S1")
        s2 (supersession "S2" :supersedes [] :superseded-by ["C"] :previous-record "S1")
        r (relations/check-relations (records :supersessions [s1 s2]) policy)]
    (is (not (:ok? r)))
    (is (contains? (errors-of r) :lineage-fork))))

(deftest two-replications-compositions-and-derivations-are-not-a-fork
  (let [r (relations/check-relations
           (records :replications [{:artifact "A" :replicates "B"}
                                   {:artifact "A" :replicates "C"}]
                    :compositions [{:artifact "C" :composed-of ["A" "B"]}
                                   {:artifact "B" :composed-of ["A" "C"]}]
                    :derivations [{:artifact "B" :derived-from ["A"]}
                                  {:artifact "C" :derived-from ["A"]}])
           policy)]
    (is (:ok? r))
    (is (empty? (:errors r)))))

(deftest replications-never-affect-heads
  (let [with-relations (relations/check-relations
                        (records :supersessions [(supersession "S1")]
                                 :replications [{:artifact "A" :replicates "C"}])
                        policy)]
    (is (= {:l1 "B"} (:lineage-heads with-relations)))))

(deftest non-author-supersession-is-rejected
  (let [r (relations/check-relations
           (records :supersessions [(supersession "S1" :author "bob")]) policy)]
    (is (contains? (errors-of r) :supersession-not-author))))

(deftest orphan-supersession-is-rejected
  (let [r (relations/check-relations
           (records :supersessions [(supersession "S1" :supersedes ["C"] :superseded-by ["B"])]) policy)]
    (is (contains? (errors-of r) :lineage-orphan))))

(deftest undeclared-delta-is-rejected
  (let [r (relations/check-relations
           (records :supersessions [(supersession "S1" :replay-delta? true :delta-declared? false)]) policy)]
    (is (contains? (errors-of r) :undeclared-delta))))

(deftest kind-not-permitted-is-rejected
  (let [r (relations/check-relations
           (records :supersessions [(supersession "S1" :kind :destroy)]) policy)]
    (is (contains? (errors-of r) :supersession-kind-not-permitted))))

(deftest dangling-relation-is-rejected
  (let [r (relations/check-relations
           (records :replications [{:artifact "A" :replicates "MISSING"}]) policy)]
    (is (contains? (errors-of r) :relation-dangling))))

(deftest broken-chain-is-rejected
  (let [s1 (supersession "S1")
        s2 (supersession "S2" :supersedes [] :superseded-by ["C"] :previous-record "WRONG")
        r (relations/check-relations (records :supersessions [s1 s2]) policy)]
    (is (contains? (errors-of r) :supersession-chain-broken))))

(deftest undeclared-lineage-is-rejected
  (let [r (relations/check-relations
           (records :supersessions [(supersession "S1" :lineage/id :other)]) policy)]
    (is (contains? (errors-of r) :lineage-undeclared))))
