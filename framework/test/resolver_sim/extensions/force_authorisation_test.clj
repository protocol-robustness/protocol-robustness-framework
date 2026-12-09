(ns resolver-sim.extensions.force-authorisation-test
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.extensions.force-authorisation :as fa]
            [resolver-sim.extensions.registry :as reg]
            [resolver-sim.extensions.manifest :as manifest]
            [resolver-sim.extensions.resolution :as resolution]))

(def schemas
  {:resolver-sim/governed-authority-input.v1 "sha256:authority-input"
   :resolver-sim/governed-authority-report.v1 "sha256:authority-report"
   :prf/force-authorisation-scope.v1 "sha256:scope-input"
   :prf/force-authorisation-scope-verification.v1 "sha256:scope-output"
   :prf/governed-force-authorisation-permit-input.v1 "sha256:permit-input"
   :prf/governed-force-authorisation-permit.v1 "sha256:permit-output"
   :force-authorisation/effect-evidence-input.v1 "sha256:effect-input"
   :force-authorisation/effect-evidence-output.v1 "sha256:effect-output"})

(def effect-evidence-capability
  {:capability/kind :force-authorisation/effect-evidence
   :capability/id :held-custody/mutation
   :capability/version 1
   :capability/contract-version 1
   :entrypoint 'prf.extensions.force-authorisation/scope-verification
   :input-schema :force-authorisation/effect-evidence-input.v1
   :output-schema :force-authorisation/effect-evidence-output.v1
   :composition-contract {:composition-contract/version 1
                          :composition/input {:schema-ref :force-authorisation/effect-evidence-input.v1}
                          :composition/output {:schema-ref :force-authorisation/effect-evidence-output.v1}}})

(def effect-evidence-package
  {:extension/id :force-authorisation/effect-evidence
   :extension/version "0.1.0"
   :extension/api-version 1
   :extension/manifest-version 1
   :extension/capabilities [effect-evidence-capability]
   :extension/license "Apache-2.0"
   :extension/maintainers ["PRF core"]
   :extension/support-policy :core
   :extension/funding-status :core
   :extension/status {:lifecycle :active :distribution :core
                      :conformance :conformant :reproduction :artifact-replayable
                      :verification :replayed :maintenance :supported
                      :adoption :multi-adapter}})

(defn register-effect-evidence
  "Register a mock effect-evidence provider into the extension-map."
  [extension-map]
  (reg/register-package extension-map effect-evidence-package))

(deftest protocol-neutral-package-registration-is-explicit
  (let [emap (fa/install (reg/empty-extension-map))
        resolved (resolution/resolve-requested
                  emap [[:prf/force-authorisation
                         :force-authorisation/scope-verification]]
                  {:schemas schemas})]
    (is (fa/installed? emap))
    (is (:valid? resolved))))

(deftest component-identity-commits-capability-identity
  (let [base (fa/component-root)
        cap (fa/scope-verification-capability)
        changed-id (manifest/package-root
                    (assoc @fa/package :extension/capabilities
                           [(assoc cap :capability/id :prf/other-scope-verification)]))
        changed-entrypoint (manifest/package-root
                            (assoc @fa/package :extension/capabilities
                                   [(assoc cap :entrypoint 'prf.extensions.alt/verify-scope)]))]
    (is (not= base changed-id))
    (is (not= base changed-entrypoint))))

(deftest facade-preserves-physical-identity
  (let [physical? @(ns-resolve 'resolver-sim.extensions.force-authorisation 'physical-available?)]
    (testing "capability and package are aligned with physical manifest when available"
      (when physical?
        (is (= @(ns-resolve 'prf.extensions.force-authorisation.manifest 'scope-verification-capability)
               (fa/scope-verification-capability)))
        (is (= @fa/package @(ns-resolve 'prf.extensions.force-authorisation.manifest 'package)))))
    (testing "local governed-authority compatibility provider has an explicit identity"
      (let [governed-cap @fa/governed-authority-capability]
        (is (= :assurance/governed-authority (:capability/kind governed-cap)))
        (is (= :resolver-sim/three-member-v1 (:capability/id governed-cap)))))))
