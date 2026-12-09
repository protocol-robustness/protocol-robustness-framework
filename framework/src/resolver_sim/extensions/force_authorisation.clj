(ns resolver-sim.extensions.force-authorisation
  "Optional force-authorisation extension facade.

   Protocol-owned capabilities are loaded from their owning package manifests
   when explicitly installed on the classpath. PRF core provides no fallback
   protocol capability or semantic declaration."
  (:require [resolver-sim.extensions.manifest :as manifest]
            [resolver-sim.extensions.registry :as registry]))

(def ^:private physical-available?
  (try
    (require '[prf.extensions.force-authorisation.manifest :as physical])
    true
    (catch Throwable _ false)))

(def governed-authority-kind :assurance/governed-authority)
(def governed-authority-id :resolver-sim/three-member-v1)

(def ^:private local-governed-authority-capability
  {:capability/kind governed-authority-kind
   :capability/id governed-authority-id
   :capability/version 1
   :capability/contract-version 1
   :capability/profile :production-governed
   :entrypoint 'resolver-sim.assurance.governed-authority-consumer/verify-governed-authority
   :input-schema :resolver-sim/governed-authority-input.v1
   :output-schema :resolver-sim/governed-authority-report.v1
   :composition-contract {:composition-contract/version 1
                          :composition/input {:schema-ref :resolver-sim/governed-authority-input.v1}
                          :composition/output {:schema-ref :resolver-sim/governed-authority-report.v1}}})

(def ^:private local-governed-authority-package
  {:extension/id :resolver-sim/governed-authority
   :extension/version "1.0.0"
   :extension/api-version 1
   :extension/manifest-version 1
   :extension/capabilities [local-governed-authority-capability]
   :extension/license "Apache-2.0"
   :extension/maintainers ["PRF core"]
   :extension/support-policy :core
   :extension/funding-status :core
   :extension/status {:lifecycle :active :distribution :core
                      :conformance :conformant :reproduction :artifact-replayable
                      :verification :replayed :maintenance :supported
                      :adoption :multi-adapter}})

(defn- resolve-var
  [sym]
  (when physical-available?
    (ns-resolve 'prf.extensions.force-authorisation.manifest sym)))

(defn- var-value
  [resolve-fn sym]
  (when-let [v (resolve-fn sym)]
    (var-get v)))

(def package
  "Protocol-neutral force-authorisation package, when installed."
  (delay (var-value resolve-var 'package)))

(def governed-authority-package
  "Explicit local compatibility provider for development compositions."
  (delay local-governed-authority-package))

(def governed-authority-capability
  "The explicit local compatibility capability descriptor."
  (delay local-governed-authority-capability))

(defn scope-verification-capability
  "Protocol-neutral scope-verification capability, when installed."
  []
  (var-value resolve-var 'scope-verification-capability))

(defn governed-permit-capability
  "Protocol-neutral governed-permit capability, when installed."
  []
  (var-value resolve-var 'governed-permit-capability))

(defn install-governed-authority
  "Install the governed-authority compatibility provider into an extension map."
  [extension-map]
  (registry/register-package extension-map @governed-authority-package))

(defn install
  "Explicitly install the available protocol-neutral force-authorisation package."
  [extension-map]
  (if-let [pkg @package]
    (registry/register-package extension-map pkg)
    (throw (ex-info "protocol-neutral force-authorisation package is unavailable"
                    {:error :extensions/error-force-authorisation-package-unavailable}))))

(defn installed?
  "True only when the explicit extension map contains the protocol-neutral
   scope-verification capability."
  [extension-map]
  (boolean (registry/capability-descriptor
            extension-map :prf/force-authorisation
            :force-authorisation/scope-verification)))

(defn component-root
  "Content-addressed root of the protocol-neutral package manifest, when present."
  []
  (when-let [pkg @package]
    (manifest/package-root pkg)))
