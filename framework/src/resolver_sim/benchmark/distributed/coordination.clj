(ns resolver-sim.benchmark.distributed.coordination
  "PostgreSQL operational control plane for immutable distributed benchmark chunks.

   A completed database row is only a fenced detached-result acceptance. The
   coordinator must still retrieve, verify, reconcile, reduce, close work, and
   publish through the established benchmark lifecycle."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [next.jdbc :as jdbc]
            [next.jdbc.result-set :as rs]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.sensitivity.sentinel :as sentinel]))

(def ^:private builder {:builder-fn rs/as-unqualified-maps})
(def ^:private chunk-set-domain-tag "PRF_BENCHMARK_EXECUTION_CHUNK_SET_V1")
(def ^:private chunk-set-schema "benchmark-execution-chunk-set.v1")

(defn- nonblank! [name value]
  (when-not (and (string? value) (not (str/blank? value)))
    (throw (ex-info "Distributed benchmark coordination requires a nonblank string"
                    {:reason :invalid-coordination-request :field name :value value})))
  value)

(defn- root! [name value]
  (nonblank! name value)
  (when-not (hash-ref/valid-sha256-ref? value)
    (throw (ex-info "Distributed benchmark coordination requires a valid SHA-256 reference"
                    {:reason :invalid-coordination-root :field name :value value})))
  value)

(defn- positive! [name value]
  (when-not (and (integer? value) (pos? value))
    (throw (ex-info "Distributed benchmark coordination requires a positive integer"
                    {:reason :invalid-coordination-request :field name :value value})))
  value)

(defn- sensitivity-level! [level]
  (when-not (contains? sentinel/level-set level)
    (throw (ex-info "Distributed benchmark completion has an invalid sensitivity level"
                    {:reason :invalid-sensitivity-level :sensitivity-level level})))
  level)

(defn- level->db [level]
  (subs (str level) 1))

(defn- db->level [level]
  (some-> level keyword))

(defn- canonical-chunks! [chunks]
  (when-not (seq chunks)
    (throw (ex-info "Distributed execution run requires at least one fixed chunk"
                    {:reason :empty-distributed-execution-plan})))
  (let [descriptors
        (mapv (fn [chunk]
                (let [chunk-id (or (:chunk-id chunk) (:chunk/id chunk))
                      expected-input-root (or (:expected-input-root chunk)
                                              (:chunk/expected-input-root chunk))
                      expected-work-root (or (:expected-work-root chunk)
                                             (:chunk/expected-execution-root chunk)
                                             (:chunk/expected-work-root chunk))
                      expected-sensitivity-root (or (:expected-sensitivity-root chunk)
                                                    (:chunk/expected-sensitivity-root chunk))
                      expected-executable-distribution-root
                      (or (:expected-executable-distribution-root chunk)
                          (:chunk/expected-executable-distribution-root chunk))
                      execution-ids (or (:execution-ids chunk) (:chunk/execution-ids chunk))]
                  (nonblank! :chunk-id chunk-id)
                  (root! :expected-input-root expected-input-root)
                  (root! :expected-work-root expected-work-root)
                  (let [descriptor? (some some? [expected-sensitivity-root
                                                 expected-executable-distribution-root
                                                 execution-ids])]
                    (when descriptor?
                      (root! :expected-sensitivity-root expected-sensitivity-root)
                      (root! :expected-executable-distribution-root
                             expected-executable-distribution-root)
                      (when-not (and (vector? execution-ids) (seq execution-ids)
                                     (every? #(and (string? %) (not (str/blank? %))) execution-ids)
                                     (= (count execution-ids) (count (distinct execution-ids))))
                        (throw (ex-info "Fixed chunk execution IDs must be unique nonblank strings"
                                        {:reason :invalid-fixed-chunk-execution-ids
                                         :chunk-id chunk-id :execution-ids execution-ids}))))
                    (cond-> {:chunk/id chunk-id
                             :chunk/expected-input-root expected-input-root
                             :chunk/expected-execution-root expected-work-root}
                      descriptor?
                      (assoc :chunk/expected-sensitivity-root expected-sensitivity-root
                             :chunk/expected-executable-distribution-root
                             expected-executable-distribution-root
                             :chunk/execution-ids execution-ids)))))
              chunks)
        ids (mapv :chunk/id descriptors)]
    (when-not (= (count ids) (count (set ids)))
      (throw (ex-info "Distributed execution registration has duplicate chunk IDs"
                      {:reason :duplicate-distributed-chunk-id :chunk-ids ids})))
    (vec (sort-by :chunk/id descriptors))))

(defn chunk-set-root
  "Return the canonical SHA-256 reference for a complete, ordered chunk set."
  [chunks]
  (hash-ref/sha256-ref
   (hc/domain-hash chunk-set-domain-tag
                   {:chunk-set/schema chunk-set-schema
                    :chunk-set/chunks (canonical-chunks! chunks)})))

(defn- run-row-for-update! [tx run-id lock-mode]
  (jdbc/execute-one! tx
                     [(str "SELECT * FROM benchmark_execution_run WHERE run_id = ? " lock-mode) run-id]
                     builder))

(defn- stored-chunks [tx run-id]
  (mapv (fn [row]
          (cond-> {:chunk/id (:chunk_id row)
                   :chunk/expected-input-root (:expected_input_root row)
                   :chunk/expected-execution-root (:expected_work_root row)}
            (:expected_sensitivity_root row)
            (assoc :chunk/expected-sensitivity-root (:expected_sensitivity_root row)
                   :chunk/expected-executable-distribution-root
                   (:expected_executable_distribution_root row)
                   :chunk/execution-ids (edn/read-string (:expected_execution_ids_edn row)))))
        (jdbc/execute! tx
                       ["SELECT chunk_id, expected_input_root, expected_work_root,
                               expected_sensitivity_root, expected_executable_distribution_root,
                               expected_execution_ids_edn
                         FROM benchmark_execution_chunk
                         WHERE run_id = ? ORDER BY chunk_id" run-id]
                       builder)))

(defn- registration-conflict! [run-id]
  (throw (ex-info "Distributed run ID is already bound to another fixed work set"
                  {:reason :distributed-run-plan-conflict :run-id run-id})))

(defn register-run!
  "Atomically register an immutable, complete fixed chunk set, or verify an
   exact retry. Chunk descriptors require stable input and execution roots."
  [ds {:keys [run-id run-plan-root execution-plan-root chunks]}]
  (nonblank! :run-id run-id)
  (root! :run-plan-root run-plan-root)
  (root! :execution-plan-root execution-plan-root)
  (let [chunks (canonical-chunks! chunks)
        root (chunk-set-root chunks)
        expected-count (count chunks)]
    (jdbc/with-transaction [tx ds]
      (jdbc/execute-one! tx
                         ["INSERT INTO benchmark_execution_run
                           (run_id, run_plan_root, execution_plan_root)
                           VALUES (?, ?, ?)
                           ON CONFLICT (run_id) DO NOTHING"
                          run-id run-plan-root execution-plan-root]
                         builder)
      (let [run (run-row-for-update! tx run-id "FOR UPDATE")]
        (when-not (= [run-plan-root execution-plan-root]
                     [(:run_plan_root run) (:execution_plan_root run)])
          (registration-conflict! run-id))
        (if (:registration_complete run)
          (when-not (and (= root (:chunk_set_root run))
                         (= expected-count (:expected_chunk_count run))
                         (= chunks (stored-chunks tx run-id)))
            (registration-conflict! run-id))
          (do
            (doseq [{:chunk/keys [id expected-input-root expected-execution-root
                                  expected-sensitivity-root
                                  expected-executable-distribution-root execution-ids]} chunks]
              (jdbc/execute-one! tx
                                 ["INSERT INTO benchmark_execution_chunk
                                   (run_id, chunk_id, expected_input_root, expected_work_root,
                                    expected_sensitivity_root, expected_executable_distribution_root,
                                    expected_execution_ids_edn)
                                   VALUES (?, ?, ?, ?, ?, ?, ?)"
                                  run-id id expected-input-root expected-execution-root
                                  expected-sensitivity-root expected-executable-distribution-root
                                  (when execution-ids (pr-str execution-ids))]
                                 builder))
            (jdbc/execute-one! tx
                               ["UPDATE benchmark_execution_run
                                 SET chunk_set_root = ?, expected_chunk_count = ?,
                                     registration_complete = TRUE
                                 WHERE run_id = ?"
                                root expected-count run-id]
                               builder)))
        {:run-id run-id :execution-plan-root execution-plan-root
         :chunk-set-root root :chunk-count (:expected_chunk_count
                                            (run-row-for-update! tx run-id "FOR UPDATE"))}))))

(defn claim-chunk!
  "Claim one pending or DB-expired chunk only while its run is dispatching.
   The shared run lock serializes terminal transitions without serializing
   claims for independent chunks."
  [ds {:keys [run-id worker-id lease-ms chunk-id]}]
  (nonblank! :run-id run-id)
  (nonblank! :worker-id worker-id)
  (positive! :lease-ms lease-ms)
  (when (some? chunk-id) (nonblank! :chunk-id chunk-id))
  (jdbc/with-transaction [tx ds]
    (let [run (run-row-for-update! tx run-id "FOR SHARE")]
      (when (= "dispatching" (:coordination_status run))
        (when-let [row (jdbc/execute-one!
                        tx
                        ["WITH db_clock AS (SELECT clock_timestamp() AS now),
                               candidate AS (
                                 SELECT c.run_id, c.chunk_id
                                 FROM benchmark_execution_chunk c, db_clock
                                 WHERE c.run_id = ?
                                   AND (CAST(? AS TEXT) IS NULL OR c.chunk_id = ?)
                                   AND (c.status = 'pending'
                                     OR (c.status = 'leased' AND c.lease_expires_at <= db_clock.now))
                                 ORDER BY c.chunk_id
                                 FOR UPDATE SKIP LOCKED
                                 LIMIT 1)
                          UPDATE benchmark_execution_chunk c
                          SET status = 'leased', worker_id = ?, fence = c.fence + 1,
                              attempt = c.attempt + 1,
                              lease_expires_at = (SELECT now FROM db_clock)
                                                 + (? * INTERVAL '1 millisecond')
                          FROM candidate
                          WHERE c.run_id = candidate.run_id AND c.chunk_id = candidate.chunk_id
                          RETURNING c.*,
                                    (SELECT run_plan_root FROM benchmark_execution_run
                                     WHERE run_id = c.run_id) AS run_plan_root,
                                    (SELECT execution_plan_root FROM benchmark_execution_run
                                     WHERE run_id = c.run_id) AS execution_plan_root"
                         run-id chunk-id chunk-id worker-id lease-ms]
                        builder)]
          {:outcome :leased
           :run-id (:run_id row) :chunk-id (:chunk_id row)
           :run-plan-root (:run_plan_root row)
           :execution-plan-root (:execution_plan_root row)
           :expected-input-root (:expected_input_root row)
           :expected-work-root (:expected_work_root row)
           :expected-sensitivity-root (:expected_sensitivity_root row)
           :expected-executable-distribution-root
           (:expected_executable_distribution_root row)
           :execution-ids (when-let [ids (:expected_execution_ids_edn row)]
                            (edn/read-string ids))
           :worker-id (:worker_id row) :fence (:fence row) :attempt (:attempt row)
           :lease-expires-at (:lease_expires_at row)})))))

(defn complete-chunk!
  "Accept a detached result only under the current run state, lease, and fence.
   Exact accepted-result replays are idempotent; sensitivity level is accepted
   provenance and therefore part of that immutable identity."
  [ds {:keys [run-id execution-plan-root chunk-id expected-input-root expected-work-root worker-id fence
              result-root result-manifest-root result-ref sensitivity-root sensitivity-level]}]
  (doseq [[k v] [[:run-id run-id] [:execution-plan-root execution-plan-root]
                 [:chunk-id chunk-id] [:expected-input-root expected-input-root]
                 [:expected-work-root expected-work-root]
                 [:worker-id worker-id] [:result-root result-root]
                 [:result-manifest-root result-manifest-root] [:result-ref result-ref]
                 [:sensitivity-root sensitivity-root]]]
    (nonblank! k v))
  (root! :execution-plan-root execution-plan-root)
  (root! :expected-input-root expected-input-root)
  (root! :expected-work-root expected-work-root)
  (root! :result-root result-root)
  (root! :result-manifest-root result-manifest-root)
  (root! :sensitivity-root sensitivity-root)
  (positive! :fence fence)
  (sensitivity-level! sensitivity-level)
  (jdbc/with-transaction [tx ds]
    (let [run (run-row-for-update! tx run-id "FOR SHARE")
          row (jdbc/execute-one! tx
                                 ["SELECT c.*, r.execution_plan_root, clock_timestamp() AS db_now
                                   FROM benchmark_execution_chunk c
                                   JOIN benchmark_execution_run r ON r.run_id = c.run_id
                                   WHERE c.run_id = ? AND c.chunk_id = ? FOR UPDATE"
                                  run-id chunk-id]
                                 builder)]
      (cond
        (nil? row) {:outcome :rejected :reason :unknown-chunk}
        (= "failed" (:coordination_status run)) {:outcome :rejected :reason :run-failed}
        (not= execution-plan-root (:execution_plan_root row))
        {:outcome :rejected :reason :execution-plan-root-mismatch}
        (not= expected-input-root (:expected_input_root row))
        {:outcome :rejected :reason :expected-input-root-mismatch}
        (not= expected-work-root (:expected_work_root row))
        {:outcome :rejected :reason :expected-work-root-mismatch}
        (= "completed" (:status row))
        (if-not (= (long fence) (long (:fence row)))
          {:outcome :rejected :reason :stale-fence :current-fence (:fence row)}
          (let [same? (= [execution-plan-root chunk-id expected-work-root result-root
                          result-manifest-root sensitivity-root (level->db sensitivity-level)]
                         [(:execution_plan_root row) (:chunk_id row) (:expected_work_root row)
                          (:result_root row) (:result_manifest_root row) (:sensitivity_root row)
                          (:sensitivity_level row)])]
            (if same?
              {:outcome :idempotent-completion :result-ref (:result_ref row)
               :result-root (:result_root row) :result-manifest-root (:result_manifest_root row)}
              {:outcome :rejected :reason :completed-result-conflict})))
        (not= "dispatching" (:coordination_status run))
        {:outcome :rejected :reason :run-not-runnable}
        (not= "leased" (:status row)) {:outcome :rejected :reason :chunk-not-leased}
        (not= (long fence) (long (:fence row)))
        {:outcome :rejected :reason :stale-fence :current-fence (:fence row)}
        (not= worker-id (:worker_id row)) {:outcome :rejected :reason :lease-owner-mismatch}
        (not (neg? (compare (:db_now row) (:lease_expires_at row))))
        {:outcome :rejected :reason :lease-expired}
        :else
        (do
          (jdbc/execute-one! tx
                             ["UPDATE benchmark_execution_chunk
                               SET status = 'completed', result_root = ?, result_manifest_root = ?,
                                   result_ref = ?, sensitivity_root = ?, sensitivity_level = ?,
                                   worker_id = NULL, lease_expires_at = NULL
                               WHERE run_id = ? AND chunk_id = ?"
                              result-root result-manifest-root result-ref sensitivity-root
                              (level->db sensitivity-level) run-id chunk-id]
                             builder)
          {:outcome :completed :run-id run-id :chunk-id chunk-id
           :result-root result-root :result-manifest-root result-manifest-root
           :result-ref result-ref :sensitivity-root sensitivity-root})))))

(defn mark-run-execution-complete!
  "Mark a dispatching run execution-complete only when every frozen chunk is
   accepted as completed. Canonical publication remains outside this operation."
  [ds run-id]
  (nonblank! :run-id run-id)
  (jdbc/with-transaction [tx ds]
    (let [run (run-row-for-update! tx run-id "FOR UPDATE")
          counts (jdbc/execute-one! tx
                                    ["SELECT count(*) AS total,
                                             count(*) FILTER (WHERE status = 'completed') AS completed
                                      FROM benchmark_execution_chunk WHERE run_id = ?" run-id]
                                    builder)]
      (cond
        (nil? run) {:outcome :rejected :reason :unknown-run}
        (= "execution-complete" (:coordination_status run)) {:outcome :idempotent-execution-complete}
        (not= "dispatching" (:coordination_status run)) {:outcome :rejected :reason :run-not-runnable}
        (not (and (= (:expected_chunk_count run) (:total counts))
                  (= (:total counts) (:completed counts))))
        {:outcome :rejected :reason :incomplete-run
         :expected-chunk-count (:expected_chunk_count run)
         :completed-chunk-count (:completed counts)}
        :else
        (do (jdbc/execute-one! tx
                               ["UPDATE benchmark_execution_run
                                 SET coordination_status = 'execution-complete' WHERE run_id = ?" run-id]
                               builder)
            {:outcome :execution-complete :run-id run-id
             :chunk-count (:expected_chunk_count run)})))))

(defn fail-run!
  "Atomically terminally fail a dispatching run. Existing leases cannot be
   completed afterwards because completion checks the run state under a shared
   run lock."
  [ds run-id]
  (nonblank! :run-id run-id)
  (jdbc/with-transaction [tx ds]
    (let [run (run-row-for-update! tx run-id "FOR UPDATE")]
      (cond
        (nil? run) {:outcome :rejected :reason :unknown-run}
        (= "failed" (:coordination_status run)) {:outcome :idempotent-failure}
        (not= "dispatching" (:coordination_status run)) {:outcome :rejected :reason :run-not-runnable}
        :else
        (do (jdbc/execute-one! tx
                               ["UPDATE benchmark_execution_run
                                 SET coordination_status = 'failed' WHERE run_id = ?" run-id]
                               builder)
            {:outcome :failed :run-id run-id})))))

(defn resolve-chunk-completion!
  "Read an authoritative accepted completion for restart/lost-response recovery.
   This does not publish or merge the detached result."
  [ds run-id chunk-id]
  (let [row (jdbc/execute-one! ds
                               ["SELECT c.*, r.run_plan_root, r.execution_plan_root FROM benchmark_execution_chunk c
                                 JOIN benchmark_execution_run r ON r.run_id = c.run_id
                                 WHERE c.run_id = ? AND c.chunk_id = ?" run-id chunk-id]
                               builder)]
    (when (= "completed" (:status row))
      {:outcome :completed :run-id run-id :chunk-id chunk-id
       :run-plan-root (:run_plan_root row)
       :execution-plan-root (:execution_plan_root row)
       :expected-input-root (:expected_input_root row)
       :expected-work-root (:expected_work_root row)
       :expected-sensitivity-root (:expected_sensitivity_root row)
       :expected-executable-distribution-root
       (:expected_executable_distribution_root row)
       :execution-ids (when-let [ids (:expected_execution_ids_edn row)]
                        (edn/read-string ids))
       :result-root (:result_root row) :result-manifest-root (:result_manifest_root row)
       :result-ref (:result_ref row) :sensitivity-root (:sensitivity_root row)
       :sensitivity-level (db->level (:sensitivity_level row))})))

(defn checkpoint-view
  "Read one consistent snapshot of the durable fixed-chunk coordinator state.
   This is an evidence projection only; it neither claims work nor changes
   coordinator authority."
  [ds run-id]
  (nonblank! :run-id run-id)
  (let [rows (jdbc/execute! ds
                            ["SELECT r.*, c.* FROM benchmark_execution_run r
                              LEFT JOIN benchmark_execution_chunk c ON c.run_id = r.run_id
                              WHERE r.run_id = ? ORDER BY c.chunk_id" run-id]
                            builder)
        run (first rows)]
    (when run
      {:run/id (:run_id run)
       :run/plan-root (:run_plan_root run)
       :execution/plan-root (:execution_plan_root run)
       :chunk-set/root (:chunk_set_root run)
       :chunk-set/expected-count (:expected_chunk_count run)
       :run/registration-complete? (:registration_complete run)
       :run/status (keyword (:coordination_status run))
       :chunks (->> rows
                    (remove (comp nil? :chunk_id))
                    (mapv (fn [row]
                            (cond-> {:chunk/id (:chunk_id row)
                                     :chunk/expected-input-root (:expected_input_root row)
                                     :chunk/expected-work-root (:expected_work_root row)
                                     :chunk/status (keyword (:status row))
                                     :chunk/fence (:fence row)
                                     :chunk/attempt (:attempt row)}
                              (:expected_sensitivity_root row)
                              (assoc :chunk/expected-sensitivity-root
                                     (:expected_sensitivity_root row)
                                     :chunk/expected-executable-distribution-root
                                     (:expected_executable_distribution_root row)
                                     :chunk/execution-ids
                                     (edn/read-string (:expected_execution_ids_edn row)))
                              (= "completed" (:status row))
                              (assoc :chunk/result-root (:result_root row)
                                     :chunk/result-manifest-root (:result_manifest_root row)
                                     :chunk/result-ref (:result_ref row)
                                     :chunk/sensitivity-root (:sensitivity_root row)
                                     :chunk/sensitivity-level (db->level (:sensitivity_level row)))))))})))
