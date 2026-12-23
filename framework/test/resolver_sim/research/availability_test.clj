(ns resolver-sim.research.availability-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.cli.dispatch :as dispatch]
            [resolver-sim.commands.research :as research]
            [resolver-sim.research.availability :as availability]))

;; ---------------------------------------------------------------------------
;; Fixtures

(def ^:private schema "research-availability-input.v1")
(def ^:private result-root "sha256:result")
(def ^:private dep-root "sha256:dep")

(defn- requirement
  [id root & {:keys [deps points audience independence]
              :or {deps [] points [2] audience :reader/second}}]
  (cond-> {:requirement/id id :artifact/root root :dependencies deps
           :audience audience :points points}
    independence (assoc :independence independence)))

(defn- observation
  [id root point admitted result
   & {:keys [audience observer content-root deps contributor]
      :or {audience :reader/second observer "reader2"}}]
  (cond-> {:event/id id :observer observer :audience audience :artifact/root root
           :observed point :admitted admitted :result result}
    (= :retrieved result) (assoc :content-root (or content-root root))
    (some? deps) (assoc :dependencies-checked deps)
    contributor (assoc :contributor contributor)))

(defn- supply
  [id requirement-id root contributor origin admitted]
  {:event/id id :requirement/id requirement-id :contributor contributor
   :artifact/root root :origin origin :admitted admitted :provenance [:run origin]})

(defn- input
  [requirements & {:keys [effective cutoff supplies observations policy rcc]
                   :or {effective {:window [2 7]} cutoff 9}}]
  (cond-> {:schema-version schema :question/id :q/example
           :requirements requirements :effective effective :cutoff cutoff
           :supplies (vec (or supplies [])) :observations (vec (or observations []))}
    policy (assoc :policy policy)
    rcc (assoc :rcc rcc)))

(defn- assess [in] (availability/assess-input in))

(defn- status-of [assessment id]
  (some #(when (= id (:requirement/id %)) (:status %)) (:requirements assessment)))

(defn- point-of [assessment id p]
  (some #(when (= id (:requirement/id %))
           (first (filter (fn [point] (= p (:point point))) (:points %))))
        (:requirements assessment)))

;; Example 01: missing piece. r1..r5 pass at point 2; r6 needs the result and
;; its dependency. The second reader's first observation omits the dependency.
(defn- example-01-requirements []
  (concat
   (for [i (range 1 6)]
     (requirement (keyword "r" (str "req-" i)) (str "sha256:r" i)))
   [(requirement :r/req-6 result-root :deps [dep-root])]))

(defn- example-01-baseline []
  (for [i (range 1 6)]
    (observation (keyword "o" (str "obs-" i)) (str "sha256:r" i) 2 2 :retrieved)))

(defn- example-01-input [with-second-reader?]
  (input (example-01-requirements)
         :effective {:window [2 3]}
         :cutoff 9
         :supplies [(supply :s/bob :r/req-6 result-root "Bob" "run2" 3)]
         :observations (concat (example-01-baseline)
                               [(observation :o/r6-first result-root 2 2 :retrieved)]
                               (when with-second-reader?
                                 [(observation :o/r6-second result-root 2 3 :retrieved
                                               :deps {dep-root true})]))))

;; Example 04: appeal evidence for an audience-restricted route.
(def ^:private appeal-root "sha256:appeal")

(defn- appeal-events []
  [(observation :o/d2 appeal-root 2 2 :retrieved :audience :challenger)
   (observation :o/a5 appeal-root 5 5 :retrieved :audience :author)
   (observation :o/d5 appeal-root 5 8 :denied :audience :challenger)
   (observation :o/d9 appeal-root 9 9 :retrieved :audience :challenger)])

(defn- appeal-input [cutoff]
  (input [(requirement :r/appeal appeal-root :points [2 5] :audience :challenger)]
         :effective {:window [2 7]}
         :cutoff cutoff
         :observations (appeal-events)))

(defn- temp-file [prefix]
  (doto (java.io.File/createTempFile prefix ".edn")
    (.deleteOnExit)))

(defn- write-edn! [file value]
  (spit file (pr-str value))
  (.getPath file))

;; ---------------------------------------------------------------------------
;; Example 01

(deftest example-01-missing-piece
  (testing "missing dependency leaves 5/6 with a named gap"
    (let [a (assess (example-01-input false))]
      (is (= :unknown (:status a)))
      (is (= {:satisfied 5 :total 6} (:coverage a)))
      (is (= [{:requirement/id :r/req-6 :status :unknown
               :missing-dependencies [dep-root] :independence-status :not-required}]
             (:gaps a)))))
  (testing "second reader retrieving result and dependency completes 6/6"
    (let [b (assess (example-01-input true))]
      (is (= :satisfied (:status b)))
      (is (= {:satisfied 6 :total 6} (:coverage b)))
      (is (true? (:complete? b)))
      (is (empty? (:gaps b)))))
  (testing "compare-contribution for Bob"
    (let [result (availability/compare-contribution (example-01-input true) "Bob")]
      (is (= {:satisfied 5 :total 6} (get-in result [:before :coverage])))
      (is (= {:satisfied 6 :total 6} (get-in result [:after :coverage])))
      (is (= [:r/req-6] (:newly-satisfied result)))
      (is (empty? (:reopened result)))
      (is (empty? (:still-unresolved result))))))

;; ---------------------------------------------------------------------------
;; Example 03

(deftest example-03-identical-result
  (let [store {}
        first-payload (array-map :A 35 :B 21 :C 14)
        reordered (array-map :C 14 :B 21 :A 35)
        again (array-map :B 21 :A 35 :C 14)
        r1 (availability/register-artifact store first-payload nil)
        r2 (availability/register-artifact (:store r1) reordered nil)
        r3 (availability/register-artifact (:store r2) again (:root r1))]
    (is (:ok? r1))
    (is (true? (:created? r1)))
    (is (false? (:created? r2)))
    (is (false? (:created? r3)))
    (is (= (:root r1) (:root r2) (:root r3)))
    (is (= 1 (count (:store r3))))
    (is (= {:ok? false :error :root-mismatch}
           (availability/register-artifact (:store r3) (array-map :A 36) (:root r1))))
    (let [root (:root r1)
          requirement-of (fn [] (requirement :r/req-1 root :points [2]
                                             :independence {:min-origins 2}))
          observation-of (observation :o/obs-1 root 2 2 :retrieved)
          policy {:admitted-origins #{"run1" "run2"}}
          three (input [(requirement-of)]
                       :policy policy
                       :observations [observation-of]
                       :supplies [(supply :s/alice :r/req-1 root "Alice" "run1" 1)
                                  (supply :s/bob :r/req-1 root "Bob" "run2" 2)
                                  (supply :s/carol :r/req-1 root "Carol" "run1" 3)])
          a (assess three)]
      (is (= :satisfied (:status a)))
      (is (= #{"Alice" "Bob" "Carol"}
             (set (map :contributor (get-in a [:suppliers :r/req-1])))))
      (is (= 3 (count (get-in a [:suppliers :r/req-1]))))
      (is (= ["run1" "run2"] (get-in a [:requirements 0 :independence :origins])))
      (testing "copies from one origin do not satisfy independence"
        (let [two-run1 (input [(requirement-of)]
                              :policy policy
                              :observations [observation-of]
                              :supplies [(supply :s/alice :r/req-1 root "Alice" "run1" 1)
                                         (supply :s/carol :r/req-1 root "Carol" "run1" 3)])
              b (assess two-run1)]
          (is (= :unknown (:status b)))
          (is (= :unknown (get-in b [:requirements 0 :independence :status]))))))))

;; ---------------------------------------------------------------------------
;; Example 04

(deftest example-04-appeal-evidence
  (testing "cutoff 7: denial not yet admitted, point unknown"
    (let [a (assess (appeal-input 7))]
      (is (= :unknown (:status a)))
      (is (= [:o/d5] (:late a)))
      (is (= :unknown (:status (point-of a :r/appeal 5))))))
  (testing "cutoff 8: admitted denial makes the point unmet"
    (let [a (assess (appeal-input 8))]
      (is (= :unmet (:status a)))
      (is (= [:o/d5] (:contrary (point-of a :r/appeal 5))))))
  (testing "cutoff 9: day-9 recovery does not cure the window"
    (let [a (assess (appeal-input 9))]
      (is (= :unmet (:status a)))
      (is (= :satisfied (:status (point-of a :r/appeal 2))))))
  (testing "author access is excluded for the challenger audience"
    (let [a (assess (appeal-input 9))]
      (is (some #(and (= :o/a5 (:event/id %))
                      (= :audience-mismatch (:reason %)))
                (:excluded a)))))
  (testing "separate assessment at effective time 9 is satisfied"
    (let [a (assess (input [(requirement :r/appeal appeal-root :points [9]
                                         :audience :challenger)]
                           :effective {:time 9}
                           :cutoff 9
                           :observations (appeal-events)))]
      (is (= :satisfied (:status a)))))
  (testing "same audience, same point, retrieved and denied: conflict"
    (let [a (assess (input [(requirement :r/c appeal-root :points [5] :audience :challenger)]
                           :effective {:window [2 7]}
                           :cutoff 9
                           :observations [(observation :o/c1 appeal-root 5 5 :retrieved
                                                       :audience :challenger)
                                          (observation :o/c2 appeal-root 5 5 :denied
                                                       :audience :challenger)]))]
      (is (= :conflict (:status a)))
      (is (= [:o/c2] (:contrary (point-of a :r/c 5))))
      (is (= [:o/c1] (:evidence (point-of a :r/c 5))))))
  (testing "conflict outranks unmet outranks unknown in a conjunction"
    (let [conflict (requirement :r/x "sha256:x" :points [5] :audience :challenger)
          unmet (requirement :r/y "sha256:y" :points [5] :audience :challenger)
          unknown (requirement :r/z "sha256:z" :points [5] :audience :challenger)
          conflict-obs [(observation :o/x1 "sha256:x" 5 5 :retrieved :audience :challenger)
                        (observation :o/x2 "sha256:x" 5 5 :denied :audience :challenger)]
          unmet-obs [(observation :o/y1 "sha256:y" 5 5 :denied :audience :challenger)]
          all (assess (input [conflict unmet unknown]
                             :effective {:window [2 7]} :cutoff 9
                             :observations (concat conflict-obs unmet-obs)))
          without-conflict (assess (input [conflict unmet unknown]
                                          :effective {:window [2 7]} :cutoff 9
                                          :observations unmet-obs))
          unmet-and-unknown (assess (input [unmet unknown]
                                           :effective {:window [2 7]} :cutoff 9
                                           :observations unmet-obs))]
      (is (= [:conflict :unmet :unknown]
             [(status-of all :r/x) (status-of all :r/y) (status-of all :r/z)]))
      (is (= :conflict (:status all)))
      (is (= :unmet (:status without-conflict)))
      (is (= :unmet (:status unmet-and-unknown))))))

;; ---------------------------------------------------------------------------
;; Validation and negative controls

(defn- errors-of [in] (:errors (availability/validate-input in)))

(defn- base-requirement [] (requirement :r/req-1 "sha256:a" :points [2]))

(deftest validation-rejects-malformed-inputs
  (testing "empty or missing requirements"
    (is (= [:no-requirements] (errors-of (input []))))
    (is (= [:no-requirements]
           (errors-of (dissoc (input [(base-requirement)]) :requirements)))))
  (testing "duplicate requirement ids"
    (is (some #{:duplicate-requirement-id}
              (errors-of (input [(base-requirement) (base-requirement)])))))
  (testing "malformed requirement"
    (is (some #{:requirement-malformed}
              (errors-of (input [(assoc (base-requirement) :audience "reader")])))))
  (testing "no required point inside the effective scope"
    (is (some #{:no-required-points}
              (errors-of (input [(base-requirement)] :effective {:window [10 12]})))))
  (testing "malformed effective scope and cutoff"
    (is (some #{:effective-malformed}
              (errors-of (input [(base-requirement)] :effective {:window [7 2]}))))
    (is (some #{:cutoff-malformed}
              (errors-of (input [(base-requirement)] :cutoff "9")))))
  (testing "unsupported schema"
    (is (some #{:unsupported-schema}
              (errors-of (assoc (input [(base-requirement)]) :schema-version
                                "research-availability-input.v2")))))
  (testing "validate-input never throws"
    (is (false? (:ok? (availability/validate-input nil))))
    (is (false? (:ok? (availability/validate-input "not a map"))))
    (is (= {:ok? false :errors [:input-malformed]}
           (availability/assess-input nil)))))

(deftest event-id-reuse-is-a-conflict-but-replay-is-not
  (let [o (observation :o/obs-1 "sha256:a" 2 2 :retrieved)
        changed (assoc o :observer "someone-else")]
    (is (some #{:event-id-conflict}
              (errors-of (input [(base-requirement)] :observations [o changed]))))
    (let [once (assess (input [(base-requirement)] :observations [o]))
          replayed (assess (input [(base-requirement)] :observations [o o]))]
      (is (true? (:ok? (availability/validate-input
                        (input [(base-requirement)] :observations [o o])))))
      (is (= (:assessment/root once) (:assessment/root replayed))))))

(deftest timeout-alone-stays-unknown
  (let [a (assess (input [(base-requirement)]
                         :observations [(observation :o/t "sha256:a" 2 2 :timeout)]))]
    (is (= :unknown (:status a)))
    (is (empty? (:excluded a)))))

(deftest window-end-is-exclusive-and-start-is-inclusive
  (let [req (requirement :r/edge "sha256:edge" :points [2 7])
        a (assess (input [req] :effective {:window [2 7]} :cutoff 9
                         :observations [(observation :o/start "sha256:edge" 2 2 :retrieved)]))]
    (is (= [2] (mapv :point (:points (first (:requirements a))))))
    (is (= :satisfied (:status a)))
    (let [end-only (assess (input [req] :effective {:window [2 7]} :cutoff 9
                                  :observations [(observation :o/end "sha256:edge" 7 7 :retrieved)]))]
      (is (= :unknown (:status end-only)))
      (is (some #(and (= :o/end (:event/id %)) (= :unrequired-point (:reason %)))
                (:excluded end-only))))))

(deftest content-mismatch-is-excluded-and-cannot-defeat-a-success
  (let [good (observation :o/good "sha256:a" 2 2 :retrieved)
        wrong (observation :o/wrong "sha256:a" 2 2 :retrieved :content-root "sha256:other")
        a (assess (input [(base-requirement)] :observations [good wrong]))]
    (is (= :satisfied (:status a)))
    (is (some #(and (= :o/wrong (:event/id %)) (= :content-mismatch (:reason %)))
              (:excluded a)))
    (is (= [:o/good] (:evidence (point-of a :r/req-1 2))))))

(deftest tampered-dependency-flag-flips-the-result
  (let [req (requirement :r/d "sha256:a" :deps [dep-root] :points [2])
        ok (observation :o/ok "sha256:a" 2 2 :retrieved :deps {dep-root true})
        tampered (assoc ok :dependencies-checked {dep-root false})]
    (is (= :satisfied (:status (assess (input [req] :observations [ok])))))
    (let [a (assess (input [req] :observations [tampered]))]
      (is (= :unknown (:status a)))
      (is (= [dep-root] (get-in a [:gaps 0 :missing-dependencies]))))))

(deftest late-evidence-counts-only-at-a-later-cutoff
  (let [late (observation :o/late "sha256:a" 2 10 :retrieved)
        at-nine (assess (input [(base-requirement)] :cutoff 9 :observations [late]))
        again (assess (input [(base-requirement)] :cutoff 9 :observations [late]))
        at-ten (assess (input [(base-requirement)] :cutoff 10 :observations [late]))]
    (is (= :unknown (:status at-nine)))
    (is (= [:o/late] (:late at-nine)))
    (is (= (:assessment/root at-nine) (:assessment/root again)))
    (is (= :satisfied (:status at-ten)))
    (is (not= (:assessment/root at-nine) (:assessment/root at-ten)))))

(deftest rcc-is-reported-separately
  (let [ok (observation :o/obs-1 "sha256:a" 2 2 :retrieved)
        incomplete (assess (input [(base-requirement)] :observations [ok]
                                  :rcc {:status :incomplete}))
        complete (assess (input [(base-requirement)] :observations [ok]
                                :rcc {:status :complete}))]
    (is (= :satisfied (:status incomplete)))
    (is (false? (:complete? incomplete)))
    (is (true? (:complete? complete)))))

(deftest empty-or-unevidenced-assessment-never-qualifies
  (let [a (assess (input [(base-requirement)]))]
    (is (= :unknown (:status a)))
    (is (false? (:complete? a)))))

;; ---------------------------------------------------------------------------
;; Determinism

(deftest ordering-does-not-change-the-root
  (let [base (example-01-input true)
        reversed (-> base
                     (update :supplies reverse)
                     (update :observations reverse)
                     (update :requirements reverse))
        rotated (-> base
                    (update :observations #(concat (drop 3 %) (take 3 %))))]
    (is (= (:assessment/root (assess base))
           (:assessment/root (assess reversed))
           (:assessment/root (assess rotated))))))

(deftest root-changes-when-counted-evidence-changes
  (let [base (example-01-input true)
        root-of (fn [in] (:assessment/root (assess in)))
        changed-observer (update base :observations
                                 (fn [os] (map #(if (= :o/r6-second (:event/id %))
                                                  (assoc % :observer "other-reader")
                                                  %) os)))]
    (is (not= (root-of base) (root-of changed-observer)))))

(deftest comparison-without-completion-reports-still-unresolved
  (let [result (availability/compare-contribution (example-01-input false) "Bob")]
    (is (= [] (:newly-satisfied result)))
    (is (= [:r/req-6] (:still-unresolved result)))))

;; ---------------------------------------------------------------------------
;; Rendering

(deftest render-text-matches-the-assessment
  (let [a (assess (example-01-input true))
        text (availability/render-text a)]
    (is (string? text))
    (is (re-find #"coverage 6/6" text))
    (is (re-find #"root " text))
    (is (= text (availability/render-text a)))))

;; ---------------------------------------------------------------------------
;; Command

(deftest availability-command-satisfied-writes-edn-and-exits-zero
  (let [in (write-edn! (temp-file "availability-in") (example-01-input true))
        out (.getPath (temp-file "availability-out"))
        result (research/availability {:input in :output out})
        written (edn/read-string (slurp out))]
    (is (= 0 (:exit-code result)))
    (is (= :satisfied (:status written)))
    (is (string? (:assessment/root written)))))

(deftest availability-command-unsatisfied-writes-and-exits-one
  (let [in (write-edn! (temp-file "availability-in") (example-01-input false))
        out (.getPath (temp-file "availability-out"))
        result (research/availability {:input in :output out})
        written (edn/read-string (slurp out))]
    (is (= 1 (:exit-code result)))
    (is (= :unknown (:status written)))
    (is (= {:satisfied 5 :total 6} (:coverage written)))))

(deftest availability-command-invalid-input-exits-two
  (let [in (write-edn! (temp-file "availability-in") (input []))
        out (str (System/getProperty "java.io.tmpdir")
                 "/availability-never-" (System/nanoTime) ".edn")
        result (atom nil)
        printed (with-out-str (reset! result (research/availability {:input in :output out})))]
    (is (= 2 (:exit-code @result)))
    (is (re-find #"no-requirements" printed))
    (is (not (.exists (java.io.File. out))))))

(deftest availability-command-text-format-equals-render-text
  (let [in-data (example-01-input true)
        in (write-edn! (temp-file "availability-in") in-data)
        out (.getPath (temp-file "availability-text"))
        result (research/availability {:input in :output out :format "text"})]
    (is (= 0 (:exit-code result)))
    (is (= (availability/render-text (assess in-data)) (slurp out)))))

(deftest availability-command-rejects-unknown-format
  (let [in (write-edn! (temp-file "availability-in") (example-01-input true))]
    (let [result (atom nil)]
      (with-out-str (reset! result (research/availability {:input in :format "xml"})))
      (is (= 2 (:exit-code @result))))))

(deftest availability-dispatch-is-registered
  (let [in (write-edn! (temp-file "availability-in") (example-01-input true))
        out (.getPath (temp-file "availability-dispatch"))]
    (is (= 0 (dispatch/run ["research" "availability" "--input" in "--output" out])))
    (is (= :satisfied (:status (edn/read-string (slurp out)))))))
