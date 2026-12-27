(ns resolver-sim.research.availability-acceptance-test
  "Second-pass acceptance harness (availability specification section 8).
   Runs the five examples of examples/prf_availability_examples.py through the
   owner commands and modules on persisted files in temporary directories.
   Fresh-process checks spawn JVMs running
   resolver-sim.research.availability-acceptance-worker; races use two such
   JVMs. Every temporary directory is deleted and every spawned process is
   destroyed in a finally block."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [resolver-sim.benchmark.researcher-reward :as reward]
            [resolver-sim.commands.research :as research]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.research.availability :as availability]
            [resolver-sim.research.availability-recognition :as recognition]
            [resolver-sim.research.split-resistance :as split])
  (:import (java.lang Process ProcessBuilder$Redirect)
           (java.nio.file Files)
           (java.nio.file.attribute FileAttribute)
           (java.util ArrayList Collections Random)
           (java.util.concurrent TimeUnit)))

;; ---------------------------------------------------------------------------
;; Fixtures (the data of examples/prf_availability_examples.py)

(def ^:private schema "research-availability-input.v1")
(def ^:private result-root "sha256:result")
(def ^:private dep-root "sha256:dep")
(def ^:private appeal-root "sha256:appeal")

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

(defn- availability-input
  [requirements & {:keys [effective cutoff supplies observations policy]
                   :or {effective {:window [2 3]} cutoff 9}}]
  (cond-> {:schema-version schema :question/id :q/example
           :requirements (vec requirements) :effective effective :cutoff cutoff
           :supplies (vec (or supplies [])) :observations (vec (or observations []))}
    policy (assoc :policy policy)))

;; Example 01: r1..r5 pass at point 2; r6 needs the result and its dependency.
(defn- example-01-requirements []
  (vec (concat
        (for [i (range 1 6)]
          (requirement (keyword "r" (str "req-" i)) (str "sha256:r" i)))
        [(requirement :r/req-6 result-root :deps [dep-root])])))

(defn- example-01-baseline []
  (for [i (range 1 6)]
    (observation (keyword "o" (str "obs-" i)) (str "sha256:r" i) 2 2 :retrieved)))

(defn- example-01
  [& {:keys [second-reader? supplies extra-observations]
      :or {second-reader? true
           supplies [(supply :s/bob :r/req-6 result-root "Bob" "run2" 3)]}}]
  (availability-input (example-01-requirements)
                      :supplies supplies
                      :observations (concat (example-01-baseline)
                                            [(observation :o/r6-first result-root 2 2 :retrieved)]
                                            (when second-reader?
                                              [(observation :o/r6-second result-root 2 3 :retrieved
                                                            :deps {dep-root true})])
                                            extra-observations)))

;; Example 04: one required route; the challenger's denial is admitted on day 5.
(defn- appeal-events []
  [(observation :o/d2 appeal-root 2 2 :retrieved :audience :challenger)
   (observation :o/a5 appeal-root 5 5 :retrieved :audience :author)
   (observation :o/d5 appeal-root 5 8 :denied :audience :challenger)
   (observation :o/d9 appeal-root 9 9 :retrieved :audience :challenger)])

(defn- appeal-input [cutoff]
  (availability-input [(requirement :r/appeal appeal-root :points [2 5] :audience :challenger)]
                      :effective {:window [2 7]} :cutoff cutoff
                      :observations (appeal-events)))

;; Example 03: one payload, three suppliers, two admitted origins.
(defn- example-03-input [root supplies]
  (availability-input [(requirement :r/req-1 root :points [2]
                                    :independence {:min-origins 2})]
                      :policy {:admitted-origins #{"run1" "run2"}}
                      :observations [(observation :o/obs-1 root 2 2 :retrieved)]
                      :supplies supplies))

;; Example 05: candidates 30/25/20 with C unknown, unmet or satisfied.
(defn- candidate [id value status]
  {:candidate/id id :measure {:value value :unit "%"}
   :checks [{:check/id :check/split-resistance :status status}]})

(defn- selection-input [c-status]
  {:schema-version "research-candidate-selection-input.v1"
   :question/id :q/example-05 :unit "%"
   :candidates [(candidate :c/a 30 :satisfied)
                (candidate :c/b 25 :satisfied)
                (candidate :c/c 20 c-status)]
   :preference {:minimise :value}})

;; Recognition fixtures (as in availability_recognition_test).
(def ^:private base-policy-fields
  {:accepted-contribution-types #{:artifact-availability}
   :required-verification #{:verified :claimable}
   :required-claim-statuses #{:availability-satisfied}
   :reward-amount 50
   :reward-currency "credits"
   :split-rules {}
   :duplicate-rule {}
   :conflict-of-interest-rule {}})

(def ^:private policy (reward/build-policy base-policy-fields))

(defn- funding-for [& {:as overrides}]
  (merge {:budget-total 50 :slot-amount 50 :requirement-id :r/req-6
          :policy-root (:researcher-reward-policy/root policy)
          :designated-authority "auth-1"
          :winner-rule :first-eligible-atomic-commitment}
         overrides))

(def ^:private authority-root (hash-ref/sha256-ref (apply str (repeat 64 "a"))))
(def ^:private authority {:authority/id "auth-1" :authority/root authority-root})
(def ^:private slot-key {:programme "prog-1" :tranche "t1" :slot "s1" :epoch 0})

(defn- request [& {:as overrides}]
  (merge {:policy policy
          :funding (funding-for)
          :opportunity {:open? true :funded-at 1 :programme "prog-1"}
          :availability-input (example-01)
          :contributor "Bob"
          :requirement-id :r/req-6
          :slot-key slot-key
          :authority authority
          :challenges []}
         overrides))

(defn- dana-request []
  (request :availability-input
           (example-01 :supplies [(supply :s/dana :r/req-6 result-root "Dana" "run3" 3)])
           :contributor "Dana"))

;; ---------------------------------------------------------------------------
;; Temporary files and directories

(defn- make-temp-dir []
  (.toFile (Files/createTempDirectory "availability-acceptance"
                                      (into-array FileAttribute []))))

(defn- delete-tree! [^java.io.File f]
  (when (.exists f)
    (when (.isDirectory f)
      (doseq [child (.listFiles f)]
        (delete-tree! child)))
    (.delete f)))

(defn- call-with-temp-dir [f]
  (let [dir (make-temp-dir)]
    (try
      (f dir)
      (finally (delete-tree! dir)))))

(defn- path-in [dir file-name]
  (.getPath (io/file dir file-name)))

(defn- persist! [dir file-name value]
  (let [f (io/file dir file-name)]
    (spit f (pr-str value))
    (.getPath f)))

(defn- read-edn-file [path]
  (edn/read-string (slurp path)))

(defn- slot-files [store]
  (let [dir (io/file store)]
    (if (.isDirectory dir)
      (->> (.listFiles dir)
           (filter #(.isFile ^java.io.File %))
           (map #(.getName ^java.io.File %))
           (filter #(re-matches #"slot-[0-9a-f]{64}\.edn" %))
           sort
           vec)
      [])))

;; ---------------------------------------------------------------------------
;; Owner-command runners (in-process adapters)

(defn- run-availability! [dir label input]
  (let [in (persist! dir (str label "-in.edn") input)
        out (path-in dir (str label "-out.edn"))
        r (research/availability {:input in :output out})]
    {:exit-code (:exit-code r)
     :assessment (when (.exists (io/file out)) (read-edn-file out))}))

(defn- run-select! [dir label input]
  (let [in (persist! dir (str label "-in.edn") input)
        out (path-in dir (str label "-out.edn"))
        r (research/availability-select {:input in :output out})]
    {:exit-code (:exit-code r)
     :selection (when (.exists (io/file out)) (read-edn-file out))}))

(defn- recognise-summary
  [{:keys [exit-code result]}]
  {:exit-code exit-code
   :status (:status result)
   :reason (:reason result)
   :receipt-root (get-in result [:receipt :receipt/root])
   :existing-receipt-root (get-in result [:existing-receipt :receipt/root])
   :reward-amount (get-in result [:receipt :reward/amount])})

(defn- run-recognise! [dir label request-data store]
  (let [in (persist! dir (str label "-in.edn") request-data)
        out (path-in dir (str label "-out.edn"))
        result (atom nil)
        printed (with-out-str
                  (reset! result (research/availability-recognise
                                  {:input in :store store :output out})))]
    (assoc (recognise-summary @result) :printed printed)))

(defn- point-status
  [assessment requirement-id point]
  (some #(when (= requirement-id (:requirement/id %))
           (first (filter (fn [p] (= point (:point p))) (:points %))))
        (:requirements assessment)))

(defn- status-of-candidate [selection id]
  (some #(when (= id (:candidate/id %)) (:status %)) (:candidates selection)))

;; ---------------------------------------------------------------------------
;; Fresh JVM workers

(def ^:private worker-timeout-seconds 120)

(defn- classpath []
  (->> (str/split (System/getProperty "java.class.path")
                  (re-pattern (java.util.regex.Pattern/quote java.io.File/pathSeparator)))
       (map #(.getAbsolutePath (io/file %)))
       (str/join java.io.File/pathSeparator)))

(defn- start-worker!
  "Start `java -cp <classpath> clojure.main -m ...worker <args>` with an empty
   environment, stdin closed and stdout+stderr captured in a file in `dir`."
  [dir tag args]
  (let [command (into [(str (System/getProperty "java.home") "/bin/java")
                       "-cp" (classpath)
                       "clojure.main" "-m"
                       "resolver-sim.research.availability-acceptance-worker"]
                      args)
        builder (ProcessBuilder. ^java.util.List command)
        out (io/file dir (str "worker-" tag ".out"))]
    (.clear (.environment builder))
    (.directory builder dir)
    (.redirectErrorStream builder true)
    (.redirectOutput builder (ProcessBuilder$Redirect/to out))
    (let [process (.start builder)]
      (.close (.getOutputStream process))
      {:tag tag :process process :out out})))

(defn- destroy-all! [started]
  (doseq [{:keys [^Process process]} started]
    (when (.isAlive process)
      (.destroyForcibly process))))

(defn- finish-worker! [{:keys [tag ^Process process out]}]
  (let [finished? (.waitFor process worker-timeout-seconds TimeUnit/SECONDS)]
    (when-not finished?
      (.destroyForcibly process)
      (.waitFor process 10 TimeUnit/SECONDS))
    (let [text (if (.exists out) (slurp out) "")
          last-line (last (remove str/blank? (str/split-lines text)))]
      {:tag tag
       :timed-out? (not finished?)
       :exit (when finished? (.exitValue process))
       :output text
       :summary (when (and finished? last-line)
                  (try (edn/read-string last-line)
                       (catch Exception _ nil)))})))

(defn- run-workers!
  "Start all workers at once, wait for each (120 s limit), return results by tag."
  [dir specs]
  (let [started (mapv (fn [[tag args]] (start-worker! dir tag args)) specs)]
    (try
      (into {} (map (juxt :tag identity)) (mapv finish-worker! started))
      (finally (destroy-all! started)))))

;; ---------------------------------------------------------------------------
;; Two-process race protocol (see the worker's race mode)

(def ^:private race-rounds 20)

(defn- await-files!
  [files]
  (let [deadline (+ (System/currentTimeMillis) (* 1000 worker-timeout-seconds))]
    (loop []
      (cond
        (every? #(.exists ^java.io.File %) files) true
        (> (System/currentTimeMillis) deadline)
        (throw (ex-info "timed out waiting for race workers"
                        {:files (mapv #(.getPath ^java.io.File %) files)}))
        :else (do (Thread/sleep 1) (recur))))))

(defn- run-race!
  "Run `rounds` rounds. Each round the parent creates go-<i> once every writer
   is ready (or has finished the previous round), so all writers start the
   round together. Returns a vector with one map per round, keyed by tag."
  [dir rounds specs]
  (let [control (doto (io/file dir "control") (.mkdirs))
        started (mapv (fn [[tag input]]
                        (start-worker! control tag
                                       ["race" (.getPath control) tag (str rounds) input]))
                      specs)]
    (try
      (await-files! (for [[tag _] specs] (io/file control (str "ready-" tag))))
      (doseq [i (range rounds)]
        (spit (io/file control (str "go-" i)) "go")
        (await-files! (for [[tag _] specs] (io/file control (str "done-" tag "-" i)))))
      (vec (for [i (range rounds)]
             (into {}
                   (for [[tag _] specs]
                     [tag (read-edn-file (io/file control (str "out-" tag "-" i ".edn")))]))))
      (finally (destroy-all! started)))))

(defn- seeded-shuffle [xs seed]
  (let [copy (ArrayList. ^java.util.Collection (vec xs))]
    (Collections/shuffle copy (Random. (long seed)))
    (vec copy)))

;; ---------------------------------------------------------------------------
;; Scenario 1: the five examples through owner commands and modules

(deftest example-01-missing-piece-through-owner-commands
  (call-with-temp-dir
   (fn [dir]
     (let [store (path-in dir "store")
           without (run-availability! dir "ex01-without" (example-01 :second-reader? false))
           with-reader (run-availability! dir "ex01-with" (example-01))]
       (testing "5/6 with the missing dependency named"
         (is (= 1 (:exit-code without)))
         (is (= :unknown (get-in without [:assessment :status])))
         (is (= {:satisfied 5 :total 6} (get-in without [:assessment :coverage])))
         (is (= [dep-root] (get-in without [:assessment :gaps 0 :missing-dependencies]))))
       (testing "6/6 after the second reader retrieves result and dependency"
         (is (= 0 (:exit-code with-reader)))
         (is (= {:satisfied 6 :total 6} (get-in with-reader [:assessment :coverage])))
         (is (true? (get-in with-reader [:assessment :complete?]))))
       (testing "an unsupported first attempt is not recognised and writes nothing"
         (let [early (run-recognise! dir "ex01-early"
                                     (request :availability-input (example-01 :second-reader? false))
                                     store)]
           (is (= 1 (:exit-code early)))
           (is (= :ineligible (:status early)))
           (is (empty? (slot-files store)))))
       (testing "Bob and Dana race for one 50-unit slot; the loser is rejected"
         (let [racers (mapv (fn [[label in]]
                              [label (future (research/availability-recognise
                                              {:input in :store store
                                               :output (path-in dir (str label "-race-out.edn"))}))])
                            [["bob" (persist! dir "ex01-bob-in.edn" (request))]
                             ["dana" (persist! dir "ex01-dana-in.edn" (dana-request))]])
               outcomes (into {} (map (fn [[label f]] [label (recognise-summary @f)])
                                      racers))
               winner (first (for [[label s] outcomes :when (= :committed (:status s))] label))
               loser (first (remove #{winner} ["bob" "dana"]))]
           (is (some? winner))
           (is (= 1 (count (filter #(= :committed (:status %)) (vals outcomes)))))
           (is (= :slot-taken (get-in outcomes [loser :reason])))
           (is (= 50 (get-in outcomes [winner :reward-amount])))
           (is (= 1 (count (slot-files store))))
           (is (= {:ok? true :errors []} (recognition/verify-store store)))
           (testing "restart and retry the winner: same receipt, no second obligation"
             (let [retry (run-recognise! dir "ex01-retry"
                                         (if (= "bob" winner) (request) (dana-request))
                                         store)]
               (is (= 0 (:exit-code retry)))
               (is (= :existing (:status retry)))
               (is (= (get-in outcomes [winner :receipt-root]) (:receipt-root retry)))
               (is (= 1 (count (slot-files store))))))))))))

(deftest example-02-split-resistance-through-module
  (let [check (split/split-resistance-check
               {:total 63 :weights [50 30 20] :split {:index 0 :parts [25 25]}})]
    (is (true? (:ok? check)))
    (is (= [31 19 13] (:base check)))
    (is (= [32 19 12] (:merged check)))
    (is (= [31 19 13] (:protected check)))
    (is (= {:identity 0 :base 31 :merged 32 :gain 1} (:counterexample check)))
    (is (= {:complete? true :hypothesis :refuted} (split/investigation-status check)))
    (is (= {:ok? true :shares [31 19 13]} (split/allocate 63 [50 30 20])))))

(deftest example-03-identical-result-through-owner-command
  (call-with-temp-dir
   (fn [dir]
     (let [first-payload (array-map :A 35 :B 21 :C 14)
           reordered (array-map :C 14 :B 21 :A 35)
           r1 (availability/register-artifact {} first-payload nil)
           r2 (availability/register-artifact (:store r1) reordered (:root r1))
           root (:root r1)
           alice (supply :s/alice :r/req-1 root "Alice" "run1" 1)
           bob (supply :s/bob :r/req-1 root "Bob" "run2" 2)
           carol (supply :s/carol :r/req-1 root "Carol" "run1" 3)
           three (run-availability! dir "ex03-three" (example-03-input root [alice bob carol]))
           copies (run-availability! dir "ex03-copies" (example-03-input root [alice carol]))]
       (testing "one payload, identical roots, one stored entry"
         (is (true? (:ok? r1)))
         (is (true? (:created? r1)))
         (is (false? (:created? r2)))
         (is (= (:root r1) (:root r2)))
         (is (= 1 (count (:store r2))))
         (is (= {:ok? false :error :root-mismatch}
                (availability/register-artifact (:store r2) (array-map :A 36) root))))
       (testing "three suppliers across two admitted origins are satisfied"
         (is (= 0 (:exit-code three)))
         (is (= :satisfied (get-in three [:assessment :status])))
         (is (= #{"Alice" "Bob" "Carol"}
                (set (map :contributor (get-in three [:assessment :suppliers :r/req-1])))))
         (is (= ["run1" "run2"] (get-in three [:assessment :requirements 0 :independence :origins]))))
       (testing "copies from one origin do not satisfy independence"
         (is (= 1 (:exit-code copies)))
         (is (= :unknown (get-in copies [:assessment :status]))))))))

(deftest example-04-appeal-cutoffs-through-owner-command
  (call-with-temp-dir
   (fn [dir]
     (let [at-7 (run-availability! dir "ex04-cutoff-7" (appeal-input 7))
           at-8 (run-availability! dir "ex04-cutoff-8" (appeal-input 8))
           at-9 (run-availability! dir "ex04-cutoff-9" (appeal-input 9))
           at-time-9 (run-availability! dir "ex04-time-9"
                                        (availability-input
                                         [(requirement :r/appeal appeal-root :points [9]
                                                       :audience :challenger)]
                                         :effective {:time 9} :cutoff 9
                                         :observations (appeal-events)))]
       (testing "cutoff 7: late denial not admitted, point unknown"
         (is (= :unknown (get-in at-7 [:assessment :status])))
         (is (= [:o/d5] (get-in at-7 [:assessment :late])))
         (is (= :unknown (:status (point-status (:assessment at-7) :r/appeal 5)))))
       (testing "cutoff 8: admitted denial makes the point unmet"
         (is (= :unmet (get-in at-8 [:assessment :status])))
         (is (= [:o/d5] (:contrary (point-status (:assessment at-8) :r/appeal 5)))))
       (testing "cutoff 9: day-9 recovery does not cure the window"
         (is (= :unmet (get-in at-9 [:assessment :status])))
         (is (= :satisfied (:status (point-status (:assessment at-9) :r/appeal 2)))))
       (testing "separate effective-time-9 assessment is satisfied"
         (is (= 0 (:exit-code at-time-9)))
         (is (= :satisfied (get-in at-time-9 [:assessment :status]))))))))

(deftest example-05-candidate-selection-through-owner-command
  (call-with-temp-dir
   (fn [dir]
     (let [pending (run-select! dir "ex05-pending" (selection-input :unknown))
           unmet (run-select! dir "ex05-unmet" (selection-input :unmet))
           satisfied (run-select! dir "ex05-satisfied" (selection-input :satisfied))
           reversed (run-select! dir "ex05-reversed"
                                 (update (selection-input :unknown) :candidates reverse))
           incompatible (run-select! dir "ex05-units"
                                     (assoc-in (selection-input :satisfied)
                                               [:candidates 2 :measure :unit] "basis points"))]
       (testing "pending C prefers B"
         (is (= 0 (:exit-code pending)))
         (is (= :pending (status-of-candidate (:selection pending) :c/c)))
         (is (= :c/b (get-in pending [:selection :preferred]))))
       (testing "failed C is excluded and B is preferred"
         (is (= 0 (:exit-code unmet)))
         (is (= :excluded (status-of-candidate (:selection unmet) :c/c)))
         (is (= :c/b (get-in unmet [:selection :preferred]))))
       (testing "passing C is eligible and preferred"
         (is (= 0 (:exit-code satisfied)))
         (is (= :eligible (status-of-candidate (:selection satisfied) :c/c)))
         (is (= :c/c (get-in satisfied [:selection :preferred]))))
       (testing "reversed candidate order gives the same selection root"
         (is (= (get-in pending [:selection :selection/root])
                (get-in reversed [:selection :selection/root]))))
       (testing "incompatible measures are rejected and nothing is written"
         (is (= 2 (:exit-code incompatible)))
         (is (nil? (:selection incompatible))))))))

;; ---------------------------------------------------------------------------
;; Scenario 2: fresh process reproduces the root; fresh verify-store

(deftest fresh-process-reproduces-the-assessment-root-and-store-verifies
  (call-with-temp-dir
   (fn [dir]
     (let [input (persist! dir "fresh-in.edn" (example-01))
           in-process (research/availability {:input input
                                              :output (path-in dir "fresh-local.edn")})
           root (get-in in-process [:result :assessment/root])
           store (path-in dir "store")
           committed (run-recognise! dir "fresh-commit" (request) store)
           fresh (run-workers! dir
                               [["avail" ["availability" input (path-in dir "fresh-remote.edn")]]
                                ["verify" ["verify" store]]])
           avail (get fresh "avail")
           verify (get fresh "verify")]
       (is (string? root))
       (is (= :committed (:status committed)))
       (testing "fresh JVM re-runs availability on the persisted input"
         (is (not (:timed-out? avail)))
         (is (= 0 (get-in avail [:summary :exit-code])))
         (is (= root (get-in avail [:summary :root]))))
       (testing "fresh JVM verify-store accepts the persisted slot directory"
         (is (not (:timed-out? verify)))
         (is (= 0 (get-in verify [:summary :exit-code])))
         (is (= {:ok? true :errors []} (get-in verify [:summary :verdict]))))))))

;; ---------------------------------------------------------------------------
;; Scenario 3: reversed and shuffled input ordering

(deftest reversed-and-shuffled-input-order-keeps-the-roots
  (call-with-temp-dir
   (fn [dir]
     (let [example (example-01)
           reversed (-> example
                        (update :observations (comp vec reverse))
                        (update :supplies (comp vec reverse)))
           shuffled (-> example
                        (update :observations #(seeded-shuffle % 42))
                        (update :supplies #(seeded-shuffle % 42)))
           base (run-availability! dir "order-base" example)
           rev (run-availability! dir "order-reversed" reversed)
           shuf (run-availability! dir "order-shuffled" shuffled)
           three (example-03-input "sha256:payload" [(supply :s/a :r/req-1 "sha256:payload" "Alice" "run1" 1)
                                                     (supply :s/b :r/req-1 "sha256:payload" "Bob" "run2" 2)
                                                     (supply :s/c :r/req-1 "sha256:payload" "Carol" "run1" 3)])
           three-rev (update three :supplies (comp vec reverse))
           three-shuf (update three :supplies #(seeded-shuffle % 7))
           roots (mapv #(get-in % [:assessment :assessment/root]) [base rev shuf])
           three-roots (mapv (fn [[label data]]
                               (get-in (run-availability! dir label data)
                                       [:assessment :assessment/root]))
                             [["three" three] ["three-rev" three-rev] ["three-shuf" three-shuf]])]
       (is (every? string? roots))
       (is (apply = roots))
       (is (apply = three-roots))
       (testing "the recognised receipt is identical for the reversed input"
         (let [store-a (path-in dir "store-a")
               store-b (path-in dir "store-b")
               a (run-recognise! dir "order-rec-a" (request) store-a)
               b (run-recognise! dir "order-rec-b"
                                 (request :availability-input
                                          (update example :observations (comp vec reverse)))
                                 store-b)]
           (is (= :committed (:status a)))
           (is (= :committed (:status b)))
           (is (= (:receipt-root a) (:receipt-root b)))))))))

;; ---------------------------------------------------------------------------
;; Scenario 4: tampered dependency and root; tampered slot file

(defn- with-observation [input event-id f]
  (update input :observations
          (fn [os] (mapv #(if (= event-id (:event/id %)) (f %) %) os))))

(deftest tampered-dependency-and-root-give-explicit-non-satisfied-results
  (call-with-temp-dir
   (fn [dir]
     (let [good (example-01)
           good-run (run-availability! dir "tamper-good" good)
           flipped (with-observation good :o/r6-second
                     #(assoc % :dependencies-checked {dep-root false}))
           rerooted (update good :requirements
                            (fn [rs] (mapv #(if (= :r/req-6 (:requirement/id %))
                                              (assoc % :artifact/root "sha256:tampered")
                                              %)
                                           rs)))
           flipped-run (run-availability! dir "tamper-flipped" flipped)
           rerooted-run (run-availability! dir "tamper-rerooted" rerooted)
           flipped-path (persist! dir "tamper-flipped-fresh-in.edn" flipped)
           fresh (get (run-workers! dir [["avail" ["availability" flipped-path
                                                   (path-in dir "tamper-fresh-out.edn")]]])
                      "avail")]
       (testing "flipped dependency: unknown with the dependency named, never satisfied"
         (is (= 1 (:exit-code flipped-run)))
         (is (= :unknown (get-in flipped-run [:assessment :status])))
         (is (= [dep-root] (get-in flipped-run [:assessment :gaps 0 :missing-dependencies])))
         (is (not= (get-in good-run [:assessment :assessment/root])
                   (get-in flipped-run [:assessment :assessment/root]))))
       (testing "fresh process on the tampered persisted input gives the same explicit result"
         (is (= 1 (get-in fresh [:summary :exit-code])))
         (is (= :unknown (get-in fresh [:summary :status])))
         (is (= (get-in flipped-run [:assessment :assessment/root])
                (get-in fresh [:summary :root]))))
       (testing "changed root: the requirement is not satisfied"
         (is (not= :satisfied (get-in rerooted-run [:assessment :status])))
         (is (= {:satisfied 5 :total 6} (get-in rerooted-run [:assessment :coverage]))))))))

(deftest tampered-slot-file-fails-verify-store-in-a-fresh-process
  (call-with-temp-dir
   (fn [dir]
     (let [store (path-in dir "store")
           committed (run-recognise! dir "tamper-slot-commit" (request) store)
           file (first (slot-files store))
           file-path (io/file store file)
           record (read-edn-file (.getPath file-path))]
       (is (= :committed (:status committed)))
       (spit file-path (pr-str (assoc-in record [:receipt :reward/amount] 60)))
       (let [fresh (get (run-workers! dir [["verify" ["verify" store]]]) "verify")]
         (is (= 1 (get-in fresh [:summary :exit-code])))
         (is (false? (get-in fresh [:summary :verdict :ok?])))
         (is (some #(= {:file file :reason :receipt-root-mismatch} %)
                   (get-in fresh [:summary :verdict :errors]))))))))

;; ---------------------------------------------------------------------------
;; Scenario 5: two writers race one funded slot across two processes

(deftest two-process-race-commits-exactly-one-contributor
  (call-with-temp-dir
   (fn [dir]
     (let [bob (persist! dir "race-bob-in.edn" (request))
           dana (persist! dir "race-dana-in.edn" (dana-request))
           rounds (run-race! dir race-rounds [["bob" bob] ["dana" dana]])
           totals (mapv (fn [i]
                          (let [round (nth rounds i)
                                store (path-in dir (str "control/store-" i))
                                winner (first (filter #(= :committed (:status %)) (vals round)))
                                loser (first (filter #(= :rejected (:status %)) (vals round)))]
                            (testing (str "round " i)
                              (is (= [0 1] (sort (map :exit-code (vals round)))))
                              (is (= [:committed :rejected] (sort (map :status (vals round)))))
                              (is (= :slot-taken (:reason loser)))
                              (is (= (:receipt-root winner) (:existing-receipt-root loser)))
                              (is (= 1 (count (slot-files store))))
                              (is (= {:ok? true :errors []} (recognition/verify-store store))))
                            (:reward-amount winner)))
                        (range race-rounds))]
       (testing "every round commits 50 units once: no budget overrun"
         (is (= (repeat race-rounds 50) totals)))))))

(deftest two-process-same-contributor-exact-retry-race
  (call-with-temp-dir
   (fn [dir]
     (let [first-writer (persist! dir "retry-a-in.edn" (request))
           second-writer (persist! dir "retry-b-in.edn" (request))
           rounds (run-race! dir race-rounds [["a" first-writer] ["b" second-writer]])]
       (doseq [i (range race-rounds)]
         (let [round (nth rounds i)
               store (path-in dir (str "control/store-" i))]
           (testing (str "round " i)
             (is (= [:committed :existing] (sort (map :status (vals round)))))
             (is (= [0 0] (sort (map :exit-code (vals round)))))
             (is (apply = (map :receipt-root (vals round))))
             (is (= 1 (count (slot-files store))))
             (is (= {:ok? true :errors []} (recognition/verify-store store))))))))))

;; ---------------------------------------------------------------------------
;; Scenario 6: restart after commit and retry

(deftest restart-after-commit-returns-existing-and-rival-sees-slot-taken
  (call-with-temp-dir
   (fn [dir]
     (let [store (path-in dir "store")
           committed (run-recognise! dir "restart-commit" (request) store)
           bob (persist! dir "restart-bob-in.edn" (request))
           dana (persist! dir "restart-dana-in.edn" (dana-request))
           fresh (run-workers! dir
                               [["retry" ["recognise" bob store (path-in dir "retry-out.edn")]]
                                ["rival" ["recognise" dana store (path-in dir "rival-out.edn")]]])
           retry (get-in fresh ["retry" :summary])
           rival (get-in fresh ["rival" :summary])]
       (is (= 0 (:exit-code committed)))
       (testing "identical retry in a fresh process returns the existing receipt"
         (is (= 0 (:exit-code retry)))
         (is (= :existing (:status retry)))
         (is (= (:receipt-root committed) (:receipt-root retry))))
       (testing "a competing contributor in a fresh process sees slot-taken"
         (is (= 1 (:exit-code rival)))
         (is (= :rejected (:status rival)))
         (is (= :slot-taken (:reason rival)))
         (is (= (:receipt-root committed) (:existing-receipt-root rival))))
       (testing "still exactly one slot file, and it verifies"
         (is (= 1 (count (slot-files store))))
         (is (= {:ok? true :errors []} (recognition/verify-store store))))))))

;; ---------------------------------------------------------------------------
;; Scenario 7: invalid evidence is explicit and writes no slot file

(deftest invalid-evidence-fails-explicitly-and-writes-no-slot
  (call-with-temp-dir
   (fn [dir]
     (let [store (path-in dir "store")
           out (path-in dir "invalid-out.edn")
           broken (path-in dir "broken-in.edn")
           _ (spit broken "{:schema-version")
           malformed (research/availability-recognise {:input broken :store store :output out})
           bad-funding (run-recognise! dir "bad-funding"
                                       (request :funding {:budget-total 50 :slot-amount -1})
                                       store)
           duplicate (example-01
                      :extra-observations
                      [(observation :o/r6-second result-root 2 3 :retrieved
                                    :deps {dep-root true} :observer "someone-else")])
           duplicate-recognise (run-recognise! dir "duplicate"
                                               (request :availability-input duplicate)
                                               store)
           duplicate-assess (run-availability! dir "duplicate-assess" duplicate)
           missing-store (research/availability-recognise
                          {:input (persist! dir "missing-store-in.edn" (request)) :output out})
           missing-store-printed (with-out-str
                                   (research/availability-recognise
                                    {:input (path-in dir "missing-store-in.edn")
                                     :output out}))
           ineligible (run-recognise! dir "ineligible"
                                      (request :availability-input
                                               (example-01 :second-reader? false))
                                      store)]
       (testing "malformed EDN input is exit 2 and writes no output"
         (is (= 2 (:exit-code malformed)))
         (is (not (.exists (io/file out)))))
       (testing "malformed funding is exit 2 with a named reason"
         (is (= 2 (:exit-code bad-funding)))
         (is (re-find #"funding-malformed" (:printed bad-funding))))
       (testing "duplicate event id with changed content is exit 2 for both commands"
         (is (= 2 (:exit-code duplicate-recognise)))
         (is (re-find #"availability-input-invalid" (:printed duplicate-recognise)))
         (is (= 2 (:exit-code duplicate-assess))))
       (testing "missing --store is exit 2 and names the option"
         (is (= 2 (:exit-code missing-store)))
         (is (re-find #"--store" missing-store-printed)))
       (testing "an ineligible contribution is exit 1 and writes nothing to the store"
         (is (= 1 (:exit-code ineligible)))
         (is (= :ineligible (:status ineligible))))
       (testing "no slot file was written by any rejected or invalid request"
         (is (empty? (slot-files store))))))))
