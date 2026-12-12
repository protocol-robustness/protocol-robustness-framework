(ns resolver-sim.assurance.held-admission
  "Core-owned held-custody mutation admission boundary.

   Separates two concerns:

     A. SEMANTIC OPERATION CLASSIFICATION:
        keeps protocol-neutral held-custody override operation identities in
        core. Other operation classes are read only from declarations in a
        verified, rooted extension resolution. Unknown or unrooted operations
        are :never-overrideable.

     B. EXCEPTIONAL OVERRIDE RESOLUTION (authoritatively selected physical
        package): for :force-authorisation-override operations, the boundary
        resolves the override implementation from an EXPLICIT, ROOTED
        extension-resolution snapshot supplied by the caller (the same
        resolve-requested architecture used across core), NOT from the global
        live registry. The implementation is resolved through the package's
        declared, versioned capability contract — not an ad-hoc map key.

        The distinction is enforced:
          physically installed  (package present / registered)          - NOT sufficient
          selected              (named in some resolution)              - NOT sufficient
          authoritatively selected/current (named by the supplied rooted
                                          resolution, exact identity pinned) - ONLY this
        authorises exceptional execution.

        The boundary fails closed on: capability absent; wrong version / contract;
        duplicate/ambiguous providers; descriptor/root disagreement; selected
        provider unavailable. A merely-registered alternate implementation can
        never substitute for the provider named by the explicit rooted resolution.

   Protocol adapters call `admit-held-mutation` before any low-level held
   mutation reaches accounting. The adapter's accounting mutation remains the
   effect implementation and independently verifies exact force-authorisation
   scope and consumption (defense-in-depth, not classifier-as-sole-check).

   BOUNDARY GUARD — This namespace MUST NOT import or depend on:
     - protocol implementation namespaces (the accounting layer is the CONSUMER)
     - any form under protocols_src/
     - prf.extensions.*                   (resolved only at runtime via the
                                          extension registry; never a compile dep)
     - resolver-sim.evidence.force-authorisation (deleted legacy core domain)"
  (:require [resolver-sim.extensions.resolution :as resolution]))

;; ── A. core-owned exceptional operations ────────────────────────────────────

(def ^:private core-semantic-operation-classes
  "Protocol-neutral force-authorised held-custody operations. Domain operation
   classes are contributed by selected capabilities and read from their rooted
   resolution declarations below."
  {:held-custody/force-auth-mutation :force-authorisation-override
   :held-custody/force-authorised-release :force-authorisation-override
   :held-custody/force-authorised-refund :force-authorisation-override})

;; ── B. exceptional override resolution (rooted selection) ───────────────────

(def override-capability
  "The EXACT declared capability identity the authoritative resolution must
   select for the exceptional override. Version, contract-version, and
   verification-contract are pinned here; a selected capability that disagrees
   fails closed."
  {:capability/kind :assurance/force-authorisation
   :capability/id :held-custody/override-admission-v1
   :capability/version 1
   :capability/contract-version 1
   :verification/contract :prf/held-custody-override-admission-verification.v1})

(def override-capability-key
  "The [capability-kind capability-id] key of the override capability."
  [(:capability/kind override-capability) (:capability/id override-capability)])

(def exceptional-override-reason-class
  "Stable admission-level semantic classification for each concrete exceptional
   override resolution failure.

   Two stable semantics:
     :exceptional-override-capability-unavailable — an otherwise acceptable
       authority/capability could not be obtained (no unique usable capability
       could be selected; the provider could not be reached).
     :exceptional-override-capability-invalid     — something was supplied or
       resolved, but it fails the authority contract (malformed input, an
       unrooted/foreign resolution, or an authority mismatch).

   This taxonomy is part of the admission contract. Fails closed: a granular
   reason with no explicit classification here cannot silently fall through to a
   generic umbrella (see classify-exceptional-override-reason)."
  {:resolution-invalid        :exceptional-override-capability-invalid
   :resolution-unrooted       :exceptional-override-capability-invalid
   :capability-wrong-identity :exceptional-override-capability-invalid
   :capability-absent         :exceptional-override-capability-unavailable
   :ambiguous-providers       :exceptional-override-capability-unavailable
   :provider-unavailable      :exceptional-override-capability-unavailable})

(defn classify-exceptional-override-reason
  "Map a concrete resolution failure to its stable semantic classification. An
   unclassified granular reason is an internal contract violation: it throws
   rather than silently downgrading to a generic umbrella."
  [reason]
  (or (get exceptional-override-reason-class reason)
      (throw (ex-info "Exceptional override resolution failure has no semantic classification"
                      {:type :held-custody/admission-classification-error
                       :reason reason}))))

(defn- normalize-extension-resolution
  "Normalize a caller-supplied extension-resolution to {:valid? bool
   :resolution <snapshot>}. Accepts the resolve-requested result
   ({:valid? true :resolution <snapshot>}) or a bare snapshot. Returns nil when
   the input is unusable (not a map / invalid result)."
  [extension-resolution]
  (cond
    (and (map? extension-resolution) (contains? extension-resolution :valid?))
    (when (true? (:valid? extension-resolution))
      {:valid? true :resolution (:resolution extension-resolution)})

    (map? extension-resolution)
    {:valid? true :resolution extension-resolution}

    :else nil))

(defn- capability-projections
  "The resolved capability projections from a snapshot (map key -> projection)."
  [snapshot]
  (:extensions/capabilities snapshot))

(defn- provider-roots-of
  "Provider package roots for a capability key from the snapshot's
   capability-providers binding."
  [snapshot key]
  (:providers (get-in snapshot [:extensions/capability-providers key] [])))

(defn- declared-semantic-operation-class
  [operation-id extension-resolution]
  (let [normalized (normalize-extension-resolution extension-resolution)]
    (when normalized
      (let [snapshot (:resolution normalized)]
        (when (try (resolution/verify-portable! snapshot) true
                   (catch Throwable _ false))
          (let [capabilities (capability-projections snapshot)
                declarations (into []
                                   (keep (fn [[capability-key projection]]
                                           (let [class (get-in projection
                                                               [:semantic-operation-classes operation-id])
                                                 providers (provider-roots-of snapshot capability-key)]
                                             (when (some? class)
                                               {:class class :provider-roots providers}))))
                                   capabilities)]
            (when (and (= 1 (count declarations))
                       (= 1 (count (:provider-roots (first declarations))))
                       (contains? #{:ordinary :force-authorisation-override
                                    :never-overrideable}
                                  (:class (first declarations))))
              (:class (first declarations)))))))))

(defn semantic-operation-class
  "Admission class for a semantic operation identity. Protocol-neutral
   exceptional operations are classified by core. Other classes are accepted
   only from one unambiguous capability in a verified rooted extension
   resolution. Unknown, conflicting, or unrooted declarations fail closed."
  ([operation-id]
   (get core-semantic-operation-classes operation-id :never-overrideable))
  ([operation-id extension-resolution]
   (or (get core-semantic-operation-classes operation-id)
       (declared-semantic-operation-class operation-id extension-resolution)
       :never-overrideable)))

(defn- projection-pinned?
  "True when the selected capability projection agrees with the pinned override
   capability identity (kind, id, version, contract-version, verification)."
  [projection]
  (and (= (:capability/kind projection) (:capability/kind override-capability))
       (= (:capability/id projection) (:capability/id override-capability))
       (= (:capability/version projection) (:capability/version override-capability))
       (= (:capability/contract-version projection)
          (:capability/contract-version override-capability))
       (= (:verification/contract projection)
          (:verification/contract override-capability))))

(defn- resolve-entrypoint
  "Resolve the entrypoint symbol named by a capability projection to its Var
   value (a function), lazily requiring the namespace. Returns nil when the
   namespace or Var is unavailable (selected provider unavailable)."
  [projection]
  (when-let [entrypoint-str (:entrypoint projection)]
    (try
      (let [sym (symbol entrypoint-str)]
        (require (symbol (namespace sym)))
        (when-let [v (resolve sym)]
          @v))
      (catch java.io.FileNotFoundException _ nil)
      (catch clojure.lang.ExceptionInfo _ nil))))

(defn resolve-exceptional-override-implementation
  "Resolve the authoritatively-selected physical held-custody override admission
   implementation from an EXPLICIT, ROOTED extension-resolution snapshot.

   extension-resolution — the resolve-requested result ({:valid? true
                          :resolution <snapshot>}) or a bare snapshot, derived by
                          the caller from authoritative configuration/extension
                          state (Slice C). Never read from the global registry.

   Returns {:available? bool
            :implementation <fn or nil>
            :reason <kw or nil>}
   where :reason ∈ #{:resolution-invalid :resolution-unrooted :capability-absent
                     :capability-wrong-identity :ambiguous-providers
                     :provider-unavailable}."
  [extension-resolution]
  (let [normalized (normalize-extension-resolution extension-resolution)]
    (if (nil? normalized)
      {:available? false :implementation nil :reason :resolution-invalid}
      (let [snapshot (:resolution normalized)]
        (let [verification-error
              (try
                (resolution/verify-portable! snapshot)
                nil
                (catch clojure.lang.ExceptionInfo cause
                  (:error (ex-data cause)))
                (catch Throwable _ :extensions/invalid-portable-resolution))]
          (cond
            (= :extensions/ambiguous-provider-binding verification-error)
            {:available? false :implementation nil :reason :ambiguous-providers}

            verification-error
            {:available? false :implementation nil :reason :resolution-unrooted}

            :else
            (let [projection (get (capability-projections snapshot) override-capability-key)]
              (cond
                (nil? projection)
                {:available? false :implementation nil :reason :capability-absent}

                (not (projection-pinned? projection))
                {:available? false :implementation nil :reason :capability-wrong-identity}

                (not= 1 (count (provider-roots-of snapshot override-capability-key)))
                {:available? false :implementation nil :reason :ambiguous-providers}

                :else
                (if-let [impl (resolve-entrypoint projection)]
                  {:available? true :implementation impl :reason nil}
                  {:available? false :implementation nil :reason :provider-unavailable})))))))))

;; ── single core admission decision ──────────────────────────────────────────

(defn admit-held-mutation
  "The single core-owned admission decision for a held-custody mutation.
   Protocol adapters call this before any low-level held mutation reaches
   accounting.

   opts:
     :operation-id           semantic operation identity (see
                             :semantic-operation-classes in its rooted
                             capability declaration)
     :scope                  the exact authorized scope being requested
     :permits                candidate force-authorisation permits (collection)
     :consumption-registry   {authorization-id consumption-entry}
     :now-ts                 current block/commit time
     :configuration-head     current authoritative configuration-head-state.v1
                             (used only by the override path)
     :extension-resolution   the EXPLICIT, ROOTED extension-resolution snapshot
                             (resolve-requested result) naming the authoritatively
                             selected override capability (used only by the
                             override path)

   Returns:
     :ordinary                      -> {:admission :proceed-ordinary}
     :force-authorisation-override  -> delegated to the authoritatively selected
                                       physical override implementation;
                                       :proceed-force-authorised with the exact
                                       permit, or :reject (forbidden / ambiguous /
                                       disabled / consumed / not-selected /
                                       unavailable)
     :never-overrideable             -> {:admission :reject}
   A :reject decision carries a stable semantic :reason
   (:exceptional-override-capability-unavailable | :exceptional-override-capability-invalid)
   alongside the concrete resolution failure in :blocking-reasons.
   Rejected classifications change nothing (no mutation, no consumption)."
  [{:keys [operation-id scope permits consumption-registry now-ts
           configuration-head extension-resolution operation-resolution]}]
  (let [operation-resolution (or operation-resolution extension-resolution)
        extension-resolution (or extension-resolution operation-resolution)
        class (semantic-operation-class operation-id operation-resolution)]
    (case class
      :ordinary
      {:admission :proceed-ordinary
       :semantic-operation-class :ordinary
       :operation-id operation-id}

      :never-overrideable
      {:admission :reject
       :semantic-operation-class :never-overrideable
       :operation-id operation-id
       :classification :never-overrideable
       :blocking-reasons [:operation-not-overrideable]}

      :force-authorisation-override
      (let [{:keys [available? implementation reason]}
            (resolve-exceptional-override-implementation extension-resolution)]
        (if-not available?
          {:admission :reject
           :semantic-operation-class :force-authorisation-override
           :operation-id operation-id
           :classification :forbidden
           :reason (classify-exceptional-override-reason reason)
           :blocking-reasons [reason]}
          (implementation
           {:scope scope
            :permits permits
            :consumption-registry consumption-registry
            :now-ts now-ts
            :operation-id operation-id
            :configuration-head configuration-head
            :extension-resolution extension-resolution}))))))
