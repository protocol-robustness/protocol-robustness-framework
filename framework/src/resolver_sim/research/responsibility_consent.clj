(ns resolver-sim.research.responsibility-consent
  "Canonical responsibility consent for research challenge adjudication.

   A responsibility is built with `interactions/build-responsibility`, its
   subject identity is `interactions/responsibility-subject`, and acceptance is
   a signed `subject-decision.v2` admitted only by replaying a pinned,
   checkpointed history through `resolver-sim.assurance.subject-decisions`.
   This namespace supplies only the minimal versioned verifier (the pinned
   validation method) and the signature operations; it holds no key material.

   Verification recomputes every fact it relies on: the subject identity, the
   policy root, each Ed25519 envelope, the authority that signed each decision,
   the verifier's eligibility report for the responsibility, and the checkpoint
   that detects truncation. Caller-supplied reports, heads or roots are not
   trusted."
  (:require [resolver-sim.assurance.subject-decisions :as sd]
            [resolver-sim.benchmark.signing :as signing]
            [resolver-sim.evidence.finalization-signature :as sig]
            [resolver-sim.research.interactions :as interactions])
  (:import [java.util Base64]))

(def verifier-schema "researcher-responsibility-verifier.v1")

(def validation-method
  "The pinned, versioned method the verifier implements. It is hashed into the
   policy's validation root, so any change to the checks changes the root."
  {:schema verifier-schema
   :version 1
   :checks [:subject-identity :principal-and-role :obligation-present
            :scope :validity-window]})

(def validation-root (sd/root verifier-schema validation-method))

(def ^:private obligation :adjudicate-challenge)

(def signature-operations
  {:canonical-public-key
   (fn [pem]
     (let [key (signing/parse-public-key-content pem)]
       (str "-----BEGIN PUBLIC KEY-----\n"
            (.encodeToString (Base64/getEncoder) (.getEncoded key))
            "\n-----END PUBLIC KEY-----\n")))
   :build-envelope sig/build-envelope*
   :verify-envelope
   (fn [profile envelope pem]
     (sig/verify-envelope* profile envelope (signing/parse-public-key-content pem)))})

(defn- full-responsibility [subject]
  (assoc (:responsibility/body subject) :responsibility/root (:responsibility/root subject)))

(defn verifier
  "Build the responsibility verifier for one evaluation point. The returned
   function derives its report from the subject alone; `as-of` is the evaluation
   time against which the validity window is checked, and `scope` must equal the
   policy scope. The validation root is attached as metadata because
   `subject-decisions` compares it with the pinned policy."
  [{:keys [as-of scope]}]
  (with-meta
    (fn [subject]
      (let [responsibility (full-responsibility subject)
            principal-ref (get-in responsibility [:responsibility/principal :principal/ref])
            from (:responsibility/valid-from responsibility)
            until (:responsibility/valid-until responsibility)
            identity-ok? (= (:responsibility/root responsibility)
                            (interactions/responsibility-root responsibility))
            window-ok? (and (integer? as-of)
                            (or (nil? from) (<= from as-of))
                            (or (nil? until) (< as-of until)))
            principal-ok? (and (= :reviewer (:responsibility/role responsibility))
                               (string? principal-ref) (seq principal-ref))
            obligation-ok? (some #{obligation} (:responsibility/obligations responsibility))]
        {:verified? identity-ok?
         :eligible? (boolean (and identity-ok? window-ok? principal-ok? obligation-ok?))
         :scope scope
         :evidence/root (:responsibility/activity-root responsibility)}))
    {:validation/root validation-root}))

(defn build-policy
  "Pin the consent policy. Reviewer and ratifier keys are supplied as PEM
   content and canonicalised by the signature operations."
  [{:keys [scope reviewer ratifier]}]
  (sd/policy signature-operations
             {:domain :prf/research :purpose :prf/accountability :scope scope
              :subject-schema "researcher-responsibility.v1"
              :validation-root validation-root
              :reviewer reviewer :ratifier ratifier}))

(defn responsibility-from-fields
  "Build the canonical responsibility from its declared fields. The policy root
   is taken from the pinned consent policy, never from the caller's record."
  [{:keys [activity-root policy-root principal role scope obligations
           valid-from valid-until predecessor-root]}]
  (interactions/build-responsibility
   {:activity-root activity-root :policy-root policy-root :principal principal
    :role role :scope scope :obligations obligations
    :valid-from valid-from :valid-until valid-until
    :predecessor-root predecessor-root}))

(defn accept-responsibility
  "Generate a consent history for one responsibility by signing an acceptance
   with `private-key` (a loaded key object). This is the canonical generator
   used to regenerate fixtures; the reference itself only verifies histories."
  [{:keys [policy responsibility private-key as-of]}]
  (let [subject (interactions/responsibility-subject responsibility)
        subjects {(:artifact/root subject) subject}
        v (verifier {:as-of as-of :scope (:scope policy)})
        state (sd/initial-state signature-operations policy)
        request (sd/decision policy state v subject :accept)
        signed (sd/sign-decision signature-operations request private-key)
        history (sd/append signature-operations policy v subjects [] signed)]
    {:subject subject :history history}))

(defn verify-consent
  "Admit a responsibility consent. Returns `{:status :accepted ...}` only when
   every check passes; otherwise returns `{:status :rejected :reason ...}` with a
   typed reason. Nothing is trusted from the supplied consent except the bytes
   it commits to.

   consent: {:policy pinned-policy-artifact
             :history subject-decision history
             :checkpoint {:history/root .. :sequence ..}}
   responsibility: the canonical responsibility the consent must accept."
  [{:keys [consent responsibility as-of]}]
  (let [policy (:policy consent)
        fail (fn [reason] {:status :rejected :reason reason})]
    (try
      (let [expected-policy (build-policy {:scope (:scope policy)
                                           :reviewer (:reviewer policy)
                                           :ratifier (:ratifier policy)})]
        (cond
          (not= (:artifact/root expected-policy) (:artifact/root policy))
          (fail :policy-root-not-reproduced)

          (not= (:responsibility/policy-root responsibility) (:artifact/root policy))
          (fail :responsibility-policy-mismatch)

          :else
          (let [subject (interactions/responsibility-subject responsibility)
                subjects {(:artifact/root subject) subject}
                v (verifier {:as-of as-of :scope (:scope policy)})
                state (sd/reconstruct-at signature-operations policy v subjects
                                         (:history consent) (:checkpoint consent))
                accepted (get-in state [:decisions (:artifact/root subject)])
                ok? (interactions/accepted-responsibility? state responsibility)]
            (if ok?
              {:status :accepted
               :responsibility/root (:responsibility/root responsibility)
               :subject/root (:artifact/root subject)
               :policy/root (:artifact/root policy)
               :history/sequence (:sequence state)
               :history/root (:history/root state)
               :decision/root (:artifact/root accepted)
               :authority/id (:authority/id accepted)}
              (fail :acceptance-not-established)))))
      (catch clojure.lang.ExceptionInfo e
        (fail (or (some-> (ex-message e) keyword) :verification-failed)))
      (catch Exception _
        (fail :verification-failed)))))
