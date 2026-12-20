(ns resolver-sim.contract-model.replay.flags
  "Replay capability flags — opt-in orchestration for theory, temporal, and validation.

   Protocol-specific compatibility defaults are selected when the protocol is
   known. Protocol-less resolution stays neutral. Use `simple-replay` for
   library-style scenarios; `replay-events` for full control."
  (:require [clojure.string :as str]))

(def default-replay-flags
  "Protocol-neutral full replay defaults. Protocol entry points select any
  compatibility profile they own."
  {:check-invariants?        true
   :evaluate-expectations?    true
   :evaluate-theory?         nil
   :temporal-enabled?        nil
   :strict-validation?       true
   :metrics-profile          :protocol
   :world-checkpoint-policy  :decision-nodes-only
   :world-checkpoint-actions nil
   ;; Examination coverage is independent of the retention selector. These
   ;; event identities declare which checkpoints must be captured/evidenced.
   :required-world-checkpoint-boundaries []
   :require-checkpoint-evidence? false
   :projection-mode          :full
   :require-event-id?        false
   :include-telemetry-evidence? false
   :evidence-mode              :all
   :evidence-persistence       :persisted
   :yield-dt-validation?       false
   :fail-on-short-circuits     #{}})

(def fast-regression-flags
  "Fast regression: theory deferred (or disabled)."
  (assoc default-replay-flags
         :evaluate-theory? false
         :projection-mode :finalize-only))

(def golden-full-flags
  "Golden full replay."
  default-replay-flags)

(def audit-flags
  "Audit replay: enable telemetry."
  (assoc default-replay-flags
         :include-telemetry-evidence? true))

(def simple-forced-flags
  "Flags the :simple profile enforces after scenario and caller flags merge.
   They preserve the profile's no-evidence/no-checkpoint contract; callers may
   still opt into safe evaluation flags such as :strict-validation?."
  {:evidence-mode :none
   :include-telemetry-evidence? false
   :world-checkpoint-policy :omit
   :world-checkpoint-actions nil
   :require-checkpoint-evidence? false
   :projection-mode :finalize-only})

(def minimal-replay-flags
  "Library-style replay: no temporal enforcement, no theory DSL, relaxed validation, no evidence."
  (assoc default-replay-flags
         :evaluate-theory?         false
         :temporal-enabled?        false
         :strict-validation?       false
         :metrics-profile          :yield-provider
         :world-checkpoint-policy  :omit
         :require-event-id?        false
         :evidence-mode            :none))

(def profiles
  {:replay/fast-regression fast-regression-flags
   :replay/golden-full     golden-full-flags
   :replay/audit           audit-flags
   :replay/simple          minimal-replay-flags})

(def external-log-replay-flags
  "External log / chain-ingestion replay: require event-id on replay-sensitive actions."
  (assoc default-replay-flags
         :require-event-id? true
         :world-checkpoint-policy :retain-all))

(defn- flag-lookup
  "Look up a replay flag `k` from the most specific source.
   Uses `contains?` so that legitimately false values (e.g. :strict-validation? false)
   are not mistaken for missing entries."
  [scenario replay-opts k default]
  (let [from-replay-flags (some-> replay-opts :flags (find k) val)
        from-replay-opts  (some-> replay-opts (find k) val)
        from-scenario     (some-> scenario :options :flags (find k) val)
        from-minimal      (let [minimal? (or (get-in replay-opts [:minimal])
                                             (get-in scenario [:options :minimal]))]
                            (when minimal?
                              (get minimal-replay-flags k)))]
    (cond
      (contains? replay-opts k)          from-replay-opts
      (contains? (:flags replay-opts) k) from-replay-flags
      (contains? (get-in scenario [:options :flags]) k) from-scenario
      (some? from-minimal)               from-minimal
      :else                              default)))

(def evidence-persistence-values
  "Allowed :evidence-persistence values.  :persisted writes artifacts to disk
   (default); :memory derives and registers commitments in memory only."
  #{:persisted :memory})

(defn validate-evidence-persistence!
  "Fail closed on an unknown :evidence-persistence value, and on :memory when
   the flags require checkpoint evidence that cannot be persisted.  Returns flags."
  [flags]
  (let [mode (:evidence-persistence flags)]
    (when-not (contains? evidence-persistence-values mode)
      (throw (ex-info "Unknown evidence persistence mode"
                      {:reason :invalid-evidence-persistence :value mode})))
    (when (and (= :memory mode) (:require-checkpoint-evidence? flags))
      (throw (ex-info "In-memory evidence persistence cannot satisfy required checkpoint evidence"
                      {:reason :evidence-persistence-required-by-policy})))
    flags))

(defn resolve-replay-flags
  "Merge explicit `replay-opts`, scenario `:options`, and defaults.

   `:evaluate-theory?` / `:temporal-enabled?` nil means derive from scenario
   (theory block present; temporal-evidence :enabled?)."
  ([scenario] (resolve-replay-flags scenario {}))
  ([scenario replay-opts]
   (let [profile    (or (:profile replay-opts)
                        (get-in scenario [:options :profile]))
         base       (get profiles profile (if (:minimal replay-opts) minimal-replay-flags default-replay-flags))
         theory-present? (boolean (:theory scenario))
         temporal-cfg    (:temporal-evidence scenario)
         temporal-default? (boolean (:enabled? temporal-cfg))]
     (let [resolved (merge base
                           (select-keys (or (get-in scenario [:options :flags]) {}) (keys base))
                           (select-keys (or (:flags replay-opts) {}) (keys base))
                           {:evaluate-theory?
                            (let [v (flag-lookup scenario replay-opts :evaluate-theory? nil)]
                              (if (nil? v)
                                (and (not (or (:minimal replay-opts) (= profile :minimal))) theory-present?)
                                (boolean v)))
                            :temporal-enabled?
                            (let [v (flag-lookup scenario replay-opts :temporal-enabled? nil)]
                              (if (nil? v) temporal-default? (boolean v)))
                            :check-invariants?
                            (boolean (flag-lookup scenario replay-opts :check-invariants? true))
                            :evaluate-expectations?
                            (boolean (flag-lookup scenario replay-opts :evaluate-expectations? true))
                            :strict-validation?
                            (boolean (flag-lookup scenario replay-opts :strict-validation?
                                                  (not (or (:minimal replay-opts) (= profile :minimal)))))
                            :metrics-profile
                            (keyword (name (or (flag-lookup scenario replay-opts :metrics-profile
                                                            (cond
                                                              (or (:minimal replay-opts) (= profile :minimal)) :yield-provider
                                                              (= "sew-v1" (:protocol-id replay-opts)) :sew-integrated
                                                              (= "yield-v1" (:protocol-id replay-opts)) :yield-provider
                                                              (:protocol-id replay-opts) :protocol
                                                              :else :protocol))
                                               :protocol)))
                            :world-checkpoint-actions
                            (let [actions (flag-lookup
                                           scenario replay-opts :world-checkpoint-actions
                                           (when (not= "sew-v1" (:protocol-id replay-opts))
                                             []))]
                              (if (and (nil? actions)
                                       (:protocol-id replay-opts)
                                       (not= "sew-v1" (:protocol-id replay-opts)))
                                []
                                actions))
                            :required-world-checkpoint-boundaries
                            (let [boundaries (flag-lookup
                                              scenario replay-opts
                                              :required-world-checkpoint-boundaries [])]
                              (if (and (vector? boundaries)
                                       (every? (fn [boundary]
                                                 (and (map? boundary)
                                                      (= #{:event/seq :event/action} (set (keys boundary)))
                                                      (integer? (:event/seq boundary))
                                                      (not (neg? (:event/seq boundary)))
                                                      (string? (:event/action boundary))
                                                      (not (str/blank? (:event/action boundary)))))
                                               boundaries)
                                       (= boundaries
                                          (vec (sort-by (juxt :event/seq :event/action)
                                                        (distinct boundaries)))))
                                boundaries
                                ::invalid-required-checkpoint-boundaries))
                            :world-checkpoint-policy
                            (keyword (name (or (flag-lookup scenario replay-opts :world-checkpoint-policy
                                                            (if (or (:minimal replay-opts) (= profile :minimal)) :omit :decision-nodes-only))
                                               :decision-nodes-only)))
                            :projection-mode
                            (keyword (name (or (flag-lookup scenario replay-opts :projection-mode
                                                            (if (or (:minimal replay-opts) (= profile :minimal)) :finalize-only :full))
                                               :full)))
                            :require-event-id?
                            (boolean (flag-lookup scenario replay-opts :require-event-id? false))
                            :require-checkpoint-evidence?
                            (boolean (flag-lookup scenario replay-opts
                                                  :require-checkpoint-evidence? false))
                            :evidence-persistence
                            (keyword (name (or (flag-lookup scenario replay-opts :evidence-persistence
                                                            :persisted)
                                               :persisted)))
                            :evidence-mode
                            (keyword (name (or (flag-lookup scenario replay-opts :evidence-mode
                                                            (if (or (:minimal replay-opts) (= profile :minimal)) :none :all))
                                               :all)))})]
       (validate-evidence-persistence!
        (if (= profile :replay/simple)
          (merge resolved simple-forced-flags)
          resolved))))))

(defn runner-opts-from-flags
  "Map replay flags to `scenario.runner` theory opts."
  [flags]
  {:evaluate-theory? (:evaluate-theory? flags)
   :require-theory?   false
   :strict-theory?    false})
