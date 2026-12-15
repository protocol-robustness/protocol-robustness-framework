(ns resolver-sim.protocols.research-strategy-replay-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is]]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.protocols.registry :as registry]
            [resolver-sim.protocols.research.extension]
            [resolver-sim.scenario.runner :as runner]
            [resolver-sim.scenario.suites :as suites]))

(defn- workflow [result]
  (let [world (get-in result [:trace (dec (:events-processed result)) :world])]
    (:research/challenge world)))

(defn- semantic-projection [workflow]
  {:strategy/id (:strategy/id workflow)
   :strategy/proposal (:strategy/proposal workflow)
   :oracle/challenge-valid? (:oracle/challenge-valid? workflow)
   :challenge/root (get-in workflow [:challenge :challenge/root])
   :disposition/status (get-in workflow [:challenge/disposition :challenge/status])
   :bond/post (select-keys (get-in workflow [:bond/post :bond])
                           [:gross-amount :fee :challenge/root :subject/root :policy/root])
   :bond/settlement (select-keys (get-in workflow [:bond/settlement])
                                 [:accepted? :disposition])
   :ratification/status (get-in workflow [:prior-ratification :ratification/status])
   :accounting (:accounting workflow)
   :strategy/payoff (:strategy/payoff workflow)
   :invariants (:invariants workflow)})

(deftest honest-and-spam-strategies-exercise-registered-replay-transitions
  (let [paths (suites/suite-paths :eas-09-researcher-strategies)
        scenarios (mapv #(edn/read-string (slurp %)) paths)
        adapter (registry/get-protocol (suites/suite-protocol-id
                                        :eas-09-researcher-strategies))
        replay-fn #(replay/replay-events adapter % {:run-id "eas-09-strategy-suite"})
        suite (runner/run-collection
               {:entries (mapv (fn [scenario]
                                 {:name (:scenario-id scenario) :scenario scenario})
                               scenarios)
                :replay-fn replay-fn}
               {:strict-qualification? true})
        honest-result (replay-fn (first scenarios))
        spam-result (replay-fn (second scenarios))
        honest (workflow honest-result)
        spam (workflow spam-result)
        suite-honest (workflow (get-in suite [:results 0 :replay-result]))
        suite-spam (workflow (get-in suite [:results 1 :replay-result]))
        spam-bond (get-in spam [:bond/settlement :state])]
    (is (= 2 (:total suite)))
    (is (:ok? suite))
    (is (every? :pass? (:results suite)))
    (is (= (semantic-projection suite-honest) (semantic-projection honest)))
    (is (= (semantic-projection suite-spam) (semantic-projection spam)))
    (is (= :honest-challenger (:strategy/id honest)))
    (is (not (contains? (:strategy/participant-view honest) :oracle)))
    (is (not (contains? (:strategy/participant-view honest) :hidden-relationships)))
    (is (true? (get-in honest [:bond/settlement :accepted?])))
    (is (= :refund (get-in honest [:bond/settlement :disposition])))
    (is (= -17 (get-in honest [:strategy/payoff :net])))
    (is (= 100 (get-in honest [:bond/post :bond :gross-amount])))
    (is (= 0 (get-in honest [:bond/post :bond :fee])))
    (is (= :spam-challenger (:strategy/id spam)))
    (is (= :rejected (get-in spam [:challenge/disposition :challenge/status])))
    (is (= :forfeit (get-in spam [:bond/settlement :disposition])))
    (is (= 100 (get-in spam-bond [:reserve :synthetic-unit])))
    (is (= -104 (get-in spam [:strategy/payoff :net])))
    (is (= 100 (get-in spam [:bond/post :bond :gross-amount])))
    (is (= 0 (get-in spam [:bond/post :bond :fee])))
    ;; Output-shape reconciliation: the reference reports accounting as the flat
    ;; keys used by the registered EAS-08 strict suite, so both suites read one shape.
    (is (= {:challenger/opening 500 :challenger/after-post 400
            :challenger/closing 400 :reserve/closing 100 :bond/held 0}
           (:accounting spam)))
    (is (every? true? (vals (:invariants spam))))
    (is (= (get-in spam [:challenge :challenge/root])
           (get-in spam [:bond/post :bond :challenge/root])))
    (is (= (get-in spam [:bond/post :bond :policy/root])
           (get-in spam [:bond/settlement :bond :policy/root])))))
