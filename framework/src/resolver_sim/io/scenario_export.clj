(ns resolver-sim.io.scenario-export
  "Export Clojure invariant scenario maps to trace.json / evaluation/scenarios/edn/*.edn (pure)."
  (:require [clojure.data.json :as json]
            [clojure.java.io :as io]
            [clojure.walk :as walk]
            [resolver-sim.io.scenarios :as sc]
            [resolver-sim.config.paths :as paths]
            [resolver-sim.io.edn :as ppedn]))

(defn- agent->trace-agent
  [{:keys [id address strategy role]}]
  {:id      id
   :address address
   :type    (or role strategy "honest")})

(defn- agent->public-json-agent
  [{:keys [id address strategy role]}]
  (cond-> {:id id :address address}
    (or strategy role) (assoc :strategy (or strategy role "honest"))
    role             (assoc :role role)))

(defn scenario-id->public-json-filename
  "Map s19-dr3-... → S19_dr3-....edn (public evaluation/scenarios/ naming)."
  [scenario-id]
  (when-let [[_ n rest] (re-matches #"^s(\d+[a-z]?)-(.+)$" scenario-id)]
    (str "S" n "_" rest ".edn")))

(defn- stringify-escalation-keys
  [params]
  (if-let [ers (:escalation-resolvers params)]
    (assoc params :escalation-resolvers
           (into {} (map (fn [[k v]] [(if (keyword? k) (name k) (str k)) v]) ers)))
    params))

(defn- prepare-protocol-params [params]
  (-> params stringify-escalation-keys walk/stringify-keys))

(defn- json-value
  ([v]
   (cond
     (keyword? v) (name v)
     (symbol? v)  (str v)
     :else v))
  ([_k v] (json-value v)))

(def ^:private public-metadata-keys
  [:description :scenario-title :scenario-family :scenario-purpose :purpose
   :title :threat-tags :security-properties :threat-model :expected-outcome
   :theory :expectations :notes :provenance])

(defn- attach-public-metadata [doc scenario]
  (reduce (fn [d k]
            (if (contains? scenario k)
              (assoc d k (get scenario k))
              d))
          doc
          public-metadata-keys))

(defn scenario->trace-document
  "Build a schema 1.1 trace document from an invariant scenario map.
   Prefers :title, :threat-tags, :purpose from the scenario map when present,
   falling back to metadata, then defaults."
  [scenario {:keys [title purpose threat-tags]}]
  (let [sid     (:scenario-id scenario)
        sc-title (or (:title scenario) title sid)
        sc-purpose (or (:purpose scenario) purpose "regression")
        sc-tags (vec (or (:threat-tags scenario) threat-tags []))]
    (-> (cond-> {:schema-version     "1.1"
                 :id                 (str (paths/scenarios-root) "/" sid)
                 :title              sc-title
                 :purpose            sc-purpose
                 :threat-tags        sc-tags
                 :scenario-id        sid
                 :initial-block-time (:initial-block-time scenario 1000)
                 :agents             (mapv agent->trace-agent (:agents scenario []))
                 :protocol-params    (prepare-protocol-params (:protocol-params scenario {}))
                 :events             (:events scenario [])
                 :scenario-author    (:scenario-author scenario)}
          (:expected-errors scenario)
          (assoc :expected-errors
                 (mapv #(update % :error json-value) (:expected-errors scenario)))
          (:strict-expected-errors? scenario)
          (assoc :strict-expected-errors? true)
          (:allow-open-disputes? scenario)
          (assoc :allow-open-disputes? true)
          (:notes scenario)
          (assoc :notes (:notes scenario)))
        (attach-public-metadata scenario))))

(defn scenario->public-json-document
  "Build evaluation/scenarios/edn/*.edn document (schema 1.0) from an invariant scenario map.
   Includes :title and :threat-tags when present on the scenario."
  [scenario]
  (let [sid (:scenario-id scenario)
        base (cond-> {:schema-version     "1.0"
                      :scenario-id        sid
                      :initial-block-time (:initial-block-time scenario 1000)
                      :agents             (mapv agent->public-json-agent (:agents scenario []))
                      :protocol-params    (prepare-protocol-params (:protocol-params scenario {}))
                      :events             (:events scenario [])}
               (:title scenario) (assoc :title (:title scenario))
               (:threat-tags scenario) (assoc :threat-tags (vec (:threat-tags scenario)))
               (:scenario-author scenario) (assoc :scenario-author (:scenario-author scenario))
               (:expected-errors scenario)
               (assoc :expected-errors
                      (mapv #(update % :error json-value) (:expected-errors scenario)))
               (:strict-expected-errors? scenario)
               (assoc :strict-expected-errors? true)
               (:allow-open-disputes? scenario)
               (assoc :allow-open-disputes? true))]
    (attach-public-metadata base scenario)))

(defn write-json-file
  [doc path]
  (io/make-parents path)
  (spit path (json/write-str doc {:indent true :key-fn name :value-fn json-value})))

(defn- write-edn-file
  "Write a Clojure map as proper EDN with keyword keys."
  [doc path]
  (io/make-parents path)
  (spit path (ppedn/ppr-str doc)))

(defn- scenario-inline-metadata
  "Extract metadata directly from the scenario map if available.
   Returns nil when the scenario has no inline metadata keys."
  [scenario]
  (let [title (:title scenario)
        purpose (:purpose scenario)
        tags (:threat-tags scenario)]
    (when (or title purpose tags)
      (cond-> {}
        title   (assoc :title title)
        purpose (assoc :purpose purpose)
        tags    (assoc :threat-tags tags)))))

(defn export-scenario-files!
  "Write trace fixture and optional public scenario EDN for one scenario map.
   Metadata is resolved in this order (last wins):
     1. inline keys from the scenario map itself (:title, :purpose, :threat-tags)
     2. caller-supplied :metadata argument (e.g. Sew-owned title tables)"
  [scenario & {:keys [metadata write-public-json?]}]
  (let [sid         (:scenario-id scenario)
        meta        (merge (scenario-inline-metadata scenario)
                           metadata)
        trace-doc   (scenario->trace-document scenario meta)
        trace-p     (str (paths/traces-dir) "/" sid ".trace.json")
        public-name (scenario-id->public-json-filename sid)
        scen-p      (when (and write-public-json? public-name)
                      (str sc/*scenario-dir* "/" public-name))]
    (write-json-file trace-doc trace-p)
    (when scen-p
      (write-edn-file (scenario->public-json-document scenario) scen-p))
    (cond-> {:trace-path trace-p :scenario-id sid}
      scen-p (assoc :scenario-path scen-p))))