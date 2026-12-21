(ns resolver-sim.protocols.signed-authority-transition
  "Policy-bound, signed independence evidence for an authority transition, and
   the receipt an accepted transition produces.

   `evaluate-authority-transition` decides independence from admitted pairwise
   assessments. This namespace lets a verifier that cannot recompute those
   assessments (an on-chain or otherwise remote consumer) rely on one signed
   statement instead. A policy-named assessment authority signs a
   *determination* that binds the exact transition, predecessor, successor,
   parties, infrastructure, policy, assessment roots, relationship (evidence)
   roots and the authority itself. Nothing here is a new evidence framework:
   - assessments are the existing `interactions/build-independence-assessment`
     artifacts;
   - signatures use the repo's single detached-envelope convention
     (`evidence.finalization-signature/build-envelope*`), under their own
     payload type;
   - acceptance is still decided by `authority-transition`.

   Verification is a multimethod on the policy's `:policy/attestation-scheme`
   taking the full vector of envelopes, so threshold multisignature
   ratification or a proof scheme can be added without changing callers. Only
   `:ed25519-threshold` is implemented.

   Verdicts: no signed determination is `:undetermined`; a forged signature, an
   unauthorised signer, or a determination that does not bind this transition,
   policy and evidence is `:rejected`. Only a verified determination lets the
   pair assessments reach `evaluate-authority-transition`, and only an
   `:accepted` result yields a receipt."
  (:require [buddy.core.codecs :as codecs]
            [resolver-sim.evidence.finalization-signature :as signature]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as ref]
            [resolver-sim.protocols.authority-transition :as authority-transition])
  (:import [java.security KeyFactory]
           [java.security.spec X509EncodedKeySpec]))

(def determination-schema "prf/authority-transition-independence-determination.v1")
(def receipt-schema "prf/authority-transition-receipt.v1")

(def envelope-profile
  {:envelope-schema-version "authority-transition-signature.v1"
   :payload-type "application/vnd.prf.authority-transition-independence.v1+json"
   :payload-schema-version determination-schema
   :subject-kind "authority-transition-independence-determination"})

(def ^:private x509-ed25519-prefix
  (byte-array [0x30 0x2a 0x30 0x05 0x06 0x03 0x2b 0x65 0x70 0x03 0x21 0x00]))

(defn public-key-from-hex
  "Ed25519 `PublicKey` from its raw 32-byte hex form."
  [hex]
  (.generatePublic (KeyFactory/getInstance "Ed25519")
                   (X509EncodedKeySpec. (byte-array (concat x509-ed25519-prefix
                                                            (codecs/hex->bytes hex))))))

(defn- hash-ref [domain x] (ref/sha256-ref (hc/domain-hash domain (hc/project-canonical-safe x))))

(defn authority-root
  "Root of one assessment authority record (`:authority/id`, `:authority/key-id`,
   `:authority/public-key` raw hex)."
  [authority]
  (hash-ref :prf-authority-transition-assessment-authority-v1
            (select-keys authority [:authority/id :authority/key-id :authority/public-key])))

(defn policy-root
  "Root of the governing policy, including its attestation scheme, assessment
   authorities and threshold, so a signature is only valid under one policy."
  [policy]
  (hash-ref :prf-authority-transition-policy-v1
            (update policy :policy/assessment-authorities
                    #(vec (sort-by :authority/key-id %)))))

;; ── Determination ───────────────────────────────────────────────────────────

(defn- sorted-refs [principals] (vec (sort (distinct (map :principal/ref principals)))))

(defn- relationship-roots [relationships]
  (vec (sort (distinct (map :relationship/root relationships)))))

(defn- determination-body
  [{:keys [policy transition parties infrastructure assessments relationships as-of result]} authority]
  {:artifact/schema determination-schema
   :determination/transition-root (:transition/root transition)
   :determination/subject-root (:transition/subject-root transition)
   :determination/predecessor-adjudicator-root (:transition/predecessor-adjudicator-root transition)
   :determination/successor-adjudicator-root (:transition/successor-adjudicator-root transition)
   :determination/party-refs (sorted-refs parties)
   :determination/infrastructure-refs (sorted-refs infrastructure)
   :determination/policy-root (policy-root policy)
   :determination/assessment-roots (vec (sort (distinct (map :assessment/root assessments))))
   :determination/evidence-roots (relationship-roots relationships)
   :determination/authority-root (authority-root authority)
   :determination/as-of as-of
   :determination/result result})

(defn build-determination
  "The determination an assessment authority signs. `request` is the
   `evaluate-authority-transition` request (with `:policy`), `authority` one of
   the policy's assessment authorities, `result` the authority's finding
   (`:independent`, `:not-independent` or `:independence-unresolved`)."
  [request authority result]
  (let [body (determination-body (assoc request :result result) authority)]
    (assoc body :determination/root
           (hash-ref :prf-authority-transition-determination-v1 body))))

(defn determination-root-valid?
  [determination]
  (and (map? determination)
       (= (:determination/root determination)
          (hash-ref :prf-authority-transition-determination-v1
                    (dissoc determination :determination/root)))))

(defn sign-determination
  "Detached Ed25519 envelope over the determination root. `private-key` is a
   `java.security.PrivateKey`; it never enters the envelope."
  [determination authority private-key]
  (signature/build-envelope* envelope-profile (:determination/root determination)
                             (:authority/key-id authority) private-key))

;; ── Attestation verification (extensible by scheme) ─────────────────────────

(defmulti verify-attestations
  "Verify the attestations over a determination under the policy's scheme.
   Returns `{:verified? bool :signers [authority ...] :errors [...]}`. Errors
   `:no-attestation` mean missing evidence; every other error is a defect in
   what was presented."
  (fn [policy _determination _attestations] (:policy/attestation-scheme policy)))

(defmethod verify-attestations :default
  [_ _ _]
  {:verified? false :signers [] :errors [:unsupported-attestation-scheme]})

(defn- verify-one [authorities determination envelope]
  (let [key-id (get-in envelope [:signature :key-id])
        authority (first (filter #(= key-id (:authority/key-id %)) authorities))
        shape (signature/validate-envelope* envelope-profile envelope)]
    (cond
      (not (:valid? shape)) {:error :malformed-attestation}
      (nil? authority) {:error :unauthorised-signer}
      (not= :active (:authority/status authority)) {:error :unauthorised-signer}
      (not= (:determination/root determination)
            (get-in envelope [:payload :payload-hash])) {:error :attestation-payload-mismatch}
      :else
      (let [verdict (try (signature/verify-envelope*
                          envelope-profile envelope
                          (public-key-from-hex (:authority/public-key authority)))
                         (catch Exception _ {:valid? false}))]
        (if (:valid? verdict) {:authority authority} {:error :invalid-signature})))))

(defmethod verify-attestations :ed25519-threshold
  [policy determination attestations]
  (if (empty? attestations)
    {:verified? false :signers [] :errors [:no-attestation]}
    (let [results (mapv #(verify-one (:policy/assessment-authorities policy) determination %)
                        attestations)
          signers (->> results (keep :authority) (group-by :authority/key-id)
                       vals (mapv first))
          threshold (or (:policy/assessment-threshold policy) 1)
          errors (vec (distinct (keep :error results)))]
      {:verified? (and (empty? errors) (>= (count signers) threshold))
       :signers signers
       :errors (cond-> errors
                 (and (empty? errors) (< (count signers) threshold)) (conj :threshold-not-met))})))

;; ── Binding ─────────────────────────────────────────────────────────────────

(defn- binding-errors
  "The determination must bind exactly this request, policy and evidence."
  [{:keys [policy transition parties infrastructure assessments relationships]}
   determination signers]
  (let [signer-roots (set (map authority-root signers))
        expected (determination-body
                  {:policy policy :transition transition :parties parties
                   :infrastructure infrastructure :assessments assessments
                   :relationships relationships :as-of (:determination/as-of determination)
                   :result (:determination/result determination)}
                  (first signers))]
    (cond-> []
      (not (determination-root-valid? determination)) (conj :determination-root-mismatch)
      (not= (dissoc expected :determination/authority-root)
            (dissoc (dissoc determination :determination/root) :determination/authority-root))
      (conj :determination-binding-mismatch)
      (not (contains? signer-roots (:determination/authority-root determination)))
      (conj :determination-authority-mismatch)
      (not (every? #(and (= (policy-root policy) (:assessment/policy-root %))
                         (= (:determination/authority-root determination)
                            (:assessment/authority-root %)))
                   assessments))
      (conj :assessment-binding-mismatch))))

;; ── Receipt ─────────────────────────────────────────────────────────────────

(defn- receipt-body [transition determination policy signers]
  {:artifact/schema receipt-schema
   :receipt/transition-root (:transition/root transition)
   :receipt/successor-adjudicator-root (:transition/successor-adjudicator-root transition)
   :receipt/determination-root (:determination/root determination)
   :receipt/policy-root (policy-root policy)
   :receipt/decision :accepted
   :receipt/attestor-key-ids (vec (sort (map :authority/key-id signers)))})

(defn build-receipt
  [transition determination policy signers]
  (let [body (receipt-body transition determination policy signers)]
    (assoc body :receipt/root (hash-ref :prf-authority-transition-receipt-v1 body))))

(defn verify-receipt
  "True when `receipt` is exactly the receipt for this transition, determination
   and policy, with its root recomputing from its content. The attestor key ids
   are taken from the receipt and must be policy authorities."
  [receipt transition determination policy]
  (let [key-ids (:receipt/attestor-key-ids receipt)
        signers (filter #(contains? (set key-ids) (:authority/key-id %))
                        (:policy/assessment-authorities policy))]
    (boolean
     (and (map? receipt)
          (= (count key-ids) (count signers))
          (seq key-ids)
          (= receipt (build-receipt transition determination policy signers))))))

;; ── Evaluation ──────────────────────────────────────────────────────────────

(defn- fail [decision kind policy errors]
  {:decision decision :accepted? false :transition-kind kind
   :policy/id (:policy/id policy) :errors errors :dimensions {}})

(defn evaluate-signed-authority-transition
  "Evaluate an authority transition on signed independence evidence.

   `request` is an `evaluate-authority-transition` request whose `:policy` also
   names `:policy/attestation-scheme`, `:policy/assessment-authorities` and,
   optionally, `:policy/assessment-threshold`. `:determination` and
   `:attestations` (a vector of envelopes) carry the signed evidence.

   Returns the `evaluate-authority-transition` result, plus, when accepted,
   `:receipt` (see `verify-receipt`) and `:attestors`."
  [{:keys [kind policy determination attestations] :as request}]
  (cond
    (nil? determination) (fail :undetermined kind policy [:missing-signed-determination])
    (empty? attestations) (fail :undetermined kind policy [:no-attestation])
    :else
    (let [verdict (verify-attestations policy determination attestations)]
      (if-not (:verified? verdict)
        (fail :rejected kind policy (:errors verdict))
        (let [errors (binding-errors request determination (:signers verdict))]
          (if (seq errors)
            (fail :rejected kind policy errors)
            (let [result (authority-transition/evaluate-authority-transition request)
                  signed (:determination/result determination)
                  decision (cond (not= :accepted (:decision result)) (:decision result)
                                 (= :independent signed) :accepted
                                 (= :not-independent signed) :rejected
                                 :else :undetermined)
                  accepted? (= :accepted decision)]
              (cond-> (assoc result :decision decision :accepted? accepted?)
                (and (not accepted?) (:accepted? result))
                (update :errors conj :signed-determination-not-independent)
                accepted?
                (assoc :attestors (mapv :authority/key-id (:signers verdict))
                       :receipt (build-receipt (:transition request) determination
                                               policy (:signers verdict)))))))))))
