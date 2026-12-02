#!/usr/bin/env bb
(ns profile-view
  "Generate and verify constrained profile workspaces from local or package manifests.

   Clojure files are linked individually after following declared entry
   namespaces and their resolver-sim requires. This preserves namespace paths
   without exposing a broad ancestor directory. Other profile material is
   always declared explicitly in the component manifest. Package manifests are
   read from META-INF/prf/profile-bundle.edn resources on BABASHKA_CLASSPATH."
  (:require [babashka.fs :as fs]
            [babashka.process :as process]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.set :as set]
            [clojure.string :as str]))

(def repo-root (fs/path (System/getProperty "user.dir")))
(def profiles-dir (fs/path repo-root "profiles"))
(def source-roots ["yield_runtime_src" "src" 
                   "extensions/sew-pro-rata-test-vectors/src"
                   
                   
                   
                   "protocols_src"
                   "pro-rata/contract-source"])

(def profile-bundle-resource "META-INF/prf/profile-bundle.edn")
(declare read-edn)

(defn package-classpath-roots []
  (let [classpath (System/getenv "BABASHKA_CLASSPATH")]
    (if (str/blank? classpath)
      []
      (->> (str/split classpath (re-pattern (java.util.regex.Pattern/quote
                                             java.io.File/pathSeparator)))
           (map fs/path)
           (filter fs/directory?)
           (map #(.toRealPath % (make-array java.nio.file.LinkOption 0)))
           (remove #(.startsWith ^java.nio.file.Path % (.toRealPath repo-root
                                                        (make-array java.nio.file.LinkOption 0))))
           distinct
           vec))))

(defn package-source-revision [path]
  (last (filter #(re-matches #"[0-9a-f]{40}" %)
                (str/split (str path) #"/"))))

(defn package-profile-bundles []
  (->> (package-classpath-roots)
       (keep (fn [root]
               (let [path (fs/path root profile-bundle-resource)]
                 (when (fs/exists? path)
                   (let [bundle (read-edn path)]
                     (when-not (and (map? bundle)
                                    (:bundle/package bundle)
                                    (map? (:components bundle))
                                    (vector? (:profiles bundle))
                                    (every? #(and (map? %)
                                                  (:profile/id %)
                                                  (string? (:profile/name %))
                                                  (vector? (:profile/components %)))
                                            (:profiles bundle)))
                       (throw (ex-info "Invalid package profile bundle"
                                       {:path (str path)})))
                     (let [revision (package-source-revision root)]
                       (when-not revision
                         (throw (ex-info "Package profiles require an immutable Git dependency classpath"
                                         {:package (:bundle/package bundle)
                                          :source-root (str root)})))
                       (assoc bundle :bundle/source-revision revision)))))))
       vec))

(defn package-source-roots []
  (->> (package-classpath-roots)
       (filter #(or (fs/directory? (fs/path % "resolver_sim"))
                    (fs/directory? (fs/path % "prf"))))
       vec))

(defn- source-roots-for-view []
  (concat (map #(str "external-source-roots/" %)
               (range (count (package-source-roots))))
          source-roots))

(defn read-edn [path] (edn/read-string (slurp (str path))))
(defn profile-files [] (fs/glob profiles-dir "*.edn"))

(defn components-by-id []
  (let [local (:components (read-edn (fs/path profiles-dir "components.edn")))]
    (reduce (fn [components bundle]
              (doseq [[id component] (:components bundle)]
                (when-not (and (= :package-classpath (:component/source-kind component))
                               (seq (:component/entry-namespaces component))
                               (vector? (:component/owned-namespaces component)))
                  (throw (ex-info "Invalid package component declaration"
                                  {:package (:bundle/package bundle)
                                   :component id}))))
              (merge components (:components bundle)))
            local
            (package-profile-bundles))))

(defn profiles-by-id []
  (let [local (into {}
                    (keep (fn [path]
                            (let [profile (read-edn path)]
                              (when (:profile/id profile) [(:profile/id profile) profile]))))
                    (profile-files))]
    (reduce (fn [profiles bundle]
              (reduce (fn [profiles profile]
                        (when-not (:profile/id profile)
                          (throw (ex-info "Package profile is missing :profile/id"
                                          {:profile profile})))
                        (assoc profiles (:profile/id profile) profile))
                      profiles
                      (:profiles bundle)))
            local
            (package-profile-bundles))))

(defn profile-by-name [name]
  (or (some (fn [[id profile]]
              (when (or (= name (:profile/name profile))
                        (= name (clojure.core/name id)))
                profile))
            (profiles-by-id))
      (let [path (fs/path profiles-dir (str name ".edn"))]
        (when (fs/exists? path) (read-edn path)))
      (throw (ex-info "Unknown profile" {:profile name}))))

(defn merge-profile
  ([profiles profile] (merge-profile profiles profile #{}))
  ([profiles profile visiting]
   (let [id (:profile/id profile)]
     (when (contains? visiting id)
       (throw (ex-info "Profile inheritance cycle" {:profile id :visiting visiting})))
     (if-let [parent-id (:profile/extends profile)]
       (let [parent (get profiles parent-id)]
         (when-not parent
           (throw (ex-info "Unknown parent profile" {:profile id :parent parent-id})))
         (let [resolved-parent (merge-profile profiles parent (conj visiting id))]
           (-> (merge resolved-parent profile)
               (assoc :profile/components
                      (vec (distinct (concat (:profile/components resolved-parent)
                                             (:profile/components profile))))))))
       profile))))

(defn component-closure [components ids]
  (letfn [(visit [seen visiting id]
            (when-not (contains? components id)
              (throw (ex-info "Profile selects an unavailable component" {:component id})))
            (when (contains? visiting id)
              (throw (ex-info "Component dependency cycle" {:component id :visiting visiting})))
            (if (contains? seen id)
              seen
              (reduce #(visit %1 (conj visiting id) %2)
                      (conj seen id)
                      (get-in components [id :component/requires]))))]
    (reduce #(visit %1 #{} %2) #{} ids)))

(defn ns->relative-path [sym]
  (str (-> (str sym)
           (str/replace "-" "_")
           (str/replace "." "/"))
       ".clj"))

(defn namespace-owner
  "Return the component owning a namespace via longest-prefix matching."
  [components ns-sym]
  (let [ns-name (str ns-sym)]
    (->> components
         (keep (fn [[component-id component]]
                 (some (fn [owned]
                         (let [prefix (str owned)]
                           (when (or (= ns-name prefix)
                                     (str/starts-with? ns-name (str prefix ".")))
                             [prefix component-id])))
                       (:component/owned-namespaces component))))
         (sort-by (comp count first) >)
         first
         second)))

(defn source-file [ns-sym]
  (let [relative (ns->relative-path ns-sym)]
    (some (fn [root]
            (let [path (fs/path root relative)]
              (when (fs/exists? path) path)))
          (concat (package-source-roots)
                  (map #(fs/path repo-root %) source-roots)))))

(defn package-source-index [source]
  (let [source (.toRealPath (fs/path source)
                            (make-array java.nio.file.LinkOption 0))]
    (first (keep-indexed (fn [index root]
                           (when (.startsWith source root) index))
                         (package-source-roots)))))

(defn source-display-path [source]
  (let [source (.toAbsolutePath (fs/path source))
        root (.toAbsolutePath (fs/path repo-root))]
    (if (.startsWith source root)
      (str (.relativize root source))
      (if-let [index (package-source-index source)]
        (let [package-root (nth (package-source-roots) index)]
          (str "package/" index "/" (.relativize package-root source)))
        (throw (ex-info "Profile source is outside declared source roots"
                        {:source (str source)}))))))

(defn require-pinned-package-sources! [sources]
  (doseq [source sources
          :let [index (package-source-index source)]
          :when (and index
                     (nil? (package-source-revision
                            (nth (package-source-roots) index))))]
    (throw (ex-info "Profile source package is not resolved from an immutable Git revision"
                    {:source (source-display-path source)})))
  sources)

(defn required-namespaces [path]
  (let [source (slurp (str path))]
    (->> (concat
          ;; Literal namespace vectors in :require forms.
          (re-seq #"\[\s*(resolver-sim(?:\.[A-Za-z0-9_-]+)+)" source)
          ;; Literal runtime namespace edges. These are still source dependencies
          ;; even when loaded or resolved lazily to avoid eager initialization.
          (re-seq #"\b(?:requiring-resolve|ns-resolve|resolve)\s+'(resolver-sim(?:\.[A-Za-z0-9_-]+)+)(?:/|\s)" source))
       (map second)
       (map symbol)
       set)))

(defn clojure-closure [entry-namespaces]
  (loop [pending (vec entry-namespaces) seen #{} files #{}]
    (if-let [ns-sym (peek pending)]
      (if (contains? seen ns-sym)
        (recur (pop pending) seen files)
        (let [path (source-file ns-sym)]
          (when-not path
            (throw (ex-info "Cannot locate selected namespace" {:namespace ns-sym})))
          (recur (into (pop pending) (required-namespaces path))
                 (conj seen ns-sym)
                 (conj files path))))
      files)))

(defn clear-directory! [path]
  (when (fs/exists? path) (fs/delete-tree path))
  (fs/create-dirs path))

(def forbidden-source-roots #{".profile-view" "target" "results"})
(declare symlink! symlink-at!)

(defn safe-source! [source]
  (let [source (.toRealPath (fs/path source) (make-array java.nio.file.LinkOption 0))
        root (.toRealPath repo-root (make-array java.nio.file.LinkOption 0))
        local? (.startsWith source root)
        package? (some #(.startsWith source %) (package-classpath-roots))
        relative (when local? (.normalize (.relativize root source)))
        first-segment (when relative (first (str/split (str relative) #"/")))]
    (when (or (not (or local? package?))
              (and local? (or (.startsWith relative "..")
                              (contains? forbidden-source-roots first-segment))))
      (throw (ex-info "Profile source is outside the allowed repository or package roots"
                      {:source (str source) :relative (some-> relative str)})))
    source))

(defn symlink-source! [view-root source]
  (if-let [index (package-source-index source)]
    (let [root (nth (package-source-roots) index)
          real-source (.toRealPath (fs/path source) (make-array java.nio.file.LinkOption 0))
          relative (str (.relativize root real-source))]
      (symlink-at! view-root source
                   (str "external-source-roots/" index "/" relative)))
    (symlink! view-root source)))

(defn symlink! [view-root source]
  (let [source (safe-source! source)
        relative (.relativize repo-root source)
        view-root (.normalize (.toAbsolutePath (fs/path view-root)))
        target (.normalize (.toAbsolutePath (fs/path view-root relative)))
        profile-root (.normalize (.toAbsolutePath (fs/path repo-root ".profile-view")))
        real-profile-root (.toRealPath profile-root (make-array java.nio.file.LinkOption 0))
        real-view-root (.toRealPath view-root (make-array java.nio.file.LinkOption 0))]
    (when-not (.startsWith target view-root)
      (throw (ex-info "Profile link destination escapes its view root"
                      {:view-root (str view-root) :target (str target)})))
    (when-not (.startsWith real-view-root real-profile-root)
      (throw (ex-info "Profile link view root is outside .profile-view"
                      {:profile-root (str real-profile-root)
                       :view-root (str real-view-root)})))
    (fs/create-dirs (fs/parent target))
    (let [real-target-parent (.toRealPath (fs/parent target)
                                          (make-array java.nio.file.LinkOption 0))
          real-target (.normalize (.resolve real-target-parent (.getFileName target)))]
      (when-not (.startsWith real-target-parent real-view-root)
        (throw (ex-info "Profile link destination traverses outside its view root"
                        {:view-root (str real-view-root)
                         :target-parent (str real-target-parent)})))
      (when (= real-target source)
        (throw (ex-info "Profile link destination cannot overwrite its source"
                        {:source (str source) :target (str real-target)}))))
    (when (fs/exists? target) (fs/delete target))
    (java.nio.file.Files/createSymbolicLink target source (make-array java.nio.file.attribute.FileAttribute 0))))

(defn symlink-at! [view-root source target-relative]
  (let [source (safe-source! source)
        relative (java.nio.file.Paths/get target-relative (make-array String 0))
        _ (when (or (.isAbsolute relative)
                    (some #{"." ".." ""} (str/split target-relative #"/")))
            (throw (ex-info "Profile material target must be a normalized relative path"
                            {:target target-relative})))
        view-root (.normalize (.toAbsolutePath (fs/path view-root)))
        target (.normalize (.resolve view-root relative))
        profile-root (.normalize (.toAbsolutePath (fs/path repo-root ".profile-view")))
        real-profile-root (.toRealPath profile-root (make-array java.nio.file.LinkOption 0))
        real-view-root (.toRealPath view-root (make-array java.nio.file.LinkOption 0))]
    (when-not (.startsWith target view-root)
      (throw (ex-info "Profile material target escapes its view root"
                      {:view-root (str view-root) :target (str target)})))
    (when-not (.startsWith real-view-root real-profile-root)
      (throw (ex-info "Profile material view root is outside .profile-view"
                      {:profile-root (str real-profile-root)
                       :view-root (str real-view-root)})))
    (fs/create-dirs (fs/parent target))
    (let [real-target-parent (.toRealPath (fs/parent target)
                                          (make-array java.nio.file.LinkOption 0))]
      (when-not (.startsWith real-target-parent real-view-root)
        (throw (ex-info "Profile material target traverses outside its view root"
                        {:view-root (str real-view-root)
                         :target-parent (str real-target-parent)}))))
    (when (fs/exists? target) (fs/delete target))
    (java.nio.file.Files/createSymbolicLink target source
                                            (make-array java.nio.file.attribute.FileAttribute 0))))

(defn symlink-directory-files! [view-root source]
  (let [source (safe-source! source)]
    (with-open [paths (java.nio.file.Files/walk source (make-array java.nio.file.FileVisitOption 0))]
      (doseq [path (iterator-seq (.iterator paths))
              :when (java.nio.file.Files/isRegularFile
                     path (make-array java.nio.file.LinkOption 0))]
        (symlink! view-root path)))))

(defn external-material-source [{:keys [repository path]}]
  (when-not (= repository :prf-coprocessor)
    (throw (ex-info "Unsupported external profile repository" {:repository repository})))
  (when (or (str/blank? path)
            (.isAbsolute (java.nio.file.Paths/get path (make-array String 0)))
            (some #{"." ".."} (str/split path #"/")))
    (throw (ex-info "External profile material path must be a normalized relative path"
                    {:path path})))
  (let [{:keys [exit out err]} (process/shell {:dir (str repo-root)
                                               :continue true
                                               :out :string
                                               :err :string}
                                              "bash" "scripts/resolve-prf-coprocessor.sh")]
    (when-not (zero? exit)
      (throw (ex-info "Pinned external profile repository is unavailable"
                      {:repository repository :diagnostic err})))
    (let [source (fs/path (str/trim out) path)]
      (when-not (fs/exists? source)
        (throw (ex-info "Declared external profile material is missing"
                        {:repository repository :path path :source (str source)})))
      source)))

(defn symlink-external-material! [view-root {:keys [repository path] :as material}]
  (let [source (external-material-source material)
        target (fs/path view-root "external" (name repository) path)]
    (fs/create-dirs (fs/parent target))
    (when (fs/exists? target) (fs/delete target))
    (java.nio.file.Files/createSymbolicLink target source
                                            (make-array java.nio.file.attribute.FileAttribute 0))))

(defn package-material-source [relative]
  (when (or (str/blank? relative)
            (.isAbsolute (java.nio.file.Paths/get relative (make-array String 0)))
            (some #{"." ".." ""} (str/split relative #"/")))
    (throw (ex-info "Package material path must be normalized and relative"
                    {:path relative})))
  (let [matches (->> (package-classpath-roots)
                     (map #(fs/path % relative))
                     (filter fs/exists?)
                     vec)]
    (when-not (= 1 (count matches))
      (throw (ex-info "Package material must resolve uniquely on the package classpath"
                      {:path relative :matches (mapv str matches)})))
    (first matches)))

(defn package-repository-root [^java.nio.file.Path path]
  (loop [candidate path]
    (cond
      (nil? candidate) nil
      (fs/exists? (fs/path candidate ".git")) candidate
      :else (recur (.getParent candidate)))))

(defn pinned-package-material-source [{:keys [path package-revision]}]
  (when-not (and (string? package-revision)
                 (re-matches #"[0-9a-f]{40}" package-revision))
    (throw (ex-info "Package material requires an immutable repository revision"
                    {:path path :package-revision package-revision})))
  (when (or (str/blank? path)
            (.isAbsolute (java.nio.file.Paths/get path (make-array String 0)))
            (some #{"." ".." ""} (str/split path #"/")))
    (throw (ex-info "Package material path must be normalized and relative"
                    {:path path})))
  (let [matches (->> (package-classpath-roots)
                     (keep package-repository-root)
                     distinct
                     (filter #(= package-revision (package-source-revision %)))
                     (map #(fs/path % path))
                     (filter fs/exists?)
                     vec)]
    (when-not (= 1 (count matches))
      (throw (ex-info "Pinned package material must resolve uniquely"
                      {:path path :package-revision package-revision
                       :matches (mapv str matches)})))
    (first matches)))

(defn symlink-pinned-package-material! [view-root material]
  (let [source (pinned-package-material-source material)
        target (fs/path view-root "external" "package" (:package-revision material)
                        (:path material))]
    (fs/create-dirs (fs/parent target))
    (when (fs/exists? target) (fs/delete target))
    (java.nio.file.Files/createSymbolicLink target source
                                            (make-array java.nio.file.attribute.FileAttribute 0))))

(defn symlink-package-material! [view-root {:keys [path view-path]}]
  (let [source (package-material-source path)]
    (symlink-at! view-root source (or view-path (str "resources/" path)))))

(defn runtime-profile [profile]
  (when-let [runtime (:profile/runtime profile)]
    (let [request-path (fs/path repo-root ".profile-view" "runtime-request.edn")
          request (:runtime/options runtime)]
      (spit (str request-path) (pr-str request))
      (let [{:keys [exit out err]} (process/shell {:dir (str repo-root)
                                                   :continue true
                                                   :out :string
                                                   :err :string}
                                                  "clojure" "-M" "-m"
                                                  "resolver-sim.execution.runtime-profile"
                                                  (str request-path))]
        (when-not (zero? exit)
          (throw (ex-info "JVM runtime-profile authority rejected request"
                          {:exit exit :stderr err})))
        (try
          (edn/read-string out)
          (catch Exception e
            (throw (ex-info "JVM runtime-profile authority returned invalid EDN"
                            {:output out} e))))))))

(defn generated-deps [view-root]
  (let [base (read-edn (fs/path repo-root "deps.edn"))]
    (spit (str (fs/path view-root "deps.edn"))
          (pr-str (assoc (select-keys base [:mvn/repos :deps])
                         :paths (vec (concat (source-roots-for-view) ["resources"]))
                         :aliases {:profile/check
                                   {:extra-paths ["test" "packages/sew-protocol-model/test"
                                                  "extensions/sew-analysis/test"
                                                  "extensions/sew-pro-rata-slashing/test"
                                                  "extensions/sew-financial-lifecycle/test"
                                                  "extensions/sew-bounty-route/test"
                                                  "extensions/sew-bounty/test"
                                                  "extensions/sew-pro-rata-application/test"
                                                  "extensions/sew-research-models/test"
                                                  "extensions/sew-research/test"
                                                  "extensions/sew-runner/test"]}})))))

(defn symlink-local-dependencies! [view-root]
  (let [deps (:deps (read-edn (fs/path repo-root "deps.edn")))]
    (doseq [[_ dependency] deps
            :let [local-root (:local/root dependency)]
            :when local-root]
      (let [source (fs/path repo-root local-root)]
        (when-not (fs/exists? source)
          (throw (ex-info "Local dependency declared by deps.edn is missing"
                          {:local/root local-root})))
        (symlink! view-root source)))))

(defn resolved-profile [name]
  (let [profiles (profiles-by-id)
        profile (merge-profile profiles (profile-by-name name))
        components (components-by-id)
        selected (component-closure components (:profile/components profile))]
    {:profile profile
     :components (select-keys components selected)
     :component-ids (vec (sort selected))}))

(defn boundary-crossings [name]
  (let [{:keys [components component-ids]} (resolved-profile name)
        permitted (set component-ids)
        origins (mapcat (fn [[component-id component]]
                          (map (fn [entry] [component-id entry])
                               (:component/entry-namespaces component))) components)
        all-components (components-by-id)]
    (loop [pending (mapv (fn [[owner ns]] {:owner owner :path [ns]}) origins)
           seen #{}
           crossings #{}]
      (if-let [{:keys [owner path]} (peek pending)]
        (let [pending (pop pending)
              ns-sym (peek path)
              key [owner ns-sym]]
          (if (contains? seen key)
            (recur pending seen crossings)
            (let [target (namespace-owner all-components ns-sym)]
              (if (and target (not (contains? permitted target)))
                (recur pending (conj seen key)
                       (conj crossings {:origin-component owner
                                        :undeclared-component target
                                        :dependency-path path
                                        :first-crossing-edge [(nth path (- (count path) 2)) ns-sym]}))
                (let [source (source-file ns-sym)
                      required (if source (required-namespaces source) #{})]
                  (recur (into pending (map #(assoc {:owner owner} :path (conj path %)) required))
                         (conj seen key) crossings))))))
        (vec (sort-by (juxt :origin-component :undeclared-component :dependency-path) crossings))))))

(defn closure-report [name]
  (let [{:keys [components component-ids]} (resolved-profile name)
        owned (set (mapcat :component/owned-namespaces (vals components)))
        resolved (require-pinned-package-sources!
                  (clojure-closure (mapcat :component/entry-namespaces (vals components))))
        groups (frequencies
                (map #(str/join "/" (take 3 (str/split (source-display-path %) #"/")))
                     resolved))]
    {:profile name
     :component-ids component-ids
     :owned-namespaces (vec (sort owned))
     :owned-namespace-count (count owned)
     :transitive-source-files (vec (sort (map source-display-path resolved)))
     :transitive-source-file-count (count resolved)
     :namespace-groups groups}))

(defn diff! [left right]
  (let [a (closure-report left)
        b (closure-report right)
        added-components (vec (sort (set/difference (set (:component-ids b))
                                                    (set (:component-ids a)))))
        added-owned (vec (sort (set/difference (set (:owned-namespaces b))
                                               (set (:owned-namespaces a)))))
        added-source (vec (sort (set/difference (set (:transitive-source-files b))
                                                (set (:transitive-source-files a)))))
        added-groups (into {} (keep (fn [[k n]]
                                      (let [delta (- n (get (:namespace-groups a) k 0))]
                                        (when (pos? delta) [k delta]))))
                           (:namespace-groups b))]
    (println "PROFILE DIFF" left "->" right)
    (println "ADDED COMPONENTS" (pr-str added-components))
    (println "ADDED OWNED NAMESPACES" (count added-owned))
    (doseq [ns (sort added-owned)] (println " " ns))
    (println "ADDED TRANSITIVE SOURCE FILES" (count added-source))
    (doseq [path added-source] (println " " path))
    (println "ADDED NAMESPACE GROUPS" (pr-str added-groups))
    (println "COUNTS" {:left (:transitive-source-file-count a)
                       :right (:transitive-source-file-count b)})))

(defn generate! [name]
  (let [{:keys [profile components component-ids] :as resolved} (resolved-profile name)
        view-root (fs/path repo-root ".profile-view" name)
        source-files (sort-by str
                              (require-pinned-package-sources!
                               (clojure-closure
                                (mapcat :component/entry-namespaces (vals components)))))
        materials (sort-by :path
                           (mapcat (fn [[_ component]]
                                     (map #(cond-> %
                                             (:component/package-revision component)
                                             (assoc :package-revision
                                                    (:component/package-revision component)))
                                          (:component/material component)))
                                   components))
        runtime-profile (runtime-profile profile)]
    (clear-directory! view-root)
    (doseq [source source-files] (symlink-source! view-root source))
    (symlink-local-dependencies! view-root)
    (doseq [{:keys [path kind repository package-revision] :as material} materials]
      (when-not (keyword? kind)
        (throw (ex-info "Profile material requires a kind" {:material material})))
      (if repository
        (symlink-external-material! view-root material)
        (cond
          package-revision (symlink-pinned-package-material! view-root material)
          (:package-resource? material) (symlink-package-material! view-root material)
          :else
          (let [source (fs/path repo-root path)]
            (when-not (fs/exists? source)
              (throw (ex-info "Declared profile material is missing" {:path path})))
            (cond
              (:view-path material) (symlink-at! view-root source (:view-path material))
              (fs/directory? source) (symlink-directory-files! view-root source)
              :else (symlink! view-root source))))))
    (generated-deps view-root)
    (when runtime-profile
      (spit (str (fs/path view-root "runtime-options.edn")) (pr-str runtime-profile)))
    (spit (str (fs/path view-root "PROFILE.edn"))
          (pr-str (assoc resolved
                         :profile/generator :profile-view.v1
                         :profile/view-path (str ".profile-view/" name)
                         :profile/package-bundles
                         (mapv #(select-keys % [:bundle/package :bundle/source-revision])
                               (package-profile-bundles))
                         :profile/package-source-revisions
                         (mapv package-source-revision (package-source-roots))
                         :profile/resolved-source-files (mapv source-display-path source-files)
                         :profile/package-source-root-count (count (package-source-roots))
                         :profile/resolved-material materials
                         :profile/runtime-profile runtime-profile
                         :profile/source-file-count (count source-files))))
    (println "Generated" (str view-root) "with" (count source-files) "Clojure files")
    view-root))

(defn namespace-present? [view-root ns-sym]
  (some #(fs/exists? (fs/path view-root % (ns->relative-path ns-sym)))
        (source-roots-for-view)))

(defn- check-sew-pro-rata-economics! [view-root integration-selected?]
  (let [expression
        (str (when integration-selected?
               "(require 'resolver-sim.protocols.sew.pro-rata.economics-extension)")
             "(require '[resolver-sim.protocols.sew.economics :as economics])"
             "(let [input {:slash-amount 10"
             "             :liable-parties [{:id :resolver-a"
             "                               :slashable-stake 10"
             "                               :available-slashable 10}]}"
             "      result (try"
             "               {:status :returned"
             "                :value (economics/calculate-sew-slash-allocation input)}"
             "               (catch clojure.lang.ExceptionInfo error"
             "                 {:status :threw :data (ex-data error)}))]"
             (if integration-selected?
               (str "  (when-not (and (= :returned (:status result))"
                    "                 (= 10 (get-in result [:value :recovered-total])))"
                    "    (throw (ex-info \"Selected Sew pro-rata economics integration failed\""
                    "                    {:result result})))")
               (str "  (when-not (and (= :threw (:status result))"
                    "                 (= :prf/sew-pro-rata-economics-v1"
                    "                    (get-in result [:data :component]))"
                    "                 (= :sew-pro-rata-economics/calculate-slash-allocation"
                    "                    (get-in result [:data :capability/id])))"
                    "    (throw (ex-info \"Unselected Sew pro-rata economics did not fail closed\""
                    "                    {:result result})))"))
             ")")
        {:keys [exit]} (process/shell {:dir (str view-root) :continue true}
                                      "clojure" "-M" "-e" expression)]
    (when-not (zero? exit)
      (throw (ex-info "Sew pro-rata economics profile contract failed"
                      {:profile-view (str view-root)
                       :integration-selected? integration-selected?
                       :exit exit})))))

(defn check! [name]
  (let [view-root (generate! name)
        {:keys [components]} (resolved-profile name)
        all-components (components-by-id)
        expected (set (mapcat :component/entry-namespaces (vals components)))
        owned (into {} (map (juxt key #(set (:component/owned-namespaces (val %)))) all-components))
        selected-ids (set (keys components))
        sew-model-selected? (contains? selected-ids :prf/sew-protocol-model-v1)
        sew-pro-rata-economics-selected?
        (contains? selected-ids :prf/sew-pro-rata-economics-v1)
        forbidden (->> owned
                       (filter #(get-in all-components [(key %) :component/absence-enforced?]))
                       (remove #(contains? selected-ids (key %)))
                       (mapcat val)
                       set)
        framework-forbidden (when (= name "framework")
                              #{'resolver-sim.protocols.sew
                                'resolver-sim.pro-rata.allocation
                                'resolver-sim.research.sew.adversarial.trust-floor})
        present? #(namespace-present? view-root %)]
    (doseq [ns-sym expected]
      (when-not (present? ns-sym)
        (throw (ex-info "Selected namespace absent from profile view" {:namespace ns-sym}))))
    (doseq [ns-sym (concat forbidden framework-forbidden)]
      (when (and (not (contains? expected ns-sym)) (present? ns-sym))
        (throw (ex-info "Excluded namespace leaked into profile view"
                        {:namespace ns-sym :profile name}))))
    (let [{:keys [exit]} (process/shell {:dir (str view-root) :continue true}
                                        "clojure" "-M" "-e"
                                        (str "(doseq [n '" (vec expected) "] (require n))"))]
      (when-not (zero? exit)
        (throw (ex-info "Generated profile cannot load its declared entry namespaces"
                        {:profile name :exit exit}))))
    (when sew-model-selected?
      (check-sew-pro-rata-economics! view-root
                                     sew-pro-rata-economics-selected?))
    (println "Profile boundary and load checks passed:" name)))

(defn describe! [name]
  (prn (assoc (merge (resolved-profile name) (closure-report name))
              :boundary-crossings (boundary-crossings name))))

(let [[command name right] *command-line-args*]
  (case command
    "describe" (describe! name)
    "diff" (diff! name right)
    "view" (generate! name)
    "check" (check! name)
    (throw (ex-info "Usage: bb scripts/profile_view.clj <describe|view|check> <profile-name>"
                    {:command command}))))
