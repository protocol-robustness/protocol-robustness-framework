(ns resolver-sim.vcs-test
  "Regression coverage for the dirty? tri-state: clean is false (not nil),
   modified is true, and an unknown VCS state stays nil."
  (:require [clojure.test :refer [deftest is testing]]
            [resolver-sim.vcs :as vcs]))

(deftest jj-clean-reports-false
  (testing "both jj wordings for a clean working copy map to false"
    (is (false? (#'vcs/jj-status->dirty? "The working copy has no changes.\nParent commit: x")))
    (is (false? (#'vcs/jj-status->dirty? "The working copy is clean")))))

(deftest jj-modified-reports-true
  (is (true? (#'vcs/jj-status->dirty? "Working copy changes:\nM src/a.clj\nParent commit: x"))))

(deftest jj-absent-output-is-unknown
  (is (nil? (#'vcs/jj-status->dirty? nil))))

(deftest git-porcelain-tri-state
  (testing "empty porcelain output is clean, not nil"
    (is (false? (#'vcs/git-status->dirty? ""))))
  (testing "any listed entry is dirty"
    (is (true? (#'vcs/git-status->dirty? " M framework/src/resolver_sim/vcs.clj\n"))))
  (testing "no output at all is unknown"
    (is (nil? (#'vcs/git-status->dirty? nil)))))

(deftest dirty-returns-a-boolean-in-this-workspace
  (testing "dirty? is never nil when a VCS is present"
    (is (boolean? (vcs/dirty?)))))
