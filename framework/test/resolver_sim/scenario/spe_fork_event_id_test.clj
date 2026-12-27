(ns resolver-sim.scenario.spe-fork-event-id-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.benchmark.incentive-model :as incentive-model]
            [resolver-sim.benchmark.incentive-deviation-domain :as deviation-domain]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as hash-reference]
            [resolver-sim.benchmark.researcher-reward :as researcher-reward]
            [resolver-sim.research.epochs :as research-epochs]
            [resolver-sim.sim.stochastic-equilibrium :as stochastic-equilibrium]))

(defn- strategic-root [value]
  (hash-reference/sha256-ref
   (canonical/domain-hash :evidence-record {:strategic-test/value value})))

(deftest repeated-game-examination-is-bound-to-a-starting-checkpoint
  (let [initial-state {:strategy-state {:alice :cooperate}
                       :challenge-history []
                       :responsibilities {}
                       :bonds {}}
        checkpoint-root (strategic-root initial-state)
        model (incentive-model/build-model
               {:incentive-model/id :model/checkpoint-repeated-game
                :incentive-model/subject-root checkpoint-root
                :incentive-model/participant-roles [:participant/alice]
                :incentive-model/payoff-interpretation :expected-net-payoff
                :incentive-model/rewards {:cooperation 100 :deviation 150}
                :incentive-model/penalties {:punishment 100}
                :incentive-model/costs {}
                :incentive-model/evaluator-semantics-root
                (strategic-root :grim-trigger-threshold)
                :incentive-model/policy-roots [(strategic-root :grim-trigger-policy)]})
        domain (deviation-domain/build-domain
                {:deviation-domain/id :domain/checkpoint-repeated-game
                 :deviation-domain/subject-root checkpoint-root
                 :deviation-domain/incentive-model-root (:incentive-model/root model)
                 :deviation-domain/baseline-strategy :strategy/grim-trigger
                 :deviation-domain/participants [:participant/alice]
                 :deviation-domain/deviations [:deviation/one-shot]
                 :deviation-domain/coalition-scope :none
                 :deviation-domain/constraints {:checkpoint/root checkpoint-root
                                                :deviation/timing :cooperative-path
                                                :punishment/credibility :declared-assumption}
                 :deviation-domain/evaluation-method :observed-single-trace})
        reward-policy (researcher-reward/build-policy
                       {:accepted-contribution-types #{:approval :adversarial-finding}
                        :required-verification #{:verified}
                        :required-claim-statuses #{:established}
                        :reward-amount 100 :reward-currency "synthetic-unit"
                        :split-rules {:default :full}
                        :duplicate-rule {:mode :reject}
                        :conflict-of-interest-rule {:mode :reject}})
        reward-input {:researcher "alice"
                      :assignment-root checkpoint-root
                      :contribution-root checkpoint-root
                      :verification {:verified? true}
                      :duplicate? false
                      :conflict-of-interest? false}
        approval-eligibility (researcher-reward/evaluate
                              (merge reward-input
                                     {:policy reward-policy
                                      :contribution-type :approval
                                      :claim {:claimable? true
                                              :research-claim/status :established
                                              :research-claim/conclusion :favorable}}))
        adverse-eligibility (researcher-reward/evaluate
                             (merge reward-input
                                    {:policy reward-policy
                                     :contribution-type :adversarial-finding
                                     :claim {:claimable? true
                                             :research-claim/status :established
                                             :research-claim/conclusion :adverse}}))
        repeated-run
        (research-epochs/run-research-epochs
         {:label "checkpoint-bound grim-trigger reference"
          :epochs 5 :seed 41 :initial-state initial-state
          :transition
          (fn [epoch state _params _rng]
            (let [action (case epoch
                           (1 2) :cooperate
                           3 :one-shot-deviation
                           4 :punishment-activated
                           5 :punishment-persisted)
                  payoff (case action
                           :cooperate 100
                           :one-shot-deviation 150
                           0)
                  event {:epoch epoch :participant :participant/alice
                         :action action :payoff payoff}
                  strategy (if (>= epoch 4) :punishment :cooperate)]
              (-> state
                  (assoc :epoch/events [event])
                  (assoc-in [:strategy-state :alice] strategy)
                  (update :game/events (fnil conj []) event))))})
        events (mapcat :epoch/events (:history repeated-run))
        cooperative-history (filterv #(= :cooperate (:action %)) events)
        deviation-event (first (filter #(= :one-shot-deviation (:action %)) events))
        punishment-activation (first (filter #(= :punishment-activated (:action %)) events))
        punishment-persistence (filterv #(= :punishment-persisted (:action %)) events)
        payoffs {:R (:payoff (first cooperative-history))
                 :T (:payoff deviation-event)
                 :P (:payoff punishment-activation)}
        scenario-evidence {:epoch-sequence (mapv :epoch events)
                           :cooperative-history cooperative-history
                           :deviation-event deviation-event
                           :punishment-activation punishment-activation
                           :punishment-persistence punishment-persistence
                           :branch-payoff-projection payoffs}
        repeated-domain {:actors :single :duration-epochs 1
                         :timing :cooperative-path
                         :actions #{:one-shot-deviation}
                         :coalitions? false
                         :checkpoint/root checkpoint-root
                         :incentive-model/root (:incentive-model/root model)
                         :deviation-domain/root (:deviation-domain/root domain)}
        report (stochastic-equilibrium/evaluate-grim-trigger-deterrence
                {:aggregated-stats {}}
                :payoffs payoffs
                :discount-factor 0.95
                :deviation-domain repeated-domain
                :evidence-tier :scenario-backed
                :scenario-evidence scenario-evidence)
        unverified-punishment (stochastic-equilibrium/evaluate-grim-trigger-deterrence
                               {:aggregated-stats {}}
                               :payoffs payoffs
                               :discount-factor 0.95
                               :deviation-domain repeated-domain
                               :evidence-tier :scenario-backed
                               :scenario-evidence scenario-evidence
                               :assume-punishment-credible? false)
        evidence {:checkpoint/root checkpoint-root
                  :incentive-model/root (:incentive-model/root model)
                  :deviation-domain/root (:deviation-domain/root domain)
                  :researcher-reward/policy-root
                  (:researcher-reward-policy/root reward-policy)
                  :researcher-reward/approval-root
                  (:researcher-reward-eligibility/root approval-eligibility)
                  :researcher-reward/adverse-finding-root
                  (:researcher-reward-eligibility/root adverse-eligibility)
                  :scenario-evidence scenario-evidence
                  :theorem/root (:theorem/root-hash report)
                  :punishment/credibility (:punishment/credibility report)}
        evidence-root (hash-reference/sha256-ref
                       (canonical/domain-hash "strategic-repeated-game-checkpoint.v1"
                                              evidence))]
    (is (= [1 2 3 4 5] (mapv :epoch/index (:history repeated-run))))
    (is (= 2 (count cooperative-history)))
    (is (= 3 (:epoch deviation-event)))
    (is (= 4 (:epoch punishment-activation)))
    (is (= [5] (mapv :epoch punishment-persistence)))
    (is (= checkpoint-root (:incentive-model/subject-root model)))
    (is (= checkpoint-root (:deviation-domain/subject-root domain)))
    (is (:reward/eligible? approval-eligibility))
    (is (:reward/eligible? adverse-eligibility))
    (is (= (:reward/amount approval-eligibility)
           (:reward/amount adverse-eligibility)))
    (is (= :adverse
           (get-in adverse-eligibility [:claim/evidence :research-claim/conclusion])))
    (is (= :scenario-backed (:evidence-tier report)))
    (is (= :deviation-deterred (:claim/conclusion report)))
    (is (= :assumed (:punishment/credibility report)))
    (is (= :inconclusive (:status unverified-punishment)))
    (is (= :unverified (:punishment/credibility unverified-punishment)))
    (is (string? (:theorem/root-hash report)))
    (is (= evidence-root
           (hash-reference/sha256-ref
            (canonical/domain-hash "strategic-repeated-game-checkpoint.v1"
                                   evidence))))))
