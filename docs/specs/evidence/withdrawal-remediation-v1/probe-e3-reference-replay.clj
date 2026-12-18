(require '[resolver-sim.protocols.research-withdrawal] '[resolver-sim.research.challenge-reference :as cur] '[resolver-sim.contract-model.replay :as replay] '[clojure.edn :as edn])
(load-file "docs/specs/evidence/withdrawal-remediation-v1/probe-e3-reference.clj")
(import '[resolver_sim.protocols.research_withdrawal ResearchWithdrawalProtocol])
(def dir "examples/researcher-incentive/eas-08/")
(def reasons (atom []))
(defn wrapped [input]
  (try ((resolve 'e3.challenge-reference/execute-reference) input)
       (catch clojure.lang.ExceptionInfo e (swap! reasons conj [(:stop-after input) (.getMessage e) (:error (ex-data e)) (:reason (ex-data e))]) (throw e))))
(doseq [f ["withdrawal-challenge-run" "withdrawal-challenge-forfeit" "withdrawal-challenge-held" "withdrawal-missing-consent" "withdrawal-wrong-consent" "withdrawal-truncated-consent-history" "withdrawal-stale-interaction" "withdrawal-unknown-independence" "withdrawal-quota-deficient-ratification"]]
  (reset! reasons [])
  (let [s (edn/read-string (slurp (str dir f ".edn")))
        r (with-redefs [cur/execute-reference wrapped]
            (replay/replay-events (ResearchWithdrawalProtocol.) s {:run-id "e3"}))
        tr (:trace r)]
    (println "E3RUN" f "| outcome" (:outcome r) "| expected" (mapv (juxt :seq :error) (:expected-errors s))
             "| rejections" (mapv (juxt :seq :action :error) (filter #(= :rejected (:result %)) tr))
             "| matched" (get-in r [:expected-error-analysis :matched])
             "| thrown" (vec (distinct @reasons)))))
