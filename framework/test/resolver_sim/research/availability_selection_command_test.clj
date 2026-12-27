(ns resolver-sim.research.availability-selection-command-test
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.cli.dispatch :as dispatch]
            [resolver-sim.commands.research :as research]
            [resolver-sim.research.availability-selection :as selection]))

;; ---------------------------------------------------------------------------
;; Fixtures (availability specification section 7, example 05)
;;
;; A, B and C have maximum losses of 30%, 25% and 20%. Split resistance is the
;; mandatory check; A and B satisfy it. The preference minimises loss.

(def ^:private schema "research-candidate-selection-input.v1")

(defn- candidate
  [id value status]
  {:candidate/id id
   :measure {:value value :unit "%"}
   :checks [{:check/id :check/split-resistance :status status}]})

(defn- example-05
  [c-status & {:keys [preference] :or {preference {:minimise :value}}}]
  (cond-> {:schema-version schema
           :question/id :q/example-05
           :unit "%"
           :candidates [(candidate :c/a 30 :satisfied)
                        (candidate :c/b 25 :satisfied)
                        (candidate :c/c 20 c-status)]}
    preference (assoc :preference preference)))

(defn- all-unknown [input]
  (update input :candidates
          (fn [candidates]
            (mapv #(assoc-in % [:checks 0 :status] :unknown) candidates))))

(defn- temp-file [prefix]
  (doto (java.io.File/createTempFile prefix ".edn")
    (.deleteOnExit)))

(defn- write-edn! [value]
  (let [file (temp-file "selection-in")]
    (spit file (pr-str value))
    (.getPath file)))

(defn- fresh-output-path
  "A path that does not exist yet; used to prove a rejected run wrote nothing."
  [prefix]
  (str (System/getProperty "java.io.tmpdir") "/" prefix "-" (System/nanoTime) ".edn"))

(defn- read-output [path]
  (edn/read-string (slurp path)))

(defn- recomputed-root [input]
  (:selection/root (selection/select-candidates input)))

(defn- status-of [written id]
  (some #(when (= id (:candidate/id %)) (:status %)) (:candidates written)))

;; ---------------------------------------------------------------------------
;; Example 05 end to end

(deftest example-05-pending-c-prefers-b
  (let [input (example-05 :unknown)
        in (write-edn! input)
        out (.getPath (temp-file "selection-pending"))
        result (research/availability-select {:input in :output out})
        written (read-output out)]
    (is (= 0 (:exit-code result)))
    (is (= :c/b (:preferred written)))
    (is (= :pending (status-of written :c/c)))
    (is (= :eligible (status-of written :c/b)))
    (testing "written root equals the root recomputed from the same input"
      (is (= (recomputed-root input) (:selection/root written))))
    (testing "reversed candidate order yields the same root"
      (is (= (recomputed-root input)
             (recomputed-root (update input :candidates reverse)))))))

(deftest example-05-unmet-c-excludes-c-and-keeps-b
  (let [input (example-05 :unmet)
        in (write-edn! input)
        out (.getPath (temp-file "selection-unmet"))
        result (research/availability-select {:input in :output out})
        written (read-output out)]
    (is (= 0 (:exit-code result)))
    (is (= :excluded (status-of written :c/c)))
    (is (= :c/b (:preferred written)))
    (is (= (recomputed-root input) (:selection/root written)))))

(deftest example-05-satisfied-c-prefers-c
  (let [input (example-05 :satisfied)
        in (write-edn! input)
        out (.getPath (temp-file "selection-satisfied"))
        result (research/availability-select {:input in :output out})
        written (read-output out)]
    (is (= 0 (:exit-code result)))
    (is (= :eligible (status-of written :c/c)))
    (is (= :c/c (:preferred written)))
    (is (= (recomputed-root input) (:selection/root written)))))

;; ---------------------------------------------------------------------------
;; Exit 1: valid selection without a preferred candidate

(deftest no-preference-declared-exits-one-and-is-written
  (let [input (example-05 :satisfied :preference nil)
        in (write-edn! input)
        out (.getPath (temp-file "selection-no-preference"))
        result (research/availability-select {:input in :output out})
        written (read-output out)]
    (is (= 1 (:exit-code result)))
    (is (nil? (:preferred written)))
    (is (= :unavailable (:ranking written)))
    (is (= (recomputed-root input) (:selection/root written)))))

(deftest no-eligible-candidate-exits-one-with-no-preferred
  (let [input (all-unknown (example-05 :unknown))
        in (write-edn! input)
        out (.getPath (temp-file "selection-no-eligible"))
        result (research/availability-select {:input in :output out})
        written (read-output out)]
    (is (= 1 (:exit-code result)))
    (is (nil? (:preferred written)))
    (is (every? #(= :pending (:status %)) (:candidates written)))
    (is (= (recomputed-root input) (:selection/root written)))))

;; ---------------------------------------------------------------------------
;; Exit 2: rejected input or options

(deftest incompatible-unit-exits-two-and-writes-nothing
  (let [input (assoc-in (example-05 :satisfied) [:candidates 2 :measure :unit] "basis points")
        in (write-edn! input)
        out (fresh-output-path "selection-incompatible")
        printed (with-out-str
                  (let [result (research/availability-select {:input in :output out})]
                    (is (= 2 (:exit-code result)))))]
    (is (re-find #"incompatible-measure" printed))
    (is (not (.exists (java.io.File. out))))))

(deftest invalid-schema-exits-two-and-writes-nothing
  (let [input (assoc (example-05 :satisfied) :schema-version "research-candidate-selection-input.v0")
        in (write-edn! input)
        out (fresh-output-path "selection-schema")]
    (with-out-str
      (is (= 2 (:exit-code (research/availability-select {:input in :output out})))))
    (is (not (.exists (java.io.File. out))))))

(deftest unknown-format-exits-two-and-writes-nothing
  (let [in (write-edn! (example-05 :unknown))
        out (fresh-output-path "selection-format")
        printed (with-out-str
                  (is (= 2 (:exit-code (research/availability-select
                                        {:input in :output out :format "xml"})))))]
    (is (re-find #"--format" printed))
    (is (not (.exists (java.io.File. out))))))

(deftest missing-file-exits-two
  (let [out (fresh-output-path "selection-missing")]
    (with-out-str
      (is (= 2 (:exit-code (research/availability-select
                            {:input (str (System/getProperty "java.io.tmpdir")
                                         "/no-such-selection-" (System/nanoTime) ".edn")
                             :output out})))))
    (is (not (.exists (java.io.File. out))))))

;; ---------------------------------------------------------------------------
;; Text format and dispatch

(deftest text-format-equals-render-text
  (let [input (example-05 :unknown)
        in (write-edn! input)
        out (.getPath (temp-file "selection-text"))
        result (research/availability-select {:input in :output out :format "text"})]
    (is (= 0 (:exit-code result)))
    (is (= (selection/render-text (selection/select-candidates input)) (slurp out)))))

(deftest text-format-no-preference-equals-render-text
  (let [input (example-05 :satisfied :preference nil)
        in (write-edn! input)
        out (.getPath (temp-file "selection-text-none"))
        result (research/availability-select {:input in :output out :format "text"})]
    (is (= 1 (:exit-code result)))
    (is (= (selection/render-text (selection/select-candidates input)) (slurp out)))))

(deftest availability-select-is-dispatched
  (let [input (example-05 :satisfied)
        in (write-edn! input)
        out (.getPath (temp-file "selection-dispatch"))]
    (is (= 0 (dispatch/run ["research" "availability-select" "--input" in "--output" out])))
    (is (= :c/c (:preferred (read-output out))))))
