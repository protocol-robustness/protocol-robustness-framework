(ns resolver-sim.scenario.spe-fork-event-id-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.protocols.protocol :as proto]
            [resolver-sim.protocols.sew :as sew]
            [resolver-sim.protocols.sew.compat :as compat]
            [resolver-sim.scenario.subgame-counterfactual :as cf]
            [resolver-sim.benchmark.incentive-model :as incentive-model]
            [resolver-sim.benchmark.incentive-deviation-domain :as deviation-domain]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as hash-reference]
            [resolver-sim.benchmark.researcher-reward :as researcher-reward]
            [resolver-sim.research.epochs :as research-epochs]
            [resolver-sim.sim.stochastic-equilibrium :as stochastic-equilibrium]
            [resolver-sim.io.scenarios :as scen-io]))

(defn- strategic-root [value]
  (hash-reference/sha256-ref
   (canonical/domain-hash :evidence-record {:strategic-test/value value})))

(defn- fork-options [scenario]
  {:scenario scenario
   :agents (:agents scenario)})

(deftest fork-continuation-inherits-event-id-from-main-trace
  (testing "SPE fork replay preserves event-id on continuation events"
    (let [scenario   (scen-io/load-scenario-file "evaluation/scenarios/edn/S65_spe-fork-event-id-inheritance.edn")
          result     (replay/replay-with-protocol sew/protocol scenario
                                                  {:flags {:world-checkpoint-policy :retain-all}})
          trace      (:trace result)
          fork-world (get-in result [:world-checkpoints 2])
          res-entry  (nth trace 2)
          cont-events (->> (drop 3 trace)
                           (map replay/trace-entry->replay-event)
                           (map-indexed (fn [i e] (assoc e :seq (inc i)))))
          fork-result (replay/resume-from-snapshot
                       sew/protocol (:agents scenario) (:protocol-params scenario)
                       (:scenario-id scenario) fork-world
                       (into [{:seq 0 :time 1120 :agent "resolver" :action "execute_resolution"
                               :params (:params res-entry)}]
                             cont-events)
                       [] {} (fork-options scenario))
          settle-entry (first (filter #(= "execute_pending_settlement" (:action %))
                                      (:trace fork-result)))]
      (is (= :pass (:outcome result)))
      (is (= :pass (:outcome fork-result)))
      (is (= "evt-settle-main" (compat/event-id {:params (:params settle-entry)}))))))

(deftest fork-continuation-dedupes-duplicate-settlement-event-id
  (testing "Inherited event-id activates replay dedupe in fork continuations"
    (let [scenario   (scen-io/load-scenario-file "evaluation/scenarios/edn/S65_spe-fork-event-id-inheritance.edn")
          result     (replay/replay-with-protocol sew/protocol scenario
                                                  {:flags {:world-checkpoint-policy :retain-all}})
          trace      (:trace result)
          fork-world (get-in result [:world-checkpoints 2])
          res-entry  (nth trace 2)
          settle     (replay/trace-entry->replay-event (nth trace 3))
          dup-settle (assoc settle :seq 2 :time 1200)
          fork-result (replay/resume-from-snapshot
                       sew/protocol (:agents scenario) (:protocol-params scenario)
                       (:scenario-id scenario) fork-world
                       [{:seq 0 :time 1120 :agent "resolver" :action "execute_resolution"
                         :params (:params res-entry)}
                        (assoc settle :seq 1)
                        dup-settle]
                       [] {} (fork-options scenario))
          fork-trace (:trace fork-result)]
      (is (= :pass (:outcome fork-result)))
      (is (= :no-op-duplicate (get-in (nth fork-trace 2) [:extra :idempotency]))))))

(deftest spe-tree-expansion-passes-with-event-id-scenario
  (testing "SPE evaluation with tree expansion on S65"
    (let [scenario    (scen-io/load-scenario-file "evaluation/scenarios/edn/S65_spe-fork-event-id-inheritance.edn")
          result      (replay/replay-with-protocol sew/protocol scenario)
          projection  (assoc (proto/trace-projection sew/protocol result)
                             :spe-config {:regret-threshold 1000
                                          :enable-tree-expansion? true
                                          :utility-spec {:type :terminal-realized-v1 :version "v1"}})
          eval-result (cf/evaluate-subgame-counterfactual projection)
          row         (first (filter #(= "execute_resolution" (:chosen-action %))
                                     (:regret-table eval-result)))]
      (is (= :pass (:outcome result)))
      (is (= :pass (:status eval-result)))
      (is (some? row))
      (is (pos? (count (:alternatives row)))))))

(deftest strategic-counterfactual-is-bound-to-a-retained-world-checkpoint
  (let [scenario (scen-io/load-scenario-file "evaluation/scenarios/edn/S65_spe-fork-event-id-inheritance.edn")
        result (replay/replay-with-protocol
                sew/protocol scenario
                {:flags {:world-checkpoint-policy :retain-all}})
        trace (:trace result)
        checkpoint (get-in result [:world-checkpoints 1])
        checkpoint-snapshot (proto/world-snapshot sew/protocol checkpoint)
        checkpoint-root (replay/world-state-root sew/protocol checkpoint)
        checkpoint-event (assoc (replay/trace-entry->replay-event (nth trace 1)) :seq 0)
        continuation-events (->> (drop 2 trace)
                                 (map replay/trace-entry->replay-event)
                                 (map-indexed (fn [index event]
                                                (assoc event :seq (inc index))))
                                 vec)
        fork-events (into [checkpoint-event] continuation-events)
        adversarial-events (update fork-events 1
                                    (fn [event]
                                      (update event :params assoc :is-release false
                                              :event-id "evt-res-adversarial")))
        resume-branch (fn [run-id events]
                        (replay/resume-from-snapshot
                         sew/protocol (:agents scenario) (:protocol-params scenario)
                         (:scenario-id scenario) checkpoint events [] {}
                         (assoc (fork-options scenario) :run-id run-id)))
        fork-result (resume-branch "checkpoint-baseline" fork-events)
        adversarial-result (resume-branch "checkpoint-adversarial" adversarial-events)
        terminal-root (fn [branch]
                        (replay/world-state-root sew/protocol
                                                 (:world (last (:trace branch)))))
        branch-summary (fn [branch]
                         {:outcome (:outcome branch)
                          :events-processed (:events-processed branch)
                          :terminal-world/root (terminal-root branch)})
        sequential-branches {:baseline (branch-summary fork-result)
                             :adversarial (branch-summary adversarial-result)}
        parallel-baseline (future
                            (branch-summary
                             (resume-branch "checkpoint-baseline-parallel"
                                            fork-events)))
        parallel-adversarial (future
                               (branch-summary
                                (resume-branch "checkpoint-adversarial-parallel"
                                               adversarial-events)))
        parallel-branches {:baseline @parallel-baseline
                           :adversarial @parallel-adversarial}
        model (incentive-model/build-model
               {:incentive-model/id :model/checkpoint-spe
                :incentive-model/subject-root checkpoint-root
                :incentive-model/participant-roles [:actor/buyer]
                :incentive-model/payoff-interpretation :net-payoff
                :incentive-model/rewards {:resolution :protocol-defined}
                :incentive-model/penalties {:adversarial-resolution :protocol-defined}
                :incentive-model/costs {}
                :incentive-model/evaluator-semantics-root (strategic-root :spe-evaluator)
                :incentive-model/policy-roots [(strategic-root :spe-policy)]})
        domain (deviation-domain/build-domain
                {:deviation-domain/id :domain/checkpoint-spe
                 :deviation-domain/subject-root checkpoint-root
                 :deviation-domain/incentive-model-root (:incentive-model/root model)
                 :deviation-domain/baseline-strategy :strategy/honest-challenge
                 :deviation-domain/participants [:actor/buyer]
                 :deviation-domain/deviations [:strategy/challenge-avoidance]
                 :deviation-domain/coalition-scope :none
                 :deviation-domain/constraints {:checkpoint/root checkpoint-root
                                                :coverage :observed-checkpoint}
                 :deviation-domain/evaluation-method :observed-single-trace})
        projection (assoc (proto/trace-projection sew/protocol fork-result)
                          :spe-config {:regret-threshold 1000
                                       :enable-tree-expansion? true
                                       :utility-spec {:type :terminal-realized-v1 :version "v1"}})
        evaluation (cf/evaluate-subgame-counterfactual projection)
        zero-threshold-evaluation (cf/evaluate-subgame-counterfactual
                                   (assoc-in projection [:spe-config :regret-threshold] 0))
        incomplete-evaluation (cf/evaluate-subgame-counterfactual
                               (assoc projection :decisions []))
        incomplete-evidence (select-keys incomplete-evaluation
                                         [:status :basis :requires])
        evaluation-evidence (select-keys evaluation
                                         [:status :spe-result :checked-nodes
                                          :off-path-coverage])
        evidence {:checkpoint/root checkpoint-root
                  :checkpoint/continuation-event-count (count fork-events)
                  :checkpoint/branches sequential-branches
                  :checkpoint/parallel-equivalence (= sequential-branches
                                                       parallel-branches)
                  :incentive-model/root (:incentive-model/root model)
                  :deviation-domain/root (:deviation-domain/root domain)
                  :counterfactual/actions (mapv :chosen-action
                                                (:regret-table evaluation))
                  :counterfactual/incomplete-coverage incomplete-evidence
                  :counterfactual/zero-threshold-result
                  (select-keys zero-threshold-evaluation
                               [:status :max-regret :counterexamples])
                  :counterfactual/result evaluation-evidence}
        evidence-root (hash-reference/sha256-ref
                       (canonical/domain-hash "strategic-checkpoint-counterfactual.v1" evidence))
        reproduced (cf/evaluate-subgame-counterfactual projection)
        reproduced-evidence (assoc evidence :counterfactual/result
                                   (select-keys reproduced
                                                [:status :spe-result :checked-nodes
                                                 :off-path-coverage]))]
    (is (some? checkpoint))
    (is (map? checkpoint-snapshot))
    (is (= :pass (:outcome fork-result)))
    (is (= :pass (:outcome adversarial-result)))
    (is (not= (:terminal-world/root (:baseline sequential-branches))
              (:terminal-world/root (:adversarial sequential-branches))))
    (is (= sequential-branches parallel-branches))
    (is (= "raise_dispute" (:action checkpoint-event)))
    (is (not-any? #{"create_escrow"}
                   (map :chosen-action (:regret-table evaluation))))
    (is (some #{"execute_resolution"}
              (map :chosen-action (:regret-table evaluation))))
    (is (= checkpoint-root (:incentive-model/subject-root model)))
    (is (= checkpoint-root (:deviation-domain/subject-root domain)))
    (is (:valid? (deviation-domain/validate-domain domain)))
    (is (= :evidence/observed-single-trace
           (deviation-domain/evidence-class domain)))
    (is (= :pass (:outcome result)))
    (is (= :pass (:status evaluation)))
    (is (= :single-trace-node-counterfactual-proxy (:basis evaluation)))
    (is (= :pass (:status zero-threshold-evaluation)))
    (is (zero? (:max-regret zero-threshold-evaluation)))
    (is (empty? (:counterexamples zero-threshold-evaluation)))
    (is (= :inconclusive (:status incomplete-evaluation)))
    (is (= :absent-evidence (:basis incomplete-evaluation)))
    (is (= evaluation reproduced))
    (is (pos? (:checked-nodes evaluation)))
    (is (pos? (get-in evaluation [:off-path-coverage :nodes-generated])))
    (is (number? (get-in evaluation [:off-path-coverage :nodes-inconclusive])))
    (is (number? (get-in evaluation [:off-path-coverage :nodes-not-checkable])))
    (is (= evidence-root
           (hash-reference/sha256-ref
            (canonical/domain-hash "strategic-checkpoint-counterfactual.v1"
                                   reproduced-evidence))))))

(deftest checkpoint-rooted-counterfactual-identifies-profitable-resolution-deviation
  (let [scenario (scen-io/load-scenario-file
                  "evaluation/scenarios/edn/DR-D-001-reversal-slashing-auto-track.edn")
        result (replay/replay-with-protocol
                sew/protocol scenario
                {:flags {:world-checkpoint-policy :retain-all}})
        trace (:trace result)
        decision-seq 4
        checkpoint (get-in result [:world-checkpoints decision-seq])
        checkpoint-root (replay/world-state-root sew/protocol checkpoint)
        available (proto/available-actions sew/protocol checkpoint "0xl0")
        profitable-action (some #(when (and (= "execute-resolution" (:action %))
                                             (false? (get-in % [:params :is-release])))
                                    %)
                                available)
        continuation-events (->> (drop (inc decision-seq) trace)
                                 (map replay/trace-entry->replay-event)
                                 (map-indexed (fn [index event]
                                                (assoc event :seq (inc index))))
                                 vec)
        deviation-events (into [{:seq 0
                                 :time (:block-time checkpoint)
                                 :agent "l0resolver"
                                 :action (:action profitable-action)
                                 :params (:params profitable-action)}]
                              continuation-events)
        deviation-result (replay/resume-from-snapshot
                          sew/protocol (:agents scenario) (:protocol-params scenario)
                          (:scenario-id scenario) checkpoint deviation-events [] {}
                          {:scenario scenario :agents (:agents scenario)})
        projection (assoc (proto/trace-projection sew/protocol result)
                          :spe-config {:regret-threshold 0
                                       :enable-tree-expansion? true
                                       :utility-spec {:type :terminal-realized-v1 :version "v1"}})
        evaluation (cf/evaluate-subgame-counterfactual projection)
        row (some #(when (and (= "l0resolver" (:agent %))
                              (= "execute_resolution" (:chosen-action %)))
                     %)
                  (:regret-table evaluation))
        counterexample (some #(when (= (str decision-seq "|l0resolver|execute_resolution")
                                         (:node/id %))
                                %)
                             (:counterexamples evaluation))
        utility-spec {:type :terminal-realized-v1 :version "v1"}
        observed-utility (:value (cf/compute-utility (:world (last trace))
                                                     "0xl0" utility-spec))
        deviation-utility (:value (cf/compute-utility (:world (last (:trace deviation-result)))
                                                      "0xl0" utility-spec))
        model (incentive-model/build-model
               {:incentive-model/id :model/checkpoint-profitable-deviation
                :incentive-model/subject-root checkpoint-root
                :incentive-model/participant-roles [:actor/l0resolver]
                :incentive-model/payoff-interpretation :terminal-payoff
                :incentive-model/rewards {:honest-resolution :protocol-defined}
                :incentive-model/penalties {:reversal-slash :protocol-defined}
                :incentive-model/costs {}
                :incentive-model/evaluator-semantics-root (strategic-root :cp26-evaluator)
                :incentive-model/policy-roots [(strategic-root :cp26-policy)]})
        domain (deviation-domain/build-domain
                {:deviation-domain/id :domain/checkpoint-profitable-resolution
                 :deviation-domain/subject-root checkpoint-root
                 :deviation-domain/incentive-model-root (:incentive-model/root model)
                 :deviation-domain/baseline-strategy :strategy/release-to-seller
                 :deviation-domain/participants [:actor/l0resolver]
                 :deviation-domain/deviations [:strategy/refund-to-avoid-reversal-slash]
                 :deviation-domain/coalition-scope :none
                 :deviation-domain/constraints {:checkpoint/root checkpoint-root
                                                :decision/event-seq decision-seq
                                                :coverage :observed-checkpoint}
                 :deviation-domain/evaluation-method :observed-single-trace})
        evidence {:checkpoint/root checkpoint-root
                  :checkpoint/event-seq decision-seq
                  :incentive-model/root (:incentive-model/root model)
                  :deviation-domain/root (:deviation-domain/root domain)
                  :observed-terminal/root
                  (replay/world-state-root sew/protocol (:world (last trace)))
                  :deviation/action profitable-action
                  :deviation-terminal/root
                  (replay/world-state-root sew/protocol
                                           (:world (last (:trace deviation-result))))
                  :observed/terminal-utility observed-utility
                  :deviation/terminal-utility deviation-utility
                  :counterexample (select-keys counterexample
                                               [:failure/type :agent :chosen-action
                                                :chosen-utility :alternative-utility :regret])}
        evidence-root (strategic-root evidence)]
    (is (= :fail (:outcome result)))
    (is (map? checkpoint))
    (is (= "execute-resolution" (:action profitable-action)))
    (is (false? (get-in profitable-action [:params :is-release])))
    (is (= :pass (:outcome deviation-result)))
    (is (= :fail (:status evaluation)))
    (is (= :spe/fail-profitable-deviation (:spe-result evaluation)))
    (is (= 2500 (:local-regret row)))
    (is (= :profitable-deviation (:failure/type counterexample)))
    (is (= "l0resolver" (:agent counterexample)))
    (is (< observed-utility deviation-utility))
    (is (not= (:observed-terminal/root evidence)
              (:deviation-terminal/root evidence)))
    (is (= checkpoint-root (:incentive-model/subject-root model)))
    (is (= checkpoint-root (:deviation-domain/subject-root domain)))
    (is (:valid? (deviation-domain/validate-domain domain)))
    (is (string? evidence-root))))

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
