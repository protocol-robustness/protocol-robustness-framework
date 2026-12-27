(ns resolver-sim.trace-metadata-test
  "Boundary tests for the trace vocabulary extraction.

   Verifies:
   1. Core vocabulary shape — sets of keywords, no SEW-specific terms
   2. Core classifiers and confidence mapping behave as specified

   Sew classifier-output and alias checks live in the Sew integration tests."
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.trace-metadata :as core]))

;; ===========================================================================
;; 1. Core vocabulary shape
;; ===========================================================================

(def ^:private core-collections
  "All vocabulary sets defined in resolver-sim.trace-metadata."
  [#'core/actor-types
   #'core/actor-roles
   #'core/adversary-types
   #'core/adversary-traits
   #'core/transition-types
   #'core/effect-types
   #'core/invariant-category-types
   #'core/scenario-types
   #'core/outcome-types
   #'core/resolution-quality-values
   #'core/resolution-finality-values
   #'core/resolution-timing-values
   #'core/resolution-participation-values
   #'core/resolution-escalation-values
   #'core/resolution-economic-values
   #'core/resolution-failure-values
   #'core/resolution-integrity-values])

(deftest all-core-collections-are-sets
  (doseq [v core-collections]
    (is (set? @v) (str (symbol v) " is not a set"))))

(deftest all-core-collections-contain-only-keywords
  (doseq [v core-collections]
    (is (every? keyword? @v)
        (str (symbol v) " contains non-keyword values"))))

(deftest all-core-collections-have-no-duplicates
  (doseq [v core-collections]
    (is (= (count @v) (count (set @v)))
        (str (symbol v) " contains duplicate values"))))

(deftest no-sew-namespaced-keywords-in-core
  (doseq [v core-collections]
    (is (not-any? #(= (namespace %) "sew") @v)
        (str (symbol v) " contains :sew/... namespaced keywords"))
    ;; Also check for SEW-specific action names as bare keywords
    (is (not-any? #{:create-escrow :raise-dispute :sender-cancel
                    :recipient-cancel :automate-timed-actions
                    :execute-resolution :execute-pending-settlement} @v)
        (str (symbol v) " contains SEW-specific action keywords"))))

;; ===========================================================================
;; 5. Resolution-quality->confidence mapping
;; ===========================================================================

(def ^:private expected-quality->confidence
  "Only resolution-outcome-values have confidence mappings.
   Legacy confidence values (:high-confidence, :low-confidence) return nil."
  {:correct   {:level :high   :status :final      :scope :unbounded}
   :incorrect {:level :low    :status :final      :scope :unbounded}
   :contested {:level nil     :status :provisional :scope :unbounded}
   :unverified {:level nil     :status :provisional :scope :bounded}})

(deftest resolution-quality->confidence-maps-outcome-values
  (doseq [q core/resolution-outcome-values]
    (let [expected (get expected-quality->confidence q)
          actual (core/resolution-quality->confidence q)]
      (is (= expected actual)
          (str "resolution-quality->confidence " q " — expected " expected " got " actual)))))

(deftest resolution-quality->confidence-returns-nil-for-confidence-values
  (doseq [q core/resolution-confidence-legacy-values]
    (is (nil? (core/resolution-quality->confidence q))
        (str "resolution-quality->confidence " q " must return nil — it is a confidence descriptor, not an outcome assessment"))))

(deftest resolution-quality->confidence-unknown-value
  (is (nil? (core/resolution-quality->confidence :unknown-quality))
      "unrecognized quality value must return nil"))

(deftest resolution-quality->confidence-covers-all-outcome-values
  (is (= (set (keys expected-quality->confidence)) core/resolution-outcome-values)
      "Every resolution-outcome-value must have a mapping entry"))

;; ── Classifier tests ──────────────────────────────────────────────────────

(deftest classify-resolution-quality-correct-on-match
  (is (= :correct
         (core/classify-resolution-quality
          {:authoritative-expected-outcome :released
           :actual-outcome :released
           :has-unresolved-dissent? false
           :verification-facts-complete? true}))
      "authoritative match must produce :correct"))

(deftest classify-resolution-quality-incorrect-on-mismatch
  (is (= :incorrect
         (core/classify-resolution-quality
          {:authoritative-expected-outcome :released
           :actual-outcome :refunded
           :has-unresolved-dissent? false
           :verification-facts-complete? true}))
      "authoritative mismatch must produce :incorrect"))

(deftest classify-resolution-quality-contested-on-dissent
  (is (= :contested
         (core/classify-resolution-quality
          {:authoritative-expected-outcome nil
           :actual-outcome :released
           :has-unresolved-dissent? true
           :verification-facts-complete? true}))
      "unresolved dissent without authoritative truth must produce :contested"))

(deftest classify-resolution-quality-unverified-without-facts
  (is (= :unverified
         (core/classify-resolution-quality
          {:authoritative-expected-outcome nil
           :actual-outcome nil
           :has-unresolved-dissent? false
           :verification-facts-complete? false}))
      "insufficient facts must produce :unverified"))

(deftest classify-resolution-quality-no-implicit-correctness
  (is (not= :correct
            (core/classify-resolution-quality
             {:authoritative-expected-outcome nil
              :actual-outcome :released
              :has-unresolved-dissent? false
              :verification-facts-complete? true}))
      "release alone must not imply :correct without authoritative truth"))

(deftest classify-resolution-quality-requires-actual-outcome-with-authoritative
  (is (thrown? Exception
               (core/classify-resolution-quality
                {:authoritative-expected-outcome :released
                 :actual-outcome nil}))
      "authoritative truth without actual outcome must be rejected"))

;; ===========================================================================
;; 4. Compatibility aliases match core values
;; ===========================================================================

