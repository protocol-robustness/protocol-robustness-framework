(ns resolver-sim.research.availability-acceptance-worker
  "Subprocess entry point for availability_acceptance_test. Each mode runs one
   owner command (or a store verification, or a bounded two-writer race) in a
   fresh JVM and prints one EDN summary line as its final output line.
   Test-only: not a product CLI."
  (:require [clojure.java.io :as io]
            [resolver-sim.commands.research :as research]
            [resolver-sim.research.availability-recognition :as recognition]))

(def ^:private wait-ms 100000)

(defn- await-file!
  [^java.io.File f]
  (let [deadline (+ (System/currentTimeMillis) wait-ms)]
    (loop []
      (cond
        (.exists f) true
        (> (System/currentTimeMillis) deadline)
        (throw (ex-info "timed out waiting for control file" {:file (.getPath f)}))
        :else (do (Thread/sleep 1) (recur))))))

(defn- recognise-summary
  [{:keys [exit-code result]}]
  {:exit-code exit-code
   :status (:status result)
   :reason (:reason result)
   :receipt-root (get-in result [:receipt :receipt/root])
   :existing-receipt-root (get-in result [:existing-receipt :receipt/root])
   :reward-amount (get-in result [:receipt :reward/amount])})

(defn- run-availability
  [input output]
  (let [r (research/availability {:input input :output output})]
    {:mode "availability"
     :exit-code (:exit-code r)
     :status (get-in r [:result :status])
     :complete? (get-in r [:result :complete?])
     :root (get-in r [:result :assessment/root])}))

(defn- run-verify
  [store]
  (let [verdict (recognition/verify-store store)]
    {:mode "verify"
     :exit-code (if (:ok? verdict) 0 1)
     :verdict verdict}))

(defn- run-recognise
  [input store output]
  (assoc (recognise-summary (research/availability-recognise
                             {:input input :store store :output output}))
         :mode "recognise"))

(defn- run-race
  "Two-writer protocol. Waits for go-<i> in the control directory, runs one
   recognition against store-<i>, writes out-<tag>-<i>.edn and then
   done-<tag>-<i>. The parent creates go-<i> only after both writers are done
   with round i-1."
  [control tag rounds input]
  (spit (io/file control (str "ready-" tag)) "ready")
  (doseq [i (range rounds)]
    (await-file! (io/file control (str "go-" i)))
    (let [store (.getPath (io/file control (str "store-" i)))
          summary (recognise-summary
                   (research/availability-recognise {:input input :store store}))]
      (spit (io/file control (str "out-" tag "-" i ".edn")) (pr-str summary))
      (spit (io/file control (str "done-" tag "-" i)) "done")))
  {:mode "race" :tag tag :rounds rounds :exit-code 0})

(defn -main
  [& [mode & args]]
  (let [summary (case mode
                  "availability" (let [[input output] args]
                                   (run-availability input output))
                  "verify" (run-verify (first args))
                  "recognise" (let [[input store output] args]
                                (run-recognise input store output))
                  "race" (let [[control tag rounds input] args]
                           (run-race (io/file control) tag
                                     (Long/parseLong rounds) input))
                  (throw (ex-info "unknown worker mode" {:mode mode})))]
    (println (pr-str summary))
    (flush)
    (System/exit (or (:exit-code summary) 0))))
