(ns resolver-sim.capability
  "Host-supplied capabilities.

   PRF does not know which protocol implementation, scenario runner or invariant
   registry a host composes with it. A host supplies them as a map from
   capability key to implementation, either:

   - explicitly, as the `caps` argument of `capability` / `require-capability`; or
   - through the classpath, as one or more `prf/host.edn` resources, each an EDN
     map of capability key -> fully qualified symbol. Maps are merged; on
     conflict the resource found first on the classpath wins. Symbols are
     resolved lazily, at the moment a capability is used, so an unresolvable
     symbol is a missing capability only for the command that needs it.

   A missing capability fails only that command, with
   `{:error/category :missing-capability :capability k :command c}`. Everything
   that does not need it (evidence verification, artifact inspection, replay of
   a host-supplied adapter) keeps working.

   Capability keys in use:
   - `:scenario/run-and-report`           run a scenario or suite and report it
   - `:scenario/suite-summaries`          list known suites
   - `:invariant/run-registry-suite`      run the protocol invariant registry suite
   - `:invariant/validate-all-scenarios!` validate the invariant scenario catalogue
   - `:invariant/scenario-type-registry`  invariant scenario type -> metadata"
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]))

(defn host-capabilities
  "Merged capability map from every `prf/host.edn` resource on the classpath."
  []
  (let [loader (.getContextClassLoader (Thread/currentThread))]
    (reduce (fn [acc url]
              (let [m (with-open [r (java.io.PushbackReader. (io/reader url))]
                        (edn/read r))]
                (merge m acc)))
            {}
            (enumeration-seq (.getResources loader "prf/host.edn")))))

(defn- resolve-implementation [x]
  (cond
    (symbol? x) (when-let [v (requiring-resolve x)] (deref v))
    (var? x) (deref x)
    :else x))

(defn capability
  "The implementation of capability `k`, or nil when no host supplies it.
   `caps` is an optional explicit map; it takes precedence over the classpath."
  ([k] (capability nil k))
  ([caps k]
   (let [declared (if (contains? caps k) (get caps k) (get (host-capabilities) k))]
     (try (resolve-implementation declared)
          (catch java.io.FileNotFoundException _ nil)))))

(defn missing-capability
  "Exception data for a capability the host did not supply."
  [k command]
  {:error/category :missing-capability
   :capability k
   :command command})

(defn require-capability
  "Like `capability`, but throws `:missing-capability` when it is absent."
  ([k command] (require-capability nil k command))
  ([caps k command]
   (or (capability caps k)
       (throw (ex-info (str "Capability " k " is not supplied by the host, so " command
                            " cannot run: the scenario runner is not on the classpath "
                            "(supply it through the explicit capability map or a prf/host.edn resource)")
                       (missing-capability k command))))))
