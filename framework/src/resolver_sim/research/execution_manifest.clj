(ns resolver-sim.research.execution-manifest
  "Frozen Cartesian work sets for rooted execution cells."
  (:require [clojure.set :as set]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.research.execution-cell :as cell]))

(def ^:const schema "research-execution-manifest.v1")
(defn manifest-root [m]
  (hash-ref/sha256-ref (hc/domain-hash :research-execution-manifest-v1
                                       (dissoc m :research-execution-manifest/root))))
(defn- root? [x] (hash-ref/valid-sha256-ref? x))

(defn- expected-inputs [m]
  (for [policy (:dispatch/policy-subject-roots m)
        research-case (:dispatch/cases m)
        repeat (:dispatch/repeats m)
        :let [binding (some #(when (= (:case/id research-case) (:case/id %)) %)
                            (:dispatch/case-workloads m))]]
    (merge {:research-definition/root (:research-definition/root m)
            :policy-subject/root policy :case-axis/root (:case-axis/root m)
            :measure-axis/root (:measure-axis/root m)
            :case/id (:case/id research-case) :case/parameters (:case/parameters research-case)
            :workload/root (:workload/root binding)
            :commit/predicate {:predicate/kind cell/canonical-root-predicate
                               :expected/root (:expected/root binding)}}
           (select-keys binding [:distributed-experiment-profile/root])
           repeat)))

(defn validate-manifest [m]
  (let [cells (:dispatch/cells m)
        expected (try (->> (expected-inputs m) (map cell/build-cell)
                           (map :research-execution-cell/root) sort vec)
                      (catch Exception _ nil))
        actual (when (vector? cells) (->> cells (map :research-execution-cell/root) sort vec))
        errors (cond-> []
                 (not (map? m)) (conj :research-execution-manifest/not-a-map)
                 (and (map? m) (not= schema (:artifact/schema m))) (conj :research-execution-manifest/unsupported-schema)
                 (and (map? m) (not (every? #(root? (get m %)) [:research-definition/root :case-axis/root :measure-axis/root])))
                 (conj :research-execution-manifest/invalid-scope-root)
                 (and (contains? m :checkpoint/starting-basis-root)
                      (not (root? (:checkpoint/starting-basis-root m))))
                 (conj :research-execution-manifest/invalid-starting-basis)
                 (and (contains? m :checkpoint/evidence-roots)
                      (not (and (map? (:checkpoint/evidence-roots m))
                                (every? keyword? (keys (:checkpoint/evidence-roots m)))
                                (= (:checkpoint/evidence-roots m)
                                   (into (sorted-map) (:checkpoint/evidence-roots m)))
                                (every? root? (vals (:checkpoint/evidence-roots m))))))
                 (conj :research-execution-manifest/invalid-checkpoint-evidence-roots)
                 (not (and (vector? (:dispatch/policy-subject-roots m)) (seq (:dispatch/policy-subject-roots m))
                           (= (:dispatch/policy-subject-roots m) (vec (sort (:dispatch/policy-subject-roots m))))
                           (every? root? (:dispatch/policy-subject-roots m))))
                 (conj :research-execution-manifest/invalid-policy-subjects)
                 (not (and (vector? (:dispatch/repeats m)) (seq (:dispatch/repeats m))))
                 (conj :research-execution-manifest/invalid-repeats)
                 (not (and (vector? cells) (every? cell/valid-cell? cells) (= expected actual)))
                 (conj :research-execution-manifest/cell-set-mismatch)
                 (and (map? m) (not= (:research-execution-manifest/root m) (try (manifest-root m) (catch Exception _ nil))))
                 (conj :research-execution-manifest/root-mismatch))]
    {:valid? (empty? errors) :errors (vec errors)}))

(defn build-manifest [frozen input]
  (let [required-keys #{:policy-subject-roots :case-workloads :repeats}
        optional-keys #{:checkpoint/starting-basis-root :checkpoint/evidence-roots}]
    (when-not (and (map? input)
                   (set/subset? required-keys (set (keys input)))
                   (set/subset? (set (keys input)) (into required-keys optional-keys))
                 (or (not (contains? input :checkpoint/starting-basis-root))
                     (root? (:checkpoint/starting-basis-root input)))
                   (or (not (contains? input :checkpoint/evidence-roots))
                       (and (map? (:checkpoint/evidence-roots input))
                            (every? keyword? (keys (:checkpoint/evidence-roots input)))
                            (every? root? (vals (:checkpoint/evidence-roots input))))))
      (throw (ex-info "Execution manifest input contains unsupported or invalid checkpoint bindings"
                      {:input input}))))
  (let [cases (get-in frozen [:research-definition :research/cases])
        ids (set (map :case/id cases))
        workloads (:case-workloads input)]
    (when-not (and (= ids (set (keys workloads))) (seq (:policy-subject-roots input)) (seq (:repeats input)))
      (throw (ex-info "Manifest inputs must cover every frozen case and be nonempty" {})))
    (let [base0 {:artifact/schema schema
                :research-definition/root (:research-definition/root frozen)
                :case-axis/root (get-in frozen [:derived :case-axis/root])
                :measure-axis/root (get-in frozen [:derived :measure-axis/root])
                :dispatch/policy-subject-roots (vec (sort (:policy-subject-roots input)))
                :dispatch/cases (vec cases)
                :dispatch/case-workloads (mapv (fn [c] (merge {:case/id (:case/id c)} (workloads (:case/id c)))) cases)
                :dispatch/repeats (vec (sort-by (juxt :execution/repeat-id :execution/fixture-id) (:repeats input)))}
          base (cond-> base0
                 (:checkpoint/starting-basis-root input)
                 (assoc :checkpoint/starting-basis-root (:checkpoint/starting-basis-root input))
                 (contains? input :checkpoint/evidence-roots)
                 (assoc :checkpoint/evidence-roots
                        (into (sorted-map) (:checkpoint/evidence-roots input))))
          cells (->> (expected-inputs base) (map cell/build-cell) (sort-by :research-execution-cell/root) vec)
          rooted (assoc base :dispatch/cells cells)
          rooted (assoc rooted :research-execution-manifest/root (manifest-root rooted))]
      (when-not (:valid? (validate-manifest rooted))
        (throw (ex-info "Invalid research execution manifest" (validate-manifest rooted))))
      rooted)))
