(ns resolver-sim.research.coalitions-epochs-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.benchmark.incentive-model :as incentive-model]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.protocols.registry :as registry]
            [resolver-sim.protocols.research.extension]
            [resolver-sim.research.coalitions :as coalitions]
            [resolver-sim.research.epochs :as epochs]
            [resolver-sim.research.interactions :as interactions]
            [resolver-sim.benchmark.researcher-reward :as researcher-reward]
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

(deftest replayed-coalition-payoff-is-bound-to-its-starting-checkpoint
  (let [casebook (edn/read-string
                  (slurp "examples/researcher-incentive/eas-10/coalition-case.edn"))
        adapter (registry/get-protocol "research-v1")
        result (replay/replay-with-protocol
                adapter casebook
                {:flags {:world-checkpoint-policy :retain-all}})
        checkpoint (get-in result [:world-checkpoints 0])
        checkpoint-root (replay/world-state-root adapter checkpoint)
        final-world (get-in (last (:trace result)) [:world])
        coalition (get-in final-world [:research/coalition])
        actual-payoff (get-in final-world [:research/coalition :payoff])
        participant-views (mapv :participant/view (:proposals coalition))
        model (incentive-model/build-model
               {:incentive-model/id :model/eas-10-checkpoint-coalition
                :incentive-model/subject-root checkpoint-root
                :incentive-model/participant-roles [:role/researcher :role/reviewer]
                :incentive-model/payoff-interpretation :net-payoff
                :incentive-model/rewards {:approval :scenario-defined}
                :incentive-model/penalties {:conflict-of-interest :scenario-defined}
                :incentive-model/costs {:investigation :scenario-defined}
                :incentive-model/evaluator-semantics-root
                (root :evidence-record
                      {:eas-10-checkpoint-coalition :payoff-semantics})
                :incentive-model/policy-roots
                [(root :evidence-record
                       {:eas-10-checkpoint-coalition :eligibility-policy})]})
        transfers (get-in final-world [:research/coalition :transfers])
        members (reduce (fn [members {:keys [from to amount]}]
                          (-> members
                              (update-in [from :transfers-out] (fnil + 0) amount)
                              (update-in [to :transfers-in] (fnil + 0) amount)))
                        (get-in casebook [:replay-coalition-input :members])
                        transfers)
        checkpoint-payoff (coalitions/coalition-payoff
                           (assoc (:replay-coalition-input casebook)
                                  :subject-root checkpoint-root
                                  :incentive-model-root (:incentive-model/root model)
                                  :members members))
        coalition-deviation (coalitions/coalition-payoff
                             (assoc (:coalition-input casebook)
                                    :subject-root checkpoint-root
                                    :incentive-model-root (:incentive-model/root model)))
        coalition-uplift (- (:net coalition-deviation) (:net checkpoint-payoff))
        reward-policy (researcher-reward/build-policy
                       {:accepted-contribution-types #{:approval :adversarial-finding}
                        :required-verification #{:verified}
                        :required-claim-statuses #{:accepted}
                        :reward-amount 100 :reward-currency "synthetic-unit"
                        :split-rules {:default :full}
                        :duplicate-rule {:mode :reject}
                        :conflict-of-interest-rule {:mode :reject}})
        reward-input {:policy reward-policy
                      :researcher "author"
                      :assignment-root checkpoint-root
                      :contribution-root checkpoint-root
                      :contribution-type :adversarial-finding
                      :verification {:verified? true}
                      :claim {:claimable? true :research-claim/status :accepted}
                      :duplicate? false :conflict-of-interest? false}
        reward-at-checkpoint (researcher-reward/evaluate reward-input)
        retry-reward-at-checkpoint (researcher-reward/evaluate reward-input)
        approval-authority {:authority/id "eas-10-checkpoint-review"
                            :authority/root checkpoint-root
                            :authority/authorized? true}
        proposal (researcher-reward/build-proposal
                  {:eligibility reward-at-checkpoint :policy reward-policy})
        retried-proposal (researcher-reward/build-proposal
                          {:eligibility retry-reward-at-checkpoint
                           :policy reward-policy})
        obligation (researcher-reward/build-obligation
                    {:proposal proposal :eligibility reward-at-checkpoint
                     :approval-authority approval-authority})
        retried-obligation (researcher-reward/build-obligation
                            {:proposal retried-proposal
                             :eligibility retry-reward-at-checkpoint
                             :approval-authority approval-authority})]
    (is (= :pass (:outcome result)))
    (is (some? checkpoint))
    (is (= checkpoint-root (:incentive-model/subject-root model)))
    (is (= checkpoint-root
           (get-in checkpoint-payoff
                   [:deviation-domain :deviation-domain/subject-root])))
    (is (= :declared-coalitions
           (get-in checkpoint-payoff
                   [:deviation-domain :deviation-domain/coalition-scope])))
    (is (= (:net actual-payoff) (:net checkpoint-payoff)))
    (is (= (:individual-payoffs actual-payoff)
           (:individual-payoffs checkpoint-payoff)))
    (is (= (:peer-transfers actual-payoff)
           (:peer-transfers checkpoint-payoff)))
    (is (= checkpoint-root
           (get-in coalition-deviation
                   [:deviation-domain :deviation-domain/subject-root])))
    (is (= 100 (:net coalition-deviation)))
    (is (= 105 (get-in coalition-deviation [:individual-payoffs :author :net])))
    (is (= -5 (get-in coalition-deviation [:individual-payoffs :reviewer :net])))
    (is (= 130 coalition-uplift))
    (is (every? (fn [view]
                  (not-any? #(contains? view %)
                            [:oracle :hidden-controller :hidden-relationships]))
                participant-views))
    (is (= :not-independent
           (get-in coalition [:known-control-independence :status])))
    (is (= :independence-unknown
           (get-in coalition [:concealed-control-validator-view :status])))
    (is (ref/valid-sha256-ref? (:workflow/root coalition)))
    (is (= checkpoint-root
           (:contribution/root reward-at-checkpoint)))
    (is (= (:reward/key reward-at-checkpoint) (:reward/key retry-reward-at-checkpoint)))
    (is (= (:researcher-reward-proposal/root proposal)
           (:researcher-reward-proposal/root retried-proposal)))
    (is (= (:researcher-reward-obligation/root obligation)
           (:researcher-reward-obligation/root retried-obligation)))))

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
                {:activity-root activity :author a :reviewer b :relationships [hidden] :relationships-complete? true})
        concealed (coalitions/independence-assessment
                   {:activity-root activity :author a :reviewer b :relationships [] :relationships-complete? true})]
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
