(ns resolver-sim.research.withdrawal
  "Bounded, deterministic withdrawal research model for EAS-08.

   This is a simulation over integer units. It does not move funds or claim
   that the local fixture is an observed or deployed execution."
  (:require [resolver-sim.yield.exact-math :as exact]))

(def reference-case
  {:gross 80 :available 70 :restricted 10
   :claims [{:owner :alice :requested 50}
            {:owner :bob :requested 30}
            {:owner :carol :requested 20}]})

(defn- validate-case! [{:keys [gross available restricted claims] :as case}]
  (when-not (and (integer? gross) (not (neg? gross))
                 (integer? available) (not (neg? available))
                 (integer? restricted) (not (neg? restricted))
                 (= gross (+ available restricted))
                 (vector? claims) (seq claims)
                 (= (count claims) (count (set (map :owner claims))))
                 (every? #(and (keyword? (:owner %))
                               (integer? (:requested %))
                               (pos? (:requested %))) claims))
    (throw (ex-info "Invalid withdrawal research case" {:case case}))))

(defn- row-map [claims allocations]
  (into {} (map (fn [claim amount]
                  [(:owner claim) {:requested (:requested claim)
                                   :funded-entitlement amount
                                   :paid amount
                                   :unmet-request (- (:requested claim) amount)}])
                claims allocations)))

(defn protected-allocation [{:keys [available claims] :as case}]
  (validate-case! case)
  (let [result (exact/largest-remainder-alloc
                available
                (mapv #(assoc % :amount (:requested %)) claims))
        allocations (mapv :filled (:allocations result))]
    {:policy :protected-pro-rata :payment-source :synthetic-model
     :rows (row-map claims allocations)
     :liability (reduce + 0 allocations)
     :restricted-cash (:restricted case)
     :unmet-request (- (reduce + 0 (map :requested claims)) available)}))

(defn fcfs-allocation
  "Allocate the same available pool in the supplied claim order."
  [{:keys [available claims] :as case} order]
  (validate-case! case)
  (let [by-owner (into {} (map (juxt :owner identity) claims))
        ordered (mapv by-owner order)]
    (when-not (and (= (count order) (count claims))
                   (= (set order) (set (keys by-owner)))
                   (every? some? ordered))
      (throw (ex-info "Order must be a permutation of claim owners" {:order order})))
    (let [allocations (loop [remaining available, xs ordered, out {}]
                        (if-let [claim (first xs)]
                          (let [paid (min remaining (:requested claim))]
                            (recur (- remaining paid) (next xs)
                                   (assoc out (:owner claim) paid)))
                          out))]
      {:policy :first-come-first-served :payment-source :synthetic-model
       :rows (into {} (map (fn [claim]
                             (let [paid (get allocations (:owner claim))]
                               [(:owner claim)
                                {:requested (:requested claim)
                                 :funded-entitlement paid :paid paid
                                 :unmet-request (- (:requested claim) paid)}])) claims))
       :liability (reduce + 0 (vals allocations))
       :restricted-cash (:restricted case)
       :unmet-request (- (reduce + 0 (map :requested claims)) available)})))

(declare accounting-check)

(defn all-orders
  "Compare baseline FCFS and protected allocation over all claim orderings."
  ([case] (all-orders case (vec (map :owner (:claims case)))))
  ([case owners]
   (letfn [(permutations [xs]
             (if (empty? xs) [[]]
                 (for [x xs, suffix (permutations (remove #{x} xs))]
                   (into [x] suffix))))]
     (mapv (fn [order]
             (let [baseline (fcfs-allocation case order)
                   protected (protected-allocation case)]
               {:order (vec order)
                :baseline baseline
                :protected protected
                :exact-owner-payment-delta
                (into {} (map (fn [owner]
                                [owner (- (get-in protected [:rows owner :paid])
                                          (get-in baseline [:rows owner :paid]))]) owners))
                :liability-delta (- (:liability protected) (:liability baseline))
                :accounting
                {:baseline (accounting-check
                            {:opening-available (:available case)
                             :opening-restricted (:restricted case) :credits 0
                             :payments (:liability baseline) :closing-available 0
                             :closing-restricted (:restricted case)})
                 :protected (accounting-check
                             {:opening-available (:available case)
                              :opening-restricted (:restricted case) :credits 0
                              :payments (:liability protected) :closing-available 0
                              :closing-restricted (:restricted case)})}}))
           (permutations owners)))))

(defn split-owner
  "Model a within-owner split while preserving the owner's aggregate request.
   Subclaims retain input order, exposing largest-remainder tie advantage."
  [available owner-amount subclaim-amounts other-amounts]
  (when-not (and (integer? owner-amount) (pos? owner-amount)
                 (seq subclaim-amounts) (every? #(and (integer? %) (pos? %)) subclaim-amounts)
                 (every? #(and (integer? %) (pos? %)) other-amounts)
                 (= owner-amount (reduce + subclaim-amounts)))
    (throw (ex-info "Split subclaims must be positive and preserve owner request"
                    {:owner-amount owner-amount :subclaims subclaim-amounts})))
  (let [unsplit (exact/largest-remainder-alloc
                 available (into [{:key :owner :amount owner-amount}]
                                 (map-indexed (fn [i amount] {:key [:other i] :amount amount})
                                              other-amounts)))
        split (exact/largest-remainder-alloc
               available (into (mapv (fn [i amount] {:key [:owner-part i] :amount amount})
                                     (range) subclaim-amounts)
                               (map-indexed (fn [i amount] {:key [:other i] :amount amount})
                                            other-amounts)))]
    {:baseline-owner (get-in unsplit [:allocations 0 :filled])
     :subclaims (mapv :filled (take (count subclaim-amounts) (:allocations split)))
     :aggregate (reduce + 0 (map :filled (take (count subclaim-amounts)
                                               (:allocations split))))}))

(defn settlement-state
  "Create an in-memory accounting state for explicitly modelled payments."
  [{:keys [cash restricted rows operation-root]}]
  (when-not (and (integer? cash) (not (neg? cash))
                 (integer? restricted) (not (neg? restricted))
                 (map? rows) operation-root)
    (throw (ex-info "Invalid settlement basis" {})))
  {:cash cash :restricted restricted :rows rows :operation-root operation-root
   :paid {} :operations {}})

(defn settle
  "Model one owner-authorized withdrawal. Rejections and failed transfer
   observations preserve all protected accounting state."
  [state {:keys [id owner recipient amount basis-root authorized? transfer-result]
          :as request}]
  (let [prior (get-in state [:operations id])
        entitlement (get-in state [:rows owner :funded-entitlement] 0)
        already-paid (get-in state [:paid owner] 0)
        remaining (- entitlement already-paid)]
    (cond
      (not (and state id (keyword? owner) (integer? amount) (pos? amount)))
      {:status :rejected :reason :invalid-request :state state :economic-effect? false}

      prior
      (if (= request (:request prior))
        {:status :replayed :state state :payment (:payment prior) :economic-effect? false}
        {:status :rejected :reason :conflicting-replay :state state :economic-effect? false})

      (not authorized?)
      {:status :rejected :reason :unauthorized :state state :economic-effect? false}

      (not= owner recipient)
      {:status :rejected :reason :wrong-recipient :state state :economic-effect? false}

      (not= basis-root (:operation-root state))
      {:status :rejected :reason :stale-basis :state state :economic-effect? false}

      (> amount remaining)
      {:status :rejected :reason :overclaim :state state :economic-effect? false}

      (> amount (:cash state))
      {:status :rejected :reason :insufficient-available-cash :state state :economic-effect? false}

      (= :failed transfer-result)
      {:status :transfer-failed :state state :economic-effect? false}

      (not= :success transfer-result)
      {:status :pending :state state :economic-effect? false}

      :else
      (let [payment {:owner owner :recipient recipient :amount amount}
            next-state (-> state
                           (update :cash - amount)
                           (update-in [:paid owner] (fnil + 0) amount)
                           (assoc-in [:operations id] {:request request :payment payment}))]
        {:status :paid :state next-state :payment payment :economic-effect? true}))))

(defn accounting-check
  "Check one bounded general-pool transition while separately protecting
   restricted capital. Values are aggregate integer units."
  [{:keys [opening-available opening-restricted credits payments
           closing-available closing-restricted]}]
  (let [values [opening-available opening-restricted credits payments
                closing-available closing-restricted]
        valid-input? (every? #(and (integer? %) (not (neg? %))) values)
        errors (cond-> []
                 (not valid-input?) (conj :invalid-accounting-value)
                 (and valid-input?
                      (not= (+ opening-available credits)
                            (+ payments closing-available)))
                 (conj :available-cash-not-conserved)
                 (and valid-input? (> payments (+ opening-available credits)))
                 (conj :unfunded-payment)
                 (and valid-input? (not= opening-restricted closing-restricted))
                 (conj :restricted-capital-changed))]
    {:valid? (empty? errors) :errors errors
     :available-delta (when valid-input?
                        (- (+ opening-available credits)
                           payments closing-available))
     :restricted-delta (when valid-input?
                         (- closing-restricted opening-restricted))}))

(defn account-recovery
  "Apply one residual recovery credit per owner under an explicit policy.
   Fixed entitlements remain fixed; only :rolling-residual creates new funded
   entitlement, capped to that owner's unmet request."
  [{:keys [policy rows credited recovery-events] :or {recovery-events {}} :as state}
   recovery-id recovered]
  (when-not (and (#{:fixed-entitlement :rolling-residual} policy)
                 (integer? recovered) (not (neg? recovered))
                 (map? rows) (map? credited)
                 (or (keyword? recovery-id) (string? recovery-id)))
    (throw (ex-info "Invalid recovery state" {:state state :recovery-id recovery-id
                                              :recovered recovered})))
  (if-let [prior (get recovery-events recovery-id)]
    (if (= recovered (:input-amount prior))
      (assoc state :recovery-replayed? true
             :recovery-paid (:paid prior)
             :recovery-unapplied (:unapplied prior))
      (throw (ex-info "Recovery identifier replayed with different amount"
                      {:recovery-id recovery-id :prior (:input-amount prior)
                       :actual recovered})))
    (let [unmet (into {} (map (fn [[owner row]]
                                [owner (max 0 (- (:requested row) (:funded-entitlement row)))]) rows))
          available (if (= :rolling-residual policy)
                      (min recovered (reduce + 0 (vals unmet))) 0)
          claims (mapv (fn [[owner amount]] {:owner owner :amount amount})
                       (filter (comp pos? val) unmet))
          allocations (if (pos? available)
                        (exact/largest-remainder-alloc available claims)
                        {:allocations (mapv #(assoc % :filled 0) claims)})
          credits (into {} (map (fn [claim allocation]
                                  [(:owner claim) (:filled allocation)])
                                claims (:allocations allocations)))
          credits (merge (zipmap (keys rows) (repeat 0)) credits)
          next-credited (merge-with + credited credits)
          next-rows (into {} (map (fn [[owner row]]
                                    [owner (update row :funded-entitlement +
                                                   (if (= :rolling-residual policy)
                                                     (get credits owner 0) 0))]) rows))]
      (when (some (fn [[owner amount]]
                    (> amount (get-in next-rows [owner :funded-entitlement] 0))) next-credited)
        (throw (ex-info "Recovery credit exceeds funded entitlement" {})))
      (let [paid (if (= :rolling-residual policy) available 0)
            unapplied (- recovered paid)]
        {:policy policy :rows next-rows :credited next-credited
         :recovery-events (assoc recovery-events recovery-id
                                 {:input-amount recovered :paid paid :unapplied unapplied})
         :recovery-paid paid :recovery-unapplied unapplied}))))
