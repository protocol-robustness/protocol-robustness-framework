(ns resolver-sim.economics.financial-effects
  "Immutable, versioned effect contracts for the shared financial state (GS-01).

   Each effect type the financial kernel applies has a contract
   `:prf.financial-effect/<type>.v<N>`. A contract fixes the required and
   optional fields, their types, and a semantics id. Its canonical schema root
   is the hash of that definition. The roots are bound into one versioned
   financial profile (`profile`, `profile-root`), and the profile root is what
   the commit path binds into every transition.

   Rules (the contract is the identity of an effect):
   - A contract id, once published, is never redefined. A change of fields,
     types or semantics is a NEW id (`.v2`). `registry-errors` compares the
     registry with the committed `pinned-roots` and reports any id whose root
     moved, so a silent reinterpretation cannot pass.
   - Committed effects carry their contract id. `versioned` stamps an effect
     that omits one with the type's current contract and rejects an effect that
     names a different or unknown contract, or has missing, mistyped or
     unknown fields (fail closed).
   - The existing `economics.effects` contracts and their committed
     `effect-schema-roots` are not touched. `corresponding-existing-contracts`
     documents which existing contract each financial effect corresponds to; it
     is a mapping for adapters, not a reinterpretation of either side.

   Pure: no I/O, no clock."
  (:require [resolver-sim.economics.financial-state :as fs]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]))

(def effect-schema-domain-tag "PRF_FINANCIAL_EFFECT_CONTRACT_V1")
(def profile-domain-tag "PRF_FINANCIAL_PROFILE_V2")
(def profile-id :prf.financial-profile.v1)

(defn- contract
  "A contract definition: required and optional field types and a semantics id."
  [semantics required optional]
  {:semantics semantics :required required :optional optional})

(def contracts
  "Contract id -> definition. IMMUTABLE once published; add `.v2` instead."
  {:prf.financial-effect/inflow.v1
   (contract :financial-state.v1/inflow {:account :any :amount :integer} {})
   :prf.financial-effect/outflow.v1
   (contract :financial-state.v1/outflow {:account :any :amount :integer} {})
   :prf.financial-effect/issue.v1
   (contract :financial-state.v1/issue {:account :any :amount :integer} {})
   :prf.financial-effect/burn.v1
   (contract :financial-state.v1/burn {:account :any :amount :integer} {})
   :prf.financial-effect/move.v1
   (contract :financial-state.v1/move {:from :any :to :any :amount :integer} {})
   :prf.financial-effect/reserve.v1
   (contract :financial-state.v1/reserve {:id :any :account :any :amount :integer}
             {:purpose :any :exclusive? :boolean})
   :prf.financial-effect/release-reservation.v1
   (contract :financial-state.v1/release-reservation {:id :any} {})
   :prf.financial-effect/hold.v1
   (contract :financial-state.v1/hold {:id :any :account :any :amount :integer}
             {:purpose :any :from-reservation :any})
   :prf.financial-effect/top-up-hold.v1
   (contract :financial-state.v1/top-up-hold {:id :any :amount :integer :from :any} {})
   :prf.financial-effect/consume-hold.v1
   (contract :financial-state.v1/consume-hold {:id :any :amount :integer :to :any} {})
   :prf.financial-effect/release-hold.v1
   (contract :financial-state.v1/release-hold {:id :any} {})
   :prf.financial-effect/establish-obligation.v1
   (contract :financial-state.v1/establish-obligation
             {:id :any :debtor :any :creditor :any :amount :integer} {:backing :any})
   :prf.financial-effect/discharge-obligation.v1
   (contract :financial-state.v1/discharge-obligation {:id :any :amount :integer} {})
   :prf.financial-effect/mechanism-state.v1
   (contract :financial-state.v1/mechanism-state
             {:mechanism :keyword :id :any :expected-root :string-or-nil
              :root :string :value :map}
             {})})

(def type->contract
  "Effect type -> the CURRENT contract id for that type."
  {:inflow :prf.financial-effect/inflow.v1
   :outflow :prf.financial-effect/outflow.v1
   :issue :prf.financial-effect/issue.v1
   :burn :prf.financial-effect/burn.v1
   :move :prf.financial-effect/move.v1
   :reserve :prf.financial-effect/reserve.v1
   :release-reservation :prf.financial-effect/release-reservation.v1
   :hold :prf.financial-effect/hold.v1
   :top-up-hold :prf.financial-effect/top-up-hold.v1
   :consume-hold :prf.financial-effect/consume-hold.v1
   :release-hold :prf.financial-effect/release-hold.v1
   :establish-obligation :prf.financial-effect/establish-obligation.v1
   :discharge-obligation :prf.financial-effect/discharge-obligation.v1
   :mechanism-state :prf.financial-effect/mechanism-state.v1})

(defn schema-root
  "Canonical root of one contract definition."
  [definition]
  (ref/sha256-ref (canonical/domain-hash effect-schema-domain-tag definition)))

(defn schema-roots
  "Contract id -> canonical schema root."
  []
  (into (sorted-map) (map (fn [[id d]] [id (schema-root d)])) contracts))

(def pinned-roots
  "The committed schema root of every published contract. Changing a published
   contract changes its root and fails `registry-errors`; publish a new id."
  {:prf.financial-effect/burn.v1
   "sha256:3a0576122424f26b2f0446b4aa790ae2bed1f678139272a22e5fb854bec489d5"
   :prf.financial-effect/consume-hold.v1
   "sha256:60157af00f62f638b6b86ae5b58cf098b60a15a67d3a731240384eafc69e2db3"
   :prf.financial-effect/discharge-obligation.v1
   "sha256:fb8c5029b3185c1686c8435e1039730c3e18b95aa85323b71bc0f269e5104e68"
   :prf.financial-effect/establish-obligation.v1
   "sha256:03eace9c93773ce0c3262911e470b6a4fad60db130dd691feae7490b7d535711"
   :prf.financial-effect/hold.v1
   "sha256:02d01884ae5c1d94077ab6324a552681bd4c8cd269b44da7848aa250e3ddbfd1"
   :prf.financial-effect/inflow.v1
   "sha256:d11d1638c285befd96461a39cd1ee046736f5dad6db7ce7de03a661ab06cb8c6"
   :prf.financial-effect/issue.v1
   "sha256:0cc4537c28b7b98d376cde7da31bdf085c9bc625d2cac95ee5ddba657403b9e6"
   :prf.financial-effect/mechanism-state.v1
   "sha256:b6e5eff09dfe5cd561f24d79f241caf8a7e2d06af63f4b73ff220643c2bcc37a"
   :prf.financial-effect/move.v1
   "sha256:91b3ba12ac1deaae394c9a4be35b31e55cd44ae01888c7e679eaf6dd6b53ef9f"
   :prf.financial-effect/outflow.v1
   "sha256:6f062a66801a56b569feddfa9795b042ab6f8892f3522f35e936a2a806d5831c"
   :prf.financial-effect/release-hold.v1
   "sha256:cee0de5341532f4b4a29fa2f3a011a3aced13603a8ac1f0d0af8ce588f50251a"
   :prf.financial-effect/release-reservation.v1
   "sha256:f9f42398f2437763cb5a774dc277398f4821fb9c2b6bee830ea6a83e02f566b0"
   :prf.financial-effect/reserve.v1
   "sha256:184dc02fc09162f2d75b8e0dfefec30459bbfedea74d521f28793111e3f055b0"
   :prf.financial-effect/top-up-hold.v1
   "sha256:826c03678f8e12cbbf1366bbcab3a7e028da5e547c7e00ed8b58ad04508c91cc"})

(defn profile
  "The versioned financial profile: the state schema and every contract root."
  []
  {:profile/schema "prf/financial-profile.v1"
   :profile/id profile-id
   :profile/state-schema fs/schema
   :profile/effects (schema-roots)})

(defn profile-root []
  (ref/sha256-ref (canonical/domain-hash profile-domain-tag (profile))))

(defn registry-errors
  "Differences between the registry and the committed pins. Empty when every
   published contract is unchanged and none is unpinned."
  []
  (let [now (schema-roots)]
    (vec (concat
          (for [[id root] pinned-roots
                :when (not= root (get now id))]
            {:error (if (contains? now id) :contract-root-changed :contract-removed) :contract id})
          (for [id (keys now) :when (not (contains? pinned-roots id))]
            {:error :contract-unpinned :contract id})
          (for [[type id] type->contract :when (not (contains? contracts id))]
            {:error :type-without-contract :type type})
          (for [type fs/effect-types :when (not (contains? type->contract type))]
            {:error :type-without-contract :type type})))))

(def corresponding-existing-contracts
  "Informational. For adapters that bridge the financial effects to the
   existing `economics.effects` contracts. Neither side is redefined."
  {:inflow [:prf.effect/balance-credit.v1]
   :hold [:prf.effect/custody-held-adjustment.v2 "add-held"]
   :top-up-hold [:prf.effect/custody-held-adjustment.v2 "add-held"]
   :consume-hold [:prf.effect/custody-held-adjustment.v2 "finalize-released" "refund-held"]
   :establish-obligation [:prf.effect/obligation-create.v2]})

;; ---------------------------------------------------------------------------
;; Validation
;; ---------------------------------------------------------------------------

(defn- type-ok? [tag v]
  (case tag
    :any (some? v)
    :integer (integer? v)
    :keyword (keyword? v)
    :string (string? v)
    :string-or-nil (or (nil? v) (string? v))
    :boolean (boolean? v)
    :map (map? v)
    false))

(defn validate
  "{:valid? bool :violations [...]} for one effect against its contract. An
   effect with no `:effect/contract` is judged against its type's current
   contract; one naming a different contract is invalid."
  [effect]
  (let [type (:effect/type effect)
        expected (get type->contract type)
        named (:effect/contract effect)
        id (or named expected)
        definition (get contracts id)
        violation (fn [v] {:violation v :effect-type type :contract id})]
    (cond
      (nil? expected) {:valid? false :violations [(violation :unknown-effect-type)]}
      (and named (not= named expected)) {:valid? false :violations [(violation :wrong-contract)]}
      (nil? definition) {:valid? false :violations [(violation :unknown-contract)]}
      :else
      (let [{:keys [required optional]} definition
            allowed (into #{:effect/type :effect/contract} (concat (keys required) (keys optional)))
            missing (remove #(contains? effect %) (keys required))
            mistyped (concat (for [[k tag] required :when (and (contains? effect k)
                                                               (not (type-ok? tag (get effect k))))] k)
                             (for [[k tag] optional :when (and (contains? effect k)
                                                               (not (type-ok? tag (get effect k))))] k))
            unknown (remove allowed (keys effect))
            violations (cond-> []
                         (seq missing) (conj (assoc (violation :missing-field) :fields (vec missing)))
                         (seq mistyped) (conj (assoc (violation :mistyped-field) :fields (vec mistyped)))
                         (seq unknown) (conj (assoc (violation :unknown-field) :fields (vec unknown))))]
        {:valid? (empty? violations) :violations violations}))))

(defn versioned
  "Stamp each effect with its contract and validate it. Returns
   {:ok? true :effects [...]} or {:ok? false :index i :violations [...]}."
  [effects]
  (loop [i 0 [effect & more] effects out []]
    (if (= i (count effects))
      {:ok? true :effects out}
      (let [{:keys [valid? violations]} (validate effect)]
        (if-not valid?
          {:ok? false :index i :violations violations}
          (recur (inc i) more
                 (conj out (assoc effect :effect/contract
                                  (get type->contract (:effect/type effect))))))))))
