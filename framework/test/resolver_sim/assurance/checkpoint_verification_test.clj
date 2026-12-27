(ns resolver-sim.assurance.checkpoint-verification-test
  (:require [clojure.java.shell :as shell]
            [clojure.test :refer [deftest is]]))

(deftest historical-july-checkpoint-is-independent-of-worktree
  (let [{:keys [exit out err]}
        (shell/sh "bb" "assurance:verify-checkpoint"
                  "sew-v1x-appeal-bond-correction-2026-07-31")]
    (is (zero? exit) (str out "\n" err))
    (is (.contains out "PROVENANCE-INCOMPLETE"))
    (is (.contains out "scenario-count 7"))))

(deftest worktree-drift-is-reported-separately
  ;; Generic drift detection against a synthetic checkpoint that binds a
  ;; PRF-owned test fixture by sha256 (worktree mode needs no VCS history).
  (let [{:keys [exit out err]}
        (shell/sh "bb" "assurance:check-worktree"
                  "framework/test/fixtures/assurance/synthetic-checkpoint-drifted.edn")]
    (is (not (zero? exit)) (str out "\n" err))
    (is (.contains out "MISMATCH"))
    (is (.contains out "synthetic-scenario.edn"))))

(deftest unmodified-synthetic-checkpoint-is-provenance-incomplete-not-valid
  (let [{:keys [exit out err]}
        (shell/sh "bb" "assurance:check-worktree"
                  "framework/test/fixtures/assurance/synthetic-checkpoint.edn")]
    (is (zero? exit) (str out "\n" err))
    (is (.contains out "PROVENANCE-INCOMPLETE"))
    (is (not (.contains out "VALID")))))

(deftest deployment-checkpoint-is-not-unqualified-pass
  (let [{:keys [exit out err]}
        (shell/sh "bb" "assurance:verify-checkpoint"
                  "sew-v1x-deployment-era")]
    (is (zero? exit) (str out "\n" err))
    (is (.contains out "PROVENANCE-INCOMPLETE"))
    (is (not (.contains out "VALID")))))
