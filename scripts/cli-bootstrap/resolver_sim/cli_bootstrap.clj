(ns resolver-sim.cli-bootstrap
  "Minimal AOT bootstrapper for the PRF CLI JAR.
   Only depends on clojure.core and the bundled clojure.edn / clojure.java.io
   — loaded at compile time.
   At runtime, requires resolver-sim.cli.main and dispatches, unless the
   packaged META-INF/prf-runner.edn names an `:entry-ns` (an application host
   such as an application-specific uberjar). The host namespace owns its own wiring and -main."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io])
  (:gen-class))

(defn- runner-entry-ns
  "The `:entry-ns` declared by this JAR's runner marker, or nil."
  []
  (when-let [resource (io/resource "META-INF/prf-runner.edn")]
    (let [marker (edn/read-string (slurp resource))]
      (when-let [entry (:entry-ns marker)]
        (symbol entry)))))

(defn -main
  "Load the entry namespace (resolver-sim.cli.main unless the runner marker
   names a host) and delegate."
  [& args]
  (let [entry (or (runner-entry-ns) 'resolver-sim.cli.main)]
    (require entry)
    (apply (ns-resolve entry '-main) args)))
