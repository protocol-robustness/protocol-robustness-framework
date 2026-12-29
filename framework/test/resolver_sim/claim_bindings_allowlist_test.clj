(ns resolver-sim.claim-bindings-allowlist-test
  "Negative controls for the `:application/manifests` allowlist enforced by
   `scripts.validate-claim-bindings`: `:manifest/owner :application` is honoured
   only for benchmarks the registry lists, and never alongside a PRF-local
   manifest. The positive case is covered by `claim-bindings-test`."
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [scripts.validate-claim-bindings :as sut]))

(def ^:private claim-errors @#'sut/claim-errors)

(def ^:private pack-manifests @#'sut/manifests)

(def ^:private registry (edn/read-string (slurp sut/registry-path)))

(def ^:private allowlist (:application/manifests registry))

(def ^:private owner-error-codes
  #{:application-owner-not-allowlisted :application-owner-but-local-manifest})

(defn- claim-by-id [claim-id]
  (first (filter #(= claim-id (:claim/id %)) (:claims registry))))

(defn- claim-codes-for [c app-manifests]
  (set (map :code (claim-errors (pack-manifests) app-manifests c))))

;; An application-owned binding as registered today (opts out with
;; `:manifest/owner :application`).
(def ^:private claim
  (first (filter #(= :application (:manifest/owner (first (:benchmark/claims %))))
                 (:claims registry))))

(def ^:private benchmark-id (:benchmark/id (first (:benchmark/claims claim))))

(defn- codes [manifests app-manifests]
  (set (map :code (claim-errors manifests app-manifests claim))))

(deftest registered-application-owned-binding-is-allowlisted
  (is (some? claim))
  (is (contains? allowlist benchmark-id))
  (is (not-any? #{:application-owner-not-allowlisted :application-owner-but-local-manifest}
                (codes {} allowlist))))

(deftest application-owner-fails-closed-when-not-allowlisted
  (doseq [[label app-manifests] [["missing key" nil]
                                 ["empty allowlist" {}]
                                 ["other benchmark only" {:benchmark/some-other {:owner "x"}}]]]
    (testing label
      (is (contains? (codes {} app-manifests) :application-owner-not-allowlisted)))))

(deftest application-owner-rejected-with-a-local-manifest
  (let [errors (codes {benchmark-id {:benchmark/id benchmark-id}} allowlist)]
    (is (contains? errors :application-owner-but-local-manifest))
    (is (not (contains? errors :application-owner-not-allowlisted)))))

(deftest phc-0004-to-0008-are-application-owned-and-allowlisted
  (doseq [claim-id ["PHC-0004" "PHC-0005" "PHC-0006" "PHC-0007" "PHC-0008"]
          :let [c (claim-by-id claim-id)]]
    (testing claim-id
      (is (some? c))
      (is (seq (:benchmark/claims c)))
      (doseq [{:benchmark/keys [id] :as binding} (:benchmark/claims c)]
        (is (= :application (:manifest/owner binding)))
        (is (= :benchmark/sew-reversal-slashing-v1 id))
        (is (contains? allowlist id)))
      (is (empty? (filter owner-error-codes (claim-codes-for c allowlist)))))))

(deftest every-application-owned-binding-is-allowlisted
  (doseq [c (:claims registry)
          {:benchmark/keys [id] :as binding} (:benchmark/claims c)
          :when (= :application (:manifest/owner binding))]
    (testing (str (:claim/id c) " " id)
      (is (contains? allowlist id))
      (is (empty? (filter owner-error-codes (claim-codes-for c allowlist)))))))

(deftest opt-out-of-an-unlisted-benchmark-fails-closed
  (let [phc-0004 (claim-by-id "PHC-0004")
        without-reversal (dissoc allowlist :benchmark/sew-reversal-slashing-v1)
        unlisted {:benchmark/id :benchmark/unlisted-v1
                  :claims [:claim/reversal-reviewer-due-process]
                  :manifest/owner :application}]
    (testing "a registered Sew reversal binding is rejected once removed from the allowlist"
      (is (contains? (claim-codes-for phc-0004 without-reversal)
                     :application-owner-not-allowlisted)))
    (testing "a synthetic binding to a benchmark absent from the allowlist is rejected"
      (is (contains? (claim-codes-for (assoc phc-0004 :benchmark/claims [unlisted]) allowlist)
                     :application-owner-not-allowlisted)))))
