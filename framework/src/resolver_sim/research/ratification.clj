(ns resolver-sim.research.ratification
  "Exact-target researcher contributions and policy-governed ratification.

   This module consumes existing signed researcher-decision.v2 artifacts. It
   does not issue governance authority, Sew rulings, settlement, or rewards."
  (:require [resolver-sim.benchmark.researcher-force-authorisation :as decisions]
            [resolver-sim.assurance.subject-decisions :as subject-decisions]
            [resolver-sim.hash.canonical :as canonical]
            [resolver-sim.hash.reference :as ref]
            [clojure.set :as set]
            [resolver-sim.research.interactions :as interactions]))

(def target-schema "prf/research-target.v1")
(def policy-schema "prf/research-ratification-policy.v1")
(def contribution-schema "prf/research-contribution.v1")
(def ratification-schema "prf/research-ratification.v1")
(def contribution-kinds #{:approve :dissent :challenge :reproduction})
(def outcomes #{:ratified :ratified-with-dissent :contested-unresolved :rejected})

(def target-fields
  #{:target/domain :target/subject-root :target/root :target/evidence-root
    :target/round-root :target/policy-root :target/schema :target/predecessor-root
    :target/manifest-root :target/composition-root})

(defn- sha256? [value]
  (ref/valid-sha256-ref? value))

(defn- round-ref? [value]
  (or (sha256? value)
      (and (string? value) (re-matches #"review-round:[0-9a-f]{64}" value))))

(defn target-root [target]
  (ref/sha256-ref
   (canonical/domain-hash :research-ratification-target-v1
                          (dissoc target :target/root))))

(defn validate-target [target]
  (let [errors (cond-> []
                 (not (map? target)) (conj :target-not-a-map)
                 (not (keyword? (:target/domain target))) (conj :invalid-domain)
                 (not (sha256? (:target/subject-root target))) (conj :invalid-subject-root)
                 (not (sha256? (:target/evidence-root target))) (conj :invalid-evidence-root)
                 (not (round-ref? (:target/round-root target))) (conj :invalid-round-root)
                 (not (sha256? (:target/policy-root target))) (conj :invalid-policy-root)
                 (not= target-schema (:schema/version target)) (conj :unsupported-target-schema)
                 (not (string? (:target/schema target))) (conj :invalid-target-schema)
                 (and (:target/predecessor-root target)
                      (not (sha256? (:target/predecessor-root target))))
                 (conj :invalid-predecessor-root)
                 (and (:target/manifest-root target)
                      (not (sha256? (:target/manifest-root target))))
                 (conj :invalid-manifest-root)
                 (and (:target/composition-root target)
                      (not (sha256? (:target/composition-root target))))
                 (conj :invalid-composition-root)
                 (and (:target/root target) (not= (:target/root target) (target-root target)))
                 (conj :target-root-mismatch))]
    {:valid? (empty? errors) :errors errors}))

(defn build-target
  [{:keys [domain subject-root evidence-root round-root policy-root schema predecessor-root
           manifest-root composition-root]}]
  (let [target (cond-> {:schema/version target-schema
                        :target/domain domain
                        :target/subject-root subject-root
                        :target/evidence-root evidence-root
                        :target/round-root round-root
                        :target/policy-root policy-root
                        :target/schema schema
                        :target/predecessor-root predecessor-root}
                 manifest-root (assoc :target/manifest-root manifest-root)
                 composition-root (assoc :target/composition-root composition-root))]
    (when-not (:valid? (validate-target target))
      (throw (ex-info "Research target is invalid" (validate-target target))))
    (assoc target :target/root (target-root target))))

(defn policy-root [policy]
  (ref/sha256-ref
   (canonical/domain-hash :research-ratification-policy-v1
                          (-> policy
                              (dissoc :policy/root)
                              (update :policy/eligible-principals #(vec (sort %)))))))

(defn validate-policy [policy]
  (let [eligible (set (:policy/eligible-principals policy))
        organisation-quotas (or (:policy/organisation-quotas policy) {})
        principal-organisations (:policy/principal-organisations policy)
        known-organisations (set (vals (if (map? principal-organisations)
                                         principal-organisations {})))
        errors (cond-> []
                 (not= policy-schema (:schema/version policy)) (conj :unsupported-policy-schema)
                 (not (keyword? (:policy/id policy))) (conj :invalid-policy-id)
                 (not (sha256? (:policy/authority-root policy))) (conj :invalid-policy-authority-root)
                 (not (vector? (:policy/eligible-principals policy))) (conj :invalid-eligible-principals)
                 (not= (count (:policy/eligible-principals policy))
                       (count (set (:policy/eligible-principals policy))))
                 (conj :duplicate-eligible-principal)
                 (empty? (:policy/eligible-principals policy)) (conj :empty-eligible-principals)
                 (not (and (integer? (:policy/threshold policy))
                           (pos? (:policy/threshold policy)))) (conj :invalid-threshold)
                 (and (integer? (:policy/threshold policy))
                      (> (:policy/threshold policy)
                         (count (:policy/eligible-principals policy))))
                 (conj :threshold-exceeds-eligible-principals)
                 (not (boolean? (:policy/allow-dissent? policy))) (conj :invalid-dissent-policy)
                 (not (boolean? (:policy/challenges-block? policy))) (conj :invalid-challenge-policy)
                 (and (contains? policy :policy/require-independent?)
                      (not (boolean? (:policy/require-independent? policy))))
                 (conj :invalid-independence-policy)
                 (and (contains? policy :policy/require-validation?)
                      (not (boolean? (:policy/require-validation? policy))))
                 (conj :invalid-validation-policy)
                 (and (:policy/require-validation? policy)
                      (not (sha256? (:policy/validation-policy-root policy))))
                 (conj :missing-validation-policy-root)
                 (not (map? organisation-quotas)) (conj :invalid-organisation-quotas)
                 (some (fn [[organisation quota]]
                         (or (not (or (keyword? organisation)
                                      (and (string? organisation) (not-empty organisation))))
                             (not (and (integer? quota) (pos? quota)))))
                       organisation-quotas)
                 (conj :invalid-organisation-quota)
                 (and (seq organisation-quotas)
                      (not (map? principal-organisations)))
                 (conj :missing-principal-organisations)
                 (and (seq organisation-quotas)
                      (not= eligible (set (keys (or principal-organisations {})))))
                 (conj :principal-organisation-coverage-mismatch)
                 (and (seq organisation-quotas)
                      (some (fn [[_ organisation]]
                              (not (or (keyword? organisation)
                                       (and (string? organisation) (not-empty organisation)))))
                            principal-organisations))
                 (conj :invalid-principal-organisation)
                 (and (seq organisation-quotas)
                      (not (set/subset? (set (keys organisation-quotas)) known-organisations)))
                 (conj :quota-organisation-without-principals)
                 (and (seq organisation-quotas)
                      (every? #(and (integer? %) (pos? %))
                              (vals organisation-quotas))
                      (> (reduce + 0 (vals organisation-quotas))
                         (:policy/threshold policy)))
                 (conj :organisation-quotas-exceed-threshold)
                 (and (:policy/root policy) (not= (:policy/root policy) (policy-root policy)))
                 (conj :policy-root-mismatch))]
    {:valid? (empty? errors) :errors errors}))

(defn build-policy
  [{:keys [id authority-root eligible-principals threshold allow-dissent?
           challenges-block? pending-challenge-hold? require-independent? require-validation?
           validation-policy-root organisation-quotas principal-organisations]
    :as options}]
  (let [policy (cond-> {:schema/version policy-schema
                        :policy/id id
                        :policy/authority-root authority-root
                        :policy/eligible-principals (vec (sort (set eligible-principals)))
                        :policy/threshold threshold
                        :policy/allow-dissent? (boolean allow-dissent?)
                        :policy/challenges-block? (boolean challenges-block?)}
                 ;; These V1 policy extensions are absent from legacy roots.
                 ;; Preserve that encoding unless a caller explicitly opts in.
                 (contains? options :require-independent?)
                 (assoc :policy/require-independent? (boolean require-independent?))
                 (contains? options :require-validation?)
                 (assoc :policy/require-validation? (boolean require-validation?))
                 ;; Pending challenge submissions never block implicitly. A
                 ;; temporary hold on them must be explicitly authorised here.
                 (contains? options :pending-challenge-hold?)
                 (assoc :policy/pending-challenge-hold? (boolean pending-challenge-hold?))
                 (contains? options :validation-policy-root)
                 (assoc :policy/validation-policy-root validation-policy-root)
                 (some? organisation-quotas)
                 (assoc :policy/organisation-quotas (into (sorted-map-by #(compare (str %1) (str %2)))
                                                          organisation-quotas))
                 (some? principal-organisations)
                 (assoc :policy/principal-organisations principal-organisations))
        validation (validate-policy policy)]
    (when-not (:valid? validation)
      (throw (ex-info "Research ratification policy is invalid" validation)))
    (assoc policy :policy/root (policy-root policy))))

(defn contribution-root [contribution]
  (ref/sha256-ref
   (canonical/domain-hash :research-contribution-v1
                          (dissoc contribution :contribution/root))))

(defn contribution-subject-root
  "Commit to the exact target, principal, contribution type, and evidence
   reference before creating the existing signed decision.v2 artifact."
  [{:keys [target-root principal-id kind evidence-root]}]
  (ref/sha256-ref
   (canonical/domain-hash :research-contribution-subject-v1
                          {:contribution/target-root target-root
                           :contribution/principal-id principal-id
                           :contribution/kind kind
                           :contribution/evidence-root evidence-root})))

(defn build-contribution
  "Bind one signed researcher-decision.v2 and optional challenge/reproduction
   evidence to the exact target. Evidence references are preserved verbatim;
   their scientific correctness is outside this admission check."
  [{:keys [target principal-id decision kind evidence-root]}]
  (let [contribution {:schema/version contribution-schema
                      :contribution/target-root (:target/root target)
                      :contribution/principal-id principal-id
                      :contribution/kind kind
                      :contribution/decision decision
                      :contribution/evidence-root evidence-root}
        errors (cond-> []
                 (not (:valid? (validate-target target))) (conj :invalid-target)
                 (not (contains? contribution-kinds kind)) (conj :invalid-kind)
                 (not= (contribution-subject-root
                        {:target-root (:target/root target)
                         :principal-id principal-id
                         :kind kind
                         :evidence-root evidence-root})
                       (:outcome/root decision))
                 (conj :decision-contribution-mismatch)
                 (not= (:target/root target) (:authorisation/request-root decision))
                 (conj :decision-request-mismatch)
                 (not= (:target/round-root target) (:review-round/hash decision))
                 (conj :decision-round-mismatch)
                 (not= decisions/decision-v2-schema-version (:schema-version decision))
                 (conj :legacy-or-unsupported-decision-schema)
                 (not= (:target/root target) (:contribution/target-root contribution))
                 (conj :contribution-target-mismatch)
                 (not (contains? #{:approve :dissent} (:decision decision)))
                 (conj :unsupported-signed-decision)
                 (not= (if (= :approve kind) :approve :dissent) (:decision decision))
                 (conj :contribution-kind-decision-mismatch)
                 (and (contains? #{:challenge :reproduction} kind)
                      (not (sha256? evidence-root))) (conj :missing-evidence-root))]
    (when (seq errors)
      (throw (ex-info "Research contribution is not bound to its target"
                      {:errors errors :target-root (:target/root target)})))
    (assoc contribution :contribution/root (contribution-root contribution))))

(defn- decision-signature-valid? [decision binding]
  (cond
    (string? (:public-key-path binding))
    (:valid? (decisions/verify-signed-decision-v2
              decision (:public-key-path binding)))

    (string? (:public-key-content binding))
    (:valid? (decisions/verify-signed-decision-v2-with-public-key-content
              decision (:public-key-content binding)))

    :else false))

(defn- contribution-errors [target policy contribution key-bindings]
  (let [decision (:contribution/decision contribution)
        principal (:contribution/principal-id contribution)
        binding (get key-bindings (:researcher/id decision))]
    (cond-> []
      (not= (:target/root target) (:contribution/target-root contribution))
      (conj :foreign-target)
      (not (some #{principal} (:policy/eligible-principals policy)))
      (conj :ineligible-principal)
      (not= principal (:principal/id binding)) (conj :principal-binding-mismatch)
      (not= (:researcher/id decision) (:researcher/id binding))
      (conj :researcher-binding-mismatch)
      (and (:signing-key/id binding)
           (not= (:signing-key/id binding) (:signing-key/id decision)))
      (conj :signing-key-binding-mismatch)
      (not (decision-signature-valid? decision binding)) (conj :invalid-signature)
      (not= contribution-schema (:schema/version contribution)) (conj :invalid-contribution-schema)
      (not= (:contribution/root contribution) (contribution-root contribution))
      (conj :contribution-root-mismatch)
      (not= (contribution-subject-root
             {:target-root (:target/root target)
              :principal-id principal
              :kind (:contribution/kind contribution)
              :evidence-root (:contribution/evidence-root contribution)})
            (:outcome/root decision)) (conj :decision-contribution-mismatch)
      (not= (:target/root target) (:authorisation/request-root decision))
      (conj :request-target-mismatch)
      (not= (:target/round-root target) (:review-round/hash decision))
      (conj :round-mismatch))))

(defn- eligibility-request [target policy check]
  {:activity-root (or (:eligibility/scope-root check) (:target/root target))
   :target-root (when (:eligibility/scope-root check) (:target/root target))
   :policy-root (:policy/root policy)
   :researcher (:eligibility/researcher check)
   :reviewer (:eligibility/reviewer check)
   :as-of (:eligibility/as-of check)
   :relationships (:eligibility/relationships check)
   :relationships-complete? (:eligibility/relationships-complete? check)
   :eligibility-assessment (:eligibility/assessment check)})

(defn eligibility-evaluation-for
  "The independence result and eligibility basis ratification evaluates for one
   independence `check` against `target` (see `eligibility-basis-for`)."
  [target policy check]
  (interactions/eligibility-evaluation (eligibility-request target policy check)))

(defn eligibility-basis-for
  "The eligibility basis ratification evaluates for one independence `check`
   against `target`. A check may carry `:eligibility/scope-root`, the activity
   whose relationship records apply (for example the original research subject
   when a successor is ratified). The basis is then evaluated under that scope and
   bound to this target, so a prior and a successor ratification never share a
   basis and no independence verdict is inherited between them. Without a scope
   root the target's own root is the scope."
  [target policy check]
  (interactions/eligibility-basis (eligibility-request target policy check)))

(defn- pairwise-independence [target policy approvals checks]
  (if-not (:policy/require-independent? policy)
    {:status :not-required :count (count approvals) :basis-roots []}
    (let [principals (vec (sort (distinct (map :contribution/principal-id approvals))))
          required-pairs (for [i (range (count principals))
                               j (range (inc i) (count principals))]
                           [(nth principals i) (nth principals j)])
          evaluated (mapv
                     (fn [[left right]]
                       (let [check (some (fn [c]
                                           (let [refs (set (map :principal/ref
                                                                [(:eligibility/researcher c)
                                                                 (:eligibility/reviewer c)]))]
                                             (when (= refs #{(str left) (str right)}) c)))
                                         checks)
                             basis (when check (eligibility-basis-for target policy check))]
                         {:pair [left right]
                          :basis basis
                          :valid? (and basis
                                       (= #{(str left) (str right)}
                                          #{(get-in basis [:eligibility/researcher :principal/ref])
                                            (get-in basis [:eligibility/reviewer :principal/ref])})
                                       (= :independent (:eligibility/result basis)))}))
                     required-pairs)
          status (cond
                   (empty? required-pairs) :independent
                   (every? :valid? evaluated) :independent
                   :else :unresolved)]
      {:status status
       :count (if (= :independent status) (count approvals) 0)
       :basis-roots (->> evaluated (keep #(get-in % [:basis :eligibility/root]))
                         distinct sort vec)})))

(def challenge-disposition-statuses #{:upheld :rejected :inconclusive :closed :superseded})

(defn finding-challenge-root [challenge]
  (ref/sha256-ref
   (canonical/domain-hash :research-contribution-v1
                          (dissoc challenge :challenge/root))))

(defn build-finding-challenge
  "Create an append-only formal challenge bound to one exact target and round.
   Discussion and ordinary dissent remain contribution kinds without this
   bonded, adjudicated challenge record."
  [{:keys [target author-principal challenger-principal assertion evidence-roots]}]
  (let [challenge {:schema/version "prf/research-finding-challenge.v1"
                   :challenge/target-root (:target/root target)
                   :challenge/policy-root (:target/policy-root target)
                   :challenge/round-root (:target/round-root target)
                   :challenge/author-principal author-principal
                   :challenge/challenger-principal challenger-principal
                   :challenge/assertion assertion
                   :challenge/evidence-roots (vec (sort (distinct evidence-roots)))
                   :challenge/status :pending}]
    (when-not (and (:valid? (validate-target target))
                   (interactions/valid-principal? author-principal)
                   (interactions/valid-principal? challenger-principal)
                   (not= (:principal/ref author-principal)
                         (:principal/ref challenger-principal))
                   (string? assertion) (seq assertion)
                   (vector? evidence-roots) (seq evidence-roots)
                   (every? sha256? evidence-roots))
      (throw (ex-info "Invalid finding challenge" {:error :invalid-finding-challenge})))
    (assoc challenge :challenge/root (finding-challenge-root challenge))))

(defn challenge-disposition-root [disposition]
  (ref/sha256-ref
   (canonical/domain-hash :research-ratification-v1
                          (dissoc disposition :challenge/disposition-root
                                  :challenge/disposition-decision))))

(defn build-challenge-disposition
  "Bind a verified adjudication to the challenge, target, policy and round.
   `decision` is the existing signed researcher-decision.v2 artifact; its
   outcome/root commits this complete disposition."
  [{:keys [challenge status adjudicator evidence-root successor-target-root
           decision]}]
  (let [disposition {:schema/version "prf/research-finding-challenge-disposition.v1"
                     :challenge/root (:challenge/root challenge)
                     :challenge/target-root (:challenge/target-root challenge)
                     :challenge/policy-root (:challenge/policy-root challenge)
                     :challenge/round-root (:challenge/round-root challenge)
                     :challenge/status status
                     :challenge/adjudicator adjudicator
                     :challenge/evidence-root evidence-root
                     :challenge/successor-target-root successor-target-root}
        root (challenge-disposition-root disposition)]
    (when-not (and (= root (:outcome/root decision))
                   (= (:challenge/target-root challenge) (:authorisation/request-root decision))
                   (= (:challenge/round-root challenge) (:review-round/hash decision))
                   (= :approve (:decision decision))
                   (contains? challenge-disposition-statuses status)
                   (sha256? (:challenge/root challenge))
                   (= (:challenge/root challenge) (finding-challenge-root challenge))
                   (sha256? evidence-root)
                   (if (= :superseded status)
                     (sha256? successor-target-root)
                     (nil? successor-target-root))
                   (map? adjudicator)
                   (string? (:principal/ref adjudicator))
                   (seq (:principal/ref adjudicator)))
      (throw (ex-info "Challenge disposition is not bound to its signed decision"
                      {:error :invalid-challenge-disposition})))
    (assoc disposition :challenge/disposition-root root
           :challenge/disposition-decision decision)))

(defn- independent-adjudicator? [target policy adjudicator party checks]
  (let [check (some (fn [candidate]
                      (let [refs (set (map :principal/ref
                                           [(:eligibility/researcher candidate)
                                            (:eligibility/reviewer candidate)]))]
                        (when (= refs #{(:principal/ref adjudicator)
                                        (:principal/ref party)}) candidate)))
                    checks)
        basis (when check (eligibility-basis-for target policy check))
        observed-refs (when basis (remove nil? [(get-in basis [:eligibility/researcher :principal/ref])
                                                (get-in basis [:eligibility/reviewer :principal/ref])]))]
    (when (and check (= 2 (count observed-refs))
               (= #{(:principal/ref adjudicator) (:principal/ref party)} (set observed-refs))
               (= :independent (:eligibility/result basis)))
      (:eligibility/root basis))))

(defn validate-challenge-disposition
  "Reconstruct a disposition from its signed decision and two scoped
   independence bases: adjudicator versus author, and adjudicator versus
   challenger. Missing independence leaves the challenge unresolved."
  [target policy challenge disposition key-bindings independence-checks]
  (let [decision (:challenge/disposition-decision disposition)
        superseded? (= :superseded (:challenge/status disposition))
        expected-target-root (if superseded?
                               (:target/predecessor-root target)
                               (:target/root target))
        binding (get key-bindings (:researcher/id decision))
        author-basis (independent-adjudicator? target policy
                                               (:challenge/adjudicator disposition)
                                               (:challenge/author-principal challenge)
                                               independence-checks)
        challenger-basis (independent-adjudicator? target policy
                                                   (:challenge/adjudicator disposition)
                                                   (:challenge/challenger-principal challenge)
                                                   independence-checks)
        errors (cond-> []
                 (not= expected-target-root (:challenge/target-root challenge))
                 (conj :challenge-target-mismatch)
                 (not= (:challenge/root challenge) (finding-challenge-root challenge))
                 (conj :challenge-root-mismatch)
                 (not= (:challenge/root challenge) (:challenge/root disposition))
                 (conj :disposition-challenge-mismatch)
                 (not= (:challenge/target-root challenge) (:challenge/target-root disposition))
                 (conj :disposition-target-mismatch)
                 (not= (:policy/root policy) (:challenge/policy-root disposition))
                 (conj :disposition-policy-mismatch)
                 (not= (:challenge/round-root challenge) (:challenge/round-root disposition))
                 (conj :disposition-round-mismatch)
                 (not (contains? challenge-disposition-statuses (:challenge/status disposition)))
                 (conj :unsupported-challenge-status)
                 (not= (:challenge/disposition-root disposition)
                       (challenge-disposition-root disposition))
                 (conj :disposition-root-mismatch)
                 (not= (:challenge/disposition-root disposition) (:outcome/root decision))
                 (conj :disposition-signature-binding-mismatch)
                 (not= (:challenge/target-root challenge) (:authorisation/request-root decision))
                 (conj :disposition-request-mismatch)
                 (not= (:challenge/round-root challenge) (:review-round/hash decision))
                 (conj :disposition-round-signature-mismatch)
                 (not= (:principal/ref (:challenge/adjudicator disposition))
                       (:principal/id binding))
                 (conj :adjudicator-principal-mismatch)
                 (not= :approve (:decision decision)) (conj :disposition-not-approved)
                 (not (decision-signature-valid? decision binding))
                 (conj :invalid-disposition-signature)
                 (nil? author-basis) (conj :adjudicator-not-independent-of-author)
                 (nil? challenger-basis) (conj :adjudicator-not-independent-of-challenger)
                 (and (= :superseded (:challenge/status disposition))
                      (not (and (= (:target/predecessor-root target)
                                   (:challenge/target-root challenge))
                                (= (:policy/root policy) (:challenge/policy-root challenge))
                                (= (:target/root target)
                                   (:challenge/successor-target-root disposition)))))
                 (conj :invalid-challenge-supersession))]
    {:valid? (empty? errors) :errors errors
     :basis-roots (vec (sort (remove nil? [author-basis challenger-basis])))}))

(declare ratification-root)

(defn- challenge-review [target policy challenges challenge-records
                         challenge-dispositions key-bindings independence-checks
                         prior-ratification]
  (let [records (into {} (map (juxt :challenge/root identity) challenge-records))
        dispositions (group-by :challenge/root challenge-dispositions)
        successor? (some? (:target/predecessor-root target))
        prior-valid? (if-not successor?
                       true
                       (and prior-ratification
                            (= (:target/predecessor-root target)
                               (:ratification/target-root prior-ratification))
                            (= (:policy/root policy)
                               (:ratification/policy-root prior-ratification))
                            (= (:ratification/root prior-ratification)
                               (ratification-root prior-ratification))))
        carried-roots (if prior-valid?
                        (->> (:ratification/challenge-records prior-ratification)
                             (filter :blocking?) (map :challenge/root)
                             (filter sha256?) distinct vec)
                        [])
        current-roots (set (map :contribution/evidence-root challenges))
        all-challenges (vec (concat challenges
                                    (for [root carried-roots
                                          :when (not (contains? current-roots root))]
                                      {:contribution/evidence-root root
                                       :contribution/kind :challenge})))
        reviewed
        (mapv (fn [contribution]
                (let [root (:contribution/evidence-root contribution)
                      challenge (get records root)
                      ds (get dispositions root [])
                      prior-target? (= (:target/predecessor-root target)
                                       (:challenge/target-root challenge))
                      current-target? (= (:target/root target)
                                         (:challenge/target-root challenge))
                      ;; Classification (see the challenge applicability brief):
                      ;; inapplicable  - verifiably never claimed this context; not blocking
                      ;; defective     - claims this context but violates a mandatory binding; not blocking
                      ;; undetermined  - applicability or resolution cannot be established; blocking (fail closed)
                      ;; resolved      - no longer unresolved; not blocking
                      ;; pending       - submitted, no disposition; blocking only under an explicit policy hold
                      claims-policy? (= (:policy/root policy) (:challenge/policy-root challenge))
                      claims-target? (or current-target? prior-target?)]
                  (cond
                    (nil? challenge)
                    {:challenge/root root :status :undetermined :blocking? true
                     :reason :challenge-record-missing}
                    (or (nil? (:challenge/target-root challenge))
                        (nil? (:challenge/policy-root challenge)))
                    {:challenge/root root :status :undetermined :blocking? true
                     :reason :applicability-undetermined}
                    (not (and claims-policy? claims-target?))
                    {:challenge/root root :status :inapplicable :blocking? false
                     :reason :context-mismatch}
                    (not= root (finding-challenge-root challenge))
                    {:challenge/root root :status :defective :blocking? false
                     :reason :finding-binding-violated}
                    (not= :pending (:challenge/status challenge))
                    {:challenge/root root :status :resolved :blocking? false
                     :reason :not-unresolved}
                    (empty? ds)
                    {:challenge/root root :status :pending
                     :blocking? (boolean (:policy/pending-challenge-hold? policy))
                     :reason :pending-submission}
                    :else
                    ;; Invalid dispositions are rejected transitions: they are never applied,
                    ;; so they can neither resolve, reopen nor block a challenge on their own.
                    (let [checked (mapv (fn [disposition]
                                          {:disposition disposition
                                           :validation (validate-challenge-disposition
                                                        target policy challenge disposition
                                                        key-bindings independence-checks)})
                                        ds)
                          valid (filterv #(:valid? (:validation %)) checked)]
                      (cond
                        (empty? valid)
                        ;; A required disposition cannot be established: undetermined, fail closed.
                        {:challenge/root root :status :undetermined :blocking? true
                         :reason :no-valid-disposition
                         :rejected-dispositions (count checked)}
                        (> (count valid) 1)
                        {:challenge/root root :status :undetermined :blocking? true
                         :reason :competing-valid-dispositions}
                        :else
                        (let [{:keys [disposition validation]} (first valid)
                              status (:challenge/status disposition)]
                          {:challenge/root root :status status
                           :blocking? (contains? #{:upheld :inconclusive} status)
                           :rejected-dispositions (- (count checked) 1)
                           :disposition/root (:challenge/disposition-root disposition)
                           :eligibility-basis-roots (:basis-roots validation)}))))))
              all-challenges)
        reviewed (cond-> reviewed
                   (and successor? (not prior-valid?))
                   (conj {:challenge/root (:target/predecessor-root target)
                          :status :undetermined :blocking? true
                          :reason :predecessor-ratification-missing-or-invalid}))]
    {:status (cond
               (empty? reviewed) :none
               (some #(= :undetermined (:status %)) reviewed) :undetermined
               (some #(= :upheld (:status %)) reviewed) :upheld
               (some #(= :inconclusive (:status %)) reviewed) :inconclusive
               (some #(= :pending (:status %)) reviewed) :pending
               :else :closed)
     :blocking-roots (->> reviewed (filter :blocking?) (map :challenge/root) sort vec)
     :records reviewed}))

(defn- valid-interaction-record? [target record]
  (try
    (let [event (dissoc record :interaction/sequence :interaction/previous-root)
          rebuilt (interactions/build-interaction
                   {:activity-root (:interaction/activity-root event)
                    :actor (:interaction/actor event)
                    :role (:interaction/role event)
                    :action (:interaction/action event)
                    :subject-root (:interaction/subject-root event)
                    :evidence-roots (:interaction/evidence-roots event)
                    :response-to (:interaction/response-to event)
                    :responsibility (:interaction/responsibility event)
                    :outcome (:interaction/outcome event)
                    :disposition (:interaction/disposition event)})]
      (and (= (:target/root target) (:interaction/activity-root event))
           (= (:interaction/root rebuilt) (:interaction/root event))
           (or (nil? (:interaction/sequence record))
               (and (integer? (:interaction/sequence record))
                    (not (neg? (:interaction/sequence record)))))
           (or (nil? (:interaction/previous-root record))
               (sha256? (:interaction/previous-root record)))))
    (catch Exception _ false)))

(defn- mandatory-validation [target policy validation]
  (if-not (:policy/require-validation? policy)
    {:status :not-required}
    (try
      (let [{validation-policy :policy :keys [subject subjects history verifier
                                              signature-operations]} validation
            subject-root (:target/subject-root target)
            state (when (and validation-policy subject subjects (vector? history)
                             (ifn? verifier) (map? signature-operations))
                    (subject-decisions/reconstruct signature-operations
                                                   validation-policy verifier subjects history))
            decision (get-in state [:decisions subject-root])
            bound-subject? (and (= subject-root (:artifact/root subject))
                                (= subject-root (subject-decisions/artifact-root subject))
                                (= (:target/evidence-root target)
                                   (or (:evidence/root subject)
                                       (:validation/evidence-root subject))))
            policy-bound? (= (:policy/validation-policy-root policy)
                             (:artifact/root validation-policy))]
        (cond
          (not (and bound-subject? policy-bound?))
          {:status :unresolved :reason :validation-subject-or-policy-mismatch}

          (= :reject (:decision decision))
          {:status :rejected :decision/root (:artifact/root decision)}

          (and (= :accept (:decision decision))
               (= subject-root (get-in state [:authoritative :subject/root]))
               (sha256? (get-in state [:authoritative :ratification/root])))
          {:status :accepted :decision/root (:artifact/root decision)
           :ratification/root (get-in state [:authoritative :ratification/root])}

          :else {:status :unresolved :reason :mandatory-validation-not-ratified}))
      (catch Exception _
        {:status :unresolved :reason :mandatory-validation-reconstruction-failed}))))

(defn ratification-root [ratification]
  (ref/sha256-ref
   (canonical/domain-hash :research-ratification-v1
                          (dissoc ratification :ratification/root))))

(defn reconstruct-ratification
  "Independently evaluate contributions against a target and policy. Key
   bindings map researcher IDs to {:principal/id ... :public-key-path ...}.
   Returns a deterministic artifact or throws with typed validation errors."
  [{:keys [target policy contributions key-bindings independence-checks
           challenge-records challenge-dispositions mandatory-validation-input
           interaction-records prior-ratification]}]
  (let [target-errors (:errors (validate-target target))
        policy-errors (:errors (validate-policy policy))
        contributions (vec contributions)
        interaction-records (vec interaction-records)
        per-contribution (mapv #(contribution-errors target policy % key-bindings)
                               contributions)
        errors (cond-> []
                 (seq target-errors) (into (map #(keyword (str "target-" (name %))) target-errors))
                 (seq policy-errors) (into (map #(keyword (str "policy-" (name %))) policy-errors))
                 (not= (:target/policy-root target) (:policy/root policy))
                 (conj :target-policy-mismatch)
                 (some seq per-contribution) (conj :invalid-contribution)
                 (not= (count contributions)
                       (count (set (map :researcher/id (map :contribution/decision contributions)))))
                 (conj :duplicate-researcher)
                 (not= (count contributions)
                       (count (set (map :contribution/principal-id contributions))))
                 (conj :duplicate-principal)
                 (not-every? #(valid-interaction-record? target %) interaction-records)
                 (conj :invalid-interaction-record)
                 (not= (count interaction-records)
                       (count (set (map :interaction/root interaction-records))))
                 (conj :duplicate-interaction-root))]
    (when (seq errors)
      (throw (ex-info "Research ratification inputs failed verification"
                      {:errors errors :contribution-errors per-contribution})))
    (let [approvals (filter #(= :approve (get-in % [:contribution/decision :decision])) contributions)
          dissents (filter #(= :dissent (get-in % [:contribution/decision :decision])) contributions)
          challenges (filter #(= :challenge (:contribution/kind %)) contributions)
          organisation-quotas (or (:policy/organisation-quotas policy) {})
          principal-organisations (or (:policy/principal-organisations policy) {})
          organisation-approval-counts
          (into (sorted-map-by #(compare (str %1) (str %2)))
                (map (fn [[organisation quota]]
                       [organisation
                        {:required quota
                         :approved (count (filter #(= organisation
                                                      (get principal-organisations
                                                           (:contribution/principal-id %)))
                                                  approvals))}]))
                organisation-quotas)
          organisation-quorum-met?
          (every? (fn [[_ {:keys [required approved]}]] (>= approved required))
                  organisation-approval-counts)
          challenge-result (challenge-review target policy challenges
                                             (vec challenge-records)
                                             (vec challenge-dispositions)
                                             key-bindings (vec independence-checks)
                                             prior-ratification)
          validation-result (mandatory-validation target policy mandatory-validation-input)
          complete? (= (set (:policy/eligible-principals policy))
                       (set (map :contribution/principal-id contributions)))
          independence-result (pairwise-independence target policy approvals
                                                     (vec independence-checks))
          legacy-v1? (and (not-any? #(contains? policy %)
                                    [:policy/require-independent?
                                     :policy/require-validation?
                                     :policy/validation-policy-root
                                     :policy/organisation-quotas
                                     :policy/principal-organisations])
                          (empty? independence-checks)
                          (empty? challenges)
                          (empty? challenge-records)
                          (empty? challenge-dispositions)
                          (nil? mandatory-validation-input)
                          (empty? interaction-records)
                          (nil? prior-ratification))
          status (cond
                   (and (not legacy-v1?) (= :rejected (:status validation-result))) :rejected
                   (and (not legacy-v1?) (= :unresolved (:status validation-result)))
                   :contested-unresolved
                   (and (not legacy-v1?) (seq organisation-quotas)
                        (not organisation-quorum-met?))
                   (if complete? :rejected :contested-unresolved)
                   (and (not legacy-v1?) (:policy/require-independent? policy)
                        (= :unresolved (:status independence-result))) :contested-unresolved
                   (if legacy-v1?
                     (< (count approvals) (:policy/threshold policy))
                     (< (:count independence-result) (:policy/threshold policy)))
                   (if complete? :rejected :contested-unresolved)
                   (and (:policy/challenges-block? policy)
                        (if legacy-v1? (seq challenges)
                            (seq (:blocking-roots challenge-result)))) :contested-unresolved
                   (and (seq dissents) (not (:policy/allow-dissent? policy))) :contested-unresolved
                   (seq dissents) :ratified-with-dissent
                   :else :ratified)
          legacy-base {:schema/version ratification-schema
                       :ratification/target-root (:target/root target)
                       :ratification/policy-root (:policy/root policy)
                       :ratification/contribution-roots
                       (vec (sort (map :contribution/root contributions)))
                       :ratification/approval-count (count approvals)
                       :ratification/dissent-count (count dissents)
                       :ratification/challenge-roots
                       (vec (sort (keep :contribution/evidence-root challenges)))
                       :ratification/status status
                       :ratification/operational-authority? false}
          extended-base {:schema/version ratification-schema
                         :ratification/target-root (:target/root target)
                         :ratification/policy-root (:policy/root policy)
                         :ratification/prior-round-root (:target/predecessor-root target)
                         :ratification/contribution-roots
                         (vec (sort (map :contribution/root contributions)))
                         :ratification/approval-count (count approvals)
                         :ratification/independent-approval-count (:count independence-result)
                         :ratification/independence-status (:status independence-result)
                         :ratification/eligibility-basis-roots (:basis-roots independence-result)
                         :ratification/dissent-count (count dissents)
                         :ratification/challenge-roots
                         (vec (sort (keep :contribution/evidence-root challenges)))
                         :ratification/challenge-status (:status challenge-result)
                         :ratification/challenge-records (:records challenge-result)
                         :ratification/validation-status (:status validation-result)
                         :ratification/validation-decision-root (:decision/root validation-result)
                         :ratification/validation-ratification-root (:ratification/root validation-result)
                         :ratification/interaction-roots
                         (vec (sort (map :interaction/root interaction-records)))
                         :ratification/interaction-records
                         (vec (sort-by :interaction/sequence interaction-records))
                         :ratification/status status
                         :ratification/operational-authority? false}
          base (if legacy-v1? legacy-base extended-base)
          artifact (cond-> base
                     (seq organisation-quotas)
                     (assoc :ratification/organisation-approval-counts
                            organisation-approval-counts))]
      (assoc artifact :ratification/root (ratification-root artifact)))))

(defn validate-ratification
  "Reconstruct and compare the complete persisted result; a stored status is
   never accepted as evidence on its own."
  [persisted inputs]
  (try
    (let [expected (reconstruct-ratification inputs)]
      {:valid? (= persisted expected)
       :errors (cond-> []
                 (not= persisted expected) (conj :ratification-mismatch)
                 (not= (:ratification/root persisted) (ratification-root persisted))
                 (conj :ratification-root-mismatch))})
    (catch clojure.lang.ExceptionInfo error
      {:valid? false :errors (or (:errors (ex-data error)) [:invalid-inputs])})))
