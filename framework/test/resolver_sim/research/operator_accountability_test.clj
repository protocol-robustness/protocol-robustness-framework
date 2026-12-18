(ns resolver-sim.research.operator-accountability-test
  "EAS-08 operator accountability and disposition.

   Withdrawal completion, operator availability, operator accountability and
   disposition are separate dimensions. These tests pin each outcome, the
   independence of accountability from the owner self-service fallback, the
   absence of economic effects, tamper detection and deterministic replay."
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.protocols.protocol :as proto]
            [resolver-sim.protocols.research-withdrawal :as research]
            [resolver-sim.research.operator-accountability :as operator]
            [resolver-sim.scenario.runner :as scenario-runner]))

(def ^:private dir "examples/researcher-incentive/eas-08/")

(defn- load-scenario [file] (edn/read-string (slurp (str dir file))))

(defn- run [scenario]
  (replay/replay-events research/protocol scenario {:run-id "operator-accountability"}))

(defn- strict [scenario]
  (let [result (scenario-runner/run-collection
                {:entries [{:name (:scenario-id scenario) :scenario scenario}]
                 :replay-fn #(replay/replay-events research/protocol %
                                                   {:run-id "operator-accountability"})}
                {:strict-qualification? true})]
    (first (:results result))))

(defn- final-world [result] (:world (last (:trace result))))

(defn- rejected [result]
  (mapv (juxt :seq :error) (filter #(= :rejected (:result %)) (:trace result))))

(defn- determination [result] (:research/operator-determination (final-world result)))
(defn- disposition [result] (:research/operator-disposition (final-world result)))

(def ^:private within-deadline "withdrawal-operator-performs-within-deadline.edn")
(def ^:private breach "withdrawal-operator-timeout-disposition.edn")
(def ^:private excused "withdrawal-operator-exception-excused.edn")
(def ^:private insufficient "withdrawal-operator-insufficient-evidence.edn")
(def ^:private fallback-fails "withdrawal-operator-fallback-fails.edn")

(defn- append-event [scenario event]
  (update scenario :events conj (assoc event :seq (count (:events scenario)))))

;; --- required outcomes -----------------------------------------------------

(deftest operator-performs-within-deadline
  (let [scenario (load-scenario within-deadline)
        result (run scenario)]
    (is (:pass? (strict scenario)))
    (is (= [] (rejected result)))
    (is (= :fulfilled (:determination/outcome (determination result))))
    (is (= :served-within-deadline (:determination/reason (determination result))))
    (is (= :none (:disposition/status (disposition result))))))

(deftest operator-unavailable-fallback-succeeds-breach-established-under-explicit-policy
  (let [scenario (load-scenario breach)
        result (run scenario)
        world (final-world result)]
    (is (:pass? (strict scenario)))
    (testing "the fallback succeeded: withdrawal liveness is demonstrated"
      (is (= :completed (get-in world [:research/operator-liveness :status])))
      (is (true? (get-in world [:research/operator-liveness :valid?]))))
    (testing "and the operator is still in breach under the explicit policy"
      (is (= :breach-established (:determination/outcome (determination result))))
      (is (= :deadline-missed-without-exception
             (:determination/reason (determination result))))
      (is (= :record-only (:disposition/status (disposition result)))))))

(deftest operator-unavailable-fallback-succeeds-recognised-exception-applies
  (let [scenario (load-scenario excused)
        result (run scenario)]
    (is (:pass? (strict scenario)))
    (is (= :excused (:determination/outcome (determination result))))
    (is (= :recognised-exception-applies (:determination/reason (determination result))))
    (is (= :none (:disposition/status (disposition result))))
    (is (= 1 (count (:determination/exception-roots (determination result)))))))

(deftest operator-unavailable-insufficient-evidence-is-undetermined
  (let [scenario (load-scenario insufficient)
        result (run scenario)]
    (is (:pass? (strict scenario)))
    (is (= :undetermined (:determination/outcome (determination result))))
    (is (= :exception-evidence-insufficient (:determination/reason (determination result))))
    (is (= :pending (:disposition/status (disposition result))))))

(deftest operator-unavailable-fallback-fails-accountability-is-still-determined
  (let [scenario (load-scenario fallback-fails)
        result (run scenario)
        world (final-world result)]
    (is (:pass? (strict scenario)))
    (testing "withdrawal liveness was not demonstrated"
      (is (= [[3 :research-operator-liveness-incomplete]] (rejected result)))
      (is (nil? (:research/operator-liveness world)))
      (is (= {} (get-in world [:research/settlement :paid]))))
    (testing "accountability does not depend on the fallback"
      (is (= :breach-established (:determination/outcome (determination result))))
      (is (= :record-only (:disposition/status (disposition result)))))))

(deftest recognised-kind-must-be-declared-and-late-service-is-a-miss
  (testing "an exception kind the policy does not recognise does not excuse"
    (let [scenario (-> (load-scenario excused)
                       (assoc-in [:events 2 :params :exception] :unlisted-reason))
          result (run scenario)]
      (is (= :breach-established (:determination/outcome (determination result))))))
  (testing "an exception whose window excludes the deadline does not excuse"
    (let [scenario (-> (load-scenario excused)
                       (assoc-in [:events 2 :params :window] [1011 1020]))
          result (run scenario)]
      (is (= :breach-established (:determination/outcome (determination result))))))
  (testing "service after the deadline is not service within it"
    (let [base (load-scenario within-deadline)
          scenario (assoc base :events
                          [(first (:events base))
                           (assoc (second (:events base)) :time 1011)
                           (assoc (last (:events base)) :seq 2)])
          result (run scenario)]
      (is (= :breach-established (:determination/outcome (determination result)))))))

;; --- fallback cannot overwrite operator failure -----------------------------

(deftest successful-fallback-cannot-overwrite-operator-failure
  (let [scenario (load-scenario breach)
        result (run scenario)
        before (determination result)]
    (testing "the evaluator takes no withdrawal or liveness input"
      (let [policy (get-in scenario [:protocol-params :operator-accountability-policy])
            missed (operator/observation {:operator "operator" :status :unavailable
                                          :at 1010 :source :operator-timeout})]
        (is (= {:outcome :breach-established :reason :deadline-missed-without-exception}
               (operator/evaluate policy [missed] [])))))
    (testing "a later fallback transition leaves the determination untouched"
      (let [later (run (append-event scenario
                                     {:time 1050 :agent "alice"
                                      :action "research-withdrawal-liveness-close"
                                      :params {}}))]
        (is (= before (determination later)))
        (is (= (disposition result) (disposition later)))))
    (testing "a transition that replaces a recorded determination is a violation"
      (let [world (final-world result)
            replaced (assoc-in world [:research/operator-determination
                                      :determination/outcome] :fulfilled)
            check (proto/check-invariants-transition research/protocol world replaced)]
        (is (false? (:ok? check)))
        (is (contains? (:violations check) :operator-determination-immutable))))))

(deftest repeated-disposition-cannot-duplicate-effects
  (let [scenario (load-scenario breach)
        once (run scenario)
        twice (run (append-event scenario {:time 1050 :agent "operator"
                                           :action "research-operator-disposition"
                                           :params {}}))
        recorded (fn [result]
                   (count (filter #(= :operator/disposition-recorded (:kind %))
                                  (:research/transitions (final-world result)))))]
    (is (= [[7 :research-operator-disposition-already-recorded]] (rejected twice)))
    (is (= 1 (recorded once)))
    (is (= 1 (recorded twice)))
    (is (= (determination once) (determination twice)))
    (is (= (disposition once) (disposition twice)))))

(deftest disposition-cannot-modify-withdrawal-state
  (let [scenario (load-scenario breach)
        result (run scenario)
        trace (:trace result)
        entry (fn [action] (first (filter #(= action (:action %)) trace)))
        before (:world (nth trace (dec (:seq (entry "research-operator-disposition")))))
        after (:world (entry "research-operator-disposition"))
        withdrawal-keys [:research/case :research/allocation :research/reproduction
                         :research/settlement :research/self-service-payments
                         :research/operator-service :research/operator-liveness
                         :research/withdrawal-attempts]]
    (is (some? (:research/operator-determination after)))
    (is (nil? (:research/operator-determination before)))
    (doseq [k withdrawal-keys]
      (is (= (get before k) (get after k)) (str k " is unchanged by disposition")))
    (is (false? (:disposition/economic-effect? (:research/operator-disposition after))))
    (testing "a disposition claiming an economic effect fails verification"
      (let [world (assoc-in (final-world result)
                            [:research/operator-disposition :disposition/economic-effect?]
                            true)
            check (proto/check-invariants-single research/protocol world)]
        (is (false? (:ok? check)))
        (is (contains? (:violations check) :operator-disposition-consistent))))))

;; --- tamper detection --------------------------------------------------------

(defn- verify-world [world]
  (operator/verify (:research/operator-accountability-policy world)
                   (get-in world [:research/operator-evidence :observations])
                   (get-in world [:research/operator-evidence :exceptions])
                   (:research/operator-determination world)
                   (:research/operator-disposition world)))

(deftest tampered-evidence-or-policy-bindings-fail-verification
  (let [world (final-world (run (load-scenario excused)))]
    (testing "the untouched world verifies and every invariant holds"
      (is (get-in (verify-world world) [:determination :valid?]))
      (is (get-in (verify-world world) [:disposition :valid?]))
      (is (:ok? (proto/check-invariants-single research/protocol world))))
    (testing "altered observation content with a stale root"
      (let [bad (assoc-in world [:research/operator-evidence :observations 0
                                 :observation/at] 1)]
        (is (some #{:observation-root-mismatch}
                  (get-in (verify-world bad) [:determination :issues])))
        (is (false? (:ok? (proto/check-invariants-single research/protocol bad))))))
    (testing "altered exception evidence with a stale root"
      (let [bad (assoc-in world [:research/operator-evidence :exceptions 0
                                 :exception/evidence-root] nil)]
        (is (some #{:exception-root-mismatch}
                  (get-in (verify-world bad) [:determination :issues])))))
    (testing "evidence replaced consistently still breaks the determination binding"
      (let [forged (operator/exception-claim {:operator "operator"
                                              :kind :scheduled-maintenance
                                              :window [1000 1020]
                                              :evidence-root nil})
            bad (assoc-in world [:research/operator-evidence :exceptions] [forged])]
        (is (some #{:determination-binding-mismatch}
                  (get-in (verify-world bad) [:determination :issues])))))
    (testing "the policy the determination is bound to cannot be swapped"
      (let [bad (assoc-in world [:research/operator-accountability-policy :deadline] 1100)
            check (proto/check-invariants-single research/protocol bad)]
        (is (some #{:determination-binding-mismatch}
                  (get-in (verify-world bad) [:determination :issues])))
        (is (contains? (:violations check) :operator-determination-bound))))
    (testing "a different disposition than the policy assigns"
      (let [bad (assoc-in world [:research/operator-disposition :disposition/status]
                          :record-only)]
        (is (some #{:disposition-root-mismatch :disposition-binding-mismatch}
                  (get-in (verify-world bad) [:disposition :issues])))))
    (testing "a stored determination with no policy cannot verify"
      (let [bad (dissoc world :research/operator-accountability-policy)]
        (is (false? (get-in (verify-world bad) [:determination :valid?])))))))

;; --- absent evidence, missing policy, unevaluated required checks ---------------

(deftest missing-or-incomplete-policy-cannot-qualify
  (testing "no policy: the disposition action is rejected and the run does not pass"
    (let [scenario (update (load-scenario breach) :protocol-params
                           dissoc :operator-accountability-policy)
          result (run scenario)
          verdict (strict scenario)]
      (is (= :research-operator-policy-invalid (second (last (rejected result)))))
      (is (not (:pass? verdict)))))
  (testing "each required policy element is required"
    (doseq [k [:operator :obligation :deadline :breach-rule :recognised-exceptions
               :disposition-by-outcome]]
      (let [scenario (update-in (load-scenario breach)
                                [:protocol-params :operator-accountability-policy] dissoc k)
            verdict (strict scenario)]
        (is (not (:pass? verdict)) (str "policy without " k " must not qualify")))))
  (testing "a disposition mapping that omits an outcome is incomplete"
    (let [scenario (update-in (load-scenario breach)
                              [:protocol-params :operator-accountability-policy
                               :disposition-by-outcome] dissoc :undetermined)]
      (is (not (:pass? (strict scenario)))))))

(deftest unevaluated-required-checks-cannot-qualify
  (testing "no disposition event: the required invariants were never checked"
    (let [scenario (update (load-scenario breach) :events #(vec (butlast %)))
          verdict (strict scenario)]
      (is (nil? (determination (run scenario))))
      (is (not (:pass? verdict)))))
  (testing "a wrong declared outcome is not accepted"
    (let [scenario (assoc-in (load-scenario breach)
                             [:expectations :terminal 0 :equals] :fulfilled)]
      (is (not (:pass? (strict scenario)))))))

(deftest absent-evidence-is-undetermined-not-breach-or-fulfilment
  (let [scenario (update (load-scenario within-deadline) :events
                         #(vec (concat (take 1 %) (drop 5 %))))
        scenario (update scenario :events
                         (fn [events] (vec (map-indexed #(assoc %2 :seq %1) events))))
        result (run scenario)]
    (is (= :undetermined (:determination/outcome (determination result))))
    (is (= :no-service-evidence (:determination/reason (determination result))))
    (is (= :pending (:disposition/status (disposition result))))))

(deftest evidence-is-restricted-to-the-declared-operator-and-closed-by-determination
  (let [scenario (load-scenario breach)]
    (testing "only the declared operator can report service"
      (let [result (run (-> scenario
                            (assoc :events [(first (:events scenario))])
                            (append-event {:time 1005 :agent "alice"
                                           :action "research-operator-service-observe"
                                           :params {:status :served}})))]
        (is (= [[1 :research-operator-observation-unauthorised]] (rejected result)))))
    (testing "no evidence may be added after the determination"
      (let [result (run (append-event
                         scenario {:time 1050 :agent "operator"
                                   :action "research-operator-exception-admit"
                                   :params {:exception :scheduled-maintenance
                                            :window [1000 1020]}}))]
        (is (= [[7 :research-operator-determination-final]] (rejected result)))
        (is (= (determination (run scenario)) (determination result)))))
    (testing "a liveness deadline that disagrees with the accountability deadline is rejected"
      (let [result (run (assoc-in scenario [:protocol-params :operator-accountability-policy
                                            :deadline] 1011))]
        (is (= :research-operator-policy-inconsistent (second (last (rejected result)))))))))

;; --- determinism and exposure --------------------------------------------------

(deftest replay-is-deterministic
  (doseq [file [within-deadline breach excused insufficient fallback-fails]]
    (let [scenario (load-scenario file)
          a (run scenario)
          b (run scenario)]
      (is (= (map :world (:trace a)) (map :world (:trace b))) file)
      (is (= (determination a) (determination b)) file)
      (is (= (:determination/root (determination a))
             (:determination/root (determination b))) file))))

(deftest determination-is-bound-and-exposed-in-public-state
  (let [world (final-world (run (load-scenario breach)))
        policy (:research/operator-accountability-policy world)
        public (proto/project-state research/protocol world :public-world)
        exposed (:research/operator-accountability public)
        determination (:determination exposed)]
    (is (= (operator/policy-root policy) (:policy-root exposed)))
    (is (= (:policy-root exposed) (:determination/policy-root determination)))
    (is (= "operator" (:determination/operator determination)))
    (is (= (:determination/root determination)
           (:disposition/determination-root (:disposition exposed))))
    (is (every? string? (:determination/observation-roots determination)))
    (testing "the record claims no independent adjudication or production authority"
      (is (= :simulated-evaluation (:determination/basis determination)))
      (is (false? (:determination/independent-adjudication? determination)))
      (is (false? (:determination/production-authority? determination))))
    (testing "the root commits to the policy: a different policy gives a different root"
      (is (not= (operator/policy-root policy)
                (operator/policy-root (assoc policy :deadline 1011)))))))

(deftest existing-six-event-fallback-scenario-is-preserved
  (let [scenario (load-scenario "withdrawal-operator-timeout.edn")
        result (run scenario)
        world (final-world result)]
    (is (:pass? (strict scenario)))
    (is (= 6 (:events-processed result)))
    (is (= :completed (get-in world [:research/operator-liveness :status])))
    (testing "it has no accountability state and is unaffected by the new dimension"
      (is (not (contains? world :research/operator-determination)))
      (is (not (contains? world :research/operator-accountability-policy)))
      (is (not (contains? (proto/project-state research/protocol world :public-world)
                          :research/operator-accountability))))))
