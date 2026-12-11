(ns resolver-sim.generators.actions-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.generators.actions :as actions]
            [resolver-sim.protocols.protocol :as proto]))

(defn- fixture-adapter []
  (reify proto/SimulationAdapter
    (protocol-id [_] "fixture-v1")
    (init-world [_ scenario] (or (:world scenario) {}))
    (build-execution-context [_ agents _] {:agent-index (into {} (map (juxt :id identity) agents))})
    (dispatch-action [_ _ world event]
      {:ok (= "accepted" (:action event)) :world world})
    (check-invariants-single [_ _] {:ok? true :violations nil})
    (check-invariants-transition [_ _ _] {:ok? true :violations nil})
    (world-snapshot [_ world] world)
    (available-actions [_ _ actor]
      (when (= actor "agent-b")
        [{:action "rejected" :params {:value 0}}
         {:action :accepted :params {:value 1}}]))
    (resolve-id-alias [_ event _] {:ok true :event event})
    (created-id [_ _ _] nil)
    (open-entities [_ _] [])
    (project-state [_ world query] (get world query))))

(deftest legal-actions-use-the-generic-adapter-contract
  (let [adapter (fixture-adapter)
        agents [{:id "agent-a"} {:id "agent-b"}]
        context (proto/build-execution-context adapter agents {})
        events (actions/valid-next-actions adapter context {} 3 77)]
    (is (= [{:seq 3 :time 77 :agent "agent-b" :action "accepted" :params {:value 1}}]
           events))))
