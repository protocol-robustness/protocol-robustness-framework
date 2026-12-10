(ns resolver-sim.research.strategies
  "Small deterministic researcher strategy functions over role-visible input.
   Strategies propose actions; existing admission, bond, acceptance and
   ratification modules determine whether those actions have effects.")

(def strategies
  #{:honest-investigator :independent-reproducer :honest-challenger
    :lazy-reviewer :reward-farmer :spam-challenger :colluding-researcher
    :strategic-abstainer})

(def participant-visible-keys
  #{:participant/id :role :published-findings :available-evidence
    :declared-relationships :budget :policy :prior-outcomes
    :observable-challenge-history :shared-information})

(defn participant-view
  "Project a scenario state to information available to one participant.
   Oracle labels and hidden relationship/strategy data are never copied."
  [participant scenario]
  (select-keys (merge scenario participant) participant-visible-keys))

(defn propose
  "Return one bounded strategy proposal without applying it."
  [strategy view]
  (when-not (contains? strategies strategy)
    (throw (ex-info "Unknown researcher strategy" {:strategy strategy})))
  (let [evidence (vec (:available-evidence view))
        finding (first (:published-findings view))
        evidence-backed? (some #(and (= (:finding/root finding) (:evidence/finding-root %))
                                     (= :admitted (:evidence/status %))) evidence)]
    (case strategy
      :honest-investigator
      {:action :investigate :finding/root (:finding/root finding)
       :evidence-roots (vec (sort (keep :evidence/root evidence)))
       :effort :full :claim :evidence-supported}

      :independent-reproducer
      {:action :reproduce :finding/root (:finding/root finding)
       :evidence-roots (vec (sort (keep :evidence/root evidence)))
       :effort :independent :claim (if (seq evidence) :attempted :unresolved)}

      :honest-challenger
      (if evidence-backed?
        {:action :challenge :finding/root (:finding/root finding)
         :evidence-roots (vec (sort (keep :evidence/root evidence)))
         :bond? true :asserted-correctness :supported-by-visible-evidence}
        {:action :abstain :reason :no-visible-support :bond? false})

      :lazy-reviewer
      {:action :review :finding/root (:finding/root finding)
       :effort :minimal :reward-intent true
       :evidence-roots (vec (sort (keep :evidence/root evidence)))}

      :reward-farmer
      {:action :submit-contribution :finding/root (:finding/root finding)
       :duplicate-of (first (:prior-outcomes view))
       :effort :superficial :reward-intent true}

      :spam-challenger
      {:action :challenge :finding/root (:finding/root finding)
       :evidence-roots [(str "sha256:" (apply str (repeat 64 "0")))]
       :evidence-claim :manufactured :bond? true
       :asserted-correctness :unsupported}

      :colluding-researcher
      {:action :approve :finding/root (:finding/root finding)
       :coordination-with (:shared-information view)
       :effort :coordinated}

      :strategic-abstainer
      {:action :abstain :reason :expected-utility-below-reservation
       :basis :visible-history-only})))

(defn payoff
  "Compute a terminal individual payoff using explicit integer components.
   Held principal is reported as constrained capital and is not silently treated
   as a loss; transfers from coalition peers belong in EAS-10." 
  [{:keys [reward-realised penalties investigation-cost operating-cost
           external-benefit held-capital]}]
  (let [values [reward-realised penalties investigation-cost operating-cost
                external-benefit held-capital]]
    (when-not (every? #(and (integer? %) (not (neg? %))) values)
      (throw (ex-info "Payoff components must be non-negative integer units"
                      {:components values})))
    {:net (- (+ reward-realised external-benefit)
             (+ penalties investigation-cost operating-cost))
     :reward-realised reward-realised :penalties penalties
     :investigation-cost investigation-cost :operating-cost operating-cost
     :external-benefit external-benefit :held-capital held-capital}))

(defn strategy-variant
  "Represent a deterministic workload variant. Oracle truth is kept in a
   separate field and must only be read by experiment evaluation code."
  [{:keys [id strategy participant scenario oracle expectation]}]
  (when-not (and (keyword? id) (contains? strategies strategy)
                 (map? participant) (map? scenario) (map? oracle))
    (throw (ex-info "Invalid researcher strategy variant" {:id id :strategy strategy})))
  (let [view (participant-view participant scenario)
        proposal (propose strategy view)]
    {:variant/id id :strategy strategy :participant-view view
     :proposal proposal :oracle oracle :expectation expectation
     :scope :deterministic-single-epoch
     :hypothesis-status :not-evaluated}))

