(ns resolver-sim.commands.verify-distribution
  "Fresh-process verification of a build JAR.

   Usage:
     verify-distribution --jar JAR --sidecar JAR.provenance.json
                         --trusted-commitment COMMITMENT.json [--deps DEPS.EDN]

   The trusted commitment must come from outside the artifact (for example a
   release record or a separately distributed file). It names the expected
   jar_sha256 and may name application_id and source_revision. Without it the
   command fails closed: a sidecar beside the JAR can be replaced with the JAR.

   Exits 0 when the JAR matches the commitment and its sidecar and runner
   marker agree; exits 1 with the first mismatch otherwise, and 2 on usage
   errors. Hashing and sidecar semantics live in
   resolver-sim.run.distribution-provenance."
  (:require [resolver-sim.run.distribution-provenance :as dp]))

(defn run
  [{:keys [jar sidecar trusted-commitment deps]}]
  (cond
    (or (nil? jar) (nil? sidecar))
    {:exit-code 2 :message "verify-distribution: --jar and --sidecar are required"}

    (nil? trusted-commitment)
    {:exit-code 2 :message "verify-distribution: --trusted-commitment is required (fail closed)"}

    :else
    (let [{:keys [ok error]} (dp/read-trust-commitment trusted-commitment)]
      (if error
        {:exit-code 1 :message (str "verify-distribution: FAIL: " error)}
        (let [result (dp/verify-build-sidecar jar sidecar ok {:deps-path deps})]
          (if (:verified? result)
            (do (println (str "PASS: " (:jar-file result) " " (:jar-sha256 result)
                              " application=" (:variant result)
                              (when (:source-revision result)
                                (str " source_revision=" (:source-revision result)))))
                {:exit-code 0 :message "distribution verified"})
            {:exit-code 1
             :message (str "verify-distribution: FAIL: " (:reason result))}))))))
