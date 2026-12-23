(ns resolver-sim.researcher.roots
  "Root computations shared by the publication gate (which produces gate
   decisions and publication records) and by verification (which checks
   recorded decisions and records as data).

   Both sides must hash identically, so the domain tags and the root
   functions live here, in a namespace that neither the gate nor verification
   depends on. Each root is the domain hash of the map without its own root
   key:
     gate decision      = domain-hash \"PRF_RESEARCHER_GATE_DECISION_V1\"
     publication record = domain-hash \"PRF_RESEARCHER_PUBLICATION_RECORD_V1\""
  (:require [resolver-sim.hash.canonical :as canonical]))

(def gate-decision-tag "PRF_RESEARCHER_GATE_DECISION_V1")
(def publication-record-tag "PRF_RESEARCHER_PUBLICATION_RECORD_V1")

(defn gate-decision-root
  "Root of a gate decision, computed over the decision without :decision/root."
  [decision]
  (canonical/domain-hash gate-decision-tag (dissoc decision :decision/root)))

(defn publication-record-root
  "Root of a publication record, computed over the record without :record/root."
  [record]
  (canonical/domain-hash publication-record-tag (dissoc record :record/root)))
