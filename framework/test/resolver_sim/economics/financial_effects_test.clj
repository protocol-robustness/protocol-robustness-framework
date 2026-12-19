(ns resolver-sim.economics.financial-effects-test
  "Versioned financial effect contracts: golden vectors, compatibility with the
   existing committed effect roots, immutability, and fail-closed validation."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.economics.effects :as existing]
            [resolver-sim.economics.financial-commit :as fc]
            [resolver-sim.economics.financial-effects :as fe]
            [resolver-sim.economics.financial-state :as fs]))

;; Independent golden vectors. These literals are the published identities; if
;; one changes, a contract was reinterpreted and a new version must be issued.
(def golden-schema-roots
  {:prf.financial-effect/burn.v1 "sha256:3a0576122424f26b2f0446b4aa790ae2bed1f678139272a22e5fb854bec489d5"
   :prf.financial-effect/consume-hold.v1 "sha256:60157af00f62f638b6b86ae5b58cf098b60a15a67d3a731240384eafc69e2db3"
   :prf.financial-effect/discharge-obligation.v1 "sha256:fb8c5029b3185c1686c8435e1039730c3e18b95aa85323b71bc0f269e5104e68"
   :prf.financial-effect/establish-obligation.v1 "sha256:03eace9c93773ce0c3262911e470b6a4fad60db130dd691feae7490b7d535711"
   :prf.financial-effect/hold.v1 "sha256:02d01884ae5c1d94077ab6324a552681bd4c8cd269b44da7848aa250e3ddbfd1"
   :prf.financial-effect/inflow.v1 "sha256:d11d1638c285befd96461a39cd1ee046736f5dad6db7ce7de03a661ab06cb8c6"
   :prf.financial-effect/issue.v1 "sha256:0cc4537c28b7b98d376cde7da31bdf085c9bc625d2cac95ee5ddba657403b9e6"
   :prf.financial-effect/mechanism-state.v1 "sha256:b6e5eff09dfe5cd561f24d79f241caf8a7e2d06af63f4b73ff220643c2bcc37a"
   :prf.financial-effect/move.v1 "sha256:91b3ba12ac1deaae394c9a4be35b31e55cd44ae01888c7e679eaf6dd6b53ef9f"
   :prf.financial-effect/outflow.v1 "sha256:6f062a66801a56b569feddfa9795b042ab6f8892f3522f35e936a2a806d5831c"
   :prf.financial-effect/release-hold.v1 "sha256:cee0de5341532f4b4a29fa2f3a011a3aced13603a8ac1f0d0af8ce588f50251a"
   :prf.financial-effect/release-reservation.v1 "sha256:f9f42398f2437763cb5a774dc277398f4821fb9c2b6bee830ea6a83e02f566b0"
   :prf.financial-effect/reserve.v1 "sha256:184dc02fc09162f2d75b8e0dfefec30459bbfedea74d521f28793111e3f055b0"
   :prf.financial-effect/top-up-hold.v1 "sha256:826c03678f8e12cbbf1366bbcab3a7e028da5e547c7e00ed8b58ad04508c91cc"})

(def golden-profile-root
  "sha256:33aef7ac520153c38b61d99844f48755c3ac07bf566b9919e521828ef8ed0998")

;; The committed roots of the pre-existing economics effect contracts. The
;; financial contracts must not move them.
(def golden-existing-roots
  {:prf.effect/balance-credit.v1 "67de74830ed2fc9f37f5a8817f583dc6c7dcfde7b1e99d2f8820ad8814db3247"
   :prf.effect/obligation-create.v1 "af2bef5f0f7a6c0ed8d045a5c96cff4058208338a6f2bedb59e56b943d8844ab"
   :prf.effect/obligation-create.v2 "713dc16b64df1b647da5cc0511eb9a0770d359b37e06a19ec4551948f4c6f071"
   :prf.effect/custody-held-adjustment.v1 "084ccc2e6d5de3e52fbea0e9a606d70c520e12ea00913716a92ee98fbdf8bdaf"
   :prf.effect/custody-held-adjustment.v2 "bd7a582856bf5b7cffdeb8b2dfa2fccd0b42f548c36712e4cb734a076a9daa72"})

(deftest published-contract-roots-match-the-golden-vectors
  (is (= golden-schema-roots (into {} (fe/schema-roots))))
  (is (= golden-profile-root (fe/profile-root)))
  (is (= golden-profile-root fc/profile-root) "the commit path binds the versioned profile"))

(deftest existing-effect-contract-roots-are-unchanged
  (is (= golden-existing-roots existing/effect-schema-roots))
  (testing "financial contracts live in their own namespace of ids"
    (is (empty? (filter (set (keys existing/effect-schema-maps)) (keys fe/contracts))))))

(deftest every-kernel-effect-type-has-a-published-pinned-contract
  (is (= fs/effect-types (set (keys fe/type->contract))))
  (is (= (set (vals fe/type->contract)) (set (keys fe/contracts))))
  (is (= (set (keys fe/contracts)) (set (keys fe/pinned-roots))))
  (is (empty? (fe/registry-errors))))

(deftest a-redefined-published-contract-is-detected
  (testing "changing a published definition changes its root and fails the pin"
    (with-redefs [fe/contracts (assoc-in fe/contracts
                                         [:prf.financial-effect/inflow.v1 :required :amount] :string)]
      (is (= [{:error :contract-root-changed :contract :prf.financial-effect/inflow.v1}]
             (fe/registry-errors))))
    (with-redefs [fe/contracts (assoc-in fe/contracts
                                         [:prf.financial-effect/hold.v1 :semantics]
                                         :financial-state.v1/hold-reinterpreted)]
      (is (= :contract-root-changed (:error (first (fe/registry-errors)))))))
  (testing "a new unpinned contract is reported until pinned"
    (with-redefs [fe/contracts (assoc fe/contracts :prf.financial-effect/hold.v2
                                      (fe/contracts :prf.financial-effect/hold.v1))]
      (is (some #{{:error :contract-unpinned :contract :prf.financial-effect/hold.v2}}
                (fe/registry-errors)))))
  (testing "a removed published contract is reported"
    (with-redefs [fe/contracts (dissoc fe/contracts :prf.financial-effect/burn.v1)]
      (is (some #{{:error :contract-removed :contract :prf.financial-effect/burn.v1}}
                (fe/registry-errors))))))

(deftest effects-are-stamped-and-validated-fail-closed
  (let [inflow {:effect/type :inflow :account "alice" :amount 5}]
    (is (= [(assoc inflow :effect/contract :prf.financial-effect/inflow.v1)]
           (:effects (fe/versioned [inflow]))))
    (testing "an effect naming its contract is accepted unchanged"
      (is (:ok? (fe/versioned [(assoc inflow :effect/contract :prf.financial-effect/inflow.v1)]))))
    (doseq [[label effect violation]
            [["unknown type" {:effect/type :mint :account "a" :amount 1} :unknown-effect-type]
             ["wrong contract" (assoc inflow :effect/contract :prf.financial-effect/outflow.v1)
              :wrong-contract]
             ["historical contract id" (assoc inflow :effect/contract :prf.effect/balance-credit.v1)
              :wrong-contract]
             ["missing field" {:effect/type :inflow :account "alice"} :missing-field]
             ["mistyped field" (assoc inflow :amount "5") :mistyped-field]
             ["unknown field" (assoc inflow :memo "x") :unknown-field]
             ["nil optional field" {:effect/type :reserve :id "r" :account "a" :amount 1
                                    :purpose nil} :mistyped-field]]]
      (testing label
        (let [result (fe/versioned [inflow effect])]
          (is (false? (:ok? result)))
          (is (= 1 (:index result)))
          (is (= violation (:violation (first (:violations result))))))))))

(deftest the-commit-path-commits-the-contract-with-the-effect
  (let [ledger (fc/new-ledger (fs/genesis {:accounts {"alice" 10}}))
        r (fc/commit ledger {:operation-id "op-1" :actor "app"
                             :effects [{:effect/type :inflow :account "alice" :amount 5}]})]
    (is (= :committed (:status r)))
    (is (= :prf.financial-effect/inflow.v1 (get-in r [:ledger :log 0 :effects 0 :effect/contract])))
    (testing "stamping is stable, so a replay of the unversioned form is idempotent"
      (is (= :replayed (:status (fc/commit (:ledger r)
                                           {:operation-id "op-1" :actor "app"
                                            :effects [{:effect/type :inflow :account "alice"
                                                       :amount 5}]})))))
    (testing "the stamped and the explicit form are the same intent"
      (is (= :replayed (:status (fc/commit (:ledger r)
                                           {:operation-id "op-1" :actor "app"
                                            :effects [{:effect/type :inflow :account "alice"
                                                       :amount 5 :effect/contract
                                                       :prf.financial-effect/inflow.v1}]})))))
    (testing "an invalid effect is rejected before anything is applied"
      (let [bad (fc/commit ledger {:operation-id "op-2" :actor "app"
                                   :effects [{:effect/type :inflow :account "alice" :amount 5}
                                             {:effect/type :inflow :account "alice" :amount "x"}]})]
        (is (= :rejected (:status bad)))
        (is (= :effect-contract-invalid (:error bad)))
        (is (= 1 (:index bad)))
        (is (= ledger (:ledger bad)))))
    (testing "a log entry stripped of its contract fails independent verification"
      (is (:valid? (fc/verify (:ledger r))))
      (is (not (:valid? (fc/verify (update-in (:ledger r) [:log 0 :effects 0]
                                              dissoc :effect/contract)))))
      (is (not (:valid? (fc/verify (assoc-in (:ledger r) [:log 0 :effects 0 :effect/contract]
                                             :prf.financial-effect/outflow.v1))))))))

(deftest the-profile-root-is-bound-into-every-transition
  (let [ledger (fc/new-ledger (fs/genesis {:accounts {"alice" 10}}))
        r (fc/commit ledger {:operation-id "op-1" :actor "app"
                             :effects [{:effect/type :inflow :account "alice" :amount 5}]})
        transition (first (vals (get-in r [:ledger :transitions])))]
    (is (some #(= golden-profile-root %) (tree-seq coll? seq transition))
        "the committed transition carries the versioned profile root")))
