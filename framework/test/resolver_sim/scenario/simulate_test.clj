(ns resolver-sim.scenario.simulate-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.protocols.counter :as counter]
            [resolver-sim.protocols.dummy :as dummy]
            [resolver-sim.protocols.protocol :as proto]
            [resolver-sim.protocols.transfer :as transfer]
            [resolver-sim.scenario.simulate :as simulate]))

(defn- event [seq-no action params]
  {:seq seq-no :time (+ 1000 seq-no) :agent "a" :action action :params params})

(defn- scenario [id events & {:as extra}]
  (merge {:scenario-id id :schema-version "1.0" :initial-block-time 1000
          :agents [{:id "a" :address "0xA"}] :events (vec events)}
         extra))

(defn- transfer-scenario [id events & {:as extra}]
  (apply scenario id events
         (mapcat identity
                 (merge {:protocol-params {:balances {"alice" 100 "bob" 0}}} extra))))

;; --- counter ---------------------------------------------------------------

(deftest counter-completes-and-qualifies-on-its-declared-invariant
  (let [result (simulate/simulate
                counter/protocol
                (scenario "counter-ok" [(event 0 "increment" {:by 2})
                                        (event 1 "decrement" {:by 1})]))]
    (is (= "counter-v1" (:protocol result)))
    (is (= :completed (get-in result [:execution :status])))
    (is (= 2 (get-in result [:execution :events-processed])))
    (is (= 2 (get-in result [:execution :events-total])))
    (is (= :qualified (get-in result [:qualification :status])))
    (is (= {:counter-non-negative :passed} (get-in result [:qualification :checks])))
    (is (= {:counter 1} (:final-state result)))
    (is (not (contains? result :last-valid-state)))))

(deftest unexpected-rejection-completes-but-does-not-qualify
  (let [result (simulate/simulate
                counter/protocol
                (scenario "counter-unexpected-reject" [(event 0 "decrement" {:by 1})]))]
    (testing "execution is reported as what happened"
      (is (= :completed (get-in result [:execution :status])))
      (is (= :fail (get-in result [:execution :outcome])))
      (is (= [{:seq 0 :action "decrement" :error :counter-would-go-negative}]
             (get-in result [:execution :rejected]))))
    (testing "qualification is separate and fails closed"
      (is (= :not-qualified (get-in result [:qualification :status])))
      (is (some #{:expected-error-mismatch} (get-in result [:qualification :reasons])))
      (is (= :not-evaluated
             (get-in result [:qualification :checks :counter-non-negative]))))))

(deftest expected-rejection-for-the-intended-reason-qualifies
  (let [result (simulate/simulate
                counter/protocol
                (scenario "counter-expected-reject"
                          [(event 0 "increment" {:by 1})
                           (event 1 "decrement" {:by 5})]
                          :expected-errors [{:seq 1 :action "decrement"
                                             :error :counter-would-go-negative}]))]
    (is (= :completed (get-in result [:execution :status])))
    (is (= [{:seq 1 :action "decrement" :error :counter-would-go-negative}]
           (get-in result [:execution :rejected])))
    (is (= :qualified (get-in result [:qualification :status])))
    (is (= {:counter 1} (:final-state result)))))

(deftest expected-rejection-for-the-wrong-reason-does-not-qualify
  (let [result (simulate/simulate
                counter/protocol
                (scenario "counter-wrong-reason"
                          [(event 0 "increment" {:by 1})
                           (event 1 "decrement" {:by 5})]
                          :expected-errors [{:seq 1 :action "decrement"
                                             :error :invalid-counter-amount}]))]
    (is (= :not-qualified (get-in result [:qualification :status])))
    (is (some #{:expected-error-mismatch} (get-in result [:qualification :reasons])))))

;; --- no declared checks ----------------------------------------------------

(deftest no-declared-checks-is-not-evaluated-even-when-the-run-completes
  (let [result (simulate/simulate dummy/protocol
                                  (scenario "dummy-ok" [(event 0 "noop" {})]))]
    (is (= :completed (get-in result [:execution :status])))
    (is (= :not-evaluated (get-in result [:qualification :status])))
    (is (= [:no-checks-declared] (get-in result [:qualification :reasons])))
    (is (= {} (get-in result [:qualification :checks])))
    (testing "the replay's own aggregate must not be read as the answer"
      (is (true? (get-in result [:qualification :replay-qualification :qualifies?]))))))

(deftest scenario-required-invariants-are-checked-against-the-declaration
  (testing "a required invariant the adapter never declared is :unknown"
    (let [result (simulate/simulate
                  counter/protocol
                  (scenario "counter-typo" [(event 0 "increment" {:by 1})]
                            :expectations {:invariants [:counter-non-negatve]}))]
      (is (= :not-qualified (get-in result [:qualification :status])))
      (is (= :unknown (get-in result [:qualification :checks :counter-non-negatve])))
      (is (= :passed (get-in result [:qualification :checks :counter-non-negative])))
      (is (some #{:declared-checks-not-passed}
                (get-in result [:qualification :reasons]))))))

(deftest a-scenario-can-require-checks-on-an-adapter-with-no-catalog
  (let [result (simulate/simulate
                dummy/protocol
                (scenario "dummy-required" [(event 0 "noop" {})]
                          :expectations {:invariants [:conservation]}))]
    (is (= :not-qualified (get-in result [:qualification :status])))
    (is (not= :passed (get-in result [:qualification :checks :conservation])))))

;; --- transfer with conservation -------------------------------------------

(deftest transfer-conserves-value-and-qualifies
  (let [result (simulate/simulate
                transfer/protocol
                (transfer-scenario "transfer-ok"
                                   [(event 0 "transfer" {:from "alice" :to "bob" :amount 40})
                                    (event 1 "transfer" {:from "bob" :to "alice" :amount 10})]))]
    (is (= :completed (get-in result [:execution :status])))
    (is (= :qualified (get-in result [:qualification :status])))
    (is (= {:conservation :passed :non-negative-balances :passed}
           (get-in result [:qualification :checks])))
    (is (= {:balances {"alice" 70 "bob" 30} :total 100} (:final-state result)))))

(deftest overdraft-rejected-for-the-intended-reason-leaves-balances-unchanged
  (let [result (simulate/simulate
                transfer/protocol
                (transfer-scenario "transfer-overdraft"
                                   [(event 0 "transfer" {:from "alice" :to "bob" :amount 10})
                                    (event 1 "transfer" {:from "bob" :to "alice" :amount 50})]
                                   :expected-errors [{:seq 1 :action "transfer"
                                                      :error :insufficient-balance}]))]
    (is (= [{:seq 1 :action "transfer" :error :insufficient-balance}]
           (get-in result [:execution :rejected])))
    (is (= :qualified (get-in result [:qualification :status])))
    (is (= {:balances {"alice" 90 "bob" 10} :total 100} (:final-state result)))))

(deftest broken-conservation-halts-and-is-reported-as-failed
  (let [result (simulate/simulate
                transfer/protocol
                (transfer-scenario "transfer-corrupt"
                                   [(event 0 "transfer" {:from "alice" :to "bob" :amount 10})
                                    (event 1 "credit-without-debit" {:to "bob" :amount 5})]))]
    (testing "execution halts on the invariant, naming it"
      (is (= :halted (get-in result [:execution :status])))
      (is (= :invariant-violation (get-in result [:execution :halt-reason])))
      (is (= 2 (get-in result [:execution :events-total])))
      (is (= :invariant-violation (get-in result [:replay-result :halt-reason]))))
    (testing "qualification names conservation as the failed check"
      (is (= :not-qualified (get-in result [:qualification :status])))
      (is (= :failed (get-in result [:qualification :checks :conservation])))
      (is (some #{:execution-halted} (get-in result [:qualification :reasons])))
      (is (some #{:declared-checks-not-passed}
                (get-in result [:qualification :reasons]))))
    (testing "a halted run has no final state, only the last valid one"
      (is (not (contains? result :final-state)))
      (is (= {:balances {"alice" 90 "bob" 10} :total 100}
             (:last-valid-state result))))))

;; --- strictness is not relaxable through this entry point ------------------

(deftest disabling-invariant-checks-never-qualifies
  (let [result (simulate/simulate
                counter/protocol
                (scenario "counter-unchecked" [(event 0 "increment" {:by 1})])
                {:flags {:check-invariants? false}})]
    (is (= :completed (get-in result [:execution :status])))
    (is (= :not-qualified (get-in result [:qualification :status])))
    (is (= :not-evaluated (get-in result [:qualification :checks :counter-non-negative])))
    (is (some #{:invariant-checking-disabled}
              (get-in result [:qualification :reasons])))))

;; --- errors, determinism, discovery ---------------------------------------

(deftest an-adapter-failure-is-reported-not-thrown
  (let [broken #_{:clj-kondo/ignore [:missing-protocol-method]}
        ;; Deliberately partial: replay needs only these before init-world throws.
        (reify proto/SimulationAdapter
          (protocol-id [_] "broken-v1")
          (build-execution-context [_ _ _] {})
          (init-world [_ _] (throw (ex-info "cannot initialise" {:why :test}))))
        result (simulate/simulate broken (scenario "broken" [(event 0 "noop" {})]))]
    (is (= :error (get-in result [:execution :status])))
    (is (= "cannot initialise" (get-in result [:execution :error :message])))
    (is (= :not-evaluated (get-in result [:qualification :status])))
    (is (= [:execution-error] (get-in result [:qualification :reasons])))
    (is (not (contains? result :replay-result)))))

(deftest identical-runs-report-identically
  (let [s (transfer-scenario "transfer-repeat"
                             [(event 0 "transfer" {:from "alice" :to "bob" :amount 25})])
        project (fn [r] (select-keys r [:execution :qualification :final-state]))]
    (is (= (project (simulate/simulate transfer/protocol s))
           (project (simulate/simulate transfer/protocol s))))))

(deftest discovered-actions-are-executable-and-qualify
  (let [adapter transfer/protocol
        world (proto/init-world adapter {:protocol-params {:balances {"alice" 3 "bob" 0}}})
        discovered (proto/available-actions adapter world "a")]
    (is (= [{:action "transfer" :params {:from "alice" :to "bob" :amount 1}}] discovered))
    (let [result (simulate/simulate
                  adapter
                  (transfer-scenario "transfer-discovered"
                                     (map-indexed (fn [i {:keys [action params]}]
                                                    (event i action params))
                                                  discovered)
                                     :protocol-params {:balances {"alice" 3 "bob" 0}}))]
      (is (= :qualified (get-in result [:qualification :status])))
      (is (= {:balances {"alice" 2 "bob" 1} :total 3} (:final-state result))))))

(deftest simulate-reports-which-evidence-a-run-carries
  (let [scn (scenario "evidence-label" [(event 0 "increment" {:by 1})])
        default (simulate/simulate counter/protocol scn)
        persisted (simulate/simulate counter/protocol scn
                                     {:flags {:evidence-persistence :persisted}})]
    (testing "the default run keeps commitments in memory and is labelled unattested"
      (is (= {:persistence :memory :attestation :unattested}
             (get-in default [:execution :evidence]))))
    (testing "a caller can ask for persisted evidence; it is still not attested"
      (is (= {:persistence :persisted :attestation :unattested}
             (get-in persisted [:execution :evidence]))))
    (testing "the evidence mode does not change what qualifies"
      (is (= (get-in default [:qualification :status])
             (get-in persisted [:qualification :status]))))))
