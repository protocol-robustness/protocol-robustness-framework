;; Re-sign the adjudicator responsibility consent of each EAS-11 scenario.
;;
;; The EAS-11 consents were copied from EAS-09, so they were bound to another
;; scenario's target root. The restored admission gate rejects such a consent
;; (:verification-binding-mismatch). This script binds each scenario's consent
;; to its own target root and signs it with the local fixture reviewer key
;; (principal/d). Only the :responsibility-consent value is rewritten; the rest
;; of each file is left byte for byte as it was.
;;
;; Run from the repository root:
;;   clojure -M:test scripts/research/resign_eas11_consents.clj
;;
;; Re-running is idempotent: signing and roots are deterministic.
(require '[clojure.edn :as edn]
         '[clojure.pprint :as pp]
         '[clojure.string :as str]
         '[resolver-sim.assurance.subject-decisions :as sd]
         '[resolver-sim.benchmark.signing :as signing]
         '[resolver-sim.contract-model.replay :as replay]
         '[resolver-sim.protocols.research-withdrawal]
         '[resolver-sim.research.challenge-reference :as challenge]
         '[resolver-sim.research.interactions :as interactions])
(import '[resolver_sim.protocols.research_withdrawal ResearchWithdrawalProtocol])

(def dir "examples/researcher-incentive/eas-11")
(def key-path "framework/test/fixtures/signing-keys/test-researcher-signing-key")

(defn target-root
  "The target root the reference derives for `scenario`, captured at the point
   it verifies the consent (the replay itself is expected to reject)."
  [scenario]
  (let [captured (atom nil)]
    (with-redefs-fn
      {#'challenge/verify-responsibility-consent
       (fn [target _] (reset! captured (:target/root target))
         (throw (ex-info "captured" {:error :captured})))}
      #(replay/replay-events (ResearchWithdrawalProtocol.) scenario {:run-id "resign"}))
    (or @captured (throw (ex-info "no target captured" {:scenario (:scenario-id scenario)})))))

(defn new-consent [old target]
  (let [policy (:policy old)
        old-r (:responsibility old)
        responsibility (interactions/build-responsibility
                        {:activity-root target
                         :policy-root (:artifact/root policy)
                         :principal (:responsibility/principal old-r)
                         :role (:responsibility/role old-r)
                         :scope (:responsibility/scope old-r)
                         :obligations (:responsibility/obligations old-r)
                         :valid-from (:responsibility/valid-from old-r)
                         :valid-until (:responsibility/valid-until old-r)
                         :predecessor-root (:responsibility/predecessor-root old-r)})
        as-of (:as-of old)
        subject (interactions/responsibility-subject responsibility)
        verifier (challenge/responsibility-verifier {:target/root target} policy responsibility as-of)
        request (sd/decision policy (sd/initial-state policy) verifier subject :accept)
        signed (sd/sign-decision request (signing/load-private-key! key-path nil))
        history [signed]
        state (sd/reconstruct policy verifier {(:artifact/root subject) subject} history)]
    (assoc old
           :responsibility responsibility
           :history history
           :checkpoint (select-keys state [:history/root :sequence]))))

(defn form-span
  "[start end) of the form that follows `k` in `text`."
  [text k]
  (let [i (str/index-of text k)
        _ (assert i (str "missing " k))
        from (loop [j (+ i (count k))] (if (Character/isWhitespace (.charAt text j)) (recur (inc j)) j))
        rdr (java.io.PushbackReader. (java.io.StringReader. (subs text from)))
        _ (edn/read rdr)
        rest-len (count (slurp rdr))]
    [from (- (count text) rest-len)]))

(defn pretty [form indent]
  (-> (with-out-str (binding [*print-namespace-maps* true] (pp/pprint form)))
      str/trim
      (str/replace "\n" (str "\n" (apply str (repeat indent \space))))))

(doseq [f (sort-by #(.getName %) (.listFiles (java.io.File. dir)))
        :when (and (.endsWith (.getName f) ".edn") (not= "policy-sweep-plan.edn" (.getName f)))]
  (let [text (slurp f)
        scenario (edn/read-string text)
        old (get-in scenario [:protocol-params :responsibility-consent])
        target (target-root scenario)
        consent (new-consent old target)
        [from to] (form-span text ":responsibility-consent")
        out (str (subs text 0 from) (pretty consent 2) (subs text to))]
    (spit f out)
    (println (.getName f) "target" target)))
