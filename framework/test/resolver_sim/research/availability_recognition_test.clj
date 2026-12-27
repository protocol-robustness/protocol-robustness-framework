(ns resolver-sim.research.availability-recognition-test
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.benchmark.researcher-reward :as reward]
            [resolver-sim.cli.dispatch :as dispatch]
            [resolver-sim.commands.research :as research]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.research.availability-recognition :as recognition])
  (:import (java.nio.file Files)
           (java.nio.file.attribute FileAttribute)
           (java.util.concurrent CountDownLatch Callable Executors)))

;; ---------------------------------------------------------------------------
;; Fixtures (availability inputs follow availability_test.clj example 01)

(def ^:private result-root "sha256:result")
(def ^:private dep-root "sha256:dep")

(defn- requirement
  [id root & {:keys [deps points audience independence]
              :or {deps [] points [2] audience :reader/second}}]
  (cond-> {:requirement/id id :artifact/root root :dependencies deps
           :audience audience :points points}
    independence (assoc :independence independence)))

(defn- observation
  [id root point admitted result
   & {:keys [audience observer content-root deps contributor]
      :or {audience :reader/second observer "reader2"}}]
  (cond-> {:event/id id :observer observer :audience audience :artifact/root root
           :observed point :admitted admitted :result result}
    (= :retrieved result) (assoc :content-root (or content-root root))
    (some? deps) (assoc :dependencies-checked deps)
    contributor (assoc :contributor contributor)))

(defn- supply
  [id requirement-id root contributor origin admitted]
  {:event/id id :requirement/id requirement-id :contributor contributor
   :artifact/root root :origin origin :admitted admitted :provenance [:run origin]})

(defn- input
  [requirements & {:keys [effective cutoff supplies observations policy]
                   :or {effective {:window [2 3]} cutoff 9}}]
  (cond-> {:schema-version "research-availability-input.v1" :question/id :q/example
           :requirements requirements :effective effective :cutoff cutoff
           :supplies (vec (or supplies [])) :observations (vec (or observations []))}
    policy (assoc :policy policy)))

(defn- example-01-requirements []
  (vec (concat
        (for [i (range 1 6)]
          (requirement (keyword "r" (str "req-" i)) (str "sha256:r" i)))
        [(requirement :r/req-6 result-root :deps [dep-root])])))

(defn- example-01-baseline []
  (for [i (range 1 6)]
    (observation (keyword "o" (str "obs-" i)) (str "sha256:r" i) 2 2 :retrieved)))

(defn- example-01
  "Five of six checks pass. The second reader retrieves the result and the
   dependency at point 2, admitted at 3."
  [& {:keys [second-reader? supplies extra-observations requirements policy]
      :or {second-reader? true
           supplies [(supply :s/bob :r/req-6 result-root "Bob" "run2" 3)]}}]
  (input (or requirements (example-01-requirements))
         :supplies supplies
         :policy policy
         :observations (concat (example-01-baseline)
                               [(observation :o/r6-first result-root 2 2 :retrieved)]
                               (when second-reader?
                                 [(observation :o/r6-second result-root 2 3 :retrieved
                                               :deps {dep-root true})])
                               extra-observations)))

(def ^:private base-policy-fields
  {:accepted-contribution-types #{:artifact-availability}
   :required-verification #{:verified :claimable}
   :required-claim-statuses #{:availability-satisfied}
   :reward-amount 50
   :reward-currency "credits"
   :split-rules {}
   :duplicate-rule {}
   :conflict-of-interest-rule {}})

(defn- policy-with [overrides]
  (reward/build-policy (merge base-policy-fields overrides)))

(def ^:private policy-a (policy-with {}))

(defn- funding-for [policy & {:as overrides}]
  (merge {:budget-total 50 :slot-amount 50 :requirement-id :r/req-6
          :policy-root (:researcher-reward-policy/root policy)
          :designated-authority "auth-1"
          :winner-rule :first-eligible-atomic-commitment}
         overrides))

(def ^:private authority-root (hash-ref/sha256-ref (apply str (repeat 64 "a"))))

(def ^:private authority-a {:authority/id "auth-1" :authority/root authority-root})

(def ^:private slot-key {:programme "prog-1" :tranche "t1" :slot "s1" :epoch 0})

(defn- request [& {:as overrides}]
  (merge {:policy policy-a
          :funding (funding-for policy-a)
          :opportunity {:open? true :funded-at 1 :programme "prog-1"}
          :availability-input (example-01)
          :contributor "Bob"
          :requirement-id :r/req-6
          :slot-key slot-key
          :authority authority-a
          :challenges []}
         overrides))

(defn- dana-request []
  (request :availability-input
           (example-01 :second-reader? true
                       :supplies [(supply :s/dana :r/req-6 result-root "Dana" "run3" 3)])
           :contributor "Dana"))

;; ---------------------------------------------------------------------------
;; Directory helpers

(defn- fresh-dir []
  (.toFile (Files/createTempDirectory "availability-recognition"
                                      (into-array FileAttribute []))))

(defn- files-in [dir]
  (sort (map #(.getName %) (filter #(.isFile %) (.listFiles dir)))))

(defn- slot-files [dir]
  (filter #(re-matches #"slot-[0-9a-f]{64}\.edn" %) (files-in dir)))

(defn- read-record [dir file-name]
  (edn/read-string (slurp (io/file dir file-name))))

(defn- write-record! [dir file-name record]
  (spit (io/file dir file-name) (pr-str record)))

(defn- write-edn! [file value]
  (spit file (pr-str value))
  (.getPath file))

(defn- temp-file [prefix]
  (doto (java.io.File/createTempFile prefix ".edn")
    (.deleteOnExit)))

;; ---------------------------------------------------------------------------
;; Recognition: conditions

(deftest missing-dependency-recognises-nothing
  (let [dir (fresh-dir)
        result (recognition/recognise (.getPath dir)
                                      (request :availability-input
                                               (example-01 :second-reader? false)))]
    (is (= :ineligible (:status result)))
    (is (false? (:eligible? result)))
    (is (some #{:no-verified-satisfaction-change} (:reasons result)))
    (is (= {:satisfied 5 :total 6} (get-in result [:assessment :coverage])))
    (testing "nothing is written to the store"
      (is (empty? (files-in dir))))))

(deftest second-reader-recognises-one-fifty-unit-obligation
  (let [dir (fresh-dir)
        path (.getPath dir)
        result (recognition/recognise path (request))]
    (is (= :committed (:status result)))
    (is (= "Bob" (get-in result [:receipt :researcher/id])))
    (is (= 50 (get-in result [:receipt :reward/amount])))
    (is (= 1 (count (slot-files dir))))
    (is (= 50 (get-in (read-record dir (first (slot-files dir)))
                      [:obligation :reward/amount])))
    (is (= {:ok? true :errors []} (recognition/verify-store path)))))

(deftest exact-retry-returns-identical-receipt
  (let [dir (fresh-dir)
        path (.getPath dir)
        first-result (recognition/recognise path (request))
        retry (recognition/recognise path (request))]
    (is (= :committed (:status first-result)))
    (is (= :existing (:status retry)))
    (is (= (get-in first-result [:receipt :receipt/root])
           (get-in retry [:receipt :receipt/root])))
    (is (= (:receipt first-result) (:receipt retry)))
    (is (= 1 (count (slot-files dir))))))

(deftest concurrent-claimants-commit-exactly-one-slot
  (dotimes [_ 10]
    (let [dir (fresh-dir)
          path (.getPath dir)
          claims (concat (repeat 4 (request)) (repeat 4 (dana-request)))
          pool (Executors/newFixedThreadPool 8)
          latch (CountDownLatch. 1)
          futures (doall
                   (for [claim claims]
                     (.submit pool
                              ^Callable
                              (reify Callable
                                (call [_]
                                  (.await latch)
                                  (recognition/recognise path claim))))))
          _ (.countDown latch)
          results (mapv #(.get %) futures)
          _ (.shutdown pool)
          winners (filter #(= :committed (:status %)) results)
          winner-receipt (:receipt (first winners))]
      (is (= 1 (count winners)))
      (is (= 1 (count (slot-files dir))))
      (is (every? (fn [r]
                    (case (:status r)
                      :committed true
                      :existing (= winner-receipt (:receipt r))
                      :rejected (and (= :slot-taken (:reason r))
                                     (= winner-receipt (:existing-receipt r)))
                      false))
                  results)))))

(deftest opportunity-funded-after-supply-is-rejected
  (let [dir (fresh-dir)
        result (recognition/recognise (.getPath dir)
                                      (request :opportunity {:open? true :funded-at 4
                                                             :programme "prog-1"}))]
    (is (= :ineligible (:status result)))
    (is (some #{:opportunity-not-funded-before-supply} (:reasons result)))
    (is (empty? (files-in dir)))))

(deftest closed-opportunity-is-rejected
  (let [result (recognition/recognise (.getPath (fresh-dir))
                                      (request :opportunity {:open? false :funded-at 1
                                                             :programme "prog-1"}))]
    (is (= :ineligible (:status result)))
    (is (some #{:opportunity-closed} (:reasons result)))))

(deftest blank-contributor-is-invalid
  (let [result (recognition/recognise (.getPath (fresh-dir)) (request :contributor ""))]
    (is (= :ineligible (:status result)))
    (is (some #{:contributor-invalid} (:reasons result)))))

(deftest unmet-independence-blocks-recognition
  (let [requirements (assoc-in (example-01-requirements) [5 :independence] {:min-origins 2})
        dir (fresh-dir)
        result (recognition/recognise
                (.getPath dir)
                (request :availability-input
                         (example-01 :requirements requirements
                                     :policy {:admitted-origins #{"run2"}})))]
    (is (= :ineligible (:status result)))
    (is (some #{:independence-unmet} (:reasons result)))
    (is (empty? (files-in dir)))))

(deftest self-created-gap-is-rejected
  (let [dir (fresh-dir)
        extra [(observation :o/bob-deny result-root 2 2 :denied :contributor "Bob")]
        result (recognition/recognise
                (.getPath dir)
                (request :availability-input (example-01 :extra-observations extra)))]
    (is (= :ineligible (:status result)))
    (is (false? (:eligible? result)))
    (testing "the contributor's own denial is named as the gap"
      (is (some #{:self-created-gap} (:reasons result))))
    (testing "the denial also leaves the requirement conflicted, not satisfied"
      (is (some #{:conflict-unresolved} (:reasons result))))
    (is (empty? (files-in dir)))))

(deftest contributor-authored-verification-is-conflict-of-interest
  (let [dir (fresh-dir)
        result (recognition/recognise
                (.getPath dir)
                (request :availability-input
                         (example-01 :second-reader? false
                                     :extra-observations
                                     [(observation :o/bob-self result-root 2 3 :retrieved
                                                   :deps {dep-root true}
                                                   :contributor "Bob")])))]
    (is (= :ineligible (:status result)))
    (is (some #{:conflict-of-interest} (:reasons result)))
    (is (empty? (files-in dir)))))

(deftest mirror-copy-of-an-earlier-origin-is-a-duplicate
  (let [result (recognition/recognise
                (.getPath (fresh-dir))
                (request :contributor "Carol"
                         :availability-input
                         (example-01 :supplies [(supply :s/bob :r/req-6 result-root "Bob" "run2" 3)
                                                (supply :s/carol :r/req-6 result-root "Carol" "run2" 4)])))]
    (is (= :ineligible (:status result)))
    (is (some #{:duplicate-submission} (:reasons result)))))

(deftest pending-dispute-holds-without-rejecting
  (let [dir (fresh-dir)
        pending [{:challenge/id :c/one :requirement/id :r/req-6 :status :pending}]
        held (recognition/recognise (.getPath dir) (request :challenges pending))]
    (is (= :held (:status held)))
    (is (true? (:held? held)))
    (is (false? (:eligible? held)))
    (is (some #{:held-pending-dispute} (:reasons held)))
    (is (empty? (files-in dir)))
    (testing "resolving the dispute lets the same contribution commit"
      (let [resolved [{:challenge/id :c/one :requirement/id :r/req-6 :status :resolved}]]
        (is (= :committed (:status (recognition/recognise (.getPath dir)
                                                          (request :challenges resolved)))))))))

;; ---------------------------------------------------------------------------
;; Recognition: funding, authority and budget

(deftest non-designated-authority-is-assessment-only
  (let [dir (fresh-dir)
        result (recognition/recognise
                (.getPath dir)
                (request :authority {:authority/id "other" :authority/root authority-root}))]
    (is (= :assessment-only (:status result)))
    (is (true? (:eligible? result)))
    (is (empty? (slot-files dir)))))

(deftest missing-funding-is-assessment-only
  (let [dir (fresh-dir)
        result (recognition/recognise (.getPath dir) (request :funding nil))]
    (is (= :assessment-only (:status result)))
    (is (empty? (slot-files dir)))))

(deftest budget-cap-admits-one-of-two-slots
  (let [dir (fresh-dir)
        path (.getPath dir)
        first-result (recognition/recognise path (request))
        second-result (recognition/recognise
                       path (request :slot-key (assoc slot-key :slot "s2")))]
    (is (= :committed (:status first-result)))
    (is (= :rejected (:status second-result)))
    (is (= :budget-exceeded (:reason second-result)))
    (is (= 1 (count (slot-files dir))))))

(deftest budget-exactly-covering-two-slots-commits-both
  (let [dir (fresh-dir)
        path (.getPath dir)
        big (funding-for policy-a :budget-total 100)]
    (is (= :committed (:status (recognition/recognise path (request :funding big)))))
    (is (= :committed (:status (recognition/recognise
                                path (request :funding big
                                              :slot-key (assoc slot-key :slot "s2"))))))
    (is (= 2 (count (slot-files dir))))))

(deftest different-policy-root-cannot-expand-an-existing-slot
  (let [dir (fresh-dir)
        path (.getPath dir)
        policy-b (policy-with {:reward-currency "other"})
        _ (is (= :committed (:status (recognition/recognise path (request)))))
        result (recognition/recognise
                path (request :policy policy-b
                              :funding (funding-for policy-b)))]
    (is (= :rejected (:status result)))
    (is (= :slot-binding-mismatch (:reason result)))
    (is (= 1 (count (slot-files dir))))))

;; ---------------------------------------------------------------------------
;; Store verification

(deftest verify-store-accepts-an-untouched-store
  (let [dir (fresh-dir)
        path (.getPath dir)]
    (is (= {:ok? true :errors []} (recognition/verify-store path)))
    (recognition/recognise path (request))
    (recognition/recognise path (request :slot-key (assoc slot-key :slot "s2")))
    (is (= {:ok? true :errors []} (recognition/verify-store path)))))

(deftest tampered-receipt-amount-is-detected
  (let [dir (fresh-dir)
        path (.getPath dir)]
    (recognition/recognise path (request))
    (let [file (first (slot-files dir))
          record (read-record dir file)]
      (write-record! dir file (assoc-in record [:receipt :reward/amount] 60))
      (let [verdict (recognition/verify-store path)]
        (is (false? (:ok? verdict)))
        (is (some #(= {:file file :reason :receipt-root-mismatch} %) (:errors verdict)))))))

(deftest hand-edited-obligation-amount-is-detected
  (let [dir (fresh-dir)
        path (.getPath dir)]
    (recognition/recognise path (request))
    (let [file (first (slot-files dir))
          record (read-record dir file)]
      (write-record! dir file (assoc-in record [:obligation :reward/amount] 60))
      (let [verdict (recognition/verify-store path)]
        (is (false? (:ok? verdict)))
        (is (some #(= {:file file :reason :obligation-invalid} %) (:errors verdict)))))))

(defn- reforge-budget!
  "Rewrite one slot file with a smaller budget and recompute the roots that
   cover it, so only the budget invariant can catch the forgery."
  [dir file budget]
  (let [record (read-record dir file)
        funding (assoc (:funding record) :budget-total budget)
        receipt (-> (:receipt record)
                    (assoc :funding/root (#'recognition/root-of
                                          @#'recognition/funding-domain funding))
                    (dissoc :receipt/root))
        receipt (assoc receipt :receipt/root (#'recognition/receipt-root receipt))]
    (write-record! dir file (assoc record :funding funding :receipt receipt))))

(deftest consistently-forged-budget-is-caught-by-the-budget-invariant
  (let [dir (fresh-dir)
        path (.getPath dir)
        big (funding-for policy-a :budget-total 100)]
    (recognition/recognise path (request :funding big))
    (recognition/recognise path (request :funding big :slot-key (assoc slot-key :slot "s2")))
    (doseq [file (slot-files dir)]
      (reforge-budget! dir file 50))
    (let [verdict (recognition/verify-store path)]
      (is (false? (:ok? verdict)))
      (is (some #(= :budget-exceeded (:reason %)) (:errors verdict))))))

(deftest verify-store-reports-inconsistent-budget-totals
  (let [dir (fresh-dir)
        path (.getPath dir)
        big (funding-for policy-a :budget-total 100)]
    (recognition/recognise path (request :funding big))
    (recognition/recognise path (request :funding big :slot-key (assoc slot-key :slot "s2")))
    (reforge-budget! dir (first (slot-files dir)) 50)
    (let [verdict (recognition/verify-store path)]
      (is (false? (:ok? verdict)))
      (is (some #(= :budget-total-inconsistent (:reason %)) (:errors verdict))))))

(deftest verify-store-reports-a-duplicated-obligation
  (let [dir (fresh-dir)
        path (.getPath dir)]
    (recognition/recognise path (request))
    (let [file (first (slot-files dir))]
      (spit (io/file dir (str "slot-" (apply str (repeat 64 "0")) ".edn"))
            (slurp (io/file dir file)))
      (is (some #(= :duplicate-obligation (:reason %))
                (:errors (recognition/verify-store path)))))))

(deftest verify-store-reports-a-renamed-slot-file
  (let [dir (fresh-dir)
        path (.getPath dir)]
    (recognition/recognise path (request))
    (let [file (first (slot-files dir))]
      (.renameTo (io/file dir file) (io/file dir (str "slot-" (apply str (repeat 64 "0")) ".edn")))
      (is (some #(= :slot-file-name-mismatch (:reason %))
                (:errors (recognition/verify-store path)))))))

(deftest funded-at-is-compared-with-the-earliest-admitted-supply
  (let [dir (fresh-dir)
        supplies [(supply :s/bob-early :r/req-6 result-root "Bob" "run2" 2)
                  (supply :s/bob-late :r/req-6 result-root "Bob" "run5" 5)]
        result (recognition/recognise
                (.getPath dir)
                (request :availability-input (example-01 :supplies supplies)
                         :opportunity {:open? true :funded-at 3 :programme "prog-1"}))]
    (is (= :ineligible (:status result)))
    (is (some #{:opportunity-not-funded-before-supply} (:reasons result)))
    (is (empty? (files-in dir)))))

(deftest funding-for-another-requirement-is-a-binding-mismatch
  (let [dir (fresh-dir)
        result (recognition/recognise (.getPath dir)
                                      (request :funding (funding-for policy-a
                                                                     :requirement-id :r/req-5)))]
    (is (= :rejected (:status result)))
    (is (= :slot-binding-mismatch (:reason result)))
    (is (empty? (slot-files dir)))))

(deftest missing-authority-is-assessment-only
  (let [dir (fresh-dir)
        result (recognition/recognise (.getPath dir) (request :authority nil))]
    (is (= :assessment-only (:status result)))
    (is (= :authority-missing (:reason result)))
    (is (empty? (slot-files dir)))))

(deftest slot-amount-must-equal-the-policy-reward
  (let [dir (fresh-dir)
        result (recognition/recognise (.getPath dir)
                                      (request :funding (funding-for policy-a :slot-amount 40)))]
    (is (= :rejected (:status result)))
    (is (= :slot-amount-mismatch (:reason result)))
    (is (empty? (slot-files dir)))))

(deftest budget-total-must-agree-within-a-programme-tranche
  (let [dir (fresh-dir)
        path (.getPath dir)]
    (is (= :committed (:status (recognition/recognise
                                path (request :funding (funding-for policy-a :budget-total 100))))))
    (let [result (recognition/recognise
                  path (request :funding (funding-for policy-a :budget-total 60)
                                :slot-key (assoc slot-key :slot "s2")))]
      (is (= :rejected (:status result)))
      (is (= :budget-total-mismatch (:reason result)))
      (is (= 1 (count (slot-files dir)))))))

;; ---------------------------------------------------------------------------
;; Command

(deftest command-exit-codes-and-restart
  (let [dir (fresh-dir)
        store (.getPath dir)
        in (write-edn! (temp-file "recognise-in") (request))
        out (.getPath (temp-file "recognise-out"))
        committed (research/availability-recognise {:input in :store store :output out})
        receipt (:receipt (edn/read-string (slurp out)))
        restarted (.getPath (temp-file "recognise-restart"))
        retry (research/availability-recognise {:input in :store store :output restarted})]
    (is (= 0 (:exit-code committed)))
    (testing "a fresh call against only the directory returns the same receipt"
      (is (= 0 (:exit-code retry)))
      (is (= :existing (:status (edn/read-string (slurp restarted)))))
      (is (= receipt (:receipt (edn/read-string (slurp restarted))))))
    (testing "an ineligible contribution exits 1, writes its result and nothing to the store"
      (let [dir2 (fresh-dir)
            in2 (write-edn! (temp-file "recognise-in") (request :availability-input
                                                                (example-01 :second-reader? false)))
            out2 (.getPath (temp-file "recognise-out"))
            result (research/availability-recognise {:input in2 :store (.getPath dir2)
                                                     :output out2})]
        (is (= 1 (:exit-code result)))
        (is (= :ineligible (:status (edn/read-string (slurp out2)))))
        (is (empty? (files-in dir2)))))))

(deftest command-invalid-input-and-missing-store-exit-two
  (let [in (write-edn! (temp-file "recognise-in") (request :funding {:budget-total 50
                                                                     :slot-amount -1}))
        out (str (System/getProperty "java.io.tmpdir")
                 "/recognise-never-" (System/nanoTime) ".edn")]
    (testing "missing --store"
      (let [printed (with-out-str
                      (is (= 2 (:exit-code (research/availability-recognise
                                            {:input in :output out})))))]
        (is (re-find #"--store" printed))))
    (testing "malformed funding"
      (with-out-str
        (is (= 2 (:exit-code (research/availability-recognise
                              {:input in :store (.getPath (fresh-dir)) :output out})))))
      (is (not (.exists (java.io.File. out)))))))

(deftest command-is-dispatched
  (let [dir (fresh-dir)
        in (write-edn! (temp-file "recognise-in") (request))
        out (.getPath (temp-file "recognise-dispatch"))]
    (is (= 0 (dispatch/run ["research" "availability-recognise"
                            "--input" in "--store" (.getPath dir) "--output" out])))
    (is (= :committed (:status (edn/read-string (slurp out)))))))
