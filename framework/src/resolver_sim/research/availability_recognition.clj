(ns resolver-sim.research.availability-recognition
  "Funded recognition of one artifact-availability contribution.

   Recognition binds at most one reward obligation to a funded slot. It moves
   no balance: payment and finality stay with the application. The slot store
   is a directory of EDN files. Writers serialise on a lock file, both across
   processes (FileChannel lock on `<store>/.lock`) and across threads (an
   in-JVM monitor), and each slot file is created only when absent.

   Eligibility is built from the first-pass availability owner
   (`resolver-sim.research.availability`) and the reward owner
   (`resolver-sim.benchmark.researcher-reward`). This namespace adds only the
   recognition conditions and the slot store. Nothing here reads clocks,
   randomness or paths into hashed content."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [resolver-sim.benchmark.researcher-reward :as reward]
            [resolver-sim.hash.canonical :as hc]
            [resolver-sim.hash.reference :as hash-ref]
            [resolver-sim.research.availability :as availability])
  (:import (java.nio.channels FileChannel)
           (java.nio.file CopyOption Files OpenOption StandardCopyOption
                          StandardOpenOption)
           (java.nio.file.attribute FileAttribute)
           (java.util.concurrent ConcurrentHashMap)))

(def contribution-type :artifact-availability)
(def winner-rule :first-eligible-atomic-commitment)
(def slot-record-schema "availability-slot-record.v1")
(def receipt-schema "availability-slot-receipt.v1")

(def ^:private assignment-domain "PRF_AVAILABILITY_RECOGNITION_ASSIGNMENT_V1")
(def ^:private contribution-domain "PRF_AVAILABILITY_RECOGNITION_CONTRIBUTION_V1")
(def ^:private funding-domain "PRF_AVAILABILITY_RECOGNITION_FUNDING_V1")
(def ^:private receipt-domain "PRF_AVAILABILITY_RECOGNITION_RECEIPT_V1")
(def ^:private slot-domain "PRF_AVAILABILITY_RECOGNITION_SLOT_KEY_V1")

(def ^:private evidence-reasons
  "Reasons about the admitted evidence. They set verification and claim to
   false for the reward owner; the others are recognition conditions."
  #{:no-verified-satisfaction-change :independence-unmet
    :conflict-unresolved :self-created-gap})

;; ---------------------------------------------------------------------------
;; Small helpers

(defn- nonblank? [x]
  (and (string? x) (not (str/blank? x))))

(defn- id? [x]
  (or (keyword? x) (nonblank? x)))

(defn- nat? [x]
  (and (integer? x) (not (neg? x))))

(defn- canonical? [v]
  (try
    (hc/canonical-bytes v)
    true
    (catch Exception _ false)))

(defn- root-of [domain value]
  (hash-ref/sha256-ref (hc/domain-hash domain value)))

(defn- invalid!
  "Malformed recognition input. The command maps this to exit code 2."
  [reason]
  (throw (ex-info (str "invalid recognition input: " (name reason))
                  {:exit-code 2 :error/kind :invalid-recognition-input
                   :reason reason})))

(defn- supply-key [supply]
  [(:admitted supply) (pr-str (:event/id supply))])

(defn- supply-record [supply]
  (select-keys supply [:event/id :artifact/root :origin :admitted :provenance]))

(defn- valid-slot-key? [slot-key]
  (and (map? slot-key)
       (= #{:programme :tranche :slot :epoch} (set (keys slot-key)))
       (id? (:programme slot-key))
       (id? (:tranche slot-key))
       (id? (:slot slot-key))
       (nat? (:epoch slot-key))
       (canonical? slot-key)))

(defn slot-file-name
  "Deterministic file name for one slot key."
  [slot-key]
  (str "slot-" (hc/domain-hash slot-domain slot-key) ".edn"))

(defn- valid-funding? [funding]
  (and (map? funding)
       (nat? (:budget-total funding))
       (nat? (:slot-amount funding))
       (id? (:requirement-id funding))
       (hash-ref/valid-sha256-ref? (:policy-root funding))
       (nonblank? (:designated-authority funding))
       (= winner-rule (:winner-rule funding))
       (canonical? funding)))

(defn- authority-authorized?
  "Only the designated funding authority, with a well-formed root, may commit."
  [funding authority]
  (and (map? authority)
       (nonblank? (:authority/id authority))
       (= (:designated-authority funding) (:authority/id authority))
       (hash-ref/valid-sha256-ref? (:authority/root authority))))

;; ---------------------------------------------------------------------------
;; Eligibility

(defn- requirement-of [input requirement-id]
  (some #(when (= requirement-id (:requirement/id %)) %)
        (:requirements input)))

(defn- contributor-supplies [input contributor requirement-id]
  (->> (:supplies input)
       (filter #(and (= contributor (:contributor %))
                     (= requirement-id (:requirement/id %))))
       (sort-by supply-key)))

(defn- duplicate-supply?
  "A supply is a duplicate when an earlier admitted supply for the same
   requirement, by any contributor, carries the same origin. A copy adds
   attribution, not an independent execution."
  [requirement-supplies supply]
  (boolean
   (some (fn [other]
           (and (not= (:event/id other) (:event/id supply))
                (= (:origin other) (:origin supply))
                (neg? (compare (supply-key other) (supply-key supply)))))
         requirement-supplies)))

(defn recognition-eligibility
  "Evaluate whether one contributor's contribution to one requirement may be
   recognised under a funded opportunity. Pure: writes nothing.

   Returns {:status :eligible|:held|:ineligible :eligible? bool :held? bool
   :reasons [...] :eligibility <reward eligibility> ...}. Reasons are
   distinct keywords. A pending dispute on the bound requirement (or an
   unscoped pending dispute) holds recognition without rejecting it."
  [{:keys [policy opportunity availability-input contributor requirement-id challenges]}]
  (let [validation (availability/validate-input availability-input)]
    (when-not (:ok? validation)
      (invalid! :availability-input-invalid))
    (when-not (map? opportunity) (invalid! :opportunity-malformed))
    (when-not (canonical? opportunity) (invalid! :opportunity-malformed))
    (when-not (id? requirement-id) (invalid! :requirement-id-malformed))
    (when-not (sequential? (or challenges [])) (invalid! :challenges-malformed))
    (let [requirement (requirement-of availability-input requirement-id)
          _ (when-not requirement (invalid! :requirement-unknown))
          _ (when-not (canonical? requirement) (invalid! :requirement-malformed))
          comparison (availability/compare-contribution availability-input contributor)
          before (:before comparison)
          after (:after comparison)
          entry (some #(when (= requirement-id (:requirement/id %)) %)
                      (:requirements after))
          supplies (contributor-supplies availability-input contributor requirement-id)
          earliest (when (seq supplies) (apply min (map :admitted supplies)))
          funded-at (:funded-at opportunity)
          requirement-supplies (filter #(= requirement-id (:requirement/id %))
                                       (:supplies availability-input))
          observation-by-id (into {} (map (juxt :event/id identity))
                                  (:observations availability-input))
          contributed? (nonblank? contributor)
          authored? (fn [event-id]
                      (and contributed?
                           (= contributor (:contributor (observation-by-id event-id)))))
          contrary-ids (mapcat :contrary (:points entry))
          evidence-ids (mapcat :evidence (:points entry))
          self-created-gap? (boolean (some authored? contrary-ids))
          conflict-of-interest? (boolean (some authored? evidence-ids))
          newly-satisfied? (boolean (some #{requirement-id}
                                          (:newly-satisfied comparison)))
          independence-ok? (contains? #{:satisfied :not-required}
                                      (get-in entry [:independence :status]))
          conflict? (= :conflict (:status entry))
          duplicate? (boolean (some #(duplicate-supply? requirement-supplies %) supplies))
          held? (boolean
                 (some (fn [challenge]
                         (and (= :pending (:status challenge))
                              (or (nil? (:requirement/id challenge))
                                  (= requirement-id (:requirement/id challenge)))))
                       challenges))
          reasons-base
          (cond-> []
            (not (true? (:open? opportunity))) (conj :opportunity-closed)
            (or (nil? earliest) (not (integer? funded-at))
                (> funded-at earliest)) (conj :opportunity-not-funded-before-supply)
            (not contributed?) (conj :contributor-invalid)
            (not newly-satisfied?) (conj :no-verified-satisfaction-change)
            (not independence-ok?) (conj :independence-unmet)
            conflict? (conj :conflict-unresolved)
            self-created-gap? (conj :self-created-gap))
          evidence-ok? (not-any? evidence-reasons reasons-base)
          assignment-root (root-of assignment-domain
                                   {:question/id (:question/id availability-input)
                                    :requirement requirement
                                    :opportunity opportunity
                                    :researcher-reward-policy/root
                                    (:researcher-reward-policy/root policy)})
          contribution-root (root-of contribution-domain
                                     {:contributor contributor
                                      :requirement/id requirement-id
                                      :supplies (mapv supply-record supplies)})
          eligibility (reward/evaluate
                       {:policy policy
                        :researcher contributor
                        :assignment-root assignment-root
                        :contribution-root contribution-root
                        :contribution-type contribution-type
                        :verification {:verified? evidence-ok?
                                       :assessment/root (:assessment/root after)}
                        :claim {:claimable? evidence-ok?
                                :research-claim/status :availability-satisfied}
                        :duplicate? duplicate?
                        :conflict-of-interest? conflict-of-interest?})
          reasons (vec (sort-by pr-str (distinct (concat reasons-base
                                                         (when held? [:held-pending-dispute])
                                                         (:reward/reasons eligibility)))))
          hard (remove #{:held-pending-dispute} reasons)
          status (cond
                   (seq hard) :ineligible
                   held? :held
                   :else :eligible)]
      {:status status
       :eligible? (= :eligible status)
       :held? held?
       :reasons reasons
       :requirement/id requirement-id
       :research-assignment/root assignment-root
       :contribution/root contribution-root
       :eligibility eligibility
       :comparison {:newly-satisfied (:newly-satisfied comparison)
                    :reopened (:reopened comparison)
                    :still-unresolved (:still-unresolved comparison)
                    :before-root (:assessment/root before)
                    :after-root (:assessment/root after)}
       :assessment after})))

;; ---------------------------------------------------------------------------
;; Slot store: locking and atomic files

(defonce ^:private jvm-monitors (ConcurrentHashMap.))

(defn- jvm-monitor-for [^String path]
  (.computeIfAbsent ^ConcurrentHashMap jvm-monitors path
                    (reify java.util.function.Function
                      (apply [_ _] (Object.)))))

(defn- with-store-lock
  "Run f while holding both the in-JVM monitor and the cross-process file lock."
  [store-dir f]
  (let [dir (io/file store-dir)
        _ (.mkdirs dir)
        monitor (jvm-monitor-for (.getCanonicalPath dir))]
    (locking monitor
      (with-open [^FileChannel channel
                  (FileChannel/open (.toPath (io/file dir ".lock"))
                                    (into-array OpenOption
                                                [StandardOpenOption/CREATE
                                                 StandardOpenOption/WRITE]))]
        (let [lock (.lock channel)]
          (try
            (f)
            (finally
              (.release lock))))))))

(defn- write-atomically! [store-dir file-name content]
  (let [dir (.toPath (io/file store-dir))
        target (.resolve dir ^String file-name)
        tmp (Files/createTempFile dir "slot-" ".tmp" (into-array FileAttribute []))]
    (try
      (Files/write tmp (.getBytes ^String content "UTF-8")
                   (into-array OpenOption []))
      (Files/move tmp target
                  (into-array CopyOption [StandardCopyOption/ATOMIC_MOVE]))
      (finally
        (Files/deleteIfExists tmp)))))

(defn- slot-files [store-dir]
  (let [dir (io/file store-dir)]
    (if (.isDirectory dir)
      (->> (.listFiles dir)
           (filter #(.isFile ^java.io.File %))
           (map #(.getName ^java.io.File %))
           (filter #(re-matches #"slot-[0-9a-f]{64}\.edn" %))
           sort
           vec)
      [])))

(defn- read-slot [store-dir file-name]
  (edn/read-string (slurp (io/file store-dir file-name))))

(defn- receipt-root [receipt]
  (root-of receipt-domain (dissoc receipt :receipt/root)))

(defn- group-of [slot-key]
  [(:programme slot-key) (:tranche slot-key)])

;; ---------------------------------------------------------------------------
;; Commit

(defn- build-receipt [{:keys [slot-key funding eligibility proposal obligation]}]
  (let [body {:schema-version receipt-schema
              :slot-key slot-key
              :binding {:requirement/id (:requirement-id funding)
                        :researcher-reward-policy/root (:policy-root funding)}
              :funding/root (root-of funding-domain funding)
              :researcher/id (:researcher/id eligibility)
              :research-assignment/root (:research-assignment/root eligibility)
              :contribution/root (:contribution/root eligibility)
              :reward/key (:reward/key eligibility)
              :researcher-reward-eligibility/root (:researcher-reward-eligibility/root eligibility)
              :researcher-reward-proposal/root (:researcher-reward-proposal/root proposal)
              :researcher-reward-obligation/root (:researcher-reward-obligation/root obligation)
              :reward/amount (:reward/amount obligation)
              :reward/currency (:reward/currency obligation)}]
    (assoc body :receipt/root (receipt-root body))))

(defn commit-slot!
  "Commit one reward obligation to a funded slot, or report why not.

   Order: eligibility; designated authority (otherwise assessment only, no
   write); slot binding; budget; then the atomic create-if-absent write.
   Statuses: :committed, :existing (exact retry), :rejected (reason
   :slot-taken, :slot-binding-mismatch, :budget-exceeded,
   :budget-total-mismatch or :slot-amount-mismatch), :assessment-only and
   :ineligible. Nothing is written unless the result is :committed."
  [store-dir slot-key funding policy eligibility authority]
  (cond
    (not (reward/valid-eligibility? eligibility))
    {:status :ineligible :reason :ineligible-eligibility}

    (not (authority-authorized? funding authority))
    {:status :assessment-only :reason :authority-not-designated}

    (not (= (:researcher-reward-policy/root eligibility) (:policy-root funding)))
    {:status :rejected :reason :slot-binding-mismatch}

    (not (= (:reward-amount policy) (:slot-amount funding)))
    {:status :rejected :reason :slot-amount-mismatch}

    :else
    (with-store-lock
      store-dir
      (fn []
        (let [file-name (slot-file-name slot-key)
              binding {:requirement/id (:requirement-id funding)
                       :researcher-reward-policy/root (:policy-root funding)}
              target (io/file store-dir file-name)]
          (if (.exists target)
            (let [existing (read-slot store-dir file-name)]
              (cond
                (not= binding (:binding existing))
                {:status :rejected :reason :slot-binding-mismatch}

                (= (:researcher-reward-eligibility/root (:eligibility existing))
                   (:researcher-reward-eligibility/root eligibility))
                {:status :existing :receipt (:receipt existing)}

                :else
                {:status :rejected :reason :slot-taken
                 :existing-receipt (:receipt existing)}))
            (let [group (filter #(= (group-of (:slot-key %)) (group-of slot-key))
                                (map #(read-slot store-dir %) (slot-files store-dir)))
                  committed (reduce + 0 (map #(get-in % [:obligation :reward/amount]) group))]
              (cond
                (some #(not= (:budget-total funding) (get-in % [:funding :budget-total])) group)
                {:status :rejected :reason :budget-total-mismatch}

                (> (+ committed (:slot-amount funding)) (:budget-total funding))
                {:status :rejected :reason :budget-exceeded}

                :else
                (let [proposal (reward/build-proposal {:eligibility eligibility
                                                       :policy policy})
                      obligation (reward/build-obligation
                                  {:proposal proposal
                                   :eligibility eligibility
                                   :approval-authority
                                   {:authority/authorized? true
                                    :authority/id (:authority/id authority)
                                    :authority/root (:authority/root authority)}})
                      record {:schema-version slot-record-schema
                              :slot-key slot-key
                              :binding binding
                              :funding funding
                              :eligibility eligibility
                              :proposal proposal
                              :obligation obligation
                              :receipt (build-receipt {:slot-key slot-key
                                                       :funding funding
                                                       :eligibility eligibility
                                                       :proposal proposal
                                                       :obligation obligation})}]
                  (write-atomically! store-dir file-name (str (pr-str record) "\n"))
                  {:status :committed :receipt (:receipt record)})))))))))

(defn recognise
  "Recognise one contribution under a funded slot. Eligibility is checked first;
   an ineligible or held contribution writes nothing. A missing funding or
   authority leaves recognition unapproved (:assessment-only). Malformed input
   throws ex-info with :exit-code 2."
  [store-dir {:keys [policy funding slot-key authority requirement-id] :as input}]
  (when-not (reward/valid-policy? policy) (invalid! :policy-malformed))
  (when-not (valid-slot-key? slot-key) (invalid! :slot-key-malformed))
  (when (and (some? funding) (not (valid-funding? funding)))
    (invalid! :funding-malformed))
  (let [rec (recognition-eligibility (select-keys input [:policy :opportunity
                                                         :availability-input
                                                         :contributor :requirement-id
                                                         :challenges]))
        summary (select-keys rec [:reasons :held? :eligible? :requirement/id
                                  :research-assignment/root :contribution/root
                                  :comparison :eligibility :assessment])]
    (cond
      (not (:eligible? rec))
      (merge summary {:status (:status rec)})

      (nil? funding)
      (merge summary {:status :assessment-only :reason :funding-missing})

      (nil? authority)
      (merge summary {:status :assessment-only :reason :authority-missing})

      (not= requirement-id (:requirement-id funding))
      (merge summary {:status :rejected :reason :slot-binding-mismatch})

      :else
      (merge summary
             (commit-slot! store-dir slot-key funding policy
                           (:eligibility rec) authority)))))

;; ---------------------------------------------------------------------------
;; Store verification

(defn- slot-errors
  "Reasons a single slot record is not self-consistent. Recomputes every root."
  [file-name record]
  (try
    (let [{:keys [slot-key binding funding eligibility proposal obligation receipt]} record
          funding-ok? (valid-funding? funding)]
      (cond-> []
        (not= slot-record-schema (:schema-version record)) (conj :schema-mismatch)
        (not (valid-slot-key? slot-key)) (conj :slot-key-malformed)
        (and (valid-slot-key? slot-key)
             (not= file-name (slot-file-name slot-key))) (conj :slot-file-name-mismatch)
        (not funding-ok?) (conj :funding-malformed)
        (and funding-ok?
             (not= binding {:requirement/id (:requirement-id funding)
                            :researcher-reward-policy/root (:policy-root funding)}))
        (conj :binding-mismatch)
        (not (reward/valid-eligibility? eligibility)) (conj :eligibility-invalid)
        (not (reward/valid-proposal? proposal)) (conj :proposal-invalid)
        (not (reward/valid-obligation? obligation)) (conj :obligation-invalid)
        (not= (:researcher-reward-eligibility/root proposal)
              (:researcher-reward-eligibility/root eligibility))
        (conj :proposal-eligibility-mismatch)
        (not= (:researcher-reward-proposal/root obligation)
              (:researcher-reward-proposal/root proposal))
        (conj :obligation-proposal-mismatch)
        (and funding-ok? (not= (:reward/amount obligation) (:slot-amount funding)))
        (conj :obligation-amount-mismatch)
        (and funding-ok?
             (not= (:researcher-reward-policy/root eligibility) (:policy-root funding)))
        (conj :policy-binding-mismatch)
        (not (and (map? receipt) (= receipt-schema (:schema-version receipt))))
        (conj :receipt-malformed)
        (and (map? receipt) (not= (receipt-root receipt) (:receipt/root receipt)))
        (conj :receipt-root-mismatch)
        (and (map? receipt) funding-ok?
             (not= (:funding/root receipt) (root-of funding-domain funding)))
        (conj :funding-root-mismatch)
        (and (map? receipt)
             (not= (:researcher-reward-obligation/root receipt)
                   (:researcher-reward-obligation/root obligation)))
        (conj :receipt-obligation-mismatch)
        (and (map? receipt)
             (not= (:reward/amount receipt) (:reward/amount obligation)))
        (conj :receipt-amount-mismatch)
        (and (map? receipt) (not= (:reward/key receipt) (:reward/key eligibility)))
        (conj :receipt-reward-key-mismatch)))
    (catch Exception _ [:record-unreadable])))

(defn verify-store
  "Re-read every slot file in a store directory. Recomputes every root, checks
   one obligation per slot and reward key, and checks each programme+tranche
   budget. Returns {:ok? bool :errors [{:file name :reason kw} ...]} with
   deterministic ordering; a tampered file or hand-edited amount is reported."
  [store-dir]
  (let [files (slot-files store-dir)
        records (for [file files]
                  (try
                    {:file file :record (read-slot store-dir file)}
                    (catch Exception _ {:file file :record nil :unreadable? true})))
        file-errors (for [{:keys [file record unreadable?]} records]
                      (if unreadable?
                        [{:file file :reason :record-unreadable}]
                        (map #(hash-map :file file :reason %)
                             (slot-errors file record))))
        parsed (keep :record records)
        reward-key-errors
        (for [[_ same] (group-by #(get-in % [:eligibility :reward/key]) parsed)
              :when (> (count same) 1)]
          {:reason :duplicate-obligation})
        budget-errors
        (for [[[programme tranche] group] (group-by #(group-of (:slot-key %)) parsed)
              :let [budgets (set (map #(get-in % [:funding :budget-total]) group))
                    committed (reduce + 0 (map #(get-in % [:obligation :reward/amount]) group))
                    budget (first budgets)]
              error (concat
                     (when (> (count budgets) 1) [{:reason :budget-total-inconsistent}])
                     (when (and (= 1 (count budgets)) (integer? budget)
                                (> committed budget))
                       [{:reason :budget-exceeded}]))]
          (assoc error :programme programme :tranche tranche))
        errors (->> (concat (apply concat file-errors) reward-key-errors budget-errors)
                    (sort-by (juxt #(str (:file %)) #(str (:programme %))
                                   #(str (:tranche %)) #(pr-str (:reason %))))
                    vec)]
    {:ok? (empty? errors) :errors errors}))
