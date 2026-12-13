(ns resolver-sim.research.research-schema-contract-test
  (:require [clojure.data.json :as json]
            [clojure.test :refer [deftest is]]
            [resolver-sim.research.method-verification :as method-verification]
            [resolver-sim.research.remediation-verification :as remediation]
            [resolver-sim.research.resolution-applicability :as applicability]
            [resolver-sim.research.resolution-lifecycle :as lifecycle]
            [resolver-sim.research.resolution-acceptance-context :as acceptance-context]
            [resolver-sim.research.resolution-readback-v2 :as readback]
            [resolver-sim.research.resolution-view :as readback-v1]))

(defn- schema [filename]
  (json/read-str (slurp (str "framework/schemas/" filename))))

(defn- json-field-names [fields]
  (set (map #(subs (str %) 1) fields)))

(defn- assert-object-contract [document expected path]
  (is (= expected (set (keys (get-in document (conj path "properties"))))))
  (is (= expected (set (get-in document (conj path "required")))))
  (is (false? (get-in document (conj path "additionalProperties")))))

(deftest versioned-schema-top-level-fields-match-the-authoritative-contracts
  (doseq [[filename fields version]
          [["prf-research-resolution-policy.v1.json" lifecycle/policy-fields
            lifecycle/policy-schema]
           ["prf-research-resolution-authority.v1.json" lifecycle/authority-fields
            lifecycle/authority-schema]
           ["prf-research-challenge-intake-event.v1.json" lifecycle/event-fields
            lifecycle/intake-event-schema]
           ["prf-research-challenge-disposition.v1.json" lifecycle/disposition-fields
            lifecycle/disposition-schema]
           ["prf-research-challenge-disposition-manifest.v1.json"
            lifecycle/disposition-manifest-fields lifecycle/disposition-manifest-schema]
           ["prf-research-challenge-disposition-verification.v1.json"
            lifecycle/disposition-verification-fields
            lifecycle/disposition-verification-schema]
           ["prf-research-exception-authority.v1.json"
            lifecycle/exception-authority-fields lifecycle/exception-authority-schema]
           ["prf-research-challenge-accepted-risk.v1.json" lifecycle/exception-fields
            lifecycle/exception-schema]
           ["prf-research-accepted-risk-verification.v1.json"
            lifecycle/accepted-risk-verification-fields
            lifecycle/accepted-risk-verification-schema]
           ["prf-research-resolution-closure-report.v1.json"
            lifecycle/closure-report-fields lifecycle/closure-report-schema]
           ["prf-research-remediation-verification.v1.json" remediation/fields
            remediation/schema]
           ["prf-research-method-verification.v1.json" method-verification/fields
            method-verification/schema]
           ["prf-research-resolution-view.v1.json" readback-v1/view-fields
            readback-v1/schema-version]
           ["prf-research-resolution-view.v2.json" readback/view-fields
            readback/view-schema]
           ["prf-research-resolution-verification-receipt.v1.json"
            readback/receipt-fields readback/receipt-schema]
           ["prf-research-resolution-applicability-policy.v1.json"
            applicability/policy-fields applicability/policy-schema]
           ["prf-research-applicability-authority.v1.json"
            applicability/authority-fields applicability/authority-schema]
           ["prf-research-applicability-observation.v1.json"
            applicability/observation-fields applicability/observation-schema]
           ["prf-research-applicability-assessment.v1.json"
            applicability/assessment-fields applicability/assessment-schema]
           ["prf-research-resolution-acceptance-context.v1.json"
            acceptance-context/profile-fields acceptance-context/schema]]]
    (let [document (schema filename)]
      (assert-object-contract document (json-field-names fields) [])
      (is (= version (get-in document
                             ["properties"
                              (if (= filename "prf-research-resolution-view.v1.json")
                                "schema-version"
                                "schema/version")
                              "const"]))
          (str filename " schema version must match implementation"))))
  (let [document (schema "prf-research-resolution-policy.v1.json")]
    (assert-object-contract document
                            (json-field-names lifecycle/source-fields)
                            ["$defs" "source"])
    (assert-object-contract document
                            (json-field-names lifecycle/key-fields)
                            ["$defs" "key"]))
  (let [rules (get-in (schema "prf-research-resolution-view.v2.json") ["allOf"])]
    (is (= "historically-closed-with-accepted-exceptions"
           (get-in rules [0 "if" "properties" "view/closure-status" "const"])))
    (is (= 1 (get-in rules [0 "then" "properties" "view/exception-roots" "minItems"])))
    (is (= "historically-closed"
           (get-in rules [1 "if" "properties" "view/closure-status" "const"])))
    (is (= 0 (get-in rules [1 "then" "properties" "view/exception-roots" "maxItems"]))))
  (let [document (schema "prf-research-resolution-authority.v1.json")]
    (assert-object-contract document
                            (json-field-names lifecycle/authority-signer-fields)
                            ["$defs" "signer"]))
  (let [document (schema "prf-research-exception-authority.v1.json")]
    (assert-object-contract document
                            (json-field-names lifecycle/exception-signer-fields)
                            ["$defs" "signer"]))
  (let [document (schema "prf-research-applicability-authority.v1.json")]
    (assert-object-contract document
                            (json-field-names applicability/observer-fields)
                            ["$defs" "observer"]))
  (let [document (schema "prf-research-challenge-accepted-risk.v1.json")]
    (assert-object-contract document
                            (json-field-names lifecycle/exception-approval-fields)
                            ["$defs" "approval"]))
  (let [document (schema "prf-research-resolution-verification-receipt.v1.json")]
    (assert-object-contract
     document
     (set (map name readback/required-sub-verdicts))
     ["properties" "receipt/sub-verdicts"])))

(deftest completeness-schema-covers-success-and-failure-forms
  (let [document (schema "prf-research-challenge-completeness.v1.json")]
    (is (= 2 (count (document "oneOf"))))
    (assert-object-contract document
                            (json-field-names lifecycle/completeness-fields)
                            ["$defs" "complete"])
    (assert-object-contract document
                            (json-field-names lifecycle/completeness-report-fields)
                            ["$defs" "not-established"])
    (assert-object-contract document
                            (json-field-names lifecycle/completeness-source-receipt-fields)
                            ["$defs" "receipt"])
    (assert-object-contract document
                            (json-field-names lifecycle/completeness-classified-fields)
                            ["$defs" "classified"])
    (assert-object-contract document
                            (json-field-names lifecycle/completeness-duplicate-fields)
                            ["$defs" "duplicate"])
    (assert-object-contract document
                            (json-field-names lifecycle/completeness-supersession-fields)
                            ["$defs" "supersession"])))

(deftest verified-remediation-requires-committed-effects
  (let [document (schema "prf-research-remediation-verification.v1.json")]
    (is (= #{"corrective-change" "claim-scope-withdrawal"}
           (set (get-in document ["properties" "remediation/outcome-kind" "enum"]))))
    (is (= "verified"
           (get-in document ["allOf" 0 "if" "properties"
                             "remediation/status" "const"])))
    (is (= "#/$defs/root"
           (get-in document ["allOf" 0 "then" "properties"
                             "remediation/expected-effect-root" "$ref"])))
    (is (= "#/$defs/root"
           (get-in document ["allOf" 0 "then" "properties"
                             "remediation/observed-effect-root" "$ref"])))))

(deftest closed-report-schema-requires-a-method-root-and-no-blockers
  (let [document (schema "prf-research-resolution-closure-report.v1.json")
        closed-rule (get-in document ["allOf" 1])
        exception-closed-rule (get-in document ["allOf" 2])
        exception-error (get-in document ["$defs" "exception-error"])
        method-document (schema "prf-research-method-verification.v1.json")]
    (is (= #{"blocked" "closed" "closed-with-accepted-exceptions"}
           (set (get-in document ["properties" "closure/status" "enum"]))))
    (is (= 1 (get-in closed-rule ["then" "properties"
                                  "closure/method-verification-roots" "minItems"])))
    (is (= 0 (get-in closed-rule ["then" "properties" "closure/blockers" "maxItems"])))
    (is (= 1 (get-in exception-closed-rule ["then" "properties"
                                            "closure/accepted-risk-exception-roots" "minItems"])))
    (is (= [{"$ref" "#/$defs/root"} {"type" "null"}]
           (get-in exception-error ["properties"
                                    "accepted-risk-exception-invalid" "oneOf"])))
    (is (= "independent-reimplementation"
           (get-in method-document ["allOf" 0 "then" "properties"
                                    "method/verification-class" "const"])))))
