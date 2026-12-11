(ns resolver-sim.research.resolution-lifecycle
  "Fail-closed research-resolution intake primitives.

   This module deliberately treats the frozen policy root and required source
   prefixes as verifier inputs. It does not infer an intake universe from the
   researcher task/reward workflow, and it makes no claim about objections
   outside the declared source universe."
  (:require [clojure.string :as str]
            [resolver-sim.benchmark.signing :as signing]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as reference]
            [resolver-sim.research.ratification :as ratification]
            [resolver-sim.research.method-verification :as method-verification]
            [resolver-sim.research.remediation-verification :as remediation]))

(def policy-schema "prf/research-resolution-policy.v1")
(def intake-event-schema "prf/research-challenge-intake-event.v1")
(def completeness-schema "prf/research-challenge-completeness.v1")
(def completeness-source-receipt-fields
  #{:source/id :source/cutoff-sequence :source/cutoff-root :source/replayed-root})
(def completeness-classified-fields
  #{:event/root :event/challenge-root :event/reason-code})
(def completeness-duplicate-fields #{:event/root :event/alias-root})
(def completeness-supersession-fields
  #{:challenge/root :supersedes/challenge-root :event/root})
(def completeness-fields
  #{:schema/version :completeness/policy-root :completeness/target-root
    :completeness/status :completeness/source-receipts
    :completeness/challenge-roots :completeness/rejected-challenge-roots
    :completeness/quarantined-challenge-roots :completeness/duplicate-challenge-roots
    :completeness/supersession-links :completeness/included-event-roots
    :completeness/excluded :completeness/quarantined :completeness/duplicates
    :completeness/universe-limit :completeness/operational-authority?
    :completeness/root})
(def completeness-report-fields
  #{:schema/version :completeness/status :completeness/errors
    :completeness/operational-authority? :report/root})

(def policy-fields
  #{:schema/version :policy/target-root :policy/method-root :policy/intake-sources
    :policy/disposition-authority-root :policy/exception-authority-root
    :policy/ratification-policy-root
    :policy/root})
(def source-fields
  #{:source/id :source/genesis-root :source/cutoff-sequence
    :source/cutoff-root :source/scope-rule :source/keys})
(def key-fields #{:key/id :key/principal-root :key/public-key-content
                  :key/valid-from-sequence :key/revoked-from-sequence})
(def authority-schema "prf/research-resolution-authority.v1")
(def authority-fields #{:schema/version :authority/disposition-signers :authority/root})
(def authority-signer-fields
  #{:authority/principal-root :authority/key-id :authority/role
    :authority/allowed-dispositions :authority/challenge-roots
    :authority/public-key-content :authority/valid-from-sequence
    :authority/revoked-from-sequence})
(def event-fields
  #{:schema/version :event/source-id :event/sequence :event/previous-root
    :event/target-root :event/classification :event/challenge-root
    :event/supersedes-challenge-root
    :event/alias-root :event/reason-code :event/key-id :event/root
    :event/signature})
(def classifications #{:included :excluded :quarantined :duplicate})

(defn- sha256? [value]
  (reference/valid-sha256-ref? value))

(defn- exact-fields? [value fields]
  (and (map? value) (= fields (set (keys value)))))

(defn policy-root [policy]
  (reference/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_RESOLUTION_POLICY_V1"
                          (dissoc policy :policy/root))))

(defn- policy-errors [policy]
  (let [sources (:policy/intake-sources policy)
        source-ids (mapv :source/id sources)]
    (cond-> []
      (not (exact-fields? policy policy-fields))
      (conj :invalid-policy-fields)
      (not= policy-schema (:schema/version policy))
      (conj :unsupported-policy-schema)
      (not (sha256? (:policy/target-root policy)))
      (conj :invalid-policy-target-root)
      (not (sha256? (:policy/method-root policy)))
      (conj :invalid-policy-method-root)
      (not (sha256? (:policy/disposition-authority-root policy)))
      (conj :invalid-disposition-authority-root)
      (not (sha256? (:policy/exception-authority-root policy)))
      (conj :invalid-exception-authority-root)
      (not (sha256? (:policy/ratification-policy-root policy)))
      (conj :invalid-ratification-policy-root)
      (not (and (vector? sources) (seq sources)))
      (conj :empty-or-invalid-required-source-universe)
      (and (vector? sources)
           (not= source-ids (vec (sort source-ids))))
      (conj :noncanonical-source-order)
      (and (vector? sources) (not= (count source-ids) (count (set source-ids))))
      (conj :duplicate-source-id)
      (and (vector? sources)
           (some (fn [source]
                   (or (not (exact-fields? source source-fields))
                       (not (and (string? (:source/id source))
                                 (not (str/blank? (:source/id source)))))
                       (not (sha256? (:source/genesis-root source)))
                       (not (sha256? (:source/cutoff-root source)))
                       (not (and (integer? (:source/cutoff-sequence source))
                                 (<= 0 (:source/cutoff-sequence source))))
                       (not= :exact-target-root (:source/scope-rule source))
                       (not (and (vector? (:source/keys source))
                                 (seq (:source/keys source))))
                       (and (vector? (:source/keys source))
                            (not= (mapv :key/id (:source/keys source))
                                  (vec (sort (map :key/id (:source/keys source))))))
                       (and (vector? (:source/keys source))
                            (not= (count (:source/keys source))
                                  (count (set (map :key/id (:source/keys source))))))
                       (some (fn [key]
                               (or (not (exact-fields? key key-fields))
                                   (not (and (string? (:key/id key))
                                             (not (str/blank? (:key/id key)))))
                                   (not (sha256? (:key/principal-root key)))
                                   (not (and (string? (:key/public-key-content key))
                                             (not (str/blank? (:key/public-key-content key)))))
                                   (not (and (integer? (:key/valid-from-sequence key))
                                             (<= 0 (:key/valid-from-sequence key))))
                                   (not (or (nil? (:key/revoked-from-sequence key))
                                            (and (integer? (:key/revoked-from-sequence key))
                                                 (<= (:key/valid-from-sequence key)
                                                     (:key/revoked-from-sequence key)))))))
                             (:source/keys source))
                       (and (zero? (:source/cutoff-sequence source))
                            (not= (:source/genesis-root source)
                                  (:source/cutoff-root source)))))
                 sources))
      (conj :invalid-source-policy)
      (and (:policy/root policy)
           (not (try (= (:policy/root policy) (policy-root policy))
                     (catch Exception _ false))))
      (conj :policy-root-mismatch))))

(defn validate-policy [policy]
  (try
    (let [errors (policy-errors policy)]
      {:valid? (empty? errors) :errors errors})
    (catch Exception _
      {:valid? false :errors [:malformed-policy]})))

(defn build-policy
  "Build a strict policy. Every listed source is required. The only V1 scope
   predicate is exact target-root equality; unsupported source semantics fail
   closed rather than silently widening the declared universe."
  [{:keys [target-root method-root intake-sources disposition-authority-root
           exception-authority-root ratification-policy-root]}]
  (let [base {:schema/version policy-schema
              :policy/target-root target-root
              :policy/method-root method-root
              :policy/disposition-authority-root disposition-authority-root
              :policy/exception-authority-root exception-authority-root
              :policy/ratification-policy-root ratification-policy-root
              :policy/root nil
              :policy/intake-sources
              (->> intake-sources
                   (map (fn [source]
                          (update source :source/keys
                                  #(vec (sort-by :key/id %)))))
                   (sort-by :source/id)
                   vec)}
        base-validation (validate-policy base)
        _ (when-not (:valid? base-validation)
            (throw (ex-info "Research resolution policy is invalid" base-validation)))
        policy (assoc base :policy/root (policy-root base))
        validation (validate-policy policy)]
    (when-not (:valid? validation)
      (throw (ex-info "Research resolution policy is invalid" validation)))
    policy))

(defn intake-event-root [event]
  (reference/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_CHALLENGE_INTAKE_EVENT_V1"
                          (dissoc event :event/root :event/signature))))

(defn sign-intake-event
  "Create one signed source event. Signatures establish control of a key only;
   policy membership and source/case scope are checked during replay."
  [{:keys [source-id sequence previous-root target-root classification
           challenge-root supersedes-challenge-root alias-root reason-code
           key-id private-key-path]}]
  (let [body {:schema/version intake-event-schema
              :event/source-id source-id
              :event/sequence sequence
              :event/previous-root previous-root
              :event/target-root target-root
              :event/classification classification
              :event/challenge-root challenge-root
              :event/supersedes-challenge-root supersedes-challenge-root
              :event/alias-root alias-root
              :event/reason-code reason-code
              :event/key-id key-id}
        root (intake-event-root body)
        signature (signing/sign-hash (subs root 7) private-key-path nil)]
    (assoc body :event/root root :event/signature signature)))

(defn- event-errors [event source previous-root sequence target-root]
  (let [classification (:event/classification event)
        same-target? (= target-root (:event/target-root event))
        challenge? (sha256? (:event/challenge-root event))
        alias? (sha256? (:event/alias-root event))
        reason? (and (keyword? (:event/reason-code event))
                     (some? (namespace (:event/reason-code event))))]
    (cond-> []
      (not (exact-fields? event event-fields)) (conj :invalid-event-fields)
      (not= intake-event-schema (:schema/version event)) (conj :unsupported-event-schema)
      (not= (:source/id source) (:event/source-id event)) (conj :foreign-source)
      (not= sequence (:event/sequence event)) (conj :sequence-gap-or-reordering)
      (not= previous-root (:event/previous-root event)) (conj :predecessor-mismatch)
      (not (sha256? (:event/target-root event))) (conj :invalid-target-root)
      (not (contains? classifications classification)) (conj :invalid-classification)
      (not (string? (:event/key-id event))) (conj :invalid-key-id)
      (not (try (= (:event/root event) (intake-event-root event))
                (catch Exception _ false))) (conj :event-root-mismatch)
      (not (string? (:event/signature event))) (conj :missing-signature)
      (and same-target?
           (contains? #{:included :excluded :quarantined :duplicate} classification)
           (not challenge?))
      (conj :missing-challenge-root)
      (not (or (nil? (:event/supersedes-challenge-root event))
               (sha256? (:event/supersedes-challenge-root event))))
      (conj :invalid-supersession-reference)
      (and (some? (:event/supersedes-challenge-root event))
           (not= :included classification))
      (conj :supersession-requires-included-challenge)
      (and (= (:event/challenge-root event) (:event/supersedes-challenge-root event))
           (some? (:event/supersedes-challenge-root event)))
      (conj :self-supersession)
      (and (= :duplicate classification) (not alias?)) (conj :missing-duplicate-alias)
      (and (not= :duplicate classification) (some? (:event/alias-root event)))
      (conj :unexpected-alias-root)
      (and (contains? #{:excluded :quarantined} classification) (not reason?))
      (conj :missing-exclusion-reason)
      (and (not same-target?) (contains? #{:included :duplicate} classification))
      (conj :out-of-scope-entry-not-excluded)
      (and (= :included classification) (some? (:event/reason-code event)))
      (conj :unexpected-included-reason)
      (and (= :included classification) (some? (:event/alias-root event)))
      (conj :included-entry-has-alias))))

(defn intake-link-root [source-id sequence previous-root event-root]
  (reference/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_CHALLENGE_INTAKE_LINK_V1"
                          {:source/id source-id
                           :source/sequence sequence
                           :source/previous-root previous-root
                           :source/event-root event-root})))

(defn- key-active-at-sequence? [key valid-from revoked-from sequence]
  (and key
       (integer? sequence)
       (<= valid-from sequence)
       (or (nil? revoked-from) (< sequence revoked-from))))

(defn- verify-event-signature [event source sequence]
  (let [key (some #(when (= (:key/id %) (:event/key-id event)) %) (:source/keys source))]
    (and (key-active-at-sequence? key (:key/valid-from-sequence key)
                                  (:key/revoked-from-sequence key) sequence)
         (try
           (signing/verify-signature-with-public-key-content
            (subs (:event/root event) 7) (:event/signature event)
            (:key/public-key-content key))
           (catch Exception _ false)))))

(defn- source-events [source history target-root]
  (let [events (get history (:source/id source))
        events (when (vector? events) events)
        count-errors (when-not (= (:source/cutoff-sequence source) (count events))
                       [:cutoff-count-mismatch])
        initial {:errors (vec count-errors)
                 :head (:source/genesis-root source)
                 :entries []}
        result (reduce
                (fn [{:keys [errors head entries]} [index event]]
                  (let [sequence (inc index)
                        entry-errors (event-errors event source head sequence target-root)
                        signature-valid? (and (empty? entry-errors)
                                              (verify-event-signature event source sequence))
                        next-errors (cond-> (into errors entry-errors)
                                      (and (empty? entry-errors) (not signature-valid?))
                                      (conj :unauthorized-or-invalid-signature))
                        next-head (if signature-valid?
                                    (intake-link-root (:source/id source) sequence head (:event/root event))
                                    head)]
                    {:errors next-errors
                     :head next-head
                     :entries (conj entries event)}))
                initial
                (map-indexed vector (or events [])))
        errors (cond-> (:errors result)
                 (and events (not= (:source/cutoff-root source) (:head result)))
                 (conj :cutoff-root-mismatch)
                 (nil? events) (conj :missing-required-source-history))]
    {:source/id (:source/id source)
     :source/cutoff-sequence (:source/cutoff-sequence source)
     :source/cutoff-root (:source/cutoff-root source)
     :source/replayed-root (:head result)
     :errors (vec (distinct errors))
     :entries (:entries result)}))

(defn- report-root [report]
  (reference/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_CHALLENGE_COMPLETENESS_REPORT_V1"
                          (dissoc report :report/root))))

(defn- supersession-cycle? [links]
  (let [next-by-prior (into {} (map (juxt :supersedes/challenge-root :challenge/root) links))]
    (boolean
     (some (fn [start]
             (loop [node start seen #{}]
               (cond
                 (nil? node) false
                 (contains? seen node) true
                 :else (recur (get next-by-prior node) (conj seen node)))))
           (keys next-by-prior)))))

(defn- verify-challenge-completeness*
  "Reconstruct and verify every required source prefix against the independently
   supplied policy root. A failure returns a rooted not-established report and
   never a :completeness/root suitable for disposition or closure binding."
  [{:keys [policy trusted-policy-root histories]}]
  (let [pvalidation (validate-policy policy)
        policy-trusted? (and (:valid? pvalidation)
                             (= trusted-policy-root (:policy/root policy)))
        source-ids (set (map :source/id (:policy/intake-sources policy)))
        history-ids (if (map? histories) (set (keys histories)) #{})
        extra-history? (not (every? source-ids history-ids))
        source-replays (if policy-trusted?
                         (mapv #(source-events % histories (:policy/target-root policy))
                               (:policy/intake-sources policy))
                         [])
        errors (vec (concat
                     (when-not (:valid? pvalidation) (:errors pvalidation))
                     (when (and (:valid? pvalidation) (not policy-trusted?))
                       [:untrusted-policy-root])
                     (when-not (map? histories) [:invalid-source-history-map])
                     (when extra-history? [:undeclared-source-history])
                     (mapcat (fn [replay]
                               (map #(keyword (str (name (:source/id replay)) "-" (name %)))
                                    (:errors replay)))
                             source-replays)))
        complete? (empty? errors)]
    (if-not complete?
      (let [report {:schema/version completeness-schema
                    :completeness/status :not-established
                    :completeness/errors errors
                    :completeness/operational-authority? false}
            report (assoc report :report/root (report-root report))]
        {:valid? false :errors errors :report report})
      (let [events (mapcat :entries source-replays)
            included (filter #(= :included (:event/classification %)) events)
            duplicates (filter #(= :duplicate (:event/classification %)) events)
            included-roots (map :event/challenge-root included)
            duplicate-errors
            (vec (concat
                  (when-not (= (count included-roots) (count (set included-roots)))
                    [:duplicate-included-challenge])
                  (for [event duplicates
                        :when (not (contains? (set included-roots) (:event/alias-root event)))]
                    :duplicate-alias-not-included)))
            supersession-links
            (->> included
                 (filter :event/supersedes-challenge-root)
                 (map #(hash-map :challenge/root (:event/challenge-root %)
                                 :supersedes/challenge-root (:event/supersedes-challenge-root %)
                                 :event/root (:event/root %)))
                 (sort-by (juxt :supersedes/challenge-root :challenge/root))
                 vec)
            included-root-set (set included-roots)
            included-event-by-challenge
            (into {} (map (juxt :event/challenge-root identity) included))
            included-event-by-root
            (into {} (map (juxt :event/root identity) included))
            supersession-errors
            (vec (concat
                  (for [link supersession-links
                        :when (not (contains? included-root-set
                                              (:supersedes/challenge-root link)))]
                    :supersession-predecessor-not-included)
                  (for [link supersession-links
                        :let [predecessor (get included-event-by-challenge
                                               (:supersedes/challenge-root link))
                              successor (get included-event-by-root (:event/root link))]
                        :when (and predecessor successor
                                   (not (and (= (:event/source-id predecessor)
                                                (:event/source-id successor))
                                             (< (:event/sequence predecessor)
                                                (:event/sequence successor)))))]
                    :supersession-predecessor-not-prior)
                  (when-not (= (count supersession-links)
                               (count (set (map :supersedes/challenge-root supersession-links))))
                    [:supersession-fork])
                  (when-not (= (count supersession-links)
                               (count (set (map :challenge/root supersession-links))))
                    [:supersession-merge])
                  (when (supersession-cycle? supersession-links)
                    [:supersession-cycle])))
            duplicate-errors (into duplicate-errors supersession-errors)
            source-receipts (mapv #(dissoc % :entries :errors) source-replays)]
        (if (seq duplicate-errors)
          (let [report {:schema/version completeness-schema
                        :completeness/status :not-established
                        :completeness/errors duplicate-errors
                        :completeness/operational-authority? false}
                report (assoc report :report/root (report-root report))]
            {:valid? false :errors duplicate-errors :report report})
          (let [base {:schema/version completeness-schema
                      :completeness/policy-root (:policy/root policy)
                      :completeness/target-root (:policy/target-root policy)
                      :completeness/status :complete-within-declared-universe
                      :completeness/source-receipts source-receipts
                      :completeness/challenge-roots (vec (sort (set included-roots)))
                      :completeness/rejected-challenge-roots
                      (->> events (filter #(= :excluded (:event/classification %)))
                           (keep :event/challenge-root) distinct sort vec)
                      :completeness/quarantined-challenge-roots
                      (->> events (filter #(= :quarantined (:event/classification %)))
                           (keep :event/challenge-root) distinct sort vec)
                      :completeness/duplicate-challenge-roots
                      (->> duplicates (keep :event/challenge-root) distinct sort vec)
                      :completeness/supersession-links supersession-links
                      :completeness/included-event-roots
                      (vec (sort (map :event/root included)))
                      :completeness/excluded
                      (->> events (filter #(= :excluded (:event/classification %)))
                           (map #(select-keys % [:event/root :event/challenge-root
                                                 :event/reason-code]))
                           (sort-by :event/root) vec)
                      :completeness/quarantined
                      (->> events (filter #(= :quarantined (:event/classification %)))
                           (map #(select-keys % [:event/root :event/challenge-root
                                                 :event/reason-code]))
                           (sort-by :event/root) vec)
                      :completeness/duplicates
                      (->> duplicates
                           (map #(select-keys % [:event/root :event/alias-root]))
                           (sort-by :event/root) vec)
                      :completeness/universe-limit
                      "Only the required source prefixes committed by the frozen policy are covered; this does not establish universal absence of objections."
                      :completeness/operational-authority? false}
                artifact (assoc base :completeness/root
                                (reference/sha256-ref
                                 (canonical/domain-hash
                                  "PRF_RESEARCH_CHALLENGE_COMPLETENESS_V1" base)))]
            {:valid? true :errors [] :artifact artifact}))))))

(defn verify-challenge-completeness
  "Fail closed on malformed input values as well as domain validation errors."
  [inputs]
  (try
    (verify-challenge-completeness* inputs)
    (catch Exception _
      (let [report {:schema/version completeness-schema
                    :completeness/status :not-established
                    :completeness/errors [:malformed-completeness-input]
                    :completeness/operational-authority? false}
            report (assoc report :report/root (report-root report))]
        {:valid? false :errors [:malformed-completeness-input] :report report}))))

(defn validate-challenge-completeness
  "Re-run verification from trusted policy/history inputs and compare the full
   artifact. Persisted status or roots are not accepted as verification."
  [persisted inputs]
  (let [verification (verify-challenge-completeness inputs)]
    (if-not (:valid? verification)
      {:valid? false :errors (:errors verification)}
      {:valid? (= persisted (:artifact verification))
       :errors (if (= persisted (:artifact verification))
                 []
                 [:completeness-artifact-mismatch])})))

(defn authority-set-root [authority-set]
  (reference/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_RESOLUTION_AUTHORITY_V1"
                          (dissoc authority-set :authority/root))))

(defn- signer-disposition-statuses [signer]
  (:authority/allowed-dispositions signer))

(defn- disposition-authority-errors [signer]
  (let [statuses (signer-disposition-statuses signer)
        challenge-roots (:authority/challenge-roots signer)]
    (cond-> []
      (not (exact-fields? signer authority-signer-fields)) (conj :invalid-authority-fields)
      (not (sha256? (:authority/principal-root signer))) (conj :invalid-principal-root)
      (not (and (string? (:authority/key-id signer))
                (not (str/blank? (:authority/key-id signer))))) (conj :invalid-key-id)
      (not (contains? #{:disposition-reviewer :claimant} (:authority/role signer)))
      (conj :invalid-authority-role)
      (not (and (vector? statuses) (seq statuses)
                (= statuses (vec (sort (set statuses))))
                (every? #{:upheld :partially-upheld :dismissed :inconclusive
                          :withdrawn :superseded :duplicate} statuses)))
      (conj :invalid-allowed-dispositions)
      (not (and (vector? challenge-roots)
                (= challenge-roots (vec (sort (set challenge-roots))))
                (every? sha256? challenge-roots)))
      (conj :invalid-challenge-scope)
      (and (= :claimant (:authority/role signer)) (empty? challenge-roots))
      (conj :claimant-scope-required)
      (not (and (string? (:authority/public-key-content signer))
                (not (str/blank? (:authority/public-key-content signer)))))
      (conj :missing-public-key-content)
      (not (and (integer? (:authority/valid-from-sequence signer))
                (<= 0 (:authority/valid-from-sequence signer))))
      (conj :invalid-authority-key-valid-from-sequence)
      (not (or (nil? (:authority/revoked-from-sequence signer))
               (and (integer? (:authority/revoked-from-sequence signer))
                    (<= (:authority/valid-from-sequence signer)
                        (:authority/revoked-from-sequence signer)))))
      (conj :invalid-authority-key-revoked-from-sequence))))

(defn- validate-authority-set* [authority-set]
  (let [signers (:authority/disposition-signers authority-set)
        signer-keys (mapv (juxt :authority/principal-root :authority/key-id) signers)
        errors (cond-> []
                 (not (exact-fields? authority-set authority-fields))
                 (conj :invalid-authority-fields)
                 (not= authority-schema (:schema/version authority-set))
                 (conj :unsupported-authority-schema)
                 (not (and (vector? signers) (seq signers)))
                 (conj :empty-or-invalid-disposition-authorities)
                 (and (vector? signers)
                      (not= signer-keys (vec (sort signer-keys))))
                 (conj :noncanonical-authority-order)
                 (and (vector? signers)
                      (not= (count signer-keys) (count (set signer-keys))))
                 (conj :duplicate-authority-key)
                 (and (vector? signers) (some #(seq (disposition-authority-errors %)) signers))
                 (conj :invalid-disposition-authority)
                 (and (:authority/root authority-set)
                      (not (try (= (:authority/root authority-set)
                                   (authority-set-root authority-set))
                                (catch Exception _ false))))
                 (conj :authority-root-mismatch))]
    {:valid? (empty? errors) :errors errors}))

(defn validate-authority-set [authority-set]
  (try
    (validate-authority-set* authority-set)
    (catch Exception _
      {:valid? false :errors [:malformed-authority-set]})))

(defn build-authority-set
  "Build the separately rooted signer configuration referenced by policy. A
   claimant entry is challenge-scoped; reviewers cannot withdraw a claimant's
   objection by marking it withdrawn."
  [signers]
  (let [base {:schema/version authority-schema
              :authority/disposition-signers
              (->> signers
                   (map #(-> %
                             (update :authority/allowed-dispositions
                                     (fn [values] (vec (sort (set values)))))
                             (update :authority/challenge-roots
                                     (fn [values] (vec (sort (set values)))))))
                   (sort-by (juxt :authority/principal-root :authority/key-id))
                   vec)
              :authority/root nil}
        validation (validate-authority-set base)]
    (when-not (:valid? validation)
      (throw (ex-info "Research resolution authority set is invalid" validation)))
    (assoc base :authority/root (authority-set-root base))))

(def disposition-schema "prf/research-challenge-disposition.v1")
(def disposition-manifest-schema "prf/research-challenge-disposition-manifest.v1")
(def disposition-verification-schema
  "prf/research-challenge-disposition-verification.v1")
(def disposition-statuses
  #{:upheld :partially-upheld :dismissed :inconclusive :withdrawn :superseded :duplicate})
(def disposition-fields
  #{:schema/version :disposition/policy-root :disposition/authority-root
    :disposition/target-root :disposition/completeness-root
    :disposition/challenge-root :disposition/status :disposition/reason-code
    :disposition/sequence
    :disposition/explanation-root :disposition/evidence-roots
    :disposition/accepted-scope-root :disposition/residual-scope-root
    :disposition/authority-role :disposition/principal-root :disposition/key-id
    :disposition/predecessor-root :disposition/superseded-by-challenge-root
    :disposition/duplicate-of-challenge-root :disposition/root :disposition/signature})
(def disposition-manifest-fields
  #{:schema/version :manifest/policy-root :manifest/authority-root :manifest/target-root
    :manifest/completeness-root :manifest/cutoff-label :manifest/cutoff-sequence
    :manifest/disposition-roots :manifest/authority-principal-root
    :manifest/key-id :manifest/root :manifest/signature})
(def disposition-verification-fields
  #{:schema/version :verification/policy-root :verification/authority-root
    :verification/completeness-root :verification/manifest-root
    :verification/disposition-roots :verification/effective-dispositions
    :verification/operational-authority?})

(defn disposition-root [disposition]
  (reference/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_CHALLENGE_DISPOSITION_V1"
                          (dissoc disposition :disposition/root :disposition/signature))))

(defn sign-disposition
  "Sign one immutable disposition version. Supersession is a new record linked
   through :disposition/predecessor-root; it never edits the prior record."
  [{:keys [policy-root authority-root target-root completeness-root challenge-root status reason-code sequence
           accepted-scope-root residual-scope-root
           explanation-root evidence-roots authority-role principal-root key-id
           predecessor-root superseded-by-challenge-root duplicate-of-challenge-root
           private-key-path]}]
  (let [body {:schema/version disposition-schema
              :disposition/policy-root policy-root
              :disposition/authority-root authority-root
              :disposition/target-root target-root
              :disposition/completeness-root completeness-root
              :disposition/challenge-root challenge-root
              :disposition/status status
              :disposition/sequence sequence
              :disposition/reason-code reason-code
              :disposition/explanation-root explanation-root
              :disposition/evidence-roots (vec (sort (set evidence-roots)))
              :disposition/accepted-scope-root accepted-scope-root
              :disposition/residual-scope-root residual-scope-root
              :disposition/authority-role authority-role
              :disposition/principal-root principal-root
              :disposition/key-id key-id
              :disposition/predecessor-root predecessor-root
              :disposition/superseded-by-challenge-root superseded-by-challenge-root
              :disposition/duplicate-of-challenge-root duplicate-of-challenge-root}
        root (disposition-root body)
        signature (signing/sign-hash (subs root 7) private-key-path nil)]
    (assoc body :disposition/root root :disposition/signature signature)))

(defn disposition-manifest-root [manifest]
  (reference/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_CHALLENGE_DISPOSITION_MANIFEST_V1"
                          (dissoc manifest :manifest/root :manifest/signature))))

(defn sign-disposition-manifest
  "Sign the exact disposition history set for one completeness root and named
   cutoff. Verification still checks full challenge coverage and every lineage."
  [{:keys [policy-root authority-root target-root completeness-root cutoff-label cutoff-sequence
           disposition-roots principal-root key-id private-key-path]}]
  (let [body {:schema/version disposition-manifest-schema
              :manifest/policy-root policy-root
              :manifest/authority-root authority-root
              :manifest/target-root target-root
              :manifest/completeness-root completeness-root
              :manifest/cutoff-label cutoff-label
              :manifest/cutoff-sequence (or cutoff-sequence (count disposition-roots))
              :manifest/disposition-roots (vec disposition-roots)
              :manifest/authority-principal-root principal-root
              :manifest/key-id key-id}
        root (disposition-manifest-root body)
        signature (signing/sign-hash (subs root 7) private-key-path nil)]
    (assoc body :manifest/root root :manifest/signature signature)))

(defn- authority-signer [authority-set principal-root key-id role]
  (some #(when (and (= principal-root (:authority/principal-root %))
                    (= key-id (:authority/key-id %))
                    (= role (:authority/role %)))
           %)
        (:authority/disposition-signers authority-set)))

(defn- valid-signature? [root signature public-key-content]
  (try
    (and (sha256? root)
         (string? signature)
         (signing/verify-signature-with-public-key-content
          (subs root 7) signature public-key-content))
    (catch Exception _ false)))

(defn- disposition-errors [policy completeness authority-set disposition]
  (let [status (:disposition/status disposition)
        role (:disposition/authority-role disposition)
        signer (authority-signer authority-set
                                 (:disposition/principal-root disposition)
                                 (:disposition/key-id disposition) role)
        challenge-roots (set (:completeness/challenge-roots completeness))
        evidence-roots (:disposition/evidence-roots disposition)
        reason? (and (keyword? (:disposition/reason-code disposition))
                     (some? (namespace (:disposition/reason-code disposition))))
        evidence-required? (contains? #{:upheld :partially-upheld :dismissed :inconclusive
                                        :superseded :duplicate}
                                      status)]
    (cond-> []
      (not (exact-fields? disposition disposition-fields)) (conj :invalid-disposition-fields)
      (not= disposition-schema (:schema/version disposition)) (conj :unsupported-disposition-schema)
      (not= (:policy/root policy) (:disposition/policy-root disposition))
      (conj :disposition-policy-mismatch)
      (not= (:policy/disposition-authority-root policy)
            (:disposition/authority-root disposition))
      (conj :disposition-authority-root-mismatch)
      (not= (:policy/target-root policy) (:disposition/target-root disposition))
      (conj :disposition-target-mismatch)
      (not= (:completeness/root completeness) (:disposition/completeness-root disposition))
      (conj :disposition-completeness-mismatch)
      (not (and (integer? (:disposition/sequence disposition))
                (pos? (:disposition/sequence disposition))))
      (conj :invalid-disposition-sequence)
      (not (contains? challenge-roots (:disposition/challenge-root disposition)))
      (conj :unknown-disposition-challenge)
      (not (contains? disposition-statuses status)) (conj :invalid-disposition-status)
      (not reason?) (conj :missing-disposition-reason)
      (not (sha256? (:disposition/explanation-root disposition)))
      (conj :invalid-explanation-root)
      (not (and (vector? evidence-roots)
                (= evidence-roots (vec (sort (set evidence-roots))))
                (every? sha256? evidence-roots)))
      (conj :invalid-disposition-evidence-roots)
      (and evidence-required? (empty? evidence-roots)) (conj :missing-disposition-evidence)
      (and (= :partially-upheld status)
           (not (and (sha256? (:disposition/accepted-scope-root disposition))
                     (sha256? (:disposition/residual-scope-root disposition)))))
      (conj :partial-disposition-scope-required)
      (and (not= :partially-upheld status)
           (or (some? (:disposition/accepted-scope-root disposition))
               (some? (:disposition/residual-scope-root disposition))))
      (conj :unexpected-partial-disposition-scope)
      (not (or (nil? (:disposition/predecessor-root disposition))
               (sha256? (:disposition/predecessor-root disposition))))
      (conj :invalid-disposition-predecessor)
      (not signer) (conj :unauthorized-disposition-signer)
      (and signer (not (contains? (set (:authority/allowed-dispositions signer)) status)))
      (conj :disposition-not-permitted-for-signer)
      (and signer
           (not (key-active-at-sequence? signer
                                         (:authority/valid-from-sequence signer)
                                         (:authority/revoked-from-sequence signer)
                                         (:disposition/sequence disposition))))
      (conj :disposition-key-inactive-at-sequence)
      (and (= :withdrawn status)
           (not (and (= :claimant role)
                     (some #{(:disposition/challenge-root disposition)}
                           (:authority/challenge-roots signer)))))
      (conj :withdrawal-not-authorized-by-challenger)
      (and (not= :withdrawn status) (= :claimant role))
      (conj :claimant-cannot-issue-review-disposition)
      (and (= :superseded status)
           (not (and (sha256? (:disposition/superseded-by-challenge-root disposition))
                     (contains? challenge-roots (:disposition/superseded-by-challenge-root disposition))
                     (not= (:disposition/challenge-root disposition)
                           (:disposition/superseded-by-challenge-root disposition)))))
      (conj :invalid-supersession-target)
      (and (not= :superseded status)
           (some? (:disposition/superseded-by-challenge-root disposition)))
      (conj :unexpected-supersession-target)
      (and (= :duplicate status)
           (not (and (sha256? (:disposition/duplicate-of-challenge-root disposition))
                     (contains? challenge-roots (:disposition/duplicate-of-challenge-root disposition))
                     (not= (:disposition/challenge-root disposition)
                           (:disposition/duplicate-of-challenge-root disposition)))))
      (conj :invalid-duplicate-target)
      (and (not= :duplicate status)
           (some? (:disposition/duplicate-of-challenge-root disposition)))
      (conj :unexpected-duplicate-target)
      (not (try (= (:disposition/root disposition) (disposition-root disposition))
                (catch Exception _ false)))
      (conj :disposition-root-mismatch)
      (not (valid-signature? (:disposition/root disposition)
                             (:disposition/signature disposition)
                             (:authority/public-key-content signer)))
      (conj :invalid-disposition-signature))))

(defn- manifest-errors [policy completeness authority-set manifest]
  (let [signer (authority-signer authority-set
                                 (:manifest/authority-principal-root manifest)
                                 (:manifest/key-id manifest)
                                 :disposition-reviewer)]
    (cond-> []
      (not (exact-fields? manifest disposition-manifest-fields)) (conj :invalid-disposition-manifest-fields)
      (not= disposition-manifest-schema (:schema/version manifest)) (conj :unsupported-disposition-manifest-schema)
      (not= (:policy/root policy) (:manifest/policy-root manifest)) (conj :manifest-policy-mismatch)
      (not= (:policy/disposition-authority-root policy) (:manifest/authority-root manifest))
      (conj :manifest-authority-root-mismatch)
      (not= (:policy/target-root policy) (:manifest/target-root manifest)) (conj :manifest-target-mismatch)
      (not= (:completeness/root completeness) (:manifest/completeness-root manifest))
      (conj :manifest-completeness-mismatch)
      (not (and (string? (:manifest/cutoff-label manifest))
                (not (str/blank? (:manifest/cutoff-label manifest)))))
      (conj :missing-disposition-cutoff-label)
      (not (and (integer? (:manifest/cutoff-sequence manifest))
                (<= 0 (:manifest/cutoff-sequence manifest))))
      (conj :invalid-disposition-cutoff-sequence)
      (not (and (vector? (:manifest/disposition-roots manifest))
                (= (count (:manifest/disposition-roots manifest))
                   (count (set (:manifest/disposition-roots manifest))))
                (every? sha256? (:manifest/disposition-roots manifest))))
      (conj :invalid-disposition-root-list)
      (not signer) (conj :unauthorized-manifest-signer)
      (and signer
           (not (key-active-at-sequence? signer
                                         (:authority/valid-from-sequence signer)
                                         (:authority/revoked-from-sequence signer)
                                         (:manifest/cutoff-sequence manifest))))
      (conj :manifest-key-inactive-at-cutoff)
      (not (try (= (:manifest/root manifest) (disposition-manifest-root manifest))
                (catch Exception _ false)))
      (conj :disposition-manifest-root-mismatch)
      (not (valid-signature? (:manifest/root manifest) (:manifest/signature manifest)
                             (:authority/public-key-content signer)))
      (conj :invalid-disposition-manifest-signature))))

(defn- valid-disposition-lineage? [records]
  (let [by-root (into {} (map (juxt :disposition/root identity) records))
        roots (set (keys by-root))
        predecessors (map :disposition/predecessor-root records)
        starts (filter #(nil? (:disposition/predecessor-root %)) records)
        children (group-by :disposition/predecessor-root
                           (remove #(nil? (:disposition/predecessor-root %)) records))
        broken? (some #(and (some? %) (not (contains? roots %))) predecessors)
        fork? (some #(> (count %) 1) (vals children))]
    (and (= 1 (count starts))
         (not broken?)
         (not fork?)
         (loop [record (first starts) seen #{}]
           (if (contains? seen (:disposition/root record))
             false
             (let [seen (conj seen (:disposition/root record))
                   next-record (first (get children (:disposition/root record)))]
               (if next-record
                 (recur next-record seen)
                 (= seen roots))))))))

(defn- verify-disposition-set*
  "Verify the signed disposition snapshot against every canonical challenge.
   The manifest cannot hide an objection because terminal dispositions must
   cover exactly the independently reconstructed completeness challenge roots."
  [{:keys [policy trusted-policy-root completeness completeness-inputs
           authority-set trusted-authority-root dispositions manifest
           trusted-manifest-root]}]
  (let [completeness-result (validate-challenge-completeness completeness completeness-inputs)
        authority-validation (validate-authority-set authority-set)
        trusted-policy? (and (= trusted-policy-root (:policy/root policy))
                             (= (:policy/disposition-authority-root policy) trusted-authority-root)
                             (= trusted-authority-root (:authority/root authority-set)))
        pre-errors (vec (concat (:errors completeness-result)
                                (:errors authority-validation)
                                (when-not trusted-policy? [:untrusted-policy-or-authority-root])))
        manifest-es (when (empty? pre-errors)
                      (manifest-errors policy completeness authority-set manifest))
        ds (when (vector? dispositions) dispositions)
        trust-errors (when (and (empty? pre-errors) (empty? manifest-es)
                                (not= trusted-manifest-root (:manifest/root manifest)))
                       [:untrusted-disposition-manifest-root])
        disposition-es
        (when (and (empty? pre-errors) (empty? manifest-es) (empty? trust-errors))
          (if ds
            (mapcat #(disposition-errors policy completeness authority-set %) ds)
            [:invalid-disposition-vector]))
        roots (when ds (mapv :disposition/root ds))
        terminal-by-challenge
        (when (and ds (empty? pre-errors) (empty? manifest-es)
                   (empty? trust-errors) (empty? disposition-es))
          (into {}
                (for [[challenge records] (group-by :disposition/challenge-root ds)
                      :let [children (set (keep :disposition/predecessor-root records))
                            terminal (remove #(contains? children (:disposition/root %)) records)]]
                  [challenge (first terminal)])))
        supersession-by-challenge
        (into {} (map (juxt :supersedes/challenge-root :challenge/root)
                      (:completeness/supersession-links completeness)))
        lineage-errors
        (when (and ds (empty? pre-errors) (empty? manifest-es)
                   (empty? trust-errors) (empty? disposition-es))
          (vec (concat
                (when-not (= (count roots) (count (set roots))) [:duplicate-disposition-root])
                (when-not (= (set roots) (set (:manifest/disposition-roots manifest)))
                  [:manifest-disposition-set-mismatch])
                (when-not (= (:manifest/cutoff-sequence manifest) (count ds))
                  [:disposition-cutoff-sequence-mismatch])
                (when-not (= (vec (range 1 (inc (count ds))))
                             (vec (sort (map :disposition/sequence ds))))
                  [:disposition-sequence-gap-or-duplicate])
                (when-not (= (mapv :disposition/root (sort-by :disposition/sequence ds))
                             (:manifest/disposition-roots manifest))
                  [:manifest-disposition-order-mismatch])
                (for [[_ records] (group-by :disposition/challenge-root ds)
                      :when (not (valid-disposition-lineage? records))]
                  :invalid-disposition-successor-lineage)
                (for [[_ records] (group-by :disposition/challenge-root ds)
                      :let [by-root (into {} (map (juxt :disposition/root identity) records))]
                      record records
                      :let [predecessor (get by-root (:disposition/predecessor-root record))]
                      :when (and predecessor
                                 (>= (:disposition/sequence predecessor)
                                     (:disposition/sequence record)))]
                  :nonmonotonic-disposition-successor-sequence)
                (when-not (= (set (keys terminal-by-challenge))
                             (set (:completeness/challenge-roots completeness)))
                  [:disposition-coverage-mismatch])
                (for [[challenge successor] supersession-by-challenge
                      :let [terminal (get terminal-by-challenge challenge)]
                      :when (not (and (= :superseded (:disposition/status terminal))
                                      (= successor
                                         (:disposition/superseded-by-challenge-root terminal))))]
                  :supersession-disposition-mismatch)
                (for [[challenge terminal] terminal-by-challenge
                      :when (and (= :superseded (:disposition/status terminal))
                                 (not= (get supersession-by-challenge challenge)
                                       (:disposition/superseded-by-challenge-root terminal)))]
                  :unsupported-disposition-supersession))))
        errors (vec (concat pre-errors manifest-es trust-errors disposition-es lineage-errors))]
    (if (seq errors)
      {:valid? false :errors errors}
      {:valid? true :errors []
       :artifact {:schema/version disposition-verification-schema
                  :verification/policy-root (:policy/root policy)
                  :verification/authority-root (:authority/root authority-set)
                  :verification/completeness-root (:completeness/root completeness)
                  :verification/manifest-root (:manifest/root manifest)
                  :verification/disposition-roots (vec (sort roots))
                  :verification/effective-dispositions
                  (into (sorted-map)
                        (map (fn [[challenge disposition]]
                               [challenge (:disposition/root disposition)]))
                        terminal-by-challenge)
                  :verification/operational-authority? false}})))

(defn verify-disposition-set
  "Fail closed if malformed values prevent normal disposition validation."
  [inputs]
  (try
    (verify-disposition-set* inputs)
    (catch Exception _
      {:valid? false :errors [:malformed-disposition-verification-input]})))

(def exception-authority-schema "prf/research-exception-authority.v1")
(def exception-authority-fields
  #{:schema/version :exception-authority/threshold
    :exception-authority/signers :exception-authority/root})
(def exception-signer-fields
  #{:exception-authority/principal-root :exception-authority/key-id
    :exception-authority/challenge-roots :exception-authority/public-key-content
    :exception-authority/valid-from-sequence :exception-authority/revoked-from-sequence})
(def exception-schema "prf/research-challenge-accepted-risk.v1")
(def exception-approval-fields
  #{:approval/principal-root :approval/key-id :approval/signature})
(def accepted-risk-verification-schema
  "prf/research-accepted-risk-verification.v1")
(def exception-fields
  #{:schema/version :exception/policy-root :exception/authority-root
    :exception/target-root :exception/completeness-root :exception/challenge-root
    :exception/disposition-root :exception/impact-root :exception/affected-scope-root
    :exception/evidence-roots :exception/limitations-root
    :exception/review-condition-root :exception/sequence :exception/expires-at-sequence
    :exception/approvals :exception/root})
(def accepted-risk-verification-fields
  #{:schema/version :verification/policy-root :verification/exception-authority-root
    :verification/target-root :verification/completeness-root
    :verification/challenge-root :verification/disposition-root
    :verification/exception-root :verification/cutoff-sequence
    :verification/operational-authority?})

(defn exception-authority-root [authority-set]
  (reference/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_EXCEPTION_AUTHORITY_V1"
                          (dissoc authority-set :exception-authority/root))))

(defn- exception-public-key-fingerprint [content]
  (try
    (let [public-key (signing/parse-public-key-content content)]
      (.encodeToString (java.util.Base64/getEncoder) (.getEncoded public-key)))
    (catch Exception _ nil)))

(defn- exception-signer-errors [signer]
  (let [challenge-roots (:exception-authority/challenge-roots signer)
        valid-from (:exception-authority/valid-from-sequence signer)
        revoked-from (:exception-authority/revoked-from-sequence signer)]
    (cond-> []
      (not (exact-fields? signer exception-signer-fields))
      (conj :invalid-exception-authority-fields)
      (not (sha256? (:exception-authority/principal-root signer)))
      (conj :invalid-exception-authority-principal)
      (not (and (string? (:exception-authority/key-id signer))
                (not (str/blank? (:exception-authority/key-id signer)))))
      (conj :invalid-exception-authority-key-id)
      (not (and (vector? challenge-roots)
                (= challenge-roots (vec (sort (set challenge-roots))))
                (every? sha256? challenge-roots)))
      (conj :invalid-exception-authority-challenge-scope)
      (not (and (string? (:exception-authority/public-key-content signer))
                (not (str/blank? (:exception-authority/public-key-content signer)))))
      (conj :invalid-exception-authority-public-key)
      (not (exception-public-key-fingerprint
            (:exception-authority/public-key-content signer)))
      (conj :invalid-exception-authority-public-key-material)
      (not (and (integer? valid-from) (<= 0 valid-from)))
      (conj :invalid-exception-key-valid-from-sequence)
      (not (or (nil? revoked-from)
               (and (integer? revoked-from) (integer? valid-from)
                    (<= valid-from revoked-from))))
      (conj :invalid-exception-key-revoked-from-sequence))))

(defn validate-exception-authority-set [authority-set]
  (try
    (let [signers (:exception-authority/signers authority-set)
          keys (mapv (juxt :exception-authority/principal-root :exception-authority/key-id)
                     signers)
          public-key-fingerprints
          (mapv #(exception-public-key-fingerprint
                  (:exception-authority/public-key-content %)) signers)
          principals (mapv :exception-authority/principal-root signers)
          threshold (:exception-authority/threshold authority-set)
          errors (cond-> []
                   (not (exact-fields? authority-set exception-authority-fields))
                   (conj :invalid-exception-authority-set-fields)
                   (not= exception-authority-schema (:schema/version authority-set))
                   (conj :unsupported-exception-authority-schema)
                   (not (or (and (= 0 threshold) (empty? signers))
                            (and (= 2 threshold) (= 3 (count signers))
                                 (= 3 (count (set principals))))))
                   (conj :exception-authority-must-be-three-distinct-principals-at-2-of-3)
                   (not (vector? signers)) (conj :invalid-exception-authority-signers)
                   (and (vector? signers) (not= keys (vec (sort keys))))
                   (conj :noncanonical-exception-authority-order)
                   (and (vector? signers) (not= (count keys) (count (set keys))))
                   (conj :duplicate-exception-authority-key)
                   (and (vector? signers)
                        (every? some? public-key-fingerprints)
                        (not= (count public-key-fingerprints)
                              (count (set public-key-fingerprints))))
                   (conj :duplicate-exception-authority-public-key)
                   (and (vector? signers) (some #(seq (exception-signer-errors %)) signers))
                   (conj :invalid-exception-authority-signer)
                   (and (:exception-authority/root authority-set)
                        (not= (:exception-authority/root authority-set)
                              (exception-authority-root authority-set)))
                   (conj :exception-authority-root-mismatch))]
      {:valid? (empty? errors) :errors errors})
    (catch Exception _
      {:valid? false :errors [:malformed-exception-authority-set]})))

(defn build-exception-authority-set
  "Build an independently pinned exception-authority set. An empty signer
   vector is valid and means no risk-acceptance exceptions are authorized."
  [signers]
  (let [signers (vec signers)
        base {:schema/version exception-authority-schema
              :exception-authority/threshold (if (empty? signers) 0 2)
              :exception-authority/signers
              (->> signers
                   (map #(update % :exception-authority/challenge-roots
                                 (fn [roots] (vec (sort (set roots))))))
                   (sort-by (juxt :exception-authority/principal-root
                                  :exception-authority/key-id))
                   vec)
              :exception-authority/root nil}
        validation (validate-exception-authority-set base)]
    (when-not (:valid? validation)
      (throw (ex-info "Research exception-authority set is invalid" validation)))
    (assoc base :exception-authority/root (exception-authority-root base))))

(defn accepted-risk-root [exception]
  (reference/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_CHALLENGE_ACCEPTED_RISK_V1"
                          (-> exception
                              (dissoc :exception/root)
                              (update :exception/approvals
                                      (fn [approvals]
                                        (mapv #(dissoc % :approval/signature)
                                              approvals)))))))

(defn sign-accepted-risk-exception
  "Sign a separate bounded risk acceptance. It never changes the underlying
   challenge disposition and must expire in the pinned sequence domain."
  [{:keys [policy-root authority-root target-root completeness-root challenge-root
           disposition-root impact-root affected-scope-root evidence-roots
           limitations-root review-condition-root sequence expires-at-sequence
           approvals]}]
  (let [body {:schema/version exception-schema
              :exception/policy-root policy-root
              :exception/authority-root authority-root
              :exception/target-root target-root
              :exception/completeness-root completeness-root
              :exception/challenge-root challenge-root
              :exception/disposition-root disposition-root
              :exception/impact-root impact-root
              :exception/affected-scope-root affected-scope-root
              :exception/evidence-roots (vec (sort (set evidence-roots)))
              :exception/limitations-root limitations-root
              :exception/review-condition-root review-condition-root
              :exception/sequence sequence
              :exception/expires-at-sequence expires-at-sequence
              :exception/approvals
              (->> approvals
                   (map #(select-keys % [:principal-root :key-id :private-key-path]))
                   (map (fn [{:keys [principal-root key-id]}]
                          {:approval/principal-root principal-root
                           :approval/key-id key-id}))
                   (sort-by (juxt :approval/principal-root :approval/key-id))
                   vec)}
        root (accepted-risk-root body)
        signed-approvals
        (mapv (fn [approval input]
                (assoc approval :approval/signature
                       (signing/sign-hash (subs root 7) (:private-key-path input) nil)))
              (:exception/approvals body)
              (sort-by (juxt :principal-root :key-id) approvals))]
    (assoc body :exception/approvals signed-approvals :exception/root root)))

(defn- exception-authority-signer [authority-set principal-root key-id]
  (some #(when (and (= principal-root (:exception-authority/principal-root %))
                    (= key-id (:exception-authority/key-id %))) %)
        (:exception-authority/signers authority-set)))

(defn- verify-exception* [{:keys [policy trusted-policy-root completeness disposition-inputs
                                  exception-authority-set trusted-exception-authority-root
                                  exception trusted-exception-cutoff-sequence]}]
  (let [authority-validation (validate-exception-authority-set exception-authority-set)
        disposition-verification (verify-disposition-set disposition-inputs)
        approvals (:exception/approvals exception)
        approval-principals (mapv :approval/principal-root approvals)
        approval-signers (mapv #(exception-authority-signer
                                 exception-authority-set
                                 (:approval/principal-root %)
                                 (:approval/key-id %)) approvals)
        disposition (some #(when (= (:exception/disposition-root exception)
                                    (:disposition/root %)) %)
                          (:dispositions disposition-inputs))
        exception-evidence (:exception/evidence-roots exception)
        exception-sequence (:exception/sequence exception)
        expiry-sequence (:exception/expires-at-sequence exception)
        valid-sequence? (and (integer? exception-sequence)
                             (pos? exception-sequence)
                             (integer? trusted-exception-cutoff-sequence)
                             (integer? expiry-sequence)
                             (<= exception-sequence trusted-exception-cutoff-sequence
                                 expiry-sequence))
        valid-evidence? (and (vector? exception-evidence)
                             (seq exception-evidence)
                             (= exception-evidence
                                (vec (sort (set exception-evidence))))
                             (every? sha256? exception-evidence))
        trust-errors (vec (concat (:errors authority-validation)
                                  (when-not (:valid? disposition-verification)
                                    [:unverified-disposition-set])
                                  (when (and (:valid? disposition-verification)
                                             (not= (:policy/root policy)
                                                   (get-in disposition-verification
                                                           [:artifact :verification/policy-root])))
                                    [:disposition-policy-context-mismatch])
                                  (when (and (:valid? disposition-verification)
                                             (not= (:completeness/root completeness)
                                                   (get-in disposition-verification
                                                           [:artifact :verification/completeness-root])))
                                    [:disposition-completeness-context-mismatch])
                                  (when-not (= trusted-policy-root (:policy/root policy))
                                    [:untrusted-policy-root])
                                  (when-not (= (:policy/exception-authority-root policy)
                                               trusted-exception-authority-root
                                               (:exception-authority/root exception-authority-set)
                                               (:exception/authority-root exception))
                                    [:untrusted-exception-authority-root])))
        errors (vec
                (concat trust-errors
                        (cond-> []
                          (not (exact-fields? exception exception-fields))
                          (conj :invalid-accepted-risk-fields)
                          (not= exception-schema (:schema/version exception))
                          (conj :unsupported-accepted-risk-schema)
                          (not= (:policy/root policy) (:exception/policy-root exception))
                          (conj :accepted-risk-policy-mismatch)
                          (not= (:policy/target-root policy) (:exception/target-root exception))
                          (conj :accepted-risk-target-mismatch)
                          (not= (:completeness/root completeness)
                                (:exception/completeness-root exception))
                          (conj :accepted-risk-completeness-mismatch)
                          (not (contains? (set (:completeness/challenge-roots completeness))
                                          (:exception/challenge-root exception)))
                          (conj :accepted-risk-unknown-challenge)
                          (not (and disposition
                                    (= (:exception/challenge-root exception)
                                       (:disposition/challenge-root disposition))
                                    (= (:exception/disposition-root exception)
                                       (get-in disposition-verification
                                               [:artifact :verification/effective-dispositions
                                                (:exception/challenge-root exception)]))
                                    (contains? #{:upheld :partially-upheld :inconclusive}
                                               (:disposition/status disposition))))
                          (conj :accepted-risk-not-bound-to-unresolved-disposition)
                          (not valid-sequence?)
                          (conj :accepted-risk-expired-or-invalid-sequence)
                          (not (sha256? (:exception/impact-root exception)))
                          (conj :invalid-exception-impact-root)
                          (not (sha256? (:exception/affected-scope-root exception)))
                          (conj :invalid-exception-affected-scope-root)
                          (and (= :partially-upheld (:disposition/status disposition))
                               (not= (:disposition/residual-scope-root disposition)
                                     (:exception/affected-scope-root exception)))
                          (conj :accepted-risk-does-not-cover-exact-residual-scope)
                          (not valid-evidence?)
                          (conj :invalid-exception-evidence-roots)
                          (not (sha256? (:exception/limitations-root exception)))
                          (conj :invalid-exception-limitations-root)
                          (not (sha256? (:exception/review-condition-root exception)))
                          (conj :invalid-exception-review-condition-root)
                          (not (and (vector? approvals) (<= 2 (count approvals) 3)))
                          (conj :exception-requires-two-of-three-approvals)
                          (and (vector? approvals)
                               (not= approval-principals
                                     (vec (sort (distinct approval-principals)))))
                          (conj :exception-approvals-must-be-distinct-and-canonical)
                          (and (vector? approvals)
                               (some (fn [approval]
                                       (not (exact-fields? approval exception-approval-fields)))
                                     approvals))
                          (conj :invalid-exception-approval-fields)
                          (and (vector? approvals)
                               (some nil? approval-signers))
                          (conj :missing-exception-authority)
                          (and (vector? approvals)
                               (some #(= (:disposition/principal-root disposition)
                                         (:approval/principal-root %)) approvals))
                          (conj :exception-approver-must-be-independent-of-disposition-reviewer)
                          (and (vector? approvals)
                               (some (fn [[approval signer]]
                                       (or (not (contains? (set (:exception-authority/challenge-roots signer))
                                                           (:exception/challenge-root exception)))
                                           (not (key-active-at-sequence?
                                                 signer
                                                 (:exception-authority/valid-from-sequence signer)
                                                 (:exception-authority/revoked-from-sequence signer)
                                                 exception-sequence))
                                           (not (valid-signature? (:exception/root exception)
                                                                  (:approval/signature approval)
                                                                  (:exception-authority/public-key-content signer)))))
                                     (map vector approvals approval-signers)))
                          (conj :invalid-exception-approval-signature-or-scope)
                          (not (try (= (:exception/root exception)
                                       (accepted-risk-root exception))
                                    (catch Exception _ false)))
                          (conj :accepted-risk-root-mismatch))))]
    (if (seq errors)
      {:valid? false :errors errors}
      {:valid? true :errors []
       :artifact {:schema/version accepted-risk-verification-schema
                  :verification/policy-root (:policy/root policy)
                  :verification/exception-authority-root
                  (:exception-authority/root exception-authority-set)
                  :verification/target-root (:policy/target-root policy)
                  :verification/completeness-root (:completeness/root completeness)
                  :verification/challenge-root (:exception/challenge-root exception)
                  :verification/disposition-root (:exception/disposition-root exception)
                  :verification/exception-root (:exception/root exception)
                  :verification/cutoff-sequence trusted-exception-cutoff-sequence
                  :verification/operational-authority? false}})))

(defn verify-accepted-risk-exception
  "Verify one separate, scoped exception at an explicitly supplied cutoff.
   This proves the record matches its pinned authority inputs, not that all
   policy owners considered the accepted risk prudent."
  [inputs]
  (try
    (verify-exception* inputs)
    (catch Exception _
      {:valid? false :errors [:malformed-accepted-risk-input]})))

(defn- closure-report-root [report]
  (reference/sha256-ref
   (canonical/domain-hash "PRF_RESEARCH_RESOLUTION_CLOSURE_REPORT_V1"
                          (dissoc report :report/root))))
(defn- historical-closure-root [report]
  (reference/sha256-ref
   (canonical/domain-hash
    "PRF_RESEARCH_HISTORICAL_CLOSURE_V1"
    (select-keys report [:schema/version :closure/policy-root :closure/target-root
                         :closure/completeness-root :closure/disposition-manifest-root
                         :closure/ratification-root
                         :closure/accepted-risk-exception-roots
                         :closure/remediation-verification-roots
                         :closure/method-verification-roots]))))
(def closure-report-schema "prf/research-resolution-closure-report.v1")

(def closure-report-fields
  #{:schema/version :closure/status :closure/policy-root :closure/target-root
    :closure/completeness-root :closure/disposition-manifest-root
    :closure/ratification-root :closure/accepted-risk-exception-roots
    :closure/accepted-risk-exception-errors :closure/remediation-verification-roots
    :closure/remediation-verification-errors :closure/method-verification-roots
    :closure/method-verification-errors :closure/unresolved-dispositions
    :closure/root
    :closure/blockers :closure/operational-authority? :report/root})

(defn derive-historical-closure-report
  "Reconstruct historical closure from the complete supplied evidence bundle.
   Method verification must be replayed by an independently reimplementing
   verifier selected from a caller-pinned registry. The surrounding composition
   remains responsible for authenticating that registry and its executable."
  [{:keys [policy trusted-policy-root completeness completeness-inputs
           authority-set trusted-authority-root dispositions manifest
           trusted-manifest-root ratification-artifact ratification-inputs
           exception-authority-set trusted-exception-authority-root
           accepted-risk-exceptions trusted-exception-cutoff-sequence
           remediation-verification-inputs remediation-verifier-registry
           method-verification-inputs trusted-method-verifier-root
           method-verifier-registry]}]
  (let [completeness-result (validate-challenge-completeness
                             completeness completeness-inputs)
        disposition-result (verify-disposition-set
                            {:policy policy
                             :trusted-policy-root trusted-policy-root
                             :completeness completeness
                             :completeness-inputs completeness-inputs
                             :authority-set authority-set
                             :trusted-authority-root trusted-authority-root
                             :dispositions dispositions
                             :manifest manifest
                             :trusted-manifest-root trusted-manifest-root})
        ratification-result
        (if (and (map? ratification-artifact) (map? ratification-inputs))
          (try
            (ratification/validate-ratification ratification-artifact ratification-inputs)
            (catch Exception _
              {:valid? false :errors [:ratification-verification-error]}))
          {:valid? false :errors [:missing-ratification-inputs]})
        ratified? (and (:valid? ratification-result)
                       (= (:policy/ratification-policy-root policy)
                          (get-in ratification-inputs [:policy :policy/root]))
                       (= (:policy/target-root policy)
                          (get-in ratification-inputs [:target :target/root]))
                       (contains? #{:ratified :ratified-with-dissent}
                                  (:ratification/status ratification-artifact)))
        ratification-errors (cond-> (vec (:errors ratification-result))
                              (and (:valid? ratification-result) (not ratified?))
                              (conj :ratification-target-policy-or-status-mismatch))
        disposition-index (into {}
                                (map (juxt :disposition/root identity) dispositions))
        terminal-roots (when (:valid? disposition-result)
                         (get-in disposition-result
                                 [:artifact :verification/effective-dispositions]))
        exception-input-base {:policy policy
                              :trusted-policy-root trusted-policy-root
                              :completeness completeness
                              :disposition-inputs
                              {:policy policy
                               :trusted-policy-root trusted-policy-root
                               :completeness completeness
                               :completeness-inputs completeness-inputs
                               :authority-set authority-set
                               :trusted-authority-root trusted-authority-root
                               :dispositions dispositions
                               :manifest manifest
                               :trusted-manifest-root trusted-manifest-root}
                              :exception-authority-set exception-authority-set
                              :trusted-exception-authority-root
                              trusted-exception-authority-root
                              :trusted-exception-cutoff-sequence
                              trusted-exception-cutoff-sequence}
        exception-results
        (mapv (fn [exception]
                {:challenge/root (:exception/challenge-root exception)
                 :exception/root (:exception/root exception)
                 :verification (verify-accepted-risk-exception
                                (assoc exception-input-base :exception exception))})
              (or accepted-risk-exceptions []))
        exception-groups (group-by :challenge/root exception-results)
        duplicate-exception? (some #(> (count %) 1) (vals exception-groups))
        verified-exception-roots
        (into (sorted-map)
              (for [[challenge records] exception-groups
                    :let [record (first records)]
                    :when (and (= 1 (count records))
                               (get-in record [:verification :valid?]))]
                [challenge (:exception/root record)]))
        remediation-results
        (mapv (fn [{:keys [artifact evidence]}]
                (let [challenge (:remediation/challenge-root artifact)
                      expected-disposition (get terminal-roots challenge)
                      replay (try
                               (remediation/verify-artifact
                                artifact evidence remediation-verifier-registry)
                               (catch Exception _
                                 {:valid? false :errors [:remediation-replay-failed]}))
                      binding-valid? (and (= (:policy/target-root policy)
                                             (:remediation/target-root artifact))
                                          (= expected-disposition
                                             (:remediation/disposition-root artifact))
                                          (contains? completeness
                                                     :completeness/challenge-roots)
                                          (some #{challenge}
                                                (:completeness/challenge-roots completeness)))]
                  {:challenge/root (when (sha256? challenge) challenge)
                   :artifact artifact :replay replay
                   :binding-valid? binding-valid?}))
              (or remediation-verification-inputs []))
        remediation-groups (group-by :challenge/root remediation-results)
        duplicate-remediation? (some #(> (count %) 1) (vals remediation-groups))
        verified-remediation-roots
        (into (sorted-map)
              (for [[challenge records] remediation-groups
                    :let [record (first records)]
                    :when (and (= 1 (count records))
                               (get-in record [:replay :valid?])
                               (:binding-valid? record))]
                [challenge (get-in record [:artifact :remediation/root])]))
        remediation-errors
        (vec (concat
              (when duplicate-remediation? [:duplicate-remediation-verification])
              (for [{:keys [challenge/root replay binding-valid?]} remediation-results
                    :when (or (not (:valid? replay)) (not binding-valid?))]
                {:remediation-verification-invalid root
                 :errors (vec (concat (:errors replay)
                                      (when-not binding-valid?
                                        [:remediation-case-binding-mismatch])))})))
        method-results
        (mapv (fn [{:keys [artifact evidence]}]
                (let [replay (try
                               (method-verification/verify-artifact
                                artifact evidence trusted-method-verifier-root
                                method-verifier-registry)
                               (catch Exception _
                                 {:valid? false :errors [:method-replay-failed]}))
                      binding-valid? (and (= (:policy/target-root policy)
                                             (:method/target-root artifact))
                                          (= (:policy/root policy)
                                             (:method/policy-root artifact))
                                          (= (:policy/method-root policy)
                                             (:method/method-root artifact)))]
                  {:artifact artifact :replay replay :binding-valid? binding-valid?}))
              (or method-verification-inputs []))
        duplicate-method-verification? (> (count method-results) 1)
        verified-method-roots
        (if (and (= 1 (count method-results))
                 (get-in method-results [0 :replay :valid?])
                 (get-in method-results [0 :binding-valid?]))
          [(get-in method-results [0 :artifact :method/root])]
          [])
        method-errors
        (vec (concat
              (when (empty? method-results) [:method-verification-required])
              (when duplicate-method-verification? [:duplicate-method-verification])
              (for [{:keys [artifact replay binding-valid?]} method-results
                    :when (or (not (:valid? replay)) (not binding-valid?))]
                {:method-verification-invalid (:method/root artifact)
                 :errors (vec (concat (:errors replay)
                                      (when-not binding-valid?
                                        [:method-case-policy-binding-mismatch])))})))
        exception-errors
        (vec (concat
              (when duplicate-exception? [:duplicate-accepted-risk-exception])
              (for [{:keys [challenge/root verification]} exception-results
                    :when (not (:valid? verification))]
                {:accepted-risk-exception-invalid root
                 :errors (:errors verification)})))
        unresolved-statuses
        (when terminal-roots
          (for [[challenge root] terminal-roots
                :let [status (:disposition/status (get disposition-index root))]
                :when (and (contains? #{:upheld :partially-upheld :inconclusive} status)
                           (not (contains? verified-exception-roots challenge))
                           (not (contains? verified-remediation-roots challenge)))]
            {:challenge/root challenge :disposition/status status}))
        gate-errors (vec (concat
                          (:errors completeness-result)
                          (:errors disposition-result)
                          ratification-errors
                          (when (seq remediation-errors)
                            [:remediation-verification-failed])
                          (when (seq exception-errors) [:accepted-risk-exception-verification-failed])
                          (when (seq method-errors)
                            [:method-provenance-and-independent-verification-not-qualified])
                          (when (seq unresolved-statuses)
                            [:verified-remediation-or-authorized-exception-required])))
        closure-status (cond
                         (seq gate-errors) :blocked
                         (seq verified-exception-roots) :closed-with-accepted-exceptions
                         :else :closed)
        report-body {:schema/version closure-report-schema
                     :closure/status closure-status
                     :closure/policy-root (:policy/root policy)
                     :closure/target-root (:policy/target-root policy)
                     :closure/completeness-root (when (:valid? completeness-result)
                                                  (:completeness/root completeness))
                     :closure/disposition-manifest-root
                     (when (:valid? disposition-result) (:manifest/root manifest))
                     :closure/ratification-root
                     (when (:valid? ratification-result)
                       (:ratification/root ratification-artifact))
                     :closure/accepted-risk-exception-roots
                     (vec (vals verified-exception-roots))
                     :closure/accepted-risk-exception-errors exception-errors
                     :closure/remediation-verification-roots
                     (vec (vals verified-remediation-roots))
                     :closure/remediation-verification-errors remediation-errors
                     :closure/method-verification-roots (vec verified-method-roots)
                     :closure/method-verification-errors method-errors
                     :closure/unresolved-dispositions (vec unresolved-statuses)
                     :closure/blockers (vec (sort (distinct gate-errors)))
                     :closure/root nil
                     :closure/operational-authority? false}
        report-body (if (= :blocked closure-status)
                      report-body
                      (assoc report-body :closure/root (historical-closure-root report-body)))
        report report-body
        report (assoc report :report/root (closure-report-root report))]
    {:status closure-status :blockers (:closure/blockers report) :report report}))

(defn verify-historical-closure-report
  "Independently reconstruct a closure report from the full supplied input
   bundle. Caller-provided status, blockers and roots are never trusted."
  [persisted inputs]
  (try
    (let [expected (:report (derive-historical-closure-report inputs))]
      {:valid? (= persisted expected)
       :errors (if (= persisted expected) [] [:closure-report-mismatch])})
    (catch Exception _
      {:valid? false :errors [:malformed-closure-report-input]})))
