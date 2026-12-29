(ns resolver-sim.boundary.application-boundary-test
  "Configuration 1 and 3 of the application boundary contract
   (docs/architecture/application-boundary.md).

   1. PRF alone: generic functionality (a yield-v1 replay, suite resolution with
      the generic registry, benchmark validation) executes with no application on
      the classpath.
   3. PRF with an unavailable or incompatible application: asking for a sew-v1
      capability without the explicit host options throws an ex-info naming the
      missing or incompatible capability.

   Configuration 2 (PRF with Sew) lives in Sew's integration tests."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.cli.dispatch :as dispatch]
            [resolver-sim.commands.benchmark :as benchmark]
            [resolver-sim.commands.scenario-extraction :as extraction]
            [resolver-sim.commands.witness-build :as witness-build]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.evidence.chain :as chain]
            [resolver-sim.execution.child :as child]
            [resolver-sim.io.scenarios :as sc]
            [resolver-sim.protocols.registry :as preg]
            [resolver-sim.protocols.yield :as yield]
            [resolver-sim.scenario.normalize :as norm]
            [resolver-sim.scenario.suites :as suites]
            [resolver-sim.suite.execution-plan :as plan]
            [resolver-sim.time.invariants :as time-invariants]))

(def ^:private y06 "evaluation/scenarios/edn/Y06_multi-party-pro-rata-shortfall.edn")

(defn- thrown-ex-data
  "ex-data of the ExceptionInfo thrown by `f`, with :message added; nil when it did not throw ex-info."
  [f]
  (try (f) nil
       (catch clojure.lang.ExceptionInfo e (assoc (ex-data e) :message (ex-message e)))))

;; --- Configuration 1: PRF alone ---------------------------------------------

(deftest prf-alone-has-no-application-on-the-classpath
  (is (nil? (io/resource "resolver_sim/protocols/sew.clj")) "no Sew adapter source")
  (is (nil? (io/resource "resolver_sim/protocols/sew/host.clj")) "no Sew host wiring")
  (is (nil? (preg/get-protocol "sew-v1")))
  (is (not-any? #{"sew-v1"} (preg/known-protocol-ids)))
  (is (some #{"yield-v1"} (preg/known-protocol-ids))))

(deftest prf-alone-replays-a-yield-v1-scenario
  (binding [chain/*allow-dirty* true]
    (let [scenario (-> y06 sc/load-scenario-file norm/normalize-scenario)
          result (replay/replay-with-protocol yield/protocol scenario)]
      (is (= :pass (:outcome result)))
      (is (pos? (:events-processed result))))))

(deftest prf-alone-resolves-suites-from-the-generic-registry
  (let [resolved (plan/resolve-plan (suites/compose-suite-registry {}) :suite/yield-partial-fill-v1)]
    (is (= :suite/yield-partial-fill-v1 (:suite/id resolved)))
    (is (seq (:executions resolved)))))

(deftest prf-alone-validates-the-generic-benchmark-packs
  (let [errors (binding [*out* (java.io.StringWriter.)]
                 (:errors (benchmark/validate {})))]
    (is (sequential? errors))
    (testing "the generic pack suite resolves; no generic pack names an unknown suite"
      (is (not-any? #(re-find #"Unknown suite :suite/yield-partial-fill-v1" %) errors)))))

;; --- Configuration 3: unavailable or incompatible application ----------------

(deftest requesting-a-sew-suite-without-the-application-names-the-suite
  (let [data (thrown-ex-data #(plan/resolve-plan (suites/compose-suite-registry {}) :suite/prf-replay-v1))]
    (is (= "Unknown suite" (:message data)))
    (is (= :suite/prf-replay-v1 (:suite/id data)))
    (is (not-any? #{:suite/prf-replay-v1} (:known data)))))

(deftest requesting-the-sew-protocol-replay-bridges-names-the-capability
  (doseq [call [#(replay/build-context [] {})
                #(replay/sew-dispatch-action {} {} {})
                #(replay/sew-check-invariants-single {})
                #(replay/sew-check-invariants-transition {} {})]]
    (let [data (thrown-ex-data call)]
      (is (= "sew-v1" (:missing-capability data)))
      (is (re-find #"\"sew-v1\" is unavailable" (:message data)))
      (is (some #{"yield-v1"} (:known-protocols data))))))

(deftest sew-v1-host-options-are-required-and-named
  (let [replay-result {:protocol/id "sew-v1" :outcome :pass :world {:w 1} :source {:scenario-id "s1"}}]
    (testing "every host-supplied hook names its missing option"
      (is (= :claimable-classification-fns
             (:missing-option (thrown-ex-data #(extraction/claimable-classification replay-result "run" nil)))))
      (is (= :post-replay-checks
             (:missing-option (thrown-ex-data #(child/post-replay-check nil "sew-v1" {:w 1})))))
      (is (= :evidence-adapters
             (:missing-option (thrown-ex-data #(witness-build/load-adapter "sew-v1" nil)))))
      (is (= :terminal-states
             (:missing-option (thrown-ex-data #(time-invariants/no-action-after-finality? {} {}))))))
    (testing "generic protocols need none of them"
      (is (= "not-applicable"
             (get (extraction/claimable-classification {:protocol/id "yield-v1" :world {}} "run") "status")))
      (is (nil? (child/post-replay-check nil "yield-v1" {:w 1}))))))

(deftest incompatible-host-options-are-rejected-intelligibly
  (let [replay-result {:protocol/id "sew-v1" :outcome :pass :world {:w 1} :source {:scenario-id "s1"}}]
    (testing "a host map for another protocol does not satisfy sew-v1"
      (is (= :claimable-classification-fns
             (:missing-option (thrown-ex-data #(extraction/claimable-classification
                                                replay-result "run" {"other" (fn [& _] {})}))))))
    (testing "a non-function entry is reported as incompatible, not invoked"
      (let [data (thrown-ex-data #(extraction/claimable-classification replay-result "run" {"sew-v1" :not-a-fn}))]
        (is (= :claimable-classification-fns (:incompatible-option data)))
        (is (re-find #"Incompatible host" (:message data)))))
    (testing "an adapter map for the wrong protocol is reported as missing"
      (is (= :evidence-adapters
             (:missing-option (thrown-ex-data #(witness-build/load-adapter "sew-v1" {"other" {:x 1}}))))))))

(deftest sew-gated-cli-commands-report-the-missing-capability
  (is (nil? (io/resource "resolver_sim/protocols/sew.clj")))
  (testing "the capability is named by the helper"
    (is (= "sew-v1" (:capability (dispatch/missing-capability :benchmark-validate))))
    (is (nil? (dispatch/missing-capability :backstop))))
  (testing "the CLI says which capability is missing instead of 'Unknown command'"
    (let [out (java.io.StringWriter.)
          code (binding [*out* out] (dispatch/run ["benchmark" "validate"]))]
      (is (= 2 code))
      (is (re-find #"requires the application capability \"sew-v1\"" (str out)))
      (is (not (re-find #"Unknown command" (str out))))))
  (testing "a genuinely unknown command is still reported as unknown"
    (let [out (java.io.StringWriter.)
          code (binding [*out* out] (dispatch/run ["no-such-command"]))]
      (is (= 2 code))
      (is (re-find #"Unknown command" (str out))))))

(deftest host-declared-capability-is-not-blocked-by-the-capability-check
  (let [out (java.io.StringWriter.)]
    (binding [*out* out]
      (dispatch/run ["benchmark" "validate"] {:capabilities #{"sew-v1"}}))
    (is (not (re-find #"requires the application capability" (str out))))
    (is (nil? (binding [dispatch/*application-capabilities* #{"sew-v1"}]
                (dispatch/missing-capability :benchmark-validate))))))

(deftest host-declaring-a-different-capability-is-rejected-intelligibly
  (let [out (java.io.StringWriter.)
        code (binding [*out* out] (dispatch/run ["benchmark" "validate"] {:capabilities #{"yield-v2"}}))]
    (is (= 2 code))
    (is (re-find #"requires the application capability \"sew-v1\", which the host has not declared" (str out)))
    (is (re-find #"Declared capabilities: yield-v2" (str out)))
    (is (not (re-find #"Unknown command" (str out))))))

;; --- Host capability declaration: validation and inheritance ------------------

(defn- captured-run
  "Run the CLI with `host-opts`, returning its exit code and printed output."
  [args host-opts]
  (let [out (java.io.StringWriter.)
        code (binding [*out* out] (dispatch/run args host-opts))]
    {:code code :out (str out)}))

(deftest string-capabilities-are-rejected-with-the-offending-value
  (let [data (thrown-ex-data #(dispatch/run ["benchmark" "validate"] {:capabilities "sew-v1"}))]
    (is (= :invalid-capabilities (:reason data)))
    (is (= :capabilities (:invalid-option data)))
    (is (= "sew-v1" (:value data)))
    (is (re-find #":capabilities" (:message data)))))

(deftest non-collection-capability-values-are-rejected
  (doseq [bad [:sew-v1 42 #{:sew-v1} ["sew-v1" 1]]]
    (is (= :invalid-capabilities
           (:reason (thrown-ex-data #(dispatch/run ["benchmark" "validate"] {:capabilities bad})))))))

(deftest vector-capabilities-are-accepted-and-nil-declares-none
  (let [seen (atom [])]
    (with-redefs [benchmark/validate (fn [_] (swap! seen conj dispatch/*application-capabilities*) {:exit-code 0})]
      (is (= 0 (:code (captured-run ["benchmark" "validate"] {:capabilities ["sew-v1"]}))))
      (let [none (captured-run ["benchmark" "validate"] {:capabilities nil})]
        (is (= 2 (:code none)))
        (is (re-find #"requires the application capability \"sew-v1\"" (:out none)))))
    (is (= [#{"sew-v1"}] @seen))))

(deftest nested-run-without-capabilities-inherits-the-outer-declaration
  (let [calls (atom 0)
        inner (atom nil)]
    (with-redefs [benchmark/validate
                  (fn [_]
                    (when (= 1 (swap! calls inc))
                      (reset! inner (captured-run ["benchmark" "validate"] {})))
                    {:exit-code 0})]
      (dispatch/run ["benchmark" "validate"] {:capabilities #{"sew-v1"}}))
    (is (= 0 (:code @inner)))
    (is (not (re-find #"requires the application capability" (:out @inner))))))

(deftest nested-run-with-explicit-empty-capabilities-clears-the-outer-declaration
  (let [calls (atom 0)
        inner (atom nil)]
    (with-redefs [benchmark/validate
                  (fn [_]
                    (when (= 1 (swap! calls inc))
                      (reset! inner (captured-run ["benchmark" "validate"] {:capabilities #{}})))
                    {:exit-code 0})]
      (dispatch/run ["benchmark" "validate"] {:capabilities #{"sew-v1"}}))
    (is (= 2 (:code @inner)))
    (is (re-find #"requires the application capability \"sew-v1\"" (:out @inner)))))

(deftest bare-run-still-sees-no-capabilities-and-rejects-sew-commands
  (is (= #{} dispatch/*application-capabilities*))
  (let [{:keys [code out]} (captured-run ["benchmark" "validate"] nil)]
    (is (= 2 code))
    (is (re-find #"requires the application capability \"sew-v1\"" out))))
