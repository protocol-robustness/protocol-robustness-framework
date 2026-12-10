(ns resolver-sim.generators.adversarial
  "Protocol-neutral profile helpers for stateful generation.

   Profiles do not inspect protocol IDs or metric names. Legal actions always
   come from the selected adapter; this namespace supplies only deterministic
   generic ordering and time progression."
  (:require [resolver-sim.generators.actions :as actions]))

(defn profile-priority
  "Neutral priority for profiles without an adapter-owned ordering contract."
  [profile protocol action]
  (if-let [provider (actions/extension-provider protocol "adversarial" 'profile-priority)]
    (provider profile action)
    999))

(defn valid-next-actions
  "Return legal next events from the selected adapter's action enumeration."
  [profile protocol context world seq-number time]
  (if-let [provider (actions/extension-provider protocol "adversarial" 'valid-next-actions)]
    (provider profile protocol context world seq-number time)
    (actions/valid-next-actions protocol context world seq-number time)))

(defn next-time
  "Advance a generic generated trace deterministically.

   Same-block ordering keeps every other event at the previous timestamp.
   Deadline-targeted profiles need protocol-owned TemporalDeadlines support;
   until that generic query contract is wired into generation, they advance by
   one unit and make no claim that a deadline boundary was reached."
  [profile protocol world prev-time step-idx]
  (if-let [provider (actions/extension-provider protocol "adversarial" 'next-time)]
    (provider profile world prev-time step-idx)
    (if (and (= profile :same-block-ordering) (odd? step-idx))
      prev-time
      (inc prev-time))))
