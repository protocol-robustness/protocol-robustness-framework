(ns resolver-sim.research.stale-result-writer-process
  "Barrier-controlled stale writer used by the cross-process fencing test."
  (:require [clojure.edn :as edn]
            [resolver-sim.research.result-store :as result-store]))

(defn -main [configuration-path summary-path ready-path release-path]
  (let [{:keys [result-directory authority result]} (edn/read-string
                                                     (slurp configuration-path))
        store (result-store/filesystem-store result-directory)]
    (result-store/claim-authority! store authority)
    (spit ready-path "claimed")
    (loop [attempt 0]
      (cond
        (.exists (java.io.File. release-path)) nil
        (>= attempt 6000)
        (throw (ex-info "Stale writer did not receive release signal" {}))
        :else (do (Thread/sleep 10) (recur (inc attempt)))))
    (let [report (try
                   (result-store/put-result! store result)
                   {:accepted? true}
                   (catch clojure.lang.ExceptionInfo error
                     {:accepted? false :reason (:reason (ex-data error))}))]
      (spit summary-path (pr-str report)))))
