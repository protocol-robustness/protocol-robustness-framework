(ns resolver-sim.definitions.registry
  "Canonical semantic definitions registry used by replay/report/evidence/Clerk."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [resolver-sim.evidence.confidence :as confidence]
            [resolver-sim.config.paths :as paths]))

(def purposes
  {:regression {:label "Regression" :default-story-family :scenario-deep-dive}
   :adversarial-robustness {:label "Adversarial Robustness" :default-story-family :threat-detected}
   :theory-falsification {:label "Theory Falsification" :default-story-family :theory-falsification}
   :unclassified {:label "Unclassified (v1.0)" :default-story-family :scenario-deep-dive}})

(def statuses
  {:not-evaluated {:label "Not evaluated: no theory block"}
   :not-falsified {:label "Not falsified in this replay"}
   :falsified     {:label "Falsified by this replay"}
   :inconclusive  {:label "Inconclusive: evidence incomplete or invalid"}
   :not-applicable {:label "Not applicable"}})

(def proxy-statuses
  "Human-facing labels for mechanism/equilibrium validator status (not metric falsification)."
  {:pass            {:label "Proxy check passed"}
   :fail            {:label "Proxy check failed"}
   :inconclusive    {:label "Proxy check inconclusive"}
   :not-applicable  {:label "Proxy check not applicable"}
   :not-checked     {:label "Proxy check not run"}})

(def severities
  {:critical {:rank 4}
   :high {:rank 3}
   :medium {:rank 2}
   :low {:rank 1}})

(def story-families
  {:theory-falsification {:label "Theory falsification"}
   :threat-detected {:label "Threat detected"}
   :scenario-deep-dive {:label "Scenario deep dive"}
   :deflection {:label "Deflection"}
   :deadline-boundary {:label "Deadline boundary"}
   :collusion {:label "Collusion"}
   :economic-solvency {:label "Economic solvency"}})

(def confidence-levels
  "Confidence level metadata.
   Delegates to resolver-sim.evidence.confidence for canonical vocabulary.
   Scores are ordinal ranks (not calibrated probabilities) for ordering and display."
  (let [rank->score {3 0.9, 2 0.6, 1 0.3}]
    (into {} (map (fn [lvl]
                    [lvl {:score (get rank->score (confidence/confidence-score lvl) 0.0)}])
                  confidence/levels))))

(defn- load-speds-definitions
  "Load SPEDS definitions from the first available source:
   1. PRF_DEFINITIONS_PATH environment variable (explicit override)
   2. Classpath resource at data/speds/definitions.edn (embedded in jar)
   3. Filesystem path data/speds/definitions.edn (development checkout)

   Returns the parsed EDN map, or nil if no source found."
  []
  (or (try (some-> (System/getenv "PRF_DEFINITIONS_PATH")
                   io/file slurp edn/read-string)
           (catch Exception _ nil))
      (try (some-> (io/resource (paths/speds-definitions))
                   slurp edn/read-string)
           (catch Exception _ nil))
      (try (some-> (paths/speds-definitions)
                   io/file slurp edn/read-string)
           (catch Exception _ nil))))

(def ^:private speds-definitions
  "SPEDS semantic definitions loaded via resource chain (env → classpath → filesystem)."
  (delay (load-speds-definitions)))

(def speds-purpose-kind
  (get @speds-definitions :speds-purpose-kind))

(def speds-purpose-classification
  (get @speds-definitions :speds-purpose-classification))

(def status->story-family
  {:falsified :theory-falsification
   :not-falsified :scenario-deep-dive
   :inconclusive :scenario-deep-dive
   :not-evaluated :scenario-deep-dive})

(def transitions
  {:create_escrow {:label "Create escrow"}
   :raise_dispute {:label "Raise dispute"}
   :execute_resolution {:label "Execute resolution"}
   :execute_pending_settlement {:label "Execute pending settlement"}
   :automate_timed_actions {:label "Automate timed actions"}
   :release {:label "Release"}
   :sender_cancel {:label "Sender cancel"}
   :recipient_cancel {:label "Recipient cancel"}
   :auto_cancel_disputed {:label "Auto-cancel disputed"}
   :escalate_dispute {:label "Escalate dispute"}
   :register_stake {:label "Register stake"}
   :challenge_resolution {:label "Challenge resolution"}
   :submit_evidence {:label "Submit evidence"}})

(def transition-metadata
  {:create_escrow {:allowed-sources [:none]
                   :allowed-targets [:pending]
                   :guards [:unpaused :valid-params]
                   :actor-permissions [:sender]
                   :pause-effect :blocked-when-paused}
   :raise_dispute {:allowed-sources [:pending]
                   :allowed-targets [:disputed]
                   :guards [:participant :state-pending]
                   :actor-permissions [:sender :recipient]
                   :pause-effect :blocked-when-paused}
   :execute_resolution {:allowed-sources [:disputed]
                        :allowed-targets [:released :refunded]
                        :guards [:authorized-resolver :state-disputed]
                        :actor-permissions [:resolver]
                        :pause-effect :blocked-when-paused}
   :execute_pending_settlement {:allowed-sources [:disputed]
                                :allowed-targets [:released :refunded]
                                :guards [:pending-exists :deadline-expired]
                                :actor-permissions [:keeper :executor]
                                :pause-effect :blocked-when-paused}
   :automate_timed_actions {:allowed-sources [:pending :disputed]
                            :allowed-targets [:pending :released :refunded]
                            :guards [:deadline-eligible]
                            :actor-permissions [:keeper]
                            :pause-effect :blocked-when-paused}
   :release {:allowed-sources [:pending]
             :allowed-targets [:released]
             :guards [:authorized-release]
             :actor-permissions [:sender :authorized-release-address]
             :pause-effect :blocked-when-paused}
   :sender_cancel {:allowed-sources [:pending]
                   :allowed-targets [:pending]
                   :guards [:caller-is-sender]
                   :actor-permissions [:sender]
                   :pause-effect :blocked-when-paused}
   :recipient_cancel {:allowed-sources [:pending]
                      :allowed-targets [:pending :refunded]
                      :guards [:caller-is-recipient]
                      :actor-permissions [:recipient]
                      :pause-effect :blocked-when-paused}
   :auto_cancel_disputed {:allowed-sources [:disputed]
                          :allowed-targets [:refunded]
                          :guards [:timeout-expired]
                          :actor-permissions [:keeper]
                          :pause-effect :blocked-when-paused}
   :escalate_dispute {:allowed-sources [:disputed]
                      :allowed-targets [:disputed]
                      :guards [:pending-exists :appeal-window-open :max-level-not-reached]
                      :actor-permissions [:sender :recipient]
                      :pause-effect :blocked-when-paused}
   :register_stake {:allowed-sources [:none]
                    :allowed-targets [:none]
                    :guards [:stake-params-valid]
                    :actor-permissions [:resolver]
                    :pause-effect :blocked-when-paused}
   :challenge_resolution {:allowed-sources [:disputed]
                          :allowed-targets [:disputed]
                          :guards [:resolution-exists :challenge-window-open]
                          :actor-permissions [:challenger :watchdog]
                          :pause-effect :blocked-when-paused}
   :submit_evidence {:allowed-sources [:disputed]
                     :allowed-targets [:disputed]
                     :guards [:state-disputed]
                     :actor-permissions [:sender :recipient :challenger :watchdog]
                     :pause-effect :blocked-when-paused}})

(def invariants
  {:invariant/conservation {:invariant/id :invariant/conservation
                            :label "Conservation"
                            :default-severity :high
                            :class :safety}
   :invariant/solvency {:invariant/id :invariant/solvency
                        :label "Solvency"
                        :default-severity :high
                        :class :safety}
   :invariant/finality {:invariant/id :invariant/finality
                        :label "Finality"
                        :default-severity :medium
                        :class :liveness}
   :invariant/evidence-on-state-change
   {:invariant/id :invariant/evidence-on-state-change
    :label "Evidence on state change"
    :default-severity :high
    :class :safety}
   :invariant/no-duplicate-dispute
   {:invariant/id :invariant/no-duplicate-dispute
    :label "No duplicate dispute"
    :default-severity :high
    :class :safety}
   :invariant/appeal-requires-prior-resolution
   {:invariant/id :invariant/appeal-requires-prior-resolution
    :label "Appeal requires prior resolution"
    :default-severity :high
    :class :safety}
   :invariant/resolver-decision-attributable
   {:invariant/id :invariant/resolver-decision-attributable
    :label "Resolver decision attributable"
    :default-severity :medium
    :class :safety}
   :invariant/appeal-reversal-detectable
   {:invariant/id :invariant/appeal-reversal-detectable
    :label "Appeal reversal detectable"
    :default-severity :medium
    :class :liveness}
   :invariant/finality-blocked-during-appeal
   {:invariant/id :invariant/finality-blocked-during-appeal
    :label "Finality blocked during appeal"
    :default-severity :high
    :class :safety}
   :invariant/challenge-bond-proportional
   {:invariant/id :invariant/challenge-bond-proportional
    :label "Challenge bond proportional to escrow value"
    :default-severity :medium
    :class :economic-safety}
   :invariant/resolver-stake-proportional
   {:invariant/id :invariant/resolver-stake-proportional
    :label "Resolver stake proportional to escrow value"
    :default-severity :medium
    :class :economic-safety}})

(def invariant-metadata
  {:invariant/conservation
   {:related-transitions [:create_escrow :release :execute_resolution :execute_pending_settlement]
    :related-scenario-families [:scenario-deep-dive :economic-solvency]}
   :invariant/solvency
   {:related-transitions [:create_escrow :release :execute_resolution :execute_pending_settlement :automate_timed_actions]
    :related-scenario-families [:economic-solvency :threat-detected]}
   :invariant/finality
   {:related-transitions [:release :execute_resolution :execute_pending_settlement :automate_timed_actions]
    :related-scenario-families [:scenario-deep-dive :deadline-boundary]}
   :invariant/evidence-on-state-change
   {:related-transitions [:raise_dispute :submit_evidence :execute_resolution :escalate_dispute]
    :related-scenario-families [:scenario-deep-dive :deadline-boundary]}
   :invariant/no-duplicate-dispute
   {:related-transitions [:raise_dispute]
    :related-scenario-families [:scenario-deep-dive]}
   :invariant/appeal-requires-prior-resolution
   {:related-transitions [:escalate_dispute]
    :related-scenario-families [:scenario-deep-dive :deadline-boundary]}
   :invariant/resolver-decision-attributable
   {:related-transitions [:execute_resolution :escalate_dispute]
    :related-scenario-families [:scenario-deep-dive :collusion]}
   :invariant/appeal-reversal-detectable
   {:related-transitions [:escalate_dispute :execute_resolution]
    :related-scenario-families [:scenario-deep-dive :theory-falsification]}
   :invariant/finality-blocked-during-appeal
   {:related-transitions [:execute_pending_settlement]
    :related-scenario-families [:scenario-deep-dive :deadline-boundary]}
   :invariant/challenge-bond-proportional
   {:related-transitions [:challenge-resolution :raise-dispute]
    :related-scenario-families [:economic-liveness :theory-falsification]}
   :invariant/resolver-stake-proportional
   {:related-transitions [:create_escrow :register_stake]
    :related-scenario-families [:economic-security :theory-falsification]}})

(def ^:private definitions-overlay
  "Optional claim definitions contributed by application packages on the
   classpath. Every classpath resource named prf/definitions-overlay.edn is read;
   its :claims and :claim-scenario-map entries are merged into the (empty)
   generic tables below. Unreadable overlays are ignored."
  (delay
    (let [read-overlay (fn [^java.net.URL url]
                         (try (edn/read-string (slurp url))
                              (catch Exception _ nil)))
          urls (try (enumeration-seq
                     (.getResources (.getContextClassLoader (Thread/currentThread))
                                    "prf/definitions-overlay.edn"))
                    (catch Exception _ nil))]
      (keep read-overlay urls))))

(defn- overlay-entries [k]
  (apply merge {} (map #(get % k) @definitions-overlay)))

(def claims
  "Claim definitions. The generic registry defines none; applications contribute
   theirs through a prf/definitions-overlay.edn classpath resource."
  (overlay-entries :claims))

(def claim-scenario-map
  "Claim -> {:supporting [scenario-id] :falsifying [scenario-id]}. Contributed by
   application overlays; empty in the generic registry."
  (overlay-entries :claim-scenario-map))

(defn purpose-def [k] (get purposes k))
(defn status-def [k] (get statuses k))
(defn proxy-status-def [k] (get proxy-statuses k))
(defn severity-def [k] (get severities k))
(defn story-family-def [k] (get story-families k))
(defn valid-purpose? [k] (contains? purposes k))
(defn valid-status? [k] (contains? statuses k))
(defn status->story-family* [k] (get status->story-family k :scenario-deep-dive))
(defn purpose->default-story-family [k] (or (get-in purposes [k :default-story-family]) :scenario-deep-dive))
(defn purpose->kind [k] (get speds-purpose-kind k (:default speds-purpose-kind)))
(defn purpose->classification [k] (get speds-purpose-classification k (:default speds-purpose-classification)))
(defn transition-def [k] (get transitions k))
(defn transition-meta [k] (get transition-metadata k))
(defn invariant-def [k] (get invariants k))
(defn invariant-meta [k] (get invariant-metadata k))
(defn claim-def [k] (get claims k))
(defn claim-scenarios [k] (get claim-scenario-map k))
(defn canonical-transition-ids [] (set (keys transitions)))

(defn definitions-canonical-edn []
  (pr-str {:purposes purposes
           :statuses statuses
           :severities severities
           :story-families story-families
           :confidence-levels confidence-levels
           :speds-purpose-kind speds-purpose-kind
           :speds-purpose-classification speds-purpose-classification
           :transitions transitions
           :transition-metadata transition-metadata
           :invariants invariants
           :invariant-metadata invariant-metadata
           :claims claims
           :claim-scenario-map claim-scenario-map
           :status->story-family status->story-family}))

(defn definitions-hash []
  (-> (hash (definitions-canonical-edn)) Math/abs str))

(defn vocab-markdown []
  (str "# Semantic Vocabulary\n\n"
       "## Purposes\n"
       (apply str (for [[k v] purposes] (str "- `" (name k) "` — " (:label v) "\n")))
       "\n## Statuses\n"
       (apply str (for [[k v] statuses] (str "- `" (name k) "` — " (:label v) "\n")))))
