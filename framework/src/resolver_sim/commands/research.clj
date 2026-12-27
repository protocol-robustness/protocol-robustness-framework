(ns resolver-sim.commands.research
  "Thin public EDN adapters for the canonical researcher workflow."
  (:require [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [resolver-sim.benchmark.research-assignment :as assignment]
            [resolver-sim.benchmark.research-command :as command]
            [resolver-sim.benchmark.research-workflow :as workflow]
            [resolver-sim.benchmark.research-combination :as combination]
            [resolver-sim.benchmark.research-completion :as completion]
            [resolver-sim.benchmark.research-analysis-comparison :as analysis-comparison]
            [resolver-sim.benchmark.researcher-reward :as reward]
            [resolver-sim.research.availability :as availability-model]
            [resolver-sim.research.availability-recognition :as recognition]
            [resolver-sim.research.availability-selection :as selection]
            [resolver-sim.composition.semantic :as composition]
            [resolver-sim.commands.boundary :as boundary]
            [resolver-sim.hash.reference :as hash-ref]))

(defn- restore-composition [context]
  (if-let [portable (:semantic-composition context)]
    (let [verified (composition/verify-portable! portable)]
      (assoc context :semantic-composition
             (assoc verified
                    :profile (:semantic-composition/profile verified)
                    :requested-capabilities (:semantic-composition/requested-capabilities verified)
                    :resolution-root (:semantic-composition/resolution-root verified)
                    :packages (:semantic-composition/packages verified)
                    :capabilities (:semantic-composition/capabilities verified)
                    :dependencies (:semantic-composition/dependencies verified)
                    :selected-capabilities (:semantic-composition/selected-capabilities verified)
                    :provider-package-roots (:semantic-composition/provider-package-roots verified)
                    :action-modules (:semantic-composition/action-modules verified)
                    :state-modules (:semantic-composition/state-modules verified)
                    :invariant-modules (:semantic-composition/invariant-modules verified)
                    :policy-bindings (:semantic-composition/policy-bindings verified)
                    :root (:semantic-composition/root verified))))
    context))

(defn- restore-workflow-input [input]
  (cond-> (restore-composition input)
    (:left input) (update :left restore-workflow-input)
    (:right input) (update :right restore-workflow-input)
    (:original input) (update :original restore-workflow-input)
    (:reproduced input) (update :reproduced restore-workflow-input)))

(defn- read-edn! [path]
  (restore-workflow-input (boundary/read-edn path)))

(defn- portable-result [value]
  (cond-> value
    (get-in value [:research-execution/trace :trace/commitment])
    (update :research-execution/trace dissoc :trace/commitment)))

(defn- write-result! [path value]
  (let [value (portable-result value)]
    (if path
      (with-open [writer (io/writer path)] (pprint/pprint value writer))
      (pprint/pprint value))))

(def ^:private non-success-classifications
  #{:unsupported :unavailable :failed})

(defn- admitted-success? [result]
  (and (= :accepted (:submission/status result))
       (not (contains? non-success-classifications
                       (:submission/execution-classification result)))))

(defn- verified-success? [result]
  (and (:verified? result)
       (not (contains? non-success-classifications
                       (get-in result [:submission :submission/execution-classification])))))

(defn- invoke [opts f success? output-required?]
  (try
    (let [result (f (read-edn! (:input opts)))]
      (when (and output-required? (nil? (:output opts)))
        (throw (ex-info "--output is required" {:exit-code 2})))
      (write-result! (:output opts) result)
      {:exit-code (if (success? result) 0 1) :result result})
    (catch clojure.lang.ExceptionInfo e
      (println (.getMessage e))
      {:exit-code (or (:exit-code (ex-data e)) 1)})
    (catch Exception e
      (println (.getMessage e)) {:exit-code 1})))

(defn- invoke-reward [opts f success?]
  (try
    (let [result (f (read-edn! (:input opts)))]
      (write-result! (:output opts) result)
      {:exit-code (if (success? result) 0 1) :result result})
    (catch clojure.lang.ExceptionInfo e
      (let [message (.getMessage e)]
        (println message)
        {:exit-code 2 :error/kind :invalid-reward-input :message message}))
    (catch Exception e
      (println (.getMessage e))
      {:exit-code 1 :error/kind :reward-evaluation-failed :message (.getMessage e)})))

(defn create [opts]
  (invoke opts
          (fn [spec]
            (let [artifact (command/build-command (assoc spec :schema-version command/schema-version-v2))]
              (when-not (:valid? (command/validate-command artifact))
                (throw (ex-info "Invalid research command" {})))
              artifact))
          (constantly true) true))

(defn assign [opts]
  (invoke opts assignment/build-assignment (constantly true) true))

(defn run [opts]
  (invoke opts workflow/record-execution (constantly true) true))

(defn submit [opts]
  (invoke opts workflow/submit admitted-success? false))

(defn verify [opts]
  (invoke opts (fn [input]
                 (cond
                   (:completion input) (completion/verify-completion input)
                   (:combination input) (combination/verify-combination input)
                   (:research-analysis-comparison input)
                   (analysis-comparison/verify-comparison input)
                   (:research-differential input)
                   (workflow/verify-differential input)
                   :else (workflow/verify input)))
          #(or (true? (:valid? %)) (verified-success? %)) false))

(defn combine [opts]
  (invoke opts combination/combine-research
          #(hash-ref/valid-sha256-ref? (:research-combination/root %)) true))

(defn complete [opts]
  (invoke opts
          (fn [input]
            (when-not (or (:check opts) (:output opts))
              (throw (ex-info "research complete requires --output or --check"
                              {:exit-code 2})))
            (let [artifact (completion/evaluate-completion input)]
              (if (:check opts)
                {:research-definition/root (:research-definition/root artifact)
                 :research-combination/root (:research-combination/root artifact)
                 :status (:status artifact)
                 :requirements (:requirements artifact)
                 :outstanding (:outstanding artifact)
                 :subject-assessment (:subject-assessment artifact)}
                artifact)))
          (if (:check opts) #(= :complete (:status %)) (constantly true)) false))

(defn reproduce [opts]
  (invoke opts (fn [{:keys [mode original reproduced]}]
                 (workflow/reproduce mode original reproduced))
          #(true? (or (:claimable? %) (:reproduction/claimable? %))) false))

(defn diff [opts]
  (invoke opts (fn [{:keys [left right]}] (workflow/differential left right))
          #(true? (or (:claimable? %) (:comparison/claimable? %))) false))

(defn- emit-text! [path text]
  (if path
    (spit path text)
    (print text))
  (flush))

(defn availability
  "Evaluate artifact availability from a research-availability-input.v1 EDN file.
   Exit 0 only when the assessment is complete; 1 for a valid non-satisfied
   assessment (still written); 2 for unreadable or invalid input or bad options."
  [opts]
  (let [format (or (:format opts) "edn")]
    (if-not (contains? #{"edn" "text"} format)
      (do (println "--format must be edn or text")
          {:exit-code 2})
      (let [{:keys [input error]} (try {:input (boundary/read-edn (:input opts))}
                                       (catch Exception e {:error (.getMessage e)}))]
        (if error
          (do (println error) {:exit-code 2})
          (let [validation (availability-model/validate-input input)]
            (if-not (:ok? validation)
              (do (println (str "invalid research availability input: "
                                (pr-str (:errors validation))))
                  {:exit-code 2})
              (try
                (let [assessment (availability-model/assess input)
                      text (if (= "text" format)
                             (availability-model/render-text assessment)
                             (with-out-str (pprint/pprint assessment)))]
                  (emit-text! (:output opts) text)
                  {:exit-code (if (and (= :satisfied (:status assessment))
                                       (:complete? assessment))
                                0 1)
                   :result assessment})
                (catch Exception e
                  (println (.getMessage e))
                  {:exit-code 1})))))))))

(defn availability-recognise
  "Recognise one artifact-availability contribution under a funded slot.
   Exit 0 when committed or an exact retry returned the existing receipt;
   1 when ineligible, held, rejected or assessment-only (result still written);
   2 for unreadable or malformed input or a missing --store. Nothing is written
   to the store unless the result is committed."
  [opts]
  (let [store (:store opts)]
    (if (nil? store)
      (do (println "--store is required") {:exit-code 2})
      (let [{:keys [input error]} (try {:input (boundary/read-edn (:input opts))}
                                       (catch Exception e {:error (.getMessage e)}))]
        (if error
          (do (println error) {:exit-code 2})
          (try
            (let [result (recognition/recognise store input)
                  text (with-out-str (pprint/pprint result))]
              (emit-text! (:output opts) text)
              {:exit-code (if (contains? #{:committed :existing} (:status result)) 0 1)
               :result result})
            (catch clojure.lang.ExceptionInfo e
              (println (.getMessage e))
              {:exit-code (or (:exit-code (ex-data e)) 1)})
            (catch Exception e
              (println (.getMessage e))
              {:exit-code 1})))))))

(defn availability-select
  "Select a candidate from a research-candidate-selection-input.v1 EDN file.
   Exit 0 when a :preferred candidate exists; 1 for a valid selection with no
   preferred candidate (no preference declared, or no eligible candidate; the
   selection is still written); 2 for unreadable or invalid input or an unknown
   format. Pending and excluded candidates are never preferred."
  [opts]
  (let [format (or (:format opts) "edn")]
    (if-not (contains? #{"edn" "text"} format)
      (do (println "--format must be edn or text")
          {:exit-code 2})
      (let [{:keys [input error]} (try {:input (boundary/read-edn (:input opts))}
                                       (catch Exception e {:error (.getMessage e)}))]
        (if error
          (do (println error) {:exit-code 2})
          (let [validation (selection/validate-input input)]
            (if-not (:ok? validation)
              (do (println (str "invalid research candidate selection input: "
                                (pr-str (:errors validation))))
                  {:exit-code 2})
              (try
                (let [result (selection/select-candidates input)
                      text (if (= "text" format)
                             (selection/render-text result)
                             (with-out-str (pprint/pprint result)))]
                  (emit-text! (:output opts) text)
                  {:exit-code (if (:preferred result) 0 1)
                   :result result})
                (catch Exception e
                  (println (.getMessage e))
                  {:exit-code 1})))))))))

(defn inspect [opts]
  (invoke opts (fn [context]
                 {:research-command/root (get-in context [:research-command :command/hash])
                  :research-assignment/root (get-in context [:research-assignment :research-assignment/hash])
                  :research-execution/root (get-in context [:execution :research-execution/root])
                  :verification (workflow/validate-execution context)})
          #(get-in % [:verification :valid?]) false))

(defn reward-check [opts]
  (invoke-reward opts reward/evaluate #(true? (:reward/eligible? %))))

(defn reward-propose [opts]
  (invoke-reward opts reward/build-proposal (constantly true)))

(defn reward-approve [opts]
  (invoke-reward opts reward/build-obligation (constantly true)))
