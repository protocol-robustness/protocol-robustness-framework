(ns resolver-sim.research.execution-manifest
  "Frozen Cartesian work sets for rooted execution cells."
  (:require [clojure.set :as set]
            [clojure.string :as str]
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

(defn- valid-required-boundaries? [boundaries]
  (and (vector? boundaries)
       (every? (fn [boundary]
                 (and (map? boundary)
                      (= #{:event/seq :event/action} (set (keys boundary)))
                      (integer? (:event/seq boundary))
                      (not (neg? (:event/seq boundary)))
                      (string? (:event/action boundary))
                      (not (str/blank? (:event/action boundary)))))
               boundaries)
       (= boundaries
          (vec (sort-by (juxt :event/seq :event/action) (distinct boundaries))))))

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
                 (and (contains? m :checkpoint/required-boundaries)
                      (not (valid-required-boundaries? (:checkpoint/required-boundaries m))))
                 (conj :research-execution-manifest/invalid-required-checkpoint-boundaries)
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
        optional-keys #{:checkpoint/starting-basis-root :checkpoint/evidence-roots
                        :checkpoint/required-boundaries}]
    (when-not (and (map? input)
                   (set/subset? required-keys (set (keys input)))
                   (set/subset? (set (keys input)) (into required-keys optional-keys))
                   (or (not (contains? input :checkpoint/starting-basis-root))
                       (root? (:checkpoint/starting-basis-root input)))
                   (or (not (contains? input :checkpoint/evidence-roots))
                       (and (map? (:checkpoint/evidence-roots input))
                            (every? keyword? (keys (:checkpoint/evidence-roots input)))
                            (every? root? (vals (:checkpoint/evidence-roots input)))))
                   (or (not (contains? input :checkpoint/required-boundaries))
                       (valid-required-boundaries? (:checkpoint/required-boundaries input))))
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
                        (into (sorted-map) (:checkpoint/evidence-roots input)))
                 (contains? input :checkpoint/required-boundaries)
                 (assoc :checkpoint/required-boundaries
                        (:checkpoint/required-boundaries input)))
          cells (->> (expected-inputs base) (map cell/build-cell) (sort-by :research-execution-cell/root) vec)
          rooted (assoc base :dispatch/cells cells)
          rooted (assoc rooted :research-execution-manifest/root (manifest-root rooted))]
      (when-not (:valid? (validate-manifest rooted))
        (throw (ex-info "Invalid research execution manifest" (validate-manifest rooted))))
      rooted)))

(defn replay-checkpoint-flags
  "Translate a validated frozen manifest's required checkpoint boundaries into
   the normal generic replay flag accepted by replay-events/replay-with-protocol."
  [execution-manifest]
  (let [validation (validate-manifest execution-manifest)]
    (when-not (:valid? validation)
      (throw (ex-info "Cannot derive replay requirements from an invalid execution manifest"
                      {:reason :invalid-execution-manifest
                       :errors (:errors validation)})))
    (let [boundaries (vec (:checkpoint/required-boundaries execution-manifest []))]
      (cond-> {:required-world-checkpoint-boundaries boundaries}
        (seq boundaries)
        (assoc :world-checkpoint-actions
               (->> boundaries (map :event/action) distinct sort vec))))))

(defn validate-replay-checkpoint-coverage
  "Compare normal replay's evidence coverage with the required boundary set
   committed by a frozen execution manifest."
  [execution-manifest replay-result]
  (let [validation (validate-manifest execution-manifest)
        required (vec (:checkpoint/required-boundaries execution-manifest []))
        coverage (:checkpoint/coverage replay-result)
        coverage-required? (seq required)
        evidenced (when (and (map? coverage)
                             (vector? (:evidenced-boundaries coverage)))
                    (:evidenced-boundaries coverage))
        missing (when evidenced (vec (remove (set evidenced) required)))
        errors (cond-> []
                 (not (:valid? validation))
                 (conj :research-execution-manifest/invalid)
                 (and (or coverage-required? coverage)
                      (not= required (:required-boundaries coverage)))
                 (conj :research-execution-manifest/replay-requirements-mismatch)
                 (and coverage-required? (nil? evidenced))
                 (conj :research-execution-manifest/replay-coverage-missing)
                 (and evidenced (not= required evidenced))
                 (conj :research-execution-manifest/replay-evidence-set-mismatch)
                 (and evidenced (seq missing))
                 (conj :research-execution-manifest/required-checkpoint-omitted)
                 (and coverage
                      (not= (boolean (and evidenced (= required evidenced)))
                            (:complete? coverage)))
                 (conj :research-execution-manifest/replay-coverage-status-mismatch)
                 (and coverage
                      (not= (or missing required) (:missing-boundaries coverage)))
                 (conj :research-execution-manifest/replay-missing-boundaries-mismatch))]
    {:valid? (empty? errors)
     :errors (vec errors)
     :research-execution-manifest/root
     (:research-execution-manifest/root execution-manifest)
     :required-boundaries required
     :evidenced-boundaries (or evidenced [])
     :missing-boundaries (or missing required)}))
