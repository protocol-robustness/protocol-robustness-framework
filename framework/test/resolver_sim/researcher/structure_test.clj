(ns resolver-sim.researcher.structure-test
  "Structural separation (F10): verification and the publication gate are
   separate namespaces that never reference each other."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]))

(defn- source [ns-path]
  (slurp (io/resource (str "resolver_sim/researcher/" ns-path ".clj"))))

(deftest verify-never-mentions-the-gate
  (is (not (re-find #"researcher\.gate" (source "verify")))))

(deftest gate-never-mentions-verify
  (is (not (re-find #"researcher\.verify" (source "gate")))))
