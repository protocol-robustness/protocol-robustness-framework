(ns resolver-sim.protocols.shared-capital-test
  "Staking and appeal bonds over one shared account, run through the existing
   `scenario.simulate` interface (GS-01 second slice). Fee-free reference policy.
   Kernel semantics are unchanged; these tests pin the composition."
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.economics.financial-commit :as fc]
            [resolver-sim.economics.mechanism-ledger :as ml]
            [resolver-sim.protocols.shared-funds :as shared-funds]
            [resolver-sim.scenario.simulate :as simulate]))

(def scenario-file "examples/shared-capital/stake-and-appeal-bond.edn")

(defn- reference [] (edn/read-string (slurp scenario-file)))

(defn- run [scenario] (simulate/simulate shared-funds/protocol scenario))

(defn- event [seq-no action params]
  {:seq seq-no :time (+ 1000 seq-no) :agent "alice" :action action :params params})

(defn- scenario [id events & {:as extra}]
  (merge {:scenario-id id :schema-version "1.0" :initial-block-time 1000
          :agents [{:id "alice" :address "0xA11CE"}]
          :protocol-params {:asset :SYNTH
                            :accounts {"alice" 100 "slash-reserve" 0 "forfeit-reserve" 0}}
          :events (vec events)}
         extra))

(defn- ledger [result] (get-in result [:replay-result :world :ledger]))
(defn- available [result account] (get-in result [:final-state :available account]))
(defn- status [result] (get-in result [:qualification :status]))

(def stake (event 0 "stake-post" {:id "stake-1" :account "alice" :amount 60}))
(def bond (event 0 "bond-post" {:id "bond-1" :account "alice" :amount 30}))
(def bond-post-only bond)

(deftest reference-scenario-qualifies-under-strict-qualification
  (let [result (run (reference))]
    (is (= :completed (get-in result [:execution :status])))
    (is (= :qualified (status result)))
    (testing "the over-limit bond is rejected for the stated reason"
      (is (= [{:seq 2 :action "bond-post" :error :insufficient-available}]
             (get-in result [:execution :rejected]))))
    (testing "every declared invariant was evaluated and passed"
      (is (= #{:financial-conservation :no-negative-positions :holds-reconcile
               :staking-reconciles :bond-reconciles :commit-path-intact
               :ledger-replay-verifies :capital-lifecycle-reconciles :exclusive-capital-not-overcommitted
               :obligations-reconcile}
             (set (keys (get-in result [:qualification :checks])))))
      (is (every? #{:passed} (vals (get-in result [:qualification :checks])))))
    (testing "the rejected bond committed nothing; the rest took one commit each"
      (is (= 4 (get-in result [:final-state :version]))))))

(deftest balances-follow-the-stated-sequence
  (let [events (:events (reference))
        after (fn [n] (run (assoc (reference) :events (vec (take n events))
                                  :expected-errors [] :expectations nil)))]
    (is (= 40 (available (after 1) "alice")) "stake 60 of 100")
    (is (= 10 (available (after 2) "alice")) "bond 30 more")
    (let [done (run (reference))]
      (is (= 100 (available done "alice")) "bond refunded and stake withdrawn")
      (is (= {:inflow 0 :outflow 0 :issued 0 :burned 0} (get-in done [:final-state :external])))
      (is (= :refunded (:bond/status (ml/mechanism-value (ledger done) :bond "bond-1"))))
      (is (= :closed (:position/status (ml/mechanism-value (ledger done) :staking "stake-1"))))
      (is (nil? (ml/mechanism-value (ledger done) :bond "bond-2")) "the rejected bond left no position"))))

(deftest ledger-replay-verifies-and-detects-tampering
  (let [l (ledger (run (reference)))]
    (is (:valid? (fc/verify l)))
    (is (fc/intact? l))
    (testing "altering the committed log fails verification"
      (is (not (:valid? (fc/verify (update-in l [:log 0 :effects 0 :amount] inc))))))
    (testing "altering the committed state fails verification"
      (is (not (:valid? (fc/verify (assoc-in l [:state :available "alice"] 999))))))))

(deftest runs-are-deterministic
  (let [a (run (reference)) b (run (reference))]
    (is (= (get-in a [:final-state :state-root]) (get-in b [:final-state :state-root])))
    (is (= (:final-state a) (:final-state b)))))

(deftest an-unexpected-rejection-is-not-qualified
  (let [result (run (dissoc (reference) :expected-errors))]
    (is (= :not-qualified (status result)))))

(deftest a-misspelled-required-invariant-does-not-qualify
  (let [result (run (assoc-in (reference) [:expectations :invariants]
                              [:staking-reconcile]))]
    (is (= :not-qualified (status result)))
    (is (= :unknown (get-in result [:qualification :checks :staking-reconcile])))))

(deftest a-scenario-with-no-declared-checks-is-not-evaluated-by-name
  (testing "adapter-declared invariants still apply, so the run is evaluated"
    (is (= :qualified (status (run (dissoc (reference) :expectations)))))))

(deftest competing-stake-and-bond-cannot-share-capital
  (let [result (run (scenario "competing"
                              [stake
                               (event 1 "bond-post" {:id "bond-big" :account "alice" :amount 50})]
                              :expected-errors [{:seq 1 :action "bond-post"
                                                 :error :insufficient-available}]))]
    (is (= :qualified (status result)))
    (is (= 40 (available result "alice")))
    (is (= 60 (get-in result [:final-state :holds "staking-hold:stake-1" :remaining])))))

(deftest withdrawal-is-refused-while-stake-is-restricted
  (let [restrict (event 1 "stake-restrict" {:id "stake-1" :restriction-id "r1" :amount 40})
        too-much (event 2 "stake-withdraw" {:id "stake-1" :amount 30})
        ok (event 3 "stake-withdraw" {:id "stake-1" :amount 20})
        result (run (scenario "restricted" [stake restrict too-much ok]
                              :expected-errors [{:seq 2 :action "stake-withdraw"
                                                 :error :kernel-rejected}]))]
    (is (= :qualified (status result)))
    (is (= 60 (available result "alice")) "only the unrestricted 20 left the stake")
    (is (= 40 (get-in result [:final-state :holds "staking-hold:stake-1" :remaining])))))

(deftest slash-pays-the-policy-destination-and-the-rest-is-withdrawable
  (let [events [stake
                (event 1 "stake-restrict" {:id "stake-1" :restriction-id "r1" :amount 40})
                (event 2 "stake-settle" {:id "stake-1" :restriction-id "r1"
                                         :outcome :breached :slash-amount 25})
                (event 3 "stake-withdraw" {:id "stake-1" :amount 35})]
        result (run (scenario "slash" events))]
    (is (= :qualified (status result)))
    (is (= 25 (available result "slash-reserve")))
    (is (= 75 (available result "alice")) "100 - 25 slashed")
    (is (= 100 (+ (available result "alice") (available result "slash-reserve")))
        "capital is conserved")))

(deftest an-unadmitted-bond-outcome-is-refused
  (let [result (run (scenario "unadmitted"
                              [bond-post-only
                               (event 1 "bond-dispose" {:id "bond-1" :outcome :successful
                                                        :admission-status :pending})]
                              :expected-errors [{:seq 1 :action "bond-dispose"
                                                 :error :kernel-rejected}]))]
    (is (= :qualified (status result)))
    (is (= :held (:bond/status (ml/mechanism-value (ledger result) :bond "bond-1"))))
    (is (= 70 (available result "alice")))))

(deftest bond-forfeit-pays-the-policy-destination
  (let [result (run (scenario "forfeit"
                              [bond (event 1 "bond-dispose" {:id "bond-1" :outcome :unsuccessful})]))]
    (is (= :qualified (status result)))
    (is (= 30 (available result "forfeit-reserve")))
    (is (= 70 (available result "alice")))))

(deftest injected-defects-are-detected-by-the-named-invariants
  (let [inflate (run (scenario "inflate" [stake (event 1 "defect-stake-inflate"
                                                       {:id "stake-1" :amount 500})]))
        drain (run (scenario "drain" [stake (event 1 "defect-stake-hold-drain"
                                                   {:id "stake-1" :amount 10})]))]
    (is (= :not-qualified (status inflate)))
    (is (= :failed (get-in inflate [:qualification :checks :staking-reconciles])))
    (is (= :failed (get-in inflate [:qualification :checks :commit-path-intact])))
    (is (= :failed (get-in inflate [:qualification :checks :ledger-replay-verifies])))
    (is (= :not-qualified (status drain)))
    (is (= :failed (get-in drain [:qualification :checks :staking-reconciles])))
    (is (= :failed (get-in drain [:qualification :checks :financial-conservation])))))

(deftest a-halted-run-never-qualifies
  (let [result (run (assoc-in (reference) [:expectations :terminal]
                              [{:path [:version] :equals 999}]))]
    (is (= :halted (get-in result [:execution :status])))
    (is (= :not-qualified (status result)))
    (is (some #{:execution-halted} (get-in result [:qualification :reasons])))))
