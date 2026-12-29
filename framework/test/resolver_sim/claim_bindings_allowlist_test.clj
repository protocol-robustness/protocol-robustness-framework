(ns resolver-sim.claim-bindings-allowlist-test
  "Negative controls for the `:application/manifests` allowlist enforced by
   `scripts.validate-claim-bindings`: `:manifest/owner :application` is honoured
   only for benchmarks the registry lists, and never alongside a PRF-local
   manifest. The positive case is covered by `claim-bindings-test`."
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [scripts.validate-claim-bindings :as sut]))

(def ^:private claim-errors @#'sut/claim-errors)

(def ^:private registry (edn/read-string (slurp sut/registry-path)))

(def ^:private allowlist (:application/manifests registry))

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
