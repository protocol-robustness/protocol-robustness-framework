(ns resolver-sim.contract-model.replay-qualification-test
  "GS-00A: fail-closed simulation qualification at t(ns resolver-sim.contract-model.replay-qualification-test)he replay kernel.

   Execution completion (:outcome), expected rejection (:expected-error-analysis),
   invariant results (:metrics :invariant-results / :invariant-status) and
   scenario qualification (:qualification) are separate result fields."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.protocols.protocol :as proto]
            [resolver-sim.time.context :as time-ctx]))

(defn- adapter
  "Minimal adapter. Events whose :action is \"bad\" are rejected with :nope.
   `checked`, when given, is the set of invariant ids the adapter reports as
   evaluated through the optional :checked key of its invariant results."
  ([] (adapter nil))
  ([checked]
   (reify proto/SimulationAdapter
     (protocol-id [_] "qualification-test")
     (init-world [_ scenario]
       (time-ctx/ensure-temporal-context
        {:block-time (get scenario :initial-block-time 1000)}))
     (build-execution-context [_ agents _]
       {:agent-index (into {} (map (juxt :id identity) agents))})
     (dispatch-action [_ _ world event]
       (if (= "bad" (:action event))
         {:ok false :error :nope}
         {:ok true :world world}))
     (check-invariants-single [_ _]
       (cond-> {:ok? true :violations nil}
         checked (assoc :checked checked)))
     (check-invariants-transition [_ _ _] {:ok? true :violations nil})
     (world-snapshot [_ world]
       {:block-time (:block-ts (time-ctx/temporal-context world))})
     (available-actions [_ _ _] [])
     (resolve-id-alias [_ event _] {:ok true :event event})
     (created-id [_ _ _] nil)
     (open-entities [_ _] [])
     (project-state [_ _ _] nil))))

(defn- scenario [& {:as extra}]
  (merge {:scenario-id "qualification-test"
          :schema-version "1.0"
          :initial-block-time 1000
          :agents [{:id "a" :address "0xA"}]
          :events [{:seq 0 :time 1000 :agent "a" :action "ok" :params {}}]}
         extra))

(defn- all-rejected-scenario [& {:as extra}]
  (apply scenario
         (mapcat identity
                 (merge {:events [{:seq 0 :time 1000 :agent "a" :action "bad" :params {}}
                                  {:seq 1 :time 1001 :agent "a" :action "bad" :params {}}]}
                        extra))))

(defn- run
  ([sc] (run (adapter) sc nil))
  ([sc opts] (run (adapter) sc opts))
  ([protocol sc opts] (replay/replay-events protocol sc opts)))

;; ---------------------------------------------------------------------------
;; Defect 1: an all-rejected scenario with no expectations must not pass
;; ---------------------------------------------------------------------------

(deftest all-rejected-scenario-without-expectations-does-not-pass
  (let [r (run (all-rejected-scenario))]
    (is (= :fail (:outcome r)))
    (is (= :expected-error-mismatch (:halt-reason r)))
    (is (false? (get-in r [:expected-error-analysis :ok?])))
    (is (false? (get-in r [:qualification :qualifies?])))))

(deftest explicit-non-strict-expected-errors-is-exploratory-not-qualifying
  (let [r (run (all-rejected-scenario :strict-expected-errors? false))]
    (testing "execution completes, but the run is not qualification evidence"
      (is (= :pass (:outcome r)))
      (is (false? (get-in r [:qualification :qualifies?])))
      (is (true? (get-in r [:qualification :exploratory?])))
      (is (some #{:expected-errors-not-enforced}
                (get-in r [:qualification :reasons]))))))

(deftest declared-expected-rejection-passes-and-is-kept-separate
  (let [sc (scenario :events [{:seq 0 :time 1000 :agent "a" :action "ok" :params {}}
                              {:seq 1 :time 1001 :agent "a" :action "bad" :params {}}]
                     :expected-errors [{:seq 1 :action "bad" :error "nope"}])
        r (run sc)]
    (is (= :pass (:outcome r)))
    (is (true? (get-in r [:expected-error-analysis :ok?])))
    (is (= :passed (get-in r [:invariant-status :status])))
    (is (true? (get-in r [:qualification :qualifies?])))
    (is (true? (get-in r [:qualification :invariant-satisfaction-claim?])))))

(deftest all-rejected-but-declared-run-passes-without-invariant-claim
  (testing "an empty examination never establishes invariant satisfaction"
    (let [r (run (all-rejected-scenario
                  :expected-errors [{:seq 0 :action "bad" :error "nope"}
                                    {:seq 1 :action "bad" :error "nope"}]))]
      (is (= :pass (:outcome r)))
      (is (= :not-evaluated (get-in r [:invariant-status :status])))
      (is (false? (get-in r [:qualification :invariant-satisfaction-claim?])))
      (is (false? (get-in r [:qualification :qualifies?]))))))

;; ---------------------------------------------------------------------------
;; Defect 4: rejected / skipped steps are not-evaluated, never ok
;; ---------------------------------------------------------------------------

(deftest rejected-step-does-not-report-invariants-ok
  (let [sc (scenario :events [{:seq 0 :time 1000 :agent "a" :action "ok" :params {}}
                              {:seq 1 :time 1001 :agent "a" :action "bad" :params {}}]
                     :strict-expected-errors? false)
        trace (:trace (run sc))
        accepted (first trace)
        rejected (second trace)]
    (is (= :ok (:result accepted)))
    (is (true? (:invariants-ok? accepted)))
    (is (= :passed (:invariant-status accepted)))
    (is (= :rejected (:result rejected)))
    (is (not (true? (:invariants-ok? rejected))))
    (is (= :not-evaluated (:invariant-status rejected)))))

(deftest temporal-rejection-does-not-report-invariants-ok
  (let [world (time-ctx/with-temporal-context {} {:block-ts 2000})
        step (replay/process-step (adapter) {:replay-flags {:temporal-enabled? false}}
                                  world
                                  {:seq 0 :time 1000 :agent "a" :action "ok" :params {}})
        rejected (:trace-entry step)]
    (is (= :rejected (:result rejected)))
    (is (= :time-regression (:error rejected)))
    (is (not (true? (:invariants-ok? rejected))))
    (is (= :not-evaluated (:invariant-status rejected)))))

;; ---------------------------------------------------------------------------
;; Defect 5: disabling checks never qualifies, but exploratory runs still run
;; ---------------------------------------------------------------------------

(deftest disabled-invariant-checking-is-exploratory-and-makes-no-claim
  (let [r (run (scenario) {:flags {:check-invariants? false}})]
    (is (= :pass (:outcome r)))
    (is (false? (get-in r [:qualification :qualifies?])))
    (is (true? (get-in r [:qualification :exploratory?])))
    (is (some #{:invariant-checking-disabled} (get-in r [:qualification :reasons])))
    (is (= :not-evaluated (get-in r [:invariant-status :status])))
    (is (false? (get-in r [:qualification :invariant-satisfaction-claim?])))
    (testing "no step reports invariants satisfied"
      (is (not-any? #(true? (:invariants-ok? %)) (:trace r))))))

(deftest disabled-expectation-evaluation-blocks-qualification-when-required
  (let [sc (scenario :expectations {:metrics [{:name "reverts" :value 0}]})
        r (run sc {:flags {:evaluate-expectations? false}})]
    (is (= :pass (:outcome r)))
    (is (false? (get-in r [:qualification :qualifies?])))
    (is (some #{:expectations-evaluation-disabled}
              (get-in r [:qualification :reasons])))))

(deftest disabled-expectation-evaluation-is-harmless-when-nothing-is-declared
  (let [r (run (scenario) {:flags {:evaluate-expectations? false}})]
    (is (true? (get-in r [:qualification :qualifies?])))))

;; ---------------------------------------------------------------------------
;; Defects 2 & 6: named invariants need a recorded :pass
;; ---------------------------------------------------------------------------

(deftest adapter-reported-invariants-are-recorded-as-pass
  (let [r (run (adapter #{:solvency}) (scenario) nil)]
    (is (= {:solvency :pass} (get-in r [:metrics :invariant-results])))))

(deftest declared-invariant-reported-by-adapter-qualifies
  (let [r (run (adapter #{:solvency})
               (scenario :expectations {:invariants [:solvency]}) nil)]
    (is (= :pass (:outcome r)))
    (is (= :passed (get-in r [:invariant-status :required :solvency])))
    (is (true? (get-in r [:qualification :qualifies?])))))

(deftest declared-invariant-never-evaluated-does-not-pass
  (testing "unknown, mistyped or never-evaluated names cannot pass vacuously"
    (let [r (run (adapter #{:solvency})
                 (scenario :expectations {:invariants [:solvency :solvnecy]}) nil)]
      (is (= :fail (:outcome r)))
      (is (= :unknown (get-in r [:invariant-status :required :solvnecy])))
      (is (false? (get-in r [:qualification :qualifies?]))))
    (let [r (run (scenario :expectations {:invariants [:solvency]}))]
      (is (= :fail (:outcome r)))
      (is (= :not-evaluated (get-in r [:invariant-status :required :solvency])))
      (is (false? (get-in r [:qualification :qualifies?]))))))

(deftest declared-invariant-with-evaluation-disabled-is-not-evaluated
  (let [r (run (adapter #{:solvency})
               (scenario :expectations {:invariants [:solvency]})
               {:flags {:check-invariants? false}})]
    (is (false? (get-in r [:qualification :qualifies?])))
    (is (not= :passed (get-in r [:invariant-status :required :solvency])))))
