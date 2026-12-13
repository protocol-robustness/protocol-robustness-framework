(ns resolver-sim.research.api
  "Stable in-tree PRF research contract surface for downstream applications.

   These are direct aliases to the authoritative V1 builders and validators;
   this namespace owns no schemas, hashing rules, or lifecycle semantics. It is
   a package boundary candidate, not yet an independently released package."
  (:require [resolver-sim.benchmark.incentive-model :as incentive-model]
            [resolver-sim.benchmark.research-conclusion :as conclusion]
            [resolver-sim.benchmark.research-analysis :as analysis]
            [resolver-sim.benchmark.research-claim-acceptance :as acceptance]
            [resolver-sim.benchmark.research-claim-lifecycle :as lifecycle]
            [resolver-sim.research.resolution-view :as resolution-view]
            [resolver-sim.research.resolution-lifecycle :as resolution-lifecycle]
            [resolver-sim.research.resolution-acceptance-context :as acceptance-context]
            [resolver-sim.research.dependency-assurance :as dependency]
            [resolver-sim.research.policy-approval :as policy-approval]
            [resolver-sim.research.integer-sum-verifier :as integer-sum-verifier]
            [resolver-sim.research.remediation-verification :as remediation]
            [resolver-sim.research.method-verification :as method-verification]
            [resolver-sim.research.resolution-readback-v2 :as readback-v2]
            [resolver-sim.research.resolution-applicability :as applicability]
            [resolver-sim.hash.reference :as canonical-reference]))

;; Research-result verification and analytical-claim derivation.
(def verify-analysis-output analysis/verify-output)
(def analysis-verification-valid? analysis/verification-valid?)
(def derive-analytical-claim analysis/derive-claim)
(def validate-analytical-claim analysis/validate-claim)

;; Research-conclusion qualification is explanatory and leaves V1 roots intact.
(def qualify-research-conclusion conclusion/qualify-conclusion)
(def build-research-policy-approval policy-approval/build-policy-approval)
(def prepare-research-policy-approval policy-approval/prepare-policy-approval)
(def build-research-policy-approval-ratification-policy
  policy-approval/build-approval-ratification-policy)
(def verify-research-policy-approval policy-approval/verify-policy-approval)
(def research-integer-sum-verifier-root integer-sum-verifier/verifier-root)
(def build-research-integer-sum-evidence integer-sum-verifier/build-evidence)
(def build-research-integer-sum-conclusion integer-sum-verifier/build-fixture-conclusion)
(def build-research-resolution-view resolution-view/build-view)
(def validate-research-resolution-view resolution-view/validate-view)
(def verify-research-remediation remediation/verify-remediation)
(def validate-research-remediation-verification remediation/validate-artifact)
(def replay-research-remediation-verification remediation/verify-artifact)
(def verify-research-method method-verification/verify-method)
(def validate-research-method-verification method-verification/validate-artifact)
(def replay-research-method-verification method-verification/verify-artifact)
(def build-research-resolution-view-v2 readback-v2/build-view)
(def validate-research-resolution-view-v2 readback-v2/validate-view)
(def build-research-resolution-verification-receipt readback-v2/build-receipt)
(def validate-research-resolution-verification-receipt readback-v2/validate-receipt)
(def verify-research-resolution-verification-receipt
  readback-v2/verify-receipt)
(def build-research-applicability-authority applicability/build-observer-authority)
(def validate-research-applicability-authority applicability/validate-observer-authority)
(def build-research-resolution-applicability-policy applicability/build-policy)
(def validate-research-resolution-applicability-policy applicability/validate-policy)
(def sign-research-applicability-observation applicability/sign-observation)
(def derive-research-resolution-applicability applicability/derive-applicability)
(def validate-research-resolution-applicability applicability/validate-assessment)
(def verify-research-resolution-applicability applicability/verify-assessment)

;; Research challenge intake and dispositions are evidence-only. These
;; verifiers neither grant operational authority nor imply external coverage.
(def build-research-resolution-policy resolution-lifecycle/build-policy)
(def verify-research-challenge-completeness
  resolution-lifecycle/verify-challenge-completeness)
(def validate-research-challenge-completeness
  resolution-lifecycle/validate-challenge-completeness)
(def build-research-resolution-authority-set resolution-lifecycle/build-authority-set)
(def build-research-exception-authority-set
  resolution-lifecycle/build-exception-authority-set)
(def sign-research-challenge-disposition resolution-lifecycle/sign-disposition)
(def sign-research-challenge-disposition-manifest
  resolution-lifecycle/sign-disposition-manifest)
(def verify-research-challenge-disposition-set
  resolution-lifecycle/verify-disposition-set)
(def sign-research-accepted-risk-exception
  resolution-lifecycle/sign-accepted-risk-exception)
(def verify-research-accepted-risk-exception
  resolution-lifecycle/verify-accepted-risk-exception)
(def derive-research-resolution-closure-report
  resolution-lifecycle/derive-historical-closure-report)
(def verify-research-resolution-closure-report
  resolution-lifecycle/verify-historical-closure-report)
(def derive-research-independence-aware-acceptance
  acceptance-context/derive-independence-aware-acceptance)
(def validate-research-independence-aware-acceptance
  acceptance-context/validate-independence-aware-acceptance)

;; Research dependency drift is an explanatory report, not a freshness oracle.
(def compare-research-dependency-state dependency/compare-dependency-state)
(def validate-research-dependency-impact-report dependency/validate-impact-report)
(def compare-research-dependency-observations dependency/compare-dependency-observations)
(def validate-research-dependency-observation-comparison
  dependency/validate-dependency-observation-comparison)
(def assess-research-dependency-temporal-applicability
  dependency/assess-observation-temporal-applicability)
(def validate-research-dependency-temporal-assessment
  dependency/validate-temporal-assessment)

;; Authoritative acceptance and lifecycle operations.
(def build-claim-acceptance-policy acceptance/build-policy)
(def validate-claim-acceptance-policy acceptance/validate-policy)
(def build-claim-acceptance acceptance/build-acceptance)
(def validate-claim-acceptance acceptance/validate-acceptance)
(def build-claim-lifecycle-transition lifecycle/build-transition)
(def validate-claim-lifecycle-transition lifecycle/validate-transition)
(def reconstruct-claim-lifecycle lifecycle/reconstruct-research-claim-lifecycle)
(def validate-persisted-claim-lifecycle lifecycle/validate-persisted-state-authoritative)

;; Canonical input contract used by analysis verification.
(def validate-incentive-model incentive-model/validate-model)
(def incentive-model-valid? incentive-model/model-valid?)

;; Compatibility bridge until C2 publishes the canonical reference API.
(def valid-canonical-root-reference? canonical-reference/valid-sha256-ref?)
