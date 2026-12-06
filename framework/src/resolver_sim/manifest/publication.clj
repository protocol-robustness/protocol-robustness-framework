(ns resolver-sim.manifest.publication
  "Pure adapter from sealed Manifest V1 roots to the existing PrfRegistry
   Definition and revision-root contract."
  (:require [clojure.java.shell :as shell]
            [clojure.string :as str]
            [resolver-sim.manifest.validation :as validation])
  (:import [java.io ByteArrayOutputStream]
           [java.math BigInteger]
           [java.nio.charset StandardCharsets]
           [java.security MessageDigest]))

(def registry-domain "prf.registry-definition.v1")
(def manifest-kind "PRF_MANIFEST_V1")
(def zero-root (str "0x" (apply str (repeat 64 "0"))))
(def bytes32-pattern #"0x[0-9a-fA-F]{64}")
(def address-pattern #"0x[0-9a-fA-F]{40}")
(def uint64-max (.subtract (.shiftLeft BigInteger/ONE 64) BigInteger/ONE))

(defn- hex->bytes [value]
  (let [hex (subs value 2)
        result (byte-array (/ (count hex) 2))]
    (dotimes [index (alength result)]
      (let [high (Character/digit (.charAt ^String hex (* 2 index)) 16)
            low (Character/digit (.charAt ^String hex (inc (* 2 index))) 16)]
        (when (or (neg? high) (neg? low))
          (throw (ex-info "Invalid hexadecimal bytes" {:value value})))
        (aset-byte result index (unchecked-byte (+ (* high 16) low)))))
    result))

(defn- bytes->hex [^bytes value]
  (str "0x" (apply str (map #(format "%02x" (bit-and 0xff %)) value))))

(defn- uint256-bytes [value]
  (let [integer (biginteger value)
        encoded (.toByteArray integer)
        magnitude (if (and (> (alength encoded) 1) (= 0 (aget encoded 0)))
                    (java.util.Arrays/copyOfRange encoded 1 (alength encoded))
                    encoded)]
    (when (> (alength magnitude) 32)
      (throw (ex-info "Registry version does not fit uint256" {:version value})))
    (let [result (byte-array 32)]
      (System/arraycopy magnitude 0 result (- 32 (alength magnitude)) (alength magnitude))
      result)))

(defn- valid-bytes32? [value]
  (and (string? value) (re-matches bytes32-pattern value)))

(defn- valid-address? [value]
  (and (string? value) (re-matches address-pattern value)))

(defn registry-kind []
  (let [encoded (.getBytes manifest-kind StandardCharsets/UTF_8)]
    (when (> (alength encoded) 32)
      (throw (ex-info "Manifest Registry kind exceeds bytes32" {:kind manifest-kind})))
    (bytes->hex (java.util.Arrays/copyOf encoded 32))))

(defn definition-preimage
  "Return the exact PrfRegistry v1 hash preimage for an ABI Definition map."
  [{:keys [scopeId definitionId kind contentRoot policyRoot predecessorRoot version owner]}]
  (when-not (every? valid-bytes32?
                    [scopeId definitionId kind contentRoot policyRoot predecessorRoot])
    (throw (ex-info "Registry Definition roots must be bytes32 hex values" {})))
  (when (some #(= (str/lower-case %) zero-root)
              [scopeId definitionId kind contentRoot policyRoot])
    (throw (ex-info "Registry Definition required roots must be nonzero" {})))
  (when-not (and (integer? version) (pos? version) (<= (biginteger version) uint64-max))
    (throw (ex-info "Registry Definition version must fit a positive uint64"
                    {:version version})))
  (when-not (valid-address? owner)
    (throw (ex-info "Registry Definition owner must be a 20-byte hex address"
                    {:owner owner})))
  (when (= "0x0000000000000000000000000000000000000000" (str/lower-case owner))
    (throw (ex-info "Registry Definition owner must be nonzero" {:owner owner})))
  (let [out (ByteArrayOutputStream.)]
    (.write out (.getBytes registry-domain StandardCharsets/UTF_8))
    (doseq [field [scopeId definitionId kind contentRoot policyRoot predecessorRoot]]
      (.write out (hex->bytes field)))
    (.write out (uint256-bytes version))
    (.write out (hex->bytes owner))
    (.toByteArray out)))

(defn registry-revision-root
  "Compute the exact SHA-256 root used by PrfRegistry.computeRevisionRoot."
  [definition]
  (bytes->hex (.digest (MessageDigest/getInstance "SHA-256")
                       (definition-preimage definition))))

(defn build-registry-definition
  "Bind a sealed manifest root to a PrfRegistry Definition.

   scope-id, definition-id, policy-root, owner, version and predecessor-root
   remain explicit registry inputs; the adapter infers none of those authority
   or history values from the manifest."
  [manifest {:keys [scope-id definition-id policy-root owner version predecessor-root]
             :or {version 1 predecessor-root zero-root}}]
  (let [check (validation/validate-sealed-manifest manifest)]
    (when-not (:valid? check)
      (throw (ex-info "Only a sealed, structurally valid manifest can be published"
                      {:errors (:errors check)})))
    (let [root (subs (:manifest/root manifest) (count "sha256:"))
          definition {:scopeId scope-id
                      :definitionId (some-> definition-id str/lower-case)
                      :kind (registry-kind)
                      :contentRoot (str "0x" root)
                      :policyRoot (some-> policy-root str/lower-case)
                      :predecessorRoot (some-> predecessor-root str/lower-case)
                      :version version
                      :owner (some-> owner str/lower-case)}
          revision-root (registry-revision-root definition)]
      {:registry/definition definition
       :registry/revision-root revision-root
       :manifest/id (:manifest/id manifest)
       :manifest/root (:manifest/root manifest)
       :publication/status :prepared
       :canonical-selection/status :not-requested})))

(defn- run-cast! [args]
  (let [{:keys [exit out err]} (apply shell/sh "cast" args)]
    (when-not (zero? exit)
      (throw (ex-info "Foundry cast command failed"
                      {:exit exit :stderr err :args (vec args)})))
    (str/trim out)))

(defn- definition-tuple [definition]
  (str "(" (str/join "," (map definition
                              [:scopeId :definitionId :kind :contentRoot
                               :policyRoot :predecessorRoot :version :owner])) ")"))

(defn- valid-registry-address? [value]
  (and (valid-address? value)
       (not= "0x0000000000000000000000000000000000000000"
             (str/lower-case value))))

(defn- wallet-args [{:keys [account keystore password-file]}]
  (cond
    (and account keystore)
    (throw (ex-info "Choose either a Foundry account or keystore path" {}))

    account ["--account" account]

    keystore (cond-> ["--keystore" keystore]
               password-file (into ["--password-file" password-file]))

    :else
    (throw (ex-info "Registry publication requires --account or --keystore"
                    {}))))

(declare read-registry-definition verify-registry-definition)

(defn publish-to-registry!
  "Broadcast one immutable definition through the existing PrfRegistry, then
   retrieve and verify the stored definition. This function is deliberately
   separate from preparation; callers must opt into this network side effect."
  [definition {:keys [registry rpc-url] :as options}]
  (when-not (valid-registry-address? registry)
    (throw (ex-info "A nonzero --registry contract address is required" {})))
  (when-not (and (string? rpc-url) (not-empty rpc-url))
    (throw (ex-info "An explicit --rpc-url is required" {})))
  (let [revision-root (registry-revision-root definition)
        signature "publish((bytes32,bytes32,bytes32,bytes32,bytes32,bytes32,uint64,address))"
        args (concat ["send" registry signature (definition-tuple definition)
                      "--rpc-url" rpc-url "--json"]
                     (wallet-args options))
        receipt (run-cast! args)
        read-back (read-registry-definition registry rpc-url revision-root)
        verification (verify-registry-definition definition read-back revision-root)]
    (when-not (:valid? verification)
      (throw (ex-info "Published registry Definition failed read-back verification"
                      {:verification verification :transaction/receipt receipt})))
    {:registry/revision-root revision-root
     :registry/definition read-back
     :transaction/receipt receipt
     :publication/status :published
     :canonical-selection/status :not-requested
     :verification verification}))

(defn read-registry-definition
  "Retrieve an immutable Definition by revision root from PrfRegistry using
   Foundry cast. Returns nil when isPublished is false."
  [registry rpc-url revision-root]
  (when-not (and (valid-registry-address? registry)
                 (string? rpc-url) (not-empty rpc-url)
                 (valid-bytes32? revision-root))
    (throw (ex-info "Registry address, RPC URL, and revision root are required" {})))
  (let [published (run-cast! ["call" registry "isPublished(bytes32)(bool)"
                              revision-root "--rpc-url" rpc-url])]
    (when-not (= "true" (str/lower-case published))
      (throw (ex-info "PrfRegistry does not contain the requested revision"
                      {:revision/root revision-root :is-published published})))
    (let [signature (str "definition(bytes32)((bytes32,bytes32,bytes32,bytes32,"
                         "bytes32,bytes32,uint64,address))")
          raw (run-cast! ["call" registry signature revision-root "--rpc-url" rpc-url])
          fields (-> raw
                     (str/replace #"^[\[(]|[\])]$" "")
                     (str/split #",")
                     (->> (map str/trim)
                          (map #(first (str/split % #"\s+")))
                          vec))]
      (when-not (= 8 (count fields))
        (throw (ex-info "Unexpected PrfRegistry Definition return encoding"
                        {:raw raw :field-count (count fields)})))
      {:scopeId (str/lower-case (nth fields 0))
       :definitionId (str/lower-case (nth fields 1))
       :kind (str/lower-case (nth fields 2))
       :contentRoot (str/lower-case (nth fields 3))
       :policyRoot (str/lower-case (nth fields 4))
       :predecessorRoot (str/lower-case (nth fields 5))
       :version (bigint (first (str/split (nth fields 6) #"\s+")))
       :owner (str/lower-case (nth fields 7))})))

(defn verify-registry-definition
  "Verify a read-back PrfRegistry Definition against the expected immutable
   revision and content root."
  [expected actual revision-root]
  (let [expected-root (registry-revision-root expected)
        issues (cond-> []
                 (not= expected actual)
                 (conj :manifest/registry-definition-mismatch)
                 (not= expected-root revision-root)
                 (conj :manifest/registry-revision-root-mismatch))]
    {:valid? (empty? issues)
     :expected/revision-root expected-root
     :actual/revision-root revision-root
     :issues issues}))
