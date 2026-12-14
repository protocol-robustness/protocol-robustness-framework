(ns resolver-sim.benchmark.distributed.postgres-stale-worker-process
  "A live worker process that submits its completion after lease replacement."
  (:require [clojure.edn :as edn]
            [resolver-sim.benchmark.distributed.coordination :as coordination]
            [resolver-sim.db.pool :as pool]))

(defn -main [configuration-path summary-path ready-path release-path]
  (let [{:keys [database-url completion]} (edn/read-string (slurp configuration-path))
        ds (pool/pool database-url {})]
    (try
      (spit ready-path "worker-ready")
      (loop [attempt 0]
        (cond
          (.exists (java.io.File. release-path)) nil
          (>= attempt 9000)
          (throw (ex-info "Stale worker was not released" {}))
          :else (do (Thread/sleep 10) (recur (inc attempt)))))
      (let [report (coordination/complete-chunk! ds completion)]
        (spit summary-path (pr-str (select-keys report [:outcome :reason :fence]))))
      (finally
        (.close ds)))))
