(ns resolver-sim.research.resolution-readback-v2
  "Typed, read-only RLC researcher readback and verification receipt.

   The projection preserves historical closure separately from current
   applicability. Receipt construction replays a verifier from a separately
   pinned registry and binds its complete typed result. The composition must
   authenticate that registry; receipts never grant operational authority."
  (:require [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as reference]))

(def view-schema "prf/research-resolution-view.v2")
(def receipt-schema "prf/research-resolution-verification-receipt.v1")
(def closure-statuses #{:open :under-review :blocked
                        :historically-closed
                        :historically-closed-with-accepted-exceptions})
(def applicability-statuses #{:current-observed :stale-or-unknown :superseded
                              :expired :invalidated :conflicting})
(def verdicts #{:pass :fail :not-established :not-applicable})
(def required-sub-verdicts
  #{:structure :authority :history-completeness :disposition-coverage
    :remediation :ratification :method-provenance
    :historical-closure :current-applicability})
(def disposition-count-statuses
  #{:upheld :partially-upheld :dismissed :inconclusive :withdrawn :superseded :duplicate})
(def view-fields
  #{:schema/version :view/subject-root :view/claim-root :view/policy-root
    :view/scope-root :view/cutoff-root :view/method-root :view/source-roots
    :view/challenge-total :view/disposition-counts :view/undisposed-count
    :view/closure-status :view/closure-root :view/outstanding-roots
    :view/exception-roots :view/remediation-roots :view/vote-roots
    :view/eligible-vote-count :view/dissent-roots :view/dissent-count
    :view/applicability-status :view/applicability-root :view/as-of
    :view/as-of-epoch-seconds :view/observation-observed-at-epoch-seconds
    :view/observation-age-seconds :view/limitations :view/root})
(def receipt-fields
  #{:schema/version :receipt/view-root :receipt/trust-root :receipt/verifier-root
    :receipt/sub-verdicts :receipt/status :receipt/authority? :receipt/root})
(def verifier-result-fields
  #{:result/view-root :result/trust-root :result/verifier-root :result/sub-verdicts})

(defn- root? [value] (reference/valid-sha256-ref? value))
(defn- roots? [values]
  (and (vector? values) (= values (vec (sort (distinct values)))) (every? root? values)))
(defn- root-for [domain value]
  (reference/sha256-ref (canonical/domain-hash domain value)))
(defn- as-of-epoch-seconds [as-of]
  (try
    (.getEpochSecond (java.time.Instant/parse as-of))
    (catch Exception _ nil)))
(defn- nonnegative-integer? [value]
  (and (integer? value) (<= 0 value)))
(defn- canonical-disposition-counts [counts]
  (when-not (and (map? counts)
                 (every? disposition-count-statuses (keys counts))
                 (every? nonnegative-integer? (vals counts)))
    (throw (ex-info "Invalid disposition counts for readback" {:reason :invalid-disposition-counts})))
  (into (sorted-map)
        (map (fn [status] [status (get counts status 0)])
             (sort disposition-count-statuses))))
(defn- valid-disposition-counts? [counts]
  (and (map? counts)
       (= disposition-count-statuses (set (keys counts)))
       (every? nonnegative-integer? (vals counts))))
(defn- passing-sub-verdicts? [sub-verdicts]
  (and (map? sub-verdicts)
       (= required-sub-verdicts (set (keys sub-verdicts)))
       (= :pass (:historical-closure sub-verdicts))
       (= :pass (:current-applicability sub-verdicts))
       (every? #{:pass} (vals (dissoc sub-verdicts :remediation)))
       (contains? #{:pass :not-applicable} (:remediation sub-verdicts))))
(defn- valid-sub-verdicts? [sub-verdicts]
  (and (map? sub-verdicts)
       (= required-sub-verdicts (set (keys sub-verdicts)))
       (every? #{:pass :fail :not-established} (vals (dissoc sub-verdicts :remediation)))
       (contains? #{:pass :fail :not-established :not-applicable}
                  (:remediation sub-verdicts))))
(defn- verdicts-compatible-with-view? [sub-verdicts view]
  (and (not (and (= :pass (:historical-closure sub-verdicts))
                 (not (contains? #{:historically-closed
                                   :historically-closed-with-accepted-exceptions}
                                 (:view/closure-status view)))))
       (not (and (= :pass (:current-applicability sub-verdicts))
                 (not= :current-observed (:view/applicability-status view))))))
(defn view-root [view]
  (root-for "PRF_RESEARCH_RESOLUTION_VIEW_V2" (dissoc view :view/root)))
(defn receipt-root [receipt]
  (root-for "PRF_RESEARCH_RESOLUTION_VERIFICATION_RECEIPT_V1"
            (dissoc receipt :receipt/root)))

(declare validate-view)

(defn build-view
  [{:keys [subject-root claim-root policy-root scope-root cutoff-root method-root source-roots
           challenge-total disposition-counts closure-status closure-root outstanding-roots
           exception-roots remediation-roots vote-roots dissent-roots
           applicability-status applicability-root as-of observation-observed-at-epoch-seconds
           limitations]}]
  (let [counts (canonical-disposition-counts disposition-counts)
        disposition-total (reduce + 0 (vals counts))
        as-of-seconds (as-of-epoch-seconds as-of)
        _counts-valid (when-not (and (nonnegative-integer? challenge-total)
                                     (<= disposition-total challenge-total))
                        (throw (ex-info "Challenge/disposition totals are inconsistent"
                                        {:reason :inconsistent-challenge-disposition-totals})))
        _as-of-valid (when-not (integer? as-of-seconds)
                       (throw (ex-info "Readback as-of must be an ISO-8601 instant"
                                       {:reason :invalid-as-of-instant})))
        observation-age (when (integer? observation-observed-at-epoch-seconds)
                          (when (and (integer? as-of-seconds)
                                     (<= observation-observed-at-epoch-seconds as-of-seconds))
                            (- as-of-seconds observation-observed-at-epoch-seconds)))
        _observation-valid (when (and (some? observation-observed-at-epoch-seconds)
                                      (not (and (integer? observation-observed-at-epoch-seconds)
                                                (<= observation-observed-at-epoch-seconds as-of-seconds))))
                             (throw (ex-info "Observation time is invalid for the supplied as-of instant"
                                             {:reason :invalid-observation-time})))
        body {:schema/version view-schema
              :view/subject-root subject-root :view/claim-root claim-root
              :view/policy-root policy-root
              :view/scope-root scope-root :view/cutoff-root cutoff-root
              :view/method-root method-root :view/source-roots (vec (sort (distinct source-roots)))
              :view/challenge-total challenge-total
              :view/disposition-counts counts
              :view/undisposed-count (- challenge-total disposition-total)
              :view/closure-status closure-status :view/closure-root closure-root
              :view/outstanding-roots (vec (sort (distinct outstanding-roots)))
              :view/exception-roots (vec (sort (distinct exception-roots)))
              :view/remediation-roots (vec (sort (distinct remediation-roots)))
              :view/vote-roots (vec (sort (distinct vote-roots)))
              :view/eligible-vote-count (count vote-roots)
              :view/dissent-roots (vec (sort (distinct dissent-roots)))
              :view/dissent-count (count dissent-roots)
              :view/applicability-status applicability-status
              :view/applicability-root applicability-root :view/as-of as-of
              :view/as-of-epoch-seconds as-of-seconds
              :view/observation-observed-at-epoch-seconds observation-observed-at-epoch-seconds
              :view/observation-age-seconds observation-age
              :view/limitations (vec (sort (map str limitations)))}
        view (assoc body :view/root (view-root body))
        result (validate-view view)]
    (when-not (:valid? result)
      (throw (ex-info "Invalid research resolution readback v2" result)))
    view))

(defn validate-view [view]
  (let [counts (:view/disposition-counts view)
        disposition-total (when (valid-disposition-counts? counts)
                            (reduce + 0 (vals counts)))
        challenge-total (:view/challenge-total view)
        as-of-seconds (as-of-epoch-seconds (:view/as-of view))
        observed-at (:view/observation-observed-at-epoch-seconds view)
        observation-age (:view/observation-age-seconds view)
        errors (cond-> []
                 (not= view-fields (set (keys view))) (conj :invalid-fields)
                 (not= view-schema (:schema/version view)) (conj :unsupported-schema)
                 (not-every? root? (map view [:view/subject-root :view/claim-root :view/policy-root
                                              :view/scope-root :view/cutoff-root
                                              :view/method-root])) (conj :invalid-binding-root)
                 (not-every? roots? (map view [:view/source-roots :view/exception-roots
                                               :view/outstanding-roots :view/remediation-roots
                                               :view/vote-roots
                                               :view/dissent-roots])) (conj :invalid-root-list)
                 (not (nonnegative-integer? challenge-total)) (conj :invalid-challenge-total)
                 (not (valid-disposition-counts? counts))
                 (conj :invalid-disposition-counts)
                 (and disposition-total (nonnegative-integer? challenge-total)
                      (> disposition-total challenge-total))
                 (conj :disposition-counts-exceed-challenge-total)
                 (not= (:view/undisposed-count view)
                       (when (and disposition-total (nonnegative-integer? challenge-total))
                         (- challenge-total disposition-total)))
                 (conj :undisposed-count-mismatch)
                 (not (nonnegative-integer? (:view/undisposed-count view)))
                 (conj :invalid-undisposed-count)
                 (not (and (vector? (:view/vote-roots view))
                           (= (:view/eligible-vote-count view)
                              (count (:view/vote-roots view)))))
                 (conj :eligible-vote-count-mismatch)
                 (not (and (vector? (:view/dissent-roots view))
                           (= (:view/dissent-count view)
                              (count (:view/dissent-roots view)))))
                 (conj :dissent-count-mismatch)
                 (not (contains? closure-statuses (:view/closure-status view)))
                 (conj :invalid-closure-status)
                 (and (= :historically-closed-with-accepted-exceptions
                         (:view/closure-status view))
                      (empty? (:view/exception-roots view)))
                 (conj :exception-closure-requires-exception-roots)
                 (and (= :historically-closed (:view/closure-status view))
                      (seq (:view/exception-roots view)))
                 (conj :ordinary-closure-cannot-carry-accepted-exception-roots)
                 (and (contains? #{:historically-closed
                                   :historically-closed-with-accepted-exceptions}
                                 (:view/closure-status view))
                      (not (and (nonnegative-integer? (:view/undisposed-count view))
                                (zero? (:view/undisposed-count view))
                                (vector? (:view/outstanding-roots view))
                                (empty? (:view/outstanding-roots view)))))
                 (conj :closed-view-has-outstanding-items)
                 (not (root? (:view/closure-root view))) (conj :invalid-closure-root)
                 (not (contains? applicability-statuses (:view/applicability-status view)))
                 (conj :invalid-applicability-status)
                 (not (root? (:view/applicability-root view))) (conj :invalid-applicability-root)
                 (not (and (string? (:view/as-of view)) (not-empty (:view/as-of view))))
                 (conj :missing-as-of)
                 (not= (:view/as-of-epoch-seconds view) as-of-seconds)
                 (conj :as-of-time-binding-mismatch)
                 (not (or (nil? observed-at) (integer? observed-at)))
                 (conj :invalid-observation-time)
                 (and (integer? observed-at) (integer? as-of-seconds)
                      (> observed-at as-of-seconds))
                 (conj :observation-after-as-of)
                 (and (= :current-observed (:view/applicability-status view))
                      (not (integer? observed-at)))
                 (conj :current-observation-time-required)
                 (not= observation-age
                       (when (and (integer? observed-at) (integer? as-of-seconds)
                                  (<= observed-at as-of-seconds))
                         (- as-of-seconds observed-at)))
                 (conj :observation-age-mismatch)
                 (not (and (vector? (:view/limitations view))
                           (every? string? (:view/limitations view)))) (conj :invalid-limitations)
                 (not= (:view/root view) (view-root view)) (conj :root-mismatch))]
    {:valid? (empty? errors) :errors errors}))

(defn- replay-trusted-verifier
  [view evidence-bundle verifier-registry trusted-trust-root trusted-verifier-root]
  (let [verifier (get verifier-registry trusted-verifier-root)
        result (when (and (map? verifier)
                          (= trusted-verifier-root (:verifier/root verifier))
                          (= trusted-trust-root (:trust/root verifier))
                          (fn? (:verify verifier)))
                 (try
                   ((:verify verifier) {:view view :evidence-bundle evidence-bundle
                                        :trust-root trusted-trust-root
                                        :verifier-root trusted-verifier-root})
                   (catch Exception _ nil)))]
    (when (and (map? result)
               (= verifier-result-fields (set (keys result)))
               (= (:view/root view) (:result/view-root result))
               (= trusted-trust-root (:result/trust-root result))
               (= trusted-verifier-root (:result/verifier-root result))
               (valid-sub-verdicts? (:result/sub-verdicts result))
               (verdicts-compatible-with-view? (:result/sub-verdicts result) view))
      result)))

(declare validate-receipt verify-receipt)

(defn build-receipt
  "Run a verifier selected by independently pinned trust/verifier roots and
   build the receipt from its replay result. The caller cannot supply receipt
   verdicts. The registry and trusted roots must come from the verifier's own
   configuration, not the untrusted evidence bundle."
  [{:keys [view evidence-bundle verifier-registry trusted-trust-root
           trusted-verifier-root]}]
  (when-not (:valid? (validate-view view))
    (throw (ex-info "Cannot issue receipt for invalid readback" {:reason :invalid-view})))
  (let [replay (replay-trusted-verifier view evidence-bundle verifier-registry
                                        trusted-trust-root trusted-verifier-root)]
    (when-not replay
      (throw (ex-info "Trusted research-resolution verifier replay failed"
                      {:reason :untrusted-or-invalid-verifier-result})))
    (let [sub-verdicts (:result/sub-verdicts replay)
          body {:schema/version receipt-schema
                :receipt/view-root (:view/root view)
                :receipt/trust-root trusted-trust-root
                :receipt/verifier-root trusted-verifier-root
                :receipt/sub-verdicts (into (sorted-map) sub-verdicts)
                :receipt/status (if (passing-sub-verdicts? sub-verdicts)
                                  :pass :not-established)
                :receipt/authority? false}
          receipt (assoc body :receipt/root (receipt-root body))]
      (when-not (:valid? (validate-receipt receipt))
        (throw (ex-info "Invalid research resolution verification receipt"
                        (validate-receipt receipt))))
      receipt)))

(defn verify-receipt
  "Re-execute the trusted verifier against the retained evidence bundle and
   compare its derived receipt to the persisted receipt. Structural/hash
   validation without this replay is not verification."
  [receipt view evidence-bundle verifier-registry trusted-trust-root
   trusted-verifier-root]
  (let [receipt-result (validate-receipt receipt)
        view-result (validate-view view)
        replay (when (and (:valid? receipt-result) (:valid? view-result))
                 (replay-trusted-verifier view evidence-bundle verifier-registry
                                          trusted-trust-root trusted-verifier-root))
        replayed-verdicts (:result/sub-verdicts replay)
        expected-status (when replay
                          (if (passing-sub-verdicts? replayed-verdicts)
                            :pass :not-established))
        errors (vec (concat
                     (when-not (:valid? receipt-result) (:errors receipt-result))
                     (when-not (:valid? view-result) [:invalid-bound-view])
                     (when (and (:valid? view-result)
                                (not= (:receipt/view-root receipt) (:view/root view)))
                       [:receipt-view-root-mismatch])
                     (when-not replay [:trusted-verifier-replay-failed])
                     (when (and replay
                                (not= trusted-trust-root (:receipt/trust-root receipt)))
                       [:receipt-trust-root-mismatch])
                     (when (and replay
                                (not= trusted-verifier-root (:receipt/verifier-root receipt)))
                       [:receipt-verifier-root-mismatch])
                     (when (and replay
                                (not= replayed-verdicts (:receipt/sub-verdicts receipt)))
                       [:receipt-verdicts-do-not-match-replay])
                     (when (and replay
                                (not= expected-status (:receipt/status receipt)))
                       [:receipt-status-does-not-match-replay])))]
    {:valid? (empty? errors) :errors errors
     :replayed-sub-verdicts replayed-verdicts}))

(defn validate-receipt [receipt]
  (let [verdicts (:receipt/sub-verdicts receipt)
        can-pass? (passing-sub-verdicts? verdicts)
        expected-status (if can-pass? :pass :not-established)
        errors (cond-> []
                 (not= receipt-fields (set (keys receipt))) (conj :invalid-fields)
                 (not= receipt-schema (:schema/version receipt)) (conj :unsupported-schema)
                 (not-every? root? (map receipt [:receipt/view-root :receipt/trust-root
                                                 :receipt/verifier-root])) (conj :invalid-root)
                 (not (valid-sub-verdicts? verdicts))
                 (conj :invalid-sub-verdicts)
                 (not (contains? #{:pass :not-established} (:receipt/status receipt)))
                 (conj :invalid-status)
                 (not= expected-status (:receipt/status receipt)) (conj :status-verdict-mismatch)
                 (not= false (:receipt/authority? receipt)) (conj :receipt-cannot-grant-authority)
                 (not= (:receipt/root receipt) (receipt-root receipt)) (conj :root-mismatch))]
    {:valid? (empty? errors) :errors errors}))
