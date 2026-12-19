(ns resolver-sim.simulator.standalone-classpath-ratchet-test
  "Logical-decoupling ratchet (GS-00). A fresh JVM loads only what
   `scenario.simulate` and the reference adapters need, and the number of
   namespaces outside the standalone allowlist (evidence, benchmark, io, yield,
   heavy crypto) must not exceed the pinned ceiling. Lower the ceiling as the
   couplings are cut; never raise it. Opt-in: it starts a JVM (about 15 s) and
   is not in the default test target."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is]])
  (:import (java.util.concurrent TimeUnit)))

(def ceiling
  "Violations at 2026-12-19 after the yield invariants and yield metrics were
   made lazy: evidence 7, io 4, benchmark 2, crypto 11; the risk monitor is resolved through run-scope."
  24)

(deftest the-simulator-closure-does-not-grow
  (let [out (java.io.File/createTempFile "classpath-check" ".out")
        process (.start (doto (ProcessBuilder. ["clojure" "-M:test"
                                                "scripts/simulator/standalone_classpath_check.clj"
                                                "--max" (str ceiling)])
                          (.directory (io/file "."))
                          (.redirectErrorStream true)
                          (.redirectOutput out)))
        finished? (.waitFor process 180 TimeUnit/SECONDS)]
    (when-not finished? (.destroyForcibly process))
    (is finished? "the check finished")
    (is (zero? (.exitValue process)) (str "closure exceeds the ceiling:\n" (slurp out)))
    (.delete out)))
