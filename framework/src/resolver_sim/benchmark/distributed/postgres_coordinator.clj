(ns resolver-sim.benchmark.distributed.postgres-coordinator
  "FixedChunkCoordinator implementation backed by the existing PostgreSQL
   control plane and immutable detached-result store.

   A new process re-registers the same frozen fixed-chunk set, claims pending
   or DB-expired chunks, and reloads accepted results through their content
   references. It does not own benchmark reduction or canonical publication."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [resolver-sim.benchmark.distributed.coordination :as coordination]
            [resolver-sim.benchmark.distributed.local-coordinator :as local-coordinator]
            [resolver-sim.benchmark.distributed.result-store :as result-store]
            [resolver-sim.benchmark.distributed.execution-checkpoint :as execution-checkpoint]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.io.atomic-file :as atomic-file])
  (:import [java.io RandomAccessFile]
           [java.util.concurrent ConcurrentHashMap]
           [java.util.function Function]))

(defn- fixed-chunk [fixed-set chunk-id]
  (some #(when (= chunk-id (:chunk/id %)) %) (:chunks fixed-set)))

(defn- descriptor [fixed-set chunk]
  {:chunk/id (:chunk/id chunk)
   :run-plan/root (:run-plan/root fixed-set)
   :execution-plan/root (:execution-plan/root fixed-set)
   :chunk/expected-input-root (:chunk/expected-input-root chunk)
   :chunk/expected-work-root (:chunk/expected-work-root chunk)
   :chunk/expected-sensitivity-root (:chunk/expected-sensitivity-root chunk)
   :chunk/expected-executable-distribution-root
   (:chunk/expected-executable-distribution-root chunk)
   :chunk/execution-ids (:chunk/execution-ids chunk)})

(def ^:private checkpoint-process-locks (ConcurrentHashMap.))

(defn- process-lock [path]
  (.computeIfAbsent checkpoint-process-locks path
                    (reify Function (apply [_ _] (Object.)))))

(defn- checkpoint-head-path [directory run-id]
  (let [root (hash-ref/sha256-ref
              (hc/domain-hash "PRF_BENCHMARK_CHECKPOINT_HEAD_V1" run-id))]
    (io/file directory (str ".run-" (subs root (count "sha256:")) ".checkpoint-head.edn"))))

(defn- same-checkpoint-state? [left right]
  (and (= (:benchmark/run-id left) (:benchmark/run-id right))
       (= (:benchmark/run-status left) (:benchmark/run-status right))
       (= (:benchmark/run-plan-root left) (:benchmark/run-plan-root right))
       (= (:benchmark/execution-plan-root left) (:benchmark/execution-plan-root right))
       (= (:benchmark/chunk-set-root left) (:benchmark/chunk-set-root right))
       (= (:benchmark/chunks left) (:benchmark/chunks right))
       (= (dissoc (:execution/checkpoint-binding left)
                  :checkpoint/predecessor-root :execution/checkpoint-binding-root)
          (dissoc (:execution/checkpoint-binding right)
                  :checkpoint/predecessor-root :execution/checkpoint-binding-root))))

(defn- persist-checkpoint-snapshot! [datasource directory run-id]
  (when directory
    (let [head-file (checkpoint-head-path directory run-id)
          lock-file (io/file (str (.getPath head-file) ".lock"))
          lock-key (.getCanonicalPath lock-file)]
      (.mkdirs (io/file directory))
      (locking (process-lock lock-key)
        (with-open [file (RandomAccessFile. lock-file "rw")
                    channel (.getChannel file)
                    _file-lock (.lock channel)]
          (let [head-present? (.isFile head-file)
                head (when head-present? (edn/read-string (slurp head-file)))
                _ (when (and head-present?
                             (not (and (map? head)
                                       (= #{:run/id :checkpoint/root :checkpoint/ref}
                                          (set (keys head)))
                                       (= run-id (:run/id head))
                                       (hash-ref/valid-sha256-ref? (:checkpoint/root head))
                                       (string? (:checkpoint/ref head)))))
                    (throw (ex-info "Benchmark checkpoint head is malformed or bound to another run"
                                    {:run-id run-id :head head})))
                predecessor (when head-present?
                              (let [checkpoint (execution-checkpoint/load-checkpoint
                                                directory (:checkpoint/root head))
                                    expected-ref (str (subs (:checkpoint/root head)
                                                            (count "sha256:"))
                                                      "/checkpoint.edn")]
                                (when-not (and (= run-id (:benchmark/run-id checkpoint))
                                               (= expected-ref (:checkpoint/ref head)))
                                  (throw (ex-info "Benchmark checkpoint head does not match its retained checkpoint"
                                                  {:run-id run-id :head head})))
                                checkpoint))
                current (execution-checkpoint/capture datasource run-id)
                persisted (if predecessor
                            (if (same-checkpoint-state? predecessor current)
                              {:checkpoint/ref (:checkpoint/ref head)
                               :benchmark/execution-checkpoint-root (:checkpoint/root head)
                               :checkpoint/reused? true}
                              (let [lineage (execution-checkpoint/persist-successor!
                                             directory
                                             (execution-checkpoint/capture-successor
                                              datasource run-id predecessor))]
                                (merge (:checkpoint lineage)
                                       {:recovery-receipt/ref
                                        (get-in lineage [:recovery-receipt :recovery-receipt/ref])
                                        :execution/recovery-receipt-root
                                        (get-in lineage [:recovery-receipt
                                                         :execution/recovery-receipt-root])})))
                            (execution-checkpoint/persist-checkpoint! directory current))
                root (:benchmark/execution-checkpoint-root persisted)
                next-head {:run/id run-id :checkpoint/root root
                           :checkpoint/ref (:checkpoint/ref persisted)}]
            (atomic-file/write-text! head-file (str (pr-str next-head) "\n"))
            persisted))))))

(defrecord PostgresCoordinator [datasource result-store worker-id lease-ms sensitivity-provenance
                                checkpoint-directory fixed-sets claims]
  local-coordinator/FixedChunkCoordinator
  (register-run! [_ run-id fixed-set]
    (let [registered (coordination/register-run!
                      datasource
                      {:run-id run-id
                       :run-plan-root (:run-plan/root fixed-set)
                       :execution-plan-root (:execution-plan/root fixed-set)
                       :chunks (mapv (fn [chunk]
                                       {:chunk-id (:chunk/id chunk)
                                        :expected-input-root (:chunk/expected-input-root chunk)
                                        :expected-work-root (:chunk/expected-work-root chunk)
                                        :expected-sensitivity-root
                                        (:chunk/expected-sensitivity-root chunk)
                                        :expected-executable-distribution-root
                                        (:chunk/expected-executable-distribution-root chunk)
                                        :execution-ids (:chunk/execution-ids chunk)})
                                     (:chunks fixed-set))})]
      (swap! fixed-sets assoc run-id fixed-set)
      (assoc registered :outcome :registered
             :checkpoint/persisted
             (persist-checkpoint-snapshot! datasource checkpoint-directory run-id))))

  (claim-chunk! [_ run-id request]
    (let [fixed-set (get @fixed-sets run-id)
          claimed (coordination/claim-chunk!
                   datasource {:run-id run-id :chunk-id (:chunk-id request)
                               :worker-id worker-id
                               :lease-ms lease-ms})]
      (when claimed
        (let [chunk (fixed-chunk fixed-set (:chunk-id claimed))
              expected (when chunk (descriptor fixed-set chunk))
              actual (select-keys claimed [:run-plan-root :execution-plan-root
                                           :expected-input-root :expected-work-root
                                           :expected-sensitivity-root
                                           :expected-executable-distribution-root
                                           :execution-ids])
              expected* (when expected
                          {:run-plan-root (:run-plan/root expected)
                           :execution-plan-root (:execution-plan/root expected)
                           :expected-input-root (:chunk/expected-input-root expected)
                           :expected-work-root (:chunk/expected-work-root expected)
                           :expected-sensitivity-root (:chunk/expected-sensitivity-root expected)
                           :expected-executable-distribution-root
                           (:chunk/expected-executable-distribution-root expected)
                           :execution-ids (:chunk/execution-ids expected)})]
          (when-not (and expected (= actual expected*))
            (throw (ex-info "Database claim differs from the frozen fixed-chunk descriptor"
                            {:reason :postgres-claim-descriptor-mismatch
                             :run-id run-id :chunk-id (:chunk-id claimed)
                             :expected expected* :actual actual})))
          (let [lease-token (str worker-id "/" (:chunk-id claimed) "/" (:fence claimed))
                protocol-claim (merge expected
                                      {:run-id run-id
                                       :worker-id worker-id
                                       :fence (:fence claimed)
                                       :attempt (:attempt claimed)
                                       :lease/token lease-token
                                       :lease/expires-at (:lease-expires-at claimed)
                                       :coordination/raw-claim claimed})]
            (swap! claims assoc [run-id (:chunk-id claimed)] protocol-claim)
            protocol-claim)))))

  (complete-chunk! [_ run-id completion]
    (let [chunk-id (:chunk-id completion)
          claim (get @claims [run-id chunk-id])
          fixed-set (get @fixed-sets run-id)
          expected (when-let [chunk (fixed-chunk fixed-set chunk-id)]
                     (descriptor fixed-set chunk))]
      (if-not (and claim expected
                   (= (:fence completion) (:fence claim))
                   (= (:lease-token completion) (:lease/token claim)))
        {:outcome :rejected :reason :unknown-or-stale-process-claim}
        (let [result (execution-checkpoint/complete-verified-chunk!
                      datasource result-store (:coordination/raw-claim claim) expected
                      (:detached-chunk-result completion) sensitivity-provenance
                      (:sensitivity/level sensitivity-provenance)
                      (:execution-results completion))]
          (when (#{:completed :idempotent-completion} (:outcome result))
            (swap! claims dissoc [run-id chunk-id]))
          (if (#{:completed :idempotent-completion} (:outcome result))
            (assoc result :checkpoint/persisted
                   (persist-checkpoint-snapshot! datasource checkpoint-directory run-id))
            result)))))

  (mark-run-execution-complete! [_ run-id]
    (let [result (coordination/mark-run-execution-complete! datasource run-id)]
      (if (#{:execution-complete :idempotent-execution-complete} (:outcome result))
        (assoc result :checkpoint/persisted
               (persist-checkpoint-snapshot! datasource checkpoint-directory run-id))
        result)))

  (resolve-chunk-completion! [_ run-id chunk-id]
    (when-let [accepted (coordination/resolve-chunk-completion!
                         datasource run-id chunk-id)]
      (let [fixed-set (get @fixed-sets run-id)
            checkpoint (execution-checkpoint/capture datasource run-id)
            verification (execution-checkpoint/verify-retained-results!
                          checkpoint result-store fixed-set)
            verified (some #(when (= chunk-id (:chunk/id %)) %)
                           (:verified/chunks verification))]
        (when-not verified
          (throw (ex-info "Accepted benchmark chunk result could not be independently verified"
                          {:reason :accepted-result-verification-missing
                           :run-id run-id :chunk-id chunk-id})))
        (assoc accepted
               :detached-chunk-result
               (:benchmark/detached-chunk-result
                (:result/data
                 (result-store/verify-detached-result!
                  result-store (:result-ref accepted)
                  {:result/root (:result-root accepted)
                   :result/manifest-root (:result-manifest-root accepted)
                   :sensitivity/root (:sensitivity-root accepted)})))
               :execution-results (:execution-results verified)
               :checkpoint/persisted
               (persist-checkpoint-snapshot! datasource checkpoint-directory run-id))))))

(defn postgres-coordinator
  "Create a benchmark runner coordinator over PostgreSQL and a run-scoped
   immutable result store. Sensitivity provenance is an explicit caller input.
   Optional `checkpoint-directory` retains immutable, linked snapshots after
   accepted coordinator transitions."
  ([datasource result-store worker-id lease-ms sensitivity-provenance]
   (postgres-coordinator datasource result-store worker-id lease-ms
                         sensitivity-provenance nil))
  ([datasource result-store worker-id lease-ms sensitivity-provenance checkpoint-directory]
   (when-not (and (string? worker-id) (not (empty? worker-id)))
     (throw (ex-info "PostgreSQL coordinator requires a stable worker ID" {})))
   (when-not (and (integer? lease-ms) (pos? lease-ms))
     (throw (ex-info "PostgreSQL coordinator requires a positive lease duration"
                     {:lease-ms lease-ms})))
   (when-not (and (map? sensitivity-provenance)
                  (contains? sensitivity-provenance :sensitivity/level))
     (throw (ex-info "PostgreSQL coordinator requires explicit sensitivity provenance" {})))
   (->PostgresCoordinator datasource result-store worker-id lease-ms sensitivity-provenance
                          checkpoint-directory (atom {}) (atom {}))))
