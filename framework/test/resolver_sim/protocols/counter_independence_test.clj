(ns resolver-sim.protocols.counter-independence-test
  "PRF's generic replay, invariant and determinism machinery runs a protocol
   supplied by the host with no Sew code involved. Permanent regression test
   for application independence: if this fails, a generic path has acquired a
   dependency on a particular protocol."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.protocols.counter-fixture :as counter]))

(defn- run [id actions]
  (replay/replay-events counter/protocol (counter/scenario id actions)))

(deftest increments-and-decrements-pass
  (let [result (run "counter-ok" ["increment" "increment" "decrement"])]
    (is (= :pass (:outcome result)))
    (is (= 3 (:events-processed result)))
    (is (= [:ok :ok :ok] (mapv :result (:trace result))))))

(deftest a-decrement-below-zero-is-rejected-without-failing-the-run
  (let [result (run "counter-reject" ["decrement"])]
    (is (= :pass (:outcome result)))
    (is (= [:rejected] (mapv :result (:trace result))))
    (is (= [:below-zero] (mapv :error (:trace result))))))

(deftest a-violated-invariant-halts-the-run
  (let [result (run "counter-violation" ["increment" "unsafe-decrement" "unsafe-decrement"])]
    (is (= :fail (:outcome result)))
    (is (= :invariant-violation (:halt-reason result)))
    (is (= :invariant-violated (:result (last (:trace result)))))))

(deftest replay-is-deterministic
  (let [{:keys [idempotent?]} (replay/replay-idempotent-same-trace?
                               counter/protocol
                               (counter/scenario "counter-idem" ["increment" "decrement" "increment"]))]
    (is idempotent?)))

(deftest the-generic-path-loads-no-sew-namespace
  (let [sew? #(re-find #"^resolver-sim\.(protocols\.sew|adapters\.sew|io\.scenario-runner)"
                       (str %))
        before (set (map ns-name (all-ns)))]
    (run "counter-isolation" ["increment"])
    (testing "replaying a host-supplied protocol does not load Sew or the extracted runner"
      (is (empty? (filter sew? (remove before (map ns-name (all-ns)))))))))
