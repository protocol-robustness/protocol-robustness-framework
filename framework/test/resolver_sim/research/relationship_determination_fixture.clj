(ns resolver-sim.research.relationship-determination-fixture
  "Repository-owned deterministic generator and verifier for the synthetic EAS-08
   relationship determinations carried by the scenario files, and for the three
   temporal-applicability variants derived from the main scenario.

   Everything is synthetic. The determining authority `principal/e` signs with a
   committed test key, the evidence is invented here, and the scenario's internal
   organisation membership is used only to construct evidence artifact E3 (it is
   never handed to a determination as researcher knowledge). Ed25519 signing is
   deterministic, so regeneration reproduces the committed commitments byte for
   byte; any difference is a real change.

   A determination is scoped to one activity. Each scenario's activity is its own
   original research subject root, which the withdrawal flow derives from the
   scenario id and allocation, so every file carries its own determinations. This
   namespace captures that root (and the challenged target root, which binds the
   responsibility consent) by replaying the scenario.

   Commands (run from the repository root):

     clojure -M:test -m resolver-sim.research.relationship-determination-fixture verify
     clojure -M:test -m resolver-sim.research.relationship-determination-fixture regenerate

   `verify` reads and replays; it never writes. `regenerate` rewrites the
   determination block in each scenario that carries one (preserving the rest of
   the file byte for byte) and rewrites the generated variants in full. The
   scenario files own the committed commitments; ordinary tests only verify them."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pp]
            [clojure.string :as str]
            [clojure.walk :as walk]
            [resolver-sim.assurance.subject-decisions :as sd]
            [resolver-sim.benchmark.signing :as signing]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.protocols.registry :as registry]
            [resolver-sim.protocols.research.extension]
            [resolver-sim.research.challenge-reference :as challenge]
            [resolver-sim.research.ratification :as ratification]
            [resolver-sim.research.relationship-determination :as det]
            [resolver-sim.research.responsibility-consent :as consent]))

(def eas-08-dir "examples/researcher-incentive/eas-08")

(def source-scenario
  "The scenario that owns the generator's inputs (consent ratifier and the
   simulator organisation state used to construct evidence E3)."
  (str eas-08-dir "/withdrawal-challenge-run.edn"))

(def determination-key-path "framework/test/fixtures/signing-keys/test-determination-signing-key")
(def researcher-key-path "framework/test/fixtures/signing-keys/test-researcher-signing-key")
(def scope "research/relationship-determination")
(def consent-scope "research/challenge-adjudication")

(def variant-points
  "Generated scenarios derived from the main scenario. The first three evaluate
   the determination correction at 899, 900 and 901 (valid-from is inclusive and
   valid-until exclusive, so D3 takes effect at 900 and D2 lapses at 900). The
   controls at 900 remove one cause at a time: the correction, the expiry, the
   accepted correction determination, or the correction's timing legitimacy."
  [{:kind :standard :as-of 899 :refused? true}
   {:kind :standard :as-of 900 :refused? false}
   {:kind :standard :as-of 901 :refused? false}
   {:kind :no-correction :as-of 900 :refused? true}
   {:kind :no-expiry :as-of 900 :refused? true}
   {:kind :missing-determination :as-of 900 :refused? true}
   {:kind :premature-correction :as-of 900 :refused? true}])

(defn variant-id [{:keys [kind as-of]}]
  (if (= :standard kind)
    (format "eas-08-correction-effective-at-%d" as-of)
    (str "eas-08-correction-control-" (name kind))))

(defn variant-file [{:keys [kind as-of]}]
  (if (= :standard kind)
    (format "%s/withdrawal-correction-at-%d.edn" eas-08-dir as-of)
    (format "%s/withdrawal-correction-control-%s.edn" eas-08-dir (name kind))))

(def ^:private pair ["principal/a" "principal/d"])
(def ^:private conflict-basis
  "SYNTHETIC PREMISE (simulator): principal/e declares no relationship records with principal/a or principal/d for this activity")

(defn- read-scenario [path] (edn/read-string (slurp path)))

(defn generated-variant? [path]
  (boolean (some #(= path (variant-file %)) variant-points)))

(defn scenario-files
  "Hand-authored scenario files that carry a determination block."
  []
  (->> (concat (.listFiles (io/file eas-08-dir)) (.listFiles (io/file "examples/researcher-incentive/eas-09")))
       (map #(.getPath ^java.io.File %))
       (filter #(str/ends-with? % ".edn"))
       sort
       (remove generated-variant?)
       (filter #(re-find #":relationship-determinations" (slurp %)))
       vec))

(defn context-of
  "Replay `scenario` and capture the original research subject root the
   withdrawal flow hands to the reference and the first target root the reference
   builds. Both are deterministic functions of the scenario."
  [scenario]
  (let [subject (atom nil) target (atom nil)
        real-execute challenge/execute-reference
        real-target ratification/build-target]
    (with-redefs [challenge/execute-reference
                  (fn [opts]
                    (when (nil? @subject) (reset! subject (:subject-root opts)))
                    (real-execute opts))
                  ratification/build-target
                  (fn [m]
                    (let [t (real-target m)]
                      (when (nil? @target) (reset! target (:target/root t)))
                      t))]
      (replay/replay-events (registry/get-protocol "research-v1") scenario {:run-id "fixture"}))
    {:subject-root @subject :target-root @target}))

(defn- lifecycle [evidence at]
  [{:evidence/root (:evidence/root evidence)
    :evidence/created-at at :evidence/published-at at
    :evidence/available-to pair :evidence/examined-by ["principal/e"]}])

(defn- determination [activity-root {:keys [type as-of valid-until evidence supersedes-root]}]
  (det/determination-subject
   {:activity-root activity-root :pair pair :relationship-type type
    :determiner "principal/e" :as-of as-of :valid-from as-of :valid-until valid-until
    :evidence-roots [(:evidence/root evidence)]
    :lifecycle (lifecycle evidence as-of)
    :supersedes-root supersedes-root :conflicts [] :conflict-basis conflict-basis
    :status :verified}))

(defn inputs
  "The synthetic evidence and the three determinations for `activity-root`."
  [source activity-root]
  (let [internal-orgs (get-in source [:protocol-params :ratification-principal-organisations])
        e1 (det/evidence-artifact
            {:as-of 100 :source :synthetic-earlier-registry-entry
             :statements {"principal/a" "organisation/a" "principal/d" "organisation/a"}})
        e2 (det/evidence-artifact
            {:as-of 100 :source :synthetic-premise-disclosure
             :statements {"principal/a" "fund/x" "principal/d" "fund/x"}})
        e3 (det/evidence-artifact
            {:as-of 900 :source :synthetic-from-simulator-organisation-state
             :statements {"principal/a" (get internal-orgs "principal/a")
                          "principal/d" (get internal-orgs "principal/d")}})
        d1 (determination activity-root {:type :common-control :as-of 100 :evidence e1})
        d2 (determination activity-root {:type :financial-interest :as-of 100
                                         :valid-until 900 :evidence e2})
        d3 (determination activity-root {:type :common-control :as-of 900 :evidence e3
                                         :supersedes-root (:artifact/root d1)})]
    {:evidence [e1 e2 e3] :determinations [d1 d2 d3]
     :e1 e1 :e2 e2 :e3 e3 :d1 d1 :d2 d2 :d3 d3}))

(defn policy [source]
  (det/build-policy
   {:scope scope
    :reviewer {:id "principal/e"
               :public-key ((:canonical-public-key consent/signature-operations)
                            (slurp (str determination-key-path ".pub")))}
    :ratifier (select-keys (get-in source [:protocol-params :responsibility-consent
                                           :policy :ratifier])
                           [:id :public-key])}))

(defn- control-inputs
  "The determinations that are accepted, the evidence retained, and any extra
   (never accepted) subject for one control kind. `:standard` is the main set."
  [{:keys [e1 e2 e3 d1 d2 d3] :as all} kind activity-root]
  (case kind
    :standard {:accepted [d1 d2 d3] :evidence [e1 e2 e3] :unaccepted []
               :renames {}}
    ;; The correction never existed: D1 stays in force and only D2 lapses.
    :no-correction {:accepted [d1 d2] :evidence [e1 e2] :unaccepted []
                    :renames {}}
    ;; D2 never lapses, so the financial interest remains in force at 900.
    :no-expiry (let [d2' (determination activity-root
                                        {:type :financial-interest :as-of 100 :evidence e2})]
                 {:accepted [d1 d2' d3] :evidence [e1 e2 e3] :unaccepted []
                  :renames {(:artifact/root d2) (:artifact/root d2')}})
    ;; The specs name D3 but its determination is absent from the block.
    :missing-determination {:accepted [d1 d2] :evidence [e1 e2] :unaccepted []
                            :renames {}}
    ;; A correction that takes effect (valid-from 800) before it was determined
    ;; (as-of 900). It is a subject the replay rejects; it is never accepted.
    :premature-correction
    (let [d3p (det/determination-subject
               {:activity-root activity-root :pair pair :relationship-type :common-control
                :determiner "principal/e" :as-of 900 :valid-from 800 :valid-until nil
                :evidence-roots [(:evidence/root e3)] :lifecycle (lifecycle e3 900)
                :supersedes-root (:artifact/root d1) :conflicts [] :conflict-basis conflict-basis
                :status :verified})]
      {:accepted [d1 d2] :evidence [e1 e2 e3] :unaccepted [d3p]
       :renames {(:artifact/root d3) (:artifact/root d3p)}})))

(defn generate-block
  "The complete determination block for `activity-root`, signed with the committed
   test key. Returns the value of `:relationship-determinations`. `kind` selects
   the standard set or one of the isolation controls."
  ([source activity-root] (generate-block source activity-root :standard))
  ([source activity-root kind]
   (let [all (inputs source activity-root)
         {:keys [accepted evidence unaccepted]} (control-inputs all kind activity-root)
         store (into {} (map (juxt :evidence/root identity)) evidence)
         pol (policy source)
         key (signing/load-private-key! determination-key-path nil)
         {:keys [history subjects]} (det/accept-determinations
                                     {:policy pol :determinations accepted
                                      :private-key key :evidence-store store})]
     {:policy pol :history history
      :checkpoint (det/checkpoint-of {:policy pol :subjects subjects
                                      :evidence-store store :history history})
      :subjects (into subjects (map (juxt :artifact/root identity)) unaccepted)
      :evidence-store store})))

(defn control-renames
  "Old (standard) determination root to the root this control uses for it. A root
   with no accepted determination still renames, so the spec names exactly the
   determination that is missing or rejected."
  [source activity-root kind]
  (let [all (inputs source activity-root)
        standard (mapv :artifact/root (:determinations all))
        base (zipmap standard standard)]
    (merge base (:renames (control-inputs all kind activity-root)))))

(defn determination-roots [block] (mapv :subject/root (:history block)))

(defn commitments
  "The commitments a reader pins for one block."
  [block]
  {:policy-root (get-in block [:policy :artifact/root])
   :validation-root (get-in block [:policy :validation-root])
   :history-root (get-in block [:checkpoint :history/root])
   :history-sequence (get-in block [:checkpoint :sequence])
   :determination-roots (determination-roots block)
   :evidence-roots (vec (sort (keys (:evidence-store block))))
   :activity-roots (vec (distinct (map #(get-in % [:determination/body :determination/activity-root])
                                       (vals (:subjects block)))))})

(defn canonical-consent
  "A responsibility consent for the challenged target `target-root`, generated by
   the canonical consent machinery with the committed researcher test key."
  [source target-root]
  (let [recorded (get-in source [:protocol-params :responsibility-consent :policy])
        pol (consent/build-policy
             {:scope consent-scope
              :reviewer (select-keys (:reviewer recorded) [:id :public-key])
              :ratifier (select-keys (:ratifier recorded) [:id :public-key])})
        responsibility (consent/responsibility-from-fields
                        {:activity-root target-root :policy-root (:artifact/root pol)
                         :principal {:principal/kind :opaque-id :principal/ref "principal/d"}
                         :role :reviewer :scope consent-scope
                         :obligations [:adjudicate-challenge :disclose-conflicts]
                         :valid-from 1000 :valid-until 2000 :predecessor-root nil})
        {:keys [history subject]} (consent/accept-responsibility
                                   {:policy pol :responsibility responsibility
                                    :private-key (signing/load-private-key! researcher-key-path nil)
                                    :as-of 1050})
        state (sd/reconstruct consent/signature-operations pol
                              (consent/verifier {:as-of 1050 :scope consent-scope})
                              {(:artifact/root subject) subject} history)]
    {:policy pol :responsibility responsibility :history history
     :checkpoint (select-keys state [:history/root :sequence]) :as-of 1050}))

;; ---------------------------------------------------------------------------
;; Variants: derived from the main scenario; only the evaluation point differs.

(defn- replace-root-strings
  "Replace every old root string in `value` (any nesting) with its new root."
  [value mapping]
  (walk/postwalk (fn [x] (if (string? x) (get mapping x x) x)) value))

(defn derive-variant
  "The scenario for one variant point, derived from `main` (the committed main
   scenario). Unrelated inputs are identical. The independence evaluation point
   and the universe's as-of move together, the scenario id changes, the
   determinations are re-bound to this scenario's own subject root, and the
   consent is regenerated for this scenario's own target. A control changes only
   which determinations exist. A refused variant declares its expected rejections."
  [main {:keys [kind as-of refused?] :as point}]
  (let [id (variant-id point)
        old-roots (determination-roots (get-in main [:protocol-params :relationship-determinations]))
        base (-> main
                 (assoc :scenario-id id)
                 (assoc-in [:protocol-params :independence-as-of] as-of)
                 (assoc-in [:protocol-params :independence-evidence-universe :completeness/as-of] as-of)
                 (update-in [:protocol-params :independence-evidence-universe :completeness/basis]
                            str/replace "at as-of 1000" (str "at as-of " as-of)))
        {:keys [subject-root target-root]} (context-of base)
        block (generate-block main subject-root kind)
        renames (control-renames main subject-root kind)
        ;; old-roots (the committed main's, bound to main's own subject) map to the
        ;; standard roots for this subject, then to the control's roots.
        standard-new (mapv :artifact/root (:determinations (inputs main subject-root)))
        mapping (into {} (map (fn [old std] [old (get renames std std)])
                              old-roots standard-new))]
    (cond-> (-> base
                (update-in [:protocol-params :independence-relationship-specs]
                           (fn [specs]
                             (cond-> (replace-root-strings specs mapping)
                               (= :no-correction kind) (subvec 0 3))))
                (assoc-in [:protocol-params :relationship-determinations] block)
                (assoc-in [:protocol-params :responsibility-consent]
                          (canonical-consent main target-root)))
      refused? (assoc :expected-errors
                      [{:seq 10 :action "research-challenge-adjudicate"
                        :error :research-challenge-adjudication-invalid}
                       {:seq 11 :action "research-challenge-settle"
                        :error :research-transition-rejected}
                       {:seq 12 :action "research-composition-validate"
                        :error :research-composition-invalid}]))))

(defn variant-header [{:keys [kind as-of]}]
  (str ";; GENERATED by resolver-sim.research.relationship-determination-fixture\n"
       ";; (regenerate with the command in that namespace; do not edit by hand).\n"
       ";; Derived from withdrawal-challenge-run.edn. Variant: " (name kind)
       ", independence evaluated at " as-of ".\n"
       ";; Only the evaluation point, the scenario id, the subject-bound determinations\n"
       ";; and the target-bound consent differ from the main scenario (a control also\n"
       ";; removes one determination or expiry). SYNTHETIC evidence.\n"))

(defn variant-text [variant point]
  (str (variant-header point)
       (with-out-str (binding [pp/*print-right-margin* 100] (pp/pprint variant)))))

;; ---------------------------------------------------------------------------
;; Existing scenarios: replace the determination block and its root references.

(defn expected-block [source path]
  (generate-block source (:subject-root (context-of (read-scenario path)))))

(defn- form-end
  "Index just past the form that starts at `start` in `text` (string-aware)."
  [^String text start]
  (loop [i start depth 0 in-string? false escaped? false]
    (let [c (.charAt text i)]
      (cond
        in-string? (cond escaped? (recur (inc i) depth true false)
                         (= c \\) (recur (inc i) depth true true)
                         (= c \") (recur (inc i) depth false false)
                         :else (recur (inc i) depth true false))
        (= c \") (recur (inc i) depth true false)
        (contains? #{\{ \[ \(} c) (recur (inc i) (inc depth) false false)
        (contains? #{\} \] \)} c) (if (= 1 depth) (inc i) (recur (inc i) (dec depth) false false))
        :else (recur (inc i) depth false false)))))

(defn splice-block
  "`text` with the `:relationship-determinations` value replaced by `block`, and
   each old determination root replaced by its regenerated counterpart."
  [^String text block old-roots]
  (let [k ":relationship-determinations"
        ki (.indexOf text k)
        _ (assert (pos? ki) "scenario has no :relationship-determinations")
        vs (loop [i (+ ki (count k))]
             (if (Character/isWhitespace (.charAt text i)) (recur (inc i)) i))
        ve (form-end text vs)
        replaced (str (subs text 0 vs)
                      (str/trim (with-out-str (binding [pp/*print-right-margin* 100]
                                                (pp/pprint block))))
                      (subs text ve))]
    (reduce (fn [t [old new]] (str/replace t old new))
            replaced (zipmap old-roots (determination-roots block)))))

(defn verify
  "Compare every committed determination block, the root references in the specs,
   and every generated variant with their regenerated counterparts. Replays each
   scenario; never writes. Returns {:ok? .. :files [...] :regenerated {...}}."
  []
  (let [source (read-scenario source-scenario)
        hand (mapv (fn [path]
                     (let [scenario (read-scenario path)
                           committed (get-in scenario [:protocol-params :relationship-determinations])
                           expected (expected-block source path)
                           spec-roots (vec (keep :determination-root
                                                 (get-in scenario [:protocol-params
                                                                   :independence-relationship-specs])))
                           differs (vec (for [k (keys expected)
                                              :when (not= (get expected k) (get committed k))] k))
                           refs-ok? (= spec-roots (determination-roots expected))]
                       {:file path :ok? (and (empty? differs) refs-ok?)
                        :differs (cond-> differs (not refs-ok?) (conj :specs))
                        :commitments (commitments expected)}))
                   (scenario-files))
        main (read-scenario source-scenario)
        variants (mapv (fn [point]
                         (let [path (variant-file point)
                               expected (derive-variant main point)
                               committed (when (.exists (io/file path)) (read-scenario path))]
                           {:file path :ok? (= expected committed)
                            :differs (if (= expected committed)
                                       [] (vec (for [k (set (concat (keys expected) (keys committed)))
                                                     :when (not= (get expected k) (get committed k))] k)))
                            :commitments (commitments (get-in expected [:protocol-params :relationship-determinations]))}))
                       variant-points)
        main-ctx (context-of main)
        main-consent-ok? (= (canonical-consent source (:target-root main-ctx))
                            (get-in main [:protocol-params :responsibility-consent]))
        consent-result {:file source-scenario :ok? main-consent-ok?
                        :differs (if main-consent-ok? [] [:responsibility-consent])
                        :commitments nil}
        results (-> hand (into variants) (conj consent-result))]
    {:ok? (and (seq results) (every? :ok? results))
     :files results}))

(defn regenerate!
  "Rewrite the determination block (and root references) in each hand-authored
   scenario, then rewrite the derived variants in full. Returns changed files."
  []
  (let [source (read-scenario source-scenario)
        changed (atom [])]
    (doseq [path (scenario-files)]
      (let [text (slurp path)
            scenario (edn/read-string text)
            old-roots (determination-roots (get-in scenario [:protocol-params :relationship-determinations]))
            block (expected-block source path)
            new-text (splice-block text block old-roots)]
        (when (not= text new-text) (spit path new-text) (swap! changed conj path))))
    (let [main (read-scenario source-scenario)]
      (doseq [point variant-points]
        (let [path (variant-file point)
              new-text (variant-text (derive-variant main point) point)]
          (when (not= new-text (when (.exists (io/file path)) (slurp path)))
            (spit path new-text) (swap! changed conj path)))))
    @changed))

(defn -main [& [command]]
  (case (or command "verify")
    "verify"
    (let [{:keys [ok? files]} (verify)]
      (doseq [{:keys [file ok? differs commitments]} files]
        (println (if ok? "OK      " "MISMATCH") file (if ok? "" (pr-str differs)))
        (when commitments
          (println "         policy" (:policy-root commitments))
          (println "         history" (:history-root commitments) "seq" (:history-sequence commitments))
          (println "         determinations" (mapv #(subs % 0 15) (:determination-roots commitments))
                   "activity" (mapv #(subs % 0 15) (:activity-roots commitments)))))
      (println (if ok? "fixture verification: PASS" "fixture verification: FAIL"))
      (shutdown-agents)
      (System/exit (if ok? 0 1)))
    "regenerate"
    (let [changed (regenerate!)]
      (println "rewrote" (count changed) "file(s):")
      (run! println changed)
      (println "run `verify` and review the diff before relying on the new commitments")
      (shutdown-agents)
      (System/exit 0))
    (do (println "usage: verify | regenerate") (System/exit 2))))
