(ns resolver-sim.protocols.signed-authority-transition-test
  (:require [buddy.core.codecs :as codecs]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.protocols.authority-transition-reference :as reference]
            [resolver-sim.protocols.signed-authority-transition :as sut]
            [resolver-sim.research.interactions :as interactions])
  (:import [java.security KeyPairGenerator]))

(defn- root [x] (str "sha256:" (hc/domain-hash :evidence-record {:x x})))
(defn- principal [ref] {:principal/kind :opaque-id :principal/ref ref})

(defn- keypair [] (.generateKeyPair (KeyPairGenerator/getInstance "Ed25519")))

(defn- raw-public-hex [kp]
  (let [encoded (.getEncoded (.getPublic kp))]
    (codecs/bytes->hex (java.util.Arrays/copyOfRange encoded 12 (alength encoded)))))

(defn- authority [id kp status]
  {:authority/id id :authority/key-id (str id "-key")
   :authority/public-key (raw-public-hex kp) :authority/status status})

(defn- policy-for [authorities & {:keys [threshold] :or {threshold 1}}]
  {:policy/id :test/signed-authority-transition
   :policy/require-independence-from #{:predecessor :parties :infrastructure}
   :policy/attestation-scheme :ed25519-threshold
   :policy/assessment-authorities authorities
   :policy/assessment-threshold threshold})

(defn- signed-case
  "A signed, accepted-by-construction request, plus the keys that signed it.
   `opts`: `:successor-principal`, `:kind`, `:relationships`, `:drop` (principal
   whose assessment is withheld) and `:result` (the authority's finding)."
  [{:keys [successor-principal kind relationships drop result signer]
    :or {successor-principal "adjudicator-l1" kind :appeal result :independent}}]
  (let [kp (or (:keypair signer) (keypair))
        authority (or (:authority signer) (authority "assessor" kp :active))
        policy (policy-for [authority])
        case (reference/reference-case {:kind kind :successor-principal successor-principal
                                        :policy-root (sut/policy-root policy)
                                        :authority-root (sut/authority-root authority)})
        case (cond-> (assoc case :policy policy :relationships (or relationships []))
               drop (update :assessments
                            (fn [as] (vec (remove #(contains? (set (:assessment/principal-refs %)) drop) as)))))
        determination (sut/build-determination case authority result)]
    {:case (assoc case :determination determination
                  :attestations [(sut/sign-determination determination authority (.getPrivate kp))])
     :authority authority :keypair kp}))

(defn- decide [{:keys [case]}] (sut/evaluate-signed-authority-transition case))

(deftest successful-escalation-is-accepted-with-a-verifiable-receipt
  (doseq [kind [:escalation :appeal]]
    (let [{:keys [case] :as s} (signed-case {:kind kind})
          result (decide s)]
      (is (= :accepted (:decision result)) (pr-str (:errors result)))
      (is (= ["assessor-key"] (:attestors result)))
      (is (sut/verify-receipt (:receipt result) (:transition case) (:determination case)
                              (:policy case))))))

(deftest receipt-is-bound-to-its-transition-determination-and-policy
  (let [{:keys [case] :as s} (signed-case {})
        receipt (:receipt (decide s))
        other (signed-case {:successor-principal "adjudicator-l2"})]
    (is (not (sut/verify-receipt (assoc receipt :receipt/decision :rejected)
                                 (:transition case) (:determination case) (:policy case))))
    (is (not (sut/verify-receipt receipt (get-in other [:case :transition])
                                 (:determination case) (:policy case)))
        "another transition")
    (is (not (sut/verify-receipt receipt (:transition case)
                                 (get-in other [:case :determination]) (:policy case)))
        "another determination")
    (is (not (sut/verify-receipt (assoc receipt :receipt/successor-adjudicator-root (root :x))
                                 (:transition case) (:determination case) (:policy case))))))

(deftest rejection-scenarios-are-rejected-on-signed-evidence
  (testing "successor is the predecessor"
    (let [s (signed-case {:successor-principal "adjudicator-l0"})]
      (is (= :rejected (:decision (decide s))))))
  (testing "successor is a dispute participant"
    (let [s (signed-case {:successor-principal "buyer"})]
      (is (= :rejected (:decision (decide s))))))
  (testing "verified disqualifying relationship with a party"
    (let [base (signed-case {})
          s (signed-case {:relationships [(interactions/build-relationship
                                           {:type :financial-interest
                                            :subjects [(principal "adjudicator-l1") (principal "seller")]
                                            :activity-root (get-in base [:case :transition :transition/subject-root])
                                            :provenance :adjudicated
                                            :evidence-roots [(root :evidence)] :status :verified
                                            :determination-root (root :determination)})]})]
      (is (= :rejected (:decision (decide s))))))
  (testing "shared infrastructure conflict"
    (let [base (signed-case {})
          subject (get-in base [:case :transition :transition/subject-root])
          s (signed-case {:relationships [(interactions/build-relationship
                                           {:type :common-control
                                            :subjects [(principal "adjudicator-l1")
                                                       (principal "sequencer-operator")]
                                            :activity-root subject :provenance :adjudicated
                                            :evidence-roots [(root :infra)] :status :verified
                                            :determination-root (root :determination)})]})]
      (is (= :rejected (:decision (decide s)))))))

(deftest insufficient-evidence-is-undetermined
  (testing "an assessment for one party is withheld, but the signed set is consistent"
    (let [s (signed-case {:drop "buyer"})
          result (decide s)]
      (is (= :undetermined (:decision result)))
      (is (not (:accepted? result)))))
  (testing "no signed determination"
    (is (= :undetermined
           (:decision (sut/evaluate-signed-authority-transition
                       (dissoc (:case (signed-case {})) :determination :attestations))))))
  (testing "a determination without attestations"
    (is (= :undetermined
           (:decision (sut/evaluate-signed-authority-transition
                       (assoc (:case (signed-case {})) :attestations []))))))
  (testing "the authority itself reports the finding as unresolved"
    (let [result (decide (signed-case {:result :independence-unresolved}))]
      (is (= :undetermined (:decision result)))
      (is (nil? (:receipt result))))))

(deftest a-signed-not-independent-finding-rejects-even-over-clean-assessments
  (let [result (decide (signed-case {:result :not-independent}))]
    (is (= :rejected (:decision result)))
    (is (nil? (:receipt result)))))

(deftest forged-or-unauthorised-signatures-are-rejected
  (let [{:keys [case authority]} (signed-case {})
        envelope (first (:attestations case))]
    (testing "tampered signature value"
      (let [bad (assoc-in envelope [:signature :value] (apply str (repeat 128 "0")))
            result (sut/evaluate-signed-authority-transition (assoc case :attestations [bad]))]
        (is (= :rejected (:decision result)))
        (is (some #{:invalid-signature} (:errors result)))))
    (testing "signed by a key that is not a policy authority"
      (let [rogue (keypair)
            forged (sut/sign-determination (:determination case)
                                           (assoc authority :authority/key-id "rogue-key")
                                           (.getPrivate rogue))
            result (sut/evaluate-signed-authority-transition (assoc case :attestations [forged]))]
        (is (= :rejected (:decision result)))
        (is (some #{:unauthorised-signer} (:errors result)))))
    (testing "key-id of a real authority but another private key"
      (let [rogue (keypair)
            forged (sut/sign-determination (:determination case) authority (.getPrivate rogue))
            result (sut/evaluate-signed-authority-transition (assoc case :attestations [forged]))]
        (is (= :rejected (:decision result)))
        (is (some #{:invalid-signature} (:errors result)))))
    (testing "a revoked authority"
      (let [revoked (assoc-in case [:policy :policy/assessment-authorities 0 :authority/status] :revoked)
            result (sut/evaluate-signed-authority-transition revoked)]
        (is (= :rejected (:decision result)))))
    (testing "signature over a different determination"
      (let [other (signed-case {})
            result (sut/evaluate-signed-authority-transition
                    (assoc case :attestations (get-in other [:case :attestations])))]
        (is (= :rejected (:decision result)))))))

(deftest a-determination-must-bind-this-transition-policy-and-evidence
  (let [{:keys [case] :as first-case} (signed-case {})
        other (:case (signed-case {:successor-principal "adjudicator-l2" :signer first-case}))]
    (testing "a signed determination for another transition cannot be replayed"
      (let [replay (assoc case :determination (:determination other)
                          :attestations (:attestations other))]
        (is (= :rejected (:decision (sut/evaluate-signed-authority-transition replay))))))
    (testing "a different policy changes the policy root, so the signature no longer applies"
      (let [changed (assoc-in case [:policy :policy/id] :test/other)
            result (sut/evaluate-signed-authority-transition changed)]
        (is (= :rejected (:decision result)))
        (is (some #{:determination-binding-mismatch :assessment-binding-mismatch} (:errors result)))))
    (testing "an omitted relationship (evidence root) is detected"
      (let [subject (get-in case [:transition :transition/subject-root])
            with-conflict (:case (signed-case
                                  {:relationships [(interactions/build-relationship
                                                    {:type :common-control
                                                     :subjects [(principal "adjudicator-l1")
                                                                (principal "sequencer-operator")]
                                                     :activity-root subject :provenance :adjudicated
                                                     :evidence-roots [(root :infra)] :status :verified
                                                     :determination-root (root :determination)})]}))
            hidden (assoc with-conflict :relationships [])
            result (sut/evaluate-signed-authority-transition hidden)]
        (is (= :rejected (:decision result)))
        (is (some #{:determination-binding-mismatch} (:errors result)))))
    (testing "a determination whose content was edited after signing"
      (let [edited (assoc-in case [:determination :determination/party-refs] ["someone-else"])
            result (sut/evaluate-signed-authority-transition edited)]
        (is (= :rejected (:decision result)))))
    (testing "assessments the authority did not sign over"
      (let [extra (update case :assessments conj
                          (first (:assessments (reference/reference-case {}))))]
        (is (= :rejected (:decision (sut/evaluate-signed-authority-transition extra))))))))

(deftest threshold-and-scheme-extension-point
  (let [kp1 (keypair) kp2 (keypair)
        a1 (authority "a1" kp1 :active) a2 (authority "a2" kp2 :active)
        policy (policy-for [a1 a2] :threshold 2)
        case (reference/reference-case {:policy-root (sut/policy-root policy)
                                        :authority-root (sut/authority-root a1)})
        case (assoc case :policy policy)
        determination (sut/build-determination case a1 :independent)
        one (sut/sign-determination determination a1 (.getPrivate kp1))
        two (sut/sign-determination determination a2 (.getPrivate kp2))]
    (is (= :rejected (:decision (sut/evaluate-signed-authority-transition
                                 (assoc case :determination determination :attestations [one]))))
        "one signature does not meet a threshold of two")
    (is (= :accepted (:decision (sut/evaluate-signed-authority-transition
                                 (assoc case :determination determination
                                        :attestations [one two])))))
    (is (= :rejected (:decision (sut/evaluate-signed-authority-transition
                                 (assoc case :determination determination
                                        :attestations [one one]))))
        "the same signer twice counts once")
    (is (= :rejected (:decision (sut/evaluate-signed-authority-transition
                                 (-> case
                                     (assoc-in [:policy :policy/attestation-scheme] :zk-proof)
                                     (assoc :determination determination :attestations [one two])))))
        "an unregistered scheme verifies nothing")))
