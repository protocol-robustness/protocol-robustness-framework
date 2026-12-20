;; Standalone simulator classpath check (GS-00 logical decoupling ratchet).
;;
;; Loads only what `scenario.simulate` plus the counter and transfer adapters
;; need, then reports which resolver-sim namespaces became loaded and which of
;; them (or which external libraries) are outside the standalone allowlist:
;; evidence.*, benchmark.*, db.*, io.*, yield*, sew*, and heavy external
;; dependencies (buddy, jdbc, grpc, clerk, tablecloth).
;;
;; Run (reports violations as data, exits 0):
;;   clojure -M:test scripts/simulator/standalone_classpath_check.clj
;; Ratchet mode (exits 1 while violations exist):
;;   clojure -M:test scripts/simulator/standalone_classpath_check.clj --strict
;; or, when using -i, set the environment variable:  SIM_STRICT=1
;;   clojure -M:test -i scripts/simulator/standalone_classpath_check.clj
;;
;; Ratchet against regression without requiring zero:  --max N  (or
;; SIM_MAX_VIOLATIONS=N) exits 1 when more than N violations exist. The ceiling
;; is pinned in simulator/standalone_classpath_ratchet_test.clj and only goes down.
;;
;; Each violation includes the shortest require path from a root namespace, so
;; the first edge to cut is visible. Read-only: it loads code, writes nothing.
(ns simulator.standalone-classpath-check
  (:require [clojure.java.io :as io]
            [clojure.pprint :as pp]
            [clojure.string :as str]))

(def roots
  '[resolver-sim.scenario.simulate
    resolver-sim.protocols.counter
    resolver-sim.protocols.transfer])

(def forbidden-resolver-sim
  "Regexes over resolver-sim namespace names that must not be in the closure."
  [[:evidence #"^resolver-sim\.evidence(\.|$)"]
   [:benchmark #"^resolver-sim\.benchmark(\.|$)"]
   [:db #"^resolver-sim\.db(\.|$)"]
   [:io #"^resolver-sim\.io(\.|$)"]
   [:yield #"^resolver-sim\.(yield(\.|$)|protocols\.yield(\.|$)|scenario\.yield-|contract-model\.replay\.yield$)"]
   [:sew #"^resolver-sim\.(sew(\.|$)|protocols\.sew(\.|$)|scenario\..*sew)"]])

(def forbidden-external
  [[:crypto #"^(buddy|org\.bouncycastle)(\.|$)"]
   [:jdbc #"^(next\.jdbc|hikari|org\.postgresql)(\.|$)"]
   [:grpc #"^io\.grpc(\.|$)"]
   [:clerk #"^nextjournal(\.|$)"]
   [:dataframe #"^(tablecloth|tech\.v3)(\.|$)"]])

(def commitment-allowlist
  "Evidence namespaces that hold deterministic commitments only: no signing,
   timestamping, persistence or vcs. They may be in the standalone closure."
  '#{resolver-sim.evidence.chain-registry resolver-sim.evidence.config
     resolver-sim.evidence.capture resolver-sim.evidence.confidence})

(defn- classify [ns-sym]
  (let [s (str ns-sym)]
    (when-not (contains? commitment-allowlist ns-sym)
      (some (fn [[k re]] (when (re-find re s) k))
            (concat forbidden-resolver-sim forbidden-external)))))

(defn- ns->resource [ns-sym]
  (let [base (-> (str ns-sym) (str/replace "-" "_") (str/replace "." "/"))]
    (or (io/resource (str base ".clj")) (io/resource (str base ".cljc")))))

(defn- ns-form-deps
  "Loaded libs mentioned in the ns form of `ns-sym` (approximates its :require)."
  [ns-sym loaded]
  (try
    (when-let [res (ns->resource ns-sym)]
      (with-open [r (java.io.PushbackReader. (io/reader res))]
        (binding [*read-eval* false
                  *default-data-reader-fn* (fn [_ v] v)]
          (let [form (read {:read-cond :allow :features #{:clj}} r)]
            (into #{} (filter #(and (symbol? %) (contains? loaded %))) (tree-seq coll? seq form))))))
    (catch Throwable _ #{})))

(defn- shortest-paths
  "Breadth-first from `roots` over the ns-form dependency graph."
  [loaded]
  (loop [frontier (mapv vector roots)
         seen (set roots)
         paths (into {} (map (fn [r] [r [r]])) roots)]
    (if (empty? frontier)
      paths
      (let [[next-frontier seen' paths']
            (reduce (fn [[nf sn ps] path]
                      (reduce (fn [[nf sn ps] dep]
                                (if (contains? sn dep)
                                  [nf sn ps]
                                  (let [p (conj path dep)]
                                    [(conj nf p) (conj sn dep) (assoc ps dep p)])))
                              [nf sn ps]
                              (sort (ns-form-deps (peek path) loaded))))
                    [[] seen paths] frontier)]
        (recur next-frontier seen' paths')))))

(defn run []
  (let [baseline (set (loaded-libs))
        _ (doseq [r roots] (require r))
        loaded (into (sorted-set) (remove baseline) (loaded-libs))
        resolver (into (sorted-set) (filter #(str/starts-with? (str %) "resolver-sim.")) loaded)
        external (into (sorted-set) (remove #(str/starts-with? (str %) "resolver-sim.")) loaded)
        paths (shortest-paths loaded)
        violations (->> (concat resolver external)
                        (keep (fn [n] (when-let [k (classify n)]
                                        {:ns n :category k :via (mapv str (get paths n))})))
                        vec)
        by-cat (frequencies (map :category violations))]
    {:roots roots
     :loaded {:resolver-sim-count (count resolver)
              :external-count (count external)
              :resolver-sim (mapv str resolver)}
     :violations violations
     :violation-count (count violations)
     :violations-by-category by-cat
     :ok? (empty? violations)}))

(defn- max-violations
  "Ceiling from `--max N` or SIM_MAX_VIOLATIONS, or nil."
  []
  (let [args (vec *command-line-args*)
        from-args (when-let [i (some #(when (= "--max" (args %)) %) (range (count args)))]
                    (get args (inc i)))]
    (some-> (or from-args (System/getenv "SIM_MAX_VIOLATIONS")) parse-long)))

(let [strict? (boolean (or (some #{"--strict"} *command-line-args*)
                           (System/getenv "SIM_STRICT")))
      ceiling (max-violations)
      report (run)
      over? (and ceiling (> (:violation-count report) ceiling))]
  (pp/pprint (assoc report :ceiling ceiling :over-ceiling? (boolean over?)))
  (shutdown-agents)
  (System/exit (if (or over? (and strict? (not (:ok? report)))) 1 0)))
