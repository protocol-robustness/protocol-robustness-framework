(ns resolver-sim.research.coalitions-epochs-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.research.coalitions :as coalitions]
            [resolver-sim.research.epochs :as epochs]
            [resolver-sim.research.interactions :as interactions]
            [resolver-sim.stochastic.rng :as rng]))

(defn- root [domain value]
  (ref/sha256-ref (canonical/domain-hash domain value)))

(deftest coalition-accounting-excludes-internal-transfers
  (let [casebook (edn/read-string
                  (slurp "examples/researcher-incentive/eas-10/coalition-case.edn"))
        result (coalitions/coalition-payoff (:coalition-input casebook))]
    (is (= 150 (:reward-obligations result)))
    (is (= 130 (:realised-rewards result)))
    (is (= 100 (:bond-refunds result)))
    (is (= 10 (:bond-forfeitures result)))
    (is (= {:in 20 :out 20 :net 0} (:peer-transfers result)))
    (is (= 100 (:net result)))
    (is (= :evidence/observed-single-trace (:evidence-class result)))
    (is (= 105 (get-in result [:individual-payoffs :author :net])))
    (is (= :declared-coalitions
           (get-in result [:deviation-domain :deviation-domain/coalition-scope])))
    (is (thrown? clojure.lang.ExceptionInfo
                 (coalitions/coalition-payoff
                  {:coalition/id :bad
                   :members {:a {:transfers-in 5} :b {:transfers-out 3}}})))))

(deftest hidden-common-control-is-invisible-to-strategy-but-used-by-evaluator
  (let [activity (root :research-ratification-v1 :activity)
        a {:principal/kind :opaque-id :principal/ref "a"}
        b {:principal/kind :opaque-id :principal/ref "b"}
        hidden (interactions/build-relationship
                {:type :common-control :subjects [a b] :activity-root activity
                 :provenance :confidential-model-ground-truth
                 :evidence-roots [(root :research-ratification-v1 :hidden-control)]
                 :status :verified :determination-root (root :research-ratification-v1 :authority)})
        participant {:participant/id :a :role :reviewer :hidden-relationships [hidden]}
        view (coalitions/coalition-view participant {:oracle {:correct? false}})
        result (coalitions/independence-assessment
                {:activity-root activity :author a :reviewer b :relationships [hidden]})
        concealed (coalitions/independence-assessment
                   {:activity-root activity :author a :reviewer b :relationships []})]
    (is (not (contains? view :hidden-relationships)))
    (is (not (contains? view :oracle)))
    (is (= :not-independent (:status result)))
    (is (= :verified-conflict (:reason result)))
    (is (= :independence-unknown (:status concealed)))
    (is (= :no-applicable-relationship-record (:reason concealed)))))

(deftest generic-epoch-run-carries-unresolved-items-and-held-bonds
  (let [result (epochs/run-research-epochs
                {:label "test research epochs" :epochs 2 :seed 17
                 :initial-state {:responsibilities {} :bonds {} :epoch/history []
                                 :challenge-history [] :strategy-state {:alice :honest}
                                 :budgets {:alice 50}}
                 :transition (fn [epoch state _params _rng]
                               (cond-> (-> state
                                           (assoc :epoch/events [{:step :research :epoch epoch}]
                                                  :budget-debits [{:participant :alice :amount 2}])
                                           (update-in [:budgets :alice] - 2)
                                           (update :challenge-history conj {:epoch epoch}))
                                 (= epoch 1)
                                 (-> (assoc-in [:responsibilities :review] {:status :pending})
                                     (assoc-in [:bonds :challenge] {:status :held :amount 10}))
                                 (= epoch 2)
                                 (assoc-in [:bonds :challenge :status] :held)))})]
    (is (= 2 (:epochs result)))
    (is (= 2 (count (:history result))))
    (is (= :pending (get-in (last (:history result)) [:responsibilities :review :status])))
    (is (= :held (get-in (last (:history result)) [:bonds :challenge :status])))
    (is (= 46 (get-in (last (:history result)) [:budgets :alice])))
    (is (= [{:epoch 1} {:epoch 2}] (:challenge-history (last (:history result)))))
    (is (= :honest (get-in (last (:history result)) [:strategy-state :alice])))
    (is (= 2 (count (get-in (last (:history result)) [:epoch/history]))))))

(deftest generic-epoch-run-rejects-silent-held-bond-reset
  (is (thrown? clojure.lang.ExceptionInfo
               (epochs/run-research-epochs
                {:epochs 2 :seed 1
                 :initial-state {:responsibilities {} :bonds {}}
                 :transition (fn [epoch state _params _rng]
                               (if (= epoch 1)
                                 (assoc state :epoch/events []
                                              :bonds {:bond {:status :held}})
                                 (assoc state :epoch/events [] :bonds {})))}))))

(deftest policy-sweep-pairs-one-parameter-and-is-seed-reproducible
  (let [experiments [{:id :reference :policy-root (root :research-ratification-v1 :reference)
                      :changed-variable :policy/bond :changed-value 100
                      :seed 31 :parameters {}}
                     {:id :no-bond-control :policy-root (root :research-ratification-v1 :no-bond)
                      :changed-variable :policy/bond :changed-value 0
                      :seed 31 :parameters {}}]
        persisted (atom [])
        transition (fn [epoch state params seeded-rng]
                     (assoc state :random-draw (rng/next-int seeded-rng 10000)
                                  :policy/bond (:policy/bond params)
                                  :epoch/events [{:epoch epoch :action :challenge}]))
        input {:experiments experiments :transition transition :epochs 3
               :initial-state {:responsibilities {} :bonds {}}
               :workload-root (root :research-ratification-v1 :workload)
               :initial-state-root (root :research-ratification-v1 :initial-state)
               :baseline-id :reference
               :persist-trace-fn (fn [dir label history]
                                    (swap! persisted conj {:dir dir :label label
                                                          :history history}))}
        first-run (epochs/run-policy-sweep input)
        second-run (epochs/run-policy-sweep input)]
    (is (= 2 (count first-run)))
    (is (= :paired-controlled-variation (:comparison/scope (first first-run))))
    (is (= (mapv :result first-run) (mapv :result second-run)))
    (is (= 31 (:seed (first first-run))))
    (is (= 4 (count @persisted)))
    (is (every? #(= 3 (count (:history %))) @persisted))
    (is (thrown? clojure.lang.ExceptionInfo
                 (epochs/run-policy-sweep
                  (assoc input :experiments
                         (update experiments 1 assoc :changed-variable :policy/reward)))))))
